package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyFieldScenes087.BASE;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.l2jmobius.gameserver.phantoms.combat.AcademyKnowledge.ComponentEstimate;
import org.l2jmobius.gameserver.phantoms.combat.AcademyShadowModel072.Pair;
import org.l2jmobius.gameserver.phantoms.combat.AcademyShadowModel072.Score;

/** Pair old and proposed HIT predictions on an independent time window.
 * Only individually accepted recipients authorize shadow transfer. Never writes learned data. */
public final class AcademyFieldCompare087
{
	private static final String HIT = "!" + AcademyHitFamilyFit072.COMPONENT;
	private static final double STOCK = .981;
	private static final double PROPOSAL = 23d / 24;
	private static final String RULE = "FIELD_087/1\tHIT\tSINGLE\tLEVEL_1_19\tNONE\tSWORD,BLUNT\tREADY\t0.981\t23/24\tTWO_RECIPIENTS_PER_WEAPON\tBRIER";
	private static final String DONOR = "5e74679a4c1eb3d5e427610245b239de29bca0bf1ea9fad52b0f57d1c217ad48";

	private static void require(boolean test, String reason) throws IOException
	{
		if (!test) { throw new IOException(reason); }
	}

	private static Map<String, ComponentEstimate> rows(Path program, String name) throws IOException
	{
		final var bank = program.resolve("baselines");
		final String stock = AcademyShadowModel072.SOURCE;
		final String scope = digest("ACADEMY_PROTOCOL/069/1\n" + AcademyKnowledge.enginePin() + "\n" + stock + "\n");
		final var summary = AcademyBaseline070.audit(bank, name, scope, stock);
		final var rows = new TreeMap<String, ComponentEstimate>();
		AcademyKnowledge.load(bank.resolve(name), stock).forEachComponent(row -> rows.put(row.feature(), row));
		System.out.println(name + " " + summary);
		return rows;
	}

	private static String rules(Path root, String pass, boolean hitOnly) throws Exception
	{
		final String selection = AcademyFieldScenes087.sealed(root.resolve("selection"), "-");
		return (hitOnly ? RULE.replace("\tREADY\t", "\tHIT_COMPONENT_T0\t") : RULE)
			+ "\n" + BASE + "\n" + digest(pass) + "\n" + digest(selection) + "\n" + DONOR + "\n";
	}

	private static boolean eligible(String[] f, boolean hitOnly)
	{
		final int level = Integer.parseInt(f[2]);
		if (level < 1 || level > 19 || !(f[3].equals("SWORD") || f[3].equals("BLUNT"))
			|| !f[4].equals("NONE") || Double.parseDouble(f[10]) != STOCK) { return false; }
		// Formulas.calcHitMiss does not need the damage model. Only test the first-roll
		// component when the exact pre-impact actor and NPC key is available.
		if (hitOnly)
		{
			return f[12].endsWith(":T0") && f[13].startsWith("K@0:0@" + f[1] + ":" + level + "@" + f[5] + ":")
				&& f[13].contains("@NPC:" + f[8] + ":" + f[9] + ":") && !f[13].contains("@LINK:")
				&& AcademyKnowledge.validComponent(f[13] + HIT);
		}
		return f[12].startsWith("PVE/READY/W:" + f[3] + ":NONE:") && f[12].endsWith(":NPC:T0");
	}

	private static boolean supports(ComponentEstimate row)
	{
		return row != null && row.fittedBlocks() >= 24 && row.qualifiedBlocks() >= 24 && row.change() == PROPOSAL
			&& AcademyTactics.boundedProbability(row, STOCK, STOCK) == PROPOSAL;
	}

	private static Set<String> receipts(Path program, long segment) throws IOException
	{
		final String name = String.format(java.util.Locale.ROOT, "070-seg%06d", segment);
		final Path course = program.getParent().getParent().resolve("courses").resolve(name);
		final var member = AcademyRepository.Contribution.parse(PhantomCombatTrainingCampaign.read(course.resolve("programme-contribution.tsv"), 16 << 20));
		final String terminal = Files.readString(course.resolve("terminal.tsv"));
		final String[] frame = CombatTrainingCourseLedger.checked(terminal).stripTrailing().split("\t");
		require(name.equals(member.course()) && frame.length == 6 && frame[0].equals("combat-trainer/course-ledger/049/1")
			&& frame[1].equals(member.manifest()) && frame[4].equals("-")
			&& digest(Files.readString(course.resolve("manifest.tsv"))).equals(member.manifest())
			&& digest(terminal).equals(member.terminal()), "Wrong transfer receipt");
		return member.coverage().keySet();
	}

	private static void check(String pass, Path root, Map<String, ComponentEstimate> before) throws Exception
	{
		final var source = before.values().stream().filter(row -> digest(row.feature()).equals(DONOR)).findFirst().orElseThrow();
		require(supports(source), "Invalid donor");
		final String[] sample = {"1", "18", "3", "SWORD", "NONE", "2369", "SS", "REAR", "20534", "2", "0.981", "0.09",
			"PVE/READY/W:SWORD:NONE:SS:REAR:NPC:T0"};
		require(eligible(sample, false), "Expected single hit");
		sample[10] = "0.980";
		require(!eligible(sample, false) && !eligible(sample, true), "Different probability admitted");
		sample[10] = "0.981";
		sample[4] = "S";
		require(!eligible(sample, false) && !eligible(sample, true), "Foreign grade admitted");
		final var score = new Score();
		score.accept(new Pair(STOCK, PROPOSAL), 1, true);
		require(score.learned() > score.baseline(), "Incorrect Brier direction");
		final var passTable = AcademyGroupPass072.parse(pass, AcademyFieldScenes087.INDEX, AcademyCampaignWorker.SERVITOR_ENGINE);
		require(passTable.targets().size() == 4 && passTable.pin().equals(AcademyGroupPass072.selection(87)), "Pass changed");
		for (String row : pass.lines().skip(1).toList())
		{
			final var parts = row.split("\t")[3].split("\\|");
			require(parts.length == 5 && parts[2].equals(DONOR) && Double.parseDouble(parts[4]) == STOCK
				&& Double.parseDouble(parts[3]) == PROPOSAL && !before.containsKey(parts[0] + HIT), "Not a new exact transfer");
		}
		require(!Files.exists(root.resolve("blind")), "Window already opened");
	}

	public static void main(String[] args) throws Exception
	{
		final Path program = Path.of(args[1]).toRealPath(), root = Path.of(args[2]).toRealPath();
		final String pass = Files.readString(program.resolve("admissions/" + AcademyPreFit085.FIELD_PIN + ".pass.tsv"));
		require(digest(pass).equals(AcademyPreFit085.FIELD_PIN), "Pass digest");
		final var before = rows(program, BASE + ".academy");
		final boolean hitOnly = args[0].equals("freeze-hit") || args[0].equals("score-hit");
		final boolean archived = !hitOnly && Files.exists(root.resolve("ready.tsv"));
		final String policy = rules(root, pass, hitOnly);
		final Path pin = root.resolve(archived ? "ready.tsv" : "frozen.tsv");
		if (hitOnly)
		{
			final String original = rules(root, pass, false);
			require(original.equals(Files.readString(root.resolve("ready.tsv"))), "Original policy changed");
			final String first = AcademyFieldScenes087.sealed(root.resolve("ready"), digest(original));
			final String[] sample = first.lines().skip(1).map(row -> row.split("\t", -1))
				.filter(f -> eligible(f, true) && !eligible(f, false)).findFirst().orElseThrow();
			sample[8] = "-1";
			require(!eligible(sample, true), "Wrong NPC accepted");
		}
		if (args[0].equals("check"))
		{
			require(receipts(program, 42).stream().anyMatch(k -> k.startsWith("transfer/" + DONOR + "/")), "Historical receipt");
			require(policy.equals(Files.readString(pin)), "Rule drift");
			System.out.println("FIELD_RECEIPT_CHECK_OK " + digest(policy));
			return;
		}
		if (args[0].equals("freeze") || args[0].equals("freeze-hit"))
		{
			require(!archived, "First window already frozen");
			check(pass, root, before);
			Files.writeString(root.resolve("frozen.tsv"), policy, StandardOpenOption.CREATE_NEW);
			System.out.println("FIELD_RULE_CHECK_OK " + digest(policy));
			return;
		}
		require((args[0].equals("score") || args[0].equals("score-hit")) && policy.equals(Files.readString(pin)), "Changed rules");
		final String index = Files.readString(program.resolve("index.tsv"));
		final var accepted = AcademyProgram070.decodeIndex(CombatTrainingCourseLedger.checked(index));
		final var selected = AcademyReleaseLineage.Selection.decode(Files.readString(program.resolve("executor-selection.tsv")));
		final var release = AcademyReleaseLineage.readRelease(program.resolve("records"), selected.release());
		require(release.ordinal() == 87 && release.boundary().index().equals(AcademyFieldScenes087.INDEX)
			&& accepted.last() == 44 && !accepted.slots().get(275).head().equals("-") && !accepted.slots().get(335).head().equals("-"),
			"Both shards must be sealed");
		final var after = rows(program, accepted.baseline());
		final var transfers = new HashSet<>(receipts(program, 43));
		transfers.addAll(receipts(program, 44));
		final Map<String, Set<String>> verified = new TreeMap<>();
		for (String row : pass.lines().skip(1).toList())
		{
			final String[] t = row.split("\t");
			final String key = t[3].split("\\|")[0] + HIT;
			if (!before.containsKey(key) && supports(after.get(key)) && transfers.contains("transfer/" + DONOR + "/" + digest(key)))
			{
				final String weapon = AcademyObjectivePlan.decode(t[2]).weaponFamily().name();
				verified.computeIfAbsent(weapon, ignored -> new HashSet<>()).add(key);
			}
		}
		require(index.equals(Files.readString(program.resolve("index.tsv"))), "Index moved");
		final Path test = root.resolve(archived ? "ready" : "blind");
		final String sealed = AcademyFieldScenes087.sealed(test, digest(policy));
		final String[] prior = Files.readString(root.resolve(hitOnly ? "ready/sealed.tsv" : "selection/sealed.tsv")).split("\t");
		final String[] proof = Files.readString(test.resolve("sealed.tsv")).split("\t");
		require(Instant.parse(proof[1]).isAfter(Instant.parse(prior[2])) && !prior[4].equals(proof[4]), "Overlapping samples");
		final Score all = new Score(), changed = new Score(), hypothetical = new Score();
		final Set<String> fights = new HashSet<>();
		final Map<String, Double> deltas = new HashMap<>();
		int hits = 0, changedHits = 0;
		for (String line : sealed.lines().skip(1).toList())
		{
			final String[] f = line.split("\t", -1);
			require(f.length == 16 && f[14].matches("[01]"), "Invalid event");
			fights.add(f[0]);
			final double stock = Double.parseDouble(f[10]);
			require(stock >= 0 && stock <= 1, "Bad stock probability");
			final var exact = before.get(f[13] + HIT);
			final double baseline = exact == null ? stock : AcademyTactics.boundedProbability(exact, stock, stock);
			final boolean applicable = exact == null && eligible(f, hitOnly);
			final boolean qualified = applicable && verified.getOrDefault(f[3], Set.of()).size() >= 2;
			final Pair pair = new Pair(baseline, qualified ? PROPOSAL : baseline);
			final int outcome = Integer.parseInt(f[14]);
			all.accept(pair, outcome, true);
			hits += outcome;
			if (applicable) { hypothetical.accept(new Pair(baseline, PROPOSAL), outcome, true); }
			if (qualified)
			{
				changed.accept(pair, outcome, true);
				changedHits += outcome;
				deltas.merge(f[0], Math.pow(pair.stock() - outcome, 2) - Math.pow(pair.shadow() - outcome, 2), Double::sum);
			}
		}
		verified.forEach((weapon, keys) -> System.out.println("accepted " + weapon + "=" + keys.size()));
		System.out.println("fights=" + fights.size() + " hits=" + hits + " changedHits=" + changedHits + " changedFights=" + deltas.size()
			+ " betterFights=" + deltas.values().stream().filter(delta -> delta > 0).count());
		System.out.println("scope\tpairs\tchanged\tbetter\tworse\tbeforeBrier\tafterBrier");
		System.out.println("overall\t" + all + "\nqualified\t" + changed + "\nproposalOnly\t" + hypothetical);
	}

	private AcademyFieldCompare087() { }
}
