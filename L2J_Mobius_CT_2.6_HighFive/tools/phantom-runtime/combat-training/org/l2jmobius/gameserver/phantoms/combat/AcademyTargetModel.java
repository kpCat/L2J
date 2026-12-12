package org.l2jmobius.gameserver.phantoms.combat;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.l2jmobius.gameserver.handler.TargetHandler;
import org.l2jmobius.gameserver.model.WorldObject;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.effects.EffectType;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** Recipient selection at a fixed scene state, before any cast or effect executes. */
final class AcademyTargetModel
{
	static final String SCHEMA = "ACADEMY_TARGET_MODEL/1";
	private static final String PREFIX = "handlers.skill.targets.";
	private static final Map<TargetType, String> HANDLERS = Map.of(
		TargetType.ONE, "One", TargetType.SELF, "Self",
		TargetType.PARTY, "Party", TargetType.PARTY_NOTME, "PartyNotMe",
		TargetType.PARTY_MEMBER, "PartyMember", TargetType.PARTY_OTHER, "PartyOther",
		TargetType.TARGET_PARTY, "TargetParty", TargetType.SUMMON, "Summon",
		TargetType.PET, "Pet", TargetType.SERVITOR, "Servitor");

	static String handler(Skill skill)
	{
		if (!skill.isActive() || skill.isToggle() || skill.isChanneling() || skill.getTrapCounter() != null
			|| skill.hasEffectType(EffectType.REBALANCE_HP)) { return ""; }
		final String name = HANDLERS.get(skill.getTargetType());
		return name == null ? "" : PREFIX + name;
	}

	static Optional<List<WorldObject>> recipients(Player caster, Creature selected, Skill skill)
	{
		if (!AcademyActors.current(caster) || caster.isAlikeDead()) { return Optional.empty(); }
		final String expected = handler(skill);
		final var nativeHandler = TargetHandler.getInstance().getHandler(skill.getTargetType());
		if (expected.isEmpty() || nativeHandler == null || !expected.equals(nativeHandler.getClass().getName()))
		{ return Optional.empty(); }
		if (!safeSelection(caster, selected, skill)) { return Optional.empty(); }
		final var targets = skill.getTargetList(caster, false, selected);
		if (targets.stream().anyMatch(target -> !(target instanceof Creature creature) || !AcademyActors.current(creature)))
		{ return Optional.empty(); }
		return Optional.of(List.copyOf(targets));
	}

	private static boolean safeSelection(Player caster, Creature selected, Skill skill)
	{
		// The refused paths of these native handlers can send packets. Leave those paths to dispatch.
		return switch (skill.getTargetType())
		{
			case ONE -> AcademyActors.current(selected) && !selected.isDead() && (selected != caster || !skill.hasNegativeEffect());
			case PARTY_MEMBER -> AcademyActors.current(selected) && !selected.isDead()
				&& (selected == caster || sameParty(caster, selected) || selected == caster.getSummon());
			case PARTY_OTHER -> AcademyActors.current(selected) && selected != caster && sameParty(caster, selected);
			// TargetParty reads the selected object from the caster as well as the argument.
			case TARGET_PARTY -> selected instanceof Player && selected != caster && caster.getTarget() == selected
				&& AcademyActors.current(selected) && !selected.isDead();
			default -> true;
		};
	}

	private static boolean sameParty(Player caster, Creature selected)
	{
		return caster.getParty() != null && caster.getParty() == selected.getParty();
	}

	private AcademyTargetModel() { }
}
