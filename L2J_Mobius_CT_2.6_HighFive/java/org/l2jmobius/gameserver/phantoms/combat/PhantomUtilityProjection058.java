package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Stream;

import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.config.custom.ClassBalanceConfig;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.effects.AbstractEffect;
import org.l2jmobius.gameserver.model.item.enums.ShotType;
import org.l2jmobius.gameserver.model.item.type.CrystalType;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.model.stats.Calculator;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.model.stats.Stat;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSoloUtility058.Support;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Action;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Channels;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Fixture;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Incoming;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Roll;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Shot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Swing;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionModel.SkillRef;

/** Reads the same stock definitions from a private fixture or the current ordinary encounter. */
final class PhantomUtilityProjection058
{
	private PhantomUtilityProjection058() { }

	static Fixture capture(PhantomCombatScenarioGenerator generator, Player player, Monster npc, long deadline)
	{
		return capture(generator, player, npc, deadline, null);
	}

	/** Uses the same 060 fact reader and projector with an isolated stock actor. */
	static PhantomSoloOpening060.Context captureOpening060(PhantomCombatScenarioGenerator generator, Player player, Monster npc,
		boolean normalAttack, Predicate<Skill> admitted)
	{
		return PhantomOpeningProjection060.project(generator, PhantomOpeningProjection060.capture(player, npc, normalAttack, admitted, 0));
	}

	static PhantomMechanicalContext059.Capture capture059(PhantomCombatScenarioGenerator generator, Player player, Monster npc, long deadline)
	{
		return capture059(generator, player, npc, deadline, _ -> true);
	}

	static PhantomMechanicalContext059.Capture capture059(PhantomCombatScenarioGenerator generator, Player player, Monster npc, long deadline,
		Predicate<Fixture> needMechanical)
	{
		final var mechanics = new PhantomMechanicalContext059.Probe(player, npc, needMechanical);
		final var exact = capture(generator, player, npc, deadline, mechanics);
		return mechanics.result(exact);
	}

	private static Fixture capture(PhantomCombatScenarioGenerator generator, Player player, Monster npc, long deadline,
		PhantomMechanicalContext059.Probe compatibility)
	{
		final boolean live = deadline != 0;
		final var owner = player.getNativeWorkOwner();
		final var held = player.getActiveWeaponInstance();
		final var weapon = player.getActiveWeaponItem();
		if (npc.getTemplate().getSoulShot() > 0 || npc.isChargedShot(ShotType.SOULSHOTS))
		{ throw refused("NPC_SHOT_DOMAIN"); }
		if (live && npc.isAttackingNow()) { throw refused("NPC_ATTACK_IN_FLIGHT"); }
		if (owner == null || !owner.isCurrent() || owner.sealed() || owner.player() != player || player.isInParty()
			|| player.isMounted() || player.isTransformed() || player.getSummon() != null || player.isAlikeDead()
			|| npc.isRaid() || npc.isChampion() || npc.isQuestMonster() || npc.getTemplate().isUndying()
			|| npc.isAlikeDead() || npc.isInvul() || player.isInvul() || npc.getCurrentCp() != 0
			|| held == null || weapon == null || player.getAttackElement() >= 0
			|| npc.getSecondaryWeaponItem() != null || PlayerConfig.ALT_GAME_SHIELD_BLOCKS && player.getSecondaryWeaponItem() != null
			|| npc.isCastingNow() || npc.getTemplate().getSkills().values().stream().anyMatch(Skill::isActive)
			|| npc.getEffectList().getEffects().stream().anyMatch(info -> info.isInUse())
			|| live && !PhantomDirectCombat057.sceneReady(player, npc)) { throw refused("SCENE"); }
		final double hp = player.getCurrentHp(), mp = player.getCurrentMp(), enemyHp = npc.getCurrentHp();
		final var direct = PhantomCombatScalarTraining.captureUtility058(generator, player, npc, deadline);
		final var mechanics = PhantomPaidCombatProjection.mechanical(player, npc, direct, deadline, true, true);
		final var regime = PhantomReserveShots055.capture(player, held, weapon, owner, mechanics, true);
		final Channels channels;
		if (regime == null)
		{
			if (PlayerNativeEvidence.directShotFlags(held) != 0 || !player.getAutoSoulShot().isEmpty()
				|| owner.requiresOffensiveShots() && mechanics.stock().values().stream()
					.anyMatch(stock -> player.getInventory().getInventoryItemCount(stock.item(), -1) > 0))
			{ throw refused("SHOT_CHANNEL"); }
			channels = new Channels(Shot.NONE, Shot.NONE, owner.requiresOffensiveShots());
		}
		else { channels = new Channels(shot(regime.physical()), shot(regime.magic()), regime.prepares()); }

		final var actions = new ArrayList<Action>();
		for (var action : mechanics.actions().values().stream().sorted(Comparator.comparingInt(move -> move.move().id())).toList())
		{
			checkDeadline(deadline);
			final var move = action.move();
			final var skill = player.getKnownSkill(move.id());
			final var rolls = Stream.of(DirectShot.values()).map(mode ->
			{
				final var value = action.damage().getOrDefault(mode, action.damage().get(DirectShot.NONE));
				return new Roll(value.normal(), value.critical(), value.partial(), value.failed(), (int) value.cast(), 0, 0, action.rolls().get(mode));
			}).toList();
			final double initial = skill == null ? move.mp() : player.getStat().getMpInitialConsume(skill);
			final double actual = skill == null ? 0 : player.getStat().getMpConsume(skill);
			actions.add(new Action(move.id(), move.id() == 0 ? 0 : move.skill().rank(), Support.DIRECT_DAMAGE, move.reuseGroup(),
				move.id() == 0 ? (int) move.cycle().intervalMillis() : action.reuse(), initial, actual, 0,
				move.id() == 0 ? direct.basic().hitChance() : 999, action.crit(), action.magicSuccess(),
				action.magic(), action.partial(), action.avoid(), action.charge(), 0, 0, 1, null, rolls));
		}
		if (actions.isEmpty()) { throw refused(direct.basicRefusal() == null ? "NO_DIRECT_CONTINUATION" : direct.basicRefusal()); }
		final var skills = player.getSkills().values().stream().sorted(Comparator.comparingInt(Skill::getId)).toList();
		for (Skill skill : skills)
		{
			checkDeadline(deadline);
			final var support = PhantomSoloUtility058.inspect(skill);
			if (!support.supported() || !generator.legalRank(direct.actor(), new SkillRef(skill.getId(), skill.getLevel()))
				|| skill != SkillData.getInstance().getSkill(skill.getId(), skill.getLevel())
				|| !ready(player, npc, skill, support) || PhantomDirectCombat057.randomSkillReuse(player, skill)) { continue; }
			final var action = skill(player, npc, skill, support);
			if (action != null) { actions.add(action); }
		}
		if (actions.stream().noneMatch(action -> action.kind().supported())) { throw refused("NO_ELIGIBLE_UTILITY"); }
		if (actions.size() > 16) { throw refused("ACTION_COUNT"); }
		final int gap = Math.max(0, (int) Math.ceil(player.calculateDistance3D(npc)) - npc.getPhysicalAttackRange()
			- npc.getTemplate().getCollisionRadius() - player.getTemplate().getCollisionRadius());
		final var npcWeapon = npc.getActiveWeaponItem();
		final boolean ranged = npcWeapon != null && npcWeapon.isRange();
		if (npcWeapon != null && (ranged || !PhantomReserveShots055.supported(npcWeapon.getItemType())))
		{ throw refused("NPC_WEAPON"); }
		final int swing = Math.max(1, npc.calculateTimeBetweenAttacks());
		final int approach = gap == 0 ? 0 : (int) (gap * 1000 / Math.max(1, npc.getRunSpeed()));
		final double shield = Formulas.trainingShieldRate(npc, player);
		final int hitChance = live ? Formulas.physicalHitChance(npc, player) : Formulas.physicalHitChance(npc, player, false);
		final var incoming = new Incoming(approach, swing / 2, swing, hitChance,
			Formulas.physicalCriticalRate(npc, player), swing(npc, player, npc.getPAtk(player), player.getPDef(npc), shield > 0),
			(int) npc.calcStat(Stat.RANDOM_DAMAGE, 0), PlayerConfig.RANDOMIZE_AUTO_ATTACK_DAMAGE, shield, PlayerConfig.ALT_PERFECT_SHLD_BLOCK, ranged);
		checkDeadline(deadline);
		if (hp != player.getCurrentHp() || mp != player.getCurrentMp() || enemyHp != npc.getCurrentHp()
			|| player.getActiveWeaponInstance() != held || player.getNativeWorkOwner() != owner || !owner.isCurrent())
		{ throw refused("CHANGED"); }
		final String book = skills.stream().map(skill -> skill.getId() + "/" + skill.getLevel()).collect(java.util.stream.Collectors.joining(","));
		final var offhand = player.getSecondaryWeaponInstance();
		final double distance = player.calculateDistance3D(npc);
		final String scene = direct.directFingerprint() + "/" + book + "/" + player.getClassIndex() + "/"
			+ Double.toHexString(distance) + "/" + (offhand == null ? 0 : offhand.getId())
			+ "/" + npc.getCurrentMp();
		final var exact = new Fixture(player.getActiveClass(), player.getLevel(), held.getId(), npc.getId(), direct.catalog(), scene,
			hp, player.getMaxHp(), player.getMaxRecoverableHp(), mp, player.getMaxRecoverableMp(), enemyHp, channels,
			direct.basic().ammunition(), direct.basic().family().isRanged(), incoming, actions);
		if (compatibility != null)
		{
			if (compatibility.requiresProof(exact, distance))
			{
				try { compatibility.finish(exact, player, npc, direct, skills, book, offhand == null ? 0 : offhand.getId(), distance, deadline); }
				catch (IllegalArgumentException | ArithmeticException unavailable) { compatibility.revoke(); }
			}
			if (compatibility.hasKey() && (player.getNativeWorkOwner() != owner || !owner.isCurrent()
				|| player.getActiveWeaponInstance() != held || owner.requiresOffensiveShots() != channels.prepare()
				|| (regime == null ? PlayerNativeEvidence.directShotFlags(held) != 0 || !player.getAutoSoulShot().isEmpty()
					: !PhantomReserveShots055.matches(player, regime.physical(), regime.physical().state())
						|| !PhantomReserveShots055.matches(player, regime.magic(), regime.magic().state()))))
			{
				compatibility.revoke();
			}
		}
		return exact;
	}

	static boolean ready(Player player, Monster npc, Skill skill, Support support)
	{
		final Creature recipient = support.self() ? player : npc;
		if (player.isSkillDisabled(skill) || recipient.isInvulAgainst(skill.getId(), skill.getLevel())
			|| !skill.checkCondition(player, recipient, false, false) || !skill.checkCondition(player, recipient, true, false)
			|| skill.getHpConsume() >= player.getCurrentHp()
			|| player.getCurrentMp() < player.getStat().getMpInitialConsume(skill) + player.getStat().getMpConsume(skill)
			|| (skill.isMagic() ? player.isMuted() : player.isPhysicalMuted())) { return false; }
		if (!support.self()) { return PhantomDirectCombat057.skillRange(player, npc, skill) && !npc.isInsidePeaceZone(player); }
		final var recipients = skill.getTargetList(player, false, player);
		return recipients != null && recipients.size() == 1 && recipients.getFirst() == player
			&& (skill.getTargetType() == TargetType.SELF || support == Support.HEAL);
	}

	static Shot shot(PhantomReserveShots055.Stock stock)
	{
		final var state = stock.state();
		return state == null ? Shot.NONE : new Shot(stock.mode(), stock.itemId(), state.cost(), state.count(), state.auto(), state.charged());
	}

	static Action skill(Player player, Monster npc, Skill skill, Support kind)
	{
		final Creature recipient = kind.self() ? player : npc;
		final var general = skill.getEffects(EffectScope.GENERAL);
		final var pve = kind.self() ? null : skill.getEffects(EffectScope.PVE);
		final var effects = Stream.concat(general == null ? Stream.empty() : general.stream(),
			pve == null ? Stream.empty() : pve.stream()).toList();
		if (effects.isEmpty()) { return null; }
		final var primary = effects.getFirst();
		final boolean continuous = kind != Support.HEAL && kind != Support.DRAIN && kind != Support.MANA_RECOVERY;
		if (continuous && (!skill.isContinuous() || skill.getAbnormalTime() <= 0)) { return null; }
		final double baseDef = player.getPDef(npc), baseAtk = npc.getPAtk(player);
		final double adjustedDef = kind == Support.DEFENSE
			? modified(player, npc, player, skill, primary, Stat.POWER_DEFENCE, player.getTemplate().getBasePDef())
				* ClassBalanceConfig.PVE_PHYSICAL_ATTACK_DEFENCE_MULTIPLIERS[player.getActiveClass()] : baseDef;
		final double adjustedAtk = kind == Support.STAT_DEBUFF
			? Math.min(PlayerConfig.MAX_PATK, modified(npc, player, player, skill, primary, Stat.POWER_ATTACK, npc.getTemplate().getBasePAtk()))
			: baseAtk;
		final double factor = kind == Support.DEFENSE ? baseDef / adjustedDef : kind == Support.STAT_DEBUFF ? adjustedAtk / baseAtk : 1;
		if (!Double.isFinite(factor) || factor <= 0 || factor > 1 || (kind == Support.STAT_DEBUFF && factor == 1)) { return null; }
		final Swing adjusted = factor == 1 ? null : swing(npc, player, adjustedAtk, adjustedDef, Formulas.trainingShieldRate(npc, player) > 0);
		final boolean damage = kind == Support.DRAIN || kind == Support.DAMAGE_STUN || kind == Support.DAMAGE_ROOT;
		final boolean physical = damage && !skill.isMagic();
		final DirectShot charge = skill.useSpiritShot() ? DirectShot.SPS : skill.useSoulShot() ? DirectShot.SS : DirectShot.NONE;
		final var rolls = new ArrayList<Roll>();
		for (DirectShot shot : DirectShot.values())
		{
			final boolean sps = shot == DirectShot.SPS, bss = shot == DirectShot.BSS, ss = shot == DirectShot.SS;
			final var spread = physical ? physicalRoll(player, npc, skill, ss)
				: damage ? PhantomDirectCombat057.impactRolls(player, npc, skill, shot) : null;
			final int normal = spread == null ? 0 : spread.nominal(0);
			final int critical = spread == null ? 0 : spread.nominal(1);
			final double offer = switch (kind)
			{
				case HEAL -> healingOffer(player, skill, primary, sps, bss);
				case MANA_RECOVERY ->
				{
					final double base = primary.getBaseInstantManaHeal(player.getMaxMp());
					yield skill.isStatic() || primary.getName().equals("ManaHealPercent")
						? base : player.calcStat(Stat.MANA_CHARGE, base, null, null);
				}
				default -> 0;
			};
			if (!Double.isFinite(offer)) { return null; }
			rolls.add(new Roll(normal, critical, spread == null || physical ? 0 : spread.nominal(2), spread == null || physical ? 0 : spread.nominal(3),
				cast(player, skill, sps || bss), offer, continuous ? Formulas.trainingEffectRate(player, recipient, skill, bss) : 0, spread));
		}
		final double crit = skill.isMagic() && (damage || kind == Support.HEAL && primary.getName().equals("Heal") && !skill.isStatic())
			? player.getMCriticalHit(recipient, skill) : physical && skill.getBaseCritRate() > 0 ? Formulas.physicalCriticalRate(player, npc, skill) : 0;
		return new Action(skill.getId(), skill.getLevel(), kind, skill.getReuseHashCode(), PhantomDirectCombat057.skillReuse(player, skill),
			player.getStat().getMpInitialConsume(skill), player.getStat().getMpConsume(skill), skill.getHpConsume(), 999, crit,
			damage && skill.isMagic() && PlayerConfig.ALT_GAME_MAGICFAILURES ? Formulas.magicSuccessRate(player, npc, skill) : 100,
			skill.isMagic(), npc.getLevel() - player.getLevel() <= 9,
			physical && !skill.isDebuff() ? npc.calcStat(Stat.P_SKILL_EVASION, 0, null, skill) : 0, charge,
			continuous ? Math.multiplyExact(Formulas.captureTrainingEffectDuration(player, recipient, skill), 1000) : 0,
			primary.getHpDrainRatio(), factor, adjusted, rolls);
	}

	static Swing swing(Monster attacker, Player target, double attack, double defence, boolean shield)
	{
		final var normal = Formulas.captureTrainingPhysicalImpact(attacker, target, null, Formulas.SHIELD_DEFENSE_FAILED, false, false, attack, defence);
		final var crit = Formulas.captureTrainingPhysicalImpact(attacker, target, null, Formulas.SHIELD_DEFENSE_FAILED, true, false, attack, defence);
		if (!shield) { return new Swing(normal, crit, normal, crit); }
		return new Swing(normal, crit,
			Formulas.captureTrainingPhysicalImpact(attacker, target, null, Formulas.SHIELD_DEFENSE_SUCCEED, false, false, attack, defence),
			Formulas.captureTrainingPhysicalImpact(attacker, target, null, Formulas.SHIELD_DEFENSE_SUCCEED, true, false, attack, defence));
	}

	static PhantomDirectCombat057.ImpactRolls physicalRoll(Player actor, Monster target, Skill skill, boolean ss)
	{
		final double attack = actor.getPAtk(target), defence = target.getPDef(actor);
		final int spread = (int) actor.calcStat(Stat.RANDOM_DAMAGE, 0, null, null);
		if (spread < 0 || spread >= 100) { throw refused("WEAPON_SPREAD"); }
		return new PhantomDirectCombat057.ImpactRolls(List.of(
			Formulas.captureTrainingPhysicalImpact(actor, target, skill, Formulas.SHIELD_DEFENSE_FAILED, false, ss, attack, defence),
			Formulas.captureTrainingPhysicalImpact(actor, target, skill, Formulas.SHIELD_DEFENSE_FAILED, true, ss, attack, defence)),
			spread, (skill == null ? PlayerConfig.RANDOMIZE_AUTO_ATTACK_DAMAGE : PlayerConfig.RANDOMIZE_PHYSICAL_SKILL_DAMAGE) ? 2 : 1,
			actor.getAttackType(), false, 0);
	}

	private static double modified(Creature affected, Creature opponent, Player caster, Skill skill, AbstractEffect effect, Stat stat, double base)
	{
		final var original = affected.getCalculators()[stat.ordinal()];
		final var calculator = original == null ? new Calculator() : new Calculator(original);
		for (var template : effect.getFuncTemplates())
		{
			if (template.getStat() == stat)
			{
				final var function = template.getFunc(caster, affected, skill, skill);
				if (function != null) { calculator.addFunc(function); }
			}
		}
		return Math.max(1, calculator.calc(affected, opponent, null, base));
	}

	private static double healingOffer(Player player, Skill skill, AbstractEffect effect, boolean sps, boolean bss)
	{
		final double base = effect.getBaseInstantHeal(player.getMaxHp());
		if (effect.getName().equals("HealPercent") || skill.isStatic()) { return base; }
		double staticBonus = 0;
		int multiplier;
		if (skill.isMagic() && (sps || bss) && player.isMageClass())
		{
			staticBonus = skill.getMpConsume() * (bss ? 2.4 : 1.0);
			multiplier = bss ? 4 : 2;
		}
		else
		{
			final CrystalType grade = player.getActiveWeaponItem().getCrystalType();
			final int gradeBonus = grade == CrystalType.S84 ? 4 : grade == CrystalType.S80 ? 2 : 1;
			multiplier = skill.isMagic() && bss ? gradeBonus * 4 : gradeBonus + 1;
		}
		return player.calcStat(Stat.HEAL_EFFECT, base + staticBonus + Math.sqrt(multiplier * player.getMAtk(player, null)), null, null)
			* ClassBalanceConfig.PLAYER_HEALING_SKILL_MULTIPLIERS[player.getActiveClass()];
	}

	static int cast(Player player, Skill skill, boolean charged)
	{
		final int base = skill.getHitTime() + skill.getCoolTime();
		final int speed = skill.isStatic() ? base : Formulas.calcAtkSpd(player, skill, base);
		final int time = skill.isMagic() && charged ? (int) (.6 * speed) : speed;
		return skill.isMagic() && base > 550 ? Math.max(550, time)
			: !skill.isStatic() && base >= 500 ? Math.max(500, time) : time;
	}

	private static void checkDeadline(long deadline)
	{
		if (deadline != 0 && System.nanoTime() - deadline >= 0) { throw refused("DEADLINE"); }
	}

	private static IllegalArgumentException refused(String reason) { return new IllegalArgumentException(reason); }
}
