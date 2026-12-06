/* Copyright (c) 2013 L2jMobius */
package org.l2jmobius.gameserver.phantoms.player;

import java.io.DataInputStream;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.ai.PlayerAI;
import org.l2jmobius.gameserver.config.GeoEngineConfig;
import org.l2jmobius.gameserver.config.NpcConfig;
import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.config.ServerConfig;
import org.l2jmobius.gameserver.config.custom.ClassBalanceConfig;
import org.l2jmobius.gameserver.config.custom.TransmogConfig;
import org.l2jmobius.gameserver.data.xml.PlayerTemplateData;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.managers.IdManager;
import org.l2jmobius.gameserver.model.WorldObject;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork.NativeBoundaryOutcome;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork.Semantics;
import org.l2jmobius.gameserver.model.actor.appearance.PlayerAppearance;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.actor.instance.RaidBoss;
import org.l2jmobius.gameserver.model.actor.templates.PlayerTemplate;
import org.l2jmobius.gameserver.model.groups.CommandChannelInvitationService;
import org.l2jmobius.gameserver.model.groups.CommandChannelInvitationService.TemporaryReleaseOutcome;
import org.l2jmobius.gameserver.model.groups.Party;
import org.l2jmobius.gameserver.model.groups.PartyDistributionType;
import org.l2jmobius.gameserver.model.groups.PartyInvitationService;
import org.l2jmobius.gameserver.model.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.model.item.enums.ShotType;
import org.l2jmobius.gameserver.model.item.holders.Elementals;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.itemcontainer.Inventory;
import org.l2jmobius.gameserver.model.options.Augmentation;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.enums.SkillFinishType;
import org.l2jmobius.gameserver.model.variables.ItemVariables;
import org.l2jmobius.gameserver.model.zone.ZoneId;
import org.l2jmobius.gameserver.network.PlayerOutboundSession;
import org.l2jmobius.gameserver.network.SystemMessageId;
import org.l2jmobius.gameserver.network.serverpackets.ServerPacket;
import org.l2jmobius.gameserver.network.serverpackets.SystemMessage;
import org.l2jmobius.gameserver.phantoms.combat.L2jCombatBackend;
import org.l2jmobius.gameserver.phantoms.combat.PhantomAreaControl131;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatExperience;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatExperience024Checks;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatContextCatalog;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScalarTraining;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatSharedTraining040Checks;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTraining038Checks;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign;
import org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatCapability;
import org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatAdvisor047Checks;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionModel.SkillRef;
import org.l2jmobius.gameserver.phantoms.combat.PhantomLearnedEscape;
import org.l2jmobius.gameserver.phantoms.combat.PhantomOpponentObservation;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSupportEffectAuthority;
import org.l2jmobius.gameserver.phantoms.party.L2jPhantomPartyBackend;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyBackend.PartySnapshot;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberRef;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalDecision;
import org.l2jmobius.gameserver.phantoms.navigation.PhantomNativeTravelActions;
import org.l2jmobius.gameserver.scripting.ScriptEngine;
import org.l2jmobius.tests.phantoms.PhantomEarnedRecipient109Trace;

/** Actual managed Players/scopes in a DB-free process. */
public final class PhantomPickup109Checks
{
	private static int nextId = 90010900;
	private PhantomPickup109Checks() { }

	/** Arms only the stock AI state; the tested cancel/think/pickup implementations are inherited. */
	private static final class PickupAI extends PlayerAI
	{
		PickupAI(Player player) { super(player); }
		void arm(WorldObject target) { changeIntention(Intention.PICK_UP, target, null); setTarget(target); }
		void cancelCallback() { super.onActionCancel(); }
	}

	static final class Managed implements AutoCloseable
	{
		final PhantomIdentityLeaseRegistry.Lease identity;
		final Player player;
		final PhantomNativeWorkScope scope;
		Managed() throws Exception
		{
			this(PlayerClass.FIGHTER);
		}

		Managed(PlayerClass playerClass) throws Exception
		{
			this(playerClass, 0);
		}

		Managed(PlayerClass playerClass, long profileId) throws Exception
		{
			final int id = ++nextId;
			identity = PhantomIdentityLeaseRegistry.getInstance().tryAcquire(id, PhantomIdentityLeaseRegistry.OwnerKind.PHANTOM);
			check(identity != null, "identity lease unavailable");
			final var captured = new PhantomNativeWorkScope[1];
			player = StockCombatTrainingCapture.unpublished(id, playerClass, "DB_FREE_109",
				value -> { captured[0] = new PhantomNativeWorkScope(new Object(), value, identity, id, null, profileId); value.attachNativeWorkOwner(captured[0]); });
			scope = captured[0];
			check(scope.open() && scope.isCurrent() && player.isNativeWorkManaged() && !DatabaseFactory.isInitialized() && World.getInstance().findObject(id) == null, "fixture is not a real unpublished DB-free managed Player");
		}
		@Override public void close()
		{
			try
			{
				player.stopAllTasks();
				try { scope.drainAndSeal(deadline()); }
				catch (IllegalStateException expected) { check(scope.firstNativeIncident() != null && !scope.open(), "unexpected cleanup failure: " + expected); }
				check(scope.outstanding() == 0 && scope.pendingTimers() == 0, "test leaked actual tickets/timers");
				if (scope.sealed()) { scope.detach(); }
			}
			finally { player.detachNativeWorkOwner(scope); identity.close(); }
		}
	}

	private static final class PerceptionWeapon extends Item
	{
		private final ItemVariables _variables = new ItemVariables(getObjectId())
		{
			@Override public boolean restoreMe() { return false; }
		};

		PerceptionWeapon(int itemId, int visibleItemId)
		{
			super(itemId);
			_variables.set(ItemVariables.TRANSMOG_ID, visibleItemId);
		}

		@Override public ItemVariables getVariables() { return _variables; }
	}

	private static void freeTravel128() throws Exception
	{
		try (var managed = new Managed())
		{
			final var player = managed.player;
			try (var outbound = player.attachOutboundSession(new HeadlessPlayerOutboundSession(16, 256)))
			{
				PlayerNativeWork.run(player, "TEST128_NO_WORLD", () -> check(!org.l2jmobius.gameserver.phantoms.navigation.PhantomNativeTravelActions.freeTravel(player), "Unpublished actor received the Phantom waiver"));
				World.getInstance().addObject(player);
				try
				{
					check(!org.l2jmobius.gameserver.phantoms.navigation.PhantomNativeTravelActions.freeTravel(player), "Tariff waiver accepted a missing native action ticket");
					PlayerNativeWork.run(player, "TEST128_FREE_TRAVEL", () ->
					{
						check(org.l2jmobius.gameserver.phantoms.navigation.PhantomNativeTravelActions.freeTravel(player), "Exact owned Phantom action did not receive its free tariff");
						player.detachNativeWorkOwner(managed.scope);
						try { check(!org.l2jmobius.gameserver.phantoms.navigation.PhantomNativeTravelActions.freeTravel(player), "Ownerless human-like Player received the Phantom waiver"); }
						finally { player.attachNativeWorkOwner(managed.scope); }
					});
				}
				finally { World.getInstance().removeObject(player); }
			}
			PlayerNativeWork.run(player, "TEST128_CLIENT_BOUND", () -> check(!org.l2jmobius.gameserver.phantoms.navigation.PhantomNativeTravelActions.freeTravel(player), "Client-bound or absent-World actor received the Phantom waiver"));
		}
		check(!DatabaseFactory.isInitialized(), "Free travel contract initialized JDBC");
		System.out.println("TASK128_FREE_TRAVEL_OWNER_PASS DB=false nativeActions0 temporaryWorldIdentityRemoved=true ordinaryOwnerExcluded=true");
	}

	public static void main(String[] args) throws Exception
	{
		check(!DatabaseFactory.isInitialized(), "DB must remain uninitialized");
		// Stock ContactList/BlockList constructor reads fail closed before a connection can exist.
		PlayerConfig.load();
		final var scheduled = new ScheduledThreadPoolExecutor(1); scheduled.setRemoveOnCancelPolicy(true);
		final var instant = new ThreadPoolExecutor(1, 1, 1, TimeUnit.SECONDS, new LinkedBlockingQueue<Runnable>());
		final Field scheduledField = poolField("SCHEDULED_POOL"), instantField = poolField("INSTANT_POOL");
		final Object oldScheduled = scheduledField.get(null), oldInstant = instantField.get(null);
		scheduledField.set(null, scheduled); instantField.set(null, instant);
		try
		{
			if (args.length == 1 && args[0].equals("clan-visit-move019")) { immediateClanVisitMove(); return; }
			if (args.length == 1 && args[0].equals("free-travel128")) { freeTravel128(); return; }
			if (args.length == 1 && args[0].equals("party-heal024")) { partyHeal024(false); return; }
			if (args.length == 1 && args[0].equals("periodic-damage024")) { npcDamage024(false); return; }
			if (args.length == 1 && args[0].equals("raid-cc025")) { temporaryRaidChannel025(); return; }
			if (args.length == 2 && args[0].equals("raid-memory025")) { raidMemory025(Path.of(args[1])); return; }
			if (args.length == 2 && List.of("campaign038", "campaign039", "campaign040", "campaign040-resume").contains(args[0]))
			{ campaign038(Path.of(args[1]), args); return; }
			if (args.length == 5 && args[0].equals("train038")) { campaign038(Path.of(args[1]), args); return; }
			if (args.length == 2 && args[0].equals("native038")) { native038(Path.of(args[1])); return; }
			if (args.length == 2 && List.of("native047", "native047-ab").contains(args[0]))
			{ native047(Path.of(args[1]), args[0].equals("native047-ab")); return; }
			if (args.length == 2 && args[0].equals("native051"))
			{ PhantomNativeShot051Fixture.run(Path.of(args[1])); return; }
			if (args.length == 2 && args[0].equals("native061"))
			{ PhantomActionNative061Checks.run(Path.of(args[1])); return; }
			if (args.length == 13 && args[0].equals("native055"))
			{ PhantomPaidSimNative054Checks.run(java.util.Arrays.copyOfRange(args, 1, args.length), true); return; }
			if (args.length == 2 && args[0].equals("native057"))
			{ PhantomDirectNative057Checks.run(Path.of(args[1])); return; }
			if (args.length == 4 && args[0].equals("native057-advice"))
			{ PhantomDirectNative057Checks.runAdvice(Path.of(args[1]), Path.of(args[2]), args[3]); return; }
			if (args.length == 2 && args[0].equals("native058"))
			{ PhantomUtilityNative058Checks.run(Path.of(args[1])); return; }
			if (args.length == 2 && args[0].equals("native060-pending"))
			{ PhantomUtilityNative058Checks.runPending060(Path.of(args[1])); return; }
			if (args.length == 4 && args[0].equals("native060-terminal"))
			{ PhantomUtilityNative058Checks.runTerminal060(Path.of(args[1]), Path.of(args[2]), args[3]); return; }
			if (args.length == 5 && args[0].equals("native058-advice"))
			{ PhantomUtilityNative058Checks.runAdvice(Path.of(args[1]), Path.of(args[2]), Path.of(args[3]), args[4]); return; }
			if (args.length == 13 && args[0].equals("native054"))
			{ PhantomPaidSimNative054Checks.run(java.util.Arrays.copyOfRange(args, 1, args.length)); return; }
			if (args.length == 4 && List.of("native049-ab", "native049-probe").contains(args[0]))
			{ PhantomMatchedNative049Checks.run(Path.of(args[1]), args[2], args[3], args[0].equals("native049-probe")); return; }
			if (args.length == 8 && args[0].equals("native049-replay"))
			{ PhantomMatchedNative049Checks.replay(Path.of(args[1]), Path.of(args[2]), args[3], Integer.parseInt(args[4]), Integer.parseInt(args[5]), Integer.parseInt(args[6]), Integer.parseInt(args[7])); return; }
			if (args.length == 2 && List.of("native041", "native043-solo").contains(args[0]))
			{ PhantomBasicAttackNative041Checks.run(Path.of(args[1]), args[0].equals("native043-solo")); return; }
			if (args.length == 2 && List.of("linked042", "linked042-replay", "native042", "native043-linked").contains(args[0]))
			{ PhantomLinked042Fixture.run(Path.of(args[1]), args[0]); return; }
			if (args.length == 2 && List.of("campaign041", "campaign041-replay").contains(args[0]))
			{ PhantomWeaponCampaign041Fixture.run(Path.of(args[1]), args[0].endsWith("-replay")); return; }
			if (args.length == 1 && args[0].equals("direct-damage024"))
			{
				final boolean magicFailure = PlayerConfig.ALT_GAME_MAGICFAILURES;
				PlayerConfig.ALT_GAME_MAGICFAILURES = false;
				try { npcDamage024(true); }
				finally { PlayerConfig.ALT_GAME_MAGICFAILURES = magicFailure; }
				return;
			}
			if (args.length == 2 && args[0].equals("pvp-private-perception024"))
			{
				final Path scratch = Path.of(args[1]);
				final boolean transmog = TransmogConfig.ENABLE_TRANSMOG;
				TransmogConfig.ENABLE_TRANSMOG = true;
				PhantomCombatExperience.start(scratch.resolve("fixture/perception-datapack"));
				try { pvpPrivatePerception024(scratch); }
				finally
				{
					PhantomCombatExperience.stop();
					TransmogConfig.ENABLE_TRANSMOG = transmog;
				}
				return;
			}
			if (args.length == 1 && (args[0].equals("pvp-damage-witness024") || args[0].equals("sleep-sequence024")))
			{
				final boolean magicFailure = PlayerConfig.ALT_GAME_MAGICFAILURES;
				final boolean nevit = PlayerConfig.NEVIT_ENABLED;
				PlayerConfig.ALT_GAME_MAGICFAILURES = false;
				PlayerConfig.NEVIT_ENABLED = false;
				try { pvpDamageWitness024(args[0].equals("sleep-sequence024")); }
				finally
				{
					PlayerConfig.ALT_GAME_MAGICFAILURES = magicFailure;
					PlayerConfig.NEVIT_ENABLED = nevit;
				}
				return;
			}
			if (args.length == 2 && args[0].equals("party-heal-memory024")) { partyHealMemory024(Path.of(args[1])); return; }
			if ((args.length == 1 && (args[0].equals("party-recall024") || args[0].equals("pvp-return024") || args[0].equals("party-self-return024")))
				|| (args.length == 2 && (args[0].equals("party-walk024") || args[0].equals("party-defensive-control024"))))
			{
				// Peace-zone entry can otherwise start the unrelated SQL-backed Nevit timer.
				final boolean nevit = PlayerConfig.NEVIT_ENABLED;
				PlayerConfig.NEVIT_ENABLED = false;
				try
				{
					switch (args[0])
					{
						case "party-recall024" -> partyRecall024();
						case "party-walk024" -> partyWalk024(Path.of(args[1]));
						case "party-defensive-control024" -> partyDefensiveControl024(Path.of(args[1]));
						default -> pvpReturn024(args[0].equals("party-self-return024"));
					}
				}
				finally { PlayerConfig.NEVIT_ENABLED = nevit; }
				return;
			}
			if (args.length == 1 && args[0].equals("cleanup126")) { cleanup126(); return; }
			if (args.length == 1 && args[0].equals("restore126")) { restore126(); return; }
			if (args.length == 1 && args[0].equals("consume123")) { consume123(); return; }
			if (args.length == 1 && args[0].equals("delivery-ordinary")) { deliveryOrdinary(); return; }
			if (args.length == 1 && args[0].equals("delivery-window")) { deliveryWindow(); return; }
			if (args.length == 1 && args[0].equals("delivery-mismatch")) { deliveryMismatch(); return; }
			cancelReentry();
			if (args.length == 1 && args[0].equals("trace")) { strictDelayed(); diagnosticIsolation(); }
			else if (args.length == 0 || !args[0].equals("reentry"))
			{
				strictDelayed(); pairedAdmissionAndDrain(); sealedRecipient(); staleEpoch(); competingLoot(); cancelledBeforeThink(); diagnosticIsolation(); writerFailure();
			}
			check(!DatabaseFactory.isInitialized(), "test initialized DB");
			System.out.println("TASK109_PICKUP_PASS DB=false worldPlayersPublished=0 nativeAcceptance=false");
		}
		finally
		{
			scheduled.shutdownNow(); instant.shutdownNow();
			check(scheduled.awaitTermination(3, TimeUnit.SECONDS) && instant.awaitTermination(3, TimeUnit.SECONDS), "executor leaked");
			scheduledField.set(null, oldScheduled); instantField.set(null, oldInstant);
		}
	}

	private static void immediateClanVisitMove() throws Exception
	{
		try (var fixture = new Managed())
		{
			final var player = fixture.player;
			final var ai = (PlayerAI) player.getAI();
			final var destination = new org.l2jmobius.gameserver.model.Location(100, 100, 100);
			player.disableAllSkills();
			ai.moveImmediately(destination);
			check(ai.getNextIntention() == null && !player.isMoving(), "A blocked clan visit queued a MOVE outside its owner.");
			ai.setIntention(Intention.MOVE_TO, destination);
			check(ai.getNextIntention() != null && ai.getNextIntention().getIntention() == Intention.MOVE_TO, "Stock MOVE lost its deferred behavior.");
			ai.setIntention(Intention.IDLE);
			player.enableAllSkills();
			final class VisitCastAI extends PlayerAI
			{
				VisitCastAI() { super(player); }
				@Override protected void onIntentionMoveTo(org.l2jmobius.gameserver.model.interfaces.ILocational point) { changeIntention(Intention.MOVE_TO, point, null); }
				void interruptMove(org.l2jmobius.gameserver.model.skill.Skill toggle) { changeIntention(Intention.CAST, toggle, null); }
			}
			final var skills = new org.l2jmobius.gameserver.model.StatSet();
			skills.set("skill_id", 1);
			skills.set("level", 1);
			skills.set("operateType", "T");
			final var toggle = new org.l2jmobius.gameserver.model.skill.Skill(skills);
			final var visitAi = new VisitCastAI();
			visitAi.moveImmediately(destination);
			visitAi.interruptMove(toggle);
			check(visitAi.getNextIntention() == null, "A toggle interrupted MOVE and queued a stale clan route.");
			visitAi.setIntention(Intention.MOVE_TO, destination);
			visitAi.interruptMove(toggle);
			check(visitAi.getNextIntention() != null && visitAi.getNextIntention().getIntention() == Intention.MOVE_TO, "A stock MOVE stopped resuming after toggle.");
		}
		check(!DatabaseFactory.isInitialized(), "Clan native ownership check initialized JDBC.");
		System.out.println("CLAN_VISIT019_IMMEDIATE_MOVE_PASS DB0 World0");
	}

	private static void cleanup126() throws Exception
	{
		try (var managed = new Managed())
		{
			final Player player = managed.player;
			final var access = Player.class.getDeclaredField("_accessLevel"); access.setAccessible(true);
			access.set(player, org.l2jmobius.gameserver.data.xml.AdminData.getInstance().getAccessLevel(0));
			check(!player.isGM(), "native effect fixture must remain an ordinary Player");
			final double base = player.getMaxMp();
			final var passiveExits = new AtomicInteger(); final var activeExits = new AtomicInteger();
			final var passive = manaSkill126(126213, true, 100, passiveExits);
			final var active = manaSkill126(126214, false, 50, activeExits);
			PlayerNativeWork.run(player, "TEST126_PREPARE_NATIVE_EFFECTS", () ->
			{
				player.addSkill(passive, false);
				final var info = new org.l2jmobius.gameserver.model.skill.BuffInfo(player, player, active);
				info.addEffect(active.getEffects(org.l2jmobius.gameserver.model.skill.EffectScope.GENERAL).getFirst());
				player.getEffectList().add(info);
				check(Math.abs(player.getMaxMp() - base - 150) < 0.01, "actual passive and active native MP functions were not installed");
				player.setCurrentMp(base + 75); player.getStatus().stopHpMpRegeneration();
			});
			managed.scope.drainAndSeal(deadline());
			managed.scope.teardown(player::completeNativeCleanupEffects, deadline());
			managed.scope.teardown(player::completeNativeCleanupEffects, deadline());
			check(activeExits.get() == 1 && passiveExits.get() == 0, "repeated pre-STORE cleanup replayed a callback or exited a learned passive");
			check(Math.abs(player.getMaxMp() - base - 100) < 0.01, "pre-STORE cleanup removed learned passive MAX_MP");
			check(Math.abs(player.getCurrentMp() - base - 75) < 0.01, "pre-STORE cleanup irreversibly clamped native MP to a passive-free maximum");
			check(player.getKnownSkill(passive.getId()) == passive && player.getEffectList().getPassives().stream().anyMatch(info -> info.getSkill() == passive) && player.getEffectList().getEffects().isEmpty(), "cleanup lost passive identity or retained temporary effects");
			managed.scope.terminalStore(() -> check(Math.abs(player.getMaxMp() - base - 100) < 0.01 && Math.abs(player.getCurrentMp() - base - 75) < 0.01, "native STORE boundary observed different passive-derived vitals"));
			PhantomMaterializedPlayer.disposeStoredEffects(player, managed.scope, deadline());
			player.getEffectList().stopAllEffectsWithoutExclusions(false, false);
			check(activeExits.get() == 1 && passiveExits.get() == 1, "final sealed cleanup skipped or replayed a native effect callback");
			check(player.getEffectList().getPassives().isEmpty() && Math.abs(player.getMaxMp() - base) < 0.01, "final full cleanup stopped removing passive native effects");
			check(!DatabaseFactory.isInitialized() && World.getInstance().findObject(player.getObjectId()) == null, "native cleanup contract published a World Player or initialized DB");
			System.out.println("TASK126_CLEANUP_PASS passiveMaxMp=true activeRemoved=true currentMpPreserved=true terminalStoreBoundary=true finalPassiveRemoval=true DB=false WorldPublished=0");
		}
	}

	private static void restore126() throws Exception
	{
		try (var managed = new Managed())
		{
			final Player player = managed.player;
			final var access = Player.class.getDeclaredField("_accessLevel"); access.setAccessible(true);
			access.set(player, org.l2jmobius.gameserver.data.xml.AdminData.getInstance().getAccessLevel(0));
			final double base = player.getMaxHp(), savedHp = base / 2, savedMp = player.getMaxMp() / 2, savedCp = player.getMaxCp() / 2;
			player.setOriginalCpHpMp(savedCp, savedHp, savedMp);
			try { player.restoreNativeLoadVitals(); throw new AssertionError("unowned restore accepted"); }
			catch (IllegalStateException expected) { check("NATIVE_LOAD_VITALS_CONTEXT_REQUIRED".equals(expected.getMessage()), "wrong unowned restore failure"); }
			PlayerNativeWork.run(player, "TEST126_RESTORE_EFFECTS", () ->
			{
				player.setCurrentHp(savedHp); player.setCurrentMp(savedMp); player.setCurrentCp(savedCp);
				final var set = new org.l2jmobius.gameserver.model.StatSet();
				set.set("skill_id", 126311); set.set("level", 1); set.set("name", "Restored native HP effect contract");
				set.set("operateType", org.l2jmobius.gameserver.model.skill.SkillOperateType.A2); set.set("abnormalTime", -1);
				final var skill = new org.l2jmobius.gameserver.model.skill.Skill(set);
				final var effectSet = new org.l2jmobius.gameserver.model.StatSet(); effectSet.set("name", "Buff");
				final var effect = new org.l2jmobius.gameserver.model.effects.AbstractEffect(null, null, effectSet, new org.l2jmobius.gameserver.model.StatSet())
				{
					@Override public void onStart(org.l2jmobius.gameserver.model.actor.Creature effector, org.l2jmobius.gameserver.model.actor.Creature effected, org.l2jmobius.gameserver.model.skill.Skill value) { effected.setCurrentHp(effected.getCurrentHp() + base / 10); }
				};
				effect.attach(new org.l2jmobius.gameserver.model.stats.functions.FuncTemplate(null, null, "Mul", -1, org.l2jmobius.gameserver.model.stats.Stat.MAX_HP, 1.1));
				final var info = new org.l2jmobius.gameserver.model.skill.BuffInfo(player, player, skill); info.addEffect(effect); player.getEffectList().add(info);
				check(player.getCurrentHp() > savedHp && player.getMaxHp() > base, "actual native continuous effect did not reproduce restore-time heal");
				player.restoreNativeLoadVitals(); player.getStatus().stopHpMpRegeneration();
				check(Math.abs(player.getCurrentHp() - savedHp) < 0.01 && Math.abs(player.getCurrentMp() - savedMp) < 0.01 && Math.abs(player.getCurrentCp() - savedCp) < 0.01, "native effect restoration replayed one-time healing over SQL vitals");
				check(player.getMaxHp() > base && !player.getEffectList().getEffects().isEmpty(), "login correction removed the restored continuous effect");
				try { player.restoreNativeLoadVitals(); throw new AssertionError("replayed login correction accepted"); }
				catch (IllegalStateException expected) { check("NATIVE_LOAD_VITALS_CONTEXT_REQUIRED".equals(expected.getMessage()), "wrong repeated restore failure"); }
			});
			managed.scope.drainAndSeal(deadline()); managed.scope.teardown(player::completeNativeCleanupEffects, deadline());
			check(managed.scope.firstNativeIncident() == null && !DatabaseFactory.isInitialized() && World.getInstance().findObject(player.getObjectId()) == null, "restore contract changed native ownership/DB/World");
			System.out.println("TASK126_RESTORE_PASS savedSQLVitals=true continuousEffectRetained=true replayRejected=true unownedRejected=true DB=false WorldPublished=0");
		}
	}

	private static org.l2jmobius.gameserver.model.skill.Skill manaSkill126(int id, boolean passive, int amount, AtomicInteger exits)
	{
		final var set = new org.l2jmobius.gameserver.model.StatSet();
		set.set("skill_id", id); set.set("level", 1); set.set("name", "Native cleanup MP contract");
		set.set("operateType", passive ? org.l2jmobius.gameserver.model.skill.SkillOperateType.P : org.l2jmobius.gameserver.model.skill.SkillOperateType.A2);
		set.set("targetType", org.l2jmobius.gameserver.model.skill.targets.TargetType.SELF); set.set("abnormalTime", -1);
		final var skill = new org.l2jmobius.gameserver.model.skill.Skill(set);
		final var effectSet = new org.l2jmobius.gameserver.model.StatSet(); effectSet.set("name", "Buff");
		final var effect = new org.l2jmobius.gameserver.model.effects.AbstractEffect(null, null, effectSet, new org.l2jmobius.gameserver.model.StatSet())
		{
			@Override public void onExit(org.l2jmobius.gameserver.model.actor.Creature effector, org.l2jmobius.gameserver.model.actor.Creature effected, org.l2jmobius.gameserver.model.skill.Skill skill) { exits.incrementAndGet(); }
		};
		effect.attach(new org.l2jmobius.gameserver.model.stats.functions.FuncTemplate(null, null, "Add", -1, org.l2jmobius.gameserver.model.stats.Stat.MAX_MP, amount));
		skill.addEffect(passive ? org.l2jmobius.gameserver.model.skill.EffectScope.PASSIVE : org.l2jmobius.gameserver.model.skill.EffectScope.GENERAL, effect);
		return skill;
	}

	private static void consume123() throws Exception
	{
		final Field observer = org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.class.getDeclaredField("_pickupObserver"); observer.setAccessible(true);
		final Object previous = observer.get(null);
		final var events = new ArrayList<long[]>();
		try (var managed = new Managed())
		{
			observer.set(null, (java.util.function.BiConsumer<String, long[]>) (kind, values) -> { if (kind.equals("CONSUME")) { events.add(values); } });
			final var item = new org.l2jmobius.gameserver.model.item.instance.Item(90123001, 1835);
			item.setOwnerId(managed.player.getObjectId()); item.setCount(600);
			item.changeCount(org.l2jmobius.gameserver.model.item.enums.ItemProcessType.NONE, -2, managed.player, null);
			check(events.isEmpty(), "unscoped count change fabricated a native consumption receipt");
			PlayerNativeWork.run(managed.player, "TEST123_CONSUME", () -> item.changeCount(org.l2jmobius.gameserver.model.item.enums.ItemProcessType.NONE, -2, managed.player, null));
			check(events.size() == 1 && java.util.Arrays.equals(events.getFirst(), new long[] {managed.player.getObjectId(), item.getObjectId(), 1835, 598, managed.player.getObjectId(), 2, 596, managed.scope.epoch()}), "actual locked ItemProcessType.NONE decrement was not captured exactly");
			check(item.getCount() == 596 && managed.scope.open() && managed.scope.firstNativeIncident() == null && !DatabaseFactory.isInitialized(), "observer changed native count/owner/DB outcome");
			System.out.println("TASK123_CONSUME_HOOK_PASS realItemWriter=true currentTicket=true SQL0 WorldPublished0 GameServer0");
		}
		finally { observer.set(null, previous); }
	}

	private static Party party(Managed... members)
	{
		final var party = new Party(members[0].player, PartyDistributionType.RANDOM);
		for (int i = 1; i < members.length; i++) { party.getMembers().add(members[i].player); }
		for (Managed member : members) { member.player.setParty(party); }
		return party;
	}

	private static void partyHealMemory024(Path scratch) throws Exception
	{
		try (var entries = Files.list(scratch))
		{
			check(entries.findAny().isEmpty(), "native heal memory fixture needs a fresh empty datapack under scratch");
		}
		PhantomCombatExperience.start(scratch);
		try { partyHeal024(true); }
		finally { PhantomCombatExperience.stop(); }
		try (var checkpoint = new DataInputStream(Files.newInputStream(scratch.resolve("data/phantoms/combat/learned/experience-v1.bin"))))
		{
			check(checkpoint.readInt() == 1 && checkpoint.readLong() == 1 && checkpoint.readLong() == 0,
				"expected one durable outcome for the admitted group heal and none for revoked roster");
		}
		System.out.println("TASK024_NATIVE_GROUP_HEAL_EXPERIENCE_PASS");
	}

	private static void loadRecallDatapack() throws Exception
	{
		loadRecallDatapack(Path.of("nonexistent-test-geodata").toAbsolutePath());
	}

	static void loadRecallDatapack(Path geoRoot) throws Exception
	{
		final Path datapack = Path.of(".").toRealPath();
		StockCombatTrainingCapture.loadHandlers(datapack, geoRoot);
	}

	private static void pvpReturn024(boolean mixedParty) throws Exception
	{
		loadRecallDatapack();
		final var skill = SkillData.getInstance().getSkill(1050, 2);
		try (var managed = new Managed(); var outbound = managed.player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512)))
		{
			final Player player = managed.player;
			final var access = Player.class.getDeclaredField("_accessLevel");
			access.setAccessible(true);
			access.set(player, org.l2jmobius.gameserver.data.xml.AdminData.getInstance().getAccessLevel(0));
			player.getStat().setLevel((byte) 80);
			player.setOnlineStatus(true, false);
			player.spawnMe(100, 100, -2000);
			final Player human = mixedParty ? ordinaryPlayer() : null;
			final var humanStart = new org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPoint(160, 160, -2000, 0);
			PhantomLearnedEscape.Attempt attempt = null;
			try
			{
				player.addSkill(skill, false);
				player.setCurrentHp(player.getMaxHp());
				player.setCurrentMp(player.getMaxMp());
				final var before = PhantomNativeTravelActions.point(player);
				if (human == null)
				{
					check(PhantomLearnedEscape.startPvpReturn(player, 1, () -> true) == null && !player.isCastingNow(),
						"Return was admitted without time to finish the stock cast");
					attempt = PhantomLearnedEscape.startPvpReturn(player, TimeUnit.SECONDS.toNanos(12), () -> true);
				}
				else
				{
					access.set(human, org.l2jmobius.gameserver.data.xml.AdminData.getInstance().getAccessLevel(0));
					human.setOnlineStatus(true, false);
					human.spawnMe(humanStart.x(), humanStart.y(), humanStart.z());
					final var party = new Party(human, PartyDistributionType.RANDOM);
					party.getMembers().add(player);
					human.setParty(party);
					player.setParty(party);
					final var real = MemberRef.real(human.getObjectId());
					final var phantom = MemberRef.phantom(1, player.getObjectId());
					final var roster = new PartySnapshot(real, List.of(real, phantom), PartyDistributionType.RANDOM);
					check(L2jPhantomPartyBackend.nativeDefensiveRosterCurrent(roster)
						&& !L2jPhantomPartyBackend.nativeDefensiveRosterCurrent(new PartySnapshot(phantom, roster.members(), PartyDistributionType.RANDOM)),
						"native defense roster rejected a human or accepted the wrong leader");
					final int cast = PhantomLearnedEscape.previewPartyMemberReturnMillis(player).orElseThrow();
					check(PhantomLearnedEscape.previewPartyMemberReturnMillis(human).isEmpty()
						&& PhantomLearnedEscape.startPartyMemberReturn(player, cast, () -> true) == null,
						"Mixed Return admitted a human or a cast without time to settle");
					attempt = PhantomLearnedEscape.startPartyMemberReturn(player, 12000,
						() -> L2jPhantomPartyBackend.nativeDefensiveRosterCurrent(roster));
				}
				check(attempt != null && attempt.pvpReturnStatus() == PhantomLearnedEscape.Status.PENDING, "Return did not publish its own stock task");
				final long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(12);
				while (attempt.pvpReturnStatus() == PhantomLearnedEscape.Status.PENDING && System.nanoTime() < until) { Thread.sleep(10); }
				final var receipt = attempt.receipt();
				check(attempt.pvpReturnStatus() == PhantomLearnedEscape.Status.ARRIVED && receipt != null
					&& receipt.skillId() == 1050 && receipt.level() == 2 && receipt.arrivals().size() == 1,
					"Return did not settle at its exact native destination: " + receipt);
				final var arrival = receipt.arrivals().getFirst();
				check(arrival.epoch() == managed.scope.epoch() && arrival.before().equals(before)
					&& arrival.after().equals(PhantomNativeTravelActions.point(player)) && player.isInsideZone(ZoneId.PEACE),
					"Return receipt did not match the actual peaceful arrival");
				check(human == null || humanStart.equals(PhantomNativeTravelActions.point(human)) && !human.isTeleporting()
					&& player.getParty() == human.getParty() && human.getParty().getLeader() == human, "Self Return changed the human's location or Party authority");
			}
			finally
			{
				if (attempt != null) { attempt.cancel(); }
				player.setOnlineStatus(false, false);
				if (player.isSpawned()) { player.decayMe(); }
				if (human != null)
				{
					player.setParty(null);
					human.setParty(null);
					human.stopAllTasks();
					human.setOnlineStatus(false, false);
					if (human.isSpawned()) { human.decayMe(); }
				}
			}
		}
		check(!DatabaseFactory.isInitialized(), "native solo Return fixture initialized DB");
		System.out.println(mixedParty ? "TASK024_NATIVE_PARTY_SELF_RETURN_EXACT_ARRIVAL_PASS" : "TASK024_NATIVE_PVP_RETURN_EXACT_ARRIVAL_PASS");
	}

	private static void pvpPrivatePerception024(Path root) throws Exception
	{
		ClassBalanceConfig.load();
		loadRecallDatapack(root.resolve("geo"));
		final var geo = GeoEngine.getInstance();
		final var skills = SkillData.getInstance();
		final var fire = skills.getSkill(1230, 1);
		final var wind = skills.getSkill(1177, 1);
		final var sleep = skills.getSkill(1069, 130);
		final var enemyCast = skills.getSkill(1177, 5);
		final var resist = skills.getSkill(1191, 3);
		check(geo.hasGeo(104, 104), "perception fixture needs native geodata");
		try (var caster = new Managed(); var recipient = new Managed(); var secondOpponent = new Managed(PlayerClass.ARCHMAGE);
			var outbound = caster.player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512));
			var targetOutbound = recipient.player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512)))
		{
			final Player actor = caster.player;
			final Player target = recipient.player;
			final Player mage = secondOpponent.player;
			final var players = List.of(actor, target, mage);
			final var access = Player.class.getDeclaredField("_accessLevel");
			access.setAccessible(true);
			// Player#setName also publishes to the SQL-backed CharInfoTable.
			final var name = WorldObject.class.getDeclaredField("_name");
			name.setAccessible(true);
			final var regularAccess = org.l2jmobius.gameserver.data.xml.AdminData.getInstance().getAccessLevel(0);
			actor.getStat().setLevel((byte) 80);
			target.getStat().setLevel((byte) 20);
			mage.getStat().setLevel((byte) 20);
			for (Player player : players)
			{
				access.set(player, regularAccess);
				name.set(player, "Perception" + player.getObjectId());
				player.setOnlineStatus(true, false);
			}
			final int ground = geo.getHeight(104, 104, -2000);
			actor.spawnMe(104, 104, ground);
			target.spawnMe(110, 104, ground);
			mage.spawnMe(106, 110, ground);
			try
			{
				for (Player player : players)
				{
					player.setInvul(false);
					player.setCurrentHp(player.getMaxHp());
					player.setCurrentCp(player.getMaxCp());
					player.setCurrentMp(player.getMaxMp());
				}
				for (Skill skill : List.of(fire, wind, sleep)) { actor.addSkill(skill, false); }
				target.addSkill(wind, false);
				final var dagger = new PerceptionWeapon(10, 0);
				target.getInventory().addItem(ItemProcessType.REWARD, dagger, target, null);
				target.getInventory().equipItem(dagger);
				target.setPvpFlag(1);
				target.setPvpFlagLasts(System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(60));
				actor.setPvpFlag(1);
				actor.setPvpFlagLasts(System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(60));
				final int displayId = target.getInventory().getPaperdollItemDisplayId(Inventory.PAPERDOLL_RHAND);
				final int fireDefense = target.getDefenseElementValue(fire.getElement());
				check(displayId == 10, "perception fixture did not equip a visible dagger");
				PhantomCombatExperience024Checks.checkNativePvpHiddenMutation(actor, target, List.of(fire, wind, sleep), () ->
				{
					target.getStat().setLevel((byte) 79);
					target.setCurrentHp(11);
					target.setCurrentCp(12);
					target.setCurrentMp(13);
					dagger.setEnchantLevel(12);
					resist.applyEffects(target, target);
					sleep.applyEffects(target, target);
					target.addSkill(enemyCast, false);
					target.disableSkill(enemyCast, 10000);
					check(target.getLevel() == 79 && target.getCurrentHp() == 11 && target.getCurrentCp() == 12
						&& target.getCurrentMp() == 13 && dagger.getEnchantLevel() == 12
						&& target.getDefenseElementValue(fire.getElement()) > fireDefense && target.isAffectedBySkill(sleep.getId())
						&& target.getKnownSkill(enemyCast.getId()) == enemyCast && target.isSkillDisabled(enemyCast)
						&& target.getInventory().getPaperdollItemDisplayId(Inventory.PAPERDOLL_RHAND) == displayId,
						"fixture did not mutate the hidden fields independently of appearance");
				});
				final var baseline = PhantomOpponentObservation.observe(actor, target);
				final var equipped = checkVisibleWeapon024(actor, target, List.of(fire, wind, sleep), baseline);
				target.getAppearance().setVisibleName("masked");
				final var unknown = PhantomOpponentObservation.observe(actor, target);
				check(baseline.classId() == 0 && unknown.classId() == -1 && unknown.confidence() < equipped.confidence(),
					"an unavailable class retained exact class confidence");
				target.getAppearance().setVisibleName(null);
				target.stopSkillEffects(SkillFinishType.REMOVED, sleep.getId());
				target.enableSkill(enemyCast);
				target.setCurrentMp(target.getMaxMp());
				target.setTarget(actor);
				target.setChargedShot(ShotType.SPIRITSHOTS, true);
				check(target.useMagic(enemyCast, true, false), "stock public enemy cast did not start");
				final var announced = PhantomOpponentObservation.observe(actor, target);
				check(announced.casting() && announced.burst() > equipped.burst(), "public cast was absent from the danger forecast");
				target.abortCast();
				check(PhantomTacticalDecision.supportDangerMillis(actor, List.of(), System.nanoTime() + TimeUnit.SECONDS.toNanos(1)).isEmpty(),
					"quiet ally invented a heal deadline");
				actor.reduceCurrentHp(20, target, false, false, null);
				final var struck = PhantomOpponentObservation.observe(actor, target);
				check(actor.recentPlayerAttackNanos(target.getObjectId()) > 0 && struck.footAttack()
					&& struck.damagePerSecond() > equipped.damagePerSecond(), "canonical incoming hit was absent from the danger forecast");
				final int oneWindow = PhantomTacticalDecision.supportDangerMillis(actor, List.of(), System.nanoTime() + TimeUnit.SECONDS.toNanos(1)).orElseThrow();
				final var otherClass = PhantomOpponentObservation.observe(actor, mage);
				check(otherClass.classId() == PlayerClass.ARCHMAGE.getId() && otherClass.estimatedLevel() > equipped.estimatedLevel(),
					"known hostile class did not affect the estimate");
				final double hp = actor.getCurrentHp();
				final double cp = actor.getCurrentCp();
				actor.reduceCurrentHp(20, mage, false, false, null);
				actor.setCurrentHp(hp);
				actor.setCurrentCp(cp);
				final int bothWindow = PhantomTacticalDecision.supportDangerMillis(actor, List.of(), System.nanoTime() + TimeUnit.SECONDS.toNanos(1)).orElseThrow();
				check(actor.recentPlayerAttackers(2).containsAll(List.of(target.getObjectId(), mage.getObjectId())) && bothWindow < oneWindow,
					"the observed second attacker did not shorten the danger window at the same own resources");
			}
			finally
			{
				target.abortCast();
				for (Player player : players)
				{
					player.setOnlineStatus(false, false);
					if (player.isSpawned()) { player.decayMe(); }
				}
			}
		}
		check(!DatabaseFactory.isInitialized(), "native PvP perception fixture initialized DB");
		System.out.println("TASK024_NATIVE_PVP_PERCEPTION_PASS private=level,pools,enchant,resist,sleep,skill-rank,cooldown,SA,attribute,augmentation invariant=observation,risk,key,tactic,fallback,stock public=transmog,known-class,cast,two-attackers DB=false");
	}

	private static PhantomOpponentObservation checkVisibleWeapon024(Player actor, Player target, List<Skill> skills,
		PhantomOpponentObservation baseline) throws ReflectiveOperationException
	{
		final int daggerDisplay = 10;
		final var plain = new PerceptionWeapon(6579, daggerDisplay);
		final var acumen = new PerceptionWeapon(6608, daggerDisplay);
		final var inventory = target.getInventory();
		inventory.addItem(ItemProcessType.REWARD, plain, target, null);
		inventory.addItem(ItemProcessType.REWARD, acumen, target, null);
		// Supply the fields normally restored from item_attributes/item_elementals without opening the pool.
		final var augmentation = Item.class.getDeclaredField("_augmentation");
		final var attributes = Item.class.getDeclaredField("_elementals");
		augmentation.setAccessible(true);
		attributes.setAccessible(true);
		augmentation.set(acumen, new Augmentation(131073));
		attributes.set(acumen, new Elementals[] { new Elementals(Elementals.FIRE, 150) });
		inventory.equipItem(plain);
		check(target.getActiveWeaponInstance() == plain && target.getKnownSkill(3047) == null
			&& plain.getAttackElementPower() == 0 && !plain.isAugmented(), "plain stock Arcana Mace had hidden bonuses");
		check(baseline.equals(PhantomOpponentObservation.observe(actor, target)), "the underlying grade escaped the visible dagger");
		PhantomCombatExperience024Checks.checkNativePvpHiddenMutation(actor, target, skills, () ->
		{
			inventory.equipItem(acumen);
			final var bonus = target.getKnownSkill(3047);
			check(target.getActiveWeaponInstance() == acumen && bonus != null && bonus.getLevel() == 2
				&& target.getAttackElementValue(Elementals.FIRE) >= 150 && acumen.isAugmented()
				&& inventory.getPaperdollItemDisplayId(Inventory.PAPERDOLL_RHAND) == daggerDisplay,
				"stock Acumen, elemental attribute or augmentation did not equip behind the same display");
		});
		acumen.getVariables().set(ItemVariables.TRANSMOG_ID, 0);
		final var visibleMace = PhantomOpponentObservation.observe(actor, target);
		check(inventory.getPaperdollItemDisplayId(Inventory.PAPERDOLL_RHAND) == acumen.getId()
			&& target.getActiveWeaponInstance() == acumen && visibleMace.weaponGrade() > baseline.weaponGrade()
			&& visibleMace.estimatedLevel() > baseline.estimatedLevel() && visibleMace.estimatedLevel() < 76,
			"the same stock mace with a new appearance did not give a soft grade-based estimate");
		return visibleMace;
	}

	private static void pvpDamageWitness024(boolean sleepSequence) throws Exception
	{
		ClassBalanceConfig.load();
		loadRecallDatapack();
		final var skill = SkillData.getInstance().getSkill(1177, 5);
		final var messages = new ArrayBlockingQueue<String>(16);
		final var announcedToClient = new AtomicInteger();
		final var headless = new HeadlessPlayerOutboundSession(32, 512);
		final var observedOutbound = new PlayerOutboundSession()
		{
			@Override public SessionKind kind() { return SessionKind.HEADLESS; }
			@Override public void send(Player player, ServerPacket packet)
			{
				headless.send(player, packet);
				if (packet instanceof SystemMessage message)
				{
					messages.offer(message.getSystemMessageId().getName());
					if (message.getSystemMessageId() == SystemMessageId.C1_HAS_DONE_S3_POINTS_OF_DAMAGE_TO_C2)
					{
						announcedToClient.set(message.getParams()[2].getIntValue());
					}
				}
			}
		};
		try (var caster = new Managed(); var recipient = new Managed();
			var outbound = caster.player.attachOutboundSession(observedOutbound);
			var targetOutbound = recipient.player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512)))
		{
			final Player actor = caster.player;
			final Player target = recipient.player;
			final var access = Player.class.getDeclaredField("_accessLevel");
			access.setAccessible(true);
			for (Player player : List.of(actor, target))
			{
				access.set(player, org.l2jmobius.gameserver.data.xml.AdminData.getInstance().getAccessLevel(0));
				player.getStat().setLevel((byte) 80);
				player.setOnlineStatus(true, false);
			}
			actor.spawnMe(100, 100, -2000);
			target.spawnMe(sleepSequence ? 130 : 160, 100, -2000);
			try
			{
				for (Player player : List.of(actor, target))
				{
					player.setInvul(false);
					player.setCurrentHp(player.getMaxHp());
					player.setCurrentMp(player.getMaxMp());
					player.setCurrentCp(player.getMaxCp());
				}
				actor.addSkill(skill, false);
				final var weapon = actor.getInventory().addItem(ItemProcessType.REWARD, 68, 1, actor, null);
				check(weapon != null, "fixture stock sword was unavailable");
				actor.getInventory().equipItem(weapon);
				check(actor.getActiveWeaponInstance() == weapon, "fixture could not equip the stock sword");
				target.setPvpFlag(1);
				target.setPvpFlagLasts(System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(30));
				if (sleepSequence)
				{
					exerciseSleepSequence024(caster, target);
					return;
				}
				final var announcements = new AtomicInteger();
				final var received = new CountDownLatch(1);
				final var cancelled = new PlayerNativeEvidence.CastIdentity();
				actor.setTarget(target);
				actor.setChargedShot(ShotType.SPIRITSHOTS, true);
				final boolean accepted = PlayerNativeEvidence.observePvpCastDispatch(caster.scope, target, skill, cancelled,
					announcements::addAndGet, () -> actor.useMagic(skill, true, false));
				check(accepted && cancelled.bound(), "cancellable stock spell did not bind: accepted=" + accepted
					+ " ready=" + actor.checkDoCastConditions(skill) + " selected=" + (actor.getTarget() == target)
					+ " ai=" + actor.getAI().getIntention() + " casting=" + actor.isCastingNow()
					+ " peace=" + actor.isInsideZone(ZoneId.PEACE) + "/" + target.isInsideZone(ZoneId.PEACE));
				actor.abortCast();
				actor.enableSkill(skill);
				actor.sendDamageMessage(target, 998, false, false, false);
				check(announcedToClient.getAndSet(0) == 998 && announcements.get() == 0,
					"an unbound client-facing message inherited the cancelled attempt");
				messages.clear();
				final double targetPool = target.getCurrentHp() + target.getCurrentCp();
				final var cast = new PlayerNativeEvidence.CastIdentity();
				actor.setTarget(target);
				actor.setChargedShot(ShotType.SPIRITSHOTS, true);
				check(PlayerNativeEvidence.observePvpCastDispatch(caster.scope, target, skill, cast, amount ->
				{
					announcements.addAndGet(amount);
					received.countDown();
				}, () -> actor.useMagic(skill, true, false)) && cast.bound(), "stock Wind Strike did not bind to the attempt");
				final long castMillis = org.l2jmobius.gameserver.model.stats.Formulas.calcAtkSpd(actor, skill, skill.getHitTime());
				check(received.await(castMillis + 3000, TimeUnit.MILLISECONDS) && announcements.get() > 0
					&& announcements.get() == announcedToClient.get(),
					"exact Wind Strike did not witness its outgoing announcement: casting=" + actor.isCastingNow()
					+ " nativeMs=" + castMillis + " damage=" + (targetPool - target.getCurrentHp() - target.getCurrentCp())
					+ " announced=" + announcements.get() + " messages=" + messages + " incident=" + caster.scope.firstNativeIncident());
				check(target.getCurrentHp() + target.getCurrentCp() < targetPool, "fixture dealt no stock PvP damage");
			}
			finally
			{
				actor.abortCast();
				for (Player player : List.of(actor, target))
				{
					player.setOnlineStatus(false, false);
					if (player.isSpawned()) { player.decayMe(); }
				}
			}
		}
		check(!DatabaseFactory.isInitialized(), "native PvP damage fixture initialized DB");
		System.out.println("TASK024_NATIVE_PVP_PUBLIC_DAMAGE_EXACT_CAST_PASS");
	}

	private static void exerciseSleepSequence024(Managed caster, Player target) throws Exception
	{
		final var actor = caster.player;
		final var sleep = SkillData.getInstance().getSkill(1069, 130);
		final var strike = SkillData.getInstance().getSkill(3, 1);
		final var escape = SkillData.getInstance().getSkill(1050, 2);
		check(sleep != null && sleep.getActivateRate() == 100, "fixture needs the guaranteed stock Sleep rank");
		actor.addSkill(sleep, false);
		actor.addSkill(strike, false);
		actor.addSkill(escape, false);
		final var results = new ArrayBlockingQueue<PlayerNativeEvidence.SleepOutcome>(4);
		for (int sequence = 0; sequence < 2; sequence++)
		{
			actor.setTarget(target);
			target.setPvpFlag(1);
			target.setPvpFlagLasts(System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(45));
			actor.setChargedShot(ShotType.SPIRITSHOTS, true);
			actor.enableSkill(sleep);
			final var cast = new PlayerNativeEvidence.CastIdentity();
			check(PlayerNativeEvidence.observeSleepCastDispatch(caster.scope, target, sleep, cast, results::offer,
				() -> actor.useMagic(sleep, true, false)) && cast.bound(), "stock Sleep did not bind");
			final long until = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(actor.calculateSkillCastTime(sleep) + 4000);
			while ((PlayerNativeEvidence.sleepCoveringEscape(actor) == null || actor.isCastingNow()) && System.nanoTime() < until) { Thread.sleep(10); }
			check(!actor.isCastingNow() && target.isSleeping() && PlayerNativeEvidence.sleepCoveringEscape(actor) != null
				&& results.isEmpty(), "Sleep must land before a sequence is measured");
			check(PlayerNativeEvidence.observedOwnSleep(actor, target, sleep) && !PlayerNativeEvidence.observedOwnSleep(target, actor, sleep),
				"duplicate Sleep suppression used any active effect instead of the exact observed cast");
			if (sequence == 0)
			{
				actor.setChargedShot(ShotType.SOULSHOTS, true);
				check(actor.useMagic(strike, true, false), "stock Power Strike rejected");
				final var woke = results.poll(6, TimeUnit.SECONDS);
				check(woke != null && !woke.escaped() && woke.heldSeconds() > 0 && woke.heldSeconds() < 6,
					"stock damage did not witness a premature wake: " + woke);
				actor.getAI().setIntention(Intention.IDLE);
				actor.abortAttack();
				final long settle = System.nanoTime() + TimeUnit.SECONDS.toNanos(4);
				while ((actor.isCastingNow() || actor.isAttackingNow() || target.isSleeping()) && System.nanoTime() < settle) { Thread.sleep(10); }
				check(!target.isSleeping() && PlayerNativeEvidence.sleepCoveringEscape(actor) == null, "wake receipt remained eligible after removal");
			}
			else
			{
				final var attempt = PhantomLearnedEscape.startPvpReturn(actor, TimeUnit.SECONDS.toNanos(10), () -> true);
				check(attempt != null, "stock Return did not admit the sleep escape sequence");
				final var arrived = results.poll(10, TimeUnit.SECONDS);
				check(arrived != null && arrived.escaped() && arrived.heldSeconds() > 0
					&& arrived.escapeCastMillis() == attempt.receipt().nativeCastMillis()
					&& attempt.pvpReturnStatus() == PhantomLearnedEscape.Status.ARRIVED && target.isSleeping() && actor.isInsideZone(ZoneId.PEACE),
					"only a real Return arrival under the exact Sleep should settle the sequence: " + arrived);
				target.stopEffectsOnDamage(true, actor);
				check(results.isEmpty(), "Sleep expiry after accepted Return produced a duplicate outcome");
			}
		}
		check(!DatabaseFactory.isInitialized(), "native Sleep fixture initialized DB");
		System.out.println("TASK024_NATIVE_SLEEP_WAKE_AND_ESCAPE_PASS");
	}

	private static void partyDefensiveControl024(Path root) throws Exception
	{
		NpcConfig.load();
		ClassBalanceConfig.load();
		loadRecallDatapack(root.resolve("geo"));
		final var geo = GeoEngine.getInstance();
		final var skill = SkillData.getInstance().getSkill(1381, 5);
		try (var controller = new Managed(PlayerClass.ARCHMAGE); var partner = new Managed();
			var outbound = controller.player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512)))
		{
			final var caster = controller.player;
			final var ally = partner.player;
			final var access = Player.class.getDeclaredField("_accessLevel");
			access.setAccessible(true);
			for (var player : List.of(caster, ally))
			{
				access.set(player, org.l2jmobius.gameserver.data.xml.AdminData.getInstance().getAccessLevel(0));
				player.getStat().setLevel((byte) 80);
				player.setOnlineStatus(true, false);
			}
			final int x = 7050, y = 3711, ground = geo.getHeight(x, y, -2640);
			caster.spawnMe(x, y, ground);
			ally.spawnMe(x + 15, y, ground);
			caster.addSkill(skill, false);
			caster.setCurrentHp(caster.getMaxHp());
			caster.setCurrentMp(caster.getMaxMp());
			final var nativeParty = party(controller, partner);
			final var roster = nativeParty.getMembers().stream().map(Player::getObjectId).toList();
			final int reserved = IdManager.getInstance().getNextId();
			final var template = NpcData.getInstance().getTemplate(20001);
			final var first = new Monster(template);
			final var second = new Monster(template);
			final var outsider = new Monster(template);
			PhantomAreaControl131.Attempt attempt = null;
			try
			{
				final var monsters = List.of(first, second, outsider);
				for (int i = 0; i < monsters.size(); i++)
				{
					final var monster = monsters.get(i);
					monster.disableCoreAI(true);
					if (i < 2) { monster.spawnMe(x + 30 + 15 * i, y + 12, ground); }
					monster.setInvul(false);
					monster.setCurrentHp(monster.getMaxHp());
				}
				first.setTarget(caster);
				second.setTarget(ally);
				caster.getAttackByList().add(first);
				ally.getAttackByList().add(second);
				final var foes = List.of(
					new org.l2jmobius.gameserver.phantoms.combat.PhantomCombatActorLease.PartyControlEnemy(first.getObjectId(), first.getNativeEvidenceTarget().spawnGeneration(), caster.getObjectId()),
					new org.l2jmobius.gameserver.phantoms.combat.PhantomCombatActorLease.PartyControlEnemy(second.getObjectId(), second.getNativeEvidenceTarget().spawnGeneration(), ally.getObjectId()));
				final var control = L2jCombatBackend.previewPartyDefensiveControl(caster, roster, foes, deadline()).orElseThrow();
				check(control.skill().skillId() == skill.getId() && control.enemies().equals(foes), "stock control preview lost its exact threats");
				check(L2jCombatBackend.castPartyDefensiveControl(caster, control, control.settlementMillis(), () -> true) == null,
					"control was admitted without time to finish");
				second.setTarget(caster);
				check(L2jCombatBackend.castPartyDefensiveControl(caster, control, 9000, () -> true) == null, "stale threat victim retained authority");
				second.setTarget(ally);
				outsider.spawnMe(x + 60, y + 12, ground);
				check(L2jCombatBackend.castPartyDefensiveControl(caster, control, 9000, () -> true) == null && !caster.isCastingNow(),
					"native control admitted an unrelated area recipient");
				outsider.decayMe();
				attempt = L2jCombatBackend.castPartyDefensiveControl(caster, control, 9000, () -> true);
				check(attempt != null, "native defensive cast rejected the exact threat set");
				final var published = caster.observeNativeMagicUse(8).primary();
				check(published != null && published.skill() == skill && published.targets().size() == 2
					&& published.targets().containsAll(List.of(first, second)), "cast published a different native recipient set");
				final long expires = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
				while (caster.isCastingNow() && System.nanoTime() < expires) { Thread.sleep(25); }
				check(!caster.isCastingNow() && !outsider.isAfraid(), "native control did not settle within its deadline or hit a bystander");
				final long affected = List.of(first, second).stream().filter(Monster::isAfraid).count();
				System.out.println("TASK024_NATIVE_PARTY_DEFENSIVE_CONTROL_PASS targeted=2 affected=" + affected);
			}
			finally
			{
				if (attempt != null) { attempt.cancel(); }
				for (var monster : List.of(first, second, outsider)) { monster.stopAllEffects(); monster.deleteMe(); }
				IdManager.getInstance().releaseId(reserved);
				for (var player : List.of(caster, ally))
				{
					player.setParty(null);
					player.setOnlineStatus(false, false);
					player.decayMe();
				}
			}
		}
		check(!DatabaseFactory.isInitialized(), "native Party control fixture initialized DB");
	}

	private static void partyWalk024(Path root) throws Exception
	{
		NpcConfig.load();
		ClassBalanceConfig.load();
		loadRecallDatapack(root.resolve("geo"));
		final var geo = GeoEngine.getInstance();
		try (var walker = new Managed(); var peer = new Managed();
			var outbound = walker.player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512)))
		{
			final Player player = walker.player;
			final var access = Player.class.getDeclaredField("_accessLevel");
			access.setAccessible(true);
			access.set(player, org.l2jmobius.gameserver.data.xml.AdminData.getInstance().getAccessLevel(0));
			player.getStat().setLevel((byte) 80);
			player.setOnlineStatus(true, false);
			player.getAI();
			player.setRunning();
			// Dry ground at the stock Bloody Pixy spawn in tile 20_18.
			final int x = 7050;
			final int y = 3711;
			check(geo.hasGeo(x, y), "party WALK fixture needs native geodata");
			final int ground = geo.getHeight(x, y, -2640);
			player.spawnMe(x, y, ground);
			player.setCurrentHp(player.getMaxHp());
			final int reservedId = IdManager.getInstance().getNextId();
			final var pursuer = new Monster(NpcData.getInstance().getTemplate(20001));
			pursuer.disableCoreAI(true);
			try
			{
				pursuer.spawnMe(x + 30, y, ground);
				pursuer.setInvul(false);
				pursuer.setCurrentHp(pursuer.getMaxHp());
				pursuer.setTarget(player);
				player.getAttackByList().add(pursuer);
				check(L2jCombatBackend.previewPartyRetreatWalk(player, deadline()) == null, "party preview admitted a solo actor");
				party(walker, peer);
				check(player.isInParty() && !player.isAlikeDead() && player.getMoveSpeed() > 0, "fixture has no mobile Party member");
				check(!player.isInsideZone(ZoneId.WATER) && !player.isInsideZone(ZoneId.PEACE), "fixture start is inside a water or peace zone");
				check(pursuer.getTarget() == player && pursuer.isTargetable(), "fixture has no targetable native pursuer");
				check(L2jCombatBackend.previewPartyRetreatWalk(player, System.nanoTime() - 1) == null, "party preview ignored its time budget");
				final var walk = L2jCombatBackend.previewPartyRetreatWalk(player, deadline());
				check(walk != null && walk.retreat() && !walk.pvp() && walk.targetObjectId() == pursuer.getObjectId(), "stock pursuit had no verified party escape step");
				final var destination = walk.destination();
				check(walk.gapSeconds() >= 0.12 && geo.canMoveToTarget(x, y, ground, destination.x(), destination.y(), destination.z(), player.getInstanceId()),
					"stock geodata did not confirm the escape step");
				check(L2jCombatBackend.tacticalWalkAnchored(player, pursuer, walk), "verified party WALK lost its anchors before movement");
				pursuer.setXYZ(x + 46, y, ground);
				check(!L2jCombatBackend.tacticalWalkAnchored(player, pursuer, walk), "verified party WALK accepted a displaced pursuer");
				pursuer.setXYZ(x + 30, y, ground);
				check(!L2jCombatBackend.partyRetreatWalkSettled(player, walk, deadline()), "unstarted MOVE settled at its origin");
				final var nativePoint = new org.l2jmobius.gameserver.model.Location(destination.x(), destination.y(), destination.z());
				PlayerNativeWork.run(player, "TEST024_PARTY_WALK", () -> ((PlayerAI) player.getAI()).moveImmediately(nativePoint));
				check(player.isMoving(), "native MOVE did not start");
				check(!L2jCombatBackend.partyRetreatWalkSettled(player, walk, deadline()), "in-flight MOVE counted as arrived");
				final long expires = System.nanoTime() + TimeUnit.SECONDS.toNanos(6);
				while (player.isMoving() && System.nanoTime() < expires) { Thread.sleep(25); }
				check(!player.isMoving() && player.getX() == destination.x() && player.getY() == destination.y() && player.getZ() == destination.z(),
					"stock movement did not reach the exact retreat point");
				check(!L2jCombatBackend.partyRetreatWalkSettled(player, walk, deadline()), "arrival accepted despite an active pursuer");
				pursuer.setTarget(null);
				check(L2jCombatBackend.partyRetreatWalkSettled(player, walk, deadline()), "native arrival without pursuit did not settle");
			}
			finally
			{
				pursuer.deleteMe();
				IdManager.getInstance().releaseId(reservedId);
				peer.player.setParty(null);
				player.setParty(null);
				player.setOnlineStatus(false, false);
				player.decayMe();
			}
		}
		check(!DatabaseFactory.isInitialized(), "native Party WALK fixture initialized DB");
		System.out.println("TASK024_NATIVE_PARTY_WALK_EXACT_ARRIVAL_PASS");
	}

	private static void partyRecall024() throws Exception
	{
		loadRecallDatapack();
		final var skill = SkillData.getInstance().getSkill(1255, 2);
		try (var caster = new Managed(); var member = new Managed(); var edge = new Managed();
			var casterOutbound = caster.player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512));
			var memberOutbound = member.player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512));
			var edgeOutbound = edge.player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512)))
		{
			final var party = party(caster, member, edge);
			final var roster = List.of(caster.player, member.player, edge.player);
			final var access = Player.class.getDeclaredField("_accessLevel");
			access.setAccessible(true);
			PhantomLearnedEscape.Attempt attempted = null;
			try
			{
				final int[] positions = {100, 450, 1101};
				for (int i = 0; i < roster.size(); i++)
				{
					final Player player = roster.get(i);
					access.set(player, org.l2jmobius.gameserver.data.xml.AdminData.getInstance().getAccessLevel(0));
					player.getStat().setLevel((byte) 80);
					player.setOnlineStatus(true, false);
					player.spawnMe(positions[i], 100, -2000);
				}
				caster.player.addSkill(skill, false);
				caster.player.setCurrentHp(caster.player.getMaxHp());
				caster.player.setCurrentMp(caster.player.getMaxMp());
				check(PhantomLearnedEscape.knowsPartyRecall(caster.player), "fixture has no learned stock Party Recall");
				final int settlement = PhantomLearnedEscape.previewPartySettlementMillis(caster.player, roster).orElseThrow();
				final double mp = caster.player.getCurrentMp();
				check(settlement >= caster.player.calculateSkillCastTime(skill)
					&& PhantomLearnedEscape.startParty(caster.player, roster, settlement, () -> true) == null
					&& !caster.player.isCastingNow() && caster.player.getCurrentMp() == mp,
					"Mass Return submitted or paid for a cast that cannot settle within the survival window");
				check(PhantomLearnedEscape.previewPartySettlementMillis(caster.player, roster.subList(0, 2)).isEmpty(),
					"incomplete Party roster had a Mass Return forecast");
				check(PhantomLearnedEscape.startParty(caster.player, roster.subList(0, 2), () -> true) == null,
					"incomplete Party Recall roster was admitted");
				edge.player.setXYZ(1300, 100, -2000);
				check(PhantomLearnedEscape.previewPartySettlementMillis(caster.player, roster).isEmpty(),
					"out-of-range Party member had a Mass Return forecast");
				check(PhantomLearnedEscape.startParty(caster.player, roster, () -> true) == null,
					"Party Recall admitted a member outside stock range");
				edge.player.setXYZ(1101, 100, -2000);
				final Player ordinary = ordinaryPlayer();
				try
				{
					access.set(ordinary, org.l2jmobius.gameserver.data.xml.AdminData.getInstance().getAccessLevel(0));
					ordinary.setOnlineStatus(true, false);
					ordinary.spawnMe(600, 100, -2000);
					ordinary.setParty(party);
					party.getMembers().add(ordinary);
					check(PhantomLearnedEscape.previewPartySettlementMillis(caster.player, List.of(caster.player, member.player, edge.player, ordinary)).isEmpty(),
						"mixed Party produced a Mass Return forecast");
					check(PhantomLearnedEscape.startParty(caster.player, List.of(caster.player, member.player, edge.player, ordinary), () -> true) == null,
						"ownerless ordinary player became a Phantom Recall recipient");
					check(ordinary.getX() == 600 && !ordinary.isTeleporting(), "mixed Party Recall moved the ordinary player");
				}
				finally
				{
					party.getMembers().remove(ordinary);
					ordinary.setParty(null);
					ordinary.setOnlineStatus(false, false);
					if (ordinary.isSpawned()) { ordinary.decayMe(); }
					ordinary.stopAllTasks();
				}
				final var before = roster.stream().map(PhantomNativeTravelActions::point).toList();
				for (String outcome : List.of("revoked", "epoch_changed", "arrived"))
				{
					caster.player.enableSkill(skill);
					caster.player.removeTimeStamp(skill);
					caster.player.setCurrentMp(caster.player.getMaxMp());
					final var current = new java.util.concurrent.atomic.AtomicBoolean(true);
					final var attempt = PhantomLearnedEscape.startParty(caster.player, roster, settlement + 1000, current::get);
					attempted = attempt;
					check(attempt != null, "exact native Party Recall was not published");
					if ("revoked".equals(outcome)) { current.set(false); }
					final boolean cancelled = !"arrived".equals(outcome);
					if ("epoch_changed".equals(outcome))
					{
						final var replacement = new PhantomNativeWorkScope(new Object(), edge.player, edge.identity, edge.scope.epoch() + 1);
						edge.player.detachNativeWorkOwner(edge.scope);
						edge.player.attachNativeWorkOwner(replacement);
						try
						{
							check(attempt.status() == PhantomLearnedEscape.Status.INTERRUPTED,
								"published Party Recall retained its cast after a recipient epoch changed");
							replacement.drainAndSeal(deadline());
							replacement.detach();
						}
						finally
						{
							edge.player.detachNativeWorkOwner(replacement);
							edge.player.attachNativeWorkOwner(edge.scope);
						}
					}
					if (cancelled)
					{
						check(attempt.status() == PhantomLearnedEscape.Status.INTERRUPTED && !caster.player.isCastingNow(),
							"invalidated Party Recall retained its cast slot: " + outcome);
					}
					final long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(12);
					while (attempt.status() == PhantomLearnedEscape.Status.PENDING && System.nanoTime() < until) { Thread.sleep(10); }
					final var receipt = attempt.receipt();
					check(receipt != null && receipt.skillId() == 1255 && receipt.level() == 2, "Party Recall had no exact native receipt");
					if (cancelled)
					{
						check(receipt.status() == PhantomLearnedEscape.Status.INTERRUPTED && receipt.arrivals().isEmpty()
							&& receipt.hitMp() == null && before.equals(roster.stream().map(PhantomNativeTravelActions::point).toList()),
							"invalidated Party Recall moved a recipient or reached impact: " + outcome);
						continue;
					}
					check(receipt.status() == PhantomLearnedEscape.Status.ARRIVED && receipt.arrivals().size() == roster.size(),
						"Party Recall failed to move the full native roster: " + receipt);
					final var epochs = List.of(caster.scope.epoch(), member.scope.epoch(), edge.scope.epoch());
					for (int i = 0; i < roster.size(); i++)
					{
						final Player player = roster.get(i);
						final var arrival = receipt.arrivals().get(i);
						check(arrival.objectId() == player.getObjectId() && arrival.epoch() == epochs.get(i)
							&& arrival.before().equals(before.get(i)) && arrival.after().equals(PhantomNativeTravelActions.point(player))
							&& arrival.after().instanceId() == 0 && !arrival.after().equals(arrival.before())
							&& !player.isTeleporting() && player.isInsideZone(ZoneId.PEACE), "Party Recall receipt did not match safe native arrival " + arrival);
					}
					check(PhantomLearnedEscape.startParty(caster.player, roster, () -> true) == null, "Party Recall bypassed native reuse");
				}
			}
			finally
			{
				if (attempted != null) { attempted.cancel(); }
				for (Player player : roster)
				{
					player.setParty(null);
					player.setOnlineStatus(false, false);
					if (player.isSpawned()) { player.decayMe(); }
				}
			}
		}
		check(!DatabaseFactory.isInitialized(), "native Party Recall fixture initialized DB");
		System.out.println("TASK024_NATIVE_PARTY_RECALL_EXACT_ARRIVALS_PASS");
	}

	private static void npcDamage024(boolean directDamage) throws Exception
	{
		NpcConfig.load();
		ClassBalanceConfig.load();
		loadRecallDatapack();
		final var bleed = SkillData.getInstance().getSkill(96, 1);
		final var results = new ArrayBlockingQueue<Double>(4);
		try (var caster = new Managed(); var outbound = caster.player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512)))
		{
			final Player actor = caster.player;
			final var access = Player.class.getDeclaredField("_accessLevel");
			access.setAccessible(true);
			access.set(actor, org.l2jmobius.gameserver.data.xml.AdminData.getInstance().getAccessLevel(0));
			actor.getStat().setLevel((byte) 20);
			actor.setOnlineStatus(true, false);
			actor.spawnMe(100, 100, -2000);
			// In the DB-free ID allocator the first ID may be zero, which native reward evidence reserves.
			final int reservedId = IdManager.getInstance().getNextId();
			final var target = new Monster(NpcData.getInstance().getTemplate(18008));
			target.disableCoreAI(true);
			target.spawnMe(130, 100, -2000);
			target.setInvul(false);
			target.setCurrentHp(target.getMaxHp());
			try
			{
				check(target.getObjectId() > 0 && target.getNativeEvidenceTarget().spawnGeneration() > 0, "invalid NPC episode identity");
				actor.setCurrentHp(actor.getMaxHp());
				actor.setCurrentMp(actor.getMaxMp());
				actor.addSkill(bleed, false);
				final var dagger = actor.getInventory().addItem(ItemProcessType.REWARD, 10, 1, actor, null);
				check(dagger != null, "fixture stock dagger was unavailable");
				actor.getInventory().equipItem(dagger);
				check(actor.getActiveWeaponInstance() == dagger, "fixture could not equip the stock dagger");
				if (directDamage) { exerciseDirectDamage024(caster, target); }
				else { exercisePeriodicDamage024(caster, target, bleed, results); }
				check(caster.scope.firstNativeIncident() == null, "fixture recorded a native work incident");
			}
			finally
			{
				actor.abortCast();
				actor.abortAttack();
				target.stopAllEffects();
				target.deleteMe();
				IdManager.getInstance().releaseId(reservedId);
				actor.setOnlineStatus(false, false);
				if (actor.isSpawned()) { actor.decayMe(); }
			}
		}
		check(!DatabaseFactory.isInitialized(), "NPC damage fixture initialized DB");
		System.out.println(directDamage ? "TASK024_NATIVE_DIRECT_DAMAGE_EXACT_CAST_PASS" : "TASK024_NATIVE_PERIODIC_DAMAGE_EXACT_TICK_PASS");
	}

	private static void temporaryRaidChannel025() throws Exception
	{
		nextId = Integer.getInteger("phantom.raid025.seed", 25002901);
		final var gameTime = org.l2jmobius.gameserver.taskmanagers.GameTimeTaskManager.getInstance();
		for (int check = 0; check < 10 && gameTime.getGameTicks() == 0; check++) { Thread.sleep(50); }
		check(gameTime.getGameTicks() > 0, "native invitation clock did not start");
		final var service = CommandChannelInvitationService.getInstance();
		try (var a = new Managed(); var aPartner = new Managed(); var b = new Managed(); var bPartner = new Managed();
			var firstOutbound = aPartner.player.attachOutboundSession(new HeadlessPlayerOutboundSession(16, 256));
			var secondOutbound = bPartner.player.attachOutboundSession(new HeadlessPlayerOutboundSession(16, 256)))
		{
			useDefaultFixtureAccess(a.player);
			final var first = formRaidFixtureParty(a.player, aPartner.player);
			final var second = formRaidFixtureParty(b.player, bPartner.player);
			final var aRoster = List.of(a.player.getObjectId(), aPartner.player.getObjectId());
			final var bRoster = List.of(b.player.getObjectId(), bPartner.player.getObjectId());
			check(a.player.getInventory().addItem(ItemProcessType.REWARD, 8871, 1, a.player, null) != null,
				"native CC authority item is absent from the fixture datapack");
			final var rejected = service.invite(a.player, b.player);
			check(rejected.delivered() && !service.respondTemporary(b.player, rejected.identity(), bRoster, bRoster).accepted()
				&& first.getCommandChannel() == null && second.getCommandChannel() == null, "wrong roster acquired native CC authority");
			final var invited = service.invite(a.player, b.player);
			final var accepted = service.respondTemporary(b.player, invited.identity(), aRoster, bRoster);
			final var receipt = accepted.temporaryReceipt();
			check(invited.delivered() && accepted.accepted() && accepted.createdCommandChannel() && receipt != null
				&& receipt.invitationIdentity().equals(invited.identity()), "native consent did not own an exact temporary channel");
			final var channel = first.getCommandChannel();
			check(channel != null && channel == second.getCommandChannel() && channel.getParties().size() == 2, "native channel roster changed");
			check(service.releaseTemporary(receipt) == TemporaryReleaseOutcome.RELEASED && first.getCommandChannel() == null
				&& second.getCommandChannel() == null && a.player.getParty() == first && b.player.getParty() == second,
				"exact release failed to preserve both native Parties");
			final var regular = service.invite(a.player, b.player);
			check(regular.delivered() && service.respond(b.player, CommandChannelInvitationService.Response.ACCEPT, regular.identity()).accepted(), "ordinary native consent failed");
			try
			{
				final var replacement = first.getCommandChannel();
				check(replacement != null && replacement != channel && service.releaseTemporary(receipt) == TemporaryReleaseOutcome.ALREADY_RELEASED
					&& second.getCommandChannel() == replacement && first.getCommandChannel() == replacement, "stale receipt altered a replacement channel");
			}
			finally
			{
				if (first.getCommandChannel() != null) { first.getCommandChannel().disbandChannel(); }
				final var partyInvitations = PartyInvitationService.getInstance();
				partyInvitations.leave(aPartner.player);
				partyInvitations.leave(bPartner.player);
			}
			check(a.player.getParty() == null && b.player.getParty() == null && aPartner.player.getParty() == null
				&& bPartner.player.getParty() == null, "ordinary native leave retained a party");
		}
		check(!DatabaseFactory.isInitialized(), "temporary native channel fixture initialized JDBC");
		System.out.println("TASK025_NATIVE_TEMPORARY_CC_EXACT_CONSENT_RELEASE_PASS JDBC=false");
	}

	private static Party formRaidFixtureParty(Player leader, Player member)
	{
		final var service = PartyInvitationService.getInstance();
		final var invitation = service.invite(leader, member, PartyDistributionType.RANDOM.getId());
		check(invitation.delivered() && leader.getParty() == null && member.getParty() == null,
			"native Party invitation failed or assigned a Party before consent: " + invitation.outcome());
		final var accepted = service.respond(member, PartyInvitationService.Response.ACCEPT, invitation.identity());
		final var party = leader.getParty();
		check(accepted.accepted() && party != null && party == member.getParty() && party.getMemberCount() == 2,
			"native Party consent failed: " + accepted.outcome());
		return party;
	}

	private static void raidMemory025(Path root) throws Exception
	{
		nextId = Integer.getInteger("phantom.raid025.seed", 25002901);
		NpcConfig.load();
		ClassBalanceConfig.load();
		loadRecallDatapack(root.resolve("geo"));
		final var geo = GeoEngine.getInstance();
		final var wind = SkillData.getInstance().getSkill(1177, 1);
		final boolean magicFailure = PlayerConfig.ALT_GAME_MAGICFAILURES;
		PlayerConfig.ALT_GAME_MAGICFAILURES = false;
		try (var managed = new Managed(PlayerClass.MAGE); var outbound = managed.player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512)))
		{
			final var actor = managed.player;
			useDefaultFixtureAccess(actor);
			actor.getStat().setLevel((byte) 20);
			actor.setOnlineStatus(true, false);
			final int x = 7050, y = 3711, ground = geo.getHeight(x, y, -2640);
			actor.spawnMe(x, y, ground);
			actor.addSkill(wind, false);
			final var weapon = actor.getInventory().addItem(ItemProcessType.REWARD, 10, 1, actor, null);
			check(weapon != null, "fixture stock weapon was unavailable");
			actor.getInventory().equipItem(weapon);
			check(actor.getActiveWeaponInstance() == weapon, "fixture did not equip the stock weapon");
			final int reserved = IdManager.getInstance().getNextId();
			final var boss = new RaidBoss(NpcData.getInstance().getTemplate(25372));
			boss.disableCoreAI(true);
			boss.spawnMe(x + 50, y, ground);
			boss.setInvul(false);
			try
			{
				check(boss.getObjectId() > 0 && boss.getLevel() == 20 && boss.isRaid() && geo.canSeeTarget(actor, boss),
					"fixture requires the visible stock early raid boss");
				PhantomCombatExperience024Checks.checkNativeRaidMemory(actor, boss, wind, root.resolve("memory"));
				check(!boss.isDead() && !DatabaseFactory.isInitialized(), "fixture killed the boss or initialized DB");
			}
			finally
			{
				actor.abortCast();
				actor.abortAttack();
				boss.stopAllEffects();
				boss.deleteMe();
				IdManager.getInstance().releaseId(reserved);
				actor.setOnlineStatus(false, false);
				if (actor.isSpawned()) { actor.decayMe(); }
			}
		}
		finally { PlayerConfig.ALT_GAME_MAGICFAILURES = magicFailure; }
		System.out.println("TASK025_NATIVE_RAID_CAST_V1_LAST_GOOD_PASS SQL=0 boss=25372");
	}

	private static void campaign038(Path directory, String[] args) throws Exception
	{
		nextId = 38038000;
		NpcConfig.load();
		ClassBalanceConfig.load();
		loadRecallDatapack();
		final var datapack = Path.of(".").toRealPath();
		final var generator = new PhantomCombatScenarioGenerator(PhantomCombatContextCatalog.load(datapack));
		final var fixtures = new ArrayList<PhantomCombatScalarTraining.Fixture>();
		for (var profession : List.of(PlayerClass.FIGHTER, PlayerClass.MAGE))
		{
			for (int npcId : List.of(20003, 20004))
			{
				final var npc = new Monster(NpcData.getInstance().getTemplate(npcId));
				try (var actor = new Managed(profession); var outbound = actor.player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512)))
				{
					final int level = profession == PlayerClass.MAGE ? 14 : 10;
					setup038(actor.player, level);
					final var proposal = generator.actor(profession.getId(), level, 1);
					for (var candidate : proposal.candidates())
					{
						final var rank = candidate.rank();
						final var skill = SkillData.getInstance().getSkill(rank.skillId(), rank.skillLevel());
						if (PhantomNativeCombatCapability.mechanics(skill) != null || rank.skillId() == 1040)
						{ actor.player.addSkill(skill, false); }
					}
					final var plain = PhantomCombatScalarTraining.capture(generator, actor.player, npc, null);
					fixtures.add(plain);
					final var shield = actor.player.getKnownSkill(1040);
					if (shield != null)
					{
						actor.player.setTarget(actor.player);
						check(shield.checkCondition(actor.player, actor.player, false)
							&& shield.checkCondition(actor.player, actor.player, true), "self Shield failed stock conditions");
						PlayerNativeWork.run(actor.player, "TEST038_EFFECT_CAPTURE", () -> shield.applyEffects(actor.player, actor.player));
						final var rank = new SkillRef(shield.getId(), shield.getLevel());
						final var buffed = PhantomCombatScalarTraining.capture(generator, actor.player, npc, rank);
						check(!plain.fingerprint().equals(buffed.fingerprint()), "applied stock effect had no scalar witness");
						fixtures.add(buffed);
					}
				}
				finally { npc.deleteMe(); }
			}
		}
		fixtures.forEach(fixture -> System.out.printf("TRAINING038_CELL class=%d level=%d weapon=%d npc=%d buff=%s exact=%s refused=%d%n",
			fixture.actor().classId(), fixture.actor().level(), fixture.actor().weapon(), fixture.npc(), fixture.buff(), fixture.skills(), fixture.refusals().size()));
		if (args[0].equals("campaign038")) { PhantomCombatTraining038Checks.campaign(generator, fixtures, directory, datapack); }
		else if (args[0].equals("campaign039")) { PhantomCombatTraining038Checks.campaign039(generator, fixtures, directory, datapack); }
		else if (args[0].equals("campaign040"))
		{
			PhantomCombatSharedTraining040Checks.run(generator, fixtures, directory, datapack);
		}
		else if (args[0].equals("campaign040-resume"))
		{
			PhantomCombatSharedTraining040Checks.processReentry(generator, fixtures, directory, datapack);
		}
		else
		{
			final var campaign = new PhantomCombatTrainingCampaign(generator, fixtures, Long.parseLong(args[3]), Long.parseLong(args[4]));
			System.out.println("TRAINING038_CHECKPOINT " + campaign.run(directory, datapack, Integer.parseInt(args[2])));
		}
		check(!DatabaseFactory.isInitialized(), "scalar checks initialized SQL");
	}

	private static void native038(Path root) throws Exception
	{
		check(root.isAbsolute() && root.equals(root.toRealPath()) && Path.of(".").toRealPath().startsWith(root)
			&& Files.isRegularFile(root.resolve(".codex-owned.json")), "native lane needs a marked isolated shadow");
		final long started = System.nanoTime();
		nextId = 38038900;
		NpcConfig.load();
		ClassBalanceConfig.load();
		loadRecallDatapack(root.resolve("geo"));
		final var datapack = Path.of(".").toRealPath();
		final var shadow = root.resolve("native-v2");
		check(Boolean.getBoolean("phantom.combat.knowledgeV2.shadow")
			&& Path.of(System.getProperty("phantom.combat.knowledgeV2.directory")).equals(shadow)
			&& !Files.exists(shadow) && !Files.exists(datapack.resolve("data/phantoms/combat/learned/experience-v1.bin")),
			"native lane needs fresh separate V1/V2 scratch");
		final var catalog = PhantomCombatContextCatalog.load(datapack);
		final var generator = new PhantomCombatScenarioGenerator(catalog);
		final var mage = generator.actor(PlayerClass.MAGE.getId(), 20, 1);
		final var rank = mage.candidates().stream().map(PhantomCombatScenarioGenerator.Candidate::rank)
			.filter(skill -> skill.skillId() == 1177).findFirst().orElseThrow();
		final var wind = SkillData.getInstance().getSkill(rank.skillId(), rank.skillLevel());
		final var geo = GeoEngine.getInstance();
		final int x = 7050, y = 3711, ground = geo.getHeight(x, y, -2640);
		check(geo.hasGeo(x, y), "stock fixture geodata missing");
		final var witnesses = new ArrayList<PhantomCombatTraining038Checks.Witness>();
		PhantomCombatExperience.start(datapack);
		try
		{
			for (int index = 0; index < 2; index++)
			{
				try (var managed = new Managed(PlayerClass.MAGE); var outbound = managed.player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512)))
				{
					final var actor = managed.player;
					setup038(actor, 20);
					actor.addSkill(wind, false);
					actor.setOnlineStatus(true, false);
					actor.spawnMe(x, y, ground);
					final int reserved = IdManager.getInstance().getNextId();
					final var boss = new RaidBoss(NpcData.getInstance().getTemplate(25372));
					// Match Spawn.initializeNpc for a fresh fixture before publishing it to the world.
					boss.setCurrentHpMp(boss.getMaxHp(), boss.getMaxMp());
					boss.spawnMe(x + 50, y, ground);
					try
					{
						check(boss.getObjectId() > 0 && boss.getCurrentHp() > 0 && boss.getLevel() == 20 && boss.isRaid()
							&& geo.canSeeTarget(actor, boss),
							"native stock geography or target unavailable");
						witnesses.add(PhantomCombatTraining038Checks.nativeCast(actor, boss, wind));
						check(!boss.isDead() && !actor.isDead() && managed.scope.firstNativeIncident() == null,
							"native stock fixture ended in an invalid state");
					}
					finally
					{
						actor.abortCast();
						actor.abortAttack();
						boss.stopAllEffects();
						boss.deleteMe();
						IdManager.getInstance().releaseId(reserved);
						actor.setOnlineStatus(false, false);
						if (actor.isSpawned()) { actor.decayMe(); }
					}
				}
			}
		}
		finally { PhantomCombatExperience.stop(); }
		PhantomCombatTraining038Checks.nativeReadback(catalog, datapack, shadow, witnesses);
		check(!DatabaseFactory.isInitialized(), "native V2 fixture initialized SQL");
		System.out.printf(java.util.Locale.ROOT, "TRAINING038_NATIVE_LIFETIME seconds=%.3f SQL=0 sockets=0%n", (System.nanoTime() - started) / 1e9);
	}

	private static void native047(Path root, boolean controlled) throws Exception
	{
		final var datapack = Path.of(".").toRealPath();
		final var nativeStore = root.resolve(controlled ? "controlled-v2" : "native-v2");
		check(root.isAbsolute() && root.equals(root.toRealPath()) && datapack.startsWith(root)
			&& Files.isRegularFile(root.resolve(".codex-owned.json")) && !Files.exists(nativeStore)
			&& (controlled || !Files.exists(datapack.resolve("data/phantoms/combat/learned/experience-v1.bin")))
			&& Boolean.getBoolean("phantom.combat.knowledgeV2.shadow")
			&& "NATIVE".equals(System.getProperty("phantom.combat.knowledgeV2.decisionMode"))
			&& nativeStore.equals(Path.of(System.getProperty("phantom.combat.knowledgeV2.directory"))),
			"047 requires a fresh marked DB-free lane");
		nextId = 47047900;
		NpcConfig.load();
		ClassBalanceConfig.load();
		loadRecallDatapack(root.resolve("geo"));
		final var catalog = PhantomCombatContextCatalog.load(datapack);
		final var playerClass = controlled ? PlayerClass.WIZARD : PlayerClass.MAGE;
		final int skillId = controlled ? 1172 : 1177;
		final var mage = new PhantomCombatScenarioGenerator(catalog).actor(playerClass.getId(), 20, 1);
		final var rank = mage.candidates().stream().map(PhantomCombatScenarioGenerator.Candidate::rank)
			.filter(skill -> skill.skillId() == skillId).findFirst().orElseThrow();
		final Skill wind = SkillData.getInstance().getSkill(rank.skillId(), rank.skillLevel());
		final var geo = GeoEngine.getInstance();
		final int x = 7050, y = 3711, z = geo.getHeight(x, y, -2640);
		check(geo.hasGeo(x, y), "047 stock geodata absent");
		final var witnesses = new ArrayList<PlayerNativeEvidence.DamageReceipt>();
		final boolean magicFailure = PlayerConfig.ALT_GAME_MAGICFAILURES;
		if (!controlled)
		{
			PlayerConfig.ALT_GAME_MAGICFAILURES = false;
			PhantomCombatExperience.start(datapack);
		}
		try (var managed = new Managed(playerClass, 47); var outbound = managed.player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512)))
		{
			final Player actor = managed.player;
			setup038(actor, 20);
			actor.addSkill(wind, false);
			actor.setOnlineStatus(true, false);
			actor.spawnMe(x, y, z);
			try
			{
				if (controlled)
				{
					controlled047(catalog, datapack, nativeStore, actor, wind, x, y, z);
					return;
				}
				boolean applied = false;
				for (int episode = 0; episode < 20 && !applied; episode++)
				{
					final int reserved = IdManager.getInstance().getNextId();
					final var target = new Monster(NpcData.getInstance().getTemplate(20016));
					target.disableCoreAI(true);
					target.setCurrentHpMp(target.getMaxHp(), target.getMaxMp());
					target.spawnMe(x + 55, y, z);
					try
					{
						actor.setCurrentHpMp(actor.getMaxHp(), actor.getMaxMp());
						actor.enableSkill(wind);
						actor.setTarget(target);
						actor.setChargedShot(ShotType.SPIRITSHOTS, true);
						final var choice = choose047(actor, target, wind, false);
						check(choice != null && choice.skill() == wind && choice.current(actor, target), "047 missed its legal stock cast");
						final double hp = target.getCurrentHp();
						final var prior = managed.scope.evidence().lastDamage();
						check(PhantomTacticalDecision.observeCast(actor, target, choice, () -> actor.useMagic(wind, false, true)),
							"047 stock spell was refused");
						final long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(6);
						var receipt = managed.scope.evidence().lastDamage();
						while ((receipt == null || receipt == prior) && System.nanoTime() < until)
						{
							Thread.sleep(5);
							receipt = managed.scope.evidence().lastDamage();
						}
						check(receipt != null && receipt != prior && receipt.target().equals(target.getNativeEvidenceTarget())
							&& receipt.skill() != null && receipt.skill().skillId() == wind.getId() && receipt.skill().skillLevel() == wind.getLevel()
							&& receipt.hp() > 0 && receipt.hp() < hp && !target.isDead() && !actor.isDead(),
							"047 did not witness exact nonlethal stock HP loss");
						PhantomNativeCombatAdvisor047Checks.observe(receipt);
						witnesses.add(receipt);
						if (episode >= 12 && choice.nativeAdvised())
						{
							applied = true;
							System.out.printf("047 actual native selection skill=%d:%d forecast=%.3f observed=%.3f%n",
								wind.getId(), wind.getLevel(), choice.decision().first().effects().getFirst().amount(), receipt.hp());
						}
					}
					finally
					{
						actor.abortCast();
						actor.abortAttack();
						actor.getAI().setIntention(Intention.IDLE);
						target.deleteMe();
						IdManager.getInstance().releaseId(reserved);
					}
				}
				check(applied, "actual tactical caller did not consume qualified native evidence, witnessed HP="
					+ witnesses.stream().map(PlayerNativeEvidence.DamageReceipt::hp).toList());
				check(managed.scope.firstNativeIncident() == null && !DatabaseFactory.isInitialized(), "047 fixture escaped its DB-free owner");
			}
			finally
			{
				actor.setOnlineStatus(false, false);
				if (actor.isSpawned()) { actor.decayMe(); }
			}
		}
		finally
		{
			PhantomCombatExperience.stop();
			PlayerConfig.ALT_GAME_MAGICFAILURES = magicFailure;
		}
		PhantomNativeCombatAdvisor047Checks.verifyNative(catalog, datapack, nativeStore, witnesses);
	}

	private static void controlled047(PhantomCombatContextCatalog catalog, Path datapack, Path directory,
		Player actor, Skill wind, int x, int y, int z) throws Exception
	{
		actor.addSkill(SkillData.getInstance().getSkill(239, 1), false); // Stock auto-get Expertise D at level 20.
		final int reserved = IdManager.getInstance().getNextId();
		final var target = new Monster(NpcData.getInstance().getTemplate(20016));
		target.disableCoreAI(true);
		target.setCurrentHpMp(target.getMaxHp(), target.getMaxMp());
		target.spawnMe(x + 25, y, z);
		actor.setTarget(target);
		try
		{
			final var weapon = new Item(129) // Stock Sword of Revolution.
			{
				@Override public void updateDatabase(boolean force) { }
			};
			check(actor.getInventory().addItem(ItemProcessType.REWARD, weapon, actor, null) == weapon, "fixture weapon missing");
			check(weapon.getTemplate().checkCondition(actor, actor, false), "native equip condition refused the fixture item");
			actor.getInventory().equipItem(weapon);
			actor.refreshExpertisePenalty();
			check(actor.getActiveWeaponInstance() == weapon && actor.getExpertiseLevel() >= weapon.getTemplate().getCrystalType().getLevel(),
				"controlled stock loadout fell outside the character's expertise");
			final double mana = actor.getStat().getMpInitialConsume(wind) + actor.getStat().getMpConsume(wind);
			actor.setCurrentMp(mana);
			actor.getStatus().stopHpMpRegeneration();
			target.setCurrentHp(218);
			target.getStatus().stopHpMpRegeneration();
			PhantomNativeCombatAdvisor047Checks.controlledRows(catalog, datapack, directory, actor, target, wind);
			for (String mode : List.of("OFF", "SHADOW", "NATIVE"))
			{
				System.setProperty("phantom.combat.knowledgeV2.decisionMode", mode);
				PhantomCombatExperience.start(datapack);
				try
				{
					check(choose047(actor, target, wind, false) != null, "controlled context could not be requested");
					PhantomNativeCombatAdvisor047Checks.refresh();
					final var choice = choose047(actor, target, wind, true);
					final boolean active = mode.equals("NATIVE");
					check(choice != null && choice.current(actor, target) && !choice.experimental()
						&& choice.nativeAdvised() == active && choice.decision().first().id() == (active ? wind.getId() : 0),
						"controlled first stock action differed from the matched A/B case in " + mode
							+ ": " + (choice == null ? "none" : choice.decision().first().id()));
					System.out.printf("047 CONTROLLED mode=%s weapon=%d hp=%.3f mp=%.3f action=%d%n",
						mode, weapon.getId(), target.getCurrentHp(), actor.getCurrentMp(), choice.decision().first().id());
				}
				finally { PhantomCombatExperience.stop(); }
			}
		}
		finally
		{
			target.deleteMe();
			IdManager.getInstance().releaseId(reserved);
		}
	}

	private static PhantomTacticalDecision.Choice choose047(Player actor, Monster target, Skill skill, boolean basic)
	{
		for (int attempt = 0; attempt < 64; attempt++)
		{
			final var choice = PhantomTacticalDecision.choose(actor, target, false, basic, known -> known == skill,
				_ -> null, false, false, 47, true);
			if (choice != null && !choice.decision().budgetLimited()) { return choice; }
		}
		return null;
	}

	static void setup038(Player actor, int level) throws Exception
	{
		setupStockActor(actor, level);
		final var weapon = new Item(1)
		{
			@Override public void updateDatabase(boolean force) { }
		};
		check(actor.getInventory().addItem(ItemProcessType.REWARD, weapon, actor, null) == weapon, "fixture sword missing");
		actor.getInventory().equipItem(weapon);
		check(actor.getActiveWeaponInstance() == weapon && actor.getExpertiseLevel() >= weapon.getTemplate().getCrystalType().getLevel(),
			"fixture failed to equip stock sword");
		actor.setCurrentHp(actor.getMaxHp());
		actor.setCurrentMp(actor.getMaxMp());
	}

	static void setupStockActor(Player actor, int level) throws Exception
	{
		StockCombatTrainingCapture.setupStockActor(actor, level);
	}

	static void useDefaultFixtureAccess(Player actor) throws ReflectiveOperationException
	{
		StockCombatTrainingCapture.setAccess(actor);
	}

	private static void exerciseDirectDamage024(Managed caster, Monster target) throws InterruptedException
	{
		final Player actor = caster.player;
		final var wind = SkillData.getInstance().getSkill(1177, 1);
		actor.addSkill(wind, false);
		actor.setTarget(target);
		actor.setChargedShot(ShotType.SPIRITSHOTS, true);
		final var cancelled = new PlayerNativeEvidence.CastIdentity();
		check(PlayerNativeEvidence.observeCastDispatch(caster.scope, target, wind, cancelled,
			() -> actor.useMagic(wind, false, true)) && cancelled.bound(), "cancellable stock Wind Strike did not bind");
		actor.abortCast();
		actor.enableSkill(wind);
		final double hp = target.getCurrentHp();
		final var exact = new PlayerNativeEvidence.CastIdentity();
		actor.setChargedShot(ShotType.SPIRITSHOTS, true);
		check(PlayerNativeEvidence.observeCastDispatch(caster.scope, target, wind, exact,
			() -> actor.useMagic(wind, false, true)) && exact.bound(), "stock Wind Strike did not bind to the current NPC cast");
		final long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(6);
		var receipt = caster.scope.evidence().lastDamage();
		while ((receipt == null || receipt.skill() == null || receipt.skill().cast() != exact) && System.nanoTime() < until)
		{
			Thread.sleep(10);
			receipt = caster.scope.evidence().lastDamage();
		}
		check(receipt != null && receipt.skill() != null && receipt.skill().cast() == exact
			&& receipt.skill().skillId() == wind.getId() && receipt.skill().skillLevel() == wind.getLevel()
			&& receipt.target().equals(target.getNativeEvidenceTarget()) && receipt.hp() > 0 && target.getCurrentHp() < hp,
			"stock NPC HP loss did not carry the exact submitted Wind Strike cast");
	}

	private static void exercisePeriodicDamage024(Managed caster, Monster target, Skill bleed, ArrayBlockingQueue<Double> results) throws InterruptedException
	{
		final Player actor = caster.player;
		activateObservedBleed024(caster, target, bleed, results);
		check(results.isEmpty(), "cast admission counted as periodic damage");
		final var first = results.poll(6, TimeUnit.SECONDS);
		final double expected = 25 * ((5 * PlayerConfig.EFFECT_TICK_RATIO) / 1000f);
		check(first != null && Math.abs(first - expected) < 0.00001,
			"exact first stock Bleed tick was not observed: " + first + " targetHp=" + target.getCurrentHp()
				+ " spawn=" + target.getNativeEvidenceTarget() + " incident=" + caster.scope.firstNativeIncident());
		final double afterFirst = target.getCurrentHp();
		waitForNpcDamage024(target, afterFirst, expected * 0.75);
		check(results.poll(100, TimeUnit.MILLISECONDS) == null, "the same applied Bleed gave another sample");
		target.getEffectList().stopSkillEffects(SkillFinishType.REMOVED, bleed);
		target.setCurrentHp(target.getMaxHp());
		activateObservedBleed024(caster, target, bleed, results);
		actor.getInventory().unEquipItemInSlot(Inventory.PAPERDOLL_RHAND);
		check(actor.getActiveWeaponInstance() == null, "the fixture did not invalidate its weapon witness");
		waitForNpcDamage024(target, target.getCurrentHp(), expected * 0.75);
		check(results.poll(100, TimeUnit.MILLISECONDS) == null, "a tick inherited the old equipment context after the weapon changed");
	}

	private static void activateObservedBleed024(Managed caster, Monster target, Skill bleed, ArrayBlockingQueue<Double> results) throws InterruptedException
	{
		final Player actor = caster.player;
		actor.setTarget(target);
		final var cast = new PlayerNativeEvidence.CastIdentity();
		check(PlayerNativeEvidence.observePeriodicCastDispatch(caster.scope, target, bleed, cast, results::offer,
			() -> actor.useMagic(bleed, false, false)) && cast.bound(), "stock Bleed did not publish its owned native cast");
		final long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(4);
		while ((!target.isAffectedBySkill(bleed.getId()) || actor.isCastingNow()) && System.nanoTime() < until) { Thread.sleep(10); }
		check(target.isAffectedBySkill(bleed.getId()) && !actor.isCastingNow(), "stock Bleed did not land");
		actor.getAI().setIntention(Intention.IDLE);
		actor.abortAttack();
	}

	private static void waitForNpcDamage024(Monster target, double before, double minimumDamage) throws InterruptedException
	{
		final long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(6);
		while (before - target.getCurrentHp() < minimumDamage && System.nanoTime() < until) { Thread.sleep(10); }
		check(before - target.getCurrentHp() >= minimumDamage, "fixture saw no HP write of periodic magnitude");
	}

	private static void partyHeal024(boolean learn) throws Exception
	{
		final Path datapack = Path.of(".").toRealPath();
		ServerConfig.DATAPACK_ROOT = datapack.toFile();
		ServerConfig.SCRIPT_ROOT = datapack.resolve("data/scripts").toFile();
		GeoEngineConfig.GEODATA_PATH = datapack.resolve("nonexistent-test-geodata");
		if (learn) { ClassBalanceConfig.load(); }
		ScriptEngine.getInstance().executeScript(ScriptEngine.EFFECT_MASTER_HANDLER_FILE);
		ScriptEngine.getInstance().executeScript(ScriptEngine.MASTER_HANDLER_FILE);
		final var heal = SkillData.getInstance().getSkill(1335, 1);
		final var groupHeal = SkillData.getInstance().getSkill(1027, 15);
		final var singleHeal = SkillData.getInstance().getSkill(1015, 15);
		check(heal != null, "stock Balance Life was not loaded");
		check(groupHeal != null && singleHeal != null, "stock heal estimates have no exact skill ranks");
		try (var caster = new Managed(); var primary = learn ? new Managed() : null; var secondary = new Managed();
			var outbound = caster.player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512)))
		{
			final Player patient = learn ? primary.player : ordinaryPlayer();
			patient.stopAllTasks();
			check(learn || !patient.isNativeWorkManaged() && patient.getNativeWorkOwner() == null,
				"the mixed Party recipient must be a stock Player with no phantom lifetime");
			final var players = List.of(caster.player, patient, secondary.player);
			final Party party = new Party(caster.player, PartyDistributionType.RANDOM);
			party.getMembers().addAll(players.subList(1, players.size()));
			final var access = Player.class.getDeclaredField("_accessLevel");
			access.setAccessible(true);
			try
			{
				for (int i = 0; i < players.size(); i++)
				{
					final Player player = players.get(i);
					player.setParty(party);
					access.set(player, org.l2jmobius.gameserver.data.xml.AdminData.getInstance().getAccessLevel(0));
					player.getStat().setLevel((byte) 80);
					player.setOnlineStatus(true, false);
					player.spawnMe(100 + 350 * i, 100, -2000);
				}
				check(PhantomSupportEffectAuthority.partyHealInReach(caster.player, patient, heal),
					"stock Balance Life must reach a Party member beyond the single-target approach bound");
				check(PhantomSupportEffectAuthority.partyHealInReach(caster.player, secondary.player, heal),
					"stock Balance Life must reach the second Party member within its affect radius");
				secondary.player.setXYZ(1300, 100, -2000);
				check(!PhantomSupportEffectAuthority.partyHealInReach(caster.player, secondary.player, heal),
					"stock Balance Life must reject a Party member beyond its affect radius");
				secondary.player.setXYZ(800, 100, -2000);
				final var selected = learn ? groupHeal : heal;
				caster.player.addSkill(selected, false);
				for (boolean revokeRoster : new boolean[] {false, true})
				{
					caster.player.enableSkill(selected);
					caster.player.removeTimeStamp(selected);
					caster.player.setCurrentMp(caster.player.getMaxMp());
					caster.player.setCurrentHp(caster.player.getMaxHp());
					patient.setCurrentHp(patient.getMaxHp() / 2);
					secondary.player.setCurrentHp(secondary.player.getMaxHp() / 2);
					if (!revokeRoster)
					{
						final var endangered = List.of(patient, secondary.player);
						check(PhantomSupportEffectAuthority.groupHealCovers(caster.player, groupHeal, endangered)
							&& !PhantomSupportEffectAuthority.groupHealCovers(caster.player, singleHeal, endangered)
							&& !PhantomSupportEffectAuthority.groupHealCovers(caster.player, heal, endangered),
							"only the stock instant group heal should cover both threatened recipients");
						secondary.player.setXYZ(1300, 100, -2000);
						check(!PhantomSupportEffectAuthority.groupHealCovers(caster.player, groupHeal, endangered),
							"a heal out of range should not postpone group withdrawal");
						secondary.player.setXYZ(800, 100, -2000);
						final int groupValue = PhantomSupportEffectAuthority.partyHealUtility(caster.player, patient, groupHeal).orElseThrow();
						final int singleValue = PhantomSupportEffectAuthority.partyHealUtility(caster.player, patient, singleHeal).orElseThrow();
						secondary.player.setCurrentHp(secondary.player.getMaxHp());
						check(groupValue > PhantomSupportEffectAuthority.partyHealUtility(caster.player, patient, groupHeal).orElseThrow(),
							"a healthy secondary recipient must decrease group Heal usefulness and increase overheal");
						check(singleValue == PhantomSupportEffectAuthority.partyHealUtility(caster.player, patient, singleHeal).orElseThrow(),
							"a secondary recipient must not change single-target Heal usefulness");
						check(PhantomSupportEffectAuthority.partyHealUtility(caster.player, patient, heal).isEmpty(),
							"Balance Life must not be scored as an ordinary instant heal");
						secondary.player.setCurrentHp(secondary.player.getMaxHp() / 2);
					}
					players.forEach(player -> player.getStatus().stopHpMpRegeneration());
					final double before = patient.getCurrentHp();
					final double secondaryBefore = secondary.player.getCurrentHp();
					caster.player.setTarget(patient);
					check(caster.player.checkDoCastConditions(selected), "stock Party heal fixture cannot pay the native cast costs");
					PlayerNativeWork.run(caster.player, "TEST024_PARTY_HEAL", () ->
						check(PhantomAreaControl131.castPartyHeal(caster.player, selected, patient, true, () -> true, 7), "stock Party heal request was refused"));
					final long publishBy = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
					while (caster.player.observeNativeMagicUse(18).primary() == null && System.nanoTime() < publishBy) { Thread.sleep(10); }
					check(caster.player.observeNativeMagicUse(18).primary() != null, "stock Party heal never published its native task"
						+ " casting=" + caster.player.isCastingNow() + " intention=" + caster.player.getAI().getIntention()
						+ " holder=" + caster.player.getCurrentSkill() + " origin=" + caster.player.getAI().getCastTarget()
						+ " incident=" + caster.scope.firstNativeIncident());
					final var pending = caster.player.getCurrentSkill().partyHeal();
					check(pending.pendingPartyHealCovers(caster.player, secondary.player.getObjectId()), "published group heal lost secondary recipient coverage");
					if (revokeRoster)
					{
						party.getMembers().remove(secondary.player);
						secondary.player.setParty(null);
						check(!pending.pendingPartyHealCovers(caster.player, patient.getObjectId()), "changed roster retained stale heal coverage");
					}
					final long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(12);
					while (caster.player.isCastingNow() && System.nanoTime() < until) { Thread.sleep(10); }
					check(!caster.player.isCastingNow(), "native Party heal did not settle within the fixture bound");
					check(!pending.pendingPartyHealCovers(caster.player, patient.getObjectId()), "settled native heal retained pending coverage");
					check(revokeRoster ? patient.getCurrentHp() == before && secondary.player.getCurrentHp() == secondaryBefore
						: patient.getCurrentHp() > before && secondary.player.getCurrentHp() > secondaryBefore,
						"native Party heal outcome did not match the Party roster authority");
				}
			}
			finally
			{
				for (Player player : players)
				{
					player.stopAllTasks();
					player.setParty(null);
					player.setOnlineStatus(false, false);
					if (player.isSpawned()) { player.decayMe(); }
				}
			}
		}
		check(!DatabaseFactory.isInitialized(), "native Party heal fixture initialized DB");
		System.out.println("TASK024_PARTY_HEAL_NATIVE_IMPACT_AND_STALE_ROSTER_PASS ordinaryReceiver=" + !learn);
	}

	private static void cancelReentry() throws Exception
	{
		try (var one = new Managed(); var two = new Managed(); var three = new Managed(); var trace = new PhantomEarnedRecipient109Trace())
		{
			party(one, two, three);
			final var ai = new PickupAI(one.player); one.player.setAI(ai); ai.arm(two.player);
			final var result = PlayerNativeWork.runAtNativeWriteBoundary(one.player, List.of(), "test-hit-native-write", () ->
			{
				check(PlayerNativeWork.current(one.scope).semantics() == Semantics.EARNED && PlayerNativeWork.current(two.scope) == null && two.scope.isCurrent(), "fresh Party recipient precondition");
				// Same synchronous CANCEL -> stock thinkPickUp -> actual Player.doPickupItem as TEST109i.
				// Non-item target deliberately prevents all inventory/ground/SQL writes.
				ai.cancelCallback();
			});
			check(result == NativeBoundaryOutcome.EXECUTED && ai.getIntention() == Intention.IDLE, "stock cancel reentry did not finish");
			for (Managed member : List.of(one, two, three)) { check(member.scope.open() && member.scope.outstanding() == 0 && member.scope.firstNativeIncident() == null, "legal fresh pickup poisoned an owner"); }
			final String facts = trace.snapshot();
			check(facts.contains("stage=DISCOVER kind=party-pickup actor=" + one.player.getObjectId()) && facts.contains("stage=WRITE") && facts.contains("recipient=" + two.player.getObjectId())
				&& facts.contains(":contextTicket@0") && facts.contains(":semantics=EARNED:running=true:id=") && facts.contains(":parentId=") && !facts.contains("=UNKNOWN"), "actual owner/ticket diagnostics missing");
			System.out.println("PASS stock-cancel-reentry realManagedPlayers=3 freshRecipient=true");
			System.out.print(facts);
		}
	}

	private static void strictDelayed() throws Exception
	{
		try (var one = new Managed(); var two = new Managed(); var trace = new PhantomEarnedRecipient109Trace())
		{
			final var writes = new AtomicInteger();
			try
			{
				PlayerNativeWork.runAtNativeWriteBoundary(one.player, List.of(), "published-hit", () -> PlayerNativeWork.run(one.player, List.of(two.player), "illegal-delayed-pickup", writes::incrementAndGet));
				throw new AssertionError("illegal delayed newcomer accepted");
			}
			catch (IllegalStateException failure) { check("NATIVE_EARNED_RECIPIENT_NOT_CAPTURED".equals(failure.getMessage()), "strict key changed"); }
			check(writes.get() == 0 && one.scope.firstNativeIncident() != null && two.scope.firstNativeIncident() != null, "strict refusal/failure retention weakened");
			check(trace.snapshot().contains("stage=STRICT_REFUSAL kind=illegal-delayed-pickup") && trace.snapshot().contains(":contextTicket@0"), "strict refusal diagnostic lost fresh recipient");
			System.out.println("PASS illegal-delayed-recipient rejectedBeforeWrite=true");
			System.out.print(trace.snapshot());
		}
	}

	private static void pairedAdmissionAndDrain() throws Exception
	{
		try (var one = new Managed(); var two = new Managed(); var three = new Managed())
		{
			final var roster = List.copyOf(party(one, two, three).getMembers());
			final var entered = new CountDownLatch(1); final var release = new CountDownLatch(1); final var finished = new CountDownLatch(1);
			final var failure = new AtomicReference<Throwable>(); final var credited = new AtomicInteger();
			final var writer = new Thread(() ->
			{
				try { PlayerNativeWork.runAtNativeWriteBoundary(one.player, roster, "party-pickup", () ->
				{
					for (Managed member : List.of(one, two, three)) { check(PlayerNativeWork.current(member.scope).semantics() == Semantics.EARNED, "Party recipient not earned before writer"); }
					entered.countDown(); await(release);
					// A ledger is a contract sentinel, not a claimed native item/reward.
					PlayerNativeWork.run(two.player, roster, "party-item", credited::incrementAndGet);
				}); }
				catch (Throwable thrown) { failure.set(thrown); }
			}, "DB-free-pickup-writer");
			final var drain = new Thread(() -> { try { two.scope.drainAndSeal(deadline()); } catch (Throwable thrown) { failure.set(thrown); } finally { finished.countDown(); } }, "DB-free-pickup-drain");
			writer.start();
			try
			{
				await(entered); drain.start();
				final long until = deadline(); while (two.scope.open() && System.nanoTime() < until) { Thread.onSpinWait(); }
				check(!two.scope.open() && !two.scope.sealed() && finished.getCount() == 1 && two.scope.outstanding() > 0, "drain crossed running Party writer");
			}
			finally { release.countDown(); writer.join(4000); if (drain.getState() != Thread.State.NEW) { drain.join(4000); } }
			check(!writer.isAlive() && !drain.isAlive() && failure.get() == null && credited.get() == 1 && two.scope.sealed() && two.scope.outstanding() == 0, "earned Party transfer/drain failed: " + failure.get());
			System.out.println("PASS party-recipient-transfer drainWaitsForAllEarned=true ledgerOnly=true");
		}
	}

	private static void sealedRecipient() throws Exception
	{
		try (var one = new Managed(); var two = new Managed())
		{
			two.scope.drainAndSeal(deadline()); final var writes = new AtomicInteger();
			PlayerNativeWork.runAtNativeWriteBoundary(one.player, List.of(), "published-hit", () ->
			{
				check(PlayerNativeWork.runAtNativeWriteBoundary(one.player, List.of(two.player), "party-pickup", writes::incrementAndGet) == NativeBoundaryOutcome.DEFERRED_BEFORE_WRITE, "sealed peer admitted");
				check(PlayerNativeWork.current(one.scope).isRunning(), "partial refusal cancelled original hit");
			});
			check(writes.get() == 0 && one.scope.open() && two.scope.sealed() && one.scope.firstNativeIncident() == null && one.scope.outstanding() == 0, "refusal wrote or leaked/poisoned origin");
			System.out.println("PASS sealed-recipient partialAdmissionRetired=true writes=0");
		}
	}

	private static void staleEpoch() throws Exception
	{
		try (var one = new Managed(); var two = new Managed())
		{
			final var replacement = new PhantomNativeWorkScope(new Object(), two.player, two.identity, two.scope.epoch() + 1);
			PlayerNativeWork.runAtNativeWriteBoundary(one.player, List.of(two.player), "captured-hit", () ->
			{
				two.player.detachNativeWorkOwner(two.scope); two.player.attachNativeWorkOwner(replacement);
				try { check(PlayerNativeWork.runAtNativeWriteBoundary(one.player, List.of(two.player), "party-pickup", () -> { throw new AssertionError("stale writer ran"); }) == NativeBoundaryOutcome.REJECTED_STALE, "stale context borrowed replacement epoch"); }
				finally { two.player.detachNativeWorkOwner(replacement); two.player.attachNativeWorkOwner(two.scope); }
			});
			check(replacement.outstanding() == 0 && one.scope.open() && two.scope.open(), "replacement owner borrowed or origin poisoned");
			System.out.println("PASS stale-epoch rejectedBeforeWrite=true");
		}
	}

	private static void competingLoot() throws Exception
	{
		try (var one = new Managed(); var two = new Managed(); var three = new Managed())
		{
			final var roster = List.copyOf(party(one, two, three).getMembers());
			final var start = new CountDownLatch(1); final var failure = new AtomicReference<Throwable>();
			final var ground = new Object(); final boolean[] available = { true }; final var transfers = new AtomicInteger();
			final List<Thread> workers = new ArrayList<>();
			for (Managed actor : List.of(one, two))
			{
				workers.add(new Thread(() -> { try { await(start); PlayerNativeWork.runAtNativeWriteBoundary(actor.player, roster, "party-pickup", () -> { synchronized (ground) { if (available[0]) { available[0] = false; PlayerNativeWork.run(three.player, roster, "party-item", transfers::incrementAndGet); } } }); } catch (Throwable thrown) { failure.set(thrown); } }, "DB-free-competing-pickup"));
			}
			workers.forEach(Thread::start); start.countDown(); for (Thread worker : workers) { worker.join(4000); check(!worker.isAlive(), "concurrent pickup hung"); }
			check(failure.get() == null && transfers.get() == 1 && one.scope.outstanding() == 0 && two.scope.outstanding() == 0 && three.scope.outstanding() == 0, "competing pickup duplicated or leaked: " + failure.get());
			System.out.println("PASS competing-loot groundMonitorSentinel=true exactlyOneTransfer=true");
		}
	}

	private static void cancelledBeforeThink() throws Exception
	{
		try (var one = new Managed(); var two = new Managed(); var trace = new PhantomEarnedRecipient109Trace())
		{
			party(one, two); final var ai = new PickupAI(one.player); one.player.setAI(ai); ai.arm(two.player);
			check(ai.isPickingUp(two.player) && !ai.isPickingUp(one.player), "exact owned pickup predicate");
			PlayerNativeWork.runAtNativeWriteBoundary(one.player, List.of(), "published-hit", () ->
			{
				// Same exact-AI monitor/IDLE operation as cancelOwnedAction; no asynchronous retry is added.
				synchronized (ai) { if (ai.isPickingUp(two.player)) { ai.setIntention(Intention.IDLE); one.player.setTarget(null); } }
				ai.cancelCallback();
			});
			check(ai.getIntention() == Intention.IDLE && one.scope.open() && two.scope.open() && one.scope.outstanding() == 0 && two.scope.outstanding() == 0 && !trace.snapshot().contains("kind=party-pickup"), "cancel created a pickup entry or poisoned owners");
			System.out.println("PASS cancel-before-think duringEarned=true queuedRetry=false");
		}
	}

	private static void diagnosticIsolation() throws Exception
	{
		PhantomEarnedRecipient109Trace.requireGain(10, 10);
		for (long total : new long[] { -1, 0, 11 })
		{
			try { PhantomEarnedRecipient109Trace.requireGain(10, total); throw new AssertionError("invalid native source count accepted"); }
			catch (IllegalStateException expected) { check("TASK109_PICKUP_DUPLICATE_COUNT".equals(expected.getMessage()), "count guard changed"); }
		}
		try (var one = new Managed(); var two = new Managed())
		{
			final var observerField = PlayerNativeWork.class.getDeclaredField("_participantObserver"); observerField.setAccessible(true);
			final var failureField = PlayerNativeWork.class.getDeclaredField("_participantObserverFailure"); failureField.setAccessible(true);
			try (var trace = new PhantomEarnedRecipient109Trace())
			{
				for (int sample = 0; sample < 40; sample++) { one.player.doPickupItem(two.player); }
				check(trace.snapshot().contains("maxRows=64 dropped=16"), "diagnostics unbounded or not sampling actual pickup");
			}
			final Object previous = observerField.get(null); final Object previousFailure = failureField.get(null);
			try
			{
				for (Throwable unavailable : List.of(new IllegalStateException("optional sample unavailable"), new AssertionError("optional sample assertion")))
				{
					observerField.set(null, (java.util.function.BiConsumer<String, List<PlayerNativeWork.Ticket>>) (facts, tickets) -> { if (unavailable instanceof Error error) { throw error; } throw (RuntimeException) unavailable; });
					one.player.doPickupItem(two.player);
					check(one.scope.open() && two.scope.open() && failureField.get(null).equals(unavailable.getClass().getName()), "optional observer poisoned gameplay or lost diagnostic failure");
				}
				try
				{
					PlayerNativeWork.runAtNativeWriteBoundary(one.player, List.of(), "published-hit", () -> PlayerNativeWork.run(one.player, List.of(two.player), "illegal-delayed", () -> { throw new AssertionError("illegal writer ran"); }));
					throw new AssertionError("diagnostic failure bypassed strict guard");
				}
				catch (IllegalStateException expected) { check("NATIVE_EARNED_RECIPIENT_NOT_CAPTURED".equals(expected.getMessage()), "diagnostic replaced primary safety error"); }
				check(one.scope.firstNativeIncident() != null && two.scope.firstNativeIncident() != null, "real ownership failure was suppressed");
			}
			finally { observerField.set(null, previous); failureField.set(null, previousFailure); }
			System.out.println("PASS bounded-diagnostic-isolation strictFailureStillFatal=true");
		}
	}

	private static void writerFailure() throws Exception
	{
		try (var one = new Managed(); var two = new Managed(); var three = new Managed())
		{
			final var failure = new IllegalStateException("DB_FREE_NATIVE_WRITER_FAILURE");
			try
			{
				PlayerNativeWork.runAtNativeWriteBoundary(one.player, List.of(two.player, three.player), "party-pickup", () -> { throw failure; });
				throw new AssertionError("writer failure swallowed");
			}
			catch (IllegalStateException actual) { check(actual == failure, "primary writer failure replaced"); }
			for (Managed member : List.of(one, two, three))
			{
				check(!member.scope.open() && member.scope.firstNativeIncident() != null && member.scope.outstanding() == 0, "writer failure not retained on exact Party owner");
				try { member.scope.drainAndSeal(deadline()); throw new AssertionError("failed writer became successful STORE/drain"); }
				catch (IllegalStateException expected) { check(!member.scope.sealed(), "failed owner sealed successfully"); }
			}
			System.out.println("PASS writer-failure exactPrimary=true allOwnersFenced=true cleanDrainDenied=true");
		}
	}

	private static void deliveryWindow() throws Exception
	{
		try (var one = new Managed(); var two = new Managed(); var three = new Managed(); var trace = new PhantomEarnedRecipient109Trace())
		{
			final var begin = PhantomEarnedRecipient109Trace.class.getMethod("beginInventoryWindow", List.class);
			final var pendingField = PhantomEarnedRecipient109Trace.class.getDeclaredField("pending"); pendingField.setAccessible(true);
			final var pickupField = PhantomEarnedRecipient109Trace.class.getDeclaredField("pickupObserver"); pickupField.setAccessible(true);
			@SuppressWarnings("unchecked") final var callback = (java.util.function.BiConsumer<String, long[]>) pickupField.get(trace);
			@SuppressWarnings("unchecked") final var pending = (ThreadLocal<java.util.ArrayDeque<?>>) pendingField.get(trace);
			final var roster = List.of(one.player, two.player, three.player);
			final long[] values = { one.player.getObjectId(), 901091, 57, 10, 0, 0, 0, 0 };
			final Object[] proof = new Object[1];
			PlayerNativeWork.runAtNativeWriteBoundary(one.player, roster, "measurement-sentinel", () -> { callback.accept("START", values); proof[0] = pending.get().pop(); });
			final var credit = PhantomEarnedRecipient109Trace.class.getDeclaredMethod("recordInventoryProof", proof[0].getClass()); credit.setAccessible(true);
			begin.invoke(null, roster); credit.invoke(trace, proof[0]);
			check(PhantomEarnedRecipient109Trace.inventoryProofCount() == 0, "pre-window pickup credited to measured Party");
			PlayerNativeWork.runAtNativeWriteBoundary(one.player, List.of(two.player), "measurement-sentinel", () -> { callback.accept("START", values); proof[0] = pending.get().pop(); });
			credit.invoke(trace, proof[0]); check(PhantomEarnedRecipient109Trace.inventoryProofCount() == 0, "different Party roster credited");
			PlayerNativeWork.runAtNativeWriteBoundary(one.player, roster, "measurement-sentinel", () -> { callback.accept("START", values); proof[0] = pending.get().pop(); });
			credit.invoke(trace, proof[0]); check(PhantomEarnedRecipient109Trace.inventoryProofCount() == 1, "exact current Party/window proof rejected");
			begin.invoke(null, roster); credit.invoke(trace, proof[0]);
			check(PhantomEarnedRecipient109Trace.inventoryProofCount() == 0, "old measurement generation leaked into new window");
			System.out.println("PASS delivery-party-window exactRosterEpochOwner=true oldWindowRejected=true ledgerSentinel=true nativeTransfer=false");
		}
	}

	private static void deliveryMismatch() throws Exception
	{
		try (var one = new Managed(); var two = new Managed(); var trace = new PhantomEarnedRecipient109Trace())
		{
			final var pendingField = PhantomEarnedRecipient109Trace.class.getDeclaredField("pending"); pendingField.setAccessible(true);
			final var pickupField = PhantomEarnedRecipient109Trace.class.getDeclaredField("pickupObserver"); pickupField.setAccessible(true);
			@SuppressWarnings("unchecked") final var callback = (java.util.function.BiConsumer<String, long[]>) pickupField.get(trace);
			@SuppressWarnings("unchecked") final var pending = (ThreadLocal<java.util.ArrayDeque<?>>) pendingField.get(trace);
			final long[] values = { one.player.getObjectId(), 901092, 57, 10, 0, 0, 0, 0 };
			PlayerNativeWork.runAtNativeWriteBoundary(one.player, List.of(two.player), "inventory-mismatch-sentinel", () ->
			{
				callback.accept("START", values); final var proof = pending.get().peek();
				try
				{
					final var beforeField = proof.getClass().getDeclaredField("before"); beforeField.setAccessible(true);
					@SuppressWarnings("unchecked") final var before = (java.util.Map<Integer, Long>) beforeField.get(proof);
					before.put(one.player.getObjectId(), before.get(one.player.getObjectId()) + 1);
				}
				catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
				callback.accept("END", values);
			});
			check(one.scope.firstNativeIncident() == null && two.scope.firstNativeIncident() == null, "observer took owner failure boundary inside callback");
			try { PhantomEarnedRecipient109Trace.assertSafe(); throw new AssertionError("inventory mismatch did not latch unsafe"); }
			catch (IllegalStateException expected) { check("TASK109_PICKUP_UNSAFE".equals(expected.getMessage()) && "TASK109_PICKUP_INVENTORY_MISMATCH".equals(expected.getCause().getMessage()), "wrong mismatch boundary"); }
			check(one.scope.firstNativeIncident() != null && two.scope.firstNativeIncident() != null, "unsafe was not fenced at main boundary");
			System.out.println("PASS delivery-inventory-mismatch unsafeLatched=true ownerFailureOnlyAtMain=true measurementSentinel=true DB=false");
		}
	}

	private static void deliveryOrdinary() throws Exception
	{
		final var ordinary = ordinaryPlayer();
		try (var managed = new Managed())
		{
			check(!ordinary.isNativeWorkManaged() && ordinary.getNativeWorkOwner() == null, "ordinary player acquired Phantom lifetime");
			ordinary.doPickupItem(managed.player);
			check(ordinary.getAI().getIntention() == Intention.IDLE && ordinary.getNativeWorkOwner() == null, "ordinary stock pickup body did not run");
			final var mixed = new Party(ordinary, PartyDistributionType.RANDOM); mixed.getMembers().add(managed.player); ordinary.setParty(mixed); managed.player.setParty(mixed);
			ordinary.doPickupItem(managed.player);
			check(ordinary.getNativeWorkOwner() == null && managed.scope.open() && managed.scope.outstanding() == 0 && managed.scope.firstNativeIncident() == null, "mixed Party poisoned ordinary player or managed recipient");
			check(!DatabaseFactory.isInitialized(), "ordinary regression initialized DB");
			System.out.println("PASS delivery-ordinary stockBody=true phantomOwner=false mixedPartySafe=true nonItemTarget=true DB=false nativeInventory=false");
		}
		finally { ordinary.stopAllTasks(); }
	}

	private static Player ordinaryPlayer() throws Exception
	{
		final var constructor = Player.class.getDeclaredConstructor(int.class, PlayerTemplate.class, String.class, PlayerAppearance.class, Consumer.class);
		constructor.setAccessible(true);
		return constructor.newInstance(++nextId, PlayerTemplateData.getInstance().getTemplate(0), "DB_FREE_ORDINARY_109",
			new PlayerAppearance((byte) 0, (byte) 0, (byte) 0, false), null);
	}

	private static Field poolField(String name) throws Exception { final var field = ThreadPool.class.getDeclaredField(name); field.setAccessible(true); return field; }
	private static long deadline() { return System.nanoTime() + TimeUnit.SECONDS.toNanos(3); }
	private static void await(CountDownLatch latch) { try { check(latch.await(3, TimeUnit.SECONDS), "bounded latch timeout"); } catch (InterruptedException failure) { Thread.currentThread().interrupt(); throw new AssertionError(failure); } }
	private static void check(boolean condition, String message) { if (!condition) { throw new AssertionError(message); } }
}
