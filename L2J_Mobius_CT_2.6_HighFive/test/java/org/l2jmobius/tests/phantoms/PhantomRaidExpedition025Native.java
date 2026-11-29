/* Copyright (c) 2013 L2jMobius */
package org.l2jmobius.tests.phantoms;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

import org.l2jmobius.commons.config.DatabaseConfig;
import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.config.FeatureConfig;
import org.l2jmobius.gameserver.config.GeoEngineConfig;
import org.l2jmobius.gameserver.config.NpcConfig;
import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.config.PvpConfig;
import org.l2jmobius.gameserver.config.RatesConfig;
import org.l2jmobius.gameserver.config.ServerConfig;
import org.l2jmobius.gameserver.data.xml.DoorData;
import org.l2jmobius.gameserver.data.xml.MapRegionData;
import org.l2jmobius.gameserver.data.xml.PlayerTemplateData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.data.xml.SpawnData;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.managers.RaidBossSpawnManager;
import org.l2jmobius.gameserver.managers.ZoneManager;
import org.l2jmobius.gameserver.model.Location;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.actor.Npc;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.appearance.PlayerAppearance;
import org.l2jmobius.gameserver.model.actor.instance.RaidBoss;
import org.l2jmobius.gameserver.model.events.EventType;
import org.l2jmobius.gameserver.model.events.holders.actor.creature.OnCreatureDamageReceived;
import org.l2jmobius.gameserver.model.events.listeners.ConsumerEventListener;
import org.l2jmobius.gameserver.model.groups.Party;
import org.l2jmobius.gameserver.model.groups.PartyDistributionType;
import org.l2jmobius.gameserver.model.groups.PartyInvitationService;
import org.l2jmobius.gameserver.model.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.model.zone.type.WaterZone;
import org.l2jmobius.gameserver.phantoms.PhantomDiagnosticTrace;
import org.l2jmobius.gameserver.phantoms.PhantomMetrics;
import org.l2jmobius.gameserver.phantoms.activity.PhantomActivityState;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundGoalSpec;
import org.l2jmobius.gameserver.phantoms.combat.L2jCombatBackend;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatCapabilityResolver;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatPolicy;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatService;
import org.l2jmobius.gameserver.phantoms.decision.PhantomDecisionEngine;
import org.l2jmobius.gameserver.phantoms.decision.PhantomDomainRef;
import org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionAdmission;
import org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionHandoff;
import org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionHandoffStore;
import org.l2jmobius.gameserver.phantoms.decision.PhantomGoal;
import org.l2jmobius.gameserver.phantoms.decision.PhantomGoalStateStore;
import org.l2jmobius.gameserver.phantoms.decision.PhantomGoalStatus;
import org.l2jmobius.gameserver.phantoms.decision.PhantomPlan;
import org.l2jmobius.gameserver.phantoms.decision.PhantomPlanStep;
import org.l2jmobius.gameserver.phantoms.decision.PhantomStepContext;
import org.l2jmobius.gameserver.phantoms.decision.PhantomStepHandlerRegistry;
import org.l2jmobius.gameserver.phantoms.decision.PhantomStepResult;
import org.l2jmobius.gameserver.phantoms.knowledge.L2jGameKnowledgeBackend;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomCuratedKnowledgeParser;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeBuilder;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.ContentKind;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.PageRequest;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgePolicy;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeService;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomStaticManorParser;
import org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationService;
import org.l2jmobius.gameserver.phantoms.party.L2jPhantomPartyBackend;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyRouteCoordinator;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyTactics;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberRef;
import org.l2jmobius.gameserver.phantoms.player.PhantomIdentityLeaseRegistry;
import org.l2jmobius.gameserver.phantoms.player.PhantomMaterializationService;
import org.l2jmobius.gameserver.phantoms.profile.PhantomProfileRepository;
import org.l2jmobius.gameserver.phantoms.progression.L2jProgressionBackend;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionService;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionPolicy;
import org.l2jmobius.gameserver.phantoms.raid.L2jPhantomRaidAttemptRuntime;
import org.l2jmobius.gameserver.phantoms.raid.L2jPhantomRaidAuthority;
import org.l2jmobius.gameserver.phantoms.raid.PhantomAutonomousRaid;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidAssemblyService;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidAttemptService;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidDecision;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidEncounterCatalog;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidReadinessService;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidRecruitmentService;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidScriptRegistry;
import org.l2jmobius.gameserver.phantoms.topology.L2jTopologyValidationBackend;
import org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyLoader;
import org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyMetrics;
import org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyPolicy;
import org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyQuery;
import org.l2jmobius.gameserver.scripting.ScriptEngine;

/** Isolated native staging and first action. The fixture starts with a ready ordinary Party. */
public final class PhantomRaidExpedition025Native
{
	private static final String SCHEMA = "l2jmobiush5_phantom_test_025raid";
	private static final String TASK = "PHANTOM-AUTONOMOUS-RAID-EXPEDITIONS-025";
	private static final String ACCOUNT = "raid025fixture";
	private static final String CONTENT = "raid.25199";
	private static final long SEED = 25002901L;
	private static final int BOSS_ID = 25199;
	private static final int LEVEL = 79;
	private static final List<Role> ROLES = List.of(
		new Role(0, 90, 2500, 6373, 6374, 6375, 6376, 6377, 6378),
		new Role(10, 97, 6579, 6383, 6384, 6385, 6386),
		new Role(25, 105, 6579, 6383, 6384, 6385, 6386),
		new Role(0, 88, 6580, 6373, 6374, 6375, 6376, 6378),
		new Role(0, 88, 6580, 6373, 6374, 6375, 6376, 6378));

	private record Role(int baseClass, int playerClass, int weapon, int... armor) { }
	private record Actor(long profileId, Player player, PhantomGoal ordinary) { }
	private record NativeAction(int actorObjectId, int bossObjectId, double damage, int skillId) { }
	private enum Outcome { STOCK_DAMAGE, STOCK_WIPED }

	private PhantomRaidExpedition025Native() { }

	public static void main(String[] args) throws Exception
	{
		check(args.length == 3 && !DatabaseFactory.isInitialized(), "Expected scratch root, TEST config and stock datapack");
		final Path scratch = Path.of(args[0]).toRealPath();
		final Path config = Path.of(args[1]).toRealPath();
		final Path datapack = Path.of(args[2]).toRealPath();
		final Path marker = scratch.resolve(".codex-owned.json");
		check(Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS) && Files.size(marker) <= 4096, "Missing bounded scratch marker");
		final String ownership = Files.readString(marker);
		final String escapedPath = scratch.toString().replace("\\", "\\\\");
		check(markerValue(ownership, "project", "PhantomWorld") && markerValue(ownership, "task", TASK)
			&& markerValue(ownership, "run", scratch.getFileName().toString()) && markerValue(ownership, "absolute_root", escapedPath), "Scratch marker does not bind this task and run");
		check(config.equals(scratch.resolve("Database.test.ini")) && Path.of("").toRealPath().equals(datapack), "Expected the exact TEST config and stock datapack working directory");
		check(Files.isDirectory(datapack.resolve("data/phantoms/knowledge")) && Files.isDirectory(scratch.resolve("geo-raid"), LinkOption.NOFOLLOW_LINKS), "Stock data or owned geo missing");
		try (var report = Files.newBufferedWriter(scratch.resolve("raid-expedition025-native.tsv"), StandardOpenOption.CREATE_NEW))
		{
			witness(report, "fixture", "seed=" + SEED + "; database=" + SCHEMA + "; port=33332; ready managed Party; no actor writes after enrollment");
			try
			{
				initialize(scratch, config, datapack);
				final var outcome = run(datapack, report);
				witness(report, "result", "PASS " + outcome);
			}
			catch (Exception | AssertionError | LinkageError failure)
			{
				witness(report, "result", "FAIL " + failure.getClass().getSimpleName() + " " + failure.getMessage());
				throw failure;
			}
			finally
			{
				if (DatabaseFactory.isInitialized())
				{
					ThreadPool.shutdown();
					DatabaseFactory.close();
				}
			}
		}
	}

	private static void openOffer(PhantomAutonomousRaid raid, List<Actor> actors, PhantomGoalStateStore goals, AtomicLong clock,
		AtomicReference<MemberRef> discovery, int targetPage, BufferedWriter report) throws IOException
	{
		// The observed World page resets its cursor after the empty tail; only roster turns page the catalog.
		for (int pulse = 0; pulse < 2 * targetPage && discovery.get() == null; pulse++)
		{
			clock.addAndGet(5001);
			raid.onPulse();
		}
		check(discovery.get() != null && discovery.get().profileId() == actors.getFirst().profileId(), "No native catalog discovery");
		witness(report, "discovery", CONTENT + " observed by " + discovery.get());
		for (var actor : actors.subList(0, actors.size() - 1)) { raid.consider(actor.profileId()); }
		clock.addAndGet(1001);
		raid.onPulse();
		check(actors.stream().allMatch(actor -> !raid.holds(actor.profileId()) && goals.publication(actor.profileId()).isEmpty()
			&& goals.load(actor.profileId()).filter(row -> row.goal().equals(actor.ordinary())).isPresent()), "Soft offer changed an ordinary root or published without all consent");
		raid.consider(actors.getLast().profileId());
		clock.addAndGet(1001);
		raid.onPulse();
		check(actors.stream().allMatch(actor -> raid.holds(actor.profileId())), "Independent consent did not start handoff");
		witness(report, "consent", actors.size() + " independent turns; all ordinary roots retained until last consent");
	}

	private static int catalogPage(PhantomRaidReadinessService readiness)
	{
		String cursor = null;
		for (int index = 1; index <= 64; index++)
		{
			final var page = readiness.opportunities(ContentKind.RAID, new PageRequest(6, cursor));
			if (page.values().stream().anyMatch(encounter -> encounter.contentId().equals(CONTENT) && encounter.autonomousReady())) { return index; }
			if (!page.hasMore()) { break; }
			cursor = page.nextCursor();
		}
		throw new AssertionError("Stock raid absent from bounded ready catalog pages");
	}

	private static PhantomGoal publish(PhantomAutonomousRaid raid, List<Actor> actors, PhantomGoalStateStore goals,
		PhantomExecutionHandoffStore handoffs, PhantomExecutionAdmission admission, PhantomProfileRepository profiles,
		AtomicLong clock, BufferedWriter report) throws IOException
	{
		for (int step = 0; step < 6; step++)
		{
			clock.addAndGet(1001);
			try (var scope = admission.enterOwner(PhantomExecutionHandoff::solo)) { raid.onPulse(); }
			for (var actor : actors)
			{
				final long id = actor.profileId();
				final var pending = goals.pendingPublication(id, clock.get()).orElse(null);
				if (pending == null) { continue; }
				final var before = goals.load(id).orElseThrow();
				check(before.goal().equals(actor.ordinary()) && pending.state().beforeGoalVersion() == before.rowVersion(), "Publication does not bind the declared ordinary root");
				final var solo = PhantomExecutionHandoff.solo(id);
				final var execution = handoffs.load(id).orElseThrow();
				var row = handoffs.request(execution, solo, pending.state().requestId(), clock.get(), pending.state().deadline());
				row = handoffs.yielded(row, clock.incrementAndGet());
				final var checkpoint = goals.withPublicationCheckpoint(id, new PhantomDecisionEngine.ExecutionCheckpoint(List.of(),
					List.of(PhantomGoalStateStore.COMPONENT_TYPE), List.of(profiles.findComponent(id, PhantomGoalStateStore.COMPONENT_TYPE).orElseThrow())));
				row = handoffs.checkpoint(row, checkpoint.changes(), checkpoint.dependencyTypes(), checkpoint.authority(), clock.incrementAndGet());
				final var authority = goals.publicationAuthority(row, clock.incrementAndGet());
				check(authority.readiness().ready(), "Autonomous staged authority was refused");
				row = handoffs.transfer(row, authority.guards(), authority.changes(), authority.removals(), authority.absences(), clock.get());
				admission.publish(id, row.component().rowVersion(), row.state());
				final var recovery = row.state().dependencies().stream()
					.flatMap(dependency -> profiles.findComponent(id, dependency.componentType()).stream()).toList();
				row = handoffs.recovered(row, List.of(), recovery);
				check(row.state().phase() == PhantomExecutionHandoff.Phase.ACTIVE && row.state().owner().equals(solo), "Exact Solo recovery did not activate");
				admission.publish(id, row.component().rowVersion(), row.state());
			}
		}
		final var leader = actors.getFirst();
		final var root = goals.load(leader.profileId()).orElseThrow().goal();
		for (var actor : actors)
		{
			final var published = goals.load(actor.profileId()).orElseThrow().goal();
			check(PhantomAutonomousRaid.isAutonomous(published) && published.status() == PhantomGoalStatus.ACTIVE
				&& published.revision() == actor.ordinary().revision() + 1 && CONTENT.equals(published.target().key())
				&& published.goalType().equals(actor == leader ? PhantomRaidAssemblyService.PREPARE_GOAL_TYPE : PhantomRaidAssemblyService.PARTICIPATE_GOAL_TYPE),
				"Autonomous exact root publication was not transferred");
		}
		try (var scope = admission.enterOwner(PhantomExecutionHandoff::solo))
		{
			clock.addAndGet(1001);
			raid.onPulse();
			check(raid.beforeDecision(leader.profileId(), root) == null, "Published leader does not have autonomous raid authority");
		}
		witness(report, "publication", root.goalType() + " " + root.goalId() + ":" + root.revision() + "; active Solo grants="
			+ actors.size() + "; generated participate roots=" + (actors.size() - 1));
		return root;
	}

	private static Outcome stageAndFight(List<Actor> actors, PhantomGoal root, Location start, RaidBoss boss, PhantomRaidAssemblyService assembly,
		PhantomRaidAttemptService attempts, PhantomStepHandlerRegistry handlers, PhantomMetrics metrics, AtomicLong clock,
		AtomicReference<NativeAction> action, BufferedWriter report) throws Exception
	{
		final var leader = actors.getFirst();
		final var step = new PhantomPlanStep(0, PhantomRaidDecision.PREPARE_ACTION, root.target(), Map.of(), 60_000, 1, "raid025.fixture.decision");
		final var plan = new PhantomPlan(1, root.goalId(), PhantomRaidDecision.PREPARE_CANDIDATE, List.of(step), 60_000, 1);
		final var handler = handlers.snapshot().get(PhantomRaidDecision.PREPARE_ACTION);
		final long begin = System.nanoTime();
		final long wall = clock.get();
		long tick = 0;
		boolean staged = false;
		long stagedDirectRoutes = 0;
		PhantomRaidAttemptService.AttemptView fighting = null;
		final var nativeDeaths = new LinkedHashSet<Integer>();
		PhantomStepResult result = null;
		while (System.nanoTime() - begin < TimeUnit.SECONDS.toNanos(150))
		{
			final long now = System.nanoTime();
			clock.set(wall + TimeUnit.NANOSECONDS.toMillis(now - begin));
			result = handler.execute(new PhantomStepContext(leader.profileId(), root, plan, step, PhantomActivityState.ACTIVE, 1, ++tick, now, 1, () -> false));
			final var ready = assembly.readyReceipt(leader.profileId()).orElse(null);
			if (!staged && ready != null)
			{
				final var navigation = metrics.snapshot().navigation();
				check(ready.identity().goalId() == root.goalId() && ready.identity().goalRevision() == root.revision()
					&& CONTENT.equals(ready.identity().contentId()) && ready.finalReadiness().groupReady() && ready.slots().size() == 1,
					"Native staging receipt does not bind the exact expedition");
				check(navigation.submissionsAccepted() > 0 && leader.player().calculateDistance3D(start) > 8,
					"Staging lacks observed legal movement: start=" + start + "; slot=" + ready.slots().getFirst().point()
						+ "; actor=" + leader.player().getLocation() + "; acceptedRoutes=" + navigation.submissionsAccepted());
				witness(report, "staging", "root=" + ready.identity().goalId() + ":" + ready.identity().goalRevision() + "; centre=" + ready.centre().point()
					+ "; partySlot=" + ready.slots().getFirst().point() + "; actor=" + leader.player().getLocation()
					+ "; bossAtReady=" + boss.getLocation() + "; acceptedRoutes=" + navigation.submissionsAccepted() + "; arrived=" + navigation.arrived());
				stagedDirectRoutes = navigation.directValidated();
				staged = true;
			}
			final var attempt = attempts.view(leader.profileId()).orElse(null);
			if (fighting == null && attempt != null && attempt.status() == PhantomRaidAttemptService.AttemptStatus.FIGHTING)
			{
				check(staged && attempt.target() != null && attempt.target().objectId() == boss.getObjectId(), "Attempt target does not bind the staged boss");
				witness(report, "attempt", attempt.identity() + "; exact object=" + attempt.target().objectId());
				fighting = attempt;
			}
			if (fighting != null) { actors.stream().filter(actor -> actor.player().isDead()).map(actor -> actor.player().getObjectId()).forEach(nativeDeaths::add); }
			final var hit = action.get();
			if (fighting != null && hit != null)
			{
				witness(report, "stock_action", hit + "; bossHP=" + boss.getCurrentHp());
				return Outcome.STOCK_DAMAGE;
			}
			if (result.type() != PhantomStepResult.Type.REPLAN)
			{
				if (fighting != null && result.type() == PhantomStepResult.Type.FAIL_GOAL)
				{
					final var terminal = attempts.advance(leader.profileId(), root.goalId(), root.revision());
					final var receipt = terminal.terminalReceipt();
					final long directRoutes = metrics.snapshot().navigation().directValidated() - stagedDirectRoutes;
					if (terminal.status() == PhantomRaidAttemptService.AttemptStatus.WIPED && receipt != null
						&& receipt.identity().equals(fighting.identity()) && receipt.attemptAuthorityHash().equals(fighting.attemptAuthorityHash())
						&& "raid.attempt.alive_below_minimum".equals(receipt.reasonKey())
						&& receipt.target() != null && receipt.target().objectId() == boss.getObjectId() && receipt.target().npcId() == BOSS_ID
						&& boss.isSpawned() && !boss.isAlikeDead() && !receipt.actualTargetDeathObserved() && !receipt.nativeLootComplete()
						&& !nativeDeaths.isEmpty() && directRoutes > 0)
					{
						witness(report, "stock_abort", "status=" + receipt.status() + "; reason=" + receipt.reasonKey() + "; authority="
							+ receipt.attemptAuthorityHash() + "; boss=" + BOSS_ID + "/" + boss.getObjectId() + "; bossHP=" + boss.getCurrentHp()
							+ "; nativeMemberDeaths=" + nativeDeaths + "; newDirectValidated=" + directRoutes + "; targetDeath=false; loot=false");
						return Outcome.STOCK_WIPED;
					}
				}
				break;
			}
			Thread.sleep(50);
		}
		throw new AssertionError("Bounded autonomous native route did not reach exact damage or an observed stock wipe: staged=" + staged + "; fighting=" + (fighting != null) + "; decision=" + result
			+ "; assembly=" + assembly.snapshot() + "; attempts=" + attempts.snapshot() + "; movement=" + metrics.snapshot().navigation());
	}

	private static PhantomGoal ordinary(long profile)
	{
		final var owner = new PhantomDomainRef("profile", Long.toString(profile));
		return new PhantomGoal(2500290100L + profile, PhantomBackgroundGoalSpec.HISTORICAL_IDLE_GOAL_TYPE, PhantomGoalStatus.ACTIVE,
			owner, owner, 1, 0, "background.idle", List.of(), new PhantomDomainRef("topology.anchor", "raid.fixture"),
			"background.history", 500, 0, 0, 0, Map.of(), "planner.target_or_route.absent", 0);
	}

	private static Location approach(RaidBoss boss)
	{
		final var geo = GeoEngine.getInstance();
		final int centreZ = geo.getHeight(boss.getX(), boss.getY(), boss.getZ());
		for (int radius : new int[] {1800, 1200, 900, 600, 300})
		{
			for (int direction = 0; direction < 8; direction++)
			{
				final double angle = Math.PI * direction / 4;
				final int x = boss.getX() + (int) Math.round(Math.cos(angle) * radius);
				final int y = boss.getY() + (int) Math.round(Math.sin(angle) * radius);
				final int z = geo.getHeight(x, y, centreZ);
				if (geo.hasGeo(x, y) && ZoneManager.getInstance().getZone(x, y, z, WaterZone.class) == null
					&& geo.canMoveToTarget(x, y, z, boss.getX(), boss.getY(), centreZ, 0)) { return new Location(x, y, z); }
			}
		}
		throw new AssertionError("No stock Geo approach from the declared bounded ring");
	}

	private static Location observableStart(RaidBoss boss, Location reference)
	{
		final var geo = GeoEngine.getInstance();
		Location selected = null;
		double selectedDistance = 0;
		for (int radius : new int[] {1200, 1000, 900, 800, 700, 500})
		{
			for (int direction = 0; direction < 16; direction++)
			{
				final double angle = Math.PI * direction / 8;
				final int x = reference.getX() + (int) Math.round(Math.cos(angle) * radius);
				final int y = reference.getY() + (int) Math.round(Math.sin(angle) * radius);
				final double distance = Math.hypot(x - boss.getX(), y - boss.getY());
				if (distance >= 2300 || distance <= selectedDistance || !geo.hasGeo(x, y)) { continue; }
				final int z = geo.getHeight(x, y, reference.getZ());
				if (ZoneManager.getInstance().getZone(x, y, z, WaterZone.class) == null
					&& geo.canMoveToTarget(x, y, z, reference.getX(), reference.getY(), reference.getZ(), 0)
					&& geo.canSeeTarget(x, y, z, boss.getX(), boss.getY(), boss.getZ(), 0))
				{
					selected = new Location(x, y, z);
					selectedDistance = distance;
				}
			}
		}
		check(selected != null, "No native-visible approach outside the staging arrival radius");
		return selected;
	}

	private static boolean seesBoss(MemberRef actor, RaidBoss boss)
	{
		final Player player = World.getInstance().getPlayer(actor.characterObjectId());
		return player != null && !player.isAlikeDead() && player.getInstanceId() == 0
			&& !World.getInstance().getVisibleObjectsInRange(player, Npc.class, 2500, npc -> npc == boss && npc.isSpawned()
				&& !npc.isAlikeDead() && npc.isTargetable() && GeoEngine.getInstance().canSeeTarget(player, npc)).isEmpty();
	}

	private static void prepare(Player actor, Role role, org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionCatalog catalog)
	{
		actor.getStat().setExp(actor.getStat().getExpForLevel(LEVEL));
		actor.setBaseClass(role.playerClass());
		actor.setPlayerClass(role.playerClass());
		actor.getStat().setLevel((byte) LEVEL);
		actor.addSkill(SkillData.getInstance().getSkill(239, 5), true);
		for (var learn : catalog.classSkillLearns(role.playerClass()).stream().filter(row -> row.minimumCharacterLevel() <= LEVEL)
			.sorted(Comparator.comparingInt(row -> row.skillLevel())).toList())
		{
			final var skill = SkillData.getInstance().getSkill(learn.skillId(), learn.skillLevel());
			if (skill != null && actor.getSkillLevel(skill.getId()) < skill.getLevel()) { actor.addSkill(skill, true); }
		}
		if (role.playerClass() == 97)
		{
			learnRequired(actor, catalog, 1217, 1);
			learnRequired(actor, catalog, 1401, 1);
		}
		else if (role.playerClass() == 105)
		{
			learnRequired(actor, catalog, 1013, 32);
			learnRequired(actor, catalog, 1217, 1);
		}
		check(actor.getActiveClass() == role.playerClass() && actor.getClassIndex() == 0, "Fixture must keep its prepared main class");
		equip(actor, role.weapon());
		for (int armor : role.armor()) { equip(actor, armor); }
		for (int jewel : new int[] {920, 858, 858, 889, 889}) { equip(actor, jewel); }
		final int soulshot = role.playerClass() == 90 ? 1466 : 1467;
		final int spiritshot = role.playerClass() == 90 ? 3951 : 3952;
		check(actor.getInventory().addItem(ItemProcessType.REWARD, soulshot, 1500, null, actor) != null, "Stock soulshots missing");
		check(actor.getInventory().addItem(ItemProcessType.REWARD, spiritshot, 500, null, actor) != null, "Stock spiritshots missing");
		check(actor.getInventory().addItem(ItemProcessType.REWARD, 3031, 200, null, actor) != null, "Stock spirit ore missing");
		actor.addAutoSoulShot(soulshot);
		actor.addAutoSoulShot(spiritshot);
		actor.refreshExpertisePenalty();
		actor.refreshOverloaded();
		actor.setInvul(false);
		actor.setCurrentHp(actor.getMaxHp());
		actor.setCurrentMp(actor.getMaxMp());
		actor.setCurrentCp(actor.getMaxCp());
	}

	private static void placeBeforeEnrollment(Player actor, Location start)
	{
		actor.decayMe();
		actor.setXYZInvisible(start.getX(), start.getY(), start.getZ());
		actor.spawnMe();
		actor.revalidateZone(true);
		actor.setRunning();
		actor.standUp();
		actor.refreshOverloaded();
		check(!actor.isOverloaded() && !actor.isMovementDisabled(), "Fixture movement refused: class=" + actor.getActiveClass()
			+ "; load=" + actor.getCurrentLoad() + "/" + actor.getMaxLoad() + "; weightPenalty=" + actor.getWeightPenalty()
			+ "; overloaded=" + actor.isOverloaded() + "; dead=" + actor.isAlikeDead() + "; teleporting=" + actor.isTeleporting()
			+ "; immobilized=" + actor.isImmobilized() + "; stun=" + actor.isStunned() + "; root=" + actor.isRooted()
			+ "; sleep=" + actor.isSleeping() + "; paralysis=" + actor.isParalyzed() + "; movie=" + (actor.getMovieHolder() != null)
			+ "; location=" + actor.getLocation());
	}

	private static void learnRequired(Player actor, org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionCatalog catalog, int skillId, int minimumRank)
	{
		final int stockRank = catalog.classSkillLearns(actor.getActiveClass()).stream().filter(learn -> learn.skillId() == skillId
			&& learn.minimumCharacterLevel() <= actor.getLevel()).mapToInt(learn -> learn.skillLevel()).max().orElse(0);
		check(stockRank >= minimumRank, "Current class tree lacks required support action " + skillId + ":" + minimumRank + " class=" + actor.getActiveClass());
		final var skill = SkillData.getInstance().getSkill(skillId, stockRank);
		check(skill != null, "Native skill data lacks the current support rank " + skillId + ":" + stockRank);
		if (actor.getSkillLevel(skillId) < stockRank) { actor.addSkill(skill, true); }
		check(actor.getSkillLevel(skillId) >= stockRank, "Fixture failed to learn stock support rank " + skillId + ":" + stockRank);
	}

	private static void equip(Player player, int itemId)
	{
		final var item = player.getInventory().addItem(ItemProcessType.REWARD, itemId, 1, null, player);
		check(item != null, "Stock gear missing " + itemId);
		player.getInventory().equipItem(item);
	}

	private static void witness(BufferedWriter report, String stage, Object result) throws IOException
	{
		report.write(stage + '\t' + String.valueOf(result).replace('\n', ' ').replace('\r', ' '));
		report.newLine();
		report.flush();
	}

	private static void check(boolean condition, String message)
	{
		if (!condition) { throw new AssertionError(message); }
	}

	private static boolean markerValue(String ownership, String key, String value)
	{
		return Pattern.compile("\"" + key + "\"\\s*:\\s*" + Pattern.quote("\"" + value + "\"")).matcher(ownership).find();
	}

	private static void initialize(Path scratch, Path config, Path datapack) throws Exception
	{
		final var properties = new Properties();
		try (var reader = Files.newBufferedReader(config)) { properties.load(reader); }
		final String url = properties.getProperty("URL", "");
		final String login = properties.getProperty("Login", "");
		final String password = properties.getProperty("Password", "");
		check(url.matches("jdbc:(mysql|mariadb)://127[.]0[.]0[.]1:33332/" + SCHEMA + "(?:[?][a-zA-Z0-9_=&-]+)?"), "Unsafe TEST endpoint");
		check(!login.isBlank() && !"root".equalsIgnoreCase(login) && !password.isBlank() && "4".equals(properties.getProperty("MaximumDatabaseConnections")), "Dedicated bounded TEST credentials required");
		try (var connection = DriverManager.getConnection(url, login, password);
			var statement = connection.createStatement(); var rows = statement.executeQuery("SELECT DATABASE(), @@port, @@datadir"))
		{
			check(rows.next() && SCHEMA.equals(rows.getString(1)) && rows.getInt(2) == 33332
				&& Path.of(rows.getString(3)).toRealPath().equals(scratch.resolve("data")), "Connected database is outside the declared TEST lane");
		}
		ServerConfig.load();
		ServerConfig.DATAPACK_ROOT = datapack.toFile();
		ServerConfig.SCRIPT_ROOT = datapack.resolve("data/scripts").toFile();
		PlayerConfig.load();
		PvpConfig.load();
		FeatureConfig.load();
		NpcConfig.load();
		RatesConfig.load();
		GeoEngineConfig.load();
		GeoEngineConfig.GEODATA_PATH = scratch.resolve("geo-raid").toRealPath();
		DatabaseConfig.load(config.toString());
		check(url.equals(DatabaseConfig.DATABASE_URL) && login.equals(DatabaseConfig.DATABASE_LOGIN) && password.equals(DatabaseConfig.DATABASE_PASSWORD), "Native pool config changed before boot");
		DatabaseFactory.initFromConfig(config.toString());
		checkFreshDatabase();
		PhantomHeadlessPlayerTestEnvironment.initializeOwnedPlayerInfrastructure();
		ScriptEngine.getInstance().executeScript(ScriptEngine.MASTER_HANDLER_FILE);
		MapRegionData.getInstance();
		SpawnData.getInstance();
		DoorData.getInstance();
	}

	private static void checkFreshDatabase() throws Exception
	{
		try (var connection = DatabaseFactory.getConnection(); var statement = connection.createStatement();
			var rows = statement.executeQuery("SELECT (SELECT COUNT(*) FROM accounts), (SELECT COUNT(*) FROM characters), (SELECT COUNT(*) FROM phantom_profiles)"))
		{
			check(SCHEMA.equals(connection.getCatalog()) && rows.next() && rows.getInt(1) == 0 && rows.getInt(2) == 0 && rows.getInt(3) == 0, "Fresh fixture database required");
		}
		try (var connection = DatabaseFactory.getConnection();
			var insert = connection.prepareStatement("INSERT INTO accounts(login,password,accessLevel,lastServer) VALUES(?, 'DISABLED_NATIVE_TEST_ONLY', -1, 1)"))
		{
			insert.setString(1, ACCOUNT);
			check(insert.executeUpdate() == 1, "Test account fixture was not reserved");
		}
	}


	private static Outcome run(Path datapack, BufferedWriter report) throws Exception
	{
		final var manager = RaidBossSpawnManager.getInstance();
		final var boss = manager.getBosses().get(BOSS_ID);
		check(boss != null && boss.getInstanceId() == 0 && boss.isSpawned() && !boss.isAlikeDead() && !boss.isInvul(), "Stock raid unavailable");
		witness(report, "boss", BOSS_ID + "/" + boss.getObjectId() + " spawn=" + boss.getLocation());

		final var topologyBackend = new L2jTopologyValidationBackend();
		final var topology = new PhantomTopologyQuery(
			new PhantomTopologyLoader(datapack.resolve("data/phantoms/topology"), topologyBackend, PhantomTopologyPolicy.productionDefaults()).load(1),
			topologyBackend, new PhantomTopologyMetrics());
		final var knowledgeBackend = new L2jGameKnowledgeBackend();
		final var knowledgePolicy = PhantomGameKnowledgePolicy.productionDefaults();
		final var knowledge = new PhantomGameKnowledgeService(new PhantomGameKnowledgeBuilder(knowledgeBackend,
			new PhantomStaticManorParser(datapack.resolve("data/Seeds.xml"), knowledgePolicy),
			new PhantomCuratedKnowledgeParser(datapack.resolve("data/phantoms/knowledge"), knowledgeBackend, knowledgePolicy), topology, knowledgePolicy));
		check(knowledge.start(), "Knowledge did not start");

		final var profiles = PhantomProfileRepository.open();
		final var goals = new PhantomGoalStateStore(profiles);
		final var fixtureGoals = new PhantomGoalStateStore(profiles);
		final var handoffs = new PhantomExecutionHandoffStore(profiles);
		final var admission = new PhantomExecutionAdmission(ROLES.size());
		final var clock = new AtomicLong(System.currentTimeMillis());
		goals.installExecutionPublication(handoffs, admission, clock::get);
		final var metrics = new PhantomMetrics();
		final var materialization = new PhantomMaterializationService(profiles, PhantomIdentityLeaseRegistry.getInstance(),
			metrics, new PhantomDiagnosticTrace(false, 0, 0, metrics), ROLES.size());
		materialization.installExecutionAdmission(admission);
		check(materialization.start(), "Materialization did not start");
		final var progression = new PhantomProgressionService(new L2jProgressionBackend(materialization, datapack, knowledge::query), PhantomProgressionPolicy.productionDefaults());
		progression.start();
		final var progressionCatalog = progression.findCatalog().orElseThrow();
		final var partyBackend = new L2jPhantomPartyBackend(profiles, materialization, progression);
		final var combat = new PhantomCombatService(new L2jCombatBackend(materialization, knowledge::query, () -> progressionCatalog),
			PhantomCombatCapabilityResolver.fromProgression(() -> progressionCatalog), PhantomCombatPolicy.productionDefaults(ROLES.size()));
		combat.start();
		final var navigation = new PhantomNavigationService(metrics);
		check(navigation.start(), "Navigation did not start");
		final var routes = new PhantomPartyRouteCoordinator(navigation, combat);
		final var authority = new L2jPhantomRaidAuthority();
		final var catalog = PhantomRaidEncounterCatalog.fromLoadedData();
		final var scripts = PhantomRaidScriptRegistry.getInstance();
		final var readiness = new PhantomRaidReadinessService(knowledge.query(), partyBackend, authority, catalog, scripts);
		final var recruitment = new PhantomRaidRecruitmentService(readiness, partyBackend);
		final var assembly = new PhantomRaidAssemblyService(goals, readiness, recruitment, partyBackend, authority, () -> topology, routes, clock::get, System::nanoTime);
		final var runtime = new L2jPhantomRaidAttemptRuntime(combat, new PhantomPartyTactics(combat, partyBackend), routes, () -> topology.snapshot().canonicalHash(), System::nanoTime);
		final var attempts = new PhantomRaidAttemptService(goals, assembly, readiness, partyBackend, authority, catalog, scripts, runtime,
			clock::get, System::nanoTime, () -> NpcConfig.RAID_DISABLE_CURSE);
		final var actors = new ArrayList<Actor>();
		final var discovery = new AtomicReference<MemberRef>();
		final var raid = new PhantomAutonomousRaid(goals, partyBackend, readiness, recruitment,
			id -> actors.stream().anyMatch(actor -> actor.profileId() == id), id -> admission.permits(id, PhantomExecutionHandoff.solo(id)), _ -> 0,
			(actor, encounter) ->
			{
				if (encounter.npc().npcId() != BOSS_ID || !seesBoss(actor, boss)) { return false; }
				discovery.compareAndSet(null, actor);
				return true;
			}, clock::get, () -> NpcConfig.RAID_DISABLE_CURSE, (id, goal) ->
			{
				attempts.cancel(id, goal.goalId(), goal.revision(), "raid.fixture.source_closed");
				assembly.cancel(id, goal.goalId(), goal.revision(), "raid.fixture.source_closed");
			}, after -> partyBackend.observedFarmMembers(after, 16), attempts::settleClosed, combat::hasClaim,
			id -> attempts.view(id).filter(attempt -> attempt.status() == PhantomRaidAttemptService.AttemptStatus.LOOT).isPresent());
		raid.installReturn(attempts::expeditionSettled, _ -> false);
		goals.installPublicationValidation(raid::permitsPublication);
		assembly.installAutonomous(raid);
		attempts.installAutonomous(raid);
		final var decision = new PhantomRaidDecision(assembly, attempts);
		decision.installAutonomous(raid);
		final var handlers = new PhantomStepHandlerRegistry();
		decision.registerHandlers(handlers);
		handlers.seal();
		final var exactAction = new AtomicReference<NativeAction>();
		final var damage = new ConsumerEventListener(boss, EventType.ON_CREATURE_DAMAGE_RECEIVED, (OnCreatureDamageReceived event) ->
		{
			if (event.getTarget() == boss && event.getAttacker() instanceof Player source && event.getDamage() > 0
				&& actors.stream().anyMatch(actor -> actor.player() == source))
			{
				exactAction.compareAndSet(null, new NativeAction(source.getObjectId(), boss.getObjectId(), event.getDamage(),
					event.getSkill() == null ? 0 : event.getSkill().getId()));
			}
		}, raid);

		try
		{
			for (var role : ROLES)
			{
				final int index = actors.size() + 1;
				final var template = PlayerTemplateData.getInstance().getTemplate(role.baseClass());
				final var created = Player.create(template, ACCOUNT, "Raid025T" + index,
					new PlayerAppearance((byte) 0, (byte) 0, (byte) 0, false));
				check(created != null && !created.isGM(), "Native character creation failed");
				final int objectId = created.getObjectId();
				final var birth = template.getCreationPoint();
				created.setXYZInvisible(birth.getX(), birth.getY(), birth.getZ());
				created.setCurrentHp(created.getMaxHp());
				created.setCurrentMp(created.getMaxMp());
				created.setCurrentCp(created.getMaxCp());
				created.setOnlineStatus(true, false);
				created.stopAllTasks();
				created.storeMe();
				created.deleteMe();
				final long id = profiles.create(objectId).profileId();
				final var root = ordinary(id);
				fixtureGoals.insert(id, root);
				final var grant = handoffs.initialize(id, PhantomExecutionHandoff.solo(id));
				admission.publish(id, grant.component().rowVersion(), grant.state());
				check(materialization.materialize(id).status() == PhantomMaterializationService.ResultStatus.SUCCESS, "Owned materialization failed");
				final var player = World.getInstance().getPlayer(objectId);
				check(player != null && player.hasHeadlessOutboundSession(), "Managed World player absent");
				actors.add(new Actor(id, player, root));
				try (var scope = admission.enterOwner(PhantomExecutionHandoff::solo); var action = materialization.tryAcquireAction(id).orElseThrow())
				{
					check(action.player() == player, "Fixture action lost its native lifetime");
					prepare(player, role, progressionCatalog);
				}
			}
			final var reference = approach(boss);
			final var start = observableStart(boss, reference);
			witness(report, "approach_preimage", "boss=" + boss.getLocation() + "; reference=" + reference + "; start=" + start);
			try (var scope = admission.enterOwner(PhantomExecutionHandoff::solo))
			{
				for (var actor : actors)
				{
					try (var action = materialization.tryAcquireAction(actor.profileId()).orElseThrow())
					{
						check(action.player() == actor.player(), "Fixture placement lost its native lifetime");
						placeBeforeEnrollment(action.player(), start);
					}
				}
			}
			final var leader = actors.getFirst();
			final var party = new Party(leader.player(), PartyDistributionType.FINDERS_KEEPERS);
			leader.player().setParty(party);
			actors.stream().skip(1).forEach(actor -> actor.player().joinParty(party));
			check(party.getMemberCount() == actors.size() && party.getCommandChannel() == null, "Ready managed Party fixture mismatch");
			final var leaderRef = MemberRef.phantom(leader.profileId(), leader.player().getObjectId());
			try (var scope = admission.enterOwner(PhantomExecutionHandoff::solo))
			{
				final var starting = readiness.assess(leaderRef, CONTENT);
				for (var actor : actors.subList(1, 3))
				{
					final var player = actor.player();
					final var ref = MemberRef.phantom(actor.profileId(), player.getObjectId());
					witness(report, "support_preimage", "class=" + player.getActiveClass() + "/" + player.getClassIndex() + "; level=" + player.getLevel()
						+ "; heal1217=" + player.getSkillLevel(1217) + "; heal1401=" + player.getSkillLevel(1401) + "; recharge1013=" + player.getSkillLevel(1013)
						+ "; authored=" + progression.capabilities(actor.profileId(), leader.player().getObjectId()).stream()
							.filter(capability -> capability.capabilityKey().equals("combat.heal") || capability.capabilityKey().equals("combat.recharge"))
							.map(capability -> capability.actionSkill().skillId() + ":" + capability.actionSkill().skillLevel() + "/" + capability.rank() + "/" + capability.reason()).toList()
						+ "; native=" + partyBackend.capabilities(ref, leader.player().getObjectId()).stream()
							.filter(capability -> capability.capabilityKey().equals("combat.heal") || capability.capabilityKey().equals("combat.recharge"))
							.map(capability -> capability.actionSkillId() + ":" + capability.actionSkillLevel() + "/" + capability.rank() + "/" + capability.readinessReason()).toList());
				}
				check(starting.groupReady(), "Native fixture readiness " + starting.status() + " " + starting.capabilities());
				witness(report, "preimage", "stock Party " + party.getMembers().stream().map(Player::getObjectId).toList() + "; current ordinary goals only");
				final int targetPage = catalogPage(readiness);
				final var observed = partyBackend.observedFarmMembers(0, 16);
				witness(report, "discovery_preimage", "catalogPage=" + targetPage + "; direct=" + readiness.opportunity(CONTENT).map(value -> value.status())
					+ "; canSee=" + seesBoss(leaderRef, boss) + "; observed=" + observed.members().stream().map(member -> member.ref()
						+ "/L" + partyBackend.currentLevel(member.ref()).orElse(0) + "/HP" + member.hpPercent() + "/MP" + member.mpPercent()
						+ "/attackers=" + member.attackerObjectIds()).toList());
				check(seesBoss(leaderRef, boss) && observed.members().stream().anyMatch(member -> member.ref().equals(leaderRef)), "Native leader cannot observe the stock raid from the declared start");
				openOffer(raid, actors, goals, clock, discovery, targetPage, report);
			}
			final var root = publish(raid, actors, goals, handoffs, admission, profiles, clock, report);
			boss.addListener(damage);
			try (var scope = admission.enterOwner(PhantomExecutionHandoff::solo))
			{
				return stageAndFight(actors, root, start, boss, assembly, attempts, handlers, metrics, clock, exactAction, report);
			}
			finally { boss.removeListener(damage); }
		}
		finally
		{
			raid.beginStop();
			assembly.beginStop();
			attempts.beginStop();
			final long drainUntil = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
			while (!attempts.finishStop() && System.nanoTime() < drainUntil) { attempts.settleClosed(); Thread.sleep(25); }
			final boolean raidStopped = attempts.finishStop();
			raid.finishStop();
			navigation.beginStop();
			final boolean navigationStopped = navigation.finishStop();
			combat.beginStop();
			final boolean combatStopped = combat.finishStop();
			try (var scope = admission.enterOwner(PhantomExecutionHandoff::solo))
			{
				for (var actor : actors.reversed()) { PartyInvitationService.getInstance().leave(actor.player()); }
			}
			final var stored = materialization.shutdown();
			progression.beginStop();
			final boolean progressionStopped = progression.finishStop();
			knowledge.beginStop();
			final boolean knowledgeStopped = knowledge.finishStop();
			witness(report, "cleanup", "raid=" + raidStopped + "; navigation=" + navigationStopped + "; combat=" + combatStopped
				+ "; progression=" + progressionStopped + "; knowledge=" + knowledgeStopped + "; materialization=" + stored
				+ "; world=" + actors.stream().filter(actor -> World.getInstance().getPlayer(actor.player().getObjectId()) != null).count());
			check(raidStopped && navigationStopped && combatStopped && progressionStopped && knowledgeStopped && stored.failedProfileIds().isEmpty()
				&& actors.stream().noneMatch(actor -> World.getInstance().getPlayer(actor.player().getObjectId()) != null), "Native owners did not finish cleanup");
		}
	}

}
