package org.l2jmobius.gameserver.phantoms.combat;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.atomicWrite;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import org.l2jmobius.gameserver.model.actor.AcademyImpact;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Action;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Manifest;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Result;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyProfile071.Stage;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** A coordinator never retries an issued native episode whose outcome was lost. */
final class AcademyCampaignWorker
{
	// Only native worker JVMs use this engine. The coordinator, historical evaluators
	// and their immutable manifests continue to use the original stock engine.
	static final String SERVITOR_ENGINE = "30a55ffae9b68f5397f2e51238171353ebacca396b100c7cc7d8bb559932aa6e";
	private static final String SOURCE_ENGINE = "98c60ef3b0e0e2bab8977e37872e054471e6a1dd6708a3b538d3c257e14771ce";

	static Path privateEngine(Path root, String source) throws IOException
	{
		final Path engine = AcademyCampaign.plain(root.resolve("versions").resolve(SERVITOR_ENGINE).resolve("GameServer.jar"));
		if (!AcademyProgram070.authorizedRoot(root) || !source.equals(SOURCE_ENGINE)
			|| !SERVITOR_ENGINE.equals(PhantomSimCompatibility052.fileFingerprint(engine)))
		{ throw new IOException("ACADEMY_PRIVATE_SERVITOR_ENGINE"); }
		return engine;
	}

	static Path jobDir(Path dir, int index) { return dir.resolve("jobs").resolve(String.format(Locale.ROOT, "%05d", index)); }

	static boolean alive(String[] identity)
	{
		if (identity.length != 3) { return false; }
		final long start = Long.parseLong(identity[2]);
		return ProcessHandle.of(Long.parseLong(identity[1])).filter(ProcessHandle::isAlive)
			.flatMap(p -> p.info().startInstant()).map(i -> i.toEpochMilli() == start).orElse(false);
	}

	private static String request(String pin, Job job) { return pin + "\n" + job.encode() + "\n"; }

	static void verifyReservation(Path lane, String pin, Job job) throws IOException
	{
		AcademyCampaign.plain(lane);
		if (!read(lane.resolve("request.tsv"), Job.REQUEST_LIMIT).equals(request(pin, job))
			|| !read(lane.resolve("claim.tsv"), 256).matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\t[1-9][0-9]{0,18}\t[1-9][0-9]{0,18}\n"))
		{ throw new IOException("ACADEMY_EPISODE_RESERVATION"); }
	}

	static Path reserve(Path dir, String pin, Job job) throws IOException
	{
		final Path lane = jobDir(dir, job.index());
		if (Files.notExists(lane, NOFOLLOW_LINKS)) { Files.createDirectory(lane); }
		AcademyCampaign.plain(lane);
		final Path requestFile = lane.resolve("request.tsv");
		final String request = request(pin, job);
		if (Files.notExists(requestFile, NOFOLLOW_LINKS)) { atomicWrite(requestFile, request, Job.REQUEST_LIMIT, false); }
		else if (!request.equals(read(requestFile, Job.REQUEST_LIMIT))) { throw new IOException("ACADEMY_JOB_ID_COLLISION"); }
		return lane;
	}

	static String obtain(Path dir, Manifest manifest, String pin, String lease, Job job) throws Exception
	{
		final Path lane = reserve(dir, pin, job);
		final Path resultFile = lane.resolve("result.tsv"), claim = lane.resolve("claim.tsv");
		if (Files.exists(resultFile, NOFOLLOW_LINKS))
		{
			verifyReservation(lane, pin, job);
			final String result = read(resultFile, AcademyCampaign.RESULT_LIMIT);
			decode(result, pin, job);
			return result;
		}
		if (Files.exists(claim, NOFOLLOW_LINKS))
		{
			verifyReservation(lane, pin, job);
			// The prior child checks its real parent. Acquire its OS lease before finalizing an abandoned reservation.
			try (var channel = java.nio.channels.FileChannel.open(lane.resolve("worker.lock"), java.nio.file.StandardOpenOption.CREATE,
				java.nio.file.StandardOpenOption.WRITE, NOFOLLOW_LINKS); var lock = waitForRetiredChild(channel))
			{
				if (lock == null) { throw new IOException("ACADEMY_PRIOR_WORKER_EXIT_PENDING"); }
				if (Files.exists(resultFile, NOFOLLOW_LINKS)) { return read(resultFile, AcademyCampaign.RESULT_LIMIT); }
				if (Files.exists(lane.resolve("failure.txt"), NOFOLLOW_LINKS))
				{ throw new IOException("ACADEMY_WORKER_FAULT " + read(lane.resolve("failure.txt"), 8192)); }
				final String abandoned = encode(pin, job, new Result("ABORTED_OWNER_LOST", List.of(), 0, 0, 0));
				atomicWrite(resultFile, abandoned, AcademyCampaign.RESULT_LIMIT, false);
				return abandoned;
			}
		}
		if (Instant.now().getEpochSecond() >= manifest.start() + manifest.limits().deadlineSeconds())
		{
			atomicWrite(claim, lease, 256, false);
			final String expired = encode(pin, job, new Result("ABORTED_WORKER_TIMEOUT", List.of(), 0, 0, 0));
			atomicWrite(resultFile, expired, AcademyCampaign.RESULT_LIMIT, false);
			return expired;
		}
		final Path localTmp = lane.resolve("tmp");
		if (Files.notExists(localTmp, NOFOLLOW_LINKS)) { Files.createDirectory(localTmp); }
		AcademyCampaign.plain(localTmp);
		final String epoch = lease.split("\t")[0];
		final var builder = child(manifest, dir, localTmp, "worker", String.valueOf(job.index()), epoch);
		final Path profileLog = AcademyProfile071.enabled() ? lane.resolve("cold-profile-" + epoch + ".log") : null;
		if (profileLog != null)
		{
			if (Files.notExists(profileLog, NOFOLLOW_LINKS)) { Files.createFile(profileLog); }
			builder.redirectOutput(ProcessBuilder.Redirect.appendTo(AcademyCampaign.plain(profileLog).toFile()));
		}
		atomicWrite(claim, lease, 256, false);
		final Process child = builder.start();
		final byte[] tail = new byte[4096];
		final int[] length = { 0 };
		final Thread output = profileLog == null ? Thread.ofPlatform().daemon().start(() -> drain(child.getInputStream(), tail, length)) : null;
		try
		{
			if (!child.waitFor(waitSeconds(manifest, job), TimeUnit.SECONDS))
			{
				requestStop(lane);
				if (!child.waitFor(60, TimeUnit.SECONDS)) { throw new IOException("ACADEMY_WORKER_STOP_PENDING pid=" + child.pid()); }
			}
			if (output != null) { output.join(2000); }
			if (child.exitValue() != 0 || Files.notExists(resultFile, NOFOLLOW_LINKS))
			{
				final String diagnostic = profileLog == null ? new String(tail, 0, length[0], StandardCharsets.UTF_8) : "log=" + profileLog.getFileName();
				final String detail = "exit=" + child.exitValue() + "\n" + diagnostic;
				if (Files.notExists(lane.resolve("failure.txt"), NOFOLLOW_LINKS)) { atomicWrite(lane.resolve("failure.txt"), detail, 8192, false); }
				throw new IOException("ACADEMY_NATIVE_WORKER " + detail);
			}
			return read(resultFile, AcademyCampaign.RESULT_LIMIT);
		}
		finally { if (child.isAlive()) { requestStop(lane); } }
	}

	static long waitSeconds(Manifest manifest, Job job)
	{
		final long remaining = manifest.start() + manifest.limits().deadlineSeconds() - Instant.now().getEpochSecond();
		return Math.min(240L + job.recipe().durationSeconds(), Math.max(1, remaining));
	}

	static ProcessBuilder child(Manifest manifest, Path dir, Path tmp, String operation, String... arguments) throws IOException
	{
		final var command = new ArrayList<String>();
		final boolean windows = System.getProperty("os.name").startsWith("Windows");
		command.add(Path.of(System.getProperty("java.home"), "bin", windows ? "java.exe" : "java").toString());
		if (AcademyProfile071.enabled()) { command.add("-D" + AcademyProfile071.PROPERTY + "=true"); }
		if (manifest.course() != null && manifest.limits().coverage() && AcademyProgram070.authorizedRoot(dir.getParent()))
		{
			final Path catalogue = manifest.course().resolve(manifest.catalogue());
			if (AcademyRollFitBinding072.present(catalogue))
			{
				final var inputs = AcademyProgram070.catalogueInputs(catalogue);
				if (!inputs.pin().equals(manifest.catalogue()) || inputs.rollFit() == null)
				{ throw new IOException("ACADEMY_ROLL_FIT_WORKER_CATALOGUE"); }
				command.add("-Dphantom.academy.basicAudit=true");
			}
		}
		command.addAll(List.of("-Xmx" + manifest.limits().heapMiB() + "m", "-Djava.io.tmpdir=" + tmp,
			"-Dphantom.academy.standalone=true", "-Dphantom.academy.root=" + dir.getParent(), "-Dphantom.academy.geo=" + manifest.geo(),
			"-Dphantom.academy.campaign=" + System.getProperty("phantom.academy.campaign", ""),
			"-Dphantom.academy.arenas=" + manifest.arenaMap(),
			"-Dphantom.academy.encounter=" + manifest.encounter(), "-Dphantom.academy.servitors=" + manifest.servitors(),
			"-Dphantom.academy.petControl=" + manifest.petControl(), "-XX:-UsePerfData",
			"-cp", classpath(dir.getParent(), manifest), AcademyCampaign.class.getName(), operation, dir.getParent().toString()));
		command.addAll(List.of(arguments));
		return new ProcessBuilder(command).directory(manifest.stock().toFile()).redirectErrorStream(true);
	}

	private static void drain(InputStream in, byte[] tail, int[] length)
	{
		try (in)
		{
			final byte[] block = new byte[2048];
			int n;
			while ((n = in.read(block)) >= 0)
			{
				final int keep = Math.min(tail.length - n, length[0]);
				System.arraycopy(tail, length[0] - keep, tail, 0, keep);
				System.arraycopy(block, 0, tail, keep, n);
				length[0] = keep + n;
			}
		}
		catch (IOException closed) { /* The child may close its console during native shutdown. */ }
	}

	static void requestStop(Path lane) throws IOException
	{
		final Path stop = lane.resolve("cancel.request");
		if (Files.notExists(stop, NOFOLLOW_LINKS)) { atomicWrite(stop, "deadline\n", 64, false); }
	}

	private static java.nio.channels.FileLock waitForRetiredChild(java.nio.channels.FileChannel channel) throws IOException, InterruptedException
	{
		final long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
		do
		{
			final var lock = channel.tryLock();
			if (lock != null) { return lock; }
			Thread.sleep(250);
		}
		while (System.nanoTime() < until);
		return null;
	}

	private static String classpath(Path root, Manifest manifest) throws IOException
	{
		final var entries = new ArrayList<String>();
		for (String path : System.getProperty("java.class.path").split(Pattern.quote(java.io.File.pathSeparator)))
		{ entries.add(AcademyCampaign.plain(Path.of(path)).toString()); }
		if (AcademyProgram070.authorizedRoot(root))
		{
			if (!entries.getFirst().equals(root.resolve("GameServer.jar").toString()) || !manifest.engine().equals(AcademyKnowledge.enginePin()))
			{ throw new IOException("ACADEMY_WORKER_ENGINE_SOURCE"); }
			entries.set(0, privateEngine(root, manifest.engine()).toString());
		}
		return String.join(java.io.File.pathSeparator, entries);
	}

	static void run(Path root, Path dir, String[] args) throws Exception
	{
		if (args.length != 4 || !args[2].matches("[0-9]{1,5}") || !args[3].matches("[a-f0-9-]{36}"))
		{ throw new IOException("ACADEMY_WORKER_ARGUMENTS"); }
		final int index = Integer.parseInt(args[2]);
		try (var profile = AcademyProfile071.span(Stage.WORKER, index); var session = new Session(false))
		{
			final String text = read(dir.resolve("manifest.tsv"), AcademyCampaign.MANIFEST_LIMIT), pin = PhantomCombatScenarioGenerator.digest(text);
			final Manifest m = Manifest.parse(text);
			AcademyCampaign.workerPaths(root, dir, m);
			episode(dir, m, pin, index, args[3], session);
		}
	}

	static final class Session implements AutoCloseable
	{
		private final boolean reusable;
		private String scope;
		private AcademyActors.WorldBaseline baseline;
		private boolean bootstrapped;
		private boolean closed;

		Session(boolean reusable) { this.reusable = reusable; }

		void admit(Manifest manifest, Job job) throws IOException
		{
			if (!reusable) { return; }
			if (!AcademyWarmWorker.eligible(manifest, job)) { throw new IOException("ACADEMY_071_RECIPE_REQUIRES_COLD"); }
			final String required = AcademyWarmWorker.isolation(job);
			if (scope == null) { scope = required; }
			else if (!scope.equals(required)) { throw new IOException("ACADEMY_071_LANE_ISOLATION"); }
		}

		void bootstrap(Manifest manifest, int index) throws Exception
		{
			if (!bootstrapped)
			{
				try (var profile = AcademyProfile071.span(Stage.BOOTSTRAP, index))
				{
					AcademyActors.bootstrap(manifest.stock(), manifest.geo());
					bootstrapped = true;
					if (reusable) { baseline = AcademyActors.idleBaseline(); }
				}
			}
		}

		void requireRestored()
		{
			if (baseline != null) { AcademyActors.requireIdle(baseline); }
		}

		@Override public void close()
		{
			if (closed) { return; }
			closed = true;
			if (bootstrapped)
			{
				try (var profile = AcademyProfile071.span(Stage.WORKER_SHUTDOWN, -1))
				{ org.l2jmobius.commons.threads.ThreadPool.shutdown(); }
			}
		}
	}

	static String reservedJob(Path lane, Manifest manifest, String pin, int index) throws IOException
	{
		final String request = read(lane.resolve("request.tsv"), Job.REQUEST_LIMIT);
		final String encodedJob = request.lines().skip(1).findFirst().orElse("");
		if (!Path.of(".").toRealPath().equals(manifest.stock()) || !request.equals(pin + "\n" + encodedJob + "\n")
			|| !encodedJob.startsWith(index + "\t")) { throw new IOException("ACADEMY_WORKER_RESERVATION_BINDING"); }
		if (manifest.limits().coverage())
		{
			final Path reservations = AcademyCampaign.plain(manifest.course().resolve("receipts"));
			final Path durable = reservations.resolve(String.format(java.util.Locale.ROOT, "%05d.request", index));
			if (!request.equals(read(durable, Job.REQUEST_LIMIT)))
			{ throw new IOException("ACADEMY_069_WORKER_RESERVATION"); }
		}
		return encodedJob;
	}

	static boolean episode(Path dir, Manifest m, String pin, int index, String epoch, Session session) throws Exception
	{
		final Path lane = AcademyCampaign.plain(jobDir(dir, index));
		final String[] owner = read(lane.resolve("claim.tsv"), 256).strip().split("\t");
		if (!owner[0].equals(epoch) || !alive(owner)
			|| ProcessHandle.current().parent().orElseThrow().pid() != Long.parseLong(owner[1]))
		{ throw new IOException("ACADEMY_WORKER_AUTHORITY"); }
		final String encodedJob = reservedJob(lane, m, pin, index);
		try (var channel = java.nio.channels.FileChannel.open(lane.resolve("worker.lock"), java.nio.file.StandardOpenOption.CREATE,
			java.nio.file.StandardOpenOption.WRITE, NOFOLLOW_LINKS); var lock = channel.tryLock())
		{
			if (lock == null || Files.exists(lane.resolve("result.tsv"), NOFOLLOW_LINKS) || !alive(owner)) { throw new IOException("ACADEMY_WORKER_REPLAY"); }
			if (m.limits().coverage())
			{
				// Exact roster decoding can consult native NPC and skill definitions.
				session.bootstrap(m, index);
			}
			final Job job = Job.decode(encodedJob);
			if (m.limits().coverage() && job.recipe().durationSeconds() > m.limits().seconds())
			{ throw new IOException("ACADEMY_069_WORKER_RESERVATION"); }
			final var cancellation = new java.util.concurrent.atomic.AtomicReference<String>();
			final Thread watcher = Thread.ofPlatform().name("AcademyOwnerWatch").daemon().start(() ->
			{
				while (!Thread.currentThread().isInterrupted())
				{
					final String cause = !alive(owner) ? "ABORTED_OWNER_LOST" : Files.exists(lane.resolve("cancel.request"), NOFOLLOW_LINKS)
						? "ABORTED_WORKER_TIMEOUT" : Files.exists(dir.resolve("stop-" + owner[0]), NOFOLLOW_LINKS) ? "ABORTED_OPERATOR_STOP" : null;
					if (cause != null) { cancellation.set(cause); return; }
					try { Thread.sleep(500); } catch (InterruptedException e) { return; }
				}
			});
			Result result;
			try
			{
				session.admit(m, job);
				session.requireRestored();
				final var knowledge = knowledge(dir, lane, job, m);
				if (cancellation.get() != null) { throw new InterruptedException("Cancelled before bootstrap"); }
				session.bootstrap(m, index);
				final var objective = job.phase() == null ? null : AcademyObjectivePlan.objective(m.limits(), job);
				final Integer forced = objective == null || job.phase().policyEvaluation() ? null
					: objective.arm(objective.firstArm(job.phase(), job.baseline()));
				final var model = m.limits().adaptive() && job.phase().policyEvaluation() && job.baseline()
					? job.phase() == AcademyObjectivePlan.Phase.PREVIOUS_CHOICE ? loadWorkerGeneration(m.generation(), m.stockPin(), false) : null : knowledge;
				final boolean basicAudit = Boolean.getBoolean("phantom.academy.basicAudit") && AcademyBasicAudit072.eligible(job, objective)
					&& AcademyBasicAttackModel.plan(objective, job.recipe()).scope() == AcademyBasicAttackModel.Scope.LAUNCH_MODEL;
				try (var profile = AcademyProfile071.span(Stage.SCENE, index);
					var audit = basicAudit ? AcademyImpact.requestBasicAudit() : null)
				{
					final boolean stockPassive = job.phase() == AcademyObjectivePlan.Phase.FIT && m.limits().coverage()
						&& AcademyProgram070.authorizedRoot(dir.getParent());
					result = objective != null && objective.component()
						? AcademyScenario066.runBootstrapped(job.recipe(), objective, m.petControl(), model, () -> cancellation.get() != null, stockPassive)
						: AcademyNativeEpisode.runBootstrapped(job.recipe(), job.baseline(), model, () -> cancellation.get() != null, objective, forced);
					session.requireRestored();
				}
			}
			catch (InterruptedException interrupted)
			{
				if (cancellation.get() == null || interrupted.getSuppressed().length != 0) { throw interrupted; }
				session.requireRestored();
				result = new Result(cancellation.get(), List.of(), 0, 0, 0);
			}
			catch (AcademyActors.CleanupFailure failure)
			{
				if (!m.limits().curriculum()) { throw failure; }
				StockCombatTrainingCapture.requireDatabaseFree();
				final var diagnostic = new java.io.StringWriter();
				failure.printStackTrace(new java.io.PrintWriter(diagnostic));
				AcademyCourseStorage.atomicWrite(lane.resolve("native-cleanup.txt"),
					diagnostic.toString().substring(0, Math.min(4096, diagnostic.getBuffer().length())), 8192, false);
				// The coordinator validates this zero-evidence result only after this dedicated child exits.
				result = new Result(AcademyCampaign.CLEANUP_ABORT, List.of(), 0, 0, 0);
			}
			finally
			{
				watcher.interrupt();
				Thread.interrupted();
				watcher.join();
			}
			if (!session.reusable || result.outcome().equals(AcademyCampaign.CLEANUP_ABORT)) { session.close(); }
			try (var profile = AcademyProfile071.span(Stage.RECEIPT, index))
			{
				final String content = encode(pin, job, result);
				decode(content, pin, job);
				atomicWrite(lane.resolve("result.tsv"), content, AcademyCampaign.RESULT_LIMIT, false);
			}
			return !result.outcome().startsWith("ABORTED_");
		}
	}

	static AcademyKnowledge loadWorkerGeneration(Path path, String stock, boolean blind) throws IOException
	{
		if (!SERVITOR_ENGINE.equals(AcademyKnowledge.enginePin()))
		{ return blind ? AcademyKnowledge.loadBlind(path, stock) : AcademyKnowledge.load(path, stock); }

		// The coordinator owns the original generation. Only this exact private engine
		// may read a transient copy with the same rows, stock, partition and evidence.
		final String body = read(AcademyCampaign.plain(path), AcademyKnowledge.CURRICULUM_MAX_BYTES);
		final String schema = blind ? AcademyKnowledge.PRODUCT_BLIND_SCHEMA : AcademyKnowledge.PRODUCT_SCHEMA;
		final String prefix = schema + "\t" + SOURCE_ENGINE + "\t";
		if (!path.getFileName().toString().equals(PhantomCombatScenarioGenerator.digest(body) + ".academy")
			|| !body.startsWith(prefix)) { throw new IOException("ACADEMY_WORKER_GENERATION_SOURCE"); }
		final String copy = schema + "\t" + SERVITOR_ENGINE + "\t" + body.substring(prefix.length());
		final Path scratch = Files.createTempDirectory(AcademyCampaign.plain(Path.of(System.getProperty("java.io.tmpdir"))), "knowledge-");
		final Path file = scratch.resolve(PhantomCombatScenarioGenerator.digest(copy) + ".academy");
		try
		{
			AcademyCourseStorage.atomicWrite(file, copy, AcademyKnowledge.CURRICULUM_MAX_BYTES, false);
			return blind ? AcademyKnowledge.loadBlind(file, stock) : AcademyKnowledge.load(file, stock);
		}
		finally
		{
			Files.deleteIfExists(file);
			Files.delete(scratch);
		}
	}

	private static AcademyKnowledge knowledge(Path dir, Path lane, Job job, Manifest manifest) throws IOException
	{
		if (job.phase() != null && job.phase().blind())
		{
			final String name = read(lane.resolve("blind.tsv"), 128).strip();
			if (!name.matches("[a-f0-9]{64}\\.academy")) { throw new IOException("ACADEMY_BLIND_POINTER"); }
			final var generation = dir.resolve(manifest.limits().curriculum() ? "blind-generations" : "generations").resolve(name);
			return loadWorkerGeneration(generation, manifest.stockPin(), manifest.limits().curriculum());
		}
		return job.phase() != null || job.baseline() || manifest.generation() == null ? AcademyKnowledge.empty()
			: loadWorkerGeneration(manifest.generation(), manifest.stockPin(), false);
	}

	static void verifyFrontier(Path dir, String pin, String frontier) throws IOException
	{
		final String[] f = frontier.stripTrailing().split("\n", -1);
		if (f.length != 2) { throw new IOException("ACADEMY_FRONTIER"); }
		final Job job = Job.decode(f[0]);
		final String content = read(jobDir(dir, job.index()).resolve("result.tsv"), AcademyCampaign.RESULT_LIMIT);
		if (!f[1].equals(PhantomCombatScenarioGenerator.digest(content))) { throw new IOException("ACADEMY_FRONTIER_PROOF"); }
		decode(content, pin, job);
	}

	static String encode(String pin, Job job, Result result)
	{
		final var t = new StringBuilder(request(pin, job)).append(result.outcome()).append('\t').append(result.leftSurvivors())
			.append('\t').append(result.rightSurvivors()).append('\t').append(result.elapsedMillis()).append('\n');
		final var opening = result.opening();
		if (opening != null)
		{
			t.append("opening\t").append(opening.relation()).append('\t').append(opening.initial()).append('\t')
				.append(opening.skillId()).append('\t').append(opening.receiptIndex()).append('\t').append(opening.compared())
				.append('\t').append(opening.effectConsulted()).append('\n');
		}
		new TreeMap<>(result.metrics()).forEach((key, value) -> t.append("metric\t").append(key).append('\t').append(value).append('\n'));
		for (Action a : result.actions())
		{
			t.append("action\t").append(a.mechanic()).append('\t').append(a.context()).append('\t').append(a.effective()).append('\t')
				.append(a.opportunity()).append('\t').append(a.actorId()).append('\t').append(a.targetId()).append('\t').append(a.skillId())
				.append('\t').append(a.mpSpent()).append('\t').append(a.elapsedMillis()).append('\t').append(a.academyApplied()).append('\t').append(a.reason())
				.append('\t').append(a.learningSide()).append('\t').append(a.ownerId()).append('\t').append(a.ownerEpoch())
				.append('\t').append(a.hp()).append('\t').append(a.cp()).append('\t').append(a.submitted()).append('\n');
		}
		for (var atom : result.atoms())
		{
			t.append("component066\t").append(atom.ownerId()).append('\t').append(atom.ownerEpoch()).append('\t').append(atom.sourceId())
				.append('\t').append(atom.targetId()).append('\t').append(atom.instanceId()).append('\t').append(atom.skillId()).append('\t').append(atom.rank())
				.append('\t').append(atom.ordinal()).append('\t').append(atom.scope()).append('\t').append(atom.handler()).append('\t').append(atom.phase())
				.append('\t').append(atom.operation()).append('\t').append(atom.before()).append('\t').append(atom.after()).append('\n');
		}
		new TreeMap<>(result.recipients()).forEach((id, role) -> t.append("recipient066\t").append(id).append('\t').append(role).append('\n'));
		return t.toString();
	}

	static Result decode(String content, String pin, Job job) throws IOException
	{
		if (!content.startsWith(request(pin, job))) { throw new IOException("ACADEMY_NATIVE_PROOF"); }
		final List<String> lines = content.lines().toList();
		if (lines.size() < 3) { throw new IOException("ACADEMY_NATIVE_HEADER"); }
		final String[] header = lines.get(2).split("\t");
		if (header.length != 4) { throw new IOException("ACADEMY_NATIVE_HEADER"); }
		final var actions = new ArrayList<Action>();
		final var atoms = new ArrayList<org.l2jmobius.gameserver.model.actor.AcademyEffectTrace.Atom>();
		final var recipients = new TreeMap<Integer, AcademyCampaign.Recipient>();
		final var uniqueActions = new java.util.HashSet<Action>();
		final var metrics = new TreeMap<String, Double>();
		AcademyCampaign.Opening opening = null;
		for (String line : lines.subList(3, lines.size()))
		{
			final String[] f = line.split("\t", -1);
			if (f.length == 18 && f[0].equals("action"))
			{
				final var action = new Action(f[1], f[2], Double.parseDouble(f[3]), Double.parseDouble(f[4]), Integer.parseInt(f[5]),
					Integer.parseInt(f[6]), Integer.parseInt(f[7]), Double.parseDouble(f[8]), Long.parseLong(f[9]), Boolean.parseBoolean(f[10]), f[11],
					Boolean.parseBoolean(f[12]), Integer.parseInt(f[13]), Long.parseLong(f[14]), Double.parseDouble(f[15]),
					Double.parseDouble(f[16]), Double.parseDouble(f[17]));
				if (!uniqueActions.add(action)) { throw new IOException("ACADEMY_DUPLICATE_ACTION"); }
				actions.add(action);
			}
			else if (f.length == 7 && f[0].equals("opening") && opening == null && job.phase() != null)
			{
				opening = new AcademyCampaign.Opening(f[1], f[2], Integer.parseInt(f[3]), Integer.parseInt(f[4]),
					Boolean.parseBoolean(f[5]), Boolean.parseBoolean(f[6]));
			}
			else if (f.length == 3 && f[0].equals("metric") && metrics.putIfAbsent(f[1], Double.parseDouble(f[2])) == null) { /* bounded by Result */ }
			else if (f.length == 15 && f[0].equals("component066") && atoms.size() < org.l2jmobius.gameserver.model.actor.AcademyEffectTrace.LIMIT)
			{
				atoms.add(new org.l2jmobius.gameserver.model.actor.AcademyEffectTrace.Atom(Integer.parseInt(f[1]), Long.parseLong(f[2]),
					Integer.parseInt(f[3]), Integer.parseInt(f[4]), Integer.parseInt(f[5]), Integer.parseInt(f[6]), Integer.parseInt(f[7]),
					Integer.parseInt(f[8]), f[9], f[10], f[11], f[12], Double.parseDouble(f[13]), Double.parseDouble(f[14])));
			}
			else if (f.length == 3 && f[0].equals("recipient066") && !job.objectiveId().isEmpty() && recipients.size() < 40)
			{
				if (recipients.putIfAbsent(Integer.valueOf(f[1]), AcademyCampaign.Recipient.valueOf(f[2])) != null)
				{ throw new IOException("ACADEMY_DUPLICATE_RECIPIENT"); }
			}
			else { throw new IOException("ACADEMY_NATIVE_ROW"); }
		}
		final Result result = new Result(header[0], actions, Integer.parseInt(header[1]), Integer.parseInt(header[2]), Long.parseLong(header[3]), metrics, opening, atoms, recipients);
		AcademyBasicAudit072.validate(job, result);
		if (result.leftSurvivors() > job.recipe().leftClasses().length || result.rightSurvivors() > Math.max(job.recipe().rightClasses().length, job.recipe().npcCount())
			|| !content.equals(encode(pin, job, result))) { throw new IOException("ACADEMY_NATIVE_RESULT_BINDING"); }
		return result;
	}
}
