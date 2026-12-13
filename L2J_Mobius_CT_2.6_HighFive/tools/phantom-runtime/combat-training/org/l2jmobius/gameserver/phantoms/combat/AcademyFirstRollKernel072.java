package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.*;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.field;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.manifest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.data.xml.HitConditionBonusData;
import org.l2jmobius.gameserver.data.xml.HitConditionBonusData.Side;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicCalibration072.Gate;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicCalibration072.Roll;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicCalibration072.Stage;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicHitWork072.Branch;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;
import org.l2jmobius.gameserver.util.LocationUtil;

/** Independent native calls at the ordinary first-roll boundary. No cast, attack or course receipt is produced. */
public final class AcademyFirstRollKernel072
{
	private static final String PLAN = "ACADEMY_STOCK_FIRST_ROLL_CONTROL_PLAN/1";
	private static final String PROOF = "ACADEMY_STOCK_FIRST_ROLL_CONTROL_PROOF/1";
	private static final String INPUTS = "controls.tsv", DRAWS = "draws.tsv";
	private static final String PREFIX = "inherited-draws.tsv";
	private static final int ATTEMPTS = 384, MINIMUM_CONTACT = 48;
	private static final String[] CONTROL_COLUMNS = { "stage", "branch", "domain", "layout", "driver", "fixture" };
	private static final String[] DRAW_COLUMNS = { "stage", "branch", "domain", "fixture", "accuracy", "evasion", "height",
		"night", "side", "criticalThreshold", "attempts", "contacts", "criticals" };
	record Qualified(String plan, String result, String launch, Set<Branch> branches)
	{
		boolean supports(String scope)
		{
			return AcademyRollLawPlan072.candidate(scope) && branches.contains(Branch.valueOf(scope.split("/", 2)[0]));
		}
	}
	private record Coverage(Set<Branch> qualified, int controls) { }
	private record Prefix(Path draws, String plan, String proof, int controls) { }
	private record Control(Stage stage, Branch branch, char domain, boolean party, String driver, String fixture)
	{
		String slot() { return stage + "/" + branch + "/" + domain; }
	}
	private record Draw(double probability, boolean succeeded) implements Roll { }

	public static void main(String[] args) throws Exception
	{
		DatabaseFactory.disableForProcess();
		try
		{
			final boolean prefix = args.length == 11 && args[0].equals("--seal-prefix");
			final boolean extend = args.length == 11 && args[0].equals("--extend-plan");
			require(Boolean.getBoolean("phantom.academy.standalone") && (args.length == 9 || prefix || extend)
				&& args[2].matches("[a-z][a-z0-9-]{0,39}"),
				"<--plan|--native|--seal-prefix|--extend-plan> <owned run> <output> <queue or plan> <SHA> <programme> <geo> <stock launch witness> <SHA>"
				+ " [<owned draw prefix or previous proof> <SHA>]");
			final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
			final Path game = AcademyCampaign.plain(Path.of(".")), geo = AcademyCampaign.plain(Path.of(args[6]));
			require(game.startsWith(root) && geo.startsWith(root) && !root.equals(game) && !root.equals(geo), "owned stock and Geo");
			final Path programme = AcademyCampaign.plain(Path.of(args[5]));
			final String index = digest(AcademyCampaign.plain(programme.resolve("index.tsv")));
			final String engine = AcademyKnowledge.enginePin();
			final String environment = String.join("\t", engine, AcademyKnowledge.stockPin(game, true), AcademyOrdinaryGeometry.fingerprint(geo));
			final var dispatch = AcademyBasicHitWork072.dispatch(engine, true);
			final Path launch = AcademyCampaign.plain(Path.of(args[7]));
			checkLaunch(launch, args[8], index, environment, dispatch);
			final Path input = AcademyCampaign.plain(Path.of(args[3])), output = root.resolve(args[2]);
			switch (args[0])
			{
				case "--plan" ->
				{
					AcademyCampaign.loadCatalogueStock(game, true);
					plan(programme, input, args[4], output, index, environment, dispatch, args[8]);
				}
				case "--native" -> sample(root, programme, input, args[4], output, game, geo, index, environment, dispatch, args[8]);
				case "--extend-plan" ->
				{
					require(extend, "exact previous partial proof");
					AcademyCampaign.loadCatalogueStock(game, true);
					extendPlan(programme, input, args[4], AcademyCampaign.plain(Path.of(args[9])), args[10],
						output, index, environment, dispatch, args[8]);
				}
				case "--seal-prefix" ->
				{
					require(prefix, "owned native draw prefix and exact hash");
					AcademyCampaign.loadCatalogueStock(game, true);
					final Path draws = AcademyCampaign.plain(Path.of(args[9]));
					require(draws.startsWith(root) && digest(draws).equals(args[10]), "pinned native prefix");
					final var order = controls(input, args[4], index, environment, dispatch, args[8]);
					checkPrefix(draws, prefix(input, manifest(input, args[4], PLAN), order));
					final var tested = checkDraws(draws, order);
					require(!tested.qualified().isEmpty(), "at least one entire independent branch in the native prefix");
					Files.createDirectory(output);
					Files.copy(draws, output.resolve(DRAWS));
					require(digest(output.resolve(DRAWS)).equals(args[10]), "native prefix preserved byte for byte");
					seal(output, index, environment, dispatch, args[4], args[8], tested);
				}
				default -> throw new IOException("ACADEMY_FIRST_ROLL_CONTROL_COMMAND");
			}
		}
		finally { ThreadPool.shutdown(); }
	}

	private static void plan(Path programme, Path queue, String pin, Path output, String index, String environment,
		AcademyBasicHitWork072.Dispatch dispatch, String launch) throws IOException
	{
		final var agenda = manifest(queue, pin, "ACADEMY_FACTORIZED_QUEUE/1");
		require(field(agenda, "index").equals(index) && field(agenda, "environment").equals(environment)
			&& field(agenda, "drivers").equals(Integer.toString(AcademyProgram070.DRIVER_COUNT)), "one complete accepted queue");
		final var controls = select(programme, index, Set.of(), Set.of());
		final var order = controls.values().stream().sorted(Comparator.comparing(Control::stage).thenComparing(Control::slot)).toList();
		require(order.size() == Stage.values().length * Branch.values().length * 2, "complete separate phase controls");
		writePlan(output, index, environment, dispatch, pin, launch, order, null);
	}

	private static void extendPlan(Path programme, Path prior, String priorPin, Path result, String resultPin,
		Path output, String index, String environment, AcademyBasicHitWork072.Dispatch dispatch, String launch) throws IOException
	{
		final var order = controls(prior, priorPin, index, environment, dispatch, launch);
		final var previous = manifest(prior, priorPin, PLAN);
		final var proof = manifest(result, resultPin, PROOF);
		final Path draws = table(result, proof, DRAWS);
		final var inherited = prefix(prior, previous, order);
		checkPrefix(draws, inherited);
		final var tested = verifyProof(proof, draws, order, priorPin, launch, index, environment, dispatch);
		require(tested.controls() < order.size(), "only unfinished controls can be replaced");
		final var tail = order.subList(tested.controls(), order.size());
		final var slots = new HashSet<>(tail.stream().map(Control::slot).toList());
		final var used = new HashSet<>(order.stream().map(Control::fixture).toList());
		final var replacements = select(programme, index, slots, used);
		require(replacements.keySet().equals(slots), "distinct replacements for exactly the unfinished controls");
		final var extended = new ArrayList<>(order.subList(0, tested.controls()));
		tail.forEach(c -> extended.add(replacements.get(c.slot())));
		writePlan(output, index, environment, dispatch, field(previous, "sourceQueue"), launch, extended,
			new Prefix(draws, priorPin, resultPin, tested.controls()));
	}

	private static TreeMap<String, Control> select(Path programme, String index, Set<String> slots, Set<String> used) throws IOException
	{
		final var controls = new TreeMap<String, Control>();
		final var holdouts = new HashSet<String>();
		final var accepted = AcademyProgram070.visitDriverRecipes(programme, o -> candidate(o) || !o.blindFixturePin().isEmpty(), (objective, recipe) ->
		{
			if (!objective.blindFixturePin().isEmpty()) { holdouts.add(objective.blindFixturePin()); return; }
			if (recipe == null || recipe.holdout() || !objective.matchesFixture(recipe) || !ordinary(recipe)) { return; }
			final var branch = branch(objective.weaponFamily());
			final var model = controlRecipe(recipe);
			final var launch = AcademyBasicAttackModel.plan(objective, model);
			if (launch.scope() != AcademyBasicAttackModel.Scope.LAUNCH_MODEL || branch(launch.family()) != branch) { return; }
			final String fixture = Job.fixturePin(model);
			if (used.contains(fixture)) { return; }
			final Stage stage = stage(fixture);
			final boolean party = objective.leftSize() != 1 || objective.rightSize() != 1;
			if (party != party(stage, branch, objective.domain())) { return; }
			final var control = new Control(stage, branch, objective.domain(), party, objective.id(), fixture);
			if (!slots.isEmpty() && !slots.contains(control.slot())) { return; }
			controls.merge(control.slot(), control, (a, b) -> a.fixture().compareTo(b.fixture()) <= 0 ? a : b);
		});
		require(index.equals(accepted.index()) && holdouts.size() == AcademyProgram070.HOLDOUT_COUNT
			&& controls.values().stream().noneMatch(c -> holdouts.contains(c.fixture()))
			&& new HashSet<>(controls.values().stream().map(Control::fixture).toList()).size() == controls.size(), "complete separate phase controls");
		return controls;
	}

	private static void writePlan(Path output, String index, String environment, AcademyBasicHitWork072.Dispatch dispatch,
		String pin, String launch, List<Control> order, Prefix prefix) throws IOException
	{
		Files.createDirectory(output);
		try (var out = writer(output.resolve(INPUTS)))
		{
			row(out, (Object[]) CONTROL_COLUMNS);
			for (var c : order)
			{ row(out, c.stage(), c.branch(), c.domain(), c.party() ? "PARTY" : "SOLO", c.driver(), c.fixture()); }
		}
		if (prefix != null) { Files.copy(prefix.draws(), output.resolve(PREFIX)); }
		summary(output, PLAN, index, environment, dispatch, INPUTS, "sourceQueue", pin, launch, null, prefix);
		System.out.printf("ACADEMY_FIRST_ROLL_CONTROLS independentFixtures=%d inherited=%d drawsPerFixture=%d%n",
			order.size(), prefix == null ? 0 : prefix.controls(), ATTEMPTS);
	}

	private static boolean candidate(Objective o)
	{
		return o.ordinal() == -1 && o.selector().isEmpty() && o.blindFixturePin().isEmpty() && !o.fixturePin().isEmpty()
			&& o.distance() > 0 && (o.domain() == 'o' || o.domain() == 'p') && AcademyBasicAttackModel.directDriver(o)
			&& AcademyBasicAttackModel.route(o.weaponFamily()) != AcademyBasicAttackModel.Route.NATIVE_ONLY;
	}

	private static boolean ordinary(Recipe recipe)
	{
		final var s = recipe.setup();
		return s != null && s.equals(new AcademyScenarioSpec(s.left(), s.right(), s.npcs(), "ordinary", s.statuses()))
			&& recipe.loadout().equals("ordinary") && s.left().stream().allMatch(a -> a.beastShots() == null)
			&& s.right().stream().allMatch(a -> a.beastShots() == null);
	}

	private static Recipe controlRecipe(Recipe original)
	{
		final var s = original.setup();
		return new Recipe(original.arena(), original.leftClasses(), original.rightClasses(), original.level(), original.npcCount(),
			original.seed(), original.loadout(), original.durationSeconds(), false, original.fixtureSeed(),
			new AcademyScenarioSpec(s.left(), s.right(), s.npcs()));
	}

	private static Stage stage(String fixture) { return Stage.values()[Integer.parseInt(fixture.substring(0, 2), 16) % Stage.values().length]; }

	private static boolean party(Stage stage, Branch branch, char domain)
	{ return (stage.ordinal() + branch.ordinal() + (domain == 'p' ? 1 : 0)) % 2 != 0; }

	private static Branch branch(WeaponType type) throws IOException
	{ return AcademyBasicHitWork072.branch("o/1x1/" + AcademyBasicAttackModel.route(type) + "/" + type + "/ordinary/STOCK_PRESET"); }

	private static void sample(Path root, Path programme, Path plan, String pin, Path output, Path game, Path geo, String index,
		String environment, AcademyBasicHitWork072.Dispatch dispatch, String launch) throws Exception
	{
		final var order = controls(plan, pin, index, environment, dispatch, launch);
		final var fields = manifest(plan, pin, PLAN);
		require(field(fields, "trainer").equals(AcademyCampaign.trainerPin()), "exact reserved control trainer");
		System.setProperty("phantom.academy.root", root.toString());
		AcademyActors.bootstrap(game, geo);
		final var prefix = prefix(plan, fields, order);
		final var work = order.subList(prefix == null ? 0 : prefix.controls(), order.size());
		final var requested = new TreeMap<String, Control>();
		for (var c : work) { require(requested.putIfAbsent(c.driver(), c) == null, "distinct source control"); }
		final var recipes = new TreeMap<String, Recipe>();
		final var accepted = AcademyProgram070.visitDriverRecipes(programme, o -> requested.containsKey(o.id()), (o, recipe) ->
		{
			if (!requested.containsKey(o.id())) { return; }
			require(recipe != null && ordinary(recipe) && o.matchesFixture(recipe) && !recipe.holdout(), "original lawful control input");
			final var control = controlRecipe(recipe);
			require(Job.fixturePin(control).equals(requested.get(o.id()).fixture()), "same control after separating preparation");
			recipes.put(o.id(), control);
		});
		require(accepted.index().equals(index) && recipes.keySet().equals(requested.keySet()), "complete pinned controls");
		final var idle = AcademyActors.idleBaseline();
		Files.createDirectory(output);
		final Path draws = output.resolve(DRAWS);
		if (prefix != null) { Files.copy(prefix.draws(), draws); }
		try (var out = prefix == null ? writer(draws) : Files.newBufferedWriter(draws, StandardOpenOption.APPEND))
		{
			if (prefix == null) { row(out, (Object[]) DRAW_COLUMNS); }
			for (var c : work)
			{
				require(!Files.exists(output.resolve("stop")), "stock roll controls stopped");
				final var objective = AcademyObjectivePlan.decode(c.driver());
				try (var scene = AcademyActors.open(recipes.get(c.driver()), 0, objective.distance(), objective.weaponFamily(), "ordinary",
					false, null, false, null))
				{
					final var actor = scene.left().getFirst();
					final Creature target = scene.right().isEmpty() ? scene.monsters().getFirst() : scene.right().getFirst();
					require(branch(actor.getAttackType()) == c.branch() && (target.isPlayer() == (c.domain() == 'p'))
						&& AcademyActors.opponents(actor, target), "restored stock roll branch and domain");
					actor.setHeading(LocationUtil.calculateHeadingFrom(actor, target));
					final var condition = HitConditionBonusData.getInstance().sampleCondition(actor, target);
					final int accuracy = actor.getAccuracy(), evasion = target.getEvasionRate(actor);
					final double critical = Formulas.physicalCriticalRate(actor, target);
					require(Formulas.physicalHitChance(actor, target) == Formulas.physicalHitChance(accuracy - evasion, condition.bonus()),
						"native effective threshold at the sampled geometry");
					int contacts = 0, criticals = 0;
					for (int i = 0; i < ATTEMPTS; i++)
					{
						if (Formulas.calcHitMiss(actor, target)) { continue; }
						contacts++;
						if (Formulas.calcCrit(actor, target)) { criticals++; }
					}
					require(condition.equals(HitConditionBonusData.getInstance().sampleCondition(actor, target))
						&& accuracy == actor.getAccuracy() && evasion == target.getEvasionRate(actor)
						&& critical == Formulas.physicalCriticalRate(actor, target), "constant native parameters during one qualified sample");
					row(out, c.stage(), c.branch(), c.domain(), c.fixture(), accuracy, evasion, condition.heightDifference(), condition.night(),
						condition.side(), Double.toHexString(critical), ATTEMPTS, contacts, criticals);
				}
				AcademyActors.requireIdle(idle);
			}
		}
		StockCombatTrainingCapture.requireDatabaseFree();
		checkPrefix(draws, prefix);
		seal(output, index, environment, dispatch, pin, launch, checkDraws(draws, order));
		System.out.printf("ACADEMY_FIRST_ROLL_NEW_NATIVE controls=%d newHitCalls=%d inherited=%d%n",
			work.size(), ATTEMPTS * work.size(), order.size() - work.size());
	}

	private static void seal(Path output, String index, String environment, AcademyBasicHitWork072.Dispatch dispatch,
		String pin, String launch, Coverage tested) throws IOException
	{
		require(!tested.qualified().isEmpty(), "at least one entire independent branch");
		summary(output, PROOF, index, environment, dispatch, DRAWS, "controlPlan", pin, launch, tested, null);
		System.out.printf("ACADEMY_FIRST_ROLL_KERNEL controls=%d nativeHitCalls=%d qualified=%s qualifyingCourseRows=0%n",
			tested.controls(), ATTEMPTS * tested.controls(), branches(tested.qualified()));
	}

	static Qualified read(Path plan, String planPin, Path proof, String proofPin, Path launch, String launchPin, String index,
		String environment) throws Exception
	{
		final var dispatch = AcademyBasicHitWork072.dispatch(environment.split("\t", -1)[0], true);
		checkLaunch(launch, launchPin, index, environment, dispatch);
		final var order = controls(plan, planPin, index, environment, dispatch, launchPin);
		final var fields = manifest(proof, proofPin, PROOF);
		final Path draws = table(proof, fields, DRAWS);
		checkPrefix(draws, prefix(plan, manifest(plan, planPin, PLAN), order));
		final var tested = verifyProof(fields, draws, order, planPin, launchPin, index, environment, dispatch);
		return new Qualified(planPin, proofPin, launchPin, tested.qualified());
	}

	private static Coverage verifyProof(List<String> fields, Path draws, List<Control> order, String planPin, String launchPin, String index,
		String environment, AcademyBasicHitWork072.Dispatch dispatch) throws IOException
	{
		pins(fields, index, environment, dispatch);
		require(field(fields, "controlPlan").equals(planPin) && field(fields, "launchProof").equals(launchPin), "pinned reserved native controls");
		final var tested = checkDraws(draws, order);
		require(!tested.qualified().isEmpty() && field(fields, "qualifiedBranches").equals(branches(tested.qualified()))
			&& field(fields, "observedControls").equals(Integer.toString(tested.controls())), "verified independent branch coverage");
		return tested;
	}

	private static Prefix prefix(Path plan, List<String> fields, List<Control> order) throws IOException
	{
		final var declarations = fields.stream().filter(line -> line.startsWith("inheritedNativePrefix\t")).toList();
		if (declarations.isEmpty()) { return null; }
		require(declarations.size() == 1, "unique frozen native prefix");
		final var f = declarations.getFirst().split("\t", -1);
		require(f.length == 4 && f[1].matches("[a-f0-9]{64}") && f[2].matches("[a-f0-9]{64}"), "previous control and proof pins");
		final Path file = table(plan, fields, PREFIX);
		final var original = checkDraws(file, order);
		require(original.controls() > 0 && original.controls() < order.size() && f[3].equals(Integer.toString(original.controls()))
			&& !original.qualified().isEmpty(), "complete accepted prefix and untouched tail");
		return new Prefix(file, f[1], f[2], original.controls());
	}

	private static void checkPrefix(Path draws, Prefix prefix) throws IOException
	{
		if (prefix == null) { return; }
		require(Files.size(draws) <= 65536 && Files.size(prefix.draws()) <= Files.size(draws), "bounded immutable native prefix");
		final byte[] expected = Files.readAllBytes(prefix.draws()), actual = Files.readAllBytes(draws);
		require(Arrays.equals(expected, 0, expected.length, actual, 0, expected.length), "inherited native results were changed");
	}

	private static void checkLaunch(Path launch, String pin, String index, String environment,
		AcademyBasicHitWork072.Dispatch dispatch) throws IOException
	{
		final var fields = manifest(launch, pin, "ACADEMY_BASIC_HIT_WORK/1");
		final var work = AcademyBasicHitWork072.read(launch, pin, field(fields, "planSha"), index, "\t" + field(fields, "stock"));
		require(work.confirmed().keySet().equals(Set.of(Branch.values()))
			&& environment.equals(String.join("\t", work.engine(), work.stock(), work.geo()))
			&& field(fields, "creatureClass").equals(dispatch.creature()) && field(fields, "formulasClass").equals(dispatch.formulas()),
			"actual prior launch witnesses at all four unchanged stock dispatch branches");
	}

	private static Coverage checkDraws(Path file, List<Control> order) throws IOException
	{
		final var matched = new EnumMap<Branch, Integer>(Branch.class);
		int observed = 0;
		try (var in = reader(file))
		{
			header(in, DRAW_COLUMNS);
			for (var c : order)
			{
				final String line = in.readLine();
				if (line == null) { break; }
				final var f = line.split("\t", -1);
				require(f.length == DRAW_COLUMNS.length && f[0].equals(c.stage().name()) && f[1].equals(c.branch().name())
					&& f[2].equals(Character.toString(c.domain())) && f[3].equals(c.fixture()) && f[7].matches("true|false"),
					"same predeclared phase control");
				final int accuracy = Integer.parseInt(f[4]), evasion = Integer.parseInt(f[5]), height = Integer.parseInt(f[6]);
				final double bonus = HitConditionBonusData.getInstance().getConditionBonus(height, Boolean.parseBoolean(f[7]), Side.valueOf(f[8]));
				final double critical = Double.parseDouble(f[9]);
				final int attempts = Integer.parseInt(f[10]), contacts = Integer.parseInt(f[11]), criticals = Integer.parseInt(f[12]);
				require(accuracy >= 0 && evasion >= 0 && Double.isFinite(critical) && attempts == ATTEMPTS && contacts >= 0
					&& contacts <= attempts && criticals >= 0 && criticals <= contacts, "full native contact and conditional critical samples");
				observed++;
				if (contacts >= MINIMUM_CONTACT && calibrated(attempts, contacts, (Formulas.physicalHitChance(accuracy - evasion, bonus) + 1) / 1000d)
					&& calibrated(contacts, criticals, AcademyBasicAttackModel.criticalRolls(critical) / 1000d))
				{ matched.merge(c.branch(), 1, Integer::sum); }
			}
			require(in.readLine() == null, "exactly the reserved native draw groups");
		}
		final var qualified = EnumSet.noneOf(Branch.class);
		matched.forEach((branch, count) -> { if (count == Stage.values().length * 2) { qualified.add(branch); } });
		return new Coverage(Set.copyOf(qualified), observed);
	}

	private static boolean calibrated(int attempts, int successes, double probability)
	{
		final var draws = new ArrayList<Draw>(attempts);
		for (int i = 0; i < attempts; i++) { draws.add(new Draw(probability, i < successes)); }
		return AcademyBasicCalibration072.independentRollGate(draws) == Gate.MATCHED_RESERVED_SAMPLE;
	}

	private static List<Control> controls(Path plan, String pin, String index, String environment,
		AcademyBasicHitWork072.Dispatch dispatch, String launch) throws IOException
	{
		final var fields = manifest(plan, pin, PLAN);
		pins(fields, index, environment, dispatch);
		require(field(fields, "launchProof").equals(launch), "same admitted native launch witnesses");
		final var controls = new ArrayList<Control>();
		final var fixtures = new HashSet<String>();
		final var slots = new HashSet<String>();
		try (var in = reader(table(plan, fields, INPUTS)))
		{
			header(in, CONTROL_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == CONTROL_COLUMNS.length && f[2].matches("[op]") && f[5].matches("[a-f0-9]{64}")
					&& fixtures.add(f[5]), "one distinct branch control");
				final var objective = AcademyObjectivePlan.decode(f[4]);
				final Stage stage = stage(f[5]);
				final Branch branch = branch(objective.weaponFamily());
				final boolean party = party(stage, branch, objective.domain());
				final var control = new Control(stage, branch, objective.domain(), party, f[4], f[5]);
				require(candidate(objective) && f[0].equals(stage.name()) && f[1].equals(branch.name()) && f[2].charAt(0) == objective.domain()
					&& f[3].equals(party ? "PARTY" : "SOLO") && party == (objective.leftSize() != 1 || objective.rightSize() != 1)
					&& slots.add(control.slot()), "fixed independent phase, branch, domain and layout");
				controls.add(control);
			}
		}
		require(controls.size() == Stage.values().length * Branch.values().length * 2, "every masked branch and phase");
		return List.copyOf(controls);
	}

	private static void pins(List<String> fields, String index, String environment, AcademyBasicHitWork072.Dispatch dispatch) throws IOException
	{
		require(field(fields, "index").equals(index) && field(fields, "environment").equals(environment)
			&& field(fields, "dispatchClasses").equals(dispatch.creature() + "\t" + dispatch.formulas())
			&& field(fields, "drawsPerControl").equals(Integer.toString(ATTEMPTS)) && field(fields, "verifiedRows").equals("0")
			&& field(fields, "courseQualificationCredit").equals("0"), "same stock engine and independent probability boundary");
	}

	private static void summary(Path output, String schema, String index, String environment, AcademyBasicHitWork072.Dispatch dispatch,
		String table, String sourceType, String source, String launch, Coverage tested, Prefix prefix) throws IOException
	{
		final Path pending = output.resolve("summary.pending.tsv");
		try (var out = writer(pending))
		{
			row(out, schema);
			row(out, "index", index);
			row(out, "environment", environment);
			row(out, "dispatchClasses", dispatch.creature(), dispatch.formulas());
			row(out, "trainer", AcademyCampaign.trainerPin());
			row(out, sourceType, source);
			row(out, "launchProof", launch);
			row(out, "drawsPerControl", ATTEMPTS);
			row(out, "verifiedRows", 0);
			row(out, "courseQualificationCredit", 0);
			if (tested != null)
			{
				row(out, "observedControls", tested.controls());
				row(out, "qualifiedBranches", branches(tested.qualified()));
			}
			if (prefix != null)
			{
				row(out, "inheritedNativePrefix", prefix.plan(), prefix.proof(), prefix.controls());
				row(out, "fileSha256", PREFIX, digest(output.resolve(PREFIX)));
			}
			row(out, "fileSha256", table, digest(output.resolve(table)));
		}
		Files.move(pending, output.resolve("summary.tsv"), StandardCopyOption.ATOMIC_MOVE);
	}

	private static String branches(Set<Branch> branches)
	{ return String.join(",", branches.stream().sorted().map(Branch::name).toList()); }

	private AcademyFirstRollKernel072() { }
}
