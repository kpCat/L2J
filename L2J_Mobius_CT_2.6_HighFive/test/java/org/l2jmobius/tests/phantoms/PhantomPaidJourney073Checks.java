package org.l2jmobius.tests.phantoms;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.data.xml.ExperienceData;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.actor.Npc;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.actor.instance.Trainer;
import org.l2jmobius.gameserver.model.events.EventType;
import org.l2jmobius.gameserver.model.events.holders.actor.player.OnPlayerSkillLearn;
import org.l2jmobius.gameserver.model.events.listeners.ConsumerEventListener;
import org.l2jmobius.gameserver.model.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.phantoms.PhantomDiagnosticTrace;
import org.l2jmobius.gameserver.phantoms.PhantomMetrics;
import org.l2jmobius.gameserver.phantoms.activity.PhantomActivityOverloadLevel;
import org.l2jmobius.gameserver.phantoms.activity.PhantomActivityState;
import org.l2jmobius.gameserver.phantoms.activity.PhantomActivityWorkItem;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundGoalSpec;
import org.l2jmobius.gameserver.phantoms.background.PhantomVisibleAutoPlay;
import org.l2jmobius.gameserver.phantoms.decision.PhantomCandidateRegistry;
import org.l2jmobius.gameserver.phantoms.decision.PhantomDecisionEngine;
import org.l2jmobius.gameserver.phantoms.decision.PhantomDomainRef;
import org.l2jmobius.gameserver.phantoms.decision.PhantomGoal;
import org.l2jmobius.gameserver.phantoms.decision.PhantomGoalStateCodec;
import org.l2jmobius.gameserver.phantoms.decision.PhantomGoalStateStore;
import org.l2jmobius.gameserver.phantoms.decision.PhantomGoalStatus;
import org.l2jmobius.gameserver.phantoms.decision.PhantomJourneyLifetime;
import org.l2jmobius.gameserver.phantoms.decision.PhantomStepHandlerRegistry;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeService;
import org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationService;
import org.l2jmobius.gameserver.phantoms.player.PhantomIdentityLeaseRegistry;
import org.l2jmobius.gameserver.phantoms.player.PhantomMaterializationLifecycleBridge;
import org.l2jmobius.gameserver.phantoms.player.PhantomMaterializationLifecyclePort;
import org.l2jmobius.gameserver.phantoms.player.PhantomMaterializationService;
import org.l2jmobius.gameserver.phantoms.player.PhantomMaterializationService.ResultStatus;
import org.l2jmobius.gameserver.phantoms.profile.PhantomProfileRepository;
import org.l2jmobius.gameserver.phantoms.progression.L2jPhantomLearningJourney;
import org.l2jmobius.gameserver.phantoms.progression.L2jProgressionBackend;
import org.l2jmobius.gameserver.phantoms.progression.PhantomAutonomousLearningPolicy;
import org.l2jmobius.gameserver.phantoms.progression.PhantomJourney073Scenario;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionPolicy;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionService;
import org.l2jmobius.gameserver.scripting.ScriptEngine;

/** K5/K6, launched from an isolated dist/game containing the synthetic --geo-fixture tile. */
public final class PhantomPaidJourney073Checks
{
	private static final long SEED = 73007301;
	private final PhantomHeadlessPlayerTestEnvironment _environment = new PhantomHeadlessPlayerTestEnvironment();
	private final PhantomMetrics _metrics = new PhantomMetrics();
	private final AtomicInteger _events = new AtomicInteger();
	private PhantomProfileRepository _profiles;
	private PhantomMaterializationService _actors;
	private PhantomGoalStateStore _goals;
	private PhantomVisibleAutoPlay _farm;
	private PhantomDecisionEngine _engine;
	private PhantomNavigationService _navigation;
	private PhantomProgressionService _progression;
	private PhantomGameKnowledgeService _knowledge;
	private L2jPhantomLearningJourney _journey;
	private long _id;
	private int _object;
	private Player _player;
	private Trainer _trainer;
	private Monster _monster;
	private PhantomGoal _root;

	public static void main(String[] args) throws Exception
	{
		final Path module = Path.of(System.getProperty("phantom.module.root")).toRealPath();
		final Path config = Path.of(System.getProperty("phantom.test.config")).toRealPath();
		final var settings = PhantomTestDatabaseGuard.validate(module, config);
		check(PhantomIsolatedTestDatabase.USER.equals(settings.login()) && Path.of("").toRealPath().equals(module.resolve("dist/game")), "Expected isolated TEST");
		final var test = new PhantomPaidJourney073Checks();
		try
		{
			test._environment.initialize(new PhantomTestContext(SEED, module, Path.of(System.getProperty("phantom.test.reports"))));
			test.execute();
		}
		finally { test.close(); }
		System.out.println("073 PAID PASS, STORE and fixture cleanup completed");
	}

	private void execute() throws Exception
	{
		ScriptEngine.getInstance().executeScript(ScriptEngine.MASTER_HANDLER_FILE);
		_profiles = PhantomProfileRepository.open();
		_object = _environment.primary().objectId();
		_id = _profiles.create(_object).profileId();
		final var lifecycle = new PhantomMaterializationLifecycleBridge();
		_actors = new PhantomMaterializationService(_profiles, PhantomIdentityLeaseRegistry.getInstance(), _metrics, new PhantomDiagnosticTrace(false, 0, 0, _metrics), 1, lifecycle);
		check(_actors.start(), "Actor service");
		materialize();
		_player.getStat().setLevel((byte) 5);
		_player.getStat().setExp(ExperienceData.getInstance().getExpForLevel(5));
		_player.setSp(150);
		final var sword = _player.getInventory().addItem(ItemProcessType.REWARD, 2369, 1, _player, this);
		_player.getInventory().equipItem(sword);
		if (_player.isSpawned()) { _player.decayMe(); }
		_player.setXYZInvisible(1008, 1008, -32);
		_player.spawnMe();
		_player.revalidateZone(true);
		_player.setCurrentHp(_player.getMaxHp());
		_player.setCurrentMp(_player.getMaxMp());
		_player.storeMe();
		check(_player.getActiveClass() == 0 && _player.getClassIndex() == 0 && _player.getLevel() == 5 && _player.getActiveWeaponInstance() == sword, "Invalid initial fighter");
		final var inventory = durable(150, 0);
		check(inventory.containsKey(sword.getObjectId()), "Sword not persisted");
		_knowledge = PhantomGameKnowledgeService.inertForTesting("0".repeat(64));
		check(_knowledge.start(), "Knowledge");
		_progression = new PhantomProgressionService(new L2jProgressionBackend(_actors, Path.of("."), _knowledge::query), PhantomProgressionPolicy.productionDefaults());
		_progression.start();
		_navigation = new PhantomNavigationService(_metrics);
		check(_navigation.start(), "Navigation");
		_goals = new PhantomGoalStateStore(_profiles);
		_root = new PhantomGoal(SEED, PhantomBackgroundGoalSpec.GOAL_TYPE, PhantomGoalStatus.ACTIVE, new PhantomDomainRef("profile", Long.toString(_id)),
			new PhantomDomainRef("npc", "20120"), 1, 0, "background.farm", List.of(new PhantomDomainRef("background.farm", "20120@field073")),
			new PhantomDomainRef("topology.anchor", "field073"), "farm.background", 500, 0, 0, 0, Map.of(), "fixture073.farm", 4);
		_goals.insert(_id, _root);
		_trainer = new Trainer(NpcData.getInstance().getTemplate(30010));
		_trainer.spawnMe(2176, 1008, -32);
		_trainer.addListener(new ConsumerEventListener(_trainer, EventType.ON_PLAYER_SKILL_LEARN, (OnPlayerSkillLearn event) ->
		{
			if (event.getPlayer().getObjectId() == _object && event.getSkill().getId() == 3 && event.getSkill().getLevel() == 1) { _events.incrementAndGet(); }
		}, this));
		check(!_trainer.canInteract(_player) && _player.calculateDistance3D(_trainer) > Npc.INTERACTION_DISTANCE, "Started at Trainer");
		_farm = new PhantomVisibleAutoPlay(_actors, () -> _engine, _ -> true);
		_journey = new L2jPhantomLearningJourney(_goals, _actors, _progression, _navigation, _knowledge::query, _ -> true);
		_journey.enableAutonomous(_profiles, _farm::yieldAfterCurrentTarget, _farm::releasePreparationYield, PhantomAutonomousLearningPolicy.defaults());
		lifecycle.install(PhantomMaterializationLifecyclePort.chain(_journey, _farm));
		PhantomJourney073Scenario.seedPaidJourney(_id, _root, _player, _profiles, _journey, _knowledge.query().snapshot(), _trainer);
		final var candidates = new PhantomCandidateRegistry();
		final var handlers = new PhantomStepHandlerRegistry();
		_journey.registerCandidates(candidates);
		_journey.registerHandlers(handlers);
		candidates.seal();
		handlers.seal();
		_engine = new PhantomDecisionEngine(_goals, candidates, handlers, _metrics, 1);
		_engine.start();
		check(_engine.attach(_id) == PhantomDecisionEngine.AttachResult.ATTACHED, "FARM attach");
		check(_farm.start(_id, _root), "Initial FARM");
		check(_journey.permitsAutomaticVisibleDecision(_id, _root), "Expired FAILED suppressed");
		System.out.println("073 profile=" + _id + " object=" + _object + " root=" + SEED + " level=5 sword=2369 SP=150 FAILED=learning.route.deadline");
		walk(inventory);
		resumeFarm();
	}

	private void walk(Map<Integer, String> inventory) throws Exception
	{
		final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(70);
		long tick = 0;
		String last = "";
		boolean outbound = false, paid = false, interrupted = false, resumed = false;
		while (System.nanoTime() < deadline)
		{
			_engine.accept(new PhantomActivityWorkItem(_id, PhantomActivityState.ACTIVE, 1, ++tick, System.nanoTime(), PhantomActivityOverloadLevel.NORMAL));
			final var state = _engine.find(_id).orElseThrow();
			if (!state.reasonKey().equals(last))
			{
				last = state.reasonKey();
				System.out.println("073 " + last + " x=" + _player.getX() + " move=" + _player.getXdestination() + " SP=" + _player.getSp());
			}
			final var intent = _journey.automaticIntent(_id).orElseThrow();
			check(intent.goalId() == SEED && intent.target().key().equals("3:1") && intent.status() != PhantomGoalStatus.FAILED, "Invalid lesson " + intent);
			if (!paid && _player.isMoving() && _player.getXdestination() > _player.getX()) { outbound = true; }
			if (!paid && _player.getSkillLevel(3) == 1)
			{
				check(outbound && _trainer.canInteract(_player) && _player.getLastFolkNPC() == _trainer, "Missing journey/contact");
				check(intent.revision() == 10 && durable(100, 1).equals(inventory), "Incorrect CLASS delta");
				paid = true;
				System.out.println("073 CLASS trainer=30010 intent=" + intent.revision() + " SP=150->100 rank=3:1 deltaItems=0");
			}
			if (paid && _player.isMoving() && _player.getXdestination() < _player.getX())
			{
				if (!interrupted && _player.getX() < 1880 && _player.getX() > 1350)
				{
					final Player old = _player;
					check(_actors.dematerialize(_id).status() == ResultStatus.SUCCESS && World.getInstance().getPlayer(_object) == null, "Cold STORE");
					final int stoppedAt = old.getX();
					check(!old.isMoving() && PhantomJourneyLifetime.paused(_journey.automaticIntent(_id).orElseThrow()), "STORE did not interrupt the return");
					_journey.executionCheckpointCommitted(_id);
					materialize();
					check(_player != old && Math.abs(_player.getX() - stoppedAt) < 80 && _player.getX() > 1300, "Reload moved character to destination");
					check(PhantomJourneyLifetime.paused(_journey.automaticIntent(_id).orElseThrow()) && durable(100, 1).equals(inventory), "Reload lost paid lesson");
					System.out.println("073 cold STORE x=" + stoppedAt + " reloadX=" + _player.getX() + " object=" + _object + " SP=100 rank=3:1");
					interrupted = true;
				}
				else if (interrupted) { resumed = true; }
			}
			if (intent.status() == PhantomGoalStatus.COMPLETED)
			{
				check(resumed && _player.calculateDistance3D(1008, 1008, -32) <= _navigation.arrivalRadius(), "No resumed WALK to field");
				final var row = _profiles.findComponent(_id, "learning.intent").orElseThrow();
				check(intent.revision() == 11 && new PhantomGoalStateCodec().decode(row.payload()).equals(intent) && _events.get() == 1
					&& durable(100, 1).equals(inventory), "Duplicate payment or stale intent");
				check(!_journey.ownsAutomaticIntent(_id, _root) && !_journey.needsOrOwnsAutomaticIntent(_id, _root) && _journey.acceptedProfiles().isEmpty()
					&& _engine.currentGoal(_id).orElseThrow().equals(_root), "FARM not released");
				System.out.println("073 returned x=" + _player.getX() + " intent=" + intent.revision() + " events=1 rank=3:1 SP=100");
				return;
			}
			Thread.sleep(100);
		}
		throw new AssertionError("Paid journey timed out " + _engine.find(_id));
	}

	private void resumeFarm() throws Exception
	{
		_monster = new Monster(NpcData.getInstance().getTemplate(20120));
		_monster.setCurrentHp(_monster.getMaxHp());
		_monster.setCurrentMp(_monster.getMaxMp());
		_monster.spawnMe(_player.getX() + 55, _player.getY(), _player.getZ());
		final double before = _monster.getCurrentHp();
		check(_farm.start(_id, _root), "FARM handoff failed");
		final long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(22);
		while (_monster.getCurrentHp() >= before && System.nanoTime() < until) { Thread.sleep(100); }
		check(_monster.getCurrentHp() < before && _events.get() == 1, "No native FARM hit " + _player.getTarget() + " " + _player.getAI().getIntention());
		System.out.println("073 FARM AutoPlay npc=20120 HP=" + before + "->" + _monster.getCurrentHp() + " SP=" + _player.getSp() + " events=" + _events.get());
	}

	private Map<Integer, String> durable(long sp, int rank) throws Exception
	{
		check(_player.getSp() == sp && Math.max(0, _player.getSkillLevel(3)) == rank, "Runtime SP/rank");
		try (var connection = DatabaseFactory.getConnection();
			var query = connection.prepareStatement("SELECT sp, COALESCE((SELECT skill_level FROM character_skills WHERE charId=c.charId AND skill_id=3 AND class_index=0),0) FROM characters c WHERE charId=? AND classid=0");
			var items = connection.prepareStatement("SELECT object_id,item_id,count,loc FROM items WHERE owner_id=?"))
		{
			query.setInt(1, _object);
			try (var rows = query.executeQuery()) { check(rows.next() && rows.getLong(1) == sp && rows.getInt(2) == rank && !rows.next(), "Durable SP/rank"); }
			items.setInt(1, _object);
			final Map<Integer, String> result = new TreeMap<>();
			try (var rows = items.executeQuery())
			{
				while (rows.next()) { result.put(rows.getInt(1), rows.getInt(2) + ":" + rows.getLong(3) + ":" + rows.getString(4)); }
			}
			return result;
		}
	}

	private void materialize()
	{
		check(_actors.materialize(_id).status() == ResultStatus.SUCCESS, "Materialization");
		_player = World.getInstance().getPlayer(_object);
		if (_player.isTeleporting()) { _player.onTeleported(); }
	}

	private void close() throws Exception
	{
		try
		{
			if (_farm != null) { _farm.stop(_id); }
			if (_monster != null) { _monster.deleteMe(); }
			if (_trainer != null) { _trainer.deleteMe(); }
			if (_engine != null) { _engine.beginStop(); check(_engine.finishStop(), "Decision drain"); }
			if (_journey != null) { _journey.beginStop(); check(_journey.finishStop(), "Journey drain"); }
			if (_navigation != null)
			{
				_navigation.beginStop();
				final long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
				while (!_navigation.finishStop()) { check(System.nanoTime() < limit, "Navigation drain"); Thread.sleep(25); }
			}
			if (_progression != null) { _progression.beginStop(); check(_progression.finishStop(), "Progression drain"); }
			if (_actors != null) { check(_actors.shutdown().state() == PhantomMaterializationService.ServiceState.STOPPED, "STORE drain"); }
			if (_id > 0) { _profiles.find(_id).ifPresent(p -> _profiles.delete(_id, p.rowVersion())); }
			if (_knowledge != null) { _knowledge.beginStop(); check(_knowledge.finishStop(), "Knowledge drain"); }
		}
		finally { _environment.shutdown(); }
	}

	private static void check(boolean condition, String message) { if (!condition) { throw new AssertionError(message); } }
}
