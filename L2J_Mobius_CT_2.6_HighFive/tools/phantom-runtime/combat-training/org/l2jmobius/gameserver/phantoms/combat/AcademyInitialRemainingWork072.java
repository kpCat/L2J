package org.l2jmobius.gameserver.phantoms.combat;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.digest;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.header;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.reader;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.require;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.row;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.table;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.writer;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyInitialNativeReduction072.owned;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.field;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.manifest;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.StringWriter;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Stage;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Work;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions.RolePolicy;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Price the remaining main reservations from exact zero-work replays of the existing native phase gates. */
final class AcademyInitialRemainingWork072
{
	private static final String SCHEMA = "ACADEMY_INITIAL_REMAINING_WORK/1";
	private static final String ORDERS = "initial-orders.tsv";
	private static final String REMAINING = "remaining-orders.tsv";
	private static final String REPLAYED = "replayed-family-phases.tsv";
	private static final String NO_CREDIT = "NO_COURSE_CREDIT";

	record Input(Path root, String plan, String index, String trainer, String orders,
		Map<String, AcademyInitialEvidence072.Issue> issued, boolean directionalPolicy, boolean directionalProjection,
		boolean policyEquivalence, AcademyStockRoleRouter072.Profile stockRouter, boolean stockInterventions) { }
	record Phase(String unit, Stage stage) implements Comparable<Phase>
	{
		@Override
		public int compareTo(Phase other)
		{
			final int compare = unit.compareTo(other.unit);
			return compare == 0 ? stage.compareTo(other.stage) : compare;
		}
	}
	record Unit(Work work, String contract) { }
	private record Arms(long total, long remaining, long shared, long additionalFit, long additionalOpen) { }
	private record Members(int original, int affected, int affectedWithOtherObligations) { }

	static void export(String[] args) throws IOException
	{
		require(args.length >= 9 && (args.length - 7) % 2 == 0 && args[6].matches("[a-z][a-z0-9-]{0,39}")
			&& Boolean.getBoolean("phantom.academy.standalone") && !Boolean.getBoolean("phantom.academy.live"),
			"--remaining <owned run> <initial plan> <SHA> <reduced agenda> <SHA> <new output> <replay directory> <summary SHA> ...");
		DatabaseFactory.disableForProcess();
		final var root = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
		try (var channel = FileChannel.open(root.resolve("initial-fit.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE, NOFOLLOW_LINKS);
			var lease = AcademyReleaseLineage.exclusive(channel))
		{
			exportLocked(args, root);
		}
	}

	private static void exportLocked(String[] args, Path root) throws IOException
	{
		final var plan = owned(root, args[2]);
		final var initial = manifest(plan, args[3], AcademyInitialCurriculum072.SCHEMA);
		final var reduction = owned(root, args[4]);
		final var reduced = manifest(reduction, args[5], AcademyInitialNativeReduction072.SCHEMA);
		final String index = field(initial, "index");
		final var base = field(reduced, "base").split("\t", 3);
		require(base.length == 3 && base[0].equals(args[3]) && base[2].equals(index + "\t" + field(initial, "environment"))
			&& field(initial, "scope").equals(field(reduced, "scope"))
			&& field(initial, "verifiedRows").equals("0") && field(reduced, "newCourseReceipts").equals("0"),
			"same immutable initial programme and reduction");
		final Path orders = table(reduction, reduced, ORDERS);
		final var input = input(root, args[3], initial, digest(orders));
		final var units = units(table(plan, initial, "initial-units.tsv"));
		final var accepted = new TreeMap<Phase, String>();
		final var replays = new HashSet<String>();
		for (int n = 7; n < args.length; n += 2)
		{
			require(replays.add(args[n + 1]), "each exact replay is supplied once");
			replay(input, owned(root, args[n]), args[n + 1], units, accepted);
		}
		final var members = members(table(plan, initial, AcademyInitialNativeReduction072.MEMBERS), accepted.keySet(), units);
		final var output = root.resolve(args[6]);
		Files.createDirectory(output);
		final var arms = writeRemaining(orders, output.resolve(REMAINING), accepted.keySet(), units, input.stockInterventions());
		final var main = field(reduced, "wholeNativeJobsBeforeDisplacedAfter").split("\t", -1);
		require(main.length == 3 && Long.parseLong(main[2]) == arms.total(), "remaining work accounts for the complete reduced agenda");
		try (var out = writer(output.resolve(REPLAYED)))
		{
			row(out, "unit", "stage", "proofSha256");
			for (var entry : accepted.entrySet()) { row(out, entry.getKey().unit(), entry.getKey().stage(), entry.getValue()); }
		}
		final var report = new StringWriter();
		try (var out = new BufferedWriter(report))
		{
			row(out, SCHEMA, input.plan(), args[5], input.index(), input.trainer(), input.orders(), NO_CREDIT);
			row(out, "originalDrivers", members.original(), "affectedByQualifiedPanel", members.affected(),
				"affectedWithOtherObligations", members.affectedWithOtherObligations());
			row(out, "mainNativeArms", arms.total(), "settled", arms.total() - arms.remaining(),
				"remaining", arms.remaining(), "sharedWithOpenWork", arms.shared());
			if (input.stockInterventions())
			{
				final var addition = field(initial, "stockRoleAdditionalFitArms").split("\t", -1);
				require(addition.length == 3 && Long.parseLong(addition[0]) == arms.additionalFit(), "retained stock FIT reservations");
				row(out, "stockRoleAdditionalFitArms", arms.additionalFit(), "remaining", arms.additionalOpen());
				row(out, "physicalMainNativeArms", arms.total() + arms.additionalFit(), "remaining", arms.remaining() + arms.additionalOpen());
			}
			row(out, "acceptedActualClosures", field(reduced, "acceptedActualClosures"));
			row(out, "replayedPhaseProofs", accepted.size(), "newCourseClosures", 0, "newCourseReceipts", 0, "newVerifiedRows", 0);
			for (String pin : replays.stream().sorted().toList()) { row(out, "replaySha256", pin); }
			for (String name : List.of(REPLAYED, REMAINING)) { row(out, "fileSha256", name, digest(output.resolve(name))); }
		}
		StockCombatTrainingCapture.requireDatabaseFree();
		AcademyCourseStorage.seal(output.resolve("summary.tsv"), report.toString(), 64 * 1024);
	}

	static Input input(Path root, String plan, List<String> initial, String orders) throws IOException
	{
		return new Input(root, plan, field(initial, "index"), field(initial, "compiler"), orders, AcademyInitialEvidence072.issued(root),
			AcademyInitialCurriculum072.POLICY_AGENDA.equals(AcademyInitialCurriculum072.policyAgenda(initial)),
			AcademyInitialCurriculum072.directionalProjection(initial), initial.contains(AcademyInitialCurriculum072.POLICY_EQUIVALENCE_ROW),
			AcademyStockRoleRouter072.declared(initial), AcademyStockRoleIntervention072.declared(initial));
	}

	static Map<String, Unit> units(Path file) throws IOException
	{
		final var rows = new HashMap<String, Unit>();
		try (var in = reader(file))
		{
			header(in, AcademyInitialCurriculum072.UNIT_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == AcademyInitialCurriculum072.UNIT_COLUMNS.length && pin(f[0]), "qualified work unit");
				final var unit = new Unit(Work.valueOf(f[1]), f[2]);
				final var previous = rows.putIfAbsent(f[0], unit);
				require(previous == null || previous.equals(unit), "one contract across phases");
			}
		}
		return rows;
	}

	private static void replay(Input input, Path directory, String summaryPin, Map<String, Unit> units, Map<Phase, String> accepted) throws IOException
	{
		final var lines = exact(directory.resolve("summary.tsv"), summaryPin, 64 * 1024);
		require(lines.size() >= 5
			&& lines.getFirst().equals(String.join("\t", "ACADEMY_INITIAL_BATCH/2", input.plan(), input.index(), input.trainer(), NO_CREDIT))
			&& lines.get(1).equals("unit\twork\tfreshNativeWork\tresult\tresultSha256"), "replay from the exact native evaluator");
		final String[] cursor = lines.getLast().split("\t", -1);
		require(cursor.length == 5 && cursor[0].equals("autoCursor") && cursor[4].equals(input.orders())
			&& List.of(cursor[1], cursor[2], cursor[3]).stream().allMatch(value -> value.matches("[0-9]{1,5}")),
			"replay binds the exact reduced physical agenda");
		int count = 0;
		final var seen = new HashSet<String>();
		for (var line : lines.subList(2, lines.size() - 1))
		{
			final var f = line.split("\t", -1);
			if (f[0].equals("totals"))
			{
				require(f.length == 6 && f[1].equals("0") && f[2].equals("0") && f[3].equals(Integer.toString(count))
					&& count >= 1 && count <= AcademyInitialFamilyAgenda072.MAX_FAMILIES, "sealed zero-work replay totals");
				final int tail = lines.size() - count - 4;
				require(tail == 0 || tail == 1 && lines.get(lines.size() - 2)
					.matches("(primitivePhaseSweep|observedLawSweep)\t(FIT|QUALIFICATION|BLIND)\tEARLIER_PHASES_REPLAY_ONLY"),
					"exact replay boundary");
				return;
			}
			final var unit = units.get(f[0]);
			require(f.length == 5 && unit != null && unit.work().needsNativeOrders() && unit.work() != Work.STOCK_ROLL
				&& (f[1].equals(unit.work().name()) || unit.work() == Work.POLICY && f[1].equals("EFFECT_OBSERVATION"))
				&& f[2].equals("0") && f[3].equals(f[0] + ".tsv") && seen.add(f[0]), "one replay per native family");
			replayUnit(input, f[0], unit, exact(directory.resolve(f[3]), f[4], 4096), accepted);
			count++;
		}
		throw new IOException("ACADEMY_DISCOVERY_PLAN replay totals missing");
	}

	static RolePolicy replayUnit(Input input, String unit, Unit work, List<String> lines, Map<Phase, String> accepted) throws IOException
	{
		require(lines.size() >= 3 && lines.size() <= 5, "bounded native phase chain");
		final var type = lines.getFirst().split("\t", -1)[0];
		final boolean frameAssessments = type.equals("ACADEMY_POLICY_FAMILY_BATCH/3");
		final boolean policy = frameAssessments || type.equals("ACADEMY_POLICY_FAMILY_BATCH/2");
		final boolean law = type.equals(AcademyInitialObservedLaw072.SCHEMA);
		require(lines.getFirst().equals(String.join("\t", type, input.plan(), input.index(), input.trainer(), unit, NO_CREDIT))
			&& lines.get(1).equals(policy ? "stage\tboundary\tfreshArms\trecoveryArms\tpairedBlocks\tproof\tproofSha256\tfreshFitPreparations"
				+ (frameAssessments ? "\tfreshFrameAssessments" : "")
				: "stage\tboundary\tfreshAttempts\tproof\tproofSha256"), "same native family and phase codec");
		String fit = "-", qual = "-";
		int direction = 0;
		var router = java.util.Optional.<AcademyStockRoleRouter072.Rule>empty();
		RolePolicy selectedRole = null;
		for (int n = 2; n < lines.size(); n++)
		{
			final var stage = Stage.values()[n - 2];
			final var f = lines.get(n).split("\t", -1);
			require(f.length == (frameAssessments ? 9 : policy ? 8 : 5) && f[0].equals(stage.name()) && f[2].equals("0")
				&& (!policy || f[3].equals("0") && f[7].equals("0")) && (!frameAssessments || f[8].equals("0")), "ordered zero-work phase replay");
			final String expected = law ? stage == Stage.FIT ? "FIT_FROZEN" : "COHORT_CALIBRATED" : "ACCEPTED";
			if (!f[1].equals(expected))
			{
				require(n == lines.size() - 1, "open phase cannot authorize a successor");
				return RolePolicy.STOCK;
			}
			final String pin = f[policy ? 6 : 4];
			final String link = f[policy ? 5 : 3].replace('\\', '/');
			require(link.matches("initial-(mechanical|policy|observed-law|effect-outcome)-proofs/[a-f0-9]{64}\\.tsv"),
				"native phase proof from the owned bank");
			final var proof = exact(input.root().resolve(link), pin, 128 * 1024);
			final boolean stock = work.contract().startsWith("STOCK_POLICY/");
			if (policy && stock && input.stockRouter() != AcademyStockRoleRouter072.Profile.NONE)
			{
				final var frozen = AcademyStockRoleRouter072.frozen(input.stockRouter(), proof);
				require(stage == Stage.FIT || frozen.equals(router), "QUAL and BLIND keep the frozen stock role rule");
				router = frozen;
				require(router.isEmpty() ? input.policyEquivalence() && proof.contains(AcademyInitialCurriculum072.POLICY_EQUIVALENCE_ROW)
					: proof.stream().anyMatch(line -> line.startsWith("referenceArmPreference\t") && line.endsWith("\tcandidate\tROUTED_STOCK_ROLE_POLICY")),
					"issued stock role comparison or equivalence");
				direction = router.isPresent() ? 1 : 0;
			}
			else if (policy && (stock ? input.directionalPolicy() : input.directionalProjection()))
			{
				if (stock && input.stockInterventions())
				{
					final var frozen = AcademyStockRoleIntervention072.frozen(proof);
					require(stage == Stage.FIT || frozen == selectedRole, "QUAL and BLIND keep the frozen stock intervention");
					selectedRole = frozen;
				}
				final int proven = stock ? AcademyInitialCurriculumFit072.stockDirection(proof) : AcademyInitialCurriculumFit072.projectedDirection(proof);
				require(proven != 0 || input.policyEquivalence(), "neutral policy needs the frozen equivalence contract");
				require(stage == Stage.FIT || proven == direction, "QUAL and BLIND keep the frozen FIT direction");
				direction = proven;
			}
			phase(input, work, unit, stage, fit, qual, expected, link, proof, policy, law, direction);
			final var previous = accepted.putIfAbsent(new Phase(unit, stage), pin);
			require(previous == null || previous.equals(pin), "conflicting native phase proofs");
			if (stage == Stage.FIT) { fit = pin; }
			if (stage == Stage.QUALIFICATION) { qual = pin; }
		}
		// A partial pass, a stock win and a neutral result all preserve the default dispatcher.
		return selectedRole != null && direction == 1 && lines.size() == 2 + Stage.values().length
			&& accepted.containsKey(new Phase(unit, Stage.BLIND)) ? selectedRole : RolePolicy.STOCK;
	}

	private static void phase(Input in, Unit work, String unit, Stage stage, String fit, String qual, String boundary, String link,
		List<String> content, boolean policy, boolean law, int direction) throws IOException
	{
		require(content.size() >= 5, "replayed native observation proof");
		final String codec = content.getFirst().split("\t", -1)[0];
		final boolean mechanical = link.startsWith("initial-mechanical-proofs/");
		final boolean impact = link.startsWith("initial-effect-outcome-proofs/");
		final String nativeIdentity = policy || impact ? in.trainer() + "\t" + in.trainer() : in.trainer();
		require(content.getFirst().equals(String.join("\t", codec, in.plan(), in.index(), nativeIdentity, unit, fit, qual))
			&& content.stream().anyMatch(line -> line.startsWith("stage\t" + stage.name() + "\t")),
			"same unit, phase, evaluator and frozen predecessors");
		if (mechanical)
		{
			final String conclusion = switch (work.work())
			{
				case APPLICABILITY -> "ADMISSION_WITNESSED";
				case COMPOSITION -> "CALLBACK_ORDER_WITNESSED";
				case PRIVATE_EXECUTOR -> "PRIVATE_DISPATCH_WITNESSED";
				default -> "";
			};
			require(!conclusion.isEmpty() && !policy && !law && content.get(1).startsWith("stage\t" + stage + "\tcontract\t" + work.contract() + "\tscope\t")
				&& content.contains("conclusion\t" + conclusion + "\tnativeCourseCredit\tNONE"), "accepted mechanical gate");
		}
		else if (law)
		{
			require(work.work() == Work.MECHANICAL_LAW && link.startsWith("initial-observed-law-proofs/")
				&& codec.equals(AcademyInitialObservedLaw072.SCHEMA)
				&& content.get(1).startsWith("stage\t" + stage + "\tcontract\t" + work.contract() + "\tscope\t")
				&& content.get(1).endsWith("\tboundary\t" + boundary), "accepted observed-law gate");
		}
		else if (policy)
		{
			require(work.work() == Work.POLICY && link.startsWith("initial-policy-proofs/")
				&& codec.equals("ACADEMY_INITIAL_POLICY_FIT/2")
				&& content.stream().anyMatch(line -> line.startsWith("representativeFixtures\t")
					&& line.endsWith("\tpending\t0\tstrataWithoutFixture\t0"))
				&& (direction != 0 || in.policyEquivalence() && content.contains(AcademyInitialCurriculum072.POLICY_EQUIVALENCE_ROW)
					|| content.stream().anyMatch(line -> line.startsWith("referenceArmPreference\t")
					&& (line.endsWith("\tcandidate\tSTOCK_ROLE_VARIANT") || line.endsWith("\tcandidate\tFOLLOW_CURRENT_STOCK_PROJECTION")))),
				"accepted independent policy gate");
		}
		else
		{
			require(impact && (work.work() == Work.POLICY || work.work() == Work.MECHANICAL_LAW)
				&& content.get(1).startsWith("stage\t" + stage + "\tcontract\t" + work.contract() + "\tscope\t")
				&& content.contains("conclusion\tCONDITIONAL_NUMERIC_IMPACT_CALIBRATED\tnativeCourseCredit\tNONE"),
				"accepted independent numeric or effect gate");
		}
		requireIssuedPhase(in, content, stage, law, policy);
	}

	private static void requireIssuedPhase(Input in, List<String> content, Stage stage, boolean law, boolean policy) throws IOException
	{
		final String columns = law ? "fixture\tseed\tnativeEvidence\t" : "driver\tfixture\tseed\t";
		final int records = java.util.stream.IntStream.range(0, content.size())
			.filter(i -> content.get(i).startsWith(columns)).findFirst().orElse(-1);
		require(records >= 0, "a settled native phase has observation rows");
		boolean observed = false;
		for (String record : content.subList(records + 1, content.size()))
		{
			final var f = record.split("\t", -1);
			final int fixture = law ? 0 : 1;
			final int witness = fixture + 2;
			if (f.length <= witness || !pin(f[witness])) { continue; }
			if (policy && f.length == 8 && f[5].startsWith("PREPARATION_")) { continue; }
			final var issue = in.issued().get(f[fixture]);
			require(issue != null && issue.stage() == stage, "replayed observation stays in its originally issued phase");
			observed = true;
		}
		require(observed, "native phase proof must refer to an observed fixture");
	}

	private static Arms writeRemaining(Path file, Path remaining, Set<Phase> accepted, Map<String, Unit> units, boolean interventions) throws IOException
	{
		long total = 0, open = 0, shared = 0, additional = 0, additionalOpen = 0;
		try (var in = reader(file); var out = writer(remaining))
		{
			require(AcademyInitialCurriculum072.ORDERS.equals(in.readLine()), "exact reduced order columns");
			out.write(AcademyInitialCurriculum072.ORDERS);
			out.write('\n');
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 9, "reduced reservation shape");
				final var stage = Stage.valueOf(f[0]);
				final var assigned = Set.of(f[8].split(",", -1));
				require(units.keySet().containsAll(assigned), "reservation uses declared units");
				final int arms = Integer.parseInt(f[6]);
				require(arms == AcademyInitialCurriculum072.Execution.valueOf(f[1]).arms(), "exact reserved arms");
				total += arms;
				final long done = assigned.stream().filter(unit -> accepted.contains(new Phase(unit, stage))).count();
				if (interventions && stage == Stage.FIT && f[1].equals("POLICY_EPISODE"))
				{
					require(assigned.size() == 1, "one FIT role portfolio per stock fixture");
					final int extra = AcademyStockRoleIntervention072.additionalArms(units.get(assigned.iterator().next()).contract());
					additional += extra;
					if (done == 0) { additionalOpen += extra; }
				}
				if (done == assigned.size()) { continue; }
				open += arms;
				if (done > 0) { shared += arms; }
				out.write(line);
				out.write('\n');
			}
		}
		return new Arms(total, open, shared, additional, additionalOpen);
	}

	private static Members members(Path file, Set<Phase> accepted, Map<String, Unit> units) throws IOException
	{
		final var complete = accepted.stream().map(Phase::unit).distinct()
			.filter(unit -> EnumSet.allOf(Stage.class).stream().allMatch(stage -> accepted.contains(new Phase(unit, stage))))
			.collect(Collectors.toUnmodifiableSet());
		int original = 0, affected = 0, other = 0;
		try (var in = reader(file))
		{
			header(in, AcademyInitialNativeReduction072.MEMBER_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 8 && f[7].equals("NONE"), "non-promoting membership");
				original++;
				if (f[6].isEmpty()) { continue; }
				final Set<String> edges = new HashSet<>(List.of(f[6].split(",", -1)));
				require(units.keySet().containsAll(edges) && !f[3].equals("ORIGINAL_BLIND"), "declared family edges outside original BLIND");
				if (java.util.Collections.disjoint(edges, complete)) { continue; }
				affected++;
				if (!complete.containsAll(edges)) { other++; }
			}
		}
		require(original == AcademyProgram070.DRIVER_COUNT, "complete original driver map");
		return new Members(original, affected, other);
	}

	private static boolean pin(String value) { return value.matches("[a-f0-9]{64}"); }

	static List<String> exact(Path file, String pin, int maximum) throws IOException
	{
		final var path = AcademyCampaign.plain(file);
		require(pin(pin) && Files.isRegularFile(path, NOFOLLOW_LINKS) && Files.size(path) <= maximum && digest(path).equals(pin),
			"exact bounded replay or proof");
		return Files.readAllLines(path);
	}

	private AcademyInitialRemainingWork072() { }
}
