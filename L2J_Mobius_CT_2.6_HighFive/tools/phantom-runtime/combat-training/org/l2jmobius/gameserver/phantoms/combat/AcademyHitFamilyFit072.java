package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.*;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryProbe072.entry;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicCalibration072.Gate;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicHitWork072.Branch;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Result;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;

/** Allows the FIT planner to use a calibrated stock law on a newly audited, exact fixture. */
final class AcademyHitFamilyFit072
{
	static final String STATE = "STOCK_HIT_FAMILY";
	static final String COMPONENT = "-1:INTRINSIC:BasicAttack:TRIAL:HIT:TARGET";
	static final String CRITICAL = "-1:INTRINSIC:BasicAttack:TRIAL:CRIT_GIVEN_HIT:TARGET";
	static final AcademyHitFamilyFit072 NONE = new AcademyHitFamilyFit072(Map.of());
	private static final String SCHEMA = "ACADEMY_072_STOCK_HIT_FAMILY/1";
	private final Map<String, Member> admitted;
	record Source(Path result, String pin) { }
	record Match(double probability, String proof) { }
	record Admission(String plan, String receipt, Gate gate) { }
	record Route(String driver, String fixture, String unit, String plan, String result, boolean kernel, Admission admission)
	{
		boolean nativeFrameRequired() { return admission != null; }
	}
	record OpeningRollProof(String plan, String nativeEvidence, String inputScope) { }
	@FunctionalInterface
	interface RouteVisitor { void accept(Route route) throws IOException; }
	private record Member(AcademyBasicCalibration072.SealedPlan plan, String fixture, String unit, Branch branch, String resultPin,
		boolean criticalCalibrated, boolean nativeFrameRequired) { }

	private AcademyHitFamilyFit072(Map<String, Member> admitted)
	{
		this.admitted = Map.copyOf(admitted);
	}

	static AcademyHitFamilyFit072 read(Path plan, String pin, String acceptedIndex, Path stock, Path geo, List<Source> sources) throws IOException
	{
		return read(plan, pin, acceptedIndex, stock, geo, sources, null);
	}

	static AcademyHitFamilyFit072 read(Path plan, String pin, String acceptedIndex, Path stock, Path geo, List<Source> sources,
		Set<String> drivers) throws IOException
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
				require(sealed.conditions().isEmpty() || sealed.conditions().contains(f[0]), "declared launch condition");
				if (drivers != null && !drivers.contains(f[1])) { continue; }
				final var proof = evidence.get(sealed.unit(f[0]));
				if (proof == null || proof.gate() != Gate.MATCHED_RESERVED_SAMPLE || !f[3].equals("PENDING_INDEPENDENT_PHASES")) { continue; }
				final var objective = AcademyObjectivePlan.decode(f[1]);
				require(AcademyBasicAttackModel.directDriver(objective) && objective.selector().isEmpty()
					&& objective.blindFixturePin().isEmpty() && objective.fixturePin().equals(f[2]) && !f[2].isEmpty(),
					"exact non-holdout launch member");
				final var branch = Branch.valueOf(f[0].split("/", -1)[0]);
				require(admitted.putIfAbsent(f[1], new Member(sealed, f[2], f[0], branch, proof.pin(), proof.criticalCalibrated(), false)) == null,
					"unique calibrated launch member");
			}
		}
		return new AcademyHitFamilyFit072(admitted);
	}

	static AcademyHitFamilyFit072 combine(Collection<AcademyHitFamilyFit072> sources) throws IOException
	{
		final var admitted = new HashMap<String, Member>();
		for (var source : sources)
		{
			for (var entry : source.admitted.entrySet())
			{
				final var prior = admitted.putIfAbsent(entry.getKey(), entry.getValue());
				require(prior == null || prior.equals(entry.getValue()), "conflicting calibrated proofs for the same fixture");
			}
		}
		return admitted.isEmpty() ? NONE : new AcademyHitFamilyFit072(admitted);
	}

	static AcademyHitFamilyFit072 readKernel(Path queue, String queuePin, AcademyBasicCalibration072.SealedPlan source,
		AcademyFirstRollKernel072.Qualified kernel, String index, String environment, Set<String> drivers) throws IOException
	{
		return readKernel(queue, queuePin, List.of(source), kernel, index, environment, drivers);
	}

	static AcademyHitFamilyFit072 readKernel(Path queue, String queuePin, List<AcademyBasicCalibration072.SealedPlan> sources,
		AcademyFirstRollKernel072.Qualified kernel, String index, String environment, Set<String> drivers) throws IOException
	{
		final var fields = AcademyPassiveFamily072.manifest(queue, queuePin, "ACADEMY_FACTORIZED_QUEUE/1");
		require(entry(fields, "index").equals(index) && entry(fields, "environment").equals(environment)
			&& entry(fields, "stockFirstRollKernel").equals(String.join("\t", kernel.plan(), kernel.result(), kernel.launch())),
			"same qualified kernel queue");
		final var plans = new HashMap<String, AcademyBasicCalibration072.SealedPlan>();
		for (var source : sources)
		{
			require(entry(fields, source.prepared() ? "preparedRollPlan" : "plainRollPlan").equals(source.pin())
				&& source.index().equals(index) && entry(source.fields(), "nativeEnvironment").equals(environment)
				&& plans.putIfAbsent(source.pin(), source) == null, "exact source role in the kernel queue");
		}
		final var admitted = new HashMap<String, Member>();
		final var priorPlans = new HashMap<Admission, AcademyBasicCalibration072.SealedPlan>();
		visitQualified(queue, fields, drivers, route ->
		{
			if (!route.kernel()) { return; }
			final var source = plans.get(route.plan());
			if (source == null) { return; }
			require(kernel.supports(route.unit()) && route.result().equals(kernel.result())
				&& (source.conditions().isEmpty() || source.conditions().contains(route.unit())), "exact conditional model member");
			if (route.nativeFrameRequired())
			{
				final var admission = route.admission();
				var prior = priorPlans.get(admission);
				if (prior == null)
				{
					prior = AcademyBasicCalibration072.readPlan(queue.resolveSibling(admission.plan()), admission.plan());
					final var retained = AcademyBasicCalibration072.readEvidence(prior,
						queue.resolveSibling(admission.receipt() + ".tsv"), admission.receipt());
					require(prior.index().equals(index) && entry(prior.fields(), "nativeEnvironment").equals(environment)
						&& retained.unit().equals(prior.law()) && retained.gate() == admission.gate()
						&& retained.admitsKernelOnNativeFrame(), "pinned native admission history without numerical conflict");
					priorPlans.put(admission, prior);
				}
				require(entry(prior.fields(), "inheritedHitPlanSha").equals(source.pin()) && prior.conditions().contains(route.unit()),
					"retained refusal belongs to this exact native admission scope");
			}
			final var branch = Branch.valueOf(route.unit().split("/", 2)[0]);
			require(admitted.putIfAbsent(route.driver(), new Member(source, route.fixture(), route.unit(), branch, kernel.result(),
				true, route.nativeFrameRequired())) == null,
				"unique kernel member");
		});
		return admitted.isEmpty() ? NONE : new AcademyHitFamilyFit072(admitted);
	}

	static void visitQualified(Path queue, List<String> fields, Set<String> drivers, RouteVisitor visitor) throws IOException
	{
		final var admission = fields.stream().filter(line -> line.startsWith(AcademyFactorizedQueue072.NATIVE_FRAME_SCOPE + "\t"))
			.collect(java.util.stream.Collectors.toUnmodifiableSet());
		try (var in = reader(table(queue, fields, "driver-agenda.tsv.gz")))
		{
			final String columns = in.readLine();
			require(columns != null && columns.startsWith("driver\tfixture\toriginalRequirement\tindependentBlind\topeningWork\t")
				&& columns.contains("\tjointUnit\tjointPlan\tjointRoute\tjointEvidence\t"), "qualified joint route columns");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				if (drivers != null && !drivers.contains(f[0])) { continue; }
				require(f.length == 28, "whole driver row");
				final boolean nativeFrame = f[16].equals(AcademyFactorizedQueue072.NATIVE_FRAME_KERNEL_ROUTE);
				final boolean kernel = nativeFrame || f[16].equals(AcademyFactorizedQueue072.KERNEL_ROLL_ROUTE);
				if (!kernel && !f[16].equals("CALIBRATED_JOINT")) { continue; }
				final Admission history;
				if (nativeFrame)
				{
					final Gate gate = Gate.valueOf(f[27]);
					require(entry(fields, "stockKernelAfterNativeAdmission").equals("REQUIRE_AUDITED_FRAME")
						&& f[22].equals("-") && f[23].equals("-") && f[24].equals(AcademyFactorizedQueue072.NATIVE_FRAME_REQUIRED)
						&& f[25].matches("[a-f0-9]{64}") && f[26].matches("[a-f0-9]{64}")
						&& AcademyBasicCalibration072.admissionFailure(gate)
						&& admission.contains(String.join("\t", AcademyFactorizedQueue072.NATIVE_FRAME_SCOPE,
							f[15], f[14], f[25], f[26], f[27])), "retained admission failure and native frame requirement");
					history = new Admission(f[25], f[26], gate);
				}
				else { history = null; }
				final var objective = AcademyObjectivePlan.decode(f[0]);
				require(AcademyBasicAttackModel.directDriver(objective) && f[3].equals("false") && objective.blindFixturePin().isEmpty()
					&& !f[1].isEmpty() && objective.fixturePin().equals(f[1]), "exact non-holdout joint member");
				visitor.accept(new Route(f[0], f[1], f[14], f[15], f[17], kernel, history));
			}
		}
	}

	boolean admits(Route route)
	{
		final var member = admitted.get(route.driver());
		return member != null && member.criticalCalibrated() && member.plan().pin().equals(route.plan())
			&& member.fixture().equals(route.fixture()) && member.resultPin().equals(route.result())
			&& member.nativeFrameRequired() == route.nativeFrameRequired()
			&& (route.kernel() ? member.unit() : member.plan().unit(member.unit())).equals(route.unit());
	}

	int members() { return admitted.size(); }

	long membersWithCritical() { return admitted.values().stream().filter(Member::criticalCalibrated).count(); }

	boolean eligible(Job job, Objective objective)
	{
		if (!AcademyBasicAudit072.eligible(job, objective)) { return false; }
		return applicable(objective, job.recipe()) != null;
	}

	OpeningRollProof completeOpeningRolls(Objective objective, Recipe recipe)
	{
		final var member = applicable(objective, recipe);
		return member != null && member.criticalCalibrated() && !member.nativeFrameRequired()
			? new OpeningRollProof(member.plan().pin(), member.resultPin(), member.unit()) : null;
	}

	private Member applicable(Objective objective, Recipe recipe)
	{
		final var member = admitted.get(AcademyProgram070.driver(objective.id()));
		if (member == null || !member.fixture().equals(objective.fixturePin()) || !objective.matchesFixture(recipe)
			|| !member.fixture().equals(Job.fixturePin(recipe))) { return null; }
		try { return member.unit().equals(AcademyBasicCalibration072.launchScope(objective, recipe, member.plan())) ? member : null; }
		catch (IOException unavailable) { return null; }
	}

	Match match(Job job, Objective objective, Result result, String component, double observed)
	{
		if (result.opening() == null || result.opening().skillId() != 0 || !result.outcome().equals("MEASURED")) { return null; }
		final String relation = result.opening().relation() + "!";
		final boolean critical = component.equals(relation + CRITICAL);
		if ((!critical && !component.equals(relation + COMPONENT)) || !eligible(job, objective)) { return null; }
		final var member = admitted.get(AcademyProgram070.driver(objective.id()));
		if (critical && !member.criticalCalibrated()) { return null; }
		try
		{
			final AcademyBasicCalibration072.Roll nativeRoll = critical
				? AcademyBasicCalibration072.critical(member.branch(), objective, result)
				: AcademyBasicCalibration072.hit(member.branch(), objective, result);
			if (nativeRoll == null || observed != (nativeRoll.succeeded() ? 1d : 0d)) { return null; }
			final double probability = nativeRoll.probability();
			final String observation = PhantomCombatScenarioGenerator.digest(SCHEMA + "\n" + member.plan().pin() + "\n" + member.resultPin() + "\n"
				+ member.fixture() + "\n" + objective.id() + "\n" + component + "\n" + Double.toHexString(probability) + "\n" + nativeRoll + "\n");
			final String proof = String.join("\t", member.plan().pin(), member.resultPin(), observation);
			return new Match(probability, critical ? "CRITICAL\t" + proof : proof);
		}
		catch (IOException unavailable) { return null; }
	}

	static boolean state(Objective objective, String suffix, double probability)
	{
		final long numerator = Math.round(1000d * probability);
		return AcademyBasicAttackModel.directDriver(objective) && objective.single() && !objective.fixturePin().isEmpty()
			&& objective.blindFixturePin().isEmpty()
			&& (suffix.equals(COMPONENT) && numerator > 0 || suffix.equals(CRITICAL) && numerator >= 0)
			&& numerator <= 1000 && probability == numerator / 1000d;
	}

	static boolean validProof(String proof, String feature)
	{
		if (feature.endsWith("!" + CRITICAL))
		{
			if (!proof.startsWith("CRITICAL\t")) { return false; }
			proof = proof.substring("CRITICAL\t".length());
		}
		else if (!feature.endsWith("!" + COMPONENT)) { return false; }
		return proof.matches("[a-f0-9]{64}(\t[a-f0-9]{64}){2}");
	}
}
