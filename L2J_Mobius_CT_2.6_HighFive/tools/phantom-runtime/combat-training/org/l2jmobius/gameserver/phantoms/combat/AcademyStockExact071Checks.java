package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;

import java.nio.file.Path;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;

/** Read-only test with a real archived cast. Reusing it here exercises the planner, not training. */
public final class AcademyStockExact071Checks
{
	public static void main(String[] args) throws Exception
	{
		final Path stock = Path.of(args[0]), course = Path.of(args[1]);
		final var rules = AcademyStockDebit071.auditedRules(stock, course);
		final String receipt = read(course.resolve("receipts/01083.tsv"), AcademyCampaign.RESULT_LIMIT);
		final var lines = receipt.lines().limit(2).toList();
		final Job origin = Job.decode(lines.get(1));
		final var result = AcademyCampaignWorker.decode(receipt, lines.get(0), origin);
		final String driver = origin.objectiveId();
		final var objective = AcademyObjectivePlan.decode(driver);
		final String debit = result.opening().relation() + "!-1:INTRINSIC:Cast:DEBIT:ITEM_COST_10131:OWNER";
		if (rules.proof(objective, result, debit, -1d).isEmpty() || !rules.proof(objective, result, debit, -2d).isEmpty()
			|| !rules.proof(objective, result, debit.replace("10131", "10132"), -1d).isEmpty())
		{ throw new AssertionError("Only the audited stock rank, item and native debit can satisfy the cost component"); }

		final var limits = new AcademyCampaignPlan.Limits(12, 1, 60, 300, 32, 512, 4, 7,
			List.of("coliseum", "giran"), List.of("ordinary"), List.of(driver), true, true, true);
		final var planner = new AcademyAdaptivePlanner(limits, List.of(driver), null, Set.of(), Map.of(objective.fixturePin(), origin.recipe()));
		planner.bindExactDebit(rules);
		planner.restore(Map.of(), lines.get(0), "-");
		planner.accept(planner.next(0, 1).getFirst(), result, digest(receipt));
		final var checkpoint = planner.checkpoint();
		final var trials = new HashMap<String, AcademyProgram070.Trial>();
		for (var entry : checkpoint.entrySet())
		{ trials.put(entry.getKey(), AcademyProgram070.mergeTrial(null, entry.getKey(), entry.getValue(), Map.of(), Set.of())); }
		final long[] counts = AcademyProgram070.counts(List.of(driver), trials, new long[24]);
		if (trials.values().stream().filter(t -> t.state().equals("STOCK_EXACT")).count() != 1 || !planner.witnesses().isEmpty()
			|| counts[12] != 0 || counts[15] != 1 || counts[24] != 0 || counts[25] != 1)
		{ throw new AssertionError("A proved debit must stop sampling while the driver's other components remain open"); }
		final String exact = trials.entrySet().stream().filter(e -> e.getValue().exact()).map(Map.Entry::getKey).findFirst().orElseThrow();
		final var state = checkpoint.get(exact);
		try
		{
			AcademyProgram070.mergeTrial(null, exact, new AcademyContinuation.State(state.parent(), state.binding(),
				state.data().replace("stock-exact\t", "unproved\t"), state.baseline()), Map.of(), Set.of());
			throw new AssertionError("A stock verdict without the rule pin must be refused");
		}
		catch (IOException refused)
		{
			if (!refused.getMessage().startsWith("ACADEMY_071_STOCK_EXACT_STATE")) { throw refused; }
		}

		checkImportedFit(origin, result, lines.get(0), digest(receipt), exact, rules);
		checkStaticClock(course, rules);
		checkIndexVersions();
		System.out.println("ACADEMY_071_EXACT_STOCK_CHECK_OK exactProducts=1 empiricalWitnesses=0 driverOpen=1 retainedFit=1 legacyIndex=1 exactIndex=1");
	}

	private static void checkStaticClock(Path course, AcademyStockDebit071.Rules rules) throws Exception
	{
		final String receipt = read(course.resolve("receipts/00061.tsv"), AcademyCampaign.RESULT_LIMIT);
		final var lines = receipt.lines().limit(2).toList();
		final Job origin = Job.decode(lines.get(1));
		final var result = AcademyCampaignWorker.decode(receipt, lines.getFirst(), origin);
		final String driver = origin.objectiveId();
		final var objective = AcademyObjectivePlan.decode(driver);
		final String clock = result.opening().relation() + "!-1:INTRINSIC:Cast:CLOCK:REUSE_MS:OWNER";
		if (rules.proof(objective, result, clock, 360000d).isEmpty() || !rules.proof(objective, result, clock, 360001d).isEmpty())
		{ throw new AssertionError("The real owner-cast clock may satisfy only the exact stock delay"); }
		for (String candidate : List.of("00067", "05649"))
		{
			final String other = read(course.resolve("receipts/" + candidate + ".tsv"), AcademyCampaign.RESULT_LIMIT);
			final var header = other.lines().limit(2).toList();
			final Job job = Job.decode(header.get(1));
			final var witness = AcademyCampaignWorker.decode(other, header.getFirst(), job);
			final String component = witness.opening().relation() + "!-1:INTRINSIC:Cast:CLOCK:REUSE_MS:OWNER";
			if (!rules.proof(AcademyObjectivePlan.decode(job.objectiveId()), witness, component, candidate.equals("00067") ? 500d : 3600000d).isEmpty())
			{ throw new AssertionError("NPC clocks and static reuse without static casting do not prove this dependency"); }
		}
		final var limits = new AcademyCampaignPlan.Limits(12, 1, 60, 300, 32, 512, 4, 7,
			List.of("coliseum", "giran"), List.of("ordinary"), List.of(driver), true, true, true);
		final var planner = new AcademyAdaptivePlanner(limits, List.of(driver), null, Set.of(), Map.of(objective.fixturePin(), origin.recipe()));
		planner.bindExactDebit(rules);
		planner.restore(Map.of(), lines.getFirst(), "-");
		planner.accept(planner.next(0, 1).getFirst(), result, digest(receipt));
		final var states = planner.checkpoint();
		final var trials = new HashMap<String, AcademyProgram070.Trial>();
		for (var entry : states.entrySet())
		{ trials.put(entry.getKey(), AcademyProgram070.mergeTrial(null, entry.getKey(), entry.getValue(), Map.of(), Set.of())); }
		final long[] counts = AcademyProgram070.counts(List.of(driver), trials, new long[24]);
		if (counts[12] != 0 || counts[15] != 1 || counts[24] != 0 || counts[25] != 1 || !planner.witnesses().isEmpty())
		{ throw new AssertionError("One proved clock cannot create a verified row or close the remaining obligations"); }
		System.out.println("ACADEMY_071_STATIC_CLOCK_CHECK_OK nativeOwnerClock=1 rejected=3 exactProducts=1 empiricalWitnesses=0 driverOpen=1");
	}

	private static void checkImportedFit(Job origin, AcademyCampaign.Result result, String manifest, String receipt, String exact,
		AcademyStockDebit071.Rules rules) throws IOException
	{
		final var fixture = Map.of(AcademyObjectivePlan.decode(exact).fixturePin(), origin.recipe());
		final var oldLimits = new AcademyCampaignPlan.Limits(12, 1, 60, 300, 32, 512, 4, 7,
			List.of("coliseum", "giran"), List.of("ordinary"), List.of(exact), true, true, true);
		final var newLimits = new AcademyCampaignPlan.Limits(12, 1, 60, 300, 32, 512, 4, 8,
			List.of("coliseum", "giran"), List.of("ordinary"), List.of(exact), true, true, true);
		final var old = new AcademyAdaptivePlanner(oldLimits, List.of(exact), null, Set.of(), fixture);
		old.restore(Map.of(), manifest, "-");
		old.accept(old.next(0, 1).getFirst(), result, receipt);
		final var resumed = new AcademyAdaptivePlanner(newLimits, List.of(exact), null, Set.of(), fixture);
		resumed.bindExactDebit(rules);
		resumed.restore(old.checkpoint(), digest(manifest), "-");
		resumed.accept(resumed.next(0, 1).getFirst(), result, receipt);
		final var priorState = old.checkpoint().get(exact);
		final var resumedState = resumed.checkpoint().get(exact);
		if (priorState.terminal() || resumedState.terminal() || !resumedState.parent().equals(priorState.pin()))
		{ throw new AssertionError("An imported FIT trial must keep its continuation and statistical gate"); }
	}

	private static void checkIndexVersions() throws IOException
	{
		final String pin = "a".repeat(64);
		final var slots = new ArrayList<AcademyProgram070.Slot>();
		for (int remaining = AcademyProgram070.DRIVER_COUNT; remaining > 0; remaining -= 256)
		{
			final long[] metrics = new long[24];
			metrics[0] = metrics[15] = Math.min(remaining, 256);
			if (slots.isEmpty()) { metrics[1] = AcademyProgram070.HOLDOUT_COUNT; }
			slots.add(new AcademyProgram070.Slot(pin, "-", metrics));
		}
		final String legacy = new AcademyProgram070.Index(0, pin, "-", pin, slots).encode();
		final long[] updated = Arrays.copyOf(slots.getFirst().counts(), 26);
		updated[15]--;
		updated[24] = 1;
		updated[25] = 2;
		slots.set(0, new AcademyProgram070.Slot(pin, pin, updated));
		final String exact = new AcademyProgram070.Index(1, pin, "-", pin, slots).encode();
		if (!legacy.startsWith("ACADEMY_070_INDEX/1\t") || !AcademyProgram070.decodeIndex(legacy).encode().equals(legacy)
			|| !exact.startsWith("ACADEMY_070_INDEX/2\t") || !AcademyProgram070.decodeIndex(exact).encode().equals(exact)
			|| AcademyProgram070.decodeIndex(exact).slots().getFirst().counts()[25] != 2L)
		{ throw new AssertionError("A new exact-stock commit must preserve the legacy read path and reopen with separate counters"); }
	}

	private AcademyStockExact071Checks() { }
}
