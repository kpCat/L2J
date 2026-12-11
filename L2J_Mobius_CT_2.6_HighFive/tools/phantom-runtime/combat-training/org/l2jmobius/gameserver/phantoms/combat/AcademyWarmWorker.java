package org.l2jmobius.gameserver.phantoms.combat;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.atomicWrite;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Manifest;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;

/** Opt-in serial executor. The existing receipt and reservation codecs remain the authority. */
final class AcademyWarmWorker implements AutoCloseable
{
	static final String TASK = "PHANTOM-ACADEMY-EFFICIENT-GENERALIZED-LEARNING-071";
	private static final int RECYCLE_AFTER = 32;
	// Power Strike, Heal and Might have no persistent provider outside the private scene.
	private static final Set<Integer> SIMPLE_SKILLS = Set.of(3, 1011, 1068);
	private final Path dir;
	private final int slot;
	private Process child;
	private BufferedWriter requests;
	private int episodes;

	static final class Group implements AutoCloseable
	{
		private final AcademyWarmWorker[] lanes;

		Group(Path dir, Manifest manifest)
		{
			final boolean enabled = Boolean.getBoolean("phantom.academy.persistent071") && manifest.limits().adaptive()
				&& manifest.limits().workers() <= 4;
			lanes = new AcademyWarmWorker[enabled ? manifest.limits().workers() : 0];
			for (int i = 0; i < lanes.length; i++) { lanes[i] = new AcademyWarmWorker(dir, i); }
		}

		String obtain(Path dir, Manifest manifest, String pin, String lease, Job job, int slot) throws Exception
		{
			return lanes.length == 0 ? AcademyCampaignWorker.obtain(dir, manifest, pin, lease, job)
				: lanes[slot].obtain(manifest, pin, lease, job);
		}

		void retireFrom(int slot) throws IOException
		{
			IOException failure = null;
			for (int i = slot; i < lanes.length; i++)
			{
				try { lanes[i].close(); }
				catch (IOException error)
				{
					if (failure == null) { failure = error; }
					else { failure.addSuppressed(error); }
				}
			}
			if (failure != null) { throw failure; }
		}

		@Override public void close() throws IOException { retireFrom(0); }
	}

	AcademyWarmWorker(Path dir, int slot)
	{
		this.dir = dir;
		this.slot = slot;
	}

	static boolean eligible(Manifest manifest, Job job)
	{
		if (manifest.petControl() != 0 || job.phase() == null || job.phase().policyEvaluation()
			|| job.objectiveId().isEmpty()) { return false; }
		final var objective = AcademyObjectivePlan.decode(job.objectiveId());
		final var setup = job.recipe().setup();
		return objective.component() && objective.single() && objective.itemId() == 0 && objective.linkedSource().isEmpty()
			&& SIMPLE_SKILLS.contains(objective.first()) && setup != null && setup.encounter().equals("ordinary")
			&& setup.npcCast() == null && setup.reagentCast() == null && setup.trapCast() == null && setup.cubicMode() == null
			&& setup.supportGrant() == null && setup.petMeal() == null && setup.petCall() == null && setup.revival() == null
			&& setup.npcs().stream().noneMatch(npc -> npc.raidFocus() || npc.pull() != null || npc.herbItem() != 0 || npc.plasma() != null);
	}

	private static FileChannel slotLock(Path dir, int slot) throws IOException
	{
		return FileChannel.open(dir.resolve("persistent-" + slot + ".lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE, NOFOLLOW_LINKS);
	}

	static void requireRetired(Path dir, int slots) throws IOException
	{
		for (int i = 0; i < slots; i++)
		{
			if (Files.notExists(dir.resolve("persistent-" + i + ".lock"), NOFOLLOW_LINKS)) { continue; }
			try (var channel = slotLock(dir, i); var lock = channel.tryLock())
			{
				if (lock == null) { throw new IOException("ACADEMY_071_PRIOR_LANE_EXIT_PENDING " + i); }
			}
		}
	}

	String obtain(Manifest manifest, String pin, String lease, Job job) throws Exception
	{
		final Path lane = AcademyCampaignWorker.reserve(dir, pin, job);
		final Path claim = lane.resolve("claim.tsv"), result = lane.resolve("result.tsv");
		if (!eligible(manifest, job) || Files.exists(claim, NOFOLLOW_LINKS) || Files.exists(result, NOFOLLOW_LINKS)
			|| Instant.now().getEpochSecond() >= manifest.start() + manifest.limits().deadlineSeconds())
		{
			close();
			return AcademyCampaignWorker.obtain(dir, manifest, pin, lease, job);
		}
		if (child != null && !child.isAlive()) { close(); }
		if (child == null && !start(manifest, lease, lane))
		{ return AcademyCampaignWorker.obtain(dir, manifest, pin, lease, job); }

		// After the claim, recovery may account for this job exactly once. It must never dispatch it again.
		atomicWrite(claim, lease, 256, false);
		boolean complete = false;
		try
		{
			requests.write(Integer.toString(job.index()));
			requests.newLine();
			requests.flush();
			final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(AcademyCampaignWorker.waitSeconds(manifest, job));
			while (Files.notExists(result, NOFOLLOW_LINKS) && child.isAlive() && System.nanoTime() < deadline) { Thread.sleep(100); }
			if (Files.notExists(result, NOFOLLOW_LINKS))
			{
				AcademyCampaignWorker.requestStop(lane);
				close();
				if (Files.notExists(result, NOFOLLOW_LINKS)) { throw new IOException("ACADEMY_071_CLAIMED_RESULT_MISSING " + job.index()); }
			}
			final String content = read(result, AcademyCampaign.RESULT_LIMIT);
			final var decoded = AcademyCampaignWorker.decode(content, pin, job);
			if (++episodes >= RECYCLE_AFTER || decoded.outcome().startsWith("ABORTED_")) { close(); }
			complete = true;
			return content;
		}
		finally
		{
			if (!complete && child != null) { AcademyCampaignWorker.requestStop(lane); }
		}
	}

	private boolean start(Manifest manifest, String lease, Path lane) throws IOException
	{
		final Path tmp = lane.resolve("persistent-tmp");
		if (Files.notExists(tmp, NOFOLLOW_LINKS)) { Files.createDirectory(tmp); }
		final Path log = lane.resolve("persistent.log");
		if (Files.notExists(log, NOFOLLOW_LINKS)) { Files.createFile(log); }
		final var builder = AcademyCampaignWorker.child(manifest, dir, AcademyCampaign.plain(tmp), "worker-warm",
			Integer.toString(slot), lease.split("\t")[0]);
		builder.redirectOutput(ProcessBuilder.Redirect.appendTo(AcademyCampaign.plain(log).toFile()));
		try { child = builder.start(); }
		catch (IOException failure)
		{
			atomicWrite(lane.resolve("persistent-start.txt"), "ACADEMY_071_COLD_FALLBACK\n", 256, false);
			return false;
		}
		requests = new BufferedWriter(new OutputStreamWriter(child.getOutputStream(), StandardCharsets.UTF_8));
		return true;
	}

	@Override public void close() throws IOException
	{
		if (child == null) { return; }
		try { requests.close(); }
		catch (IOException closed) { if (child.isAlive()) { throw closed; } }
		try
		{
			if (!child.waitFor(60, TimeUnit.SECONDS)) { throw new IOException("ACADEMY_071_LANE_STOP_PENDING pid=" + child.pid()); }
		}
		catch (InterruptedException interrupted)
		{
			Thread.currentThread().interrupt();
			throw new IOException("ACADEMY_071_LANE_STOP_INTERRUPTED", interrupted);
		}
		child = null;
		requests = null;
		episodes = 0;
	}

	static void run(Path root, Path dir, String[] args) throws Exception
	{
		if (args.length != 4 || !args[2].matches("[0-3]") || !args[3].matches("[a-f0-9-]{36}"))
		{ throw new IOException("ACADEMY_071_WORKER_ARGUMENTS"); }
		final int slot = Integer.parseInt(args[2]);
		final String epoch = args[3];
		final String text = read(dir.resolve("manifest.tsv"), AcademyCampaign.MANIFEST_LIMIT);
		final String pin = PhantomCombatScenarioGenerator.digest(text);
		final Manifest manifest = Manifest.parse(text);
		AcademyCampaign.paths(root, dir, manifest);
		final String[] owner = read(dir.resolve("lease.tsv"), 256).strip().split("\t");
		if (slot >= manifest.limits().workers() || !owner[0].equals(epoch) || !AcademyCampaignWorker.alive(owner)
			|| ProcessHandle.current().parent().orElseThrow().pid() != Long.parseLong(owner[1]))
		{ throw new IOException("ACADEMY_071_LANE_AUTHORITY"); }
		try (var channel = slotLock(dir, slot); var lock = channel.tryLock();
			var session = new AcademyCampaignWorker.Session(true);
			var input = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)))
		{
			if (lock == null) { throw new IOException("ACADEMY_071_LANE_ALREADY_ACTIVE"); }
			int last = -1;
			for (int count = 0; count < RECYCLE_AFTER && AcademyCampaignWorker.alive(owner); count++)
			{
				final String line = input.readLine();
				if (line == null) { break; }
				if (!line.matches("0|[1-9][0-9]{0,4}")) { throw new IOException("ACADEMY_071_LANE_REQUEST"); }
				final int index = Integer.parseInt(line);
				if (index <= last) { throw new IOException("ACADEMY_071_LANE_REPLAY"); }
				last = index;
				System.out.printf("ACADEMY_071_LANE pid=%d slot=%d job=%d epoch=%s%n", ProcessHandle.current().pid(), slot, index, epoch);
				if (!AcademyCampaignWorker.episode(dir, manifest, pin, index, epoch, session)) { break; }
			}
		}
	}
}
