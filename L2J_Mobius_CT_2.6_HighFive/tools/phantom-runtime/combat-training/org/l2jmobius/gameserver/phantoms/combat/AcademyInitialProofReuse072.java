package org.l2jmobius.gameserver.phantoms.combat;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.digest;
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
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Execution;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Stage;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Carry already justified stock substitutions into an exact compatible initial plan. */
public final class AcademyInitialProofReuse072
{
	private static final String CONTRACT = "ACADEMY_INITIAL_STOCK_PROOF_REUSE/1";
	private static final String ORDERS = "initial-orders.tsv";
	private static final String CUTS = "reused-stock-substitutions.tsv";
	private static final String BLIND = "original-blind.tsv";

	private record Source(Path path, String pin, List<String> rows)
	{
		String value(String key) throws IOException { return field(rows, key); }
		Path file(String name) throws IOException { return table(path, rows, name); }
	}

	private record Slot(Stage phase, String driver, String fixture) { }

	private record Order(String line, Stage stage, Execution execution, String driver, String fixture, int replicate, String units)
	{
		Slot slot() { return new Slot(stage, driver, fixture); }
		boolean primitive() { return execution == Execution.PRIMITIVE; }
	}

	private record Cuts(Set<Order> roll, Set<Order> conditional, Set<Order> setup) { }

	public static void main(String[] args) throws Exception
	{
		require(args.length == 14 && args[13].matches("[a-z][a-z0-9-]{0,39}")
			&& Boolean.getBoolean("phantom.academy.standalone") && !Boolean.getBoolean("phantom.academy.live"),
			"<owned run> <previous plan> <SHA> <roll reduction> <SHA> <conditional reduction> <SHA> <setup reduction> <SHA>"
				+ " <current plan> <SHA> <current continuation cost> <SHA> <new reduced agenda>");
		DatabaseFactory.disableForProcess();
		final var root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final var previous = source(root, args[1], args[2], AcademyInitialCurriculum072.SCHEMA);
		final var roll = source(root, args[3], args[4], AcademyInitialNativeReduction072.SCHEMA);
		final var conditional = source(root, args[5], args[6], AcademyInitialNativeReduction072.SCHEMA);
		final var setup = source(root, args[7], args[8], AcademyInitialNativeReduction072.SCHEMA);
		final var current = source(root, args[9], args[10], AcademyInitialCurriculum072.SCHEMA);
		final var cost = source(root, args[11], args[12], "ACADEMY_INITIAL_RETAINED_CONTINUATIONS/1");
		for (String key : List.of("index", "environment", "catalogue", "sourceWave", "scope", "acceptedActualClosures",
			"stockRollContract", "stockInstantRollContract", "stockRollMinimumPerPhase", "stockInitialPreparationEngineParent",
			"applicabilityFeedback", "independentOriginalBlind"))
		{
			require(previous.value(key).equals(current.value(key)), "stock proof reuse preserves " + key);
		}
		final var blind = digest(current.file(BLIND));
		require(blind.equals(digest(previous.file(BLIND))) && current.value("independentOriginalBlind").equals("" + AcademyProgram070.HOLDOUT_COUNT)
			&& AcademyInitialEvidence072.rankSource(previous.rows()).equals(AcademyInitialEvidence072.rankSource(current.rows())),
			"same exact ranks and independent holdouts");
		final var base = roll.value("base").split("\t", 4);
		require(base.length == 4 && base[0].equals(previous.pin()) && base[2].equals(previous.value("index"))
			&& base[3].equals(previous.value("environment")), "previous proof chain is bound to its original compiler plan");
		for (var revision : List.of(roll, conditional, setup))
		{
			require(revision.value("base").equals(roll.value("base")) && revision.value("newCourseReceipts").equals("0")
				&& revision.value("independentOriginalBlind").equals(AcademyProgram070.HOLDOUT_COUNT + "\t" + blind), "immutable stock reduction lineage");
		}
		require(conditional.value("parentReduction").equals(roll.pin() + "\tACADEMY_INITIAL_CONDITIONAL_WORK/1")
			&& setup.value("parentReduction").equals(conditional.pin() + "\t" + AcademyInitialSetupInputs072.CONTRACT)
			&& conditional.value("modelScope").equals(AcademyConditionalEffects072.SCHEMA + "\tIMPACT_STATE_PROVIDED\tNATIVE_ANCHOR_RETAINED\tNO_COURSE_CREDIT")
			&& cost.value("nativePlan").split("\t", -1)[0].equals(current.pin()) && cost.value("index").equals(current.value("index")),
			"certified proofs in order and cost of the exact current plan");
		try (var channel = FileChannel.open(root.resolve("initial-fit.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE, NOFOLLOW_LINKS);
			var lease = AcademyReleaseLineage.exclusive(channel))
		{
			reuse(root, root.resolve(args[13]), previous, roll, conditional, setup, current, cost, blind);
		}
	}

	private static Source source(Path root, String name, String pin, String schema) throws IOException
	{
		final var path = AcademyCampaign.plain(Path.of(name));
		require(path.startsWith(root) && !path.equals(root), "owned proof source");
		return new Source(path, pin, manifest(path, pin, schema));
	}

	private static List<Order> orders(Source source) throws IOException
	{
		final var rows = new ArrayList<Order>();
		final var unique = new HashSet<String>();
		try (var in = reader(source.file(ORDERS)))
		{
			require(AcademyInitialCurriculum072.ORDERS.equals(in.readLine()), "sealed native order schema");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 9 && unique.add(f[5]), "exact unique native reservation");
				final var execution = Execution.valueOf(f[1]);
				require(Integer.parseInt(f[6]) == execution.arms() && Integer.parseInt(f[7]) > 0, "real physical arms and scene duration");
				rows.add(new Order(line, Stage.valueOf(f[0]), execution, f[2], f[3], Integer.parseInt(f[4]), f[8]));
			}
		}
		return rows;
	}

	private static long arms(List<Order> orders)
	{
		return orders.stream().mapToLong(order -> order.execution().arms()).sum();
	}

	private static Set<Order> removed(List<Order> before, List<Order> after, Source evidence) throws IOException
	{
		final var cuts = new HashSet<Order>();
		int next = 0;
		for (var source : before)
		{
			if (next < after.size() && after.get(next).equals(source)) { next++; }
			else
			{
				require(source.primitive(), "prior stock proof only displaced a primitive order");
				cuts.add(source);
			}
		}
		final var counts = evidence.value("wholeNativeJobsBeforeDisplacedAfter").split("\t", -1);
		require(next == after.size() && counts.length == 3 && arms(after) == Long.parseLong(counts[2])
			&& Long.parseLong(counts[0]) - Long.parseLong(counts[1]) == arms(after), "complete previous reduction without reordered native observations");
		return cuts;
	}

	private static Map<Slot, Order> primaries(List<Order> agenda) throws IOException
	{
		final var result = new HashMap<Slot, Order>();
		for (var order : agenda)
		{
			if (order.primitive() && order.replicate() == 0)
			{
				require(result.putIfAbsent(order.slot(), order) == null, "one exact primary per scene and phase");
			}
		}
		return result;
	}

	private static void reuse(Path root, Path output, Source previous, Source roll, Source conditional, Source setup,
		Source current, Source cost, String blind) throws IOException
	{
		final var oldOrders = orders(previous);
		final var rolled = orders(roll);
		final var conditionallyReduced = orders(conditional);
		final var priorRemaining = orders(setup);
		final var cuts = new Cuts(removed(oldOrders, rolled, roll), removed(rolled, conditionallyReduced, conditional),
			removed(conditionallyReduced, priorRemaining, setup));
		final var rollUnits = AcademyInitialNativeReduction072.units(current.path(), current.rows(), "STOCK_ROLL");
		final var lawUnits = AcademyInitialNativeReduction072.units(current.path(), current.rows(), "MECHANICAL_LAW");
		final var setupUnits = AcademyInitialNativeReduction072.units(current.path(), current.rows(), "APPLICABILITY");
		require(rollUnits.equals(AcademyInitialNativeReduction072.units(previous.path(), previous.rows(), "STOCK_ROLL"))
			&& roll.value("conditionedStockFamiliesQualified").equals(rollUnits.size() + "\t" + rollUnits.size()),
			"same stock roll families with all their original phase proofs");
		roll.file("model-substitutions.tsv");
		conditional.file("conditional-substitutions.tsv");
		conditional.file("conditional-parity.tsv");
		setup.file(AcademyInitialSetupInputs072.REDUCTIONS);
		final Path setupFacts = setup.file(AcademyInitialSetupInputs072.PROOFS);
		final var planned = orders(current);
		final long physical = arms(planned);
		require(physical == Long.parseLong(cost.value("nativeOrders").split("\t", -1)[0])
			&& physical == Long.parseLong(current.value("plannedEligibleUnitsIfEachOrderSucceeds")), "current cost uses the exact physical agenda");
		final var priorAnchors = primaries(priorRemaining);
		final var currentAnchors = primaries(planned);
		final var protectedFixtures = new HashSet<>(AcademyInitialEvidence072.issued(root).keySet());
		try (var in = reader(current.file(BLIND)))
		{
			require("driver\tfitFixture\tblindFixture\tjobsPerStage".equals(in.readLine()), "independent original BLIND");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 4, "original holdout receipt boundary");
				protectedFixtures.add(f[1]);
				protectedFixtures.add(f[2]);
			}
		}

		require(Files.notExists(output, NOFOLLOW_LINKS), "new stock proof reuse output");
		Files.createDirectory(output);
		final var counts = new TreeMap<String, Long>();
		long reused = 0;
		try (var out = writer(output.resolve(ORDERS)); var proof = writer(output.resolve(CUTS)))
		{
			out.write(AcademyInitialCurriculum072.ORDERS);
			out.newLine();
			row(proof, "stage", "driver", "fixture", "replicate", "units", "proof", "sourceReduction");
			for (var order : planned)
			{
				Source evidence = null;
				String basis = "";
				if (order.primitive() && !protectedFixtures.contains(order.fixture()))
				{
					if (order.replicate() == 0 && cuts.roll().contains(order) && rollUnits.containsKey(order.units()))
					{
						evidence = roll;
						basis = "QUALIFIED_STOCK_ROLL";
					}
					else if (order.replicate() > 0 && cuts.conditional().contains(order) && lawUnits.containsKey(order.units())
						&& currentAnchors.get(order.slot()) != null && currentAnchors.get(order.slot()).equals(priorAnchors.get(order.slot())))
					{
						evidence = conditional;
						basis = "CONDITIONAL_STATE_WITH_NATIVE_ANCHOR";
					}
					else if (order.replicate() == 0 && cuts.setup().contains(order) && computedSetup(order, setupUnits, setupFacts))
					{
						evidence = setup;
						basis = "STOCK_SETUP_DECLARATION";
					}
				}
				if (evidence == null)
				{
					out.write(order.line());
					out.newLine();
					continue;
				}
				reused++;
				counts.merge(order.stage() + "/" + basis, 1L, Long::sum);
				row(proof, order.stage(), order.driver(), order.fixture(), order.replicate(), order.units(), basis, evidence.pin());
			}
		}

		final var range = cost.value("sharedCurrentPhaseConditionalInitialJobs").split("\t", -1);
		require(range.length == 2 && Long.parseLong(range[1]) >= Long.parseLong(range[0]) && Long.parseLong(range[0]) >= reused,
			"existing conditional budget and independently reused physical arms");
		final var summary = new StringWriter();
		try (var out = new BufferedWriter(summary))
		{
			row(out, AcademyInitialNativeReduction072.SCHEMA);
			row(out, "base", current.pin(), cost.pin(), current.value("index"), current.value("environment"));
			row(out, "proofReuse", CONTRACT, previous.pin(), roll.pin(), conditional.pin(), setup.pin(), "EXACT_UNISSUED_ORDER_ONLY");
			for (String key : List.of("scope", "acceptedActualClosures", "modelInputsToEvaluate", "rateAssumption", "qualifiedFullCourseEta"))
			{
				row(out, key, cost.value(key));
			}
			row(out, "independentOriginalBlind", AcademyProgram070.HOLDOUT_COUNT, blind);
			row(out, "wholeNativeJobsBeforeDisplacedAfter", physical, reused, physical - reused);
			row(out, "conditionalRemainingIncludingRetainedHistory", Long.parseLong(range[0]) - reused, Long.parseLong(range[1]) - reused);
			if (cost.rows().stream().anyMatch(line -> line.startsWith("policyFirstConditionalInitialJobs\t")))
			{
				final var initial = cost.value("policyFirstConditionalInitialJobs").split("\t", -1);
				require(initial.length == 2 && Long.parseLong(initial[0]) >= reused && Long.parseLong(initial[1]) >= Long.parseLong(initial[0])
					&& Long.parseLong(initial[0]) <= Long.parseLong(range[0]) && Long.parseLong(initial[1]) <= Long.parseLong(range[1]),
					"family-first budget postpones only exact history");
				row(out, "conditionalRemainingPolicyFirst", Long.parseLong(initial[0]) - reused, Long.parseLong(initial[1]) - reused,
					digest(cost.file(AcademyInitialContinuations072.ROUTING)), "EXACT_FIT_FALLBACK_RETAINED");
			}
			for (var credit : counts.entrySet()) { row(out, "reusedPhysicalArms", credit.getKey(), credit.getValue()); }
			row(out, "reductionReader", AcademyCampaign.trainerPin());
			row(out, "newCourseReceipts", 0);
			for (String name : List.of(ORDERS, CUTS)) { row(out, "fileSha256", name, digest(output.resolve(name))); }
		}
		StockCombatTrainingCapture.requireDatabaseFree();
		AcademyCourseStorage.seal(output.resolve("summary.tsv"), summary.toString(), 64 * 1024);
	}

	private static boolean computedSetup(Order order, Map<String, String> units, Path facts) throws IOException
	{
		for (String id : order.units().split(","))
		{
			if (!units.getOrDefault(id, "").startsWith("setup/") || !AcademyInitialSetupInputs072.declares(facts, id)) { return false; }
		}
		return true;
	}

	private AcademyInitialProofReuse072() { }
}
