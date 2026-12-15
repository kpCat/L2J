package org.l2jmobius.gameserver.phantoms.combat;

import java.util.Optional;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.handler.EffectHandler;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.effects.AbstractEffect;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;

/**
 * Evaluate an admitted instantaneous state transition on private actors. The loaded
 * stock effect uses the actual rank parameters, calculators, book and current
 * resources. A caller must supply the impact state and resolve recipient/scope
 * outside this evaluator. Its output carries no cast, timer or course evidence.
 */
final class AcademyConditionalEffects072
{
	static final String SCHEMA = "ACADEMY_STOCK_CONDITIONAL_INSTANT_STATE/1";

	enum Field { HP, MP, CP, CHARGES, SOULS }

	record State(double hp, double mp, double cp, int charges, int souls)
	{
		static State of(Player actor)
		{
			return new State(actor.getCurrentHp(), actor.getCurrentMp(), actor.getCurrentCp(), actor.getCharges(), actor.getChargedSouls());
		}

		double value(Field field)
		{
			return switch (field)
			{
				case HP -> hp;
				case MP -> mp;
				case CP -> cp;
				case CHARGES -> charges;
				case SOULS -> souls;
			};
		}
	}

	record Projection(Field field, double before, double after) { }
	record Callback(EffectScope scope, int index, String handler, Field field) { }

	static boolean supports(Skill rank)
	{
		for (EffectScope scope : new EffectScope[] { EffectScope.GENERAL, EffectScope.SELF, EffectScope.PVP })
		{
			final var effects = rank.getEffects(scope);
			if (effects == null) { continue; }
			for (int i = 0; i < effects.size(); i++)
			{
				if (callback(rank, scope, i).isPresent()) { return true; }
			}
		}
		return false;
	}

	/** Positive list of audited stock callbacks, independent of skill identity. */
	static Optional<Callback> callback(Skill rank, EffectScope scope, int index)
	{
		if (rank == null || (scope != EffectScope.GENERAL && scope != EffectScope.SELF && scope != EffectScope.PVP))
		{ return Optional.empty(); }
		final var effects = rank.getEffects(scope);
		if (effects == null || index < 0 || index >= effects.size()) { return Optional.empty(); }
		final AbstractEffect effect = effects.get(index);
		if (effect == null) { return Optional.empty(); }
		final String handler = effect.getClass().getSimpleName();
		final Field field = switch (handler)
		{
			case "HealPercent" -> Field.HP;
			case "ManaHeal", "ManaHealByLevel", "ManaHealPercent" -> Field.MP;
			case "CpHeal", "CpHealPercent" -> Field.CP;
			case "FocusEnergy", "FocusMaxEnergy" -> Field.CHARGES;
			case "FocusSouls" -> Field.SOULS;
			default -> null;
		};
		return field != null && effect.isInstant() && !effect.hasAttachCondition()
			&& effect.getClass() == EffectHandler.getInstance().getHandler(handler)
			? Optional.of(new Callback(scope, index, handler, field)) : Optional.empty();
	}

	/** The conditional payload on an admitted owner. Cast admission and other callbacks keep their own obligations. */
	static Optional<Callback> deterministicSelfCallback(Skill rank, EffectScope scope, int index)
	{
		final var numeric = callback(rank, scope, index);
		if (numeric.isEmpty() || scope != EffectScope.SELF && rank.getTargetType() != TargetType.SELF
			|| !rank.isActive() || rank.isGMSkill() || rank.isTriggeredSkill() || rank.isChanneling() || rank.isToggle())
		{ return Optional.empty(); }
		final var effect = rank.getEffects(scope).get(index);
		try
		{
			// The parent instant effect can still refuse admission. This callback itself has no random roll.
			return effect.getClass().getMethod("calcSuccess", Creature.class, Creature.class, Skill.class).getDeclaringClass() == AbstractEffect.class
				? numeric : Optional.empty();
		}
		catch (NoSuchMethodException incompatibleHandler) { return Optional.empty(); }
	}

	static String selfContract(Callback callback)
	{
		return String.join("/", SCHEMA, "ADMITTED_OWNER", callback.scope().name(), callback.handler(), callback.field().name());
	}

	/**
	 * The recipient is owned by the caller's unpublished fixture and consumed by
	 * this calculation. The fixture must dispose of the actor and drain its tasks.
	 */
	static Optional<Projection> evaluate(Skill rank, Callback callback, Player source, Player recipient)
	{
		if (rank == null || callback == null || !Boolean.getBoolean("phantom.academy.standalone") || Boolean.getBoolean("phantom.academy.live")
			|| !DatabaseFactory.isDisabledForProcess() || !detached(source) || !detached(recipient)
			|| source != recipient && callback.scope() == EffectScope.SELF
			|| AcademyMechanisticModel.rank(rank.getId(), rank.getLevel()) != rank
			|| callback(rank, callback.scope(), callback.index()).filter(callback::equals).isEmpty())
		{ return Optional.empty(); }
		final State before = State.of(recipient);
		final AbstractEffect effect = rank.getEffects(callback.scope()).get(callback.index());
		boolean[] invoked = { false };
		PlayerNativeWork.run(recipient, SCHEMA, () ->
		{
			effect.onStart(source, recipient, rank);
			invoked[0] = true;
		});
		final State after = State.of(recipient);
		if (!invoked[0]) { return Optional.empty(); }
		for (Field field : Field.values())
		{
			if (!Double.isFinite(before.value(field)) || !Double.isFinite(after.value(field))
				|| field != callback.field() && before.value(field) != after.value(field)) { return Optional.empty(); }
		}
		return Optional.of(new Projection(callback.field(), before.value(callback.field()), after.value(callback.field())));
	}

	private static boolean detached(Player actor)
	{
		return actor != null && actor.isNativeWorkManaged() && actor.hasHeadlessOutboundSession() && !actor.isSpawned()
			&& World.getInstance().findObject(actor.getObjectId()) == null;
	}

	private AcademyConditionalEffects072() { }
}
