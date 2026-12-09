package ai.others;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.commons.util.Rnd;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.actor.Npc;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.instance.CorpseNecromancy;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.script.Script;

/** The stock corpse scan of ordinary necromancers. */
public class CorpseNecromancers extends Script
{
	private static final String SCAN = "corpse_scan";

	public CorpseNecromancers()
	{
		final int[] sources = NpcData.getInstance().getTemplates(template -> CorpseNecromancy.minionId(template) > 0).stream()
			.mapToInt(template -> template.getId()).toArray();
		addSpawnId(sources);
		addKillId(sources);
	}

	@Override
	public void onSpawn(Npc npc)
	{
		startQuestTimer(SCAN, CorpseNecromancy.SCAN_MILLIS, npc, null, true);
	}

	@Override
	public void onKill(Npc npc, Player killer, boolean summon)
	{
		cancelQuestTimer(SCAN, npc, null);
	}

	@Override
	public String onEvent(String event, Npc npc, Player player)
	{
		if (!SCAN.equals(event) || !(npc instanceof Monster source)) { return null; }
		if (!source.isSpawned() || source.isAlikeDead())
		{
			cancelQuestTimer(SCAN, source, null);
			return null;
		}
		if (source.getMostHated() == null || source.isCastingNow()) { return null; }
		for (var corpse : World.getInstance().getVisibleObjectsInRange(source, Monster.class, CorpseNecromancy.RANGE))
		{
			final var attempt = CorpseNecromancy.reserve(source, corpse, Rnd.get(100), Monster::new);
			if (attempt == null) { continue; }
			ThreadPool.schedule(attempt::close, CorpseNecromancy.SCAN_MILLIS);
			source.setTarget(corpse);
			source.doCast(CorpseNecromancy.skill());
			break;
		}
		return null;
	}

	public static void main(String[] args)
	{
		new CorpseNecromancers();
	}
}
