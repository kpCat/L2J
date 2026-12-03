package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SplittableRandom;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.phantoms.background.L2jPhantomBackgroundAuthority;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundModel;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundModel.CastCycle;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundModel.Target;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.CombatFacts;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Acquisition;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Context;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Effects;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.Actor;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalCombat.Action;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalCombat.Effect;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalCombat.Kind;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalCombat.Scene;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionModel.SkillRef;

/** Stock scalar capture is confined to unpublished fixtures. Rollouts hold scalars only. */
public final class PhantomCombatScalarTraining
{
	static final int ROUTE = 1;
	static final int MAX_ACTIONS = 32;
	static final long MAX_MILLIS = 30_000;

	public enum Outcome { KILL, DEATH, RETREAT, LIMIT }
	public record Refusal(SkillRef rank, String reason) { }
	public record Observation(PhantomCombatKnowledge.Skill skill, Context context, double expected, double observed) { }
	public record Result(Outcome outcome, long millis, double hp, double mp, double enemyHp, int itemCost, List<Integer> actions,
		List<Observation> observations)
	{
		public Result
		{
			actions = List.copyOf(actions);
			observations = List.copyOf(observations);
		}
	}
	public record Trial(double startingHp, double startingMp, Result baseline, Result candidate) { }

	record Move(PhantomCombatKnowledge.Skill skill, int reuseGroup, Kind kind, CastCycle cycle,
		double mp, double forecast, Effects effects)
	{
		int id() { return skill == null ? 0 : skill.id(); }
	}

	public static final class Fixture
	{
		private final Actor _actor;
		private final Target _target;
		private final CombatFacts _combat;
		private final double _hp, _mp;
		private final SkillRef _buff;
		private final List<Move> _moves;
		private final List<Refusal> _refusals;
		private final String _catalog, _fingerprint;

		private Fixture(Actor actor, Target target, CombatFacts combat, double hp, double mp, SkillRef buff, List<Move> moves,
			List<Refusal> refusals, String catalog)
		{
			_actor = actor;
			_target = target;
			_combat = combat;
			_hp = hp;
			_mp = mp;
			_buff = buff;
			_moves = List.copyOf(moves);
			_refusals = List.copyOf(refusals);
			_catalog = catalog;
			_fingerprint = PhantomCombatScenarioGenerator.digest("scalar/038/1/" + catalog + "/" + actor + "/" + target
				+ "/" + combat + "/" + hp + "/" + mp + "/" + buff + "/" + _moves + "/" + _refusals);
		}

		public Actor actor() { return _actor; }
		public int npc() { return _target.npcId(); }
		public SkillRef buff() { return _buff; }
		public String fingerprint() { return _fingerprint; }
		String catalog() { return _catalog; }
		double physicalDefense() { return _combat.physicalDefense(); }
		public List<Refusal> refusals() { return _refusals; }
		public List<PhantomCombatKnowledge.Skill> skills() { return _moves.stream().skip(1).map(Move::skill).toList(); }
		Move move(int index) { return _moves.get(index + 1); }
		Context context(Move move, int resourceBand, int previous)
		{
			return new Context(ROUTE, _actor.classId(), _actor.band(), _actor.weapon(), _target.npcId(),
				PhantomCombatKnowledge.UNKNOWN, resourceBand, 0, move.effects(), null, previous, _actor.level(),
				PhantomCombatKnowledge.UNKNOWN, Acquisition.CLASS_TREE);
		}
	}

	private PhantomCombatScalarTraining() { }

	/** Captures one exact stock loadout. Conditional casts are checked against its acquired book and equipment. */
	public static Fixture capture(PhantomCombatScenarioGenerator generator, Player player, Monster npc, SkillRef buff)
	{
		if (DatabaseFactory.isInitialized() || player.isSpawned() || npc.isSpawned() || player.isDead() || player.isTransformed()
			|| player.isMounted() || player.isInParty() || player.getSummon() != null || player.getAttackElement() >= 0
			|| player.getNativeWorkOwner() == null || !player.getNativeWorkOwner().isCurrent()
			|| npc.getTemplate() != NpcData.getInstance().getTemplate(npc.getId()) || npc.isRaid() || npc.isChampion()
			|| !npc.isTargetable() || npc.isQuestMonster() || npc.getTemplate().isUndying())
		{ throw new IllegalArgumentException("Scalar training needs isolated ordinary stock actor and NPC"); }
		final var equipped = player.getActiveWeaponInstance();
		final var weapon = player.getActiveWeaponItem();
		if (weapon == null || weapon.getItemType() != WeaponType.SWORD && weapon.getItemType() != WeaponType.BLUNT
			|| equipped == null || equipped.getEnchantLevel() != 0 || weapon.getCrystalType().getLevel() != 0)
		{ throw new IllegalArgumentException("Unknown scalar weapon envelope"); }
		final Actor actor = generator.actor(player.getActiveClass(), player.getLevel(), weapon.getId());
		final var effects = player.getEffectList().getEffects().stream().filter(info -> info.isInUse()).toList();
		if (buff == null ? !effects.isEmpty() : effects.size() != 1 || !exactBuff(generator, player, actor, effects.getFirst(), buff))
		{
			throw new IllegalArgumentException("Unsupported captured effect " + buff + " active="
				+ effects.stream().map(effect -> effect.getSkill().getId() + ":" + effect.getSkill().getLevel() + "/" + effect.getTime()).toList()
				+ " proposal=" + actor.candidates().stream().filter(candidate -> candidate.rank().equals(buff)).toList());
		}
		final var stockTarget = L2jPhantomBackgroundAuthority.nativePlanningTarget(npc, false, player);
		final var plain = L2jPhantomBackgroundAuthority.nativePlanningCombat(player, npc, null);
		final var moves = new ArrayList<Move>();
		final var refusals = new ArrayList<Refusal>();
		final var basic = PhantomBackgroundModel.plainPhysicalCycle(plain.combat(), stockTarget);
		moves.add(new Move(null, 0, Kind.PHYSICAL, basic, 0, basic.damagePerCast(), Effects.EMPTY));
		for (var candidate : actor.candidates())
		{
			final SkillRef rank = candidate.rank();
			final var skill = player.getKnownSkill(rank.skillId());
			if (skill == null || skill != SkillData.getInstance().getSkill(rank.skillId(), rank.skillLevel()))
			{
				refusals.add(new Refusal(rank, "EXACT_RANK_NOT_ACQUIRED"));
				continue;
			}
			final var facts = L2jPhantomBackgroundAuthority.nativePlanningCombat(player, npc, skill);
			final var mechanics = PhantomNativeCombatCapability.targetBound(facts.mechanics(), actor.level(), npc.getLevel());
			if (mechanics == null || mechanics.drainRatio() != 0 || !skill.matchesScalarWeaponConditions(weapon)
				|| skill.getHpConsume() != 0 || skill.getItemConsumeCount() != 0 || skill.getChargeConsumeCount() != 0
				|| skill.getMaxSoulConsumeCount() != 0)
			{
				refusals.add(new Refusal(rank, "UNSUPPORTED_EFFECT_OR_COST"));
				continue;
			}
			if (player.isSkillDisabled(skill) || !skill.checkCondition(player, npc, false) || !skill.checkCondition(player, npc, true)
				|| !PhantomNativeCombatCapability.magicLevelReady(mechanics, actor.level(), npc.getLevel()))
			{
				refusals.add(new Refusal(rank, "NATIVE_CONDITION_OR_MAGIC_LEVEL"));
				continue;
			}
			final Optional<CastCycle> cycle = PhantomBackgroundModel.estimateCastCycle(facts.combat(), stockTarget, mechanics);
			if (cycle.isEmpty() || cycle.get().castMillis() > MAX_MILLIS)
			{
				refusals.add(new Refusal(rank, "UNKNOWN_SCALAR_ENVELOPE"));
				continue;
			}
			final boolean magic = skill.isMagic();
			final double expected = PhantomTacticalDecision.plainDirectDamage(magic,
				magic ? facts.combat().magicOffense() : facts.combat().physicalOffense(), mechanics.power(),
				Math.max(1, magic ? stockTarget.magicDefense() : stockTarget.physicalDefense()));
			if (!(expected > 0) || !Double.isFinite(expected)) { continue; }
			final long definition = Long.parseUnsignedLong(PhantomCombatScenarioGenerator.digest("038/scalar/" + generator.fingerprint() + "/" + rank).substring(0, 16), 16);
			moves.add(new Move(new PhantomCombatKnowledge.Skill(rank.skillId(), rank.skillLevel(), definition), skill.getReuseHashCode(),
				magic ? Kind.MAGIC : Kind.PHYSICAL, cycle.get(), facts.requiredMp(), expected, PhantomCombatContextCatalog.captureEffects(player, skill)));
		}
		return new Fixture(actor, stockTarget, plain.combat(), plain.vitals().maximumHp(), plain.vitals().maximumMp(),
			buff, moves, refusals, generator.fingerprint());
	}

	private static boolean exactBuff(PhantomCombatScenarioGenerator generator, Player player, Actor actor,
		org.l2jmobius.gameserver.model.skill.BuffInfo effect, SkillRef buff)
	{
		final var skill = effect.getSkill();
		return generator.legalRank(actor, buff) && skill == player.getKnownSkill(buff.skillId())
			&& skill == SkillData.getInstance().getSkill(buff.skillId(), buff.skillLevel())
			&& effect.getEffector() == player && effect.getEffected() == player && !skill.hasNegativeEffect()
			&& !skill.hasCastPreconditions() && !skill.hasItemCastPreconditions()
			&& effect.getTime() * 1000L >= MAX_MILLIS
			&& actor.candidates().stream().anyMatch(candidate -> candidate.rank().equals(buff)
				&& candidate.ability() == PhantomCombatScenarioGenerator.Ability.SELF_OR_ALLY_BUFF);
	}

	public static Trial compare(Fixture fixture, int alternative, long seed)
	{
		final var random = new SplittableRandom(seed);
		// Condition sampling changes initial resources only. Stock damage and cast timing are deterministic.
		final double hp = Math.max(1, fixture._hp * random.nextDouble(0.18, 1));
		final double mp = fixture._mp * random.nextDouble(0.02, 1);
		final var opener = fixture.move(alternative);
		return new Trial(hp, mp, rollout(fixture, hp, mp, List.of(fixture._moves.getFirst()), fixture._moves.getFirst()),
			rollout(fixture, hp, mp, fixture._moves, opener));
	}

	private static Result rollout(Fixture fixture, double hp, double mp, List<Move> allowed, Move opener)
	{
		double enemy = fixture._target.maximumHp();
		long now = 0;
		final var actions = new ArrayList<Integer>();
		final var observations = new ArrayList<Observation>();
		final var witnessed = new HashSet<PhantomCombatKnowledge.Skill>();
		final Map<Integer, Long> reuse = new HashMap<>();
		final double dps = PhantomBackgroundModel.incomingDamage(fixture._combat, fixture._target, 1000);
		Outcome outcome = Outcome.LIMIT;
		for (int step = 0; step < MAX_ACTIONS && now < MAX_MILLIS; step++)
		{
			final double mana = mp;
			final long time = now;
			final var ready = allowed.stream().filter(move -> move.mp() <= mana && reuse.getOrDefault(move.reuseGroup(), 0L) <= time).toList();
			// Preserve the forced comparison arm. If the opening skill is unaffordable, record a modeled retreat.
			final var next = step == 0 ? ready.contains(opener) ? opener : null : choose(fixture, hp, mp, enemy, dps, ready);
			if (next == null) { outcome = Outcome.RETREAT; break; }
			final long cast = next.cycle().castMillis();
			final long exposure = Math.min(cast, MAX_MILLIS - now);
			final long untilDeath = dps > 0 ? Math.max(1, (long) Math.ceil(hp * 1000 / dps)) : Long.MAX_VALUE;
			final int resourceBand = (int) Math.min(3, 4 * mp / Math.max(1, fixture._mp));
			final int previous = actions.isEmpty() || actions.getLast() == next.id() ? 0 : actions.getLast();
			actions.add(next.id());
			mp -= next.mp();
			reuse.put(next.reuseGroup(), now + next.cycle().intervalMillis());
			now += Math.min(exposure, untilDeath);
			if (untilDeath <= exposure) { hp = 0; outcome = Outcome.DEATH; break; }
			hp = Math.max(0, hp - dps * exposure / 1000);
			if (exposure < cast) { break; }
			final double before = enemy;
			enemy = Math.max(0, enemy - next.cycle().damagePerCast());
			final double observed = before - enemy;
			final double expected = Math.min(before, next.forecast());
			// The applied HP transition measures landed damage, including a naturally matching forecast.
			if (next.skill() != null && observed > 0 && witnessed.add(next.skill()))
			{ observations.add(new Observation(next.skill(), fixture.context(next, resourceBand, previous), expected, observed)); }
			if (enemy == 0) { outcome = Outcome.KILL; break; }
		}
		return new Result(outcome, now, hp, mp, enemy, 0, actions, observations);
	}

	private static Move choose(Fixture fixture, double hp, double mp, double enemy, double dps, List<Move> ready)
	{
		final var scene = new Scene(hp, fixture._hp, 0, mp, fixture._mp, 0, 0, enemy, fixture._target.maximumHp(), 0,
			false, false, List.of(new PhantomTacticalCombat.Source(dps, 0, true, true, false, true, 0, 1)));
		final var actions = ready.stream().map(move -> new Action(move.id(), move.reuseGroup(), true, true,
			move.cycle().castMillis() / 1000d, move.cycle().intervalMillis() / 1000d, move.mp(), 0, 0, 0, 0, false,
			List.of(new Effect(move.kind(), move.cycle().damagePerCast(), 0, 1)))).toList();
		final var decision = PhantomTacticalCombat.choose(scene, actions, () -> 0, Long.MAX_VALUE);
		return decision.first() == null ? null : ready.stream().filter(move -> move.id() == decision.first().id()).findFirst().orElseThrow();
	}
}
