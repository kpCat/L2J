package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.*;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.field;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.manifest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.enums.creature.InstanceType;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.effects.AbstractEffect.DamageReceivedTrigger;
import org.l2jmobius.gameserver.model.events.EventType;
import org.l2jmobius.gameserver.model.events.holders.actor.creature.OnCreatureDamageReceived;
import org.l2jmobius.gameserver.model.events.listeners.ConsumerEventListener;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.AcademyEquipment066.AugmentRoutes;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Split native damage-event admission from its stock roll law and downstream child outcome. */
public final class AcademyReceivedProc072
{
	private static final String SCHEMA = "ACADEMY_RECEIVED_PROC_WORK/1";
	private static final String INHERITED = "ACADEMY_PASSIVE_FAMILY_WORK/3";
	private static final String HANDLER = "TriggerSkillByDamageReceived";
	private static final String WORK = "work-by-driver.tsv.gz";
	private static final int TOTAL_DRIVERS = 319108;
	private static final int HOLDOUTS = 26;

	record Law(DamageReceivedTrigger trigger, int child, int childRank)
	{
		boolean allowsType(InstanceType attacker) { return attacker.isType(trigger.attackerType()); }
		double probabilityAfterEventGuards() { return Math.clamp(trigger.rate(), 0, 100) / 100d; }
	}

	private record Source(InstanceType type, int level) { }
	private record Member(Objective objective, Recipe recipe, Skill rank, Law law, Source source, String equipment)
	{
		boolean excluded() { return !law.allowsType(source.type()); }
	}
	private record Probe(String role, Member member) { }

	/** Reuse the loaded native handler's dependency data. Other components retain their own obligations. */
	static Law law(Skill rank)
	{
		if (rank == null || !rank.isPassive()) { return null; }
		final var bindings = AcademyMechanics.bindings(rank);
		if (bindings.size() != 1 || !bindings.getFirst().handler().equals(HANDLER)
			|| !bindings.getFirst().statDependencies().isEmpty()) { return null; }
		final var effect = AcademyScenario066.receivedEffect(rank);
		final var child = AcademyScenario066.receivedChild(effect);
		return child == null ? null : new Law(effect.getDamageReceivedTrigger(), child.getId(), child.getLevel());
	}

	private static boolean attached(Creature owner, Skill rank)
	{
		final var effect = AcademyScenario066.receivedEffect(rank);
		return effect != null && owner.getListeners(EventType.ON_CREATURE_DAMAGE_RECEIVED).stream().anyMatch(l -> l.getOwner() == effect);
	}

	public static void main(String[] args)
	{
		int exit = 1;
		try
		{
			compile(args);
			exit = 0;
		}
		catch (Exception | LinkageError failure) { failure.printStackTrace(System.err); }
		finally
		{
			ThreadPool.shutdown();
			System.exit(exit);
		}
	}

	private static void compile(String[] args) throws Exception
	{
		final long started = System.nanoTime();
		require(args.length == 8 && Boolean.getBoolean("phantom.academy.standalone") && args[1].matches("[a-z][a-z0-9-]{0,39}"),
			"received proc <owned run> <output> <catalogue> <catalogue SHA> <inherited work> <work SHA> <programme> <owned geo>");
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0])), output = root.resolve(args[1]);
		require(!Files.exists(output, LinkOption.NOFOLLOW_LINKS), "new received proc destination");
		final Path game = AcademyCampaign.plain(Path.of(".")), geo = AcademyCampaign.plain(Path.of(args[7]));
		final Path catalogue = AcademyCampaign.plain(Path.of(args[2])), inherited = AcademyCampaign.plain(Path.of(args[4]));
		final Path programme = AcademyCampaign.plain(Path.of(args[6]));
		final var cat = manifest(catalogue, args[3], "ACADEMY_FACTORIZED_PLAN/25");
		final var work = manifest(inherited, args[5], INHERITED);
		final String index = field(work, "index"), geometry = field(cat, "ordinaryGeometryGeo");
		final String engine = AcademyKnowledge.enginePin(), stock = AcademyKnowledge.stockPin(game, true);
		final String[] pins = Files.readAllLines(table(inherited, work, "reserved.tsv")).getFirst().split("\t", -1);
		require(game.startsWith(root) && !root.equals(game) && geo.startsWith(root) && !root.equals(geo)
			&& pins.length == 10 && pins[0].equals(INHERITED) && pins[1].equals(index) && pins[2].equals(args[3])
			&& pins[4].equals(engine) && pins[5].equals(stock) && pins[6].equals(geometry)
			&& geometry.equals(AcademyOrdinaryGeometry.fingerprint(geo))
			&& index.equals(digest(AcademyCampaign.plain(programme.resolve("index.tsv"))))
			&& index.equals(field(Files.readAllLines(table(catalogue, cat, "workload.tsv")), "acceptedIndexSha256")),
			"same received proc stock, engine, placement catalogue and baseline");

		final Path baseWork = table(inherited, work, WORK);
		final var exact = exact(baseWork, work);
		final var placements = AcademyPassiveWork072.readGeometry(table(catalogue, cat, AcademyOrdinaryGeometry.FILE),
			field(cat, "engine"), field(cat, "stock"), geometry, index);
		final var fixtures = new HashMap<String, Boolean>();
		try (var in = reader(table(catalogue, cat, "drivers.tsv.gz")))
		{
			header(in, "driver", "fixture", "levelMin", "levelMax", "distance", "source", "firstRank", "secondRank",
				"definitionObligation", "contextObligation", "candidateRules", "nativeObligation", "diagnosticFamily", "geometryWitness");
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				require(f.length == 14, "catalogue driver columns");
				if (f[5].equals("ACTION") && f[6].equals(f[7]) && exact.containsKey(f[0]))
				{
					require(f[1].equals(exact.get(f[0])) && fixtures.putIfAbsent(f[0], placements.contains(f[13])) == null,
						"unchanged source fixture");
				}
			}
		}

		final var observed = AcademyProgram070.observedDriversAt(programme, index);
		final var members = new HashMap<String, Member>();
		System.setProperty("phantom.academy.root", root.toString());
		AcademyActors.bootstrap(game, geo);
		final var idle = AcademyActors.idleBaseline();
		final long modelStart = System.nanoTime();
		final var routes = new AugmentRoutes();
		final var laws = new HashMap<String, java.util.Optional<Law>>();
		final var baseline = AcademyProgram070.visitDriverRecipes(programme, o -> fixtures.containsKey(o.id()), (objective, recipe) ->
		{
			final Boolean placement = fixtures.remove(objective.id());
			if (placement == null) { return; }
			require(recipe != null && exact.get(objective.id()).equals(objective.fixturePin()), "same original received proc fixture");
			if (!objective.component() || !objective.single() || objective.first() <= 0) { return; }
			final Skill rank = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
			final var rule = laws.computeIfAbsent(objective.first() + ":" + objective.firstRank(),
				key -> java.util.Optional.ofNullable(law(rank))).orElse(null);
			if (rule == null) { return; }
			final var source = placement ? source(objective, recipe) : null;
			final String equipment = source != null && !observed.contains(objective.id()) && !rule.allowsType(source.type())
				? equipment(objective, recipe, rank, routes) : null;
			members.put(objective.id(), new Member(objective, recipe, rank, rule, source, equipment));
		});
		AcademyActors.requireIdle(idle);
		require(fixtures.isEmpty() && index.equals(baseline.index()), "all selected original fixtures");
		final long modelNanos = System.nanoTime() - modelStart;

		final var ordering = Comparator.comparingInt((Member member) -> member.rank().getId())
			.thenComparingInt(member -> member.recipe().level()).thenComparing(member -> member.objective().id());
		final var denied = members.values().stream().filter(m -> m.equipment() != null && m.rank().getAbnormalTime() <= 0
			&& !AcademyMechanics.nativeAbnormalState(m.rank()) && m.source().type() == InstanceType.Monster
			&& !m.law().allowsType(InstanceType.Monster) && m.law().allowsType(InstanceType.Player)).sorted(ordering).toList();
		final var admitted = members.values().stream().filter(m -> m.source() != null && m.source().type() == InstanceType.Player
			&& !m.excluded() && !m.law().allowsType(InstanceType.Monster) && !observed.contains(m.objective().id()))
			.sorted(ordering).toList();
		final List<Probe> probes = reserve(denied, admitted, routes);
		Files.createDirectory(output);
		final Path reservation = output.resolve("reserved.tsv");
		try (var out = writer(reservation))
		{
			row(out, SCHEMA, index, args[3], args[5], engine, stock, geometry, AcademyCampaign.trainerPin());
			row(out, "role", "driver", "fixture", "rank", "actualSourceType", "requiredSourceType", "paperdoll");
			for (var probe : probes)
			{
				final var m = probe.member();
				row(out, probe.role(), m.objective().id(), m.objective().fixturePin(), m.rank().getId() + ":" + m.rank().getLevel(),
					m.source().type(), m.law().trigger().attackerType(), m.equipment());
			}
		}
		int matches = 0;
		try (var out = writer(output.resolve("native.tsv")))
		{
			row(out, SCHEMA, digest(reservation));
			row(out, "role", "driver", "outcome", "receivedOpponentHits", "nativeProcRolls", "attachmentAtoms", "otherAtoms", "matched", "sceneNanos");
			for (var probe : probes)
			{
				if (check(out, probe)) { matches++; }
				AcademyActors.requireIdle(idle);
			}
		}
		StockCombatTrainingCapture.requireDatabaseFree();
		final boolean parity = probes.size() == 4 && matches == probes.size();
		writeWork(output, args[5], baseWork, baseline, exact.size(), members, denied, parity, probes.size(), matches, modelNanos);
		System.out.printf("ACADEMY_RECEIVED_PROC laws=%d typeDenied=%d matched=%d executed=%d elapsedNs=%d%n",
			members.size(), parity ? denied.size() : 0, matches, probes.size(), System.nanoTime() - started);
	}

	private static Map<String, String> exact(Path file, List<String> manifest) throws IOException
	{
		final var drivers = new HashMap<String, String>();
		int total = 0, holdouts = 0;
		try (var in = reader(file))
		{
			final String columns = in.readLine();
			require(columns != null && columns.startsWith("driver\tfixture\toriginalRequirement\tindependentBlind\tfamily\tnextWork\t")
				&& columns.endsWith("\tpassiveAcquisitionLaw\tpassiveAcquisitionSuccessPerStart"), "inherited work columns");
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				require(f.length == 25, "inherited work row");
				total++;
				if (f[3].equals("true")) { holdouts++; }
				else if (f[2].equals("NATIVE_DISCOVER_AND_QUALIFY") && f[5].equals("EXACT_NATIVE_DISCOVERY") && f[18].equals("KEEP_ORIGINAL"))
				{ require(drivers.putIfAbsent(f[0], f[1]) == null, "unique exact target"); }
			}
		}
		require(total == TOTAL_DRIVERS && holdouts == HOLDOUTS
			&& field(manifest, "exactNativeDiscoveryAfterConditionalOnPreparedInputs").equals(Integer.toString(drivers.size())),
			"inherited denominator and exact starts");
		return drivers;
	}

	private static Source source(Objective objective, Recipe recipe)
	{
		if (!AcademyFactorizedPlan.passiveFixture(objective, recipe) || objective.rightSize() != 1
			|| !objective.selector().isEmpty() || !recipe.loadout().equals("ordinary")
			|| recipe.setup().left().getFirst().beastShots() != null || PlayerClass.getPlayerClass(recipe.leftClasses()[0]).isSummoner())
		{ return null; }
		final var setup = recipe.setup();
		if (objective.domain() == 'p' && setup.npcs().isEmpty() && setup.right().size() == 1
			&& setup.right().getFirst().beastShots() == null && !PlayerClass.getPlayerClass(recipe.rightClasses()[0]).isSummoner())
		{ return new Source(InstanceType.Player, setup.right().getFirst().level()); }
		if (objective.domain() != 'o' || !setup.right().isEmpty() || setup.npcs().size() != 1) { return null; }
		final var npc = setup.npcs().getFirst();
		final var template = NpcData.getInstance().getTemplate(npc.id());
		if (!npc.equals(new AcademyScenarioSpec.Npc(npc.id(), npc.level(), 1000)) || template == null
			|| !template.isType("Monster") || !template.isTargetable() || template.isUndying() || template.isQuestMonster()
			|| template.isFlying() || template.getLevel() != npc.level() || !AcademyActors.combatNpcAvailable(npc.id())) { return null; }
		return new Source(InstanceType.Monster, npc.level());
	}

	private static String equipment(Objective objective, Recipe recipe, Skill rank, AugmentRoutes routes) throws IOException
	{
		try
		{
			final var observer = AcademyActors.readDetachedEquippedPassiveOwner(recipe, objective.distance(), objective.weaponFamily(),
				routes, actor -> attached(actor, rank) ? AcademyPassiveCalculatorWork072.observer(actor, recipe, rank) : null);
			return observer == null ? null : observer.equipment();
		}
		catch (AcademyActors.Unsupported refused) { return null; }
		catch (Exception failure) { throw new IOException("Received proc owner " + objective.id(), failure); }
	}

	private static List<Probe> reserve(List<Member> denied, List<Member> admitted, AugmentRoutes routes) throws IOException
	{
		final var probes = new java.util.ArrayList<Probe>();
		final var usedRanks = new HashSet<Integer>();
		for (var negative : denied)
		{
			if (usedRanks.contains(negative.rank().getId())) { continue; }
			for (var positive : admitted)
			{
				if (positive.rank() != negative.rank() || positive.source().level() < positive.law().trigger().firstLevel()
					|| positive.source().level() > positive.law().trigger().lastLevel()) { continue; }
				final String paperdoll = equipment(positive.objective(), positive.recipe(), positive.rank(), routes);
				if (paperdoll == null) { continue; }
				probes.add(new Probe(probes.isEmpty() ? "REPRESENTATIVE_EXCLUDED" : "INDEPENDENT_EXCLUDED", negative));
				probes.add(new Probe("NATIVE_ADMITTED_CONTRAST",
					new Member(positive.objective(), positive.recipe(), positive.rank(), positive.law(), positive.source(), paperdoll)));
				usedRanks.add(negative.rank().getId());
				break;
			}
			if (usedRanks.size() == 2) { break; }
		}
		return List.copyOf(probes);
	}

	private static boolean check(java.io.BufferedWriter out, Probe probe) throws Exception
	{
		final long started = System.nanoTime();
		final var member = probe.member();
		final var objective = member.objective();
		try (var scene = AcademyActors.open(member.recipe(), 0, objective.distance(), objective.weaponFamily(), "ordinary",
			true, member.rank(), false, null))
		{
			final var actor = scene.left().getFirst();
			final var bound = AcademyPassiveCalculatorWork072.observer(actor, member.recipe(), member.rank());
			final Creature opponent = member.excluded() ? scene.monsters().getFirst() : scene.right().getFirst();
			require(bound != null && member.equipment().equals(bound.equipment()) && attached(actor, member.rank()) && !actor.hasSummon()
				&& opponent.getInstanceType() == member.source().type() && opponent.getLevel() == member.source().level(),
				"same native rank, prepared equipment and attacker");
			final var hits = new AtomicInteger();
			final Object listener = new Object();
			actor.addListener(new ConsumerEventListener(actor, EventType.ON_CREATURE_DAMAGE_RECEIVED, (OnCreatureDamageReceived event) ->
			{
				if (event.getAttacker() == opponent && event.getTarget() == actor && !event.isDamageOverTime() && event.getDamage() > 0)
				{ hits.incrementAndGet(); }
			}, listener));
			try
			{
				final var result = AcademyScenario066.measure(scene, member.recipe(), member.rank(), AcademyScenario066.target(member.rank()),
					AcademyKnowledge.empty(), () -> false);
				final long rolls = result.atoms().stream().filter(a -> a.handler().equals(HANDLER) && a.operation().equals("PROC_ROLL")
					&& a.skillId() == member.rank().getId() && a.rank() == member.rank().getLevel()).count();
				final long attachment = result.atoms().stream().filter(a -> a.handler().equals(HANDLER) && a.phase().equals("ATTACH")
					&& a.operation().equals("STATUS") && a.before() == 0 && a.after() == 1 && a.sourceId() == actor.getObjectId()
					&& a.targetId() == actor.getObjectId() && a.skillId() == member.rank().getId() && a.rank() == member.rank().getLevel()).count();
				final long knownProvenance = result.atoms().stream().filter(a -> a.scope().equals("EQUIPMENT") && a.phase().equals("PROVENANCE")
					&& a.before() == 0 && a.after() == 1 && a.sourceId() == actor.getObjectId() && a.targetId() == actor.getObjectId()
					&& a.skillId() == member.rank().getId() && a.rank() == member.rank().getLevel()
					&& bound.providers().stream().anyMatch(p -> p.handler().equals(a.handler()) && p.operation().equals(a.operation()))).count();
				final long other = result.atoms().size() - attachment - knownProvenance - rolls;
				final int received = hits.get();
				final boolean match = received > 0 && (member.excluded()
					? rolls == 0 && attachment > 0 && other == 0 && result.outcome().equals("MEASURED")
					: rolls > 0 && result.outcome().equals("MEASURED"));
				row(out, probe.role(), objective.id(), result.outcome(), received, rolls, attachment, other, match, System.nanoTime() - started);
				return match;
			}
			finally { actor.removeListenerIf(EventType.ON_CREATURE_DAMAGE_RECEIVED, l -> l.getOwner() == listener); }
		}
	}

	private static void writeWork(Path output, String inheritedPin, Path baseWork, AcademyProgram070.PlanBaseline baseline, int before,
		Map<String, Member> members, List<Member> denied, boolean parity, int nativeChecks, int matches, long modelNanos) throws IOException
	{
		final String delta = "received-proc-by-driver.tsv";
		final var replaced = new HashSet<String>();
		if (parity) { denied.forEach(m -> replaced.add(m.objective().id())); }
		try (var out = writer(output.resolve(delta)))
		{
			row(out, "driver", "fixture", "openingWork", "attacker", "attackerLevel", "requiredType", "firstLevel", "lastLevel",
				"chanceGivenAllNativeGuards", "target", "child", "childRank", "paperdoll", "nativeResidual");
			for (var id : members.keySet().stream().sorted().toList())
			{
				final var m = members.get(id);
				final var trigger = m.law().trigger();
				final boolean removed = replaced.contains(id);
				row(out, id, m.objective().fixturePin(), removed ? "STOCK_EXACT_TYPE_EXCLUDED" : "KEEP_ORIGINAL",
					m.source() == null ? "-" : m.source().type(), m.source() == null ? "-" : m.source().level(),
					trigger.attackerType(), trigger.firstLevel(), trigger.lastLevel(), m.law().probabilityAfterEventGuards(),
					trigger.targetType(), m.law().child(), m.law().childRank(), m.equipment() == null ? "-" : m.equipment(),
					removed ? "NONE_FOR_FIXED_OPPONENT_TRIGGER" : "EVENT_ADMISSION_REALIZED_ROLL_AND_CHILD_OUTCOME");
			}
		}
		try (var out = writer(output.resolve("summary.tsv")))
		{
			row(out, SCHEMA);
			row(out, "inheritedCompleteMap", inheritedPin, digest(baseWork));
			row(out, "index", baseline.index());
			row(out, "originalDrivers", TOTAL_DRIVERS);
			row(out, "originalIndependentHoldouts", HOLDOUTS);
			row(out, "actuallyClosedAtAcceptedBoundary", baseline.closed());
			row(out, "conditionalNativeRollLaws", members.size());
			row(out, "exactNativeDiscoveryBefore", before);
			row(out, "exactNativeDiscoveryAfterConditionalOnPreparedInputs", before - replaced.size());
			row(out, "newExactDiscoveryStartsReplaced", replaced.size());
			row(out, "nativeFamilyChecksExecuted", nativeChecks);
			row(out, "nativeFamilyChecksMatched", matches);
			row(out, "modelPreparationAndEvaluationNanos", modelNanos);
			row(out, "verifiedRows", 0);
			row(out, "qualificationAndBlindCredit", 0);
			row(out, "fullQualifiedCourseWork", "UNKNOWN");
			row(out, "fullCourseEta", "UNAVAILABLE");
			for (String file : List.of(delta, "reserved.tsv", "native.tsv"))
			{ row(out, "fileSha256", file, digest(output.resolve(file))); }
		}
	}

	private AcademyReceivedProc072() { }
}
