package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.require;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.TimeUnit;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Result;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** The parent alone owns the curriculum lease, claims, proof files and the page cursor.
 * Each child has an independent World. A child can neither issue nor publish a result. */
final class AcademyFamilyPool072 implements AutoCloseable
{
	private final Path root, geo, output;
	private final String trainer, engine;
	private final int maximum;
	private final LinkedBlockingDeque<Lane> free;
	private final List<Lane> lanes = new ArrayList<>();
	private int completed, measured, quarantined, active;
	private String phase = "FIT";
	private int cursor;
	boolean enabled;

	AcademyFamilyPool072(Path root, Path geo, Path output, String trainer, int maximum) throws IOException
	{
		require(maximum >= 1 && maximum <= 16, "bounded family workers");
		this.root = root;
		this.geo = geo;
		this.output = output;
		this.trainer = trainer;
		this.maximum = maximum;
		engine = AcademyKnowledge.enginePin();
		free = new LinkedBlockingDeque<>(maximum);
		for (String directory : List.of("initial-mechanical-proofs", "initial-observed-law-proofs",
			"initial-fixture-issues", "initial-shared-law-observations"))
		{
			final var path = root.resolve(directory);
			if (java.nio.file.Files.notExists(path, java.nio.file.LinkOption.NOFOLLOW_LINKS)) { java.nio.file.Files.createDirectory(path); }
			AcademyCampaign.plain(path);
		}
	}

	static List<List<Integer>> batches(List<Set<String>> fixtures)
	{
		final var groups = new ArrayList<List<Integer>>();
		final var used = new HashSet<String>();
		for (int i = 0; i < fixtures.size(); i++)
		{
			if (groups.isEmpty() || !java.util.Collections.disjoint(used, fixtures.get(i)))
			{
				groups.add(new ArrayList<>());
				used.clear();
			}
			used.addAll(fixtures.get(i));
			groups.getLast().add(i);
		}
		return groups;
	}

	static int capacity(int requested, int processors, long availableBytes, double load)
	{
		if (!Double.isFinite(load) || load < 0 || load > .97) { return 0; }
		final int memory = (int) Math.max(0, ((availableBytes >> 20) - 4096) / (2048 + 384));
		return Math.min(Math.min(requested, processors), Math.min(load > .85 ? 1 : 16, memory));
	}

	int resize(int jobs, String stage, int next) throws IOException
	{
		final var os = (com.sun.management.OperatingSystemMXBean) java.lang.management.ManagementFactory.getOperatingSystemMXBean();
		final int count = capacity(maximum, Runtime.getRuntime().availableProcessors(),
			os.getFreeMemorySize() + (long) lanes.size() * (2048L << 20), os.getCpuLoad());
		phase = stage;
		cursor = next;
		while (lanes.size() > count)
		{
			final var lane = lanes.removeLast();
			require(free.remove(lane), "only idle lanes retire at page boundary");
			lane.close();
		}
		while (lanes.size() < Math.min(count, jobs))
		{
			final var lane = new Lane();
			lanes.add(lane);
			free.add(lane);
		}
		report();
		return lanes.size();
	}

	private synchronized void report() throws IOException
	{
		final long started = lanes.stream().filter(lane -> lane.process != null && lane.process.isAlive()).count();
		AcademyCourseStorage.atomicWrite(output.resolve("running.tsv"),
			String.join("\t", "ACADEMY_FAMILY_RUNNING/1", phase, "" + cursor, "" + completed, "" + measured,
				"" + quarantined, "" + active, "" + started, "" + maximum) + "\n", 512, true);
	}

	static Result cleanupAbort() { return new Result(AcademyCampaign.CLEANUP_ABORT, List.of(), 0, 0, 0); }
	static Result ownerLost() { return new Result("ABORTED_OWNER_LOST", List.of(), 0, 0, 0); }
	static Result raidRefusal() { return new Result("UNSUPPORTED_RAID_RECOVERY_REFUSAL", List.of(), 0, 0, 0); }

	// The pinned trainer appended combat diagnostics (including boolean literals) to the refusal code.
	// Only its empty refused() result can be reconstructed. A malformed measurement stays fatal.
	static boolean malformedRefusal(IllegalArgumentException failure)
	{
		if (!"ACADEMY_NATIVE_RESULT".equals(failure.getMessage()) || failure.getCause() != null || failure.getSuppressed().length != 0)
		{ return false; }
		final var frames = failure.getStackTrace();
		int i = 0;
		while (i < frames.length && frames[i].getClassName().equals(Result.class.getName()) && frames[i].getMethodName().equals("<init>")) { i++; }
		return i > 0 && i < frames.length && frames[i].getClassName().equals(AcademyScenario066.class.getName())
			&& frames[i].getMethodName().equals("refused");
	}

	private static Result observePrimitive(Job job, AcademyObjectivePlan.Objective objective) throws Exception
	{
		try { return AcademyScenario066.observeInitialPrimitive(job.recipe(), objective); }
		catch (IllegalArgumentException failure)
		{
			if (job.recipe().setup() == null || !job.recipe().setup().pairedRaidRecovery() || !malformedRefusal(failure)) { throw failure; }
			System.err.println("ACADEMY_RAID_RECOVERY_REFUSAL credit=NONE fixture=" + objective.fixturePin());
			return raidRefusal();
		}
	}

	synchronized void pageCommitted(int next) throws IOException
	{
		cursor = next;
		report();
	}

	Result observe(String scope, Job job, AcademyNativeWorkWave072.RankOrder rank, Path claim) throws Exception
	{
		final Lane lane = free.take();
		boolean assigned = false;
		try
		{
			lane.start();
			synchronized (this) { active++; assigned = true; report(); }
			java.nio.file.Files.createFile(claim);
			final Result result = lane.execute(scope, job, rank);
			if (result.outcome().equals(AcademyCampaign.CLEANUP_ABORT))
			{
				lane.close();
			}
			return result;
		}
		finally
		{
			synchronized (this) { if (assigned) { active--; } }
			if (lane.process == null) { free.addLast(lane); }
			else { free.addFirst(lane); }
		}
	}

	synchronized void published(Result result) throws IOException
	{
		completed++;
		if (result.outcome().equals("MEASURED")) { measured++; }
		if (result.outcome().equals(AcademyCampaign.CLEANUP_ABORT) || result.outcome().equals("ABORTED_OWNER_LOST")) { quarantined++; }
		report();
		// A repeated infrastructure fault must not consume the agenda.
		require(quarantined < 3, "repeated native cleanup quarantine");
	}

	private static String read(DataInputStream pipe, int maximum) throws IOException
	{
		final int length = pipe.readInt();
		require(length >= 0 && length <= maximum, "bounded worker message");
		final byte[] bytes = new byte[length];
		pipe.readFully(bytes);
		return new String(bytes, StandardCharsets.UTF_8);
	}

	private static void send(DataOutputStream pipe, String text) throws IOException
	{
		final byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
		pipe.writeInt(bytes.length);
		pipe.write(bytes);
		pipe.flush();
	}

	private final class Lane implements AutoCloseable
	{
		private volatile Process process;
		private DataInputStream from;
		private DataOutputStream to;

		void start() throws IOException
		{
			if (process != null) { return; }
			final var builder = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java.exe").toString(),
				"-Xmx2g", "-XX:ActiveProcessorCount=2", "-XX:-UsePerfData", "-Djava.io.tmpdir=" + System.getProperty("java.io.tmpdir"),
				"-Dphantom.academy.standalone=true", "-Dphantom.academy.basicAudit=true",
				"-Dphantom.academy.componentTrace=true", "-Dphantom.academy.transientInventory=true",
				"-Dphantom.academy.root=" + root, "-cp", System.getProperty("java.class.path"),
				AcademyFamilyPool072.class.getName(), geo.toString(), trainer, engine, Long.toString(ProcessHandle.current().pid()));
			process = builder.redirectError(ProcessBuilder.Redirect.INHERIT).start();
			from = new DataInputStream(process.getInputStream());
			to = new DataOutputStream(process.getOutputStream());
			require(read(from, 128).equals("READY"), "standalone family worker");
		}

		Result execute(String scope, Job job, AcademyNativeWorkWave072.RankOrder rank) throws IOException, InterruptedException
		{
			final String reply;
			try
			{
				dispatch(scope, job, rank);
				reply = read(from, AcademyCampaign.RESULT_LIMIT);
			}
			catch (java.io.EOFException disconnected)
			{
				// Never retry a claimed job. Only a confirmed dead process can forfeit its result.
				if (!process.waitFor(15, TimeUnit.SECONDS)) { throw disconnected; }
				System.err.println("ACADEMY_WORKER_EOF pid=" + process.pid() + " exit=" + process.exitValue() + " credit=NONE");
				from.close();
				process = null;
				return ownerLost();
			}
			require(!reply.equals("FAILED"), "worker reported a native failure");
			return AcademyCampaignWorker.decode(reply, scope, job);
		}

		private void dispatch(String scope, Job job, AcademyNativeWorkWave072.RankOrder rank) throws IOException
		{
			to.writeUTF(scope);
			to.writeBoolean(rank != null);
			if (rank != null)
			{
				to.writeUTF(rank.fixture());
				to.writeUTF(rank.inputs());
				to.writeUTF(String.join(",", rank.laws()));
				to.writeDouble(rank.successUpperBound());
			}
			send(to, job.encode());
		}

		@Override public void close() throws IOException
		{
			if (process == null) { return; }
			if (process.isAlive()) { to.close(); }
			try
			{
				if (!process.waitFor(60, TimeUnit.SECONDS) || process.exitValue() != 0) { throw new IOException("family worker exit"); }
			}
			catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new IOException(interrupted); }
			finally { from.close(); }
			process = null;
		}
	}

	@Override public void close() throws IOException
	{
		IOException problem = null;
		for (var lane : lanes)
		{
			try { lane.close(); }
			catch (IOException failed) { if (problem == null) { problem = failed; } else { problem.addSuppressed(failed); } }
		}
		if (problem != null) { throw problem; }
	}

	public static void main(String[] args)
	{
		final var out = new DataOutputStream(System.out);
		System.setOut(System.err);
		int exit = 1;
		try
		{
			require(args.length == 4 && ProcessHandle.current().parent().orElseThrow().pid() == Long.parseLong(args[3])
				&& AcademyCampaign.trainerPin().equals(args[1]) && AcademyKnowledge.enginePin().equals(args[2]), "pinned parent and native worker");
			AcademyActors.bootstrap(Path.of(".").toRealPath(), Path.of(args[0]));
			final var idle = AcademyActors.idleBaseline();
			final var in = new DataInputStream(System.in);
			send(out, "READY");
			while (true)
			{
				final String scope;
				try { scope = in.readUTF(); } catch (java.io.EOFException end) { break; }
				final var rank = in.readBoolean() ? new AcademyNativeWorkWave072.RankOrder(in.readUTF(), in.readUTF(),
					List.of(in.readUTF().split(",")), in.readDouble()) : null;
				final var job = Job.decode(read(in, Job.REQUEST_LIMIT));
				final var objective = AcademyObjectivePlan.decode(job.objectiveId());
				require(scope.matches("[a-f0-9]{64}") && !job.baseline() && job.phase() != null, "primitive order");
				Result result;
				try
				{
					if (rank == null) { result = observePrimitive(job, objective); }
					else
					{
						final var prepared = AcademyScenario066.observeInitialPreparedPrimitive(job, objective, rank);
						result = prepared.nativeResult();
						require(!result.outcome().equals("MEASURED") || prepared.initializedRanks() == rank.laws().size(), "prepared ranks");
					}
					AcademyActors.requireIdle(idle);
				}
				catch (AcademyActors.CleanupFailure failure)
				{
					failure.printStackTrace(System.err);
					result = cleanupAbort();
				}
				StockCombatTrainingCapture.requireDatabaseFree();
				send(out, AcademyCampaignWorker.encode(scope, job, result));
				if (result.outcome().equals(AcademyCampaign.CLEANUP_ABORT)) { break; }
			}
			ThreadPool.shutdown();
			exit = 0;
		}
		catch (Exception | LinkageError | AssertionError failure)
		{
			failure.printStackTrace(System.err);
			try { send(out, "FAILED"); } catch (IOException broken) { failure.addSuppressed(broken); }
		}
		System.exit(exit);
	}
}
