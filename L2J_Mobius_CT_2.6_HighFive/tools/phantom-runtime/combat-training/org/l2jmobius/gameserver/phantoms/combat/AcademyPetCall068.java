package org.l2jmobius.gameserver.phantoms.combat;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.data.xml.PetDataTable;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.instance.BabyPet;
import org.l2jmobius.gameserver.model.actor.instance.Pet;
import org.l2jmobius.gameserver.model.clan.Clan;
import org.l2jmobius.gameserver.model.clan.ClanMember;
import org.l2jmobius.gameserver.model.item.EtcItem;
import org.l2jmobius.gameserver.model.item.holders.PetItemHolder;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.network.clientpackets.UseItem;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** Exact control item, stock skill and pet link in an owned private arena. */
final class AcademyPetCall068
{
	static Skill rank(int id)
	{
		if (!(ItemData.getInstance().getTemplate(id) instanceof EtcItem item) || !"SummonItems".equals(item.getHandlerName())
			|| !item.hasSkills() || item.getSkills().length != 1 || item.getSkills()[0] == null) { return null; }
		final var holder = item.getSkills()[0];
		final var skill = SkillData.getInstance().getExactSkill(holder.getSkillId(), holder.getSkillLevel());
		return skill != null && skill.getTargetType() == TargetType.SELF && skill.isActive() && !skill.isGMSkill()
			&& AcademyMechanics.bindings(skill).stream().anyMatch(b -> b.handler().equals("SummonPet")) ? skill : null;
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill action, AcademyKnowledge knowledge,
		BooleanSupplier cancelled) throws InterruptedException
	{
		final int hall = recipe.setup().petCall().clanHall();
		if (hall == 0) { return measureControl(scene, recipe, action, knowledge, cancelled); }
		final var template = ItemData.getInstance().getTemplate(recipe.setup().petCall().pet().id());
		if (template == null || !template.directClanHallIds().contains(hall))
		{ throw new AcademyActors.Unsupported("EXACT_PET_CALL_CLAN_HALL"); }
		final var actor = scene.left().getFirst();
		if (!scene.contains(actor) || !AcademyEffectTrace.privateOwner(actor) || actor.getClan() != null)
		{ throw new AcademyActors.Unsupported("EXACT_PET_CALL_CLAN_OWNER"); }
		final var clan = new Clan(actor.getObjectId(), "AcademyPetClan");
		clan.setHideoutId(hall);
		clan.setLeader(new ClanMember(clan, actor));
		try
		{
			PlayerNativeWork.run(actor, "ACADEMY_PET_CONTROL_CLAN", () -> actor.setClan(clan));
			if (actor.getClan() != clan) { throw new AcademyActors.Unsupported("EXACT_PET_CALL_CLAN_MEMBERSHIP"); }
			return measureControl(scene, recipe, action, knowledge, cancelled);
		}
		finally { PlayerNativeWork.run(actor, "ACADEMY_PET_CONTROL_CLAN_RELEASE", () -> actor.setClan(null)); }
	}

	private static AcademyCampaign.Result measureControl(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill action, AcademyKnowledge knowledge,
		BooleanSupplier cancelled) throws InterruptedException
	{
		final var call = recipe.setup().petCall();
		final var source = call.pet();
		final var actor = scene.left().getFirst();
		final var skill = rank(source.id());
		final var data = PetDataTable.getInstance().getPetDataByItemId(source.id());
		if (skill == null || action != null && skill != action || data == null || NpcData.getInstance().getTemplate(data.getNpcId()) == null
			|| actor.hasSummon() || actor.isMounted()
			|| actor.getInventory().getInventoryItemCount(source.id(), -1) != 0 || actor.getScript(PetItemHolder.class) != null)
		{ throw new AcademyActors.Unsupported("EXACT_PET_CALL_PROVIDER"); }
		AcademyScenario066.checkStop(cancelled);
		final var control = scene.addPetControl(actor, source.id());
		final String key = AcademyTactics.itemComponentKey(actor, actor, skill, source.id());
		if (key.isEmpty()) { throw new AcademyActors.Unsupported("EXACT_PET_CALL_CONTEXT"); }
		final var enemies = scene.right().isEmpty() ? scene.monsters() : scene.right();
		if (recipe.setup().groundMount()) { scene.monsters().getFirst().disableCoreAI(true); }
		final String initial = AcademyNativeEpisode.initialDigest(scene.left(), enemies, recipe.setup());
		final long start = System.nanoTime();
		final boolean[] issued = { false };
		try
		{
			PlayerNativeWork.run(actor, "ACADEMY_PET_CONTROL_ITEM", () ->
			{
				if (!Pet.prepareAcademyControl(actor, control, source.rank())) { return; }
				actor.setTarget(actor);
				issued[0] = UseItem.useOwnedAcademy(actor, control);
			});
			if (!issued[0]) { throw new AcademyActors.Unsupported("EXACT_PET_CALL_DISPATCH"); }
			final long deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
			while ((actor.getSummon() == null || actor.isCastingNow() || actor.isCastingSimultaneouslyNow()) && System.nanoTime() < deadline)
			{
				AcademyScenario066.checkStop(cancelled);
				Thread.sleep(20);
			}
		}
		finally
		{
			Pet.discardAcademyControl(actor, control);
			final var holder = actor.getScript(PetItemHolder.class);
			if (holder != null && holder.getItem() == control) { actor.removeScript(PetItemHolder.class); }
		}
		if (!(actor.getSummon() instanceof Pet pet) || !scene.contains(pet) || !pet.isSpawned() || pet.isAlikeDead()
			|| actor.isCastingNow() || actor.isCastingSimultaneouslyNow() || pet.getOwner() != actor
			|| pet.getId() != data.getNpcId() || pet.getLevel() != source.rank() || pet.getControlItem() != control
			|| control.getCount() != 1 || control.getEnchantLevel() != pet.getLevel() || World.getInstance().getPet(actor.getObjectId()) != pet)
		{ throw new AcademyActors.Unsupported("EXACT_PET_CALL_NOT_OBSERVED"); }
		final Map<String, Double> evidence = Map.of("petCallItem", (double) control.getId(), "petCallLevel", (double) pet.getLevel(),
			"petCallNpc", (double) pet.getId(), "petCallSummonId", (double) pet.getObjectId(), "petCallItemCount", (double) control.getCount(),
			"petCallBaby", pet instanceof BabyPet ? 1d : 0d, "petCallClanHall", (double) call.clanHall());
		if (recipe.setup().encounter().equals(AcademyGroundMount068.ENCOUNTER))
		{
			final var mounted = AcademyGroundMount068.measure(scene, recipe, source.id(), cancelled);
			final var metrics = new TreeMap<>(mounted.metrics());
			metrics.putAll(evidence);
			return new AcademyCampaign.Result(mounted.outcome(), mounted.actions(), mounted.leftSurvivors(), mounted.rightSurvivors(),
				TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), metrics, mounted.opening(), mounted.atoms(), mounted.recipients());
		}
		if (action != null)
		{
			final var opening = new AcademyCampaign.Opening(key, initial, skill.getId(), -1, false, false);
			final var atom = new AcademyEffectTrace.Atom(actor.getObjectId(), actor.getNativeWorkOwner().epoch(), actor.getObjectId(),
				pet.getObjectId(), pet.getInstanceId(), skill.getId(), skill.getLevel(), -1, "INTRINSIC", "Summon", "LINK", "SUMMON_CREATED", 0, 1);
			return new AcademyCampaign.Result("MEASURED", List.of(), scene.left().size(), enemies.size(),
				TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), evidence, opening, List.of(atom),
				Map.of(pet.getObjectId(), AcademyCampaign.Recipient.LINKED_NEW));
		}
		final var combat = AcademyScenario066.measure(scene, recipe, null, AcademyScenario066.Target.ENEMY, 0, true, knowledge, cancelled);
		if (!combat.outcome().equals("MEASURED")) { return combat; }
		final var metrics = new TreeMap<>(combat.metrics());
		metrics.putAll(evidence);
		return new AcademyCampaign.Result(combat.outcome(), combat.actions(), combat.leftSurvivors(), combat.rightSurvivors(),
			combat.elapsedMillis(), metrics, combat.opening(), combat.atoms(), combat.recipients());
	}

	private AcademyPetCall068()
	{
	}
}
