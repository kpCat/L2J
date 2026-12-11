package org.l2jmobius.gameserver.phantoms.combat;

import java.time.Duration;
import java.time.Instant;

/** Opt-in diagnostics outside the reservation and result codecs. All elapsed values are nanoseconds. */
public final class AcademyProfile071
{
	static final String PROPERTY = "phantom.academy.profile071";
	private static final boolean ENABLED = Boolean.getBoolean(PROPERTY);
	private static final Span OFF = new Span(null, -1, 0, -1);
	private static final ProcessHandle PROCESS = ENABLED ? ProcessHandle.current() : null;
	private static final long STARTED = ENABLED ? PROCESS.info().startInstant().map(Instant::toEpochMilli).orElse(-1L) : -1L;

	public enum Stage
	{
		PLAN, ROUND_TRIP, WORKER, BOOTSTRAP, SCENE, SCENE_SETUP, SCENE_CLEANUP, WORKER_SHUTDOWN, RECEIPT, COMMIT, VERIFY, EVALUATE
	}

	static boolean enabled() { return ENABLED; }

	public static Span span(Stage stage, int job)
	{
		return ENABLED ? new Span(stage, job, System.nanoTime(), stage == Stage.ROUND_TRIP ? -1 : cpuNanos()) : OFF;
	}

	private static long cpuNanos()
	{
		try { return PROCESS.info().totalCpuDuration().map(Duration::toNanos).orElse(-1L); }
		catch (UnsupportedOperationException | SecurityException unavailable) { return -1; }
	}

	public record Span(Stage stage, int job, long wallBegin, long cpuBegin) implements AutoCloseable
	{
		@Override public void close()
		{
			if (stage == null) { return; }
			final long wall = System.nanoTime() - wallBegin;
			final long cpuEnd = cpuBegin < 0 ? -1 : cpuNanos();
			final long cpu = cpuEnd < cpuBegin || cpuBegin < 0 ? -1 : cpuEnd - cpuBegin;
			System.out.println("ACADEMY_071_PROFILE/1\t" + PROCESS.pid() + "\t" + STARTED + "\t" + stage
				+ "\t" + job + "\t" + wall + "\t" + cpu);
		}
	}

	private AcademyProfile071() { }
}
