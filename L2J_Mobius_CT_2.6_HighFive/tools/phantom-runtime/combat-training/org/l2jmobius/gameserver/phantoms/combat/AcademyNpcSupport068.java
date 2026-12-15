package org.l2jmobius.gameserver.phantoms.combat;

import java.util.List;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.managers.IdManager;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.NpcSupportMagic;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.instance.Cubic;
import org.l2jmobius.gameserver.model.actor.instance.Folk;
import org.l2jmobius.gameserver.model.actor.instance.Servitor;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.spawns.Spawn;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

final class AcademyNpcSupport068
{
	static final int ADVENTURERS_GUIDE = 32327;

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill action,
		AcademyKnowledge knowledge, BooleanSupplier cancelled, boolean initialCurriculum) throws InterruptedException
	{
		final var grant = recipe.setup().supportGrant();
		final var owner = scene.left().getFirst();
		final var link = grant.servitor();
		final Creature recipient;
		if (link == null) { recipient = owner; }
		else if (owner.getSummon() instanceof Servitor servitor && scene.contains(servitor)
			&& servitor.getReferenceSkill() == link.id() && servitor.getReferenceSkillRank() == link.rank())
		{ recipient = servitor; }
		else { throw new AcademyActors.Unsupported("EXACT_NPC_SUPPORT_SERVITOR"); }
		final var plan = NpcSupportMagic.plan(grant.route(), owner, link != null);
		final boolean measureCubic = action != null && action.getId() == NpcSupportMagic.LIFE_CUBIC;
		if (plan.admission() != NpcSupportMagic.Admission.ALLOWED)
		{ throw new AcademyActors.Unsupported("EXACT_NPC_SUPPORT_" + plan.admission().name()); }
		if (measureCubic && !plan.cubic()) { throw new AcademyActors.Unsupported("EXACT_NPC_SUPPORT_CUBIC_LEVEL"); }
		if (link != null && !AcademyTactics.legalLinkedRank(owner, owner.getSummon(), action))
		{ throw new AcademyActors.Unsupported("EXACT_NPC_SUPPORT_LINKED_ACTION"); }

		final var template = NpcData.getInstance().getTemplate(ADVENTURERS_GUIDE);
		if (template == null) { throw new AcademyActors.Unsupported("EXACT_NPC_SUPPORT_TEMPLATE"); }
		final var guide = new Folk(template);
		try
		{
			final var spawn = new Spawn(template);
			spawn.stopRespawn();
			spawn.setXYZ(owner.getLocation());
			spawn.setInstanceId(owner.getInstanceId());
			guide.setSpawn(spawn);
			guide.setInstanceId(owner.getInstanceId());
			guide.setInvul(true);
			guide.setCurrentHpMp(guide.getMaxHp(), guide.getMaxMp());
			guide.spawnMe(owner.getX(), owner.getY(), owner.getZ());
			if (guide.getInstanceId() != scene.instanceId() || !guide.canInteract(owner))
			{ throw new AcademyActors.Unsupported("EXACT_NPC_SUPPORT_INTERACTION"); }

			final var profile = new TreeMap<String, Double>();
			profile.put("npcSupportNpc", (double) guide.getId());
			profile.put("npcSupportRecipient", (double) recipient.getObjectId());
			profile.put("npcSupportRunBefore", recipient.getRunSpeed());
			profile.put("npcSupportAttackSpeedBefore", recipient.getPAtkSpd());
			profile.put("npcSupportCastSpeedBefore", (double) recipient.getMAtkSpd());
			final var target = List.of(recipient);
			for (int id : plan.buffs())
			{
				AcademyScenario066.checkStop(cancelled);
				final var skill = SkillData.getInstance().getExactSkill(id, 1);
				if (skill == null || !AcademyScenario066.nativeStatus(skill))
				{ throw new AcademyActors.Unsupported("EXACT_NPC_SUPPORT_RANK_" + id); }
				if (!skill.getTargetList(guide, false, recipient).equals(target))
				{ throw new AcademyActors.Unsupported("EXACT_NPC_SUPPORT_TARGET_" + id); }
				if (!skill.checkCondition(guide, recipient, false, false) || !guide.checkDoCastConditions(skill))
				{ throw new AcademyActors.Unsupported("EXACT_NPC_SUPPORT_CONDITION_" + id); }
				final var before = recipient.getEffectList().getBuffInfoBySkillId(id);
				PlayerNativeWork.run(guide, target, "ACADEMY_NPC_SUPPORT", () ->
				{
					guide.setTarget(recipient);
					guide.doCast(skill);
				});
				awaitCast(guide, Math.max(0, guide.calculateSkillCastTime(skill)), cancelled);
				final var after = recipient.getEffectList().getBuffInfoBySkillId(id);
				if (before == after || !AcademyScenario066.statusActive(after, guide, id, 1))
				{ throw new AcademyActors.Unsupported("EXACT_NPC_SUPPORT_NOT_APPLIED_" + id); }
			}
			for (int id : plan.buffs().stream().distinct().toList())
			{
				if (!AcademyScenario066.statusActive(recipient.getEffectList().getBuffInfoBySkillId(id), guide, id, 1))
				{ throw new AcademyActors.Unsupported("EXACT_NPC_SUPPORT_NOT_RETAINED_" + id); }
				profile.put("npcSupportRank" + id, 1.0);
			}
			profile.put("npcSupportRunAfter", recipient.getRunSpeed());
			profile.put("npcSupportAttackSpeedAfter", recipient.getPAtkSpd());
			profile.put("npcSupportCastSpeedAfter", (double) recipient.getMAtkSpd());
			if (plan.cubic() && !measureCubic)
			{
				PlayerNativeWork.run(owner, "ACADEMY_NPC_SUPPORT_CUBIC", () -> NpcSupportMagic.castLifeCubic(owner));
				awaitCast(owner, 0, cancelled);
				if (!owner.getCubics().containsKey(Cubic.LIFE_CUBIC))
				{ throw new AcademyActors.Unsupported("EXACT_NPC_SUPPORT_CUBIC_NOT_GRANTED"); }
				profile.put("npcSupportRank" + NpcSupportMagic.LIFE_CUBIC, 1.0);
			}
			final var measured = AcademyScenario066.measure(scene, recipe, action, AcademyScenario066.target(action),
				0, link != null, knowledge, cancelled, null, null, initialCurriculum && action == null && link == null);
			if (!measured.outcome().equals("MEASURED")) { return measured; }
			final var metrics = new TreeMap<>(measured.metrics());
			metrics.putAll(profile);
			return new AcademyCampaign.Result(measured.outcome(), measured.actions(), measured.leftSurvivors(), measured.rightSurvivors(),
				measured.elapsedMillis(), metrics, measured.opening(), measured.atoms(), measured.recipients());
		}
		catch (ReflectiveOperationException failure) { throw new IllegalStateException("PRIVATE_SUPPORT_GUIDE_SETUP", failure); }
		finally
		{
			guide.abortCast();
			guide.setTarget(null);
			guide.setSpawn(null);
			if (guide.isSpawned()) { guide.setInstanceId(0); guide.deleteMe(); }
			IdManager.getInstance().releaseId(guide.getObjectId());
			if (World.getInstance().findObject(guide.getObjectId()) != null) { throw new IllegalStateException("PRIVATE_SUPPORT_GUIDE_REMAINS"); }
		}
	}

	private static void awaitCast(Creature caster, long castMillis, BooleanSupplier cancelled) throws InterruptedException
	{
		final long until = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(castMillis + 2_000);
		while (caster.isCastingNow() || caster.isCastingSimultaneouslyNow())
		{
			AcademyScenario066.checkStop(cancelled);
			if (System.nanoTime() >= until) { throw new AcademyActors.Unsupported("EXACT_NPC_SUPPORT_CAST_TIMEOUT"); }
			Thread.sleep(20);
		}
	}

	private AcademyNpcSupport068()
	{
	}
}
