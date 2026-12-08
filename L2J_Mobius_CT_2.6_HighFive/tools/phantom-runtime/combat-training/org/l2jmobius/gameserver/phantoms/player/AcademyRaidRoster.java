package org.l2jmobius.gameserver.phantoms.player;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.SplittableRandom;
import java.util.concurrent.ScheduledFuture;

import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.model.Location;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.holders.npc.MinionHolder;
import org.l2jmobius.gameserver.model.actor.holders.npc.MinionList;
import org.l2jmobius.gameserver.model.actor.instance.GrandBoss;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.actor.instance.OrfenCombatPhase;
import org.l2jmobius.gameserver.model.actor.instance.RaidBoss;
import org.l2jmobius.gameserver.model.actor.templates.NpcTemplate;
import org.l2jmobius.gameserver.model.skill.Skill;

/** Native boss body, complete stock Privates roster and native assistance. Private corpses never schedule a respawn. */
final class AcademyRaidRoster
{
	static List<Monster> create(boolean epic, int count, int level, SplittableRandom random)
	{
		final var data = NpcData.getInstance();
		final var pool = data.getTemplates(t -> t.isType(epic ? "GrandBoss" : "RaidBoss") && t.isTargetable() && !t.isUndying()
			&& !t.isFlying() && 1 + t.getParameters().getMinionList("Privates").stream().mapToInt(MinionHolder::getCount).sum() == count)
			.stream().sorted(Comparator.comparingInt((NpcTemplate t) -> Math.abs(t.getLevel() - level)).thenComparingInt(NpcTemplate::getId)).toList();
		if (pool.isEmpty()) { throw new AcademyActors.Unsupported("NO_STOCK_BOSS_ROSTER"); }
		final int band = Math.abs(pool.getFirst().getLevel() - level);
		final var nearest = pool.stream().filter(t -> Math.abs(t.getLevel() - level) == band).toList();
		final var template = nearest.get(random.nextInt(nearest.size()));
		return create(epic, template, false);
	}

	static List<Monster> exact(boolean epic, int id, int count, boolean orfen)
	{
		final var template = NpcData.getInstance().getTemplate(id);
		if (template == null || !template.isType(epic ? "GrandBoss" : "RaidBoss") || !template.isTargetable()
			|| template.isUndying() || template.isFlying()
			|| 1 + template.getParameters().getMinionList("Privates").stream().mapToInt(MinionHolder::getCount).sum() != count)
		{ throw new AcademyActors.Unsupported("EXACT_STOCK_BOSS_ROSTER_UNAVAILABLE:" + id); }
		if (orfen && (!epic || id != OrfenCombatPhase.NPC_ID)) { throw new AcademyActors.Unsupported("EXACT_ORFEN_TEMPLATE"); }
		return create(epic, template, orfen);
	}

	private static List<Monster> create(boolean epic, NpcTemplate template, boolean orfen)
	{
		final var data = NpcData.getInstance();
		final var members = template.getParameters().getMinionList("Privates").stream()
			.sorted(Comparator.comparingInt(MinionHolder::getId)).toList();
		if (members.stream().anyMatch(m -> data.getTemplate(m.getId()) == null))
		{ throw new AcademyActors.Unsupported("MISSING_STOCK_RAID_MINION"); }
		final Monster boss = orfen ? new Orfen(template) : epic ? new GrandBoss(template)
		{
			private final MinionList privates = transientPrivates(this);
			@Override public MinionList getMinionList() { return privates; }
			@Override public boolean hasMinions() { return !privates.getSpawnedMinions().isEmpty(); }
			@Override protected void calculateRewards(Creature killer) { }
			@Override protected void notifyRaidDefeat(Creature killer) { }
		} : new RaidBoss(template)
		{
			private final MinionList privates = transientPrivates(this);
			@Override public MinionList getMinionList() { return privates; }
			@Override public boolean hasMinions() { return !privates.getSpawnedMinions().isEmpty(); }
			@Override protected void calculateRewards(Creature killer) { }
			@Override protected void notifyRaidDefeat(Creature killer) { }
		};
		final var result = new ArrayList<Monster>();
		result.add(boss);
		for (var member : members)
		{
			for (int i = 0; i < member.getCount(); i++)
			{
				final var minion = new Monster(data.getTemplate(member.getId()))
				{
					@Override protected void calculateRewards(Creature killer) { }
				};
				minion.setLeader(boss);
				result.add(minion);
			}
		}
		return result;
	}

	/** The native Orfen actor with the same phase decisions and two geodata-checked anchors in its own arena. */
	static final class Orfen extends GrandBoss implements AutoCloseable
	{
		private final MinionList privates = transientPrivates(this);
		private AcademyActors scene;
		private Location roam, nest;
		private ScheduledFuture<?> recovery;
		private boolean inNest;
		private int retreats, returns;
		private double lastRetreatDistance;
		private double lastRetreatHpFraction;

		private Orfen(NpcTemplate template) { super(template); }
		@Override public MinionList getMinionList() { return privates; }
		@Override public boolean hasMinions() { return !privates.getSpawnedMinions().isEmpty(); }
		@Override protected void calculateRewards(Creature killer) { }
		@Override protected void notifyRaidDefeat(Creature killer) { }

		synchronized void attach(AcademyActors owner, Location roamingPoint, Location nestPoint, boolean startsInNest)
		{
			if (scene != null || getInstanceId() != owner.instanceId() || getInstanceId() <= 0)
			{ throw new IllegalStateException("ACADEMY_068_ORFEN_OWNER"); }
			scene = owner;
			roam = roamingPoint;
			nest = nestPoint;
			inNest = startsInNest;
			final int period = OrfenCombatPhase.CHECK_POSITION_INTERVAL_MS;
			recovery = PlayerNativeWork.scheduleAtFixedRate(owner.left().getFirst(), "AcademyOrfenRecovery", this::recover, period, period);
			if (recovery == null) { throw new IllegalStateException("ACADEMY_068_ORFEN_TIMER"); }
		}

		@Override
		public void reduceCurrentHp(double damage, Creature attacker, boolean awake, boolean dot, Skill skill)
		{
			final double before = getCurrentHp();
			super.reduceCurrentHp(damage, attacker, awake, dot, skill);
			final double after = getCurrentHp();
			if (attacker != null && after < before) { retreat(attacker); }
		}

		private synchronized void retreat(Creature attacker)
		{
			if (scene == null || !scene.contains(this) || !scene.contains(attacker) || isAlikeDead()) { return; }
			final double hp = getCurrentHp(), maxHp = getMaxHp();
			if (!OrfenCombatPhase.retreat(inNest, hp, maxHp)) { return; }
			final int beforeX = getX(), beforeY = getY();
			OrfenCombatPhase.relocate(this, nest);
			if (getInstanceId() != scene.instanceId() || !scene.contains(this))
			{ throw new IllegalStateException("ACADEMY_068_ORFEN_RETREAT_LEFT_SCENE"); }
			lastRetreatDistance = Math.hypot(getX() - beforeX, getY() - beforeY);
			lastRetreatHpFraction = hp / maxHp;
			if (lastRetreatDistance == 0) { throw new IllegalStateException("ACADEMY_068_ORFEN_RETREAT_DID_NOT_MOVE"); }
			inNest = true;
			retreats++;
		}

		private synchronized void recover()
		{
			if (scene == null || !scene.contains(this) || isAlikeDead()
				|| !OrfenCombatPhase.recovered(inNest, getCurrentHp(), getMaxHp())) { return; }
			OrfenCombatPhase.relocate(this, roam);
			if (getInstanceId() != scene.instanceId() || !scene.contains(this))
			{ throw new IllegalStateException("ACADEMY_068_ORFEN_RECOVERY_LEFT_SCENE"); }
			inNest = false;
			returns++;
		}

		synchronized AcademyActors.OrfenPhase phase()
		{ return new AcademyActors.OrfenPhase(inNest, retreats, returns, lastRetreatDistance, lastRetreatHpFraction); }

		@Override
		public synchronized void close()
		{
			scene = null;
			if (recovery != null) { recovery.cancel(false); recovery = null; }
		}
	}

	private static MinionList transientPrivates(Monster boss)
	{
		return new MinionList(boss)
		{
			@Override public void onMinionDie(Monster minion, int respawn) { super.onMinionDie(minion, 0); }
		};
	}

	private AcademyRaidRoster() { }
}
