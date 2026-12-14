package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.l2jmobius.gameserver.handler.ILimitedTargetTypeHandler;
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
	static final String SCHEMA = "ACADEMY_TARGET_MODEL/2";
	private static final String PREFIX = "handlers.skill.targets.";
	private static final Map<TargetType, String> HANDLERS = Map.of(
		TargetType.ONE, "One", TargetType.SELF, "Self",
		TargetType.PARTY, "Party", TargetType.PARTY_NOTME, "PartyNotMe",
		TargetType.PARTY_MEMBER, "PartyMember", TargetType.PARTY_OTHER, "PartyOther",
		TargetType.TARGET_PARTY, "TargetParty", TargetType.SUMMON, "Summon",
		TargetType.PET, "Pet", TargetType.SERVITOR, "Servitor");

	record AreaCap(int base, int randomBound) { }
	record RecipientOutcome(List<WorldObject> recipients, int weight) { }
	record AreaRecipients(List<RecipientOutcome> outcomes, int denominator) { }

	private static boolean supportedSkill(Skill skill)
	{
		return skill.isActive() && !skill.isToggle() && !skill.isChanneling() && skill.getTrapCounter() == null
			&& !skill.hasEffectType(EffectType.REBALANCE_HP);
	}

	static String handler(Skill skill)
	{
		if (!supportedSkill(skill)) { return ""; }
		final String name = HANDLERS.get(skill.getTargetType());
		return name == null ? "" : PREFIX + name;
	}

	/** These pinned handlers either reject the selection or return exactly one recipient. */
	static String singletonHandler(Skill skill)
	{
		return switch (skill.getTargetType())
		{
			case ONE, SELF, PARTY_MEMBER, PARTY_OTHER, SUMMON, PET, SERVITOR -> handler(skill);
			default -> "";
		};
	}

	static Optional<AreaCap> areaCap(Skill skill)
	{
		try
		{
			final var handler = areaHandler(skill);
			if (handler == null) { return Optional.empty(); }
			if (!handler.appliesAffectLimit(skill)) { return Optional.of(new AreaCap(0, 0)); }
			final int base = skill.getAffectLimitBase(), bound = skill.getAffectLimitRandomBound();
			return base + (long) Math.max(1, bound) - 1 > Integer.MAX_VALUE
				? Optional.empty() : Optional.of(new AreaCap(base, bound));
		}
		catch (NoClassDefFoundError | NoSuchMethodError historicalEngine)
		{
			return Optional.empty();
		}
	}

	private static ILimitedTargetTypeHandler areaHandler(Skill skill)
	{
		final String expected = switch (skill.getTargetType())
		{
			case AREA -> "Area";
			case AURA -> "Aura";
			default -> "";
		};
		if (expected.isEmpty() || !supportedSkill(skill)) { return null; }
		final var handler = TargetHandler.getInstance().getHandler(skill.getTargetType());
		return handler instanceof ILimitedTargetTypeHandler limited && (PREFIX + expected).equals(handler.getClass().getName())
			? limited : null;
	}

	static Optional<AreaRecipients> areaRecipients(Player caster, Creature selected, Skill skill)
	{
		if (!AcademyActors.current(caster) || caster.isAlikeDead()
			|| selected != null && (!AcademyActors.current(selected) || selected.getInstanceId() != caster.getInstanceId()))
		{ return Optional.empty(); }
		final var cap = areaCap(skill);
		if (cap.isEmpty()) { return Optional.empty(); }
		final var handler = areaHandler(skill);
		if (handler == null) { return Optional.empty(); }
		final var eligible = handler.getUncappedTargetList(skill, caster, selected);
		if (eligible.stream().anyMatch(target -> !(target instanceof Creature creature) || !AcademyActors.current(creature)))
		{ return Optional.empty(); }
		return Optional.of(distribute(eligible, cap.get()));
	}

	/** Each positive cap below the full size selects one prefix. Nonpositive and large caps select the full list. */
	private static AreaRecipients distribute(List<WorldObject> eligible, AreaCap cap)
	{
		final var full = List.copyOf(eligible);
		final int denominator = Math.max(1, cap.randomBound());
		final int first = Math.max(1, cap.base());
		final int last = Math.min(full.size() - 1, cap.base() + (denominator - 1));
		final var outcomes = new ArrayList<RecipientOutcome>();
		for (int length = first; length <= last; length++)
		{
			outcomes.add(new RecipientOutcome(full.subList(0, length), 1));
		}
		final int fullWeight = denominator - outcomes.size();
		if (fullWeight > 0) { outcomes.add(new RecipientOutcome(full, fullWeight)); }
		return new AreaRecipients(List.copyOf(outcomes), denominator);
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
