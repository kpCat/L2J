package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;

import org.l2jmobius.gameserver.phantoms.combat.AcademyShadowModel072.Pair;
import org.l2jmobius.gameserver.phantoms.combat.AcademyShadowModel072.Score;

/** Predeclared one-window comparison, extended once only for insufficient coverage. */
public final class AcademyPaidCompare090
{
	private final Score hits = new Score();
	private final Score critical = new Score();
	private final Score normal = new Score();
	private final Map<String, Double> fights = new TreeMap<>();
	private final StringBuilder evidence = new StringBuilder();
	private int swings, excluded, ordinary;
	private Instant last;

	private static void require(boolean ok, String message) throws IOException
	{
		if (!ok) { throw new IOException("PAID_FIELD " + message); }
	}

	private void observe(int window, String line, double factor) throws IOException
	{
		String[] f = line.split("\t", -1);
		require(f.length == 9 && f[0].matches("[1-9][0-9]*") && f[6].matches("[01]") && f[7].matches("[01]"), "schema");
		double stock = Double.parseDouble(f[4]), corrected = Double.parseDouble(f[5]), damage = Double.parseDouble(f[8]);
		require(stock > 0 && corrected == stock * factor && damage >= 0 && Double.isFinite(stock + corrected + damage)
			&& (damage > 0) == f[6].equals("1") && (damage > 0 || f[7].equals("0")), "forecast or settlement");
		swings++;
		if (damage == 0) { return; }
		var pair = new Pair(stock, corrected);
		hits.accept(pair, damage, false);
		(f[7].equals("1") ? critical : normal).accept(pair, damage, false);
		fights.merge(window + "/" + f[0], Math.abs(damage - stock) - Math.abs(damage - corrected), Double::sum);
	}

	private boolean enough() { return hits.size() >= 24 && fights.size() >= 5; }

	private void readWindow(Path root, int window, double factor) throws IOException
	{
		Path dir = root.resolve("blind" + window);
		require(!Files.exists(dir.resolve("failure.txt")) && !Files.exists(dir.resolve("STOP")), "interrupted window");
		String seal = PhantomCombatTrainingCampaign.read(dir.resolve("sealed.tsv"), 1024);
		String data = PhantomCombatTrainingCampaign.read(dir.resolve("events.tsv"), 8 << 20);
		String[] f = seal.stripTrailing().split("\t", -1);
		require(f.length == 7 && f[0].equals("DETACHED") && f[3].equals(AcademyPaidField090.MODEL)
			&& f[4].equals(digest(data)) && data.startsWith(AcademyPaidField090.HEADER + "\n") && data.endsWith("\n"), "unsealed attacks");
		Instant start = Instant.parse(f[1]), end = Instant.parse(f[2]);
		require((last == null || start.isAfter(last)) && Duration.between(start, end).toSeconds() >= 1800, "window overlap or duration");
		int lost = Integer.parseInt(f[5]), count = Integer.parseInt(f[6]);
		require(lost >= 0 && count >= data.lines().count() - 1, "counters");
		for (String line : data.lines().skip(1).toList()) { observe(window, line, factor); }
		evidence.append("blind").append(window).append('\t').append(seal);
		last = end;
		ordinary += count;
		excluded += lost;
	}

	private String summary()
	{
		long better = fights.values().stream().filter(v -> v > 0).count();
		long worse = fights.values().stream().filter(v -> v < 0).count();
		String decision = !enough() ? "INSUFFICIENT" : hits.learned() < hits.baseline() && better > worse ? "OBSERVED_GAIN" : "NO_CONSISTENT_GAIN";
		return "SHADOW_ONLY\t" + decision + "\nordinary=" + ordinary + " exact=" + swings + " lost=" + excluded
			+ " fights=" + fights.size() + " better=" + better + " worse=" + worse
			+ "\nscope\thits\tchanged\tbetter\tworse\tstockMAE\tcorrectedMAE\nall\t" + hits + "\nnormal\t" + normal + "\ncritical\t" + critical + "\n";
	}

	private static void check() throws IOException
	{
		var low = Collections.nCopies(24, .8);
		require(AcademyPaidCalibration072.fit(low) == .9 && AcademyPaidCalibration072.improves(.9, low)
			&& !AcademyPaidCalibration072.improves(.9, Collections.nCopies(24, 1.2))
			&& AcademyPaidCalibration072.fit(Collections.nCopies(24, 1.01)) == 1, "calibration gates");
		var test = new AcademyPaidCompare090();
		String prefix = "1\t18\t6\t20532\t100\t";
		test.observe(1, prefix + "90\t0\t0\t0", .9);
		test.observe(1, prefix + "90\t1\t1\t200", .9);
		require(test.hits.size() == 1 && test.critical.size() == 1 && test.hits.learned() == 110 && !test.enough(), "miss or critical");
		var clustered = new AcademyPaidCompare090();
		for (int i = 0; i < 24; i++) { clustered.observe(1, prefix + "90\t1\t0\t90", .9); }
		require(clustered.summary().startsWith("SHADOW_ONLY\tINSUFFICIENT\n"), "one fight is not independent coverage");
		for (int i = 2; i <= 5; i++) { clustered.observe(1, i + "\t18\t6\t20532\t100\t90\t1\t0\t100", .9); }
		require(clustered.hits.learned() < clustered.hits.baseline()
			&& clustered.summary().startsWith("SHADOW_ONLY\tNO_CONSISTENT_GAIN\n"), "one long fight dominated score");
		for (int i = 6; i <= 9; i++) { clustered.observe(1, i + "\t18\t6\t20532\t100\t90\t1\t0\t90", .9); }
		require(clustered.summary().startsWith("SHADOW_ONLY\tOBSERVED_GAIN\n"), "consistent gain");
		try { test.observe(1, prefix + "99\t1\t0\t99", .9); }
		catch (IOException expected) { System.out.println("PAID_SS_CHECK_OK"); return; }
		throw new IOException("PAID_FIELD accepted a different prediction");
	}

	public static void main(String[] args) throws Exception
	{
		if (args.length == 1 && args[0].equals("check")) { check(); return; }
		Path program = Path.of(args[1]).toRealPath(), root = Path.of(args[2]).toRealPath();
		String frozen = PhantomCombatTrainingCampaign.read(root.resolve("frozen.tsv"), 1024);
		require(digest(frozen).equals(AcademyPaidField090.MODEL) && digest(Files.readString(program.resolve("index.tsv")))
			.equals(AcademyPaidForecast072.INDEX), "changed model or index");
		double factor = AcademyPaidForecast072.factor(frozen);
		var run = new AcademyPaidCompare090();
		run.readWindow(root, 1, factor);
		boolean second = Files.exists(root.resolve("blind2"));
		if (second)
		{
			require(!run.enough(), "unplanned extra window");
			run.readWindow(root, 2, factor);
		}
		String report = frozen + run.evidence + run.summary();
		System.out.print(report);
		if ("retain".equals(args[0]))
		{
			require(run.enough() || second, "second window required");
			String pin = digest(report);
			AcademyCourseStorage.seal(program.resolve("admissions").resolve(pin + ".paid-shadow.tsv"), report, 4096);
			System.out.println("PAID_SHADOW_EVIDENCE " + pin);
		}
		else { require("score".equals(args[0]), "mode"); }
	}

	private AcademyPaidCompare090() { }
}
