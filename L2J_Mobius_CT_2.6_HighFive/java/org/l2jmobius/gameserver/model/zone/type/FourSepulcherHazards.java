package org.l2jmobius.gameserver.model.zone.type;

import java.util.List;

import org.l2jmobius.gameserver.model.actor.Npc;

/** Each room-four hazard stops when the party destroys its corresponding charm. */
public enum FourSepulcherHazards
{
	ARMOR(18196, 4146, 3, "weakness"),
	ATTACK(18197, 4145, 3, "pddown"),
	POISON(18198, 4148, 9, "poison"),
	HEALING(18199, 4624, 9, "nonheal");

	public static final int WAVE = 4;
	public static final int MIN_PARTY = 4;
	public static final List<String> ROOMS = List.of("conquerors", "lords", "savants", "magistrates");

	private final int _charm;
	private final int _skill;
	private final int _rank;
	private final String _suffix;

	FourSepulcherHazards(int charm, int skill, int rank, String suffix)
	{
		_charm = charm;
		_skill = skill;
		_rank = rank;
		_suffix = suffix;
	}

	public int charm() { return _charm; }
	public int skill() { return _skill; }
	public int rank() { return _rank; }
	public String zoneName(String room) { return room + "_" + _suffix; }

	public boolean supplies(EffectZone zone)
	{
		return zone != null && zone.getSkillLevel(_skill) == _rank && ROOMS.stream().anyMatch(room -> zoneName(room).equals(zone.getName()));
	}

	public static FourSepulcherHazards forCharm(int id)
	{
		for (var hazard : values())
		{
			if (hazard._charm == id) { return hazard; }
		}
		return null;
	}

	public static boolean stops(Npc charm, EffectZone zone)
	{
		final var hazard = charm == null ? null : forCharm(charm.getId());
		return hazard != null && charm.isDead() && hazard.supplies(zone);
	}

	public static void activate(int wave, EffectZone zone)
	{
		activate(wave, zone, zone);
	}

	static void activate(int wave, EffectZone destination, EffectZone source)
	{
		if (wave != WAVE || destination.getId() != source.getId()) { return; }
		for (var hazard : values())
		{
			if (hazard.supplies(source))
			{
				destination.setEnabled(true);
				return;
			}
		}
	}
}
