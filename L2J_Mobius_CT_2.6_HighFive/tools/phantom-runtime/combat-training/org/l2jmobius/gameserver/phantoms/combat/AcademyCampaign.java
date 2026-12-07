package org.l2jmobius.gameserver.phantoms.combat;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.atomicWrite;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Limits;

/** Standalone operator and single campaign writer. The game server never starts this class. */
public final class AcademyCampaign
{
	private static final String TASK = "PHANTOM-ACADEMY-OBJECTIVE-DRIVEN-LEARNING-064";
	public static final int MAX_EPISODE_ACTIONS = 16384;
	static final int RESULT_LIMIT = 6 * 1024 * 1024;

	public record Recipe(String arena, int[] leftClasses, int[] rightClasses, int level, int npcCount, long seed,
		String loadout, int durationSeconds, boolean holdout)
	{
		public Recipe
		{
			leftClasses = leftClasses.clone(); rightClasses = rightClasses.clone();
			if (leftClasses.length < 1 || leftClasses.length > 9 || rightClasses.length > 9 || npcCount < 0 || npcCount > 9
				|| (rightClasses.length == 0) != (npcCount > 0) || level < 1 || level > 85 || durationSeconds < 1 || durationSeconds > 600
				|| !arena.matches("[a-z0-9_-]{1,48}") || !loadout.matches("[a-z0-9_-]{1,48}"))
			{ throw new IllegalArgumentException("ACADEMY_RECIPE"); }
		}
		@Override public int[] leftClasses() { return leftClasses.clone(); }
		@Override public int[] rightClasses() { return rightClasses.clone(); }
	}

	public record Action(String mechanic, String context, double effective, double opportunity, int actorId, int targetId,
		int skillId, double mpSpent, long elapsedMillis, boolean academyApplied, String reason, boolean learningSide,
		int ownerId, long ownerEpoch, double hp, double cp, double submitted)
	{
		public Action(String mechanic, String context, double effective, double opportunity)
		{ this(mechanic, context, effective, opportunity, 0, 0, 0, 0, 0, false, "focused-check", true, 0, 0, 0, 0, 0); }

		public static Action from(org.l2jmobius.gameserver.phantoms.player.AcademyActions.Receipt receipt, long elapsedMillis)
		{ return from(receipt, elapsedMillis, true); }

		static Action from(org.l2jmobius.gameserver.phantoms.player.AcademyActions.Receipt receipt, long elapsedMillis, boolean learningSide)
		{
			if (!receipt.verified() || receipt.actorId() <= 0 || receipt.targetId() <= 0) { throw new IllegalArgumentException("ACADEMY_UNSETTLED_EVENT"); }
			return new Action(receipt.mechanic(), receipt.context(), receipt.amount(), receipt.opportunity(),
				receipt.actorId(), receipt.targetId(), receipt.skillId(), receipt.mpSpent(), elapsedMillis, receipt.academyApplied(),
				receipt.reason(), learningSide, receipt.ownerId(), receipt.ownerEpoch(), receipt.hp(), receipt.cp(), receipt.submitted());
		}
		public Action
		{
			if (!AcademyKnowledge.valid(mechanic, context) || !Double.isFinite(effective) || !Double.isFinite(opportunity)
				|| effective < 0 || opportunity < 0 || effective > 1e12 || opportunity > 1e12 || actorId < 0 || targetId < 0 || skillId < 0
				|| !Double.isFinite(mpSpent) || mpSpent < 0 || elapsedMillis < 0 || !reason.matches("[a-zA-Z0-9_-]{1,72}")
				|| ownerId < 0 || ownerEpoch < 0 || !Double.isFinite(hp) || !Double.isFinite(cp) || !Double.isFinite(submitted)
				|| hp < 0 || cp < 0 || submitted < 0
				|| (reason.equals("native-hit-pool-write") || reason.equals("native-cast-pool-write"))
					&& (ownerId <= 0 || ownerEpoch == 0 || effective <= 0 || effective != hp + cp))
			{ throw new IllegalArgumentException("ACADEMY_NATIVE_ACTION"); }
		}
	}

	/** Admitted native dispatch with matched initial conditions and optional exact settlement. */
	record Opening(String relation, String initial, int skillId, int receiptIndex, boolean compared, boolean effectConsulted)
	{
		Opening
		{
			if (!AcademyKnowledge.validRelation(relation) || !initial.matches("[a-f0-9]{64}") || skillId < 0 || receiptIndex < -1)
			{ throw new IllegalArgumentException("ACADEMY_OPENING"); }
		}
	}

	public record Result(String outcome, List<Action> actions, int leftSurvivors, int rightSurvivors, long elapsedMillis,
		Map<String, Double> metrics, Opening opening)
	{
		public Result(String outcome, List<Action> actions, int leftSurvivors, int rightSurvivors, long elapsedMillis)
		{ this(outcome, actions, leftSurvivors, rightSurvivors, elapsedMillis, Map.of()); }
		public Result(String outcome, List<Action> actions, int leftSurvivors, int rightSurvivors, long elapsedMillis, Map<String, Double> metrics)
		{ this(outcome, actions, leftSurvivors, rightSurvivors, elapsedMillis, metrics, null); }
		public Result
		{
			actions = List.copyOf(actions);
			metrics = Map.copyOf(metrics);
			if (!outcome.matches("WIN|LOSS|DRAW|TIMEOUT|NO_PROGRESS|EVENT_BUDGET|ABORTED_OWNER_LOST|ABORTED_WORKER_TIMEOUT|ABORTED_OPERATOR_STOP|UNSUPPORTED_[A-Z0-9_]{1,96}") || actions.size() > MAX_EPISODE_ACTIONS
				|| leftSurvivors < 0 || leftSurvivors > 9 || rightSurvivors < 0 || rightSurvivors > 9 || elapsedMillis < 0 || metrics.size() > 64
				|| opening != null && opening.receiptIndex() >= 0
					&& (opening.receiptIndex() >= actions.size() || !actions.get(opening.receiptIndex()).learningSide()
						|| actions.get(opening.receiptIndex()).ownerEpoch() <= 0
						|| opening.skillId() != actions.get(opening.receiptIndex()).skillId())
				|| metrics.entrySet().stream().anyMatch(e -> !e.getKey().matches("[A-Za-z][A-Za-z0-9_]{0,47}")
					|| !Double.isFinite(e.getValue()) || e.getValue() < 0))
			{ throw new IllegalArgumentException("ACADEMY_NATIVE_RESULT"); }
		}
	}

	record Manifest(Path stock, Path geo, Path generation, long start, String engine, String trainer, String stockPin, String arenaMap,
		String encounter, String servitors, int petControl, Limits limits)
	{
		Manifest
		{
			if (!encounter.matches("stock|ordinary|red|blue|raid:[a-zA-Z0-9_-]{1,50}") || !List.of("auto", "off", "required").contains(servitors)
				|| petControl < 0 || !limits.objectives().isEmpty() && (generation != null || !encounter.equals("stock")
					|| servitors.equals("required") || petControl != 0))
			{ throw new IllegalArgumentException("ACADEMY_ENCOUNTER_OPTIONS"); }
		}
		String encode()
		{
			return (limits.objectives().isEmpty() ? "ACADEMY_CAMPAIGN/063/1\n" : "ACADEMY_CAMPAIGN/064/1\n")
				+ stock + "\n" + geo + "\n" + (generation == null ? "-" : generation)
				+ "\n" + start + "\n" + engine + "\n" + trainer + "\n" + stockPin + "\n" + arenaMap + "\n" + encounter
				+ "\n" + servitors + "\n" + petControl + "\n" + limits.encode() + "\n";
		}
		static Manifest parse(String text) throws IOException
		{
			final List<String> f = text.lines().toList();
			if (f.size() != 13) { throw new IOException("ACADEMY_MANIFEST"); }
			final Manifest result = new Manifest(Path.of(f.get(1)), Path.of(f.get(2)), f.get(3).equals("-") ? null : Path.of(f.get(3)),
				Long.parseLong(f.get(4)), f.get(5), f.get(6), f.get(7), f.get(8), f.get(9), f.get(10), Integer.parseInt(f.get(11)),
				Limits.parse(f.get(12).split("\t", -1), 0));
			if (!text.equals(result.encode())) { throw new IOException("ACADEMY_MANIFEST_CANONICAL"); }
			return result;
		}
	}

	public static void main(String[] args) throws Exception
	{
		if (args.length < 2 || Runtime.version().feature() != 25 || !Boolean.getBoolean("phantom.academy.standalone"))
		{ throw new IllegalArgumentException("ACADEMY_STANDALONE_JDK25_REQUIRED"); }
		final Path root = owned(Path.of(args[1]));
		final String explicit = System.getProperty("phantom.academy.root");
		if (explicit == null || !root.equals(plain(Path.of(explicit)))) { throw new IOException("ACADEMY_ROOT_BINDING"); }
		final Path dir = root.resolve("academy-campaign");
		final String op = args[0].toLowerCase(java.util.Locale.ROOT);
		if (op.equals("start") && Files.notExists(dir, NOFOLLOW_LINKS)) { Files.createDirectory(dir); }
		plain(dir);
		if (op.equals("worker"))
		{
			try { AcademyCampaignWorker.run(root, dir, args); }
			catch (Throwable error) { error.printStackTrace(); System.exit(1); }
			System.exit(0);
		}
		if (!List.of("start", "resume", "stop", "status", "verify", "verify-applied").contains(op) || (!op.equals("start") && args.length != 2))
		{ throw new IllegalArgumentException("ACADEMY_OPERATION"); }
		if (op.equals("status"))
		{
			System.out.print(read(dir.resolve("status.tsv"), 65536));
			if (Files.isRegularFile(dir.resolve("lease.tsv"), NOFOLLOW_LINKS))
			{
				final String[] lease = read(dir.resolve("lease.tsv"), 256).strip().split("\t");
				System.out.println("coordinatorAlive\t" + AcademyCampaignWorker.alive(lease));
			}
			return;
		}
		if (op.equals("stop"))
		{
			final String lease = read(dir.resolve("lease.tsv"), 256);
			final Path stop = dir.resolve("stop-" + lease.split("\t")[0]);
			if (AcademyCampaignWorker.alive(lease.strip().split("\t")) && Files.notExists(stop, NOFOLLOW_LINKS)) { atomicWrite(stop, lease, 256, false); }
			final long until = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(60);
			while (AcademyCampaignWorker.alive(lease.strip().split("\t")) && System.nanoTime() < until) { Thread.sleep(250); }
			if (AcademyCampaignWorker.alive(lease.strip().split("\t"))) { throw new IOException("ACADEMY_STOP_PENDING"); }
			final String status = read(dir.resolve("status.tsv"), 65536);
			if (status.startsWith("state\tRUNNING\n")) { throw new IOException("ACADEMY_COORDINATOR_EXIT_WITHOUT_STOP_CHECKPOINT"); }
			System.out.print(status);
			return;
		}
		try (var channel = FileChannel.open(dir.resolve("writer.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE, NOFOLLOW_LINKS);
			var lock = channel.tryLock())
		{
			if (lock == null) { throw new IOException("ACADEMY_WRITER_ACTIVE"); }
			if (op.equals("start"))
			{
				if (args.length < 3 || Files.exists(dir.resolve("manifest.tsv"), NOFOLLOW_LINKS)) { throw new IOException("ACADEMY_USE_RESUME"); }
				final String selected = System.getProperty("phantom.academy.generation", "");
				final String geo = System.getProperty("phantom.academy.geo");
				if (geo == null) { throw new IOException("ACADEMY_STAGED_GEO_REQUIRED"); }
				final Path stock = plain(Path.of(args[2]));
				if (!stock.startsWith(root) || stock.equals(root) || stock.startsWith(dir) || dir.startsWith(stock)) { throw new IOException("ACADEMY_STAGED_STOCK_REQUIRED"); }
				final String arenaMap = System.getProperty("phantom.academy.arenas", "");
				if (!arenaMap.matches("[a-zA-Z0-9_=,-]{0,1024}")) { throw new IOException("ACADEMY_ARENA_MAP"); }
				final Manifest manifest = new Manifest(stock, plain(Path.of(geo)), selected.isEmpty() ? null : plain(Path.of(selected)),
					Instant.now().getEpochSecond(), AcademyKnowledge.enginePin(), trainerPin(), AcademyKnowledge.stockPin(stock), arenaMap,
					System.getProperty("phantom.academy.encounter", "stock"), System.getProperty("phantom.academy.servitors", "auto"),
					Integer.parseInt(System.getProperty("phantom.academy.petControl", "0")), Limits.parse(args, 3));
				paths(root, dir, manifest);
				atomicWrite(dir.resolve("manifest.tsv"), manifest.encode(), 8192, false);
			}
			final String text = read(dir.resolve("manifest.tsv"), 8192);
			final Manifest manifest = Manifest.parse(text);
			paths(root, dir, manifest);
			if (!op.equals("start") && !manifest.stockPin().equals(AcademyKnowledge.stockPin(manifest.stock()))) { throw new IOException("ACADEMY_STOCK_CHANGED"); }
			final boolean verify = op.equals("verify") || op.equals("verify-applied");
			for (String child : List.of("jobs", "generations"))
			{
				final Path path = dir.resolve(child);
				if (!verify && Files.notExists(path, NOFOLLOW_LINKS)) { Files.createDirectory(path); }
				plain(path);
			}
			final var campaign = new AcademyCampaign(dir, manifest, digest(text), !verify);
			campaign.execute(verify);
			if (op.equals("verify-applied"))
			{
				if (manifest.generation() == null || campaign.totals.getOrDefault("appliedSettlements", 0d) < 1)
				{ throw new IOException("ACADEMY_NO_VERIFIED_APPLIED_SETTLEMENT"); }
				System.out.printf("ACADEMY_NATIVE_TRANSFER generation=%s appliedSettlements=%.0f%n", manifest.generation(), campaign.totals.get("appliedSettlements"));
			}
		}
	}

	public static Path plain(Path path) throws IOException
	{
		final Path absolute = path.toAbsolutePath().normalize();
		for (Path p = absolute; p != null; p = p.getParent())
		{
			final var a = Files.readAttributes(p, java.nio.file.attribute.BasicFileAttributes.class, NOFOLLOW_LINKS);
			if (a.isSymbolicLink() || a.isOther() || !p.equals(p.toRealPath())) { throw new IOException("ACADEMY_PATH_ALIAS"); }
		}
		return absolute;
	}

	public static Path owned(Path value) throws IOException
	{
		final Path root = plain(value);
		final Path parent = root.getParent();
		if (parent == null || parent.getParent() == null || !parent.endsWith(Path.of("PhantomWorld", TASK))
			|| !parent.getParent().getParent().endsWith("Codex")) { throw new IOException("ACADEMY_OWNER_PATH"); }
		for (Path p = root; p != null; p = p.getParent())
		{
			if (Files.exists(p.resolve(".git"), NOFOLLOW_LINKS) || p.endsWith(".phantom-local")) { throw new IOException("ACADEMY_PROTECTED_ROOT"); }
		}
		final String marker = read(root.resolve(".codex-owned.json"), 4096);
		final String[] keys = { "project", "task", "run", "absolute_root" };
		final String[] values = { "PhantomWorld", TASK, root.getFileName().toString(), root.toString().replace("\\", "\\\\") };
		for (int i = 0; i < keys.length; i++)
		{
			if (!Pattern.compile("\"" + keys[i] + "\"\\s*:\\s*\"" + Pattern.quote(values[i]) + "\"").matcher(marker).find())
			{ throw new IOException("ACADEMY_OWNER_" + keys[i]); }
		}
		return root;
	}

	static String trainerPin() throws IOException
	{
		return PhantomSimCompatibility052.fileFingerprint(PhantomSimCompatibility052.strictLoadedJar(AcademyCampaign.class));
	}

	static void paths(Path root, Path dir, Manifest m) throws IOException
	{
		if (!plain(m.stock()).startsWith(root) || m.stock().equals(root) || dir.startsWith(m.stock()) || m.stock().startsWith(dir)
			|| !Files.isDirectory(plain(m.stock().resolve("config")), NOFOLLOW_LINKS) || !Files.isDirectory(plain(m.stock().resolve("data")), NOFOLLOW_LINKS)
			|| dir.startsWith(plain(m.geo())) || m.geo().startsWith(dir) || !m.engine().equals(AcademyKnowledge.enginePin()) || !m.trainer().equals(trainerPin()))
		{ throw new IOException("ACADEMY_ISOLATION_OR_ENGINE_BINDING"); }
		if (m.generation() != null)
		{
			if (!plain(m.generation()).startsWith(root) || m.generation().startsWith(dir)) { throw new IOException("ACADEMY_STAGED_GENERATION"); }
			AcademyKnowledge.load(m.generation(), m.stockPin());
		}
	}

	private final Path dir;
	private final Manifest manifest;
	private final String pin;
	private final CombatTrainingCourseLedger ledger;
	private final AcademyCampaignPlan plan;
	private final AcademyCampaignLearning learner = new AcademyCampaignLearning();
	private final Map<String, Integer> coverage = new TreeMap<>();
	private final Map<String, Integer> capabilities = new TreeMap<>();
	private final Map<String, Double> totals = new TreeMap<>();
	private int battles, receipts, processed;
	private long evidenceBytes, measuredStorage, measuredEvidence, nextStorageScan;

	private AcademyCampaign(Path dir, Manifest manifest, String pin, boolean create) throws IOException
	{
		this.dir = dir; this.manifest = manifest; this.pin = pin;
		ledger = new CombatTrainingCourseLedger(dir, pin, manifest.limits().episodes(), create);
		plan = new AcademyCampaignPlan(manifest.limits());
		for (String entry : ledger.closed()) { apply(entry); }
	}

	private void apply(String entry) throws IOException
	{
		final String[] f = entry.stripTrailing().split("\n", -1);
		if (f.length != 2) { throw new IOException("ACADEMY_FRAME"); }
		final Job job = Job.decode(f[0]);
		if (job.index() != processed) { throw new IOException("ACADEMY_CHECKPOINT_INDEX"); }
		final Path path = AcademyCampaignWorker.jobDir(dir, job.index());
		AcademyCampaignWorker.verifyReservation(path, pin, job);
		final String content = read(path.resolve("result.tsv"), RESULT_LIMIT);
		if (!digest(content).equals(f[1])) { throw new IOException("ACADEMY_RESULT_CHANGED"); }
		final Result result = AcademyCampaignWorker.decode(content, pin, job);
		if (job.phase() != null && job.phase().blind())
		{
			final String expected = blindContent(job);
			final String name = digest(expected) + ".academy";
			if (!read(path.resolve("blind.tsv"), 128).equals(name + "\n")
				|| !read(dir.resolve("generations").resolve(name), AcademyKnowledge.MAX_BYTES).equals(expected))
			{ throw new IOException("ACADEMY_BLIND_GENERATION_DRIFT"); }
		}
		plan.accept(job, result);
		if (job.phase() == null) { learner.observe(job.index(), job.recipe().holdout(), job.baseline(), result); }
		final Recipe r = job.recipe();
		evidenceBytes += content.length() + entry.length();
		coverage.merge("arena/" + r.arena(), 1, Integer::sum);
		coverage.merge("loadout/" + r.loadout(), 1, Integer::sum);
		coverage.merge("level/" + r.level(), 1, Integer::sum);
		coverage.merge((r.npcCount() > 0 ? "pveTeam/" : "pvpTeam/") + r.leftClasses().length
			+ "x" + (r.npcCount() > 0 ? r.npcCount() : r.rightClasses().length), 1, Integer::sum);
		java.util.stream.IntStream.concat(java.util.Arrays.stream(r.leftClasses()), java.util.Arrays.stream(r.rightClasses())).distinct()
			.forEach(c -> coverage.merge("class/" + c, 1, Integer::sum));
		coverage.merge("outcome/" + result.outcome(), 1, Integer::sum);
		coverage.merge(job.phase() == null ? r.holdout() ? "partition/holdout" : "partition/train" : "partition/" + job.phase(),
			1, Integer::sum);
		coverage.merge(job.baseline() ? "policy/baseline" : "policy/candidate", 1, Integer::sum);
		if (!result.outcome().startsWith("UNSUPPORTED_") && !result.outcome().startsWith("ABORTED_")) { battles++; }
		receipts += result.actions().size();
		processed++;
		result.metrics().forEach((key, value) -> totals.merge(key, value, Double::sum));
		for (var action : result.actions())
		{
			coverage.merge("mechanic/" + action.mechanic(), 1, Integer::sum);
			final String feature = action.mechanic() + "/" + action.context();
			if (capabilities.size() < AcademyKnowledge.MAX_ROWS || capabilities.containsKey(feature)) { capabilities.merge(feature, 1, Integer::sum); }
			else { coverage.merge("capabilityOverflowEvents", 1, Integer::sum); }
		}
	}

	private void execute(boolean verify) throws Exception
	{
		final Limits limits = manifest.limits();
		final Path generations = dir.resolve("generations");
		if (verify)
		{
			if (ledger.active() != null) { AcademyCampaignWorker.verifyFrontier(dir, pin, ledger.active()); }
			if (ledger.terminal() != null)
			{
				final String name = read(dir.resolve("staged.tsv"), 128).strip();
				if (!name.matches("[0-9a-f]{64}\\.academy")) { throw new IOException("ACADEMY_STAGED_POINTER"); }
				final Path chosen = generations.resolve(name);
				AcademyKnowledge.load(chosen, manifest.stockPin());
				if (!read(chosen, AcademyKnowledge.MAX_BYTES).equals(publication(ledger.proof())))
				{ throw new IOException("ACADEMY_STAGED_EVIDENCE_BINDING"); }
			}
			System.out.printf("ACADEMY_VERIFIED completed=%d battles=%d receipts=%d qualified=%d terminal=%s%n",
				ledger.cursor(), battles, receipts, publicationRows().size(), ledger.terminal());
			return;
		}
		final String lease = UUID.randomUUID() + "\t" + ProcessHandle.current().pid() + "\t" + ProcessHandle.current().info().startInstant().orElseThrow().toEpochMilli() + "\n";
		atomicWrite(dir.resolve("lease.tsv"), lease, 256, true);
		final Path stop = dir.resolve("stop-" + lease.split("\t")[0]);
		if (ledger.active() != null) { apply(ledger.active()); ledger.commit(); }
		final long deadline = manifest.start() + limits.deadlineSeconds();
		final long disk = limits.storageMiB() * 1024L * 1024;
		try (var executor = Executors.newFixedThreadPool(limits.workers()))
		{
			while (ledger.terminal() == null)
			{
				if (Files.exists(stop, NOFOLLOW_LINKS)) { status("PAUSED_STOP", 0); return; }
				// A finished or claimed worker may outlive the previous coordinator's last recorded checkpoint.
				final Path pending = AcademyCampaignWorker.jobDir(dir, ledger.cursor()).resolve("request.tsv");
				if (Files.exists(pending, NOFOLLOW_LINKS))
				{
					final List<String> request = read(pending, 2048).lines().toList();
					if (request.size() != 2 || !request.getFirst().equals(pin)) { throw new IOException("ACADEMY_PENDING_BINDING"); }
					final Job job = Job.decode(request.get(1));
					if (job.index() != ledger.cursor()) { throw new IOException("ACADEMY_PENDING_INDEX"); }
					prepareBlind(job);
					commit(job, AcademyCampaignWorker.obtain(dir, manifest, pin, lease, job));
					continue;
				}
				if (Instant.now().getEpochSecond() >= deadline) { ledger.finish("COURSE_DEADLINE"); break; }
				if (ledger.cursor() >= limits.episodes()) { ledger.finish("COURSE_WORK_BUDGET"); break; }
				final long used = storage();
				final long perJob = RESULT_LIMIT + 16 * 1024L;
				final int slots = (int) Math.min(availableSlots(limits), (disk - used - 1024 * 1024) / perJob);
				if (slots < 1 || Files.getFileStore(dir).getUsableSpace() < (long) slots * RESULT_LIMIT * 2)
				{ ledger.finish("COURSE_STORAGE_BUDGET"); break; }
				final List<Job> jobs = plan.next(ledger.cursor(), slots);
				if (jobs.isEmpty()) { ledger.finish("COURSE_CONVERGED"); break; }
				status("RUNNING", jobs.size());
				final List<java.util.concurrent.Future<String>> results = new ArrayList<>();
				for (Job job : jobs) { AcademyCampaignWorker.reserve(dir, pin, job); prepareBlind(job); }
				for (Job job : jobs)
				{
					results.add(executor.submit(() -> AcademyCampaignWorker.obtain(dir, manifest, pin, lease, job)));
				}
				for (int i = 0; i < jobs.size(); i++)
				{
					commit(jobs.get(i), results.get(i).get());
				}
			}
		}
		if (!manifest.stockPin().equals(AcademyKnowledge.stockPin(manifest.stock()))) { throw new IOException("ACADEMY_STOCK_CHANGED"); }
		final Path generation = AcademyCampaignLearning.publish(generations, publication(ledger.proof()), manifest.stockPin());
		final String selected = generation.getFileName() + "\n";
		final Path pointer = dir.resolve("staged.tsv");
		if (Files.notExists(pointer, NOFOLLOW_LINKS)) { atomicWrite(pointer, selected, 128, false); }
		else if (!read(pointer, 128).equals(selected)) { throw new IOException("ACADEMY_STAGED_POINTER_CHANGED"); }
		status(ledger.terminal(), 0);
		final var observed = new StringBuilder("mechanic/context/capability\tnativeSettlements\n");
		capabilities.forEach((feature, n) -> observed.append(feature).append('\t').append(n).append('\n'));
		atomicWrite(dir.resolve("capabilities.tsv"), observed.toString(), AcademyKnowledge.MAX_BYTES, true);
		System.out.printf("ACADEMY_STAGED %s rows=%d%n", generation, publicationRows().size());
	}

	private List<String> publicationRows() { return plan.objectives() == null ? learner.rows() : plan.objectives().rows(); }

	private String publication(String proof) throws IOException
	{
		return AcademyCampaignLearning.render(pin, proof, manifest.stockPin(), publicationRows(), plan.objectives() != null);
	}

	private String blindContent(Job job) throws IOException
	{
		final List<String> frozen = plan.objectives().rows(job.stratum()).stream()
			.filter(row -> row.startsWith("CHOICE\t") == (job.phase() == AcademyObjectivePlan.Phase.BLIND_CHOICE)).toList();
		final String witness = digest("ACADEMY_BLIND/064/1\n" + job.encode() + "\n" + String.join("\n", frozen));
		return AcademyCampaignLearning.render(pin, witness, manifest.stockPin(), frozen, true);
	}

	private void prepareBlind(Job job) throws IOException
	{
		if (job.phase() == null || !job.phase().blind()) { return; }
		final Path model = AcademyCampaignLearning.publish(dir.resolve("generations"), blindContent(job), manifest.stockPin());
		final Path pointer = AcademyCampaignWorker.jobDir(dir, job.index()).resolve("blind.tsv");
		final String body = model.getFileName() + "\n";
		if (Files.notExists(pointer, NOFOLLOW_LINKS)) { atomicWrite(pointer, body, 128, false); }
		else if (!read(pointer, 128).equals(body)) { throw new IOException("ACADEMY_BLIND_GENERATION_DRIFT"); }
	}

	private void commit(Job job, String result) throws IOException
	{
		final String entry = job.encode() + "\n" + digest(result) + "\n";
		ledger.save(entry); apply(entry); ledger.commit();
	}

	private int availableSlots(Limits limits)
	{
		final int cpu = Math.max(1, Runtime.getRuntime().availableProcessors() / 2);
		if (java.lang.management.ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean os)
		{
			final int memory = (int) Math.max(1, (os.getFreeMemorySize() - 512L * 1024 * 1024) / ((limits.heapMiB() + 256L) * 1024 * 1024));
			if (os.getCpuLoad() > .85) { return 1; }
			return Math.min(limits.workers(), Math.min(memory, cpu));
		}
		return 1;
	}

	private long storage() throws IOException
	{
		final long now = System.nanoTime();
		if (nextStorageScan == 0 || now >= nextStorageScan)
		{
			long total = 0;
			try (var paths = Files.walk(dir, 8))
			{
				final var it = paths.iterator();
				int entries = 0;
				while (it.hasNext())
				{
					final Path path = it.next();
					if (++entries > manifest.limits().episodes() * 24L + 128 || Files.isSymbolicLink(path)) { throw new IOException("ACADEMY_STORAGE_LAYOUT"); }
					if (Files.isRegularFile(path, NOFOLLOW_LINKS)) { total += Files.size(path); }
				}
			}
			measuredStorage = total; measuredEvidence = evidenceBytes;
			nextStorageScan = now + java.util.concurrent.TimeUnit.SECONDS.toNanos(30);
		}
		return measuredStorage + evidenceBytes - measuredEvidence;
	}

	private void status(String state, int inFlight) throws IOException
	{
		final StringBuilder t = new StringBuilder("state\t").append(state).append("\nworkBudget\t").append(manifest.limits().episodes())
			.append("\ncompleted\t").append(ledger.cursor()).append("\npendingBudget\t").append(manifest.limits().episodes() - ledger.cursor())
			.append("\ninFlight\t").append(inFlight).append("\nactualBattles\t").append(battles).append("\nnativeActions\t").append(receipts)
			.append("\nqualified\t").append(publicationRows().size()).append("\nevidenceBytes\t").append(evidenceBytes).append("\ndeadlineEpoch\t")
			.append(manifest.start() + manifest.limits().deadlineSeconds()).append("\ncheckpoint\t").append(ledger.proof()).append('\n');
		final Map<String, Integer> states = new TreeMap<>();
		final int count = plan.objectives() == null ? manifest.limits().strata() : manifest.limits().objectives().size();
		for (int i = 0; i < count; i++)
		{
			String outcome = plan.state(i);
			if (ledger.terminal() != null && outcome.equals("RUNNING")) { outcome = "INCONCLUSIVE_BUDGET"; }
			states.merge(outcome, 1, Integer::sum);
		}
		states.forEach((key, n) -> t.append("strata/").append(key).append('\t').append(n).append('\n'));
		if (plan.objectives() != null) { plan.objectives().status(t, ledger.terminal() != null); }
		coverage.forEach((key, n) -> t.append(key).append('\t').append(n).append('\n'));
		totals.forEach((key, n) -> t.append("native/").append(key).append('\t').append(n).append('\n'));
		if (java.lang.management.ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean os)
		{
			t.append("cpuLoad\t").append(os.getCpuLoad()).append("\nfreeMemoryBytes\t").append(os.getFreeMemorySize()).append('\n');
		}
		atomicWrite(dir.resolve("status.tsv"), t.toString(), 65536, true);
	}
}
