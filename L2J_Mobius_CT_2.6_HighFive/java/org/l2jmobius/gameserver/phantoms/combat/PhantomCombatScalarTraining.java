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
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.Summon;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.item.enums.ShotType;
import org.l2jmobius.gameserver.model.item.type.EtcItemType;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.itemcontainer.Inventory;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.model.stats.Stat;
import org.l2jmobius.gameserver.config.PlayerConfig;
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
	static final String LEGACY_MODEL = "scalar/038/1";
	static final String GRADED_MODEL = "scalar/041/1";

	public enum Outcome { KILL, DEATH, RETREAT, LIMIT }
	public record Refusal(SkillRef rank, String reason) { }
	public record Observation(PhantomCombatKnowledge.Skill skill, Context context, double expected, double observed) { }
	public record Attacks(int hits, int misses, int criticals, int zeroDamage, int ammunition, int ammoRefusals) { }
	public record Result(Outcome outcome, long millis, double hp, double mp, double enemyHp, int itemCost, List<Integer> actions,
		List<Observation> observations, Attacks attacks)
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

	record BasicProfile(int grade, WeaponType family, String equipment, int distance, int range,
		int ammunitionItem, long ammunition, int hitChance, double criticalRate, double damage, double criticalDamage, double mp) { }

	public static final class Fixture
	{
		private final Actor _actor;
		private final Target _target;
		private final CombatFacts _combat;
		private final double _hp, _mp;
		private final SkillRef _buff;
		private final List<Move> _moves;
		private final List<Refusal> _refusals;
		private final String _catalog, _fingerprint, _directContext, _basicRefusal;
		private final BasicProfile _basic;
		private final int _gradedEquipmentTraits;

		private Fixture(Actor actor, Target target, CombatFacts combat, double hp, double mp, SkillRef buff, List<Move> moves,
			List<Refusal> refusals, String catalog, BasicProfile basic, String directContext, String basicRefusal)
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
			_basic = basic;
			_directContext = directContext;
			_basicRefusal = basicRefusal;
			_gradedEquipmentTraits = basic == null ? PhantomCombatKnowledge.UNKNOWN
				: (int) definition(basic.equipment() + "/" + combat + "/" + (moves.isEmpty() ? "" : moves.getFirst()) + "/"
					+ basic.hitChance() + "/" + basic.criticalRate() + "/" + basic.criticalDamage() + "/" + basic.ammunitionItem());
			_fingerprint = fingerprint(basic);
		}

		private String fingerprint(BasicProfile basic)
		{
			return PhantomCombatScenarioGenerator.digest(model() + "/" + _catalog + "/" + _actor + "/" + _target
				+ "/" + _combat + "/" + _hp + "/" + _mp + "/" + _buff + "/" + _moves + "/" + _refusals
				+ (basic == null ? "" : "/" + basic));
		}

		String reserveFingerprint()
		{
			if (_basic == null || !PhantomReserveShots055.supported(_basic.family())) { return _fingerprint; }
			// Single-hit melee has no distance damage multiplier. Capture checks range, visibility and each action first.
			return fingerprint(new BasicProfile(_basic.grade(), _basic.family(), _basic.equipment(), 0, _basic.range(),
				_basic.ammunitionItem(), _basic.ammunition(), _basic.hitChance(), _basic.criticalRate(), _basic.damage(), _basic.criticalDamage(), _basic.mp()));
		}

		String directFingerprint()
		{
			if (_directContext == null) { throw new IllegalArgumentException("DIRECT_CONTEXT_REQUIRED"); }
			return PhantomCombatScenarioGenerator.digest(_directContext + "/" + _fingerprint);
		}

		public Actor actor() { return _actor; }
		public int npc() { return _target.npcId(); }
		public SkillRef buff() { return _buff; }
		public String fingerprint() { return _fingerprint; }
		String catalog() { return _catalog; }
		String model() { return _directContext != null ? PhantomDirectCombat057.MODEL : _basic == null ? LEGACY_MODEL : GRADED_MODEL; }
		List<Move> directMoves() { return _moves; }
		boolean direct() { return _directContext != null; }
		String basicRefusal() { return _basicRefusal; }
		boolean graded() { return _basic != null; }
		BasicProfile basic() { return _basic; }
		Target target() { return _target; }
		CombatFacts combat() { return _combat; }
		double hp() { return _hp; }
		double mp() { return _mp; }
		double physicalDefense() { return _combat.physicalDefense(); }
		public double ordinaryDamage() { return _moves.getFirst().cycle().damagePerCast(); }
		public long ordinaryInterval() { return _moves.getFirst().cycle().intervalMillis(); }
		public PhantomCombatKnowledge.Skill ordinaryAction() { return _moves.getFirst().skill(); }
		public List<Refusal> refusals() { return _refusals; }
		public List<PhantomCombatKnowledge.Skill> skills() { return _moves.stream().skip(1).map(Move::skill).toList(); }
		Move move(int index) { return _moves.get(index + 1); }
		Context context(Move move, int resourceBand, int previous)
		{
			if (_basic != null)
			{
				// Item ID, actual grade/family, range band and separately fingerprinted equipped slots.
				final int situation = _basic.grade() | (_basic.family().ordinal() << 3) | ((_basic.distance() / 25) << 8);
				return new Context(PhantomCombatKnowledge.GRADED_TRAINING_ROUTE, _actor.classId(), _actor.band(),
					_actor.weapon(), _target.npcId(), PhantomCombatKnowledge.UNKNOWN, resourceBand, situation,
					move.effects(), null, previous, _actor.level(), _gradedEquipmentTraits,
					move.id() == 0 ? Acquisition.OTHER_NATIVE : Acquisition.CLASS_TREE);
			}
			return new Context(ROUTE, _actor.classId(), _actor.band(), _actor.weapon(), _target.npcId(),
				PhantomCombatKnowledge.UNKNOWN, resourceBand, 0, move.effects(), null, previous, _actor.level(),
				PhantomCombatKnowledge.UNKNOWN, Acquisition.CLASS_TREE);
		}
	}

	private PhantomCombatScalarTraining() { }

	/** Captures one exact stock loadout. Conditional casts are checked against its acquired book and equipment. */
	public static Fixture capture(PhantomCombatScenarioGenerator generator, Player player, Monster npc, SkillRef buff)
	{
		return capture(generator, player, npc, buff, false, null);
	}

	public static Fixture captureGraded(PhantomCombatScenarioGenerator generator, Player player, Monster npc, SkillRef buff)
	{
		return capture(generator, player, npc, buff, true, null);
	}

	static Fixture captureDirect057(PhantomCombatScenarioGenerator generator, Player player, Monster npc)
	{
		return capture(generator, player, npc, null, true, null, true);
	}

	static Fixture captureLinkedOwner(PhantomCombatScenarioGenerator generator, Player player, Monster npc, SkillRef buff, Summon link)
	{
		if (link == null || link.isSpawned() || !PhantomNativePetRolePolicy.allowAttack(player, link))
		{ throw new IllegalArgumentException("Scalar facts require the exact unpublished linked actor"); }
		return capture(generator, player, npc, buff, true, link);
	}

	private static Fixture capture(PhantomCombatScenarioGenerator generator, Player player, Monster npc, SkillRef buff, boolean graded, Summon link)
	{
		return capture(generator, player, npc, buff, graded, link, false);
	}

	private static Fixture capture(PhantomCombatScenarioGenerator generator, Player player, Monster npc, SkillRef buff, boolean graded, Summon link,
		boolean direct)
	{
		return capture(generator, player, npc, buff, graded, link, direct, null);
	}

	private static Fixture capture(PhantomCombatScenarioGenerator generator, Player player, Monster npc, SkillRef buff, boolean graded, Summon link,
		boolean direct, PhantomCombatStockLoadout.Capture loadout058)
	{
		if (DatabaseFactory.isInitialized() || player.isSpawned() || npc.isSpawned() || player.isDead() || player.isTransformed()
			|| player.isMounted() || player.isInParty() || player.getSummon() != link || player.getAttackElement() >= 0
			|| player.getNativeWorkOwner() == null || !player.getNativeWorkOwner().isCurrent()
			|| npc.getTemplate() != NpcData.getInstance().getTemplate(npc.getId()) || npc.isRaid() || npc.isChampion()
			|| !npc.isTargetable() || npc.isQuestMonster() || npc.getTemplate().isUndying())
		{ throw new IllegalArgumentException("Scalar training needs isolated ordinary stock actor and NPC"); }
		return readFacts(generator, player, npc, buff, graded, false, direct, 0, direct, loadout058);
	}

	/** The paid consumer admits the live scene before requesting the common, read-only stock facts. */
	static Fixture projectGraded(PhantomCombatScenarioGenerator generator, Player player, Monster npc, long deadline)
	{
		return projectGraded(generator, player, npc, deadline, false);
	}

	static Fixture projectGraded(PhantomCombatScenarioGenerator generator, Player player, Monster npc, long deadline, boolean observeShots)
	{
		return readFacts(generator, player, npc, null, true, true, observeShots, deadline, false);
	}

	static Fixture projectDirect057(PhantomCombatScenarioGenerator generator, Player player, Monster npc, long deadline)
	{
		return readFacts(generator, player, npc, null, true, true, true, deadline, true);
	}

	private static Fixture readFacts(PhantomCombatScenarioGenerator generator, Player player, Monster npc, SkillRef buff,
		boolean graded, boolean projection, boolean observeShots, long deadline, boolean direct)
	{
		return readFacts(generator, player, npc, buff, graded, projection, observeShots, deadline, direct, null);
	}

	static Fixture captureUtility058(PhantomCombatScenarioGenerator generator, Player player, Monster npc, long deadline)
	{
		final PhantomCombatStockLoadout.Capture loadout = PhantomCombatStockLoadout.capture(player, true);
		final var exact = loadout.modeled() ? loadout : PhantomDirectCombat057.loadout(player);
		return deadline == 0 ? capture(generator, player, npc, null, true, null, true, exact)
			: readFacts(generator, player, npc, null, true, true, true, deadline, true, exact);
	}

	private static Fixture readFacts(PhantomCombatScenarioGenerator generator, Player player, Monster npc, SkillRef buff,
		boolean graded, boolean projection, boolean observeShots, long deadline, boolean direct, PhantomCombatStockLoadout.Capture loadout058)
	{
		final var equipped = player.getActiveWeaponInstance();
		final var weapon = player.getActiveWeaponItem();
		final Actor actor;
		final BasicProfile profile;
		final PhantomDirectCombat057.Ammo ammo;
		final String basicRefusal;
		if (graded)
		{
			final var loadout = loadout058 != null ? loadout058 : direct ? PhantomDirectCombat057.loadout(player) : PhantomCombatStockLoadout.capture(player);
			if (!loadout.modeled()) { throw new IllegalArgumentException(loadout.status()); }
			actor = generator.gradedActor(player.getActiveClass(), player.getLevel(), loadout.variant());
			ammo = direct ? PhantomDirectCombat057.ammo(player, weapon) : null;
			basicRefusal = direct ? PhantomDirectCombat057.basicRefusal(player, npc, weapon, ammo) : null;
			profile = direct ? directProfile(player, npc, loadout, ammo, basicRefusal == null, projection) : basicProfile(player, npc, loadout, observeShots);
		}
		else
		{
			if (weapon == null || weapon.getItemType() != WeaponType.SWORD && weapon.getItemType() != WeaponType.BLUNT
				|| equipped == null || equipped.getEnchantLevel() != 0 || weapon.getCrystalType().getLevel() != 0)
			{ throw new IllegalArgumentException("Unknown scalar weapon envelope"); }
			actor = generator.actor(player.getActiveClass(), player.getLevel(), weapon.getId());
			profile = null;
			ammo = null;
			basicRefusal = null;
		}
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
		final String stock = graded ? generator.gradedFingerprint() : generator.fingerprint();
		if (profile == null)
		{
			final var basic = PhantomBackgroundModel.plainPhysicalCycle(plain.combat(), stockTarget);
			moves.add(new Move(null, 0, Kind.PHYSICAL, basic, 0, basic.damagePerCast(), Effects.EMPTY));
		}
		else if (basicRefusal == null)
		{
			final int full = player.calculateTimeBetweenAttacks();
			final boolean bow = direct ? weapon.isRange() : profile.family() == WeaponType.BOW;
			final int interval = direct ? PhantomDirectCombat057.attackReuse(player, weapon, full)
				: bow ? Math.addExact(full, player.calculateReuseTime(weapon)) : full;
			final var cycle = new CastCycle(profile.damage(), bow ? full : full / 2, interval);
			final long identity = definition((direct ? PhantomDirectCombat057.MODEL : GRADED_MODEL) + "/basic/" + stock + "/" + loadoutIdentity(actor, profile));
			moves.add(new Move(PhantomCombatKnowledge.Skill.basicAttack(identity), 0, Kind.PHYSICAL, cycle,
				profile.mp(), profile.damage(), PhantomCombatContextCatalog.captureEffects(player, null)));
		}
		for (var candidate : actor.candidates())
		{
			if (projection && System.nanoTime() - deadline >= 0)
			{ throw new IllegalArgumentException("PAID_SIM_PROJECTION_DEADLINE"); }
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
			if (direct && PhantomDirectCombat057.randomSkillReuse(player, skill))
			{
				refusals.add(new Refusal(rank, "RANDOM_SKILL_REUSE_UNSUPPORTED"));
				continue;
			}
			// matchesScalarWeaponConditions limits the live check to the pure stock weapon predicate.
			if (direct ? !PhantomDirectCombat057.skillReady(player, npc, skill)
				|| !PhantomNativeCombatCapability.magicLevelReady(mechanics, actor.level(), npc.getLevel())
				: player.isSkillDisabled(skill) || !skill.checkCondition(player, npc, false, !projection) || !skill.checkCondition(player, npc, true, !projection)
				|| !PhantomNativeCombatCapability.magicLevelReady(mechanics, actor.level(), npc.getLevel())
				|| (profile != null && profile.distance() > (skill.getCastRange() > 0 ? skill.getCastRange() : profile.range())))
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
			final long definition = definition((direct ? PhantomDirectCombat057.MODEL + '/' : graded ? "041/scalar/" : "038/scalar/") + stock + "/" + rank);
			final double mpCost = direct ? player.getStat().getMpInitialConsume(skill) + player.getStat().getMpConsume(skill) : facts.requiredMp();
			moves.add(new Move(new PhantomCombatKnowledge.Skill(rank.skillId(), rank.skillLevel(), definition), skill.getReuseHashCode(),
				magic ? Kind.MAGIC : Kind.PHYSICAL, cycle.get(), mpCost, expected, PhantomCombatContextCatalog.captureEffects(player, skill)));
		}
		final String directContext = !direct ? null : PhantomDirectCombat057.POLICY + "/" + basicRefusal + "/"
			+ (weapon.isRange() ? ammo.item() + "/" + ammo.grade() + "/" + profile.ammunition() + "/" + ammo.equipped() + "/"
				+ Double.toHexString(player.calculateDistance3D(npc)) + "/" + PlayerConfig.CALCULATE_DISTANCE_BOW_DAMAGE : "-");
		return new Fixture(actor, stockTarget, plain.combat(), plain.vitals().maximumHp(), plain.vitals().maximumMp(),
			buff, moves, refusals, stock, profile, directContext, basicRefusal);
	}

	private static BasicProfile directProfile(Player player, Monster target, PhantomCombatStockLoadout.Capture loadout,
		PhantomDirectCombat057.Ammo ammo, boolean ordinary, boolean projection)
	{
		final var weapon = player.getActiveWeaponItem();
		final int distance = (int) Math.ceil(player.calculateDistance3D(target));
		final int range = (int) (player.getPhysicalAttackRange() + player.getTemplate().getCollisionRadius() + target.getTemplate().getCollisionRadius());
		final int damage = ordinary ? PhantomDirectCombat057.ordinaryDamage(weapon, player, target, Formulas.calcTrainingBasicDamage(player, target, false)) : 0;
		final int critical = ordinary ? PhantomDirectCombat057.ordinaryDamage(weapon, player, target, Formulas.calcTrainingBasicDamage(player, target, true)) : 0;
		final int hit = !ordinary ? 0 : projection ? Formulas.physicalHitChance(player, target) : Formulas.physicalHitChance(player, target, false);
		return new BasicProfile(loadout.variant().grade().getLevel(), loadout.variant().family(), loadout.equipment(),
			distance, range, ammo.item(), Math.min(ammo.count(), MAX_ACTIONS), hit,
			ordinary ? Formulas.physicalCriticalRate(player, target) : 0, damage, critical, weapon.isRange() ? PhantomDirectCombat057.rangedMp(player, weapon) : 0);
	}

	static long definition(String value)
	{
		return Long.parseUnsignedLong(PhantomCombatScenarioGenerator.digest(value).substring(0, 16), 16);
	}

	private static String loadoutIdentity(Actor actor, BasicProfile profile)
	{
		return actor.weapon() + "/" + profile.grade() + "/" + profile.family();
	}

	private static BasicProfile basicProfile(Player player, Monster target, PhantomCombatStockLoadout.Capture loadout, boolean observeShots)
	{
		final var weapon = player.getActiveWeaponItem();
		final int distance = (int) Math.ceil(player.calculateDistance3D(target));
		// Mirror the fixed-position geometric admission used by CreatureAI.maybeMoveToPawn.
		int range = player.getPhysicalAttackRange() + player.getTemplate().getCollisionRadius();
		range += target.getTemplate().getCollisionRadius();
		if (player.getInstanceId() != target.getInstanceId() || !player.isInsideRadius2D(target, range)
			|| !GeoEngine.getInstance().canSeeTarget(player, target))
		{
			throw new IllegalArgumentException("BASIC_ATTACK_RANGE_OR_VISIBILITY weapon=" + loadout.variant().itemId()
				+ " distance=" + distance + " rangeWithCollision=" + range);
		}
		// The stock Monster secondary accessor returns Weapon. Native shield defence requires Armor.
		if (!observeShots && (!player.getAutoSoulShot().isEmpty() || player.isChargedShot(ShotType.SOULSHOTS)
			|| player.isChargedShot(ShotType.SPIRITSHOTS) || player.isChargedShot(ShotType.BLESSED_SPIRITSHOTS)))
		{ throw new IllegalArgumentException("BASIC_ATTACK_CHARGED_SHOT_UNSUPPORTED"); }
		final boolean bow = loadout.variant().family() == WeaponType.BOW;
		if (bow && weapon.getReducedMpConsume() > 0)
		{ throw new IllegalArgumentException("RANDOM_BOW_MP_DISCOUNT_UNSUPPORTED"); }
		final var inventory = player.getInventory();
		final var equippedArrow = bow ? inventory.getPaperdollItem(Inventory.PAPERDOLL_LHAND) : null;
		final var ammo = !bow ? null : equippedArrow == null ? inventory.findArrowForBow(weapon) : equippedArrow;
		if (bow && inventory.getItems().stream().filter(item -> item.getTemplate().getItemType() == EtcItemType.ARROW
			&& item.getTemplate().getCrystalTypePlus() == weapon.getCrystalTypePlus()).limit(2).count() > 1)
		{ throw new IllegalArgumentException("MULTIPLE_BOW_AMMUNITION_STACKS_UNSUPPORTED"); }
		final double distanceModifier = bow && PlayerConfig.CALCULATE_DISTANCE_BOW_DAMAGE ? distance / 4000d + 0.8 : 1;
		final int damage = (int) ((int) Formulas.calcTrainingBasicDamage(player, target, false) * distanceModifier);
		final int critical = (int) ((int) Formulas.calcTrainingBasicDamage(player, target, true) * distanceModifier);
		if (damage <= 0 || critical <= 0) { throw new IllegalArgumentException("UNKNOWN_BASIC_DAMAGE"); }
		return new BasicProfile(loadout.variant().grade().getLevel(), loadout.variant().family(), loadout.equipment(),
			distance, range, ammo == null ? 0 : ammo.getId(), ammo == null ? 0 : ammo.getCount(),
			Formulas.physicalHitChance(player, target, false), Formulas.physicalCriticalRate(player, target), damage, critical,
			bow ? Math.max(0, (int) player.calcStat(Stat.BOW_MP_CONSUME_RATE, weapon.getMpConsume(), null, null)) : 0);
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
		return new Trial(hp, mp, rollout(fixture, hp, mp, List.of(fixture._moves.getFirst()), fixture._moves.getFirst(), random.split()),
			rollout(fixture, hp, mp, fixture._moves, opener, random.split()));
	}

	private static Result rollout(Fixture fixture, double hp, double mp, List<Move> allowed, Move opener, SplittableRandom random)
	{
		return rollout(fixture, hp, mp, allowed, opener, random, null);
	}

	interface DamagePolicy
	{
		double expected(Move move);
		long castMillis(Move move);
		long intervalMillis(Move move);
		void begin(Move move);
		double resolve(Move move, boolean hit, boolean critical, SplittableRandom random);
	}

	static Result rollout(Fixture fixture, double hp, double mp, List<Move> allowed, Move opener, SplittableRandom random, DamagePolicy policy)
	{
		double enemy = fixture._target.maximumHp();
		long now = 0;
		final BasicProfile profile = fixture._basic;
		final boolean usesAmmo = profile != null && (fixture.direct() ? profile.family().isRanged() : profile.family() == WeaponType.BOW);
		int ammoDebits = 0, ammoRefusals = 0, hits = 0, misses = 0, crits = 0, zero = 0;
		final var actions = new ArrayList<Integer>();
		final var observations = new ArrayList<Observation>();
		final var witnessed = new HashSet<PhantomCombatKnowledge.Skill>();
		final Map<Integer, Long> reuse = new HashMap<>();
		final double dps = PhantomBackgroundModel.incomingDamage(fixture._combat, fixture._target, 1000);
		Outcome outcome = Outcome.LIMIT;
		while (actions.size() < MAX_ACTIONS && now < MAX_MILLIS)
		{
			final double mana = mp;
			final long time = now;
			final boolean outOfAmmo = usesAmmo && ammoDebits >= profile.ammunition();
			final var eligible = allowed.stream().filter(move -> move.mp() <= mana && (move.id() != 0 || !outOfAmmo)).toList();
			final var ready = eligible.stream().filter(move -> reuse.getOrDefault(move.reuseGroup(), 0L) <= time).toList();
			if (profile != null && !actions.isEmpty() && ready.isEmpty() && !eligible.isEmpty())
			{
				// A fixed-position model can wait for a lawful cooldown while still taking incoming damage.
				final long resume = eligible.stream().mapToLong(move -> reuse.getOrDefault(move.reuseGroup(), 0L)).min().orElseThrow();
				final long untilDeath = dps > 0 ? Math.max(1, (long) Math.ceil(hp * 1000 / dps)) : Long.MAX_VALUE;
				final long elapsed = Math.min(Math.min(resume - now, MAX_MILLIS - now), untilDeath);
				now += elapsed;
				hp = Math.max(0, hp - dps * elapsed / 1000);
				if (elapsed == untilDeath) { hp = 0; outcome = Outcome.DEATH; break; }
				continue;
			}
			// Preserve the forced comparison arm. If the opening skill is unaffordable, record a modeled retreat.
			final var next = actions.isEmpty() ? ready.contains(opener) ? opener : null : choose(fixture, hp, mp, enemy, dps, ready, policy);
			if (next == null)
			{
				if (outOfAmmo) { ammoRefusals++; }
				outcome = Outcome.RETREAT;
				break;
			}
			final boolean ordinary = profile != null && next.id() == 0;
			if (policy != null) { policy.begin(next); }
			final long cast = policy == null ? next.cycle().castMillis() : policy.castMillis(next);
			final long exposure = Math.min(cast, MAX_MILLIS - now);
			final long untilDeath = dps > 0 ? Math.max(1, (long) Math.ceil(hp * 1000 / dps)) : Long.MAX_VALUE;
			final int resourceBand = (int) Math.min(3, 4 * mp / Math.max(1, fixture._mp));
			final int previous = actions.isEmpty() || actions.getLast() == next.id() ? 0
				: profile != null && actions.getLast() == 0 ? PhantomCombatKnowledge.BASIC_ATTACK_SEQUENCE : actions.getLast();
			actions.add(next.id());
			mp -= next.mp();
			if (ordinary && usesAmmo) { ammoDebits++; }
			final long interval = policy == null ? next.cycle().intervalMillis() : policy.intervalMillis(next);
			reuse.put(next.reuseGroup(), now + interval);
			now += Math.min(exposure, untilDeath);
			if (untilDeath <= exposure) { hp = 0; outcome = Outcome.DEATH; break; }
			hp = Math.max(0, hp - dps * exposure / 1000);
			if (exposure < cast) { break; }
			final double before = enemy;
			double damage = next.cycle().damagePerCast();
			boolean critical = false;
			if (ordinary)
			{
				if (profile.hitChance() < random.nextInt(1000))
				{
					if (policy != null) { policy.resolve(next, false, false, random); }
					misses++;
					continue;
				}
				hits++;
				if (profile.criticalRate() > random.nextInt(1000))
				{
					crits++;
					critical = true;
					damage = profile.criticalDamage();
				}
			}
			if (policy != null) { damage = policy.resolve(next, true, critical, random); }
			if (ordinary && damage == 0) { zero++; }
			enemy = Math.max(0, enemy - damage);
			final double observed = before - enemy;
			final double expected = Math.min(before, next.forecast());
			// The applied HP transition measures landed damage, including a naturally matching forecast.
			if (next.skill() != null && observed > 0 && witnessed.add(next.skill()))
			{ observations.add(new Observation(next.skill(), fixture.context(next, resourceBand, previous), expected, observed)); }
			if (enemy == 0) { outcome = Outcome.KILL; break; }
		}
		return new Result(outcome, now, hp, mp, enemy, ammoDebits, actions, observations,
			new Attacks(hits, misses, crits, zero, ammoDebits, ammoRefusals));
	}

	private static Move choose(Fixture fixture, double hp, double mp, double enemy, double dps, List<Move> ready, DamagePolicy policy)
	{
		final var scene = new Scene(hp, fixture._hp, 0, mp, fixture._mp, 0, 0, enemy, fixture._target.maximumHp(), 0,
			false, false, List.of(new PhantomTacticalCombat.Source(dps, 0, true, true, false, true, 0, 1)));
		final var actions = ready.stream().map(move ->
		{
			final long cast = policy == null ? move.cycle().castMillis() : policy.castMillis(move);
			final long interval = policy == null ? move.cycle().intervalMillis() : policy.intervalMillis(move);
			return new Action(move.id(), move.reuseGroup(), true, true, cast / 1000d, interval / 1000d, move.mp(), 0, 0, 0, 0, false,
				List.of(new Effect(move.kind(), policy == null ? tacticalDamage(fixture._basic, move) : policy.expected(move), 0, 1)));
		}).toList();
		final var decision = PhantomTacticalCombat.choose(scene, actions, () -> 0, Long.MAX_VALUE);
		return decision.first() == null ? null : ready.stream().filter(move -> move.id() == decision.first().id()).findFirst().orElseThrow();
	}

	private static double tacticalDamage(BasicProfile basic, Move move)
	{
		if (basic == null || move.id() != 0) { return move.cycle().damagePerCast(); }
		final double crit = Math.clamp(Math.ceil(basic.criticalRate()) / 1000, 0, 1);
		return ((basic.hitChance() + 1) / 1000d) * (basic.damage() * (1 - crit) + basic.criticalDamage() * crit);
	}
}
