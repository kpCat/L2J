package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.*;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryProbe072.entry;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicCalibration072.Gate;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicHitWork072.Branch;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Result;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;

/** Allows the FIT planner to use a calibrated stock law on a newly audited, exact fixture. */
final class AcademyHitFamilyFit072
{
	static final String STATE = "STOCK_HIT_FAMILY";
	static final String COMPONENT = "-1:INTRINSIC:BasicAttack:TRIAL:HIT:TARGET";
	static final AcademyHitFamilyFit072 NONE = new AcademyHitFamilyFit072("-", Map.of());
	private static final String SCHEMA = "ACADEMY_072_STOCK_HIT_FAMILY/1";
	private final String planPin;
	private final boolean conditionalStatus;
	private final Map<String, Member> admitted;
	record Source(Path result, String pin) { }
	record Match(double probability, String proof) { }
	private record Member(String fixture, String unit, Branch branch, String resultPin) { }

	private AcademyHitFamilyFit072(String planPin, Map<String, Member> admitted)
	{
		this(planPin, false, admitted);
	}

	private AcademyHitFamilyFit072(String planPin, boolean conditionalStatus, Map<String, Member> admitted)
	{
		this.planPin = planPin;
		this.conditionalStatus = conditionalStatus;
		this.admitted = Map.copyOf(admitted);
	}

	static AcademyHitFamilyFit072 read(Path plan, String pin, String acceptedIndex, Path stock, Path geo, List<Source> sources) throws IOException
	{
		final var sealed = AcademyBasicCalibration072.readPlan(AcademyCampaign.plain(plan), pin);
		final Path actual = AcademyCampaign.plain(stock);
		require(actual.equals(AcademyCampaign.plain(Path.of("."))) && sealed.index().equals(acceptedIndex)
			&& entry(sealed.fields(), "nativeEnvironment").equals(String.join("\t", AcademyKnowledge.enginePin(),
				AcademyKnowledge.stockPin(actual, true), AcademyOrdinaryGeometry.fingerprint(AcademyCampaign.plain(geo)))),
			"exact approved index, engine, stock, and geodata for this hit law");
		final var evidence = new HashMap<String, AcademyBasicCalibration072.Evidence>();
		for (var source : sources)
		{
			final var result = AcademyBasicCalibration072.readEvidence(sealed, source.result(), source.pin());
			require(evidence.putIfAbsent(result.unit(), result) == null, "one native result per hit unit");
		}
		final var admitted = new HashMap<String, Member>();
		try (var in = reader(table(sealed.path(), sealed.fields(), AcademyBasicCalibration072.MEMBERS)))
		{
			header(in, "scope", "driver", "fixture", "hitCalibration", "otherNativeObligations");
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				require(f.length == 5 && f[4].equals("KEEP_ORIGINAL"), "preserved native obligations");
				final var proof = evidence.get(f[0]);
				if (proof == null || proof.gate() != Gate.MATCHED_RESERVED_SAMPLE || !f[3].equals("PENDING_INDEPENDENT_PHASES")) { continue; }
				final var objective = AcademyObjectivePlan.decode(f[1]);
				require(AcademyBasicAttackModel.directDriver(objective) && objective.selector().isEmpty()
					&& objective.blindFixturePin().isEmpty() && objective.fixturePin().equals(f[2]) && !f[2].isEmpty(),
					"exact non-holdout launch member");
				final var branch = Branch.valueOf(f[0].split("/", -1)[0]);
				require(admitted.putIfAbsent(f[1], new Member(f[2], f[0], branch, proof.pin())) == null, "unique calibrated launch member");
			}
		}
		return new AcademyHitFamilyFit072(pin, sealed.conditionalStatus(), admitted);
	}

	boolean eligible(Job job, Objective objective)
	{
		if (!AcademyBasicAudit072.eligible(job, objective)) { return false; }
		final var member = admitted.get(AcademyProgram070.driver(objective.id()));
		if (member == null || !member.fixture().equals(objective.fixturePin()) || !objective.matchesFixture(job.recipe())
			|| !member.fixture().equals(Job.fixturePin(job.recipe()))) { return false; }
		try { return member.unit().equals(AcademyBasicCalibration072.launchScope(objective, job.recipe(), conditionalStatus)); }
		catch (IOException unavailable) { return false; }
	}

	Match match(Job job, Objective objective, Result result, String component, double observed)
	{
		if (result.opening() == null || result.opening().skillId() != 0 || !result.outcome().equals("MEASURED")
			|| !component.equals(result.opening().relation() + "!" + COMPONENT) || !eligible(job, objective)) { return null; }
		final var member = admitted.get(AcademyProgram070.driver(objective.id()));
		try
		{
			final var hit = AcademyBasicCalibration072.hit(member.branch(), objective, result);
			if (observed != (hit.landed() ? 1d : 0d)) { return null; }
			final double probability = hit.probability();
			final String observation = PhantomCombatScenarioGenerator.digest(SCHEMA + "\n" + planPin + "\n" + member.resultPin() + "\n"
				+ member.fixture() + "\n" + objective.id() + "\n" + component + "\n" + Double.toHexString(probability) + "\n" + hit + "\n");
			return new Match(probability, String.join("\t", planPin, member.resultPin(), observation));
		}
		catch (IOException unavailable) { return null; }
	}

	static boolean state(Objective objective, String suffix, double probability)
	{
		final long numerator = Math.round(1000d * probability);
		return AcademyBasicAttackModel.directDriver(objective) && objective.single() && !objective.fixturePin().isEmpty()
			&& objective.blindFixturePin().isEmpty() && suffix.equals(COMPONENT)
			&& numerator > 0 && numerator <= 1000 && probability == numerator / 1000d;
	}

	static boolean validProof(String proof) { return proof.matches("[a-f0-9]{64}(\t[a-f0-9]{64}){2}"); }
}
