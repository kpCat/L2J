package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.lang.instrument.Instrumentation;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Properties;

import com.sun.tools.attach.VirtualMachine;

/** Fixed-purpose, finite Owner078-style observer. No class transformers or game commands. */
public final class AcademyShadow072
{
	private static Thread observer;

	private static Path jar() throws Exception
	{
		final Path file = Path.of(AcademyShadow072.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toRealPath();
		if (!Files.isRegularFile(file) || !file.getFileName().toString().equals("academy-shadow-072.jar")
			|| !Files.isRegularFile(file.resolveSibling(".codex-owned.json"))) { throw new IOException("Expected isolated observer jar"); }
		return file;
	}

	private static void identity(Properties properties, Path game, String runtime)
		throws IOException
	{
		if (!runtime.matches("[0-9a-f]{64}") || !runtime.equals(properties.getProperty("phantom.localplay.runtime"))
			|| !"GameServer".equals(properties.getProperty("phantom.localplay.role"))
			|| !game.equals(Path.of(properties.getProperty("user.dir")).toRealPath()))
		{ throw new IOException("Wrong Bartz process"); }
	}

	private static int duration(String text)
	{
		final int seconds = Integer.parseInt(text);
		if (seconds < 30 || seconds > 1800 || seconds % 5 != 0) { throw new IllegalArgumentException("30..1800 seconds, multiples of 5"); }
		return seconds;
	}

	public static void main(String[] args) throws Exception
	{
		if (args.length != 5 || !args[1].matches("[1-9][0-9]*")) { throw new IllegalArgumentException("dist pid startMillis runtime seconds"); }
		final Path dist = Path.of(args[0]).toRealPath();
		final Path game = dist.resolve("game").toRealPath();
		final Path agent = jar();
		final Path root = agent.getParent();
		final int seconds = duration(args[4]);
		if (root.startsWith(dist) || !AcademyKnowledge.enginePin().equals(AcademyShadowModel072.ENGINE)
			|| !AcademyKnowledge.stockPin(game, true).equals(AcademyShadowModel072.LIVE)) { throw new IOException("Target binding"); }
		AcademyShadowModel072.read(root);
		final var process = ProcessHandle.of(Long.parseLong(args[1])).orElseThrow();
		if (process.info().startInstant().orElseThrow().toEpochMilli() != Long.parseLong(args[2])) { throw new IOException("Stale PID"); }
		final var vm = VirtualMachine.attach(args[1]);
		try
		{
			identity(vm.getSystemProperties(), game, args[3]);
			if (!process.isAlive()) { throw new IOException("Bartz exited"); }
			vm.loadAgent(agent.toString(), game + "\n" + args[3] + "\n" + seconds + "\n" + agent);
		}
		finally { vm.detach(); }
	}

	public static synchronized void agentmain(String argument, Instrumentation unused) throws Exception
	{
		final String[] fields = argument.split("\n", -1);
		if (fields.length != 4 || observer != null && observer.isAlive()) { throw new IOException("Invalid or concurrent observation"); }
		final Path game = Path.of(fields[0]);
		identity(System.getProperties(), game, fields[1]);
		final Path agent = jar();
		if (!agent.equals(Path.of(fields[3])) || agent.startsWith(game.getParent())
			|| !AcademyKnowledge.enginePin().equals(AcademyShadowModel072.ENGINE)) { throw new IOException("Observer binding"); }
		final int seconds = duration(fields[2]);
		final Path root = agent.getParent();
		final var probe = new AcademyShadowObserver072(AcademyShadowModel072.read(root));
		final Path out = Files.createDirectory(root.resolve("observations"));
		observer = new Thread(() ->
		{
			try { probe.observe(out, seconds); }
			catch (Exception | LinkageError failure)
			{
				try { Files.writeString(out.resolve("failure.txt"), failure.getClass().getName(), StandardOpenOption.CREATE_NEW); }
				catch (IOException ignored) { /* Never write to game logs. */ }
			}
		}, "academy-shadow-072");
		observer.setDaemon(true);
		observer.setPriority(Thread.MIN_PRIORITY);
		observer.start();
	}

	private AcademyShadow072() { }
}
