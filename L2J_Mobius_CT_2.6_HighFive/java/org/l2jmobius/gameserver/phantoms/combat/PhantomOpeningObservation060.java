package org.l2jmobius.gameserver.phantoms.combat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.function.Predicate;

import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.enums.npc.AIType;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.item.enums.ShotType;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.itemcontainer.Inventory;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalDecision.OrdinaryBoundary;

/** A bounded record of what was present, independent of whether it can be replayed. */
final class PhantomOpeningObservation060
{
	private static final int LIMIT = 64, MAX_ENCODED = 8192;

	enum State
	{
		ACTOR_DEAD, ACTOR_INVULNERABLE, ACTOR_ATTACK_IN_PROGRESS, ACTOR_CAST_IN_PROGRESS, ACTOR_MOVING,
		ACTOR_QUEUED_CAST, ACTOR_DISABLED, ACTOR_NO_WEAPON, ACTOR_PARTY, ACTOR_COMPANION, ACTOR_MOUNTED,
		ACTOR_TRANSFORMED, ACTOR_STORE, ACTOR_SITTING, ACTOR_TELEPORT, ACTOR_ELEMENTAL_WEAPON, NONWORLD_INSTANCE,
		NPC_DEAD, NPC_INVULNERABLE, NPC_CAST_IN_PROGRESS, NPC_MOVING, NPC_TELEPORT, NPC_PHYSICALLY_MUTED,
		NPC_SPECIAL_TEMPLATE, NPC_GROUP, NPC_CP, NPC_OFFHAND, NPC_SHOT, NPC_AI, NPC_WEAPON,
		NPC_ATTACK_IN_PROGRESS, NPC_KNOWN_PENDING
	}
	private static final java.util.Set<String> SCENE_REASONS = java.util.Arrays.stream(State.values()).map(Enum::name)
		.collect(java.util.stream.Collectors.toUnmodifiableSet());

	enum ActionState { READY, OUT_OF_RANGE, REUSE, RESOURCE, NATIVE_CONDITION, UNMODELED, INAPPLICABLE, UNINSPECTED }
	enum EffectState { FIXED_STATS, DEATH_ONLY, EXPIRES, UNMODELED }
	record ActionFact(int skill, int rank, boolean controller, ActionState state) { }
	record EffectFact(int skill, int rank, int seconds, EffectState state) { }
	record NpcSkill(int skill, int rank, boolean readyNow) { }
	record Gear(int slot, int item, int enchant, long count) { }
	record Facts(int profession, int level, int weapon, int npc, int npcLevel, OrdinaryBoundary boundary, long scene,
		double hp, double maxHp, double mp, double maxMp, double enemyHp, double enemyMp, double distance,
		List<Gear> gear, List<ActionFact> actions, List<EffectFact> actorEffects, List<EffectFact> npcEffects,
		List<NpcSkill> npcSkills, boolean complete)
	{
		Facts
		{
			gear = List.copyOf(gear);
			actions = List.copyOf(actions);
			actorEffects = List.copyOf(actorEffects);
			npcEffects = List.copyOf(npcEffects);
			npcSkills = List.copyOf(npcSkills);
		}

		String group() { return PhantomCombatScenarioGenerator.digest("demand060/" + profession + '/' + npc); }
		boolean has(State state) { return (scene & (1L << state.ordinal())) != 0; }
		boolean consistentSceneRefusal(String refusal)
		{
			return refusal == null || !SCENE_REASONS.contains(refusal) || has(State.valueOf(refusal));
		}
	}

	static Facts observe(Player actor, Monster npc, OrdinaryBoundary boundary, boolean normalAttack, Predicate<Skill> admitted)
	{
		return observe(actor, npc, boundary, normalAttack, admitted, 0);
	}

	static Facts observe(Player actor, Monster npc, OrdinaryBoundary boundary, boolean normalAttack, Predicate<Skill> admitted, long deadline)
	{
		final long now = System.nanoTime();
		final var states = scene(actor, npc);
		if (npc.getAttackEndTime() - now > 0) { states.add(State.NPC_ATTACK_IN_PROGRESS); }
		if (npc.observePendingNpcHit060(actor, now) != null) { states.add(State.NPC_KNOWN_PENDING); }
		long mask = 0;
		for (var state : states) { mask |= 1L << state.ordinal(); }
		final var gear = new ArrayList<Gear>();
		for (int slot = 0; slot < Inventory.PAPERDOLL_TOTALSLOTS; slot++)
		{
			final var item = actor.getInventory().getPaperdollItem(slot);
			if (item != null) { gear.add(new Gear(slot, item.getId(), item.getEnchantLevel(), item.getCount())); }
		}
		final var actorEffects = effects(actor);
		final var npcEffects = effects(npc);
		final var npcSkills = npcSkills(npc);
		final var actions = PhantomOpeningProjection060.inspectActions(actor, npc, normalAttack, admitted, deadline);
		final var held = actor.getActiveWeaponItem();
		return new Facts(actor.getActiveClass(), actor.getLevel(), held == null ? 0 : held.getId(), npc.getId(), npc.getLevel(),
			boundary, mask, actor.getCurrentHp(), actor.getMaxHp(), actor.getCurrentMp(), actor.getMaxMp(),
			npc.getCurrentHp(), npc.getCurrentMp(), actor.calculateDistance3D(npc), gear, actions,
			actorEffects, npcEffects, npcSkills, actions.size() < LIMIT && actions.stream().noneMatch(a -> a.state() == ActionState.UNINSPECTED)
				&& actorEffects.size() < LIMIT
				&& npcEffects.size() < LIMIT && npcSkills.size() < LIMIT);
	}

	static EnumSet<State> scene(Player actor, Monster npc)
	{
		final var states = EnumSet.noneOf(State.class);
		add(states, State.ACTOR_DEAD, actor.isAlikeDead());
		add(states, State.ACTOR_INVULNERABLE, actor.isInvul());
		add(states, State.ACTOR_ATTACK_IN_PROGRESS, actor.isAttackingNow() || actor.isRangeAttackingNow());
		add(states, State.ACTOR_CAST_IN_PROGRESS, actor.isCastingNow() || actor.isCastingSimultaneouslyNow());
		add(states, State.ACTOR_MOVING, actor.isMoving());
		add(states, State.ACTOR_QUEUED_CAST, actor.getQueuedSkill() != null);
		add(states, State.ACTOR_DISABLED, actor.isDisabled());
		add(states, State.ACTOR_NO_WEAPON, actor.getActiveWeaponInstance() == null || actor.getActiveWeaponItem() == null);
		add(states, State.ACTOR_PARTY, actor.isInParty());
		add(states, State.ACTOR_COMPANION, actor.getSummon() != null || actor.hasServitor());
		add(states, State.ACTOR_MOUNTED, actor.isMounted());
		add(states, State.ACTOR_TRANSFORMED, actor.isTransformed());
		add(states, State.ACTOR_STORE, actor.isInStoreMode());
		add(states, State.ACTOR_SITTING, actor.isSitting());
		add(states, State.ACTOR_TELEPORT, actor.isTeleporting());
		add(states, State.ACTOR_ELEMENTAL_WEAPON, actor.getAttackElement() >= 0);
		add(states, State.NONWORLD_INSTANCE, actor.getInstanceId() != 0 || npc.getInstanceId() != 0);
		add(states, State.NPC_DEAD, npc.isAlikeDead());
		add(states, State.NPC_INVULNERABLE, npc.isInvul());
		add(states, State.NPC_CAST_IN_PROGRESS, npc.isCastingNow() || npc.isCastingSimultaneouslyNow());
		add(states, State.NPC_MOVING, npc.isMoving());
		add(states, State.NPC_TELEPORT, npc.isTeleporting());
		add(states, State.NPC_PHYSICALLY_MUTED, npc.isPhysicalMuted());
		add(states, State.NPC_SPECIAL_TEMPLATE, npc.isRaid() || npc.isChampion() || npc.isQuestMonster() || npc.getTemplate().isUndying());
		add(states, State.NPC_GROUP, npc.isMinion() || npc.isRaidMinion() || npc.hasMinions() || npc.getLeader() != null);
		add(states, State.NPC_CP, npc.getCurrentCp() != 0);
		add(states, State.NPC_OFFHAND, npc.getSecondaryWeaponItem() != null);
		add(states, State.NPC_SHOT, npc.getTemplate().getSoulShot() != 0 || npc.isChargedShot(ShotType.SOULSHOTS));
		add(states, State.NPC_AI, npc.getAiType() != AIType.FIGHTER && npc.getAiType() != AIType.BALANCED);
		add(states, State.NPC_WEAPON, npc.getAttackType() != WeaponType.FIST && !PhantomReserveShots055.supported(npc.getAttackType()));
		return states;
	}

	private static void add(EnumSet<State> states, State state, boolean present)
	{
		if (present) { states.add(state); }
	}

	static String alternativeRefusal(List<ActionFact> actions)
	{
		int ready = 0, controllerReady = 0;
		boolean unproven = actions.size() >= LIMIT, reuse = false;
		for (var action : actions)
		{
			if (action.state() == ActionState.READY)
			{
				ready++;
				if (action.controller()) { controllerReady++; }
			}
			unproven |= action.state() == ActionState.UNINSPECTED || action.controller() && action.state() == ActionState.UNMODELED;
			reuse |= action.controller() && action.state() == ActionState.REUSE;
		}
		if (controllerReady >= 2) { return null; }
		if (ready >= 2) { return "ALTERNATIVES_CONTROLLER_RESTRICTED"; }
		if (unproven) { return "ALTERNATIVES_NATIVE_OR_MODEL_UNPROVEN"; }
		if (reuse) { return "ALTERNATIVES_TEMPORARILY_UNAVAILABLE"; }
		return ready == 0 ? "NO_NATIVE_READY_ACTION" : "NO_SECOND_NATIVE_READY_ACTION";
	}

	static List<EffectFact> effects(Creature actor)
	{
		return actor.getEffectList().getEffects().stream().filter(effect -> effect.isInUse())
			.limit(LIMIT).map(effect -> new EffectFact(effect.getSkill().getId(), effect.getSkill().getLevel(),
				effect.getTime(), PhantomOpeningProjection060.effectState(effect)))
			.sorted(Comparator.comparingInt(EffectFact::skill).thenComparingInt(EffectFact::rank)).toList();
	}

	static List<NpcSkill> npcSkills(Monster npc)
	{
		// AttackableAI can reach skills after movement, HP thresholds, MP regeneration or cooldown.
		// Readiness at capture is useful evidence, but its absence does not prove the full route is basic-only.
		return npc.getTemplate().getSkills().values().stream().filter(Skill::isActive)
			.limit(LIMIT).map(skill -> new NpcSkill(skill.getId(), skill.getLevel(), skill.getMpConsume() < npc.getCurrentMp()
				&& !npc.isSkillDisabled(skill) && (skill.isStatic() || !(skill.isMagic() && npc.isMuted() || npc.isPhysicalMuted()))))
			.sorted(Comparator.comparingInt(NpcSkill::skill).thenComparingInt(NpcSkill::rank)).toList();
	}

	static String encode(Facts facts) throws IOException
	{
		final var bytes = new ByteArrayOutputStream();
		try (var out = new DataOutputStream(bytes))
		{
			out.writeInt(facts.profession()); out.writeInt(facts.level()); out.writeInt(facts.weapon());
			out.writeInt(facts.npc()); out.writeInt(facts.npcLevel()); out.writeByte(facts.boundary().ordinal());
			out.writeLong(facts.scene()); out.writeBoolean(facts.complete());
			out.writeDouble(facts.hp()); out.writeDouble(facts.maxHp()); out.writeDouble(facts.mp());
			out.writeDouble(facts.maxMp()); out.writeDouble(facts.enemyHp()); out.writeDouble(facts.enemyMp());
			out.writeDouble(facts.distance());
			out.writeByte(facts.gear().size());
			for (var gear : facts.gear())
			{
				out.writeByte(gear.slot()); out.writeInt(gear.item()); out.writeInt(gear.enchant()); out.writeLong(gear.count());
			}
			out.writeByte(facts.actions().size());
			for (var action : facts.actions())
			{
				out.writeInt(action.skill()); out.writeInt(action.rank()); out.writeBoolean(action.controller()); out.writeByte(action.state().ordinal());
			}
			writeEffects(out, facts.actorEffects());
			writeEffects(out, facts.npcEffects());
			out.writeByte(facts.npcSkills().size());
			for (var skill : facts.npcSkills())
			{
				out.writeInt(skill.skill()); out.writeInt(skill.rank()); out.writeBoolean(skill.readyNow());
			}
		}
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes.toByteArray());
	}

	static Facts decode(String encoded) throws IOException
	{
		if (encoded.length() > MAX_ENCODED) { throw invalid(); }
		try (var in = new DataInputStream(new ByteArrayInputStream(Base64.getUrlDecoder().decode(encoded))))
		{
			final int profession = nonnegative(in.readInt()), level = positive(in.readInt()), weapon = nonnegative(in.readInt());
			final int npc = positive(in.readInt()), npcLevel = positive(in.readInt());
			final var boundary = enumValue(OrdinaryBoundary.values(), in.readUnsignedByte());
			final long states = in.readLong();
			final boolean complete = in.readBoolean();
			if (states >>> State.values().length != 0) { throw invalid(); }
			final double hp = scalar(in), maxHp = scalar(in), mp = scalar(in), maxMp = scalar(in);
			final double enemyHp = scalar(in), enemyMp = scalar(in), distance = scalar(in);
			final var gear = new ArrayList<Gear>();
			final int gearCount = bounded(in, Inventory.PAPERDOLL_TOTALSLOTS);
			for (int i = 0; i < gearCount; i++)
			{
				final int slot = in.readUnsignedByte();
				if (slot >= Inventory.PAPERDOLL_TOTALSLOTS || i > 0 && slot <= gear.getLast().slot()) { throw invalid(); }
				final int item = positive(in.readInt()), enchant = nonnegative(in.readInt());
				final long count = in.readLong();
				if (count < 0) { throw invalid(); }
				gear.add(new Gear(slot, item, enchant, count));
			}
			final var actions = new ArrayList<ActionFact>();
			final int actionCount = bounded(in, LIMIT);
			for (int i = 0; i < actionCount; i++)
			{
				final int skill = nonnegative(in.readInt()), rank = nonnegative(in.readInt());
				if (i == 0 ? skill != 0 || rank != 0 : skill <= actions.getLast().skill() || rank == 0) { throw invalid(); }
				actions.add(new ActionFact(skill, rank, in.readBoolean(), enumValue(ActionState.values(), in.readUnsignedByte())));
			}
			final var actorEffects = readEffects(in);
			final var npcEffects = readEffects(in);
			final var npcSkills = new ArrayList<NpcSkill>();
			final int skillCount = bounded(in, LIMIT);
			for (int i = 0; i < skillCount; i++)
			{
				final int skill = positive(in.readInt());
				if (i > 0 && skill <= npcSkills.getLast().skill()) { throw invalid(); }
				npcSkills.add(new NpcSkill(skill, positive(in.readInt()), in.readBoolean()));
			}
			if (actionCount == 0 || in.read() != -1 || complete && (actionCount == LIMIT || actorEffects.size() == LIMIT
				|| actions.stream().anyMatch(action -> action.state() == ActionState.UNINSPECTED)
				|| npcEffects.size() == LIMIT || skillCount == LIMIT)) { throw invalid(); }
			final var facts = new Facts(profession, level, weapon, npc, npcLevel, boundary, states, hp, maxHp, mp, maxMp,
				enemyHp, enemyMp, distance, gear, actions, actorEffects, npcEffects, npcSkills, complete);
			if (!encode(facts).equals(encoded)) { throw invalid(); }
			return facts;
		}
		catch (RuntimeException malformed) { throw invalid(); }
	}

	private static void writeEffects(DataOutputStream out, List<EffectFact> effects) throws IOException
	{
		out.writeByte(effects.size());
		for (var effect : effects)
		{
			out.writeInt(effect.skill()); out.writeInt(effect.rank()); out.writeInt(effect.seconds()); out.writeByte(effect.state().ordinal());
		}
	}

	private static List<EffectFact> readEffects(DataInputStream in) throws IOException
	{
		final var effects = new ArrayList<EffectFact>();
		final int count = bounded(in, LIMIT);
		for (int i = 0; i < count; i++)
		{
			effects.add(new EffectFact(positive(in.readInt()), positive(in.readInt()), in.readInt(), enumValue(EffectState.values(), in.readUnsignedByte())));
		}
		return effects;
	}

	private static double scalar(DataInputStream in) throws IOException
	{
		final double value = in.readDouble();
		if (!Double.isFinite(value) || value < 0) { throw invalid(); }
		return value;
	}

	private static int bounded(DataInputStream in, int maximum) throws IOException
	{
		final int count = in.readUnsignedByte();
		if (count > maximum) { throw invalid(); }
		return count;
	}

	private static int nonnegative(int value) throws IOException
	{
		if (value < 0) { throw invalid(); }
		return value;
	}

	private static int positive(int value) throws IOException
	{
		if (value <= 0) { throw invalid(); }
		return value;
	}

	private static <E> E enumValue(E[] values, int ordinal) throws IOException
	{
		if (ordinal >= values.length) { throw invalid(); }
		return values[ordinal];
	}

	private static IOException invalid() { return new IOException("DEMAND_060_FACTS"); }

	private PhantomOpeningObservation060() { }
}
