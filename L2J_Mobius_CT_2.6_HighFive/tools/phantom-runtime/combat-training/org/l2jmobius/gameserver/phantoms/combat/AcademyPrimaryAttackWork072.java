package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.digest;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.header;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.reader;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.require;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.row;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.table;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.writer;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.field;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.manifest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.Map;
import java.util.TreeMap;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.model.actor.AcademyImpact;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.item.enums.ShotType;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;
import org.l2jmobius.gameserver.taskmanagers.GameTimeTaskManager;

/** Compile initial roll inputs across equipment and levels. Native callbacks and any secondary targets stay separate. */
public final class AcademyPrimaryAttackWork072
{
	static final String SCHEMA = "ACADEMY_PRIMARY_ATTACK_WORK/1";
	static final String WORK = "MODEL_ON_PRIMARY_ATTACK_FRAME";
	private static final String MEMBERS = "primary-members.tsv";
	private static final String NATIVE = "primary-native.tsv";
	private static final String RESIDUAL = "ADMISSION/IMPACT/SECONDARY_TARGETS/FIT_QUAL_BLIND";

	private record Member(String fixture, WeaponType weapon, String gear, String layout) { }
	private record Frame(Objective objective, Recipe recipe, Member source, AcademyOpeningHitPlan.Opening model) { }
	private record Observation(String outcome, String finding, boolean hit, long elapsed) { }

	public static void main(String[] args)
	{
		int exit = 1;
		try
		{
			compile(args);
			exit = 0;
		}
		catch (Exception | LinkageError | AssertionError failure) { failure.printStackTrace(System.err); }
		finally
		{
			ThreadPool.shutdown();
			System.exit(exit);
		}
	}

	private static void compile(String[] args) throws Exception
	{
		require(args.length == 8 && Boolean.getBoolean("phantom.academy.standalone") && Boolean.getBoolean("phantom.academy.basicAudit")
			&& args[1].matches("[a-z0-9-]{1,40}"), "<owned run> <output> <queue> <queue SHA> <catalogue> <catalogue SHA> <programme> <geo>");
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0])), out = root.resolve(args[1]);
		final Path game = AcademyCampaign.plain(Path.of(".")), geo = AcademyCampaign.plain(Path.of(args[7]));
		require(game.startsWith(root) && !game.equals(root) && geo.startsWith(root) && !geo.equals(root), "isolated primary arena");
		final Path queue = Path.of(args[2]), cat = Path.of(args[4]), programme = Path.of(args[6]);
		final var agenda = manifest(queue, args[3], "ACADEMY_FACTORIZED_QUEUE/1");
		final var catalogue = manifest(cat, args[5], "ACADEMY_FACTORIZED_PLAN/25");
		final String index = field(agenda, "index"), environment = String.join("\t", AcademyKnowledge.enginePin(),
			AcademyKnowledge.stockPin(game, true), AcademyOrdinaryGeometry.fingerprint(geo));
		require(field(agenda, "environment").equals(environment) && field(agenda, "catalogue").equals(args[5]),
			"same current queue and catalogue");
		final var members = members(table(queue, agenda, "driver-agenda.tsv.gz"), table(cat, catalogue, "basic-work.tsv.gz"));
		System.setProperty("phantom.academy.root", root.toString());
		AcademyActors.bootstrap(game, geo);
		final var world = AcademyActors.idleBaseline();
		final var prepared = new TreeMap<String, Frame>();
		final long begin = System.nanoTime();
		final var baseline = AcademyProgram070.visitDriverRecipes(programme, o -> members.containsKey(o.id()), (objective, recipe) ->
		{
			final var member = members.get(objective.id());
			if (member == null) { return; }
			require(recipe != null && objective.matchesFixture(recipe) && member.fixture().equals(objective.fixturePin()),
				"exact non-holdout primary scene");
			if (!member.gear().equals("EXACT_GEAR") || objective.weaponFamily() != member.weapon()
				|| !AcademyActors.detachedBasicFixture(recipe)) { return; }
			final var preview = new Monster(NpcData.getInstance().getTemplate(recipe.setup().npcs().getFirst().id()));
			try
			{
				final var opening = AcademyOpeningHitPlan.prepare(recipe, objective, preview);
				if (opening.day() != null && opening.night() != null && opening.critical() != null)
				{ prepared.put(objective.id(), new Frame(objective, recipe, member, opening)); }
			}
			finally { preview.deleteMe(); }
		});
		require(baseline.index().equals(index), "same programme index");
		AcademyActors.requireIdle(world);
		final long modelNanos = System.nanoTime() - begin;
		final var byWeapon = new EnumMap<WeaponType, java.util.List<Frame>>(WeaponType.class);
		prepared.values().forEach(frame -> byWeapon.computeIfAbsent(frame.source().weapon(), unused -> new ArrayList<>()).add(frame));
		Files.createDirectory(out);
		final var passed = java.util.EnumSet.noneOf(WeaponType.class);
		int checks = 0;
		try (var log = writer(out.resolve(NATIVE)))
		{
			row(log, SCHEMA, index, args[3], AcademyCampaign.trainerPin());
			row(log, "weapon", "driver", "fixture", "seed", "outcome", "finding", "primaryHit", "wallNanos");
			for (var family : byWeapon.entrySet())
			{
				final var ordered = family.getValue().stream().sorted(Comparator.comparingInt((Frame f) -> f.recipe().level())
					.thenComparing(f -> f.objective().id())).toList();
				final var first = ordered.getFirst();
				final var other = ordered.reversed().stream().filter(f -> !first.objective().fixturePin().equals(f.objective().fixturePin())
					&& !first.model().equipment().equals(f.model().equipment())).findFirst().orElse(null);
				if (other == null) { continue; }
				boolean both = true, hit = false;
				for (var frame : java.util.List.of(first, other))
				{
					final long seed = seed(index, frame.objective().id());
					final var result = observe(frame, seed);
					checks++;
					both &= result.finding().equals("MATCHED");
					hit |= result.hit();
					row(log, family.getKey(), frame.objective().id(), frame.objective().fixturePin(), seed,
						result.outcome(), result.finding(), result.hit(), result.elapsed());
					AcademyActors.requireIdle(world);
				}
				if (both && hit) { passed.add(family.getKey()); }
			}
		}
		int openings = 0;
		try (var work = writer(out.resolve(MEMBERS)))
		{
			row(work, "driver", "fixture", "weapon", "layout", "work", "paperdoll", "dayAccuracy", "dayEvasion",
				"nightAccuracy", "nightEvasion", "criticalProfile", "nativeResidual");
			for (var item : members.entrySet())
			{
				final var member = item.getValue();
				final var frame = prepared.get(item.getKey());
				if (frame == null || !passed.contains(member.weapon()))
				{ row(work, item.getKey(), member.fixture(), member.weapon(), member.layout(), "KEEP_ORIGINAL", "-", "-", "-", "-", "-", "-", RESIDUAL); }
				else
				{
					final var model = frame.model();
					row(work, item.getKey(), member.fixture(), member.weapon(), member.layout(), WORK, model.equipment(), model.day().accuracy(),
						model.day().evasion(), model.night().accuracy(), model.night().evasion(), model.critical().key(), RESIDUAL);
					openings++;
				}
			}
		}
		StockCombatTrainingCapture.requireDatabaseFree();
		try (var summary = writer(out.resolve("summary.tsv")))
		{
			row(summary, SCHEMA);
			row(summary, "model", AcademyBasicAttackModel.PRIMARY_SCHEMA);
			row(summary, "index", index);
			row(summary, "inputQueue", args[3]);
			row(summary, "catalogue", args[5]);
			row(summary, "environment", environment);
			row(summary, "trainer", AcademyCampaign.trainerPin());
			row(summary, "freshPrimaryCandidates", members.size());
			row(summary, "exactOpeningSnapshots", prepared.size());
			row(summary, "modelOpeningObservations", openings);
			row(summary, "nativeChecks", checks);
			row(summary, "modelPreparationAndEvaluationNanos", modelNanos);
			row(summary, "verifiedRows", 0);
			row(summary, "qualificationAndBlindCredit", 0);
			for (String file : java.util.List.of(MEMBERS, NATIVE)) { row(summary, "fileSha256", file, digest(out.resolve(file))); }
		}
		System.out.printf("ACADEMY_PRIMARY_ATTACK candidates=%d snapshots=%d native=%d modelOpenings=%d%n",
			members.size(), prepared.size(), checks, openings);
	}

	private static Observation observe(Frame frame, long seed) throws Exception
	{
		final long begin = System.nanoTime();
		final var driver = frame.objective();
		final var recipe = Job.schedule(frame.recipe(), seed, frame.recipe().durationSeconds(), false, false);
		try (var scene = AcademyActors.open(recipe, 0, driver.distance(), driver.weaponFamily(), driver.encounter(),
			false, null, false, null); var audit = AcademyImpact.requestBasicAudit())
		{
			final var actor = scene.left().getFirst();
			final var target = scene.monsters().getFirst();
			if (actor.getAttackType() != frame.source().weapon()
				|| !AcademyMechanics.equipmentFingerprint(actor).equals(frame.model().equipment()))
			{ return new Observation("UNSUPPORTED", "PAPERDOLL_DRIFT", false, System.nanoTime() - begin); }
			final boolean night = GameTimeTaskManager.getInstance().isNight(), shot = actor.isChargedShot(ShotType.SOULSHOTS);
			AcademyOpeningHitPlan.checkPlacement(actor, target, frame.model(), night);
			final var forecast = AcademyBasicAttackModel.primaryLaunch(actor, target, shot, night);
			if (forecast.isEmpty()) { return new Observation("UNSUPPORTED", "LAUNCH_MODEL_REFUSED", false, System.nanoTime() - begin); }
			if (frame.source().weapon() == WeaponType.POLE)
			{
				require(AcademyBasicAttackModel.fixedSwing(forecast.orElseThrow(),
					new AcademyBasicAttackModel.FixedPools(target.getCurrentHp(), target.getCurrentCp(), false)).isEmpty(),
					"the primary pole forecast cannot price the full swing");
			}
			final var result = AcademyScenario066.measure(scene, recipe, null, AcademyScenario066.target(null), AcademyKnowledge.empty(), () -> false);
			if (!result.metrics().containsKey("basicAuditVersion"))
			{ return new Observation(result.outcome(), "NATIVE_FRAME_ABSENT", false, System.nanoTime() - begin); }
			final var trace = AcademyBasicAudit072.read(result.metrics());
			final var differences = AcademyBasicAudit072.compare(trace, forecast.orElseThrow(), shot, false);
			final boolean hit = trace.parts().stream().anyMatch(AcademyBasicAudit072.Part::hit);
			return new Observation(result.outcome(), differences.isEmpty() && result.outcome().equals("MEASURED") ? "MATCHED"
				: differences.stream().sorted().map(Enum::name).collect(java.util.stream.Collectors.joining("+")), hit, System.nanoTime() - begin);
		}
	}

	private static Map<String, Member> members(Path queue, Path basics) throws IOException
	{
		final var fresh = new TreeMap<String, String>();
		int total = 0, holdouts = 0;
		try (var in = reader(queue))
		{
			require(in.readLine().startsWith("driver\tfixture\toriginalRequirement\tindependentBlind\topeningWork\t"), "original queue columns");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", 7);
				require(f.length == 7, "queue record");
				total++;
				if (f[3].equals("true")) { holdouts++; }
				else if (f[4].equals("EXACT_NATIVE_DISCOVERY") && f[5].equals("false"))
				{ require(fresh.putIfAbsent(f[0], f[1]) == null, "unique fresh target"); }
			}
		}
		require(total == AcademyProgram070.DRIVER_COUNT && holdouts == AcademyProgram070.HOLDOUT_COUNT, "same original scope and holdouts");
		final var members = new TreeMap<String, Member>();
		try (var in = reader(basics))
		{
			require(in.readLine().startsWith("driver\tprimaryFixture\tdomain\tparty\troute\tweaponFamily\tencounter\tgear\t"), "stock basic columns");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", 11);
				require(f.length == 11, "stock basic candidate");
				final String fixture = fresh.get(f[0]);
				if (fixture == null || !f[8].equals("UNSUPPORTED_WEAPON") || !f[6].equals("ordinary")
					|| !(f[5].equals("POLE") || f[5].equals("ETC"))) { continue; }
				require(fixture.equals(f[1]) && members.putIfAbsent(f[0], new Member(f[1], WeaponType.valueOf(f[5]), f[7], f[3])) == null,
					"same primary candidate");
			}
		}
		return members;
	}

	private static long seed(String index, String driver)
	{
		return Long.parseUnsignedLong(PhantomCombatScenarioGenerator.digest(String.join("\n", SCHEMA, index, driver)).substring(0, 16), 16);
	}

	static Map<String, String> read(Path work, String pin, String index, String catalogue, String environment) throws IOException
	{
		final var report = manifest(work, pin, SCHEMA);
		require(field(report, "index").equals(index) && field(report, "catalogue").equals(catalogue)
			&& field(report, "environment").equals(environment) && field(report, "model").equals(AcademyBasicAttackModel.PRIMARY_SCHEMA)
			&& field(report, "verifiedRows").equals("0") && field(report, "qualificationAndBlindCredit").equals("0"),
			"same stock primary proof with native gates kept");
		final var hits = java.util.EnumSet.noneOf(WeaponType.class);
		final var witnesses = new EnumMap<WeaponType, java.util.Set<String>>(WeaponType.class);
		final var fixtures = new java.util.HashSet<String>();
		int checks = 0;
		try (var in = reader(table(work, report, NATIVE)))
		{
			require(String.join("\t", SCHEMA, index, field(report, "inputQueue"), field(report, "trainer")).equals(in.readLine()),
				"exact primary witness inputs");
			header(in, "weapon", "driver", "fixture", "seed", "outcome", "finding", "primaryHit", "wallNanos");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 8 && ++checks <= 4 && fixtures.add(f[2]) && f[3].equals(Long.toString(seed(index, f[1]))),
					"independent primary witness");
				final var weapon = WeaponType.valueOf(f[0]);
				verifyOriginal(f[1], f[2], weapon);
				if (f[5].equals("MATCHED"))
				{
					require(f[4].equals("MEASURED") && java.util.Set.of("true", "false").contains(f[6])
						&& witnesses.computeIfAbsent(weapon, unused -> new java.util.HashSet<>()).add(f[1]), "genuine native primary witness");
					if (f[6].equals("true")) { hits.add(weapon); }
				}
			}
		}
		final var openings = new TreeMap<String, String>();
		int total = 0;
		try (var in = reader(table(work, report, MEMBERS)))
		{
			header(in, "driver", "fixture", "weapon", "layout", "work", "paperdoll", "dayAccuracy", "dayEvasion",
				"nightAccuracy", "nightEvasion", "criticalProfile", "nativeResidual");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 12 && f[11].equals(RESIDUAL), "primary numeric work keeps native residual");
				total++;
				if (f[4].equals("KEEP_ORIGINAL")) { continue; }
				final var weapon = WeaponType.valueOf(f[2]);
				verifyOriginal(f[0], f[1], weapon);
				require(f[4].equals(WORK) && f[3].equals("1x1") && hits.contains(weapon)
					&& witnesses.getOrDefault(weapon, java.util.Set.of()).size() == 2
					&& f[5].matches("[0-9a-f]{64}") && f[10].matches("[0-9]+(,[0-9]+){5}")
					&& openings.putIfAbsent(f[0], f[1]) == null, "only confirmed stock primary opening inputs");
			}
		}
		for (var witness : witnesses.entrySet())
		{
			if (hits.contains(witness.getKey()) && witness.getValue().size() == 2)
			{ require(openings.keySet().containsAll(witness.getValue()), "witness scenes in the same primary family"); }
		}
		require(field(report, "freshPrimaryCandidates").equals(Integer.toString(total))
			&& field(report, "nativeChecks").equals(Integer.toString(checks))
			&& field(report, "modelOpeningObservations").equals(Integer.toString(openings.size())), "complete primary opening work");
		return openings;
	}

	private static void verifyOriginal(String id, String fixture, WeaponType weapon) throws IOException
	{
		final var objective = AcademyObjectivePlan.decode(id);
		require((weapon == WeaponType.POLE || weapon == WeaponType.ETC) && objective.weaponFamily() == weapon
			&& AcademyBasicAttackModel.directDriver(objective) && objective.domain() == 'o'
			&& objective.leftSize() == 1 && objective.rightSize() == 1
			&& objective.blindFixturePin().isEmpty() && objective.fixturePin().equals(fixture), "ordinary primary attack driver");
	}

	private AcademyPrimaryAttackWork072() { }
}
