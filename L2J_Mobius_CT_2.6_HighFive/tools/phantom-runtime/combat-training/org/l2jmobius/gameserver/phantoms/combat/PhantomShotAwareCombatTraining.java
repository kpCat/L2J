package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SplittableRandom;
import java.util.TreeMap;

import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScalarTraining.Move;

/** Pure, finite SIM state captured from a private stock actor. Never writes NATIVE evidence. */
public final class PhantomShotAwareCombatTraining
{
	static final String MODEL = PhantomPaidCombatProjection.MODEL;

	enum Mode
	{
		NONE(false), SS(false), SPS(true), BSS(true);

		private final boolean _magic;

		Mode(boolean magic) { _magic = magic; }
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
		boolean partial, int reuse, Map<Mode, Damage> damage, Map<Mode, PhantomDirectCombat057.ImpactRolls> rolls)
	{
		Action { damage = Map.copyOf(damage); rolls = Map.copyOf(rolls); }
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
	record ReserveTrial(PhantomCombatScalarTraining.Result result, int spent, int chargedLanded,
		PhantomReserveShots055.Channel soul, PhantomReserveShots055.Channel spirit) { }
	private PhantomShotAwareCombatTraining() { }

	public static Fixture capture(PhantomCombatScenarioGenerator generator, Player player, Monster target)
	{
		return capture(generator, player, target, false);
	}

	static Fixture capture(PhantomCombatScenarioGenerator generator, Player player, Monster target, boolean reserveModel)
	{
		final var scalar = PhantomCombatScalarTraining.captureGraded(generator, player, target, null);
		return capture(scalar, PhantomPaidCombatProjection.mechanical(player, target, scalar, 0, reserveModel));
	}

	static Fixture capture057(PhantomCombatScenarioGenerator generator, Player player, Monster target)
	{
		final var scalar = PhantomCombatScalarTraining.captureDirect057(generator, player, target);
		return capture(scalar, PhantomPaidCombatProjection.mechanical(player, target, scalar, 0, true, true));
	}

	private static Fixture capture(PhantomCombatScalarTraining.Fixture scalar, PhantomPaidCombatProjection.Mechanics captured)
	{
		final var stock = new EnumMap<Mode, Reserve>(Mode.class);
		captured.stock().forEach((mode, reserve) -> stock.put(Mode.valueOf(mode.name()),
			new Reserve(reserve.item(), reserve.price(), reserve.count(), reserve.charged())));
		final var gaps = new EnumMap<Mode, String>(Mode.class);
		captured.gaps().forEach((mode, reason) -> gaps.put(Mode.valueOf(mode.name()), reason));
		final var actions = new TreeMap<Integer, Action>();
		captured.actions().forEach((id, fact) ->
		{
			final var states = new EnumMap<Mode, Damage>(Mode.class);
			fact.damage().forEach((mode, damage) -> states.put(Mode.valueOf(mode.name()),
				new Damage(damage.normal(), damage.critical(), damage.partial(), damage.failed(), damage.cast())));
			final var rolls = new EnumMap<Mode, PhantomDirectCombat057.ImpactRolls>(Mode.class);
			fact.rolls().forEach((mode, spread) -> rolls.put(Mode.valueOf(mode.name()), spread));
			actions.put(id, new Action(fact.move(), fact.basic(), fact.magic(), Mode.valueOf(fact.charge().name()),
				fact.crit(), fact.avoid(), fact.magicSuccess(), fact.partial(), fact.reuse(), states, rolls));
		});
		return new Fixture(scalar, actions, stock, gaps, captured.actionGaps(), captured.fingerprint());
	}

	static Trial trial(Fixture fixture, Profile profile, List<Move> allowed, Move opening, double hp, double mp, long seed)
	{
		final var policy = new PaidDamage(fixture, profile);
		final var result = PhantomCombatScalarTraining.rollout(fixture.scalar(), hp, mp, allowed, opening, new SplittableRandom(seed), policy);
		return new Trial(result, policy.spent(profile.physical()), policy.spent(profile.magic()), policy.chargedLanded, policy.soul, policy.spirit);
	}

	static ReserveTrial reserveTrial(Fixture fixture, PhantomReserveShots055.Stock physical, PhantomReserveShots055.Stock magic,
		boolean prepares, List<Move> allowed, Move opening, double hp, double mp, long seed)
	{
		final var policy = new ReserveDamage(fixture, physical, magic, prepares);
		final var result = PhantomCombatScalarTraining.rollout(fixture.scalar(), hp, mp, allowed, opening, new SplittableRandom(seed), policy);
		final long spent = (physical.state() == null ? 0 : physical.state().count() - policy.soul.count())
			+ (magic.state() == null ? 0 : magic.state().count() - policy.spirit.count());
		return new ReserveTrial(result, Math.toIntExact(spent), policy.chargedLanded, policy.soul, policy.spirit);
	}

	private static final class ReserveDamage implements PhantomCombatScalarTraining.DamagePolicy
	{
		private final Fixture fixture;
		private final Mode physicalMode, magicMode;
		private final boolean prepares;
		private PhantomReserveShots055.Channel soul, spirit;
		private int chargedLanded;

		ReserveDamage(Fixture fixture, PhantomReserveShots055.Stock physical, PhantomReserveShots055.Stock magic, boolean prepares)
		{
			this.fixture = fixture;
			physicalMode = Mode.valueOf(physical.mode().name());
			magicMode = Mode.valueOf(magic.mode().name());
			this.prepares = prepares;
			soul = physical.state();
			spirit = magic.state();
		}

		private PhantomReserveShots055.Channel channel(Action action) { return action.magic() ? spirit : soul; }
		private Mode mode(Action action, PhantomReserveShots055.Channel channel)
		{
			return channel == null || !channel.charged() ? Mode.NONE : action.magic() ? magicMode : physicalMode;
		}

		private void store(Action action, PhantomReserveShots055.Channel channel)
		{
			if (action.magic()) { spirit = channel; }
			else { soul = channel; }
		}

		@Override public void begin(Move move)
		{
			final var action = fixture.actions().get(move.id());
			final var channel = channel(action);
			if (channel != null) { store(action, channel.prepare(prepares)); }
		}

		@Override public long castMillis(Move move)
		{
			final var action = fixture.actions().get(move.id());
			final var channel = channel(action);
			return action.damage().get(mode(action, channel == null ? null : channel.prepare(prepares))).cast();
		}

		@Override public long intervalMillis(Move move)
		{
			return move.id() == 0 ? move.cycle().intervalMillis() : Math.max(castMillis(move), fixture.actions().get(move.id()).reuse());
		}

		@Override public double resolve(Move move, boolean hit, boolean critical, SplittableRandom random)
		{
			final var action = fixture.actions().get(move.id());
			final var ready = channel(action);
			final var impact = action.basic() || ready == null ? ready : ready.beforeSkillImpact();
			final var mode = mode(action, impact);
			final double dealt = hit ? PaidDamage.resolvedDamage(action, mode, critical, random) : 0;
			if (mode != Mode.NONE && dealt > 0) { chargedLanded++; }
			if (impact != null)
			{
				store(action, action.basic() ? impact.afterBasic(hit) : impact.afterSkillImpact().finishSkill(castMillis(move) > 0));
			}
			if (action.magic() && soul != null) { soul = soul.afterOtherRecharge(); }
			else if (!action.magic() && spirit != null) { spirit = spirit.afterOtherRecharge(); }
			return dealt;
		}

		@Override public double expected(Move move)
		{
			final var action = fixture.actions().get(move.id());
			final var initial = channel(action);
			final var launched = initial == null ? null : initial.prepare(prepares);
			final var impact = action.basic() || launched == null ? launched : launched.beforeSkillImpact();
			return PaidDamage.expected(fixture, action, action.damage().get(mode(action, impact)));
		}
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
			if (!hit) { return 0; } // Native miss leaves a basic soulshot charged.
			if (mode == Mode.SS) { soul = soul.consume(); }
			if (mode.magic()) { spirit = spirit.consume(); }
			final double resolved = resolvedDamage(action, mode, critical, random);
			if (mode != Mode.NONE && resolved > 0) { chargedLanded++; }
			return resolved;
		}

		private static double resolvedDamage(Action action, Mode mode, boolean critical, SplittableRandom random)
		{
			final var damage = action.damage().get(mode);
			final var spread = action.rolls().get(mode);
			if (action.basic())
			{ return spread == null ? critical ? damage.critical() : damage.normal() : spread.sample(critical ? 1 : 0, random); }
			if (action.magic())
			{
				if (random.nextInt(100) >= action.magicSuccess())
				{
					final boolean partial = random.nextInt(100) < action.magicSuccess() && action.partial();
					return spread == null ? partial ? damage.partial() : damage.failed() : spread.sample(partial ? 2 : 3, random);
				}
			}
			else if (random.nextInt(100) < action.avoid()) { return 0; }
			final boolean crit = random.nextInt(1000) < action.crit();
			return spread == null ? crit ? damage.critical() : damage.normal() : spread.sample(crit ? 1 : 0, random);
		}

		@Override
		public double expected(Move move)
		{
			final var action = fixture.actions().get(move.id());
			return expected(fixture, action, action.damage().get(mode(action, false)));
		}

		private static double expected(Fixture fixture, Action action, Damage damage)
		{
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
