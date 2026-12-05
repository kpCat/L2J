package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SplittableRandom;
import java.util.TreeMap;

import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.item.EtcItem;
import org.l2jmobius.gameserver.model.item.type.ActionType;
import org.l2jmobius.gameserver.model.item.type.CrystalType;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.model.stats.Stat;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScalarTraining.Move;

/** Pure, finite SIM state captured from a private stock actor. Never writes NATIVE evidence. */
public final class PhantomShotAwareCombatTraining
{
	static final String MODEL = "solo-scalar-paid/053/1";
	static final int INITIAL_USES = 4;

	enum Mode
	{
		NONE(false, ""), SS(false, "SoulShots"), SPS(true, "SpiritShot"), BSS(true, "BlessedSpiritShot");

		private final boolean _magic;
		private final String _handler;

		Mode(boolean magic, String handler) { _magic = magic; _handler = handler; }
		boolean magic() { return _magic; }
	}

	public record Reserve(int item, int price, int count, boolean charged)
	{
		public Reserve
		{
			if (item <= 0 || price <= 0 || count < 0) { throw new IllegalArgumentException("SHOT_RESERVE"); }
		}

		boolean available() { return charged || count >= price; }
		Reserve prepare() { return charged || count < price ? this : new Reserve(item, price, count - price, true); }
		Reserve consume() { return charged ? new Reserve(item, price, count, false) : this; }
	}

	record Profile(Mode physical, Mode magic)
	{
		Profile
		{
			if (physical.magic() || magic == Mode.SS) { throw new IllegalArgumentException("SHOT_PROFILE"); }
		}
	}

	record Damage(int normal, int critical, int partial, int failed, long cast)
	{
		Damage
		{
			if (normal < 0 || critical < 0 || partial < 0 || failed < 0 || cast < 0) { throw new IllegalArgumentException("SHOT_DAMAGE"); }
		}
	}

	record Action(Move move, boolean basic, boolean magic, Mode charge, double crit, double avoid, int magicSuccess,
		boolean partial, int reuse, Map<Mode, Damage> damage)
	{
		Action { damage = Map.copyOf(damage); }
	}

	public record Fixture(PhantomCombatScalarTraining.Fixture scalar, Map<Integer, Action> actions, Map<Mode, Reserve> stock,
		Map<Mode, String> gaps, Map<String, String> actionGaps, String fingerprint)
	{
		public Fixture
		{
			actions = Map.copyOf(actions);
			stock = Map.copyOf(stock);
			gaps = Map.copyOf(gaps);
			actionGaps = Map.copyOf(actionGaps);
		}

		List<Profile> profiles()
		{
			final var profiles = new ArrayList<Profile>();
			for (Mode physical : List.of(Mode.NONE, Mode.SS))
			{
				if (physical != Mode.NONE && !stock.containsKey(physical)) { continue; }
				for (Mode magic : List.of(Mode.NONE, Mode.SPS, Mode.BSS))
				{
					if (magic == Mode.NONE || stock.containsKey(magic) && actions.values().stream().anyMatch(action -> action.damage().containsKey(magic)))
					{ profiles.add(new Profile(physical, magic)); }
				}
			}
			return List.copyOf(profiles);
		}
	}

	record Trial(PhantomCombatScalarTraining.Result result, int soulSpent, int spiritSpent, int chargedLanded, Reserve soul, Reserve spirit) { }
	private record ShotKey(Mode mode, CrystalType grade) { }

	private static final class StockItems
	{
		private static final Map<ShotKey, EtcItem> SHOTS = load();

		private static Map<ShotKey, EtcItem> load()
		{
			final var shots = new java.util.HashMap<ShotKey, EtcItem>();
			for (var template : ItemData.getInstance().getAllItems())
			{
				if (!(template instanceof EtcItem item) || !item.isStackable() || item.getSkills() == null || item.getSkills().length == 0) { continue; }
				for (Mode mode : List.of(Mode.SS, Mode.SPS, Mode.BSS))
				{
					final var expected = mode.magic() ? ActionType.SPIRITSHOT : ActionType.SOULSHOT;
					if (item.getDefaultAction() == expected && mode._handler.equals(item.getHandlerName()))
					{ shots.merge(new ShotKey(mode, item.getCrystalTypePlus()), item, (a, b) -> a.getId() <= b.getId() ? a : b); }
				}
			}
			return Map.copyOf(shots);
		}
	}

	private PhantomShotAwareCombatTraining() { }

	public static Fixture capture(PhantomCombatScenarioGenerator generator, Player player, Monster target)
	{
		final var scalar = PhantomCombatScalarTraining.captureGraded(generator, player, target, null);
		final var weapon = player.getActiveWeaponItem();
		final var stock = new EnumMap<Mode, Reserve>(Mode.class);
		final var gaps = new EnumMap<Mode, String>(Mode.class);
		for (Mode mode : List.of(Mode.SS, Mode.SPS, Mode.BSS))
		{
			final int price = mode.magic() ? weapon.getSpiritShotCount() : weapon.getSoulShotCount();
			final String reason;
			if (scalar.basic().family() == WeaponType.BOW) { reason = "CHARGED_RANGED_UNVERIFIED"; }
			else if (price <= 0) { reason = "NATIVE_NO_CHARGE_COST"; }
			else if (mode == Mode.SS && weapon.getReducedSoulShot() > 0 && weapon.getReducedSoulShotChance() > 0)
			{ reason = "RANDOM_SS_COST_UNSUPPORTED"; }
			else
			{
				final var item = StockItems.SHOTS.get(new ShotKey(mode, weapon.getCrystalTypePlus()));
				if (item != null)
				{
					stock.put(mode, new Reserve(item.getId(), price, Math.multiplyExact(price, INITIAL_USES), false));
					continue;
				}
				reason = "NO_STOCK_ITEM_WITH_EXACT_HANDLER_GRADE";
			}
			gaps.put(mode, reason);
		}
		final var actions = new TreeMap<Integer, Action>();
		final var actionGaps = new TreeMap<String, String>();
		final int skillCount = scalar.skills().size();
		for (int index = -1; index < skillCount; index++)
		{
			final Move move = scalar.move(index);
			final Skill skill = index < 0 ? null : player.getKnownSkill(move.id());
			if (skill != null && (skill.isSuicideAttack() || skill.isMagic() != skill.useSpiritShot() || skill.isPhysical() != skill.useSoulShot()))
			{
				actionGaps.put(move.id() + "/" + move.skill().rank(), "UNSUPPORTED_SHOT_ACTIVATION_OR_SELF_COST");
				continue;
			}
			actions.put(move.id(), action(player, target, move, scalar.basic(), skill, stock));
		}
		for (Mode mode : stock.keySet())
		{
			if (actions.values().stream().noneMatch(action -> action.damage().containsKey(mode)))
			{ gaps.put(mode, "NO_SUPPORTED_ACTION_FOR_STOCK_CHARGE"); }
		}
		final var actionProof = new StringBuilder();
		actions.forEach((id, action) -> actionProof.append(id).append('/').append(action.crit()).append('/').append(action.avoid())
			.append('/').append(action.magicSuccess()).append('/').append(action.partial()).append('/').append(action.reuse())
			.append('/').append(new TreeMap<>(action.damage())).append('\n'));
		return new Fixture(scalar, actions, stock, gaps, actionGaps,
			digest(MODEL + "\n" + scalar.fingerprint() + "\n" + stock + "\n" + gaps + "\n" + actionGaps + "\n" + actionProof));
	}

	private static Action action(Player player, Monster target, Move move, PhantomCombatScalarTraining.BasicProfile basic, Skill skill, Map<Mode, Reserve> stock)
	{
		final boolean ordinary = skill == null;
		final boolean magic = !ordinary && skill.isMagic();
		final Mode charge = ordinary || skill.useSoulShot() ? Mode.SS : skill.useSpiritShot() && magic ? Mode.SPS : Mode.NONE;
		final double crit = ordinary ? basic.criticalRate() : magic ? player.getMCriticalHit(target, skill)
			: skill.getBaseCritRate() > 0 ? Formulas.physicalCriticalRate(player, target, skill) : 0;
		final double avoid = ordinary || magic || skill.isDebuff() ? 0 : target.calcStat(Stat.P_SKILL_EVASION, 0, null, skill);
		final int success = magic && PlayerConfig.ALT_GAME_MAGICFAILURES ? Formulas.magicSuccessRate(player, target, skill) : 100;
		final var states = new EnumMap<Mode, Damage>(Mode.class);
		states.put(Mode.NONE, damage(player, target, move, basic, skill, Mode.NONE));
		if (charge == Mode.SS && stock.containsKey(Mode.SS)) { states.put(Mode.SS, damage(player, target, move, basic, skill, Mode.SS)); }
		if (charge == Mode.SPS)
		{
			for (Mode mode : List.of(Mode.SPS, Mode.BSS))
			{
				if (stock.containsKey(mode)) { states.put(mode, damage(player, target, move, basic, skill, mode)); }
			}
		}
		return new Action(move, ordinary, magic, charge, crit, avoid, success, target.getLevel() - player.getLevel() <= 9,
			ordinary ? 0 : skill.getReuseDelay(), states);
	}

	private static Damage damage(Player player, Monster target, Move move, PhantomCombatScalarTraining.BasicProfile basic, Skill skill, Mode mode)
	{
		if (skill == null && mode == Mode.NONE)
		{ return new Damage((int) basic.damage(), (int) basic.criticalDamage(), 0, 0, move.cycle().castMillis()); }
		if (skill == null || !skill.isMagic())
		{
			return new Damage((int) Formulas.calcTrainingPhysicalDamage(player, target, skill, false, mode == Mode.SS),
				(int) Formulas.calcTrainingPhysicalDamage(player, target, skill, true, mode == Mode.SS), 0, 0,
				skill == null ? move.cycle().castMillis() : player.calculateSkillCastTime(skill));
		}
		final boolean sps = mode == Mode.SPS, bss = mode == Mode.BSS;
		final int base = Math.addExact(skill.getHitTime(), skill.getCoolTime());
		final int unbounded = skill.isStatic() ? base : Formulas.calcAtkSpd(player, skill, base);
		final int charged = (int) (0.6 * unbounded);
		return new Damage((int) Formulas.calcTrainingMagicDamage(player, target, skill, sps, bss, false, 0),
			(int) Formulas.calcTrainingMagicDamage(player, target, skill, sps, bss, true, 0),
			(int) Formulas.calcTrainingMagicDamage(player, target, skill, sps, bss, false, 1),
			(int) Formulas.calcTrainingMagicDamage(player, target, skill, sps, bss, false, 2),
			mode == Mode.NONE ? player.calculateSkillCastTime(skill) : base > 550 ? Math.max(550, charged) : charged);
	}

	static Trial trial(Fixture fixture, Profile profile, List<Move> allowed, Move opening, double hp, double mp, long seed)
	{
		final var policy = new PaidDamage(fixture, profile);
		final var result = PhantomCombatScalarTraining.rollout(fixture.scalar(), hp, mp, allowed, opening, new SplittableRandom(seed), policy);
		return new Trial(result, policy.spent(profile.physical()), policy.spent(profile.magic()), policy.chargedLanded, policy.soul, policy.spirit);
	}

	private static final class PaidDamage implements PhantomCombatScalarTraining.DamagePolicy
	{
		private final Fixture fixture;
		private final Profile profile;
		private Reserve soul, spirit;
		private int chargedLanded;

		PaidDamage(Fixture fixture, Profile profile)
		{
			this.fixture = fixture;
			this.profile = profile;
			soul = profile.physical() == Mode.NONE ? null : Objects.requireNonNull(fixture.stock().get(profile.physical()));
			spirit = profile.magic() == Mode.NONE ? null : Objects.requireNonNull(fixture.stock().get(profile.magic()));
		}

		private Mode mode(Action action, boolean prepared)
		{
			if (action.damage().containsKey(Mode.SS) && soul != null && (prepared ? soul.charged() : soul.available())) { return Mode.SS; }
			if (spirit != null && action.damage().containsKey(profile.magic()) && (prepared ? spirit.charged() : spirit.available()))
			{ return profile.magic(); }
			return Mode.NONE;
		}

		@Override
		public void begin(Move move)
		{
			final Mode mode = mode(fixture.actions().get(move.id()), false);
			if (mode == Mode.SS) { soul = soul.prepare(); }
			if (mode.magic()) { spirit = spirit.prepare(); }
		}

		@Override
		public long castMillis(Move move)
		{
			final var action = fixture.actions().get(move.id());
			return action.damage().get(mode(action, false)).cast();
		}

		@Override
		public long intervalMillis(Move move)
		{
			return move.id() == 0 ? move.cycle().intervalMillis() : Math.max(castMillis(move), fixture.actions().get(move.id()).reuse());
		}

		@Override
		public double resolve(Move move, boolean hit, boolean critical, SplittableRandom random)
		{
			final var action = fixture.actions().get(move.id());
			final Mode mode = mode(action, true);
			final var damage = action.damage().get(mode);
			if (!hit) { return 0; } // Native miss leaves a basic soulshot charged.
			if (mode == Mode.SS) { soul = soul.consume(); }
			if (mode.magic()) { spirit = spirit.consume(); }
			final double resolved = resolvedDamage(action, damage, critical, random);
			if (mode != Mode.NONE && resolved > 0) { chargedLanded++; }
			return resolved;
		}

		private static double resolvedDamage(Action action, Damage damage, boolean critical, SplittableRandom random)
		{
			if (action.basic()) { return critical ? damage.critical() : damage.normal(); }
			if (action.magic())
			{
				if (random.nextInt(100) >= action.magicSuccess())
				{ return random.nextInt(100) < action.magicSuccess() && action.partial() ? damage.partial() : damage.failed(); }
			}
			else if (random.nextInt(100) < action.avoid()) { return 0; }
			return random.nextInt(1000) < action.crit() ? damage.critical() : damage.normal();
		}

		@Override
		public double expected(Move move)
		{
			final var action = fixture.actions().get(move.id());
			final var damage = action.damage().get(mode(action, false));
			final double crit = Math.clamp(Math.ceil(action.crit()) / 1000, 0, 1);
			final double success = Math.clamp(action.magicSuccess() / 100d, 0, 1);
			final double landed = crit * damage.critical() + (1 - crit) * damage.normal();
			if (action.basic()) { return landed * ((fixture.scalar().basic().hitChance() + 1) / 1000d); }
			if (!action.magic()) { return landed * (1 - Math.clamp(Math.ceil(action.avoid()) / 100, 0, 1)); }
			final double partial = action.partial() ? success : 0;
			return success * landed + (1 - success) * (partial * damage.partial() + (1 - partial) * damage.failed());
		}

		int spent(Mode mode)
		{
			return mode == Mode.NONE ? 0 : fixture.stock().get(mode).count() - (mode.magic() ? spirit.count() : soul.count());
		}
	}
}
