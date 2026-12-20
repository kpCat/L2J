package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.TreeMap;

import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Action;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Result;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Limits;

/** Allocates matched native lessons from durable, independent opening and rollout evidence. */
final class AcademyObjectivePlan
{
	enum Phase
	{
		FIT, QUALIFICATION, BLIND_EFFECT, BLIND_CHOICE, PREVIOUS_EFFECT, PREVIOUS_CHOICE;

		boolean blind() { return this == BLIND_EFFECT || this == BLIND_CHOICE || this == PREVIOUS_EFFECT || this == PREVIOUS_CHOICE; }
		boolean policyEvaluation() { return this == BLIND_CHOICE || this == PREVIOUS_CHOICE; }
	}

	record Objective(String id, String effect, int first, int second, int level, List<Integer> professions, int distance,
		int lastLevel, int firstRank, int secondRank, WeaponType weaponFamily, boolean effectFromFirst)
	{
		Objective(String id, String effect, int first, int second, int level, List<Integer> professions, int distance)
		{
			this(id, effect, first, second, level, professions, distance, level + 2, -1, -1, null, true);
		}

		boolean support() { return effect.equals("HEAL") || effect.equals("BUFF"); }
		boolean component() { return id.startsWith("n") && id.indexOf('_') > 1; }
		int ordinal() { return component() ? Integer.parseInt(id.substring(1, id.indexOf('_'))) : -1; }
		String selector() { final int at = id.indexOf('~'); return at < 0 ? "" : id.substring(at + 1); }
		boolean transfersMp() { return selector().equals(MP_RESIDUAL_SELECTOR); }
		String fixturePin()
		{
			final int at = id.indexOf('^');
			return at < 0 ? "" : id.substring(at + 1, at + 65);
		}
		String blindFixturePin()
		{
			final int at = id.lastIndexOf('^');
			return at != id.indexOf('^') ? id.substring(at + 1, at + 65) : "";
		}
		String fixturePin(Phase phase)
		{
			final String blind = blindFixturePin();
			return phase != null && phase.blind() && !blind.isEmpty() ? blind : fixturePin();
		}
		String linkedSource()
		{
			final int at = id.indexOf('!');
			if (at < 0) { return ""; }
			return id.substring(at + 1, suffixStart());
		}
		int itemId()
		{
			final int index = id.indexOf('+');
			if (index < 0) { return 0; }
			return Integer.parseInt(id.substring(index + 1, suffixStart()));
		}
		private int suffixStart()
		{
			final int fixture = id.indexOf('^'), selector = id.indexOf('~');
			return fixture >= 0 ? fixture : selector >= 0 ? selector : id.length();
		}
		boolean matchesFixture(AcademyCampaign.Recipe recipe)
		{
			return recipe.setup() != null && recipe.leftClasses().length == leftSize()
				&& recipe.rightClasses().length + recipe.npcCount() == rightSize() && (domain() == 'p') == recipe.setup().npcs().isEmpty()
				&& matchesEncounter(recipe.setup().encounter()) && professions.contains(recipe.leftClasses()[0])
				&& (AcademySeedInfinity068.template(recipe.setup().encounter()) == 0 || itemId() > 0
					|| recipe.setup().npcCast() != null && recipe.setup().npcCast().id() == first && recipe.setup().npcCast().rank() == firstRank)
				&& (AcademyPailakaSupport068.template(recipe.setup().encounter()) == 0
					|| recipe.setup().npcCast() != null && recipe.setup().npcCast().id() == first && recipe.setup().npcCast().rank() == firstRank)
				&& (recipe.setup().raidFocusSlot() < 0 || domain() == 't' && product() == AcademyKnowledge.Product.GROUP && !support())
				&& (!recipe.setup().pairedRaidRecovery() || domain() == 't' && component() && single()
					&& first == org.l2jmobius.gameserver.model.actor.instance.RaidPairRecovery.ARISING && firstRank == 1
					&& secondRank == 1 && linkedSource().isEmpty() && itemId() == 0)
				&& recipe.level() >= level && recipe.level() <= lastLevel;
		}
		boolean matchesTransfer(AcademyCampaign.Recipe fit, AcademyCampaign.Recipe blind)
		{
			if (!matchesFixture(fit) || !matchesFixture(blind) || fit.fixtureSeed() != blind.fixtureSeed()
				|| !fit.arena().equals(blind.arena()) || !java.util.Arrays.equals(fit.leftClasses(), blind.leftClasses()))
			{ return false; }
			final var a = fit.setup();
			final var b = blind.setup();
			if (!a.left().equals(b.left()) || !a.statuses().equals(b.statuses())
				|| a.npcs().getFirst().id() == b.npcs().getFirst().id()
				|| !a.npcs().stream().map(AcademyScenarioSpec.Npc::level).toList()
					.equals(b.npcs().stream().map(AcademyScenarioSpec.Npc::level).toList())
				|| a.npcs().getFirst().hpPermille() != b.npcs().getFirst().hpPermille())
			{ return false; }
			if (domain() == 't') { return a.raidFocusSlot() == 0 && b.raidFocusSlot() == 0; }
			return domain() == 'o' && a.encounter().equals("ordinary") && b.encounter().equals("ordinary")
				&& a.npcCast() == null && b.npcCast() == null
				&& AcademyEncounterProfiles068.farmTransfer(a.npcs(), b.npcs());
		}
		boolean transferShape()
		{
			if (support()) { return false; }
			if (domain() == 't') { return product() == AcademyKnowledge.Product.GROUP && leftSize() >= AcademyScenarioSpec.MIN_RAID_PARTY; }
			return domain() == 'o' && (leftSize() == 1 ? product() == AcademyKnowledge.Product.CHOICE : product() == AcademyKnowledge.Product.GROUP);
		}
		Objective named(String name)
		{
			return new Objective(name, effect, first, second, level, professions, distance, lastLevel, firstRank, secondRank, weaponFamily, effectFromFirst);
		}
		AcademyKnowledge.Product product()
		{
			return switch (id.charAt(0))
			{
				case 's' -> AcademyKnowledge.Product.SEQUENCE;
				case 'g' -> AcademyKnowledge.Product.GROUP;
				case 'c' -> AcademyKnowledge.Product.CHOICE;
				default -> AcademyKnowledge.Product.EFFECT;
			};
		}
		boolean trajectory() { return product() == AcademyKnowledge.Product.SEQUENCE || product() == AcademyKnowledge.Product.GROUP; }
		boolean adaptive() { return component() || "ecsg".indexOf(id.charAt(0)) >= 0 && id.contains("_"); }
		char domain() { final int at = id.indexOf('@'); return at < 0 ? 'o' : id.charAt(at + 1); }
		int leftSize() { final int at = id.indexOf('@'); return at < 0 ? support() || product() == AcademyKnowledge.Product.GROUP || component() ? 2 : 1 : id.charAt(at + 2) - '0'; }
		int rightSize() { final int at = id.indexOf('@'); return at < 0 ? 1 : id.charAt(at + 3) - '0'; }
		String encounter()
		{
			return switch (domain())
			{
				case 'r' -> "red";
				case 'b' -> "blue";
				case 't' -> "raid:stock";
				default -> "ordinary";
			};
		}

		boolean matchesEncounter(String fixture)
		{
			if (fixture.equals(AcademyGroundMount068.ENCOUNTER))
			{ return domain() == 'o' && component() && first == 0 && second == 0 && itemId() == 0 && linkedSource().isEmpty(); }
			final var flight = AcademyGraciaCombat068.form(fixture);
			if (flight != null)
			{
				final var rank = org.l2jmobius.gameserver.data.xml.SkillData.getInstance().getExactSkill(first, firstRank);
				return domain() == (AcademyGraciaCombat068.pvp(fixture) ? 'p' : 'o') && component() && itemId() == 0 && linkedSource().isEmpty()
					&& single() && firstRank == secondRank && flight.supplies(rank)
					&& (!AcademyGraciaCombat068.CONTROL.equals(fixture) || first == AcademyGraciaCombat068.SKY_CLUTCH);
			}
			final int seedTemplate = AcademySeedInfinity068.template(fixture);
			final int effectZone = AcademyZoneEfficacy068.zone(fixture);
			final var hazard = AcademyFixedZone068.source(fixture);
			final int silenosSpear = AcademyPailakaSilenos068.spear(fixture);
			final var paganGate = AcademyPaganKeys068.gate(fixture);
			final var chamber = AcademyChamberTreasure068.stage(fixture);
			if (AcademyPailakaPowderKeg068.template(fixture) > 0)
			{
				return domain() == 'o' && component() && single() && itemId() == 0 && linkedSource().isEmpty()
					&& first == org.l2jmobius.gameserver.model.actor.PailakaPowderKeg.BOOM && firstRank == 1 && secondRank == 1;
			}
			if (chamber != null)
			{
				final var skill = chamber.rank();
				return domain() == 'o' && component() && single() && itemId() == 0 && linkedSource().isEmpty()
					&& skill != null && first == skill.getId() && firstRank == skill.getLevel() && secondRank == firstRank;
			}
			if (AcademyPailakaDragon068.template(fixture) > 0)
			{
				final var skill = AcademyPailakaDragon068.rank(fixture);
				return domain() == 'o' && component() && single() && itemId() == 0 && linkedSource().isEmpty()
					&& skill != null && first == skill.getId() && firstRank == 1 && secondRank == 1;
			}
			if (paganGate != null)
			{
				return domain() == 'o' && component() && single() && firstRank == 1 && secondRank == 1 && linkedSource().isEmpty()
					&& (paganGate.skill() == first && paganGate.item() == itemId()
						|| paganGate.disciples() && first == AcademyPaganKeys068.EINHASAD_STRIKE && itemId() == 0);
			}
			if (AcademyChestUnlock068.isEncounter(fixture) || AcademyDoorUnlock068.isEncounter(fixture))
			{
				return domain() == 'o' && component() && single() && firstRank == secondRank && itemId() == 0 && linkedSource().isEmpty()
					&& AcademyChestUnlock068.supports(first, firstRank);
			}
			if (AcademySwampNpcZone068.isEncounter(fixture))
			{
				return domain() == 'o' && component() && single() && itemId() == 0 && linkedSource().isEmpty()
					&& AcademySwampNpcZone068.supplies(first, firstRank);
			}
			if (silenosSpear > 0)
			{
				return domain() == 'o' && component() && single() && itemId() == 0 && linkedSource().isEmpty()
					&& first == AcademyPailakaSilenos068.STORM && firstRank == AcademyPailakaSilenos068.stormRank(silenosSpear);
			}
			if (hazard != null)
			{
				return domain() == 'o' && component() && single() && itemId() == 0 && linkedSource().isEmpty()
					&& hazard.skill() == first && hazard.rank() == firstRank;
			}
			if (effectZone > 0)
			{
				return domain() == 'o' && component() && single() && itemId() == 0 && linkedSource().isEmpty()
					&& org.l2jmobius.gameserver.model.zone.type.SeedOfAnnihilationEfficacy.supplies(effectZone, first, firstRank);
			}
			if (AcademyBeastFeeding068.isEncounter(fixture))
			{
				return domain() == 'o' && component() && single()
					&& org.l2jmobius.gameserver.model.actor.BeastFarmSpice.matches(itemId(), first, firstRank);
			}
			return encounter().equals(fixture) || domain() == 'o' && component() && seedTemplate > 0
				&& (AcademySeedInfinity068.admits(seedTemplate, itemId(), first, firstRank)
					|| itemId() == 0 && single() && org.l2jmobius.gameserver.model.actor.SeedInfinityWorms.ranks(first).contains(firstRank))
				|| domain() == 'o' && component() && itemId() == 0 && single()
					&& AcademyPailakaSupport068.template(fixture) > 0 && AcademyPailakaSupport068.rank(first, firstRank);
		}
		boolean single() { return first == second; }
		int arm(boolean baseline) { return baseline ? first : second; }
		boolean firstArm(Phase phase, boolean baseline) { return phase == Phase.BLIND_EFFECT ? effectFromFirst : baseline; }
	}

	private static final Map<String, Objective> CATALOG = Map.of(
		"heal", new Objective("heal", "HEAL", 1011, 1015, 14, List.of(10, 25, 38), 42),
		"melee", new Objective("melee", "BASIC", 0, 3, 5, List.of(0, 18, 31), 22),
		"magic", new Objective("magic", "BASIC", 0, 1177, 7, List.of(10, 25, 38), 36),
		"ranged", new Objective("ranged", "BASIC", 0, 19, 40, List.of(9, 24, 37), 300));
	private static final String MP_RESIDUAL_SELECTOR = componentSelector(AcademyKnowledge.MP_RESIDUAL);
	private static final int SAMPLES = 8;
	private static final int PHASE_ATTEMPTS = 16;
	private static final int STOCK_ATTEMPTS = 256;
	private static final int BLIND_ATTEMPTS = 5;
	private static final int BLIND_SAMPLES = 3;
	private static final double CHOICE_MARGIN = .025;

	static boolean supported(String id, boolean curriculum)
	{
		if (!curriculum) { return CATALOG.containsKey(id); }
		try { return decode(id) != null; }
		catch (IllegalArgumentException invalid) { return false; }
	}

	static Objective objective(Limits limits, int index)
	{
		final String id = limits.objectives().get(index);
		return limits.curriculum() ? decode(id) : CATALOG.get(id);
	}

	static Objective objective(Limits limits, Job job)
	{
		if (limits.adaptive() != !job.objectiveId().isEmpty()) { throw new IllegalArgumentException("ACADEMY_RESERVED_OBJECTIVE"); }
		final Objective objective = limits.adaptive() ? decode(job.objectiveId()) : objective(limits, job.stratum());
		final boolean exact = !objective.fixturePin().isEmpty();
		if (exact != (job.recipe().setup() != null) || exact && (!limits.coverage() || !objective.matchesFixture(job.recipe())
			|| !objective.fixturePin(job.phase()).equals(Job.fixturePin(Job.schedule(job.recipe(), 0, 1, false,
				job.phase().blind() && objective.transfersMp())))))
		{ throw new IllegalArgumentException("ACADEMY_RESERVED_EXACT_FIXTURE"); }
		return objective;
	}

	static Objective decode(String id)
	{
		final int selector = id.indexOf('~');
		if (selector >= 0)
		{
			if (!id.substring(selector + 1).matches("[a-f0-9]{64}")) { throw new IllegalArgumentException("ACADEMY_COMPONENT_SELECTOR"); }
			final var root = decode(id.substring(0, selector));
			if (!root.component() || root.id().indexOf('@') < 0) { throw new IllegalArgumentException("ACADEMY_COMPONENT_PARENT"); }
			return root.named(id);
		}
		final int fixture = id.indexOf('^');
		if (fixture >= 0)
		{
			final var pins = id.substring(fixture + 1).split("\\^", -1);
			if (pins.length > 2 || !java.util.Arrays.stream(pins).allMatch(pin -> pin.matches("[a-f0-9]{64}")))
			{ throw new IllegalArgumentException("ACADEMY_OBJECTIVE_FIXTURE_PIN"); }
			final var base = decode(id.substring(0, fixture));
			if (!base.adaptive() || base.id().indexOf('@') < 0) { throw new IllegalArgumentException("ACADEMY_OBJECTIVE_FIXTURE_DOMAIN"); }
			if (pins.length == 2 && (pins[0].equals(pins[1]) || !base.transferShape()))
			{ throw new IllegalArgumentException("ACADEMY_OBJECTIVE_ENCOUNTER_TRANSFER"); }
			return base.named(id);
		}
		final int item = id.indexOf('+');
		if (item >= 0)
		{
			if (!id.substring(item + 1).matches("[1-9][0-9]{0,8}")) { throw new IllegalArgumentException("ACADEMY_ITEM_SOURCE"); }
			final var base = decode(id.substring(0, item));
			if (!base.component() || base.first() <= 0 || base.id().indexOf('@') < 0 || !base.linkedSource().isEmpty()) { throw new IllegalArgumentException("ACADEMY_ITEM_PARENT"); }
			return base.named(id);
		}
		final int linked = id.indexOf('!');
		if (linked >= 0)
		{
			if (!id.substring(linked + 1).matches("p[1-9][0-9]{0,8}|s[1-9][0-9]{0,5}:[1-9][0-9]{0,3}"))
			{ throw new IllegalArgumentException("ACADEMY_LINKED_SOURCE"); }
			final var base = decode(id.substring(0, linked));
			if (!base.component() || !base.single() || base.id().indexOf('@') < 0 || !base.linkedSource().isEmpty() || base.itemId() != 0)
			{ throw new IllegalArgumentException("ACADEMY_LINKED_PARENT"); }
			return base.named(id);
		}
		final int at = id.indexOf('@');
		if (at >= 0)
		{
			if (!id.substring(at).matches("@(?:[porb][1-9]|t[6-9])[1-9]")) { throw new IllegalArgumentException("ACADEMY_SCENE_LAYOUT"); }
			final var base = decode(id.substring(0, at));
			if (!base.adaptive() || id.charAt(at + 2) == '1' && base.product() == AcademyKnowledge.Product.GROUP)
			{ throw new IllegalArgumentException("ACADEMY_SCENE_LAYOUT"); }
			return base.named(id);
		}
		if (!id.matches("(?:(?:[ecsg])?[bhpm]|[csg]x|c[au]|n(?:-1|0|[1-9][0-9]{0,2}))_[0-9]{1,3}_[0-9]{1,2}_[0-9]{1,2}_[0-9]{1,6}_[0-9]{1,4}_[0-9]{1,6}_[0-9]{1,4}_[0-9]{1,3}_[a-z_]{2,20}"))
		{ throw new IllegalArgumentException("ACADEMY_CURRICULUM_OBJECTIVE"); }
		final String[] f = id.split("_", 10);
		final int clazz = Integer.parseInt(f[1]), min = Integer.parseInt(f[2]), max = Integer.parseInt(f[3]);
		final int effectId = Integer.parseInt(f[4]), effectRank = Integer.parseInt(f[5]);
		final int otherId = Integer.parseInt(f[6]), otherRank = Integer.parseInt(f[7]), distance = Integer.parseInt(f[8]);
		final var family = WeaponType.valueOf(f[9].toUpperCase(Locale.ROOT));
		final String effect = f[0].startsWith("n") ? "COMPONENT" : switch (f[0].charAt(f[0].length() - 1))
		{ case 'b' -> "BASIC"; case 'h' -> "HEAL"; case 'p' -> "P_DAMAGE"; case 'a' -> "AGGRO"; case 'u' -> "BUFF"; case 'x' -> "CONTROL"; default -> "M_DAMAGE"; };
		if (min < 1 || max < min || max > 85 || distance < 1 || distance > 300 || (effectId == 0) != (effectRank == 0)
			|| (otherId == 0) != (otherRank == 0) || (effectId == 0) != (effect.equals("BASIC") || f[0].equals("n-1") && otherId == 0)
			|| effectId == otherId && effectRank != otherRank || effect.equals("HEAL") && otherId == 0
			|| !id.equals(id(f[0], clazz, min, max, effectId, effectRank, otherId, otherRank, distance, family)))
		{ throw new IllegalArgumentException("ACADEMY_CURRICULUM_OBJECTIVE"); }
		final boolean first = effectId <= otherId;
		return new Objective(id, effect, Math.min(effectId, otherId), Math.max(effectId, otherId), min, List.of(clazz), distance,
			max, first ? effectRank : otherRank, first ? otherRank : effectRank, family, first);
	}

	static String componentSelector(String suffix) { return PhantomCombatScenarioGenerator.digest(suffix); }

	static String id(String mechanic, int clazz, int min, int max, int skill, int rank, int alternative, int alternativeRank,
		int distance, WeaponType family)
	{
		return mechanic + "_" + clazz + "_" + min + "_" + max + "_" + skill + "_" + rank + "_" + alternative + "_" + alternativeRank
			+ "_" + distance + "_" + family.name().toLowerCase(Locale.ROOT);
	}

	private record Effect(int block, Action action) { }

	private static final class Samples
	{
		final Map<String, List<Effect>> effects = new TreeMap<>();
		final Map<String, List<Double>> choices = new TreeMap<>();
		int attempts, unmodeledEffects;

		void effect(int block, Action action)
		{
			effects.computeIfAbsent(action.mechanic() + "\t" + action.context(), ignored -> new ArrayList<>()).add(new Effect(block, action));
		}

		static <T> String mostObserved(Map<String, List<T>> samples)
		{
			return samples.entrySet().stream().max(Comparator.comparingInt(entry -> entry.getValue().size()))
				.map(Map.Entry::getKey).orElse("");
		}
	}

	private static final class Progress
	{
		final Samples fit = new Samples();
		final Samples qualification = new Samples();
		final Map<String, Integer> refusals = new TreeMap<>();
		Phase phase = Phase.FIT;
		String effect = "", choice = "", terminal;
		Result first;
		int blindEffectAttempts, blindChoiceAttempts, blindComparisons, blindEffects;
		List<String> rows = List.of();

		Samples current() { return phase == Phase.FIT ? fit : qualification; }
		int attempts()
		{
			return switch (phase) { case BLIND_EFFECT -> blindEffectAttempts; case BLIND_CHOICE -> blindChoiceAttempts; default -> current().attempts; };
		}
		int effectCount() { return get(current().effects, phase == Phase.FIT ? Samples.mostObserved(fit.effects) : effect).size(); }
		int choiceCount() { return get(current().choices, phase == Phase.FIT ? Samples.mostObserved(fit.choices) : choice).size(); }
		int deficiency()
		{
			if (phase.blind()) { return BLIND_SAMPLES - (phase == Phase.BLIND_EFFECT ? blindEffects : blindComparisons); }
			return Math.max(0, SAMPLES - effectCount()) + Math.max(0, SAMPLES - choiceCount());
		}
	}

	private final Limits limits;
	private final List<Progress> progress;
	private final AcademyAdaptivePlanner adaptive;

	AcademyObjectivePlan(Limits limits)
	{
		this(limits, limits.objectives());
	}

	AcademyObjectivePlan(Limits limits, List<String> frontier)
	{
		this(limits, frontier, null);
	}

	AcademyObjectivePlan(Limits limits, List<String> frontier, AcademyKnowledge previous)
	{
		this(limits, frontier, previous, java.util.Set.of());
	}

	AcademyObjectivePlan(Limits limits, List<String> frontier, AcademyKnowledge previous, java.util.Set<String> closed)
	{
		this(limits, frontier, previous, closed, Map.of());
	}

	AcademyObjectivePlan(Limits limits, List<String> frontier, AcademyKnowledge previous, java.util.Set<String> closed,
		Map<String, AcademyCampaign.Recipe> fixtures)
	{
		this.limits = limits;
		adaptive = limits.adaptive() ? new AcademyAdaptivePlanner(limits, frontier, previous, closed, fixtures) : null;
		progress = adaptive == null ? limits.objectives().stream().map(_ -> new Progress()).toList() : List.of();
	}

	int objectiveCount() { return adaptive == null ? progress.size() : adaptive.objectiveCount(); }
	boolean hasOpenAdaptiveProducts() { return adaptive != null && adaptive.hasOpen(); }
	void bindExactDebit(AcademyStockDebit071.Rules rules) { adaptive.bindExactDebit(rules); }
	void bindHitFamilies(AcademyHitFamilyFit072 families) { adaptive.bindHitFamilies(families); }
	void bindFamilyTransfer() { adaptive.bindFamilyTransfer(); }
	void bindPreFit(java.nio.file.Path bank, String pass) throws java.io.IOException { adaptive.bindPreFit(bank, pass); }
	void enableQualificationFutility() { adaptive.enableQualificationFutility(); }
	void enableStageBounds() { adaptive.enableStageBounds(); }
	void enableFitDiscovery() { adaptive.enableFitDiscovery(); }
	void enableQualifiedMpReuse() { adaptive.enableQualifiedMpReuse(); }
	void enableFirstArmScreen() { adaptive.enableFirstArmScreen(); }
	void enableGroupPairs() { adaptive.enableGroupPairs(); }
	void enableJointPreFit() { adaptive.enableJointPreFit(); }
	void restoreContinuation(Map<String, AcademyContinuation.State> states, String manifest, String baseline) throws java.io.IOException
	{ adaptive.restore(states, manifest, baseline); }
	Map<String, AcademyContinuation.State> checkpoint() { return adaptive.checkpoint(); }
	AcademyFitHistory currentFit() { return adaptive.currentFit; }
	java.util.Set<String> verifiedObjectives() { return adaptive == null ? java.util.Set.of() : adaptive.verifiedObjectives(); }
	List<AcademyRepository.Witness> witnesses() { return adaptive.witnesses(); }
	java.util.Set<String> discoveredObjectives() { return adaptive.discoveredObjectives(); }
	java.util.Set<String> verifiedTransfers() { return adaptive.verifiedTransfers(); }
	static boolean forBlind(String row, Phase phase)
	{
		final boolean policy = row.startsWith("CHOICE\t") || row.startsWith("SEQUENCE\t") || row.startsWith("GROUP\t");
		return policy == phase.policyEvaluation();
	}

	String state(int index)
	{
		if (adaptive != null) { return adaptive.state(index); }
		final Progress current = progress.get(index);
		return current.terminal == null ? "RUNNING" : current.terminal;
	}

	List<Job> next(int cursor, int slots)
	{
		if (adaptive != null) { return adaptive.next(cursor, slots); }
		final int remaining = limits.episodes() - cursor;
		final var ordered = new ArrayList<Integer>();
		for (int i = 0; i < progress.size(); i++)
		{
			if (state(i).equals("RUNNING")) { ordered.add(i); }
		}
		// Finish any already opened pair. Prefer nearing usable evidence, with an attempt penalty for weak yields.
		ordered.sort(Comparator.comparingInt((Integer i) -> progress.get(i).first == null ? 1 : 0)
			.thenComparingInt(i -> progress.get(i).deficiency() + 2 * progress.get(i).attempts())
			.thenComparingInt(i -> progress.get(i).attempts()));
		final var wave = new ArrayList<Job>();
		for (int i : ordered)
		{
			final Progress current = progress.get(i);
			final int free = Math.min(remaining, slots) - wave.size();
			if (free <= 0) { break; }
			final boolean single = objective(limits, i).single();
			if (current.first != null) { wave.add(job(cursor + wave.size(), i, false)); }
			else if (single || current.phase.blind() || remaining - wave.size() >= 2)
			{
				wave.add(job(cursor + wave.size(), i, true));
				if (free >= 2 && !single && !current.phase.blind()) { wave.add(job(cursor + wave.size(), i, false)); }
			}
		}
		return List.copyOf(wave);
	}

	private Job job(int index, int objectiveIndex, boolean first)
	{
		final Progress current = progress.get(objectiveIndex);
		final Phase phase = current.phase;
		final int attempt = current.attempts();
		final Objective objective = objective(limits, objectiveIndex);
		final long stream = (((long) objectiveIndex) << 32) | ((long) phase.ordinal() << 24) | attempt;
		final long seed = new SplittableRandom(limits.seed() ^ stream).nextLong();
		final int variant = attempt + phase.ordinal();
		final int actor = objective.professions().get(variant % objective.professions().size());
		final int[] allies = objective.support() ? new int[] { actor, List.of(0, 18, 31, 44, 53).get(variant % 5) } : new int[] { actor };
		final int level = objective.level() + variant % (objective.lastLevel() - objective.level() + 1);
		final var arena = limits.arenas().get(variant % limits.arenas().size());
		// Keep the gear/charge hypothesis coherent while the stock selection varies items within the preset.
		final String loadout = limits.loadouts().contains("good") ? "good" : limits.loadouts().getFirst();
		final var recipe = new AcademyCampaign.Recipe(arena, allies, new int[0], level, 1, seed, loadout,
			limits.seconds(), phase != Phase.FIT);
		return new Job(index, objectiveIndex, attempt, first, recipe, phase);
	}

	void accept(Job job, Result result)
	{ accept(job, result, null); }

	void accept(Job job, Result result, String resultPin)
	{
		if (adaptive != null)
		{
			if (resultPin == null) { adaptive.accept(job, result); }
			else { adaptive.accept(job, result, resultPin); }
			return;
		}
		final int index = job.stratum();
		if (index < 0 || index >= progress.size() || !state(index).equals("RUNNING"))
		{ throw new IllegalStateException("ACADEMY_OBJECTIVE_TERMINAL"); }
		final Progress current = progress.get(index);
		if (!job(job.index(), index, current.first == null).encode().equals(job.encode()))
		{ throw new IllegalStateException("ACADEMY_OBJECTIVE_PLAN_DRIFT"); }
		final Objective objective = objective(limits, index);
		if (result.opening() != null)
		{
			final int skill = result.opening().skillId();
			if (job.phase() == Phase.BLIND_CHOICE ? skill != objective.first() && skill != objective.second()
				: skill != objective.arm(objective.firstArm(job.phase(), job.baseline())))
			{ throw new IllegalStateException("ACADEMY_OBJECTIVE_ALTERNATIVE_DRIFT"); }
			if (!settled(result)) { current.refusals.merge("UNSETTLED_LEGAL_OPENING", 1, Integer::sum); }
			else
			{
				final Action action = result.actions().get(result.opening().receiptIndex());
				if (action.reason().equals("native-cast-pool-write") && action.opportunity() == 0)
				{ current.refusals.merge("DIRECT_SCALAR_UNSUPPORTED", 1, Integer::sum); }
			}
		}
		else
		{
			final String reason = result.outcome().startsWith("ABORTED_") || result.outcome().startsWith("UNSUPPORTED_")
				? result.outcome() : "UNSETTLED_OPENING";
			current.refusals.merge(reason, 1, Integer::sum);
		}
		if (current.phase.blind())
		{
			if (current.phase == Phase.BLIND_EFFECT)
			{
				current.blindEffectAttempts++;
				if (settled(result) && (!limits.curriculum() || eligibleChoice(result)))
				{
					final Action action = result.actions().get(result.opening().receiptIndex());
					if (result.opening().effectConsulted() && action.opportunity() > 0
						&& current.effect.equals(action.mechanic() + "\t" + action.context())) { current.blindEffects++; }
				}
				if (current.blindEffects >= BLIND_SAMPLES || current.blindEffectAttempts >= BLIND_ATTEMPTS)
				{
					if (hasChoice(current)) { current.phase = Phase.BLIND_CHOICE; }
					else { current.terminal = current.blindEffects >= BLIND_SAMPLES ? "BLIND_VERIFIED" : "BLIND_INSUFFICIENT"; }
				}
			}
			else
			{
				current.blindChoiceAttempts++;
				if (settled(result) && (!limits.curriculum() || eligibleChoice(result))
					&& result.opening().compared() && result.opening().relation().equals(current.choice))
				{ current.blindComparisons++; }
				if (current.blindComparisons >= BLIND_SAMPLES)
				{ current.terminal = current.blindEffectAttempts == 0 || current.blindEffects >= BLIND_SAMPLES ? "BLIND_VERIFIED" : "BLIND_INSUFFICIENT"; }
				else if (current.blindChoiceAttempts >= BLIND_ATTEMPTS) { current.terminal = "BLIND_INSUFFICIENT"; }
			}
			return;
		}
		if (job.baseline() && !objective.single()) { current.first = result; return; }

		final Samples phase = current.current();
		final Result first = current.first;
		current.first = null;
		phase.attempts++;
		final Result effect = objective.single() || !objective.effectFromFirst() ? result : first;
		if (settled(effect) && (!limits.curriculum() || eligibleChoice(effect)))
		{
			final Action action = effect.actions().get(effect.opening().receiptIndex());
			if (action.mechanic().equals(objective.effect()))
			{
				final boolean modeled = AcademyKnowledge.publishable(action.mechanic(), action.context());
				if (action.opportunity() > 0 && modeled) { phase.effect(job.index(), action); }
				else if (!modeled || action.reason().equals("native-cast-pool-write")) { phase.unmodeledEffects++; }
			}
		}
		if (first != null && first.opening() != null && result.opening() != null && !first.outcome().equals("EVENT_BUDGET") && !result.outcome().equals("EVENT_BUDGET")
			&& (!limits.curriculum() || eligibleChoice(first) && eligibleChoice(result))
			&& !first.opening().relation().isEmpty()
			&& first.opening().initial().equals(result.opening().initial())
			&& first.opening().relation().equals(result.opening().relation()))
		{
			phase.choices.computeIfAbsent(first.opening().relation(), ignored -> new ArrayList<>())
				.add(score(result, objective.support()) - score(first, objective.support()));
		}
		else if (first != null && first.opening() != null && result.opening() != null)
		{ current.refusals.merge("MISMATCHED_INITIAL_CONTEXT", 1, Integer::sum); }
		advance(current, limits.deadlineSeconds() >= 86_400 && !limits.curriculum(), objective.single(), limits.curriculum());
	}

	private static boolean settled(Result result) { return result.opening() != null && result.opening().receiptIndex() >= 0; }
	private static boolean eligibleChoice(Result result)
	{
		return settled(result) && !result.outcome().startsWith("ABORTED_") && !result.outcome().startsWith("UNSUPPORTED_");
	}
	private static boolean hasChoice(Progress current) { return current.rows.stream().anyMatch(row -> row.startsWith("CHOICE\t")); }

	private static void advance(Progress current, boolean stockBudget, boolean effectOnly, boolean curriculum)
	{
		final boolean fit = current.phase == Phase.FIT;
		final var activeChoices = get(current.current().choices, fit ? Samples.mostObserved(current.fit.choices) : current.choice);
		final int choiceFloor = fit ? preference(activeChoices) == 0 ? PHASE_ATTEMPTS : SAMPLES
			: equivalent(get(current.fit.choices, current.choice)) ? PHASE_ATTEMPTS : SAMPLES;
		final var effects = get(current.current().effects, fit ? Samples.mostObserved(current.fit.effects) : current.effect);
		final int attempts = current.current().attempts;
		// The 063 equivalence bound can require over 200 independent effects. A long course may
		// continue for an observed productive stock hypothesis, with the same floor and bound.
		if (stockBudget && attempts < STOCK_ATTEMPTS && effects.size() >= Math.max(2, attempts / 4)
			&& AcademyCampaignLearning.unresolvedStockEquivalence(effects.stream().map(Effect::action).toList()))
		{ return; }
		final boolean observedWithoutScalar = curriculum && fit && !effectOnly && effects.isEmpty()
			&& current.fit.unmodeledEffects >= SAMPLES;
		final boolean enough = (current.effectCount() >= SAMPLES || observedWithoutScalar || !fit && current.effect.isEmpty())
			&& (effectOnly || activeChoices.size() >= choiceFloor || !fit && current.choice.isEmpty());
		if (!enough && attempts < PHASE_ATTEMPTS) { return; }
		if (current.phase == Phase.FIT)
		{
			current.effect = current.effectCount() >= SAMPLES ? Samples.mostObserved(current.fit.effects) : "";
			current.choice = preference(activeChoices) != 0 || equivalent(activeChoices) ? Samples.mostObserved(current.fit.choices) : "";
			if (current.effect.isEmpty() && current.choice.isEmpty())
			{
				current.terminal = current.fit.effects.isEmpty() && current.fit.choices.isEmpty() ? "UNSUPPORTED" : "INSUFFICIENT_FIT";
				return;
			}
			current.phase = Phase.QUALIFICATION;
			return;
		}
		final var effectFit = get(current.fit.effects, current.effect);
		final var effectQual = get(current.qualification.effects, current.effect);
		final var choiceFit = get(current.fit.choices, current.choice);
		final var choiceQual = get(current.qualification.choices, current.choice);
		final var rows = new ArrayList<String>();
		if (effectFit.size() >= SAMPLES && effectQual.size() >= SAMPLES)
		{
			final var learner = new AcademyCampaignLearning();
			effectFit.forEach(e -> learner.observeEffect(e.block(), false, e.action()));
			effectQual.forEach(e -> learner.observeEffect(e.block(), true, e.action()));
			rows.addAll(learner.rows());
		}
		if (choiceFit.size() >= SAMPLES && choiceQual.size() >= SAMPLES)
		{
			final int fitted = preference(choiceFit);
			final int held = preference(choiceQual);
			if (fitted != 0 && fitted == held || equivalent(choiceFit) && equivalent(choiceQual))
			{
				final int count = fitted == 0 ? PHASE_ATTEMPTS : SAMPLES;
				rows.add("CHOICE\t" + current.choice + "\t" + fitted + "\t" + count + "\t" + count);
			}
		}
		current.rows = List.copyOf(rows);
		if (rows.isEmpty()) { current.terminal = "QUALIFICATION_INCONCLUSIVE"; }
		else { current.phase = rows.stream().allMatch(row -> row.startsWith("CHOICE\t")) ? Phase.BLIND_CHOICE : Phase.BLIND_EFFECT; }
	}

	private static <T> List<T> get(Map<String, List<T>> map, String key) { return map.getOrDefault(key, List.of()); }

	/** Require a two-sided exact sign test past the practical margin in each independent partition. */
	private static int preference(List<Double> samples)
	{
		if (samples.size() < SAMPLES) { return 0; }
		final var trial = samples.subList(0, SAMPLES);
		final int plus = (int) trial.stream().filter(value -> value > CHOICE_MARGIN).count();
		final int minus = (int) trial.stream().filter(value -> value < -CHOICE_MARGIN).count();
		final int extreme = Math.max(plus, minus);
		long term = 1, tail = 1;
		for (int i = 1; i <= SAMPLES - extreme; i++)
		{
			term = term * (SAMPLES - i + 1) / i;
			tail += term;
		}
		return 2d * tail / (1L << SAMPLES) <= .05 ? Integer.compare(plus, minus) : 0;
	}

	private static boolean equivalent(List<Double> samples)
	{
		// With zero material differences, bound their probability by the exact one-sided 95% binomial limit.
		return samples.size() >= PHASE_ATTEMPTS && 1 - Math.pow(.05, 1d / PHASE_ATTEMPTS) < .20
			&& samples.subList(0, PHASE_ATTEMPTS).stream().allMatch(value -> Math.abs(value) <= CHOICE_MARGIN);
	}

	static double score(Result result, boolean support)
	{
		return score(result.outcome(), result.elapsedMillis(), result.metrics(),
			settled(result) ? result.actions().get(result.opening().receiptIndex()) : null, support);
	}

	static double score(String outcome, long elapsedMillis, Map<String, Double> m, Action opening, boolean support)
	{
		final double objective = switch (outcome) { case "WIN" -> 1; case "LOSS" -> 0; default -> .5; };
		final double vitality = m.getOrDefault(support ? "lessonPatientVitality" : "leftVitalityFraction", 0d);
		final double enemy = m.getOrDefault("rightVitalityFraction", 1d);
		final double mp = m.getOrDefault("lessonRemainingMp", 0d);
		final double cost = Math.min(1, (m.getOrDefault("shotsConsumed", 0d) + m.getOrDefault("ammoConsumed", 0d)
			+ 2 * m.getOrDefault("potionsConsumed", 0d) + 2 * m.getOrDefault("materialsConsumed", 0d)) / 12);
		final double horizon = m.getOrDefault("lessonHorizonMs", 10_000d);
		final double time = objective == 1 ? Math.min(1, elapsedMillis / horizon) : 1;
		double usefulOpening = 0;
		if (opening != null)
		{
			final double remaining = Math.clamp(1 - opening.elapsedMillis() / horizon, 0d, 1d);
			usefulOpening = Math.min(1, opening.effective() / Math.max(1, m.getOrDefault("lessonOpeningNeed", 1d))) * remaining;
		}
		return .19 * objective + .26 * vitality + .13 * (1 - enemy) + .10 * mp + .05 * (1 - cost) + .07 * (1 - time)
			+ .20 * usefulOpening;
	}

	List<String> rows(int index) { return adaptive == null ? progress.get(index).rows : adaptive.rows(index); }
	List<String> frozenRows(Job job) { return adaptive == null ? rows(job.stratum()) : adaptive.frozenRows(job); }
	List<String> rows()
	{
		if (adaptive != null) { return adaptive.rows(); }
		final Map<String, String> unique = new TreeMap<>();
		final var conflicting = new java.util.HashSet<String>();
		for (Progress current : progress)
		{
			for (String row : current.rows)
			{
				final boolean verified = row.startsWith("CHOICE\t") ? current.blindComparisons >= BLIND_SAMPLES : current.blindEffects >= BLIND_SAMPLES;
				if (!verified) { continue; }
				final String key = row.substring(0, row.indexOf('\t', row.indexOf('\t') + 1));
				final String prior = unique.putIfAbsent(key, row);
				if (prior != null && !prior.equals(row)) { conflicting.add(key); }
			}
		}
		conflicting.forEach(unique::remove);
		return List.copyOf(unique.values());
	}

	void status(StringBuilder text, boolean ended)
	{
		if (adaptive != null) { adaptive.status(text, ended); return; }
		for (int i = 0; i < progress.size(); i++)
		{
			final Progress p = progress.get(i);
			final String key = "objective/" + objective(limits, i).id() + "/";
			text.append(key).append("state\t").append(p.terminal == null ? ended ? "BUDGET_INCONCLUSIVE" : p.phase : p.terminal).append('\n');
			text.append(key).append("fitAttempts\t").append(p.fit.attempts).append('\n');
			text.append(key).append("qualAttempts\t").append(p.qualification.attempts).append('\n');
			text.append(key).append("fitEffects\t").append(get(p.fit.effects, p.effect.isEmpty() ? Samples.mostObserved(p.fit.effects) : p.effect).size()).append('\n');
			text.append(key).append("fitUnmodeledEffects\t").append(p.fit.unmodeledEffects).append('\n');
			text.append(key).append("fitChoices\t").append(get(p.fit.choices, p.choice.isEmpty() ? Samples.mostObserved(p.fit.choices) : p.choice).size()).append('\n');
			text.append(key).append("qualEffects\t").append(get(p.qualification.effects, p.effect).size()).append('\n');
			text.append(key).append("qualChoices\t").append(get(p.qualification.choices, p.choice).size()).append('\n');
			text.append(key).append("blindEffectAttempts\t").append(p.blindEffectAttempts).append('\n');
			text.append(key).append("blindChoiceAttempts\t").append(p.blindChoiceAttempts).append('\n');
			text.append(key).append("blindComparisons\t").append(p.blindComparisons).append('\n');
			text.append(key).append("blindEffects\t").append(p.blindEffects).append('\n');
			p.refusals.forEach((reason, n) -> text.append(key).append("refusal/").append(reason).append('\t').append(n).append('\n'));
		}
	}
}
