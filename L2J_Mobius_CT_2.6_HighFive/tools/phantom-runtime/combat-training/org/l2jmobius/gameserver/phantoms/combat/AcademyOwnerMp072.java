package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace.Atom;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Result;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;

/** One completed ordinary owner cast. Its actual paid debits must match both native stat queries. */
final class AcademyOwnerMp072
{
	static final String SCHEMA = "ACADEMY_072_OWNER_CAST_MP/1";
	static final String RESIDUAL_SCHEMA = "ACADEMY_072_OWNER_CAST_MP_RESIDUAL/1";
	static final String START = "primitiveStockInitialMp", IMPACT = "primitiveStockImpactMp";
	private static final String TOTAL = "primitiveStockCastMp";
	private record Paid(List<Double> debits, double forecast) { }

	static boolean stockDefinition(Skill skill)
	{
		return skill != null && skill.isActive() && !skill.isToggle() && !skill.isDance() && !skill.isChanneling()
			&& !skill.isSimultaneousCast() && !skill.isTriggeredSkill() && !skill.isGMSkill() && !skill.hasEffects(EffectScope.START)
			&& (skill.getMpInitialConsume() > 0 || skill.getMpConsume() > 0);
	}

	static void capture(Map<String, Double> metrics, Player owner, Skill skill, double total)
	{
		if (!stockDefinition(skill)) { return; }
		final int start = owner.getStat().getMpInitialConsume(skill), impact = owner.getStat().getMpConsume(skill);
		if (start >= 0 && impact >= 0 && total == start + (double) impact)
		{
			metrics.put(START, (double) start);
			metrics.put(IMPACT, (double) impact);
		}
	}

	static String component(Objective objective, Result result)
	{
		final var paid = observed(objective, result);
		if (paid == null) { return ""; }
		final double start = result.metrics().getOrDefault(START, -1d), impact = result.metrics().getOrDefault(IMPACT, -1d);
		if (!phase(start) || !phase(impact) || start + impact != paid.forecast()) { return ""; }
		final var expected = new ArrayList<Double>(2);
		if (start > 0) { expected.add(start); }
		if (impact > 0) { expected.add(impact); }
		return paid.debits().equals(expected) ? result.opening().relation() + "!" + AcademyKnowledge.MP_DEBIT : "";
	}

	/** Existing pinned FIT data can attest total parity. It cannot substitute for the new phase metrics. */
	static boolean archivedParity(Objective objective, Result result)
	{
		final var paid = observed(objective, result);
		return paid != null && paid.debits().stream().mapToDouble(Double::doubleValue).sum() == paid.forecast();
	}

	static String proof(String family, Objective objective, Result result, String feature, double amount)
	{
		if (family.isEmpty() || -amount != result.metrics().getOrDefault(TOTAL, -1d)
			|| !feature.endsWith("!" + AcademyKnowledge.MP_DEBIT) || !feature.equals(component(objective, result))) { return ""; }
		return PhantomCombatScenarioGenerator.digest(SCHEMA + "\n" + family + "\n" + objective.id() + "\n" + feature + "\n"
			+ result.metrics().get(START) + "\n" + result.metrics().get(IMPACT) + "\n");
	}

	static String context(Objective objective)
	{
		return "K@" + objective.first() + ":" + objective.firstRank() + "@CAST_MP";
	}

	static boolean residualState(Objective objective, String feature, double amount)
	{
		return amount == 0d && objective.component() && objective.single() && objective.first() > 0
			&& objective.itemId() == 0 && objective.linkedSource().isEmpty() && !objective.fixturePin().isEmpty()
			&& objective.blindFixturePin().isEmpty() && feature.equals(context(objective) + "!" + AcademyKnowledge.MP_RESIDUAL);
	}

	/** The residual is a projection of the same paid phases, not another independent sample. */
	static String residualProof(Objective objective, Result result, String feature, double amount)
	{
		if (!residualState(objective, feature, amount)) { return ""; }
		final String debit = component(objective, result);
		if (debit.isEmpty()) { return ""; }
		return PhantomCombatScenarioGenerator.digest(RESIDUAL_SCHEMA + "\n" + objective.id() + "\n" + result.opening().initial()
			+ "\n" + debit + "\n" + result.metrics().get(START) + "\n" + result.metrics().get(IMPACT) + "\n" + feature + "\n");
	}

	private static Paid observed(Objective objective, Result result)
	{
		if (!objective.component() || !objective.single() || objective.fixturePin().isEmpty() || !objective.blindFixturePin().isEmpty()
			|| objective.itemId() != 0 || !objective.linkedSource().isEmpty() || !result.outcome().equals("MEASURED")
			|| !stockDefinition(AcademyMechanisticModel.rank(objective.first(), objective.firstRank()))) { return null; }
		final var opening = result.opening();
		final var metrics = result.metrics();
		final double forecast = metrics.getOrDefault(TOTAL, -1d);
		if (opening == null || opening.skillId() != objective.first() || !AcademyKnowledge.validComponentContext(opening.relation())
			|| opening.relation().contains("@NPC_CAST:") || opening.relation().contains("@PVP:")
			|| opening.relation().contains("@ITEM:") || opening.relation().contains("@LINK:")
			|| !(forecast > 0) || !phase(forecast)) { return null; }
		boolean impact = false;
		final var debits = new ArrayList<Double>(2);
		for (Atom atom : result.atoms())
		{
			if (atom.ordinal() != -1 || !atom.scope().equals("INTRINSIC") || !atom.handler().equals("Cast")) { continue; }
			if (atom.phase().equals("CLOCK") && atom.operation().equals("CAST_TO_IMPACT_MS") && atom.targetId() == atom.ownerId())
			{
				if (impact || atom.before() != 0 || !(atom.after() > 0) || !ownerAtom(objective, metrics, atom)) { return null; }
				impact = true;
			}
			if (!atom.phase().equals("DEBIT") || !atom.operation().equals("MP_COST")) { continue; }
			final double paid = atom.before() - atom.after();
			if (debits.size() == 2 || !ownerAtom(objective, metrics, atom) || !phase(paid) || !(paid > 0) || atom.after() < 0)
			{ return null; }
			debits.add(paid);
		}
		return impact && !debits.isEmpty() ? new Paid(debits, forecast) : null;
	}

	private static boolean ownerAtom(Objective objective, Map<String, Double> metrics, Atom atom)
	{
		return atom.ownerId() > 0 && atom.ownerEpoch() > 0 && atom.ownerId() == atom.sourceId() && atom.ownerId() == atom.targetId()
			&& atom.ownerId() == metrics.getOrDefault("primitiveOwnerId", -1d)
			&& atom.ownerId() == metrics.getOrDefault("primitiveSourceId", -1d)
			&& atom.ownerEpoch() == metrics.getOrDefault("primitiveOwnerEpoch", -1d)
			&& atom.instanceId() == metrics.getOrDefault("primitiveInstanceId", -1d)
			&& atom.skillId() == objective.first() && atom.rank() == objective.firstRank();
	}

	private static boolean phase(double mp) { return mp >= 0 && mp <= Integer.MAX_VALUE && mp == (int) mp; }

	private AcademyOwnerMp072() { }
}
