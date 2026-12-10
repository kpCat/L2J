package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.AcademyImpact;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.enums.npc.AIType;
import org.l2jmobius.gameserver.model.actor.templates.NpcTemplate;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.model.stats.MoveType;
import org.l2jmobius.gameserver.model.zone.ZoneId;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.AcademyEquipment066;
import org.l2jmobius.gameserver.taskmanagers.GameTimeTaskManager;

/** Measures a paperdoll-granted retreat after a native strike in the private worker. */
final class AcademyEquippedEscape068
{
	private AcademyEquippedEscape068() { }

	static boolean pressureSource(NpcTemplate template)
	{
		return template != null && template.isType("Monster") && template.getAIType() != AIType.CORPSE
			&& template.getExp() > 0 && template.getBaseMoveSpeed(MoveType.RUN) > 1;
	}

	static boolean admits(AcademyScenarioSpec setup, Skill rank)
	{
		return setup != null && PhantomLearnedEscape.equipmentEscape(rank)
			&& (setup.npcs().isEmpty() || pressureSource(NpcData.getInstance()
				.getTemplate(setup.npcs().getFirst().id())))
			&& (AcademyEquipment066.optionGrant(setup.left().getFirst().gear(), rank) != null
				|| AcademyEquipment066.itemGrant(setup.left().getFirst().gear(), rank) != null);
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill rank,
		AcademyKnowledge knowledge, BooleanSupplier cancelled) throws InterruptedException
	{
		final Player actor = scene.left().getFirst();
		final var gear = recipe.setup().left().getFirst().gear();
		final var grant = AcademyEquipment066.optionGrant(gear, rank);
		final var direct = grant == null ? AcademyEquipment066.itemGrant(gear, rank) : null;
		final var item = grant != null ? grant.item(actor) : direct == null ? null : direct.item(actor);
		if (scene.instanceId() <= 0 || !AcademyEffectTrace.privateOwner(actor) || item == null || actor.getKnownSkill(rank.getId()) != rank)
		{ throw new AcademyActors.Unsupported("EXACT_EQUIPPED_ESCAPE_GRANT"); }
		AcademyEquipment066.awaitItemSkill(actor, item, rank, cancelled);
		final var opponents = scene.right().isEmpty() ? scene.monsters() : scene.right();
		final var enemy = opponents.getFirst();
		final String context = AcademyTactics.componentKey(actor, actor, rank);
		if (context.isEmpty()) { throw new AcademyActors.Unsupported("EXACT_EQUIPPED_ESCAPE_CONTEXT"); }
		final var projected = PhantomLearnedEscape.equipmentTiming(actor, rank, knowledge);
		if (projected == null) { throw new AcademyActors.Unsupported("EXACT_EQUIPPED_ESCAPE_TIMING"); }
		final var opening = new AcademyCampaign.Opening(context, AcademyNativeEpisode.initialDigest(scene.left(), opponents, recipe.setup()),
			rank.getId(), -1, false, projected.estimate() != null);
		final long start = System.nanoTime();
		final long deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		AcademyImpact.Settlement contact = null;
		final long contactDeadline = Math.min(deadline, start + TimeUnit.SECONDS.toNanos(4));
		while (!actor.isAlikeDead() && System.nanoTime() < contactDeadline)
		{
			contact = AcademyNpcScenario068.basicAttack(actor, enemy, false, contactDeadline, cancelled);
			if (contact != null && contact.hp() + contact.cp() > 0) { break; }
			AcademyNpcScenario068.pause(cancelled);
		}
		if (contact == null || contact.hp() + contact.cp() <= 0)
		{ throw new AcademyActors.Unsupported("EXACT_EQUIPPED_ESCAPE_COMBAT"); }
		while ((actor.isAttackingOrCastingNow() || actor.isMoving()
			|| actor.getBowAttackEndTime() > GameTimeTaskManager.getInstance().getGameTicks()) && !actor.isAlikeDead()
			&& System.nanoTime() < deadline)
		{ AcademyNpcScenario068.pause(cancelled); }
		final var approved = rank.getTargetType() == TargetType.PARTY ? scene.left() : List.of(actor);
		final var identity = AcademyNpcScenario068.identity(actor, actor, actor);
		identity.put("nativeEscapeEquipment", (double) item.getId());
		identity.put("nativeEscapeOption", grant == null ? 0d : (double) grant.optionId());
		identity.put("nativeEscapeApproved", (double) approved.size());
		identity.put("nativeEscapeCombat", contact.hp() + contact.cp());
		identity.put("nativeEscapeAliveAtRequest", actor.isAlikeDead() ? 0d : 1d);
		identity.put("nativeEscapeForecastMillis", (double) projected.millis());
		if (projected.estimate() != null)
		{
			identity.put(AcademyAdaptivePlanner.consultedComponent(projected.estimate().feature(), projected.estimate().change()), 1d);
		}
		final int remaining = (int) TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
		if (projected.millis() >= remaining) { throw new AcademyActors.Unsupported("EXACT_EQUIPPED_ESCAPE_DEADLINE"); }
		final var attempt = PhantomLearnedEscape.startEquipment(actor, rank, approved, remaining,
			() -> !cancelled.getAsBoolean() && item.isEquipped());
		if (attempt == null)
		{
			if (cancelled.getAsBoolean()) { throw new InterruptedException("Academy equipped escape cancelled"); }
			identity.put("nativeEscapeNotStarted", 1d);
			final var refusal = new AcademyEffectTrace.Atom(actor.getObjectId(), actor.getNativeWorkOwner().epoch(), actor.getObjectId(),
				actor.getObjectId(), scene.instanceId(), rank.getId(), rank.getLevel(), -1, "INTRINSIC", "Cast", "ADMISSION", "ESCAPE_NOT_STARTED", 0, 1);
			return new AcademyCampaign.Result("MEASURED", List.of(), (int) scene.left().stream().filter(player -> !player.isAlikeDead()).count(),
				(int) opponents.stream().filter(opponent -> !opponent.isAlikeDead()).count(),
				TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), identity, opening, List.of(refusal), java.util.Map.of());
		}
		try
		{
			while (attempt.status() == PhantomLearnedEscape.Status.PENDING && System.nanoTime() < deadline)
			{ AcademyNpcScenario068.pause(cancelled); }
			final var receipt = attempt.receipt();
			if (receipt == null || receipt.skillId() != rank.getId() || receipt.level() != rank.getLevel()
				|| receipt.casterObjectId() != actor.getObjectId() || receipt.casterEpoch() != actor.getNativeWorkOwner().epoch()
				|| !scene.contains(enemy))
			{ throw new AcademyActors.Unsupported("EXACT_EQUIPPED_ESCAPE_RECEIPT"); }
			final var atoms = new ArrayList<AcademyEffectTrace.Atom>();
			final var recipients = new TreeMap<Integer, AcademyCampaign.Recipient>();
			int peaceful = 0;
			for (var arrival : receipt.arrivals())
			{
				final var target = approved.stream().filter(player -> player.getObjectId() == arrival.objectId()).findFirst().orElse(null);
				if (target == null || target.getNativeWorkOwner().epoch() != arrival.epoch() || arrival.before().instanceId() != scene.instanceId()
					|| arrival.after().instanceId() != 0 || target.getInstanceId() != 0 || target.isTeleporting() || !target.isSpawned())
				{ throw new AcademyActors.Unsupported("EXACT_EQUIPPED_ESCAPE_DESTINATION"); }
				atoms.add(new AcademyEffectTrace.Atom(actor.getObjectId(), receipt.casterEpoch(), actor.getObjectId(), target.getObjectId(),
					scene.instanceId(), rank.getId(), rank.getLevel(), 0, "GENERAL", "Escape", "INSTANT", "TOWN_ARRIVAL", 0, 1));
				if (target.isInsideZone(ZoneId.PEACE)) { peaceful++; }
				if (target != actor) { recipients.put(target.getObjectId(), AcademyCampaign.Recipient.SECONDARY_ALLY); }
			}
			atoms.add(new AcademyEffectTrace.Atom(actor.getObjectId(), receipt.casterEpoch(), actor.getObjectId(), actor.getObjectId(),
				scene.instanceId(), rank.getId(), rank.getLevel(), -1, "INTRINSIC", "Cast", "INSTANT", "ESCAPE_TIME_MS",
				0, receipt.nativeCastMillis()));
			if (receipt.status() == PhantomLearnedEscape.Status.ARRIVED)
			{
				atoms.add(new AcademyEffectTrace.Atom(actor.getObjectId(), receipt.casterEpoch(), actor.getObjectId(), actor.getObjectId(),
					scene.instanceId(), rank.getId(), rank.getLevel(), -1, "INTRINSIC", "Cast", "INSTANT", "ESCAPE_SETTLEMENT_MS", 0,
					TimeUnit.NANOSECONDS.toMillis(receipt.completedNanos() - receipt.startedNanos())));
			}
			for (var debit : new PhantomLearnedEscape.MpDebit[] { receipt.initialMp(), receipt.hitMp() })
			{
				if (debit != null && debit.before() != debit.after())
				{
					atoms.add(new AcademyEffectTrace.Atom(actor.getObjectId(), receipt.casterEpoch(), actor.getObjectId(), actor.getObjectId(),
						scene.instanceId(), rank.getId(), rank.getLevel(), -1, "INTRINSIC", "Cast", "DEBIT", "MP_COST",
						debit.before(), debit.after()));
				}
			}
			identity.put("nativeEscapeArrivals", (double) receipt.arrivals().size());
			identity.put("nativeEscapePeaceful", (double) peaceful);
			identity.put("nativeEscapeCastMillis", (double) receipt.nativeCastMillis());
			identity.put("nativeEscapeInterrupted", receipt.status() == PhantomLearnedEscape.Status.INTERRUPTED ? 1d : 0d);
			return new AcademyCampaign.Result("MEASURED", List.of(), (int) scene.left().stream().filter(player -> !player.isAlikeDead()).count(),
				(int) opponents.stream().filter(opponent -> !opponent.isAlikeDead()).count(),
				TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), identity, opening, atoms, recipients);
		}
		finally { attempt.cancel(); }
	}
}
