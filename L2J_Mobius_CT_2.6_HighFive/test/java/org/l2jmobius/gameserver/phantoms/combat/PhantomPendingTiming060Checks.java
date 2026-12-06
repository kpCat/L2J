package org.l2jmobius.gameserver.phantoms.combat;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.stats.Formulas.DirectDamage;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScalarTraining.Outcome;
import org.l2jmobius.gameserver.phantoms.combat.PhantomOpeningProjection060.Geometry;
import org.l2jmobius.gameserver.phantoms.combat.PhantomOpeningProjection060.Resources;
import org.l2jmobius.gameserver.phantoms.combat.PhantomOpeningProjection060.Snapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSoloOpening060.Context;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSoloOpening060.Pending;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSoloOpening060.Phase;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSoloUtility058.Support;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityCourse058.Generation;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityCourse058.Opening;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityCourse058.Plan;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityCourse058.Version;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Action;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Channels;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Fixture;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Incoming;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Roll;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Shot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Swing;

/** DB-free control of pending boundaries used for signed result reuse. */
public final class PhantomPendingTiming060Checks
{
	/** Uses the stock test's spawned actor, target, geodata and real HitTask. The index is fixture-only. */
	public static void nativeAdvice(Player actor, Monster npc, Skill skill) throws Exception
	{
		final var generator = new PhantomCombatScenarioGenerator(PhantomCombatContextCatalog.load(Path.of(".").toRealPath()));
		final Predicate<Skill> admitted = candidate -> candidate == skill || candidate.getId() == 3;
		for (int i = 0; i < 8; i++) { PhantomOpeningProjection060.project(generator, capture(actor, npc, admitted)); }
		final var initialMarker = attack(actor, npc);
		final var captured = PhantomOpeningProjection060.project(generator, capture(actor, npc, admitted));
		final var original = widestWindow(captured);
		awaitSettlement(actor, npc, initialMarker.settlesByNanos());
		actor.setCurrentHp(actor.getMaxHp());
		actor.getStatus().stopHpMpRegeneration();
		final var window = original.pendingWindow();
		System.out.printf("NATIVE060 PENDING_ADVICE fixturePendingMs=%d window=%s casts=%s intervals=%d/%d%n", original.pending().settlementMillis(),
			window, original.fixture().actions().stream().map(action -> action.id() + "/" + action.reuse() + "/" + action.modes().getFirst().cast()).toList(),
			original.pending().reserved().interval(), original.fixture().incoming().interval());
		require(window != null && window.lastMillis() - window.firstMillis() >= 4, "no native interval covers the decision allowance");
		final var cell = PhantomCombatCampaign060.cell(original.key(), original);
		final var direct = original.fixture().actions().stream().filter(action -> action.kind() == Support.DIRECT_DAMAGE).findFirst().orElseThrow();
		final var choice = new Opening(direct.id(), direct.rank(), direct.kind());
		final var generation = new Generation(Set.of(cell.prefix()), Map.of(cell.key(), choice), null, null, null);
		final var plan = new Plan(null, null, null, null, null, null, false, List.of(cell), Version.OPENING);
		final var advisor = new PhantomOpeningAdvice060();
		advisor.prepare(generator, generation, PhantomOpeningAdvice060.pendingAliases(plan, Map.of(cell.key(), original), generation));
		final long budget = TimeUnit.MILLISECONDS.toNanos(2);
		final var marker = attack(actor, npc);
		while (marker.settlesByNanos() - System.nanoTime() > TimeUnit.MILLISECONDS.toNanos(window.lastMillis())) { Thread.yield(); }
		PhantomOpeningAdvice060.Verified verified = null;
		while (window.contains(marker.settlesByNanos() - (System.nanoTime() + budget)))
		{
			advisor.offer(actor, npc, generation, admitted, false);
			final var result = advisor.ready(actor, npc, generation);
			if (result != null && result.compatible() && result.current(actor, npc, admitted, false, System.nanoTime() + budget))
			{
				verified = result;
				break;
			}
			Thread.yield();
		}
		require(verified != null && verified.key().equals(original.key()) && verified.opening().equals(choice),
			"actual pending marker did not survive async offer and owned revalidation");
		final var confirmed = npc.observePendingNpcHit060(actor, System.nanoTime());
		require(confirmed != null && confirmed.attackEndNanos() == marker.attackEndNanos(), "pending hit generation changed");
		awaitSettlement(actor, npc, marker.settlesByNanos());
		require(npc.observePendingNpcHit060(actor, System.nanoTime()) == null
			&& !verified.current(actor, npc, admitted, false, System.nanoTime() + budget), "settled hit kept the proposed action current");
		System.out.printf("NATIVE060 PENDING_ADVICE FIXTURE_INDEX PASS sourceNanos=%d recheckedNanos=%d%n",
			original.pending().remainingNanos(), confirmed.remainingNanos());
	}

	private static PhantomNpcHit060.View attack(Player actor, Monster npc)
	{
		npc.disableCoreAI(false);
		try { npc.doAttack(actor); }
		finally { npc.disableCoreAI(true); }
		final var marker = npc.observePendingNpcHit060(actor, System.nanoTime());
		require(marker != null, "isolated NPC attack did not schedule a real pending hit");
		return marker;
	}

	private static void awaitSettlement(Player actor, Monster npc, long scheduled) throws InterruptedException
	{
		final long expires = scheduled + TimeUnit.SECONDS.toNanos(2);
		while (npc.isAttackingNow() && System.nanoTime() - expires < 0) { Thread.sleep(2); }
		require(npc.observePendingNpcHit060(actor, System.nanoTime()) == null && !npc.isAttackingNow(), "native swing did not retire");
	}

	private static Context widestWindow(Context captured)
	{
		Context best = captured;
		int width = 0;
		for (long time = captured.pending().settlementMillis(); time > 0;)
		{
			final var context = new Context(captured.fixture(), captured.maximumMp(), Phase.PENDING_NPC_HIT,
				new Pending(TimeUnit.MILLISECONDS.toNanos(time), captured.pending().reserved()));
			final var window = context.pendingWindow();
			if (window == null) { time--; continue; }
			final int span = window.lastMillis() - window.firstMillis() + 1;
			if (span > width) { best = context; width = span; }
			if (span >= 12) { break; }
			time = window.firstMillis() - 1L;
		}
		return best;
	}

	private static Snapshot capture(Player actor, Monster npc, Predicate<Skill> admitted)
	{
		return PhantomOpeningProjection060.capture(actor, npc, false, admitted, System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(100));
	}

	public static void main(String[] args)
	{
		final var direct = List.of(action(0, Support.DIRECT_DAMAGE, 200, 600, 25, 0),
			action(1, Support.DIRECT_DAMAGE, 600, 0, 50, 0));
		final Context source = context(240, direct), later = context(360, direct), beforeImpact = context(195, direct);
		final var window = source.pendingWindow();
		require(!source.key().equals(later.key()) && window.contains(later.pending()), "distinct integer times in the same proven window");
		require(!window.contains(beforeImpact.pending()) && !window.contains(context(200, direct).pending()), "early hit and tie must fall back");
		boolean differingDeathTime = false;
		for (int action = 0; action < direct.size(); action++)
		{
			for (long seed = 0; seed < 128; seed++)
			{
				final var a = source.simulate(action, seed);
				final var b = later.simulate(action, seed);
				require(a.outcome() == b.outcome() && a.first() == b.first() && a.hp() == b.hp() && a.mp() == b.mp()
					&& a.enemyHp() == b.enemyHp() && a.items() == b.items() && a.witness().equals(b.witness()), "paired criteria changed");
				if (a.outcome() == Outcome.KILL) { require(a.millis() == b.millis(), "kill efficiency time changed"); }
				if (a.outcome() == Outcome.DEATH && a.millis() != b.millis()) { differingDeathTime = true; }
			}
		}
		require(differingDeathTime, "the test exercised native settlement before a fatal outcome");

		final var withDefense = List.of(action(0, Support.DIRECT_DAMAGE, 100, 300, 25, 0), action(2, Support.DEFENSE, 100, 0, 0, 650));
		final Context protectedFollowUp = context(140, withDefense), unprotectedFollowUp = context(160, withDefense);
		require(!protectedFollowUp.pendingWindow().contains(unprotectedFollowUp.pending()), "shifted NPC time crossed the defense expiry");
		aliasReuse(source, later, beforeImpact);
		System.out.println("PHANTOM_060_PENDING_TIMING_PROOF PASS");
	}

	private static void aliasReuse(Context historical, Context requested, Context early)
	{
		final var saved = PhantomCombatCampaign060.cell(historical.key(), historical);
		final var alternate = PhantomCombatCampaign060.cell(requested.key(), requested);
		final var opening = new Opening(0, 0, Support.DIRECT_DAMAGE);
		final var another = new Opening(1, 1, Support.DIRECT_DAMAGE);
		final var single = new Plan(null, null, null, null, null, null, true, List.of(saved), Version.OPENING);
		final var replay = Map.of(historical.key(), historical, requested.key(), requested);
		final var old = new Generation(Set.of(saved.prefix()), Map.of(saved.key(), opening), null, null, null);
		final var aliases = PhantomOpeningAdvice060.pendingAliases(single, replay, old);
		final var matched = aliases.match(requested);
		require(matched != null && saved.key().equals(matched.key()) && aliases.match(early) == null, "reuse must point to the exact trained key");
		final var conflictingPlan = new Plan(null, null, null, null, null, null, true, List.of(saved, alternate), Version.OPENING);
		final var conflict = new Generation(Set.of(saved.prefix()), Map.of(saved.key(), opening, alternate.key(), another), null, null, null);
		require(PhantomOpeningAdvice060.pendingAliases(conflictingPlan, replay, conflict).match(requested) == null, "conflicting proof must suppress the alias");

		final var offer = snapshot(requested, 10, 40);
		final var current = snapshot(historical, 10, 40);
		require(PhantomOpeningAdvice060.sameFacts(offer, current, matched.window()), "the same native swing remained in the proved interval");
		require(!PhantomOpeningAdvice060.sameFacts(current, offer, matched.window())
			&& !PhantomOpeningAdvice060.sameFacts(offer, snapshot(historical, 11, 40), matched.window())
			&& !PhantomOpeningAdvice060.sameFacts(offer, snapshot(historical, 10, 39), matched.window())
			&& !PhantomOpeningAdvice060.sameFacts(offer, snapshot(early, 10, 40), matched.window()), "stale marker, state or timing must fail closed");
	}

	private static Snapshot snapshot(Context context, long marker, double hp)
	{
		final var f = context.fixture();
		return new Snapshot(f.profession(), 0, f.level(), f.npc(), 3, null, new Resources(hp, 100, 100, 91, 91, 91),
			50, 50, 0, 0, new Geometry(8, 25, 25, true, true, false, true, false, true), List.of(), f.channels(),
			0, 0, false, false, context.phase(), context.pending(), f.incoming(), f.actions(), List.of(), marker);
	}

	private static Context context(int remainingMillis, List<Action> actions)
	{
		final var reserved = new Incoming(0, 300, 600, 600, 0, swing(50), 0, false, 0, 0, false);
		final var next = new Incoming(0, 350, 600, 999, 0, swing(20), 0, false, 0, 0, false);
		final var fixture = new Fixture(10, 4, 6, 20481, "stock", "scene", 40, 100, 100, 91, 91, 50,
			new Channels(Shot.NONE, Shot.NONE, false), 0, false, next, actions);
		return new Context(fixture, 91, Phase.PENDING_NPC_HIT, new Pending(1_000_000L * remainingMillis, reserved));
	}

	private static Swing swing(int value)
	{
		final var damage = new DirectDamage(value, true, List.of());
		return new Swing(damage, damage, damage, damage);
	}

	private static Action action(int id, Support kind, int cast, int reuse, int damage, int duration)
	{
		final var roll = new Roll(damage, damage, damage, damage, cast, 0, 100, null);
		return new Action(id, id == 0 ? 0 : 1, kind, id, reuse, 0, 0, 0, 999, 0, 100, id == 1, false, 0,
			DirectShot.NONE, duration, 0, 1, duration == 0 ? null : swing(1), List.of(roll, roll, roll, roll));
	}

	private static void require(boolean condition, String message)
	{
		if (!condition) { throw new AssertionError(message); }
	}
}
