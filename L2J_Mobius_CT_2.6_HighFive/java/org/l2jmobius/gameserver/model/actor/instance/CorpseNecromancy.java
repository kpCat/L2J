package org.l2jmobius.gameserver.model.actor.instance;

import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.model.Location;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.holders.npc.MinionList;
import org.l2jmobius.gameserver.model.actor.templates.NpcTemplate;
import org.l2jmobius.gameserver.model.skill.Skill;

/** Stock ordinary necromancers consume nearby corpses to summon their own minions. */
public final class CorpseNecromancy
{
	public static final int CLEAR_CORPSE = 4672;
	public static final int RANGE = 200;
	public static final long SCAN_MILLIS = 5000;
	private static final ConcurrentHashMap<Monster, Attempt> CLAIMS = new ConcurrentHashMap<>();

	private CorpseNecromancy() { }

	public static Skill skill()
	{
		return SkillData.getInstance().getExactSkill(CLEAR_CORPSE, 1);
	}

	public static int minionId(NpcTemplate source)
	{
		final var clear = skill();
		if (clear == null || source == null || !source.isType("Monster") || source.getSkills().get(CLEAR_CORPSE) != clear) { return 0; }
		return source.getParameters().getInt("SummonPrivate", 0);
	}

	public static boolean takesCorpse(int roll) { return roll >= 0 && roll < 30; }

	public static boolean canUse(Monster source, Monster corpse)
	{
		final var clear = skill();
		return clear != null && source != corpse && source.isSpawned() && !source.isAlikeDead() && !source.isRaid()
			&& source.getKnownSkill(CLEAR_CORPSE) == clear && minionId(source.getTemplate()) > 0
			&& corpse.isSpawned() && corpse.isDead() && !corpse.isDecayed() && !corpse.isRaid()
			&& corpse.getInstanceId() == source.getInstanceId() && source.calculateDistance3D(corpse) < RANGE
			&& !source.isCastingNow() && !source.isCastingSimultaneouslyNow() && source.checkDoCastConditions(clear)
			&& source.getMostHated() != null && clear.checkCondition(source, corpse, false, false)
			&& GeoEngine.getInstance().canSeeTarget(source, corpse);
	}

	public static Attempt reserve(Monster source, Monster corpse, int roll, Function<NpcTemplate, Monster> factory)
	{
		if (!takesCorpse(roll) || !canUse(source, corpse)) { return null; }
		final var template = NpcData.getInstance().getTemplate(minionId(source.getTemplate()));
		if (template == null || !template.isType("Monster") || !template.isTargetable() || template.isUndying()) { return null; }
		final var attempt = new Attempt(source, corpse, template, factory);
		return CLAIMS.putIfAbsent(corpse, attempt) == null ? attempt : null;
	}

	/** Complete a reservation at the native ConsumeBody write. */
	public static boolean consumeReserved(Creature source, Creature corpse, Skill clear)
	{
		if (clear == null || clear != skill() || !(corpse instanceof Monster body)) { return false; }
		final var attempt = CLAIMS.get(body);
		if (attempt == null || attempt.source != source) { return true; }
		attempt.consume();
		return true;
	}

	public static final class Attempt implements AutoCloseable
	{
		private final Monster source;
		private final Monster corpse;
		private final NpcTemplate template;
		private final Function<NpcTemplate, Monster> factory;
		private volatile Monster minion;

		private Attempt(Monster source, Monster corpse, NpcTemplate template, Function<NpcTemplate, Monster> factory)
		{
			this.source = source;
			this.corpse = corpse;
			this.template = template;
			this.factory = factory;
		}

		public Monster minion() { return minion; }

		private synchronized void consume()
		{
			if (CLAIMS.get(corpse) != this) { return; }
			try
			{
				final var threat = source.getMostHated();
				if (!source.isSpawned() || source.isAlikeDead() || !corpse.isDead() || corpse.isDecayed()
					|| source.getInstanceId() != corpse.getInstanceId() || source.calculateDistance3D(corpse) >= RANGE
					|| threat == null || threat.isAlikeDead() || threat.getInstanceId() != source.getInstanceId()) { return; }
				final Location location = corpse.getLocation();
				corpse.endDecayTask();
				if (!corpse.isDecayed()) { return; }
				final var spawned = MinionList.spawnMinionAt(source, template, location, factory);
				spawned.addDamageHate(threat, 0, 1000);
				spawned.getAI().setIntention(Intention.ATTACK, threat);
				minion = spawned;
			}
			finally { close(); }
		}

		@Override
		public synchronized void close()
		{
			CLAIMS.remove(corpse, this);
		}
	}
}
