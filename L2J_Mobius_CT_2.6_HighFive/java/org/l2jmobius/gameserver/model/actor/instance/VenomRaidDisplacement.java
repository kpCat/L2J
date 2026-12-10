package org.l2jmobius.gameserver.model.actor.instance;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.IntSupplier;
import java.util.function.IntUnaryOperator;

import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.Location;
import org.l2jmobius.gameserver.model.actor.Npc;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.skill.Skill;

/** Venom's conditional raid cast and the displacement applied by its finished-cast callback. */
public final class VenomRaidDisplacement
{
	public static final int VENOM = 29054;
	public static final int SINGLE = 4995;
	public static final int AREA = 4996;
	public static final int NEARBY_RADIUS = 250;

	private record Exit(int x, int y, int z, int offset) { }

	private static final List<Exit> EXITS = List.of(
		new Exit(12860, -49158, 976, 650), new Exit(14878, -51339, 1024, 100),
		new Exit(15674, -49970, 864, 100), new Exit(15696, -48326, 864, 100),
		new Exit(14873, -46956, 1024, 100), new Exit(12157, -49135, -1088, 650),
		new Exit(12875, -46392, -288, 200), new Exit(14087, -46706, -288, 200),
		new Exit(14086, -51593, -288, 200), new Exit(12864, -51898, -288, 200),
		new Exit(15538, -49153, -1056, 200), new Exit(17001, -49149, -1064, 650));

	private VenomRaidDisplacement() { }

	public static Location chamber() { return new Location(11882, -49216, -3008); }
	public static Location throne() { return new Location(11025, -49152, -537); }

	public static Skill rank(int id)
	{
		return id == SINGLE || id == AREA ? SkillData.getInstance().getExactSkill(id, 1) : null;
	}

	public static Skill onAttack(Npc boss, Player target, boolean active, IntSupplier chance)
	{
		if (!active || !admitted(boss, target)) { return null; }
		final Skill skill;
		if (chance.getAsInt() < 25) { skill = rank(SINGLE); }
		else if (boss.getCurrentHp() < boss.getMaxHp() / 3 && !boss.isCastingNow() && chance.getAsInt() < 25)
		{ skill = rank(AREA); }
		else { return null; }
		if (skill != null)
		{
			boss.setTarget(target);
			boss.doCast(skill);
		}
		return skill;
	}

	public static List<Player> finish(Npc boss, Player target, Skill skill, List<Player> candidates, IntUnaryOperator destinationDraw)
	{
		if (!admitted(boss, target) || skill == null || rank(skill.getId()) != skill) { return List.of(); }
		final var displaced = new LinkedHashSet<Player>();
		displaced.add(target);
		if (skill.getId() == AREA)
		{
			// Resolve proximity before the first teleport changes the reference point.
			final var origin = new Location(target);
			candidates.stream().filter(candidate -> admitted(boss, candidate) && candidate.calculateDistance3D(origin) <= NEARBY_RADIUS)
				.forEach(displaced::add);
		}
		final List<Player> recipients = List.copyOf(displaced);
		final var outcome = PlayerNativeWork.runAtNativeWriteBoundary(boss, recipients, "VENOM_DISPLACEMENT", () ->
		{
			for (var player : recipients)
			{
				final var exit = EXITS.get(destinationDraw.applyAsInt(EXITS.size()));
				player.teleToLocation(new Location(exit.x(), exit.y(), exit.z()), boss.getInstanceId(), exit.offset());
				player.getAI().setIntention(Intention.IDLE);
				boss.asAttackable().stopHating(player);
			}
		});
		return outcome == PlayerNativeWork.NativeBoundaryOutcome.EXECUTED ? recipients : List.of();
	}

	private static boolean admitted(Npc boss, Player target)
	{
		return boss instanceof RaidBoss && boss.getId() == VENOM && !boss.isAlikeDead() && target != null && !target.isAlikeDead()
			&& boss.getInstanceId() == target.getInstanceId();
	}
}
