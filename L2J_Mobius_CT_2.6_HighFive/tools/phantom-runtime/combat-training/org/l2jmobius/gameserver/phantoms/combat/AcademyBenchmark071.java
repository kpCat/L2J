package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyStockDebit071.MANIFEST_069;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyStockDebit071.TERMINAL_069;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Manifest;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Limits;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Phase;

/** One frozen workload for both executors. The plan does not create course evidence. */
final class AcademyBenchmark071
{
	private static final String SCHEMA = "ACADEMY_071_BENCHMARK_PLAN/1";
	private static final String FILE = "benchmark-plan.tsv";
	private static final String READY = "benchmark-ready.tsv";
	private static final String SAMPLE = "benchmark-sample.tsv";
	private static final String ARM = "benchmark-arm.tsv";
	private static final String COLD = "bench-cold", WARM = "bench-warm";
	private static final int WORKERS = 1, LIMIT_SECONDS = 600, HEAP_MIB = 1536;
	private static final String STRIKE = "0:GENERAL:PhysicalDamage:INSTANT:HP:TARGET";
	private static final String HEAL = "0:GENERAL:Heal:INSTANT:HP:OWNER";
	private static final String MIGHT = "0:GENERAL:Buff:ATTACH:DURATION_SECONDS:OWNER";
	private static final String REAGENT = "-1:INTRINSIC:Cast:DEBIT:ITEM_COST_8874:OWNER";

	private record Scene(String label, Job job, String reference, String component, boolean warm) { }
	record SceneEvidence(String outcome, String receipt, Set<String> components)
	{
		boolean useful(String required)
		{ return outcome.equals("MEASURED") && !components.isEmpty() && (required.equals("-") || components.contains(required)); }
	}
	private record Arm(List<SceneEvidence> evidence, long wallNanos, long workerCpuNanos, String terminal) { }
	private record Comparison(String text, int coldUseful, int warmUseful, int matched) { }
	private record Inputs(String[] pins, List<Scene> scenes, Path stock, Path geo, String receipt) { }
	private record ArchiveSample(Job job, AcademyCampaign.Result result, String receipt) { }
	private record PinnedArchive(Manifest manifest, CombatTrainingCourseLedger ledger) { }

	static boolean privateRun(Path root) { return root.endsWith(Path.of(AcademyWarmWorker.TASK, "bench071")); }
	static boolean workerCampaign(String campaign) { return campaign.equals(COLD) || campaign.equals(WARM); }

	static void plan(Path program, Path archive, Path stage) throws IOException
	{
		if (!stage.getParent().endsWith(AcademyWarmWorker.TASK)) { throw new IOException("ACADEMY_071_BENCHMARK_STAGE"); }
		final var pinned = pinnedArchive(archive);
		final var ledger = pinned.ledger();
		final var legacy = pinned.manifest();
		final var strike = archived(archive, ledger, 18, 0, "strike", STRIKE, true);
		final List<Scene> scenes = List.of(strike, mystic(1, "heal", 1011, 3, strike.job().recipe()),
			mystic(2, "might", 1068, 1, strike.job().recipe()), archived(archive, ledger, 5649, 3, "party-fallback", REAGENT, false),
			archived(archive, ledger, 705, 4, "strike-control", STRIKE, true));
		final var limits = limits(scenes);
		final var scope = new Manifest(legacy.stock(), legacy.geo(), null, 1, legacy.engine(), legacy.trainer(), legacy.stockPin(), "", "stock", "auto",
			0, limits, stage, "a".repeat(64), "b".repeat(64));
		final var body = new StringBuilder(String.join("\t", SCHEMA, MANIFEST_069, TERMINAL_069, legacy.engine(), legacy.stockPin(),
			Integer.toString(WORKERS), Integer.toString(HEAP_MIB), Integer.toString(LIMIT_SECONDS))).append('\n');
		final var seeds = new HashSet<Long>();
		for (Scene scene : scenes)
		{
			final Job job = Job.decode(scene.job().encode());
			AcademyObjectivePlan.objective(limits, job);
			if (job.recipe().durationSeconds() > limits.seconds() || job.phase() != Phase.FIT || job.recipe().holdout()
				|| !seeds.add(job.recipe().seed()) || AcademyWarmWorker.eligible(scope, job) != scene.warm())
			{ throw new IOException("ACADEMY_071_BENCHMARK_FIXTURE " + scene.label()); }
			body.append(String.join("\t", scene.label(), scene.warm() ? "warm" : "cold", scene.reference(), scene.component(), job.encode())).append('\n');
		}
		final int[] scopeCounts = new int[2];
		AcademyProgram070.visitDrivers(program, id ->
		{
			scopeCounts[0]++;
			if (AcademyWarmWorker.eligibleObjective(AcademyObjectivePlan.decode(id))) { scopeCounts[1]++; }
		});
		final String sealed = CombatTrainingCourseLedger.seal(body.toString());
		header(sealed);
		final var restored = readPlan(sealed);
		if (!scenes.stream().map(scene -> scene.job().encode()).toList().equals(restored.stream().map(scene -> scene.job().encode()).toList()))
		{ throw new IOException("ACADEMY_071_BENCHMARK_ROUND_TRIP"); }
		AcademyCourseStorage.seal(stage.resolve(FILE), sealed, 64 * 1024);
		System.out.printf("ACADEMY_071_BENCHMARK_PLAN scenes=%d measuredArchive=3 stockFixtures=2 warm=4 fallback=1 workers=%d workload=%s warmUpperBound=%d/%d%n",
			scenes.size(), WORKERS, digest(sealed), scopeCounts[1], scopeCounts[0]);
	}

	private static PinnedArchive pinnedArchive(Path archive) throws IOException
	{
		final String manifest = read(archive.resolve("manifest.tsv"), AcademyCampaign.MANIFEST_LIMIT);
		if (!digest(manifest).equals(MANIFEST_069)) { throw new IOException("ACADEMY_071_BENCHMARK_SOURCE"); }
		final Manifest legacy = Manifest.parse(manifest);
		final var ledger = new CombatTrainingCourseLedger(archive, MANIFEST_069, legacy.limits().episodes(), false);
		if (!TERMINAL_069.equals(ledger.proof()) || ledger.active() != null) { throw new IOException("ACADEMY_071_BENCHMARK_TERMINAL"); }
		return new PinnedArchive(legacy, ledger);
	}

	static void inspectArchivedScope(Path archive) throws IOException
	{
		final var ledger = pinnedArchive(archive).ledger();
		final var skills = org.l2jmobius.gameserver.data.xml.SkillData.getInstance();
		final var counts = new java.util.TreeMap<String, Integer>();
		final var examples = new java.util.TreeMap<String, ArchiveSample>();
		for (int i = 0; i < ledger.cursor(); i++)
		{
			final String[] frame = ledger.closed().get(i).split("\n", -1);
			final String[] fields = frame[0].split("\t", -1);
			if (fields.length < 15 || !fields[13].equals("FIT") || !fields[12].equals("false") || !fields[14].startsWith("n")) { continue; }
			final Job job = Job.decode(frame[0]);
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			if (!AcademyWarmWorker.localObjective(objective) || !AcademyWarmWorker.plainRecipe(job.recipe())) { continue; }
			final String handler = AcademyWarmWorker.localHandler(skills.getExactSkill(objective.first(), objective.firstRank()));
			if (handler.isEmpty()) { continue; }
			final var sample = archiveSample(archive, i, frame, job);
			if (!sample.result().outcome().equals("MEASURED") || sample.result().opening() == null
				|| AcademyAdaptivePlanner.componentValues(objective, sample.result()).entrySet().stream()
					.noneMatch(entry -> entry.getValue() != 0 && entry.getKey().contains("!0:GENERAL:" + handler + ":"))) { continue; }
			counts.merge(handler, 1, Integer::sum);
			if (job.recipe().durationSeconds() <= 12) { examples.putIfAbsent(handler, sample); }
		}
		System.out.printf("ACADEMY_071_WARM_ARCHIVE observedFIT=%d handlers=%d shortExampleHandlers=%d%n",
			counts.values().stream().mapToInt(Integer::intValue).sum(), counts.size(), examples.size());
		counts.forEach((handler, count) ->
		{
			final var example = examples.get(handler);
			System.out.printf("ACADEMY_071_WARM_ARCHIVE_HANDLER handler=%s observed=%d shortReceipt=%s objective=%s%n",
				handler, count, example == null ? "-" : example.receipt(), example == null ? "-" : example.job().objectiveId());
		});
	}

	static void inspectFitDiscovery(Path archive) throws IOException
	{
		final var ledger = pinnedArchive(archive).ledger();
		final var seen = new java.util.TreeMap<String, Set<String>>();
		final Set<String> lateScenes = new HashSet<>();
		int compared = 0, lateProducts = 0;
		for (int i = 0; i < ledger.cursor(); i++)
		{
			final String[] frame = ledger.closed().get(i).split("\n", -1);
			final String[] fields = frame[0].split("\t", -1);
			if (fields.length < 15 || !fields[13].equals("FIT") || !fields[12].equals("false") || !fields[14].startsWith("n")) { continue; }
			final var job = Job.decode(frame[0]);
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			if (objective.fixturePin().isEmpty() || !objective.blindFixturePin().isEmpty()) { continue; }
			final var sample = archiveSample(archive, i, frame, job);
			if (!sample.result().outcome().equals("MEASURED") || sample.result().opening() == null) { continue; }
			final var products = AcademyAdaptivePlanner.componentValues(objective, sample.result()).keySet().stream()
				.map(feature -> AcademyAdaptivePlanner.discoveredComponent(objective, feature))
				.filter(id -> AcademyObjectivePlan.supported(id, true)).collect(java.util.stream.Collectors.toCollection(HashSet::new));
			if (products.isEmpty()) { continue; }
			compared++;
			final String scene = AcademySemantic071.componentScene(objective);
			final var prior = seen.putIfAbsent(scene, products);
			if (prior == null) { continue; }
			final int before = prior.size();
			prior.addAll(products);
			final int extra = prior.size() - before;
			if (extra == 0) { continue; }
			lateProducts += extra;
			if (lateScenes.add(scene) && lateScenes.size() <= 5)
			{
				System.out.printf("ACADEMY_071_LATE_FIT_ARCHIVE_SCENE receipt=%s objective=%s additional=%d%n",
					sample.receipt(), job.objectiveId(), extra);
			}
		}
		System.out.printf("ACADEMY_071_LATE_FIT_ARCHIVE comparedFIT=%d scenes=%d lateScenes=%d lateProducts=%d verified=0%n",
			compared, seen.size(), lateScenes.size(), lateProducts);
	}

	private static Limits limits(List<Scene> scenes)
	{
		return new Limits(scenes.size() * 2, WORKERS, 12, LIMIT_SECONDS, 256, HEAP_MIB, scenes.size(), 71L,
			List.of("coliseum", "giran"), List.of("ordinary", "budget"), scenes.stream().map(scene -> scene.job().objectiveId()).toList(), true, true, true);
	}

	private static List<Scene> readPlan(String text) throws IOException
	{
		final var lines = CombatTrainingCourseLedger.checked(text).lines().toList();
		if (lines.size() != 6) { throw new IOException("ACADEMY_071_BENCHMARK_SIZE"); }
		final var scenes = new ArrayList<Scene>(5);
		for (String line : lines.subList(1, lines.size()))
		{
			final String[] fields = line.split("\t", 5);
			if (fields.length != 5 || !Set.of("cold", "warm").contains(fields[1]) || !fields[2].matches("stock-fixture|[0-9]{5}:[a-f0-9]{64}"))
			{ throw new IOException("ACADEMY_071_BENCHMARK_SCENE"); }
			final Job job = Job.decode(fields[4]);
			if (job.index() != scenes.size() || job.phase() != Phase.FIT || job.recipe().holdout() || job.recipe().durationSeconds() > 12)
			{ throw new IOException("ACADEMY_071_BENCHMARK_JOB"); }
			if (fields[2].equals("stock-fixture") && AcademyObjectivePlan.decode(job.objectiveId()).weaponFamily() != WeaponType.BLUNT)
			{ throw new IOException("ACADEMY_071_BENCHMARK_MYSTIC_WEAPON"); }
			scenes.add(new Scene(fields[0], job, fields[2], fields[3], fields[1].equals("warm")));
		}
		return List.copyOf(scenes);
	}

	static void validateWorker(Path root, Path dir, Manifest manifest) throws IOException
	{
		if (!Set.of(root.resolve("academy-campaign-" + COLD), root.resolve("academy-campaign-" + WARM)).contains(dir)
			|| !dir.resolve("durable").equals(manifest.course()) || !root.resolve("stock").equals(manifest.stock())
			|| !root.resolve("geo").equals(manifest.geo()) || manifest.generation() != null || manifest.petControl() != 0)
		{ throw new IOException("ACADEMY_071_BENCHMARK_WORKER_PATHS"); }
		final String plan = read(root.resolve(FILE), 64 * 1024);
		final String[] fields = header(plan);
		if (!manifest.prepared().equals(digest(plan)) || !manifest.catalogue().equals(digest(plan))
			|| !manifest.stockPin().equals(fields[4]) || !manifest.engine().equals(fields[3]) || !manifest.limits().equals(limits(readPlan(plan))))
		{ throw new IOException("ACADEMY_071_BENCHMARK_WORKER_BINDING"); }
	}

	private static String[] header(String plan) throws IOException
	{
		final String[] fields = CombatTrainingCourseLedger.checked(plan).lines().findFirst().orElse("").split("\t", -1);
		if (fields.length != 8 || !fields[0].equals(SCHEMA) || !fields[1].equals(MANIFEST_069) || !fields[2].equals(TERMINAL_069)
			|| !fields[3].matches("[a-f0-9]{64}") || !fields[4].matches("[a-f0-9]{64}") || !fields[5].equals("" + WORKERS)
			|| !fields[6].equals("" + HEAP_MIB) || !fields[7].equals("" + LIMIT_SECONDS)) { throw new IOException("ACADEMY_071_BENCHMARK_HEADER"); }
		return fields;
	}

	static void run(Path program, Path root, String expectedPlan) throws Exception
	{
		if (!privateRun(root) || !AcademyProfile071.enabled() || !expectedPlan.matches("[a-f0-9]{64}"))
		{ throw new IOException("ACADEMY_071_BENCHMARK_ROOT"); }
		// Refuse before opening the shared lock if 070 has not shut down cleanly. The operator holds
		// commands.lock for the run, while this process holds supervisor.lock until both arms retire.
		if (!AcademyCourseStorage.markerValue(read(program.resolve("supervisor.json"), 65536), "state").equals("STOPPED")
			|| !Files.isRegularFile(AcademyCampaign.plain(program.resolve("STOP.flag")), LinkOption.NOFOLLOW_LINKS))
		{ throw new IOException("ACADEMY_071_BENCHMARK_BUSY_070"); }
		try (var channel = FileChannel.open(AcademyCampaign.plain(program.resolve("supervisor.lock")), StandardOpenOption.READ,
			StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS); var lease = channel.tryLock())
		{
			if (lease == null) { throw new IOException("ACADEMY_071_BENCHMARK_BUSY_070"); }
			final var inputs = inputs(root, expectedPlan);
			if (!read(root.resolve(READY), 2048).equals(inputs.receipt())) { throw new IOException("ACADEMY_071_BENCHMARK_READY_CHANGED"); }
			final var scenes = inputs.scenes();
			final var cold = arm(root, inputs.stock(), inputs.geo(), inputs.pins(), scenes, expectedPlan, COLD);
			final var warm = arm(root, inputs.stock(), inputs.geo(), inputs.pins(), scenes, expectedPlan, WARM);
			final var result = comparison(expectedPlan, inputs, cold, warm);
			AcademyCourseStorage.seal(root.resolve(SAMPLE), result.text(), 16 * 1024);
			System.out.printf("ACADEMY_071_BENCHMARK_SAMPLE plan=%s jobsPerArm=%d coldUseful=%d warmUseful=%d matched=%d coldWallNanos=%d warmWallNanos=%d coldWorkerCpuNanos=%d warmWorkerCpuNanos=%d proof=%s verifiedClosures=NOT_MEASURED%n",
				expectedPlan, scenes.size(), result.coldUseful(), result.warmUseful(), result.matched(), cold.wallNanos(), warm.wallNanos(),
				cold.workerCpuNanos(), warm.workerCpuNanos(), digest(result.text()));
			if (result.matched() != scenes.size()) { throw new IOException("ACADEMY_071_BENCHMARK_INCOMPLETE_EVIDENCE"); }
		}
	}

	private static Comparison comparison(String plan, Inputs inputs, Arm cold, Arm warm) throws IOException
	{
		final var scenes = inputs.scenes();
		int coldUseful = 0, warmUseful = 0, matched = 0;
		final var pairs = new StringBuilder();
		for (int i = 0; i < scenes.size(); i++)
		{
			final var scene = scenes.get(i);
			final SceneEvidence first = cold.evidence().get(i), second = warm.evidence().get(i);
			final boolean comparable = matchedEvidence(scene.component(), first, second);
			if (first.useful(scene.component())) { coldUseful++; }
			if (second.useful(scene.component())) { warmUseful++; }
			if (comparable) { matched++; }
			pairs.append(String.join("\t", scene.label(), scene.component(), first.receipt(), second.receipt(), first.outcome(), second.outcome(),
				Boolean.toString(first.useful(scene.component())), Boolean.toString(second.useful(scene.component())), Boolean.toString(comparable)))
				.append('\n');
		}
		final String summary = String.join("\t", "ACADEMY_071_BENCHMARK_SAMPLE/2", plan, AcademyCampaign.trainerPin(),
			inputs.pins()[3], inputs.pins()[4], cold.terminal(), warm.terminal(), Integer.toString(scenes.size()), Integer.toString(coldUseful),
			Integer.toString(warmUseful), Integer.toString(matched), Long.toString(cold.wallNanos()), Long.toString(warm.wallNanos()),
			Long.toString(cold.workerCpuNanos()), Long.toString(warm.workerCpuNanos())) + "\n" + pairs;
		return new Comparison(CombatTrainingCourseLedger.seal(summary), coldUseful, warmUseful, matched);
	}

	static void verify(Path root, String plan) throws IOException
	{
		if (!privateRun(root) || !plan.matches("[a-f0-9]{64}")) { throw new IOException("ACADEMY_071_BENCHMARK_ROOT"); }
		final Path samplePath = root.resolve(SAMPLE);
		if (Files.notExists(samplePath, LinkOption.NOFOLLOW_LINKS)) { throw new IOException("ACADEMY_071_BENCHMARK_SAMPLE_MISSING"); }
		final String sealed = read(AcademyCampaign.plain(samplePath), 16 * 1024);
		CombatTrainingCourseLedger.checked(sealed);
		final var inputs = inputs(root, plan);
		if (!read(root.resolve(READY), 2048).equals(inputs.receipt())) { throw new IOException("ACADEMY_071_BENCHMARK_READY_CHANGED"); }
		final var cold = readArm(root, inputs, COLD);
		final var warm = readArm(root, inputs, WARM);
		final var result = comparison(plan, inputs, cold, warm);
		if (!sealed.equals(result.text()) || !sealed.equals(read(AcademyCampaign.plain(samplePath), 16 * 1024))
			|| !plan.equals(digest(read(root.resolve(FILE), 64 * 1024))))
		{ throw new IOException("ACADEMY_071_BENCHMARK_SAMPLE_DRIFT"); }
		if (result.matched() != inputs.scenes().size()) { throw new IOException("ACADEMY_071_BENCHMARK_INCOMPLETE_EVIDENCE"); }
		System.out.printf("ACADEMY_071_BENCHMARK_VERIFIED proof=%s matched=%d wallImproved=%s cpuImproved=%s verifiedClosures=NOT_MEASURED%n",
			digest(sealed), result.matched(), warm.wallNanos() < cold.wallNanos(), warm.workerCpuNanos() < cold.workerCpuNanos());
	}

	static boolean matchedEvidence(String required, SceneEvidence cold, SceneEvidence warm)
	{
		return cold.useful(required) && warm.useful(required) && !java.util.Collections.disjoint(cold.components(), warm.components());
	}

	static void prepare(Path root, String expectedPlan) throws IOException
	{
		final var inputs = inputs(root, expectedPlan);
		if (Files.exists(root.resolve("academy-campaign-" + COLD), LinkOption.NOFOLLOW_LINKS)
			|| Files.exists(root.resolve("academy-campaign-" + WARM), LinkOption.NOFOLLOW_LINKS))
		{ throw new IOException("ACADEMY_071_BENCHMARK_ALREADY_ATTEMPTED"); }
		AcademyCourseStorage.seal(root.resolve(READY), inputs.receipt(), 2048);
		System.out.printf("ACADEMY_071_BENCHMARK_READY workload=%s scenes=%d proof=%s nativeStarts=0%n",
			expectedPlan, inputs.scenes().size(), digest(inputs.receipt()));
	}

	private static Inputs inputs(Path root, String expectedPlan) throws IOException
	{
		if (!privateRun(root) || !expectedPlan.matches("[a-f0-9]{64}"))
		{ throw new IOException("ACADEMY_071_BENCHMARK_ROOT"); }
		final String plan = read(root.resolve(FILE), 64 * 1024);
		final String[] pins = header(plan);
		final Path stock = AcademyCampaign.plain(root.resolve("stock")), geo = AcademyCampaign.plain(root.resolve("geo"));
		if (!expectedPlan.equals(digest(plan)) || !AcademyKnowledge.enginePin().equals(pins[3])
			|| !AcademyKnowledge.stockPin(stock, true).equals(pins[4])) { throw new IOException("ACADEMY_071_BENCHMARK_STOCK"); }
		final String body = String.join("\t", "ACADEMY_071_BENCHMARK_READY/1", expectedPlan, AcademyCampaign.trainerPin(), pins[3], pins[4]) + "\n";
		return new Inputs(pins, readPlan(plan), stock, geo, CombatTrainingCourseLedger.seal(body));
	}

	private static Arm arm(Path root, Path stock, Path geo, String[] pins, List<Scene> scenes, String plan, String campaign) throws Exception
	{
		final Path dir = Files.createDirectory(root.resolve("academy-campaign-" + campaign));
		Files.createDirectory(dir.resolve("jobs"));
		final Path course = Files.createDirectory(dir.resolve("durable"));
		final var durable = new AcademyCourseStorage(course, true);
		final var manifest = new Manifest(stock, geo, null, Instant.now().getEpochSecond(), pins[3], AcademyCampaign.trainerPin(), pins[4],
			"", "stock", "auto", 0, limits(scenes), course, plan, plan);
		final String raw = manifest.encode(), pin = digest(raw);
		final var owner = ProcessHandle.current();
		final String lease = UUID.randomUUID() + "\t" + owner.pid() + "\t" + owner.info().startInstant().orElseThrow().toEpochMilli() + "\n";
		AcademyCourseStorage.seal(dir.resolve("manifest.tsv"), raw, AcademyCampaign.MANIFEST_LIMIT);
		AcademyCourseStorage.seal(course.resolve("manifest.tsv"), raw, AcademyCampaign.MANIFEST_LIMIT);
		AcademyCourseStorage.seal(dir.resolve("lease.tsv"), lease, 256);
		final var ledger = new CombatTrainingCourseLedger(course, pin, scenes.size(), true, true);
		final var evidence = new ArrayList<SceneEvidence>();
		final long begin = System.nanoTime();
		final String oldCampaign = System.setProperty("phantom.academy.campaign", campaign);
		try (var worker = new AcademyWarmWorker(dir, 0))
		{
			for (Scene scene : scenes)
			{
				final Job job = scene.job();
				AcademyCourseStorage.seal(durable.reservation(job.index()), pin + "\n" + job.encode() + "\n", Job.REQUEST_LIMIT);
				final String receipt = campaign.equals(WARM) ? worker.obtain(manifest, pin, lease, job)
					: AcademyCampaignWorker.obtain(dir, manifest, pin, lease, job);
				AcademyCampaignWorker.verifyReservation(AcademyCampaignWorker.jobDir(dir, job.index()), pin, job);
				final var result = AcademyCampaignWorker.decode(receipt, pin, job);
				AcademyCourseStorage.seal(durable.result(job.index()), receipt, AcademyCampaign.RESULT_LIMIT);
				final String receiptPin = digest(receipt);
				ledger.save(job.encode() + "\n" + receiptPin + "\n");
				ledger.commit();
				evidence.add(evidence(scene, result, receiptPin));
			}
		}
		finally
		{
			if (oldCampaign == null) { System.clearProperty("phantom.academy.campaign"); }
			else { System.setProperty("phantom.academy.campaign", oldCampaign); }
		}
		ledger.finish("COURSE_WORK_BUDGET");
		final long wall = System.nanoTime() - begin;
		final var result = new Arm(List.copyOf(evidence), wall, workerCpu(dir, lease.split("\t")[0], scenes, campaign), ledger.proof());
		AcademyCourseStorage.seal(dir.resolve(ARM), armText(campaign, pin, result), 2048);
		return result;
	}

	private static SceneEvidence evidence(Scene scene, AcademyCampaign.Result result, String receipt) throws IOException
	{
		if (result.outcome().startsWith("ABORTED_"))
		{ throw new IOException("ACADEMY_071_BENCHMARK_ABORTED " + scene.label() + ": " + result.outcome()); }
		final var suffixes = new HashSet<String>();
		if (result.outcome().equals("MEASURED") && result.opening() != null)
		{
			AcademyAdaptivePlanner.componentValues(AcademyObjectivePlan.decode(scene.job().objectiveId()), result).forEach((key, value) ->
			{
				if (value != 0) { suffixes.add(key.substring(key.indexOf('!') + 1)); }
			});
		}
		return new SceneEvidence(result.outcome(), receipt, Set.copyOf(suffixes));
	}

	private static String armText(String campaign, String manifest, Arm arm)
	{
		return CombatTrainingCourseLedger.seal(String.join("\t", "ACADEMY_071_BENCHMARK_ARM/1", campaign, manifest, arm.terminal(),
			Integer.toString(arm.evidence().size()), Long.toString(arm.wallNanos()), Long.toString(arm.workerCpuNanos())) + "\n");
	}

	private static Arm readArm(Path root, Inputs inputs, String campaign) throws IOException
	{
		final Path dir = AcademyCampaign.plain(root.resolve("academy-campaign-" + campaign));
		final Path course = AcademyCampaign.plain(dir.resolve("durable"));
		final String manifestText = read(AcademyCampaign.plain(dir.resolve("manifest.tsv")), AcademyCampaign.MANIFEST_LIMIT);
		final String pin = digest(manifestText);
		final var manifest = Manifest.parse(manifestText);
		validateWorker(root, dir, manifest);
		if (!manifest.trainer().equals(AcademyCampaign.trainerPin()) || !manifestText.equals(manifest.encode())
			|| !manifestText.equals(read(course.resolve("manifest.tsv"), AcademyCampaign.MANIFEST_LIMIT)))
		{ throw new IOException("ACADEMY_071_BENCHMARK_ARM_MANIFEST"); }
		final var scenes = inputs.scenes();
		final var ledger = new CombatTrainingCourseLedger(course, pin, scenes.size(), false, true);
		if (ledger.cursor() != scenes.size() || ledger.active() != null || !"COURSE_WORK_BUDGET".equals(ledger.terminal()))
		{ throw new IOException("ACADEMY_071_BENCHMARK_ARM_UNFINISHED"); }
		final String[] owner = read(dir.resolve("lease.tsv"), 256).stripTrailing().split("\t", -1);
		if (owner.length != 3 || !owner[0].matches("[a-f0-9-]{36}") || !owner[1].matches("[1-9][0-9]{0,15}")
			|| !owner[2].matches("[1-9][0-9]{0,15}") || AcademyCampaignWorker.alive(owner))
		{ throw new IOException("ACADEMY_071_BENCHMARK_ARM_OWNER"); }
		final String raw = read(dir.resolve(ARM), 2048);
		final String[] header = CombatTrainingCourseLedger.checked(raw).stripTrailing().split("\t", -1);
		if (header.length != 7 || !header[5].matches("[1-9][0-9]{0,17}")) { throw new IOException("ACADEMY_071_BENCHMARK_ARM_TIMING"); }
		final var durable = new AcademyCourseStorage(course, false);
		final var evidence = new ArrayList<SceneEvidence>();
		for (Scene scene : scenes)
		{
			final Job job = scene.job();
			final int index = job.index();
			final String receipt = read(durable.result(index), AcademyCampaign.RESULT_LIMIT);
			final String receiptPin = digest(receipt);
			if (!ledger.closed().get(index).equals(job.encode() + "\n" + receiptPin + "\n")
				|| !read(durable.reservation(index), Job.REQUEST_LIMIT).equals(pin + "\n" + job.encode() + "\n"))
			{ throw new IOException("ACADEMY_071_BENCHMARK_ARM_RECEIPT " + index); }
			AcademyCampaignWorker.verifyReservation(AcademyCampaignWorker.jobDir(dir, index), pin, job);
			evidence.add(evidence(scene, AcademyCampaignWorker.decode(receipt, pin, job), receiptPin));
		}
		final var result = new Arm(List.copyOf(evidence), Long.parseLong(header[5]), workerCpu(dir, owner[0], scenes, campaign), ledger.proof());
		if (!raw.equals(armText(campaign, pin, result))) { throw new IOException("ACADEMY_071_BENCHMARK_ARM_DRIFT"); }
		return result;
	}

	private static long workerCpu(Path dir, String epoch, List<Scene> scenes, String campaign) throws IOException
	{
		final boolean warm = campaign.equals(WARM);
		final var workers = new HashSet<String>();
		long cpu = 0;
		for (int i = 0; i < scenes.size(); i++)
		{
			if (warm && (i == 1 || i == 2)) { continue; }
			final boolean persistent = warm && scenes.get(i).warm();
			final var lane = AcademyCampaignWorker.jobDir(dir, i);
			final String log = readWorkerProfile(lane.resolve(persistent ? "persistent.log" : "cold-profile-" + epoch + ".log"));
			final var records = log.lines().filter(line -> line.startsWith("ACADEMY_071_PROFILE/1\t") && line.contains("\tWORKER\t")).toList();
			if (records.size() != 1) { throw new IOException("ACADEMY_071_BENCHMARK_WORKER_COUNT"); }
			final String[] fields = records.getFirst().split("\t", -1);
			if (fields.length != 7 || !fields[1].matches("[1-9][0-9]{0,15}") || !fields[2].matches("[1-9][0-9]{0,15}")
				|| !fields[3].equals("WORKER") || !fields[4].equals("" + i) || !fields[5].matches("[0-9]{1,18}")
				|| !fields[6].matches("-1|[0-9]{1,18}") || !workers.add(fields[1] + "/" + fields[2]))
			{ throw new IOException("ACADEMY_071_BENCHMARK_WORKER_ID"); }
			if (persistent && i == 0)
			{
				for (int reused = 0; reused < 3; reused++)
				{
					if (!log.contains("ACADEMY_071_LANE pid=" + fields[1] + " slot=0 job=" + reused + " epoch=" + epoch))
					{ throw new IOException("ACADEMY_071_BENCHMARK_NO_REUSE"); }
				}
			}
			final long workerCpu = Long.parseLong(fields[6]);
			if (workerCpu < 0) { throw new IOException("ACADEMY_071_BENCHMARK_CPU_UNAVAILABLE"); }
			cpu = Math.addExact(cpu, workerCpu);
		}
		return cpu;
	}

	static String readWorkerProfile(Path file) throws IOException
	{
		final int limit = 2 * 1024 * 1024;
		// Benchmark framing is ASCII. Surrounding native console output may use the OS code page.
		try (var input = Files.newInputStream(AcademyCampaign.plain(file), LinkOption.NOFOLLOW_LINKS))
		{
			final byte[] bytes = input.readNBytes(limit + 1);
			if (bytes.length == 0 || bytes.length > limit) { throw new IOException("ACADEMY_071_BENCHMARK_PROFILE_LENGTH"); }
			return new String(bytes, StandardCharsets.ISO_8859_1);
		}
	}

	private static Scene archived(Path archive, CombatTrainingCourseLedger ledger, int origin, int index, String label, String component,
		boolean warm) throws IOException
	{
		final String[] frame = ledger.closed().get(origin).split("\n", -1);
		final String[] fields = frame[0].split("\t", -1);
		if (fields.length < 15 || !fields[13].equals("FIT") || !fields[12].equals("false"))
		{ throw new IOException("ACADEMY_071_BENCHMARK_FIT " + origin); }
		final Job old = Job.decode(frame[0]);
		final var sample = archiveSample(archive, origin, frame, old);
		final var result = sample.result();
		if (!result.outcome().equals("MEASURED") || result.opening() == null
			|| AcademyAdaptivePlanner.componentValues(AcademyObjectivePlan.decode(old.objectiveId()), result).keySet().stream()
				.noneMatch(feature -> feature.endsWith("!" + component)))
		{ throw new IOException("ACADEMY_071_BENCHMARK_COMPONENT " + origin); }
		return new Scene(label, new Job(index, index, 0, old.baseline(), old.recipe(), Phase.FIT, old.objectiveId()), sample.receipt(), component, warm);
	}

	private static ArchiveSample archiveSample(Path archive, int origin, String[] frame, Job job) throws IOException
	{
		final String receiptName = String.format(Locale.ROOT, "%05d", origin);
		final String receipt = read(archive.resolve("receipts/" + receiptName + ".tsv"), AcademyCampaign.RESULT_LIMIT);
		final String request = read(archive.resolve("receipts/" + receiptName + ".request"), Job.REQUEST_LIMIT);
		if (job.index() != origin || !request.equals(MANIFEST_069 + "\n" + frame[0] + "\n") || !digest(receipt).equals(frame[1]))
		{ throw new IOException("ACADEMY_071_BENCHMARK_RECEIPT " + origin); }
		return new ArchiveSample(job, AcademyCampaignWorker.decode(receipt, MANIFEST_069, job), receiptName + ":" + frame[1]);
	}

	private static Scene mystic(int index, String label, int skill, int rank, Recipe reference)
	{
		final var setup = new AcademyScenarioSpec(List.of(new AcademyScenarioSpec.Actor(7, "ordinary")), List.of(), reference.setup().npcs());
		final var recipe = new Recipe(reference.arena(), new int[] { 10 }, new int[0], 7, 1, 71000L + index * 8, "ordinary", 12, false,
			reference.fixtureSeed(), setup);
		// The private actor learns the highest stock rank available at the chosen level.
		final String objective = AcademyObjectivePlan.id("n-1", 10, 7, 7, skill, rank, skill, rank, 22, WeaponType.BLUNT)
			+ "@o11^" + Job.fixturePin(recipe);
		return new Scene(label, new Job(index, index, 0, false, recipe, Phase.FIT, objective), "stock-fixture", skill == 1011 ? HEAL : MIGHT, true);
	}

	private AcademyBenchmark071() { }
}
