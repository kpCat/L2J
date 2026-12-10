package org.l2jmobius.gameserver.model.actor;

import java.util.function.IntSupplier;

import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.managers.InstanceManager;
import org.l2jmobius.gameserver.model.events.EventType;
import org.l2jmobius.gameserver.model.skill.Skill;

/** Stock post-raid treasure-box trigger and its separately delivered peer event. */
public final class ChamberTreasurePhase
{
	public static final int FIREWORK = 5758;
	public static final int EXPLOSION = 5376;
	private static final int EVENT_RADIUS = 2000;
	private static final String LUCKY_EVENT = "SCE_LUCKY";
	private static final String EXPLOSION_EVENT = "SCE_DREAM_FIRE_IN_THE_HOLE";

	public enum Outcome { NONE, LUCKY, EXPLODE }

	private ChamberTreasurePhase() { }

	public static int box(int template)
	{
		return switch (template)
		{
			case 127, 128, 129, 130 -> 18838;
			case 131 -> 18820;
			case 132 -> 18823;
			default -> 0;
		};
	}

	public static Skill rank(int skill)
	{
		return switch (skill)
		{
			case FIREWORK -> SkillData.getInstance().getExactSkill(FIREWORK, 1);
			case EXPLOSION -> SkillData.getInstance().getExactSkill(EXPLOSION, 4);
			default -> null;
		};
	}

	public static boolean supplies(Player observer, Creature box, Skill skill)
	{
		if (observer == null || box == null || skill == null || skill != rank(skill.getId())
			|| observer.getInstanceId() != box.getInstanceId()) { return false; }
		final var world = InstanceManager.getInstance().getWorld(observer);
		return world != null && world.isAllowed(observer) && box.getId() == box(world.getTemplateId());
	}

	public static Outcome onAttack(Npc source, int template, IntSupplier roll, Runnable reward)
	{
		if (source.getId() != box(template) || source.isAlikeDead() || source.isBusy()
			|| source.getCurrentHp() >= source.getMaxHp() / 10) { return Outcome.NONE; }
		source.setBusy(true);
		if (roll.getAsInt() < 25)
		{
			reward.run();
			source.broadcastEvent(LUCKY_EVENT, EVENT_RADIUS, null);
			source.doCast(rank(FIREWORK));
			return Outcome.LUCKY;
		}
		source.broadcastEvent(EXPLOSION_EVENT, EVENT_RADIUS, null);
		return Outcome.EXPLODE;
	}

	public static void receive(Npc sender, Npc receiver, int template, String event)
	{
		final int box = box(template);
		if (sender.getId() != box || receiver.getId() != box || sender.getInstanceId() != receiver.getInstanceId()) { return; }
		final Skill skill = switch (event)
		{
			case LUCKY_EVENT -> rank(FIREWORK);
			case EXPLOSION_EVENT -> rank(EXPLOSION);
			default -> null;
		};
		if (skill == null) { return; }
		receiver.setBusy(true);
		receiver.doCast(skill);
	}

	public static void finish(Npc box, int template, Player killer, Skill skill)
	{
		if (box.getId() == box(template) && !box.isDead() && skill != null && skill == rank(skill.getId())) { box.doDie(killer); }
	}

	public static boolean finishesOnSelf(Npc chest, Skill skill)
	{
		if (!chest.isBusy() || skill == null || skill != rank(skill.getId())) { return false; }
		final var world = InstanceManager.getInstance().getWorld(chest);
		return world != null && chest.getId() == box(world.getTemplateId());
	}

	public static boolean finishesExplosionAfterArea(Creature source, Skill skill)
	{
		return source instanceof Npc chest && skill != null && skill == rank(EXPLOSION)
			&& chest.hasListener(EventType.ON_NPC_SKILL_FINISHED) && finishesOnSelf(chest, skill);
	}
}
