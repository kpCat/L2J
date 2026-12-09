package org.l2jmobius.gameserver.model.actor;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;

import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.skill.Skill;

/** Party award after the native Dragon Valley spoil-and-kill trigger. */
public final class DragonValleyMorale
{
	public static final int SKILL = 6885;
	public static final int DISTANCE = 1500;
	public static final int MIN_MEMBERS = 3;
	public static final int MIN_LEVEL = 80;

	private static final int[] SOURCES =
	{
		22822, // Drakos Warrior
		22823, // Drakos Assassin
		22824, // Drakos Guardian
		22825, // Giant Scorpion Bones
		22826, // Scorpion Bones
		22827, // Batwing Drake
		22828, // Parasitic Leech
		22829, // Emerald Drake
		22830, // Gem Dragon
		22831, // Dragon Tracker of the Valley
		22832, // Dragon Scout of the Valley
		22833, // Sand Drake Tracker
		22834, // Dust Dragon Tracker
		22860, // Hungry Parasitic Leech
		22861, // Hard Scorpion Bones
		22862, // Drakos Hunter
	};
	private static final EnumMap<PlayerClass, Double> CLASS_POINTS = new EnumMap<>(PlayerClass.class);
	static
	{
		CLASS_POINTS.put(PlayerClass.ADVENTURER, 0.2);
		CLASS_POINTS.put(PlayerClass.ARCANA_LORD, 1.5);
		CLASS_POINTS.put(PlayerClass.ARCHMAGE, 0.3);
		CLASS_POINTS.put(PlayerClass.CARDINAL, -0.6);
		CLASS_POINTS.put(PlayerClass.DOMINATOR, 0.2);
		CLASS_POINTS.put(PlayerClass.DOOMBRINGER, 0.2);
		CLASS_POINTS.put(PlayerClass.DOOMCRYER, 0.1);
		CLASS_POINTS.put(PlayerClass.DREADNOUGHT, 0.7);
		CLASS_POINTS.put(PlayerClass.DUELIST, 0.2);
		CLASS_POINTS.put(PlayerClass.ELEMENTAL_MASTER, 1.4);
		CLASS_POINTS.put(PlayerClass.EVA_SAINT, -0.6);
		CLASS_POINTS.put(PlayerClass.EVA_TEMPLAR, 0.8);
		CLASS_POINTS.put(PlayerClass.FEMALE_SOUL_HOUND, 0.4);
		CLASS_POINTS.put(PlayerClass.FORTUNE_SEEKER, 0.9);
		CLASS_POINTS.put(PlayerClass.GHOST_HUNTER, 0.2);
		CLASS_POINTS.put(PlayerClass.GHOST_SENTINEL, 0.2);
		CLASS_POINTS.put(PlayerClass.GRAND_KHAVATARI, 0.2);
		CLASS_POINTS.put(PlayerClass.HELL_KNIGHT, 0.6);
		CLASS_POINTS.put(PlayerClass.HIEROPHANT, 0.0);
		CLASS_POINTS.put(PlayerClass.JUDICATOR, 0.1);
		CLASS_POINTS.put(PlayerClass.MOONLIGHT_SENTINEL, 0.2);
		CLASS_POINTS.put(PlayerClass.MAESTRO, 0.7);
		CLASS_POINTS.put(PlayerClass.MALE_SOUL_HOUND, 0.4);
		CLASS_POINTS.put(PlayerClass.MYSTIC_MUSE, 0.3);
		CLASS_POINTS.put(PlayerClass.PHOENIX_KNIGHT, 0.6);
		CLASS_POINTS.put(PlayerClass.SAGITTARIUS, 0.2);
		CLASS_POINTS.put(PlayerClass.SHILLIEN_SAINT, -0.6);
		CLASS_POINTS.put(PlayerClass.SHILLIEN_TEMPLAR, 0.8);
		CLASS_POINTS.put(PlayerClass.SOULTAKER, 0.3);
		CLASS_POINTS.put(PlayerClass.SPECTRAL_DANCER, 0.4);
		CLASS_POINTS.put(PlayerClass.SPECTRAL_MASTER, 1.4);
		CLASS_POINTS.put(PlayerClass.STORM_SCREAMER, 0.3);
		CLASS_POINTS.put(PlayerClass.SWORD_MUSE, 0.4);
		CLASS_POINTS.put(PlayerClass.TITAN, 0.3);
		CLASS_POINTS.put(PlayerClass.TRICKSTER, 0.5);
		CLASS_POINTS.put(PlayerClass.WIND_RIDER, 0.2);
	}

	private DragonValleyMorale() { }

	public static int[] sources() { return SOURCES.clone(); }

	public static boolean eligible(int npc) { return Arrays.binarySearch(SOURCES, npc) >= 0; }

	public static Skill rank(int level) { return SkillData.getInstance().getExactSkill(SKILL, level); }

	public static boolean supplies(Skill skill)
	{
		return skill != null && skill.getId() == SKILL && skill.getLevel() >= 1 && skill.getLevel() <= 3
			&& rank(skill.getLevel()) == skill;
	}

	public record Member(PlayerClass profession, int level, boolean nearby) { }

	public static int tier(List<Member> party)
	{
		if (party.size() < MIN_MEMBERS) { return 0; }
		double points = 0;
		for (var member : party)
		{
			if (member.nearby() && member.level() >= MIN_LEVEL && member.profession().level() >= 3)
			{ points += CLASS_POINTS.getOrDefault(member.profession(), 0d); }
		}
		return Math.clamp((int) points, 0, 3);
	}

	public static int afterKill(Player killer, Attackable corpse)
	{
		final var party = killer.getParty();
		if (party == null || corpse == null || !corpse.isDead() || !corpse.isSpoiled() || !eligible(corpse.getId())) { return 0; }
		final var members = List.copyOf(party.getMembers());
		final var positions = members.stream().map(member -> new Member(member.getPlayerClass(), member.getLevel(),
			corpse.calculateDistance3D(member) < DISTANCE)).toList();
		final int level = tier(positions);
		if (level == 0) { return 0; }
		final var skill = rank(level);
		for (int i = 0; i < members.size(); i++)
		{
			if (positions.get(i).nearby())
			{
				final var member = members.get(i);
				skill.applyEffects(member, member);
			}
		}
		return level;
	}
}
