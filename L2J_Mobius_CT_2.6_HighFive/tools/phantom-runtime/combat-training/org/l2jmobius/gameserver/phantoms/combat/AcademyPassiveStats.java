package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.conditions.Condition;
import org.l2jmobius.gameserver.model.conditions.ConditionGameTime;
import org.l2jmobius.gameserver.model.conditions.ConditionLogicAnd;
import org.l2jmobius.gameserver.model.conditions.ConditionLogicNot;
import org.l2jmobius.gameserver.model.conditions.ConditionLogicOr;
import org.l2jmobius.gameserver.model.conditions.ConditionPlayerCp;
import org.l2jmobius.gameserver.model.conditions.ConditionPlayerHp;
import org.l2jmobius.gameserver.model.conditions.ConditionPlayerMp;
import org.l2jmobius.gameserver.model.conditions.ConditionPlayerState;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerState;
import org.l2jmobius.gameserver.model.conditions.ConditionUsingItemType;
import org.l2jmobius.gameserver.model.conditions.ConditionUsingSlotType;
import org.l2jmobius.gameserver.model.effects.AbstractEffect;
import org.l2jmobius.gameserver.model.effects.EffectFlag;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.model.stats.Stat;
import org.l2jmobius.gameserver.model.stats.functions.AbstractFunction;
import org.l2jmobius.gameserver.model.stats.functions.FuncTemplate;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** The ordinary passive stat result on one prepared, unpublished stock actor. */
final class AcademyPassiveStats
{
	static final String SCHEMA = "ACADEMY_PASSIVE_STATS/5";
	private static final Set<Stat> STATS = EnumSet.of(Stat.POWER_ATTACK, Stat.MAGIC_ATTACK, Stat.POWER_DEFENCE, Stat.MAGIC_DEFENCE,
		Stat.MAX_HP, Stat.MAX_MP, Stat.MAX_CP, Stat.POWER_ATTACK_SPEED, Stat.MOVE_SPEED, Stat.MAGIC_ATTACK_SPEED,
		Stat.ACCURACY_COMBAT, Stat.EVASION_RATE, Stat.CRITICAL_RATE, Stat.MCRITICAL_RATE, Stat.SHIELD_DEFENCE,
		Stat.REGENERATE_HP_RATE, Stat.REGENERATE_MP_RATE, Stat.REGENERATE_CP_RATE);
	private static final Set<String> FUNCTIONS = Set.of("FuncAdd", "FuncSub", "FuncMul", "FuncDiv", "FuncSet");

	record Contrast(Map<String, Double> without, Map<String, Double> with)
	{
		Contrast
		{
			without = Collections.unmodifiableMap(new TreeMap<>(without));
			with = Collections.unmodifiableMap(new TreeMap<>(with));
		}
	}

	record FixtureResult(String disposition, String equipment, int weapon, Contrast contrast)
	{
		String values()
		{
			if (contrast == null) { return "-"; }
			return contrast.with().entrySet().stream().map(entry -> entry.getKey() + ":"
				+ Double.toHexString(contrast.without().get(entry.getKey())) + ":" + Double.toHexString(entry.getValue()))
				.collect(Collectors.joining(";"));
		}
	}

	static FixtureResult onFixture(AcademyObjectivePlan.Objective objective, AcademyCampaign.Recipe recipe, Skill rank) throws IOException
	{
		return onFixture(objective, recipe, rank, false);
	}

	static FixtureResult onFixture(AcademyObjectivePlan.Objective objective, AcademyCampaign.Recipe recipe, Skill rank, boolean night) throws IOException
	{
		if (recipe == null || !stockDefinition(rank) || !objective.blindFixturePin().isEmpty() || !objective.matchesFixture(recipe)
			|| !objective.component() || !objective.single()
			|| objective.itemId() != 0 || !objective.linkedSource().isEmpty() || objective.first() != rank.getId()
			|| objective.firstRank() != rank.getLevel()) { return refused("MODEL_SCOPE"); }
		try
		{
			return ConditionGameTime.withStockCaptureNight(night, () -> AcademyActors.readDetachedOrdinaryOwner(recipe, objective.distance(), objective.weaponFamily(), actor ->
			{
				final var values = onDetachedActor(actor, rank);
				if (values.isEmpty()) { return refused("UNACQUIRED_OR_UNSTABLE_RANK"); }
				final var weapon = actor.getActiveWeaponItem();
				return new FixtureResult("COMPUTED_PRE_SPAWN", AcademyMechanics.equipmentFingerprint(actor),
					weapon == null ? 0 : weapon.getId(), values.orElseThrow());
			}));
		}
		catch (AcademyActors.Unsupported unavailable)
		{
			if (unavailable.getSuppressed().length != 0) { throw new IOException("ACADEMY_PASSIVE_FIXTURE_CLEANUP", unavailable); }
			return refused(unavailable.getMessage().split(":", 2)[0]);
		}
		catch (Exception failure) { throw new IOException("ACADEMY_PASSIVE_FIXTURE " + objective.id(), failure); }
	}

	private static FixtureResult refused(String reason) { return new FixtureResult(reason, "-", 0, null); }

	static boolean stockDefinition(Skill skill)
	{
		return numericDefinition(skill, true);
	}

	static boolean calculatorDefinition(Skill skill)
	{
		return numericDefinition(skill, false) && AcademyMechanics.bindings(skill).stream().noneMatch(b -> b.absorbsFromAttack()
			|| b.mechanism() == AcademyMechanics.Mechanism.PROC || b.mechanism() == AcademyMechanics.Mechanism.REFLECT
			|| b.mechanism() == AcademyMechanics.Mechanism.TRANSFER_DAMAGE);
	}

	/** Only stock trait handlers write these arrays. Other passive lifecycle effects keep native discovery. */
	static boolean traitDefinition(Skill skill)
	{
		if (skill == null || !skill.isPassive() || skill.isGMSkill() || skill.isTransformation() || skill.isTriggeredSkill()
			|| skill.hasCastPreconditions() || skill.hasItemCastPreconditions() || skill.getTargetType() != TargetType.SELF
			|| skill.getStatFunctionTemplates() != null && !skill.getStatFunctionTemplates().isEmpty() || !skill.hasEffects(EffectScope.PASSIVE))
		{ return false; }
		for (var scope : EffectScope.values())
		{
			if (scope != EffectScope.PASSIVE && skill.hasEffects(scope)) { return false; }
		}
		return skill.getEffects(EffectScope.PASSIVE).stream().allMatch(effect ->
		{
			final String name = effect.getClass().getName();
			return (name.equals("handlers.skill.effects.AttackTrait") || name.equals("handlers.skill.effects.DefenceTrait"))
				&& !effect.hasAttachCondition() && effect.getTicks() == 0 && effect.getEffectFlags() == EffectFlag.NONE.getMask()
				&& (effect.getFuncTemplates() == null || effect.getFuncTemplates().isEmpty());
		});
	}

	/** Identify what the ordinary native passive observer can completely account for. */
	static String bookObservation(Skill skill)
	{
		return openingObservation(skill, false, false, false);
	}

	static String openingObservation(Skill skill, boolean option, boolean equipment, boolean playerOpponent)
	{
		if (!calculatorDefinition(skill) || skill.getTargetType() != TargetType.SELF
			|| AcademyMechanics.bindings(skill).stream().anyMatch(binding -> !binding.researchable())) { return ""; }
		final var functions = functions(skill);
		if (functions.isEmpty() || functions.stream().anyMatch(f -> !observed(f.getStat(), option, equipment, playerOpponent)))
		{ return ""; }
		// The operands and actual conditions still come from the stock calculator. Group only by dependencies.
		return functions.stream().map(f -> dependency(f.getAttachCondition()) + "/" + dependency(f.getApplyCondition()))
			.distinct().sorted().collect(Collectors.joining("+"));
	}

	static String program(Skill skill)
	{
		if (!calculatorDefinition(skill) || skill.getTargetType() != TargetType.SELF
			|| AcademyMechanics.bindings(skill).stream().anyMatch(binding -> !binding.researchable())) { return ""; }
		final var functions = functions(skill);
		if (functions.stream().anyMatch(func -> func.getStat().name().length() > 37)) { return ""; }
		return functions.stream().map(func -> func.getFunctionName() + "/" + dependency(func.getAttachCondition())
			+ "/" + dependency(func.getApplyCondition())).distinct().sorted().collect(Collectors.joining("+"));
	}

	private static ArrayList<FuncTemplate> functions(Skill skill)
	{
		final var functions = new ArrayList<FuncTemplate>();
		if (skill.getStatFunctionTemplates() != null) { functions.addAll(skill.getStatFunctionTemplates()); }
		if (skill.hasEffects(EffectScope.PASSIVE))
		{
			skill.getEffects(EffectScope.PASSIVE).forEach(effect -> functions.addAll(effect.getFuncTemplates()));
		}
		return functions;
	}

	/** Query the native calculator at a caller's explicit base, target and action. */
	static Map<Stat, Double> programValues(Player actor, Skill rank, double base, Creature target, Skill action)
	{
		return programValues(actor, functions(rank), base, target, action);
	}

	private static Map<Stat, Double> programValues(Creature actor, List<FuncTemplate> functions, double base, Creature target, Skill action)
	{
		final var result = new java.util.EnumMap<Stat, Double>(Stat.class);
		functions.stream().map(FuncTemplate::getStat).distinct()
			.forEach(stat -> result.put(stat, actor.calcStat(stat, base, target, action)));
		return result;
	}

	/** Two stock calculator inputs for parity. Evaluate actual combat calls with their own inputs. */
	static Map<String, Double> programSnapshot(Player actor, Skill rank)
	{
		return programSnapshot(actor, functions(rank));
	}

	static Map<String, Double> programSnapshot(Creature actor, List<FuncTemplate> functions)
	{
		return programSnapshot(actor, functions, null);
	}

	static Map<String, Double> programSnapshot(Creature actor, List<FuncTemplate> functions, Creature target)
	{
		final var result = new TreeMap<String, Double>();
		programValues(actor, functions, 0, target, null).forEach((stat, value) -> result.put("CALC0_" + stat.name(), value));
		programValues(actor, functions, 1, target, null).forEach((stat, value) -> result.put("CALC1_" + stat.name(), value));
		return result;
	}

	private static boolean observed(Stat stat, boolean option, boolean equipment, boolean playerOpponent)
	{
		return switch (stat)
		{
			case POWER_ATTACK, MAGIC_ATTACK, POWER_DEFENCE, MAGIC_DEFENCE, MAX_HP, MAX_MP, MAX_CP, POWER_ATTACK_SPEED, MOVE_SPEED -> true;
			case MAGIC_ATTACK_SPEED, ACCURACY_COMBAT, EVASION_RATE, CRITICAL_RATE, MCRITICAL_RATE, SHIELD_DEFENCE,
				REGENERATE_HP_RATE, REGENERATE_MP_RATE, REGENERATE_CP_RATE -> option || equipment;
			case ATTACK_COUNT_MAX, FIRE_RES, WATER_RES, WIND_RES, EARTH_RES, HOLY_RES, DARK_RES -> equipment;
			case PVP_PHYSICAL_DEF, PVP_PHYS_SKILL_DEF, PVP_MAGICAL_DEF, PVP_PHYSICAL_DMG, PVP_PHYS_SKILL_DMG, PVP_MAGICAL_DMG ->
				equipment && playerOpponent;
			default -> false;
		};
	}

	private static String dependency(Condition condition)
	{
		if (condition == null) { return "CONSTANT"; }
		if (condition instanceof ConditionLogicAnd and)
		{ return Arrays.stream(and.conditions).map(AcademyPassiveStats::dependency).collect(Collectors.joining(",", "AND(", ")")); }
		if (condition instanceof ConditionLogicOr or)
		{ return Arrays.stream(or.conditions).map(AcademyPassiveStats::dependency).collect(Collectors.joining(",", "OR(", ")")); }
		return condition.getClass().getSimpleName();
	}

	private static boolean numericDefinition(Skill skill, boolean legacyStats)
	{
		if (skill == null || !skill.isPassive() || skill.isGMSkill() || skill.isTransformation() || skill.isTriggeredSkill()
			|| skill.hasCastPreconditions() || skill.hasItemCastPreconditions()) { return false; }
		for (var scope : EffectScope.values())
		{
			if (scope != EffectScope.PASSIVE && skill.hasEffects(scope)) { return false; }
		}
		final var direct = skill.getStatFunctionTemplates();
		if (direct != null && !direct.stream().allMatch(func -> numeric(func, legacyStats))) { return false; }
		if (!skill.hasEffects(EffectScope.PASSIVE)) { return direct != null && !direct.isEmpty(); }
		return skill.getEffects(EffectScope.PASSIVE).stream().allMatch(effect ->
		{
			final var functions = effect.getFuncTemplates();
			return effect.getClass().getName().equals("handlers.skill.effects.Buff") && !effect.hasAttachCondition()
				&& effect.getTicks() == 0 && effect.getEffectFlags() == EffectFlag.NONE.getMask()
				&& functions != null && !functions.isEmpty() && functions.stream().allMatch(func -> numeric(func, legacyStats));
		});
	}

	private static boolean numeric(FuncTemplate func, boolean legacyStats)
	{
		return (!legacyStats || STATS.contains(func.getStat())) && finiteArithmetic(func)
			&& modelCondition(func.getAttachCondition(), false) && modelCondition(func.getApplyCondition(), true);
	}

	private static boolean finiteArithmetic(FuncTemplate func)
	{
		return FUNCTIONS.contains(func.getFunctionName()) && Double.isFinite(func.getValue())
			&& (!func.getFunctionName().equals("FuncDiv") || func.getValue() != 0);
	}

	enum Resource { HP, MP, CP, RESTING, LOCOMOTION, FACING, NEGATED_GEAR }

	/** Read the pinned stock AST's dependencies. Evaluation always goes through the native functions. */
	private static final class ConditionOperands
	{
		static final java.lang.invoke.VarHandle STATE = field(ConditionPlayerState.class, "_check", PlayerState.class);
		static final java.lang.invoke.VarHandle NEGATED = field(ConditionLogicNot.class, "_condition", Condition.class);

		private static java.lang.invoke.VarHandle field(Class<?> owner, String name, Class<?> type)
		{
			try
			{
				return java.lang.invoke.MethodHandles.privateLookupIn(owner, java.lang.invoke.MethodHandles.lookup()).findVarHandle(owner, name, type);
			}
			catch (ReflectiveOperationException | RuntimeException incompatible) { return null; }
		}
	}

	/** Attachment keeps its original contract. Only query-time conditions may use current resources. */
	static Set<Resource> resourceFunctionPayload(AbstractEffect effect)
	{
		final var functions = effect.getFuncTemplates();
		if (functions == null || functions.isEmpty()) { return Set.of(); }
		final var found = EnumSet.noneOf(Resource.class);
		for (var func : functions)
		{
			if (!finiteArithmetic(func) || !modelCondition(func.getAttachCondition(), false)
				|| !queryCondition(func.getApplyCondition(), found)) { return Set.of(); }
		}
		// Resource percentage reads may query these calculators recursively.
		if (functions.stream().map(FuncTemplate::getStat).anyMatch(stat -> stat == Stat.MAX_HP || stat == Stat.MAX_MP || stat == Stat.MAX_CP))
		{ return Set.of(); }
		return Set.copyOf(found);
	}

	private static boolean queryCondition(Condition condition, Set<Resource> resources)
	{
		if (modelCondition(condition, true)) { return true; }
		final var type = condition.getClass();
		if (type == ConditionPlayerHp.class) { resources.add(Resource.HP); return true; }
		if (type == ConditionPlayerMp.class) { resources.add(Resource.MP); return true; }
		if (type == ConditionPlayerCp.class) { resources.add(Resource.CP); return true; }
		if (type == ConditionPlayerState.class && ConditionOperands.STATE != null)
		{
			final var state = switch ((PlayerState) ConditionOperands.STATE.get(condition))
			{
				case RESTING -> Resource.RESTING;
				case RUNNING, MOVING, STANDING -> Resource.LOCOMOTION;
				case BEHIND, FRONT -> Resource.FACING;
				default -> null;
			};
			if (state == null) { return false; }
			resources.add(state);
			return true;
		}
		if (type == ConditionLogicNot.class && ConditionOperands.NEGATED != null
			&& ConditionOperands.NEGATED.get(condition) instanceof ConditionUsingItemType item && item.getClass() == ConditionUsingItemType.class)
		{
			resources.add(Resource.NEGATED_GEAR);
			return true;
		}
		if (type == ConditionLogicAnd.class)
		{ return Arrays.stream(((ConditionLogicAnd) condition).conditions).allMatch(child -> queryCondition(child, resources)); }
		if (type == ConditionLogicOr.class)
		{ return Arrays.stream(((ConditionLogicOr) condition).conditions).allMatch(child -> queryCondition(child, resources)); }
		return false;
	}

	static boolean stockFunctionPayload(AbstractEffect effect)
	{
		return effect.getFuncTemplates() != null && !effect.getFuncTemplates().isEmpty()
			&& effect.getFuncTemplates().stream().allMatch(func -> numeric(func, false));
	}

	private static boolean modelCondition(Condition condition, boolean clockAllowed)
	{
		if (condition == null) { return true; }
		final var type = condition.getClass();
		if (type.equals(ConditionUsingItemType.class) || type.equals(ConditionUsingSlotType.class)) { return true; }
		if (type.equals(ConditionGameTime.class)) { return clockAllowed; }
		if (type.equals(ConditionLogicAnd.class))
		{ return Arrays.stream(((ConditionLogicAnd) condition).conditions).allMatch(child -> modelCondition(child, clockAllowed)); }
		if (type.equals(ConditionLogicOr.class))
		{ return Arrays.stream(((ConditionLogicOr) condition).conditions).allMatch(child -> modelCondition(child, clockAllowed)); }
		return false;
	}

	/** Contrast used by ordinary native receipts, with the existing skill lifecycle. */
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
		return stockDefinition(rank) ? calculatorContrast(actor, rank, () -> AcademyScenario066.optionStats(actor)) : Optional.empty();
	}

	/** Use the actor's actual calculator owners and the requested stock observation getters. */
	static Optional<Contrast> calculatorContrast(Player actor, Skill rank, Supplier<Map<String, Double>> snapshot)
	{
		if (!detached(actor, rank)) { return Optional.empty(); }
		final var owners = calculatorOwners(actor, rank);
		if (owners.isEmpty()) { return Optional.empty(); }
		final var initial = snapshot.get();
		final double hp = actor.getCurrentHp(), mp = actor.getCurrentMp(), cp = actor.getCurrentCp();
		final var without = actor.getStat().readAcademyStatsWithout(owners, snapshot);
		return without.filter(values -> actor.getKnownSkill(rank.getId()) == rank
			&& initial.equals(snapshot.get()) && actor.getCurrentHp() == hp && actor.getCurrentMp() == mp
			&& actor.getCurrentCp() == cp && initial.values().stream().allMatch(Double::isFinite)
			&& values.values().stream().allMatch(Double::isFinite)).map(values -> new Contrast(values, initial));
	}

	private static Set<Object> calculatorOwners(Player actor, Skill rank)
	{
		final var owners = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());
		owners.add(rank);
		for (var info : actor.getEffectList().getPassives())
		{
			if (info.getSkill().getId() != rank.getId()) { continue; }
			if (info.getSkill() != rank) { return Set.of(); }
			owners.addAll(info.getEffects());
		}
		return owners;
	}

	/** An inactive installed program has no functions that can act on this paperdoll with any combat target or base. */
	static boolean inactiveProgram(Player actor, Skill rank)
	{
		if (!calculatorDefinition(rank) || actor.getKnownSkill(rank.getId()) != rank) { return false; }
		final var owners = calculatorOwners(actor, rank);
		if (owners.isEmpty()) { return false; }
		// Use the native factories as well as the installed calculators. A missing registration alone proves nothing.
		if (rank.getStatFuncs(null, actor).stream().anyMatch(function -> canContribute(actor, function))
			|| rank.hasEffects(EffectScope.PASSIVE) && rank.getEffects(EffectScope.PASSIVE).stream()
				.flatMap(effect -> effect.getStatFuncs(actor, actor, rank).stream()).anyMatch(function -> canContribute(actor, function)))
		{ return false; }
		for (var calculator : actor.getCalculators())
		{
			if (calculator == null) { continue; }
			for (var function : calculator.getFunctions())
			{
				if (owners.contains(function.getFuncOwner()) && canContribute(actor, function)) { return false; }
			}
		}
		return true;
	}

	private static boolean canContribute(Player actor, AbstractFunction function)
	{
		final var condition = function.getApplyCond();
		return !function.getClass().getPackageName().equals(AbstractFunction.class.getPackageName())
			|| !FUNCTIONS.contains(function.getClass().getSimpleName())
			|| condition == null || !modelCondition(condition, false) || condition.test(actor, null, (Skill) null);
	}

	static Optional<Contrast> traitContrast(Player actor, Skill rank, Supplier<Map<String, Double>> snapshot)
	{
		if (!traitDefinition(rank) || !detached(actor, rank)) { return Optional.empty(); }
		final var initial = snapshot.get();
		final String gear = AcademyMechanics.equipmentFingerprint(actor);
		final double hp = actor.getCurrentHp(), mp = actor.getCurrentMp(), cp = actor.getCurrentCp();
		final var pair = compare(actor, rank, snapshot, restored -> actor.addSkill(restored, false));
		return pair != null && initial.equals(pair.with()) && initial.equals(snapshot.get())
			&& pair.without().values().stream().allMatch(Double::isFinite) && initial.values().stream().allMatch(Double::isFinite)
			&& detached(actor, rank) && gear.equals(AcademyMechanics.equipmentFingerprint(actor))
			&& actor.getCurrentHp() == hp && actor.getCurrentMp() == mp && actor.getCurrentCp() == cp
			? Optional.of(pair) : Optional.empty();
	}

	private static boolean detached(Player actor, Skill rank)
	{
		return DatabaseFactory.isDisabledForProcess() && !actor.isSpawned()
			&& World.getInstance().findObject(actor.getObjectId()) == null
			&& actor.getNativeWorkOwner() != null && actor.getNativeWorkOwner().isCurrent() && !actor.getNativeWorkOwner().sealed()
			&& !actor.isTransformed() && !actor.isMounted() && !actor.isAlikeDead() && !actor.isInCombat() && actor.getParty() == null
			&& actor.getKnownSkill(rank.getId()) == rank;
	}

	private AcademyPassiveStats() { }
}
