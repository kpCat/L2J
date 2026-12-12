package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Result;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Counterfactual scheduling replay. The archived requests are evidence; replay itself publishes nothing. */
public final class AcademySoulDebit072Checks
{
	private record Observation(Job job, Result result, String pin) { }
	private record Course(String manifest, Job job, List<Observation> observations) { }

	public static void main(String[] args)
	{
		int exit = 1;
		try
		{
			run(args);
			exit = 0;
		}
		catch (Exception | LinkageError | AssertionError e) { e.printStackTrace(System.err); }
		finally
		{
			ThreadPool.shutdown();
			System.exit(exit);
		}
	}

	private static void run(String[] args) throws Exception
	{
		final boolean mp = args.length == 9 && args[6].equals("--mp");
		final boolean casts = args.length == 7 && args[6].equals("--owner-cast");
		final boolean pairs = args.length == 7 && args[6].equals("--pair-screen");
		final boolean nativeCasts = args.length == 10 && args[3].equals("--native-owner-cast");
		if ((args.length != 6 && !mp && !casts && !pairs && !nativeCasts) || !Boolean.getBoolean("phantom.academy.standalone"))
		{
			throw new IllegalArgumentException("Usage: AcademySoulDebit072Checks <owned run> <source069> <archived course> "
				+ "<acceptance file> <acceptance SHA> <engine SHA> [--mp <accepted baseline> <original baseline>|--owner-cast|--pair-screen] or "
				+ "<owned run> <source069> <programme> --native-owner-cast <geo> <engine SHA> <accepted index SHA> <producer skill> <PvE driver> <PvP driver>");
		}
		final Path owned = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final Path stock = AcademyCampaign.plain(Path.of("."));
		if (!stock.startsWith(owned) || stock.equals(owned) || !args[5].equals(AcademyKnowledge.enginePin()))
		{ throw new IOException("ACADEMY_072_SOUL_INPUTS"); }
		if (nativeCasts)
		{
			checkNativeOwnerCasts(owned, stock, Path.of(args[1]), Path.of(args[2]), Path.of(args[4]), args[6],
				Integer.parseInt(args[7]), Set.of(args[8], args[9]));
			return;
		}
		AcademyCampaign.loadCatalogueStock(stock, true);
		final var cases = readCases(AcademyCampaign.plain(Path.of(args[2])), Path.of(args[3]), args[4], stock,
			casts || pairs ? null : mp ? AcademyKnowledge.MP_DEBIT : AcademyStockDebit071.SOUL_COMPONENT, pairs);
		require(!cases.isEmpty(), "accepted target-only FIT requests");
		if (pairs)
		{
			checkArchivedPairs(cases);
			return;
		}
		if (mp)
		{
			checkMp(cases, stock, Path.of(args[7]), Path.of(args[8]));
			return;
		}
		final Path source = Path.of(args[1]);
		final var baseline = AcademyStockDebit071.auditedRules(stock, source);
		final var prior = AcademyStockDebit071.auditedRules072(stock, source);
		if (casts)
		{
			checkOwnerCasts(cases, baseline, prior);
			return;
		}
		int oldRequests = 0, newRequests = 0, closedProducts = 0;
		for (Course course : cases)
		{
			final var ordinary = planner(course, course.job().objectiveId(), baseline);
			final var modeled = planner(course, course.job().objectiveId(), prior);
			int oldCount = 0, newCount = 0;
			Observation first = null;
			for (Observation observation : course.observations())
			{
				if (accept(ordinary, oldCount, observation)) { oldCount++; }
				if (accept(modeled, newCount, observation))
				{
					newCount++;
					if (!modeled.hasOpen()) { first = observation; }
				}
			}
			if (first == null) { continue; }
			final var definition = AcademyObjectivePlan.decode(course.job().objectiveId());
			final var nativeRank = AcademyMechanisticModel.rank(definition.first(), definition.firstRank());
			final var component = first.result().opening().relation() + "!" + AcademyStockDebit071.SOUL_COMPONENT;
			final double amount = AcademyAdaptivePlanner.componentValues(definition, first.result()).get(component);
			require(AcademyMechanisticModel.souls(nativeRank, (int) -amount).orElseThrow() == -amount
				&& AcademyMechanisticModel.souls(nativeRank, nativeRank.getMaxSoulConsumeCount() + 1).isEmpty()
				&& AcademyMechanisticModel.souls(nativeRank, 0).isEmpty()
				&& prior.proof(definition, first.result(), component, amount - 1).isEmpty(), "rank, pool and wrong debit controls");
			final var checkpoint = modeled.checkpoint();
			final var terminal = checkpoint.get(course.job().objectiveId());
			require(terminal != null && terminal.terminal() && modeled.witnesses().isEmpty(), "deterministic component with no empirical row");
			final var driver = AcademyProgram070.driver(course.job().objectiveId());
			final var discover = planner(course, driver, prior);
			require(accept(discover, 0, first), "discovery receipt");
			final var trials = new HashMap<String, AcademyProgram070.Trial>();
			for (var e : discover.checkpoint().entrySet())
			{ trials.put(e.getKey(), AcademyProgram070.mergeTrial(null, e.getKey(), e.getValue(), Map.of(), Set.of())); }
			final long[] counts = AcademyProgram070.counts(List.of(driver), trials, new long[24]);
			require(counts[15] == 1 && counts[24] == 0 && trials.get(course.job().objectiveId()).exact()
				&& discover.witnesses().isEmpty(), "residual components stay open");

			final var original = planner(course, course.job().objectiveId(), baseline);
			require(accept(original, 0, first), "first archived FIT");
			final var restored = planner(course, course.job().objectiveId(), prior);
			restored.restore(original.checkpoint(), digest(course.manifest()), "-");
			require(accept(restored, 0, first), "inherited FIT");
			final var inherited = restored.checkpoint().get(course.job().objectiveId());
			require(!inherited.terminal() && inherited.parent().equals(original.checkpoint().get(course.job().objectiveId()).pin()),
				"retained partial state");

			oldRequests += oldCount;
			newRequests += newCount;
			closedProducts++;
		}
		require(closedProducts > 0 && oldRequests > newRequests, "dedicated reservation reduction");
		StockCombatTrainingCapture.requireDatabaseFree();
		System.out.printf(Locale.ROOT, "ACADEMY_072_SOUL_COUNTERFACTUAL\tproducts=%d\tbaselineFIT=%d\tfactorizedFIT=%d\t"
			+ "omittedTargetReservations=%d\tverifiedRowsAdded=0\tglobalJobsSaved=UNKNOWN%n",
			closedProducts, oldRequests, newRequests, oldRequests - newRequests);
	}

	private static void checkArchivedPairs(List<Course> cases) throws IOException
	{
		final var refusals = new TreeMap<String, Integer>();
		int complete = 0, skipped = 0, unmatched = 0;
		long recordedMillisOmitted = 0;
		for (Course course : cases)
		{
			final var objective = AcademyObjectivePlan.decode(course.job().objectiveId());
			final List<Observation> observations = course.observations();
			for (int index = 0; index < observations.size(); index++)
			{
				final Observation first = observations.get(index);
				if (index + 1 == observations.size()) { unmatched++; break; }
				final Observation second = observations.get(index + 1);
				if (first.job().round() != second.job().round() || first.job().recipe().seed() != second.job().recipe().seed()
					|| first.job().baseline() == second.job().baseline()
					|| !Job.fixturePin(first.job().recipe()).equals(Job.fixturePin(second.job().recipe())))
				{ unmatched++; continue; }
				index++;
				complete++;
				final String refusal = AcademyAdaptivePlanner.firstArmRefusal(objective, first.job().baseline(), first.result());
				if (refusal.isEmpty()) { continue; }
				refusals.merge(refusal, 1, Integer::sum);
				recordedMillisOmitted += second.result().elapsedMillis();
				skipped++;
			}
		}
		require(complete > 0 && skipped > 0, "sealed complete FIT pairs include a provably ineligible first arm");
		StockCombatTrainingCapture.requireDatabaseFree();
		System.out.printf(Locale.ROOT, "ACADEMY_072_PAIRED_FIRST_ARM_ARCHIVE complete=%d unmatched=%d oldJobs=%d screenedJobs=%d "
			+ "omittedCounterparts=%d sumRecordedSceneMillis=%d refused=%s verifiedRowsAdded=0 courseJobsSaved=UNKNOWN%n",
			complete, unmatched, complete * 2, complete * 2 - skipped, skipped, recordedMillisOmitted, refusals);
	}

	private static void checkOwnerCasts(List<Course> cases, AcademyStockDebit071.Rules legacy, AcademyStockDebit071.Rules candidate) throws IOException
	{
		final int archivedFitLimit = AcademyAdaptivePlanner.eligibleJobsPerStage(AcademyKnowledge.Product.EFFECT) - 1;
		final var counted = new HashMap<String, Integer>();
		int baselineJobs = 0, legacyJobs = 0, newJobs = 0, qualifiedCases = 0, masteryRefusals = 0;
		for (Course course : cases)
		{
			final var objective = AcademyObjectivePlan.decode(course.job().objectiveId());
			if (objective.itemId() != 0 || !objective.linkedSource().isEmpty()) { continue; }
			final var rank = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
			if (rank == null) { continue; }
			final var item = AcademyStockDebit071.itemCost(rank);
			final var suffixes = new ArrayList<String>();
			if (item != null) { suffixes.add(item.component()); }
			suffixes.add(AcademyStockDebit071.CLOCK_COMPONENT);
			for (String suffix : suffixes)
			{
				final var values = new ArrayList<Observation>();
				String target = "";
				for (Observation observation : course.observations())
				{
					final var result = observation.result();
					if (result.opening() == null || !result.outcome().equals("MEASURED")) { continue; }
					final String component = result.opening().relation() + "!" + suffix;
					final Double amount = AcademyAdaptivePlanner.componentValues(objective, result).get(component);
					if (amount == null) { continue; }
					if (suffix.equals(AcademyStockDebit071.CLOCK_COMPONENT) && rank.isStaticReuse() && !rank.isStatic())
					{
						require(candidate.proof(objective, result, component, amount).isEmpty(), "static reuse alone still allows mastery");
						masteryRefusals++;
					}
					final String proof = candidate.proof(objective, result, component, amount);
					if (proof.isEmpty() || proof.equals(legacy.proof(objective, result, component, amount))) { continue; }
					require(candidate.proof(objective, result, component, amount + 7).isEmpty(), "different observed amount rejected");
					target = AcademyAdaptivePlanner.discoveredComponent(objective, component);
					values.add(observation);
				}
				if (values.size() < 2 || counted.containsKey(target)) { continue; }
				counted.put(target, values.size());
				final var untreated = planner(course, target, AcademyStockDebit071.Rules.NONE);
				final var old = planner(course, target, legacy);
				final var factored = planner(course, target, candidate);
				int a = 0, b = 0, c = 0;
				for (Observation observation : values)
				{
					if (a < archivedFitLimit && accept(untreated, a, observation)) { a++; }
					if (b < archivedFitLimit && accept(old, b, observation)) { b++; }
					if (accept(factored, c, observation)) { c++; }
				}
				final var state = factored.checkpoint().get(target);
				require(c == 1 && state.terminal() && factored.witnesses().isEmpty()
					&& AcademyProgram070.mergeTrial(null, target, state, Map.of(), Set.of()).exact(), "native operation accepted as stock only");
				baselineJobs += a;
				legacyJobs += b;
				newJobs += c;
				qualifiedCases++;
				System.out.printf(Locale.ROOT, "ACADEMY_072_OWNER_CAST_CASE rank=%d:%d component=%s unmodeledFIT=%d legacyFIT=%d candidateFIT=%d%n",
					rank.getId(), rank.getLevel(), suffix, a, b, c);
			}
		}
		require(qualifiedCases > 0 && baselineJobs > newJobs && masteryRefusals > 0, "archived positive and mastery counterexamples");
		System.out.printf(Locale.ROOT, "ACADEMY_072_OWNER_CAST_REPLAY components=%d unmodeledFIT=%d legacyFIT=%d candidateFIT=%d "
			+ "masteryRefusals=%d verifiedRowsAdded=0 courseJobsSaved=UNKNOWN%n", qualifiedCases, baselineJobs, legacyJobs, newJobs, masteryRefusals);
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkNativeOwnerCasts(Path owned, Path stock, Path source, Path programme, Path geoInput,
		String index, int producer, Set<String> drivers) throws Exception
	{
		final Path geo = AcademyCampaign.plain(geoInput);
		require(geo.startsWith(owned) && !geo.equals(owned), "owned geo");
		final var fixtures = new TreeMap<String, AcademyCampaign.Recipe>();
		final var accepted = AcademyProgram070.visitDriverRecipes(programme, objective -> drivers.contains(objective.id()), (objective, recipe) ->
		{
			if (recipe != null) { fixtures.put(objective.id(), recipe); }
		});
		require(accepted.index().equals(index) && fixtures.keySet().equals(drivers), "two pinned non-holdout curriculum fixtures");
		System.setProperty("phantom.academy.root", owned.toString());
		AcademyActors.bootstrap(stock, geo);
		final var world = AcademyActors.idleBaseline();
		final var legacy = AcademyStockDebit071.auditedRules(stock, source);
		final var candidate = AcademyStockDebit071.auditedRules072(stock, source);
		for (var entry : fixtures.entrySet())
		{
			final var objective = AcademyObjectivePlan.decode(entry.getKey());
			final var rank = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
			final var cost = AcademyStockDebit071.itemCost(rank);
			require(objective.component() && objective.single() && cost != null, "ordinary component and exact rank consume stock item");
			int measured = 0;
			for (int sample = 0; sample < 3; sample++)
			{
				final var recipe = Job.schedule(entry.getValue(), 17401L + sample, 12, false, false);
				try (var scene = AcademyActors.open(recipe, 0, objective.distance(), objective.weaponFamily(), objective.encounter(), false, rank, false, null))
				{
					final var actor = scene.left().getFirst();
					require(AcademyTactics.trainingSkill(actor, rank.getId()) == rank, "actor knows the exact stock rank");
					if (actor.getInventory().getInventoryItemCount(cost.item(), -1) < cost.count())
					{
						final var producing = AcademyTactics.trainingSkill(actor, producer);
						final var grant = AcademyMechanics.reagentGrant(producing);
						require(grant != null && grant.id() == cost.item() && grant.count() >= cost.count(), "exact stock reagent producer");
						final var supply = AcademyScenario066.measure(scene, recipe, producing, AcademyScenario066.Target.SELF, null, () -> false);
						require(supply.outcome().equals("MEASURED"), "native reagent production " + supply.outcome());
					}
					final long before = actor.getInventory().getInventoryItemCount(cost.item(), -1);
					require(before >= cost.count() && AcademyMechanisticModel.reagent(actor, rank).orElseThrow().equals(cost),
						"native fixture inventory and exact rank");
					final var result = AcademyScenario066.measure(scene, recipe, rank, AcademyScenario066.target(rank), null, () -> false);
					require(result.outcome().equals("MEASURED"), "native owner cast " + result.outcome());
					final long remaining = actor.getInventory().getInventoryItemCount(cost.item(), -1);
					final String component = result.opening().relation() + "!" + cost.component();
					final Double amount = AcademyAdaptivePlanner.componentValues(objective, result).get(component);
					require(remaining == before - cost.count() && amount != null && amount == -cost.count()
						&& legacy.proof(objective, result, component, amount).isEmpty()
						&& !candidate.proof(objective, result, component, amount).isEmpty()
						&& candidate.proof(objective, result, component, amount - 1).isEmpty(), "new rank native parity and negative debit");
					if (remaining > 0) { require(actor.destroyItemByItemId(null, cost.item(), remaining, null, false), "native inventory drain"); }
					require(AcademyMechanisticModel.reagent(actor, rank).isEmpty(), "insufficient native inventory");
					measured++;
				}
			}
			System.out.printf(Locale.ROOT, "ACADEMY_072_NATIVE_OWNER_CAST driver=%s measured=%d legacyRecognized=0 candidateRecognized=%d "
				+ "requiredByRule=1 verifiedRowsAdded=0%n", entry.getKey(), measured, measured);
		}
		AcademyActors.requireIdle(world);
	}

	private static void checkMp(List<Course> cases, Path stock, Path current, Path original) throws Exception
	{
		final String stockPin = AcademyKnowledge.stockPin(stock, true);
		final var qualified = AcademyKnowledge.load(current, stockPin);
		final var withoutDonors = AcademyKnowledge.load(original, stockPin);
		final String currentPin = current.getFileName().toString(), originalPin = original.getFileName().toString();
		int baseline = 0, candidate = 0, reused = 0, missing = 0;
		for (Course course : cases)
		{
			final String id = course.job().objectiveId();
			final var old = planner(course, id, AcademyStockDebit071.Rules.NONE, qualified, currentPin);
			final var modeled = planner(course, id, AcademyStockDebit071.Rules.NONE, qualified, currentPin);
			modeled.enableQualifiedMpReuse();
			final var unproven = planner(course, id, AcademyStockDebit071.Rules.NONE, withoutDonors, originalPin);
			unproven.enableQualifiedMpReuse();
			int oldCount = 0, newCount = 0, unprovenCount = 0;
			Observation first = null;
			for (Observation observation : course.observations())
			{
				if (accept(old, oldCount, observation)) { oldCount++; }
				if (accept(unproven, unprovenCount, observation)) { unprovenCount++; }
				if (accept(modeled, newCount, observation))
				{
					newCount++;
					if (!modeled.hasOpen()) { first = observation; }
				}
			}
			require(unprovenCount == oldCount, "no reuse from the original baseline");
			if (first != null)
			{
				final var state = modeled.checkpoint().get(id);
				final var accepted = AcademyProgram070.mergeTrial(null, id, state, Map.of(), Set.of());
				AcademyProgram070.verifyQualifiedMpReuse(id, state, qualified);
				try
				{
					AcademyProgram070.verifyQualifiedMpReuse(id, state, withoutDonors);
					throw new AssertionError("ACADEMY_072_MP_REPLAY accepted absent baseline proof");
				}
				catch (IOException rejection)
				{
					require(rejection.getMessage().startsWith("ACADEMY_072_STOCK_MP_BASELINE_PROOF"), "frozen generation required at acceptance");
				}
				final var counts = AcademyProgram070.counts(List.of(AcademyProgram070.driver(id)), Map.of(id, accepted), new long[24]);
				require(newCount == 1 && accepted.mpReused() && modeled.witnesses().isEmpty()
					&& counts[12] == 0 && counts[24] == 0 && counts[25] == 0, "typed dependency, no new verified row or driver");
				final var observed = first.result();
				final var changedCost = new HashMap<>(observed.metrics());
				changedCost.compute("primitiveStockCastMp", (_, cost) -> cost * 1.25);
				final var disagreeing = new Result(observed.outcome(), observed.actions(), observed.leftSurvivors(),
					observed.rightSurvivors(), observed.elapsedMillis(), changedCost, observed.opening(), observed.atoms(), observed.recipients());
				final var fallback = planner(course, id, AcademyStockDebit071.Rules.NONE, qualified, currentPin);
				fallback.enableQualifiedMpReuse();
				require(accept(fallback, 0, new Observation(first.job(), disagreeing, first.pin())) && fallback.hasOpen(), "disagreeing stock cost");
				final var partial = fallback.checkpoint().get(id);
				final var resumed = planner(course, id, AcademyStockDebit071.Rules.NONE, qualified, currentPin);
				resumed.enableQualifiedMpReuse();
				resumed.restore(fallback.checkpoint(), digest(course.manifest()), currentPin);
				require(accept(resumed, 0, first) && resumed.hasOpen() && resumed.checkpoint().get(id).parent().equals(partial.pin()),
					"fresh FIT reuse never retires an inherited FIT");
				reused++;
			}
			else
			{
				require(newCount == oldCount, "unqualified native context retains native queue");
				missing++;
			}
			baseline += oldCount;
			candidate += newCount;
		}
		require(reused > 0 && missing > 0 && candidate < baseline, "both replay paths and a reservation reduction");
		StockCombatTrainingCapture.requireDatabaseFree();
		System.out.printf(Locale.ROOT, "ACADEMY_072_MP_REPLAY\tacceptedBaseline=%s\toriginalBaseline=%s\tcontexts=%d\t"
			+ "reusedQualified=%d\tretainedNative=%d\tbaselineFIT=%d\tcandidateFIT=%d\tomittedTargetReservations=%d\t"
			+ "verifiedRowsAdded=0\tindependentSavings=UNKNOWN%n", currentPin, originalPin, cases.size(), reused, missing,
			baseline, candidate, baseline - candidate);
	}

	private static List<Course> readCases(Path course, Path acceptance, String expected, Path stock, String component, boolean pairs) throws Exception
	{
		final String raw = read(AcademyCampaign.plain(acceptance), 4096);
		require(digest(raw).equals(expected), "accepted prefix pin");
		final var partial = AcademyProgram070.PartialAcceptance.parse(raw);
		final String manifestRaw = read(course.resolve("manifest.tsv"), AcademyCampaign.MANIFEST_LIMIT);
		final var manifest = AcademyCampaign.Manifest.parse(manifestRaw);
		require(digest(manifestRaw).equals(partial.manifest()) && course.equals(manifest.course())
			&& AcademyKnowledge.stockPin(stock, true).equals(manifest.stockPin()) && AcademyKnowledge.enginePin().equals(manifest.engine()),
			"archive manifest and native pins");
		final var ledger = new CombatTrainingCourseLedger(course, partial.manifest(), manifest.limits().episodes(), false, true);
		require(ledger.active() == null && ledger.cursor() == partial.jobs() && ledger.proof().equals(partial.checkpoint()), "accepted durable prefix");
		final String selector = component == null ? null : "~" + AcademyObjectivePlan.componentSelector(component);
		final var cases = new TreeMap<String, Course>();
		for (int i = 0; i < ledger.cursor(); i++)
		{
			final String[] frame = ledger.closed().get(i).split("\n", -1);
			final Job job = Job.decode(frame[0]);
			if (job.phase() != AcademyObjectivePlan.Phase.FIT || job.recipe().holdout()
				|| selector != null && !job.objectiveId().endsWith(selector)) { continue; }
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			if (!objective.blindFixturePin().isEmpty()) { continue; }
			if (pairs)
			{
				if (objective.product() == AcademyKnowledge.Product.EFFECT || objective.fixturePin().isEmpty()) { continue; }
			}
			else if (selector == null)
			{
				if (!objective.component() || !objective.single() || objective.first() <= 0) { continue; }
				final var rank = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
				if (rank == null || AcademyStockDebit071.itemCost(rank) == null && !rank.isStaticReuse() && !rank.isStatic()) { continue; }
			}
			final String name = String.format(Locale.ROOT, "%05d", i);
			final String request = read(course.resolve("receipts/" + name + ".request"), Job.REQUEST_LIMIT);
			final String receipt = read(course.resolve("receipts/" + name + ".tsv"), AcademyCampaign.RESULT_LIMIT);
			final String pin = digest(receipt);
			require(job.index() == i && frame.length == 3 && pin.equals(frame[1]) && request.equals(partial.manifest() + "\n" + frame[0] + "\n"),
				"receipt and request pins");
			final var sequence = cases.computeIfAbsent(job.objectiveId(), _ -> new Course(partial.manifest(), job, new ArrayList<>()));
			sequence.observations().add(new Observation(job, AcademyCampaignWorker.decode(receipt, partial.manifest(), job), pin));
		}
		return List.copyOf(cases.values());
	}

	private static AcademyAdaptivePlanner planner(Course course, String id, AcademyStockDebit071.Rules rules) throws IOException
	{
		return planner(course, id, rules, null, AcademyContinuation.EMPTY);
	}

	private static AcademyAdaptivePlanner planner(Course course, String id, AcademyStockDebit071.Rules rules, AcademyKnowledge previous,
		String baseline) throws IOException
	{
		final var limits = new AcademyCampaignPlan.Limits(128, 1, 60, 600, 128, 512, 1, 72,
			List.of("coliseum", "giran"), List.of("ordinary"), List.of(id), true, true, true);
		final var result = new AcademyAdaptivePlanner(limits, List.of(id), previous, Set.of(),
			Map.of(AcademyObjectivePlan.decode(id).fixturePin(), course.job().recipe()));
		result.bindExactDebit(rules);
		result.restore(Map.of(), course.manifest(), baseline);
		return result;
	}

	private static boolean accept(AcademyAdaptivePlanner planner, int index, Observation observation) throws IOException
	{
		final var jobs = planner.next(index, 1);
		if (jobs.isEmpty()) { return false; }
		require(jobs.getFirst().phase() == AcademyObjectivePlan.Phase.FIT, "FIT archive used only for FIT");
		planner.accept(jobs.getFirst(), observation.result(), observation.pin());
		return true;
	}

	private static void require(boolean condition, String message) throws IOException
	{
		if (!condition) { throw new IOException("ACADEMY_072_SOUL_REPLAY " + message); }
	}

	private AcademySoulDebit072Checks() { }
}
