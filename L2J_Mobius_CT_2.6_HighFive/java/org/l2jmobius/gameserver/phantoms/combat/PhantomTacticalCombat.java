/* Copyright (c) 2013 L2jMobius */
package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.function.LongSupplier;

/** Deterministic projection. Only the caller can attest and submit the first action. */
public final class PhantomTacticalCombat
{
	public static final int MAX_EXPANSIONS = 96;
	public static final int MAX_SOURCES = 32;
	private static final int OPTIONS = 12;
	private static final int WIDTH = 6;
	private static final int DEPTH = 3;
	private static final double HORIZON = 6;
	private static final double PENDING_CAST_SECONDS = 0.6;

	public enum Kind { PHYSICAL, MAGIC, DRAIN, PERIODIC, HEAL, HEAL_OVER_TIME, DEFENSE, CONTROL, ROOT, SILENCE, INTERRUPT, DEBUFF, CHARGE, SOUL, MOVE, RETREAT, REST, MP_RECOVERY, WAIT, UNKNOWN, CP_RECOVERY }

	/** Amount is in native points, or a fractional multiplier for timed defense/debuff. */
	public record Effect(Kind kind, double amount, double seconds, double likelihood, int resourceLimit)
	{
		public Effect(Kind kind, double amount, double seconds, double likelihood)
		{
			this(kind, amount, seconds, likelihood, Integer.MAX_VALUE);
		}
	}
	public record Action(int id, int reuseGroup, boolean ready, boolean projectable, double seconds, double reuse,
		double mp, double hp, double itemPrice, int charges, int souls, boolean redundant, List<Effect> effects, double availableAfter,
		double maximumRange, double walkDestinationRange)
	{
		public Action(int id, int reuseGroup, boolean ready, boolean projectable, double seconds, double reuse,
			double mp, double hp, double itemPrice, int charges, int souls, boolean redundant, List<Effect> effects)
		{
			this(id, reuseGroup, ready, projectable, seconds, reuse, mp, hp, itemPrice, charges, souls, redundant, effects, 0);
		}
		public Action(int id, int reuseGroup, boolean ready, boolean projectable, double seconds, double reuse,
			double mp, double hp, double itemPrice, int charges, int souls, boolean redundant, List<Effect> effects, double availableAfter)
		{
			this(id, reuseGroup, ready, projectable, seconds, reuse, mp, hp, itemPrice, charges, souls, redundant, effects, availableAfter,
				Double.POSITIVE_INFINITY, 0);
		}
		public Action { effects = List.copyOf(effects); }

		/** gapSeconds is a bounded estimate of melee exposure avoided after this verified leg. */
		public static Action walk(int id, Kind kind, boolean reachable, double seconds, double gapSeconds, double destinationRange)
		{
			return new Action(id, id, reachable, reachable, seconds, seconds, 0, 0, 0, 0, 0, false,
				List.of(new Effect(kind, gapSeconds, 0, 1)), 0, Double.POSITIVE_INFINITY, destinationRange);
		}

		public boolean resourceFirst()
		{
			return !effects.isEmpty() && (effects.getFirst().kind() == Kind.CHARGE || effects.getFirst().kind() == Kind.SOUL);
		}

		public boolean usefulAtResources(int availableCharges, int availableSouls, int maximumSouls)
		{
			return !resourceFirst() || effects.stream().anyMatch(effect -> switch (effect.kind())
			{
				case CHARGE -> availableCharges - charges < effect.resourceLimit() && effect.amount() * effect.likelihood() >= 1;
				case SOUL -> availableSouls - souls < Math.min(maximumSouls, effect.resourceLimit()) && effect.amount() * effect.likelihood() >= 1;
				default -> true;
			});
		}

		boolean engagesPrimary()
		{
			return effects.stream().anyMatch(effect -> switch (effect.kind())
			{
				case PHYSICAL, MAGIC, DRAIN, PERIODIC, CONTROL, ROOT, SILENCE, INTERRUPT, DEBUFF -> true;
				default -> false;
			});
		}
	}
	public record Source(double dps, double burst, boolean incoming, boolean reachable, boolean casting, boolean primary,
		double arrivalSeconds, double confidence, boolean cpEligible, boolean footAttack)
	{
		public Source(double dps, double burst, boolean incoming, boolean reachable, boolean casting, boolean primary,
			double arrivalSeconds, double confidence)
		{
			this(dps, burst, incoming, reachable, casting, primary, arrivalSeconds, confidence, true, true);
		}

		public Source(double dps, double burst, boolean incoming, boolean reachable, boolean casting, boolean primary,
			double arrivalSeconds, double confidence, boolean cpEligible)
		{
			this(dps, burst, incoming, reachable, casting, primary, arrivalSeconds, confidence, cpEligible, true);
		}
	}
	public record Scene(double hp, double maximumHp, double cp, double mp, double maximumMp, int charges, int souls,
		double targetHp, double maximumTargetHp, double targetRegen, double outgoingDps, boolean pvp, boolean truncated, List<Source> sources,
		double maximumRecoverableHp)
	{
		public Scene(double hp, double maximumHp, double cp, double mp, double maximumMp, int charges, int souls,
			double targetHp, double maximumTargetHp, double targetRegen, boolean pvp, boolean truncated, List<Source> sources)
		{
			this(hp, maximumHp, cp, mp, maximumMp, charges, souls, targetHp, maximumTargetHp, targetRegen, 0, pvp, truncated, sources, maximumHp);
		}
		public Scene { sources = List.copyOf(sources.subList(0, Math.min(MAX_SOURCES, sources.size()))); }
	}
	public record Threat(double lowDps, double incomingDps, double highDps, double pendingBurst, double confidence,
		double primaryDps, double primaryBurst, double dangerSeconds, double neutralizeSeconds, int attackers, boolean truncated,
		double incomingHpDps, double highHpDps, double pendingHpBurst, double primaryHpBurst) { }
	/** Only first is an executable proposal; projectedActions records the simulated lookahead. */
	public record Decision(Action first, Threat threat, int expansions, boolean budgetLimited, List<Integer> projectedActions) { }
	record Forecast(Decision decision, double score, double elapsed, double hp, double cp, double mp,
		double targetHp, int charges, int souls) { }

	private record State(double hp, double cp, double mp, int charges, int souls, double enemyHp, double elapsed,
		double controlUntil, double rootUntil, double defenseUntil, double defense, double debuffUntil, double debuff,
		double periodicUntil, double periodic, double primaryBurstPrevented, boolean burstSettled, ScheduledHeal heal, boolean engaged,
		double primarySpacingUntil, double positionDistance, boolean ended) { }
	private record ScheduledHeal(double amount, double due) { }
	private record Step(Action action, Node parent, State state, double score) { }
	private record Node(Action first, Step last, double rank, int depth) { }
	private record Search(Node best, Threat threat, int expansions, boolean limited) { }
	private record Option(Action action, double utility) { }

	private static final Comparator<Option> BEST_OPTION = Comparator.comparingDouble(Option::utility).reversed()
		.thenComparingInt(option -> option.action().id());
	private static final Comparator<Node> BEST_NODE = Comparator.comparingDouble(Node::rank).reversed()
		.thenComparingInt(node -> node.first().id());

	private PhantomTacticalCombat() { }

	public static boolean mayWaitForReuse(Scene scene, boolean nativeThreat)
	{
		return !nativeThreat && !scene.truncated() && scene.sources().stream().noneMatch(Source::incoming);
	}

	public static Threat threat(Scene scene)
	{
		double low = 0, expected = 0, high = 0, burst = 0, hpOnly = 0, hpHigh = 0, hpBurst = 0;
		double primaryDps = 0, primaryBurst = 0, primaryHpBurst = 0;
		double confidence = scene.truncated() ? 0.45 : 1;
		int count = 0;
		for (Source source : scene.sources())
		{
			if (!source.incoming())
			{
				// A possible pull affects the upper band only.
				if (source.reachable())
				{
					high += source.dps() * 0.3;
					if (!source.cpEligible()) { hpHigh += source.dps() * 0.3; }
				}
				continue;
			}
			count++;
			confidence = Math.min(confidence, source.confidence());
			final double immediate = source.reachable() && source.arrivalSeconds() <= 1 ? source.dps() : 0;
			low += immediate * source.confidence() * 0.65;
			expected += immediate;
			if (source.primary()) { primaryDps += immediate; }
			final double upperDps = (source.reachable() ? source.dps() : source.dps() * 0.15) * (2 - source.confidence());
			if (!source.cpEligible())
			{
				hpOnly += immediate;
				hpHigh += upperDps;
			}
			high += upperDps;
			if (source.reachable() && source.casting())
			{
				burst += source.burst();
				if (source.primary()) { primaryBurst += source.burst(); }
				if (!source.cpEligible())
				{
					hpBurst += source.burst();
					if (source.primary()) { primaryHpBurst += source.burst(); }
				}
			}
		}
		if (scene.truncated())
		{
			final double unknown = Math.max(high * 0.25, scene.maximumHp() * 0.04);
			high += unknown;
			hpHigh += unknown;
		}
		final double pool = scene.hp() + (scene.pvp() ? scene.cp() : 0);
		final double margin = Math.max(0, pool - burst - scene.maximumHp() * 0.18);
		final double hpMargin = Math.max(0, scene.hp() - hpBurst - scene.maximumHp() * 0.18);
		final double poolDanger = expected > 0 ? margin / expected : Double.POSITIVE_INFINITY;
		final double hpDanger = hpOnly > 0 ? hpMargin / hpOnly : Double.POSITIVE_INFINITY;
		final double net = scene.outgoingDps() - scene.targetRegen();
		return new Threat(low, expected, high, burst, confidence, primaryDps, primaryBurst, Math.min(poolDanger, hpDanger),
			net > 0 ? scene.targetHp() / net : Double.POSITIVE_INFINITY, count, scene.truncated(), hpOnly, hpHigh, hpBurst, primaryHpBurst);
	}

	public static Decision choose(Scene scene, List<Action> actions, LongSupplier clock, long deadline)
	{
		final var search = search(scene, actions, null, clock, deadline);
		return result(search.best(), search.threat(), search.expansions(), search.limited());
	}

	/** Same bounded beam and transition as the stock solver, with only the first move constrained. */
	static Forecast forecast(Scene scene, List<Action> actions, int opening, LongSupplier clock, long deadline)
	{
		final var search = search(scene, actions, opening, clock, deadline);
		final var best = search.best();
		if (best == null) { return null; }
		final var finalState = best.last().state();
		return new Forecast(result(best, search.threat(), search.expansions(), search.limited()), best.rank(),
			finalState.elapsed(), Math.max(0, finalState.hp()), finalState.cp(), finalState.mp(), finalState.enemyHp(),
			finalState.charges(), finalState.souls());
	}

	private static Search search(Scene scene, List<Action> actions, Integer opening, LongSupplier clock, long deadline)
	{
		final Threat threat = threat(scene);
		final double nextCastMp = actions.stream().anyMatch(PhantomTacticalCombat::replenishesMp)
			? actions.stream().filter(action -> action.projectable() && !action.redundant() && action.mp() > 0 && action.engagesPrimary())
				.mapToDouble(Action::mp).min().orElse(0) : 0;
		final State initial = initial(scene);
		List<Node> beam = List.of(new Node(null, null, 0, 0));
		Node best = null;
		int expanded = 0;
		for (int depth = 0; depth < DEPTH; depth++)
		{
			final List<Node> next = new ArrayList<>(WIDTH * OPTIONS);
			for (Node parent : beam)
			{
				final State state = parent.last() == null ? initial : parent.last().state();
				if (state.ended()) { continue; }
				final List<Option> scored = new ArrayList<>(actions.size());
				for (Action action : actions)
				{
					if (clock.getAsLong() - deadline >= 0)
					{
						return new Search(best, threat, expanded, true);
					}
					if (depth == 0 && opening != null && action.id() != opening) { continue; }
					if (!feasible(threat, parent, state, action)) { continue; }
					scored.add(new Option(action, utility(scene, threat, state, action)));
				}
				scored.sort(BEST_OPTION);
				for (Option option : diverse(scored))
				{
					if (expanded == MAX_EXPANSIONS || clock.getAsLong() - deadline >= 0)
					{
						return new Search(best, threat, expanded, true);
					}
					expanded++;
					final Step step = apply(scene, threat, parent, state, option.action(), nextCastMp);
					final double projectedHeal = pendingRecovery(scene, threat, step.state()) * Math.pow(0.72, depth + 1);
					final Node node = new Node(depth == 0 ? step.action() : parent.first(), step, step.score() + projectedHeal, depth + 1);
					if (best == null || BEST_NODE.compare(node, best) < 0) { best = node; }
					next.add(node);
				}
			}
			if (next.isEmpty()) { break; }
			next.sort(BEST_NODE);
			beam = next.subList(0, Math.min(WIDTH, next.size()));
		}
		return new Search(best, threat, expanded, false);
	}

	private static State initial(Scene scene)
	{
		return new State(scene.hp(), scene.pvp() ? scene.cp() : 0, scene.mp(), scene.charges(), scene.souls(),
			scene.targetHp(), 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, false, null, false, 0, 0, false);
	}

	static double openingUtility(Scene scene, Threat threat, Action action)
	{
		final var state = initial(scene);
		return feasible(threat, new Node(null, null, 0, 0), state, action) ? utility(scene, threat, state, action) : Double.NEGATIVE_INFINITY;
	}

	private static Decision result(Node best, Threat threat, int expanded, boolean limited)
	{
		if (best == null) { return new Decision(null, threat, expanded, limited, List.of()); }
		final List<Integer> projection = new ArrayList<>(best.depth());
		for (Step step = best.last(); step != null; step = step.parent().last()) { projection.addFirst(step.action().id()); }
		return new Decision(best.first(), threat, expanded, limited, List.copyOf(projection));
	}

	private static boolean feasible(Threat threat, Node parent, State state, Action action)
	{
		if ((parent.depth() == 0 ? !action.ready() : !action.projectable()) || state.elapsed() < action.availableAfter()) { return false; }
		if (action.redundant() || action.effects().isEmpty() || state.hp() <= action.hp() || state.mp() < action.mp()
			|| state.charges() < action.charges() || state.souls() < action.souls() || state.elapsed() + action.seconds() > HORIZON
			|| !action.usefulAtResources(state.charges(), state.souls(), Integer.MAX_VALUE))
		{
			return false;
		}
		final Effect first = action.effects().getFirst();
		if (first.kind() == Kind.HEAL_OVER_TIME
			&& !survivesToRecovery(threat, state, action.seconds() + first.seconds())) { return false; }
		if (rests(action) && (state.engaged() || threat.attackers() > 0 || threat.truncated())) { return false; }
		if (state.positionDistance() > action.maximumRange() || action.walkDestinationRange() > 0 && state.positionDistance() > 0) { return false; }
		for (Step last = parent.last(); last != null; last = last.parent().last())
		{
			if (last.action().reuseGroup() == action.reuseGroup() && (action.itemPrice() > 0
				|| state.elapsed() < last.state().elapsed() + Math.max(0, last.action().reuse() - last.action().seconds()))) { return false; }
		}
		return true;
	}

	private static boolean rests(Action action)
	{
		return !action.effects().isEmpty() && action.effects().getFirst().kind() == Kind.REST;
	}

	private static boolean replenishesMp(Action action)
	{
		return rests(action) || !action.effects().isEmpty() && action.effects().getFirst().kind() == Kind.MP_RECOVERY
			&& action.effects().getFirst().resourceLimit() != Integer.MAX_VALUE;
	}

	private static double utility(Scene scene, Threat threat, State state, Action action)
	{
		double damage = 0, relief = 0;
		for (Effect effect : action.effects())
		{
			final double value = effect.amount() * effect.likelihood();
			switch (effect.kind())
			{
				case PHYSICAL, MAGIC -> damage += value;
				case PERIODIC -> damage += value * Math.min(Math.min(effect.seconds(), 2), threat.neutralizeSeconds());
				case HEAL, REST -> relief += Math.min(value, scene.maximumHp() - state.hp());
				case HEAL_OVER_TIME -> relief += 0.6 * Math.min(value, Math.max(0, scene.maximumRecoverableHp() - state.hp()));
				case CONTROL, INTERRUPT -> relief += effect.likelihood() * threat.primaryBurst();
				case ROOT -> relief += effect.likelihood() * threat.incomingDps() * 0.1;
				case DEFENSE -> relief += threat.incomingDps() * value;
				default -> { }
			}
		}
		return Math.min(damage, state.enemyHp()) / Math.max(1, scene.maximumTargetHp())
			+ relief / Math.max(1, scene.maximumHp()) - action.mp() / Math.max(1, scene.maximumMp())
			- action.itemPrice() - action.seconds() * 0.1;
	}

	private static List<Option> diverse(List<Option> scored)
	{
		if (scored.size() <= OPTIONS) { return scored; }
		final List<Option> result = new ArrayList<>(OPTIONS);
		final EnumSet<Kind> represented = EnumSet.noneOf(Kind.class);
		for (Option option : scored)
		{
			final Kind family = option.action().effects().getFirst().kind();
			if (represented.add(family)) { result.add(option); }
			if (result.size() == OPTIONS) { return result; }
		}
		for (Option option : scored)
		{
			if (!result.contains(option)) { result.add(option); }
			if (result.size() == OPTIONS) { break; }
		}
		return result;
	}

	private static Step apply(Scene scene, Threat threat, Node parent, State from, Action action, double nextCastMp)
	{
		final double seconds = action.seconds();
		final double elapsed = from.elapsed() + seconds;
		double incoming = 0;
		double bypassCp = 0;
		final boolean burstDue = !from.burstSettled() && elapsed >= PENDING_CAST_SECONDS;
		final boolean engaged = from.engaged() || action.engagesPrimary();
		final boolean walking = action.walkDestinationRange() > 0;
		for (Source source : scene.sources())
		{
			if (!source.reachable() || !source.incoming() && !(source.primary() && engaged)) { continue; }
			final boolean primaryMelee = source.primary() && !source.casting() && source.footAttack();
			final double rootDelay = primaryMelee && source.arrivalSeconds() > from.elapsed() ? from.rootUntil() : 0;
			final double spacing = primaryMelee ? from.primarySpacingUntil() : 0;
			final double start = Math.max(Math.max(Math.max(source.arrivalSeconds(), rootDelay), spacing), source.primary() ? from.controlUntil() : 0);
			double exposure = Math.max(0, elapsed - Math.max(from.elapsed(), start));
			if (walking && primaryMelee && action.effects().getFirst().amount() > 0 && from.rootUntil() > from.elapsed())
			{
				final double leavesReach = from.elapsed() + Math.min(seconds, 0.25);
				exposure -= Math.max(0, Math.min(elapsed, from.rootUntil()) - Math.max(leavesReach, start));
			}
			double damage = source.dps() * (source.incoming() ? 1 : 0.45) * exposure;
			if (burstDue && source.casting())
			{
				damage += source.burst() * (source.primary() ? 1 - from.primaryBurstPrevented() : 1);
			}
			if (!source.cpEligible()) { bypassCp += damage; }
			else { incoming += damage; }
		}
		bypassCp += (threat.highDps() - threat.incomingDps()) * (scene.truncated() ? 0.15 : 0.05) * seconds;
		if (from.defenseUntil() > from.elapsed())
		{
			incoming *= 1 - from.defense();
			bypassCp *= 1 - from.defense();
		}
		double cp = Math.max(0, from.cp() - incoming);
		final double lost = Math.max(0, incoming - from.cp()) + bypassCp + action.hp();
		double hp = from.hp() - lost;
		ScheduledHeal pendingHeal = from.heal();
		if (pendingHeal != null && elapsed >= pendingHeal.due())
		{
			// Pay damage in this interval before crediting the tick.
			if (hp > 0) { hp += Math.min(pendingHeal.amount(), Math.max(0, scene.maximumRecoverableHp() - hp)); }
			pendingHeal = null;
		}
		double mp = from.mp() - action.mp();
		int charges = from.charges() - action.charges(), souls = from.souls() - action.souls();
		double damage = from.periodic() * Math.max(0, Math.min(seconds, from.periodicUntil() - from.elapsed()));
		double controlUntil = from.controlUntil(), rootUntil = from.rootUntil(), defenseUntil = from.defenseUntil(), defense = from.defense();
		double debuffUntil = from.debuffUntil(), debuff = from.debuff();
		double periodicUntil = from.periodicUntil(), periodic = from.periodic();
		double relief = 0;
		double spacingUntil = from.primarySpacingUntil();
		double primaryBurstPrevented = from.primaryBurstPrevented();
		final boolean beforeBurst = !from.burstSettled() && !burstDue;
		boolean escaped = false;
		if (hp > 0)
		{
			for (Effect effect : action.effects())
			{
				final double amount = effect.amount() * effect.likelihood();
				switch (effect.kind())
				{
					case PHYSICAL, MAGIC -> damage += amount * (from.debuffUntil() > elapsed ? 1 + from.debuff() : 1);
					case DRAIN -> hp += Math.min(Math.min(from.enemyHp(), damage) * amount, scene.maximumHp() - hp);
					case HEAL -> hp += Math.min(amount, scene.maximumHp() - hp);
					case HEAL_OVER_TIME -> pendingHeal = new ScheduledHeal(amount, elapsed + effect.seconds());
					case CONTROL ->
					{
						final double duration = effect.seconds() * effect.likelihood();
						if (controlUntil <= elapsed)
						{
							controlUntil = elapsed + duration;
							relief += Math.min(1, duration) * threat.primaryDps() * 0.45;
							if (beforeBurst) { primaryBurstPrevented = Math.max(primaryBurstPrevented, effect.likelihood()); }
						}
					}
					case ROOT -> { if (rootUntil <= elapsed) { rootUntil = elapsed + effect.seconds() * effect.likelihood(); } }
					case INTERRUPT ->
					{
						if (beforeBurst) { primaryBurstPrevented = Math.max(primaryBurstPrevented, effect.likelihood()); }
					}
					case DEFENSE -> { defenseUntil = elapsed + effect.seconds(); defense = Math.min(0.8, amount); }
					case DEBUFF -> { debuffUntil = elapsed + effect.seconds(); debuff = Math.min(0.5, amount); }
					case PERIODIC ->
					{
						if (periodicUntil <= elapsed)
						{
							periodicUntil = elapsed + Math.min(effect.seconds(), threat.neutralizeSeconds());
							periodic = amount;
						}
					}
					case CHARGE -> charges += Math.clamp((int) amount, 0, Math.max(0, effect.resourceLimit() - charges));
					case SOUL -> souls += Math.clamp((int) amount, 0, Math.max(0, effect.resourceLimit() - souls));
					case MOVE -> spacingUntil = elapsed + Math.min(2.5, amount + Math.max(0, rootUntil - elapsed));
					case RETREAT ->
					{
						// Finish the projected encounter at the withdrawal leg. Credit only the
						// near-term exposure the route might avoid, not restored HP or a completed escape.
						relief += threat.primaryDps() * Math.min(1.4, amount);
						escaped = true;
					}
					case REST -> hp += Math.min(amount, Math.max(0, scene.maximumRecoverableHp() - hp));
					case MP_RECOVERY -> mp += Math.min(amount, Math.max(0, Math.min(scene.maximumMp(), effect.resourceLimit()) - mp));
					case CP_RECOVERY -> cp += Math.min(amount, Math.max(0, effect.resourceLimit() - cp));
					case SILENCE, WAIT, UNKNOWN -> { }
				}
			}
		}
		if (primaryBurstPrevented > from.primaryBurstPrevented())
		{
			relief += threat.primaryBurst() * (primaryBurstPrevented - from.primaryBurstPrevented());
		}
		final double dealt = Math.min(from.enemyHp(), damage);
		final double enemyHp = dealt >= from.enemyHp() ? 0 : Math.min(scene.maximumTargetHp(), from.enemyHp() - dealt + scene.targetRegen() * seconds);
		final boolean won = enemyHp <= 0 && hp > 0;
		final double survivalWeight = survivalWeight(scene, from.hp());
		final double progress = (dealt / Math.max(1, scene.maximumTargetHp()) * 1.6) + (won ? 1.3 : 0);
		final double survival = (hp - from.hp() + relief + (cp - from.cp()) * 0.6) / Math.max(1, scene.maximumHp()) * survivalWeight;
		final double price = action.mp() / Math.max(1, scene.maximumMp()) * (from.mp() < scene.maximumMp() * 0.35 ? 1.15 : 0.7)
			+ action.itemPrice() + 0.12 * seconds;
		final double reserveValue = replenishesMp(action) ? restReserveValue(scene, threat, from.mp(), mp, nextCastMp) : 0;
		final double utility = hp <= 0 ? -8 : progress + survival + reserveValue - price;
		final double score = (parent.last() == null ? 0 : parent.last().score()) + utility * Math.pow(0.72, parent.depth());
		final State next = new State(hp, cp, mp, charges, souls, enemyHp, elapsed, controlUntil, rootUntil, defenseUntil, defense, debuffUntil,
			debuff, periodicUntil, periodic, primaryBurstPrevented, from.burstSettled() || burstDue, pendingHeal, engaged,
			spacingUntil, walking ? action.walkDestinationRange() : from.positionDistance(), hp <= 0 || won || escaped);
		return new Step(action, parent, next, score);
	}

	private static double restReserveValue(Scene scene, Threat threat, double before, double after, double castMp)
	{
		if (castMp <= 0 || after <= before) { return 0; }
		final double reserve = Math.min(scene.maximumMp(), 2 * castMp);
		final double gained = (Math.min(after, reserve) - Math.min(before, reserve)) / reserve;
		if (before < castMp && after >= castMp) { return gained * 1.15 + 0.45; }
		// A long encounter may need the second affordable cast before the first is spent.
		final boolean second = threat.neutralizeSeconds() > HORIZON && reserve >= 2 * castMp && before < reserve && after >= reserve;
		return gained * 1.15 + (second ? 0.65 : 0);
	}

	private static double pendingRecovery(Scene scene, Threat threat, State state)
	{
		final ScheduledHeal heal = state.heal();
		if (heal == null || state.ended()) { return 0; }
		final double delay = heal.due() - state.elapsed();
		if (!survivesToRecovery(threat, state, delay)) { return 0; }
		final double hpBeforeTick = state.hp() - recoveryHpLoss(threat, state, delay, false);
		return 0.7 * Math.min(heal.amount(), Math.max(0, scene.maximumRecoverableHp() - hpBeforeTick)) / Math.max(1, scene.maximumHp())
			* survivalWeight(scene, state.hp());
	}

	private static boolean survivesToRecovery(Threat threat, State state, double delay)
	{
		final double then = state.elapsed() + delay;
		return then <= HORIZON && state.hp() > recoveryHpLoss(threat, state, delay, true);
	}

	private static double recoveryHpLoss(Threat threat, State state, double delay, boolean upper)
	{
		double incoming = (upper ? threat.highDps() : threat.incomingDps()) * delay;
		double bypass = (upper ? threat.highHpDps() : threat.incomingHpDps()) * delay;
		if (!state.burstSettled() && state.elapsed() + delay >= PENDING_CAST_SECONDS)
		{
			incoming += threat.pendingBurst() - threat.primaryBurst() * state.primaryBurstPrevented();
			bypass += threat.pendingHpBurst() - threat.primaryHpBurst() * state.primaryBurstPrevented();
		}
		return bypass + Math.max(0, incoming - bypass - state.cp());
	}

	private static double survivalWeight(Scene scene, double hp)
	{
		return (scene.pvp() ? 1.5 : 1) * (hp < scene.maximumHp() * 0.45 ? 2.4 : 1);
	}

}
