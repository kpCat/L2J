package org.l2jmobius.gameserver.model.actor;

import java.util.List;
import java.util.Map;

import org.l2jmobius.gameserver.model.actor.PlayerNativeWork.NativeBoundaryOutcome;
import org.l2jmobius.gameserver.model.actor.tasks.creature.HitTask;
import org.l2jmobius.gameserver.model.item.enums.ShotType;
import org.l2jmobius.gameserver.model.stats.Formulas;

/** Targeted QA helper. Calls the stock write boundary synchronously, without a campaign or a scheduled job. */
public final class AcademyBasicAuditBoundaryProbe
{
	public enum Perturbation { NONE, INVULNERABLE, CP_BETWEEN_PARTS }

	public record Observation(int rollAttempts, Map<String, Double> metrics, AcademyImpact.Settlement settlement) { }

	public static Observation dual(Player source, Player target, Perturbation perturbation) throws Exception
	{
		try (var request = AcademyImpact.requestBasicAudit())
		{
			for (int attempt = 1; attempt <= 64; attempt++)
			{
				try (var impact = AcademyImpact.open(source.getNativeWorkOwner(), source, target, null))
				{
					final HitTask first;
					final HitTask second;
					try (var launch = AcademyImpact.beginBasicAudit(source, target))
					{
						require(launch != null, "private observation bound");
						final boolean firstMissed = Formulas.calcHitMiss(source, target);
						final boolean secondMissed = Formulas.calcHitMiss(source, target);
						if (firstMissed || secondMissed) { continue; }
						first = landedHalf(source, target);
						second = landedHalf(source, target);
						if (first == null || second == null) { continue; }
					}
					require(AcademyImpact.swing(source, target, 2) == impact, "actual callback frame");
					final boolean invulnerable = target.isInvul();
					try
					{
						if (perturbation == Perturbation.INVULNERABLE) { target.setInvul(true); }
						write(source, target, AcademyImpact.bindHit(impact, first, 0));
						require(impact.settlement() == null && impact.basicAuditMetrics().isEmpty(), "partial swing has no complete observation");
						if (perturbation == Perturbation.CP_BETWEEN_PARTS)
						{
							target.setCurrentCp(target.getCurrentCp() + 7.25);
							target.getStatus().stopHpMpRegeneration();
						}
						write(source, target, AcademyImpact.bindHit(impact, second, 1));
						final var metrics = impact.basicAuditMetrics();
						require(!metrics.isEmpty() && impact.settlement() != null, "both real parts recorded");
						return new Observation(attempt, metrics, impact.settlement());
					}
					finally { target.setInvul(invulnerable); }
				}
			}
		}
		throw new AssertionError("No nonzero landed native pair within 64 launch samples");
	}

	private static HitTask landedHalf(Player source, Player target)
	{
		final byte shield = Formulas.calcShldUse(source, target);
		final boolean critical = Formulas.calcCrit(source, target);
		final boolean shot = source.isChargedShot(ShotType.SOULSHOTS);
		final int raw = (int) Formulas.calcPhysDam(source, target, null, shield, critical, shot) / 2;
		return raw > 0 ? new HitTask(source, target, raw, critical, false, shield, shot, false) : null;
	}

	private static void write(Player source, Player target, Runnable callback)
	{
		require(PlayerNativeWork.runAtNativeWriteBoundary(source, PlayerNativeWork.damageRecipients(source, List.of(target)),
			"academy-basic-audit-check", callback) == NativeBoundaryOutcome.EXECUTED, "earned synchronous native writer");
	}

	private static void require(boolean condition, String message)
	{
		if (!condition) { throw new AssertionError(message); }
	}

	private AcademyBasicAuditBoundaryProbe() { }
}
