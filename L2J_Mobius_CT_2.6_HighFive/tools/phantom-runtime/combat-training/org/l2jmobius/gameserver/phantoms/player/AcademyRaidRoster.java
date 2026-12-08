package org.l2jmobius.gameserver.phantoms.player;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.SplittableRandom;

import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.holders.npc.MinionHolder;
import org.l2jmobius.gameserver.model.actor.holders.npc.MinionList;
import org.l2jmobius.gameserver.model.actor.instance.GrandBoss;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.actor.instance.RaidBoss;
import org.l2jmobius.gameserver.model.actor.templates.NpcTemplate;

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
		return create(epic, template);
	}

	static List<Monster> exact(boolean epic, int id, int count)
	{
		final var template = NpcData.getInstance().getTemplate(id);
		if (template == null || !template.isType(epic ? "GrandBoss" : "RaidBoss") || !template.isTargetable()
			|| template.isUndying() || template.isFlying()
			|| 1 + template.getParameters().getMinionList("Privates").stream().mapToInt(MinionHolder::getCount).sum() != count)
		{ throw new AcademyActors.Unsupported("EXACT_STOCK_BOSS_ROSTER_UNAVAILABLE:" + id); }
		return create(epic, template);
	}

	private static List<Monster> create(boolean epic, NpcTemplate template)
	{
		final var data = NpcData.getInstance();
		final var members = template.getParameters().getMinionList("Privates").stream()
			.sorted(Comparator.comparingInt(MinionHolder::getId)).toList();
		if (members.stream().anyMatch(m -> data.getTemplate(m.getId()) == null))
		{ throw new AcademyActors.Unsupported("MISSING_STOCK_RAID_MINION"); }
		final Monster boss = epic ? new GrandBoss(template)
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

	private static MinionList transientPrivates(Monster boss)
	{
		return new MinionList(boss)
		{
			@Override public void onMinionDie(Monster minion, int respawn) { super.onMinionDie(minion, 0); }
		};
	}

	private AcademyRaidRoster() { }
}
