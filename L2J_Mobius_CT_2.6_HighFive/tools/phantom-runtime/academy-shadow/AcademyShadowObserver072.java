package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Consumer;

import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.events.Containers;
import org.l2jmobius.gameserver.model.events.EventType;
import org.l2jmobius.gameserver.model.events.holders.actor.creature.OnCreatureAttack;
import org.l2jmobius.gameserver.model.events.holders.actor.creature.OnCreatureAttackAvoid;
import org.l2jmobius.gameserver.model.events.holders.actor.creature.OnCreatureDamageDealt;
import org.l2jmobius.gameserver.model.events.listeners.AbstractEventListener;
import org.l2jmobius.gameserver.model.events.listeners.ConsumerEventListener;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.phantoms.combat.AcademyShadowModel072.Pair;
import org.l2jmobius.gameserver.phantoms.combat.AcademyShadowModel072.Score;
import org.l2jmobius.gameserver.phantoms.player.PhantomIdentityLeaseRegistry;

/** No event return values, actor commands, decisions, learning writes or per-hit I/O. */
final class AcademyShadowObserver072
{
	static final long TTL = TimeUnit.SECONDS.toNanos(4);
	record Swing(Object target, long start, Pair damage, Pair hit, Pair crit)
	{
		boolean matches(Object victim, long now)
		{
			return target == victim && now - start >= 0 && now - start < TTL;
		}
	}

	private final ConcurrentHashMap<Player, Swing> pending = new ConcurrentHashMap<>();
	private final LongAdder attempts = new LongAdder(), eligible = new LongAdder(), swords = new LongAdder(), ready = new LongAdder();
	private final LongAdder landed = new LongAdder(), missed = new LongAdder(), discarded = new LongAdder(), matched = new LongAdder();
	private final LongAdder candidates = new LongAdder(), failures = new LongAdder();
	private final Score damage = new Score(), hit = new Score(), crit = new Score();
	private final List<AbstractEventListener> listeners = new ArrayList<>();
	private final AcademyShadowModel072 model;
	private final Instant started = Instant.now();
	private volatile boolean active;

	AcademyShadowObserver072(AcademyShadowModel072 model) { this.model = model; }

	private void attack(OnCreatureAttack event)
	{
		if (!active || !(event.getAttacker() instanceof Player actor)) { return; }
		try
		{
			if (!actor.hasHeadlessOutboundSession() || actor.isDedicatedGeoScout()
				|| PhantomIdentityLeaseRegistry.getInstance().getOwnerKind(actor.getObjectId()) != PhantomIdentityLeaseRegistry.OwnerKind.PHANTOM) { return; }
			final long now = System.nanoTime();
			final Swing previous = pending.remove(actor);
			if (previous != null) { discarded.increment(); }
			if (!(event.getTarget() instanceof Monster victim)) { return; }
			attempts.increment();
			final var weapon = actor.getActiveWeaponItem();
			if (weapon == null || actor.getAttackType() != weapon.getItemType() || !PhantomReserveShots055.supported(weapon.getItemType())) { return; }
			eligible.increment();
			if (pending.size() >= 512 || previous != null && previous.matches(victim, now))
			{
				discarded.increment();
				return;
			}

			Pair amount = null, accuracy = null, critical = null;
			final boolean sword = weapon.getItemType() == WeaponType.SWORD && weapon.getCrystalType().name().equals("NONE");
			final boolean possibleTrial = model.candidate(actor.getPlayerClass().getId(), actor.getLevel(), weapon.getId(), victim.getId());
			if (sword) { swords.increment(); }
			if (possibleTrial) { candidates.increment(); }
			if ((sword || possibleTrial) && PhantomDirectCombat057.basicRefusal(actor, victim, weapon, null) == null)
			{
				final String context = AcademyTactics.context(actor, victim, false, null);
				if (context.startsWith("PVE/READY/W:"))
				{
					ready.increment();
					if (possibleTrial)
					{
						final String key = AcademyTactics.componentKey(actor, victim, null);
						accuracy = model.probability(key, "HIT", Math.clamp((Formulas.physicalHitChance(actor, victim) + 1) / 1000d, 0, 1));
						critical = model.probability(key, "CRIT_GIVEN_HIT", criticalRate(actor, victim));
					}
					if (AcademyShadowModel072.BASIC.equals(context))
					{
						final double normal = PhantomOrdinaryActionForecast.damage(actor, victim, weapon, null, DirectShot.NONE, false);
						final double spike = PhantomOrdinaryActionForecast.damage(actor, victim, weapon, null, DirectShot.NONE, true);
						final double expected = normal + (spike - normal) * criticalRate(actor, victim);
						if (expected > 0 && Double.isFinite(expected)) { amount = new Pair(expected, expected * model.factor); }
					}
				}
			}
			pending.put(actor, new Swing(victim, now, amount, accuracy, critical));
		}
		catch (RuntimeException | LinkageError error) { fail(); }
	}

	private static double criticalRate(Player actor, Monster victim)
	{
		return Math.clamp(Math.ceil(Formulas.physicalCriticalRate(actor, victim)) / 1000d, 0, 1);
	}

	private void fail()
	{
		active = false;
		failures.increment();
	}

	private void outcome(Object attacker, Object victim, boolean success, boolean spike, double value)
	{
		if (!active || !(attacker instanceof Player actor) || !(victim instanceof Monster)) { return; }
		try
		{
			final Swing swing = pending.get(actor);
			if (swing == null || !swing.matches(victim, System.nanoTime()) || !pending.remove(actor, swing)) { return; }
			if (success && (!(value > 0) || !Double.isFinite(value))) { discarded.increment(); return; }
			if (swing.damage != null || swing.hit != null || swing.crit != null) { matched.increment(); }
			hit.accept(swing.hit, success ? 1 : 0, true);
			if (!success) { missed.increment(); return; }
			landed.increment();
			crit.accept(swing.crit, spike ? 1 : 0, true);
			damage.accept(swing.damage, value, false);
		}
		catch (RuntimeException | LinkageError error) { fail(); }
	}

	private void damage(OnCreatureDamageDealt event)
	{
		if (event.getSkill() == null && !event.isDamageOverTime())
		{ outcome(event.getAttacker(), event.getTarget(), true, event.isCritical(), event.getDamage()); }
	}

	private void avoid(OnCreatureAttackAvoid event)
	{
		if (!event.isDamageOverTime()) { outcome(event.getAttacker(), event.getTarget(), false, false, 0); }
	}

	void observe(Path out, int seconds) throws IOException, InterruptedException
	{
		final var global = Containers.Global();
		try
		{
			listeners.add(global.addListener(new ConsumerEventListener(global, EventType.ON_CREATURE_ATTACK, (Consumer<OnCreatureAttack>) this::attack, this)));
			listeners.add(global.addListener(new ConsumerEventListener(global, EventType.ON_CREATURE_DAMAGE_DEALT, (Consumer<OnCreatureDamageDealt>) this::damage, this)));
			listeners.add(global.addListener(new ConsumerEventListener(global, EventType.ON_CREATURE_ATTACK_AVOID, (Consumer<OnCreatureAttackAvoid>) this::avoid, this)));
			final long start = System.nanoTime();
			active = true;
			while (active && System.nanoTime() - start < TimeUnit.SECONDS.toNanos(seconds) && Files.notExists(out.resolve("STOP")))
			{
				pending.forEach((actor, swing) ->
				{
					if (System.nanoTime() - swing.start >= TTL && pending.remove(actor, swing)) { discarded.increment(); }
				});
				report(out, "RUNNING");
				Thread.sleep(5000);
			}
		}
		finally
		{
			active = false;
			for (var listener : listeners) { listener.unregisterMe(); }
			listeners.clear();
			discarded.add(pending.size());
			pending.clear();
		}
		report(out, failures.sum() == 0 ? "DETACHED" : "FAILED");
	}

	private void report(Path out, String state) throws IOException
	{
		final String body = "state\t" + state + "\nstarted\t" + started + "\nupdated\t" + Instant.now()
			+ "\npid\t" + ProcessHandle.current().pid() + "\ngeneration\t" + AcademyShadowModel072.GENERATION
			+ "\ntrialRows\t" + model.trialCount() + "\nattacks\t" + attempts + "\nsingle\t" + eligible + "\nswordsNoGrade\t" + swords
			+ "\ntrialCandidates\t" + candidates + "\nready\t" + ready + "\nlanded\t" + landed + "\nmisses\t" + missed
			+ "\nmatched\t" + matched + "\npending\t" + pending.size() + "\ndiscarded\t" + discarded + "\nfailures\t" + failures
			+ "\nmetric\tpairs\tchanged\tbetter\tworse\tstock\tshadow\ndamageMAE\t" + damage + "\nhitBrier\t" + hit + "\ncritBrier\t" + crit + "\n";
		final Path next = out.resolve("update.tmp");
		Files.writeString(next, body, StandardOpenOption.CREATE_NEW);
		Files.move(next, out.resolve("report.tsv"), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
	}
}
