package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.model.actor.AcademyImpact;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Limits;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Sealed family work requests and isolated applicability checks. These checks publish no training rows. */
public final class AcademyDiscoveryProbe072
{
	private static final String SCHEMA = "ACADEMY_DISCOVERY_RESERVATION/1";
	private static final String APPLICABILITY = "ACADEMY_DISCOVERY_APPLICABILITY/1";
	private record Endpoint(String id, String fixture) { }
	record Specification(String family, Model model, String path, int members, Map<ProbeRole, Endpoint> endpoints) { }
	record Assessment(String state, String scope, String stock, String engine, String geometry, Set<String> withoutObservation) { }
	private record NativePins(Path geo, String geometry, String engine, String stock) { }
	private record ProbeRequest(Specification spec, String reservation, Path output, Map<ProbeRole, Job> jobs) { }
	private enum Finding { NUMERIC_MATCH, NO_APPLICABLE_WITNESS, COUNTEREXAMPLE }
	private record Observation(Finding finding, String detail, int testedParts) { }

	static void resolve(String[] args) throws IOException
	{
		if (args.length != 8)
		{ throw new IllegalArgumentException("--resolve <owned run> <plan name> <plan SHA> <result name> <result SHA> <family SHA> <output name>"); }
		final var owned = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
		final var plan = named(owned, args[2], "");
		final var manifest = manifest(plan, args[3], true);
		final var spec = specification(plan, manifest, args[6]);
		final var evidence = AcademyCampaign.plain(named(owned, args[4], ".tsv"));
		final var assessment = assessment(evidence, args[5], args[3], null, spec);
		final String state = assessment.state();
		final String scope = assessment.scope();
		final String numericWork = switch (state)
		{
			case "NUMERIC_APPLICABILITY_CONFIRMED" -> "MODEL_ON_ACTUAL_INPUTS_OR_NATIVE_IF_GUARD_REFUSES";
			case "SPLIT_OR_RESTORE_NATIVE" -> "RESTORE_NATIVE";
			default -> "WAIT_FOR_INDEPENDENT_NATIVE_WITNESS";
		};
		final var members = new ArrayList<String[]>();
		try (var in = reader(table(plan, manifest, "members.tsv.gz")))
		{
			header(in, "driver", "fixture", "family", "model", "initialWork", "nativeResidual");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 6, "original member work");
				if (f[2].equals(spec.family())) { members.add(f); }
			}
		}
		require(members.size() == spec.members(), "exact residual membership");
		try (var out = writer(named(owned, args[7], ".tsv")))
		{
			row(out, "ACADEMY_DISCOVERY_RESOLVED_WORK/1", args[3], args[5], spec.family());
			row(out, "driver", "fixture", "scope", "numericWork", "nativeResidual");
			for (var f : members) { row(out, f[0], f[1], scope, numericWork, f[5]); }
		}
		System.out.printf("ACADEMY_DISCOVERY_RESOLVED_WORK family=%s scope=%s modelEvaluations=%d nativeResidualMembers=%d%n",
			spec.family(), scope, state.equals("NUMERIC_APPLICABILITY_CONFIRMED") ? members.size() : 0, members.size());
	}

	static Assessment assessment(Path evidence, String pin, String planPin, String reservationPin, Specification spec) throws IOException
	{
		require(digest(evidence).equals(pin), "applicability evidence pin");
		final var rows = Files.readAllLines(evidence);
		final String[] provenance = rows.isEmpty() ? new String[0] : rows.getFirst().split("\t", -1);
		require(rows.size() == 6 && provenance.length == 7 && provenance[0].equals(APPLICABILITY) && provenance[1].equals(planPin)
			&& (reservationPin == null || provenance[2].equals(reservationPin))
			&& java.util.Arrays.stream(provenance, 2, 7).allMatch(value -> value.matches("[0-9a-f]{64}"))
			&& rows.get(4).equals("verifiedRows\t0") && rows.get(5).equals("fitQualBlindGateCredit\t0"), "applicability only");
		final var findings = new EnumMap<ProbeRole, Observation>(ProbeRole.class);
		final var withoutObservation = new java.util.HashSet<String>();
		for (String line : rows.subList(1, 3))
		{
			final var fields = line.split("\t", -1);
			require(fields.length == 6 && fields[0].equals("native"), "native observation");
			final var role = ProbeRole.valueOf(fields[1]);
			final var finding = Finding.valueOf(fields[3]);
			require(fields[2].equals(spec.endpoints().get(role).id()) && findings.putIfAbsent(role,
				new Observation(finding, fields[4], Integer.parseInt(fields[5]))) == null, "independent observation");
			if (finding == Finding.NO_APPLICABLE_WITNESS) { withoutObservation.add(fields[2]); }
		}
		final String state = decision(findings);
		final String scope = numericScope(spec);
		require(rows.get(3).equals(String.join("\t", "decision", spec.family(), state, scope, Integer.toString(spec.members()))),
			"derived decision");
		return new Assessment(state, scope, provenance[5], provenance[4], provenance[3], Set.copyOf(withoutObservation));
	}

	static void verifyReservation(Path path, String pin, String planPin, String index, Specification spec) throws IOException
	{
		require(digest(path).equals(pin), "evidence reservation pin");
		final var rows = Files.readAllLines(path);
		require(rows.size() == 3 && rows.getFirst().equals(String.join("\t", SCHEMA, planPin, index, spec.family(), spec.model().name())),
			"evidence reservation envelope");
		final var seeds = new java.util.HashSet<Long>();
		final var roles = java.util.EnumSet.noneOf(ProbeRole.class);
		for (String line : rows.subList(1, 3))
		{
			final var f = line.split("\t", -1);
			require(f.length == 2, "evidence reservation frame");
			final var role = ProbeRole.valueOf(f[0]);
			final var job = Job.decode(AcademyContinuation.unfield(f[1]));
			verify(job, spec.endpoints().get(role));
			require(seeds.add(job.recipe().seed()) && roles.add(role), "independent evidence requests");
		}
	}

	static void reserve(String[] args) throws Exception
	{
		if (args.length != 7 && args.length != 8)
		{ throw new IllegalArgumentException("--reserve <owned run> <plan name> <plan SHA> <programme> <family SHA> <output name> [<owned plan run>]"); }
		final var owned = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
		final var planRun = args.length == 8 ? AcademyFactorizedPlan.ownedRun(Path.of(args[7])) : owned;
		final var plan = named(planRun, args[2], "");
		reserve(plan, args[3], AcademyCampaign.plain(Path.of(args[4])), args[5], named(owned, args[6], ".tsv"));
	}

	static void reserve(Path plan, String planPin, Path programme, String family, Path output) throws Exception
	{
		final var manifest = manifest(plan, planPin);
		final String index = entry(manifest, "index");
		require(PhantomSimCompatibility052.fileFingerprint(programme.resolve("index.tsv")).equals(index), "reservation index");
		final var spec = specification(plan, manifest, family);
		final var ids = List.of(spec.endpoints().get(ProbeRole.REPRESENTATIVE).id(), spec.endpoints().get(ProbeRole.INDEPENDENT_APPLICABILITY).id());
		final var fixtures = new HashMap<String, Recipe>();
		final var accepted = AcademyProgram070.visitDriverRecipes(programme, o -> ids.contains(o.id()), (o, recipe) ->
		{
			if (ids.contains(o.id()))
			{
				require(recipe != null && !recipe.holdout() && o.blindFixturePin().isEmpty() && o.matchesFixture(recipe), "original non-holdout fixture");
				fixtures.put(o.fixturePin(), recipe);
			}
		});
		require(accepted.index().equals(index) && fixtures.keySet().equals(Set.of(
			spec.endpoints().get(ProbeRole.REPRESENTATIVE).fixture(), spec.endpoints().get(ProbeRole.INDEPENDENT_APPLICABILITY).fixture())),
			"independent immutable recipe inputs");
		final long seed = Long.parseUnsignedLong(spec.family().substring(0, 16), 16);
		final var limits = new Limits(4, 1, 600, 3600, 128, 512, 2, seed, List.of("coliseum", "giran"),
			List.of("good", "ordinary"), ids, true, true, true);
		final var planner = new AcademyAdaptivePlanner(limits, ids, null, Set.of(), fixtures);
		final var jobs = planner.nextFitProbe(0, 2);
		require(jobs.size() == 2 && jobs.getFirst().recipe().seed() != jobs.getLast().recipe().seed(), "independent FIT work");
		try (var out = writer(output))
		{
			row(out, SCHEMA, planPin, index, spec.family(), spec.model());
			for (var role : ProbeRole.values())
			{
				final var endpoint = spec.endpoints().get(role);
				final var job = jobs.stream().filter(j -> j.objectiveId().equals(endpoint.id())).findFirst().orElseThrow();
				verify(job, endpoint);
				row(out, role, AcademyContinuation.field(job.encode()));
			}
		}
	}

	public static void main(String[] args) throws Exception
	{
		if (args.length == 7 && args[0].equals("--inspect"))
		{
			DatabaseFactory.disableForProcess();
			final var run = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
			final var planRun = AcademyFactorizedPlan.ownedRun(Path.of(args[2]));
			final var plan = named(planRun, args[3], "");
			final var reservation = AcademyCampaign.plain(named(run, args[5], ".tsv"));
			final var spec = reservationSpecification(plan, args[4], reservation, args[6]);
			System.out.println("ACADEMY_DISCOVERY_PINNED_PAIR " + spec.family() + " " + spec.model());
			return;
		}
		final boolean batch = args.length > 0 && args[0].equals("--batch");
		final boolean count = batch ? args.length >= 12 && args.length <= 21 && (args.length - 9) % 3 == 0
			: args.length == 10 || args.length == 11;
		if (!count || !Boolean.getBoolean("phantom.academy.standalone") || !Boolean.getBoolean("phantom.academy.basicAudit"))
		{ throw new IllegalArgumentException("AcademyDiscoveryProbe072 <owned run> <plan name> <plan SHA> <reservation name> "
			+ "<reservation SHA> <geo> <geo SHA> <engine SHA> <stock SHA> <output name> [<owned plan run>]"
			+ " | --batch <owned run> <owned plan run> <plan name> <plan SHA> <geo> <geo SHA> <engine SHA> <stock SHA>"
			+ " [<reservation name> <reservation SHA> <output name>]..."
			+ " | --inspect <owned run> <owned plan run> <plan name> <plan SHA> <reservation name> <reservation SHA>"); }
		DatabaseFactory.disableForProcess();
		try
		{
			if (batch) { batch(args); }
			else { run(args); }
		}
		finally { ThreadPool.shutdown(); }
	}

	private static void run(String[] args) throws Exception
	{
		final var owned = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final var planRun = args.length == 11 ? AcademyFactorizedPlan.ownedRun(Path.of(args[10])) : owned;
		final var plan = named(planRun, args[1], "");
		run(owned, plan, args[2], new NativePins(Path.of(args[5]), args[6], args[7], args[8]),
			List.of(request(owned, plan, args[2], args[3], args[4], args[9])));
	}

	private static void batch(String[] args) throws Exception
	{
		final var owned = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
		final var planRun = AcademyFactorizedPlan.ownedRun(Path.of(args[2]));
		final var plan = named(planRun, args[3], "");
		final var requests = new ArrayList<ProbeRequest>();
		for (int i = 9; i < args.length; i += 3)
		{ requests.add(request(owned, plan, args[4], args[i], args[i + 1], args[i + 2])); }
		run(owned, plan, args[4], new NativePins(Path.of(args[5]), args[6], args[7], args[8]), requests);
	}

	private static void run(Path owned, Path plan, String planPin, NativePins pins, List<ProbeRequest> requests) throws Exception
	{
		final var manifest = manifest(plan, planPin);
		final var seeds = new java.util.HashSet<Long>();
		final var fixtures = new java.util.HashSet<String>();
		final var outputs = new java.util.HashSet<Path>();
		for (var request : requests)
		{
			require(outputs.add(request.output()), "independent work outputs");
			for (var job : request.jobs().values())
			{ require(seeds.add(job.recipe().seed()) && fixtures.add(Job.fixturePin(job.recipe())), "disjoint work across probes"); }
		}
		final var game = AcademyCampaign.plain(Path.of("."));
		final var geo = AcademyCampaign.plain(pins.geo());
		require(game.startsWith(owned) && !owned.equals(game) && geo.startsWith(owned) && !owned.equals(geo)
			&& AcademyOrdinaryGeometry.fingerprint(geo).equals(pins.geometry()) && AcademyKnowledge.enginePin().equals(pins.engine())
			&& AcademyKnowledge.stockPin(game, true).equals(pins.stock()) && entry(manifest, "laws").endsWith("\t" + pins.stock()), "isolated engine, stock and geo pins");
		System.setProperty("phantom.academy.root", owned.toString());
		AcademyActors.bootstrap(game, geo);
		for (var request : requests) { runPair(planPin, pins, request); }
	}

	private static ProbeRequest request(Path owned, Path plan, String planPin, String reservationName, String pin, String outputName) throws IOException
	{
		final var reservation = AcademyCampaign.plain(named(owned, reservationName, ".tsv"));
		final var output = named(owned, outputName, ".tsv");
		require(!Files.exists(output, java.nio.file.LinkOption.NOFOLLOW_LINKS), "new probe output");
		final var spec = reservationSpecification(plan, planPin, reservation, pin);
		require(spec.model() == Model.BASIC_LAUNCH || spec.model() == Model.OWNER_CAST_SCHEDULE, "supported native comparison");
		final var frames = Files.readAllLines(reservation);
		final var jobs = new EnumMap<ProbeRole, Job>(ProbeRole.class);
		for (String line : frames.subList(1, frames.size()))
		{
			final var f = line.split("\t", -1);
			final var role = ProbeRole.valueOf(f[0]);
			jobs.put(role, Job.decode(AcademyContinuation.unfield(f[1])));
		}
		return new ProbeRequest(spec, pin, output, Map.copyOf(jobs));
	}

	private static void runPair(String planPin, NativePins pins, ProbeRequest request) throws Exception
	{
		final var spec = request.spec();
		final var world = AcademyActors.idleBaseline();
		final var findings = new EnumMap<ProbeRole, Observation>(ProbeRole.class);
		for (var role : ProbeRole.values())
		{
			final var job = request.jobs().get(role);
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final boolean basic = spec.model() == Model.BASIC_LAUNCH;
			if (basic)
			{
				final var route = AcademyBasicAttackModel.plan(objective, job.recipe());
				require(AcademyBasicAudit072.eligible(job, objective) && route.scope() == AcademyBasicAttackModel.Scope.LAUNCH_MODEL
					&& spec.path().endsWith("/" + route.route() + "/" + route.family() + "/" + route.encounter() + "/" + route.equipment()),
					"actual basic route");
			}
			try (var audit = basic ? AcademyImpact.requestBasicAudit() : null)
			{
				final var result = AcademyScenario066.runBootstrapped(job.recipe(), objective, 0, null, () -> false);
				findings.put(role, basic ? checkBasic(job, result, spec.path().contains("/DUAL/")) : checkCast(result));
			}
			AcademyActors.requireIdle(world);
		}
		StockCombatTrainingCapture.requireDatabaseFree();
		final String state = decision(findings);
		try (var out = writer(request.output()))
		{
			row(out, APPLICABILITY, planPin, request.reservation(), pins.geometry(), pins.engine(), pins.stock(), AcademyCampaign.trainerPin());
			for (var role : ProbeRole.values())
			{
				final var observation = findings.get(role);
				row(out, "native", role, request.jobs().get(role).objectiveId(), observation.finding(), observation.detail(), observation.testedParts());
			}
			row(out, "decision", spec.family(), state, numericScope(spec), spec.members());
			row(out, "verifiedRows", 0);
			row(out, "fitQualBlindGateCredit", 0);
		}
		System.out.printf("ACADEMY_DISCOVERY_APPLICABILITY family=%s state=%s model=%s members=%d nativeJobs=2%n",
			spec.family(), state, spec.model(), spec.members());
	}

	private static Specification reservationSpecification(Path plan, String planPin, Path reservation, String reservationPin) throws IOException
	{
		final var manifest = manifest(plan, planPin);
		require(digest(reservation).equals(reservationPin), "reservation pin");
		final var frames = Files.readAllLines(reservation);
		require(frames.size() == 3, "exact two requests");
		final var envelope = frames.getFirst().split("\t", -1);
		require(envelope.length == 5, "reservation schema");
		final var spec = specification(plan, manifest, envelope[3]);
		verifyReservation(reservation, reservationPin, planPin, entry(manifest, "index"), spec);
		return spec;
	}

	private static Observation checkBasic(Job job, AcademyCampaign.Result result, boolean dual) throws IOException
	{
		if (!result.outcome().equals("MEASURED") || !result.metrics().containsKey("basicAuditVersion"))
		{ return new Observation(Finding.NO_APPLICABLE_WITNESS, result.outcome(), 0); }
		final AcademyBasicAudit072.Trace trace;
		try
		{
			AcademyBasicAudit072.validate(job, result);
			trace = AcademyBasicAudit072.read(result.metrics());
		}
		catch (IOException divergence) { return new Observation(Finding.COUNTEREXAMPLE, "NATIVE_CONDITIONAL_FRAME_MISMATCH", 0); }
		final int parts = trace.parts().size();
		if (parts != (dual ? 2 : 1) || !trace.parts().stream().allMatch(AcademyBasicAudit072::stockConditionMatches))
		{ return new Observation(Finding.COUNTEREXAMPLE, "ROUTE_OR_NATIVE_CONDITION_MISMATCH", parts); }
		final String support = trace.parts().stream().map(p -> p.accuracy() + ":" + p.evasion() + ":" + p.height() + ":"
			+ p.night() + ":" + p.side() + ":" + p.hitThreshold()).collect(java.util.stream.Collectors.joining("/"));
		return new Observation(Finding.NUMERIC_MATCH, support, parts);
	}

	private static Observation checkCast(AcademyCampaign.Result result)
	{
		final var metrics = result.metrics();
		if (!result.outcome().equals("MEASURED") || !metrics.containsKey(AcademyCastTiming072.IMPACT))
		{ return new Observation(Finding.NO_APPLICABLE_WITNESS, result.outcome(), 0); }
		final boolean same = AcademyCastTiming072.matchesRequestedDelay(metrics);
		return new Observation(same ? Finding.NUMERIC_MATCH : Finding.COUNTEREXAMPLE,
			metrics.get(AcademyCastTiming072.PROGRAMMED) + ":" + metrics.get(AcademyCastTiming072.LAUNCH) + ":"
				+ metrics.get(AcademyCastTiming072.IMPACT) + ":" + metrics.get(AcademyCastTiming072.WALL), 1);
	}

	private static String decision(Map<ProbeRole, Observation> findings)
	{
		if (findings.values().stream().anyMatch(s -> s.finding() == Finding.COUNTEREXAMPLE)) { return "SPLIT_OR_RESTORE_NATIVE"; }
		return findings.size() == 2 && findings.values().stream().allMatch(s -> s.finding() == Finding.NUMERIC_MATCH && s.testedParts() > 0)
			? "NUMERIC_APPLICABILITY_CONFIRMED" : "KEEP_NATIVE_OPEN";
	}

	private static String numericScope(Specification spec) throws IOException
	{
		return switch (spec.model())
		{
			case BASIC_LAUNCH -> "CONDITIONAL_HIT_THRESHOLD";
			case OWNER_CAST_SCHEDULE -> "REQUESTED_CAST_DELAY";
			default -> throw new IOException("ACADEMY_DISCOVERY_NATIVE_COMPARISON_UNSUPPORTED");
		};
	}

	static Specification specification(Path plan, List<String> manifest, String id) throws IOException
	{
		require(id.matches("[0-9a-f]{64}"), "family identity");
		final var families = Files.readAllLines(table(plan, manifest, "families.tsv"));
		final var match = families.stream().filter(line -> line.startsWith(id + "\t")).toList();
		require(match.size() == 1, "one compatible family");
		final var f = match.getFirst().split("\t", -1);
		require(f.length == 6 && Integer.parseInt(f[3]) > 2, "family descriptor");
		final var model = Model.valueOf(f[1]);
		final var endpoints = new EnumMap<ProbeRole, Endpoint>(ProbeRole.class);
		try (var in = reader(table(plan, manifest, "native-probes.tsv")))
		{
			header(in, "family", "model", "purpose", "driver", "fixture");
			for (String line; (line = in.readLine()) != null;)
			{
				if (!line.startsWith(id + "\t")) { continue; }
				final var p = line.split("\t", -1);
				require(p.length == 5 && p[1].equals(model.name()) && p[4].matches("[0-9a-f]{64}"), "matching probe route");
				final var role = ProbeRole.valueOf(p[2]);
				require(p[3].equals(f[4 + role.ordinal()]) && endpoints.putIfAbsent(role, new Endpoint(p[3], p[4])) == null, "matching probe role");
			}
		}
		require(endpoints.size() == 2 && !endpoints.get(ProbeRole.REPRESENTATIVE).fixture().equals(endpoints.get(ProbeRole.INDEPENDENT_APPLICABILITY).fixture()),
			"independent probes");
		return new Specification(id, model, f[2], Integer.parseInt(f[3]), Map.copyOf(endpoints));
	}

	private static void verify(Job job, Endpoint endpoint) throws IOException
	{
		require(job.phase() == AcademyObjectivePlan.Phase.FIT && !job.baseline() && !job.recipe().holdout()
			&& job.objectiveId().equals(endpoint.id()), "native FIT identity");
		final var objective = AcademyObjectivePlan.decode(job.objectiveId());
		require(objective.blindFixturePin().isEmpty() && objective.fixturePin().equals(endpoint.fixture())
			&& objective.matchesFixture(job.recipe()), "native recipe and independent BLIND protection");
	}

	static List<String> manifest(Path path, String pin) throws IOException
	{ return manifest(path, pin, false); }

	static List<String> manifest(Path path, String pin, boolean archived) throws IOException
	{
		final var summary = AcademyCampaign.plain(path.resolve("summary.tsv"));
		require(digest(summary).equals(pin), "discovery plan pin");
		final var lines = Files.readAllLines(summary);
		require(!lines.isEmpty() && (lines.getFirst().equals(VERSION)
			|| archived && lines.getFirst().equals("ACADEMY_DISCOVERY_PLAN/2")), "discovery plan schema");
		return lines;
	}

	static String entry(List<String> manifest, String name) throws IOException
	{
		final var values = manifest.stream().filter(s -> s.startsWith(name + "\t")).toList();
		require(values.size() == 1, "sealed " + name);
		return values.getFirst().substring(name.length() + 1);
	}

	private static Path named(Path root, String name, String suffix) throws IOException
	{
		require(name.matches("[a-z][a-z0-9-]{0,39}"), "owned output name");
		return root.resolve(name + suffix);
	}

	private AcademyDiscoveryProbe072() { }
}
