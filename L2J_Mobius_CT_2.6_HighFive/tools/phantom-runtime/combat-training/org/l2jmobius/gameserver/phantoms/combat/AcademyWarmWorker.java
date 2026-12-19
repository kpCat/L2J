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
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.IntPredicate;

import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Manifest;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Phase;
import org.l2jmobius.gameserver.phantoms.combat.AcademyProfile071.Stage;

/** Opt-in serial executor. The existing receipt and reservation codecs remain the authority. */
final class AcademyWarmWorker implements AutoCloseable
{
	static final String TASK = "PHANTOM-ACADEMY-EFFICIENT-GENERALIZED-LEARNING-071";
	private static final int RECYCLE_AFTER = 32;
	private static final int READY_LIMIT = 256;
	// Power Strike, Heal and Might have no persistent provider outside the private scene.
	private static final Set<Integer> SIMPLE_SKILLS = Set.of(3, 1011, 1068);
	private static final Set<String> LOCAL_HANDLERS = Set.of("PhysicalDamage", "MagicalDamage", "Heal", "Buff");
	private final Path dir;
	private final int slot;
	private Process child;
	private String scope;
	private BufferedWriter requests;
	private int episodes;

	record Assignment(int[] slots, boolean[] retained) { }

	static Assignment assign(String[] running, String[] warmJobs, int capacity)
	{
		if (capacity > running.length || warmJobs.length > capacity || capacity < 0)
		{ throw new IllegalArgumentException("ACADEMY_071_LANE_CAPACITY"); }
		final int[] slots = new int[warmJobs.length];
		Arrays.fill(slots, -1);
		final boolean[] used = new boolean[running.length], retained = new boolean[running.length];
		// Match warm jobs before cold jobs can take an already bootstrapped slot.
		for (int job = 0; job < warmJobs.length; job++)
		{
			if (warmJobs[job] == null) { continue; }
			for (int slot = 0; slot < running.length; slot++)
			{
				if (used[slot] || !warmJobs[job].equals(running[slot])) { continue; }
				slots[job] = slot;
				used[slot] = retained[slot] = true;
				break;
			}
		}
		for (int job = 0; job < warmJobs.length; job++)
		{
			if (slots[job] >= 0) { continue; }
			int free = -1;
			for (int slot = 0; slot < running.length; slot++)
			{
				if (used[slot]) { continue; }
				if (running[slot] == null) { free = slot; break; }
				if (free < 0) { free = slot; }
			}
			slots[job] = free;
			used[free] = true;
		}
		int spare = capacity - warmJobs.length;
		for (int slot = 0; slot < running.length && spare > 0; slot++)
		{
			if (running[slot] != null && !used[slot]) { retained[slot] = true; spare--; }
		}
		return new Assignment(slots, retained);
	}

	static final class Group implements AutoCloseable
	{
		private final AcademyWarmWorker[] lanes;

		Group(Path dir, Manifest manifest)
		{
			final boolean enabled = Boolean.getBoolean("phantom.academy.persistent071") && manifest.limits().adaptive()
				&& manifest.limits().workers() <= 8;
			lanes = new AcademyWarmWorker[enabled ? manifest.limits().workers() : 0];
			for (int i = 0; i < lanes.length; i++) { lanes[i] = new AcademyWarmWorker(dir, i); }
		}

		String obtain(Path dir, Manifest manifest, String pin, String lease, Job job, int slot) throws Exception
		{
			try (var profile = AcademyProfile071.span(Stage.ROUND_TRIP, job.index()))
			{
				return lanes.length == 0 ? AcademyCampaignWorker.obtain(dir, manifest, pin, lease, job)
					: lanes[slot].obtain(manifest, pin, lease, job);
			}
		}

		int[] assign(Manifest manifest, List<Job> jobs, int capacity) throws IOException
		{
			if (lanes.length == 0) { return java.util.stream.IntStream.range(0, jobs.size()).toArray(); }
			final String[] running = new String[lanes.length], warm = new String[jobs.size()];
			for (int i = 0; i < lanes.length; i++)
			{
				final Process process = lanes[i].child;
				if (process != null && process.isAlive()) { running[i] = lanes[i].scope; }
			}
			for (int i = 0; i < jobs.size(); i++)
			{
				final Job job = jobs.get(i);
				if (eligible(manifest, job)) { warm[i] = isolation(job); }
			}
			final var assignment = AcademyWarmWorker.assign(running, warm, capacity);
			// Retire displaced processes before any worker from the new wave starts.
			retire(i -> !assignment.retained()[i]);
			return assignment.slots();
		}

		private void retire(IntPredicate selected) throws IOException
		{
			IOException failure = null;
			for (int i = 0; i < lanes.length; i++)
			{
				if (!selected.test(i)) { continue; }
				try { lanes[i].close(); }
				catch (IOException error)
				{
					if (failure == null) { failure = error; }
					else { failure.addSuppressed(error); }
				}
			}
			if (failure != null) { throw failure; }
		}

		@Override public void close() throws IOException { retire(i -> true); }
	}

	AcademyWarmWorker(Path dir, int slot)
	{
		this.dir = dir;
		this.slot = slot;
	}

	// Each group belongs to one campaign lease. Never share holdout state between
	// phases, trials, objectives or arms, even when the next pair reverses order.
	static String isolation(Job job)
	{
		return job.phase() == Phase.FIT ? "FIT"
			: job.phase() + "\t" + job.stratum() + "\t" + job.baseline() + "\t" + job.objectiveId();
	}

	static boolean eligible(Manifest manifest, Job job)
	{
		if (manifest.petControl() != 0 || job.phase() == null || job.objectiveId().isEmpty()) { return false; }
		final var objective = AcademyObjectivePlan.decode(job.objectiveId());
		if (manifest.limits().coverage() && AcademyBasicAttackModel.directDriver(objective))
		{
			return screenedComponent(manifest, job, objective);
		}
		if (objective.product() == AcademyKnowledge.Product.GROUP)
		{
			final boolean allowed = job.recipe().holdout()
				? job.phase() == Phase.QUALIFICATION || job.phase() == Phase.BLIND_CHOICE
					|| job.phase() == Phase.PREVIOUS_CHOICE && manifest.generation() != null
				: job.phase() == Phase.FIT;
			return manifest.limits().coverage() && allowed && groupFixture(objective, job);
		}
		return job.phase() == Phase.FIT && eligibleObjective(objective) && plainRecipe(job.recipe());
	}

	// Only the screened solo pass. Holdouts keep their own process per phase, trial, arm and objective.
	private static boolean screenedComponent(Manifest manifest, Job job, AcademyObjectivePlan.Objective objective)
	{
		final var recipe = job.recipe();
		final var setup = recipe.setup();
		if (manifest.course() == null || manifest.catalogue() == null || setup == null || objective.transfersMp()
			|| !objective.blindFixturePin().isEmpty() || objective.leftSize() != 1 || objective.rightSize() != 1
			|| !setup.encounter().equals("ordinary") || !objective.matchesFixture(recipe)
			|| !objective.fixturePin().equals(Job.fixturePin(recipe))
			|| !setup.equals(new AcademyScenarioSpec(setup.left(), setup.right(), setup.npcs()))
			|| (recipe.holdout() ? job.phase() != Phase.QUALIFICATION && job.phase() != Phase.BLIND_EFFECT
				&& (job.phase() != Phase.PREVIOUS_EFFECT || manifest.generation() == null) : job.phase() != Phase.FIT))
		{ return false; }
		try
		{
			final String lane = AcademyInitialNativeLane072.snapshot(manifest.course().resolve(manifest.catalogue()));
			return lane != null && lane.startsWith("ACADEMY_GROUP_PASS_SEGMENT/1\t")
				&& (lane.endsWith("\t" + AcademyGroupPass072.COMPONENT + "\n") || AcademyPreFit085.selected(lane));
		}
		catch (IOException unavailable) { return false; }
	}

	// Only unprepared PvE parties comparing a basic attack with a stock attack.
	// A different blind target, when present, is never run in the FIT process.
	private static boolean groupFixture(AcademyObjectivePlan.Objective objective, Job job)
	{
		final Recipe recipe = job.recipe();
		final var setup = recipe.setup();
		if (setup == null || setup.npcs().isEmpty() || !setup.right().isEmpty()
			|| !objective.transferShape() || objective.first() != 0 || objective.itemId() != 0 || !objective.linkedSource().isEmpty()
			|| objective.second() != 3 && objective.second() != 19 && objective.second() != 1177
			|| !setup.encounter().equals(objective.encounter()) || !objective.matchesFixture(recipe)
			|| !objective.fixturePin(job.phase()).equals(Job.fixturePin(recipe))) { return false; }
		return setup.equals(new AcademyScenarioSpec(setup.left(), setup.right(), setup.npcs(), setup.encounter(), List.of()))
			&& setup.left().stream().allMatch(actor -> actor.equals(new AcademyScenarioSpec.Actor(actor.level(), actor.loadout())))
			&& setup.npcs().stream().allMatch(npc -> npc.equals(new AcademyScenarioSpec.Npc(npc.id(), npc.level(), 1000, npc.raidFocus())));
	}

	static boolean eligibleObjective(AcademyObjectivePlan.Objective objective)
	{
		return localObjective(objective) && SIMPLE_SKILLS.contains(objective.first());
	}

	static boolean localObjective(AcademyObjectivePlan.Objective objective)
	{
		return objective.component() && objective.single() && objective.first() > 0 && objective.itemId() == 0
			&& objective.linkedSource().isEmpty() && objective.blindFixturePin().isEmpty();
	}

	static boolean plainRecipe(Recipe recipe)
	{
		final var setup = recipe.setup();
		if (recipe.holdout() || setup == null || !setup.encounter().equals("ordinary")
			|| setup.left().size() != 1 || setup.right().size() + setup.npcs().size() != 1
			|| !setup.equals(new AcademyScenarioSpec(setup.left(), setup.right(), setup.npcs()))) { return false; }
		return java.util.stream.Stream.concat(setup.left().stream(), setup.right().stream())
			.allMatch(actor -> actor.gear() == null && actor.beastShots() == null)
			&& setup.npcs().stream().allMatch(npc -> npc.equals(new AcademyScenarioSpec.Npc(npc.id(), npc.level())));
	}

	/** Select exact stock definitions for isolation QA, without changing which skills go to reusable workers. */
	static String localHandler(Skill skill)
	{
		if (skill == null || !skill.isActive() || skill.isToggle() || skill.isChanneling() || skill.isSelfContinuous()
			|| skill.isTriggeredSkill() || skill.isTransformation() || skill.isGMSkill() || skill.isHeroSkill()
			|| skill.isSuicideAttack() || skill.getFlyRadius() != 0 || skill.getChannelingSkillId() != 0
			|| skill.getItemConsumeCount() != 0 || skill.getChargeConsumeCount() != 0 || skill.getMaxSoulConsumeCount() != 0
			|| skill.getReferenceItemId() != 0 || skill.getAffectRange() > 0
			|| skill.getTargetType() != TargetType.ONE && skill.getTargetType() != TargetType.SELF)
		{ return ""; }
		// A single ordinary target owns its hate list. Scene cleanup already clears it.
		final var bindings = AcademyMechanics.bindings(skill).stream().filter(b -> !b.handler().equals("EffectPoint")).toList();
		if (bindings.size() != 1) { return ""; }
		final var binding = bindings.getFirst();
		if (binding.scope() != EffectScope.GENERAL || binding.execution() != AcademyMechanics.Execution.CAST
			|| !LOCAL_HANDLERS.contains(binding.handler())) { return ""; }
		final var effect = skill.getEffects(EffectScope.GENERAL).getFirst();
		if (!effect.getClass().getName().equals("handlers.skill.effects." + binding.handler()) || effect.getTicks() != 0
			|| !effect.getReferencedSkills().isEmpty() || effect.getRestoredItem() != null || effect.getNpcHitTrigger() != null
			|| effect.getDamageReceivedTrigger() != null || effect.getTrapCounter() != null)
		{ return ""; }
		return binding.handler();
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

	private static Path readiness(Path lane, String epoch)
	{ return lane.resolve("persistent-ready-" + epoch + ".tsv"); }

	private static String readyRecord(String pin, String lease, int slot, int index, long pid, long started)
	{
		return "ACADEMY_071_LANE_READY/1\t" + pin + "\t" + slot + "\t" + index + "\t" + pid + "\t" + started + "\t" + lease;
	}

	static boolean verifiedReady(String record, String pin, String lease, int slot, int index, long pid, long started)
	{ return record.equals(readyRecord(pin, lease, slot, index, pid, started)); }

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
		final String required = isolation(job);
		if (child != null && (!child.isAlive() || !required.equals(scope))) { close(); }
		final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(AcademyCampaignWorker.waitSeconds(manifest, job));
		if (child == null && !start(manifest, pin, lease, lane, job.index(), deadline))
		{ return AcademyCampaignWorker.obtain(dir, manifest, pin, lease, job); }
		scope = required;

		// After the claim, recovery may account for this job exactly once. It must never dispatch it again.
		atomicWrite(claim, lease, 256, false);
		boolean complete = false;
		try
		{
			requests.write(Integer.toString(job.index()));
			requests.newLine();
			requests.flush();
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

	boolean start(Manifest manifest, String pin, String lease, Path lane, int index, long deadline) throws IOException, InterruptedException
	{
		final String epoch = lease.split("\t")[0];
		if (!epoch.matches("[a-f0-9-]{36}")) { throw new IOException("ACADEMY_071_LANE_EPOCH"); }
		final Path ready = readiness(lane, epoch);
		final Path fallback = lane.resolve("persistent-start-" + epoch + ".txt");
		if (!Files.notExists(ready, NOFOLLOW_LINKS)) { throw new IOException("ACADEMY_071_LANE_READY_REPLAY"); }
		final Path tmp = lane.resolve("persistent-tmp");
		if (Files.notExists(tmp, NOFOLLOW_LINKS)) { Files.createDirectory(tmp); }
		final Path log = lane.resolve("persistent.log");
		if (Files.notExists(log, NOFOLLOW_LINKS)) { Files.createFile(log); }
		final var builder = AcademyCampaignWorker.child(manifest, dir, AcademyCampaign.plain(tmp), "worker-warm",
			Integer.toString(slot), epoch, Integer.toString(index));
		builder.redirectOutput(ProcessBuilder.Redirect.appendTo(AcademyCampaign.plain(log).toFile()));
		try { child = builder.start(); }
		catch (IOException failure)
		{
			AcademyCourseStorage.atomicWrite(fallback, "ACADEMY_071_COLD_FALLBACK\tPROCESS_START\n", READY_LIMIT, false);
			return false;
		}
		requests = new BufferedWriter(new OutputStreamWriter(child.getOutputStream(), StandardCharsets.UTF_8));
		final var started = child.info().startInstant();
		while (started.isPresent() && child.isAlive() && System.nanoTime() < deadline)
		{
			if (Files.exists(ready, NOFOLLOW_LINKS))
			{
				if (!verifiedReady(read(ready, READY_LIMIT), pin, lease, slot, index, child.pid(), started.orElseThrow().toEpochMilli()))
				{ throw new IOException("ACADEMY_071_LANE_READY_BINDING"); }
				if (child.isAlive()) { return true; }
				break;
			}
			child.waitFor(100, TimeUnit.MILLISECONDS);
		}
		close();
		AcademyCourseStorage.atomicWrite(fallback, "ACADEMY_071_COLD_FALLBACK\tNOT_READY\n", READY_LIMIT, false);
		return false;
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
		scope = null;
		requests = null;
		episodes = 0;
	}

	static void run(Path root, Path dir, String[] args) throws Exception
	{
		if (args.length != 5 || !args[2].matches("[0-7]") || !args[3].matches("[a-f0-9-]{36}") || !args[4].matches("0|[1-9][0-9]{0,4}"))
		{ throw new IOException("ACADEMY_071_WORKER_ARGUMENTS"); }
		final int slot = Integer.parseInt(args[2]);
		final String epoch = args[3];
		final int first = Integer.parseInt(args[4]);
		try (var profile = AcademyProfile071.span(Stage.WORKER, first)) { runLane(root, dir, slot, epoch, first); }
	}

	private static void runLane(Path root, Path dir, int slot, String epoch, int first) throws Exception
	{
		final String text = read(dir.resolve("manifest.tsv"), AcademyCampaign.MANIFEST_LIMIT);
		final String pin = PhantomCombatScenarioGenerator.digest(text);
		final Manifest manifest = Manifest.parse(text);
		AcademyCampaign.workerPaths(root, dir, manifest);
		final Path leaseFile = dir.resolve("lease.tsv");
		final String lease = read(leaseFile, READY_LIMIT);
		final String[] owner = lease.strip().split("\t");
		if (!manifest.limits().adaptive() || manifest.limits().workers() > 8 || first >= manifest.limits().episodes()
			|| slot >= manifest.limits().workers() || !owner[0].equals(epoch) || !AcademyCampaignWorker.alive(owner)
			|| ProcessHandle.current().parent().orElseThrow().pid() != Long.parseLong(owner[1]))
		{ throw new IOException("ACADEMY_071_LANE_AUTHORITY"); }
		try (var channel = slotLock(dir, slot); var lock = channel.tryLock();
			var session = new AcademyCampaignWorker.Session(true);
			var input = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)))
		{
			if (lock == null) { throw new IOException("ACADEMY_071_LANE_ALREADY_ACTIVE"); }
			final Path firstLane = AcademyCampaign.plain(AcademyCampaignWorker.jobDir(dir, first));
			final String reserved = AcademyCampaignWorker.reservedJob(firstLane, manifest, pin, first);
			if (!Files.notExists(firstLane.resolve("claim.tsv"), NOFOLLOW_LINKS) || !AcademyCampaignWorker.alive(owner))
			{ throw new IOException("ACADEMY_071_LANE_READY_REPLAY"); }
			session.bootstrap(manifest, first);
			session.requireRestored();
			session.admit(manifest, Job.decode(reserved));
			if (!lease.equals(read(leaseFile, READY_LIMIT)) || !AcademyCampaignWorker.alive(owner))
			{ throw new IOException("ACADEMY_071_LANE_NOT_READY"); }
			final var identity = ProcessHandle.current();
			atomicWrite(readiness(firstLane, epoch), readyRecord(pin, lease, slot, first,
				identity.pid(), identity.info().startInstant().orElseThrow().toEpochMilli()), READY_LIMIT, false);
			int last = -1;
			for (int count = 0; count < RECYCLE_AFTER && AcademyCampaignWorker.alive(owner); count++)
			{
				final String line = input.readLine();
				if (line == null) { break; }
				if (!line.matches("0|[1-9][0-9]{0,4}")) { throw new IOException("ACADEMY_071_LANE_REQUEST"); }
				final int index = Integer.parseInt(line);
				if (index <= last || count == 0 && index != first || index >= manifest.limits().episodes())
				{ throw new IOException("ACADEMY_071_LANE_REPLAY"); }
				last = index;
				System.out.printf("ACADEMY_071_LANE pid=%d slot=%d job=%d epoch=%s%n", ProcessHandle.current().pid(), slot, index, epoch);
				if (!AcademyCampaignWorker.episode(dir, manifest, pin, index, epoch, session)) { break; }
			}
		}
	}
}
