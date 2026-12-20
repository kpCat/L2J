package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.digest;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.header;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.reader;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.require;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.row;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.table;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.writer;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.field;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.manifest;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Schedule the old native obligations without issuing fresh per-driver discovery in the family curriculum. */
public final class AcademyInitialNativeLane072
{
	private static final String SCHEMA = "ACADEMY_INITIAL_NATIVE_LANE/1";
	private static final String PROVENANCE_SCHEMA = "ACADEMY_INITIAL_NATIVE_LANE/2";
	static final String ATTACHMENT = "initial-native-lane.tsv";
	private static final String ADMISSION = "ACADEMY_INITIAL_NATIVE_LANE_ADMISSION/1";
	private static final String SEGMENT = "ACADEMY_INITIAL_NATIVE_LANE_SEGMENT/1";
	private static final String[] MEMBERS = { "driver", "fixture", "legacyWork", "initialWork", "modelRules", "stockRanks", "proofUnits", "courseCredit" };
	private static final String[] BLIND = { "driver", "fitFixture", "blindFixture", "jobsPerStage" };

	private enum Route { STOCK, FAMILY, RETAINED, ORIGINAL_BLIND, ACCEPTED }

	private record Member(String fixture, Route route) { }

	private static final String GROUP_SEGMENT = "ACADEMY_GROUP_PASS_SEGMENT/1";

	record Prepared(AcademyInitialNativeLane072 lane, Map<Integer, String> shards, String admission, String attachment, AcademyGroupPass072 group)
	{
		String segment()
		{
			return group == null ? String.join("\t", SEGMENT, admission, attachment) + "\n"
				: String.join("\t", GROUP_SEGMENT, admission, attachment, group.pin()) + "\n";
		}

		Prepared groupPass(Path program) throws IOException
		{
			return groupPass(AcademyGroupPass072.read(program));
		}

		Prepared groupPass(AcademyGroupPass072 pass) throws IOException
		{
			require(pass.pin().equals(AcademyGroupPass072.PIN) || pass.pin().equals(AcademyGroupPass072.COMPONENT)
				|| pass.pin().equals(AcademyGroupPass072.ACTION_PIN) || pass.pin().equals(AcademyGroupPass072.SS_PIN)
				|| AcademyPreFit085.known(pass.pin()), "exact screened selection");
			for (String id : pass.targets().keySet())
			{
				require(lane.member(id).route() == Route.FAMILY, "only previously deferred native groups");
			}
			return new Prepared(lane, pass.shards(), admission, attachment, pass);
		}

		AcademyCurriculumObjectives.Plan schedule(int shard, AcademyProgram070.CandidateSlice slice,
			Map<String, AcademyContinuation.State> pending, int window) throws IOException
		{
			if (group == null) { return lane.schedule(slice, pending, window); }
			final var selected = slice.target().drivers().stream().filter(id -> group.permits(shard, id)).toList();
			require(slice.catalogue().equals(shards.get(shard)) && !selected.isEmpty()
				&& selected.size() == group.targets().values().stream().filter(i -> i == shard).count()
				&& slice.trials().keySet().stream().allMatch(id -> group.permits(shard, id))
				&& pending.keySet().stream().allMatch(id -> group.permits(shard, id)), "exact pass and derived component scope");
			// The timing table and the frozen frontier must reference exactly the same subset.
			// Selection-only reads have no fixture payload.
			final var fixtures = new TreeMap<String, AcademyCampaign.Recipe>();
			if (!slice.target().fixtures().isEmpty())
			{
				for (String id : selected)
				{
					final String pin = lane.member(id).fixture();
					final var recipe = slice.target().fixtures().get(pin);
					require(recipe != null && fixtures.putIfAbsent(pin, recipe) == null, "one original scene per group");
				}
			}
			return AcademyProgram070.nativeFrontier(new AcademyProgram070.Target(selected, fixtures),
				slice.trials(), pending, Set.of(), window);
		}
	}

	private final String index;
	private final String recipeIndex;
	private final String initial;
	private final String environment;
	private final String compiler;
	private final String sourceWave;
	private final Map<String, Member> members;

	private AcademyInitialNativeLane072(String index, String recipeIndex, String initial, String environment, String compiler, String sourceWave,
		Map<String, Member> members)
	{
		this.index = index;
		this.recipeIndex = recipeIndex;
		this.initial = initial;
		this.environment = environment;
		this.compiler = compiler;
		this.sourceWave = sourceWave;
		this.members = members;
	}

	static AcademyInitialNativeLane072 read(Path initial, String initialPin, String acceptedIndex) throws IOException
	{
		final var source = manifest(initial, initialPin, AcademyInitialCurriculum072.SCHEMA);
		final String environment = field(source, "environment");
		final String compiler = field(source, "compiler");
		final String sourceWave = field(source, "sourceWave");
		require(acceptedIndex.equals(field(source, "index"))
			&& field(source, "scope").equals(AcademyProgram070.DRIVER_COUNT + "\t310397\t8711")
			&& field(source, "verifiedRows").equals("0") && pin(compiler) && pin(sourceWave)
			&& environment.matches("[a-f0-9]{64}(\\t[a-f0-9]{64}){2}"),
			"initial work on the exact accepted boundary and environment");
		final var units = new HashSet<String>();
		try (var in = reader(table(initial, source, "initial-units.tsv")))
		{
			header(in, AcademyInitialCurriculum072.UNIT_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] fields = line.split("\t", -1);
				require(fields.length == AcademyInitialCurriculum072.UNIT_COLUMNS.length && pin(fields[0]), "sealed proof unit");
				units.add(fields[0]);
			}
		}
		final var blind = originalBlind(table(initial, source, "original-blind.tsv"));
		final var members = new HashMap<String, Member>();
		try (var in = reader(table(initial, source, "initial-members.tsv.gz")))
		{
			header(in, MEMBERS);
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				require(f.length == MEMBERS.length && f[7].equals("NONE") && pin(f[1]), "non-promoting initial membership");
				final Route route = route(f[2], f[3]);
				final boolean linked = route == Route.FAMILY || route == Route.RETAINED;
				require(linked ? !f[6].isEmpty() && units.containsAll(List.of(f[6].split(",", -1))) : f[6].isEmpty(),
					"every projected member has its declared proof obligations");
				require((route == Route.ORIGINAL_BLIND) == blind.contains(f[0]), "independent holdout remains in its native route");
				require(members.putIfAbsent(f[0], new Member(f[1], route)) == null, "one scheduling decision per original ID");
			}
		}
		require(members.size() == AcademyProgram070.DRIVER_COUNT, "complete initial native and family partition");
		return new AcademyInitialNativeLane072(acceptedIndex, acceptedIndex, initialPin, environment, compiler, sourceWave, Map.copyOf(members));
	}

	private AcademyInitialNativeLane072 successor(String accepted) throws IOException
	{
		require(pin(accepted) && !accepted.equals(index) && recipeIndex.equals(index), "one pinned continuation of a frozen family catalogue");
		return new AcademyInitialNativeLane072(accepted, recipeIndex, initial, environment, compiler, sourceWave, members);
	}

	String recipeIndex() { return recipeIndex; }

	private static boolean pin(String value) { return value.matches("[a-f0-9]{64}"); }

	/** This attachment is optional for prior releases. Only the signed release plan can select it. */
	static Prepared approved(Path program, String admission, String expectedIndex) throws IOException
	{
		require(pin(admission), "release plan SHA for the native lane");
		final Path bank = AcademyCampaign.plain(program.resolve("admissions"));
		final String plan = PhantomCombatTrainingCampaign.read(AcademyCampaign.plain(bank.resolve(admission + ".plan.tsv")), 4 * 1024 * 1024);
		require(PhantomCombatScenarioGenerator.digest(plan).equals(admission), "exact release plan for the native lane");
		final String prefix = "fileSha256\t" + ATTACHMENT + "\t";
		final var declarations = plan.lines().filter(line -> line.startsWith(prefix)).toList();
		if (declarations.isEmpty()) { return null; }
		require(declarations.size() == 1 && AcademyReleaseModelPlan.isFactorized(plan), "one factorized native lane attachment");
		final String attachment = declarations.getFirst().substring(prefix.length());
		final Path directory = AcademyCampaign.plain(bank.resolve(admission));
		final Path file = AcademyCampaign.plain(directory.resolve(ATTACHMENT));
		final String body = PhantomCombatTrainingCampaign.read(file, 1024);
		require(pin(attachment) && PhantomCombatScenarioGenerator.digest(body).equals(attachment), "exact approved native lane attachment");
		final String[] item = body.split("\t", -1);
		require(item.length == 4 && item[0].equals(ADMISSION) && pin(item[1]) && pin(item[2])
			&& item[3].matches("[a-f0-9]{64}\n") && (expectedIndex == null || expectedIndex.equals(item[1])),
			"accepted source index, initial curriculum and native frontier metadata");
		final Path output = AcademyCampaign.plain(directory.resolve("initial-native-lane"));
		final Path summary = AcademyCampaign.plain(output.resolve("summary.tsv"));
		final String projection = PhantomCombatTrainingCampaign.read(summary, 8192);
		final var metadata = projection.lines().toList();
		final boolean continuation = metadata.stream().anyMatch(line -> line.startsWith("recipeIndex\t"));
		final String origin = continuation ? field(metadata, "recipeIndex") : item[1];
		final var original = read(directory.resolve("initial-curriculum"), item[2], origin);
		final var lane = continuation ? original.successor(item[1]) : original;
		if (continuation)
		{
			require(origin.equals(digest(AcademyCampaign.plain(output.resolve("family-origin/index.tsv"))))
				&& field(metadata, "successorWork").equals(digest(AcademyCampaign.plain(directory.resolve("initial-work/summary.tsv")))),
				"frozen seed source and priced successor workload");
		}
		final boolean stockProvenance = projection.startsWith(PROVENANCE_SCHEMA + "\t");
		final String schema = stockProvenance ? PROVENANCE_SCHEMA : SCHEMA;
		require(PhantomCombatScenarioGenerator.digest(projection).equals(item[3].strip())
			&& projection.startsWith(String.join("\t", schema, lane.index, lane.initial, "NO_COURSE_CREDIT") + "\n")
			&& field(metadata, "environment").equals(lane.environment),
			"approved native frontier for the same initial curriculum");
		if (stockProvenance)
		{
			AcademyInitialStockObligations072.verify(table(output, metadata, AcademyInitialStockObligations072.FILE),
				lane.recipeIndex, lane.initial, lane.sourceWave, lane.stockMembers());
		}
		final var shards = new TreeMap<Integer, String>();
		try (var in = reader(table(output, metadata, "shards.tsv")))
		{
			header(in, "shard", "slotCatalogue", "frontier", "frontierSha256", "openNativeObjectives");
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				require(f.length == 5 && f[0].matches("0|[1-9][0-9]{0,3}") && pin(f[1])
					&& f[2].equals("shard-" + f[0] + ".tsv.gz") && pin(f[3]) && f[4].matches("[1-9][0-9]{0,4}"),
					"exact projected native shard");
				require(digest(AcademyCampaign.plain(output.resolve(f[2]))).equals(f[3]), "exact native scheduler input");
				require(shards.putIfAbsent(Integer.parseInt(f[0]), f[1]) == null, "unique projected native shard");
			}
		}
		final String[] counts = field(metadata, "nativeShards").split("\t", -1);
		require(counts.length == 2 && counts[0].equals(Integer.toString(shards.size())), "complete projected native shard list");
		return new Prepared(lane, Map.copyOf(shards), admission, attachment, null);
	}

	static String snapshot(Path catalogue) throws IOException
	{
		final Path path = catalogue.resolve(ATTACHMENT);
		return Files.notExists(path, NOFOLLOW_LINKS) ? null
			: CombatTrainingCourseLedger.checked(PhantomCombatTrainingCampaign.read(AcademyCampaign.plain(path), 1024));
	}

	static Prepared historical(Path program, String snapshot) throws IOException
	{
		if (snapshot == null) { return null; }
		// The final field is a pass pin. Keep the original terminator for the canonical comparison below.
		final String[] fields = snapshot.stripTrailing().split("\t", -1);
		final boolean group = fields.length == 4 && fields[0].equals(GROUP_SEGMENT);
		require((group || fields.length == 3 && fields[0].equals(SEGMENT)) && pin(fields[1]), "native lane frozen in the historical segment");
		var prepared = approved(program, fields[1], null);
		if (group && prepared != null) { prepared = prepared.groupPass(AcademyGroupPass072.read(program, fields[3])); }
		require(prepared != null && prepared.segment().equals(snapshot), "replay requires the exact admitted native lane");
		return prepared;
	}

	private static Set<String> originalBlind(Path table) throws IOException
	{
		final var ids = new HashSet<String>();
		try (var in = reader(table))
		{
			header(in, BLIND);
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				require(f.length == BLIND.length, "original holdout columns");
				final var objective = AcademyObjectivePlan.decode(f[0]);
				require(!objective.component() && objective.fixturePin().equals(f[1]) && !objective.blindFixturePin().isEmpty()
					&& objective.blindFixturePin().equals(f[2]) && ids.add(f[0]), "exact original FIT and BLIND fixtures");
			}
		}
		require(ids.size() == AcademyProgram070.HOLDOUT_COUNT, "all original independent holdouts");
		return Set.copyOf(ids);
	}

	private static Route route(String legacy, String initial) throws IOException
	{
		return switch (initial)
		{
			case "ORIGINAL_BLIND" -> legacy.equals("INDEPENDENT_BLIND") ? Route.ORIGINAL_BLIND : invalid();
			case "PINNED_STOCK_RULE" -> legacy.equals("STOCK_COMPLETE") ? Route.STOCK : invalid();
			case "ACCEPTED_BOUNDARY" -> legacy.equals("ACCEPTED_BOUNDARY") ? Route.ACCEPTED : invalid();
			case "MECHANICAL_PROGRAM", "TACTICAL_POLICY", "STOCK_PREPARATION_REFUSAL" -> switch (legacy)
			{
				case "PRESERVE_NATIVE_HISTORY" -> Route.RETAINED;
				case "EXACT_NATIVE", "SHARED_DISCOVERY", "COHORT_CANDIDATE" -> Route.FAMILY;
				default -> invalid();
			};
			default -> invalid();
		};
	}

	private static Route invalid() throws IOException
	{
		throw new IOException("ACADEMY_INITIAL_NATIVE_LANE_ROUTE");
	}

	AcademyCurriculumObjectives.Plan schedule(AcademyProgram070.CandidateSlice slice,
		Map<String, AcademyContinuation.State> pending, int window) throws IOException
	{
		final var deferred = new HashSet<String>();
		final var history = new HashSet<String>();
		for (String id : slice.trials().keySet()) { history.add(AcademyProgram070.driver(id)); }
		for (String id : slice.target().drivers())
		{
			final var member = member(id);
			require(slice.target().fixtures().containsKey(member.fixture()), "same original fixture in the native catalogue");
			if (member.route() == Route.STOCK || member.route() == Route.FAMILY) { deferred.add(id); }
			if (member.route() == Route.RETAINED || member.route() == Route.ACCEPTED)
			{ require(history.contains(id), "a retained or accepted route has exact native history"); }
		}
		final var result = AcademyProgram070.nativeFrontier(slice.target(), slice.trials(), pending, deferred, window);
		for (String eligible : result.eligible())
		{
			final String id = AcademyProgram070.driver(eligible);
			require(history.contains(id) || member(id).route() == Route.ORIGINAL_BLIND, "no fresh discovery in the old scheduler");
		}
		return result;
	}

	private Member member(String id) throws IOException
	{
		final var member = members.get(id);
		require(member != null && AcademyObjectivePlan.decode(id).fixturePin().equals(member.fixture()),
			"same original ID and fixture in the complete programme");
		return member;
	}

	private Map<String, String> stockMembers()
	{
		final var stock = new HashMap<String, String>();
		members.forEach((id, member) -> { if (member.route() == Route.STOCK) { stock.put(id, member.fixture()); } });
		return stock;
	}

	boolean originalHoldout(String id) throws IOException { return member(id).route() == Route.ORIGINAL_BLIND; }

	boolean matchesFamilyInputs(String plan, String acceptedIndex, String engine, String trainer)
	{
		return initial.equals(plan) && index.equals(acceptedIndex) && environment.startsWith(engine + "\t") && compiler.equals(trainer);
	}

	public static void main(String[] args) throws Exception
	{
		if (args.length > 0 && args[0].equals("--price-successor"))
		{
			AcademyInitialReleaseWork072.price(args);
			return;
		}
		if (args.length > 0 && args[0].equals("--stage-successor"))
		{
			AcademyInitialReleaseWork072.stage(args);
			return;
		}
		if (args.length > 0 && args[0].equals("--project-successor"))
		{
			try { AcademyInitialReleaseWork072.project(args); }
			finally { ThreadPool.shutdown(); }
			return;
		}
		if (args.length == 6 && args[0].equals("--inspect-family-admission"))
		{
			inspectFamilyAdmission(args);
			return;
		}
		if (args.length == 6 && args[0].equals("--inspect-admission") || args.length == 7 && args[0].equals("--inspect-successor"))
		{
			inspectAdmission(args);
			return;
		}
		require((args.length == 6 || args.length == 9) && Boolean.getBoolean("phantom.academy.standalone")
			&& !Boolean.getBoolean("phantom.academy.live") && args[5].matches("[a-z][a-z0-9-]{0,39}"),
			"<owned run> <initial plan> <plan SHA> <programme> <accepted index SHA> <new output> [<source wave> <stock frontier> <passive evidence>]");
		final var root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final var source = AcademyCampaign.plain(Path.of(args[1]));
		require(source.startsWith(root) && !source.equals(root), "owned initial curriculum");
		final var lane = read(source, args[2], args[4]);
		try
		{
			lane.loadStock(root);
			final var stock = args.length == 9 ? AcademyInitialStockObligations072.readOrigins(root,
				manifest(source, lane.initial, AcademyInitialCurriculum072.SCHEMA), lane.initial, java.util.Arrays.copyOfRange(args, 6, 9),
				lane.stockMembers()) : null;
			lane.export(AcademyCampaign.plain(Path.of(args[3])), root.resolve(args[5]), stock);
			StockCombatTrainingCapture.requireDatabaseFree();
		}
		finally { ThreadPool.shutdown(); }
	}

	private static void inspectFamilyAdmission(String[] args) throws IOException
	{
		require(Boolean.getBoolean("phantom.academy.standalone") && !Boolean.getBoolean("phantom.academy.live"),
			"standalone family admission inspection");
		final var root = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
		final var staged = AcademyCampaign.plain(Path.of(args[2]));
		final var versions = AcademyCampaign.plain(Path.of(args[5]));
		require(staged.startsWith(root) && !staged.equals(root) && versions.startsWith(staged) && !versions.equals(staged),
			"owned family admission fixture and versions");
		final var prepared = approved(staged, args[3], args[4]);
		final Path bank = AcademyCampaign.plain(staged.resolve("admissions"));
		final String summary = PhantomCombatTrainingCampaign.read(AcademyCampaign.plain(bank.resolve(args[3] + ".plan.tsv")), 64 * 1024);
		final String family = AcademyReleaseAdmission.family(bank.resolve(args[3]), summary, prepared, versions);
		require(prepared != null && family != null, "paired family and active native schedule");
		try
		{
			AcademyReleaseAdmission.requireFamilyComplete(staged, staged, args[3], family);
			throw new AssertionError("an incomplete family fixture admitted native continuation");
		}
		catch (IOException refused) { require(refused.getMessage().equals("ACADEMY_RELEASE_FAMILY_TERMINAL_REQUIRED"), "missing family barrier"); }
		System.out.println(family);
		System.out.println("ACADEMY_RELEASE_FAMILY_ADMISSION_CHECK_OK nativeStartRequiresTerminal=true");
	}

	private static void inspectAdmission(String[] args) throws Exception
	{
		require(Boolean.getBoolean("phantom.academy.standalone") && !Boolean.getBoolean("phantom.academy.live"),
			"standalone native lane admission inspection");
		final var root = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
		final var staged = AcademyCampaign.plain(Path.of(args[2]));
		final boolean successor = args[0].equals("--inspect-successor");
		final Path projected = AcademyCampaign.plain(Path.of(args[4]));
		if (successor)
		{
			require(!staged.equals(root) && AcademyFactorizedPlan.ownedRun(staged).getParent().equals(root.getParent())
				&& projected.endsWith(Path.of("release-partial", "projection"))
				&& AcademyFactorizedPlan.ownedRun(projected.getParent().getParent()).getParent().equals(root.getParent()),
				"independent owned successor plan and projection");
		}
		else { require(staged.startsWith(root) && !staged.equals(root), "owned native lane admission fixture"); }
		final var prepared = approved(staged, args[3], args[5]);
		require(prepared != null, "admitted native lane fixture");
		if (successor)
		{
			final var bank = staged.resolve("admissions");
			final var body = PhantomCombatTrainingCampaign.read(AcademyCampaign.plain(bank.resolve(args[3] + ".plan.tsv")), 65536);
			final String source = digest(projected.resolve("predecessor-index.tsv"));
			final Path worker = AcademyCampaign.owned(Path.of(args[6]));
			final var replay = AcademyProgram070.requireCurriculumSuccessor(worker, projected, source, args[5]);
			final String stock = AcademyCampaign.Manifest.parse(PhantomCombatTrainingCampaign.read(
				AcademyCampaign.plain(worker.resolve("academy-campaign-" + replay.segment()).resolve("manifest.tsv")), AcademyCampaign.MANIFEST_LIMIT)).stockPin();
			final var model = AcademyReleaseModelPlan.inspect(bank.resolve(args[3]), body, args[3], stock, args[5]);
			require(model.bounds() == null && model.reservations() != null, "separate initial work from unbounded time to qualification");
			final var family = AcademyReleaseAdmission.family(bank.resolve(args[3]), body, prepared, staged.resolve("versions"));
			require(family != null && !prepared.lane().recipeIndex.equals(args[5])
				&& prepared.lane().recipeIndex.equals(digest(projected.resolve("predecessor-index.tsv"))), "successor family seed and native index");
			try
			{
				AcademyReleaseAdmission.requireFamilyComplete(root, staged, args[3], family);
				throw new AssertionError("unexecuted family work enabled the native continuation");
			}
			catch (IOException refused) { require(refused.getMessage().equals("ACADEMY_RELEASE_FAMILY_TERMINAL_REQUIRED"), "missing family terminal"); }
			System.out.println("ACADEMY_SUCCESSOR_PREVIEW_ONLY familyTerminalRequired=true");
			final Path previous = AcademyProgram070.pinnedTrainer(worker.resolve("versions"), replay.evaluator());
			final var changes = AcademyProgram070.releaseInventory(previous, PhantomSimCompatibility052.strictLoadedJar(AcademyCampaign.class));
			final String inventory = String.join("\n", changes) + "\n";
			final String trainer = AcademyCampaign.trainerPin();
			AcademyCourseStorage.seal(staged.resolve("review-" + trainer + ".txt"), inventory, 256 * 1024);
			System.out.printf("ACADEMY_SUCCESSOR_REVIEW trainer=%s changed=%d inventory=%s approved=false%n", trainer, changes.size(),
				PhantomCombatScenarioGenerator.digest(inventory));
		}
		final var replayed = historical(staged, prepared.segment());
		require(replayed != null && prepared.segment().equals(replayed.segment()) && prepared.shards().equals(replayed.shards()),
			"historical segment reopens the same admitted shard list");
		try
		{
			prepared.lane().loadStock(root);
			final int shard = AcademyProgram070.inspectInitialNativeSelection(projected, args[5], prepared);
			StockCombatTrainingCapture.requireDatabaseFree();
			System.out.printf("ACADEMY_INITIAL_NATIVE_LANE_SELECTION_OK shard=%d nativeShards=%d index=%s%n", shard, prepared.shards().size(), args[5]);
		}
		finally { ThreadPool.shutdown(); }
	}

	private void loadStock(Path root) throws Exception
	{
		final var stock = AcademyCampaign.plain(Path.of("."));
		require(stock.startsWith(root) && !stock.equals(root) && environment.startsWith(AcademyKnowledge.enginePin()
			+ "\t" + AcademyKnowledge.stockPin(stock, true) + "\t"), "exact isolated stock decoder for the compiled inputs");
		AcademyCampaign.loadCatalogueStock(stock, true);
	}

	void exportSuccessor(Path root, Path program, String accepted, Path output, String work, List<String> source, String[] origins) throws Exception
	{
		loadStock(root);
		final var stock = AcademyInitialStockObligations072.readOrigins(root, source, initial, origins, stockMembers());
		successor(accepted).export(program, output, stock, work);
	}

	private void export(Path program, Path output, AcademyInitialStockObligations072 stock) throws IOException
	{
		export(program, output, stock, null);
	}

	private void export(Path program, Path output, AcademyInitialStockObligations072 stock, String work) throws IOException
	{
		final var catalogue = AcademyProgram070.candidateCatalogue(program, index);
		final var seen = new HashSet<String>();
		long before = 0, after = 0;
		int ready = 0;
		final String schema = stock == null ? SCHEMA : PROVENANCE_SCHEMA;
		Files.createDirectory(output);
		if (work != null)
		{
			final Path source = AcademyCampaign.plain(program.resolve("predecessor-index.tsv"));
			require(pin(work) && recipeIndex.equals(digest(source)), "exact seed source from the projected predecessor");
			Files.copy(source, Files.createDirectory(output.resolve("family-origin")).resolve("index.tsv"));
		}
		try (var out = writer(output.resolve("native-lanes.tsv")); var shards = writer(output.resolve("shards.tsv")))
		{
			row(out, schema, index, initial, "SCHEDULING_ONLY", "NO_COURSE_CREDIT");
			row(out, "shard", "slotCatalogue", "priority", "nativeObjective", "nativeRoute");
			row(shards, "shard", "slotCatalogue", "frontier", "frontierSha256", "openNativeObjectives");
			for (int shard = 0; shard < catalogue.size(); shard++)
			{
				final var slice = catalogue.slice(shard);
				for (String id : slice.target().drivers()) { require(seen.add(id), "duplicate original driver across shards"); }
				final var pending = new TreeMap<String, AcademyContinuation.State>();
				slice.trials().forEach((id, trial) -> { if (trial.active() != null) { pending.put(id, trial.active()); } });
				final var control = AcademyProgram070.nativeFrontier(slice.target(), slice.trials(), pending, Set.of(), 0);
				final var result = schedule(slice, pending, Integer.MAX_VALUE);
				require(control.eligible().containsAll(result.eligible()) && result.eligible().containsAll(pending.keySet()),
					"the native lane retains historical continuations and admits no new native work");
				before += control.eligible().size();
				after += result.eligible().size();
				if (!result.eligible().isEmpty())
				{
					ready++;
					final var frontier = output.resolve("shard-" + shard + ".tsv.gz");
					result.write(frontier);
					final var loaded = AcademyCurriculumObjectives.readFrontier(frontier);
					require(loaded.open().equals(result.eligible()), "the existing native scheduler reads the same ordered frontier");
					row(shards, shard, slice.catalogue(), frontier.getFileName(), digest(frontier), result.eligible().size());
				}
				for (int i = 0; i < result.eligible().size(); i++)
				{
					final String objective = result.eligible().get(i);
					row(out, shard, slice.catalogue(), i + 1, objective, member(AcademyProgram070.driver(objective)).route() == Route.ORIGINAL_BLIND
						? Route.ORIGINAL_BLIND : Route.RETAINED);
				}
			}
		}
		require(seen.equals(members.keySet()) && index.equals(digest(AcademyCampaign.plain(program.resolve("index.tsv")))),
			"full exact catalogue and unchanged accepted index");
		final Path obligations = output.resolve(AcademyInitialStockObligations072.FILE);
		if (stock != null)
		{
			stock.write(obligations);
			AcademyInitialStockObligations072.verify(obligations, recipeIndex, initial, sourceWave, stockMembers());
		}
		try (var out = writer(output.resolve("summary.tsv")))
		{
			row(out, schema, index, initial, "NO_COURSE_CREDIT");
			row(out, "environment", environment);
			row(out, "decoderTrainer", AcademyCampaign.trainerPin());
			if (work != null)
			{
				row(out, "recipeIndex", recipeIndex);
				row(out, "successorWork", work);
			}
			row(out, "driverCount", members.size());
			row(out, "originalBlind", AcademyProgram070.HOLDOUT_COUNT);
			row(out, "eligibleNativeLegacyAndInitial", before, after);
			row(out, "nativeShards", ready, catalogue.size());
			row(out, "fileSha256", "native-lanes.tsv", digest(output.resolve("native-lanes.tsv")));
			row(out, "fileSha256", "shards.tsv", digest(output.resolve("shards.tsv")));
			if (stock != null) { row(out, "fileSha256", AcademyInitialStockObligations072.FILE, digest(obligations)); }
		}
		AcademyCourseStorage.seal(output.resolve(ATTACHMENT),
			String.join("\t", ADMISSION, index, initial, digest(output.resolve("summary.tsv"))) + "\n", 1024);
		System.out.printf("ACADEMY_INITIAL_NATIVE_LANE drivers=%d legacy=%d native=%d shards=%d%n", members.size(), before, after, ready);
	}
}
