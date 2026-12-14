package org.l2jmobius.gameserver.phantoms.combat;

import java.util.List;

import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.options.OptionSkillType;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicAttackModel.Forecast;

/** Stock option admission after a positive basic impact. The child transition has its own native obligation. */
final class AcademyOptionContact072
{
	static final String VERSION = "ACADEMY_BASIC_OPTION_ADMISSION/1";
	static final String RESIDUAL = "KEEP_NATIVE_CHILD_AND_LATER_IMPACTS";
	static final String WORK = "option-work.tsv.gz";
	static final String WITNESSES = "option-witnesses.tsv";
	static final String[] WORK_COLUMNS = { "driver", "fixture", "family", "option", "event", "child", "chancePercent", "residual" };
	static final String[] WITNESS_COLUMNS = { "band", "first", "second", "firstRolls", "secondRolls" };

	record Trigger(int option, OptionSkillType event, int child, int rank, double chance)
	{
		String handler() { return "Option" + option; }

		String operation() { return "PROC_" + event + "_CHILD_" + child + "_" + rank; }

		boolean admits(AcademyBasicAudit072.Part part)
		{
			return part.admitted() && part.outcome() != 0 && part.hit() && part.raw() > 0
				&& (part.critical() ? event == OptionSkillType.CRITICAL : event == OptionSkillType.ATTACK);
		}
	}

	static Trigger capture(Player actor, List<Forecast> laws)
	{
		final var branches = AcademyBasicAttackModel.positiveHitBranches(laws);
		final var rows = actor.getTriggerSkills().values().stream().filter(holder -> switch (holder.getSkillType())
		{
			case ATTACK -> branches.normal();
			case CRITICAL -> branches.critical();
			case MAGIC -> false;
		}).toList();
		if (rows.size() != 1) { return null; }
		final var holder = rows.getFirst();
		final var child = holder.getSkill();
		if (holder.getOptionId() <= 0 || !Double.isFinite(holder.getChance()) || holder.getChance() <= 0d || holder.getChance() > 100d
			|| !AcademyCastTiming072.stockDefinition(child) || !AcademyMechanics.safeForPrivateDispatch(child)) { return null; }
		return new Trigger(holder.getOptionId(), holder.getSkillType(), child.getId(), child.getLevel(), holder.getChance());
	}

	/** Count real chance trials, conditional on admitted positive hits of the matching kind. */
	static int observe(AcademyCampaign.Result result, AcademyBasicAudit072.Trace trace, Trigger trigger)
	{
		final var metrics = result.metrics();
		final double instance = metrics.getOrDefault("primitiveInstanceId", -1d);
		final double epoch = metrics.getOrDefault("primitiveOwnerEpoch", -1d);
		final double source = metrics.getOrDefault("primitiveSourceId", -1d);
		final double target = metrics.getOrDefault("primitiveTargetId", -1d);
		if (instance <= 0 || epoch <= 0 || source <= 0 || target <= 0) { return -1; }
		int rolls = 0;
		for (var atom : result.atoms())
		{
			if (!atom.scope().equals("EQUIPMENT") || !atom.phase().equals("TRIAL")) { continue; }
			if (atom.ownerId() != source || atom.ownerEpoch() != epoch || atom.instanceId() != instance || atom.sourceId() != source
				|| atom.targetId() != target || atom.skillId() != 0 || atom.rank() != 0 || !atom.handler().equals(trigger.handler())
				|| !atom.operation().equals(trigger.operation()) || atom.before() != 0 || atom.after() != 0 && atom.after() != 1
				|| trigger.chance() >= 100 && atom.after() != 1) { return -1; }
			rolls++;
		}
		return rolls == trace.parts().stream().filter(trigger::admits).count() ? rolls : -1;
	}

	private AcademyOptionContact072() { }
}
