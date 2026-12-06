package org.l2jmobius.gameserver.phantoms.combat;

import java.util.HashMap;
import java.util.List;
import java.util.SplittableRandom;

import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot;
import org.l2jmobius.gameserver.model.stats.Formulas.DirectDamage;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScalarTraining.Outcome;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSoloUtility058.Support;

/** Bounded paired opening replay. Native facts are captured before the computation lanes start. */
final class PhantomUtilityRollout058
{
	static final int MAX_ACTIONS = 40;
	static final long MAX_MILLIS = 45_000;

	record Shot(DirectShot mode, int item, int cost, long count, boolean auto, boolean charged)
	{
		static final Shot NONE = new Shot(DirectShot.NONE, 0, 0, 0, false, false);
	}
	record Channels(Shot physical, Shot magic, boolean prepare) { }
	record Roll(int normal, int critical, int partial, int failed, int cast, double offer, double chance,
		PhantomDirectCombat057.ImpactRolls spread)
	{
		int damage(int state, SplittableRandom random)
		{
			if (spread != null) { return spread.sample(state, random); }
			return switch (state) { case 1 -> critical; case 2 -> partial; case 3 -> failed; default -> normal; };
		}
	}
	record Action(int id, int rank, Support kind, int group, int reuse, double initialMp, double castMp, int hpCost,
		int hitChance, double critChance, int magicSuccess, boolean magic, boolean partial, double physicalAvoid,
		DirectShot shot, int duration, double drain, double incomingFactor, Swing adjusted, List<Roll> modes)
	{
		Action { modes = List.copyOf(modes); }
		Roll forCharge(DirectShot mode) { return modes.get(mode.ordinal()); }
		boolean damage() { return id == 0 || kind == Support.DIRECT_DAMAGE || kind == Support.DRAIN
			|| kind == Support.DAMAGE_ROOT || kind == Support.DAMAGE_STUN; }
	}
	record Swing(DirectDamage normal, DirectDamage critical, DirectDamage shielded, DirectDamage shieldedCritical)
	{
		int resolve(boolean crit, int shield, double first, double second)
		{
			if (shield == 2) { return 1; }
			final var damage = shield == 1 ? crit ? shieldedCritical : shielded : crit ? critical : normal;
			return (int) damage.damage(first, second);
		}
	}
	record Incoming(int approach, int windup, int interval, int hitChance, double critChance, Swing swing,
		int spread, boolean doubleSpread, double shieldRate, int perfectShield, boolean ranged) { }
	record Fixture(int profession, int level, int weapon, int npc, String stock, String scene,
		double hp, double maximumHp, double recoverableHp, double mp, double recoverableMp, double enemyHp,
		Channels channels, long ammunition, boolean consumesAmmo, Incoming incoming, List<Action> actions)
	{
		Fixture { actions = List.copyOf(actions); }
		String key()
		{
			return PhantomCombatScenarioGenerator.digest(PhantomSoloUtility058.MODEL + "/" + PhantomSoloUtility058.POLICY + "/" + this);
		}
	}
	record Witness(double damage, double heal, double restoredMp, double preventedDamage, int controlEvents, boolean applied)
	{
		static final int DAMAGE = 1, HEAL = 2, MANA = 4, MITIGATED = 8, CONTROL = 16, APPLIED = 32, EXECUTED = 64;

		int mask()
		{
			return (damage > 0 ? DAMAGE : 0) | (heal > 0 ? HEAL : 0) | (restoredMp > 0 ? MANA : 0)
				| (preventedDamage > 0 ? MITIGATED : 0) | (controlEvents > 0 ? CONTROL : 0) | (applied ? APPLIED : 0);
		}

		boolean positive(Support kind)
		{
			return confirms(kind, mask() | EXECUTED);
		}

		static int required(Support kind)
		{
			return switch (kind)
			{
				case HEAL -> HEAL;
				case DRAIN -> DAMAGE | HEAL;
				case MANA_RECOVERY -> MANA;
				case DEFENSE, STAT_DEBUFF -> APPLIED | MITIGATED;
				case STUN, ROOT -> APPLIED | CONTROL;
				case DAMAGE_STUN, DAMAGE_ROOT -> DAMAGE | APPLIED | CONTROL;
				case DIRECT_DAMAGE -> DAMAGE;
				default -> 0;
			};
		}

		static boolean confirms(Support kind, int mask)
		{
			final int expected = required(kind);
			return expected != 0 && (mask & (expected | EXECUTED)) == (expected | EXECUTED);
		}

		static boolean legal(Support kind, int mask)
		{
			final int expected = required(kind);
			return (mask & ~(expected | EXECUTED)) == 0 && (mask == 0 || (mask & EXECUTED) != 0)
				&& ((mask & (MITIGATED | CONTROL)) == 0 || (mask & APPLIED) != 0)
				&& (kind != Support.DRAIN || (mask & HEAL) == 0 || (mask & DAMAGE) != 0);
		}
	}
	record Result(Outcome outcome, int first, long millis, double hp, double mp, double enemyHp, int items, Witness witness) { }

	private final Fixture fixture;
	private final SplittableRandom opponentRolls;
	private final SplittableRandom playerRolls;
	private final Charge physical;
	private final Charge magic;
	private final HashMap<Integer, Long> reuse = new HashMap<>();
	private double hp, mp, enemy, damage, heal, mana, prevented;
	private long time, nextAttack, meleeArrival, effectUntil, ammo, rootOpportunity = Long.MAX_VALUE;
	private int first = -1, controlEvents, items;
	private Action effect, opener;
	private boolean applied;
	private Incoming reservedAttack;
	private boolean waitingForAggression;

	private PhantomUtilityRollout058(Fixture fixture, long seed, PhantomSoloOpening060.Pending pending, boolean opening)
	{
		this.fixture = fixture;
		final var random = new SplittableRandom(seed);
		opponentRolls = random.split();
		playerRolls = random.split();
		physical = new Charge(fixture.channels().physical());
		magic = new Charge(fixture.channels().magic());
		hp = fixture.hp();
		mp = fixture.mp();
		enemy = fixture.enemyHp();
		ammo = fixture.ammunition();
		meleeArrival = fixture.incoming().approach();
		nextAttack = meleeArrival + fixture.incoming().windup();
		if (pending != null)
		{
			reservedAttack = pending.reserved();
			nextAttack = pending.settlementMillis();
		}
		waitingForAggression = opening;
		if (opening) { nextAttack = Long.MAX_VALUE; }
	}

	private static final class Charge
	{
		private final Shot shot;
		private long count;
		private boolean charged;

		private Charge(Shot shot)
		{
			this.shot = shot;
			count = shot.count();
			charged = shot.charged();
		}

		private int refill(boolean allow)
		{
			if (!allow || charged || count < shot.cost() || shot.mode() == DirectShot.NONE) { return 0; }
			charged = true;
			count -= shot.cost();
			return shot.cost();
		}
	}

	static Result simulate(Fixture fixture, int opening, long seed)
	{
		return new PhantomUtilityRollout058(fixture, seed, null, false).run(fixture.actions().get(opening));
	}

	static Result simulate(PhantomSoloOpening060.Context context, int opening, long seed)
	{
		final var fixture = context.fixture();
		return new PhantomUtilityRollout058(fixture, seed, context.pending(), context.phase() == PhantomSoloOpening060.Phase.OPENING)
			.run(fixture.actions().get(opening));
	}

	private Result run(Action opening)
	{
		opener = opening;
		Outcome result = Outcome.LIMIT;
		for (int ordinal = 0; ordinal < MAX_ACTIONS && time < MAX_MILLIS; ordinal++)
		{
			var action = ordinal == 0 ? opening : continuation();
			if (action == null && ordinal > 0)
			{
				final long next = fixture.actions().stream().filter(candidate -> candidate.kind() == Support.DIRECT_DAMAGE && affordable(candidate))
					.mapToLong(candidate -> reuse.getOrDefault(candidate.group(), 0L)).min().orElse(MAX_MILLIS);
				advance(Math.min(next, MAX_MILLIS));
				if (hp <= 0 || time >= MAX_MILLIS) { result = hp <= 0 ? Outcome.DEATH : Outcome.LIMIT; break; }
				action = continuation();
			}
			if (action == null || !ready(action))
			{
				result = Outcome.RETREAT;
				break;
			}
			start(action);
			if (hp <= 0 || enemy <= 0)
			{
				result = hp <= 0 ? Outcome.DEATH : Outcome.KILL;
				break;
			}
		}
		return new Result(result, first, time, hp, mp, enemy, items, new Witness(damage, heal, mana, prevented, controlEvents, applied));
	}

	private Action continuation()
	{
		// All arms use the same ordinary attack continuation when it is lawful. Skill-only books use their
		// strongest available direct cast. This evaluates the opening without repeated healing or lock loops.
		return fixture.actions().stream().filter(action -> action.kind() == Support.DIRECT_DAMAGE && ready(action))
			.max(java.util.Comparator.<Action>comparingDouble(action -> action.id() == 0 ? Double.POSITIVE_INFINITY
				: action.modes().getFirst().normal() / (double) Math.max(1, action.modes().getFirst().cast()))
				.thenComparingInt(action -> -action.id())).orElse(null);
	}

	private boolean ready(Action action)
	{
		return affordable(action) && time >= reuse.getOrDefault(action.group(), 0L);
	}

	private boolean affordable(Action action)
	{
		return mp >= action.initialMp() + action.castMp() && hp > action.hpCost()
			&& (action.id() != 0 || !fixture.consumesAmmo() || ammo > 0);
	}

	private void start(Action action)
	{
		final Charge channel = action.shot() == DirectShot.SS ? physical : magic;
		final boolean usesCharge = action.shot() != DirectShot.NONE;
		if (usesCharge) { items += channel.refill(fixture.channels().prepare() && !action.kind().self()); }
		final DirectShot launched = usesCharge && channel.charged ? channel.shot.mode() : DirectShot.NONE;
		final Roll cast = action.forCharge(launched);
		final boolean opening = first == -1;
		if (opening) { first = action.id(); }
		mp -= action.initialMp();
		final long unavailableUntil = time + action.reuse();
		if (action.reuse() > 0) { reuse.put(action.group(), unavailableUntil); }
		if (action.id() == 0 && fixture.consumesAmmo()) { ammo--; items++; }
		final long ends = Math.addExact(time, Math.max(1, cast.cast()));
		if (ends > MAX_MILLIS) { advance(MAX_MILLIS); return; }
		advance(ends);
		if (hp <= action.hpCost() || enemy <= 0 || mp < action.castMp()) { return; }
		hp -= action.hpCost();
		mp -= action.castMp();
		final var impactRandom = playerRolls.split();
		final boolean basic = action.id() == 0;
		if (usesCharge && !basic) { items += channel.refill(channel.shot.auto()); }
		final DirectShot impact = usesCharge && channel.charged ? channel.shot.mode() : DirectShot.NONE;
		final boolean hit = !basic || impactRandom.nextInt(1000) <= action.hitChance();
		resolve(action, action.forCharge(impact), impactRandom, opening, hit);
		if (usesCharge)
		{
			if (!basic || hit) { channel.charged = false; }
			items += channel.refill(channel.shot.auto() && (basic || cast.cast() > 0));
		}
		if (action.id() == 0 && enemy > 0 && time < unavailableUntil)
		{
			advance(Math.min(unavailableUntil, MAX_MILLIS));
		}
	}

	private void advance(long ends)
	{
		while (nextAttack <= ends && hp > 0)
		{
			time = nextAttack;
			final boolean alreadyScheduled = reservedAttack != null;
			final var incoming = alreadyScheduled ? reservedAttack : fixture.incoming();
			reservedAttack = null;
			nextAttack += incoming.interval();
			final var random = opponentRolls.split();
			if (random.nextInt(1000) > incoming.hitChance()) { continue; }
			final int shield = incoming.shieldRate() <= 0 ? 0
				: 100 - incoming.perfectShield() < random.nextInt(100) ? 2 : random.nextInt(100) < incoming.shieldRate() ? 1 : 0;
			final boolean crit = random.nextInt(1000) < incoming.critChance();
			final double firstSpread = spread(random, incoming.spread());
			final double secondSpread = incoming.doubleSpread() ? spread(random, incoming.spread()) : 1;
			final int blow = incoming.swing().resolve(crit, shield, firstSpread, secondSpread);
			if (alreadyScheduled)
			{
				hp = Math.max(0, hp - blow);
				continue;
			}
			final boolean active = effect != null && time < effectUntil;
			if (active && PhantomSoloUtility058.blocksAttack(effect.kind(), time >= meleeArrival, incoming.ranged()))
			{
				if (effect == opener && blow > 0) { controlEvents++; }
				continue;
			}
			final int actual = active && effect.adjusted() != null ? effect.adjusted().resolve(crit, shield, firstSpread, secondSpread) : blow;
			if (active && effect == opener) { prevented += Math.max(0, blow - actual); }
			hp = Math.max(0, hp - actual);
		}
		if (hp > 0) { time = ends; }
		if (time >= rootOpportunity) { controlEvents++; rootOpportunity = Long.MAX_VALUE; }
	}

	private static double spread(SplittableRandom random, int spread)
	{
		return spread == 0 ? 1 : 1 + random.nextInt(-spread, spread + 1) / 100d;
	}

	private void resolve(Action action, Roll roll, SplittableRandom random, boolean opening, boolean hit)
	{
		final boolean control = action.duration() > 0 && random.nextInt(100) < roll.chance();
		final int inflicted = action.damage() && hit ? impact(action, roll, random) : 0;
		final double before = enemy;
		enemy = Math.max(0, enemy - inflicted);
		if (waitingForAggression && enemy > 0 && (inflicted > 0 || control && !action.kind().self()))
		{
			waitingForAggression = false;
			meleeArrival = time + fixture.incoming().approach();
			nextAttack = meleeArrival + fixture.incoming().windup();
		}
		if (opening) { damage = before - enemy; }
		final double restored = switch (action.kind())
		{
			case HEAL -> PhantomSoloUtility058.restored(hp, fixture.recoverableHp(),
				roll.offer() * (action.magic() && random.nextInt(1000) < action.critChance() ? 3 : 1));
			case DRAIN -> PhantomSoloUtility058.restored(hp, fixture.maximumHp(),
				PhantomSoloUtility058.drainOffer(before, inflicted, action.drain()));
			default -> 0;
		};
		hp += restored;
		if (opening) { heal = restored; }
		if (action.kind() == Support.MANA_RECOVERY)
		{
			final double recovered = PhantomSoloUtility058.recovered(mp, fixture.recoverableMp(), roll.offer());
			mp += recovered;
			if (opening) { mana = Math.max(0, recovered - action.initialMp() - action.castMp()); }
		}
		if (control && enemy > 0)
		{
			effect = action;
			effectUntil = time + action.duration();
			if (opening) { applied = true; }
			if ((action.kind() == Support.ROOT || action.kind() == Support.DAMAGE_ROOT)
				&& PhantomSoloUtility058.blocksAttack(action.kind(), time >= meleeArrival, fixture.incoming().ranged()))
			{
				if (opening) { rootOpportunity = nextAttack; }
				meleeArrival += action.duration();
				nextAttack += action.duration();
			}
		}
	}

	private static int impact(Action action, Roll roll, SplittableRandom random)
	{
		if (action.physicalAvoid() > 0 && random.nextInt(100) < action.physicalAvoid()) { return 0; }
		final boolean critical = random.nextInt(1000) < action.critChance();
		final int state = action.magic() && action.magicSuccess() < 100 && random.nextInt(100) >= action.magicSuccess()
			? (action.partial() ? 2 : 3) : critical ? 1 : 0;
		return roll.damage(state, random);
	}
}
