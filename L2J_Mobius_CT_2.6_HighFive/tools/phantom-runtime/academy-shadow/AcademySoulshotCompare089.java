package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.Map;
import java.util.TreeMap;

import org.l2jmobius.gameserver.phantoms.combat.AcademyShadowModel072.Pair;
import org.l2jmobius.gameserver.phantoms.combat.AcademyShadowModel072.Score;

/** Compare the accepted tactical change and the independent paid forecast on the same native hits. */
public final class AcademySoulshotCompare089
{
	private static final String KEY = AcademySoulshot089.KEY;
	private static final String RULE = "SOULSHOT_089/1\tBASIC\t" + KEY + "\tMAE_ON_HIT\tTACTICAL_VS_ACCEPTED\tPAID_STOCK_CONTROL\n"
		+ AcademySoulshot089.INDEX + "\n" + AcademySoulshot089.BASE + "\n" + AcademyGroupPass072.SS_PIN + "\n"
		+ AcademyActionField088.FARM_ENGINE + "\n";

	private static void require(boolean condition, String reason) throws IOException
	{
		if (!condition) { throw new IOException(reason); }
	}

	private static AcademyKnowledge load(Path bank, String name) throws IOException
	{
		String stock = AcademyShadowModel072.SOURCE;
		String scope = digest("ACADEMY_PROTOCOL/069/1\n" + AcademyKnowledge.enginePin() + "\n" + stock + "\n");
		System.out.println(name + " " + AcademyBaseline070.audit(bank, name, scope, stock));
		return AcademyKnowledge.load(bank.resolve(name), stock);
	}

	private static void compare(String data, double factor) throws IOException
	{
		String header = AcademyActionField088.HEADER.replace("\tlanded", "\ttactical\tlanded");
		require(data.startsWith(header + "\n") && data.endsWith("\n"), "Wrong attack schema");
		var exact = new Score();
		var paid = new Score();
		Map<Integer, Double> fights = new TreeMap<>();
		int swings = 0, matches = 0;
		for (String line : data.lines().skip(1).toList())
		{
			var f = line.split("\t", -1);
			require(f.length == 15 && f[12].matches("[01]") && f[13].matches("[01]") && f[8].equals("-"), "Attack");
			double stock = Double.parseDouble(f[9]), tactical = Double.parseDouble(f[11]), damage = Double.parseDouble(f[14]);
			require(stock > 0 && tactical > 0 && damage >= 0 && Double.isFinite(stock + tactical + damage)
				&& (damage > 0) == f[12].equals("1"), "Invalid amount");
			swings++;
			if (!f[7].equals(KEY)) { continue; }
			require(f[4].equals("SS") && f[10].equals("SWORD:NONE"), "Mismatched shot");
			matches++;
			if (damage == 0) { continue; }
			double shadow = tactical * factor;
			exact.accept(new Pair(tactical, shadow), damage, false);
			paid.accept(new Pair(stock, shadow), damage, false);
			fights.merge(Integer.parseInt(f[0]), Math.abs(damage - tactical) - Math.abs(damage - shadow), Double::sum);
		}
		System.out.println("swings=" + swings + " matches=" + matches + " fights=" + fights.size() + " factor=" + factor
			+ " betterFights=" + fights.values().stream().filter(x -> x > 0).count() + " worseFights=" + fights.values().stream().filter(x -> x < 0).count());
		System.out.println("scope\thits\tchanged\tbetter\tworse\tbeforeMAE\tafterMAE");
		System.out.println("tactical\t" + exact + "\npaid\t" + paid);
	}

	// A separate diagnostic for the held-out lesson. It must never be pooled with field attacks.
	private static void blind(Path course, String terminal, double factor) throws IOException
	{
		String manifest = PhantomCombatTrainingCampaign.read(course.resolve("manifest.tsv"), AcademyCampaign.MANIFEST_LIMIT);
		String pin = digest(manifest);
		var ledger = new CombatTrainingCourseLedger(course, pin, AcademyCampaign.Manifest.parse(manifest).limits().episodes(), false);
		require(ledger.active() == null && ledger.proof().equals(terminal), "Unaccepted receipts");
		var score = new Score();
		for (String frame : ledger.closed())
		{
			var fields = frame.split("\n", -1);
			var job = AcademyCampaignPlan.Job.decode(fields[0]);
			if (job.phase() != AcademyObjectivePlan.Phase.BLIND_EFFECT) { continue; }
			require(job.recipe().holdout() && job.objectiveId().equals(AcademySoulshot089.DRIVER), "Wrong holdout");
			String file = String.format(java.util.Locale.ROOT, "receipts/%05d.tsv", job.index());
			String receipt = PhantomCombatTrainingCampaign.read(course.resolve(file), AcademyCampaign.RESULT_LIMIT);
			require(fields[1].equals(digest(receipt)), "Changed receipt");
			var result = AcademyCampaignWorker.decode(receipt, pin, job);
			var opening = result.opening();
			if (opening == null || !opening.effectConsulted() || opening.receiptIndex() < 0
				|| !AcademyAdaptivePlanner.eligibleOutcome(result.outcome())) { continue; }
			var action = result.actions().get(opening.receiptIndex());
			require(action.mechanic().equals("BASIC") && action.context().equals(KEY), "Mismatched opening");
			if (action.opportunity() > 0)
			{ score.accept(new Pair(action.opportunity(), action.opportunity() * factor), action.effective(), false); }
		}
		System.out.println("academyBlind\t" + score);
	}

	public static void main(String[] args) throws Exception
	{
		Path program = Path.of(args[1]).toRealPath(), root = Path.of(args[2]).toRealPath();
		Path frozen = root.resolve("frozen.tsv"), window = root.resolve("soulshot");
		String index = Files.readString(program.resolve("index.tsv"));
		var accepted = AcademyProgram070.decodeIndex(CombatTrainingCourseLedger.checked(index));
		var selection = AcademyReleaseLineage.Selection.decode(Files.readString(program.resolve("executor-selection.tsv")));
		var release = AcademyReleaseLineage.readRelease(program.resolve("records"), selection.release());
		require(release.ordinal() == 89 && release.boundary().index().equals(AcademySoulshot089.INDEX)
			&& accepted.last() >= 46 && accepted.last() <= 47, "Wrong release");
		AcademyProgram070.verifyGroupPass(program, AcademyGroupPass072.read(program, AcademyGroupPass072.selection(89)));
		if (args[0].equals("freeze"))
		{
			require(Files.notExists(window) && Files.isRegularFile(root.getParent().resolve(".codex-owned.json")), "Window exists or scratch missing");
			Files.writeString(frozen, RULE, StandardOpenOption.CREATE_NEW);
			return;
		}
		require(RULE.equals(Files.readString(frozen)), "Rule drift");
		if (args[0].equals("check"))
		{
			var body = Files.readString(program.resolve("admissions/" + AcademyGroupPass072.SS_PIN + ".pass.tsv"));
			for (String invalid : java.util.List.of(body.replace("BASIC_SS", "BASIC"), body + body.lines().skip(1).findFirst().orElseThrow() + "\n"))
			{
				try { AcademyGroupPass072.parse(invalid, AcademySoulshot089.INDEX, AcademyCampaignWorker.SERVITOR_ENGINE); }
				catch (IOException expected) { continue; }
				throw new IOException("Changed or duplicated pass");
			}
			System.out.println("SS_PASS_CHECK_OK");
			return;
		}
		require(args[0].equals("score") && accepted.last() == 47 && Files.notExists(window.resolve("failure.txt"))
			&& Files.notExists(window.resolve("STOP")), "Unclosed pass or observation");
		var seal = Files.readString(window.resolve("sealed.tsv")).stripTrailing().split("\t");
		String data = PhantomCombatTrainingCampaign.read(window.resolve("events.tsv"), 8 << 20);
		require(seal.length == 7 && seal[0].equals("DETACHED") && seal[3].equals(digest(RULE))
			&& seal[4].equals(digest(data)) && Instant.parse(seal[2]).isAfter(Instant.parse(seal[1])), "Unsealed window");
		Path bank = program.resolve("baselines");
		var before = load(bank, AcademySoulshot089.BASE + ".academy");
		var after = load(bank, accepted.baseline());
		require(!before.contains("BASIC", KEY) && index.equals(Files.readString(program.resolve("index.tsv"))), "Duplicate or moving baseline");
		System.out.println("accepted=" + after.contains("BASIC", KEY) + " excluded=" + seal[5] + " window=" + seal[1] + " to " + seal[2]);
		compare(data, after.factor("BASIC", KEY));
		blind(program.getParent().getParent().resolve("courses/070-seg000047"), accepted.terminal(), after.factor("BASIC", KEY));
	}

	private AcademySoulshotCompare089() { }
}
