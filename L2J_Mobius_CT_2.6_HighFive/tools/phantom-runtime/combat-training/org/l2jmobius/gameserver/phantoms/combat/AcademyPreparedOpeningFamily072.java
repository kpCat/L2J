package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.*;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.field;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.manifest;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.concurrent.TimeUnit;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.model.actor.AcademyImpact;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.conditions.ConditionGameTime;
import org.l2jmobius.gameserver.model.events.EventDispatcher;
import org.l2jmobius.gameserver.model.events.EventType;
import org.l2jmobius.gameserver.model.item.enums.ShotType;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.options.OptionSkillType;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicAttackModel.Forecast;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicAttackModel.FixedPools;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicAttackModel.OpeningComponent;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicAttackModel.PositiveHitBranches;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicAttackModel.Route;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.combat.AcademyOrdinaryGeometry.MeleeContact;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Augment;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Piece;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.AcademyEquipment066;
import org.l2jmobius.gameserver.phantoms.player.AcademyEquipment066.AugmentRoutes;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;
import org.l2jmobius.gameserver.taskmanagers.GameTimeTaskManager;

/** Share initial discovery after independently preparing the stock state of each original fixture. */
public final class AcademyPreparedOpeningFamily072
{
	private enum Mode
	{
		HENNA("ACADEMY_UNARMED_HENNA_OPENING/1", "henna"),
		AUGMENT("ACADEMY_AUGMENT_PROJECTED_OPENING/1", "augment"),
		COMPONENTS(AcademyBasicFixtureFamily072.COMPONENT_LAW, "components"),
		IMPACT(AcademyBasicFixtureFamily072.IMPACT_COMPONENT_LAW, "components"),
		STOCK(AcademyBasicFixtureFamily072.STOCK_CONTACT_LAW, "components"),
		SETTLEMENT(AcademyBasicFixtureFamily072.STOCK_SETTLEMENT_LAW, "components");

		final String law, name;
		Mode(String law, String name) { this.law = law; this.name = name; }
		boolean components() { return this == COMPONENTS || inspectReactions(); }
		boolean inspectReactions() { return this == IMPACT || stockContact(); }
		boolean stockContact() { return this == STOCK || this == SETTLEMENT; }
	}

	private enum Preparation { EXACT, HENNA, AUGMENT, EQUIPMENT, STOCK }
	private record Base(int profession, int level, String equipment) { }
	private record Candidate(Objective objective, Recipe recipe, Preparation type, List<Integer> dyes, Piece piece,
		MeleeContact primary, MeleeContact reverse)
	{
		String id() { return objective.id(); }
		Augment augment() { return piece == null ? null : piece.augment(); }
		String equipment()
		{
			return piece == null ? "" : new Piece(piece.id(), piece.enchant(), piece.attributes(), null, piece.mana()).encode();
		}
		String preparation(Mode mode)
		{
			if (mode.components()) { return "fixture:" + objective.fixturePin(); }
			final var aug = augment();
			return aug == null ? "henna:" + dyes.stream().map(String::valueOf).collect(Collectors.joining(","))
				: "augment:" + aug.stone() + ":" + aug.first() + ":" + aug.second();
		}
	}
	private record Projection(String context, String band, List<?> laws) { }
	private record Profile(String family, String forecast) { }
	private record Boundary(Candidate member, List<Forecast> laws, double expectedDamage) { }
	private record Pair(Boundary first, Boundary second) { }
	private static final Comparator<Boundary> BOUNDARY_ORDER = Comparator.comparingDouble(Boundary::expectedDamage)
		.thenComparing(boundary -> boundary.member().id());
	private static final class Group
	{
		final Projection projection;
		final List<Candidate> members = new ArrayList<>();
		final List<Forecast> commonLaws;
		Boundary leastDamage;
		Boundary mostDamage;

		Group(Projection projection, List<Forecast> commonLaws)
		{
			this.projection = projection;
			this.commonLaws = commonLaws;
		}

		void add(Candidate candidate, List<Forecast> laws)
		{
			members.add(candidate);
			if (commonLaws != null) { return; }
			final var day = laws.getFirst();
			final var edge = new Boundary(candidate, laws, day.hitChance() * day.expectedRawDamage().upper());
			if (leastDamage == null || BOUNDARY_ORDER.compare(edge, leastDamage) < 0) { leastDamage = edge; }
			if (mostDamage == null || BOUNDARY_ORDER.compare(edge, mostDamage) > 0) { mostDamage = edge; }
		}

		Pair pair()
		{
			if (members.size() < 2) { return null; }
			if (commonLaws == null) { return new Pair(leastDamage, mostDamage); }
			final var first = members.getFirst();
			return members.stream().skip(1)
				.filter(c -> !c.dyes().equals(first.dyes()) || !Objects.equals(c.augment(), first.augment())).findFirst()
				.map(c -> new Pair(new Boundary(first, commonLaws, 0), new Boundary(c, commonLaws, 0))).orElse(null);
		}
	}
	private record Probe(String outcome, boolean hit) { }
	private record AugmentedVariant(List<Candidate> members, String kind) { }
	private record Capture(Mode mode, Set<String> previousRefusals, Map<String, Group> groups, Map<String, Profile> profiles, Map<String, String> refused,
		Map<Integer, Monster> targets)
	{
		void project(Player owner, Candidate member, String augmentKind) throws Exception
		{
			final int npcId = member.recipe().setup().npcs().getFirst().id();
			project(owner, targets.computeIfAbsent(npcId, id -> new Monster(NpcData.getInstance().getTemplate(id))), member, augmentKind);
		}

		void project(Player owner, Creature target, Candidate member, String augmentKind) throws Exception
		{
			if (mode.components() && previousRefusals.contains("AUGMENT:" + member.objective().weaponFamily() + ":" + augmentKind))
			{
				refused.put(member.id(), "PRIOR_NATIVE_COUNTEREXAMPLE");
				return;
			}
			if (!openingOwner(mode, owner, member.objective().weaponFamily()))
			{
				refused.put(member.id(), "OWNER_REACTIONS_OR_EQUIPMENT");
				return;
			}
			if (member.primary() == null || !mode.stockContact() && member.reverse() == null)
			{
				refused.put(member.id(), "NO_STATIONARY_GEOMETRY");
				return;
			}
			if (mode.components() && !quietTarget(target))
			{
				refused.put(member.id(), target.isPlayer() ? "PLAYER_IMPACT_GUARD" : "NPC_IMPACT_GUARD");
				return;
			}
			final var laws = projectContact(owner, target, member);
			if (laws.isEmpty())
			{
				refused.put(member.id(), "OUTSIDE_STOCK_CONTACT_OR_LAUNCH_LAW");
				return;
			}
			if (mode.components())
			{
				final var positive = AcademyBasicAttackModel.positiveHitBranches(laws);
				if (mode.inspectReactions() && !noReachableReaction(owner, target, positive, laws))
				{
					refused.put(member.id(), "REACHABLE_OUTGOING_OR_INCOMING_REACTION");
					return;
				}
				final var signature = components(mode, laws, target, member.recipe());
				if (signature.stream().anyMatch(Set::isEmpty))
				{
					refused.put(member.id(), "OUTSIDE_ORDINARY_COMPONENT_SUPPORT");
					return;
				}
				final var objective = member.objective();
				final var gear = member.recipe().setup().left().getFirst().gear();
				final String preparation = mode == Mode.SETTLEMENT && gear != null ? "FIXED" : member.type().name();
				final String band = (mode.stockContact() ? "COMPONENTS:STOCK_CONTACT:" + (mode == Mode.SETTLEMENT ? "SETTLEMENT:" : "")
					+ (target.isPlayer() ? "PVP:" : "PVE:")
					+ (objective.leftSize() == 1 && objective.rightSize() == 1 ? "SOLO:" : "PARTY:") : "COMPONENTS:")
					+ laws.getFirst().route() + ":" + preparation
					+ (augmentKind == null ? "" : ":" + augmentKind)
					+ (mode.inspectReactions() ? ":IMPACT:" + (positive.normal() ? "N" : "_") + (positive.critical() ? "C" : "_") : "")
					+ ":" + componentSignature(signature);
				add(member, laws, new Projection(mode.stockContact() ? "STATIONARY_STOCK_LEAD" : "STATIONARY_SOLO_PVE_MELEE",
					band, signature));
				return;
			}
			final String band = mode == Mode.HENNA
				? "HENNA:" + laws.getFirst().route() + ":" + (PlayerClass.getPlayerClass(member.recipe().leftClasses()[0]).isMage() ? "MAGE" : "FIGHTER")
				: "AUGMENT:" + member.objective().weaponFamily() + ":" + augmentKind;
			final String scene = String.join("\n", member.id().split("\\^", 2)[0], member.recipe().arena(),
				member.recipe().setup().npcs().getFirst().encode(),
				Integer.toString(member.recipe().durationSeconds()), member.primary().orientation(), member.reverse().orientation());
			final String context = mode == Mode.HENNA ? scene : scene + "\n" + member.equipment();
			add(member, laws, new Projection(context, band, laws));
		}

		private List<Forecast> projectContact(Player owner, Creature target, Candidate member) throws Exception
		{
			final var first = contact(owner, target, member.primary(), mode.components(), false);
			if (first.isEmpty()) { return List.of(); }
			final var alternate = mode.stockContact() ? contact(owner, target, member.primary(), true, true)
				: contact(owner, target, member.reverse(), mode.components(), false);
			return alternate.isEmpty() ? List.of() : List.of(first.getFirst(), first.getLast(), alternate.getFirst(), alternate.getLast());
		}

		private void add(Candidate member, List<Forecast> laws, Projection projection) throws Exception
		{
			final String key = PhantomCombatScenarioGenerator.digest(mode.law + "\n" + projection);
			final var group = groups.computeIfAbsent(key, unused -> new Group(projection, mode.components() ? null : laws));
			final String forecast = PhantomCombatScenarioGenerator.digest(laws.toString());
			require(group.projection.equals(projection) && profiles.putIfAbsent(member.id(), new Profile(key, forecast)) == null,
				"exact unique prepared opening projection");
			group.add(member, laws);
		}

		void refuse(List<Candidate> members, String reason)
		{
			members.stream().filter(member -> !profiles.containsKey(member.id()))
				.forEach(member -> refused.putIfAbsent(member.id(), reason));
		}
	}

	public static void main(String[] args) throws Exception
	{
		try { run(args); }
		finally { ThreadPool.shutdown(); }
	}

	private static void run(String[] args) throws Exception
	{
		final Mode mode = args.length == 9 ? Mode.HENNA
			: args.length == 10 && args[9].equals("--augment") ? Mode.AUGMENT
				: args.length == 10 && args[9].equals("--components") ? Mode.COMPONENTS
					: args.length == 10 && args[9].equals("--impact-conditions") ? Mode.IMPACT
			: args.length == 10 && args[9].equals("--stock-contact") ? Mode.STOCK
			: args.length == 10 && args[9].equals("--melee-settlement") ? Mode.SETTLEMENT : null;
		require(mode != null && args[1].matches("[a-z][a-z0-9-]{0,39}") && Boolean.getBoolean("phantom.academy.standalone")
			&& Boolean.getBoolean("phantom.academy.basicAudit"),
			"<owned run> <output> <frontier> <SHA> <programme> <owned Geo> <prior families> <SHA> <prior trainer SHA>"
				+ " [--augment|--components|--impact-conditions|--stock-contact|--melee-settlement]");
		final boolean support = mode.components();
		final boolean cumulative = mode.inspectReactions();
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0])), stock = AcademyCampaign.plain(Path.of("."));
		final Path frontier = AcademyCampaign.plain(Path.of(args[2])), programme = AcademyCampaign.plain(Path.of(args[4]));
		final Path geo = AcademyCampaign.plain(Path.of(args[5])), priorPath = AcademyCampaign.plain(Path.of(args[6]));
		require(stock.startsWith(root) && !stock.equals(root) && geo.startsWith(root) && !geo.equals(root), "owned stock and Geo");
		final var front = manifest(frontier, args[3], "ACADEMY_CANDIDATE_NATIVE_FRONTIER_FULL/2");
		final String index = field(front, "index"), environment = field(front, "environment");
		require(environment.equals(String.join("\t", AcademyKnowledge.enginePin(), AcademyKnowledge.stockPin(stock, true),
			AcademyOrdinaryGeometry.fingerprint(geo))), "same engine, stock and Geo");
		final var priorSummary = AcademyBasicFixtureFamily072.summary(priorPath, args[7]);
		final var prior = AcademyBasicFixtureFamily072.read(priorPath, priorSummary, index, environment, args[3], args[8]);
		require(cumulative == priorSummary.getFirst().equals(AcademyBasicFixtureFamily072.COMPONENT_SCHEMA),
			"preserve prior component family evidence");
		final boolean extendStock = mode == Mode.STOCK
			&& field(priorSummary, "componentsRule").equals(AcademyBasicFixtureFamily072.PVE_STOCK_CONTACT_LAW);
		if (mode == Mode.STOCK && !extendStock)
		{ require(field(priorSummary, "componentsRule").equals(AcademyBasicFixtureFamily072.IMPACT_COMPONENT_LAW), "prior reaction guard law"); }
		if (mode == Mode.SETTLEMENT)
		{ require(field(priorSummary, "componentsRule").equals(AcademyBasicFixtureFamily072.STOCK_CONTACT_LAW), "prior melee component laws"); }
		final var priorRefusals = new HashSet<String>();
		try (var previous = reader(table(priorPath, priorSummary, AcademyBasicFixtureFamily072.WITNESSES)))
		{
			previous.readLine();
			for (String line; (line = previous.readLine()) != null;)
			{
				if (line.endsWith("\tKEEP_EXACT")) { priorRefusals.add(line.split("\t", 2)[0]); }
			}
		}
		final var fresh = AcademyBasicFixtureFamily072.fresh(frontier, front, AcademyProgram070.observedDriversAt(programme, index));
		require(fresh.containsAll(prior.keySet()) && fresh.containsAll(prior.values()), "keep all existing native family addresses");
		final var priorMembers = new HashSet<>(prior.keySet());
		if (mode != Mode.COMPONENTS) { priorMembers.addAll(prior.values()); }
		final long start = System.nanoTime();
		System.setProperty("phantom.academy.root", root.toString());
		AcademyActors.bootstrap(stock, geo);
		final var bases = new TreeMap<Base, List<Candidate>>(Comparator.comparingInt(Base::profession).thenComparingInt(Base::level)
			.thenComparing(Base::equipment));
		final var geometry = new HashMap<String, MeleeContact>();
		final var baseline = AcademyProgram070.visitDriverRecipes(programme, o -> fresh.contains(o.id()) && !priorMembers.contains(o.id())
			&& (mode != Mode.HENNA || o.weaponFamily() == WeaponType.NONE)
			&& (mode.stockContact() ? AcademyBasicFixtureFamily072.stockContactCandidate(o) : AcademyOpeningHitPlan.candidate(o)), (objective, recipe) ->
		{
			final var preparation = preparation(mode, recipe);
			if (preparation == null || !objective.matchesFixture(recipe)) { return; }
			if (extendStock && objective.domain() == 'o' && recipe.setup().left().stream().allMatch(a -> a.loadout().equals("ordinary")))
			{ return; }
			final var gear = recipe.setup().left().getFirst().gear();
			if (mode == Mode.HENNA && !gear.pieces().isEmpty()) { return; }
			final int distance = objective.distance();
			final var primaryFrame = geometry.computeIfAbsent(AcademyOrdinaryGeometry.key(recipe, distance), unused -> mode.stockContact()
				? AcademyOrdinaryGeometry.leadContact(recipe, distance) : AcademyOrdinaryGeometry.meleeContact(recipe, distance));
			final var reverse = mode.stockContact() ? null : Job.schedule(recipe, recipe.seed(), recipe.durationSeconds(), false, true);
			final var reverseFrame = reverse == null ? null : geometry.computeIfAbsent(AcademyOrdinaryGeometry.key(reverse, distance),
				unused -> AcademyOrdinaryGeometry.meleeContact(reverse, distance));
			final var candidate = new Candidate(objective, recipe, preparation, gear == null ? List.of() : gear.dyes(),
				gear == null || gear.pieces().isEmpty() ? null : gear.pieces().getFirst(), primaryFrame, reverseFrame);
			final boolean fixedOwner = mode == Mode.SETTLEMENT && gear != null && recipe.npcCount() == 1;
			final String stockPreparation = objective.domain() + ":" + recipe.loadout() + ":"
				+ (fixedOwner ? gear.encode() : Long.toString(recipe.fixtureSeed()));
			final String equipment = preparation + ":" + objective.weaponFamily() + ":"
				+ (preparation == Preparation.STOCK ? stockPreparation
					: preparation == Preparation.EQUIPMENT ? gear.encode() : candidate.equipment());
			bases.computeIfAbsent(new Base(recipe.leftClasses()[0], recipe.level(), equipment), unused -> new ArrayList<>()).add(candidate);
		});
		require(baseline.index().equals(index), "same accepted preparation catalogue");
		final var groups = new TreeMap<String, Group>();
		final var profiles = new HashMap<String, Profile>();
		final var refused = new HashMap<String, String>();
		final var targets = new HashMap<Integer, Monster>();
		try
		{
			final var routes = new AugmentRoutes();
			final var capture = new Capture(mode, priorRefusals, groups, profiles, refused, targets);
			for (var base : bases.values())
			{
				switch (base.getFirst().type())
				{
					case AUGMENT -> captureAugments(base, capture, routes);
					case HENNA -> captureDyes(base, capture);
					case EXACT, EQUIPMENT, STOCK -> captureOrdinary(base, capture, routes);
				}
			}
		}
		finally { targets.values().forEach(Monster::deleteMe); }
		final var witnesses = new TreeMap<String, Map.Entry<String, Group>>();
		for (var entry : groups.entrySet())
		{
			final var group = entry.getValue();
			group.members.sort(Comparator.comparing(Candidate::id));
			if (group.pair() != null)
			{
				witnesses.merge(group.projection.band(), entry,
					(a, b) -> mode != Mode.HENNA && b.getValue().members.size() > a.getValue().members.size() ? b : a);
			}
		}
		final Path out = Files.createDirectory(root.resolve(args[1]));
		final var qualified = new HashSet<String>();
		try (var log = writer(out.resolve(AcademyBasicFixtureFamily072.WITNESSES));
			var previous = reader(table(priorPath, priorSummary, AcademyBasicFixtureFamily072.WITNESSES)))
		{
			final String header = previous.readLine();
			log.write((support ? header.replace("sameStockState", "sameDiscoveryRule") : header) + "\n");
			for (String line; (line = previous.readLine()) != null;) { log.write(line + "\n"); }
			for (var entry : witnesses.entrySet())
			{
				final String band = entry.getKey();
				final var group = entry.getValue().getValue();
				final Pair pair = group.pair();
				final Probe a = observe(mode, index, pair.first().member(), pair.first().laws(), false);
				final Probe b = observe(mode, index, pair.second().member(), pair.second().laws(), mode != Mode.HENNA && !mode.stockContact());
				final boolean passed = a.outcome().equals("MATCHED") && b.outcome().equals("MATCHED") && (a.hit() || b.hit());
				if (passed) { qualified.add(band); }
				row(log, band, entry.getValue().getKey(), pair.first().member().id(), pair.second().member().id(),
					a.outcome(), b.outcome(), a.hit(), b.hit(),
					a.outcome().equals("MATCHED") && b.outcome().equals("MATCHED"), passed ? "MATCHED" : "KEEP_EXACT");
			}
		}
		final var added = new HashSet<String>();
		final var reps = new HashSet<>(prior.values());
		try (var rows = AcademyFactorizedQueue072.compressed(out.resolve(AcademyBasicFixtureFamily072.ALIASES));
			var previous = reader(table(priorPath, priorSummary, AcademyBasicFixtureFamily072.ALIASES)))
		{
			row(rows, "alias", "representative", "family", "band", "aliasPreparation", "representativePreparation", "nativeCredit");
			previous.readLine();
			for (String line; (line = previous.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				if (!priorSummary.getFirst().equals(AcademyBasicFixtureFamily072.SCHEMA)) { rows.write(line + "\n"); }
				else { row(rows, f[0], f[1], f[2], f[3], "augment:" + f[4], "augment:" + f[5], f[6]); }
			}
			for (var entry : groups.entrySet())
			{
				final var group = entry.getValue();
				if (group.pair() == null || !qualified.contains(group.projection.band())) { continue; }
				final var first = group.members.getFirst();
				require(reps.add(first.id()) || mode == Mode.COMPONENTS, "distinct retained representative");
				for (var alias : group.members.subList(1, group.members.size()))
				{
					require(added.add(alias.id()), "distinct deferred prepared fixture");
					row(rows, alias.id(), first.id(), entry.getKey(), group.projection.band(), alias.preparation(mode), first.preparation(mode), "NONE");
				}
			}
		}
		if (mode == Mode.COMPONENTS) { reps.removeAll(added); }
		final String projections = support ? AcademyBasicFixtureFamily072.COMPONENT_MEMBERS : mode.name + "-opening-members.tsv.gz";
		int retainedProjections = 0;
		try (var work = AcademyFactorizedQueue072.compressed(out.resolve(projections)))
		{
			if (support) { row(work, "driver", "fixture", "componentFamily", "stockOpeningLaw", "firstDiscoveryWork", "qualificationCredit", "refusal"); }
			else { row(work, "driver", "fixture", "stockOpeningLaw", "firstDiscoveryWork", "qualificationCredit", "refusal"); }
			if (cumulative)
			{
				final var revisited = new HashSet<String>();
				for (var scope : bases.values()) { scope.forEach(member -> revisited.add(member.id())); }
				try (var original = reader(table(priorPath, priorSummary, projections)))
				{
					original.readLine();
					for (String line; (line = original.readLine()) != null;)
					{
						final String[] f = line.split("\t", -1);
						if (revisited.contains(f[0])) { continue; }
						work.write(line + "\n");
						if (!f[2].equals("-")) { retainedProjections++; }
					}
				}
			}
			for (var scope : bases.values())
			{
				for (var member : scope)
				{
					final var profile = profiles.getOrDefault(member.id(), new Profile("-", "-"));
					final String workType = added.contains(member.id()) ? "WAIT_FOR_SHARED_OPENING" : "KEEP_ORIGINAL";
					if (support)
					{
						row(work, member.id(), member.objective().fixturePin(), profile.family(), profile.forecast(), workType, "NONE",
							refused.getOrDefault(member.id(), "-"));
					}
					else { row(work, member.id(), member.objective().fixturePin(), profile.family(), workType, "NONE", refused.getOrDefault(member.id(), "-")); }
				}
			}
		}
		require(digest(AcademyCampaign.plain(programme.resolve("index.tsv"))).equals(index), "same accepted boundary after experiments");
		StockCombatTrainingCapture.requireDatabaseFree();
		final int before = Integer.parseInt(field(front, "candidateEligibleNativeObjectives"));
		final int deferred = prior.size() + added.size();
		final Path pending = out.resolve("summary.pending.tsv");
		try (var log = writer(pending))
		{
			row(log, support ? AcademyBasicFixtureFamily072.COMPONENT_SCHEMA : AcademyBasicFixtureFamily072.MIXED_SCHEMA);
			row(log, "index", index);
			row(log, "environment", environment);
			row(log, "trainer", AcademyCampaign.trainerPin());
			row(log, "sourceNativeFrontier", args[3]);
			row(log, "scope", "INITIAL_BASIC_ATTACK_DISCOVERY");
			row(log, mode.name + "Rule", mode.law);
			row(log, "priorFamilyWork", args[7], args[8]);
			if (extendStock) { row(log, "rootAttackFamilyWork", field(priorSummary, "priorFamilyWork")); }
			if (mode == Mode.SETTLEMENT) { row(log, "rootAttackFamilyWork", field(priorSummary, "rootAttackFamilyWork")); }
			row(log, "originalDrivers", AcademyProgram070.DRIVER_COUNT);
			row(log, "independentBlind", AcademyProgram070.HOLDOUT_COUNT);
			row(log, "retainedPendingStates", field(front, "retainedPendingStates"));
			row(log, mode.name + "Candidates", bases.values().stream().mapToInt(List::size).sum());
			row(log, "distinctBasePreparations", bases.size());
			row(log, "stockOpeningProjections", retainedProjections + profiles.size());
			if (cumulative) { row(log, "newStockOpeningProjections", profiles.size()); }
			final var refusals = new TreeMap<String, Integer>();
			refused.values().forEach(reason -> refusals.merge(reason, 1, Integer::sum));
			for (var refusal : refusals.entrySet()) { row(log, "stockOpeningRefusal", refusal.getKey(), refusal.getValue()); }
			row(log, support ? "distinctComponentFamilies" : "distinctOpeningLaws", groups.size());
			row(log, "nativeWitnessJobs", witnesses.size() * 2);
			row(log, "qualified" + (support ? "Component" : mode == Mode.AUGMENT ? "Augment" : "Henna") + "Bands", qualified.size());
			row(log, "qualifiedRepresentativeStarts", reps.size());
			row(log, "deferredDuplicateStarts", deferred);
			row(log, "additionalDeferredStarts", added.size());
			row(log, "readyBefore", before - prior.size());
			row(log, "readyAfter", before - deferred);
			row(log, "qualificationAndBlindCredit", 0);
			row(log, "verifiedRows", 0);
			row(log, "fullCourseEta", "UNAVAILABLE");
			for (String file : List.of(AcademyBasicFixtureFamily072.WITNESSES, AcademyBasicFixtureFamily072.ALIASES, projections))
			{ row(log, "fileSha256", file, digest(out.resolve(file))); }
		}
		Files.move(pending, out.resolve("summary.tsv"), StandardCopyOption.ATOMIC_MOVE);
		System.out.printf("ACADEMY_PREPARED_OPENING_FAMILY %s projections=%d laws=%d native=%d additionalDeferred=%d ready=%d elapsedNs=%d%n",
			mode.name, profiles.size(), groups.size(), witnesses.size() * 2, added.size(), before - deferred, System.nanoTime() - start);
	}

	private static Preparation preparation(Mode mode, Recipe recipe)
	{
		if (mode.stockContact()) { return AcademyActors.stockContactFixture(recipe, mode == Mode.SETTLEMENT) ? Preparation.STOCK : null; }
		if (mode != Mode.HENNA && AcademyActors.detachedAugmentFixture(recipe)) { return Preparation.AUGMENT; }
		if (mode != Mode.AUGMENT && AcademyActors.detachedDyeFixture(recipe)) { return Preparation.HENNA; }
		if (mode.components() && AcademyActors.detachedBasicFixture(recipe)) { return Preparation.EXACT; }
		if (mode == Mode.IMPACT && AcademyActors.detachedEquipmentOpeningFixture(recipe)
			&& recipe.setup().left().getFirst().gear().pieces().stream().noneMatch(piece -> piece.augment() != null))
		{ return Preparation.EQUIPMENT; }
		return null;
	}

	private static void captureOrdinary(List<Candidate> candidates, Capture capture, AugmentRoutes routes) throws Exception
	{
		final var first = candidates.getFirst();
		final StockCombatTrainingCapture.StockBookRead<Void> read = owner ->
		{
			for (var candidate : candidates) { capture.project(owner, candidate, null); }
			return null;
		};
		try
		{
			if (first.type() == Preparation.STOCK)
			{
				if (first.recipe().npcCount() > 0)
				{
					AcademyActors.readDetachedStockContactLead(first.recipe(), first.objective().distance(), first.objective().weaponFamily(),
						capture.mode() == Mode.SETTLEMENT, read);
				}
				else
				{
					// The right lead's equipment draw follows the entire left roster.
					for (var member : candidates)
					{
						AcademyActors.readDetachedStockContactPair(member.recipe(), member.objective().distance(), member.objective().weaponFamily(),
							capture.mode() == Mode.SETTLEMENT, (attacker, defender) -> { capture.project(attacker, defender, member, null); return null; });
					}
				}
			}
			else if (first.type() == Preparation.EQUIPMENT)
			{
				AcademyActors.readDetachedEquippedPassiveOwner(first.recipe(), first.objective().distance(), first.objective().weaponFamily(), routes, read);
			}
			else { AcademyActors.readDetachedBasicOwner(first.recipe(), first.objective().weaponFamily(), read); }
		}
		catch (AcademyActors.Unsupported unavailable)
		{
			if (unavailable.getSuppressed().length > 0) { throw unavailable; }
			capture.refuse(candidates, "BASE_PREPARATION_REFUSED");
		}
	}

	private static void captureDyes(List<Candidate> candidates, Capture capture) throws Exception
	{
		final var first = candidates.getFirst();
		final var weapon = first.objective().weaponFamily();
		try
		{
			AcademyActors.readDetachedDyeBase(first.recipe(), weapon, actor ->
			{
				if (!openingOwner(capture.mode(), actor, weapon))
				{
					capture.refuse(candidates, "OWNER_REACTIONS_OR_EQUIPMENT");
					return null;
				}
				final var book = Map.copyOf(actor.getSkills());
				for (var member : candidates)
				{
					if (member.primary() == null || member.reverse() == null)
					{
						capture.refused().put(member.id(), "NO_STATIONARY_GEOMETRY");
						continue;
					}
					try
					{
						AcademyEquipment066.readDetachedDyes(actor, member.dyes(), dyed ->
						{
							if (!book.equals(dyed.getSkills()))
							{
								capture.refused().put(member.id(), "DYED_OWNER_CHANGED");
								return null;
							}
							capture.project(dyed, member, null);
							return null;
						});
					}
					catch (AcademyActors.Unsupported unavailable)
					{
						if (unavailable.getSuppressed().length > 0) { throw unavailable; }
						capture.refused().put(member.id(), "HENNA_PREPARATION_REFUSED");
					}
				}
				return null;
			});
		}
		catch (AcademyActors.Unsupported unavailable)
		{
			if (unavailable.getSuppressed().length > 0) { throw unavailable; }
			capture.refuse(candidates, "BASE_PREPARATION_REFUSED");
		}
	}

	private static void captureAugments(List<Candidate> candidates, Capture capture, AugmentRoutes routes) throws Exception
	{
		final var variants = new LinkedHashMap<Augment, List<Candidate>>();
		for (var candidate : candidates)
		{
			variants.computeIfAbsent(candidate.augment(), unused -> new ArrayList<>()).add(candidate);
		}
		final var base = candidates.getFirst();
		final var fresh = new ArrayList<AugmentedVariant>();
		try
		{
			AcademyActors.readDetachedAugmented(base.recipe(), base.objective().weaponFamily(), true, routes, owner ->
			{
				for (var entry : variants.entrySet())
				{
					final var members = entry.getValue();
					final var aug = entry.getKey();
					final var options = AcademyEquipment066.stockAugmentOptions(aug);
					final boolean activated = options.stream().anyMatch(option -> option.hasActivationSkills());
					if (options.size() != 2 || capture.mode() != Mode.IMPACT && activated)
					{
						capture.refuse(members, "AUGMENT_TRIGGER_OR_UNRESOLVED");
						continue;
					}
					final String kind = activated ? "TRIGGER" : options.stream().anyMatch(option -> option.hasPassiveSkill()) ? "PASSIVE"
						: options.stream().anyMatch(option -> option.hasActiveSkill()) ? "ACTIVE" : "STATS";
					final var variant = new AugmentedVariant(members, kind);
					// Passive skills and rank collisions require the ordinary preparation order on a fresh player.
					if (AcademyEquipment066.canReuseAugment(owner, aug))
					{
						captureAugmentedVariant(variant, capture, routes, owner);
					}
					else { fresh.add(variant); }
				}
				return null;
			});
		}
		catch (AcademyActors.Unsupported unavailable)
		{
			if (unavailable.getSuppressed().length > 0) { throw unavailable; }
			capture.refuse(candidates, "BASE_PREPARATION_REFUSED");
			return;
		}
		for (var variant : fresh) { captureAugmentedVariant(variant, capture, routes, null); }
	}

	private static void captureAugmentedVariant(AugmentedVariant variant, Capture capture, AugmentRoutes routes, Player base) throws Exception
	{
		final var first = variant.members().getFirst();
		final StockCombatTrainingCapture.StockBookRead<Void> read = equipped ->
		{
			AcademyAugmentOpeningPlan.checkInstalled(equipped, first.recipe());
			for (var member : variant.members()) { capture.project(equipped, member, variant.kind()); }
			return null;
		};
		try
		{
			if (base == null) { AcademyActors.readDetachedAugmented(first.recipe(), first.objective().weaponFamily(), false, routes, read); }
			else { AcademyEquipment066.readDetachedAugment(base, first.piece().id(), first.augment(), routes, read); }
		}
		catch (AcademyActors.Unsupported unavailable)
		{
			if (unavailable.getSuppressed().length > 0) { throw unavailable; }
			capture.refuse(variant.members(), "AUGMENT_PREPARATION_REFUSED");
		}
	}

	private static boolean openingOwner(Mode mode, Player actor, WeaponType weapon)
	{
		final boolean matchingWeapon = weapon == WeaponType.NONE ? actor.getActiveWeaponItem() == null : actor.getAttackType() == weapon;
		if (!matchingWeapon || actor.isTransformed() || actor.hasSummon()) { return false; }
		if (mode.components() && !quietEquipment(actor, mode.inspectReactions(), mode.stockContact())) { return false; }
		return mode.inspectReactions() || actor.getTriggerSkills().isEmpty() && !reactivePassiveSkills(actor.getSkills().values());
	}

	private static boolean reactivePassiveSkills(Collection<Skill> skills)
	{
		return skills.stream().filter(Skill::isPassive).flatMap(skill -> AcademyMechanics.bindings(skill).stream())
			.anyMatch(binding -> binding.absorbsFromAttack() || switch (binding.mechanism())
			{
				case PROC, REFLECT, TRANSFER_DAMAGE -> true;
				default -> false;
			});
	}

	private static boolean quietEquipment(Player actor, boolean checkCriticalAfterForecast, boolean supplied)
	{
		final var weapon = actor.getActiveWeaponItem();
		return (weapon == null || weapon.isAttackWeapon() && !weapon.useWeaponSkillsOnly()
			&& (checkCriticalAfterForecast || weapon.getOnCriticalSkillReference() == null))
			&& (supplied || actor.getAutoSoulShot().isEmpty() && !actor.isChargedShot(ShotType.SOULSHOTS));
	}

	private static boolean quietTarget(Creature target)
	{
		if (target.isInvul()) { return false; }
		return target instanceof Player player
			? !player.hasSummon() && !player.isTransformed() && !reactivePassiveSkills(player.getSkills().values())
			: target instanceof Monster monster && !reactivePassiveSkills(monster.getTemplate().getSkills().values());
	}

	private static boolean noReachableReaction(Player actor, Creature target, PositiveHitBranches damage, List<Forecast> laws)
	{
		final var dispatcher = EventDispatcher.getInstance();
		if (dispatcher.hasListener(EventType.ON_CREATURE_DAMAGE_RECEIVED, actor)
			|| laws.stream().anyMatch(law -> law.hitChance() < 1) && dispatcher.hasListener(EventType.ON_CREATURE_ATTACK_AVOID, target)
			|| damage.any() && (dispatcher.hasListener(EventType.ON_CREATURE_DAMAGE_DEALT, actor)
				|| dispatcher.hasListener(EventType.ON_CREATURE_DAMAGE_RECEIVED, target))) { return false; }
		final var weapon = actor.getActiveWeaponItem();
		if (damage.critical() && weapon != null && weapon.getOnCriticalSkillReference() != null) { return false; }
		if (actor.getTriggerSkills().values().stream().anyMatch(holder -> optionCanTrigger(holder.getSkillType(), damage))) { return false; }
		return actor.getSkills().values().stream().filter(Skill::isPassive).flatMap(skill -> AcademyMechanics.bindings(skill).stream())
			.noneMatch(binding -> ownerBindingCanReact(binding, damage));
	}

	private static boolean optionCanTrigger(OptionSkillType type, PositiveHitBranches damage)
	{
		// Creature.onHitTarget enters option rolls only for positive normal/critical hits.
		return switch (type)
		{
			case ATTACK -> damage.normal();
			case CRITICAL -> damage.critical();
			case MAGIC -> false;
		};
	}

	private static boolean ownerBindingCanReact(AcademyMechanics.Binding binding, PositiveHitBranches damage)
	{
		if (binding.absorbsFromAttack()) { return damage.any(); }
		return switch (binding.mechanism())
		{
			case PROC -> switch (binding.handler())
			{
				case "TriggerSkillBySkill" -> false;
				case "TriggerSkillByDamageDealt" -> damage.any();
				default -> true;
			};
			case REFLECT, TRANSFER_DAMAGE -> true;
			default -> false;
		};
	}

	private static List<Set<OpeningComponent>> components(Mode mode, List<Forecast> laws, Creature target, Recipe recipe)
	{
		final long window = TimeUnit.SECONDS.toMillis(recipe.durationSeconds());
		final boolean player = target.isPlayer();
		final var pools = new FixedPools(target.getMaxHp(), player ? target.getMaxCp() : 0, player);
		final var result = new ArrayList<Set<OpeningComponent>>();
		for (int index = 0; index < laws.size(); index++)
		{
			result.add(AcademyBasicAttackModel.openingComponents(laws.get(index), pools, window, mode == Mode.SETTLEMENT,
				mode.stockContact() && index >= 2));
		}
		return result;
	}

	private static String componentSignature(List<Set<OpeningComponent>> components)
	{
		return components.stream()
			.map(state -> state.stream().map(Enum::name).sorted().collect(Collectors.joining("+")))
			.collect(Collectors.joining("/"));
	}

	private static List<Forecast> contact(Player actor, Creature target, MeleeContact frame, boolean guarded, boolean shot) throws Exception
	{
		actor.setXYZ(frame.owner());
		target.setXYZ(frame.target());
		actor.setHeading(actor.calculateHeadingTo(target));
		target.setHeading(frame.target().getHeading());
		return opening(actor, target, guarded, shot);
	}

	private static List<Forecast> opening(Player actor, Creature target, boolean guarded, boolean shot) throws Exception
	{
		final var route = AcademyBasicAttackModel.route(actor.getAttackType());
		final boolean contact = target instanceof Monster monster ? PhantomDirectCombat057.attackRange(actor, monster)
			: actor.isInsideRadius2D(target, actor.getPhysicalAttackRange());
		if (route != Route.SINGLE && route != Route.DUAL || !contact)
		{ return List.of(); }
		if (guarded && (!target.isTargetable() || target.isInsidePeaceZone(actor)
			|| !GeoEngine.getInstance().canSeeTarget(actor, target)
			|| EventDispatcher.getInstance().hasListener(EventType.ON_CREATURE_ATTACK, actor)
			|| EventDispatcher.getInstance().hasListener(EventType.ON_CREATURE_ATTACKED, target)))
		{ return List.of(); }
		final var day = ConditionGameTime.withStockCaptureNight(false, () -> AcademyBasicAttackModel.launch(actor, target, shot, false, true));
		final var night = ConditionGameTime.withStockCaptureNight(true, () -> AcademyBasicAttackModel.launch(actor, target, shot, true, true));
		return day.isPresent() && night.isPresent() ? List.of(day.get(), night.get()) : List.of();
	}

	private static Probe observe(Mode mode, String index, Candidate candidate, List<Forecast> expected, boolean reverse) throws Exception
	{
		final var objective = candidate.objective();
		final var original = candidate.recipe();
		final long seed = Long.parseUnsignedLong(PhantomCombatScenarioGenerator.digest(mode.law + "\n" + index + "\n" + candidate.id())
			.substring(0, 16), 16);
		final var recipe = Job.schedule(original, seed, original.durationSeconds(), false, reverse);
		try (var scene = AcademyActors.open(recipe, 0, objective.distance(), objective.weaponFamily(), objective.encounter(),
			mode.stockContact(), null, false, null);
			var audit = AcademyImpact.requestBasicAudit())
		{
			final var actor = scene.left().getFirst();
			final Creature target = scene.right().isEmpty() ? scene.monsters().getFirst() : scene.right().getFirst();
			if (!openingOwner(mode, actor, objective.weaponFamily()) || target.isPlayer() && !quietTarget(target))
			{ return new Probe("NATIVE_SCOPE_CHANGED", false); }
			if (mode.inspectReactions() && !noReachableReaction(actor, target, AcademyBasicAttackModel.positiveHitBranches(expected), expected))
			{ return new Probe("NATIVE_REACHABLE_REACTION", false); }
			if (candidate.type() == Preparation.AUGMENT)
			{
				final var items = actor.getInventory().getPaperdollItems(item -> item.isAugmented());
				if (items.size() != 1 || items.iterator().next().getAugmentation().getAugmentationId() != candidate.augment().packed())
				{ return new Probe("NATIVE_AUGMENT_CHANGED", false); }
				AcademyAugmentOpeningPlan.checkInstalled(actor, recipe);
			}
			for (int i = 0; i < candidate.dyes().size(); i++)
			{
				if (actor.getHenna(i + 1) == null || actor.getHenna(i + 1).getDyeId() != candidate.dyes().get(i))
				{ return new Probe("NATIVE_HENNA_CHANGED", false); }
			}
			final var position = actor.getLocation();
			final var targetPosition = target.getLocation();
			actor.setHeading(actor.calculateHeadingTo(target));
			final var placed = opening(actor, target, mode.components(), false);
			final var charged = mode.stockContact() ? opening(actor, target, true, true) : List.<Forecast>of();
			actor.setHeading(position.getHeading());
			final int offset = reverse ? 2 : 0;
			if (!placed.equals(expected.subList(offset, offset + 2)) || mode.stockContact() && !charged.equals(expected.subList(2, 4)))
			{ return new Probe("NATIVE_PROFILE_CHANGED", false); }
			final boolean night = GameTimeTaskManager.getInstance().isNight();
			final var result = AcademyScenario066.measure(scene, recipe, null, AcademyScenario066.target(null), AcademyKnowledge.empty(), () -> false);
			if (!result.outcome().equals("MEASURED") || !result.metrics().containsKey("basicAuditVersion"))
			{ return new Probe(result.outcome() + "_NO_FRAME", false); }
			if (actor.getX() != position.getX() || actor.getY() != position.getY() || actor.getZ() != position.getZ())
			{ return new Probe("NATIVE_APPROACH", false); }
			if (target.isPlayer() && (target.getX() != targetPosition.getX() || target.getY() != targetPosition.getY()
				|| target.getZ() != targetPosition.getZ())) { return new Probe("NATIVE_TARGET_MOVED", false); }
			final var trace = AcademyBasicAudit072.read(result.metrics());
			final boolean shot = mode.stockContact() && trace.parts().getFirst().shot();
			final int light = night ? 1 : 0;
			if (mode.components())
			{
				final var support = components(mode, expected, target, recipe).get((shot ? 2 : offset) + light);
				final var features = AcademyAdaptivePlanner.componentValues(objective, result).keySet().stream()
					.map(feature -> feature.substring(feature.indexOf('!') + 1)).collect(Collectors.toUnmodifiableSet());
				final var allowed = support.stream().map(component -> component.atom).collect(Collectors.toUnmodifiableSet());
				if (!features.contains(OpeningComponent.HIT.atom) || !allowed.containsAll(features))
				{
					final String extra = features.stream().filter(feature -> !allowed.contains(feature)).sorted().collect(Collectors.joining(","));
					return new Probe(mode == Mode.SETTLEMENT ? "NATIVE_COMPONENT_SUPPORT_CHANGED/" + extra : "NATIVE_COMPONENT_SUPPORT_CHANGED", false);
				}
			}
			return new Probe(AcademyBasicAudit072.compare(trace, expected.get((shot ? 2 : offset) + light), shot, target.isPlayer()).isEmpty()
				? "MATCHED" : "NATIVE_FRAME_CHANGED", trace.parts().stream().anyMatch(AcademyBasicAudit072.Part::hit));
		}
		catch (AcademyActors.Unsupported unavailable)
		{
			if (unavailable.getSuppressed().length > 0) { throw unavailable; }
			return new Probe("NATIVE_PREPARATION_REFUSED", false);
		}
	}

	private AcademyPreparedOpeningFamily072() { }
}
