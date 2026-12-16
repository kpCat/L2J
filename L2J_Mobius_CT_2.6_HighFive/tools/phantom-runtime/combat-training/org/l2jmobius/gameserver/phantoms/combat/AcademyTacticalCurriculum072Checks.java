package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.digest;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.require;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.row;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.stream.Collectors;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyKnowledge.Product;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions.RolePolicy;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Run one prospective FIT pair per selected policy type. Never read QUAL or BLIND orders. */
public final class AcademyTacticalCurriculum072Checks
{
	private record Slot(String unit, String layout, Objective objective, long seed) { }

	public static void main(String[] args)
	{
		int exit = 1;
		try
		{
			if (args.length > 0 && args[0].equals("--role-equivalence")) { roleEquivalence(args); }
			else if (args.length == 1 && args[0].equals("--projected-policy-direction")) { projectedPolicyDirection(); }
			else if (args.length == 1 && args[0].equals("--policy-equivalence")) { policyEquivalence(); }
			else if (args.length == 1 && args[0].equals("--stock-challenger")) { stockChallenger(); }
			else if (args.length == 1 && args[0].equals("--stock-role-router")) { stockRoleRouter(); }
			else if (args.length == 1 && args[0].equals("--stock-role-intervention-fit")) { stockRoleIntervention(); }
			else { run(args); }
			exit = 0;
		}
		catch (Exception | LinkageError | AssertionError failure) { failure.printStackTrace(System.err); }
		finally
		{
			ThreadPool.shutdown();
			System.exit(exit);
		}
	}

	private static void stockRoleIntervention() throws Exception
	{
		final var guarded = AcademyStockRoleIntervention072.portfolio("RAID_WITH_GUARDS", true);
		require(guarded.equals(List.of(RolePolicy.RETARGET, RolePolicy.AGGRO_ADMISSION, RolePolicy.PARTY_MAINTENANCE))
			&& AcademyStockRoleIntervention072.portfolio("RAID_UNGUARDED", true).size() == 2
			&& AcademyStockRoleIntervention072.portfolio("PVP", true).size() == 2
			&& AcademyStockRoleIntervention072.portfolio("PVE", true).size() == 3
			&& AcademyStockRoleIntervention072.portfolio("PVE", false).size() == 1
			&& AcademyStockRoleIntervention072.portfolio("PVP", false).size() == 1, "prospective role portfolios by family");
		final var distinctOrders = new java.util.HashSet<List<RolePolicy>>();
		for (long seed = -1; seed < 3; seed++)
		{
			final var order = AcademyStockRoleIntervention072.issueOrder(guarded, seed);
			require(order.size() == 4 && java.util.Collections.frequency(order, RolePolicy.STOCK) == 1
				&& order.containsAll(guarded), "one matched native control for three causal interventions");
			distinctOrders.add(order);
		}
		require(distinctOrders.size() == 4, "stock control occupies each issue position");
		final int length = AcademyStockRoleIntervention072.SAMPLE;
		final int threshold = AcademyStockRoleIntervention072.fitWins(guarded.size());
		require(threshold > AcademyAdaptivePlanner.STOCK_POLICY_FIT_WITNESSES, "account for every inspected signed hypothesis");
		final var samples = new java.util.EnumMap<RolePolicy, List<Double>>(RolePolicy.class);
		for (var role : guarded) { samples.put(role, java.util.Collections.nCopies(length - 1, -.1d)); }
		require(AcademyStockRoleIntervention072.fit(samples).isEmpty(), "prefix cannot freeze an intervention");
		for (var role : guarded) { samples.put(role, java.util.Collections.nCopies(length, -.1d)); }
		require(AcademyStockRoleIntervention072.fit(samples).orElseThrow().direction() == -1, "retain stock only with superiority over every candidate");
		samples.put(RolePolicy.RETARGET, java.util.Collections.nCopies(length, 0d));
		require(AcademyStockRoleIntervention072.fit(samples).isEmpty() && !AcademyStockRoleIntervention072.reachable(samples, 0),
			"an undecided contrast cannot warrant retention");
		samples.put(RolePolicy.RETARGET, java.util.stream.IntStream.range(0, length)
			.mapToObj(index -> index < threshold ? .1d : 0d).toList());
		final var chosen = AcademyStockRoleIntervention072.fit(samples).orElseThrow();
		require(chosen.equals(new AcademyStockRoleIntervention072.Choice(RolePolicy.RETARGET, 1)), "freeze one independently testable candidate");
		final String arm = AcademyStockRoleIntervention072.ARM + "\t";
		require(AcademyStockRoleIntervention072.frozen(List.of(arm + AcademyStockRoleIntervention072.tag(chosen.role()))) == chosen.role(),
			"read exact frozen role version");
		try
		{
			AcademyStockRoleIntervention072.frozen(List.of(arm + "OPEN"));
			throw new AssertionError("an unfinished portfolio reached independent validation");
		}
		catch (java.io.IOException expected) { require(expected.getMessage().contains("exact frozen stock role intervention"), "no FIT credit for a partial panel"); }
		System.out.println("ACADEMY_STOCK_ROLE_INTERVENTION_FIT/1 SHARED_CONTROL FIXED_SAMPLE MULTIPLICITY FROZEN_ROLE");
	}

	private static void stockRoleRouter() throws Exception
	{
		final var pressure = new AcademyStockRoleRouter072.Frame(true, false);
		final var even = new AcademyStockRoleRouter072.Frame(false, false);
		final var rule = AcademyStockRoleRouter072.Rule.CHALLENGER_WHEN_OUTNUMBERED;
		final var roster = AcademyStockRoleRouter072.Profile.ROSTER;
		final var capabilities = AcademyStockRoleRouter072.Profile.CAPABILITIES;
		final var frames = java.util.Set.of(pressure, even);
		final var menu = AcademyStockRoleRouter072.supported(roster, List.of(frames, frames, frames));
		require(roster.fitWins() == 20 && capabilities.fitWins() == 20 && menu.contains(rule)
			&& !AcademyStockRoleRouter072.supported(roster, List.of(frames, frames, java.util.Set.of(even))).contains(rule),
			"bounded FIT selection and availability in every independent phase");
		final var pairs = java.util.stream.IntStream.range(0, 24)
			.mapToObj(i -> new AcademyStockRoleRouter072.Pair(i % 2 == 0 ? pressure : even, i % 2 == 0 ? .10 : -.10)).toList();
		require(AcademyAdaptivePlanner.stockPolicyFitDirection(pairs.stream().map(AcademyStockRoleRouter072.Pair::nativeDelta).toList()) == 0
			&& AcademyStockRoleRouter072.fit(roster, menu, pairs).orElseThrow() == rule, "one state rule replaces two failed uniform choices");
		final var shortSample = new java.util.ArrayList<>(pairs);
		for (int i = 0; i < 5; i++) { shortSample.set(i, new AcademyStockRoleRouter072.Pair(pairs.get(i).frame(), 0)); }
		require(AcademyStockRoleRouter072.fit(roster, menu, shortSample).isEmpty()
			&& !AcademyStockRoleRouter072.reachable(roster, menu, shortSample), "nineteen wins cannot pass the expanded FIT selection");
		final var redundancy = new AcademyStockRoleRouter072.Frame(false, false,
			java.util.Optional.of(java.util.Set.of(AcademyStockRoleRouter072.Capability.AGGRO)));
		final var noRedundancy = new AcademyStockRoleRouter072.Frame(false, false, java.util.Optional.of(java.util.Set.of()));
		final var bookFrames = java.util.Set.of(redundancy, noRedundancy);
		final var bookRule = AcademyStockRoleRouter072.Rule.CHALLENGER_WHEN_MULTIPLE_AGGRO_OWNERS;
		require(AcademyStockRoleRouter072.supported(capabilities, List.of(bookFrames, bookFrames, bookFrames)).contains(bookRule)
			&& !AcademyStockRoleRouter072.supported(capabilities, List.of(bookFrames, bookFrames, java.util.Set.of(redundancy, even))).contains(bookRule),
			"unknown acquisition books cannot serve as observed absence");
		final String decision = AcademyStockRoleRouter072.FIELD + "\t" + AcademyStockRoleRouter072.SCHEMA + "\t" + rule.name();
		require(AcademyStockRoleRouter072.frozen(roster, List.of(decision)).orElseThrow() == rule, "same frozen rule in later phases");
		try
		{
			AcademyStockRoleRouter072.frozen(roster, List.of(decision, AcademyStockRoleRouter072.READ_ONLY + "\tFIT_HYPOTHESIS_ONLY"));
			throw new AssertionError("archived FIT replay was accepted as a native phase proof");
		}
		catch (java.io.IOException expected)
		{ require(expected.getMessage().contains("issued stock role router"), "read-only FIT replay cannot qualify"); }
		System.out.println("ACADEMY_STOCK_ROLE_ROUTER/1 FIXED_MENU MATCHED_PAIR_DIRECTION INDEPENDENT_COVERAGE READ_ONLY_REFUSED");
	}

	private static void stockChallenger() throws Exception
	{
		final String field = AcademyInitialCurriculum072.STOCK_POLICY_FIELD + "\t";
		final String contextual = field + AcademyInitialCurriculum072.CONTEXTUAL_STOCK_POLICY;
		require(AcademyInitialCurriculumFit072.stockChallenger(List.of()) == RolePolicy.COMBINED
			&& AcademyInitialCurriculumFit072.stockChallenger(List.of(contextual)) == RolePolicy.CONTEXTUAL,
			"historical plans retain their combined intervention and the new profile is explicit");
		for (var invalid : List.of(List.of(field + "UNRECOGNIZED"), List.of(contextual, contextual)))
		{
			try
			{
				AcademyInitialCurriculumFit072.stockChallenger(invalid);
				throw new AssertionError("ambiguous stock challenger was accepted");
			}
			catch (java.io.IOException expected)
			{ require(expected.getMessage().contains("exact contextual stock challenger"), "reject the profile before native issue"); }
		}
		System.out.println("ACADEMY_STOCK_ROLE_POLICY/2 EXPLICIT_PROFILE UNKNOWN_AND_DUPLICATE_REFUSED");
	}

	private static void projectedPolicyDirection() throws Exception
	{
		final int sample = AcademyAdaptivePlanner.eligibleJobsPerStage(Product.CHOICE) / 2;
		final int fitWitnesses = AcademyAdaptivePlanner.STOCK_POLICY_FIT_WITNESSES;
		final int blindWitnesses = AcademyAdaptivePlanner.STOCK_POLICY_POSITIVE_WITNESSES;
		final var directionalFit = java.util.stream.IntStream.range(0, sample)
			.mapToObj(i -> i < fitWitnesses ? -.10d : 0d).toList();
		final var oneShort = java.util.stream.IntStream.range(0, sample)
			.mapToObj(i -> i < fitWitnesses - 1 ? -.10d : 0d).toList();
		require(AcademyAdaptivePlanner.stockPolicyFitDirection(directionalFit) == -1
			&& AcademyAdaptivePlanner.stockPolicyFitDirection(directionalFit.stream().map(v -> -v).toList()) == 1
			&& AcademyAdaptivePlanner.stockPolicyFitDirection(oneShort) == 0, "two-sided FIT spends the fixed false-selection budget");
		final var stockWins = java.util.stream.IntStream.range(0, sample)
			.mapToObj(i -> -AcademyInitialCurriculumFit072.projectedRetentionMargin(-.10d, i < blindWitnesses)).toList();
		final var mainlyEqualOpenings = java.util.stream.IntStream.range(0, sample)
			.mapToObj(i -> -AcademyInitialCurriculumFit072.projectedRetentionMargin(-.10d, i < blindWitnesses - 1)).toList();
		require(AcademyAdaptivePlanner.preference(stockWins) == 1d
			&& AcademyAdaptivePlanner.preference(mainlyEqualOpenings) != 1d
			&& AcademyAdaptivePlanner.policyBlindAccepts(mainlyEqualOpenings), "stock retention requires real changed-opening superiority");
		final String sign = "projectedPolicyDirection\t" + AcademyInitialCurriculum072.PROJECTED_POLICY_DIRECTION + "\t-1";
		final String candidate = "referenceArmPreference\t-1.0\tfrozenDirectionPreference\t1.0\tcandidate\tRETAIN_NATIVE_OPENING";
		final String stage = "stage\tBLIND\tevaluatedBlocks\t" + sample + "\tnativePairs\t" + sample + "\tcompleteProjectedPairs\t" + sample;
		final String gate = "projectedBlindRetentionGate\tNATIVE_STOCK_SUPERIORITY_WITH_CHANGED_OPENINGS";
		require(AcademyInitialCurriculumFit072.projectedDirection(List.of(sign, candidate, stage, gate)) == -1,
			"independent proof preserves the fixed stock direction");
		require(AcademyInitialCurriculumFit072.projectedDirection(List.of(sign.replace("\t-1", "\t1"),
			candidate.replace("RETAIN_NATIVE_OPENING", "FOLLOW_CURRENT_STOCK_PROJECTION"), stage)) == 1,
			"the projection remains available as the alternative frozen policy");
		try
		{
			AcademyInitialCurriculumFit072.projectedDirection(List.of(sign, candidate, stage));
			throw new AssertionError("retention proof without a superiority gate was accepted");
		}
		catch (java.io.IOException expected)
		{
			require(expected.getMessage().contains("independent superiority"), "missing native retention gate refused");
		}
		System.out.println("ACADEMY_PROJECTED_POLICY_DIRECTION/1 TWO_SIDED_FIT NATIVE_RETENTION CHANGED_OPENING_BLIND");
	}

	private static void policyEquivalence() throws Exception
	{
		final int size = AcademyAdaptivePlanner.eligibleJobsPerStage(Product.CHOICE) / 2;
		final var within = java.util.Collections.nCopies(size, .02d);
		final var outside = new java.util.ArrayList<>(within);
		outside.set(size - 1, -.026d);
		final var prefix = within.subList(0, size - 1);
		require(!AcademyAdaptivePlanner.stockPolicyFitReachable(prefix)
			&& AcademyInitialCurriculumFit072.policyEquivalenceReachable(prefix, false, 0)
			&& Double.isNaN(AcademyAdaptivePlanner.preference(prefix))
			&& AcademyAdaptivePlanner.preference(within) == 0d, "a neutral route remains open until the complete fixed panel");
		require(!AcademyInitialCurriculumFit072.policyEquivalenceReachable(outside, false, 0)
			&& !AcademyInitialCurriculumFit072.policyEquivalenceReachable(within, true, size - 1)
			&& AcademyInitialCurriculumFit072.policyEquivalenceReachable(within, true, size),
			"outside-margin results and unchanged BLIND openings cannot establish equivalence");

		final String sign = "projectedPolicyDirection\t" + AcademyInitialCurriculum072.PROJECTED_POLICY_DIRECTION + "\t0";
		final String candidate = "referenceArmPreference\t0.0\tfrozenDirectionPreference\t0.0\tcandidate\tRETAIN_STOCK_EQUIVALENT";
		final String phase = "stage\tBLIND\tevaluatedBlocks\t" + size + "\tnativePairs\t" + size + "\tcompleteProjectedPairs\t" + size;
		require(AcademyInitialCurriculumFit072.projectedDirection(List.of(sign, candidate, phase,
			AcademyInitialCurriculum072.POLICY_EQUIVALENCE_ROW, "differentOpeningsInFixedSample\t" + size)) == 0,
			"complete independent evidence freezes stock retention without claiming superiority");
		try
		{
			AcademyInitialCurriculumFit072.projectedDirection(List.of(sign, candidate, phase, AcademyInitialCurriculum072.POLICY_EQUIVALENCE_ROW,
				"differentOpeningsInFixedSample\t" + (size - 1)));
			throw new AssertionError("equivalence proof with incomplete interventions was accepted");
		}
		catch (java.io.IOException expected)
		{
			require(expected.getMessage().contains("distinct observed actions"), "incomplete independent intervention refused");
		}
		try
		{
			AcademyInitialCurriculumFit072.projectedDirection(List.of(sign, candidate, phase, AcademyInitialCurriculum072.POLICY_EQUIVALENCE_ROW,
				"differentOpeningsInFixedSample\t" + size, "projectedPolicyDirection\tFOREIGN_POLICY_RULE/1\t0"));
			throw new AssertionError("ambiguous policy directions were accepted");
		}
		catch (java.io.IOException expected)
		{
			require(expected.getMessage().contains("one frozen policy direction"), "mixed phase codecs refused");
		}
		System.out.println("ACADEMY_NATIVE_POLICY_EQUIVALENCE/1 FULL_SAMPLE CHANGED_OPENINGS FROZEN_STOCK");
	}

	private static void roleEquivalence(String[] args) throws Exception
	{
		require(args.length == 11 && Boolean.getBoolean("phantom.academy.standalone") && !Boolean.getBoolean("phantom.academy.live"),
			"--role-equivalence <owned run> <prior initial plan> <SHA> <Geo> <evaluator SHA> <new file> <four original FIT drivers>");
		final var root = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
		final var source = AcademyCampaign.plain(Path.of(args[2]));
		final var game = AcademyCampaign.plain(Path.of("."));
		final var geo = AcademyCampaign.plain(Path.of(args[4]));
		require(List.of(source, game, geo).stream().allMatch(path -> path.startsWith(root) && !path.equals(root))
			&& args[6].matches("[a-z0-9-]{1,64}") && AcademyCampaign.trainerPin().equals(args[5]), "owned native roster check");
		final var manifest = AcademyPassiveFamily072.manifest(source, args[3], AcademyInitialCurriculum072.SCHEMA);
		final var book = AcademyInitialCurriculumFit072.readRecipeBook(AcademyDiscoveryPlan072.table(source, manifest, AcademyInitialCurriculumFit072.RECIPES));
		System.setProperty("phantom.academy.root", root.toString());
		AcademyActors.bootstrap(game, geo);
		final var idle = AcademyActors.idleBaseline();
		require(!AcademyActions.sameStockRolePolicy(1, 1, true), "a party flag keeps the buff alternative reachable");
		final var domains = new java.util.HashSet<String>();
		try (var out = AcademyDiscoveryPlan072.writer(root.resolve(args[6] + ".tsv")))
		{
			row(out, AcademyNativeEpisode.STOCK_ROLE_EQUIVALENCE, args[3], args[5], "NO_COURSE_CREDIT");
			row(out, "driver", "context", "left", "opponents", "inParty", "sameRolePolicy", "nativeCombatAttempts");
			for (String id : List.of(args[7], args[8], args[9], args[10]))
			{
				final var recipeEntry = book.get(id);
				require(recipeEntry != null && recipeEntry.stage() == AcademyInitialCurriculum072.Stage.FIT, "original FIT only");
				final var recipe = recipeEntry.originalRecipe();
				final var objective = AcademyObjectivePlan.decode(id);
				require(objective.matchesFixture(recipe) && recipe.setup() != null && recipe.setup().statuses().isEmpty(),
					"exact ordinary native inputs");
				final boolean expected = AcademyNativeEpisode.equivalentStockRoleVariants(recipe);
				final String context = AcademyNativeEpisode.stockPolicyContext(recipe.setup());
				try (var actors = AcademyActors.open(recipe, 0, objective.distance(), objective.weaponFamily(), recipe.setup().encounter()))
				{
					final int opponents = actors.right().size() + actors.monsters().size();
					final boolean party = actors.left().getFirst().isInParty();
					final boolean actual = AcademyActions.sameStockRolePolicy(actors.left().size(), opponents, party);
					require(actual == expected && domains.add(context + "/" + actual), "stock proof agrees with the actual native roster");
					row(out, id, context, actors.left().size(), opponents, party, actual, 0);
				}
				AcademyActors.requireIdle(idle);
			}
			require(domains.equals(java.util.Set.of("PVE/true", "PVE/false", "PVP/true", "PVP/false")), "both sides of the solo and target roster boundary");
		}
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void run(String[] args) throws Exception
	{
		require(args.length == 7 && Boolean.getBoolean("phantom.academy.standalone"),
			"<owned run> <panel> <panel SHA> <programme> <geo> <trainer SHA> <new result name>");
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final Path panel = AcademyCampaign.plain(Path.of(args[1]));
		final Path geo = AcademyCampaign.plain(Path.of(args[4]));
		final Path game = AcademyCampaign.plain(Path.of("."));
		require(!Boolean.getBoolean("phantom.academy.live") && panel.startsWith(root) && !panel.equals(root)
			&& geo.startsWith(root) && !geo.equals(root) && game.startsWith(root) && !game.equals(root)
			&& args[6].matches("[a-z0-9-]{1,64}") && AcademyCampaign.trainerPin().equals(args[5]), "isolated tactical FIT");
		final Path result = root.resolve(args[6] + ".tsv");
		require(!Files.exists(result), "new tactical FIT result");
		final Path summary = AcademyCampaign.plain(panel.resolve("summary.tsv"));
		require(digest(summary).equals(args[2]), "tactical panel pin");
		final var manifest = Files.readAllLines(summary);
		require(manifest.getFirst().equals(AcademyTacticalCurriculum072.SCHEMA)
			&& AcademyKnowledge.enginePin().equals(AcademyDiscoveryProbe072.entry(manifest, "evaluationEngine"))
			&& AcademyKnowledge.stockPin(game, true).equals(AcademyDiscoveryProbe072.entry(manifest, "evaluationStock"))
			&& AcademyOrdinaryGeometry.fingerprint(geo).equals(AcademyDiscoveryProbe072.entry(manifest, "evaluationGeo")),
			"same FIT engine, stock and Geo");
		final var slots = new HashMap<String, Slot>();
		try (var in = Files.newBufferedReader(AcademyDiscoveryPlan072.table(panel, manifest, "FIT.tsv")))
		{
			require(AcademyTacticalCurriculum072.ORDERS.equals(in.readLine()), "FIT order columns");
			for (String line; (line = in.readLine()) != null;)
			{
				final var fields = line.split("\t", -1);
				require(fields.length == 5, "FIT work order");
				final var objective = AcademyObjectivePlan.decode(fields[2]);
				require(objective.domain() == 'o' && objective.blindFixturePin().isEmpty() && objective.fixturePin().equals(fields[3]),
					"FIT preserves original holdouts");
				final String role;
				if (objective.support() && objective.product() == Product.GROUP && objective.effect().equals("HEAL")) { role = "GROUP_HEAL"; }
				else if (objective.first() == 0 && fields[0].endsWith("ONE:PHYSICAL_DAMAGE,THREAT"))
				{
					role = objective.product() == Product.GROUP ? "GROUP_OFFENSE" : "CHOICE_OFFENSE";
				}
				else { continue; }
				// Select one higher-pressure contrast per role from the sealed FIT panel.
				final var slot = new Slot(fields[0], fields[1], objective, Long.parseLong(fields[4]));
				slots.merge(role, slot, (a, b) -> slotOrder().compare(a, b) >= 0 ? a : b);
			}
		}
		require(slots.size() == 3, "all three prospective FIT roles");
		final var selected = slots.values().stream().collect(Collectors.toMap(s -> s.objective().id(), s -> s));
		final var recipes = new HashMap<String, Recipe>();
		final var index = AcademyProgram070.visitDriverRecipes(Path.of(args[3]), o -> selected.containsKey(o.id()), (objective, recipe) ->
		{
			if (recipe != null) { recipes.put(objective.id(), recipe); }
		});
		require(index.index().equals(AcademyDiscoveryProbe072.entry(manifest, "index")) && recipes.keySet().equals(selected.keySet()),
			"accepted index and original recipes for FIT panel");
		System.setProperty("phantom.academy.root", root.toString());
		AcademyActors.bootstrap(game, geo);
		final var idle = AcademyActors.idleBaseline();
		int attempts = 0, exactPairs = 0;
		try (var out = AcademyDiscoveryPlan072.writer(result))
		{
			row(out, "ACADEMY_TACTICAL_PANEL_FIT_PROBE/1", args[2], index.index(), args[5]);
			row(out, "scope", "FIT_PROBE_ONLY", "NO_RECEIPT_CREDIT");
			row(out, "role", "unit", "layout", "driver", "fixture", "seed", "firstGate", "secondGate", "nativePair", "nativeDelta",
				"numericProjection", "numericDelta", "physicalAttempts", "nativeWallMs");
			for (var entry : new java.util.TreeMap<>(slots).entrySet())
			{
				final var slot = entry.getValue();
				final var objective = slot.objective();
				final var original = recipes.get(objective.id());
				require(objective.matchesFixture(original) && original.durationSeconds() <= 15, "bounded ordinary arena FIT");
				final var recipe = Job.schedule(original, slot.seed(), original.durationSeconds(), false, false);
				final var a = AcademyTacticalModelChecks.arm(objective, recipe, true);
				final String firstGate = AcademyAdaptivePlanner.firstArmRefusal(objective, true, a.nativeResult());
				final var b = firstGate.isEmpty() ? AcademyTacticalModelChecks.arm(objective, recipe, false) : null;
				final String secondGate = b == null ? "SKIPPED_BY_FIRST_ARM_GATE" : AcademyAdaptivePlanner.firstArmRefusal(objective, false, b.nativeResult());
				final boolean pair = b != null && secondGate.isEmpty() && a.nativeResult().opening().initial().equals(b.nativeResult().opening().initial())
					&& a.nativeResult().opening().relation().equals(b.nativeResult().opening().relation());
				final double delta = pair ? AcademyAdaptivePlanner.utility(objective, b.nativeResult())
					- AcademyAdaptivePlanner.utility(objective, a.nativeResult()) : Double.NaN;
				final var model = AcademyTacticalProjection.evaluate(objective, a.input());
				attempts += b == null ? 1 : 2;
				if (pair) { exactPairs++; }
				row(out, entry.getKey(), slot.unit(), slot.layout(), objective.id(), objective.fixturePin(), slot.seed(),
					gate(firstGate), gate(secondGate), pair, delta, model.status(), model.difference(), b == null ? 1 : 2,
					(a.wallNanos() + (b == null ? 0 : b.wallNanos())) / 1_000_000d);
			}
			row(out, "summary", "physicalAttempts", attempts, "completePairs", exactPairs, "credited", 0);
		}
		AcademyActors.requireIdle(idle);
		StockCombatTrainingCapture.requireDatabaseFree();
		System.out.printf("ACADEMY_TACTICAL_PANEL_FIT_PROBE physicalAttempts=%d completePairs=%d nativeCredit=0%n", attempts, exactPairs);
	}

	private static Comparator<Slot> slotOrder()
	{
		return Comparator.<Slot>comparingInt(s -> s.objective().rightSize()).thenComparingInt(s -> s.objective().leftSize())
			.thenComparing(s -> s.objective().id());
	}

	private static String gate(String refusal) { return refusal.isEmpty() ? "NATIVE_ARM_ADMITTED" : refusal; }

	private AcademyTacticalCurriculum072Checks() { }
}
