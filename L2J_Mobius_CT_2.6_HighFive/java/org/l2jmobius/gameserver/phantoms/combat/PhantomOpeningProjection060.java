package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.function.Predicate;

import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.skill.BuffInfo;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.model.stats.Stat;
import org.l2jmobius.gameserver.model.zone.ZoneId;
import org.l2jmobius.gameserver.phantoms.combat.PhantomOpeningObservation060.ActionFact;
import org.l2jmobius.gameserver.phantoms.combat.PhantomOpeningObservation060.ActionState;
import org.l2jmobius.gameserver.phantoms.combat.PhantomOpeningObservation060.EffectState;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSoloOpening060.Context;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSoloOpening060.Pending;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSoloOpening060.Phase;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSoloUtility058.Support;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Action;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Channels;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Fixture;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Incoming;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Roll;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Shot;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionModel.SkillRef;

/** Native facts are read at the owned boundary. Catalog checks and exact key construction use values only. */
final class PhantomOpeningProjection060
{
	record Resources(double hp, double maximumHp, double recoverableHp, double mp, double maximumMp, double recoverableMp)
	{
		Resources(Player player)
		{
			this(player.getCurrentHp(), player.getMaxHp(), player.getMaxRecoverableHp(), player.getCurrentMp(),
				player.getMaxMp(), player.getMaxRecoverableMp());
		}
	}

	private record Position(int x, int y, int z, int heading) { }
	record Geometry(double distance, int actorReach, int npcReach, boolean outgoingContact, boolean incomingContact,
		boolean actorRear, boolean actorFront, boolean npcRear, boolean npcFront) { }
	record EffectRank(boolean actor, int skill, int rank) { }
	record Snapshot(int profession, int classIndex, int level, int npc, int npcLevel, PhantomCombatStockLoadout.Capture loadout,
		Resources actor, double enemyHp, double enemyMaxHp, double enemyMp, double enemyMaxMp, Geometry geometry,
		List<SkillRef> book, Channels channels, long ammo, int ammoId, boolean ammoEquipped, boolean ranged,
		Phase phase, Pending pending, Incoming incoming, List<Action> actions, List<EffectRank> effects, long pendingAttackEndNanos)
	{
		Snapshot
		{
			book = List.copyOf(book);
			actions = List.copyOf(actions);
			effects = List.copyOf(effects);
		}

		Snapshot withPending(Pending next)
		{
			return new Snapshot(profession, classIndex, level, npc, npcLevel, loadout, actor, enemyHp, enemyMaxHp,
				enemyMp, enemyMaxMp, geometry, book, channels, ammo, ammoId, ammoEquipped, ranged, phase, next, incoming,
				actions, effects, pendingAttackEndNanos);
		}
	}

	static Context project(PhantomCombatScenarioGenerator generator, Snapshot facts)
	{
		final var actor = generator.gradedActor(facts.profession(), facts.level(), facts.loadout().variant());
		final var ordered = facts.actions().stream().filter(action -> action.id() == 0
			|| generator.legalRank(actor, new SkillRef(action.id(), action.rank()))).sorted(Comparator.comparingInt(Action::id)).toList();
		final var book = facts.book().stream().sorted(Comparator.comparingInt(SkillRef::skillId)).toList();
		final String scene = PhantomCombatScenarioGenerator.digest(facts.loadout().equipment() + '/' + facts.classIndex() + '/'
			+ facts.npcLevel() + '/' + facts.enemyMaxHp() + '/' + facts.enemyMp() + '/' + facts.enemyMaxMp() + '/' + facts.geometry() + '/'
			+ book + '/' + facts.ammoId() + '/' + facts.ammoEquipped()
			+ (facts.effects().isEmpty() ? "" : "/fixed-effects/" + facts.effects()));
		final var resources = facts.actor();
		final var fixture = new Fixture(facts.profession(), facts.level(), facts.loadout().variant().itemId(), facts.npc(),
			generator.gradedFingerprint(), scene, resources.hp(), resources.maximumHp(), resources.recoverableHp(), resources.mp(),
			resources.recoverableMp(), facts.enemyHp(), facts.channels(), facts.ammo(), facts.ranged(), facts.incoming(), ordered);
		return new Context(fixture, resources.maximumMp(), facts.phase(), facts.pending());
	}

	static Snapshot capture(Player player, Monster npc, boolean normalAttack, Predicate<Skill> admitted, long deadline)
	{
		final boolean live = deadline != 0;
		final var target = npc.getNativeEvidenceTarget();
		final var owner = player.getNativeWorkOwner();
		final var held = player.getActiveWeaponInstance();
		final var weapon = player.getActiveWeaponItem();
		if (owner == null || owner.player() != player || !owner.isCurrent() || owner.sealed() || !owner.nativeObservationHealthy())
		{ throw refused("OWNER"); }
		checkDeadline(deadline);
		final var scene = PhantomOpeningObservation060.scene(player, npc);
		if (!scene.isEmpty()) { throw refused(scene.iterator().next().name()); }
		if (held == null || weapon == null) { throw refused("ACTOR_NO_WEAPON"); }
		final var npcSkills = PhantomOpeningObservation060.npcSkills(npc);
		if (!npcSkills.isEmpty())
		{
			throw refused(npcSkills.stream().anyMatch(PhantomOpeningObservation060.NpcSkill::readyNow)
				? "NPC_ACTIVE_SKILL_RESOURCES_READY" : "NPC_ACTIVE_SKILL_FUTURE_UNPROVEN");
		}
		final var effects = supportedEffects(player, npc);
		final var actorPosition = new Position(player.getX(), player.getY(), player.getZ(), player.getHeading());
		final var npcPosition = new Position(npc.getX(), npc.getY(), npc.getZ(), npc.getHeading());
		final var resources = new Resources(player);
		final double enemyHp = npc.getCurrentHp(), enemyMaxHp = npc.getMaxHp(), enemyMp = npc.getCurrentMp(), enemyMaxMp = npc.getMaxMp();
		final int profession = player.getActiveClass(), level = player.getLevel(), classIndex = player.getClassIndex();
		final long now = System.nanoTime();
		final long npcAttack = npc.getAttackEndTime();
		final var nativeHit = npc.observePendingNpcHit060(player, now);
		if (live && npcAttack - now > 0 && nativeHit == null) { throw refused("UNKNOWN_PENDING_NPC_HIT"); }
		final boolean engaged = npc.hasAI() && npc.getAI().getIntention() == Intention.ATTACK;
		final var attackers = npc.getAttackByList();
		final var hate = npc.getAggroList();
		final var pressure = player.getAttackByList();
		if (attackers.size() > 1 || !attackers.isEmpty() && !attackers.contains(player)
			|| hate.size() > 1 || !hate.isEmpty() && !hate.containsKey(player)
			|| pressure.size() > 1 || !pressure.isEmpty() && !pressure.contains(npc)
			|| engaged && npc.getAI().getAttackTarget() != player) { throw refused("OTHER_ATTACKER"); }
		final Phase phase = nativeHit != null ? Phase.PENDING_NPC_HIT : engaged ? Phase.BETWEEN_ACTIONS : Phase.OPENING;
		if (live)
		{
			final var geo = GeoEngine.getInstance();
			if (target.spawnGeneration() <= 0 || !player.isSpawned() || !npc.isSpawned() || player.getTarget() != npc)
			{ throw refused("NATIVE_TARGET_CHANGED_OR_UNSPAWNED"); }
			if (!npc.isTargetable() || !npc.isAutoAttackable(player) || player.isInvisible() || npc.isInvisible())
			{ throw refused("NATIVE_TARGET_NOT_ATTACKABLE"); }
			if (npc.isInsidePeaceZone(player) || player.isInsideZone(ZoneId.WATER) || npc.isInsideZone(ZoneId.WATER))
			{ throw refused("NATIVE_ZONE"); }
			if (!npc.isInSurroundingRegion(player)) { throw refused("NATIVE_REGION"); }
			if (!geo.hasGeo(actorPosition.x(), actorPosition.y()) || !geo.hasGeo(npcPosition.x(), npcPosition.y()))
			{ throw refused("NATIVE_GEODATA_MISSING"); }
			if (!geo.canSeeTarget(player, npc) || !geo.canSeeTarget(npc, player)) { throw refused("NATIVE_LINE_OF_SIGHT"); }
		}
		checkDeadline(deadline);
		final var loadout = loadout(player);
		if (!loadout.modeled()) { throw refused(loadout.status()); }
		final var stock = PhantomPaidCombatProjection.stockOffers(weapon, false, new EnumMap<>(DirectShot.class));
		final var regime = PhantomReserveShots055.capture(player, held, weapon, owner, stock, _ -> true);
		final int flags = PlayerNativeEvidence.directShotFlags(held);
		final var channels = channels(player, regime, stock, flags, owner.requiresOffensiveShots());
		final var ammo = PhantomDirectCombat057.ammo(player, weapon);
		checkDeadline(deadline);
		final var skills = player.getSkills();
		if (skills.size() > 128) { throw refused("INVENTORY_CAP"); }
		final var book = new ArrayList<SkillRef>(skills.size());
		final var actions = new ArrayList<Action>(8);
		if (normalAttack && PhantomDirectCombat057.basicRefusal(player, npc, weapon, ammo) == null)
		{
			actions.add(direct(player, npc, null, channels));
		}
		for (var skill : skills.values())
		{
			checkDeadline(deadline);
			book.add(new SkillRef(skill.getId(), skill.getLevel()));
			if (!skill.isActive() || player.isSkillDisabled(skill) || !admitted.test(skill)
				|| skill != SkillData.getInstance().getSkill(skill.getId(), skill.getLevel())) { continue; }
			final var kind = PhantomSoloUtility058.inspect(skill);
			if (directOnly(skill, kind) && PhantomDirectCombat057.skillReady(player, npc, skill)
				&& !PhantomDirectCombat057.randomSkillReuse(player, skill))
			{
				actions.add(direct(player, npc, skill, channels));
			}
			else if (kind.supported() && utilityApplicable(player, skill, kind)
				&& PhantomUtilityProjection058.ready(player, npc, skill, kind) && !PhantomDirectCombat057.randomSkillReuse(player, skill))
			{
				final var action = PhantomUtilityProjection058.skill(player, npc, skill, kind);
				if (action != null) { actions.add(action); }
			}
			if (actions.size() > 16) { throw refused("ACTION_COUNT"); }
		}
		if (actions.size() < 2)
		{
			final String reason = PhantomOpeningObservation060.alternativeRefusal(inspectActions(player, npc, normalAttack, admitted, deadline));
			throw refused(reason == null ? "ALTERNATIVES_PROJECTION_UNPROVEN" : reason);
		}
		if (!effects.isEmpty() && actions.stream().anyMatch(action -> action.kind() != Support.DIRECT_DAMAGE))
		{ throw refused("ACTIVE_EFFECT_INTERACTION_UNPROVEN"); }
		final int collision = player.getTemplate().getCollisionRadius() + npc.getTemplate().getCollisionRadius();
		final int npcReach = npc.getPhysicalAttackRange() + collision;
		final double distance = player.calculateDistance3D(npc);
		final boolean contact = npc.isInsideRadius2D(player, npcReach);
		if (live && !contact && (npc.isMovementDisabled() || npcPosition.z() != actorPosition.z()
			|| !GeoEngine.getInstance().canMoveToTarget(npcPosition.x(), npcPosition.y(), npcPosition.z(), actorPosition.x(),
				actorPosition.y(), actorPosition.z(), npc.getInstanceId()))) { throw refused("NPC_APPROACH_UNPROVEN"); }
		final var geometry = new Geometry(distance, player.getPhysicalAttackRange() + collision, npcReach,
			PhantomDirectCombat057.attackRange(player, npc), contact, player.isBehind(npc), player.isInFrontOf(npc), npc.isBehind(player), npc.isInFrontOf(player));
		final var incoming = incoming(player, npc, live, npcReach, distance, contact);
		checkDeadline(deadline);
		final var currentHit = nativeHit == null ? null : npc.observePendingNpcHit060(player, System.nanoTime());
		if (owner != player.getNativeWorkOwner() || !owner.isCurrent() || owner.sealed() || held != player.getActiveWeaponInstance()
			|| profession != player.getActiveClass() || classIndex != player.getClassIndex() || level != player.getLevel()
			|| !target.equals(npc.getNativeEvidenceTarget()) || live && player.getTarget() != npc || npcAttack != npc.getAttackEndTime()
			|| nativeHit != null && (currentHit == null || currentHit.attackEndNanos() != nativeHit.attackEndNanos())
			|| !actorPosition.equals(new Position(player.getX(), player.getY(), player.getZ(), player.getHeading()))
			|| !npcPosition.equals(new Position(npc.getX(), npc.getY(), npc.getZ(), npc.getHeading()))
			|| !resources.equals(new Resources(player)) || enemyHp != npc.getCurrentHp() || enemyMp != npc.getCurrentMp()
			|| player.isMoving() || player.isAttackingOrCastingNow() || npc.isMoving() || npc.isCastingNow()
			|| !effects.equals(supportedEffects(player, npc))
			|| book.size() != skills.size() || !loadout.equals(loadout(player))
			|| book.stream().anyMatch(rank -> { final var known = player.getKnownSkill(rank.skillId()); return known == null || known.getLevel() != rank.skillLevel(); })
			|| !shotCurrent(player, regime, flags, channels.prepare()) || !ammo.equals(PhantomDirectCombat057.ammo(player, weapon)))
		{ throw refused("CHANGED"); }
		checkDeadline(deadline);
		final Pending pending = currentHit == null ? null : new Pending(currentHit.remainingNanos(), currentHit.reserved());
		return new Snapshot(profession, classIndex, level, npc.getId(), npc.getLevel(), loadout,
			resources, enemyHp, enemyMaxHp, enemyMp, enemyMaxMp, geometry, book, channels, ammo.count(), ammo.item(), ammo.equipped(),
			weapon.isRange(), phase, pending, incoming, actions, effects, currentHit == null ? 0 : currentHit.attackEndNanos());
	}

	static List<ActionFact> inspectActions(Player actor, Monster npc, boolean normalAttack, Predicate<Skill> admitted)
	{
		return inspectActions(actor, npc, normalAttack, admitted, 0);
	}

	static List<ActionFact> inspectActions(Player actor, Monster npc, boolean normalAttack, Predicate<Skill> admitted, long deadline)
	{
		final var result = new ArrayList<ActionFact>();
		final var weapon = actor.getActiveWeaponItem();
		final String basic = weapon == null ? "NO_WEAPON" : PhantomDirectCombat057.basicRefusal(actor, npc, weapon,
			PhantomDirectCombat057.ammo(actor, weapon));
		final var basicState = basic == null ? ActionState.READY : switch (basic)
		{
			case "BASIC_OUTSIDE_RANGE" -> ActionState.OUT_OF_RANGE;
			case "RANGED_REUSE_ACTIVE" -> ActionState.REUSE;
			case "RANGED_INSUFFICIENT_MP" -> ActionState.RESOURCE;
			case "UNSUPPORTED_BASIC_WEAPON", "RANDOM_RANGED_MP_DISCOUNT" -> ActionState.UNMODELED;
			default -> ActionState.NATIVE_CONDITION;
		};
		result.add(new ActionFact(0, 0, normalAttack, basicState));
		for (var skill : actor.getSkills().values())
		{
			if (!skill.isActive()) { continue; }
			if (deadline != 0 && System.nanoTime() - deadline >= 0)
			{
				result.add(new ActionFact(skill.getId(), skill.getLevel(), false, ActionState.UNINSPECTED));
			}
			else
			{
				final Support kind = PhantomSoloUtility058.inspect(skill);
				result.add(new ActionFact(skill.getId(), skill.getLevel(), admitted.test(skill), actionState(actor, npc, skill, kind)));
			}
			if (result.size() == 64) { break; }
		}
		result.sort(Comparator.comparingInt(ActionFact::skill));
		return List.copyOf(result);
	}

	private static ActionState actionState(Player player, Monster npc, Skill skill, Support kind)
	{
		if (kind.supported() && !utilityApplicable(player, skill, kind)) { return ActionState.INAPPLICABLE; }
		if (player.isSkillDisabled(skill)) { return ActionState.REUSE; }
		if (player.getCurrentMp() < player.getStat().getMpInitialConsume(skill) + player.getStat().getMpConsume(skill)
			|| player.getCurrentHp() <= skill.getHpConsume()) { return ActionState.RESOURCE; }
		if (skill.getTargetType() == TargetType.ONE && !PhantomDirectCombat057.skillRange(player, npc, skill))
		{ return ActionState.OUT_OF_RANGE; }
		if (skill != SkillData.getInstance().getSkill(skill.getId(), skill.getLevel())
			|| PhantomDirectCombat057.randomSkillReuse(player, skill)) { return ActionState.UNMODELED; }
		if (directOnly(skill, kind))
		{ return PhantomDirectCombat057.skillReady(player, npc, skill) ? ActionState.READY : ActionState.NATIVE_CONDITION; }
		if (kind.supported())
		{ return PhantomUtilityProjection058.ready(player, npc, skill, kind) ? ActionState.READY : ActionState.NATIVE_CONDITION; }
		return ActionState.UNMODELED;
	}

	private static boolean utilityApplicable(Player player, Skill skill, Support kind)
	{
		return (kind != Support.HEAL || player.getCurrentHp() < player.getMaxRecoverableHp())
			&& (kind != Support.MANA_RECOVERY || player.getCurrentMp() < player.getMaxRecoverableMp())
			&& (!kind.self() || !skill.isContinuous() || !player.isAffectedBySkill(skill.getId()));
	}

	private static List<EffectRank> supportedEffects(Player actor, Monster npc)
	{
		final var effects = new ArrayList<EffectRank>();
		for (var creature : List.of(actor, npc))
		{
			for (var effect : creature.getEffectList().getEffects())
			{
				if (!effect.isInUse()) { continue; }
				final var state = effectState(effect);
				if (state != EffectState.FIXED_STATS && state != EffectState.DEATH_ONLY)
				{
					throw refused((creature == actor ? "ACTOR_EFFECT_" : "NPC_EFFECT_") + state.name());
				}
				effects.add(new EffectRank(creature == actor, effect.getSkill().getId(), effect.getSkill().getLevel()));
				if (effects.size() > 16) { throw refused("ACTIVE_EFFECT_COUNT"); }
			}
		}
		effects.sort(Comparator.comparing(EffectRank::actor).thenComparingInt(EffectRank::skill).thenComparingInt(EffectRank::rank));
		return List.copyOf(effects);
	}

	static EffectState effectState(BuffInfo info)
	{
		final Skill skill = info.getSkill();
		final var expected = switch (skill.getId())
		{
			case 91 -> Stat.POWER_DEFENCE;
			case 2280 -> Stat.POWER_ATTACK;
			case 2281 -> Stat.MAGIC_ATTACK;
			case 2282 -> Stat.POWER_ATTACK_SPEED;
			case 2283 -> Stat.MAGIC_ATTACK_SPEED;
			case 2284 -> Stat.CRITICAL_RATE;
			case 2285 -> Stat.MOVE_SPEED;
			case 2514 -> Stat.CRITICAL_DAMAGE;
			default -> null;
		};
		if ((expected == null && skill.getId() != 1323) || skill != SkillData.getInstance().getSkill(skill.getId(), skill.getLevel())
			|| !skill.isContinuous() || skill.isToggle() || skill.isDebuff() || info.getMirrorSource() != null
			|| info.getEffects().size() != 1)
		{ return EffectState.UNMODELED; }
		final var effect = info.getEffects().getFirst();
		final var functions = effect.getFuncTemplates();
		if (effect.getTicks() != 0 || effect.hasAttachCondition()) { return EffectState.UNMODELED; }
		if (expected == null && !effect.getClass().getSimpleName().equals("NoblesseBless")) { return EffectState.UNMODELED; }
		if (expected != null && (!effect.getClass().getSimpleName().equals("Buff") || functions == null || functions.isEmpty()
			|| functions.stream().anyMatch(fn -> fn.getStat() != expected || fn.getAttachCondition() != null || fn.getApplyCondition() != null)))
		{ return EffectState.UNMODELED; }
		// getTime rounds remaining time up to seconds. The admitted modifiers must survive the whole simulated fight.
		if ((info.getTime() - 1L) * 1000 <= PhantomUtilityRollout058.MAX_MILLIS) { return EffectState.EXPIRES; }
		return expected == null ? EffectState.DEATH_ONLY : EffectState.FIXED_STATS;
	}

	private static PhantomCombatStockLoadout.Capture loadout(Player player)
	{
		final var gear = PhantomCombatStockLoadout.capture(player, true);
		return gear.modeled() ? gear : PhantomDirectCombat057.loadout(player);
	}

	private static boolean directOnly(Skill skill, Support kind)
	{
		if (kind == Support.DIRECT_DAMAGE) { return true; }
		if (kind != Support.CONDITIONAL_CAST || !PhantomTacticalDecision.hasSupportedProjection(skill)) { return false; }
		final var components = PhantomSkillInventory.composition(skill).components();
		if (components.size() != 1 || components.getFirst().conditional() || components.getFirst().ticks() != 0) { return false; }
		return components.getFirst().handler().equals(skill.isMagic() ? "MagicalDamage" : "PhysicalDamage");
	}

	private static Channels channels(Player player, PhantomReserveShots055.Regime regime,
		java.util.Map<DirectShot, PhantomPaidCombatProjection.Reserve> stock, int flags, boolean prepares)
	{
		if (regime != null)
		{
			return new Channels(PhantomUtilityProjection058.shot(regime.physical()), PhantomUtilityProjection058.shot(regime.magic()), regime.prepares());
		}
		if (flags != 0 || !player.getAutoSoulShot().isEmpty() || prepares && stock.values().stream()
			.anyMatch(offer -> player.getInventory().getInventoryItemCount(offer.item(), -1) > 0)) { throw refused("SHOT_CHANNEL"); }
		return new Channels(Shot.NONE, Shot.NONE, prepares);
	}

	private static boolean shotCurrent(Player player, PhantomReserveShots055.Regime regime, int flags, boolean prepare)
	{
		return player.getNativeWorkOwner().requiresOffensiveShots() == prepare
			&& flags == PlayerNativeEvidence.directShotFlags(player.getActiveWeaponInstance())
			&& (regime == null ? player.getAutoSoulShot().isEmpty() : PhantomReserveShots055.matches(player, regime.physical(), regime.physical().state())
				&& PhantomReserveShots055.matches(player, regime.magic(), regime.magic().state()));
	}

	private static Incoming incoming(Player actor, Monster npc, boolean live, int reach, double distance, boolean contact)
	{
		final int gap = contact ? 0 : Math.max(0, (int) Math.ceil(distance) - reach);
		final int approach = gap == 0 ? 0 : (int) (gap * 1000L / Math.max(1, npc.getRunSpeed()));
		final int interval = Math.max(1, npc.calculateTimeBetweenAttacks());
		final int spread = (int) npc.calcStat(Stat.RANDOM_DAMAGE, 0);
		if (spread < 0 || spread >= 100) { throw refused("NPC_WEAPON_SPREAD"); }
		final double shield = Formulas.trainingShieldRate(npc, actor);
		return new Incoming(approach, interval / 2, interval,
			live ? Formulas.physicalHitChance(npc, actor) : Formulas.physicalHitChance(npc, actor, false),
			Formulas.physicalCriticalRate(npc, actor), PhantomUtilityProjection058.swing(npc, actor, npc.getPAtk(actor), actor.getPDef(npc), shield > 0),
			spread, PlayerConfig.RANDOMIZE_AUTO_ATTACK_DAMAGE, shield, PlayerConfig.ALT_PERFECT_SHLD_BLOCK, false);
	}

	private static Action direct(Player player, Monster npc, Skill skill, Channels channels)
	{
		final boolean basic = skill == null, magic = !basic && skill.isMagic();
		final var weapon = player.getActiveWeaponItem();
		final int swing = basic ? player.calculateTimeBetweenAttacks() : 0;
		final var rolls = new ArrayList<Roll>(4);
		final int basicCast = weapon.isRange() ? swing : swing / 2;
		for (DirectShot shot : DirectShot.values())
		{
			if (shot != DirectShot.NONE && shot != channels.physical().mode() && shot != channels.magic().mode())
			{
				rolls.add(rolls.getFirst());
				continue;
			}
			final int cast = basic ? basicCast : PhantomUtilityProjection058.cast(player, skill, magic && shot != DirectShot.NONE);
			var impact = PhantomDirectCombat057.impactRolls(player, npc, skill, shot);
			if (impact == null) { impact = PhantomUtilityProjection058.physicalRoll(player, npc, skill, shot == DirectShot.SS); }
			rolls.add(new Roll(impact.nominal(0), impact.nominal(1), magic ? impact.nominal(2) : 0,
				magic ? impact.nominal(3) : 0, cast, 0, 0, impact));
		}
		final double critical = basic ? Formulas.physicalCriticalRate(player, npc) : magic ? player.getMCriticalHit(npc, skill)
			: skill.getBaseCritRate() > 0 ? Formulas.physicalCriticalRate(player, npc, skill) : 0;
		return new Action(basic ? 0 : skill.getId(), basic ? 0 : skill.getLevel(), Support.DIRECT_DAMAGE, basic ? 0 : skill.getReuseHashCode(),
			basic ? PhantomDirectCombat057.attackReuse(player, weapon, swing) : PhantomDirectCombat057.skillReuse(player, skill),
			basic ? weapon.isRange() ? PhantomDirectCombat057.rangedMp(player, weapon) : 0 : player.getStat().getMpInitialConsume(skill),
			basic ? 0 : player.getStat().getMpConsume(skill), 0, basic ? Formulas.physicalHitChance(player, npc) : 999, critical,
			magic && PlayerConfig.ALT_GAME_MAGICFAILURES ? Formulas.magicSuccessRate(player, npc, skill) : 100,
			magic, npc.getLevel() - player.getLevel() <= 9,
			basic || magic || skill.isDebuff() ? 0 : npc.calcStat(Stat.P_SKILL_EVASION, 0, null, skill),
			magic ? DirectShot.SPS : DirectShot.SS, 0, 0, 1, null, rolls);
	}

	private static void checkDeadline(long deadline)
	{
		if (deadline != 0 && System.nanoTime() - deadline >= 0) { throw refused("DEADLINE"); }
	}

	private static IllegalArgumentException refused(String reason) { return new IllegalArgumentException(reason); }

	private PhantomOpeningProjection060() { }
}
