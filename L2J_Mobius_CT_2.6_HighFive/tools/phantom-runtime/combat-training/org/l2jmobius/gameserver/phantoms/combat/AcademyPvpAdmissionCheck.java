package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyKnowledge.Product;
import org.l2jmobius.gameserver.phantoms.combat.AcademyNativeEpisode.PvpConditions;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.combat.AcademyPvpDecisionPlan.Stage;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions.OpeningReadiness;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Diagnostic stock admission and bounded FIT execution of sealed PvP experiments. */
public final class AcademyPvpAdmissionCheck
{
	private static final String SCHEMA = "ACADEMY_PVP_SHARED_ADMISSION/1";
	record Focal(Objective source, int skill, int rank) { }
	record Frame(String layout, Stage stage, String fixture, Recipe recipe, Focal left, Focal right) { }
	private enum Status { BOTH_READY, LEFT_ONLY, RIGHT_ONLY, NO_READY_SIDE, STOCK_PREPARATION_REFUSED, STATE_DRIFT }
	private record Side(String status, int level, WeaponType weapon, String equipment, String relation)
	{
		boolean ready() { return status.equals(OpeningReadiness.READY.name()); }
	}

	private record Observation(String placement, String state, Side left, Side right, boolean ready)
	{
		boolean sameContext(Observation baseline)
		{
			return ready && baseline.ready && state.equals(baseline.state) && left.equals(baseline.left) && right.equals(baseline.right);
		}
	}

	private record Coherence(int distinctPositions, int fixedStates, int fitQual, int allStages) { }
	private record FitFrame(Frame frame, PvpConditions conditions) { }
	private record ExactFit(String workPin, String admissionPin, List<FitFrame> frames) { }

	public static void main(String[] args)
	{
		int exit = 1;
		try
		{
			run(args);
			exit = 0;
		}
		catch (Exception | LinkageError | AssertionError failure) { failure.printStackTrace(System.err); }
		finally
		{
			ThreadPool.shutdown();
			System.exit(exit);
		}
	}

	private static void run(String[] args) throws Exception
	{
		final String mode = args.length >= 10 ? args[9] : "";
		final boolean exactFit = args.length == 15 && mode.equals("--exact-group-fit-probe");
		require((args.length == 9 || args.length == 10
			&& List.of("--fit-opening-probe", "--fit-bout-probe", "--group-admission", "--fit-group-probe", "--exact-group-admission").contains(mode)
			|| exactFit)
			&& Boolean.getBoolean("phantom.academy.standalone"),
			"<owned run> <model engine> <stock SHA> <sealed plan owner> <plan name> <plan SHA> <index SHA> <geo SHA> <output name> [mode]"
				+ " [<exact FIT owner> <artifact basename> <work SHA> <admission SHA> <layouts>]");
		final boolean exactGroup = mode.equals("--exact-group-admission");
		final boolean groupAdmission = exactGroup || mode.equals("--group-admission");
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final Path stock = AcademyCampaign.plain(Path.of("."));
		final Path owner = AcademyFactorizedPlan.ownedRun(Path.of(args[3]));
		require(stock.startsWith(root) && !stock.equals(root) && !root.equals(owner) && args[4].matches("[a-z0-9-]{1,32}")
			&& args[8].matches("[a-z0-9-]{1,32}") && AcademyKnowledge.enginePin().equals(args[1])
			&& AcademyKnowledge.stockPin(stock, true).equals(args[2]), "pinned isolated inputs");
		final Path dir = AcademyCampaign.plain(owner.resolve(args[4]));
		final String summary = read(AcademyCampaign.plain(dir.resolve("summary.tsv")), 64 * 1024);
		require(summary.startsWith(AcademyPvpSharedControls.FACTORIZED_SCHEMA + "\n"), "shared controls plan schema");
		final var model = AcademyReleaseModelPlan.inspect(dir, summary, args[5], args[2], args[6]);
		model.verifyBinaries(root.resolve("GameServer.jar"), owner.resolve("PhantomCombatTrainer.jar"));
		final String control = read(AcademyCampaign.plain(dir.resolve(AcademyPvpSharedControls.FILE)), 2 * 1024 * 1024);
		final String pin = PhantomCombatScenarioGenerator.digest(control);
		require(summary.lines().anyMatch(line -> line.equals("fileSha256\t" + AcademyPvpSharedControls.FILE + "\t" + pin)),
			"control plan pin");
		final Path geo = AcademyCampaign.plain(root.resolve("geo"));
		final Path output = root.resolve(args[8] + ".tsv");
		require(AcademyOrdinaryGeometry.fingerprint(geo).equals(args[7]) && !Files.exists(output), "geo pin and exclusive output");
		final var parentFrames = frames(control);
		final AcademyPvpExactGroupPlan.Plan exact = exactGroup || exactFit
			? AcademyPvpExactGroupPlan.derive(control, parentFrames, args[5], pin, args[7]) : null;
		final String exactPin;
		if (exactGroup)
		{
			Files.writeString(root.resolve(args[8] + "-work.tsv"), exact.text(), StandardOpenOption.CREATE_NEW);
			exactPin = PhantomCombatScenarioGenerator.digest(exact.text());
		}
		else { exactPin = ""; }
		final var fit = exactFit ? readExactFit(args, root, owner, exact, pin) : null;
		final var frames = exact == null ? parentFrames : exact.frames();
		System.setProperty("phantom.academy.root", root.toString());
		AcademyActors.bootstrap(stock, geo);
		if (fit != null)
		{
			final String schema = "ACADEMY_PVP_EXACT_GROUP_FIT_PROBE/1";
			final var out = new StringBuilder(schema + "\n");
			row(out, "plan", args[5], pin, args[1], args[2], args[6], args[7], AcademyCampaign.trainerPin());
			row(out, "boundInputs", fit.workPin(), fit.admissionPin());
			for (FitFrame selected : fit.frames())
			{
				final var frame = selected.frame();
				out.append(AcademyPvpOpeningProbe.exactFit(exact.text(), frame, exact.equipmentSeeds().get(frame.layout()), selected.conditions()));
			}
			StockCombatTrainingCapture.requireDatabaseFree();
			Files.writeString(output, out, StandardOpenOption.CREATE_NEW);
			System.out.println(schema + " layouts=" + fit.frames().size() + " plannedPhysicalArms=" + 3 * fit.frames().size());
			return;
		}
		if (mode.startsWith("--fit-"))
		{
			final boolean bout = !mode.equals("--fit-opening-probe");
			final Product product = mode.equals("--fit-group-probe") ? Product.GROUP : Product.CHOICE;
			final var frame = frames.stream().filter(f -> f.layout().equals("2x3") && f.stage() == Stage.FIT).findFirst().orElseThrow();
			final var probe = AcademyPvpOpeningProbe.run(control, frame.fixture(), frame.recipe(), frame.left().source().distance(),
				frame.left().source().weaponFamily(), frame.right().source().weaponFamily(),
				frame.left().skill(), frame.left().rank(), frame.right().skill(), frame.right().rank(), bout, product);
			final String schema = product == Product.GROUP ? "ACADEMY_PVP_FIT_GROUP_PROBE"
				: bout ? "ACADEMY_PVP_FIT_BOUT_PROBE" : "ACADEMY_PVP_FIT_OPENING_PROBE";
			final var out = new StringBuilder(schema + "/1\n");
			row(out, "plan", args[5], pin, args[1], args[2], args[6], args[7], AcademyCampaign.trainerPin());
			out.append(probe);
			StockCombatTrainingCapture.requireDatabaseFree();
			Files.writeString(output, out, StandardOpenOption.CREATE_NEW);
			System.out.println(schema + " " + output.getFileName());
			return;
		}
		final var idle = AcademyActors.idleBaseline();
		final var totals = new EnumMap<Status, Integer>(Status.class);
		final var ready = new TreeMap<String, EnumSet<Stage>>();
		final var observed = new TreeMap<String, EnumMap<Stage, Observation>>();
		final var rows = new StringBuilder();
		final long start = System.nanoTime();
		boolean counterexamples = false;
		for (Frame frame : frames)
		{
			Status status;
			final int distance = frame.left().source().distance();
			final var weapon = frame.left().source().weaponFamily();
			try (var actors = exact == null ? AcademyActors.open(frame.recipe(), 0, distance, weapon, "ordinary", false, null, false, null)
				: AcademyActors.openOrdinaryPvp(frame.recipe(), exact.equipmentSeeds().get(frame.layout()), distance, weapon))
			{
				final var left = actors.left().getFirst();
				final var right = actors.right().getFirst();
				AcademyNativeEpisode.focusPvp(left, right);
				if (groupAdmission) { AcademyNativeEpisode.preparePvpGroup(actors); }
				final String initial = AcademyNativeEpisode.initialDigest(actors.left(), actors.right(), frame.recipe().setup());
				final var aGroup = groupAdmission ? inspectGroup(left, right, frame.left()) : null;
				final var bGroup = groupAdmission ? inspectGroup(right, left, frame.right()) : null;
				final var a = inspect(left, right, frame.left(), aGroup);
				final var b = inspect(right, left, frame.right(), bGroup);
				if (!counterexamples && frame.stage() == Stage.FIT)
				{
					require(AcademyActions.inspectPvPOpening(left, right, frame.left().skill(), Integer.MAX_VALUE).status() == OpeningReadiness.RANK
						&& AcademyActions.inspectPvPOpening(left, left, frame.left().skill(), frame.left().rank()).status() == OpeningReadiness.OWNERSHIP,
						"wrong rank and wrong side");
					counterexamples = true;
				}
				final boolean stable = initial.equals(AcademyNativeEpisode.initialDigest(actors.left(), actors.right(), frame.recipe().setup()))
					&& left.getTarget() == right && right.getTarget() == left && !left.isAttackingOrCastingNow() && !right.isAttackingOrCastingNow();
				status = !stable ? Status.STATE_DRIFT : a.ready() ? b.ready() ? Status.BOTH_READY : Status.LEFT_ONLY
					: b.ready() ? Status.RIGHT_ONLY : Status.NO_READY_SIDE;
				row(rows, "frame", frame.layout(), frame.stage(), frame.fixture(), initial, status, a.status(), b.status(), a.level(), b.level(),
					a.weapon(), b.weapon(), a.equipment(), b.equipment(), a.relation(), b.relation());
				if (groupAdmission)
				{
					role(rows, frame, "LEFT", left, aGroup);
					role(rows, frame, "RIGHT", right, bGroup);
				}
				if (exactGroup)
				{
					final String positions = placement(actors);
					final String state = AcademyNativeEpisode.initialDigest(actors.left(), actors.right(), frame.recipe().setup(), false);
					observed.computeIfAbsent(frame.layout(), unused -> new EnumMap<>(Stage.class))
						.put(frame.stage(), new Observation(positions, state, a, b, status == Status.BOTH_READY));
					row(rows, "placement", frame.layout(), frame.stage(), positions, state);
				}
			}
			catch (AcademyActors.Unsupported refused)
			{
				if (refused.getSuppressed().length != 0) { throw refused; }
				status = Status.STOCK_PREPARATION_REFUSED;
				row(rows, "preparationRefused", frame.layout(), frame.stage(), frame.fixture(), refused.getMessage().split(":", 2)[0]);
			}
			AcademyActors.requireIdle(idle);
			totals.merge(status, 1, Integer::sum);
			if (status == Status.BOTH_READY) { ready.computeIfAbsent(frame.layout(), unused -> EnumSet.noneOf(Stage.class)).add(frame.stage()); }
		}
		require(counterexamples, "contract contrasts");
		final int allStages = (int) ready.values().stream().filter(stages -> stages.size() == Stage.values().length).count();
		final int fitAndQualReady = (int) ready.values().stream().filter(stages -> stages.containsAll(EnumSet.of(Stage.FIT, Stage.QUALIFICATION))).count();
		final String schema = exactGroup ? "ACADEMY_PVP_EXACT_GROUP_ADMISSION/2"
			: groupAdmission ? "ACADEMY_PVP_GROUP_ADMISSION/1" : SCHEMA;
		final var out = new StringBuilder(schema + "\n");
		row(out, "plan", args[5], pin, args[1], args[2], args[6], args[7], AcademyCampaign.trainerPin());
		if (exactGroup) { row(out, "derivedPlan", exactPin, args[8] + "-work.tsv"); }
		row(out, "scope", "NATIVE_PREFLIGHT_WITHOUT_DISPATCH", "INDEPENDENT_STAGE_GATES_UNCHANGED");
		if (groupAdmission) { row(out, "criterion", "EXPLICIT_STOCK_GROUP_STEP_FOR_BOTH_SIDES", "OTHER_GROUP_RECIPES_KEEP_SEPARATE_WORK"); }
		row(out, "counts", "frames", frames.size(), "allStagesReady", allStages, "fitAndQualReady", fitAndQualReady, "nativeJobs", 0, "verifiedRows", 0);
		final Coherence coherence = exactGroup ? coherence(frames, observed, rows) : null;
		if (coherence != null)
		{
			row(out, "coherence", "distinctPositions", coherence.distinctPositions(), "fixedStates", coherence.fixedStates(),
				"exactFitQual", coherence.fitQual(), "exactAllStages", coherence.allStages());
		}
		final int possible = coherence == null ? allStages : coherence.allStages();
		row(out, "ascertained", "nativeSavings", 0, "possibleSharedControlsAfterPreflight",
			possible * AcademyAdaptivePlanner.eligibleJobsPerStage(groupAdmission ? Product.GROUP : Product.CHOICE));
		row(out, "assessmentNanos", System.nanoTime() - start);
		for (var total : totals.entrySet()) { row(out, "status", total.getKey(), total.getValue()); }
		out.append(rows);
		StockCombatTrainingCapture.requireDatabaseFree();
		Files.writeString(output, out, StandardOpenOption.CREATE_NEW);
		System.out.printf("%s frames=%d statuses=%s allStagesReady=%d fitAndQualReady=%d nativeJobs=0%n",
			schema, frames.size(), totals, allStages, fitAndQualReady);
		if (coherence != null) { System.out.println("ACADEMY_PVP_EXACT_GROUP_CONTEXT " + coherence); }
	}

	private static ExactFit readExactFit(String[] args, Path root, Path originalOwner, AcademyPvpExactGroupPlan.Plan exact, String legacyPin)
		throws IOException
	{
		final Path owner = AcademyFactorizedPlan.ownedRun(Path.of(args[10]));
		final String basename = args[11], workPin = args[12], admissionPin = args[13];
		final var layouts = List.of(args[14].split(",", -1));
		require(!root.equals(owner) && !originalOwner.equals(owner) && basename.matches("[a-z0-9-]{1,32}")
			&& layouts.size() <= 2 && new HashSet<>(layouts).size() == layouts.size()
			&& layouts.stream().allMatch(layout -> layout.matches("[2-9]x[2-9]")), "compact exact FIT request");
		final String workName = basename + "-work.tsv";
		final String work = read(AcademyCampaign.plain(owner.resolve(workName)), 2 * 1024 * 1024);
		require(exact.text().equals(work) && PhantomCombatScenarioGenerator.digest(work).equals(workPin), "exact FIT work pin");
		final String admission = read(AcademyCampaign.plain(owner.resolve(basename + ".tsv")), 1024 * 1024);
		require(PhantomCombatScenarioGenerator.digest(admission).equals(admissionPin), "exact FIT admission pin");
		final String trainer = PhantomSimCompatibility052.fileFingerprint(AcademyCampaign.plain(owner.resolve("PhantomCombatTrainer.jar")));
		final var lines = admission.lines().toList();
		require(lines.size() >= 4 && lines.get(0).equals("ACADEMY_PVP_EXACT_GROUP_ADMISSION/2")
			&& lines.get(1).equals(String.join("\t", "plan", args[5], legacyPin, args[1], args[2], args[6], args[7], trainer))
			&& lines.get(2).equals(String.join("\t", "derivedPlan", workPin, workName))
			&& lines.get(3).equals("scope\tNATIVE_PREFLIGHT_WITHOUT_DISPATCH\tINDEPENDENT_STAGE_GATES_UNCHANGED"), "exact FIT admission binding");
		final var selected = new ArrayList<FitFrame>();
		for (String layout : layouts)
		{
			final var frame = exact.frames().stream().filter(f -> f.layout().equals(layout) && f.stage() == Stage.FIT).findFirst()
				.orElseThrow(() -> new IOException("ACADEMY_PVP_ADMISSION no exact FIT layout " + layout));
			final var reports = lines.stream().filter(line -> line.startsWith("frame\t" + layout + "\tFIT\t")).toList();
			require(reports.size() == 1, "unique exact FIT admission");
			final String[] f = reports.getFirst().split("\t", -1);
			require(f.length == 16 && f[3].equals(frame.fixture()) && f[5].equals(Status.BOTH_READY.name())
				&& f[6].equals(OpeningReadiness.READY.name()) && f[7].equals(OpeningReadiness.READY.name())
				&& f[4].matches("[a-f0-9]{64}") && f[14].matches("[a-f0-9]{64}") && f[15].matches("[a-f0-9]{64}"),
				"admitted exact FIT fixture and both relations");
			selected.add(new FitFrame(frame, new PvpConditions(f[4], f[14], f[15])));
		}
		return new ExactFit(workPin, admissionPin, List.copyOf(selected));
	}

	private static String placement(AcademyActors actors)
	{
		final var positions = new StringBuilder();
		java.util.stream.Stream.concat(actors.left().stream(), actors.right().stream())
			.forEach(actor -> row(positions, actor.getX(), actor.getY(), actor.getZ()));
		return PhantomCombatScenarioGenerator.digest(positions.toString());
	}

	private static Coherence coherence(List<Frame> frames, Map<String, EnumMap<Stage, Observation>> observed, StringBuilder rows)
	{
		int locations = 0, fixed = 0, fitQual = 0, all = 0;
		for (Frame frame : frames)
		{
			if (frame.stage() != Stage.FIT) { continue; }
			final var stages = observed.get(frame.layout());
			if (stages == null)
			{
				row(rows, "stageMatch", frame.layout(), false, false, false, false);
				continue;
			}
			final var positions = new HashSet<String>();
			stages.values().forEach(value -> positions.add(value.placement()));
			final boolean distinct = positions.size() == Stage.values().length;
			final boolean fixedState = stages.size() == Stage.values().length
				&& stages.values().stream().map(Observation::state).distinct().count() == 1;
			final var fit = stages.get(Stage.FIT);
			final var qual = stages.get(Stage.QUALIFICATION);
			final var blind = stages.get(Stage.BLIND_RESERVED);
			final boolean sameQualification = fit != null && qual != null && qual.sameContext(fit) && !qual.placement().equals(fit.placement());
			final boolean sameAll = sameQualification && distinct && blind != null && blind.sameContext(fit);
			if (distinct) { locations++; }
			if (fixedState) { fixed++; }
			if (sameQualification) { fitQual++; }
			if (sameAll) { all++; }
			row(rows, "stageMatch", frame.layout(), distinct, fixedState, sameQualification, sameAll);
		}
		return new Coherence(locations, fixed, fitQual, all);
	}

	private static List<Frame> frames(String control) throws IOException
	{
		final var rows = control.lines().toList();
		require(!rows.isEmpty() && rows.getFirst().equals(AcademyPvpSharedControls.SCHEMA), "control schema");
		final var frames = new ArrayList<Frame>();
		final Map<String, EnumSet<Stage>> layouts = new TreeMap<>();
		for (String line : rows)
		{
			if (!line.startsWith("frame\t")) { continue; }
			final var f = line.split("\t", 13);
			require(f.length == 13, "frame fields");
			final Stage stage = Stage.valueOf(f[2]);
			final var left = new Focal(AcademyObjectivePlan.decode(f[3]), Integer.parseInt(f[7]), Integer.parseInt(f[8]));
			final var right = new Focal(AcademyObjectivePlan.decode(f[4]), Integer.parseInt(f[9]), Integer.parseInt(f[10]));
			final var fixture = Job.decode(f[12]).recipe();
			require(layouts.computeIfAbsent(f[1], unused -> EnumSet.noneOf(Stage.class)).add(stage)
				&& f[1].equals(fixture.leftClasses().length + "x" + fixture.rightClasses().length)
				&& fixture.leftClasses().length < fixture.rightClasses().length && !fixture.holdout() && fixture.npcCount() == 0
				&& fixture.setup() != null && fixture.setup().equals(new AcademyScenarioSpec(fixture.setup().left(), fixture.setup().right(), List.of()))
				&& f[11].equals(Job.fixturePin(fixture)) && AcademyPvpDecisionPlan.source(left.source()) && AcademyPvpDecisionPlan.source(right.source())
				&& left.source().distance() == right.source().distance() && left.skill() > 0 && right.skill() > 0
				&& left.rank() > 0 && right.rank() > 0, "admitted frame definition");
			frames.add(new Frame(f[1], stage, f[11], fixture, left, right));
		}
		require(!frames.isEmpty() && frames.size() <= 108 && layouts.values().stream().allMatch(stages -> stages.size() == Stage.values().length)
			&& rows.contains("pvpSharedControlPairs\t" + layouts.size()), "all three phases per prospective pair");
		return List.copyOf(frames);
	}

	private static AcademyNativeEpisode.GroupAdmission inspectGroup(Player actor, Player target, Focal focal)
	{
		return AcademyNativeEpisode.inspectPvpGroup(actor, target, focal.skill(), focal.rank());
	}

	private static Side inspect(Player actor, Player target, Focal focal, AcademyNativeEpisode.GroupAdmission group)
	{
		final var observed = group == null ? AcademyActions.inspectPvPOpening(actor, target, focal.skill(), focal.rank()) : group.opening();
		final String status = group != null && observed.status() == OpeningReadiness.READY && !group.ready()
			? "NO_EXPLICIT_GROUP_ROLE" : observed.status().name();
		return new Side(actor.getAttackType() != focal.source().weaponFamily() ? "WEAPON" : status,
			actor.getLevel(), actor.getAttackType(), AcademyMechanics.equipmentFingerprint(actor), observed.relation().isEmpty() ? "-"
				: PhantomCombatScenarioGenerator.digest(observed.relation()));
	}

	private static void role(StringBuilder rows, Frame frame, String side, Player leader, AcademyNativeEpisode.GroupAdmission admission)
	{
		final var role = admission.continuation();
		if (role == null)
		{
			row(rows, "role", frame.layout(), frame.stage(), side, "NONE", leader.getCurrentHp() / leader.getMaxHp(), "-", "-", "-", "-");
			return;
		}
		row(rows, "role", frame.layout(), frame.stage(), side, role.healing() ? "HEAL" : "OFFENSE", leader.getCurrentHp() / leader.getMaxHp(),
			role.position(), role.performer().getPlayerClass().getId(), role.skillId(), role.rank());
	}

	static void row(StringBuilder out, Object... fields)
	{
		out.append(String.join("\t", java.util.Arrays.stream(fields).map(Object::toString).toList())).append('\n');
	}

	static void require(boolean condition, String scope) throws IOException
	{
		if (!condition) { throw new IOException("ACADEMY_PVP_ADMISSION " + scope); }
	}

	private AcademyPvpAdmissionCheck() { }
}
