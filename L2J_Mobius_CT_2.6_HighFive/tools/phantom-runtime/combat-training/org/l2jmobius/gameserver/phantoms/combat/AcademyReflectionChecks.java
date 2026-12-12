package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashSet;
import java.util.Locale;
import java.util.TreeMap;

import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Result;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyMechanisticModel.ReflectionRoute;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Contrasts the model with an immutable prefix of real FIT results. It writes only a diagnostic report. */
public final class AcademyReflectionChecks
{
	public static void main(String[] args) throws Exception
	{
		require(args.length == 8 && Boolean.getBoolean("phantom.academy.standalone"),
			"<owned run> <engine SHA> <stock SHA> <course> <manifest SHA> <historical engine SHA> <prefix count> <prefix SHA>");
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final Path stock = AcademyCampaign.plain(Path.of("."));
		require(stock.startsWith(root) && !stock.equals(root) && AcademyKnowledge.enginePin().equals(args[1])
			&& AcademyKnowledge.stockPin(stock, true).equals(args[2]), "model inputs");
		final int count = Integer.parseInt(args[6]);
		require(count > 0 && count <= 10_000, "bounded archive prefix");
		final Path course = AcademyCampaign.plain(Path.of(args[3]));
		final String manifestText = read(AcademyCampaign.plain(course.resolve("manifest.tsv")), AcademyCampaign.MANIFEST_LIMIT);
		final var manifest = AcademyCampaign.Manifest.parse(manifestText);
		require(digest(manifestText).equals(args[4]) && manifest.course().equals(course)
			&& manifest.engine().equals(args[5]) && manifest.stockPin().equals(args[2]) && count <= manifest.limits().episodes(),
			"historical manifest pins");
		checkKernel();

		final var routes = new TreeMap<String, Integer>();
		final var exactDrivers = new HashSet<String>();
		final var contrastRanks = new HashSet<String>();
		int fit = 0, measured = 0, ranged = 0, melee = 0, addressed = 0, afterFirst = 0;
		String head = args[4];
		for (int i = 0; i < count; i++)
		{
			final String name = String.format(Locale.ROOT, "%05d", i);
			final Path segment = AcademyCampaign.plain(course.resolve("segments/" + name + ".tsv"));
			final String text = read(segment, CombatTrainingCourseLedger.MAX_FRAME_BYTES);
			final String[] frame = CombatTrainingCourseLedger.checked(text).split("\n", -1);
			require(frame.length == 4 && frame[0].equals("combat-trainer/course-ledger/049/1\t" + args[4] + "\t" + i + "\t" + head),
				"historical chain " + i);
			head = digest(text);
			final Job job = Job.decode(frame[1]);
			require(job.index() == i, "historical job index");
			if (job.phase() != AcademyObjectivePlan.Phase.FIT || job.recipe().holdout() || job.recipe().setup() == null
				|| job.recipe().setup().npcCast() == null || job.recipe().setup().npcCast().reflectWeapon() == null) { continue; }
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			if (!objective.blindFixturePin().isEmpty()) { continue; }
			final Path resultPath = AcademyCampaign.plain(course.resolve("receipts/" + name + ".tsv"));
			final Path requestPath = AcademyCampaign.plain(course.resolve("receipts/" + name + ".request"));
			final String receipt = read(resultPath, AcademyCampaign.RESULT_LIMIT);
			require(frame[2].equals(digest(receipt)) && read(requestPath, Job.REQUEST_LIMIT).equals(args[4] + "\n" + frame[1] + "\n"),
				"historical evidence " + i);
			final var result = AcademyCampaignWorker.decode(receipt, args[4], job);
			final var weapon = job.recipe().setup().npcCast().reflectWeapon();
			routes.merge(weapon + "/" + result.outcome(), 1, Integer::sum);
			fit++;
			if (!result.outcome().equals("MEASURED")) { continue; }
			measured++;
			require(objective.weaponFamily() == weapon && result.opening() != null
				&& result.metrics().getOrDefault("nativeNpcReflectStrikeDamage", 0d) > 0, "admitted stock hit");
			if (weapon.isRanged())
			{
				// The archived defender pool is not the submitted hit. The ranged invariant is
				// independent of both magnitudes and of whether the defender is a raid.
				final double actual = result.metrics().getOrDefault("nativeNpcReflectDamage", Double.NaN);
				final var model = AcademyMechanisticModel.basicReflection(weapon, 1, job.recipe().level(), 1, false, false, 0, 1).orElseThrow();
				final var bypass = rangedComponent(objective, result);
				require(model.route() == ReflectionRoute.RANGED && actual == model.submittedDamage() && !bypass.isEmpty(),
					"historical ranged bypass " + i);
				ranged++;
				final String component = AcademyAdaptivePlanner.discoveredComponent(objective, bypass);
				final boolean known = !exactDrivers.add(component);
				if (job.objectiveId().equals(component))
				{
					addressed++;
					if (known) { afterFirst++; }
				}
			}
			else if (result.metrics().getOrDefault("nativeNpcReflectDamage", 0d) > 0)
			{
				melee++;
				contrastRanks.add(objective.first() + ":" + objective.firstRank());
			}
		}
		require(head.equals(args[7]) && ranged > 0 && melee > 0 && !contrastRanks.isEmpty(), "historical tip and real contrasts");
		StockCombatTrainingCapture.requireDatabaseFree();
		final var result = new StringBuilder("ACADEMY_BASIC_REFLECTION_DIAGNOSTIC/1\n")
			.append("model\t").append(AcademyMechanisticModel.schema()).append('\n')
			.append("engine\t").append(args[1]).append('\n')
			.append("historicalManifest\t").append(args[4]).append('\n')
			.append("historicalEngine\t").append(args[5]).append('\n')
			.append("stock\t").append(args[2]).append('\n')
			.append("prefix\t").append(count).append('\t').append(head).append('\n')
			.append("fit\t").append(fit).append("\nmeasured\t").append(measured)
			.append("\nrangedVerifiedContrasts\t").append(ranged).append("\npositiveMeleeContrasts\t").append(melee)
			.append("\nrangedComponents\t").append(exactDrivers.size()).append("\naddressedRanged\t").append(addressed)
			.append("\naddressedAfterFirstObservation\t").append(afterFirst)
			.append("\nnewVerifiedRows\t0\nwholeSceneSavings\tUNKNOWN\n");
		routes.forEach((key, value) -> result.append("observation\t").append(key).append('\t').append(value).append('\n'));
		Files.writeString(root.resolve("reflection-fit.tsv"), result, StandardOpenOption.CREATE_NEW);
		System.out.printf("ACADEMY_072_REFLECTION_FIT fit=%d measured=%d ranged=%d positiveMelee=%d addressed=%d laterAddressed=%d%n",
			fit, measured, ranged, melee, addressed, afterFirst);
	}

	private static String rangedComponent(AcademyObjectivePlan.Objective objective, Result result)
	{
		final var keys = AcademyAdaptivePlanner.componentValues(objective, result).entrySet().stream()
			.filter(e -> e.getKey().endsWith(":REFLECT:RANGED_BYPASS:OWNER") && e.getValue() == 1d).toList();
		return keys.size() == 1 ? keys.getFirst().getKey() : "";
	}

	private static void checkKernel() throws IOException
	{
		final var ordinary = AcademyMechanisticModel.basicReflection(WeaponType.SWORD, 199, 85, 74, false, false, 20, 1000).orElseThrow();
		final var boundary = AcademyMechanisticModel.basicReflection(WeaponType.SWORD, 500, 85, 77, true, false, 40, 100).orElseThrow();
		final var above = AcademyMechanisticModel.basicReflection(WeaponType.SWORD, 500, 85, 76, true, false, 40, 100).orElseThrow();
		final var ranged = AcademyMechanisticModel.basicReflection(WeaponType.CROSSBOW, 500, 85, 76, true, false, 40, 100).orElseThrow();
		final var invulnerable = AcademyMechanisticModel.basicReflection(WeaponType.SWORD, 500, 85, 76, true, true, 40, 100).orElseThrow();
		require(ordinary.submittedDamage() == 39 && boundary.route() == ReflectionRoute.MELEE && boundary.submittedDamage() == 100
			&& above.route() == ReflectionRoute.RAID_LEVEL && above.submittedDamage() == 0
			&& ranged.route() == ReflectionRoute.RANGED_AND_RAID_LEVEL && ranged.submittedDamage() == 0
			&& invulnerable.route() == ReflectionRoute.INVULNERABLE
			&& AcademyMechanisticModel.basicReflection(WeaponType.BOW, 0, 85, 76, true, false, 40, 100).isEmpty(), "reflection boundaries");
	}

	private static void require(boolean condition, String message) throws IOException
	{
		if (!condition) { throw new IOException("ACADEMY_REFLECTION_CHECK " + message); }
	}

	private AcademyReflectionChecks() { }
}
