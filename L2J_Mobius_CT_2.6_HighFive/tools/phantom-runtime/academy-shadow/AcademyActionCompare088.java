package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.l2jmobius.gameserver.phantoms.combat.AcademyShadowModel072.Pair;
import org.l2jmobius.gameserver.phantoms.combat.AcademyShadowModel072.Score;

/** Compare approved BASIC/CHOICE keys on one prospective set of real attacks.
 * A separate field-only calibration is never published or passed to the trainer. */
public final class AcademyActionCompare088
{
	private static final String RULE = "ACTION_088/1\tBASIC_MAE_ON_HIT\tCHOICE_0_3:3_EXACT\tFIELD_MEDIAN_24_5_ITEM_SHOT_0.90_1.10";

	private record Attack(int fight, String bucket, String context, String choice, double stock, double damage) { }
	private record Window(Instant start, Instant end, String hash, int lost, int uses, List<Attack> attacks) { }

	private static void require(boolean valid, String message) throws IOException
	{
		if (!valid) { throw new IOException(message); }
	}

	private static Window read(Path root, String rule) throws Exception
	{
		var seal = Files.readString(root.resolve("sealed.tsv")).stripTrailing().split("\t");
		String data = PhantomCombatTrainingCampaign.read(root.resolve("events.tsv"), 8 << 20);
		require(seal.length == 7 && seal[0].equals("DETACHED") && seal[3].equals(rule) && seal[4].equals(digest(data))
			&& !Files.exists(root.resolve("failure.txt")) && !Files.exists(root.resolve("STOP"))
			&& data.startsWith(AcademyActionField088.HEADER + "\n"), "Incomplete window or changed observations");
		var list = new ArrayList<Attack>();
		for (String line : data.lines().skip(1).toList())
		{
			String[] f = line.split("\t", -1);
			require(f.length == 14 && f[4].matches("SS|NONE") && f[11].matches("[01]") && f[12].matches("[01]")
				&& Integer.parseInt(f[2]) >= 1 && Integer.parseInt(f[2]) <= 85, "Unexpected attack");
			double stock = Double.parseDouble(f[9]), damage = Double.parseDouble(f[13]);
			require(stock > 0 && Double.isFinite(stock) && Double.isFinite(damage) && damage >= 0
				&& (damage > 0) == f[11].equals("1"), "Invalid outcome");
			boolean study = Integer.parseInt(f[2]) <= 19 && f[10].equals("SWORD:NONE");
			require(study ? f[7].equals("PVE/UNMODELED:T0") || f[7].startsWith("PVE/READY/W:SWORD:NONE:" + f[4] + ":")
				&& AcademyKnowledge.publishable("BASIC", f[7]) : f[7].equals("CONTROL") && f[8].equals("-"), "Invalid forecast key");
			require(f[8].equals("-") || AcademyKnowledge.policyRelation(AcademyKnowledge.Product.CHOICE, f[8])
				&& f[8].contains("|0:0:") && f[8].contains("|3:3:"), "Unexpected choice key");
			list.add(new Attack(Integer.parseInt(f[0]), f[3] + ":" + f[4], f[7], f[8], stock, damage));
		}
		var result = new Window(Instant.parse(seal[1]), Instant.parse(seal[2]), seal[4], Integer.parseInt(seal[5]), Integer.parseInt(seal[6]), list);
		require(result.end().isAfter(result.start()) && result.lost() >= 0 && result.uses() >= 0, "Invalid window");
		return result;
	}

	private static double median(List<Double> values)
	{
		values.sort(Double::compare);
		return (values.get((values.size() - 1) / 2) + values.get(values.size() / 2)) / 2;
	}

	// Each encounter has one vote, independent of the number of blows it took.
	private static Map<String, Double> calibrate(List<Attack> rows)
	{
		var groups = new TreeMap<String, Map<Integer, List<Double>>>();
		for (var row : rows)
		{
			if (row.damage() > 0 && !row.context().equals("CONTROL"))
			{
				groups.computeIfAbsent(row.bucket(), k -> new TreeMap<>()).computeIfAbsent(row.fight(), i -> new ArrayList<>())
					.add(row.damage() / row.stock());
			}
		}
		var model = new TreeMap<String, Double>();
		groups.forEach((bucket, fights) ->
		{
			if (fights.size() < 5 || fights.values().stream().mapToInt(List::size).sum() < 24) { return; }
			List<Double> ratios = new ArrayList<>();
			fights.values().forEach(values -> ratios.add(median(values)));
			model.put(bucket, Math.clamp(median(ratios), .9, 1.1));
		});
		return model;
	}

	private static AcademyKnowledge load(Path bank, String name) throws Exception
	{
		String stock = AcademyShadowModel072.SOURCE;
		String scope = digest("ACADEMY_PROTOCOL/069/1\n" + AcademyKnowledge.enginePin() + "\n" + stock + "\n");
		System.out.println(name + " " + AcademyBaseline070.audit(bank, name, scope, stock));
		return AcademyKnowledge.load(bank.resolve(name), stock);
	}

	private static void check() throws Exception
	{
		var rows = new ArrayList<Attack>();
		for (int i = 0; i < 24; i++) { rows.add(new Attack(i % 4, "2369:SS", "-", "-", 100, 80)); }
		require(calibrate(rows).isEmpty(), "Four fights cannot authorize a bucket");
		rows.add(new Attack(4, "2369:NONE", "-", "-", 100, 80));
		rows.add(new Attack(4, "2369:SS", "-", "-", 100, 0));
		rows.add(new Attack(4, "2369:SS", "CONTROL", "-", 100, 80));
		require(calibrate(rows).isEmpty(), "Charge and hit isolation");
		rows.add(new Attack(4, "2369:SS", "-", "-", 100, 95));
		require(calibrate(rows).equals(Map.of("2369:SS", .9)), "Bounded median");
		System.out.println("ACTION_088_SCORE_CHECK_OK");
	}

	private static int preferred(AcademyKnowledge knowledge, String key)
	{
		var relation = knowledge.relation(key);
		return relation == null || relation.preference() == 0 ? 0 : relation.winner();
	}

	private static void score(Window window, AcademyKnowledge before, AcademyKnowledge after, Map<String, Double> pilot)
	{
		var all = new Score();
		var exact = new Score();
		var calibration = new Score();
		var control = new Score();
		var fights = new HashSet<Integer>();
		var calibrated = new TreeMap<Integer, Double>();
		int options = 0, ready = 0, matches = 0, switches = 0, skills = 0, controls = 0;
		for (var row : window.attacks())
		{
			if (row.context().equals("CONTROL"))
			{
				controls++;
				if (row.damage() > 0) { control.accept(new Pair(row.stock(), row.stock()), row.damage(), false); }
				continue;
			}
			fights.add(row.fight());
			if (!row.choice().equals("-"))
			{
				options++;
				if (after.relation(row.choice()) != null) { matches++; }
				int choice = preferred(after, row.choice());
				if (choice != preferred(before, row.choice())) { switches++; }
				if (choice == 3) { skills++; }
			}
			if (row.damage() == 0) { continue; }
			if (row.context().startsWith("PVE/READY/")) { ready++; }
			double old = row.stock() * before.factor("BASIC", row.context());
			double current = row.stock() * after.factor("BASIC", row.context());
			all.accept(new Pair(old, current), row.damage(), false);
			if (old != current) { exact.accept(new Pair(old, current), row.damage(), false); }
			if (pilot.containsKey(row.bucket()))
			{
				double projected = row.stock() * pilot.get(row.bucket());
				calibration.accept(new Pair(old, projected), row.damage(), false);
				calibrated.merge(row.fight(), Math.abs(row.damage() - old) - Math.abs(row.damage() - projected), Double::sum);
			}
		}
		System.out.println("studyAttacks=" + (window.attacks().size() - controls) + " encounters=" + fights.size() + " readyHits=" + ready
			+ " controls=" + controls + " excluded=" + window.lost());
		System.out.println("choiceOpportunities=" + options + " matched=" + matches + " changed=" + switches
			+ " recommendSkill=" + skills + " observedSkillUses=" + window.uses());
		System.out.println("scope\thits\tchanged\tbetter\tworse\tbeforeMAE\tafterMAE");
		System.out.println("accepted\t" + all + "\nacceptedChanged\t" + exact + "\nfieldOnly\t" + calibration + "\ncontrol\t" + control);
		System.out.println("pilotFights=" + calibrated.size() + " better=" + calibrated.values().stream().filter(d -> d > 0).count()
			+ " worse=" + calibrated.values().stream().filter(d -> d < 0).count());
	}

	// Secondary experiment, only after the original test was closed. Keep exact production
	// keys separate. The only changed input is the charge on the same frontal sword hit.
	private static void transfer(String label, Window test, AcademyKnowledge before)
	{
		String source = AcademyShadowModel072.BASIC;
		String charged = source.replace(":NONE:FRONT:", ":SS:FRONT:");
		var result = new Score();
		var gains = new TreeMap<Integer, Double>();
		for (var row : test.attacks())
		{
			if (!charged.equals(row.context()) || row.damage() == 0 || before.contains("BASIC", charged)) { continue; }
			double candidate = row.stock() * before.factor("BASIC", source);
			result.accept(new Pair(row.stock(), candidate), row.damage(), false);
			gains.merge(row.fight(), Math.abs(row.damage() - row.stock()) - Math.abs(row.damage() - candidate), Double::sum);
		}
		System.out.println(label + "\t" + result);
		System.out.println(label + "Fights=" + gains.size() + " better=" + gains.values().stream().filter(g -> g > 0).count()
			+ " worse=" + gains.values().stream().filter(g -> g < 0).count());
	}

	public static void main(String[] args) throws Exception
	{
		if (args.length == 1 && args[0].equals("check")) { check(); return; }
		Path program = Path.of(args[1]).toRealPath(), root = Path.of(args[2]).toRealPath();
		var train = read(root.resolve("selection"), "-");
		var pilot = calibrate(train.attacks());
		String pass = AcademyGroupPass072.selection(88);
		String model = String.join("\n", RULE, AcademyActionScenes088.BASE, pass, train.hash(), pilot.toString()) + "\n";
		boolean transfer = args[0].equals("freeze-charge") || args[0].equals("score-charge");
		boolean archived = !transfer && Files.isRegularFile(root.resolve("initial.tsv"));
		Path frozen = root.resolve(archived ? "initial.tsv" : "frozen.tsv");
		Window prior = train;
		if (transfer)
		{
			require(model.equals(Files.readString(root.resolve("initial.tsv"))), "Original model changed");
			prior = read(root.resolve("initial"), digest(model));
			require(prior.start().isAfter(train.end()), "First window overlaps training");
			String receipt = Files.readString(program.getParent().getParent().resolve("courses/070-seg000045/programme-contribution.tsv"));
			require(digest(receipt).equals("3609517e8754c6d81db39b6cdf66986ae841acfc1cd96525183ad8c18b4eb6d2")
				&& AcademyRepository.Contribution.parse(receipt).rows().contains("BASIC\t" + AcademyShadowModel072.BASIC + "\t0.9\t24\t24"),
				"Unverified BASIC receipt");
			model += "CHARGE_ONLY\tNONE_TO_SS\tFRONT\t0.9\t" + digest(receipt) + "\t" + prior.hash() + "\n";
		}
		require(digest(Files.readString(program.resolve("admissions/" + pass + ".pass.tsv"))).equals(pass), "Selection changed");
		System.out.println("selection=" + train.attacks().size() + " fieldOnly=" + pilot + " rule=" + digest(model));
		if (args[0].equals("freeze") || args[0].equals("freeze-charge"))
		{
			require(!archived && !Files.exists(root.resolve("blind")), "Test window already opened");
			Files.writeString(frozen, model, StandardOpenOption.CREATE_NEW);
			return;
		}
		require((args[0].equals("score") || args[0].equals("score-charge")) && model.equals(Files.readString(frozen)), "Rule drift");
		var test = read(root.resolve(archived ? "initial" : "blind"), digest(model));
		require(test.start().isAfter(prior.end()) && !test.hash().equals(prior.hash()), "Overlapping windows");
		String index = Files.readString(program.resolve("index.tsv"));
		var accepted = AcademyProgram070.decodeIndex(CombatTrainingCourseLedger.checked(index));
		var selection = AcademyReleaseLineage.Selection.decode(Files.readString(program.resolve("executor-selection.tsv")));
		var release = AcademyReleaseLineage.readRelease(program.resolve("records"), selection.release());
		require(release.ordinal() == 88 && release.boundary().index().equals(AcademyActionScenes088.INDEX)
			&& accepted.last() >= 44 && accepted.last() <= 46, "Wrong release");
		AcademyProgram070.verifyGroupPass(program, AcademyGroupPass072.read(program, pass));
		Path bank = program.resolve("baselines");
		var before = load(bank, AcademyActionScenes088.BASE + ".academy");
		var after = load(bank, accepted.baseline());
		require(index.equals(Files.readString(program.resolve("index.tsv"))), "Index moved");
		System.out.println("acceptedSegment=" + accepted.last() + " control=" + test.start() + " to " + test.end());
		score(test, before, after, pilot);
		if (transfer)
		{
			require(before.factor("BASIC", AcademyShadowModel072.BASIC) == .9, "Wrong source");
			transfer("prospectiveCharge", test, before);
			// The first window motivated the hypothesis. Always report it separately.
			transfer("exploratoryReplay", prior, before);
		}
	}

	private AcademyActionCompare088() { }
}
