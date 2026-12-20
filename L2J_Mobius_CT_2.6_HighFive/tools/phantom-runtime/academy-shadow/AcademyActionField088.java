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
import org.l2jmobius.gameserver.model.events.holders.actor.creature.OnCreatureSkillUse;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot;
import org.l2jmobius.gameserver.model.events.EventType;
import org.l2jmobius.gameserver.model.events.holders.actor.creature.OnCreatureAttack;
import org.l2jmobius.gameserver.model.events.holders.actor.creature.OnCreatureAttackAvoid;
import org.l2jmobius.gameserver.model.events.holders.actor.creature.OnCreatureDamageDealt;
import org.l2jmobius.gameserver.model.events.listeners.AbstractEventListener;
import org.l2jmobius.gameserver.model.events.listeners.ConsumerEventListener;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.phantoms.player.PhantomIdentityLeaseRegistry;

/** Bounded native observations only. No object identifiers or character names leave the JVM. */
public final class AcademyActionField088
{
	static final String HEADER = "fight\tclass\tlevel\titem\tshot\tnpc\tnpcLevel\tcontext\tchoice\tstock\tweapon\tlanded\tcritical\tdamage";
	private static Thread running;
	private record Swing(Monster target, long time, String features) { }
	private record Encounter(int actor, int victim) { }
	private final ConcurrentHashMap<Player, Swing> pending = new ConcurrentHashMap<>();
	private final ConcurrentHashMap<Encounter, Long> fights = new ConcurrentHashMap<>();
	private final AtomicLong serial = new AtomicLong(), dropped = new AtomicLong();
	private final ArrayBlockingQueue<String> buffer = new ArrayBlockingQueue<>(2048);
	private final AtomicLong uses = new AtomicLong();
	private volatile boolean active, failed;

	private static Path jar() throws Exception
	{
		final Path path = Path.of(AcademyActionField088.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toRealPath();
		if (!path.getFileName().toString().equals("action088.jar") || !Files.isRegularFile(path.getParent().getParent().resolve(".codex-owned.json")))
		{ throw new IOException("Field scratch binding"); }
		return path;
	}

	static final String FARM_ENGINE = "d36f48b6edaa558a4f7eeb5fd41961a8150bdefdf76f2797b75de633fc7738d8";
	private final boolean soulshot;

	private static void verify(Properties props, String runtime, String game, String window) throws IOException
	{
		if (!"GameServer".equals(props.getProperty("phantom.localplay.role")) || !runtime.matches("[0-9a-f]{64}")
			|| !runtime.equals(props.getProperty("phantom.localplay.runtime")) || !Path.of(game).equals(Path.of(props.getProperty("user.dir")).toRealPath())
			|| !AcademyKnowledge.enginePin().equals(window.equals("soulshot") ? FARM_ENGINE : AcademyShadowModel072.ENGINE))
		{ throw new IOException("Wrong Bartz"); }
	}

	public static void main(String[] args) throws Exception
	{
		if (args.length != 6 || !args[1].matches("[1-9][0-9]*")) { throw new IllegalArgumentException("dist pid startMillis runtime selection|blind|soulshot seconds"); }
		final Path dist = Path.of(args[0]).toRealPath();
		final Path game = dist.resolve("game").toRealPath();
		final Path agent = jar();
		if (agent.startsWith(dist) || !AcademyKnowledge.stockPin(game, true).equals(AcademyShadowModel072.LIVE)) { throw new IOException("Live binding"); }
		final var process = ProcessHandle.of(Long.parseLong(args[1])).orElseThrow();
		if (process.info().startInstant().orElseThrow().toEpochMilli() != Long.parseLong(args[2])) { throw new IOException("Reused PID"); }
		final var vm = VirtualMachine.attach(args[1]);
		try
		{
			verify(vm.getSystemProperties(), args[3], game.toString(), args[4]);
			if (!process.isAlive()) { throw new IOException("Process exited"); }
			vm.loadAgent(agent.toString(), String.join("\n", game.toString(), args[3], agent.toString(), args[4], args[5]));
		}
		finally { vm.detach(); }
	}

	public static synchronized void agentmain(String args, Instrumentation unused) throws Exception
	{
		final var f = args.split("\n", -1);
		if (f.length != 5 || !f[3].matches("selection|blind|soulshot") || !jar().equals(Path.of(f[2])) || running != null && running.isAlive())
		{ throw new IOException("Field window binding"); }
		verify(System.getProperties(), f[1], f[0], f[3]);
		final int seconds = Integer.parseInt(f[4]);
		if (seconds < 60 || seconds > 1800) { throw new IOException("Window duration"); }
		final Path root = jar().getParent();
		final String frozen = f[3].equals("selection") ? "-" : PhantomSimCompatibility052.fileFingerprint(root.resolve("frozen.tsv"));
		final Path out = Files.createDirectory(root.resolve(f[3]));
		running = new Thread(() ->
		{
			try { new AcademyActionField088(f[3].equals("soulshot")).observe(out, seconds, frozen); }
			catch (Exception | LinkageError error)
			{
				try { Files.writeString(out.resolve("failure.txt"), error.getClass().getName(), StandardOpenOption.CREATE_NEW); }
				catch (IOException ignored) { /* No game log writes. */ }
			}
		}, "academy-field-088");
		running.setDaemon(true);
		running.setPriority(Thread.MIN_PRIORITY);
		running.start();
	}

	private static boolean eligible(Player actor)
	{
		var weapon = actor.getActiveWeaponItem();
		return actor.hasHeadlessOutboundSession() && !actor.isDedicatedGeoScout()
			&& PhantomIdentityLeaseRegistry.getInstance().getOwnerKind(actor.getObjectId()) == PhantomIdentityLeaseRegistry.OwnerKind.PHANTOM
			&& !actor.isTransformed() && weapon != null && actor.getAttackType() == weapon.getItemType()
			&& PhantomReserveShots055.supported(weapon.getItemType());
	}

	private static boolean ordinary(Monster target)
	{
		return !target.isRaid() && !target.isRaidMinion() && !target.isChampion();
	}

	// Restrict the live query to the screened simple skill. Rule out refusal paths
	// with packet feedback before asking for the canonical choice key.
	private static String choice(Player actor, Monster target)
	{
		var skill = actor.getKnownSkill(3);
		if (skill == null || skill.getLevel() != 3 || skill.isMagic() || skill.isStatic() || skill.isChanneling()
			|| skill.getItemConsumeCount() != 0 || skill.getChargeConsumeCount() != 0 || skill.getFlyType() != null
			|| actor.isInAirShip() || actor.isPhysicalMuted() || actor.getActiveWeaponItem().useWeaponSkillsOnly()
			|| actor.isSkillDisabled(skill) || actor.isAttackingOrCastingNow() || actor.getQueuedSkill() != null
			|| actor.getCurrentMp() < actor.getStat().getMpConsume(skill) + actor.getStat().getMpInitialConsume(skill)
			|| actor.getCurrentHp() <= skill.getHpConsume() || actor.getTarget() != target) { return "-"; }
		String key = AcademyTactics.policyKey(AcademyKnowledge.Product.CHOICE, actor, target, null, skill, false);
		return AcademyKnowledge.policyRelation(AcademyKnowledge.Product.CHOICE, key) ? key : "-";
	}

	// Skill events occur at execution. They cannot be treated as pre-cast features.
	private void skill(OnCreatureSkillUse event)
	{
		if (!active || !(event.getCaster() instanceof Player actor)) { return; }
		try
		{
			if (event.getSkill() != null && event.getSkill().getId() == 3 && event.getSkill().getLevel() == 3
				&& event.getTarget() instanceof Monster target && ordinary(target) && eligible(actor)
				&& actor.getLevel() <= 19 && actor.getAttackType().name().equals("SWORD")
				&& actor.getActiveWeaponItem().getCrystalType().name().equals("NONE")) { uses.incrementAndGet(); }
		}
		catch (RuntimeException | LinkageError error) { failed = true; active = false; }
	}

	private void attack(OnCreatureAttack event)
	{
		if (!active || !(event.getAttacker() instanceof Player actor)) { return; }
		try
		{
			if (!eligible(actor)) { return; }
			final long now = System.nanoTime();
			final Swing prior = pending.remove(actor);
			if (prior != null) { dropped.incrementAndGet(); }
			if (!(event.getTarget() instanceof Monster target) || !ordinary(target)) { return; }
			final var weapon = actor.getActiveWeaponItem();
			if (weapon == null || PhantomDirectCombat057.basicRefusal(actor, target, weapon, null) != null) { return; }
			if (pending.size() >= 512 || fights.size() >= 8192 || prior != null && prior.target == target && now - prior.time < 4_000_000_000L)
			{ dropped.incrementAndGet(); return; }
			final long encounter = fights.computeIfAbsent(new Encounter(actor.getObjectId(), target.getObjectId()), ignored -> serial.incrementAndGet());
			boolean study = (soulshot || actor.getLevel() <= 19) && weapon.getItemType().name().equals("SWORD") && weapon.getCrystalType().name().equals("NONE");
			String context = study ? AcademyTactics.context(actor, target, false, null) : "CONTROL";
			var shot = PlayerNativeEvidence.directShotMode(PlayerNativeEvidence.directShotFlags(actor.getActiveWeaponInstance()), false);
			if (shot != DirectShot.NONE && shot != DirectShot.SS) { return; }
			String type = weapon.getItemType().name();
			if (context.startsWith("PVE/READY/") && !context.startsWith("PVE/READY/W:" + type + ":NONE:" + shot + ":"))
			{ context = AcademyTactics.observationContext(false, 0); }
			double normal = PhantomOrdinaryActionForecast.damage(actor, target, weapon, null, shot, false);
			double spike = PhantomOrdinaryActionForecast.damage(actor, target, weapon, null, shot, true);
			double probability = Math.clamp(Math.ceil(Formulas.physicalCriticalRate(actor, target)) / 1000d, 0, 1);
			double stock = normal + (spike - normal) * probability;
			if (!Double.isFinite(stock) || stock <= 0) { dropped.incrementAndGet(); return; }
			// The tactical opening has a different denominator from the paid stock forecast.
			// Measure both before the hit. Applying a tactical correction to stock would count SS twice.
			double tactical = soulshot ? PhantomTacticalDecision.npcNormalDamage(actor, target, actor.getPAtk(target), Math.max(1, target.getPDef(actor))) : 0;
			if (soulshot && (!Double.isFinite(tactical) || tactical <= 0)) { dropped.incrementAndGet(); return; }
			final String features = encounter + "\t" + actor.getPlayerClass().getId() + "\t" + actor.getLevel()
				+ "\t" + weapon.getId() + "\t" + shot + "\t" + target.getId() + "\t" + target.getLevel()
				+ "\t" + context + "\t" + (study && !soulshot ? choice(actor, target) : "-") + "\t" + stock + "\t" + type + ":" + weapon.getCrystalType().name()
				+ (soulshot ? "\t" + tactical : "");
			pending.put(actor, new Swing(target, now, features));
		}
		catch (RuntimeException | LinkageError error) { failed = true; active = false; }
	}

	private void outcome(Object attacker, Object target, boolean landed, boolean crit, double amount)
	{
		if (!active || !(attacker instanceof Player actor)) { return; }
		final Swing swing = pending.get(actor);
		if (swing == null || swing.target != target || !pending.remove(actor, swing)) { return; }
		if (!Double.isFinite(amount) || System.nanoTime() - swing.time >= 4_000_000_000L || !buffer.offer(swing.features + (landed ? crit ? "\t1\t1" : "\t1\t0" : "\t0\t0") + "\t" + amount))
		{ dropped.incrementAndGet(); }
	}

	private void damage(OnCreatureDamageDealt event)
	{
		if (event.getSkill() == null && !event.isDamageOverTime() && event.getDamage() > 0)
		{ outcome(event.getAttacker(), event.getTarget(), true, event.isCritical(), event.getDamage()); }
	}

	private void miss(OnCreatureAttackAvoid event)
	{
		if (!event.isDamageOverTime()) { outcome(event.getAttacker(), event.getTarget(), false, false, 0); }
	}

	private void observe(Path out, int seconds, String frozen) throws Exception
	{
		final var global = Containers.Global();
		final var subscriptions = new ArrayList<AbstractEventListener>();
		final Path rows = out.resolve("events.tsv");
		final Instant start = Instant.now();
		try (var writer = Files.newBufferedWriter(rows, StandardOpenOption.CREATE_NEW))
		{
			writer.write((soulshot ? HEADER.replace("\tlanded", "\ttactical\tlanded") : HEADER) + "\n");
			try
			{
				subscriptions.add(global.addListener(new ConsumerEventListener(global, EventType.ON_CREATURE_ATTACK, (Consumer<OnCreatureAttack>) this::attack, this)));
				subscriptions.add(global.addListener(new ConsumerEventListener(global, EventType.ON_CREATURE_DAMAGE_DEALT, (Consumer<OnCreatureDamageDealt>) this::damage, this)));
				subscriptions.add(global.addListener(new ConsumerEventListener(global, EventType.ON_CREATURE_ATTACK_AVOID, (Consumer<OnCreatureAttackAvoid>) this::miss, this)));
				if (!soulshot) { subscriptions.add(global.addListener(new ConsumerEventListener(global, EventType.ON_CREATURE_SKILL_USE, (Consumer<OnCreatureSkillUse>) this::skill, this))); }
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
			+ PhantomSimCompatibility052.fileFingerprint(rows) + "\t" + (dropped.get() + pending.size()) + "\t" + uses.get() + "\n", StandardOpenOption.CREATE_NEW);
	}

	private AcademyActionField088(boolean soulshot) { this.soulshot = soulshot; }
}
