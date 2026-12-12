package org.l2jmobius.gameserver.phantoms.combat;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.stats.Stat;
import org.l2jmobius.gameserver.model.stats.functions.FuncTemplate;

/** The ordinary passive stat result on one prepared, unpublished stock actor. */
final class AcademyPassiveStats
{
	static final String SCHEMA = "ACADEMY_PASSIVE_STATS/1";
	private static final Set<Stat> STATS = EnumSet.of(Stat.POWER_ATTACK, Stat.MAGIC_ATTACK, Stat.POWER_DEFENCE, Stat.MAGIC_DEFENCE,
		Stat.MAX_HP, Stat.MAX_MP, Stat.MAX_CP, Stat.POWER_ATTACK_SPEED, Stat.MOVE_SPEED);
	private static final Set<String> FUNCTIONS = Set.of("FuncAdd", "FuncSub", "FuncMul", "FuncDiv", "FuncSet");

	record Contrast(Map<String, Double> without, Map<String, Double> with)
	{
		Contrast
		{
			without = Collections.unmodifiableMap(new TreeMap<>(without));
			with = Collections.unmodifiableMap(new TreeMap<>(with));
		}
	}

	static boolean stockDefinition(Skill skill)
	{
		if (skill == null || !skill.isPassive() || skill.isGMSkill() || skill.isTransformation() || skill.isTriggeredSkill()
			|| skill.hasCastPreconditions() || skill.hasItemCastPreconditions()) { return false; }
		for (var scope : EffectScope.values())
		{
			if (scope != EffectScope.PASSIVE && skill.hasEffects(scope)) { return false; }
		}
		final var direct = skill.getStatFunctionTemplates();
		if (direct != null && !direct.stream().allMatch(AcademyPassiveStats::numeric)) { return false; }
		if (!skill.hasEffects(EffectScope.PASSIVE)) { return direct != null && !direct.isEmpty(); }
		return skill.getEffects(EffectScope.PASSIVE).stream().allMatch(effect ->
		{
			final var functions = effect.getFuncTemplates();
			return effect.getName().equals("Buff") && !effect.hasAttachCondition()
				&& functions != null && !functions.isEmpty() && functions.stream().allMatch(AcademyPassiveStats::numeric);
		});
	}

	private static boolean numeric(FuncTemplate func)
	{
		return STATS.contains(func.getStat()) && FUNCTIONS.contains(func.getFunctionName()) && Double.isFinite(func.getValue())
			&& func.getAttachCondition() == null && func.getApplyCondition() == null
			&& (!func.getFunctionName().equals("FuncDiv") || func.getValue() != 0);
	}

	/** Keeps ordinary native receipts and the offline evaluator on the same stat reads. */
	static Contrast compare(Player actor, Skill rank, Supplier<Map<String, Double>> snapshot, Consumer<Skill> reinstall)
	{
		final var value = new Contrast[1];
		PlayerNativeWork.run(actor, "ACADEMY_PASSIVE_PAIR", () ->
		{
			if (actor.getKnownSkill(rank.getId()) != rank) { return; }
			actor.removeSkill(rank, false, true);
			try
			{
				if (actor.getKnownSkill(rank.getId()) != null) { throw new IllegalStateException("PASSIVE_REMOVAL_FAILED"); }
				final var without = snapshot.get();
				reinstall.accept(rank);
				if (actor.getKnownSkill(rank.getId()) != rank) { throw new IllegalStateException("PASSIVE_RESTORE_FAILED"); }
				value[0] = new Contrast(without, snapshot.get());
			}
			finally { if (actor.getKnownSkill(rank.getId()) == null) { actor.addSkill(rank, false); } }
		});
		return value[0];
	}

	static Optional<Contrast> onDetachedActor(Player actor, Skill rank)
	{
		if (!DatabaseFactory.isDisabledForProcess() || !stockDefinition(rank) || actor.isSpawned()
			|| World.getInstance().findObject(actor.getObjectId()) != null
			|| actor.getNativeWorkOwner() == null || !actor.getNativeWorkOwner().isCurrent() || actor.getNativeWorkOwner().sealed()
			|| actor.isTransformed() || actor.isMounted() || actor.isAlikeDead() || actor.isInCombat() || actor.getParty() != null
			|| actor.getKnownSkill(rank.getId()) != rank) { return Optional.empty(); }
		final var hp = actor.getCurrentHp();
		final var mp = actor.getCurrentMp();
		final var cp = actor.getCurrentCp();
		final var initial = AcademyScenario066.stats(actor);
		try
		{
			final var result = compare(actor, rank, () -> AcademyScenario066.stats(actor), acquired -> actor.addSkill(acquired, false));
			return result != null && result.with().equals(initial)
				&& result.with().values().stream().allMatch(Double::isFinite)
				&& result.without().values().stream().allMatch(Double::isFinite) ? Optional.of(result) : Optional.empty();
		}
		finally
		{
			PlayerNativeWork.run(actor, "ACADEMY_PASSIVE_RESTORE_POOLS", () ->
			{
				actor.setCurrentHpMp(hp, mp);
				actor.setCurrentCp(cp);
			});
		}
	}

	private AcademyPassiveStats() { }
}
