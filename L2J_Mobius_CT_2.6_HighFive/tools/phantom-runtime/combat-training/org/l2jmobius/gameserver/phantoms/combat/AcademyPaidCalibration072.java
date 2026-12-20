package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyPaidForecast072.*;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** Supplemental pass on segment 47. Replay only the initial state, never resubmit a paid fight. */
public final class AcademyPaidCalibration072
{
	private static final String INITIAL = "3e61a45c1884ce74fdadb1ca15da0c93b7e0f4ae313cbc9b9ad3db6881b57f1f";
	private static final int SAMPLE = AcademyAdaptivePlanner.eligibleJobsPerStage(AcademyKnowledge.Product.EFFECT);

	private static void require(boolean valid, String reason) throws IOException
	{
		if (!valid) { throw new IOException("ACADEMY_PAID_SS " + reason); }
	}

	private static double projection(AcademyCampaign.Recipe recipe) throws Exception
	{
		var objective = AcademyObjectivePlan.decode(AcademySoulshot089.DRIVER);
		require(AcademyCampaignPlan.Job.fixturePin(recipe).equals(objective.fixturePin()), "fixture");
		try (var scene = AcademyActors.open(recipe, 0, objective.distance(), objective.weaponFamily(), objective.encounter(), true, null, false, null))
		{
			var actor = scene.left().getFirst();
			var enemy = scene.monsters().getFirst();
			AcademySoulshot089.face(actor, enemy, enemy);
			AcademySoulshot089.charge(actor, enemy);
			require(INITIAL.equals(AcademyNativeEpisode.initialDigest(scene.left(), scene.monsters(), recipe.setup())), "initial state");
			double paid = stock(actor, enemy);
			require(paid > 0 && paid == stock(actor, enemy), "unstable or unavailable forecast");
			return paid;
		}
	}

	static double fit(List<Double> ratios) throws IOException
	{
		require(ratios.size() == SAMPLE && ratios.stream().allMatch(v -> Double.isFinite(v) && v >= 0), "FIT sample");
		var sorted = ratios.stream().sorted().toList();
		double median = (sorted.get(SAMPLE / 2 - 1) + sorted.get(SAMPLE / 2)) / 2;
		return Math.abs(median - 1) <= .025 ? 1 : Math.clamp(median, .9, 1.1);
	}

	static boolean improves(double estimate, List<Double> ratios)
	{
		return estimate != 1 && AcademyAdaptivePlanner.calibrated(false, estimate, ratios)
			&& ratios.stream().mapToDouble(v -> Math.abs(v - estimate) - Math.abs(v - 1)).sum() < 0;
	}

	private static CombatTrainingCourseLedger ledger(Path program, Path course) throws IOException
	{
		require(INDEX.equals(digest(Files.readString(program.resolve("index.tsv")))), "index");
		var selection = AcademyReleaseLineage.Selection.decode(Files.readString(program.resolve("executor-selection.tsv")));
		require(selection.release().equals("cc17ed5e73d0e6df6427a873d678702f547f7f7c46f23e274f19192cee4b3d79"), "executor");
		String manifest = read(course.resolve("manifest.tsv"), AcademyCampaign.MANIFEST_LIMIT);
		require(MANIFEST.equals(digest(manifest)), "manifest");
		var ledger = new CombatTrainingCourseLedger(course, MANIFEST, AcademyCampaign.Manifest.parse(manifest).limits().episodes(), false);
		require(ledger.active() == null && TERMINAL.equals(ledger.proof()) && ledger.closed().size() == 93, "ledger");
		return ledger;
	}

	private static String replay(Path course, CombatTrainingCourseLedger ledger, double paid) throws IOException
	{
		int n = 0;
		var seeds = new HashSet<Long>();
		double estimate = 1;
		boolean admitted = true;
		for (var phase : List.of(AcademyObjectivePlan.Phase.FIT, AcademyObjectivePlan.Phase.QUALIFICATION, AcademyObjectivePlan.Phase.BLIND_EFFECT))
		{
			var ratios = new ArrayList<Double>();
			var impacts = new ArrayList<Double>();
			int missed = 0, unsupported = 0;
			for (String frame : ledger.closed())
			{
				var fields = frame.split("\n", -1);
				var job = AcademyCampaignPlan.Job.decode(fields[0]);
				if (job.phase() != phase) { continue; }
				require(job.index() == n++ && seeds.add(job.recipe().seed()) && AcademySoulshot089.DRIVER.equals(job.objectiveId())
					&& job.recipe().holdout() == (phase != AcademyObjectivePlan.Phase.FIT), "order, seed or split");
				String file = String.format(Locale.ROOT, "receipts/%05d.tsv", job.index());
				String receipt = read(course.resolve(file), AcademyCampaign.RESULT_LIMIT);
				require(fields[1].equals(digest(receipt)), "receipt");
				var result = AcademyCampaignWorker.decode(receipt, MANIFEST, job);
				var opening = result.opening();
				require(opening != null && INITIAL.equals(opening.initial()) && opening.effectConsulted() == phase.blind()
					&& result.metrics().getOrDefault("lessonOpeningWeapon", 0d) == 2369 && opening.receiptIndex() == 0, "different opening");
				var action = result.actions().getFirst();
				require(action.skillId() == 0 && action.mechanic().equals("BASIC") && action.context().equals(AcademySoulshot089.KEY), "action");
				require(AcademyAdaptivePlanner.eligibleOutcome(result.outcome()), "unresolved encounter");
				if (action.reason().equals("native-attack-evaded")) { missed++; continue; }
				// Compatibility of the paid opening is recorded only for a conditional
				// settlement. A zero opportunity is never a zero-damage training example.
				if (action.opportunity() <= 0) { unsupported++; continue; }
				require(action.effective() > 0 && action.effective() == action.submitted() && action.reason().equals("native-hit-pool-write"), "censored hit");
				ratios.add(Math.clamp(action.effective() / paid, 0d, 2d));
				impacts.add(action.effective());
			}
			require(ratios.size() == SAMPLE, "stage sample");
			if (phase == AcademyObjectivePlan.Phase.FIT) { estimate = fit(ratios); }
			else { admitted &= improves(estimate, ratios); }
			final double corrected = paid * estimate;
			System.out.println(phase + " n=" + ratios.size() + " missed=" + missed + " unconfirmed=" + unsupported
				+ " paid=" + paid + " factor=" + estimate + " eligible=" + admitted
				+ " stockMAE=" + impacts.stream().mapToDouble(v -> Math.abs(v - paid)).average().orElseThrow()
				+ " correctedMAE=" + impacts.stream().mapToDouble(v -> Math.abs(v - corrected)).average().orElseThrow());
		}
		require(n == ledger.closed().size(), "unaccounted jobs");
		return HEADER + (admitted ? estimate : 1d) + "\n";
	}

	public static void main(String[] args) throws Exception
	{
		Path program = Path.of(args[1]).toRealPath(), root = Path.of(args[2]).toRealPath();
		Path course = program.getParent().getParent().resolve("courses/070-seg000047");
		var ledger = ledger(program, course);
		if (args[0].equals("verify"))
		{
			String reference = read(root.resolve("reference.tsv"), 1024);
			String prefix = HEADER + INITIAL + "\t";
			require(reference.startsWith(prefix), "reference binding");
			double paid = Double.parseDouble(reference.substring(prefix.length()).strip());
			require(paid > 0 && Double.isFinite(paid) && reference.equals(prefix + paid + "\n"), "invalid stock");
			String frozen = replay(course, ledger, paid);
			require(frozen.equals(read(root.resolve("field/frozen.tsv"), 1024)), "replay disagreement");
			System.out.println("PAID_SS_REPLAY " + digest(frozen));
			return;
		}
		boolean reference = args[0].equals("reference");
		require((reference || args[0].equals("fit")) && Files.isRegularFile(root.resolve(".codex-owned.json"))
			&& AcademyKnowledge.enginePin().equals(reference ? ENGINE : AcademyCampaignWorker.SERVITOR_ENGINE), "engine or mode");
		try
		{
			AcademyActors.bootstrap(Path.of(".").toRealPath(), Path.of(System.getProperty("phantom.academy.geo")));
			var idle = AcademyActors.idleBaseline();
			var first = AcademyCampaignPlan.Job.decode(ledger.closed().getFirst().lines().findFirst().orElseThrow());
			double paid = projection(first.recipe());
			AcademyActors.requireIdle(idle);
			Path check = root.resolve("reference.tsv");
			String proof = HEADER + INITIAL + "\t" + paid + "\n";
			if (reference)
			{
				Files.writeString(check, proof, StandardOpenOption.CREATE_NEW);
				System.out.println("PAID_SS_REFERENCE " + paid);
				return;
			}
			require(proof.equals(Files.readString(check)), "engine disagreement");
			String frozen = replay(course, ledger, paid);
			ledger(program, course);
			Files.writeString(root.resolve("field/frozen.tsv"), frozen, StandardOpenOption.CREATE_NEW);
			System.out.println("PAID_SS_FROZEN " + digest(frozen));
		}
		finally { org.l2jmobius.commons.threads.ThreadPool.shutdown(); }
	}

	private AcademyPaidCalibration072() { }
}
