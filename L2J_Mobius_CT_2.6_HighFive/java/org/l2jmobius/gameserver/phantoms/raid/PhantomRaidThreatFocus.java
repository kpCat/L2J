package org.l2jmobius.gameserver.phantoms.raid;

import java.util.Comparator;
import java.util.List;

/** Common ordinary-raid focus over the party's observed incoming attacks. */
public final class PhantomRaidThreatFocus
{
	public record Victim(String stableKey, int hpPercent, boolean collector, List<Integer> attackers)
	{
		public Victim { attackers = List.copyOf(attackers); }
	}

	private PhantomRaidThreatFocus() { }

	public static List<Integer> attackers(List<Victim> victims, int bossObjectId, int limit)
	{
		return victims.stream().map(victim -> new Victim(victim.stableKey(), victim.hpPercent(), victim.collector(),
				victim.attackers().stream().filter(id -> id > 0 && id != bossObjectId).distinct().sorted().toList()))
			.filter(victim -> !victim.attackers().isEmpty())
			.sorted(Comparator.comparingInt(Victim::hpPercent).thenComparing(Victim::collector)
				.thenComparing(Comparator.comparingInt((Victim victim) -> victim.attackers().size()).reversed())
				.thenComparing(Victim::stableKey))
			.flatMap(victim -> victim.attackers().stream())
			.distinct().limit(limit).toList();
	}

	public static int focus(int previous, List<Integer> attackers)
	{
		return attackers.contains(previous) ? previous : attackers.isEmpty() ? 0 : attackers.getFirst();
	}

	/** A target that can still be finished before its partner's recovery takes precedence. */
	public static boolean finishBeforeRecovery(double hp, double damagePerSecond, long remainingMillis)
	{
		return hp > 0 && damagePerSecond > 0 && Double.isFinite(hp) && Double.isFinite(damagePerSecond)
			&& remainingMillis > 0 && hp / damagePerSecond < remainingMillis / 1000d;
	}
}
