package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;

import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.conditions.ConditionGameTime;
import org.l2jmobius.gameserver.model.events.EventDispatcher;
import org.l2jmobius.gameserver.model.events.EventType;
import org.l2jmobius.gameserver.model.item.enums.ShotType;
import org.l2jmobius.gameserver.model.options.OptionSkillType;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.stats.Stat;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipient;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Result;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** The stock area selector and the first ordinary damage operation, evaluated in the original private roster. */
final class AcademyAreaImpact072
{
	static final String VERSION = "ACADEMY_STOCK_AREA_IMPACT/1";
	private static final List<ShotType> SHOTS = List.of(ShotType.SOULSHOTS, ShotType.SPIRITSHOTS, ShotType.BLESSED_SPIRITSHOTS);

	record Forecast(int recipients, int requested, int enemies, double defeatLower, double defeatUpper, List<Branch> branches, String pin)
	{
		boolean depletion() { return defeatUpper > 0; }
	}
	private record Branch(int delay, List<Pool> recipients)
	{
		double defeatLower() { return recipients.stream().mapToDouble(Pool::defeat).max().orElseThrow(); }
		double defeatUpper() { return Math.min(1d, recipients.stream().mapToDouble(Pool::defeat).sum()); }
	}
	private record Pool(int hp, int cp, boolean selected, BitSet recordedLoss, double defeat)
	{
		boolean matches(boolean primary, Writes writes)
		{
			if (primary != selected || writes.amount() < 0 || !recordedLoss.get(writes.amount())) { return false; }
			if (writes.amount() == 0) { return writes.resisted; }
			final var result = AcademyMechanisticModel.damagePools(hp, cp, writes.amount(), cp > 0).orElseThrow();
			return (writes.hpBefore == -1 || writes.hpBefore == hp) && (writes.cpBefore == -1 || writes.cpBefore == cp)
				&& hp - result.remainingHp() == writes.hp && cp - result.remainingCp() == writes.cp;
		}
	}
	private static final class Writes
	{
		int hp, cp;
		double hpBefore = -1, cpBefore = -1;
		boolean resisted;
		int amount() { return Math.addExact(hp, cp); }
		boolean depleted() { return hpBefore > 0 && hp == hpBefore; }
	}

	static Forecast capture(AcademyActors scene, Skill skill, boolean physical, int horizon) throws Exception
	{
		final var caster = scene.left().getFirst();
		final List<? extends Creature> enemies = scene.right().isEmpty() ? scene.monsters() : scene.right();
		final var selected = enemies.getFirst();
		final var events = EventDispatcher.getInstance();
		final var weapon = caster.getActiveWeaponItem();
		if (caster.isTransformed() || caster.hasSummon() || caster.isAttackingOrCastingNow()
			|| weapon != null && weapon.hasTriggeredSkills()
			|| !GeoEngine.getInstance().canSeeTarget(caster, selected)
			|| skill.getCastRange() >= 0 && caster.calculateDistance3D(selected) > skill.getCastRange()
			|| events.hasListener(EventType.ON_CREATURE_SKILL_USE, caster) || events.hasListener(EventType.ON_CREATURE_DAMAGE_DEALT, caster)
			|| events.hasListener(EventType.ON_CREATURE_DAMAGE_RECEIVED, caster)
			|| caster.getTriggerSkills().values().stream().anyMatch(holder -> holder.getSkillType() == OptionSkillType.MAGIC))
		{ return null; }
		final var snapshots = new ArrayList<Branch>();
		List<Creature> footprint = null;
		for (boolean night : List.of(false, true))
		{
			final var targets = ConditionGameTime.withStockCaptureNight(night, () ->
			{
				if (!caster.checkDoCastConditions(skill) || skill.blockedByStockEquipment(caster)
					|| !skill.checkCondition(caster, selected, false, false) || !skill.checkCondition(caster, selected, true, false))
				{ return List.<Creature>of(); }
				final var targetLaw = AcademyTargetModel.areaRecipients(caster, selected, skill);
				if (targetLaw.isEmpty() || targetLaw.get().outcomes().size() != 1) { return List.<Creature>of(); }
				final var recipients = targetLaw.get().outcomes().getFirst().recipients().stream().map(Creature.class::cast).toList();
				if (recipients.isEmpty() || !enemies.containsAll(recipients) || new HashSet<>(recipients).size() != recipients.size()
					|| recipients.stream().anyMatch(target -> !ordinaryPools(caster, target, skill, events)))
				{ return List.<Creature>of(); }
				return snapshot(caster, selected, skill, physical, recipients, horizon, snapshots) ? recipients : List.<Creature>of();
			});
			if (targets.isEmpty() || footprint != null && !footprint.equals(targets)) { return null; }
			footprint = targets;
		}
		final int requested = snapshots.stream().mapToInt(Branch::delay).max().orElseThrow();
		// The per-recipient probabilities need no independence assumption. Take the maximum and union bound
		// within one charge/lighting state, and then the boundary over all admitted states.
		final double lower = snapshots.stream().mapToDouble(Branch::defeatLower).min().orElseThrow();
		final double upper = snapshots.stream().mapToDouble(Branch::defeatUpper).max().orElseThrow();
		// Death callbacks can change the state read by later recipients in the same native cast.
		if (footprint.size() > 1 && upper > 0) { return null; }
		final String pin = PhantomCombatScenarioGenerator.digest(VERSION + "\n" + skill.getTargetType() + "\n" + snapshots);
		return new Forecast(footprint.size(), requested, enemies.size(), lower, upper, List.copyOf(snapshots), pin);
	}

	private static boolean ordinaryPools(Player caster, Creature target, Skill skill, EventDispatcher events)
	{
		return AcademyActors.opponents(caster, target) && !target.isAlikeDead() && !target.isInvul() && !target.isChampion()
			&& !target.isAttackingOrCastingNow() && target.getCurrentHp() == target.getMaxHp()
			&& !events.hasListener(EventType.ON_CREATURE_DAMAGE_RECEIVED, target)
			&& target.calcStat(Stat.VENGEANCE_SKILL_MAGIC_DAMAGE, 0, target, skill) == 0
			&& target.calcStat(Stat.VENGEANCE_SKILL_PHYSICAL_DAMAGE, 0, target, skill) == 0
			&& target.calcStat(Stat.MANA_SHIELD_PERCENT, 0, null, null) == 0
			&& (!(target instanceof Player player) || !player.hasSummon() && !player.isInDuel()
				&& player.getTransferingDamageTo() == null && player.getCurrentCp() == player.getMaxCp());
	}

	private static boolean snapshot(Player caster, Creature selected, Skill skill, boolean physical, List<Creature> recipients,
		int horizon, List<Branch> branches)
	{
		final var prior = SHOTS.stream().map(caster::isChargedShot).toList();
		final var states = new ArrayList<ShotType>();
		states.add(null);
		if (caster.getActiveWeaponItem() != null && (!caster.getAutoSoulShot().isEmpty() || prior.contains(true)))
		{
			if (skill.isPhysical()) { states.add(ShotType.SOULSHOTS); }
			if (skill.useSpiritShot()) { states.addAll(List.of(ShotType.SPIRITSHOTS, ShotType.BLESSED_SPIRITSHOTS)); }
		}
		try
		{
			for (var charge : states)
			{
				for (var shot : SHOTS) { caster.setChargedShot(shot, shot == charge); }
				final var clock = AcademyCastTiming072.forecastProjectedRank(caster, skill);
				if (clock.isEmpty() || clock.get().requestedMillis() >= TimeUnit.SECONDS.toMillis(horizon)) { return false; }
				final var offered = new ArrayList<Pool>();
				for (var target : recipients)
				{
					final var distribution = physical ? AcademyPhysicalDamageLaw.forecast(caster, target, skill).map(AcademyPhysicalDamageLaw.Forecast::mass)
						: AcademyMagicDamageLaw.firstImpact(caster, target, skill).map(AcademyMagicDamageLaw.Forecast::mass);
					if (distribution.isEmpty()) { return false; }
					final int hp = target.getMaxHp(), cp = target.isPlayer() ? target.getMaxCp() : 0;
					if (hp < 1 || cp < 0 || (long) hp + cp >= Integer.MAX_VALUE) { return false; }
					final var loss = new BitSet();
					double defeat = 0;
					for (var entry : distribution.get().entrySet())
					{
						final var after = AcademyMechanisticModel.damagePools(hp, cp, entry.getKey(), cp > 0).orElseThrow();
						loss.set((int) (hp + cp - after.remainingHp() - after.remainingCp()));
						if (after.remainingHp() == 0) { defeat += entry.getValue(); }
					}
					offered.add(new Pool(hp, cp, target == selected, loss, Math.clamp(defeat, 0, 1)));
				}
				branches.add(new Branch(clock.get().requestedMillis(), List.copyOf(offered)));
			}
			return true;
		}
		finally
		{
			for (int i = 0; i < SHOTS.size(); i++) { caster.setChargedShot(SHOTS.get(i), prior.get(i)); }
		}
	}

	static int compare(Result nativeResult, Forecast forecast, Skill skill, boolean physical, int delay)
	{
		final var metrics = nativeResult.metrics();
		final double owner = metrics.getOrDefault("primitiveOwnerId", -1d), selected = metrics.getOrDefault("primitiveTargetId", -1d);
		final double epoch = metrics.getOrDefault("primitiveOwnerEpoch", -1d), instance = metrics.getOrDefault("primitiveInstanceId", -1d);
		if (owner <= 0 || selected <= 0 || owner == selected || epoch <= 0 || instance <= 0) { return 0; }
		final String handler = physical ? "PhysicalDamage" : "MagicalDamage";
		final Map<Integer, Writes> observed = new TreeMap<>();
		for (var atom : nativeResult.atoms())
		{
			if (atom.ownerId() != owner || atom.sourceId() != owner || atom.ownerEpoch() != epoch || atom.instanceId() != instance
				|| atom.skillId() != skill.getId() || atom.rank() != skill.getLevel() || atom.ordinal() != 0
				|| !atom.scope().equals("GENERAL") || !atom.handler().equals(handler)) { continue; }
			final int target = atom.targetId();
			if (target != selected && nativeResult.recipients().get(target) != Recipient.SECONDARY_ENEMY) { return 0; }
			if (atom.phase().equals("TRIAL") && atom.operation().equals("INSTANT_RESIST") && atom.after() == 1)
			{ observed.computeIfAbsent(target, unused -> new Writes()).resisted = true; }
			if (!atom.phase().equals("INSTANT")) { continue; }
			final double change = atom.before() - atom.after();
			if (change <= 0 || change != Math.rint(change) || change >= Integer.MAX_VALUE) { return 0; }
			final var writes = observed.computeIfAbsent(target, unused -> new Writes());
			switch (atom.operation())
			{
				case "HP" ->
				{
					if (writes.hpBefore != -1) { return 0; }
					writes.hpBefore = atom.before();
					writes.hp = (int) change;
				}
				case "CP" ->
				{
					if (writes.cpBefore != -1) { return 0; }
					writes.cpBefore = atom.before();
					writes.cp = (int) change;
				}
				default -> { return 0; }
			}
		}
		final int defeated = (int) observed.values().stream().filter(Writes::depleted).count();
		if (observed.size() != forecast.recipients() || nativeResult.rightSurvivors() != forecast.enemies() - defeated
			|| observed.values().stream().noneMatch(writes -> writes.amount() > 0)) { return 0; }
		final var entries = List.copyOf(observed.entrySet());
		return forecast.branches().stream().anyMatch(branch -> branch.delay() == delay && canMatch(branch.recipients(), entries, (int) selected))
			? defeated > 0 ? 2 : 1 : 0;
	}

	/** Recipients in the native log have new object IDs. Match within the observed primary/secondary roles. */
	private static boolean canMatch(List<Pool> pools, List<Map.Entry<Integer, Writes>> observed, int selected)
	{
		final int all = (1 << pools.size()) - 1;
		final var reached = new BitSet(all + 1);
		reached.set(0);
		for (int state = reached.nextSetBit(0); state >= 0 && state < all; state = reached.nextSetBit(state + 1))
		{
			final var recipient = observed.get(Integer.bitCount(state));
			for (int i = 0; i < pools.size(); i++)
			{
				final int place = 1 << i;
				if ((state & place) == 0 && pools.get(i).matches(recipient.getKey() == selected, recipient.getValue()))
				{ reached.set(state | place); }
			}
		}
		return reached.get(all);
	}

	private AcademyAreaImpact072() { }
}
