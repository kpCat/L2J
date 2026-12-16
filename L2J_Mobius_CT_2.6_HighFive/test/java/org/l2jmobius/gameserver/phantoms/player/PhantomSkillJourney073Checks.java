/* Copyright (c) 2013 L2jMobius */
package org.l2jmobius.gameserver.phantoms.player;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.config.GeoEngineConfig;
import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.phantoms.PhantomDiagnosticTrace;
import org.l2jmobius.gameserver.phantoms.PhantomMetrics;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundGoalSpec;
import org.l2jmobius.gameserver.phantoms.decision.PhantomDomainRef;
import org.l2jmobius.gameserver.phantoms.decision.PhantomGoal;
import org.l2jmobius.gameserver.phantoms.decision.PhantomGoalStatus;
import org.l2jmobius.gameserver.phantoms.decision.PhantomGoalStore;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeService;
import org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationService;
import org.l2jmobius.gameserver.phantoms.profile.PhantomProfileRepository;
import org.l2jmobius.gameserver.phantoms.progression.L2jPhantomLearningJourney;
import org.l2jmobius.gameserver.phantoms.progression.L2jProgressionBackend;
import org.l2jmobius.gameserver.phantoms.progression.PhantomJourney073Scenario;
import org.l2jmobius.gameserver.phantoms.progression.PhantomLearningAlternativesChecks;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionPolicy;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionService;

/** Standalone DB-free Decision producer, using the same managed Player fixture as the native pickup checks. */
public final class PhantomSkillJourney073Checks
{
	private static final long ID = 73001;
	private static final PhantomGoal ROOT = new PhantomGoal(73, PhantomBackgroundGoalSpec.GOAL_TYPE, PhantomGoalStatus.ACTIVE,
		new PhantomDomainRef("profile", "73001"), null, 1, 0, null, List.of(), null, "farm", 500, 0, 0, 0, Map.of(), "farm", 4);

	private PhantomSkillJourney073Checks() { }

	public static void main(String[] args) throws Exception
	{
		check(!DatabaseFactory.isInitialized(), "Unexpected database");
		DatabaseFactory.disableForProcess();
		final var game = Path.of(args[0]).toRealPath();
		check(game.endsWith(Path.of("HighFive", "dist", "game")) && Files.isRegularFile(game.getParent().getParent().getParent().resolve(".geo-fixture"))
			&& !game.equals(Path.of(".").toRealPath()), "Expected the isolated --geo-fixture game");
		PhantomLearningAlternativesChecks.assertContract(new org.l2jmobius.tests.phantoms.PhantomTestContext(ID, game.getParent().getParent(), game));
		PlayerConfig.load();
		try (var scheduled = new ScheduledThreadPoolExecutor(1);
			var instant = new ThreadPoolExecutor(1, 1, 1, TimeUnit.SECONDS, new LinkedBlockingQueue<>()))
		{
			scheduled.setRemoveOnCancelPolicy(true);
			field(ThreadPool.class, "SCHEDULED_POOL").set(null, scheduled);
			field(ThreadPool.class, "INSTANT_POOL").set(null, instant);
			try
			{
				PhantomPickup109Checks.loadRecallDatapack(game.resolve("data/geodata"));
				GeoEngineConfig.load();
				GeoEngineConfig.GEODATA_PATH = game.resolve("data/geodata");
				try (var actor = new PhantomPickup109Checks.Managed(PlayerClass.FIGHTER, ID);
					var session = actor.player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512)))
				{
					run(actor, game);
				}
			}
			finally { scheduled.shutdownNow(); instant.shutdownNow(); }
		}
		check(!DatabaseFactory.isInitialized(), "Test crossed JDBC boundary");
	}

	private static void setupFighter(PhantomPickup109Checks.Managed actor) throws Exception
	{
		final var player = actor.player;
		PhantomPickup109Checks.setupStockActor(player, 5);
		player.setSp(150);
		final var sword = new Item(2369) { @Override public void updateDatabase(boolean force) { } };
		check(player.getInventory().addItem(ItemProcessType.REWARD, sword, player, null) == sword, "Sword not added");
		player.getInventory().equipItem(sword);
		check(player.getActiveWeaponInstance() == sword && player.getSkillLevel(3) < 1, "Unexpected starting gear or skill");
	}

	private static void run(PhantomPickup109Checks.Managed actor, Path game) throws Exception
	{
		final var player = actor.player;
		setupFighter(actor);
		final var constructor = PhantomProfileRepository.class.getDeclaredConstructor();
		constructor.setAccessible(true);
		final var profiles = constructor.newInstance();
		final var metrics = new PhantomMetrics();
		final var actors = new PhantomMaterializationService(profiles, PhantomIdentityLeaseRegistry.getInstance(), metrics, new PhantomDiagnosticTrace(false, 0, 0, metrics), 1);
		check(actors.start(), "Materialization unavailable");
		bind(actors, actor);
		final var knowledge = PhantomGameKnowledgeService.inertForTesting("0".repeat(64));
		check(knowledge.start(), "Knowledge unavailable");
		final var progression = new PhantomProgressionService(new L2jProgressionBackend(actors, Path.of("."), knowledge::query), PhantomProgressionPolicy.productionDefaults());
		progression.start();
		final var navigation = new PhantomNavigationService(metrics);
		check(navigation.start(), "Navigation unavailable");
		final var journey = new L2jPhantomLearningJourney(new Farm(), actors, progression, navigation, knowledge::query, _ -> true);
		// Bind one deterministic spawn because the inert snapshot has none.
		final var state = field(journey.getClass(), "_state");
		state.set(journey, java.util.Arrays.stream(state.getType().getEnumConstants()).filter(value -> value.toString().equals("RUNNING")).findFirst().orElseThrow());
		field(journey.getClass(), "_knowledgeHash").set(journey, knowledge.query().snapshot().combinedHash());
		try
		{
			navigation.startRouteLearning(game, null);
			final long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
			while (navigation.routeLearning() == null && System.nanoTime() < limit) { Thread.sleep(25); }
			check(navigation.routeLearning() != null, "Fixture route memory missing");
			player.setOnlineStatus(true, false);
			player.spawnMe(1008, 1008, -32);
			try (var elf = new PhantomPickup109Checks.Managed(PlayerClass.ELVEN_FIGHTER, ID + 1);
				var session = elf.player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512)))
			{
				setupFighter(elf);
				PhantomJourney073Scenario.run(ID, ROOT, player, elf.player, profiles, actors, progression, navigation, journey);
			}
		}
		finally
		{
			journey.beginStop(); navigation.beginStop(); progression.beginStop(); knowledge.beginStop();
			final long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
			while (!navigation.finishStop()) { check(System.nanoTime() < limit, "Navigation did not drain"); Thread.sleep(25); }
			if (player.isSpawned()) { player.decayMe(); }
			player.setOnlineStatus(false, false);
			entries(actors).remove(ID);
			actors.requestShutdown(System.nanoTime() + TimeUnit.SECONDS.toNanos(2));
			check(journey.finishStop() && progression.finishStop() && knowledge.finishStop(), "Failed to drain services");
		}
	}

	// Only replace SQL materialization, as in PhantomShutdown103Checks. Action leases are real.
	private static void bind(PhantomMaterializationService actors, PhantomPickup109Checks.Managed actor) throws Exception
	{
		final int id = actor.player.getObjectId();
		final var slot = new PhantomMaterializedPlayer(id, PhantomIdentityLeaseRegistry.getInstance(), new HeadlessPlayerOutboundSession(8, 64));
		field(slot.getClass(), "_player").set(slot, actor.player);
		field(slot.getClass(), "_nativeWork").set(slot, actor.scope);
		field(slot.getClass(), "_state").set(slot, PhantomMaterializedPlayer.State.ACTIVE);
		field(slot.getClass(), "_actionAdmissionOpen").set(slot, true);
		final var type = Class.forName(PhantomMaterializationService.class.getName() + "$Entry");
		final var constructor = type.getDeclaredConstructor(long.class, int.class, long.class, boolean.class, PhantomMaterializedPlayer.class);
		constructor.setAccessible(true);
		entries(actors).put(ID, constructor.newInstance(ID, id, 0L, false, slot));
	}

	@SuppressWarnings("unchecked")
	private static Map<Long, Object> entries(PhantomMaterializationService actors) throws Exception
	{
		return (Map<Long, Object>) field(actors.getClass(), "_activeByProfile").get(actors);
	}

	private static Field field(Class<?> type, String name) throws Exception
	{
		final var field = type.getDeclaredField(name);
		field.setAccessible(true);
		return field;
	}

	private static void check(boolean valid, String message) { if (!valid) { throw new AssertionError(message); } }

	private static final class Farm implements PhantomGoalStore
	{
		@Override public boolean profileExists(long id) { return id == ID; }
		@Override public Optional<StoredGoal> load(long id) { return id == ID ? Optional.of(new StoredGoal(ROOT, 1)) : Optional.empty(); }
		@Override public StoredGoal insert(long id, PhantomGoal goal) { throw new AssertionError(); }
		@Override public StoredGoal replace(long id, long row, PhantomGoal goal) { throw new AssertionError(); }
		@Override public void delete(long id, long row) { throw new AssertionError(); }
	}
}
