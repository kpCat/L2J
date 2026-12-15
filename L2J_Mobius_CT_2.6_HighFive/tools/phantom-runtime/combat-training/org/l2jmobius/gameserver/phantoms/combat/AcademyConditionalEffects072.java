package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.handler.EffectHandler;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.effects.AbstractEffect;
import org.l2jmobius.gameserver.model.effects.EffectFlag;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.model.stats.TraitType;
import org.l2jmobius.gameserver.model.stats.functions.AbstractFunction;

/**
 * Evaluate an admitted instantaneous state transition on private actors. The loaded
 * stock effect uses the actual rank parameters, calculators, book and current
 * resources. A caller must supply the impact state and resolve recipient/scope
 * outside this evaluator. Its output carries no cast, timer or course evidence.
 */
final class AcademyConditionalEffects072
{
	static final String SCHEMA = "ACADEMY_STOCK_CONDITIONAL_INSTANT_STATE/1";
	static final String TRAIT_STATE = "ACADEMY_STOCK_CONDITIONAL_TRAIT_STATE/1";
	static final String TRAIT_CALCULATOR_STATE = "ACADEMY_STOCK_CONDITIONAL_TRAIT_CALCULATOR_STATE/1";
	static final String CALCULATOR_PAYLOAD = "ACADEMY_STOCK_ADMITTED_CALCULATOR_PAYLOAD/1";
	static final String RESOURCE_CALCULATOR_PAYLOAD = "ACADEMY_STOCK_ADMITTED_RESOURCE_CALCULATOR_PAYLOAD/1";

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
	record CalculatorCallback(EffectScope scope, int index, String handler, Set<AcademyPassiveStats.Resource> resources)
	{
		String schema() { return resources.isEmpty() ? CALCULATOR_PAYLOAD : RESOURCE_CALCULATOR_PAYLOAD; }
		String contract() { return schema() + "/" + scope + "/" + handler; }
	}

	static String calculatorFamily(EffectScope scope, String handler)
	{
		return handler + "/" + (scope == EffectScope.PASSIVE ? "PASSIVE" : "ACTIVE");
	}
	record TraitCallback(int index, String handler, boolean calculator)
	{
		String contract() { return traitSchema(calculator) + "/ADMITTED_PASSIVE/" + handler; }
	}

	static String traitSchema(boolean calculator) { return calculator ? TRAIT_CALCULATOR_STATE : TRAIT_STATE; }

	record TraitCell(float attack, int attackCount, float defence, int defenceCount, int immunity)
	{
		boolean valid()
		{
			return Float.isFinite(attack) && Float.isFinite(defence) && attackCount >= 0 && defenceCount >= 0 && immunity >= 0;
		}
	}

	record TraitState(List<TraitCell> cells)
	{
		TraitState { cells = List.copyOf(cells); }

		static TraitState capture(Creature recipient)
		{
			final var stats = recipient.getStat();
			final var snapshot = new ArrayList<TraitCell>();
			for (var trait : TraitType.values())
			{
				final int i = trait.ordinal();
				snapshot.add(new TraitCell(stats.getAttackTraits()[i], stats.getAttackTraitsCount()[i],
					stats.getDefenceTraits()[i], stats.getDefenceTraitsCount()[i], stats.getTraitsInvul()[i]));
			}
			return new TraitState(snapshot);
		}

		private boolean valid() { return cells.size() == TraitType.values().length && cells.stream().allMatch(TraitCell::valid); }

		private void install(Player recipient)
		{
			final var stats = recipient.getStat();
			for (int i = 0; i < cells.size(); i++)
			{
				final var cell = cells.get(i);
				stats.getAttackTraits()[i] = cell.attack();
				stats.getAttackTraitsCount()[i] = cell.attackCount();
				stats.getDefenceTraits()[i] = cell.defence();
				stats.getDefenceTraitsCount()[i] = cell.defenceCount();
				stats.getTraitsInvul()[i] = cell.immunity();
			}
		}
	}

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

	/** Numeric payload of the stock declarative effect, conditional on native admission. */
	static Optional<CalculatorCallback> calculatorCallback(Skill rank, EffectScope scope, int index)
	{
		return calculatorCallback(rank, scope, index, false);
	}

	/** The active resource proof uses the owner's calculator after this self-targeted slot is admitted. */
	static boolean ownerResourceScope(Skill rank, EffectScope scope)
	{
		return rank.isPassive() ? scope == EffectScope.PASSIVE
			: rank.isActive() && (scope == EffectScope.SELF
				|| scope == EffectScope.GENERAL && rank.getTargetType() == TargetType.SELF && !rank.isAOE());
	}

	static boolean linkedFacingScope(Skill rank, EffectScope scope)
	{
		return rank.isActive() && scope == EffectScope.GENERAL && rank.getTargetType() == TargetType.SERVITOR && !rank.isAOE();
	}

	static Optional<CalculatorCallback> calculatorCallback(Skill rank, EffectScope scope, int index, boolean currentResources)
	{
		if (rank == null || scope == null || index < 0 || rank.isGMSkill() || !rank.hasEffects(scope)
			|| index >= rank.getEffects(scope).size()) { return Optional.empty(); }
		final var effect = rank.getEffects(scope).get(index);
		final var handler = effect.getName();
		final boolean supported = (handler.equals("Buff") || handler.equals("Debuff"))
			&& effect.getClass() == EffectHandler.getInstance().getHandler(handler)
			&& !effect.isInstant() && effect.getTicks() == 0 && effect.getEffectFlags() == EffectFlag.NONE.getMask();
		if (!supported) { return Optional.empty(); }
		if (AcademyPassiveStats.stockFunctionPayload(effect))
		{ return Optional.of(new CalculatorCallback(scope, index, handler, Set.of())); }
		final var resources = currentResources ? AcademyPassiveStats.resourceFunctionPayload(effect) : Set.<AcademyPassiveStats.Resource>of();
		return resources.isEmpty() ? Optional.empty() : Optional.of(new CalculatorCallback(scope, index, handler, resources));
	}

	/** Run the caller's normal stat query in the private calculator with one additional admitted slot. */
	static <T> Optional<T> admittedCalculator(Creature source, Creature recipient, Skill rank, CalculatorCallback callback, Supplier<T> read)
	{
		if (callback == null || rank == null || !Boolean.getBoolean("phantom.academy.standalone") || Boolean.getBoolean("phantom.academy.live")
			|| !DatabaseFactory.isDisabledForProcess() || !detachedCalculatorActor(source) || !detachedCalculatorActor(recipient)
			|| source.getInstanceId() != recipient.getInstanceId() || source != recipient && callback.scope() == EffectScope.SELF
			|| !callback.resources().isEmpty() && !(recipient instanceof Player) && !ownedLinkedFacing(source, recipient, rank, callback)
			|| AcademyMechanisticModel.rank(rank.getId(), rank.getLevel()) != rank
			|| calculatorCallback(rank, callback.scope(), callback.index(), !callback.resources().isEmpty()).filter(callback::equals).isEmpty())
		{ return Optional.empty(); }
		final var effect = rank.getEffects(callback.scope()).get(callback.index());
		if (!(recipient instanceof Player player))
		{
			// On unpublished NPC or linked scratch state these native single-function
			// operations have no packet audience, attachment or timer side effects.
			synchronized (recipient)
			{
				if (installedCalculatorOwner(recipient, effect)) { return Optional.empty(); }
				final var functions = effect.getStatFuncs(source, recipient, rank);
				try
				{
					functions.forEach(recipient::addStatFunc);
					return Optional.ofNullable(read.get());
				}
				finally { functions.reversed().forEach(recipient::removeStatFunc); }
			}
		}
		final var result = new AtomicReference<T>();
		PlayerNativeWork.run(player, callback.schema(), () ->
		{
			if (installedCalculatorOwner(recipient, effect)) { return; }
			final var functions = effect.getStatFuncs(source, recipient, rank);
			result.set(functions.isEmpty() ? read.get() : recipient.getStat().readAcademyStatsWith(functions, read).orElse(null));
		});
		return Optional.ofNullable(result.get());
	}

	private static boolean ownedLinkedFacing(Creature source, Creature recipient, Skill rank, CalculatorCallback callback)
	{
		return source instanceof Player owner && recipient instanceof org.l2jmobius.gameserver.model.actor.instance.Servitor summon
			&& owner.getSummon() == summon && summon.getOwner() == owner && linkedFacingScope(rank, callback.scope())
			&& callback.handler().equals("Buff") && callback.resources().equals(Set.of(AcademyPassiveStats.Resource.FACING));
	}

	private static boolean installedCalculatorOwner(Creature recipient, AbstractEffect effect)
	{
		for (var calculator : recipient.getCalculators())
		{
			if (calculator != null && java.util.Arrays.stream(calculator.getFunctions())
				.anyMatch(function -> function.getFuncOwner() == effect)) { return true; }
		}
		return false;
	}

	private static boolean detachedCalculatorActor(Creature actor)
	{
		return actor instanceof Player player ? detached(player) : actor != null && !actor.isSpawned()
			&& World.getInstance().findObject(actor.getObjectId()) == null;
	}

	static Optional<TraitCallback> passiveTraitCallback(Skill rank, EffectScope scope, int index)
	{
		if (rank == null || !rank.isPassive() || rank.isGMSkill() || scope != EffectScope.PASSIVE || !rank.hasEffects(scope))
		{ return Optional.empty(); }
		final var effects = rank.getEffects(scope);
		if (index < 0 || index >= effects.size()) { return Optional.empty(); }
		final var effect = effects.get(index);
		final String handler = effect.getName();
		final boolean calculator = effect.getFuncTemplates() != null && !effect.getFuncTemplates().isEmpty();
		return (handler.equals("AttackTrait") || handler.equals("DefenceTrait"))
			&& effect.getClass() == EffectHandler.getInstance().getHandler(handler)
			&& !effect.isInstant() && effect.getTicks() == 0 && effect.getEffectFlags() == EffectFlag.NONE.getMask()
			&& (!calculator || AcademyPassiveStats.stockFunctionPayload(effect))
			? Optional.of(new TraitCallback(index, handler, calculator)) : Optional.empty();
	}

	/** Apply the loaded callback to the supplied trait frame on unpublished scratch state. */
	static Optional<TraitState> passiveTraitState(Player scratch, Skill rank, TraitCallback callback, TraitState input, boolean attach)
	{
		if (!boundTraitInput(scratch, rank, callback, input)) { return Optional.empty(); }
		final var modeled = new TraitState[1];
		PlayerNativeWork.run(scratch, TRAIT_STATE, () ->
		{
			final var effect = rank.getEffects(EffectScope.PASSIVE).get(callback.index());
			final var original = TraitState.capture(scratch);
			final var resources = State.of(scratch);
			input.install(scratch);
			try
			{
				if (attach) { effect.onStart(scratch, scratch, rank); }
				else { effect.onExit(scratch, scratch, rank); }
				final var result = TraitState.capture(scratch);
				if (result.valid() && resources.equals(State.of(scratch))) { modeled[0] = result; }
			}
			finally { original.install(scratch); }
		});
		return Optional.ofNullable(modeled[0]);
	}

	/** Query the normal calculator using the projected trait frame and the exact admitted functions. */
	static <T> Optional<T> passiveTraitCalculator(Player scratch, Skill rank, TraitCallback callback, TraitState frame,
		boolean attached, Supplier<T> query)
	{
		if (!boundTraitInput(scratch, rank, callback, frame) || !callback.calculator()) { return Optional.empty(); }
		final var modeled = new AtomicReference<T>();
		PlayerNativeWork.run(scratch, TRAIT_CALCULATOR_STATE, () ->
		{
			final var original = TraitState.capture(scratch);
			frame.install(scratch);
			try
			{
				final List<AbstractFunction> functions = attached
					? rank.getEffects(EffectScope.PASSIVE).get(callback.index()).getStatFuncs(scratch, scratch, rank) : List.of();
				modeled.set(functions.isEmpty() ? query.get() : scratch.getStat().readAcademyStatsWith(
					functions, query).orElse(null));
			}
			finally { original.install(scratch); }
		});
		return Optional.ofNullable(modeled.get());
	}

	private static boolean boundTraitInput(Player scratch, Skill rank, TraitCallback callback, TraitState input)
	{
		return scratch != null && rank != null && callback != null && input != null && input.valid()
			&& Boolean.getBoolean("phantom.academy.standalone") && !Boolean.getBoolean("phantom.academy.live")
			&& DatabaseFactory.isDisabledForProcess() && detached(scratch) && AcademyMechanisticModel.rank(rank.getId(), rank.getLevel()) == rank
			&& passiveTraitCallback(rank, EffectScope.PASSIVE, callback.index()).filter(callback::equals).isPresent();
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
