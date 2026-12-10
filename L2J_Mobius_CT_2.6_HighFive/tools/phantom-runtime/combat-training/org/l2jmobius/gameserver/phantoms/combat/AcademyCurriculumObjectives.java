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
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.GZIPOutputStream;

import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademySkillCurriculum.Candidate;
import org.l2jmobius.gameserver.phantoms.combat.AcademySkillCurriculum.Kind;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** Bounded stock hypotheses. Final admission still belongs to the native episode. */
final class AcademyCurriculumObjectives
{
	private static final String LEGACY_FRONTIER = "academy-objective-frontier/066/1\tstate";
	private static final String EXACT_FRONTIER = "academy-objective-frontier/068/1\tstate";
	private static final long LEGACY_FRONTIER_BYTES = 32L * 1024 * 1024;
	static final long EXACT_FRONTIER_BYTES = 64L * 1024 * 1024;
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
	record Plan(List<String> eligible, List<String> selected, boolean adaptive, Set<String> closed, Map<String, AcademyCampaign.Recipe> fixtures)
	{
		Plan(List<String> eligible, List<String> selected, boolean adaptive, Set<String> closed)
		{ this(eligible, selected, adaptive, closed, Map.of()); }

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
					out.write(adaptive ? (fixtures.isEmpty() ? LEGACY_FRONTIER : EXACT_FRONTIER) + "\n" : "academy-objective-applicability/065/1\tpriority\n");
					for (String id : eligible)
					{
						out.write(id + "\t" + (adaptive ? closed.contains(id) ? "EXCLUDED" : "OPEN" : priorities.getOrDefault(id, 0)) + "\n");
					}
					for (var entry : new TreeMap<>(fixtures).entrySet())
					{
						out.write("FIXTURE\t" + entry.getKey() + "\t" + Job.fixture(entry.getValue()) + "\n");
					}
					if (adaptive && !closed.isEmpty())
					{
						final var emitted = new java.util.HashSet<>(eligible);
						for (String id : new java.util.TreeSet<>(closed))
						{
							if (!emitted.contains(id) && AcademyObjectivePlan.supported(id, true)) { out.write(id + "\tEXCLUDED\n"); }
						}
					}
				}
				if (adaptive && Files.size(staged) > (fixtures.isEmpty() ? LEGACY_FRONTIER_BYTES : EXACT_FRONTIER_BYTES))
				{ throw new IOException("ACADEMY_FRONTIER_SIZE"); }
				Files.move(staged, destination, StandardCopyOption.ATOMIC_MOVE);
			}
			finally { Files.deleteIfExists(staged); }
		}
	}

	static Plan select(AcademySkillCurriculum catalog, AcademyCampaignPlan.Limits limits)
	{
		return select(catalog, limits, Set.of());
	}

	static Plan select(AcademySkillCurriculum catalog, AcademyCampaignPlan.Limits limits, Set<String> closed)
	{
		return select(catalog, limits, closed, Map.of());
	}

	static Plan select(AcademySkillCurriculum catalog, AcademyCampaignPlan.Limits limits, Set<String> closed, Map<String, Long> priorAttempts)
	{
		return select(catalog, limits, closed, priorAttempts, new AcademyLivePrior());
	}

	static Plan select(AcademySkillCurriculum catalog, AcademyCampaignPlan.Limits limits, Set<String> closed, Map<String, Long> priorAttempts, AcademyLivePrior live)
	{
		return select(catalog, limits, closed, priorAttempts, live, Map.of());
	}

	static Plan select(AcademySkillCurriculum catalog, AcademyCampaignPlan.Limits limits, Set<String> closed, Map<String, Long> priorAttempts,
		AcademyLivePrior live, Map<String, AcademyContinuation.State> continuation)
	{
		final var available = new TreeMap<Integer, EnumSet<WeaponType>>();
		final var scenes = new LinkedHashMap<Recipe, List<Levels>>();
		final var components = new java.util.IdentityHashMap<org.l2jmobius.gameserver.model.skill.Skill, List<AcademyMechanics.Binding>>();
		final var controls = new java.util.IdentityHashMap<org.l2jmobius.gameserver.model.skill.Skill, Boolean>();
		for (var profession : catalog.professions())
		{
			final var clazz = PlayerClass.getPlayerClass(profession.id());
			final var preferred = AcademyActors.weaponFamily(clazz);
			for (int level = profession.firstLevel(); level <= profession.lastLevel(); level++)
			{
				final int grade = PhantomCombatStockLoadout.expertiseAt(clazz, level);
				final var families = available.computeIfAbsent(grade, g -> limits.adaptive() ? nativeFamilies(g) : families(g));
				final var defaultFamily = families.contains(preferred) ? preferred : WeaponType.SWORD;
				final var candidates = catalog.candidates(profession.id(), level);
				final int band = level < 20 ? 0 : level < 40 ? 1 : level < 61 ? 2 : level < 76 ? 3 : level < 85 ? 4 : 5;
				add(scenes, new Recipe(limits.adaptive() ? "eb" : "b", profession.id(), grade, band, 0, 0, 0, 0, distance(defaultFamily, 300), defaultFamily), level);
				if (limits.adaptive())
				{
					// Accuracy, guard, shot/arrow debit and individual recipients of a pole swing are independent of a scalar damage fit.
					for (var family : families)
					{
						add(scenes, new Recipe("n-1", profession.id(), grade, band, 0, 0, 0, 0, distance(family, 300), family), level);
					}
					final var book = catalog.ordinaryBook(profession.id(), level);
					final var buffs = book.stream().filter(AcademyTactics::maintenance).sorted(Comparator.comparingInt(s -> s.getId())).toList();
					for (int i = 1; i < buffs.size(); i++)
					{
						final var stock = buffs.getFirst();
						final var alt = buffs.get(i);
						if (stock.getAbnormalType() != alt.getAbnormalType())
						{ add(scenes, new Recipe("cu", profession.id(), grade, band, stock.getId(), stock.getLevel(), alt.getId(), alt.getLevel(), 22, defaultFamily), level); }
					}
					final var threat = book.stream().filter(AcademyTactics::aggro).sorted(AcademyTactics.AGGRO_ORDER).toList();
					for (int i = 1; i < threat.size(); i++)
					{
						final var stock = threat.getFirst();
						final var alt = threat.get(i);
						add(scenes, new Recipe("ca", profession.id(), grade, band, stock.getId(), stock.getLevel(), alt.getId(), alt.getLevel(), 22, defaultFamily), level);
					}
					for (var skill : book)
					{
						final var bindings = components.computeIfAbsent(skill, AcademyMechanics::bindings);
						if (bindings.stream().noneMatch(AcademyMechanics.Binding::researchable)) { continue; }
						if (controls.computeIfAbsent(skill, AcademyTactics::comparativeControl))
						{
							final var required = catalog.requiredWeaponFamilies(skill);
							final var family = required.isEmpty() || required.contains(defaultFamily) ? defaultFamily
								: required.stream().filter(families::contains).findFirst().orElse(null);
							if (family != null)
							{
								for (String utility : List.of("cx", "sx", "gx"))
								{ add(scenes, new Recipe(utility, profession.id(), grade, band, skill.getId(), skill.getLevel(), 0, 0, distance(family, skill.getCastRange()), family), level); }
							}
						}
						// Cast-level debits and passive paired native stat changes belong to the cast/acquisition as a whole.
						add(scenes, new Recipe("n-1", profession.id(), grade, band, skill.getId(), skill.getLevel(),
							skill.getId(), skill.getLevel(), 22, defaultFamily), level);
						for (var binding : bindings)
						{
							if (!binding.researchable() || binding.ordinal() < 0) { continue; }
							add(scenes, new Recipe("n" + binding.ordinal(), profession.id(), grade, band, skill.getId(), skill.getLevel(),
								skill.getId(), skill.getLevel(), 22, defaultFamily), level);
						}
					}
				}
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
					final String mechanic = heal ? "h" : skill.isMagic() ? "m" : "p";
					if (limits.adaptive())
					{
						final int range = heal ? 22 : distance(weapon, reach);
						add(scenes, new Recipe("e" + mechanic, profession.id(), grade, band, skill.getId(), skill.getLevel(),
							skill.getId(), skill.getLevel(), range, weapon), level);
						if (alternative == skill) { continue; }
						for (String prefix : List.of("c", "s", "g"))
						{
							add(scenes, new Recipe(prefix + mechanic, profession.id(), grade, band, skill.getId(), skill.getLevel(),
								alternative == null ? 0 : alternative.getId(), alternative == null ? 0 : alternative.getLevel(), range, weapon), level);
						}
						continue;
					}
					add(scenes, new Recipe(mechanic, profession.id(), grade, band,
						skill.getId(), skill.getLevel(), alternative == null ? 0 : alternative.getId(),
						alternative == null ? 0 : alternative.getLevel(), heal ? 22 : distance(weapon, reach), weapon), level);
				}
			}
		}
		if (limits.adaptive())
		{
			for (var conditional : catalog.conditionalObjectives())
			{
				final var skill = conditional.skill();
				final var bindings = components.computeIfAbsent(skill, AcademyMechanics::bindings);
				if (bindings.stream().noneMatch(AcademyMechanics.Binding::researchable)) { continue; }
				final var clazz = PlayerClass.getPlayerClass(conditional.clazz());
				final var weapon = AcademyActors.weaponFamily(clazz);
				final int grade = PhantomCombatStockLoadout.expertiseAt(clazz, conditional.firstLevel());
				final var ordinals = new java.util.TreeSet<Integer>();
				ordinals.add(-1);
				bindings.stream().filter(AcademyMechanics.Binding::researchable).map(AcademyMechanics.Binding::ordinal).forEach(ordinals::add);
				for (int ordinal : ordinals)
				{
					final var recipe = new Recipe("n" + ordinal, conditional.clazz(), grade, 6, skill.getId(), skill.getLevel(),
						skill.getId(), skill.getLevel(), 22, weapon);
					final var span = new Levels(conditional.firstLevel(), conditional.lastLevel());
					final var existing = scenes.computeIfAbsent(recipe, ignored -> new ArrayList<>());
					if (!existing.contains(span)) { existing.add(span); }
				}
			}
		}
		final var strata = new TreeMap<String, ArrayDeque<Planned>>();
		final long seed = limits.seed();
		final var order = Comparator.comparingLong((Planned entry) -> mix(seed ^ entry.id().hashCode())).thenComparing(Planned::id);
		final var eligible = scenes.entrySet().stream().flatMap(entry -> entry.getValue().stream().map(levels ->
			new Planned(entry.getKey(), entry.getKey().id(levels.first(), levels.last())))).toList();
		eligible.stream().sorted(order).forEach(planned -> strata.computeIfAbsent(planned.recipe().stratum(), ignored -> new ArrayDeque<>()).add(planned));
		if (limits.adaptive())
		{
			final var orderedIds = new java.util.LinkedHashSet<String>(eligible.size());
			final var queues = new ArrayDeque<>(strata.values());
			while (!queues.isEmpty())
			{
				final var queue = queues.removeFirst();
				final var entry = queue.removeFirst();
				final int shape = Math.floorMod(entry.id().hashCode(), 81 * 12);
				final int left = 1 + shape % 9;
				final int right = 1 + shape / 9 % 9;
				final boolean aggro = entry.recipe().mechanic().equals("ca");
				final char domain = (aggro ? "oooooooorbte" : "oooooopprbte").charAt(shape / 81);
				final boolean needsTeam = aggro || entry.recipe().mechanic().equals("cu") || entry.recipe().mechanic().startsWith("g") || entry.recipe().mechanic().endsWith("h");
				orderedIds.add(entry.id() + "@" + domain + (needsTeam ? Math.max(2, left) : left) + right);
				if (!queue.isEmpty()) { queues.addLast(queue); }
			}
			// One lawful basic-attack anchor covers every directed side-size in PvP, including the two asymmetric extremes.
			final String anchor = eligible.stream().map(Planned::id).filter(id -> id.startsWith("eb_")).min(String::compareTo).orElseThrow();
			for (int left = 1; left <= 9; left++)
			{
				for (int right = 1; right <= 9; right++)
				{
					final String id = anchor + "@p" + left + right;
					orderedIds.add(id);
				}
			}
			final var items = new ArrayList<String>();
			for (var link : catalog.linkedObjectives())
			{
				final var ordinal = new java.util.TreeSet<Integer>();
				ordinal.add(-1);
				if (link.command() != null)
				{
					final var bindings = components.computeIfAbsent(link.command(), AcademyMechanics::bindings);
					if (bindings.stream().anyMatch(b -> !b.researchable())) { continue; }
					bindings.forEach(b -> ordinal.add(b.ordinal()));
				}
				final int skillId = link.command() == null ? 0 : link.command().getId();
				final int rank = link.command() == null ? 0 : link.command().getLevel();
				final var weapon = AcademyActors.weaponFamily(PlayerClass.getPlayerClass(link.clazz()));
				for (int index : ordinal)
				{
					items.add(AcademyObjectivePlan.id("n" + index, link.clazz(), link.firstLevel(), link.lastLevel(), skillId, rank,
						skillId, rank, 22, weapon) + "@o21!" + link.source());
				}
			}
			for (var item : org.l2jmobius.gameserver.phantoms.player.AcademyConsumables066.definitions())
			{
				final var skill = item.skill();
				final var ordinals = new java.util.TreeSet<Integer>();
				ordinals.add(-1);
				AcademyMechanics.bindings(skill).forEach(binding -> ordinals.add(binding.ordinal()));
				// One admitted starting profession per race; level, item requirements and actual recipient are checked again on use.
				final var races = java.util.EnumSet.noneOf(org.l2jmobius.gameserver.model.actor.enums.creature.Race.class);
				for (var profession : catalog.professions())
				{
					final var type = PlayerClass.getPlayerClass(profession.id());
					if (type.getParent() != null || !races.add(type.getRace())) { continue; }
					for (int ordinal : ordinals)
					{
						items.add(AcademyObjectivePlan.id("n" + ordinal, profession.id(), profession.firstLevel(), profession.lastLevel(),
							skill.getId(), skill.getLevel(), skill.getId(), skill.getLevel(), 22, AcademyActors.weaponFamily(type)) + "@o21+" + item.item());
					}
				}
			}
			items.sort(Comparator.<String>comparingLong(id -> mix(seed ^ id.hashCode())).thenComparing(Comparator.naturalOrder()));
			final var mixed = new java.util.LinkedHashSet<String>(orderedIds.size() + items.size());
			final var itemIterator = items.iterator();
			int step = 0;
			for (String id : orderedIds)
			{
				mixed.add(id);
				if (++step % 8 == 0 && itemIterator.hasNext()) { mixed.add(itemIterator.next()); }
			}
			itemIterator.forEachRemaining(mixed::add);
			// A confirmed native observation discovers its own sub-hypothesis. Older compatible courses may already
			// have discovered that channel; an absent stock parent can never make the child eligible.
			priorAttempts.keySet().stream().filter(id -> id.indexOf('~') > 0 && mixed.contains(id.substring(0, id.indexOf('~'))))
				.sorted().forEach(mixed::add);
			final var ordered = new ArrayList<>(mixed);
			ordered.sort(Comparator.<String>comparingLong(id -> priorAttempts.getOrDefault(id, 0L))
				.thenComparingInt(id -> id.indexOf('~') >= 0 ? 0 : 1));
			live.prioritize(ordered);
			final var excluded = new java.util.HashSet<>(closed);
			final var continued = new ArrayList<String>();
			continuation.forEach((id, state) ->
			{
				if (state.terminal()) { excluded.add(id); }
				else { continued.add(id); }
			});
			continued.sort(Comparator.comparingInt((String id) -> continuation.get(id).phase().ordinal())
				.reversed().thenComparing(Comparator.naturalOrder()));
			continued.addAll(ordered.stream().filter(id -> !continuation.containsKey(id) || continuation.get(id).terminal()).toList());
			continuation.keySet().stream().filter(id -> continuation.get(id).terminal() && !mixed.contains(id)).sorted().forEach(continued::add);
			final int window = Math.min(limits.strata(), limits.episodes() / 2);
			return new Plan(List.copyOf(continued), continued.stream().filter(id -> !excluded.contains(id)).limit(window).toList(), true, Set.copyOf(excluded));
		}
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
		return new Plan(eligible.stream().map(Planned::id).sorted().toList(), List.copyOf(selected), false, Set.of());
	}

	record Frontier(List<String> open, Set<String> closed, Map<String, AcademyCampaign.Recipe> fixtures) { }

	static Frontier readFrontier(Path path) throws IOException
	{
		if (!Files.isRegularFile(path, java.nio.file.LinkOption.NOFOLLOW_LINKS) || !path.equals(path.toRealPath()))
		{ throw new IOException("ACADEMY_FRONTIER_PATH"); }
		final long fileSize = Files.size(path);
		if (fileSize > EXACT_FRONTIER_BYTES) { throw new IOException("ACADEMY_FRONTIER_SIZE"); }
		final var open = new ArrayList<String>();
		final var closed = new java.util.HashSet<String>();
		final var seen = new java.util.HashSet<String>();
		final var fixtures = new TreeMap<String, AcademyCampaign.Recipe>();
		try (var in = new java.io.BufferedReader(new java.io.InputStreamReader(new java.util.zip.GZIPInputStream(Files.newInputStream(path)), StandardCharsets.UTF_8)))
		{
			final String header = frontierLine(in, 160);
			final boolean exact = EXACT_FRONTIER.equals(header);
			if (!exact && !LEGACY_FRONTIER.equals(header)) { throw new IOException("ACADEMY_FRONTIER_SCHEMA"); }
			if (!exact && fileSize > LEGACY_FRONTIER_BYTES) { throw new IOException("ACADEMY_FRONTIER_SIZE"); }
			String line;
			while ((line = frontierLine(in, exact ? Job.REQUEST_LIMIT + 72 : 160)) != null)
			{
				if (exact && line.startsWith("FIXTURE\t"))
				{
					final String[] fields = line.split("\t", 3);
					if (fields.length != 3 || !fields[1].matches("[a-f0-9]{64}") || fixtures.size() >= 500_000)
					{ throw new IOException("ACADEMY_FRONTIER_FIXTURE_ENTRY"); }
					final var recipe = Job.decode(fields[2]).recipe();
					if (!Job.fixture(recipe).equals(fields[2]) || !Job.fixturePin(recipe).equals(fields[1])
						|| fixtures.putIfAbsent(fields[1], recipe) != null) { throw new IOException("ACADEMY_FRONTIER_FIXTURE_CONFLICT"); }
					continue;
				}
				final var fields = line.split("\t", -1);
				if (fields.length != 2 || fields[0].length() > 240 || !exact && fields[0].indexOf('^') >= 0
					|| seen.size() >= 500_000 || !seen.add(fields[0]) || !AcademyObjectivePlan.supported(fields[0], true))
				{ throw new IOException("ACADEMY_FRONTIER_ENTRY"); }
				if (fields[1].equals("OPEN")) { open.add(fields[0]); }
				else if (fields[1].equals("VERIFIED") || fields[1].equals("EXCLUDED")) { closed.add(fields[0]); }
				else { throw new IOException("ACADEMY_FRONTIER_STATE"); }
			}
			final var referenced = new java.util.HashSet<String>();
			for (String id : seen)
			{
				if (id.indexOf('^') < 0) { continue; }
				final var objective = AcademyObjectivePlan.decode(id);
				final var fixture = fixtures.get(objective.fixturePin());
				if (fixture == null || !objective.matchesFixture(fixture)) { throw new IOException("ACADEMY_FRONTIER_FIXTURE_MISSING"); }
				referenced.add(objective.fixturePin());
				final String blindPin = objective.blindFixturePin();
				if (!blindPin.isEmpty())
				{
					final var blind = fixtures.get(blindPin);
					if (blind == null || !objective.matchesTransfer(fixture, blind)) { throw new IOException("ACADEMY_FRONTIER_ENCOUNTER_TRANSFER"); }
					referenced.add(blindPin);
				}
			}
			if (!referenced.equals(fixtures.keySet()) || exact && fixtures.isEmpty()) { throw new IOException("ACADEMY_FRONTIER_FIXTURE_ORPHAN"); }
		}
		catch (IllegalArgumentException malformed) { throw new IOException("ACADEMY_FRONTIER_FIXTURE_FORMAT", malformed); }
		return new Frontier(List.copyOf(open), Set.copyOf(closed), Map.copyOf(fixtures));
	}

	private static String frontierLine(java.io.Reader reader, int limit) throws IOException
	{
		final var text = new StringBuilder();
		for (int c; (c = reader.read()) >= 0; )
		{
			if (c == '\n') { return text.toString(); }
			if (text.length() >= limit) { throw new IOException("ACADEMY_FRONTIER_LENGTH"); }
			text.append((char) c);
		}
		if (!text.isEmpty()) { throw new IOException("ACADEMY_FRONTIER_TRUNCATED"); }
		return null;
	}

	private static EnumSet<WeaponType> families(int expertise)
	{
		final var families = EnumSet.noneOf(WeaponType.class);
		PhantomCombatStockLoadout.variants(expertise).stream().filter(PhantomCombatStockLoadout.Variant::mayModelAfterEquipCheck)
			.forEach(variant -> families.add(variant.family()));
		return families;
	}

	private static EnumSet<WeaponType> nativeFamilies(int expertise)
	{
		final var result = EnumSet.noneOf(WeaponType.class);
		for (var weapon : org.l2jmobius.gameserver.data.xml.ItemData.getInstance().getAllWeapons())
		{
			if (!weapon.isAttackWeapon() || weapon.isForceEquip() || weapon.isForNpc() || weapon.isHeroItem() || weapon.isPvpItem()
				|| weapon.isQuestItem() || weapon.isPetItem() || weapon.getReferencePrice() <= 0 || weapon.getCrystalType().getLevel() > expertise) { continue; }
			switch (weapon.getItemType())
			{
				case SWORD, BLUNT, DAGGER, BOW, CROSSBOW, RAPIER, ANCIENTSWORD, POLE, FIST, DUALFIST, DUAL, DUALDAGGER -> result.add(weapon.getItemType());
			}
		}
		return result;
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
