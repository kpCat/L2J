package org.l2jmobius.gameserver.phantoms.player;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.config.NpcConfig;
import org.l2jmobius.gameserver.config.custom.ClassBalanceConfig;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.model.item.enums.ShotType;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.phantoms.combat.L2jCombatBackend;
import org.l2jmobius.gameserver.phantoms.combat.PhantomAreaControl131;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatExperience;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatMode;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalDecision;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityNativeAdvice058Checks;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityNativeAdvice058Checks.Binding;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityNativeAdvice058Checks.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSoloUtility058;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSoloOpening060Checks;
import org.l2jmobius.gameserver.phantoms.combat.PhantomPendingTiming060Checks;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.CastMpDebit;

/** Real utility casts on a private managed actor and an ordinary stock NPC. */
final class PhantomUtilityNative058Checks
{
	private static final int X = 7050, Y = 3711, PROFILE = 58;

	static void runTerminal060(Path scratch, Path terminal, String planPin) throws Exception
	{
		check(terminal.toRealPath().startsWith(scratch.toRealPath()), "060 native control must use an isolated signed terminal");
		withStock(load(scratch), PlayerClass.MAGE, 4, 6, 20481, 8, 1177, 1, (actor, npc, skill) ->
		{
			actor.setCurrentHp(actor.getMaxHp() * .30);
			actor.getStatus().stopHpMpRegeneration();
			final var selected = PhantomSoloOpening060Checks.verifiedStockOpening(terminal, planPin, actor, npc);
			final double before = npc.getCurrentHp();
			check(selected == skill && actor.getCurrentMp() == actor.getMaxMp(), "060 verified recipient or full MP changed");
			final var paid = new java.util.concurrent.ConcurrentLinkedQueue<CastMpDebit>();
			final double debited;
			try (var observation = PlayerNativeEvidence.observeResourceWrites(write ->
			{
				if (write instanceof CastMpDebit debit) { paid.add(debit); }
			}))
			{
				final double mpBefore = actor.getCurrentMp();
				final double expected = actor.getStat().getMpInitialConsume(selected) + actor.getStat().getMpConsume(selected);
				check(L2jCombatBackend.nativePveSkillReady(actor, npc, selected) && actor.useMagic(selected, false, true), "060 cast refused");
				final var launched = actor.observeNativeMagicUse(1).primary();
				check(launched != null && launched.skill() == selected && launched.targets().equals(List.of(npc)), "060 native cast has wrong recipient");
				final double initial = mpBefore - actor.getCurrentMp();
				awaitCast(actor, selected);
				final var hitPayment = paid.poll();
				check(hitPayment != null && paid.isEmpty() && hitPayment.target().equals(npc.getNativeEvidenceTarget())
					&& hitPayment.actorObjectId() == actor.getObjectId() && hitPayment.skillId() == selected.getId()
					&& hitPayment.skillLevel() == selected.getLevel(), "060 cast lacks its exact hit-task debit");
				debited = initial + hitPayment.before() - hitPayment.after();
				check(Math.abs(debited - expected) < 1e-9, "060 cast payment disagrees with stock MP cost");
			}
			final double hp = before - npc.getCurrentHp();
			check(hp > 0 && debited > 0, "060 verified direct opening needs actual HP and MP evidence");
			System.out.printf(Locale.ROOT, "NATIVE060 TERMINAL skill=%d:%d HP=-%.1f MP=-%.1f%n", selected.getId(), selected.getLevel(), hp, debited);
		});
		check(!DatabaseFactory.isInitialized(), "060 signed terminal native control initialized JDBC");
	}

	static void runPending060(Path scratch) throws Exception
	{
		check(Boolean.getBoolean("phantom.combat.opening060"), "060 native marker is disabled");
		if (Boolean.getBoolean("phantom.test.pendingAdvice060"))
		{
			withStock(load(scratch), PlayerClass.WARRIOR, 20, 4, 20206, 8, 100, 3, PhantomPendingTiming060Checks::nativeAdvice);
			check(!DatabaseFactory.isInitialized(), "060 pending advice control initialized JDBC");
			return;
		}
		withStock(load(scratch), PlayerClass.DARK_FIGHTER, 5, 2369, 20532, 8, 3, 3, (actor, npc, skill) ->
		{
			final long before = System.nanoTime();
			check(npc.observePendingNpcHit060(actor, before) == null, "unstarted NPC attack exposed a pending hit");
			final double hp = actor.getCurrentHp();
			npc.disableCoreAI(false);
			try { npc.doAttack(actor); }
			finally { npc.disableCoreAI(true); }
			final var pending = npc.observePendingNpcHit060(actor, System.nanoTime());
			check(pending != null && pending.remainingNanos() > 0 && pending.settlesByNanos() <= npc.getAttackEndTime()
				&& actor.getCurrentHp() == hp, "060 did not observe the genuine single-hit windup before settlement"
					+ " attacking=" + npc.isAttackingNow() + " attackEnd=" + npc.getAttackEndTime()
					+ " peace=" + npc.isInsidePeaceZone(npc, actor) + " family=" + npc.getAttackType()
					+ " ownerHealthy=" + actor.getNativeWorkOwner().nativeObservationHealthy());
			final long expires = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
			while (npc.isAttackingNow() && System.nanoTime() - expires < 0)
			{
				actor.getStatus().stopHpMpRegeneration();
				Thread.sleep(2);
			}
			check(!npc.isAttackingNow() && npc.observePendingNpcHit060(actor, System.nanoTime()) == null,
				"060 failed to retire the genuine pending hit at settlement");
			System.out.printf(Locale.ROOT, "NATIVE060 PENDING remainingNanos=%d HP=%.1f->%.1f%n",
				pending.remainingNanos(), hp, actor.getCurrentHp());
		});
		check(!DatabaseFactory.isInitialized(), "060 pending hit control initialized JDBC");
	}

	static void run(Path scratch) throws Exception
	{
		final int z = load(scratch);
		healing(z, 1011, 3, TargetType.ONE);
		healing(z, 1216, 1, TargetType.SELF);
		withStock(z, PlayerClass.MAGE, 7, 1, 20016, 80, 1216, 1, PhantomUtilityNative058Checks::fullHpHeal);
		withStock(z, PlayerClass.MAGE, 7, 1, 20016, 80, 1011, 3, PhantomUtilityNative058Checks::revokedHeal);
		withStock(z, PlayerClass.ORC_MAGE, 7, 1, 20016, 120, 1090, 1, PhantomUtilityNative058Checks::drain);
		withStock(z, PlayerClass.ORC_MAGE, 7, 1, 20016, 120, 1090, 1, PhantomUtilityNative058Checks::blockedDrain);
		withStock(z, PlayerClass.KNIGHT, 20, 1, 20206, 26, 110, 1, PhantomUtilityNative058Checks::defense);
		withStock(z, PlayerClass.KNIGHT, 20, 1, 20016, 26, 92, 3, (actor, target, skill) ->
		{
			check(!skill.checkCondition(actor, target, false), "Shield Stun ignored the missing shield");
			actor.getInventory().equipItem(stock(actor, 19, 1));
			control(actor, target, skill, "STUN", false, false);
		});
		withStock(z, PlayerClass.CLERIC, 25, 1, 20016, 26, 1201, 3, (actor, target, skill) ->
			control(actor, target, skill, "ROOT", true, false));
		withStock(z, PlayerClass.WARRIOR, 20, 4, 20206, 26, 100, 3, (actor, target, skill) ->
			control(actor, target, skill, "DAMAGE_STUN", false, true));
		withStock(z, PlayerClass.PHANTOM_RANGER, 58, 1, 20241, 80, 417, 1, PhantomUtilityNative058Checks::restoreMp);
		withStock(z, PlayerClass.ORACLE, 30, 1, 20206, 80, 1013, 2, PhantomUtilityNative058Checks::rejectRecharge);
		check(!DatabaseFactory.isInitialized(), "058 native utility initialized JDBC");
	}

	private static int load(Path scratch) throws Exception
	{
		final Path root = scratch.toRealPath();
		check(Path.of(".").toRealPath().startsWith(root) && Files.isRegularFile(root.resolve(".codex-owned.json"))
			&& !DatabaseFactory.isInitialized(), "058 requires an owned DB-free datapack");
		NpcConfig.load();
		ClassBalanceConfig.load();
		PhantomPickup109Checks.loadRecallDatapack(root.resolve("geo"));
		final var geo = GeoEngine.getInstance();
		check(geo.hasGeo(X, Y), "058 requires the isolated native geodata region");
		return geo.getHeight(X, Y, -2640);
	}

	/** Execute a qualified utility action from a verified bounded terminal. */
	static void runAdvice(Path scratch, Path tool, Path corpus, String approved) throws Exception
	{
		final int z = load(scratch);
		final Path game = Path.of(".").toRealPath();
		final Path output = game.getParent().resolve("learned/combat-v2");
		check(game.endsWith("dist/game") && !Files.exists(output) && approved.matches("[0-9a-f]{64}"),
			"058 advice requires a fresh isolated FOLLOW and an approved plan");
		System.setProperty("phantom.combat.knowledgeV2.shadow", "true");
		System.setProperty("phantom.combat.knowledgeV2.directory", output.toString());
		System.setProperty("phantom.combat.knowledgeV2.decisionMode", "OFF");
		System.setProperty("phantom.combat.sim058", "FOLLOW:" + approved);
		PhantomCombatExperience.start(game);
		try (var binding = PhantomUtilityNativeAdvice058Checks.bind(scratch, game, tool, corpus, approved))
		{
			boolean applied = false;
			final boolean transfer = Boolean.getBoolean("phantom.test.combat059");
			for (var recipe : binding.recipes().stream()
				.filter(recipe -> !transfer || recipe.kind() == PhantomSoloUtility058.Support.DEFENSE && recipe.ammo() == 0).limit(16).toList())
			{
				for (int attempt = 0; attempt < 3 && !applied; attempt++) { applied = learnedUtility(z, recipe, binding); }
				if (applied) { break; }
			}
			check(applied, "058 verified terminal had no successful native execution in the bounded fixture candidates");
		}
		finally { PhantomCombatExperience.stop(); }
		check(!DatabaseFactory.isInitialized(), "058 learned utility initialized JDBC");
	}

	private static boolean learnedUtility(int z, Recipe recipe, Binding binding) throws Exception
	{
		final boolean transfer = Boolean.getBoolean("phantom.test.combat059");
		if (transfer && !recipe.self()) { return false; }
		final var profession = PlayerClass.getPlayerClass(recipe.classId());
		try (var managed = new PhantomPickup109Checks.Managed(profession, PROFILE);
			var outbound = managed.player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512)))
		{
			final var actor = managed.player;
			if (recipe.count() > 0) { stock(actor, recipe.ammo(), recipe.count()); }
			PhantomMatchedNative049Checks.equipStock(actor, profession, recipe.level(), recipe.weapon());
			if (recipe.shield() > 0) { actor.getInventory().equipItem(stock(actor, recipe.shield(), 1)); }
			if (recipe.shotItem() != 0) { StockCombatTrainingCapture.setupShots058(actor, recipe.shotItem(), recipe.shotCount(), recipe.shotFlags()); }
			final var target = spawn(actor, recipe.npc(), recipe.distance(), z);
			try
			{
				actor.setCurrentHpMp(actor.getMaxRecoverableHp() * recipe.hpFraction(), actor.getMaxRecoverableMp() * recipe.mpFraction());
				actor.getStatus().stopHpMpRegeneration();
				target.addDamageHate(actor, 0, 1);
				target.getAI().setIntention(Intention.ATTACK, actor);
				check(target.getAI().getAttackTarget() == actor && target.getMostHated() == actor,
					"058 exact encounter lacks the NPC's native attack intent");
				if (transfer)
				{
					// Keep the isolated encounter between native AI turns while the cast is attributed.
					target.getAI().stopAITask();
					target.disableCoreAI(false);
					if (binding.verifyMechanicalTransfer(recipe, actor, target) == null) { return false; }
				}
				final var choice = verifiedChoice(actor, target, recipe);
				if (choice == null)
				{
					System.out.printf("NATIVE058_FIXTURE_NO_CHOICE skill=%d:%d key=%s projection=%s%n",
						recipe.skillId(), recipe.rank(), recipe.key(), binding.projectionStatus(recipe, actor, target));
					return false;
				}
				if (transfer)
				{
					final double mp = actor.getCurrentMp();
					actor.setCurrentMp(mp - 1);
					actor.getStatus().stopHpMpRegeneration();
					check(!choice.current(actor, target), "059 prelaunch resource change kept the learned choice current");
					actor.setCurrentMp(mp);
					actor.getStatus().stopHpMpRegeneration();
					binding.verifyRetiredRefuses(() -> choice.current(actor, target));
				}
				final var skill = choice.skill();
				final double enemyHp = target.getCurrentHp(), hp = actor.getCurrentHp(), mp = actor.getCurrentMp();
				final double quotedMp = actor.getStat().getMpInitialConsume(skill) + actor.getStat().getMpConsume(skill);
				final double pdef = actor.getPDef(target), patk = target.getPAtk(actor), matk = target.getMAtk(actor, null);
				final long priorReceipts = transfer ? binding.nativeEffects() : 0;
				final boolean issued = recipe.self()
					? L2jCombatBackend.castSoloSelfUtility(actor, target, skill, () -> choice.current(actor, target),
						() -> choice.soloUtilityCurrentAfterLaunch(actor, target), choice.soloUtilityEffectReceipt())
					: choice.current(actor, target) && PhantomTacticalDecision.observeCast(actor, target, choice, () -> actor.useMagic(skill, false, true));
				if (!issued)
				{
					System.out.printf("NATIVE058_FIXTURE_DISPATCH_REFUSED skill=%d:%d key=%s current=%s%n",
						skill.getId(), skill.getLevel(), recipe.key(), choice.current(actor, target));
					return false;
				}
				final var cast = actor.observeNativeMagicUse(1).primary();
				check(cast != null && cast.skill() == skill && cast.targets().equals(List.of(recipe.self() ? actor : target))
					&& actor.getTarget() == target, "058 learned utility published a different recipient");
				PhantomTacticalDecision.submitted("058-bounded-native", PROFILE, actor, target, choice);
				awaitCast(actor, skill);
				final double hpDelta = actor.getCurrentHp() - hp, mpDelta = actor.getCurrentMp() - mp;
				final double defense = actor.getPDef(target) - pdef, damage = enemyHp - target.getCurrentHp();
				final boolean witnessed = switch (recipe.kind())
				{
					case HEAL -> hpDelta > 0;
					case MANA_RECOVERY -> mpDelta > 0;
					case DEFENSE -> defense > 0;
					case DRAIN -> damage > 0 && hpDelta > 0;
					case STUN -> target.isStunned();
					case ROOT -> target.isRooted();
					case DAMAGE_STUN -> damage > 0 && target.isStunned();
					case DAMAGE_ROOT -> damage > 0 && target.isRooted();
					case STAT_DEBUFF -> target.getPAtk(actor) < patk || target.getMAtk(actor, null) < matk;
					default -> false;
				};
				if (!witnessed) { return false; }
				check(actor.getTarget() == target && (!recipe.self() || damage == 0), "058 learned self cast affected its encounter target");
				if (transfer)
				{
					check(Math.abs(mpDelta + quotedMp) < 1e-9 && actor.calculateDistance3D(target) != recipe.distance()
						&& binding.nativeEffects() == priorReceipts + 1,
						"059 native learned transfer lost the actual position or MP receipt");
					System.out.printf(Locale.ROOT, "NATIVE059_COMPATIBLE_APPLIED sourceKey=%s distance=%.1f->%.1f MP=%+.1f PDef=%+.1f%n",
						recipe.key(), (double) recipe.distance(), actor.calculateDistance3D(target), mpDelta, defense);
				}
				final boolean generationFence = !target.isAlikeDead();
				if (generationFence)
				{
					check(choice.soloUtilityCurrentAfterLaunch(actor, target), "058 exact adopted generation disappeared before retirement");
					binding.close();
					check(!choice.soloUtilityCurrentAfterLaunch(actor, target), "058 retired generation still authorized the effect");
				}
				System.out.printf(Locale.ROOT,
					"NATIVE058_ADVICE kind=%s skill=%d:%d route=%s recipient=%d selfHP=%+.1f MP=%+.1f PDef=%+.1f enemyHP=-%.1f retired=%s%n",
					recipe.kind(), skill.getId(), skill.getLevel(), skill.getTargetType(), recipe.self() ? actor.getObjectId() : target.getObjectId(),
					hpDelta, mpDelta, defense, damage, generationFence);
				return true;
			}
			finally { reset(actor, target); }
		}
	}

	private static PhantomTacticalDecision.Choice verifiedChoice(Player actor, Monster target, Recipe recipe)
	{
		for (int attempt = 0; attempt < 64; attempt++)
		{
			final var choice = PhantomTacticalDecision.choose(actor, target, false, true, skill -> skill.getId() == recipe.skillId()
				&& L2jCombatBackend.nativeSoloSelfSkillReady(actor, skill) || PhantomTacticalDecision.selfSkill(skill)
				|| L2jCombatBackend.supportsPveSkill(actor, skill, skill.isMagic() ? PhantomCombatMode.RANGED_MAGIC : PhantomCombatMode.MELEE_PHYSICAL),
				_ -> null, false, false, PROFILE, true);
			if (choice != null && choice.soloUtilityAdvised() && choice.skill() != null && choice.skill().getId() == recipe.skillId()
				&& choice.skill().getLevel() == recipe.rank() && choice.current(actor, target)) { return choice; }
		}
		return null;
	}

	private static void healing(int z, int skillId, int rank, TargetType route) throws Exception
	{
		try (var managed = new PhantomPickup109Checks.Managed(PlayerClass.MAGE, PROFILE);
			var outbound = managed.player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512)))
		{
			final var actor = managed.player;
			PhantomMatchedNative049Checks.equipStock(actor, PlayerClass.MAGE, 7, 1);
			final var skill = actor.getKnownSkill(skillId);
			check(skill != null && skill.getLevel() == rank && skill.getTargetType() == route, "missing stock heal " + skillId + ':' + rank);
			final var target = spawn(actor, 20016, 80, z);
			try
			{
				final double hp = actor.getMaxHp() - 20;
				actor.setCurrentHpMp(hp, actor.getMaxMp());
				actor.getStatus().stopHpMpRegeneration();
				final double enemyHp = target.getCurrentHp();
				final double mp = actor.getCurrentMp();
				final double expectedCost = actor.getStat().getMpInitialConsume(skill) + actor.getStat().getMpConsume(skill);
				check(L2jCombatBackend.castSoloSelfUtility(actor, target, skill,
					() -> managed.scope.isCurrent() && actor.getCurrentMp() == mp && !actor.isCastingNow() && actor.getTarget() == target,
					managed.scope::isCurrent),
					"058 stock " + route + " heal must publish a self-only cast while the encounter target is selected");
				final var nativeCast = actor.observeNativeMagicUse(1).primary();
				final double launchedMp = actor.getCurrentMp();
				check(actor.getTarget() == target && nativeCast != null && nativeCast.skill() == skill && nativeCast.targets().equals(List.of(actor)),
					"058 support changed the encounter target or published a different recipient");
				// The initial MP debit can restart native regeneration before the heal lands.
				actor.getStatus().stopHpMpRegeneration();
				final double debitedMp = mp - launchedMp + awaitCast(actor, skill);
				check(actor.getCurrentHp() == actor.getMaxRecoverableHp() && actor.getCurrentHp() - hp == 20
					&& target.getCurrentHp() == enemyHp && actor.getTarget() == target,
					"058 heal did not clamp the actual recipient or affected the encounter target");
				check(Math.abs(debitedMp - expectedCost) < 1e-9, "058 heal MP debit mismatch skill=" + skillId
					+ " spent=" + debitedMp + " expected=" + expectedCost);
				System.out.printf(Locale.ROOT, "NATIVE058 HEAL skill=%d:%d route=%s recipient=self HP=+%.1f enemyHP=0 MP=-%.1f%n",
					skillId, rank, route, actor.getCurrentHp() - hp, debitedMp);
			}
			finally { reset(actor, target); }
		}
	}

	private static void fullHpHeal(Player actor, Monster target, Skill skill) throws Exception
	{
		final double hp = actor.getCurrentHp();
		final double enemyHp = target.getCurrentHp();
		final double cost = useStock(actor, target, skill, true);
		check(actor.getCurrentHp() == hp && target.getCurrentHp() == enemyHp, "058 full HP cast produced false healing credit");
		System.out.printf(Locale.ROOT, "NATIVE058 OVERHEAL skill=%d:%d HP=0 enemyHP=0 MP=-%.1f%n", skill.getId(), skill.getLevel(), cost);
	}

	@FunctionalInterface
	private interface StockCheck { void run(Player actor, Monster target, Skill skill) throws Exception; }

	private static void withStock(int z, PlayerClass profession, int level, int weapon, int npc, int range, int skillId, int rank, StockCheck control) throws Exception
	{
		try (var managed = new PhantomPickup109Checks.Managed(profession, PROFILE);
			var outbound = managed.player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512)))
		{
			final var actor = managed.player;
			PhantomMatchedNative049Checks.equipStock(actor, profession, level, weapon);
			final var skill = actor.getKnownSkill(skillId);
			check(skill != null && skill.getLevel() == rank, "missing stock " + profession + ' ' + level + ' ' + skillId + ':' + rank);
			final var target = spawn(actor, npc, range, z);
			try
			{
				actor.setCurrentHpMp(actor.getMaxHp(), actor.getMaxMp());
				actor.getStatus().stopHpMpRegeneration();
				control.run(actor, target, skill);
			}
			finally { reset(actor, target); }
		}
	}

	private static void revokedHeal(Player actor, Monster target, Skill skill) throws Exception
	{
		final var current = new AtomicBoolean(true);
		final double hp = actor.getMaxHp() - 70;
		actor.setCurrentHp(hp);
		final double mp = actor.getCurrentMp();
		final double initial = actor.getStat().getMpInitialConsume(skill);
		final double enemyHp = target.getCurrentHp();
		check(L2jCombatBackend.castSoloSelfUtility(actor, target, skill, () -> current.get() && !actor.isCastingNow(), current::get),
			"058 revocation control never began the native cast");
		final double publishedMp = actor.getCurrentMp();
		current.set(false);
		actor.getStatus().stopHpMpRegeneration();
		final double hitDebit = awaitCast(actor, skill);
		check(actor.getCurrentHp() == hp && target.getCurrentHp() == enemyHp && actor.getTarget() == target
			&& mp - publishedMp == initial && hitDebit == 0, "058 revoked authority allowed an impact or misattributed launch cost: HP="
				+ (actor.getCurrentHp() - hp) + " launchMP=" + (mp - publishedMp) + " hitMP=" + hitDebit);
		System.out.printf(Locale.ROOT, "NATIVE058 REVOKED skill=%d:%d HP=0 enemyHP=0 initialMP=-%.1f hitMP=0%n", skill.getId(), skill.getLevel(), initial);
	}

	private static void drain(Player actor, Monster target, Skill skill) throws Exception
	{
		final double hp = actor.getMaxHp() - 100;
		actor.setCurrentHp(hp);
		final int price = actor.getActiveWeaponItem().getSpiritShotCount();
		final int bss = 3947;
		final var shots = stock(actor, bss, 2L * price);
		actor.addAutoSoulShot(bss);
		actor.rechargeShots(false, true);
		check(actor.isChargedShot(ShotType.BLESSED_SPIRITSHOTS) && shots.getCount() == price, "058 BSS precharge did not debit once");
		final double enemyHp = target.getCurrentHp();
		final double cost = useStock(actor, target, skill, false);
		final double damage = enemyHp - target.getCurrentHp();
		final double recovered = actor.getCurrentHp() - hp;
		check(damage > 0 && !target.isAlikeDead() && recovered > 0 && Math.abs(recovered - Math.min(100, 0.8 * damage)) < 1e-8,
			"058 drain effect must have matched positive HP damage and native caster recovery: damage=" + damage + " recovered=" + recovered);
		check(shots.getCount() == 0 && actor.isChargedShot(ShotType.BLESSED_SPIRITSHOTS), "058 drain failed the single post-impact BSS recharge");
		System.out.printf(Locale.ROOT, "NATIVE058 DRAIN skill=%d:%d recipient=%d enemyHP=-%.1f selfHP=+%.1f MP=-%.1f BSS=%d/%d/0%n",
			skill.getId(), skill.getLevel(), target.getId(), damage, recovered, cost, 2 * price, price);
	}

	private static void blockedDrain(Player actor, Monster target, Skill skill) throws Exception
	{
		final double hp = actor.getMaxHp() - 100;
		actor.setCurrentHp(hp);
		final double enemyHp = target.getCurrentHp();
		final double mp = actor.getCurrentMp();
		check(actor.useMagic(skill, false, true), "058 blocked drain control never began casting");
		final var cast = actor.observeNativeMagicUse(1).primary();
		check(cast != null && cast.skill() == skill && cast.targets().equals(List.of(target)), "058 blocked drain control lacks native task");
		final double initial = mp - actor.getCurrentMp();
		target.setInvul(true);
		final double hit = awaitCast(actor, skill);
		check(target.getCurrentHp() == enemyHp && actor.getCurrentHp() == hp
			&& initial == actor.getStat().getMpInitialConsume(skill) && hit == actor.getStat().getMpConsume(skill),
			"058 blocked drain produced fictitious damage/recovery or a mismatched native MP debit");
		System.out.printf(Locale.ROOT, "NATIVE058 DRAIN_BLOCKED skill=%d:%d enemyHP=0 selfHP=0 initialMP=-%.1f hitMP=-%.1f%n",
			skill.getId(), skill.getLevel(), initial, hit);
	}

	private static void defense(Player actor, Monster target, Skill skill) throws Exception
	{
		final double pdef = actor.getPDef(target);
		final double mdef = actor.getMDef(target, null);
		final double enemyHp = target.getCurrentHp();
		final double cost = useStock(actor, target, skill, true);
		final var effect = actor.getEffectList().getBuffInfoBySkillId(skill.getId());
		check(effect != null && effect.isInUse() && effect.getEffector() == actor && effect.getEffected() == actor
			&& effect.getSkill() == skill && effect.getTime() > 0 && actor.isMovementDisabled()
			&& actor.getPDef(target) > pdef && actor.getMDef(target, null) > mdef && target.getCurrentHp() == enemyHp,
			"058 Ultimate Defense stat delta, duration or self recipient unproven");
		System.out.printf(Locale.ROOT, "NATIVE058 DEFENSE skill=%d:%d recipient=self PDef=+%.1f MDef=+%.1f remaining=%ds MP=-%.1f%n",
			skill.getId(), skill.getLevel(), actor.getPDef(target) - pdef, actor.getMDef(target, null) - mdef, effect.getTime(), cost);
	}

	private static void control(Player actor, Monster target, Skill skill, String category, boolean root, boolean damages) throws Exception
	{
		final var shots = damages ? stock(actor, 1835, 2L * actor.getActiveWeaponItem().getSoulShotCount()) : null;
		if (shots != null)
		{
			actor.addAutoSoulShot(1835);
			actor.rechargeShots(true, false);
			check(actor.isChargedShot(ShotType.SOULSHOTS), "058 raw mixed-skill fixture could not precharge stock SS");
		}
		final var applied = (java.util.function.BooleanSupplier) () -> root ? target.isRooted() : target.isStunned();
		double cost = 0, damage = 0, lastDamage = 0;
		int attempts = 0;
		while (attempts < 6 && !applied.getAsBoolean() && !target.isAlikeDead())
		{
			final long reuseDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
			while (actor.isSkillDisabled(skill) && System.nanoTime() - reuseDeadline < 0) { Thread.sleep(5); }
			target.getStatus().stopHpMpRegeneration();
			final double hp = target.getCurrentHp();
			cost += useStock(actor, target, skill, false);
			lastDamage = hp - target.getCurrentHp();
			check(damages ? lastDamage >= 0 : lastDamage == 0, "058 control HP attributable to wrong component");
			damage += lastDamage;
			attempts++;
		}
		final var effect = target.getEffectList().getBuffInfoBySkillId(skill.getId());
		check(applied.getAsBoolean() && effect != null && effect.isInUse() && effect.getEffector() == actor && effect.getEffected() == target
			&& effect.getSkill() == skill && effect.getTime() > 0 && !actor.isAffectedBySkill(skill.getId()), "058 native control did not produce an owned effect");
		check(root ? target.isMovementDisabled() && !target.isStunned() : !target.isRooted(), "058 Root conflated with Stun");
		final int remaining = effect.getTime();
		check(!damages || lastDamage > 0, "058 mixed cast did not produce damage and control on the same impact");
		final long expiry = System.nanoTime() + TimeUnit.SECONDS.toNanos(remaining + 3L);
		while (applied.getAsBoolean() && System.nanoTime() - expiry < 0) { Thread.sleep(20); }
		check(!applied.getAsBoolean() && !target.isAffectedBySkill(skill.getId()), "058 native control did not expire");
		check(shots == null || shots.getCount() == 0, "058 mixed skill spent an unexpected SS reserve");
		System.out.printf(Locale.ROOT, "NATIVE058 %s skill=%d:%d recipient=%d attempts=%d enemyHP=-%.1f MP=-%.1f remaining=%ds expired=true SSleft=%d%n",
			category, skill.getId(), skill.getLevel(), target.getId(), attempts, damage, cost, remaining, shots == null ? 0 : shots.getCount());
	}

	private static void restoreMp(Player actor, Monster target, Skill skill) throws Exception
	{
		final double mp = actor.getMaxRecoverableMp() - 14;
		actor.setCurrentMp(mp);
		actor.getStatus().stopHpMpRegeneration();
		final double hp = actor.getCurrentHp();
		final double enemyHp = target.getCurrentHp();
		final double cost = useStock(actor, target, skill, true);
		check(hp - actor.getCurrentHp() == 318 && cost == 0 && target.getCurrentHp() == enemyHp
			&& actor.getCurrentMp() - mp == 14 && actor.getCurrentMp() == actor.getMaxRecoverableMp(),
			"058 resource recovery lost the exact MP cap or native HP debit: hp=" + (hp - actor.getCurrentHp()) + " mp=" + (actor.getCurrentMp() - mp));
		System.out.printf("NATIVE058 RESOURCE skill=%d:%d recipient=self HP=-318 MP=+14 enemyHP=0%n", skill.getId(), skill.getLevel());
	}

	private static void rejectRecharge(Player actor, Monster target, Skill skill)
	{
		final double mp = actor.getCurrentMp();
		check(skill.getTargetList(actor, false, actor).equals(List.of(actor)) && !skill.checkCondition(actor, actor, false)
			&& !PhantomAreaControl131.castSingleSupport(actor, skill, actor, () -> true, recipient -> recipient == actor)
			&& actor.getTarget() == target && actor.getCurrentMp() == mp && !actor.isCastingNow(),
			"058 stock target condition permits an erroneous self Recharge");
		System.out.printf("NATIVE058 RECHARGE_REFUSED skill=%d:%d reason=stock-target-condition HP=0 MP=0%n", skill.getId(), skill.getLevel());
	}

	private static double useStock(Player actor, Monster enemy, Skill skill, boolean self) throws Exception
	{
		final var recipient = self ? actor : enemy;
		check(L2jCombatBackend.nativePveSkillReady(actor, recipient, skill), "058 native readiness rejected " + skill.getId());
		final double mp = actor.getCurrentMp();
		final double cost = actor.getStat().getMpInitialConsume(skill) + actor.getStat().getMpConsume(skill);
		check(self ? L2jCombatBackend.castSoloSelfUtility(actor, enemy, skill, () -> !actor.isCastingNow() && actor.getTarget() == enemy, () -> true)
			: actor.useMagic(skill, false, true), "058 native dispatch refused " + skill.getId());
		final double publishedMp = actor.getCurrentMp();
		final var nativeCast = actor.observeNativeMagicUse(1).primary();
		check(actor.getTarget() == enemy && nativeCast != null && nativeCast.skill() == skill
			&& nativeCast.targets().equals(List.of(recipient)), "058 exact native recipient missing for " + skill.getId());
		actor.getStatus().stopHpMpRegeneration();
		final double paid = mp - publishedMp + awaitCast(actor, skill);
		check(Math.abs(paid - cost) < 1e-9, "058 native MP debit mismatch skill=" + skill.getId() + " observed=" + paid + " cost=" + cost);
		return paid;
	}

	private static Item stock(Player actor, int id, long count)
	{
		final var item = new Item(id) { @Override public void updateDatabase(boolean force) { } };
		item.setCount(count);
		check(actor.getInventory().addItem(ItemProcessType.REWARD, item, actor, null) == item, "058 stock item missing " + id);
		return item;
	}

	private static Monster spawn(Player actor, int npc, int distance, int z)
	{
		final var target = new Monster(NpcData.getInstance().getTemplate(npc));
		target.disableCoreAI(true);
		actor.setOnlineStatus(true, false);
		actor.spawnMe(X, Y, z);
		target.spawnMe(X + distance, Y, z);
		actor.setAutoPlayingRegistration(true);
		actor.setTarget(target);
		target.fullRestore();
		target.getStatus().stopHpMpRegeneration();
		check(GeoEngine.getInstance().canSeeTarget(actor, target), "058 encounter target is out of LOS");
		return target;
	}

	private static double awaitCast(Player actor, Skill skill) throws InterruptedException
	{
		final int castMillis = actor.calculateSkillCastTime(skill);
		final long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(castMillis + 2500L);
		double previousMp = actor.getCurrentMp();
		double debited = 0;
		while (actor.isCastingNow() && System.nanoTime() - deadline < 0)
		{
			// Keep passive recovery out of these isolated cast deltas even if status updates rearm the timer.
			actor.getStatus().stopHpMpRegeneration();
			final double currentMp = actor.getCurrentMp();
			debited += Math.max(0, previousMp - currentMp);
			previousMp = currentMp;
			Thread.sleep(5);
		}
		check(!actor.isCastingNow(), "058 native cast did not finish: skill=" + skill.getId() + " castMillis=" + castMillis
			+ " native=" + actor.observeNativeMagicUse(1));
		actor.getStatus().stopHpMpRegeneration();
		return debited + Math.max(0, previousMp - actor.getCurrentMp());
	}

	private static void reset(Player actor, Monster target)
	{
		actor.abortCast();
		actor.abortAttack();
		actor.getAI().setIntention(Intention.IDLE);
		actor.setAutoPlayingRegistration(false);
		target.deleteMe();
	}

	private static void check(boolean condition, String message)
	{
		if (!condition) { throw new AssertionError(message); }
	}
}
