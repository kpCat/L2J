package org.l2jmobius.gameserver.phantoms.combat;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.GZIPOutputStream;

import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.phantoms.combat.AcademySkillCurriculum.Candidate;
import org.l2jmobius.gameserver.phantoms.combat.AcademySkillCurriculum.Kind;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** Bounded stock hypotheses. Final admission still belongs to the native episode. */
final class AcademyCurriculumObjectives
{
	private record Recipe(String mechanic, int clazz, int grade, int band, int skill, int rank, int other,
		int otherRank, int distance, WeaponType weapon)
	{
		String id(int firstLevel, int lastLevel)
		{
			return AcademyObjectivePlan.id(mechanic, clazz, firstLevel, lastLevel, skill, rank, other, otherRank, distance, weapon);
		}

		String stratum() { return band + "/" + mechanic + (weapon.isRanged() ? "/ranged" : "/near"); }
	}

	private record Levels(int first, int last) { }
	private record Planned(Recipe recipe, String id) { }
	record Plan(List<String> eligible, List<String> selected)
	{
		void write(Path destination) throws IOException
		{
			final var priorities = new java.util.HashMap<String, Integer>();
			for (int i = 0; i < selected.size(); i++) { priorities.put(selected.get(i), i + 1); }
			if (Files.exists(destination, java.nio.file.LinkOption.NOFOLLOW_LINKS)) { throw new IOException("ACADEMY_OBJECTIVE_MAP_EXISTS"); }
			final Path staged = Files.createTempFile(AcademyCampaign.plain(destination.getParent()), ".objective-map-", ".new");
			try
			{
				try (var out = new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(staged)), StandardCharsets.UTF_8)))
				{
					out.write("academy-objective-applicability/065/1\tpriority\n");
					for (String id : eligible) { out.write(id + "\t" + priorities.getOrDefault(id, 0) + "\n"); }
				}
				Files.move(staged, destination, StandardCopyOption.ATOMIC_MOVE);
			}
			finally { Files.deleteIfExists(staged); }
		}
	}

	static Plan select(AcademySkillCurriculum catalog, AcademyCampaignPlan.Limits limits)
	{
		final var available = new TreeMap<Integer, EnumSet<WeaponType>>();
		final var scenes = new LinkedHashMap<Recipe, List<Levels>>();
		for (var profession : catalog.professions())
		{
			final var clazz = PlayerClass.getPlayerClass(profession.id());
			final var preferred = AcademyActors.weaponFamily(clazz);
			for (int level = profession.firstLevel(); level <= profession.lastLevel(); level++)
			{
				final int grade = PhantomCombatStockLoadout.expertiseAt(clazz, level);
				final var families = available.computeIfAbsent(grade, AcademyCurriculumObjectives::families);
				final var defaultFamily = families.contains(preferred) ? preferred : WeaponType.SWORD;
				final var candidates = catalog.candidates(profession.id(), level);
				final int band = level < 20 ? 0 : level < 40 ? 1 : level < 61 ? 2 : level < 76 ? 3 : level < 85 ? 4 : 5;
				add(scenes, new Recipe("b", profession.id(), grade, band, 0, 0, 0, 0, distance(defaultFamily, 300), defaultFamily), level);
				for (var candidate : candidates)
				{
					final var weapon = weapon(candidate, defaultFamily, families);
					if (weapon == null) { continue; }
					final var skill = candidate.skill();
					final boolean heal = candidate.kind() == Kind.HEAL;
					final var alternative = heal ? candidates.stream().filter(other -> other.kind() == Kind.HEAL
						&& other.skill().getId() != skill.getId() && other.skill().getTargetType() == skill.getTargetType()
						&& (other.weaponFamilies().isEmpty() || other.weaponFamilies().contains(weapon)))
						.map(Candidate::skill).findFirst().orElse(skill) : null;
					final int reach = alternative == null ? skill.getCastRange() : Math.min(skill.getCastRange(), alternative.getCastRange());
					add(scenes, new Recipe(heal ? "h" : skill.isMagic() ? "m" : "p", profession.id(), grade, band,
						skill.getId(), skill.getLevel(), alternative == null ? 0 : alternative.getId(),
						alternative == null ? 0 : alternative.getLevel(), heal ? 22 : distance(weapon, reach), weapon), level);
				}
			}
		}
		final var strata = new TreeMap<String, ArrayDeque<Planned>>();
		final long seed = limits.seed();
		final var order = Comparator.comparingLong((Planned entry) -> mix(seed ^ entry.id().hashCode())).thenComparing(Planned::id);
		final var eligible = scenes.entrySet().stream().flatMap(entry -> entry.getValue().stream().map(levels ->
			new Planned(entry.getKey(), entry.getKey().id(levels.first(), levels.last())))).toList();
		eligible.stream().sorted(order).forEach(planned -> strata.computeIfAbsent(planned.recipe().stratum(), ignored -> new ArrayDeque<>()).add(planned));
		final var selected = new ArrayList<String>();
		final int budget = Math.min(limits.strata(), Math.max(1, limits.episodes() / 34));
		final var pickedClasses = new java.util.HashSet<Integer>();
		// Rotate across level bands first, then across mechanics in each band.
		final var byBand = new TreeMap<Integer, List<ArrayDeque<Planned>>>();
		final List<String> firstMechanic = List.of("m", "p", "p", "h", "h", "p");
		for (var queue : strata.values())
		{
			final var recipe = queue.getFirst().recipe();
			final var roles = byBand.computeIfAbsent(recipe.band(), ignored -> new ArrayList<>());
			if (recipe.mechanic().equals(firstMechanic.get(recipe.band()))) { roles.addFirst(queue); }
			else { roles.add(queue); }
		}
		final var queues = new ArrayList<ArrayDeque<Planned>>();
		for (int role = 0; role < strata.size(); role++)
		{
			for (var roles : byBand.values()) { if (roles.size() > role) { queues.add(roles.get(role)); } }
		}
		while (selected.size() < budget)
		{
			final int prior = selected.size();
			for (var queue : queues)
			{
				if (queue.isEmpty()) { continue; }
				final var next = queue.stream().filter(planned -> !pickedClasses.contains(planned.recipe().clazz())).findFirst().orElse(queue.getFirst());
				queue.remove(next);
				pickedClasses.add(next.recipe().clazz());
				selected.add(next.id());
				if (selected.size() == budget) { break; }
			}
			if (selected.size() == prior) { break; }
		}
		return new Plan(eligible.stream().map(Planned::id).sorted().toList(), List.copyOf(selected));
	}

	private static EnumSet<WeaponType> families(int expertise)
	{
		final var families = EnumSet.noneOf(WeaponType.class);
		PhantomCombatStockLoadout.variants(expertise).stream().filter(PhantomCombatStockLoadout.Variant::mayModelAfterEquipCheck)
			.forEach(variant -> families.add(variant.family()));
		return families;
	}

	private static WeaponType weapon(Candidate candidate, WeaponType preferred, EnumSet<WeaponType> available)
	{
		final var required = candidate.weaponFamilies();
		return required.isEmpty() || required.contains(preferred) ? preferred : required.stream().filter(available::contains).findFirst().orElse(null);
	}

	private static int distance(WeaponType weapon, int reach)
	{
		return weapon.isRanged() && reach > 60 ? Math.min(220, reach / 2) : 22;
	}

	private static void add(Map<Recipe, List<Levels>> scenes, Recipe recipe, int level)
	{
		final var spans = scenes.computeIfAbsent(recipe, ignored -> new ArrayList<>());
		if (!spans.isEmpty() && spans.getLast().last() == level - 1) { spans.set(spans.size() - 1, new Levels(spans.getLast().first(), level)); }
		else { spans.add(new Levels(level, level)); }
	}

	private static long mix(long value) { return new java.util.SplittableRandom(value).nextLong(); }
}
