package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.lang.instrument.Instrumentation;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Properties;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

import com.sun.tools.attach.VirtualMachine;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.events.Containers;
import org.l2jmobius.gameserver.model.events.EventType;
import org.l2jmobius.gameserver.model.events.holders.actor.creature.OnCreatureAttack;
import org.l2jmobius.gameserver.model.events.holders.actor.creature.OnCreatureAttackAvoid;
import org.l2jmobius.gameserver.model.events.holders.actor.creature.OnCreatureDamageDealt;
import org.l2jmobius.gameserver.model.events.listeners.AbstractEventListener;
import org.l2jmobius.gameserver.model.events.listeners.ConsumerEventListener;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.phantoms.player.PhantomIdentityLeaseRegistry;

/** Bounded native observations only. No object identifiers or character names leave the JVM. */
public final class AcademyField087
{
	static final String HEADER = "fight\tclass\tlevel\tweapon\tgrade\titem\tshot\tangle\tnpc\tnpcLevel\thit\tcrit\tcontext\tkey\tlanded\tcritical";
	private static Thread running;
	private record Swing(Monster target, long time, String features) { }
	private record Encounter(int actor, int victim) { }
	private final ConcurrentHashMap<Player, Swing> pending = new ConcurrentHashMap<>();
	private final ConcurrentHashMap<Encounter, Long> fights = new ConcurrentHashMap<>();
	private final AtomicLong serial = new AtomicLong(), dropped = new AtomicLong();
	private final ArrayBlockingQueue<String> buffer = new ArrayBlockingQueue<>(2048);
	private volatile boolean active, failed;

	private static Path jar() throws Exception
	{
		final Path path = Path.of(AcademyField087.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toRealPath();
		if (!path.getFileName().toString().equals("field087.jar") || !Files.isRegularFile(path.getParent().getParent().resolve(".codex-owned.json")))
		{ throw new IOException("Field scratch binding"); }
		return path;
	}

	private static void verify(Properties props, String runtime, String game) throws IOException
	{
		if (!"GameServer".equals(props.getProperty("phantom.localplay.role")) || !runtime.matches("[0-9a-f]{64}")
			|| !runtime.equals(props.getProperty("phantom.localplay.runtime")) || !Path.of(game).equals(Path.of(props.getProperty("user.dir")).toRealPath())
			|| !AcademyKnowledge.enginePin().equals(AcademyShadowModel072.ENGINE)) { throw new IOException("Wrong Bartz"); }
	}

	public static void main(String[] args) throws Exception
	{
		if (args.length != 6 || !args[1].matches("[1-9][0-9]*")) { throw new IllegalArgumentException("dist pid startMillis runtime selection|blind seconds"); }
		final Path dist = Path.of(args[0]).toRealPath();
		final Path game = dist.resolve("game").toRealPath();
		final Path agent = jar();
		if (agent.startsWith(dist) || !AcademyKnowledge.stockPin(game, true).equals(AcademyShadowModel072.LIVE)) { throw new IOException("Live binding"); }
		final var process = ProcessHandle.of(Long.parseLong(args[1])).orElseThrow();
		if (process.info().startInstant().orElseThrow().toEpochMilli() != Long.parseLong(args[2])) { throw new IOException("Reused PID"); }
		final var vm = VirtualMachine.attach(args[1]);
		try
		{
			verify(vm.getSystemProperties(), args[3], game.toString());
			if (!process.isAlive()) { throw new IOException("Process exited"); }
			vm.loadAgent(agent.toString(), String.join("\n", game.toString(), args[3], agent.toString(), args[4], args[5]));
		}
		finally { vm.detach(); }
	}

	public static synchronized void agentmain(String args, Instrumentation unused) throws Exception
	{
		final var f = args.split("\n", -1);
		if (f.length != 5 || !f[3].matches("selection|blind") || !jar().equals(Path.of(f[2])) || running != null && running.isAlive())
		{ throw new IOException("Field window binding"); }
		verify(System.getProperties(), f[1], f[0]);
		final int seconds = Integer.parseInt(f[4]);
		if (seconds < 60 || seconds > 1800) { throw new IOException("Window duration"); }
		final Path root = jar().getParent();
		final String frozen = f[3].equals("selection") ? "-" : PhantomSimCompatibility052.fileFingerprint(root.resolve("frozen.tsv"));
		final Path out = Files.createDirectory(root.resolve(f[3]));
		running = new Thread(() ->
		{
			try { new AcademyField087().observe(out, seconds, frozen); }
			catch (Exception | LinkageError error)
			{
				try { Files.writeString(out.resolve("failure.txt"), error.getClass().getName(), StandardOpenOption.CREATE_NEW); }
				catch (IOException ignored) { /* No game log writes. */ }
			}
		}, "academy-field-087");
		running.setDaemon(true);
		running.setPriority(Thread.MIN_PRIORITY);
		running.start();
	}

	private void attack(OnCreatureAttack event)
	{
		if (!active || !(event.getAttacker() instanceof Player actor)) { return; }
		try
		{
			if (!actor.hasHeadlessOutboundSession() || actor.isDedicatedGeoScout()
				|| PhantomIdentityLeaseRegistry.getInstance().getOwnerKind(actor.getObjectId()) != PhantomIdentityLeaseRegistry.OwnerKind.PHANTOM) { return; }
			final long now = System.nanoTime();
			final Swing prior = pending.remove(actor);
			if (prior != null) { dropped.incrementAndGet(); }
			if (!(event.getTarget() instanceof Monster target) || target.isRaid() || target.isRaidMinion() || target.isChampion()) { return; }
			final var weapon = actor.getActiveWeaponItem();
			if (weapon == null || actor.getAttackType() != weapon.getItemType() || !PhantomReserveShots055.supported(weapon.getItemType())) { return; }
			if (pending.size() >= 512 || fights.size() >= 8192 || prior != null && prior.target == target && now - prior.time < 4_000_000_000L)
			{ dropped.incrementAndGet(); return; }
			final long encounter = fights.computeIfAbsent(new Encounter(actor.getObjectId(), target.getObjectId()), ignored -> serial.incrementAndGet());
			final String context = AcademyTactics.context(actor, target, false, null);
			final String key = AcademyTactics.componentKey(actor, target, null);
			final String features = encounter + "\t" + actor.getPlayerClass().getId() + "\t" + actor.getLevel()
				+ "\t" + weapon.getItemType().name() + "\t" + weapon.getCrystalType().name() + "\t" + weapon.getId()
				+ "\t" + PlayerNativeEvidence.directShotMode(PlayerNativeEvidence.directShotFlags(actor.getActiveWeaponInstance()), false)
				+ "\t" + (actor.isBehind(target) ? "REAR" : actor.isInFrontOf(target) ? "FRONT" : "SIDE")
				+ "\t" + target.getId() + "\t" + target.getLevel()
				+ "\t" + Math.clamp((Formulas.physicalHitChance(actor, target) + 1) / 1000d, 0, 1)
				+ "\t" + Math.clamp(Math.ceil(Formulas.physicalCriticalRate(actor, target)) / 1000d, 0, 1)
				+ "\t" + context + "\t" + key;
			pending.put(actor, new Swing(target, now, features));
		}
		catch (RuntimeException | LinkageError error) { failed = true; active = false; }
	}

	private void outcome(Object attacker, Object target, boolean landed, boolean crit)
	{
		if (!active || !(attacker instanceof Player actor)) { return; }
		final Swing swing = pending.get(actor);
		if (swing == null || swing.target != target || !pending.remove(actor, swing)) { return; }
		if (System.nanoTime() - swing.time >= 4_000_000_000L || !buffer.offer(swing.features + (landed ? crit ? "\t1\t1" : "\t1\t0" : "\t0\t0")))
		{ dropped.incrementAndGet(); }
	}

	private void damage(OnCreatureDamageDealt event)
	{
		if (event.getSkill() == null && !event.isDamageOverTime() && event.getDamage() > 0)
		{ outcome(event.getAttacker(), event.getTarget(), true, event.isCritical()); }
	}

	private void miss(OnCreatureAttackAvoid event)
	{
		if (!event.isDamageOverTime()) { outcome(event.getAttacker(), event.getTarget(), false, false); }
	}

	private void observe(Path out, int seconds, String frozen) throws Exception
	{
		final var global = Containers.Global();
		final var subscriptions = new ArrayList<AbstractEventListener>();
		final Path rows = out.resolve("events.tsv");
		final Instant start = Instant.now();
		try (var writer = Files.newBufferedWriter(rows, StandardOpenOption.CREATE_NEW))
		{
			writer.write(HEADER + "\n");
			try
			{
				subscriptions.add(global.addListener(new ConsumerEventListener(global, EventType.ON_CREATURE_ATTACK, (Consumer<OnCreatureAttack>) this::attack, this)));
				subscriptions.add(global.addListener(new ConsumerEventListener(global, EventType.ON_CREATURE_DAMAGE_DEALT, (Consumer<OnCreatureDamageDealt>) this::damage, this)));
				subscriptions.add(global.addListener(new ConsumerEventListener(global, EventType.ON_CREATURE_ATTACK_AVOID, (Consumer<OnCreatureAttackAvoid>) this::miss, this)));
				final long since = System.nanoTime();
				active = true;
				while (active && System.nanoTime() - since < seconds * 1_000_000_000L && Files.notExists(out.resolve("STOP")))
				{
					for (String row; (row = buffer.poll()) != null;) { writer.write(row + "\n"); }
					writer.flush();
					pending.forEach((player, swing) ->
					{
						if (System.nanoTime() - swing.time >= 4_000_000_000L && pending.remove(player, swing)) { dropped.incrementAndGet(); }
					});
					Thread.sleep(2000);
				}
			}
			finally
			{
				active = false;
				for (var listener : subscriptions) { listener.unregisterMe(); }
			}
			for (String row; (row = buffer.poll()) != null;) { writer.write(row + "\n"); }
		}
		if (failed) { throw new IOException("Failed observer"); }
		Files.writeString(out.resolve("sealed.tsv"), "DETACHED\t" + start + "\t" + Instant.now() + "\t" + frozen + "\t"
			+ PhantomSimCompatibility052.fileFingerprint(rows) + "\t" + (dropped.get() + pending.size()) + "\n", StandardOpenOption.CREATE_NEW);
	}

	private AcademyField087() { }
}
