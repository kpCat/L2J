package org.l2jmobius.gameserver.phantoms.combat;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.instance.Pet;
import org.l2jmobius.gameserver.model.clan.Clan;
import org.l2jmobius.gameserver.model.clan.ClanMember;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** Prepares exact allied corpses and verifies real acceptance of the native resurrection. */
final class AcademyRevival068
{
	static int seconds(Skill skill)
	{
		return Math.max(8, (skill.getHitTime() + skill.getCoolTime() + 999) / 1000 + 2);
	}

	static void afterDeath(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill skill, Player caster, Player patient,
		Creature killer, AcademyEffectTrace trace, Map<String, Double> metrics)
	{
		final var effect = patient.getEffectList().getBuffInfoBySkillId(skill.getId());
		if (!scene.contains(patient) || !scene.contains(killer) || patient.isAlikeDead() || patient.isReviveRequested()
			|| !AcademyScenario066.statusActive(effect, caster, skill.getId(), skill.getLevel()))
		{ throw new AcademyActors.Unsupported("EXACT_DEATH_REVIVAL_PRECONDITION"); }
		final var retained = recipe.setup().statuses().stream().filter(status -> status.retain()
			&& status.recipient() == recipe.setup().revival().delayedTarget() && status.recipientLink() == null)
			.map(status -> patient.getEffectList().getBuffInfoBySkillId(status.id())).toList();
		final boolean[] resurrected = { false };
		PlayerNativeWork.run(caster, List.of(patient, killer), "ACADEMY_DEATH_REVIVAL", () ->
		{
			resurrected[0] = patient.doDie(killer) && patient.isDead() && patient.getEffectList().getBuffInfoBySkillId(skill.getId()) != effect
				&& trace.acceptDeathResurrection(patient, effect);
		});
		if (!resurrected[0] || !scene.contains(patient) || patient.isAlikeDead() || patient.getCurrentHp() <= 0
			|| patient.isReviveRequested() || patient.getEffectList().getBuffInfoBySkillId(skill.getId()) != null)
		{ throw new AcademyActors.Unsupported("EXACT_DEATH_REVIVAL_NOT_OBSERVED"); }
		if (retained.stream().anyMatch(info -> info == null || !info.isInUse()
			|| patient.getEffectList().getBuffInfoBySkillId(info.getSkill().getId()) != info))
		{ throw new AcademyActors.Unsupported("EXACT_DEATH_REVIVAL_STATUS_NOT_RETAINED"); }
		if (trace.atoms().stream().noneMatch(atom -> atom.targetId() == patient.getObjectId() && atom.handler().equals("ResurrectionSpecial")
				&& atom.phase().equals("REVIVE") && atom.operation().equals("DEAD") && atom.before() == 1 && atom.after() == 0))
		{ throw new AcademyActors.Unsupported("EXACT_DEATH_REVIVAL_TRACE_MISSING"); }
		metrics.put("nativeRevived", 1d);
		metrics.put("nativeRetainedOnDeath", (double) retained.size());
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill skill, int itemId,
		AcademyKnowledge knowledge, BooleanSupplier cancelled) throws InterruptedException
	{
		final var program = recipe.setup().revival();
		final var actor = scene.left().getFirst();
		final var killer = scene.right().isEmpty() ? scene.monsters().getFirst() : scene.right().getFirst();
		final boolean mass = skill.getTargetType() == TargetType.CORPSE_CLAN;
		final List<Creature> corpses;
		if (program.pet() != null)
		{
			final Player owner = scene.left().get(program.petOwner());
			if (mass || !(owner.getSummon() instanceof Pet pet) || !scene.contains(pet) || pet.getOwner() != owner
				|| pet.getControlItem() == null || pet.getControlItem().getId() != program.pet().id()
				|| pet.getLevel() != program.pet().rank()) { throw new AcademyActors.Unsupported("EXACT_REVIVAL_PET"); }
			corpses = List.of(pet);
		}
		else
		{
			corpses = program.corpses().stream().map(slot -> (Creature) scene.left().get(slot)).toList();
			if (!mass && corpses.size() != 1) { throw new AcademyActors.Unsupported("EXACT_REVIVAL_TARGET_COUNT"); }
		}
		if (corpses.stream().anyMatch(corpse -> !scene.contains(corpse) || corpse.isAlikeDead()))
		{ throw new AcademyActors.Unsupported("EXACT_REVIVAL_PRECONDITION"); }
		final Clan clan = mass ? new Clan(actor.getObjectId(), "AcademyRevivalClan") : null;
		if (mass && scene.left().stream().anyMatch(player -> player.getClan() != null))
		{ throw new AcademyActors.Unsupported("EXACT_REVIVAL_CLAN_CONTEXT"); }
		try
		{
			if (clan != null)
			{
				PlayerNativeWork.run(actor, scene.left(), "ACADEMY_REVIVAL_CLAN", () ->
				{
					clan.setLeader(new ClanMember(clan, actor));
					actor.setClan(clan);
					for (var member : scene.left().subList(1, scene.left().size())) { clan.addClanMember(member); }
				});
			}
			AcademyScenario066.checkStop(cancelled);
			PlayerNativeWork.run(actor, corpses, "ACADEMY_REVIVAL_CORPSES", () -> corpses.forEach(corpse -> corpse.doDie(killer)));
			if (corpses.stream().anyMatch(corpse -> !scene.contains(corpse) || !corpse.isDead()))
			{ throw new AcademyActors.Unsupported("EXACT_REVIVAL_CORPSES"); }
			final var targets = skill.getTargetList(actor, false, corpses.getFirst());
			if (targets.size() != corpses.size() || !Set.copyOf(targets).equals(Set.copyOf(corpses)))
			{ throw new AcademyActors.Unsupported("EXACT_REVIVAL_NATIVE_TARGETS"); }
			final var result = AcademyScenario066.measureRevival(scene, recipe, skill, targets.getFirst().asCreature(), itemId, knowledge, cancelled);
			if (!result.outcome().equals("MEASURED")) { return result; }
			if (corpses.stream().anyMatch(corpse -> !scene.contains(corpse) || corpse.isDead() || corpse.getCurrentHp() <= 0
				|| result.atoms().stream().noneMatch(atom -> atom.targetId() == corpse.getObjectId() && atom.handler().equals("Resurrection")
					&& atom.operation().equals("DEAD") && atom.before() == 1 && atom.after() == 0)))
			{ throw new AcademyActors.Unsupported("EXACT_REVIVAL_NOT_OBSERVED"); }
			if (itemId != 0 && result.atoms().stream().noneMatch(atom -> atom.handler().equals("ItemUse")
				&& atom.operation().equals("ITEM_" + itemId + "_COST") && atom.before() - atom.after() == skill.getItemConsumeCount()))
			{ throw new AcademyActors.Unsupported("EXACT_REVIVAL_ITEM_DEBIT"); }
			final var metrics = new TreeMap<>(result.metrics());
			metrics.put("nativeRevived", (double) corpses.size());
			metrics.put("nativeRevivedPet", program.pet() != null ? 1d : 0d);
			return new AcademyCampaign.Result(result.outcome(), result.actions(), result.leftSurvivors(), result.rightSurvivors(),
				result.elapsedMillis(), metrics, result.opening(), result.atoms(), result.recipients());
		}
		finally
		{
			if (clan != null)
			{
				PlayerNativeWork.run(actor, scene.left(), "ACADEMY_REVIVAL_CLAN_RELEASE", () ->
				{
					for (var member : scene.left()) { if (member.getClan() == clan) { member.setClan(null); } }
				});
			}
		}
	}

	private AcademyRevival068()
	{
	}
}
