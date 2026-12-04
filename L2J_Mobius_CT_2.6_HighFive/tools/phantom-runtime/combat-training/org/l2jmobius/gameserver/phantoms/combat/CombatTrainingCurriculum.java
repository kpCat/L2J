package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.actor.templates.NpcTemplate;
import org.l2jmobius.gameserver.model.item.EtcItem;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.model.item.type.CrystalType;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatLinkedScenarios.Proposal;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatLinkedScenarios.Role;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.Ability;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.Actor;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.Mode;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.Shape;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatStockLoadout.Variant;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture.Captured;
import org.l2jmobius.gameserver.phantoms.progression.L2jProgressionBackend;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionCatalogBuilder;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionPolicy;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeService;

/** Deterministic, bounded proposals. Only successful native captures become executable fixtures. */
final class CombatTrainingCurriculum
{
	static final long SEED = 450045;
	enum Domain { GRADED, LINKED }
	enum Phase { WIDTH, GRADE, SELF_BUFF, BAND, VARIANT, SERVITOR, COMBAT_PET }
	record Candidate(Phase phase, int ordinal, Proposal link) { }
	record Recipe(int index, int item, int npc, String fingerprint)
	{
		String encode() { return index + "\t" + item + "\t" + npc + "\t" + fingerprint; }
	}
	record Attempt(int index, Recipe recipe, Captured fixture, List<String> refusals) { }

	final PhantomCombatContextCatalog catalog;
	final PhantomCombatScenarioGenerator generator;
	final PhantomCombatLinkedScenarios linked;
	private final List<Actor> _actors;
	private final List<NpcTemplate> _targets;
	private final List<Candidate> _graded, _linked;
	private final Map<Integer, List<Variant>> _weapons = new HashMap<>();

	CombatTrainingCurriculum(Path datapack) throws IOException
	{
		catalog = PhantomCombatContextCatalog.load(datapack);
		generator = new PhantomCombatScenarioGenerator(catalog);
		final var knowledge = PhantomGameKnowledgeService.inertForTesting(generator.fingerprint());
		try
		{
			if (!knowledge.start()) { throw new IOException("Stock progression adapter unavailable"); }
			final var policy = PhantomProgressionPolicy.productionDefaults();
			final var progression = new PhantomProgressionCatalogBuilder().build(
				new L2jProgressionBackend(null, datapack, knowledge::query).load(policy), policy);
			linked = new PhantomCombatLinkedScenarios(generator, progression);
		}
		finally
		{
			knowledge.beginStop();
			knowledge.finishStop();
		}
		final var actors = new ArrayList<Actor>();
		for (int ordinal = 0; ordinal < generator.bandCount(); ordinal++) { actors.add(generator.actorAt(SEED, ordinal)); }
		_actors = List.copyOf(actors);
		_targets = NpcData.getInstance().getTemplates(npc -> npc.isType("Monster") && npc.isTargetable() && !npc.isUndying()
			&& !npc.isQuestMonster() && npc.getExp() > 0 && npc.getBaseHpMax() > 0).stream()
			.sorted(Comparator.comparingInt(NpcTemplate::getId)).toList();
		_graded = gradedCandidates();
		_linked = linkedCandidates();
	}

	List<Candidate> candidates(Domain domain) { return domain == Domain.GRADED ? _graded : _linked; }
	Actor actor(Candidate candidate) { return _actors.get(candidate.ordinal()); }
	int proposedBands() { return _actors.size(); }
	int proposedClasses() { return catalog.professions().size(); }

	String proposalIndex()
	{
		final var text = new StringBuilder("domain\tindex\tphase\tclass\tband\tlevel\trole\n");
		for (Domain domain : Domain.values())
		{
			final var group = candidates(domain);
			for (int i = 0; i < group.size(); i++)
			{
				final var proposal = group.get(i);
				final var actor = actor(proposal);
				text.append(domain).append('\t').append(i).append('\t').append(proposal.phase()).append('\t')
					.append(actor.classId()).append('\t').append(actor.band()).append('\t').append(actor.level()).append('\t')
					.append(proposal.link() == null ? "OWNER" : proposal.link().identity()).append('\n');
			}
		}
		return text.toString();
	}

	private List<Candidate> gradedCandidates()
	{
		final var width = new java.util.TreeMap<Integer, Integer>();
		for (int i = 0; i < _actors.size(); i++)
		{
			final var actor = _actors.get(i);
			final int ordinal = i;
			width.merge(actor.classId(), ordinal, (a, b) -> _actors.get(a).level() <= _actors.get(b).level() ? a : b);
		}
		final var result = new ArrayList<Candidate>();
		width.values().forEach(i -> result.add(new Candidate(Phase.WIDTH, i, null)));
		// A grade-focused pass adds newly equipped contexts early, before the full rank-band pass.
		for (CrystalType grade : CrystalType.values())
		{
			if (grade == CrystalType.NONE) { continue; }
			for (int i = 0, found = 0; i < _actors.size() && found < 3; i++)
			{
				if (expertise(_actors.get(i)) == grade.getLevel() && !width.containsValue(i))
				{
					result.add(new Candidate(Phase.GRADE, i, null));
					found++;
				}
			}
		}
		width.values().stream().filter(i -> _actors.get(i).candidates().stream().anyMatch(c -> c.ability() == Ability.SELF_OR_ALLY_BUFF))
			.limit(12).forEach(i -> result.add(new Candidate(Phase.SELF_BUFF, i, null)));
		for (int i = 0; i < _actors.size(); i++)
		{
			if (!width.containsValue(i)) { result.add(new Candidate(Phase.BAND, i, null)); }
		}
		for (int i = 0; i < _actors.size(); i++) { result.add(new Candidate(Phase.VARIANT, i, null)); }
		return List.copyOf(result);
	}

	private List<Candidate> linkedCandidates()
	{
		final var servitors = new ArrayList<Candidate>();
		final var pets = new ArrayList<Candidate>();
		final var seen = new HashSet<String>();
		for (int i = 0; i < _actors.size(); i++)
		{
			final var actor = _actors.get(i);
			for (Proposal proposal : linked.options(actor))
			{
				if (proposal.role() == Role.SERVITOR)
				{
					final var skill = SkillData.getInstance().getSkill(proposal.rank().skillId(), proposal.rank().skillLevel());
					if (skill != null && seen.add(actor.classId() + "/" + proposal.identity()))
					{ servitors.add(new Candidate(Phase.SERVITOR, i, proposal)); }
				}
				else if (proposal.role() == Role.COMBAT_PET && proposal.level() <= actor.level() && petFood(proposal)
					&& seen.add(actor.classId() + "/" + proposal.npc()))
				{ pets.add(new Candidate(Phase.COMBAT_PET, i, proposal)); }
			}
		}
		servitors.sort(Comparator.comparing((Candidate c) -> actor(c).level() < 20 || actor(c).level() > 56)
			.thenComparing(c -> c.link().summon().summonItemId() <= 0)
			.thenComparing(c -> c.link().commandSkills().stream().noneMatch(skill -> PhantomNativeCombatCapability.mechanics(skill) != null))
			.thenComparingInt(Candidate::ordinal));
		pets.sort(Comparator.comparing((Candidate c) -> actor(c).level() < 20 || actor(c).level() > 56)
			.thenComparingInt(Candidate::ordinal));
		final var result = new ArrayList<Candidate>();
		if (!servitors.isEmpty())
		{
			final var first = servitors.removeFirst();
			result.add(first);
			final var race = PlayerClass.getPlayerClass(actor(first).classId()).getRace();
			servitors.stream().filter(c -> PlayerClass.getPlayerClass(actor(c).classId()).getRace() != race)
				.findFirst().ifPresent(second -> { result.add(second); servitors.remove(second); });
		}
		if (!pets.isEmpty()) { result.add(pets.removeFirst()); }
		result.addAll(servitors);
		result.addAll(pets);
		return List.copyOf(result);
	}

	private static boolean petFood(Proposal proposal)
	{
		return proposal.pet().foodItemIds().stream().min(Integer::compare)
			.map(id -> ItemData.getInstance().getTemplate(id) instanceof EtcItem food && "PetFood".equals(food.getHandlerName())).orElse(false);
	}

	private static int expertise(Actor actor)
	{
		return PhantomCombatStockLoadout.expertiseAt(PlayerClass.getPlayerClass(actor.classId()), actor.level());
	}

	Attempt attempt(Domain domain, int index) throws Exception
	{
		final var proposal = candidates(domain).get(index);
		final var actor = actor(proposal);
		final int rank = expertise(actor);
		final int wantedGrade = proposal.phase() == Phase.VARIANT && rank > 0 && index % 3 == 0 ? rank - 1 : rank;
		final var stock = _weapons.computeIfAbsent(rank, _ -> generator.gradedWeapons(SEED, proposal.ordinal()));
		final var variants = stock.stream().filter(v -> v.grade().getLevel() == wantedGrade && v.weapon().isTradeable())
			.filter(v -> proposal.link() == null || !v.family().isRanged())
			.sorted(Comparator.comparingInt((Variant v) -> weaponPriority(v, proposal)).thenComparingInt(Variant::itemId)).limit(12).toList();
		final var targets = targets(proposal);
		final var refusals = new ArrayList<String>();
		if (variants.isEmpty()) { refusals.add("NO_LEVEL_APPROPRIATE_WEAPON"); }
		if (targets.isEmpty()) { refusals.add("NO_LEVEL_APPROPRIATE_TARGET"); }
		for (Variant variant : variants)
		{
			for (int npc : targets)
			{
				try
				{
					final var captured = capture(proposal, variant, npc);
					final var recipe = new Recipe(index, variant.itemId(), npc, fingerprint(captured));
					if (captured.solo() != null) { captured.solo().refusals().forEach(r -> refusals.add(reason(r.reason()))); }
					return new Attempt(index, recipe, captured, List.copyOf(refusals));
				}
				catch (IllegalArgumentException refused)
				{
					refusals.add(reason(refused.getMessage()));
				}
			}
		}
		return new Attempt(index, null, null, List.copyOf(refusals));
	}

	private static int weaponPriority(Variant variant, Candidate candidate)
	{
		final var family = variant.family();
		if (candidate.phase() == Phase.VARIANT)
		{ return Math.floorMod(family.ordinal() - candidate.ordinal(), WeaponType.values().length); }
		if (candidate.phase() == Phase.GRADE && candidate.ordinal() % 3 != 0)
		{
			final var preferred = candidate.ordinal() % 2 == 0 ? WeaponType.BOW : WeaponType.BLUNT;
			if (family == preferred) { return 0; }
			if (family == WeaponType.SWORD) { return 1; }
		}
		if (family == WeaponType.SWORD) { return 0; }
		if (family == WeaponType.BLUNT) { return 1; }
		return 2 + family.ordinal();
	}

	private List<Integer> targets(Candidate proposal)
	{
		final var actor = actor(proposal);
		final int preferred = proposal.link() != null ? Math.min(actor.level(), proposal.link().level()) - 3
			: actor.level() - (proposal.phase() == Phase.VARIANT ? proposal.ordinal() % 5 - 2 : 2);
		final int generated = generator.plan(SEED, proposal.ordinal(), Mode.SOLO_PVE, new Shape(1, 1)).npc();
		return _targets.stream().filter(npc -> Math.abs(npc.getLevel() - actor.level()) <= 4 || proposal.link() != null
			&& Math.abs(npc.getLevel() - Math.min(actor.level(), proposal.link().level())) <= 4)
			.filter(npc -> proposal.link() == null || npc.getBaseHpMax() >= 100 && npc.getBaseHpMax() <= 2500)
			.sorted(Comparator.comparingInt((NpcTemplate npc) -> Math.abs(npc.getLevel() - preferred))
				.thenComparing(npc -> npc.getId() != generated).thenComparingInt(NpcTemplate::getId))
			.limit(2).map(NpcTemplate::getId).toList();
	}

	Captured recreate(Domain domain, Recipe recipe) throws Exception
	{
		final var candidate = candidates(domain).get(recipe.index());
		if (!(ItemData.getInstance().getTemplate(recipe.item()) instanceof Weapon stock)) { throw new IOException("Pinned weapon missing"); }
		final var captured = capture(candidate, PhantomCombatStockLoadout.describe(stock, expertise(actor(candidate))), recipe.npc());
		if (!recipe.fingerprint().equals(fingerprint(captured))) { throw new IOException("PINNED_FIXTURE_MISMATCH"); }
		return captured;
	}

	private Captured capture(Candidate proposal, Variant weapon, int npc) throws Exception
	{
		final var actor = actor(proposal);
		return StockCombatTrainingCapture.capture(generator, linked, actor.classId(), actor.level(), weapon, npc,
			proposal.phase() == Phase.SELF_BUFF, proposal.link());
	}

	static String fingerprint(Captured captured)
	{
		return captured.solo() == null ? captured.linked().fingerprint() : captured.solo().fingerprint();
	}

	static int cells(Captured captured) { return captured.solo() == null ? 1 : 1 + captured.solo().skills().size(); }

	static String reason(String message)
	{
		final String text = Objects.toString(message, "");
		final String token = text.split(" ", 2)[0];
		if (token.matches("[A-Z][A-Z0-9_]{2,72}")) { return token; }
		if (text.startsWith("Unsupported captured effect")) { return "UNSUPPORTED_EFFECT"; }
		if (text.startsWith("Scalar training needs isolated")) { return "UNSUPPORTED_SCALAR_ACTOR_OR_TARGET"; }
		return "UNSUPPORTED_STOCK_MECHANICS";
	}
}
