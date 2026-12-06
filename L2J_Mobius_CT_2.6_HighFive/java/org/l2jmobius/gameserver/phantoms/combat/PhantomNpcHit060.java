package org.l2jmobius.gameserver.phantoms.combat;

import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.Target;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.item.enums.ShotType;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.model.stats.Stat;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Incoming;

/** Read-only witness for one native single-hit windup. The task retains its original outcome and lifetime. */
public final class PhantomNpcHit060
{
	private static final boolean ENABLED = Boolean.getBoolean("phantom.combat.opening060")
		|| System.getProperty("phantom.combat.sim060", "OFF").matches("FOLLOW(?:-R2)?:[a-f0-9]{64}");
	private final Target _attacker;
	private final int _recipient;
	private final long _epoch;
	private final long _attackEnd;
	private final Incoming _reserved;
	private volatile ScheduledFuture<?> _task;
	private volatile boolean _settling;

	public record View(Target attacker, long attackEndNanos, long settlesByNanos, long remainingNanos, Incoming reserved) { }

	private PhantomNpcHit060(Target attacker, int recipient, long epoch, long attackEnd, Incoming reserved)
	{
		_attacker = attacker;
		_recipient = recipient;
		_epoch = epoch;
		_attackEnd = attackEnd;
		_reserved = reserved;
	}

	public static PhantomNpcHit060 capture(Creature creature, Creature recipient, boolean charged, int delay)
	{
		if (!ENABLED || charged || delay <= 0 || !(creature instanceof Monster npc) || !(recipient instanceof Player actor)) { return null; }
		final var owner = actor.getNativeWorkOwner();
		if (owner == null || owner.player() != actor || !owner.isCurrent() || owner.sealed() || !npc.isSpawned()
			|| npc.isRaid() || npc.isChampion() || npc.isQuestMonster() || npc.isMinion() || npc.isRaidMinion()
			|| npc.hasMinions() || npc.getLeader() != null || npc.getTemplate().getSoulShot() != 0
			|| npc.getSecondaryWeaponItem() != null || npc.isChargedShot(ShotType.SOULSHOTS)
			|| npc.getActiveWeaponItem() != null && !PhantomReserveShots055.supported(npc.getAttackType())) { return null; }
		try
		{
			final var target = npc.getNativeEvidenceTarget();
			final int spread = (int) npc.calcStat(Stat.RANDOM_DAMAGE, 0);
			final int period = npc.calculateTimeBetweenAttacks();
			if (target.spawnGeneration() <= 0 || spread < 0 || spread >= 100 || period <= delay) { return null; }
			final double shield = Formulas.trainingShieldRate(npc, actor);
			final var incoming = new Incoming(0, delay, period, Formulas.physicalHitChance(npc, actor), Formulas.physicalCriticalRate(npc, actor),
				PhantomUtilityProjection058.swing(npc, actor, npc.getPAtk(actor), actor.getPDef(npc), shield > 0),
				spread, PlayerConfig.RANDOMIZE_AUTO_ATTACK_DAMAGE, shield, PlayerConfig.ALT_PERFECT_SHLD_BLOCK, false);
			return new PhantomNpcHit060(target, actor.getObjectId(), owner.epoch(), npc.getAttackEndTime(), incoming);
		}
		catch (IllegalArgumentException | ArithmeticException unsupported) { return null; }
	}

	public Runnable settle(Runnable hit)
	{
		return () ->
		{
			_settling = true;
			_task = null;
			hit.run();
		};
	}

	public void submitted(ScheduledFuture<?> task)
	{
		_task = task;
		if (_settling) { _task = null; }
	}

	public View view(Creature attacker, Player actor, long now)
	{
		final var task = _task;
		if (task == null || _settling || task.isDone() || task.isCancelled() || _attackEnd - now <= 0
			|| !(attacker instanceof Monster npc) || !npc.isSpawned() || npc.isAlikeDead() || actor.isAlikeDead()
			|| npc.getAttackEndTime() != _attackEnd || !_attacker.equals(npc.getNativeEvidenceTarget())
			|| actor.getObjectId() != _recipient || actor.getInstanceId() != npc.getInstanceId()
			|| !npc.isInSurroundingRegion(actor)) { return null; }
		final var owner = actor.getNativeWorkOwner();
		if (owner == null || owner.player() != actor || owner.epoch() != _epoch || !owner.isCurrent() || owner.sealed()) { return null; }
		final long until = System.nanoTime() + task.getDelay(TimeUnit.NANOSECONDS);
		final long remaining = until - now;
		return remaining > 0 && until - _attackEnd <= 0 && !_settling
			? new View(_attacker, _attackEnd, until, remaining, _reserved) : null;
	}
}
