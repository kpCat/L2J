package org.l2jmobius.gameserver.phantoms.combat;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyCourseStorage.atomicWrite;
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

import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyProfile071.Stage;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Limits;

/** Standalone operator and single campaign writer. The game server never starts this class. */
public final class AcademyCampaign
{
	static final int MANIFEST_LIMIT = 32 * 1024;
	private static final String TASK = "PHANTOM-ACADEMY-OBJECTIVE-DRIVEN-LEARNING-064";
	static final int STATUS_LIMIT = 1024 * 1024;
	static final String CLEANUP_ABORT = "ABORTED_NATIVE_CLEANUP";
	private static final int MAX_CLEANUP_ABORTS = 2;
	public static final int MAX_EPISODE_ACTIONS = 16384;
	static final int RESULT_LIMIT = 6 * 1024 * 1024;

	public record Recipe(String arena, int[] leftClasses, int[] rightClasses, int level, int npcCount, long seed,
		String loadout, int durationSeconds, boolean holdout, long fixtureSeed, AcademyScenarioSpec setup)
	{
		public Recipe(String arena, int[] leftClasses, int[] rightClasses, int level, int npcCount, long seed,
			String loadout, int durationSeconds, boolean holdout)
		{ this(arena, leftClasses, rightClasses, level, npcCount, seed, loadout, durationSeconds, holdout, seed); }

		public Recipe(String arena, int[] leftClasses, int[] rightClasses, int level, int npcCount, long seed,
			String loadout, int durationSeconds, boolean holdout, long fixtureSeed)
		{ this(arena, leftClasses, rightClasses, level, npcCount, seed, loadout, durationSeconds, holdout, fixtureSeed, null); }

		public Recipe
		{
			leftClasses = leftClasses.clone(); rightClasses = rightClasses.clone();
			if (leftClasses.length < 1 || leftClasses.length > 9 || rightClasses.length > 9 || npcCount < 0 || npcCount > 9
				|| (rightClasses.length == 0) != (npcCount > 0) || level < 1 || level > 85 || durationSeconds < 1 || durationSeconds > 600
				|| !arena.matches("[a-z0-9_-]{1,48}") || !loadout.matches("[a-z0-9_-]{1,48}"))
			{ throw new IllegalArgumentException("ACADEMY_RECIPE"); }
			if (setup != null && (setup.left().size() != leftClasses.length || setup.right().size() != rightClasses.length
				|| setup.npcs().size() != npcCount || setup.left().getFirst().level() != level
				|| !setup.left().getFirst().loadout().equals(loadout)))
			{ throw new IllegalArgumentException("ACADEMY_EXACT_RECIPE_MISMATCH"); }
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
			if ((!relation.isEmpty() || compared) && !AcademyKnowledge.validRelation(relation)
				|| !initial.matches("[a-f0-9]{64}") || skillId < 0 || receiptIndex < -1)
			{ throw new IllegalArgumentException("ACADEMY_OPENING"); }
		}
	}

	public enum Recipient { SECONDARY_ALLY, SECONDARY_ENEMY, LINKED_NEW }

	public record Result(String outcome, List<Action> actions, int leftSurvivors, int rightSurvivors, long elapsedMillis,
		Map<String, Double> metrics, Opening opening, List<AcademyEffectTrace.Atom> atoms, Map<Integer, Recipient> recipients)
	{
		public Result(String outcome, List<Action> actions, int leftSurvivors, int rightSurvivors, long elapsedMillis,
			Map<String, Double> metrics, Opening opening, List<AcademyEffectTrace.Atom> atoms)
		{ this(outcome, actions, leftSurvivors, rightSurvivors, elapsedMillis, metrics, opening, atoms, Map.of()); }

		public Result(String outcome, List<Action> actions, int leftSurvivors, int rightSurvivors, long elapsedMillis,
			Map<String, Double> metrics, Opening opening)
		{ this(outcome, actions, leftSurvivors, rightSurvivors, elapsedMillis, metrics, opening, List.of()); }
		public Result(String outcome, List<Action> actions, int leftSurvivors, int rightSurvivors, long elapsedMillis)
		{ this(outcome, actions, leftSurvivors, rightSurvivors, elapsedMillis, Map.of()); }
		public Result(String outcome, List<Action> actions, int leftSurvivors, int rightSurvivors, long elapsedMillis, Map<String, Double> metrics)
		{ this(outcome, actions, leftSurvivors, rightSurvivors, elapsedMillis, metrics, null); }
		public Result
		{
			actions = List.copyOf(actions);
			metrics = Map.copyOf(metrics);
			atoms = List.copyOf(atoms);
			recipients = Map.copyOf(recipients);
			if (!recipients.isEmpty())
			{
				final var observed = new java.util.HashSet<Integer>();
				final var linked = new java.util.HashSet<Integer>();
				for (var atom : atoms)
				{
					observed.add(atom.targetId());
					if (atom.scope().equals("INTRINSIC") && atom.handler().equals("Summon") && atom.phase().equals("LINK")
						&& atom.operation().equals("SUMMON_CREATED") && atom.before() == 0 && atom.after() == 1)
					{ linked.add(atom.targetId()); }
				}
				if (recipients.size() > 40 || !observed.containsAll(recipients.keySet())
					|| recipients.entrySet().stream().anyMatch(e -> e.getValue() == Recipient.LINKED_NEW && !linked.contains(e.getKey())))
				{ throw new IllegalArgumentException("ACADEMY_NATIVE_RECIPIENT"); }
			}
			if ((!outcome.equals(CLEANUP_ABORT) && !outcome.matches("MEASURED|WIN|LOSS|DRAW|TIMEOUT|NO_PROGRESS|EVENT_BUDGET|ABORTED_OWNER_LOST|ABORTED_WORKER_TIMEOUT|ABORTED_OPERATOR_STOP|UNSUPPORTED_[A-Z0-9_]{1,96}"))
				|| outcome.equals(CLEANUP_ABORT) && (!actions.isEmpty() || !atoms.isEmpty() || !metrics.isEmpty() || opening != null || leftSurvivors != 0 || rightSurvivors != 0 || elapsedMillis != 0)
				|| atoms.size() > AcademyEffectTrace.LIMIT || outcome.equals("MEASURED") != !atoms.isEmpty()
				|| !atoms.isEmpty() && (opening == null || atoms.stream().anyMatch(a -> a.skillId() != opening.skillId()))
				|| actions.size() > MAX_EPISODE_ACTIONS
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
		String encounter, String servitors, int petControl, Limits limits, Path course, String catalogue, String prepared)
	{
		Manifest
		{
			if (!List.of("stock", "ordinary", "red", "blue", "raid:stock").contains(encounter) || !List.of("auto", "off", "required").contains(servitors)
				|| petControl < 0 || !limits.objectives().isEmpty() && (generation != null && !limits.adaptive() || !encounter.equals("stock")
					|| servitors.equals("required") || petControl != 0)
				|| limits.curriculum() != catalogue.matches("[a-f0-9]{64}") || limits.curriculum() && !limits.adaptive() && limits.objectives().isEmpty()
				|| limits.coverage() != prepared.matches("[a-f0-9]{64}") || limits.coverage() && course == null
				|| course != null && !limits.adaptive() && (!limits.curriculum() || limits.deadlineSeconds() != 86400 || limits.workers() > 4
					|| limits.episodes() > 2880 || limits.storageMiB() > 1024 || limits.heapMiB() > 1024))
			{ throw new IllegalArgumentException("ACADEMY_ENCOUNTER_OPTIONS"); }
		}
		String encode()
		{
			return (limits.coverage() ? "ACADEMY_CAMPAIGN/069/1\n" : limits.adaptive() ? "ACADEMY_CAMPAIGN/066/1\n" : limits.curriculum() ? "ACADEMY_CAMPAIGN/065/1\n" : limits.objectives().isEmpty() ? "ACADEMY_CAMPAIGN/063/1\n" : "ACADEMY_CAMPAIGN/064/1\n")
				+ stock + "\n" + geo + "\n" + (generation == null ? "-" : generation)
				+ "\n" + start + "\n" + engine + "\n" + trainer + "\n" + stockPin + "\n" + arenaMap + "\n" + encounter
				+ "\n" + servitors + "\n" + petControl + "\n" + limits.encode() + "\n"
				+ (limits.curriculum() ? (course == null ? "-" : course) + "\n" + catalogue + "\n" : "")
				+ (limits.coverage() ? prepared + "\n" : "");
		}
		static Manifest parse(String text) throws IOException
		{
			final List<String> f = text.lines().toList();
			if (f.size() != 13 && f.size() != 15 && f.size() != 16) { throw new IOException("ACADEMY_MANIFEST"); }
			final Manifest result = new Manifest(Path.of(f.get(1)), Path.of(f.get(2)), f.get(3).equals("-") ? null : Path.of(f.get(3)),
				Long.parseLong(f.get(4)), f.get(5), f.get(6), f.get(7), f.get(8), f.get(9), f.get(10), Integer.parseInt(f.get(11)),
				Limits.parse(f.get(12).split("\t", -1), 0), f.size() >= 15 && !f.get(13).equals("-") ? Path.of(f.get(13)) : null,
				f.size() >= 15 ? f.get(14) : "", f.size() == 16 ? f.get(15) : "");
			if (!text.equals(result.encode())) { throw new IOException("ACADEMY_MANIFEST_CANONICAL"); }
			return result;
		}
	}

	public static void main(String[] args) throws Exception
	{
		if (args.length < 2 || Runtime.version().feature() != 25 || !Boolean.getBoolean("phantom.academy.standalone"))
		{ throw new IllegalArgumentException("ACADEMY_STANDALONE_JDK25_REQUIRED"); }
		final Path root = owned(Path.of(args[1]));
		final String op = args[0].toLowerCase(java.util.Locale.ROOT);
		final boolean worker = op.equals("worker") || op.equals("worker-warm");
		final boolean privateBenchmark = AcademyBenchmark071.privateRun(root);
		final boolean privateCoverage = root.getParent().endsWith(AcademyCourseStorage.COVERAGE);
		final boolean rolling = AcademyProgram070.authorizedRoot(root);
		final boolean fullCourse = rolling || root.getParent().endsWith(AcademyCourseStorage.FULL_COURSE);
		final boolean coverage = privateCoverage || fullCourse;
		if (privateCoverage && !op.equals("plan"))
		{ throw new IOException("ACADEMY_068_COURSE_NOT_AUTHORIZED"); }
		final String explicit = System.getProperty("phantom.academy.root");
		if (explicit == null || !root.equals(plain(Path.of(explicit)))) { throw new IOException("ACADEMY_ROOT_BINDING"); }
		final String campaignName = System.getProperty("phantom.academy.campaign", "");
		if (privateBenchmark && (!worker || !AcademyBenchmark071.workerCampaign(campaignName)))
		{ throw new IOException("ACADEMY_071_BENCHMARK_WORKER_ONLY"); }
		final boolean productive = root.getParent().endsWith(AcademyCourseStorage.PRODUCTIVE);
		final boolean architecture = fullCourse || productive || root.getParent().endsWith(AcademyCourseStorage.ARCHITECTURE);
		final String coursePrefix = fullCourse ? "069-" : privateCoverage ? "068-" : productive ? "067-" : "066-";
		final Path fullRepository = fullCourse && !rolling ? AcademyCourseStorage.fullRepository(root) : null;
		if (rolling && (!AcademyProgram070.segmentName(campaignName) || op.equals("plan") || op.equals("publish")))
		{ throw new IOException("ACADEMY_070_OPERATION"); }
		if (!rolling && !privateBenchmark && !campaignName.isEmpty() && (fullCourse || !architecture && !root.getParent().endsWith(AcademyCourseStorage.TASK)
			|| !campaignName.matches("[a-z0-9][a-z0-9-]{0,23}")))
		{ throw new IOException("ACADEMY_CAMPAIGN_NAME"); }
		final Path dir = root.resolve(campaignName.isEmpty() ? "academy-campaign" : "academy-campaign-" + campaignName);
		if ((architecture || coverage) && op.equals("plan"))
		{
			if (args.length < 3) { throw new IOException("ACADEMY_PLAN_STOCK_REQUIRED"); }
			final Path stock = plain(Path.of(args[2]));
			if (!stock.startsWith(root) || stock.equals(root)) { throw new IOException("ACADEMY_PRIVATE_STOCK"); }
			final Limits limits = Limits.parse(args, 3).forCourse(coursePrefix + root.getFileName());
			if (!limits.adaptive() || limits.coverage() != coverage) { throw new IOException("ACADEMY_PLAN_MODE"); }
			final String source = System.getProperty("phantom.academy.planRepository", "");
			if (privateCoverage && !source.isEmpty()) { throw new IOException("ACADEMY_068_PRIVATE_PLAN_ONLY"); }
			if (fullCourse && !source.isEmpty() && !plain(Path.of(source)).equals(fullRepository))
			{ throw new IOException("ACADEMY_069_PLAN_REPOSITORY"); }
			final Path preview = Files.createTempDirectory(root, "plan-");
			final var prior = source.isEmpty() || Files.notExists(Path.of(source).resolve("membership.tsv"), NOFOLLOW_LINKS) ? null : AcademyRepository.readSnapshot(Path.of(source),
				AcademyRepository.compatibility(AcademyKnowledge.enginePin(), AcademyKnowledge.stockPin(stock, true), trainerPin()));
			freeze(stock, preview, limits, prior == null ? java.util.Set.of() : prior.closed(),
				prior == null ? Map.of() : attempts(prior), prior == null ? Map.of() : prior.continuation(), source.isEmpty() ? null : Path.of(source));
			final String pin = coverage ? AcademyCourseStorage.coverageCataloguePin(preview) : AcademyCourseStorage.cataloguePin(preview, true);
			System.out.println("ACADEMY_PLAN " + preview + " pin=" + pin);
			return;
		}
		final Limits starting = op.equals("start") && args.length >= 3 ? Limits.parse(args, 3) : null;
		if (starting != null && starting.coverage() != fullCourse) { throw new IOException("ACADEMY_COVERAGE_COURSE_AUTHORITY"); }
		final String recovery = System.getProperty("phantom.academy.recovery", "");
		final Path mirror = recovery.isEmpty() || !rolling && !productive && !campaignName.isEmpty() ? null : AcademyCourseStorage.validate(root, Path.of(recovery));
		final Path fullTarget = fullCourse && op.equals("start")
			? AcademyCourseStorage.validate(root, Path.of(System.getProperty("phantom.academy.durable", ""))) : null;
		if (fullCourse && fullTarget == null && mirror == null && !worker)
		{ throw new IOException("ACADEMY_069_DURABLE_REQUIRED"); }
		if (rolling && op.equals("resume")) { AcademyProgram070.checkResume(root, mirror); }
		if (fullTarget != null && (starting == null || mirror != null || !starting.objectives().isEmpty()))
		{ throw new IOException("ACADEMY_069_START_ARGUMENTS"); }
		if ((op.equals("start") || mirror != null && List.of("resume", "verify", "evaluate", "publish").contains(op)) && Files.notExists(dir, NOFOLLOW_LINKS))
		{ Files.createDirectory(dir); }
		if (mirror == null || !op.equals("status") || Files.exists(dir, NOFOLLOW_LINKS)) { plain(dir); }
		if (worker)
		{
			try
			{
				if (op.equals("worker-warm")) { AcademyWarmWorker.run(root, dir, args); }
				else { AcademyCampaignWorker.run(root, dir, args); }
			}
			catch (Throwable error) { error.printStackTrace(); System.exit(1); }
			System.exit(0);
		}
		final boolean evaluate = architecture && (op.equals("evaluate") || op.equals("publish"));
		if (!evaluate && !List.of("start", "resume", "stop", "status", "verify", "verify-applied").contains(op) || (!op.equals("start") && args.length != 2))
		{ throw new IllegalArgumentException("ACADEMY_OPERATION"); }
		if (op.equals("status"))
		{
			final Path status = statusPath(root, dir, mirror);
			final String snapshot = read(status, STATUS_LIMIT);
			if (architecture || root.getParent().endsWith(AcademyCourseStorage.TASK)) { verifyPublishedCheckpoint(status.getParent(), snapshot); }
			System.out.print(snapshot);
			if (Files.isRegularFile(dir.resolve("lease.tsv"), NOFOLLOW_LINKS))
			{
				final String[] lease = lease(dir);
				System.out.println("coordinatorAlive\t" + AcademyCampaignWorker.alive(lease));
				System.out.println("coordinatorPid\t" + lease[1]);
			}
			return;
		}
		if (op.equals("stop"))
		{
			final String[] owner = lease(dir);
			final String lease = String.join("\t", owner) + "\n";
			final Path stop = dir.resolve("stop-" + owner[0]);
			if (AcademyCampaignWorker.alive(owner) && Files.notExists(stop, NOFOLLOW_LINKS)) { atomicWrite(stop, lease, 256, false); }
			final long until = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(60);
			while (AcademyCampaignWorker.alive(owner) && System.nanoTime() < until) { Thread.sleep(250); }
			if (AcademyCampaignWorker.alive(owner)) { throw new IOException("ACADEMY_STOP_PENDING"); }
			final String status = read(statusPath(root, dir, mirror), STATUS_LIMIT);
			if (status.startsWith("state\tRUNNING\n")) { throw new IOException("ACADEMY_COORDINATOR_EXIT_WITHOUT_STOP_CHECKPOINT"); }
			System.out.print(status);
			return;
		}
		try (var channel = FileChannel.open(dir.resolve("writer.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE, NOFOLLOW_LINKS);
			var lock = channel.tryLock())
		{
			if (lock == null) { throw new IOException("ACADEMY_WRITER_ACTIVE"); }
			final boolean verify = evaluate || op.equals("verify") || op.equals("verify-applied");
			final var release = rolling ? AcademyProgram070.releaseExecution(root, !verify) : null;
			if (op.equals("start"))
			{
				if (release != null) { release.requireSelectedTrainer(); }
				if (args.length < 3 || Files.exists(dir.resolve("manifest.tsv"), NOFOLLOW_LINKS)
					|| fullTarget != null && Files.exists(fullTarget.resolve("manifest.tsv"), NOFOLLOW_LINKS)) { throw new IOException("ACADEMY_USE_RESUME"); }
				final String selected = System.getProperty("phantom.academy.generation", "");
				Path generation = selected.isEmpty() ? null : plain(Path.of(selected));
				final String geo = System.getProperty("phantom.academy.geo");
				if (geo == null) { throw new IOException("ACADEMY_STAGED_GEO_REQUIRED"); }
				final Path stock = plain(Path.of(args[2]));
				if (!stock.startsWith(root) || stock.equals(root) || stock.startsWith(dir) || dir.startsWith(stock)) { throw new IOException("ACADEMY_STAGED_STOCK_REQUIRED"); }
				final String arenaMap = System.getProperty("phantom.academy.arenas", "");
				if (!arenaMap.matches("[a-zA-Z0-9_=,-]{0,1024}")) { throw new IOException("ACADEMY_ARENA_MAP"); }
				Limits limits = starting;
				if (fullCourse) { verifyFullLimits(root, limits); }
				if (limits.adaptive() && generation != null) { throw new IOException("ACADEMY_PREVIOUS_REQUIRES_VERIFIED_MEMBERSHIP"); }
				final String durable = System.getProperty("phantom.academy.durable", "");
				final Path course = durable.isEmpty() ? null : AcademyCourseStorage.validate(root, Path.of(durable));
				if (limits.adaptive()) { limits = limits.forCourse(rolling ? course.getFileName().toString()
					: coursePrefix + root.getFileName() + (campaignName.isEmpty() ? "" : "/" + campaignName)); }
				if (Boolean.getBoolean("phantom.academy.nativeAcceptance")
					&& (!productive || course == null || limits.episodes() > 16 || limits.deadlineSeconds() > 600))
				{ throw new IOException("ACADEMY_NATIVE_ACCEPTANCE_BUDGET"); }
				String catalogue = "";
				if (rolling)
				{
					final var prepared = AcademyProgram070.prepareSegment(root, course, limits, release);
					limits = prepared.limits();
					generation = prepared.baseline();
					catalogue = prepared.catalogue();
				}
				else if (limits.curriculum())
				{
					if (limits.adaptive() != architecture || !architecture && !root.getParent().endsWith(AcademyCourseStorage.TASK) || !limits.objectives().isEmpty()
						|| course != null && (!productive && !campaignName.isEmpty() || !architecture && limits.deadlineSeconds() != 86400))
					{ throw new IOException("ACADEMY_CURRICULUM_START"); }
					final Path destination = limits.adaptive() && course != null ? Files.createTempDirectory(root, "preparing-") : course == null ? dir : course;
					final var closed = new java.util.HashSet<String>();
					Map<String, AcademyContinuation.State> continuation = Map.of();
					final var attempts = new TreeMap<String, Long>();
					if (limits.adaptive() && course != null)
					{
						try (var repository = AcademyRepository.open(course.getParent().getParent()))
						{
							final String stockPin = AcademyKnowledge.stockPin(stock, true);
							final String scope = AcademyRepository.compatibility(AcademyKnowledge.enginePin(), stockPin, trainerPin());
							final var prior = repository.snapshot(scope);
							final String requestedBaseline = AcademyContinuation.baseline(prior.continuation(), limits);
							generation = requestedBaseline == null ? repository.freezePrevious(root, scope, stockPin)
								: requestedBaseline.equals(AcademyContinuation.EMPTY) ? null
									: repository.restorePrevious(root, root.resolve("accepted").resolve(requestedBaseline), scope, stockPin);
							closed.addAll(prior.closed());
							final String baseline = generation == null ? AcademyContinuation.EMPTY : generation.getFileName().toString();
							final String binding = AcademyContinuation.binding(limits, baseline);
							final var compatible = new TreeMap<String, AcademyContinuation.State>();
							prior.continuation().forEach((id, state) ->
							{
								if (state.terminal() || !state.binding().equals(binding)) { closed.add(id); }
								else { compatible.put(id, state); }
							});
							continuation = Map.copyOf(compatible);
							System.out.printf("ACADEMY_CONTINUATION_BASELINE baseline=%s resumed=%d deferred=%d%n", baseline, compatible.size(),
								prior.continuation().values().stream().filter(state -> !state.terminal() && !state.binding().equals(binding)).count());
							attempts.putAll(attempts(prior));
						}
					}
					limits = freeze(stock, destination, limits, closed, attempts, continuation, course == null ? null : course.getParent().getParent());
					catalogue = AcademyCourseStorage.cataloguePin(destination, limits.adaptive(), limits.coverage());
					if (limits.adaptive() && course != null) { AcademyCourseStorage.retainCatalogue(destination, course, catalogue, limits.coverage()); }
				}
				final Manifest manifest = new Manifest(stock, plain(Path.of(geo)), generation,
					Instant.now().getEpochSecond(), AcademyKnowledge.enginePin(), trainerPin(), AcademyKnowledge.stockPin(stock, limits.adaptive()), arenaMap,
					System.getProperty("phantom.academy.encounter", "stock"), System.getProperty("phantom.academy.servitors", "auto"),
					Integer.parseInt(System.getProperty("phantom.academy.petControl", "0")), limits, course, catalogue,
					fullCourse ? AcademyCourseStorage.preparedPin(root) : "");
				paths(root, dir, manifest);
				if (course != null) { AcademyCourseStorage.seal(course.resolve("manifest.tsv"), manifest.encode(), MANIFEST_LIMIT); }
				atomicWrite(dir.resolve("manifest.tsv"), manifest.encode(), MANIFEST_LIMIT, false);
			}
			final String text = manifestText(dir, mirror);
			final Manifest manifest = Manifest.parse(text);
			if (mirror != null && manifest.limits().adaptive() && manifest.generation() != null
				&& Files.notExists(manifest.generation(), NOFOLLOW_LINKS))
			{
				if (rolling) { AcademyProgram070.restoreFrozen(root, manifest.generation()); }
				else try (var repository = AcademyRepository.open(mirror.getParent().getParent()))
				{
					repository.restorePrevious(root, manifest.generation(), AcademyRepository.compatibility(manifest.engine(),
						manifest.stockPin(), manifest.trainer()), manifest.stockPin());
				}
			}
			if (release == null) { paths(root, dir, manifest); }
			else
			{
				// Native engine, stock, preparation and owner checks still use the original course manifest.
				paths(root, dir, manifest, manifest.trainer());
				release.authorize(manifest, text, verify);
			}
			if (!op.equals("start") && !manifest.stockPin().equals(AcademyKnowledge.stockPin(manifest.stock(), manifest.limits().adaptive()))) { throw new IOException("ACADEMY_STOCK_CHANGED"); }
			if (op.equals("resume") && Files.notExists(dir.resolve("manifest.tsv"), NOFOLLOW_LINKS))
			{ atomicWrite(dir.resolve("manifest.tsv"), text, MANIFEST_LIMIT, false); }
			final List<String> children = verify && manifest.course() != null ? List.of() : manifest.limits().curriculum()
				? List.of("jobs", "generations", "blind-generations") : List.of("jobs", "generations");
			for (String child : children)
			{
				final Path path = dir.resolve(child);
				if (!verify && Files.notExists(path, NOFOLLOW_LINKS)) { Files.createDirectory(path); }
				plain(path);
			}
			final boolean coldCoverage = fullCourse && !op.equals("start");
			try
			{
				final AcademyCampaign campaign;
				try (var profile = verify ? AcademyProfile071.span(Stage.VERIFY, -1) : null)
				{
					if (coldCoverage)
					{
						loadCatalogueStock(manifest.stock(), true);
						org.l2jmobius.gameserver.config.custom.ChampionMonstersConfig.load();
					}
					campaign = new AcademyCampaign(dir, manifest, digest(text), !verify);
					campaign.execute(verify);
				}
				if (evaluate)
				{
					try (var profile = AcademyProfile071.span(Stage.EVALUATE, -1)) { campaign.recordVerifiedCourse(op.equals("publish")); }
				}
				if (op.equals("verify-applied"))
				{
					if (manifest.generation() == null || campaign.totals.getOrDefault("appliedSettlements", 0d) < 1)
					{ throw new IOException("ACADEMY_NO_VERIFIED_APPLIED_SETTLEMENT"); }
					System.out.printf("ACADEMY_NATIVE_TRANSFER generation=%s appliedSettlements=%.0f%n", manifest.generation(), campaign.totals.get("appliedSettlements"));
				}
			}
			finally { if (coldCoverage) { org.l2jmobius.commons.threads.ThreadPool.shutdown(); } }
		}
	}

	private static void verifyFullLimits(Path root, Limits limits) throws IOException
	{
		if (AcademyProgram070.authorizedRoot(root))
		{
			if (limits.seconds() != 600 || limits.workers() > (limits.adaptive() && limits.coverage() ? 8 : 4) || limits.deadlineSeconds() > 86400
				|| limits.heapMiB() < 1536 || limits.heapMiB() > 2048 || limits.strata() > 64)
			{ throw new IOException("ACADEMY_070_SEGMENT_BUDGET"); }
			return;
		}
		final boolean qa = root.getFileName().toString().equals(AcademyCourseStorage.QA_RUN);
		if (limits.seconds() != 600 || limits.workers() > 4 || limits.deadlineSeconds() > (qa ? 600 : 86400)
			|| limits.heapMiB() < 1536 || limits.heapMiB() > 2048
			|| qa && (limits.episodes() < 4 || limits.episodes() > 8))
		{ throw new IOException("ACADEMY_069_FINITE_BUDGET"); }
	}

	private static Map<String, Long> attempts(AcademyRepository.Snapshot prior)
	{
		final var attempts = new TreeMap<String, Long>();
		prior.coverage().forEach((key, value) ->
		{
			if (key.startsWith("hypothesis/")) { attempts.put(key.substring(11), value); }
			else if (key.startsWith("discovered/")) { attempts.putIfAbsent(key.substring(11), 0L); }
		});
		return attempts;
	}

	static void loadCatalogueStock(Path stock, boolean coverage) throws Exception
	{
		if (!Path.of(".").toRealPath().equals(stock)) { throw new IOException("ACADEMY_STAGED_CATALOGUE_WORKDIR"); }
		org.l2jmobius.commons.database.DatabaseFactory.disableForProcess();
		if (coverage)
		{
			org.l2jmobius.gameserver.config.ServerConfig.DATAPACK_ROOT = stock.toFile();
			org.l2jmobius.gameserver.config.GeneralConfig.load();
		}
		org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture.start(stock);
	}

	private static Limits freeze(Path stock, Path destination, Limits limits, java.util.Set<String> closed, Map<String, Long> attempts,
		Map<String, AcademyContinuation.State> continuation, Path repository) throws Exception
	{
		try
		{
			loadCatalogueStock(stock, limits.coverage());
			final var catalog = AcademySkillCurriculum.load();
			final var live = limits.adaptive() && repository != null
				? AcademyLivePrior.load(repository, AcademyKnowledge.stockPin(stock, true), AcademyKnowledge.enginePin()) : new AcademyLivePrior();
			final AcademyCurriculumObjectives.Plan plan;
			if (limits.coverage())
			{
				org.l2jmobius.gameserver.config.custom.ChampionMonstersConfig.load();
				final String cover = new AcademyCoverage068(limits.arenas().getFirst()).export(catalog, AcademyKnowledge.stockPin(stock, true));
				AcademyCourseStorage.seal(destination.resolve(AcademyCourseStorage.COVERAGE_EXPORT), cover, AcademyCoverage068.EXPORT_LIMIT);
				plan = AcademyCoverage068.adaptivePlan(cover, limits, closed, attempts, continuation);
			}
			else { plan = Boolean.getBoolean("phantom.academy.nativeAcceptance") ? AcademyFunctionalReplay.focus(catalog, limits, closed, continuation)
				: limits.adaptive() ? AcademyCurriculumObjectives.select(catalog, limits, closed, attempts, live, continuation)
				: AcademyCurriculumObjectives.select(catalog, limits); }
			final Limits frozen = limits.freeze(plan.selected());
			catalog.write(destination.resolve(AcademyCourseStorage.CATALOG), destination.resolve(AcademyCourseStorage.SUMMARY));
			if (limits.adaptive())
			{
				catalog.writeCapabilities(destination.resolve(AcademyCourseStorage.CAPABILITIES));
				final var unfinished = new TreeMap<>(continuation);
				unfinished.values().removeIf(AcademyContinuation.State::terminal);
				final var archive = new AcademyContinuation.Archive(new AcademyFitHistory(), unfinished);
				AcademyCourseStorage.seal(destination.resolve(AcademyFitHistory.FILE), archive.encode(), AcademyFitHistory.LIMIT);
				AcademyCourseStorage.seal(destination.resolve(AcademyLivePrior.FILE), live.encode(), AcademyLivePrior.LIMIT);
			}
			plan.write(destination.resolve(AcademyCourseStorage.PLAN));
			return frozen;
		}
		finally { org.l2jmobius.commons.threads.ThreadPool.shutdown(); }
	}

	private static String[] lease(Path dir) throws IOException
	{
		final String text = read(dir.resolve("lease.tsv"), 256);
		if (!text.matches("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}\t[1-9][0-9]{0,17}\t[1-9][0-9]{0,17}\n"))
		{ throw new IOException("ACADEMY_LEASE_FORMAT"); }
		return text.stripTrailing().split("\t");
	}

	private static String manifestText(Path dir, Path mirror) throws IOException
	{
		final Path local = dir.resolve("manifest.tsv");
		if (mirror == null) { return read(local, MANIFEST_LIMIT); }
		final String durable = read(mirror.resolve("manifest.tsv"), MANIFEST_LIMIT);
		if (!mirror.equals(Manifest.parse(durable).course()) || Files.exists(local, NOFOLLOW_LINKS) && !read(local, MANIFEST_LIMIT).equals(durable))
		{ throw new IOException("ACADEMY_DURABLE_MANIFEST_BINDING"); }
		return durable;
	}

	private static Path statusPath(Path root, Path dir, Path mirror) throws IOException
	{
		final Manifest manifest = Manifest.parse(manifestText(dir, mirror));
		if (root.getParent().endsWith(AcademyCourseStorage.FULL_COURSE)) { paths(root, dir, manifest); }
		final Path store = manifest.course() == null ? dir : AcademyCourseStorage.validate(root, manifest.course());
		return store.resolve("status.tsv");
	}

	private static void verifyPublishedCheckpoint(Path store, String snapshot) throws IOException
	{
		final List<String> fields = snapshot.lines().limit(10).toList();
		if (fields.size() < 10 || !fields.get(2).matches("completed\t[0-9]{1,5}") || !fields.get(0).startsWith("state\t"))
		{ throw new IOException("ACADEMY_STATUS_FRAME"); }
		final int completed = Integer.parseInt(fields.get(2).substring("completed\t".length()));
		final String expected = snapshot.lines().limit(16).filter(line -> line.startsWith("checkpoint\t")).findFirst().orElseThrow();
		final String actual;
		if (fields.getFirst().startsWith("state\tCOURSE_"))
		{
			final String terminal = read(store.resolve("terminal.tsv"), 1024);
			CombatTrainingCourseLedger.checked(terminal);
			actual = digest(terminal);
		}
		else if (completed > 0)
		{
			final Path segments = plain(store.resolve("segments"));
			final String frame = read(segments.resolve(String.format(java.util.Locale.ROOT, "%05d.tsv", completed - 1)), CombatTrainingCourseLedger.MAX_FRAME_BYTES);
			CombatTrainingCourseLedger.checked(frame);
			actual = digest(frame);
		}
		else { actual = digest(read(store.resolve("manifest.tsv"), MANIFEST_LIMIT)); }
		if (!expected.equals("checkpoint\t" + actual)) { throw new IOException("ACADEMY_STATUS_CHECKPOINT_PROOF"); }
		System.out.println("checkpointVerified\ttrue");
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
		if (parent == null || parent.getParent() == null || parent.getParent().getParent() == null
			|| !parent.endsWith(Path.of("PhantomWorld", TASK)) && !parent.endsWith(Path.of("PhantomWorld", AcademyCourseStorage.TASK))
				&& !parent.endsWith(Path.of("PhantomWorld", AcademyCourseStorage.ARCHITECTURE))
				&& !parent.endsWith(Path.of("PhantomWorld", AcademyCourseStorage.PRODUCTIVE))
				&& !parent.endsWith(Path.of("PhantomWorld", AcademyCourseStorage.COVERAGE))
				&& !parent.endsWith(Path.of("PhantomWorld", AcademyProgram070.TASK))
				&& !parent.endsWith(Path.of("PhantomWorld", AcademyWarmWorker.TASK))
			&& !parent.endsWith(Path.of("PhantomWorld", AcademyFactorizedPlan.TASK))
			&& !parent.endsWith(Path.of("PhantomWorld", AcademyCourseStorage.FULL_COURSE))
			|| !parent.getParent().getParent().endsWith("Codex")) { throw new IOException("ACADEMY_OWNER_PATH"); }
		for (Path p = root; p != null; p = p.getParent())
		{
			if (Files.exists(p.resolve(".git"), NOFOLLOW_LINKS) || p.endsWith(".phantom-local")) { throw new IOException("ACADEMY_PROTECTED_ROOT"); }
		}
		final String marker = read(root.resolve(".codex-owned.json"), 4096);
		final String[] keys = { "project", "task", "run", "absolute_root" };
		final String[] values = { "PhantomWorld", parent.getFileName().toString(), root.getFileName().toString(), root.toString().replace("\\", "\\\\") };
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
		paths(root, dir, m, trainerPin());
	}

	private static void paths(Path root, Path dir, Manifest m, String trainer) throws IOException
	{
		paths(root, dir, m, trainer, m.engine());
	}

	static void workerPaths(Path root, Path dir, Manifest m) throws IOException
	{
		if (!AcademyProgram070.authorizedRoot(root)) { paths(root, dir, m); return; }
		final Path engine = AcademyCampaignWorker.privateEngine(root, m.engine());
		if (!engine.equals(PhantomSimCompatibility052.strictLoadedJar(AcademyKnowledge.class))
			|| !engine.equals(PhantomSimCompatibility052.strictLoadedJar(org.l2jmobius.gameserver.model.actor.instance.Servitor.class)))
		{ throw new IOException("ACADEMY_WORKER_ENGINE_BINDING"); }
		paths(root, dir, m, trainerPin(), AcademyCampaignWorker.SERVITOR_ENGINE);
	}

	private static void paths(Path root, Path dir, Manifest m, String trainer, String expectedEngine) throws IOException
	{
		if (!plain(m.stock()).startsWith(root) || m.stock().equals(root) || dir.startsWith(m.stock()) || m.stock().startsWith(dir)
			|| !Files.isDirectory(plain(m.stock().resolve("config")), NOFOLLOW_LINKS) || !Files.isDirectory(plain(m.stock().resolve("data")), NOFOLLOW_LINKS)
			|| dir.startsWith(plain(m.geo())) || m.geo().startsWith(dir) || !expectedEngine.equals(AcademyKnowledge.enginePin()) || !m.trainer().equals(trainer))
		{ throw new IOException("ACADEMY_ISOLATION_OR_ENGINE_BINDING"); }
		if (AcademyBenchmark071.privateRun(root)) { AcademyBenchmark071.validateWorker(root, dir, m); return; }
		if ((root.getParent().endsWith(AcademyCourseStorage.FULL_COURSE) || AcademyProgram070.authorizedRoot(root)) != m.limits().coverage())
		{ throw new IOException("ACADEMY_COVERAGE_COURSE_AUTHORITY"); }
		if (m.limits().coverage())
		{
			verifyFullLimits(root, m.limits());
			AcademyCourseStorage.validate(root, m.course());
			if (!m.prepared().equals(AcademyCourseStorage.preparedPin(root)) || !plain(m.geo()).equals(root.resolve("geo"))
				|| !m.stock().equals(root.resolve(Path.of("L2J_Mobius_CT_2.6_HighFive", "dist", "game"))))
			{ throw new IOException("ACADEMY_069_PREPARED_BINDING"); }
		}
		if (m.generation() != null)
		{
			if (!plain(m.generation()).startsWith(root) || m.generation().startsWith(dir)) { throw new IOException("ACADEMY_STAGED_GENERATION"); }
			if (expectedEngine.equals(m.engine())) { AcademyKnowledge.load(m.generation(), m.stockPin()); }
			else { AcademyCampaignWorker.loadWorkerGeneration(m.generation(), m.stockPin(), false); }
		}
	}

	private final Path dir;
	private final Manifest manifest;
	private final String pin;
	private final CombatTrainingCourseLedger ledger;
	private final AcademyCourseStorage durable;
	private final Path store;
	private final AcademyCampaignPlan plan;
	private final AcademyCampaignLearning learner = new AcademyCampaignLearning();
	private final Map<String, Integer> coverage = new TreeMap<>();
	private final Map<String, Integer> capabilities = new TreeMap<>();
	private final Map<String, Double> totals = new TreeMap<>();
	private int battles, receipts, processed;
	private final boolean rolling;
	private final AcademyScoutBudget scoutBudget = new AcademyScoutBudget();
	private long evidenceBytes, measuredStorage, measuredEvidence, nextStorageScan;

	private AcademyCampaign(Path dir, Manifest manifest, String pin, boolean create) throws Exception
	{
		this(dir, manifest, pin, create, null);
	}

	private AcademyCampaign(Path dir, Manifest manifest, String pin, boolean create, Path legacyPrefix) throws Exception
	{
		this.dir = dir; this.manifest = manifest; this.pin = pin;
		rolling = AcademyProgram070.authorizedRoot(dir.getParent());
		store = manifest.course() == null ? dir : AcademyCourseStorage.validate(dir.getParent(), manifest.course());
		if (manifest.course() != null && !read(store.resolve("manifest.tsv"), MANIFEST_LIMIT).equals(manifest.encode()))
		{ throw new IOException("ACADEMY_DURABLE_MANIFEST_BINDING"); }
		final Path catalogue = manifest.limits().adaptive() && manifest.course() != null ? plain(store.resolve(manifest.catalogue())) : store;
		final var rollingInputs = rolling ? AcademyProgram070.catalogueInputs(catalogue) : null;
		if (manifest.limits().curriculum() && !(rolling ? rollingInputs.pin()
			: AcademyCourseStorage.cataloguePin(catalogue, manifest.limits().adaptive(), manifest.limits().coverage())).equals(manifest.catalogue()))
		{ throw new IOException("ACADEMY_CATALOGUE_CHANGED"); }
		durable = manifest.course() == null ? null : new AcademyCourseStorage(store, create);
		ledger = new CombatTrainingCourseLedger(legacyPrefix == null ? store : legacyPrefix, pin, manifest.limits().episodes(), create, durable != null);
		final var frontier = manifest.limits().adaptive() ? AcademyCurriculumObjectives.readFrontier(catalogue.resolve(AcademyCourseStorage.PLAN)) : null;
		plan = frontier != null
			? new AcademyCampaignPlan(manifest.limits(), frontier.open(),
				manifest.generation() == null ? null : AcademyKnowledge.load(manifest.generation(), manifest.stockPin()), frontier.closed(),
				rolling ? AcademyProgram070.fixtures(catalogue, frontier.fixtures())
					: manifest.limits().coverage() ? AcademyCourseStorage.timedFixtures(catalogue, frontier.fixtures(), manifest.limits().seconds()) : frontier.fixtures())
			: new AcademyCampaignPlan(manifest.limits());
		if (manifest.limits().adaptive())
		{
			final String rollFit = rolling ? rollingInputs.rollFit() : null;
			if (rolling && (legacyPrefix == null || rollFit != null))
			{
				plan.objectives().bindExactDebit(AcademyStockDebit071.auditedRules072(manifest.stock(), store.getParent().resolve("069-course069a")));
				plan.objectives().bindFamilyTransfer();
				plan.objectives().enableQualificationFutility();
				plan.objectives().enableStageBounds();
				plan.objectives().enableFitDiscovery();
				plan.objectives().enableQualifiedMpReuse();
				plan.objectives().enableFirstArmScreen();
				// Retain the original first-arm decisions when replaying historical group receipts.
				if (rollingInputs.groupPass() && !manifest.trainer().equals("b6ffe743892bb83fe728b517f00e6361089207889b72337b6b871be588477e16")
					&& !manifest.trainer().equals("b6d1ae5b350a8526edf815cc1fb43f92f44f0f090acbdb3f15efc13b27d5a47e"))
				{ plan.objectives().enableGroupPairs(); }
				if (rollFit != null)
				{
					plan.objectives().bindHitFamilies(AcademyRollFitBinding072.load(AcademyProgram070.rollFitAdmissions(dir.getParent()),
						rollFit, manifest.stock(), manifest.geo(), frontier.open()));
				}
			}
			final var archive = AcademyContinuation.Archive.parse(read(catalogue.resolve(AcademyFitHistory.FILE), AcademyFitHistory.LIMIT));
			plan.objectives().restoreContinuation(archive.states(), pin, manifest.generation() == null ? "-" : manifest.generation().getFileName().toString());
			if (rolling && rollingInputs.groupPass() && AcademyPreFit085.selected(AcademyInitialNativeLane072.snapshot(catalogue)))
			{
				plan.objectives().bindPreFit(AcademyProgram070.rollFitAdmissions(dir.getParent()));
				// Preserve the issue order of the original pre-FIT pass when replaying its receipts.
				if (!manifest.trainer().equals("b39253aea7f12558851618e7859a9529642f84da7604066b3ca18b843cff848f"))
				{ plan.objectives().enableJointPreFit(); }
			}
		}
		for (String entry : ledger.closed()) { apply(entry); }
	}

	static void inspectLegacyPrefix(Path root, Path course, Path stage, String segment, String oldTrainer, boolean paused) throws Exception
	{
		final Path dir = plain(root.resolve("academy-campaign-" + segment));
		final String text = read(course.resolve("manifest.tsv"), MANIFEST_LIMIT);
		final Manifest manifest = Manifest.parse(text);
		if (!course.equals(manifest.course()) || !text.equals(read(dir.resolve("manifest.tsv"), MANIFEST_LIMIT)))
		{ throw new IOException("ACADEMY_071_PARTIAL_MANIFEST"); }
		paths(root, dir, manifest, oldTrainer);
		final String status = read(course.resolve("status.tsv"), STATUS_LIMIT);
		if (!status.startsWith("state\tRUNNING\n") && !status.startsWith("state\tPAUSED_STOP\n") && !status.startsWith("state\tPAUSED_DRAIN\n")
			&& !status.startsWith("state\tPAUSED_RESOURCES\n") && !status.startsWith("state\tPAUSED_MEMORY\n"))
		{ throw new IOException("ACADEMY_071_PARTIAL_STATE"); }
		verifyPublishedCheckpoint(course, status);
		final int completed = Integer.parseInt(statusValue(status, "completed"));
		final String checkpoint = statusValue(status, "checkpoint");
		if (completed <= 0 || completed > manifest.limits().episodes() || !checkpoint.matches("[a-f0-9]{64}"))
		{ throw new IOException("ACADEMY_071_PARTIAL_RANGE"); }
		if (paused)
		{
			final String state = statusValue(status, "state");
			if (!List.of("PAUSED_STOP", "PAUSED_DRAIN").contains(state) || !statusValue(status, "inFlight").equals("0"))
			{ throw new IOException("ACADEMY_071_PARTIAL_PAUSE_REQUIRED"); }
			requireSettledPartial(course, dir, digest(text), completed, manifest.limits().episodes(), checkpoint, manifest.limits().workers());
		}
		final Path snapshot = Files.createDirectory(stage.resolve((paused ? "paused-prefix-" : "prefix-") + checkpoint));
		final Path frames = Files.createDirectory(snapshot.resolve("segments"));
		for (int i = 0; i < completed; i++)
		{
			final String name = String.format(java.util.Locale.ROOT, "%05d.tsv", i);
			final Path frame = plain(course.resolve("segments").resolve(name));
			AcademyCourseStorage.seal(frames.resolve(name), read(frame, CombatTrainingCourseLedger.MAX_FRAME_BYTES), CombatTrainingCourseLedger.MAX_FRAME_BYTES);
		}
		try
		{
			loadCatalogueStock(manifest.stock(), true);
			org.l2jmobius.gameserver.config.custom.ChampionMonstersConfig.load();
			final var campaign = new AcademyCampaign(dir, manifest, digest(text), false, snapshot);
			if (!checkpoint.equals(campaign.ledger.proof()) || completed != campaign.ledger.cursor() || campaign.ledger.active() != null
				|| campaign.battles != Integer.parseInt(statusValue(status, "actualBattles")) || campaign.receipts != Integer.parseInt(statusValue(status, "nativeActions"))
				|| campaign.publicationRows().size() != Integer.parseInt(statusValue(status, "qualified")))
			{ throw new IOException("ACADEMY_071_PARTIAL_REPLAY_DRIFT"); }
			final var objectives = campaign.plan.objectives();
			final var states = objectives.checkpoint();
			final var archive = new AcademyContinuation.Archive(objectives.currentFit(), states);
			campaign.includeRollingCoverage(false);
			AcademyProgram070.inspectPartialMerge(root, snapshot, segment, manifest, digest(text), checkpoint, archive,
				campaign.coverage, objectives.witnesses(), campaign.publicationRows(), completed, campaign.receipts);
			if (paused && !status.equals(read(course.resolve("status.tsv"), STATUS_LIMIT)))
			{ throw new IOException("ACADEMY_071_PARTIAL_PAUSE_CHANGED"); }
			final String fit = archive.encode();
			AcademyCourseStorage.seal(snapshot.resolve("partial071.fit"), fit, AcademyFitHistory.LIMIT);
			final String header = String.join("\t", "ACADEMY_071_COMMITTED_PREFIX/1", segment, digest(text), checkpoint, Integer.toString(completed),
				manifest.trainer(), manifest.engine(), manifest.stockPin(), manifest.catalogue(), manifest.generation() == null ? "-" : manifest.generation().getFileName().toString(), digest(fit));
			AcademyCourseStorage.seal(snapshot.resolve("partial071.tsv"), CombatTrainingCourseLedger.seal(header + "\n"), 4096);
			final long[] pending = new long[3];
			for (var state : states.values())
			{
				if (state.terminal()) { continue; }
				final var phase = state.phase();
				pending[phase.blind() ? 2 : phase == AcademyObjectivePlan.Phase.QUALIFICATION ? 1 : 0]++;
			}
			System.out.printf("ACADEMY_071_PARTIAL_REPLAY segment=%s jobs=%d checkpoint=%s rows=%d states=%d fit=%d qual=%d blind=%d snapshotOnly=true%n",
				segment, completed, checkpoint, campaign.publicationRows().size(), states.size(), pending[0], pending[1], pending[2]);
		}
		finally { org.l2jmobius.commons.threads.ThreadPool.shutdown(); }
	}

	static void requireSettledPartial(Path course, Path control, String manifest, int completed, int limit, String checkpoint,
		int slots) throws IOException
	{
		requireSettledPartial(course, control, manifest, completed, limit, checkpoint, slots, false);
	}

	static void requireSettledPartial(Path course, Path control, String manifest, int completed, int limit, String checkpoint,
		int slots, boolean retiredQuarantine) throws IOException
	{
		final var ledger = new CombatTrainingCourseLedger(course, manifest, limit, false, true);
		if (!java.util.Objects.equals(ledger.terminal(), retiredQuarantine ? AcademyHistoricalPartial.QUARANTINE : null)
			|| ledger.active() != null || ledger.cursor() != completed || !ledger.proof().equals(checkpoint))
		{ throw new IOException("ACADEMY_071_PARTIAL_UNCOMMITTED_FRONTIER"); }
		AcademyWarmWorker.requireRetired(control, slots);
		final var store = new AcademyCourseStorage(course, false);
		for (int i = completed; i < Math.min(limit, completed + slots); i++)
		{
			final Path lane = AcademyCampaignWorker.jobDir(control, i);
			if (Files.exists(store.result(i), NOFOLLOW_LINKS) || Files.exists(lane.resolve("result.tsv"), NOFOLLOW_LINKS)
				|| Files.exists(lane.resolve("claim.tsv"), NOFOLLOW_LINKS))
			{ throw new IOException("ACADEMY_071_PARTIAL_UNSETTLED_JOB " + i); }
		}
	}

	static void validateReplayContext(Path worker, Path control, Manifest manifest, String raw) throws IOException
	{
		final var release = AcademyProgram070.releaseExecution(worker, false);
		if (release == null) { paths(worker, control, manifest); }
		else
		{
			paths(worker, control, manifest, manifest.trainer());
			release.authorize(manifest, raw, true);
		}
	}

	static AcademyHistoricalPartial.Replay replayRetiredPrefix(Path dir, Manifest manifest, String manifestPin) throws Exception
	{
		final var campaign = new AcademyCampaign(dir, manifest, manifestPin, false);
		campaign.includeRollingCoverage(false);
		final var objectives = campaign.plan.objectives();
		return new AcademyHistoricalPartial.Replay(campaign.ledger, campaign.battles, campaign.receipts, campaign.publicationRows(),
			new AcademyContinuation.Archive(objectives.currentFit(), objectives.checkpoint()), campaign.coverage, objectives.witnesses());
	}

	private static String statusValue(String status, String field) throws IOException
	{
		return status.lines().filter(line -> line.startsWith(field + "\t")).findFirst()
			.orElseThrow(() -> new IOException("ACADEMY_071_PARTIAL_STATUS " + field)).substring(field.length() + 1);
	}

	private void apply(String entry) throws IOException
	{
		final String[] f = entry.stripTrailing().split("\n", -1);
		if (f.length != 2) { throw new IOException("ACADEMY_FRAME"); }
		final Job job = Job.decode(f[0]);
		if (job.index() != processed) { throw new IOException("ACADEMY_CHECKPOINT_INDEX"); }
		if (durable != null && manifest.limits().adaptive() && !read(durable.reservation(job.index()), Job.REQUEST_LIMIT).equals(pin + "\n" + job.encode() + "\n"))
		{ throw new IOException("ACADEMY_DURABLE_RESERVATION_DRIFT"); }
		final Path path = AcademyCampaignWorker.jobDir(dir, job.index());
		if (durable == null) { AcademyCampaignWorker.verifyReservation(path, pin, job); }
		final String content = read(durable == null ? path.resolve("result.tsv") : durable.result(job.index()), RESULT_LIMIT);
		if (!digest(content).equals(f[1])) { throw new IOException("ACADEMY_RESULT_CHANGED"); }
		final Result result = AcademyCampaignWorker.decode(content, pin, job);
		if (job.phase() != null && job.phase().blind())
		{
			final String expected = blindContent(job);
			final String name = digest(expected) + ".academy";
			if (durable == null && !read(path.resolve("blind.tsv"), 128).equals(name + "\n")
				|| !read(durable == null ? blindGenerations().resolve(name) : durable.blind(job.index()), AcademyKnowledge.MAX_BYTES).equals(expected))
			{ throw new IOException("ACADEMY_BLIND_GENERATION_DRIFT"); }
		}
		plan.accept(job, result, f[1]);
		if (job.phase() == null) { learner.observe(job.index(), job.recipe().holdout(), job.baseline(), result); }
		final Recipe r = job.recipe();
		if (manifest.limits().curriculum())
		{
			final var objective = AcademyObjectivePlan.objective(manifest.limits(), job);
			if (manifest.limits().adaptive())
			{
				coverage.merge("hypothesis/" + job.objectiveId(), 1, Integer::sum);
				if (rolling && (!result.atoms().isEmpty() || result.actions().stream().anyMatch(a -> a.ownerEpoch() != 0)))
				{ coverage.put("measured/" + job.objectiveId(), 1); }
				coverage.merge("product/" + objective.product() + "/" + job.phase() + "/attempted", 1, Integer::sum);
				if (result.opening() != null)
				{ coverage.merge("product/" + objective.product() + "/" + job.phase() + "/admitted", 1, Integer::sum); }
				if (!result.atoms().isEmpty() || result.opening() != null && result.opening().receiptIndex() >= 0)
				{ coverage.merge("product/" + objective.product() + "/" + job.phase() + "/settled", 1, Integer::sum); }
			}
			final boolean first = objective.firstArm(job.phase(), job.baseline());
			final var opening = result.opening();
			final int skill = opening == null ? objective.arm(first) : opening.skillId();
			final int rank = skill == objective.first() ? objective.firstRank() : objective.secondRank();
			final String key = r.leftClasses()[0] + "/" + r.level() + "/" + skill + ":" + rank;
			coverage.merge("rank/" + key + "/attempted", 1, Integer::sum);
			if (opening != null) { coverage.merge("rank/" + key + "/admitted", 1, Integer::sum); }
			if (opening != null && (opening.receiptIndex() >= 0 || result.atoms().stream().anyMatch(a -> a.skillId() == skill && a.rank() == rank)))
			{ coverage.merge("rank/" + key + "/settled", 1, Integer::sum); }
		}
		evidenceBytes += content.length() + entry.length();
		coverage.merge("arena/" + r.arena(), 1, Integer::sum);
		coverage.merge("loadout/" + r.loadout(), 1, Integer::sum);
		coverage.merge("level/" + r.level(), 1, Integer::sum);
		coverage.merge((r.npcCount() > 0 ? "pveTeam/" : "pvpTeam/") + r.leftClasses().length
			+ "x" + (r.npcCount() > 0 ? r.npcCount() : r.rightClasses().length), 1, Integer::sum);
		java.util.stream.IntStream.concat(java.util.Arrays.stream(r.leftClasses()), java.util.Arrays.stream(r.rightClasses())).distinct()
			.forEach(c -> coverage.merge("class/" + c, 1, Integer::sum));
		coverage.merge("outcome/" + result.outcome(), 1, Integer::sum);
		if (manifest.limits().coverage())
		{
			coverage.merge("recipeSeconds/" + r.durationSeconds(), 1, Integer::sum);
			coverage.merge("domain/" + (r.setup().right().isEmpty() ? r.setup().encounter() : "pvp"), 1, Integer::sum);
		}
		coverage.merge(job.phase() == null ? r.holdout() ? "partition/holdout" : "partition/train" : "partition/" + job.phase(),
			1, Integer::sum);
		coverage.merge(job.baseline() ? "policy/baseline" : "policy/candidate", 1, Integer::sum);
		if (!result.outcome().equals("MEASURED") && !result.outcome().startsWith("UNSUPPORTED_") && !result.outcome().startsWith("ABORTED_")) { battles++; }
		receipts += result.actions().size();
		if (!result.atoms().isEmpty())
		{
			coverage.merge("components/settled", result.atoms().size(), Integer::sum);
			for (var atom : result.atoms())
			{ coverage.merge("component/" + atom.skillId() + ":" + atom.rank() + "/" + atom.ordinal() + "/" + atom.operation(), 1, Integer::sum); }
		}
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
		final Path generations = store.resolve("generations");
		if (verify)
		{
			if (ledger.active() != null)
			{
				if (durable == null) { AcademyCampaignWorker.verifyFrontier(dir, pin, ledger.active()); }
				else { apply(ledger.active()); }
			}
			if (ledger.terminal() != null)
			{
				final String name = read(store.resolve("staged.tsv"), 128).strip();
				if (!name.matches("[0-9a-f]{64}\\.academy")) { throw new IOException("ACADEMY_STAGED_POINTER"); }
				final Path chosen = generations.resolve(name);
				AcademyKnowledge.load(chosen, manifest.stockPin());
				if (!read(chosen, manifest.limits().curriculum() ? AcademyKnowledge.CURRICULUM_MAX_BYTES : AcademyKnowledge.MAX_BYTES).equals(publication(ledger.proof())))
				{ throw new IOException("ACADEMY_STAGED_EVIDENCE_BINDING"); }
			}
			System.out.printf("ACADEMY_VERIFIED completed=%d battles=%d receipts=%d qualified=%d terminal=%s%n",
				ledger.cursor(), battles, receipts, publicationRows().size(), ledger.terminal());
			return;
		}
		AcademyWarmWorker.requireRetired(dir, limits.workers());
		if (rolling) { AcademyCampaignWorker.privateEngine(dir.getParent(), manifest.engine()); }
		final String lease = UUID.randomUUID() + "\t" + ProcessHandle.current().pid() + "\t" + ProcessHandle.current().info().startInstant().orElseThrow().toEpochMilli() + "\n";
		atomicWrite(dir.resolve("lease.tsv"), lease, 256, true);
		if (rolling)
		{
			final String capability = "ACADEMY_071_DRAIN/1\t" + manifest.trainer() + "\t" + pin + "\t" + lease;
			AcademyCourseStorage.seal(dir.resolve("drain-supported-" + lease.split("\t", 2)[0]), CombatTrainingCourseLedger.seal(capability), 512);
		}
		final Path stop = dir.resolve("stop-" + lease.split("\t")[0]);
		if (ledger.active() != null) { apply(ledger.active()); ledger.commit(); }
		final long deadline = manifest.start() + limits.deadlineSeconds();
		final long disk = limits.storageMiB() * 1024L * 1024;
		try (var workers = new AcademyWarmWorker.Group(dir, manifest); var executor = Executors.newFixedThreadPool(limits.workers()))
		{
			while (ledger.terminal() == null)
			{
				if (Files.exists(stop, NOFOLLOW_LINKS)) { status("PAUSED_STOP", 0); return; }
				if (coverage.getOrDefault("outcome/" + CLEANUP_ABORT, 0) >= MAX_CLEANUP_ABORTS)
				{ ledger.finish("COURSE_NATIVE_QUARANTINE_LIMIT"); break; }
				if (durable != null && recoverPublishedResult()) { continue; }
				// A finished or claimed worker may outlive the previous coordinator's last recorded checkpoint.
				final Path pending = AcademyCampaignWorker.jobDir(dir, ledger.cursor()).resolve("request.tsv");
				if (durable != null && limits.adaptive() && Files.exists(durable.reservation(ledger.cursor()), NOFOLLOW_LINKS))
				{
					final List<String> saved = read(durable.reservation(ledger.cursor()), Job.REQUEST_LIMIT).lines().toList();
					if (saved.size() != 2 || !saved.getFirst().equals(pin)) { throw new IOException("ACADEMY_DURABLE_RESERVATION_DRIFT"); }
					final Job job = Job.decode(saved.getLast());
					if (job.index() != ledger.cursor()) { throw new IOException("ACADEMY_DURABLE_RESERVATION_INDEX"); }
					AcademyCampaignWorker.reserve(dir, pin, job);
				}
				final boolean draining = rolling && drainRequested(dir, lease);
				if (Files.exists(pending, NOFOLLOW_LINKS) && (!draining || Files.exists(pending.resolveSibling("claim.tsv"), NOFOLLOW_LINKS)))
				{
					if (limits.adaptive() && Instant.now().getEpochSecond() >= deadline && Files.notExists(pending.resolveSibling("claim.tsv"), NOFOLLOW_LINKS))
					{ ledger.finish("COURSE_DEADLINE"); break; }
					final List<String> request = read(pending, Job.REQUEST_LIMIT).lines().toList();
					if (request.size() != 2 || !request.getFirst().equals(pin)) { throw new IOException("ACADEMY_PENDING_BINDING"); }
					final Job job = Job.decode(request.get(1));
					if (job.index() != ledger.cursor()) { throw new IOException("ACADEMY_PENDING_INDEX"); }
					prepareBlind(job);
					workers.close();
					commit(job, AcademyCampaignWorker.obtain(dir, manifest, pin, lease, job));
					continue;
				}
				if (draining)
				{
					workers.close();
					status(Files.exists(stop, NOFOLLOW_LINKS) ? "PAUSED_STOP" : "PAUSED_DRAIN", 0);
					return;
				}
				if (Instant.now().getEpochSecond() >= deadline) { ledger.finish("COURSE_DEADLINE"); break; }
				if (ledger.cursor() >= limits.episodes()) { ledger.finish("COURSE_WORK_BUDGET"); break; }
				final long used = storage();
				final long perJob = RESULT_LIMIT + 16 * 1024L;
				final int available = availableSlots(limits);
				if (available < 1) { status(available == -2 ? "PAUSED_MEMORY" : "PAUSED_RESOURCES", 0); return; }
				final int slots = (int) Math.min(available, (disk - used - 1024 * 1024) / perJob);
				final long reserve = limits.coverage() ? 20L * 1024 * 1024 * 1024 : 0;
				if (slots < 1 || Files.getFileStore(dir).getUsableSpace() < reserve + (long) slots * RESULT_LIMIT * 2
					|| durable != null && Files.getFileStore(store).getUsableSpace() < reserve + (long) slots * RESULT_LIMIT * 2)
				{ ledger.finish("COURSE_STORAGE_BUDGET"); break; }
				final List<Job> jobs;
				try (var profile = AcademyProfile071.span(Stage.PLAN, ledger.cursor())) { jobs = plan.next(ledger.cursor(), slots); }
				if (rolling && drainRequested(dir, lease)) { continue; }
				if (jobs.isEmpty())
				{
					ledger.finish(limits.adaptive() && plan.objectives().hasOpenAdaptiveProducts() ? "COURSE_WORK_BUDGET" : "COURSE_CONVERGED");
					break;
				}
				status("RUNNING", jobs.size());
				final List<java.util.concurrent.Future<String>> results = new ArrayList<>();
				for (Job job : jobs)
				{
					if (durable != null && limits.adaptive()) { AcademyCourseStorage.seal(durable.reservation(job.index()), pin + "\n" + job.encode() + "\n", Job.REQUEST_LIMIT); }
					AcademyCampaignWorker.reserve(dir, pin, job);
					prepareBlind(job);
				}
				final int[] lanes = workers.assign(manifest, jobs, slots);
				for (int i = 0; i < jobs.size(); i++)
				{
					final int slot = lanes[i];
					final Job job = jobs.get(i);
					results.add(executor.submit(() -> workers.obtain(dir, manifest, pin, lease, job, slot)));
				}
				for (int i = 0; i < jobs.size(); i++)
				{
					commit(jobs.get(i), results.get(i).get());
				}
			}
		}
		catch (Exception failure)
		{
			try { status("PAUSED_ERROR", 0); }
			catch (IOException checkpointFailure) { failure.addSuppressed(checkpointFailure); }
			throw failure;
		}
		if (!manifest.stockPin().equals(AcademyKnowledge.stockPin(manifest.stock(), limits.adaptive()))) { throw new IOException("ACADEMY_STOCK_CHANGED"); }
		final Path generation = AcademyCampaignLearning.publish(generations, publication(ledger.proof()), manifest.stockPin());
		final String selected = generation.getFileName() + "\n";
		final Path pointer = store.resolve("staged.tsv");
		if (Files.notExists(pointer, NOFOLLOW_LINKS)) { atomicWrite(pointer, selected, 128, false); }
		else if (!read(pointer, 128).equals(selected)) { throw new IOException("ACADEMY_STAGED_POINTER_CHANGED"); }
		status(ledger.terminal(), 0);
		final var observed = new StringBuilder("mechanic/context/capability\tnativeSettlements\n");
		capabilities.forEach((feature, n) -> observed.append(feature).append('\t').append(n).append('\n'));
		atomicWrite(store.resolve("capabilities.tsv"), observed.toString(), AcademyKnowledge.MAX_BYTES, true);
		System.out.printf("ACADEMY_STAGED %s rows=%d%n", generation, publicationRows().size());
		if (manifest.limits().adaptive() && durable != null && !rolling) { recordVerifiedCourse(false); }
	}

	static boolean drainRequested(Path directory, String lease) throws IOException
	{
		final Path path = directory.resolve("drain-" + lease.split("\t", 2)[0]);
		if (Files.notExists(path, NOFOLLOW_LINKS)) { return false; }
		if (!read(plain(path), 256).equals(lease)) { throw new IOException("ACADEMY_071_DRAIN_OWNER"); }
		return true;
	}

	private void recordVerifiedCourse(boolean publish) throws IOException
	{
		if (!manifest.limits().adaptive() || durable == null || ledger.terminal() == null || ledger.active() != null)
		{ throw new IOException("ACADEMY_REQUIRES_CLOSED_DURABLE_COURSE"); }
		final String generation = read(store.resolve("staged.tsv"), 128).strip();
		if (!generation.matches("[a-f0-9]{64}\\.academy")) { throw new IOException("ACADEMY_STAGED_POINTER"); }
		final Path artifact = store.resolve("generations").resolve(generation);
		AcademyKnowledge.load(artifact, manifest.stockPin());
		if (!read(artifact, AcademyKnowledge.CURRICULUM_MAX_BYTES).equals(publication(ledger.proof())))
		{ throw new IOException("ACADEMY_STAGED_EVIDENCE_BINDING"); }
		final Path root = store.getParent().getParent();
		final String scope = AcademyRepository.compatibility(manifest.engine(), manifest.stockPin(), manifest.trainer());
		if (rolling)
		{
			final var archive = new AcademyContinuation.Archive(plan.objectives().currentFit(), plan.objectives().checkpoint());
			includeRollingCoverage(true);
			AcademyProgram070.record(dir.getParent(), manifest, pin, ledger.proof(), generation, ledger.terminal(), archive,
				coverage, plan.objectives().witnesses(), ledger.cursor(), receipts);
			return;
		}
		try (var repository = AcademyRepository.open(root))
		{
			final String fit = new AcademyContinuation.Archive(plan.objectives().currentFit(), plan.objectives().checkpoint()).encode();
			plan.objectives().discoveredObjectives().forEach(id -> coverage.put("discovered/" + id, 1));
			plan.objectives().verifiedTransfers().forEach(edge -> coverage.put(edge, 1));
			repository.commit(new AcademyRepository.Contribution(store.getFileName().toString(), scope, pin, ledger.proof(),
				generation.substring(0, 64), plan.objectives().verifiedObjectives(), publicationRows(), coverage, digest(fit), plan.objectives().witnesses()), fit);
			final var snapshot = repository.snapshot(scope);
			System.out.printf("ACADEMY_EVALUATED members=%d verifiedRows=%d conflicts=%d proof=%s%n",
				snapshot.members().size(), snapshot.rows().size(), snapshot.conflicts().size(), snapshot.proof());
			if (!publish) { return; }
			if (snapshot.rows().isEmpty()) { throw new IOException("ACADEMY_NO_VERIFIED_PRODUCTS"); }
			final Path generations = root.resolve("generations");
			if (Files.notExists(generations, NOFOLLOW_LINKS)) { Files.createDirectory(generations); }
			plain(generations);
			final Path staged = AcademyCampaignLearning.publish(generations, AcademyCampaignLearning.render(scope,
				snapshot.proof(), manifest.stockPin(), snapshot.rows(), AcademyKnowledge.PRODUCT_SCHEMA), manifest.stockPin());
			AcademyCourseStorage.seal(generations.resolve(staged.getFileName() + ".members"), String.join("\n", snapshot.members()) + "\n", STATUS_LIMIT);
			repository.stage(staged, snapshot);
			System.out.println("ACADEMY_PUBLISHED_STAGE " + staged);
		}
	}

	private void includeRollingCoverage(boolean terminal)
	{
		final var objectives = plan.objectives();
		objectives.discoveredObjectives().forEach(id -> coverage.put("discovered/" + id, 1));
		objectives.verifiedTransfers().forEach(edge -> coverage.put(edge, 1));
		final var metrics = new StringBuilder();
		objectives.status(metrics, terminal);
		metrics.toString().lines().filter(line -> line.startsWith("components/usefulScenes\t")).findFirst()
			.ifPresent(line -> coverage.put("components/usefulScenes", Integer.valueOf(line.split("\t")[1])));
	}

	private List<String> publicationRows() { return plan.objectives() == null ? learner.rows() : plan.objectives().rows(); }

	private String publication(String proof) throws IOException
	{
		if (manifest.limits().curriculum())
		{ return AcademyCampaignLearning.render(pin, proof, manifest.stockPin(), publicationRows(), manifest.limits().adaptive() ? AcademyKnowledge.PRODUCT_SCHEMA : AcademyKnowledge.CURRICULUM_SCHEMA); }
		return AcademyCampaignLearning.render(pin, proof, manifest.stockPin(), publicationRows(), plan.objectives() != null);
	}

	private Path blindGenerations() { return dir.resolve(manifest.limits().curriculum() ? "blind-generations" : "generations"); }

	private String blindContent(Job job) throws IOException
	{
		final List<String> frozen = plan.objectives().frozenRows(job).stream()
			.filter(row -> AcademyObjectivePlan.forBlind(row, job.phase())).toList();
		final String witness = digest("ACADEMY_BLIND/064/1\n" + job.encode() + "\n" + String.join("\n", frozen));
		return AcademyCampaignLearning.render(pin, witness, manifest.stockPin(), frozen,
			manifest.limits().adaptive() ? AcademyKnowledge.PRODUCT_BLIND_SCHEMA : manifest.limits().curriculum() ? AcademyKnowledge.CURRICULUM_BLIND_SCHEMA : AcademyKnowledge.OBJECTIVE_SCHEMA);
	}

	private void prepareBlind(Job job) throws IOException
	{
		if (job.phase() == null || !job.phase().blind()) { return; }
		final Path model = AcademyCampaignLearning.publish(blindGenerations(), blindContent(job), manifest.stockPin(), manifest.limits().curriculum());
		final Path pointer = AcademyCampaignWorker.jobDir(dir, job.index()).resolve("blind.tsv");
		final String body = model.getFileName() + "\n";
		if (Files.notExists(pointer, NOFOLLOW_LINKS)) { atomicWrite(pointer, body, 128, false); }
		else if (!read(pointer, 128).equals(body)) { throw new IOException("ACADEMY_BLIND_GENERATION_DRIFT"); }
	}

	private void commit(Job job, String result) throws IOException
	{
		try (var profile = AcademyProfile071.span(Stage.COMMIT, job.index())) { commitResult(job, result); }
	}

	private void commitResult(Job job, String result) throws IOException
	{
		if (durable != null)
		{
			final Path lane = AcademyCampaignWorker.jobDir(dir, job.index());
			AcademyCampaignWorker.verifyReservation(lane, pin, job);
			if (!read(lane.resolve("result.tsv"), RESULT_LIMIT).equals(result)) { throw new IOException("ACADEMY_RESULT_CHANGED"); }
			if (job.phase().blind())
			{
				final String blind = blindContent(job);
				final String name = digest(blind) + ".academy";
				if (!read(lane.resolve("blind.tsv"), 128).equals(name + "\n")
					|| !read(blindGenerations().resolve(name), AcademyKnowledge.MAX_BYTES).equals(blind))
				{ throw new IOException("ACADEMY_BLIND_GENERATION_DRIFT"); }
				AcademyCourseStorage.seal(durable.blind(job.index()), blind, AcademyKnowledge.MAX_BYTES);
			}
			AcademyCourseStorage.seal(durable.result(job.index()), result, RESULT_LIMIT);
		}
		commitFrame(job, result);
	}

	private void commitFrame(Job job, String result) throws IOException
	{
		final String entry = job.encode() + "\n" + digest(result) + "\n";
		ledger.save(entry); apply(entry); ledger.commit();
		if (durable != null) { Files.deleteIfExists(AcademyCampaignWorker.jobDir(dir, job.index()).resolve("result.tsv")); }
	}

	private boolean recoverPublishedResult() throws IOException
	{
		final Path path = durable.result(ledger.cursor());
		if (Files.notExists(path, NOFOLLOW_LINKS)) { return false; }
		final String content = read(path, RESULT_LIMIT);
		final List<String> header = content.lines().limit(2).toList();
		if (header.size() != 2 || !header.getFirst().equals(pin)) { throw new IOException("ACADEMY_DURABLE_RECEIPT_BINDING"); }
		final Job job = Job.decode(header.getLast());
		if (job.index() != ledger.cursor()) { throw new IOException("ACADEMY_DURABLE_RECEIPT_INDEX"); }
		commitFrame(job, content);
		return true;
	}

	private int availableSlots(Limits limits)
	{
		final int available = availableSlots(limits.workers(), limits.heapMiB(), limits.curriculum(), rolling);
		return rolling && limits.workers() > 4 ? Math.min(available, scoutBudget.limit(store, available)) : available;
	}

	static int availableSlots(int workers, long heapMiB, boolean curriculum, boolean rolling)
	{
		final int processors = Runtime.getRuntime().availableProcessors();
		final int cpu = rolling && workers > 4 ? Math.min(8, processors) : Math.max(1, processors / 2);
		if (java.lang.management.ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean os)
		{
			final int memory = (int) Math.max(0, (os.getFreeMemorySize() - 2048L * 1024 * 1024) / ((heapMiB + 384L) * 1024 * 1024));
			if (rolling && (memory < 1 || os.getCpuLoad() < 0)) { return -2; }
			if (curriculum && (memory < 1 || os.getCpuLoad() > .97)) { return 0; }
			if (os.getCpuLoad() > .85) { return 1; }
			return Math.min(workers, Math.min(Math.max(1, memory), cpu));
		}
		return 1;
	}

	private long storage() throws IOException
	{
		final long now = System.nanoTime();
		if (nextStorageScan == 0 || now >= nextStorageScan)
		{
			long total = 0;
			for (Path base : durable == null ? List.of(dir) : List.of(dir, store))
			{
			try (var paths = Files.walk(base, 8))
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
		if (rolling && manifest.limits().workers() > 4)
		{
			t.append("workerLimit\t").append(scoutBudget.current()).append("\nworkerEngine\t")
				.append(AcademyCampaignWorker.SERVITOR_ENGINE).append('\n');
		}
		final Map<String, Integer> states = new TreeMap<>();
		final int count = plan.objectives() == null ? manifest.limits().strata() : plan.objectives().objectiveCount();
		for (int i = 0; i < count; i++)
		{
			String outcome = plan.state(i);
			if (ledger.terminal() != null && outcome.equals("RUNNING")) { outcome = "INCONCLUSIVE_BUDGET"; }
			states.merge(outcome, 1, Integer::sum);
		}
		states.forEach((key, n) -> t.append("strata/").append(key).append('\t').append(n).append('\n'));
		if (plan.objectives() != null) { plan.objectives().status(t, ledger.terminal() != null); }
		if (manifest.limits().adaptive())
		{
			t.append("coverageKeys\t").append(coverage.size()).append('\n');
			coverage.entrySet().stream().filter(e -> !e.getKey().startsWith("hypothesis/") && !e.getKey().startsWith("component/")
				&& !e.getKey().startsWith("rank/")).forEach(e -> t.append(e.getKey()).append('\t').append(e.getValue()).append('\n'));
		}
		else { coverage.forEach((key, n) -> t.append(key).append('\t').append(n).append('\n')); }
		totals.forEach((key, n) -> t.append("native/").append(key).append('\t').append(n).append('\n'));
		if (java.lang.management.ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean os)
		{
			t.append("cpuLoad\t").append(os.getCpuLoad()).append("\nfreeMemoryBytes\t").append(os.getFreeMemorySize()).append('\n');
		}
		atomicWrite(store.resolve("status.tsv"), t.toString(), STATUS_LIMIT, true);
	}
}
