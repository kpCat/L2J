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
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Counterfactual scheduling replay. The archived requests are evidence; replay itself publishes nothing. */
public final class AcademySoulDebit072Checks
{
	private record Observation(Result result, String pin) { }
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
		if ((args.length != 6 && !mp) || !Boolean.getBoolean("phantom.academy.standalone"))
		{
			throw new IllegalArgumentException("Usage: AcademySoulDebit072Checks <owned run> <source069> <archived course> "
				+ "<acceptance file> <acceptance SHA> <engine SHA> [--mp <accepted baseline> <original baseline>]");
		}
		final Path owned = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final Path stock = AcademyCampaign.plain(Path.of("."));
		if (!stock.startsWith(owned) || stock.equals(owned) || !args[5].equals(AcademyKnowledge.enginePin()))
		{ throw new IOException("ACADEMY_072_SOUL_INPUTS"); }
		AcademyCampaign.loadCatalogueStock(stock, true);
		final var cases = readCases(AcademyCampaign.plain(Path.of(args[2])), Path.of(args[3]), args[4], stock,
			mp ? AcademyKnowledge.MP_DEBIT : AcademyStockDebit071.SOUL_COMPONENT);
		require(!cases.isEmpty(), "accepted target-only FIT requests");
		if (mp)
		{
			checkMp(cases, stock, Path.of(args[7]), Path.of(args[8]));
			return;
		}
		final Path source = Path.of(args[1]);
		final var baseline = AcademyStockDebit071.auditedRules(stock, source);
		final var prior = AcademyStockDebit071.auditedRules072(stock, source);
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
				require(accept(fallback, 0, new Observation(disagreeing, first.pin())) && fallback.hasOpen(), "disagreeing stock cost");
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

	private static List<Course> readCases(Path course, Path acceptance, String expected, Path stock, String component) throws Exception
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
		final String selector = "~" + AcademyObjectivePlan.componentSelector(component);
		final var cases = new TreeMap<String, Course>();
		for (int i = 0; i < ledger.cursor(); i++)
		{
			final String[] frame = ledger.closed().get(i).split("\n", -1);
			final Job job = Job.decode(frame[0]);
			if (job.phase() != AcademyObjectivePlan.Phase.FIT || job.recipe().holdout() || !job.objectiveId().endsWith(selector)
				|| !AcademyObjectivePlan.decode(job.objectiveId()).blindFixturePin().isEmpty()) { continue; }
			final String name = String.format(Locale.ROOT, "%05d", i);
			final String request = read(course.resolve("receipts/" + name + ".request"), Job.REQUEST_LIMIT);
			final String receipt = read(course.resolve("receipts/" + name + ".tsv"), AcademyCampaign.RESULT_LIMIT);
			final String pin = digest(receipt);
			require(job.index() == i && frame.length == 3 && pin.equals(frame[1]) && request.equals(partial.manifest() + "\n" + frame[0] + "\n"),
				"receipt and request pins");
			final var sequence = cases.computeIfAbsent(job.objectiveId(), _ -> new Course(partial.manifest(), job, new ArrayList<>()));
			sequence.observations().add(new Observation(AcademyCampaignWorker.decode(receipt, partial.manifest(), job), pin));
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
