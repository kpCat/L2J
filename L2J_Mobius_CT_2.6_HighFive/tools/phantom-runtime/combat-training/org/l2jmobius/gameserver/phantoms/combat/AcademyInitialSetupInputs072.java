package org.l2jmobius.gameserver.phantoms.combat;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.digest;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.header;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.reader;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.require;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.row;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.table;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.writer;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.field;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.manifest;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.StringWriter;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Execution;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Stage;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Replace duplicate native requests for declarations already determined by a sealed recipe. */
public final class AcademyInitialSetupInputs072
{
	static final String CONTRACT = "ACADEMY_STOCK_SETUP_INPUTS/1";
	static final String PROOFS = "setup-input-facts.tsv";
	private static final String ORDERS = "initial-orders.tsv";
	static final String REDUCTIONS = "setup-input-substitutions.tsv";
	private static final String[] PROOF_COLUMNS = { "unit", "declaredInput", "sourceDrivers", "nativeCondition", "evidence" };
	private static final String BLIND = "original-blind.tsv";
	private static final String SETUP = "setup/";
	private static final String DISPATCH = "dispatch/";

	private record Member(String fixture, String dispatch, List<String> inputs) { }
	private record Work(long arms, long removed, long seconds, Map<Stage, Integer> stages) { }

	public static void main(String[] args) throws Exception
	{
		require(args.length == 7 && args[6].matches("[a-z][a-z0-9-]{0,39}")
			&& Boolean.getBoolean("phantom.academy.standalone") && !Boolean.getBoolean("phantom.academy.live"),
			"<owned run> <base plan> <plan SHA> <reduced agenda> <agenda SHA> <programme> <new output>");
		DatabaseFactory.disableForProcess();
		try { run(args); }
		finally { ThreadPool.shutdown(); }
	}

	private static void run(String[] args) throws Exception
	{
		final var root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final var plan = AcademyCampaign.plain(Path.of(args[1]));
		final var agenda = AcademyCampaign.plain(Path.of(args[3]));
		final var program = AcademyCampaign.plain(Path.of(args[5]));
		final var game = AcademyCampaign.plain(Path.of("."));
		final var output = root.resolve(args[6]);
		require(plan.startsWith(root) && agenda.startsWith(root) && game.startsWith(root) && !root.equals(game)
			&& Files.notExists(output, NOFOLLOW_LINKS), "new stock input proof over owned agendas");
		final var initial = manifest(plan, args[2], AcademyInitialCurriculum072.SCHEMA);
		final var before = manifest(agenda, args[4], AcademyInitialNativeReduction072.SCHEMA);
		final var environment = field(initial, "environment").split("\t", -1);
		final String index = field(initial, "index");
		final String[] base = field(before, "base").split("\t", 4);
		require(base.length == 4 && base[0].equals(args[2]) && base[2].equals(index) && base[3].equals(field(initial, "environment"))
			&& environment.length == 3 && environment[0].equals(AcademyKnowledge.enginePin())
			&& environment[1].equals(AcademyKnowledge.stockPin(game, true)) && field(before, "newCourseReceipts").equals("0")
			&& field(before, "scope").equals(field(initial, "scope")),
			"exact stock engine, base plan and parent reduction");
		try (var channel = FileChannel.open(root.resolve("initial-fit.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE, NOFOLLOW_LINKS);
			var lease = AcademyReleaseLineage.exclusive(channel))
		{
			AcademyCampaign.loadCatalogueStock(game, true);
			final var contracts = AcademyInitialNativeReduction072.units(plan, initial, "APPLICABILITY");
			final var blind = table(plan, initial, BLIND);
			require(field(before, "independentOriginalBlind").equals(AcademyProgram070.HOLDOUT_COUNT + "\t" + digest(blind)),
				"parent reduction preserves the exact original blind inputs");
			final var protectedFixtures = blindFixtures(blind);
			final var members = readMembers(table(plan, initial, "initial-members.tsv.gz"), contracts, protectedFixtures);
			final var counts = prove(program, index, members, contracts);
			final var issued = new HashSet<>(AcademyInitialEvidence072.issued(root).keySet());
			issued.addAll(protectedFixtures);
			final var recipes = AcademyInitialCurriculumFit072.readRecipeBook(table(plan, initial, AcademyInitialCurriculumFit072.RECIPES));
			Files.createDirectory(output);
			final var work = filter(table(agenda, before, ORDERS), output, contracts, counts.keySet(), recipes, issued);
			try (var out = writer(output.resolve(PROOFS)))
			{
				row(out, (Object[]) PROOF_COLUMNS);
				for (var count : counts.entrySet())
				{ row(out, count.getKey(), contracts.get(count.getKey()), count.getValue(), "MEMBER_DISPATCH_REMAINS_REQUIRED", CONTRACT); }
			}
			require(digest(program.resolve("index.tsv")).equals(index), "programme boundary stayed fixed");
			StockCombatTrainingCapture.requireDatabaseFree();
			seal(output, before, args[4], work, members.size(), counts.size());
		}
	}

	static boolean declares(Path path, String unit) throws IOException
	{
		try (var in = reader(path))
		{
			header(in, PROOF_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == PROOF_COLUMNS.length && f[1].startsWith(SETUP) && f[4].equals(CONTRACT),
					"stock input facts have separate native dispatch dependencies");
				if (f[0].equals(unit)) { return true; }
			}
		}
		return false;
	}

	private static Set<String> blindFixtures(Path path) throws IOException
	{
		final var protectedPins = new HashSet<String>();
		try (var in = reader(path))
		{
			header(in, "driver", "fitFixture", "blindFixture", "jobsPerStage");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 4 && protectedPins.add(f[1]) && protectedPins.add(f[2]), "distinct protected fixtures");
			}
		}
		require(protectedPins.size() == 2 * AcademyProgram070.HOLDOUT_COUNT, "every original blind and its reference are protected");
		return protectedPins;
	}

	private static Map<String, Member> readMembers(Path path, Map<String, String> contracts, Set<String> protectedFixtures) throws IOException
	{
		final var members = new HashMap<String, Member>();
		int total = 0;
		try (var in = reader(path))
		{
			header(in, "driver", "fixture", "legacyWork", "initialWork", "modelRules", "stockRanks", "proofUnits", "courseCredit");
			for (String line; (line = in.readLine()) != null; total++)
			{
				final var f = line.split("\t", -1);
				require(f.length == 8 && f[7].equals("NONE"), "full uncredited initial programme");
				final var inputs = new ArrayList<String>();
				String dispatch = "";
				for (String id : f[6].split(","))
				{
					final String contract = contracts.get(id);
					if (contract == null) { continue; }
					if (contract.startsWith(SETUP)) { inputs.add(id); }
					if (contract.startsWith(DISPATCH))
					{
						require(dispatch.isEmpty(), "unique dispatch dependency");
						dispatch = id;
					}
				}
				if (inputs.isEmpty()) { continue; }
				require(!dispatch.isEmpty() && f[3].equals("MECHANICAL_PROGRAM") && !protectedFixtures.contains(f[1])
					&& members.putIfAbsent(f[0], new Member(f[1], dispatch, List.copyOf(inputs))) == null,
					"each stock declaration preserves the native dispatch dependency");
			}
		}
		require(total == AcademyProgram070.DRIVER_COUNT && !members.isEmpty(), "full original scope and bounded setup members");
		return members;
	}

	private static Map<String, Integer> prove(Path program, String index, Map<String, Member> members, Map<String, String> contracts)
		throws IOException
	{
		final var checked = new HashSet<String>();
		final var counts = new TreeMap<String, Integer>();
		final var baseline = AcademyProgram070.visitDriverRecipes(program, objective -> members.containsKey(objective.id()), (objective, recipe) ->
		{
			final var member = members.get(objective.id());
			if (member == null) { return; }
			require(recipe != null && !recipe.holdout() && objective.blindFixturePin().isEmpty()
				&& Job.fixturePin(recipe).equals(member.fixture()) && objective.matchesFixture(recipe) && checked.add(objective.id()),
				"declaration proof uses the original primary only");
			final var facts = AcademyInitialCurriculum072.recipeInputFacts(recipe);
			final String prefix = SETUP + objective.domain() + "/";
			require(contracts.get(member.dispatch()).startsWith(DISPATCH + objective.domain() + "/"), "same native dispatch domain");
			for (String unit : member.inputs())
			{
				final String declaration = contracts.get(unit);
				require(declaration.startsWith(prefix) && facts.contains(declaration.substring(prefix.length())),
					"declaration must be computed from the exact recipe");
				counts.merge(unit, 1, Integer::sum);
			}
		});
		require(baseline.index().equals(index) && checked.size() == members.size(), "complete pinned setup dependency proof");
		return counts;
	}

	private static Work filter(Path parent, Path output, Map<String, String> contracts, Set<String> proven,
		Map<String, AcademyInitialCurriculumFit072.RecipeEntry> recipes, Set<String> issued) throws IOException
	{
		long arms = 0, removed = 0, seconds = 0;
		final var stages = new EnumMap<Stage, Integer>(Stage.class);
		try (var in = reader(parent); var out = writer(output.resolve(ORDERS)); var cuts = writer(output.resolve(REDUCTIONS)))
		{
			require(AcademyInitialCurriculum072.ORDERS.equals(in.readLine()), "parent native agenda schema");
			out.write(AcademyInitialCurriculum072.ORDERS);
			out.newLine();
			row(cuts, "stage", "driver", "fixture", "seed", "setupUnits", "evidence");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 9, "parent native order columns");
				final var execution = Execution.valueOf(f[1]);
				final var stage = Stage.valueOf(f[0]);
				require(Integer.parseInt(f[6]) == execution.arms(), "exact parent physical arms");
				arms += execution.arms();
				final var units = List.of(f[8].split(","));
				if (execution != Execution.PRIMITIVE || !f[4].equals("0") || issued.contains(f[3]) || !proven.containsAll(units))
				{ out.write(line); out.newLine(); continue; }
				final var bound = recipes.get(f[2]);
				final var objective = AcademyObjectivePlan.decode(f[2]);
				require(bound != null && bound.stage() == stage && bound.executions().contains(execution), "same reserved setup recipe");
				final var recipe = bound.originalRecipe();
				require(objective.blindFixturePin().isEmpty() && objective.matchesFixture(recipe) && f[3].equals(Job.fixturePin(recipe))
					&& f[3].equals(objective.fixturePin()), "exact unissued setup reservation");
				final var facts = AcademyInitialCurriculum072.recipeInputFacts(recipe);
				final String prefix = SETUP + objective.domain() + "/";
				require(units.stream().map(contracts::get).allMatch(c -> c.startsWith(prefix) && facts.contains(c.substring(prefix.length()))),
					"reproduce every declared input of the retired setup-only arm");
				removed++;
				seconds += Integer.parseInt(f[7]);
				stages.merge(stage, 1, Integer::sum);
				row(cuts, stage, f[2], f[3], f[5], f[8], CONTRACT);
			}
		}
		return new Work(arms, removed, seconds, stages);
	}

	private static void seal(Path output, List<String> before, String parentPin, Work work, int members, int units) throws IOException
	{
		final var old = field(before, "wholeNativeJobsBeforeDisplacedAfter").split("\t", -1);
		final var range = field(before, "conditionalRemainingIncludingRetainedHistory").split("\t", -1);
		require(work.arms() == Long.parseLong(old[2]) && Long.parseLong(old[0]) - Long.parseLong(old[1]) == work.arms(),
			"exact parent physical arm count");
		final var summary = new StringWriter();
		try (var out = new BufferedWriter(summary))
		{
			row(out, AcademyInitialNativeReduction072.SCHEMA);
			row(out, "base", field(before, "base"));
			row(out, "parentReduction", parentPin, CONTRACT);
			for (String key : List.of("scope", "acceptedActualClosures", "independentOriginalBlind", "modelInputsToEvaluate",
				"qualifiedFullCourseEta", "rateAssumption")) { row(out, key, field(before, key)); }
			row(out, "reductionReader", AcademyCampaign.trainerPin());
			row(out, "wholeNativeJobsBeforeDisplacedAfter", old[0], Long.parseLong(old[1]) + work.removed(), work.arms() - work.removed());
			row(out, "additionalWholeNativeJobsBeforeDisplacedAfter", work.arms(), work.removed(), work.arms() - work.removed());
			row(out, "conditionalRemainingIncludingRetainedHistory", Long.parseLong(range[0]) - work.removed(), Long.parseLong(range[1]) - work.removed());
			row(out, "stockSetupInputMembersAndUnits", members, units, "RECIPE_DECLARATIONS_ONLY_NATIVE_GUARDS_RETAINED");
			row(out, "removedSceneSeconds", work.seconds());
			for (Stage stage : Stage.values()) { row(out, "removedSetupArms", stage, work.stages().getOrDefault(stage, 0)); }
			row(out, "newCourseReceipts", 0);
			for (String file : List.of(ORDERS, REDUCTIONS, PROOFS)) { row(out, "fileSha256", file, digest(output.resolve(file))); }
		}
		AcademyCourseStorage.seal(output.resolve("summary.tsv"), summary.toString(), 64 * 1024);
	}

	private AcademyInitialSetupInputs072() { }
}
