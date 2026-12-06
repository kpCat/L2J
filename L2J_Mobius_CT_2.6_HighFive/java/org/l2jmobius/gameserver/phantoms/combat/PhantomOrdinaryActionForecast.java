package org.l2jmobius.gameserver.phantoms.combat;

import java.util.EnumMap;

import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.CastIdentity;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DamageReceipt;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.Target;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.model.stats.Stat;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Acquisition;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Context;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Effects;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Source;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledgeStore.Query;
import org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatAdvisor.ActionEvent;

/** Read-only stock forecast and settlement fence for one action of an already owned fight. */
final class PhantomOrdinaryActionForecast
{
	private static final String PROPERTY = "phantom.combat.knowledgeV2.ordinaryActions";

	record Projection(PlayerNativeWork.Owner owner, Target target, Item weapon, Skill skill, Query query, DirectShot shot,
		PhantomReserveShots055.Regime reserve, PhantomDirectCombat057.Ammo ammunition, int shotFlags, String equipment,
		double hp, double mp, double stock, double critical, double hitChance, double criticalChance,
		double fullMagicChance, double halfMagicChance, double halfMagic, double resistedMagic,
		double castSeconds, double reuseSeconds, double mpCost, double itemPrice, PhantomNativeCombatAdvisor advisor,
		PhantomNativeCombatAdvisor.ActionForecast forecast)
	{
		boolean identity(Player player, Monster monster)
		{
			return player.getNativeWorkOwner() == owner && owner.isCurrent() && !owner.sealed() && owner.nativeObservationHealthy()
				&& player.getTarget() == monster && target.equals(monster.getNativeEvidenceTarget())
				&& player.getActiveWeaponInstance() == weapon && player.getActiveClass() == query.context().classId()
				&& player.getLevel() == query.context().observedLevel()
				&& (skill == null || player.getKnownSkill(skill.getId()) == skill);
		}

		boolean dispatchCurrent(Player player, Monster monster)
		{
			final Weapon template = weapon.getWeaponItem();
			final var ammo = skill == null ? PhantomDirectCombat057.ammo(player, template) : null;
			return mechanicsCurrent(player, monster) && player.getCurrentMp() >= mpCost
				&& mpCost == currentMpCost(player, template, skill)
				&& pendingRiskAcceptable(player, monster, (int) Math.round(castSeconds * 1000))
				&& (forecast.generation() == null || advisor.current(forecast.generation(), System.nanoTime()))
				&& (skill == null ? player.getAutoUseSettings().getAutoActions().contains(2)
					&& ammunition.equals(ammo) && PhantomDirectCombat057.basicRefusal(player, monster, template, ammo) == null
					: PhantomDirectCombat057.skillReady(player, monster, skill))
				&& (reserve == null ? player.getAutoSoulShot().isEmpty() && PlayerNativeEvidence.directShotFlags(weapon) == shotFlags
					: matches(player, used().state(), other().state()));
		}

		boolean comparisonCurrent(Player player, Monster monster)
		{
			return hp == monster.getCurrentHp() && mp == player.getCurrentMp() && dispatchCurrent(player, monster);
		}

		boolean mechanicsCurrent(Player player, Monster monster)
		{
			if (!identity(player, monster) || PhantomTacticalDecision.advisorEncounter(player, monster, true) != null
				|| player.isSitting() || player.isMounted() || player.isInStoreMode() || player.getAttackElement() >= 0
				|| monster.calcStat(Stat.REFLECT_DAMAGE_PERCENT, 0, player, skill) != 0)
			{ return false; }
			final var gear = PhantomDirectCombat057.loadout(player);
			final var template = weapon.getWeaponItem();
			return gear.modeled() && equipment.equals(gear.equipment())
				&& GeoEngine.getInstance().canSeeTarget(player, monster)
				&& (skill == null ? Formulas.physicalHitChance(player, monster) == query.context().situation()
					: PhantomDirectCombat057.skillRange(player, monster, skill))
				&& stock == damage(player, monster, template, skill, shot, false)
				&& critical == damage(player, monster, template, skill, shot, true);
		}

		double expectedEffect()
		{
			final double correction = forecast.damage() / stock;
			final double full = Math.min(hp, forecast.damage()) * (1 - criticalChance)
				+ Math.min(hp, critical * correction) * criticalChance;
			return fullMagicChance * full + halfMagicChance * Math.min(hp, halfMagic)
				+ (1 - fullMagicChance - halfMagicChance) * Math.min(hp, resistedMagic);
		}

		boolean launch(Player player, Monster monster, boolean charged, Item ammo)
		{
			return skill == null && mechanicsCurrent(player, monster) && charged == (shot == DirectShot.SS)
				&& ammo == ammunition.stack() && player.getCurrentMp() == mp - mpCost
				&& (reserve == null ? PlayerNativeEvidence.directShotFlags(weapon) == 0
					: matches(player, launchState(), other().state()));
		}

		boolean basicSettled(Player player, Monster monster, boolean miss)
		{
			final var state = launchState();
			return mechanicsCurrent(player, monster) && (reserve == null ? PlayerNativeEvidence.directShotFlags(weapon) == 0
				: matches(player, state == null ? null : state.afterBasic(!miss), other().state()));
		}

		PhantomReserveShots055.Stock used() { return isMagic() ? reserve.magic() : reserve.physical(); }
		PhantomReserveShots055.Stock other() { return isMagic() ? reserve.physical() : reserve.magic(); }
		boolean isMagic() { return skill != null && skill.isMagic(); }

		PhantomReserveShots055.Channel launchState()
		{
			return reserve == null || used().state() == null ? null : used().state().prepare(reserve.prepares());
		}

		boolean matches(Player player, PhantomReserveShots055.Channel own, PhantomReserveShots055.Channel otherState)
		{
			final int auto = (own != null && own.auto() ? 1 : 0) + (otherState != null && otherState.auto() ? 1 : 0);
			return player.getAutoSoulShot().size() == auto && owner.requiresOffensiveShots() == reserve.prepares()
				&& PlayerNativeEvidence.directShotFlags(weapon) == (PhantomReserveShots055.flag(used(), own) | PhantomReserveShots055.flag(other(), otherState))
				&& PhantomReserveShots055.matches(player, used(), own) && PhantomReserveShots055.matches(player, other(), otherState);
		}
	}

	static final class CastSettlement
	{
		private final Projection _forecast;
		private final Player _actor;
		private final Monster _target;
		private final CastIdentity _cast;
		private final PhantomReserveShots055.Channel _launch;
		private final PhantomReserveShots055.Channel _impact;
		private boolean _launched;
		private double _impactHp;
		private double _resistedMaximum;

		CastSettlement(Projection forecast, Player actor, Monster target, CastIdentity cast)
		{
			_forecast = forecast;
			_actor = actor;
			_target = target;
			_cast = cast;
			_launch = forecast.launchState();
			_impact = _launch == null ? null : _launch.beforeSkillImpact();
		}

		void launched()
		{
			_launched = _forecast.identity(_actor, _target) && shots(_launch);
			if (_launched) { _forecast.advisor().action(ActionEvent.DISPATCHED); }
		}

		boolean impact()
		{
			final double initial = _actor.getStat().getMpInitialConsume(_forecast.skill());
			if (!_launched || !_forecast.mechanicsCurrent(_actor, _target) || !_cast.paidMp(initial, _forecast.mpCost() - initial)
				|| !shots(_impact))
			{ return false; }
			if (_forecast.isMagic() && PlayerConfig.ALT_GAME_MAGICFAILURES
				&& Formulas.magicSuccessRate(_actor, _target, _forecast.skill()) < 100)
			{
				final var rolls = PhantomDirectCombat057.impactRolls(_actor, _target, _forecast.skill(), _forecast.shot());
				final double maximum = rolls.draws() == 0 ? 1 : 1 + rolls.spread() / 100.0;
				_resistedMaximum = rolls.outcomes().get(3).damage(maximum, 1);
				if (_target.getLevel() - _actor.getLevel() <= 9)
				{ _resistedMaximum = Math.max(_resistedMaximum, rolls.outcomes().get(2).damage(maximum, 1)); }
			}
			_impactHp = _target.getCurrentHp();
			return _impactHp > 0;
		}

		void finished(PhantomCombatExperience memory, boolean timed)
		{
			final var after = _impact == null ? null : _impact.afterSkillImpact().finishSkill(timed);
			final DamageReceipt receipt = _forecast.owner().evidence().lastDamage();
			if (receipt == null || !receipt.target().equals(_forecast.target()) || receipt.skill() == null
				|| receipt.skill().cast() != _cast) { return; }
			final boolean verified = _impactHp > receipt.hp() && receipt.hp() > _resistedMaximum && receipt.skill().actualShot() == _forecast.shot()
				&& _forecast.identity(_actor, _target) && !_target.isAlikeDead() && shots(after);
			if (!verified) { _forecast.advisor().action(ActionEvent.REFUSED); }
			memory.finishOrdinaryCast(receipt, verified ? _forecast : null);
		}

		private boolean shots(PhantomReserveShots055.Channel expected)
		{
			return _forecast.reserve() == null ? PlayerNativeEvidence.directShotFlags(_forecast.weapon()) == 0
				: _forecast.matches(_actor, expected, _forecast.other().state());
		}
	}

	static boolean enabled() { return Boolean.getBoolean(PROPERTY); }

	static Projection capture(Player player, Monster target, Skill skill, long definition, long deadline, PhantomNativeCombatAdvisor advisor)
	{
		if (System.nanoTime() - deadline >= 0 || player.isAttackingOrCastingNow() || player.isCastingSimultaneouslyNow()
			|| player.isMoving() || player.getQueuedSkill() != null || player.getTarget() != target || player.isAttackDisabled()
			|| player.isSitting() || player.isMounted() || player.isInStoreMode() || player.getAttackElement() >= 0
			|| target.isAlikeDead() || target.isCastingNow())
		{ return null; }
		final var owner = player.getNativeWorkOwner();
		final var weapon = player.getActiveWeaponInstance();
		final var template = player.getActiveWeaponItem();
		if (owner == null || owner.evidence() == null || weapon == null || template == null || weapon.getTemplate() != template
			|| target.calcStat(Stat.REFLECT_DAMAGE_PERCENT, 0, player, skill) != 0)
		{ return null; }
		final boolean basic = skill == null, magic = !basic && skill.isMagic();
		final var gear = PhantomDirectCombat057.loadout(player);
		final var ammo = basic ? PhantomDirectCombat057.ammo(player, template) : null;
		if (!gear.modeled() || (basic ? PhantomDirectCombat057.basicRefusal(player, target, template, ammo) != null
			: !PhantomDirectCombat057.skillReady(player, target, skill)))
		{ return null; }
		final int flags = PlayerNativeEvidence.directShotFlags(weapon);
		final var offers = PhantomPaidCombatProjection.stockOffers(template, false, new EnumMap<>(DirectShot.class));
		final var reserve = PhantomReserveShots055.capture(player, weapon, template, owner, offers, _ -> true);
		if (reserve == null && (flags != 0 || !player.getAutoSoulShot().isEmpty() || owner.requiresOffensiveShots())) { return null; }
		final var channel = reserve == null ? null : magic ? reserve.magic() : reserve.physical();
		var launch = channel == null || channel.state() == null ? null : channel.state().prepare(reserve.prepares());
		if (launch != null && !basic) { launch = launch.beforeSkillImpact(); }
		final DirectShot shot = launch == null || !launch.charged() ? DirectShot.NONE : channel.mode();
		final double stock = damage(player, target, template, skill, shot, false);
		final double critical = damage(player, target, template, skill, shot, true);
		if (!(stock > 0) || !(critical > 0) || !Double.isFinite(stock) || !Double.isFinite(critical)
			|| System.nanoTime() - deadline >= 0)
		{ return null; }
		final int hit = basic ? Formulas.physicalHitChance(player, target) : 999;
		final double criticalRate = basic ? Formulas.physicalCriticalRate(player, target) : magic ? player.getMCriticalHit(target, skill)
			: skill.getBaseCritRate() <= 0 ? 0 : Formulas.physicalCriticalRate(player, target, skill);
		final double landed = magic ? 1 : basic ? (hit + 1) / 1000.0
			: 1 - Math.clamp(target.calcStat(Stat.P_SKILL_EVASION, 0, null, skill) / 100, 0, 1);
		final double success = magic && PlayerConfig.ALT_GAME_MAGICFAILURES
			? Math.clamp(Formulas.magicSuccessRate(player, target, skill) / 100.0, 0, 1) : 1;
		final double halfChance = magic && target.getLevel() - player.getLevel() <= 9 ? (1 - success) * success : 0;
		final double half = halfChance == 0 ? 0 : Formulas.calcTrainingMagicDamage(player, target, skill,
			shot == DirectShot.SPS, shot == DirectShot.BSS, false, 1);
		final double resisted = success == 1 ? 0 : Formulas.calcTrainingMagicDamage(player, target, skill,
			shot == DirectShot.SPS, shot == DirectShot.BSS, false, 2);
		final int ammoId = ammo == null ? 0 : ammo.item();
		final int paidId = shot == DirectShot.NONE ? 0 : channel.itemId();
		final int paidCost = shot == DirectShot.NONE ? 0 : channel.cost();
		final var context = new Context(PhantomCombatKnowledge.ORDINARY_ACTION_ROUTE, player.getActiveClass(), player.getLevel(),
			weapon.getId(), target.getId(), ammoId, paidId, hit, Effects.observed(0, 0, 0, 0, 0,
				player.getPAtk(target), magic ? player.getMAtk(target, skill) : 0, target.getPDef(player), target.getMDef(player, skill),
				player.getMoveSpeed(), player.getPAtkSpd(), player.getMAtkSpd(), paidCost),
			null, 0, player.getLevel(), gear.equipment().hashCode(), Acquisition.OTHER_NATIVE);
		final var descriptor = basic ? PhantomCombatKnowledge.Skill.basicAttack(PhantomCombatKnowledge.basicActionDefinition(weapon.getId(), shot))
			: new PhantomCombatKnowledge.Skill(skill.getId(), skill.getLevel(), definition);
		final var query = new Query(Source.NATIVE, 0, descriptor, context, PhantomCombatKnowledge.normalizedShotKey(shot));
		final var forecast = advisor.actionForecast(query, stock, System.currentTimeMillis(), System.nanoTime());
		final int swing = basic ? player.calculateTimeBetweenAttacks() : 0;
		final int cast = basic ? template.isRange() ? swing : swing / 2 : PhantomUtilityProjection058.cast(player, skill, magic && shot != DirectShot.NONE);
		if (!pendingRiskAcceptable(player, target, cast)) { return null; }
		final int reuse = basic ? PhantomDirectCombat057.attackReuse(player, template, swing) : PhantomDirectCombat057.skillReuse(player, skill);
		final double mp = currentMpCost(player, template, skill);
		final double itemPrice = Math.min(0.25, paidCost * 0.025 + (ammoId == 0 ? 0 : 0.025));
		return new Projection(owner, target.getNativeEvidenceTarget(), weapon, skill, query, shot, reserve, ammo, flags, gear.equipment(),
			target.getCurrentHp(), player.getCurrentMp(), stock, critical, landed, Math.clamp(criticalRate / 1000, 0, 1),
			success, halfChance, half, resisted,
			Math.max(1, cast) / 1000.0, Math.max(1, reuse) / 1000.0, mp, itemPrice, advisor, forecast);
	}

	private static double currentMpCost(Player player, Weapon weapon, Skill skill)
	{
		return skill == null ? weapon.isRange() ? PhantomDirectCombat057.rangedMp(player, weapon) : 0
			: player.getStat().getMpInitialConsume(skill) + player.getStat().getMpConsume(skill);
	}

	private static boolean pendingRiskAcceptable(Player player, Monster target, int castMillis)
	{
		if (!target.isAttackingNow() || target.getTarget() != player) { return true; }
		final var pending = target.observePendingNpcHit060(player, System.nanoTime());
		if (pending == null) { return false; }
		if (pending.remainingNanos() > java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(castMillis)) { return true; }
		final var swing = pending.reserved();
		final double maximum = 1 + swing.spread() / 100d;
		return player.getCurrentHp() > swing.swing().resolve(true, 0, maximum, swing.doubleSpread() ? maximum : 1);
	}

	static double damage(Player player, Monster target, Weapon weapon, Skill skill, DirectShot shot, boolean critical)
	{
		if (skill != null && skill.isMagic())
		{
			return Formulas.calcTrainingMagicDamage(player, target, skill, shot == DirectShot.SPS, shot == DirectShot.BSS, critical, 0);
		}
		final double raw = Formulas.calcTrainingPhysicalDamage(player, target, skill, critical, shot == DirectShot.SS);
		return skill == null ? PhantomDirectCombat057.ordinaryDamage(weapon, player, target, raw) : raw;
	}

	private PhantomOrdinaryActionForecast() { }
}
