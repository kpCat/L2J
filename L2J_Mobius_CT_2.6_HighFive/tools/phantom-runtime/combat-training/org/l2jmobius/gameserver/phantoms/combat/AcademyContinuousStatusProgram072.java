package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;

import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.holders.creature.EffectList.AbnormalSlot;
import org.l2jmobius.gameserver.model.conditions.ConditionGameTime;
import org.l2jmobius.gameserver.model.effects.AbstractEffect;
import org.l2jmobius.gameserver.model.events.EventDispatcher;
import org.l2jmobius.gameserver.model.events.EventType;
import org.l2jmobius.gameserver.model.item.enums.ShotType;
import org.l2jmobius.gameserver.model.options.OptionSkillType;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipient;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Result;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** Stock attachment support and branch probabilities. Lifetime behaviour and decisions have separate obligations. */
final class AcademyContinuousStatusProgram072
{
	static final String VERSION = "ACADEMY_CONTINUOUS_STATUS_DISCOVERY/1";
	private static final List<ShotType> SPIRIT = List.of(ShotType.SPIRITSHOTS, ShotType.BLESSED_SPIRITSHOTS);
	private static final List<EffectScope> SCOPES = List.of(EffectScope.GENERAL, EffectScope.PVP, EffectScope.PVE);
	private static final Set<TargetType> TARGETS = Set.of(TargetType.ONE, TargetType.SELF, TargetType.PARTY, TargetType.PARTY_MEMBER,
		TargetType.PARTY_OTHER, TargetType.PARTY_NOTME, TargetType.TARGET_PARTY, TargetType.AREA, TargetType.AURA);
	private static final int RESISTED = 1, ATTACHED = 2;

	private enum Role { SELECTED, CASTER, ALLY, ENEMY }
	private record Binding(String scope, int ordinal, String handler) { }
	private record RecipientLaw(Role role, List<Binding> bindings, double chance, int ordinarySeconds, int masteredSeconds)
	{
		boolean fits(Observation observation)
		{
			if (role != observation.role || !observation.rolls.keySet().equals(Set.copyOf(bindings))) { return false; }
			if (Set.copyOf(observation.rolls.values()).equals(Set.of(1)))
			{ return chance < 1d && observation.attached.isEmpty() && observation.durations.isEmpty(); }
			return chance > 0 && Set.copyOf(observation.rolls.values()).equals(Set.of(0)) && observation.attached.equals(Set.copyOf(bindings))
				&& observation.durations.keySet().equals(Set.copyOf(bindings))
				&& observation.durations.values().stream().allMatch(value -> value == ordinarySeconds || value == masteredSeconds);
		}
	}
	private record Branch(int requested, List<RecipientLaw> roles) { }
	record Forecast(String family, int requestedMaximum, double low, double high, List<Branch> branches, String pin) { }
	private static final class Observation
	{
		final Role role;
		final Map<Binding, Integer> rolls = new HashMap<>();
		final Set<Binding> attached = new HashSet<>();
		final Map<Binding, Integer> durations = new HashMap<>();

		Observation(Role role) { this.role = role; }
	}

	static boolean supports(Skill skill)
	{
		if (!AcademyCastTiming072.stockDefinition(skill) || !AcademyMechanisticModel.ordinaryContinuous(skill)
			|| !AcademyScenario066.nativeStatus(skill) || skill.isAbnormalInstant() || skill.isTransformation() || skill.isSuicideAttack()
			|| skill.isHealingPotionSkill() || skill.is7Signs() || skill.getFlyType() != null || skill.getFlyRadius() > 0
			|| skill.getHpConsume() != 0 || skill.getItemConsumeId() != 0 || skill.getItemConsumeCount() != 0
			|| skill.getMaxSoulConsumeCount() != 0 || skill.getChargeConsumeCount() != 0 || !TARGETS.contains(skill.getTargetType()))
		{ return false; }
		for (var scope : EffectScope.values())
		{
			if (!skill.hasEffects(scope)) { continue; }
			if (!SCOPES.contains(scope) || skill.getEffects(scope).stream().anyMatch(effect -> effect.isInstant() || effect.hasAttachCondition()))
			{ return false; }
		}
		final var bindings = AcademyMechanics.bindings(skill).stream().filter(binding -> binding.scope() != null).toList();
		return !bindings.isEmpty() && bindings.stream().allMatch(binding -> SCOPES.contains(binding.scope()) && switch (binding.mechanism())
		{
			case BUFF, DEBUFF, CONTROL, PROTECTION, STAT, PERIODIC_DAMAGE, PERIODIC_HEAL, MP_PERIODIC_DAMAGE, MP_PERIODIC_HEAL,
				CP_PERIODIC_HEAL -> true;
			default -> false;
		});
	}

	static Forecast capture(List<Player> allies, List<? extends Creature> enemies, Skill skill, char domain, boolean prepared,
		int horizon) throws Exception
	{
		final var caster = allies.getFirst();
		final var selected = switch (AcademyScenario066.target(skill))
		{
			case SELF -> caster;
			case ALLY -> allies.size() == 1 ? caster : allies.get(1);
			case ENEMY -> enemies.getFirst();
			default -> null;
		};
		final var weapon = caster.getActiveWeaponItem();
		if (selected == null || caster.isTransformed() || caster.hasSummon() || caster.isAttackingOrCastingNow()
			|| weapon != null && weapon.hasTriggeredSkills() || !castRange(caster, selected, skill)
			|| EventDispatcher.getInstance().hasListener(EventType.ON_CREATURE_SKILL_USE, caster)
			|| caster.getTriggerSkills().values().stream().anyMatch(option -> option.getSkillType() == OptionSkillType.MAGIC))
		{ return null; }
		final boolean hostile = skill.isDebuff() || skill.hasNegativeEffect();
		final var relevant = hostile ? enemies : allies;
		final var branches = new ArrayList<Branch>();
		List<Creature> original = null;
		for (boolean night : List.of(false, true))
		{
			final var targets = ConditionGameTime.withStockCaptureNight(night, () ->
			{
				if (!caster.checkDoCastConditions(skill) || skill.blockedByStockEquipment(caster)
					|| !skill.checkCondition(caster, selected, false, false) || !skill.checkCondition(caster, selected, true, false))
				{ return List.<Creature>of(); }
				final var recipients = targets(caster, selected, skill);
				// Installing a status on the caster can change the inputs read for later targets of that cast.
				if (recipients.isEmpty() || !relevant.containsAll(recipients) || new HashSet<>(recipients).size() != recipients.size()
					|| recipients.size() > 1 && recipients.contains(caster)
					|| recipients.stream().anyMatch(recipient -> recipient.isAlikeDead() || recipient.isInvul()
						|| recipient.isInvulAgainst(skill.getId(), skill.getLevel()) || recipient.isAttackingOrCastingNow()
						|| recipient.getEffectList().inspectAbnormalSlot(skill) != AbnormalSlot.FREE
						|| !activeScope(caster, recipient, skill)))
				{ return List.<Creature>of(); }
				return snapshot(caster, selected, recipients, enemies, skill, horizon, branches) ? recipients : List.<Creature>of();
			});
			if (targets.isEmpty() || original != null && !original.equals(targets)) { return null; }
			original = targets;
		}
		final double low = branches.stream().flatMap(branch -> branch.roles().stream()).mapToDouble(RecipientLaw::chance).min().orElseThrow();
		final double high = branches.stream().flatMap(branch -> branch.roles().stream()).mapToDouble(RecipientLaw::chance).max().orElseThrow();
		final var mechanisms = new TreeSet<String>();
		AcademyMechanics.bindings(skill).forEach(binding -> mechanisms.add(binding.mechanism().name()));
		final String family = String.join(":", "CONTINUOUS", Character.toString(domain), prepared ? "PREPARED_RANK" : "OWNED_RANK",
			hostile ? "HOSTILE" : "FRIENDLY", area(skill) ? "AREA" : "DIRECT", original.size() == 1 ? "ONE" : "MANY",
			high == 0d ? "RESIST" : low == 1d ? "ATTACH" : "ROLL", String.join("+", mechanisms));
		final int requested = branches.stream().mapToInt(Branch::requested).max().orElseThrow();
		final String pin = PhantomCombatScenarioGenerator.digest(VERSION + "\n" + family + "\n" + branches);
		return new Forecast(family, requested, low, high, List.copyOf(branches), pin);
	}

	private static boolean castRange(Player caster, Creature selected, Skill skill)
	{
		return caster == selected || GeoEngine.getInstance().canSeeTarget(caster, selected)
			&& (skill.getCastRange() < 0 || caster.calculateDistance3D(selected) <= skill.getCastRange());
	}

	static boolean area(Skill skill)
	{
		return skill.getTargetType() == TargetType.AREA || skill.getTargetType() == TargetType.AURA;
	}

	private static List<Creature> targets(Player caster, Creature selected, Skill skill)
	{
		if (area(skill))
		{
			final var law = AcademyTargetModel.areaRecipients(caster, selected, skill);
			if (law.isEmpty() || law.get().outcomes().size() != 1) { return List.of(); }
			return law.get().outcomes().getFirst().recipients().stream().map(Creature.class::cast).toList();
		}
		final var previous = caster.getTarget();
		caster.setTarget(selected);
		try
		{
			final var found = skill.getTargetList(caster, false, selected);
			return found != null && found.stream().allMatch(Creature.class::isInstance) ? found.stream().map(Creature.class::cast).toList() : List.of();
		}
		finally { caster.setTarget(previous); }
	}

	private static EffectScope domain(Creature target) { return target.isAttackable() ? EffectScope.PVE : EffectScope.PVP; }

	private static boolean activeScope(Player caster, Creature target, Skill skill)
	{
		final EffectScope domain = domain(target);
		final var general = skill.hasEffects(EffectScope.GENERAL) ? skill.getEffects(EffectScope.GENERAL) : List.<AbstractEffect>of();
		final var specific = skill.hasEffects(domain) ? skill.getEffects(domain) : List.<AbstractEffect>of();
		return !(general.isEmpty() && specific.isEmpty())
			&& java.util.stream.Stream.concat(general.stream(), specific.stream()).allMatch(effect -> effect.canStart(caster, target, skill));
	}

	private static boolean snapshot(Player caster, Creature selected, List<Creature> recipients, List<? extends Creature> enemies,
		Skill skill, int horizon, List<Branch> branches)
	{
		final var previous = SPIRIT.stream().map(caster::isChargedShot).toList();
		final var states = new ArrayList<ShotType>();
		states.add(null);
		if (skill.useSpiritShot() && caster.getActiveWeaponItem() != null && (!caster.getAutoSoulShot().isEmpty() || previous.contains(true)))
		{ states.addAll(SPIRIT); }
		try
		{
			for (var charge : states)
			{
				for (var shot : SPIRIT) { caster.setChargedShot(shot, shot == charge); }
				final var timing = AcademyCastTiming072.forecastProjectedRank(caster, skill);
				if (timing.isEmpty() || timing.get().requestedMillis() >= TimeUnit.SECONDS.toMillis(horizon)) { return false; }
				final var roles = new ArrayList<RecipientLaw>();
				for (var target : recipients)
				{
					final double rate = Formulas.trainingEffectRate(caster, target, skill, charge == ShotType.BLESSED_SPIRITSHOTS);
					final var duration = Formulas.trainingEffectDuration(caster, target, skill);
					if (!Double.isFinite(rate) || duration.ordinarySeconds() <= 0 || duration.masteredSeconds() <= 0) { return false; }
					final var active = AcademyMechanics.bindings(skill).stream()
						.filter(binding -> binding.scope() == EffectScope.GENERAL || binding.scope() == domain(target))
						.map(binding -> new Binding(binding.scope().name(), binding.ordinal(), binding.handler())).toList();
					final Role role = role(target.getObjectId(), selected.getObjectId(), caster.getObjectId(),
						enemies.contains(target) ? Recipient.SECONDARY_ENEMY : Recipient.SECONDARY_ALLY);
					// The native continuous gate compares its percentage with an integer draw in [0, 100).
					roles.add(new RecipientLaw(role, active, Math.clamp(Math.ceil(rate), 0, 100) / 100d,
						duration.ordinarySeconds(), duration.masteredSeconds()));
				}
				branches.add(new Branch(timing.get().requestedMillis(), List.copyOf(roles)));
			}
			return true;
		}
		finally
		{
			for (int i = 0; i < SPIRIT.size(); i++) { caster.setChargedShot(SPIRIT.get(i), previous.get(i)); }
		}
	}

	private static Role role(int target, int selected, int caster, Recipient secondary)
	{
		if (target == selected) { return Role.SELECTED; }
		if (target == caster) { return Role.CASTER; }
		return secondary == Recipient.SECONDARY_ENEMY ? Role.ENEMY : secondary == Recipient.SECONDARY_ALLY ? Role.ALLY : null;
	}

	static int compare(Result result, Forecast forecast, Skill skill, int delay)
	{
		final var metrics = result.metrics();
		final int caster = metrics.getOrDefault("primitiveOwnerId", -1d).intValue();
		final int selected = metrics.getOrDefault("primitiveTargetId", -1d).intValue();
		final double epoch = metrics.getOrDefault("primitiveOwnerEpoch", -1d), instance = metrics.getOrDefault("primitiveInstanceId", -1d);
		if (caster <= 0 || selected <= 0 || epoch <= 0 || instance <= 0) { return 0; }
		final var observed = new java.util.TreeMap<Integer, Observation>();
		for (var atom : result.atoms())
		{
			if (atom.ownerId() != caster || atom.sourceId() != caster || atom.ownerEpoch() != epoch || atom.instanceId() != instance
				|| atom.skillId() != skill.getId() || atom.rank() != skill.getLevel() || atom.ordinal() < 0) { continue; }
			final boolean trial = atom.phase().equals("TRIAL") && atom.operation().equals("RESIST");
			final boolean attach = atom.phase().equals("ATTACH") && atom.operation().equals("STATUS");
			final boolean duration = atom.phase().equals("ATTACH") && atom.operation().equals("DURATION_SECONDS");
			if (!(trial || attach || duration)) { continue; }
			final Role role = role(atom.targetId(), selected, caster, result.recipients().get(atom.targetId()));
			if (role == null || atom.before() != 0 || atom.after() != Math.rint(atom.after())) { return 0; }
			final var observation = observed.computeIfAbsent(atom.targetId(), unused -> new Observation(role));
			final var binding = new Binding(atom.scope(), atom.ordinal(), atom.handler());
			final int value = (int) atom.after();
			if (trial && (value < 0 || value > 1 || observation.rolls.putIfAbsent(binding, value) != null)
				|| attach && (value != 1 || !observation.attached.add(binding))
				|| duration && (value <= 0 || observation.durations.putIfAbsent(binding, value) != null)) { return 0; }
		}
		final var actual = List.copyOf(observed.values());
		if (actual.isEmpty() || !forecast.branches().stream().anyMatch(branch -> branch.requested() == delay && matches(branch.roles(), actual)))
		{ return 0; }
		int mask = 0;
		for (var row : actual) { mask |= row.attached.isEmpty() ? RESISTED : ATTACHED; }
		return mask;
	}

	private static boolean matches(List<RecipientLaw> predicted, List<Observation> observed)
	{
		if (predicted.size() != observed.size() || predicted.size() > 9) { return false; }
		final int all = (1 << predicted.size()) - 1;
		final var matched = new BitSet(all + 1);
		matched.set(0);
		for (int state = matched.nextSetBit(0); state >= 0 && state < all; state = matched.nextSetBit(state + 1))
		{
			final var row = observed.get(Integer.bitCount(state));
			for (int i = 0; i < predicted.size(); i++)
			{
				if ((state & (1 << i)) == 0 && predicted.get(i).fits(row)) { matched.set(state | (1 << i)); }
			}
		}
		return matched.get(all);
	}

	static boolean witnessesMatch(String family, int first, int second)
	{
		return first >= 1 && first <= 3 && second >= 1 && second <= 3 && (first | second) == (family.contains(":ROLL:") ? 3
			: family.contains(":ATTACH:") ? ATTACHED : RESISTED);
	}

	private AcademyContinuousStatusProgram072() { }
}
