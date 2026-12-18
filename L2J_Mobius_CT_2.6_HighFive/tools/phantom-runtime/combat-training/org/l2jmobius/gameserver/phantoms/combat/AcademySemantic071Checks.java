package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.config.ServerConfig;
import org.l2jmobius.gameserver.managers.InstanceManager;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Manifest;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Phase;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** Focused checks for the obligation and holdout boundaries. */
public final class AcademySemantic071Checks
{
	public static void main(String[] args) throws Exception
	{
		if (args.length == 4 && args[0].equals("--group-frontiers"))
		{
			final var program = AcademyCampaign.plain(Path.of(args[1]));
			final var scratch = AcademyFactorizedPlan.ownedRun(Path.of(args[2]));
			final var manifest = AcademyCampaign.Manifest.parse(read(AcademyCampaign.plain(Path.of(args[3])), AcademyCampaign.MANIFEST_LIMIT));
			final var previous = AcademyReleaseLineage.readRelease(program.resolve("records"), AcademyGroupPass072.PREVIOUS);
			final var origin = AcademyReleaseAdmission.planOrigin(program, previous);
			final var lane = AcademyInitialNativeLane072.approved(program, origin.plan(), origin.boundary().index()).groupPass(program);
			final var catalogue = AcademyProgram070.candidateCatalogue(program, AcademyGroupPass072.INDEX);
			try { AcademyCampaign.loadCatalogueStock(manifest.stock(), true); }
			finally { org.l2jmobius.commons.threads.ThreadPool.shutdown(); }
			final var knowledge = AcademyKnowledge.load(manifest.generation(), manifest.stockPin());
			final var m = manifest.limits();
			final var limits = new AcademyCampaignPlan.Limits(m.episodes(), m.workers(), m.seconds(), m.deadlineSeconds(), m.storageMiB(),
				m.heapMiB(), m.strata(), m.seed(), m.arenas(), m.loadouts(), List.of(), m.curriculum(), m.adaptive(), m.coverage());
			final var seen = new java.util.HashSet<String>();
			for (int shard : new java.util.TreeSet<>(lane.shards().keySet()))
			{
				final var slice = catalogue.slice(shard);
				final var plan = lane.schedule(shard, slice, Map.of(), 64);
				final Path stage = Files.createTempDirectory(scratch, "group-" + shard + "-");
				AcademyProgram070.writeFrontier(stage, plan);
				final var front = AcademyCurriculumObjectives.readFrontier(stage.resolve(AcademyCourseStorage.PLAN));
				final var recipes = AcademyProgram070.fixtures(stage, front.fixtures());
				if (!front.open().equals(plan.selected()) || recipes.size() != front.open().size()) { throw new AssertionError("Group fixtures"); }
				new AcademyCampaignPlan(limits.freeze(plan.selected()), front.open(), knowledge, front.closed(), recipes);
				seen.addAll(front.open());
			}
			if (!seen.equals(lane.group().targets().keySet())) { throw new AssertionError("Incomplete pass"); }
			System.out.println("ACADEMY_GROUP_FRONTIERS_OK shards=" + lane.shards().size() + " targets=" + seen.size());
			return;
		}
		if (args.length == 3 && args[0].equals("--group-boundary"))
		{
			final var program = AcademyCampaign.plain(Path.of(args[1]));
			final var previous = AcademyReleaseLineage.readRelease(program.resolve("records"), AcademyGroupPass072.PREVIOUS);
			final var origin = AcademyReleaseAdmission.planOrigin(program, previous);
			final var lane = AcademyInitialNativeLane072.approved(program, origin.plan(), origin.boundary().index());
			final var pass = AcademyGroupPass072.parse(PhantomCombatTrainingCampaign.read(AcademyCampaign.plain(Path.of(args[2])), 32768),
				AcademyGroupPass072.INDEX, AcademyCampaignWorker.SERVITOR_ENGINE);
			AcademyProgram070.verifyGroupPass(program, pass);
			final var group = lane.groupPass(pass);
			final int next = AcademyProgram070.inspectInitialNativeSelection(program, AcademyGroupPass072.INDEX, group);
			for (int shard : pass.shards().keySet())
			{
				final var ids = pass.targets().keySet().stream().filter(id -> pass.permits(shard, id)).sorted().toList();
				final var drivers = new java.util.ArrayList<>(ids);
				drivers.add("not-admitted");
				final var target = new AcademyProgram070.Target(drivers, Map.of());
				final var fresh = new AcademyProgram070.CandidateSlice(target, Map.of(), pass.shards().get(shard));
				if (!group.schedule(shard, fresh, Map.of(), 64).eligible().equals(ids)) { throw new AssertionError("Unexpected group scope"); }
				final var trials = new java.util.HashMap<String, AcademyProgram070.Trial>();
				ids.forEach(id -> trials.put(id, new AcademyProgram070.Trial("REJECTED", true, true, "-", null)));
				final var closed = new AcademyProgram070.CandidateSlice(target, trials, pass.shards().get(shard));
				if (!group.schedule(shard, closed, Map.of(), 64).eligible().isEmpty()) { throw new AssertionError("Group replay"); }
			}
			System.out.println("ACADEMY_GROUP_BOUNDARY_OK next=" + next + " count=" + pass.targets().size());
			return;
		}
		if (args.length == 1 && args[0].equals("--group-pass"))
		{
			final String header = AcademyGroupPass072.header("1".repeat(64), "2".repeat(64));
			final String id = "gb_90_85_85_0_0_3_9_22_sword@o33^" + "3".repeat(64);
			final String row = "4\t" + "4".repeat(64) + "\t" + id + "\tH\n";
			final var pass = AcademyGroupPass072.parse(header + row, "1".repeat(64), "2".repeat(64));
			if (!pass.permits(4, id) || pass.permits(5, id) || pass.permits(4, id.replace("o33", "o31")))
			{ throw new AssertionError("Group pass scope"); }
			for (String invalid : List.of(header, header + row + row, header + row.replace("o33", "p33"),
				header + row.replace(id, id + "^" + "5".repeat(64)), header + row.replace("\tH\n", "\tUNKNOWN\n"),
				header.replace("1".repeat(64), "0".repeat(64)) + row, header.replace("2".repeat(64), "0".repeat(64)) + row))
			{
				try { AcademyGroupPass072.parse(invalid, "1".repeat(64), "2".repeat(64)); }
				catch (java.io.IOException expected) { continue; }
				throw new AssertionError("Accepted invalid group pass");
			}
			System.out.println("ACADEMY_GROUP_PASS_CHECK_OK rejected=7");
			return;
		}
		if (args.length == 3 && args[0].equals("--native-recovery"))
		{
			checkNativeRecovery(recoveryRoot(args[1]), AcademyCampaign.owned(Path.of(args[2])));
			return;
		}
		if (args.length == 2 && args[0].equals("--native-recovery-owner"))
		{
			runRecoveryOwner(recoveryRoot(args[1]));
			return;
		}
		if (args.length == 2 && args[0].equals("--stock-instances"))
		{
			checkStockInstances(Path.of(args[1]));
			return;
		}
		final String fit = "1".repeat(64), blind = "2".repeat(64), selector = "3".repeat(64);
		final String driver = "n-1_0_16_16_4338_1_4338_1_22_sword@o11^" + fit;
		final var direct = AcademySemantic071.obligation(driver);
		if (!direct.driver().equals(driver) || !direct.recipe().equals(fit) || !direct.holdout().isEmpty()
			|| !direct.requirement().equals("DISCOVER_AND_VERIFY_COMPONENTS"))
		{ throw new AssertionError("Discovery must keep its original recipe and require the discovered products"); }
		final var first = AcademyObjectivePlan.decode(driver.replace("n-1_", "n0_") + "~" + selector);
		final var second = AcademyObjectivePlan.decode(driver.replace("n-1_", "n2_") + "~" + selector);
		if (!AcademySemantic071.componentScene(first).equals(AcademySemantic071.componentScene(second)))
		{ throw new AssertionError("Independent component products of one dispatch can share the scene"); }
		for (String changed : new String[] { first.id().replace(fit, blind), first.id().replace("4338_1", "4338_2"),
			first.id().replace("@o11", "@p11"), first.id().replace("_16_16_", "_17_17_") })
		{
			if (AcademySemantic071.componentScene(first).equals(AcademySemantic071.componentScene(AcademyObjectivePlan.decode(changed))))
			{ throw new AssertionError("A different recipe, rank, modality, or level must not share an observation"); }
		}
		final String comparison = "cp_0_16_16_1_1_2_1_22_sword@o11^" + fit;
		final var transfer = AcademySemantic071.obligation(comparison + "^" + blind);
		if (!transfer.holdout().equals(blind) || !transfer.recipe().equals(fit) || !transfer.requirement().equals("CHOICE"))
		{ throw new AssertionError("Independent BLIND must remain distinct from the training recipe"); }
		final Job warmJob = checkColdFallback();
		checkPlainWarmRecipe();
		checkGroupFit();
		checkWarmAssignments();
		checkMatchedBenchmarkEvidence();
		checkReadyIdentity();
		checkProfile();
		if (args.length == 1) { checkRejectedStartup(Path.of(args[0]), warmJob); }
		System.out.println("ACADEMY_071_SEMANTIC_CHECKS_OK");
	}

	private static Path recoveryRoot(String value) throws IOException
	{
		final Path root = AcademyCampaign.owned(Path.of(value));
		if (!root.endsWith(Path.of(AcademyWarmWorker.TASK, "postclaim-071", "Codex", "PhantomWorld", AcademyWarmWorker.TASK, "bench071")))
		{ throw new IOException("ACADEMY_071_RECOVERY_CHECK_ROOT"); }
		System.setProperty("phantom.academy.campaign", "bench-warm");
		return root;
	}

	private static Job reserved(AcademyCourseStorage store, String pin, int index) throws IOException
	{
		final String text = read(store.reservation(index), Job.REQUEST_LIMIT);
		final var lines = text.lines().toList();
		if (lines.size() != 2 || !lines.getFirst().equals(pin)) { throw new IOException("ACADEMY_071_RECOVERY_CHECK_RESERVATION"); }
		final Job job = Job.decode(lines.get(1));
		if (job.index() != index) { throw new IOException("ACADEMY_071_RECOVERY_CHECK_ORDER"); }
		return job;
	}

	private static String publishRecoveryLease(Path dir) throws IOException
	{
		final var owner = ProcessHandle.current();
		final String lease = UUID.randomUUID() + "\t" + owner.pid() + "\t" + owner.info().startInstant().orElseThrow().toEpochMilli() + "\n";
		AcademyCourseStorage.atomicWrite(dir.resolve("lease.tsv"), lease, 256, true);
		return lease;
	}

	private static void checkNativeRecovery(Path root, Path measured) throws Exception
	{
		final Path source = AcademyCampaign.plain(measured.resolve("academy-campaign-bench-warm/durable"));
		final String original = read(source.resolve("manifest.tsv"), AcademyCampaign.MANIFEST_LIMIT);
		final var stock = Manifest.parse(original);
		if (!stock.trainer().equals(AcademyCampaign.trainerPin()) || !AcademyProfile071.enabled())
		{ throw new IOException("ACADEMY_071_RECOVERY_CHECK_TRAINER"); }
		final Path dir = Files.createDirectory(root.resolve("academy-campaign-bench-warm"));
		Files.createDirectory(dir.resolve("jobs"));
		final Path durable = Files.createDirectory(dir.resolve("durable"));
		final var store = new AcademyCourseStorage(durable, true);
		final var previous = new AcademyCourseStorage(source, false);
		final var manifest = new Manifest(root.resolve("stock"), root.resolve("geo"), stock.generation(), Instant.now().getEpochSecond(),
			stock.engine(), stock.trainer(), stock.stockPin(), stock.arenaMap(), stock.encounter(), stock.servitors(), stock.petControl(),
			stock.limits(), durable, stock.catalogue(), stock.prepared());
		AcademyBenchmark071.validateWorker(root, dir, manifest);
		final String pin = digest(manifest.encode());
		AcademyCourseStorage.seal(dir.resolve("manifest.tsv"), manifest.encode(), AcademyCampaign.MANIFEST_LIMIT);
		AcademyCourseStorage.seal(durable.resolve("manifest.tsv"), manifest.encode(), AcademyCampaign.MANIFEST_LIMIT);
		for (int index = 0; index < 2; index++)
		{
			final Job job = reserved(previous, digest(original), index);
			if (!AcademyWarmWorker.eligible(manifest, job) || !AcademyCampaignWorker.decode(read(previous.result(index),
				AcademyCampaign.RESULT_LIMIT), digest(original), job).outcome().equals("MEASURED"))
			{ throw new IOException("ACADEMY_071_RECOVERY_CHECK_REQUIRES_NATIVE_PAIR"); }
			AcademyCourseStorage.seal(store.reservation(index), pin + "\n" + job.encode() + "\n", Job.REQUEST_LIMIT);
		}
		final var owner = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java.exe").toString(), "-Xmx768m",
			"-XX:-UsePerfData", "-Djava.io.tmpdir=" + root.resolve("child-temp"), "-D" + AcademyProfile071.PROPERTY + "=true",
			"-cp", System.getProperty("java.class.path"), AcademySemantic071Checks.class.getName(), "--native-recovery-owner", root.toString())
			.directory(root.toFile()).inheritIO().start();
		if (!owner.waitFor(100, TimeUnit.SECONDS) || owner.exitValue() != 0)
		{ throw new IOException("ACADEMY_071_RECOVERY_CHECK_OWNER " + owner.pid()); }
		AcademyWarmWorker.requireRetired(dir, 1);
		final String lease = publishRecoveryLease(dir);
		final var outcomes = List.of("ABORTED_OPERATOR_STOP", "ABORTED_OWNER_LOST");
		final var ledger = new CombatTrainingCourseLedger(durable, pin, 2, true, true);
		try (var worker = new AcademyWarmWorker(dir, 0))
		{
			for (int index = 0; index < outcomes.size(); index++)
			{
				final Job job = reserved(store, pin, index);
				final Path lane = AcademyCampaignWorker.jobDir(dir, index);
				final String claim = read(lane.resolve("claim.tsv"), 256);
				if (AcademyCampaignWorker.alive(claim.strip().split("\t"))) { throw new IOException("ACADEMY_071_RECOVERY_CHECK_PRIOR_ALIVE"); }
				final String receipt = worker.obtain(manifest, pin, lease, job);
				final var result = AcademyCampaignWorker.decode(receipt, pin, job);
				if (!result.outcome().equals(outcomes.get(index)) || !result.actions().isEmpty()
					|| !claim.equals(read(lane.resolve("claim.tsv"), 256)) || Files.exists(lane.resolve("tmp"))
					|| !receipt.equals(worker.obtain(manifest, pin, lease, job)))
				{ throw new IOException("ACADEMY_071_RECOVERY_CHECK_DUPLICATE " + index); }
				AcademyCourseStorage.seal(store.result(index), receipt, AcademyCampaign.RESULT_LIMIT);
				ledger.save(job.encode() + "\n" + digest(receipt) + "\n");
				ledger.commit();
			}
		}
		final var reopened = new CombatTrainingCourseLedger(durable, pin, 2, false, true);
		if (reopened.cursor() != 2 || reopened.active() != null || !reopened.proof().equals(ledger.proof()))
		{ throw new IOException("ACADEMY_071_RECOVERY_CHECK_DURABLE"); }
		System.out.printf("ACADEMY_071_NATIVE_RECOVERY_CHECK_OK cancelled=1 abandoned=1 reexecuted=0 durable=2 proof=%s%n", reopened.proof());
	}

	private static void runRecoveryOwner(Path root) throws Exception
	{
		final Path dir = AcademyCampaign.plain(root.resolve("academy-campaign-bench-warm"));
		final Path durable = AcademyCampaign.plain(dir.resolve("durable"));
		final String raw = read(dir.resolve("manifest.tsv"), AcademyCampaign.MANIFEST_LIMIT);
		final var manifest = Manifest.parse(raw);
		final String pin = digest(raw);
		final var store = new AcademyCourseStorage(durable, false);
		final Job first = reserved(store, pin, 0);
		final String lease = publishRecoveryLease(dir);
		final Path lane = AcademyCampaignWorker.reserve(dir, pin, first);
		final var cancellation = new FutureTask<Void>(() ->
		{
			final long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(50);
			final Path lock = lane.resolve("worker.lock");
			while (System.nanoTime() < until && Files.notExists(lane.resolve("result.tsv"), LinkOption.NOFOLLOW_LINKS))
			{
				if (Files.isRegularFile(lock, LinkOption.NOFOLLOW_LINKS))
				{
					try (var channel = FileChannel.open(lock, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS); var leaseLock = channel.tryLock())
					{
						if (leaseLock == null)
						{
							AcademyCourseStorage.seal(dir.resolve("stop-" + lease.split("\t")[0]), "operator-stop\n", 64);
							return null;
						}
					}
				}
				Thread.sleep(25);
			}
			throw new IOException("ACADEMY_071_RECOVERY_CHECK_ACTIVE_SCENE_MISSING");
		});
		try (var worker = new AcademyWarmWorker(dir, 0))
		{
			Thread.ofPlatform().daemon().start(cancellation);
			final String receipt = worker.obtain(manifest, pin, lease, first);
			cancellation.get(12, TimeUnit.SECONDS);
			if (!AcademyCampaignWorker.decode(receipt, pin, first).outcome().equals("ABORTED_OPERATOR_STOP"))
			{ throw new IOException("ACADEMY_071_RECOVERY_CHECK_CANCEL"); }
		}
		AcademyWarmWorker.requireRetired(dir, 1);
		final Job second = reserved(store, pin, 1);
		final String interruptedLease = publishRecoveryLease(dir);
		final Path reserved = AcademyCampaignWorker.reserve(dir, pin, second);
		try (var worker = new AcademyWarmWorker(dir, 0))
		{
			if (!worker.start(manifest, pin, interruptedLease, reserved, 1, System.nanoTime() + TimeUnit.SECONDS.toNanos(40)))
			{ throw new IOException("ACADEMY_071_RECOVERY_CHECK_WARM_READY"); }
			AcademyCourseStorage.seal(reserved.resolve("claim.tsv"), interruptedLease, 256);
			// End the old coordinator at the durable claim boundary without submitting the scene.
		}
		if (Files.exists(reserved.resolve("result.tsv"))) { throw new IOException("ACADEMY_071_RECOVERY_CHECK_UNEXPECTED_DISPATCH"); }
	}

	private static void checkStockInstances(Path directory) throws Exception
	{
		final Path root = AcademyCampaign.owned(directory);
		if (!root.getParent().endsWith(AcademyWarmWorker.TASK)) { throw new IllegalArgumentException("ACADEMY_071_CHECK_OWNED_ROOT"); }
		DatabaseFactory.disableForProcess();
		ServerConfig.DATAPACK_ROOT = AcademyCampaign.plain(root.resolve("stock")).toFile();
		final var manager = InstanceManager.getInstance();
		AcademyActors.requireStockInstanceRegistry();
		final int dynamic = manager.createDynamicInstance(0).getId();
		try
		{
			AcademyActors.requireStockInstanceRegistry();
			throw new AssertionError("A live private instance must prevent worker reuse");
		}
		catch (AcademyActors.CleanupFailure expected)
		{
			if (!expected.getMessage().startsWith("ACADEMY_071_INSTANCE_DRIFT")) { throw expected; }
		}
		finally { manager.destroyInstance(dynamic); }
		AcademyActors.requireStockInstanceRegistry();
		System.out.println("ACADEMY_071_STOCK_INSTANCES_CHECK_OK base=2 extraRejected=1 restored=2");
	}

	private static void checkMatchedBenchmarkEvidence()
	{
		final String hp = "0:GENERAL:PhysicalDamage:INSTANT:HP:TARGET";
		final String mp = "-1:INTRINSIC:Cast:DEBIT:MP_COST:OWNER";
		final var cold = new AcademyBenchmark071.SceneEvidence("MEASURED", "a".repeat(64), java.util.Set.of(hp, mp));
		final var warm = new AcademyBenchmark071.SceneEvidence("MEASURED", "b".repeat(64), java.util.Set.of(hp));
		final var unrelated = new AcademyBenchmark071.SceneEvidence("MEASURED", "c".repeat(64), java.util.Set.of(mp));
		final var refused = new AcademyBenchmark071.SceneEvidence("UNSUPPORTED_OBJECTIVE_WEAPON_UNAVAILABLE", "d".repeat(64), java.util.Set.of(hp));
		final var empty = new AcademyBenchmark071.SceneEvidence("MEASURED", "e".repeat(64), java.util.Set.of());
		if (!AcademyBenchmark071.matchedEvidence(hp, cold, warm)
			|| AcademyBenchmark071.matchedEvidence(hp, cold, unrelated)
			|| AcademyBenchmark071.matchedEvidence(hp, cold, refused)
			|| AcademyBenchmark071.matchedEvidence(hp, cold, empty)
			|| AcademyBenchmark071.matchedEvidence("-", warm, unrelated))
		{ throw new AssertionError("A matched sample requires the declared live observation from both arms"); }
		System.out.println("ACADEMY_071_BENCHMARK_PAIR_CHECK_OK comparable=1 rejected=4");
	}

	private static void checkWarmAssignments()
	{
		int cases = 0;
		for (int existing = 0; existing < 16; existing++)
		{
			final String[] running = scopes(existing, 4);
			for (int capacity = 0; capacity <= 4; capacity++)
			{
				for (int size = 0; size <= capacity; size++)
				{
					for (int work = 0; work < (1 << size); work++)
					{
						final String[] warm = scopes(work, size);
						final var assignment = AcademyWarmWorker.assign(running, warm, capacity);
						final boolean[] used = new boolean[4];
						int reused = 0, idle = 0;
						for (int job = 0; job < size; job++)
						{
							final int slot = assignment.slots()[job];
							if (used[slot] || assignment.retained()[slot] != (running[slot] != null && warm[job] != null))
							{ throw new AssertionError("A job must get a unique slot with only its compatible process retained"); }
							used[slot] = true;
							if (assignment.retained()[slot]) { reused++; }
						}
						for (int slot = 0; slot < used.length; slot++)
						{
							if (used[slot] || !assignment.retained()[slot]) { continue; }
							if (running[slot] == null) { throw new AssertionError("An empty slot was retained as idle"); }
							idle++;
						}
						if (reused != Math.min(Integer.bitCount(existing), Integer.bitCount(work)) || idle + size > capacity)
						{ throw new AssertionError("Retirement must preserve all possible matches within the current resource cap"); }
						cases++;
					}
				}
			}
		}
		final var mixed = AcademyWarmWorker.assign(scopes(5, 4), scopes(10, 4), 4);
		if (!java.util.Arrays.equals(mixed.slots(), new int[] { 1, 0, 3, 2 }))
		{ throw new AssertionError("The two cold jobs must use empty slots, leaving both existing workers for warm jobs"); }
		System.out.printf("ACADEMY_071_LANE_ASSIGNMENT_OK cases=%d mixedRetained=2 mixedCapacity=4%n", cases);
	}

	private static void checkGroupFit() throws IOException
	{
		final var actor = new AcademyScenarioSpec.Actor(80, "ordinary");
		final var setup = new AcademyScenarioSpec(List.of(actor, actor), List.of(), List.of(new AcademyScenarioSpec.Npc(22677, 80)));
		final var recipe = new AcademyCampaign.Recipe("coliseum", new int[] { 90, 92 }, new int[0], 80, 1, 17, "ordinary", 12, false, 13, setup);
		final String id = "gb_90_80_80_0_0_3_9_22_sword@o21^" + Job.fixturePin(recipe);
		final var limits = new AcademyCampaignPlan.Limits(8, 2, 12, 600, 256, 1536, 1, 71L,
			List.of("coliseum", "giran"), List.of("ordinary", "budget"), List.of(id), true, true, true);
		final var manifest = new Manifest(Path.of("stock"), Path.of("geo"), null, 1, "", "", "", "", "stock", "auto", 0,
			limits, Path.of("course"), "a".repeat(64), "b".repeat(64));
		final var fit = new Job(0, 0, 0, true, recipe, Phase.FIT, id);
		AcademyObjectivePlan.objective(limits, fit);
		if (!AcademyWarmWorker.eligible(manifest, fit)) { throw new AssertionError("Exact stock group FIT must reuse the native lane"); }
		final var buff = new AcademyScenarioSpec(setup.left(), setup.right(), setup.npcs(), "ordinary",
			List.of(new AcademyScenarioSpec.Status(0, 0, 1068, 1, true)));
		final var prepared = new AcademyCampaign.Recipe("coliseum", recipe.leftClasses(), new int[0], 80, 1, 17, "ordinary", 12, false, 13, buff);
		if (AcademyWarmWorker.eligible(manifest, new Job(1, 0, 0, false, recipe, Phase.QUALIFICATION, id))
			|| AcademyWarmWorker.eligible(manifest, new Job(2, 0, 0, false, Job.schedule(recipe, 17, 12, true, false), Phase.FIT, id))
			|| AcademyWarmWorker.eligible(manifest, new Job(3, 0, 0, false, prepared, Phase.FIT, id.replace(Job.fixturePin(recipe), Job.fixturePin(prepared))))
			|| AcademyWarmWorker.eligible(manifest, new Job(4, 0, 0, false, recipe, Phase.FIT, id.replace(Job.fixturePin(recipe), "c".repeat(64)))))
		{ throw new AssertionError("Invalid holdouts, prepared scenes and mismatched fixtures must remain cold"); }
		final var target = new AcademyScenarioSpec(setup.left(), setup.right(), List.of(new AcademyScenarioSpec.Npc(22215, 80)));
		final var blind = new AcademyCampaign.Recipe("coliseum", recipe.leftClasses(), new int[0], 80, 1, 29, "ordinary", 12, true, 13, target);
		final var qual = Job.schedule(recipe, 23, 12, true, false);
		final String transfer = id + "^" + Job.fixturePin(blind);
		final var qualification = new Job(5, 0, 0, false, qual, Phase.QUALIFICATION, transfer);
		final var choice = new Job(6, 0, 0, false, blind, Phase.BLIND_CHOICE, transfer);
		if (!AcademyWarmWorker.eligible(manifest, qualification) || !AcademyWarmWorker.eligible(manifest, choice)
			|| AcademyWarmWorker.eligible(manifest, new Job(7, 0, 0, true, qual, Phase.BLIND_CHOICE, transfer))
			|| AcademyWarmWorker.eligible(manifest, new Job(8, 0, 0, true, blind, Phase.QUALIFICATION, transfer))
			|| AcademyWarmWorker.eligible(manifest, new Job(9, 0, 0, true, blind, Phase.BLIND_EFFECT, transfer)))
		{ throw new AssertionError("Only phase-specific stock fixtures may use isolated holdout lanes"); }
		final var control = new Job(10, 0, 0, true, blind, Phase.BLIND_CHOICE, transfer);
		final String a = AcademyWarmWorker.isolation(choice), b = AcademyWarmWorker.isolation(control);
		final var reversed = AcademyWarmWorker.assign(new String[] { a, b, "FIT" },
			new String[] { b, a, AcademyWarmWorker.isolation(qualification) }, 3);
		if (!java.util.Arrays.equals(reversed.slots(), new int[] { 1, 0, 2 }) || reversed.retained()[2])
		{ throw new AssertionError("Reversed pairs must retain their own arm and displace FIT"); }
		try (var session = new AcademyCampaignWorker.Session(true))
		{
			session.admit(manifest, choice);
			for (Job wrong : List.of(fit, qualification, control, new Job(11, 1, 1, false, blind, Phase.BLIND_CHOICE, transfer),
				new Job(12, 0, 1, false, blind, Phase.BLIND_CHOICE, transfer.replace(Job.fixturePin(recipe), "d".repeat(64)))))
			{
				try { session.admit(manifest, wrong); throw new AssertionError("Child accepted a different scope"); }
				catch (IOException expected) { if (!"ACADEMY_071_LANE_ISOLATION".equals(expected.getMessage())) { throw expected; } }
			}
			session.admit(manifest, new Job(13, 0, 1, false, Job.schedule(blind, 31, 12, true, false), Phase.BLIND_CHOICE, transfer));
		}
		System.out.println("ACADEMY_071_GROUP_ISOLATION_OK rejected=5 reversedPair=1");
	}

	private static String[] scopes(int bits, int length)
	{
		final String[] values = new String[length];
		for (int i = 0; i < length; i++) { if ((bits & (1 << i)) != 0) { values[i] = "FIT"; } }
		return values;
	}

	private static void checkPlainWarmRecipe()
	{
		final var actor = new AcademyScenarioSpec.Actor(16, "ordinary");
		final var npc = new AcademyScenarioSpec.Npc(20008, 14);
		final var setup = new AcademyScenarioSpec(List.of(actor), List.of(), List.of(npc));
		final var prepared = new AcademyScenarioSpec(setup.left(), setup.right(), setup.npcs(), "ordinary",
			List.of(new AcademyScenarioSpec.Status(0, 0, 1068, 1, true)));
		final var party = new AcademyScenarioSpec(List.of(actor, actor), List.of(), List.of(npc));
		final var heldOut = new AcademyCampaign.Recipe("coliseum", new int[] { 0 }, new int[0], 16, 1, 11, "ordinary", 12, true, 11, setup);
		final var withBuff = new AcademyCampaign.Recipe("coliseum", new int[] { 0 }, new int[0], 16, 1, 11, "ordinary", 12, false, 11, prepared);
		final var withParty = new AcademyCampaign.Recipe("coliseum", new int[] { 0, 0 }, new int[0], 16, 1, 11, "ordinary", 12, false, 11, party);
		if (List.of(heldOut, withBuff, withParty).stream().anyMatch(AcademyWarmWorker::plainRecipe))
		{ throw new AssertionError("Holdout, scheduled status and party need a separate worker isolation proof"); }
	}

	private static void checkProfile()
	{
		final var before = System.out;
		final var bytes = new java.io.ByteArrayOutputStream();
		try (var output = new java.io.PrintStream(bytes, false, java.nio.charset.StandardCharsets.UTF_8))
		{
			System.setOut(output);
			try (var span = AcademyProfile071.span(AcademyProfile071.Stage.RECEIPT, 17)) { }
		}
		finally { System.setOut(before); }
		final String record = bytes.toString(java.nio.charset.StandardCharsets.UTF_8).strip();
		if (!Boolean.getBoolean("phantom.academy.profile071"))
		{
			if (!record.isEmpty()) { throw new AssertionError("Profiling must be silent by default"); }
			return;
		}
		final String[] fields = record.split("\t", -1);
		if (fields.length != 7 || !fields[0].equals("ACADEMY_071_PROFILE/1") || Long.parseLong(fields[1]) != ProcessHandle.current().pid()
			|| Long.parseLong(fields[2]) <= 0 || !fields[3].equals("RECEIPT") || !fields[4].equals("17")
			|| Long.parseLong(fields[5]) < 0 || Long.parseLong(fields[6]) < -1)
		{ throw new AssertionError("Process, stage, job, elapsed and optional CPU time must have distinct fields"); }
		System.out.println("ACADEMY_071_PROFILE_CHECK_OK");
	}

	private static void checkReadyIdentity()
	{
		final String pin = "a".repeat(64);
		final String lease = "00000000-0000-0000-0000-000000000001\t53\t1000\n";
		final String record = "ACADEMY_071_LANE_READY/1\t" + pin + "\t2\t7\t54\t2000\t" + lease;
		if (!AcademyWarmWorker.verifiedReady(record, pin, lease, 2, 7, 54, 2000)
			|| AcademyWarmWorker.verifiedReady(record, pin, lease, 2, 7, 54, 2001)
			|| AcademyWarmWorker.verifiedReady(record, pin, lease, 2, 8, 54, 2000)
			|| AcademyWarmWorker.verifiedReady(record, pin, lease, 1, 7, 54, 2000)
			|| AcademyWarmWorker.verifiedReady(record, pin, lease.replace("0001", "0002"), 2, 7, 54, 2000)
			|| AcademyWarmWorker.verifiedReady(record, "b".repeat(64), lease, 2, 7, 54, 2000))
		{ throw new AssertionError("Readiness belongs to one manifest, request, lane, epoch and process incarnation"); }
	}

	private static Job checkColdFallback()
	{
		final var limits = new AcademyCampaignPlan.Limits(4, 1, 12, 180, 32, 512, 1, 7, List.of("coliseum"), List.of("ordinary"));
		final var manifest = new AcademyCampaign.Manifest(Path.of("stock"), Path.of("geo"), null, 1, "", "", "", "", "stock", "auto", 0,
			limits, null, "", "");
		final var actor = new AcademyScenarioSpec.Actor(16, "ordinary");
		final var npc = new AcademyScenarioSpec.Npc(20008, 14);
		final var setup = new AcademyScenarioSpec(List.of(actor), List.of(), List.of(npc));
		final var recipe = new AcademyCampaign.Recipe("coliseum", new int[] { 0 }, new int[0], 16, 1, 11, "ordinary", 12, false, 11, setup);
		final String id = "n-1_0_16_16_3_1_3_1_22_sword@o11^" + "a".repeat(64);
		final var warmJob = new Job(0, 0, 0, false, recipe, Phase.FIT, id);
		if (!AcademyWarmWorker.eligible(manifest, warmJob)
			|| AcademyWarmWorker.eligible(manifest, new Job(0, 0, 0, false, recipe, Phase.BLIND_CHOICE, id))
			|| AcademyWarmWorker.eligible(manifest, new Job(0, 0, 0, false, recipe, Phase.FIT, id.replace("_3_1", "_4338_1"))))
		{ throw new AssertionError("Only the explicit serial native recipe is admitted"); }
		return warmJob;
	}

	private static void checkRejectedStartup(Path directory, Job job) throws Exception
	{
		final var root = AcademyCampaign.owned(directory);
		if (!root.getParent().endsWith(AcademyWarmWorker.TASK)) { throw new IllegalArgumentException("ACADEMY_071_CHECK_OWNED_ROOT"); }
		final String profile = "ACADEMY_071_PROFILE/1\t54\t2000\tWORKER\t0\t200\t150";
		final var noise = Files.write(root.resolve("localized-profile.log"),
			("\u00FF localized console message\r\n" + profile + "\r\n").getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
		if (AcademyBenchmark071.readWorkerProfile(noise).lines().noneMatch(profile::equals))
		{ throw new AssertionError("A Windows console diagnostic must not hide the ASCII worker profile"); }
		System.out.println("ACADEMY_071_LOCALIZED_PROFILE_CHECK_OK");
		final var dir = Files.createDirectory(root.resolve("academy-campaign"));
		final var stock = Files.createDirectory(root.resolve("empty-stock"));
		Files.createDirectories(stock.resolve("config"));
		Files.createDirectories(stock.resolve("data"));
		final var geo = Files.createDirectory(root.resolve("empty-geo"));
		Files.createDirectory(dir.resolve("jobs"));
		final var limits = new AcademyCampaignPlan.Limits(4, 1, 12, 180, 32, 512, 1, 7,
			List.of("coliseum", "giran"), List.of("ordinary"), List.of(), true, true);
		final var manifest = new AcademyCampaign.Manifest(stock, geo, null, 1, "0".repeat(64), "0".repeat(64), "0".repeat(64), "",
			"stock", "auto", 0, limits, null, "a".repeat(64), "");
		final String manifestText = manifest.encode();
		final String pin = PhantomCombatScenarioGenerator.digest(manifestText);
		final var owner = ProcessHandle.current();
		final List<String> epochs = List.of("00000000-0000-0000-0000-000000000001", "00000000-0000-0000-0000-000000000002");
		final String identity = "\t" + owner.pid() + "\t" + owner.info().startInstant().orElseThrow().toEpochMilli() + "\n";
		Files.writeString(dir.resolve("manifest.tsv"), manifestText);
		final Path lane = AcademyCampaignWorker.reserve(dir, pin, job);
		for (String epoch : epochs)
		{
			final String lease = epoch + identity;
			Files.writeString(dir.resolve("lease.tsv"), lease);
			try (var worker = new AcademyWarmWorker(dir, 0))
			{
				if (worker.start(manifest, pin, lease, lane, job.index(), System.nanoTime() + TimeUnit.SECONDS.toNanos(30)))
				{ throw new AssertionError("A child with the wrong engine pin became ready"); }
			}
			AcademyWarmWorker.requireRetired(dir, 1);
			if (Files.exists(lane.resolve("claim.tsv")) || Files.exists(lane.resolve("result.tsv")))
			{ throw new AssertionError("Rejected startup must leave the original reservation unclaimed"); }
		}
		for (String epoch : epochs)
		{
			if (!Files.readString(lane.resolve("persistent-start-" + epoch + ".txt")).equals("ACADEMY_071_COLD_FALLBACK\tNOT_READY\n"))
			{ throw new AssertionError("Readiness failure must be recorded for each owner without overwriting the prior record"); }
		}
		final String log = Files.readString(lane.resolve("persistent.log"));
		if (log.lines().filter(line -> line.contains("ACADEMY_ISOLATION_OR_ENGINE_BINDING")).count() != 2)
		{ throw new AssertionError("Both candidate processes must reach the native pin check"); }
		final var profiles = log.lines().filter(line -> line.startsWith("ACADEMY_071_PROFILE/1\t")).toList();
		final int expectedProfiles = Boolean.getBoolean("phantom.academy.profile071") ? 2 : 0;
		if (profiles.size() != expectedProfiles || profiles.stream().anyMatch(line -> !line.matches("ACADEMY_071_PROFILE/1\t[0-9]+\t[0-9]+\tWORKER\t"
			+ job.index() + "\t[0-9]+\t(-1|[0-9]+)")))
		{ throw new AssertionError("Both rejected worker processes must inherit the opt-in diagnostic setting"); }
		System.out.println("ACADEMY_071_REJECTED_STARTUP_CHECK_OK owners=2 claims=0 results=0");
	}

	private AcademySemantic071Checks() { }
}
