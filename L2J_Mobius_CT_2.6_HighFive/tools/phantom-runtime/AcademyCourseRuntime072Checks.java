package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.digest;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.require;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeMap;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Independent QA entry point. No campaign writer, no access to learned policies or held-out observations. */
public final class AcademyCourseRuntime072Checks
{
	private static final String INDEX = "87d6a0a86168a40f14bb6878e0d0c1477a9917ea988d5c5ae400c716204d5f7a";
	private static final String PLAN = "0195ee2bed70dabe6171de0274cc45a049b7952232bcf7384179eb6b21ae334c";
	private static final String QUEUE = "994ee30180b5f01db4d5d17b7bef9921b0cac3a2b09130479b17eceea06aab12";
	private static final String ENGINE = "98c60ef3b0e0e2bab8977e37872e054471e6a1dd6708a3b538d3c257e14771ce";
	private static final String STOCK = "66294ef8d080699275f711690fc240abede06affbb04a8f97868342372d1f9d5";
	private static final String PREVIOUS = "c3ea6d9e735d031bb5aa9714212f6aa5ab3f8b5405883192bf4ee4e3b5ffed06";
	private static final String CANDIDATE = "908f6c6335bb9a37c75a97013f10b20d5529a1c512680a90e616c17f5a0b2451";
	private static final String REVIEW = "0e84693050b2bb9cf61ebbfb7f1f1076b0d495354719f3ef4ee0b7b0654f44eb";
	private static final String DELTA = "c1d5f470f3c8b1bc76e854ccf2b5e113aac8cff37447d216a6d106c3e70f7d12";
	private static final String BENCHMARK = "0627bbec4990f65a07f7eab89d3ac394a89a0cc19054d45dd79e879941f864f3";

	public static void main(String[] args) throws Exception
	{
		DatabaseFactory.disableForProcess();
		if (args.length == 4 && args[0].equals("--review-inputs"))
		{
			try { reviewInputs(args); }
			finally { StockCombatTrainingCapture.requireDatabaseFree(); }
			return;
		}
		try { inspect(args); }
		finally { ThreadPool.shutdown(); StockCombatTrainingCapture.requireDatabaseFree(); }
	}

	/** Bind the independently reviewed table to the loaded binary. Never derive permission from releaseInventory. */
	private static void reviewInputs(String[] args) throws Exception
	{
		require(Boolean.getBoolean("phantom.academy.standalone") && !Boolean.getBoolean("phantom.academy.live")
			&& AcademyCampaign.trainerPin().equals(CANDIDATE) && AcademyKnowledge.enginePin().equals(ENGINE), "reviewed JVM");
		final Path stage = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
		final Path worker = AcademyCampaign.owned(Path.of(args[2]));
		final Path table = AcademyCampaign.plain(Path.of(args[3]));
		final String raw = Files.readString(table).replace("\r\n", "\n");
		require(PhantomCombatScenarioGenerator.digest(raw).equals(REVIEW), "independent comparison table");
		final var names = raw.lines().skip(1).map(line -> line.split("\t", -1)[1]).toList();
		final Set<String> entries = Set.copyOf(names);
		require(entries.size() == 796 && names.equals(entries.stream().sorted().toList())
			&& PhantomCombatScenarioGenerator.digest(String.join("\n", names) + "\n").equals(DELTA), "reviewed trainer and evaluator delta");
		final Path before = AcademyProgram070.pinnedTrainer(worker.resolve("versions"), PREVIOUS);
		final Path candidate = PhantomSimCompatibility052.strictLoadedJar(AcademyCampaign.class);
		require(AcademyProgram070.compareApprovedEntries(before, candidate, entries).equals(names), "exact class delta");
		final Path bank = AcademyCampaign.plain(stage.resolve("admissions"));
		final Path data = AcademyCampaign.plain(bank.resolve(PLAN));
		final String summary = Files.readString(AcademyCampaign.plain(bank.resolve(PLAN + ".plan.tsv")));
		final var model = AcademyReleaseModelPlan.inspect(data, summary, PLAN, STOCK, INDEX);
		final Path versions = stage.resolve("versions");
		model.verifyBinaries(versions.resolve(model.engine()).resolve("GameServer.jar"), AcademyProgram070.pinnedTrainer(versions, model.trainer()));
		final var lane = AcademyInitialNativeLane072.approved(stage, PLAN, INDEX);
		final String family = AcademyReleaseAdmission.family(data, summary, lane, versions);
		final var cost = AcademyCampaign.plain(bank.resolve(BENCHMARK + ".benchmark.tsv"));
		require(lane != null && lane.shards().size() == 10 && digest(data.resolve("initial-native-lane/native-lanes.tsv")).equals(QUEUE)
			&& digest(cost).equals(BENCHMARK), "original holdouts, continuations and measured reservations");
		AcademyInitialReleaseWork072.verifyPrice(data, model, family, Files.readString(cost));
		System.out.println(model.record());
		System.out.printf("ACADEMY_REVIEW_INPUTS_OK previous=%s candidate=%s delta=%s classes=%d benchmark=%s admission=NONE%n",
			PREVIOUS, CANDIDATE, DELTA, names.size(), BENCHMARK);
	}

	private static void inspect(String[] args) throws Exception
	{
		require(args.length == 4 && Boolean.getBoolean("phantom.academy.standalone") && !Boolean.getBoolean("phantom.academy.live")
			&& !Boolean.getBoolean("phantom.academy.basicAudit") && !Boolean.getBoolean("phantom.academy.componentTrace")
			&& !Boolean.getBoolean("phantom.academy.impactNumericForecast") && !AcademyActors.transientInventoryRequested(),
			"ordinary historical worker profile only");
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final Path stage = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
		final Path retired = AcademyFactorizedPlan.ownedRun(Path.of(args[2]));
		final Path projection = AcademyCampaign.plain(retired.resolve("release-partial/projection"));
		final Path game = AcademyCampaign.plain(Path.of("."));
		final Path geo = AcademyCampaign.plain(root.resolve("geo"));
		require(root.getParent().equals(stage.getParent()) && root.getParent().equals(retired.getParent())
			&& game.equals(root.resolve("game")) && AcademyCampaign.trainerPin().equals(args[3])
			&& AcademyKnowledge.enginePin().equals(ENGINE) && AcademyKnowledge.stockPin(game, true).equals(STOCK)
			&& AcademyOrdinaryGeometry.fingerprint(geo).equals("7ccd057b3966b583773f9be5e16819aa43d64bbfd77feb10872578a6e173a401"),
			"exact course engine, trainer, stock and geometry");
		final Path bank = stage.resolve("admissions");
		final Path data = bank.resolve(PLAN);
		final String summary = Files.readString(AcademyCampaign.plain(bank.resolve(PLAN + ".plan.tsv")));
		final var plan = AcademyReleaseModelPlan.inspect(data, summary, PLAN, STOCK, INDEX);
		final Path versions = stage.resolve("versions");
		plan.verifyBinaries(versions.resolve(plan.engine()).resolve("GameServer.jar"), AcademyProgram070.pinnedTrainer(versions, plan.trainer()));
		final var prepared = AcademyInitialNativeLane072.approved(stage, PLAN, INDEX);
		require(prepared != null && prepared.shards().size() == 10 && plan.reservations() != null && plan.bounds() == null
			&& !summary.contains("roll-fit.tsv") && AcademyReleaseAdmission.family(data, summary, prepared, versions) != null,
			"pinned initial schedule without historical audit extension");
		final Path table = AcademyCampaign.plain(data.resolve("initial-native-lane/native-lanes.tsv"));
		require(digest(table).equals(QUEUE), "exact queued obligations");
		final var rows = Files.readAllLines(table);
		System.setProperty("phantom.academy.root", root.toString());
		AcademyActors.bootstrap(game, geo);
		final var idle = AcademyActors.idleBaseline();
		final var catalogue = AcademyProgram070.candidateCatalogue(projection, INDEX);
		int offset = 2, controls = 0, continuations = 0;
		final var examples = new TreeMap<String, AcademyCampaign.Recipe>();
		for (var shard : new TreeMap<>(prepared.shards()).entrySet())
		{
			final var slice = catalogue.slice(shard.getKey());
			require(slice.catalogue().equals(shard.getValue()), "exact native shard");
			final var pending = new TreeMap<String, AcademyContinuation.State>();
			slice.trials().forEach((id, trial) -> { if (trial.active() != null) { pending.put(id, trial.active()); } });
			final var scheduled = prepared.lane().schedule(slice, pending, Integer.MAX_VALUE).eligible();
			require(scheduled.containsAll(pending.keySet()), "all partial states retained");
			int position = 0;
			for (String id : scheduled)
			{
				final String driver = AcademyProgram070.driver(id);
				final boolean holdout = prepared.lane().originalHoldout(driver);
				require(rows.get(offset++).equals(String.join("\t", shard.getKey().toString(), slice.catalogue(),
					Integer.toString(++position), id, holdout ? "ORIGINAL_BLIND" : "RETAINED")), "identical native order");
				if (holdout) { controls++; continue; }
				continuations++;
				final var objective = AcademyObjectivePlan.decode(id);
				final var recipe = slice.target().fixtures().get(objective.fixturePin());
				require(pending.containsKey(id) && objective.matchesFixture(recipe) && !recipe.holdout()
					&& objective.blindFixturePin().isEmpty() && Job.fixturePin(recipe).equals(objective.fixturePin()), "retained context");
				if (id.startsWith("n-1_0_1_1_0_0_0_0_22_sword@o11^") || id.startsWith("gb_11_31_31_0_0_1177_5_22_blunt@o44^")
					|| id.startsWith("n-1_0_1_1_2048_1_2048_1_22_sword@o11^"))
				{ examples.put(id, recipe); }
			}
		}
		require(rows.size() == offset && controls == 26 && continuations == 64 && examples.size() == 3, "full projected queue");
		System.out.println("COURSE_RUNTIME_QUEUE_OK retained=64 originalControls=26 controlEpisodes=0 credit=NONE");
		long seed = 72072600L;
		for (var sample : examples.entrySet())
		{
			require(AcademyFamilyOutcome072.pauseReason(root).isEmpty(), "resource governor");
			final var objective = AcademyObjectivePlan.decode(sample.getKey());
			final var source = sample.getValue();
			final var recipe = Job.schedule(source, ++seed, source.durationSeconds(), false, false);
			require(recipe.seed() != source.seed() && Job.fixturePin(recipe).equals(objective.fixturePin()), "fresh isolated scene");
			final var result = objective.component()
				? AcademyScenario066.runBootstrapped(recipe, objective, 0, AcademyKnowledge.empty(), () -> false, true)
				: AcademyNativeEpisode.runBootstrapped(recipe, false, AcademyKnowledge.empty(), () -> false, objective, objective.second());
			AcademyActors.requireIdle(idle);
			System.out.printf("COURSE_RUNTIME_SCENE fixture=%s component=%s outcome=%s actions=%d atoms=%d ms=%d credit=NONE%n",
				objective.fixturePin(), objective.component(), result.outcome(), result.actions().size(), result.atoms().size(), result.elapsedMillis());
			if (objective.fixturePin().equals("935fa864488ab361b8acdc573c1465a2bbbddca3b00dc4a2f3a05d3577cd0272"))
			{
				require(result.outcome().equals("UNSUPPORTED_EXACT_STATUS_ACQUISITION_NO_MATERIALIZED_ACQUISITION_SOURCE")
					&& result.actions().isEmpty() && result.atoms().isEmpty(), "unsupported setup has no observations");
				continue;
			}
			// Scenario066 records component effects as atoms. Only combat episodes have a decision log.
			require(objective.component() ? !result.atoms().isEmpty() && result.outcome().equals("MEASURED")
				: !result.actions().isEmpty() && AcademyAdaptivePlanner.eligibleOutcome(result.outcome()), "native route completed");
		}
		require(digest(projection.resolve("index.tsv")).equals(INDEX), "unchanged projected index");
	}
}
