package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.ai.AttackableAI;
import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

final class AcademySummonThreat068
{
	static final int SECONDS = 16;

	private AcademySummonThreat068() { }

	static boolean designated(AcademyCampaign.Recipe recipe, Skill rank)
	{
		final var cast = recipe.setup().npcCast();
		final var shots = recipe.setup().left().getFirst().beastShots();
		return rank != null && rank.getId() == AttackableAI.SEARCHING_MASTER && rank.getLevel() == 1 && rank.isPassive()
			&& cast.source() == 0 && cast.recipient() == 0 && cast.reflectWeapon() == null && !cast.absorbProbe()
			&& !cast.raidRecovery() && !cast.reinforcementDefense() && !cast.fieldSupport()
			&& !recipe.setup().encounter().equals("raid:stock") && shots != null && shots.mode() == AcademyScenarioSpec.Shot.NONE;
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Monster source, Skill rank,
		AcademyKnowledge knowledge, BooleanSupplier cancelled) throws InterruptedException
	{
		final var owner = scene.left().getFirst();
		final var companion = owner.getSummon();
		final boolean redirects = AttackableAI.searchingMaster(source, rank);
		if (!scene.contains(companion) || !AcademyTactics.legalLinkedRank(owner, companion, null))
		{ throw new AcademyActors.Unsupported("EXACT_SUMMON_THREAT_COMPANION"); }
		if (!scene.contains(source) || source.isRaid() || source.getMostHated() != null
			|| !source.isAutoAttackable(companion) || source.getId() != recipe.setup().npcs().getFirst().id()
			|| source.getLevel() != recipe.setup().npcs().getFirst().level()
			|| !redirects && (recipe.setup().npcs().size() != 1 || !recipe.setup().encounter().equals("ordinary")
				|| source.getTemplate().getSkills().containsKey(rank.getId()) || source.getKnownSkill(rank.getId()) != null))
		{ throw new AcademyActors.Unsupported("EXACT_SUMMON_THREAT_SOURCE"); }
		final String key = redirects ? AcademyTactics.opponentComponentKey(owner, source, owner, rank) : "";
		if (redirects && key.isEmpty()) { throw new AcademyActors.Unsupported("EXACT_SUMMON_THREAT_CONTEXT"); }
		final String initial = AcademyNativeEpisode.initialDigest(scene.left(), scene.monsters(), recipe.setup());
		final var opening = new AcademyCampaign.Opening(key, initial, rank.getId(), -1, false, false);
		final long start = System.nanoTime();
		final long deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		final var expected = redirects ? owner : companion;
		final var metrics = AcademyNpcScenario068.identity(source, owner, owner);
		PlayerNativeWork.run(owner, List.of(companion, source), "ACADEMY_SUMMON_THREAT", () ->
		{
			owner.setTarget(source);
			if (companion.canAttack(false)) { companion.doSummonAttack(source); }
		});
		final long contact = Math.min(deadline, start + TimeUnit.SECONDS.toNanos(7));
		while (System.nanoTime() < contact && !source.isAlikeDead())
		{
			AcademyNpcScenario068.pause(cancelled);
			final var credit = source.getAggroList().get(companion);
			if (credit == null || credit.getDamage() <= 0 || source.getHating(owner) > 0 || source.getMostHated() != companion
				|| !source.hasAI() || source.getAI().getIntention() != Intention.ATTACK || source.getAI().getAttackTarget() != expected) { continue; }
			metrics.put("summonThreatCompanionCredit", (double) credit.getDamage());
			metrics.put("summonThreatOwnerTarget", redirects ? 1d : 0d);
			metrics.put("summonThreatSupportDanger", PhantomTacticalDecision.supportDangerMillis(owner, List.of(source.getObjectId()),
				System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(25), knowledge).isPresent() ? 1d : 0d);
			break;
		}
		if (!metrics.containsKey("summonThreatOwnerTarget"))
		{
			final var credit = source.getAggroList().get(companion);
			metrics.put("summonThreatCompanionCredit", credit == null ? 0d : (double) credit.getDamage());
			metrics.put("summonThreatObservedTarget", source.hasAI() && source.getAI().getAttackTarget() != null
				? (double) source.getAI().getAttackTarget().getObjectId() : 0d);
			metrics.put("summonThreatCompanionId", (double) companion.getObjectId());
			metrics.put("summonThreatOwnerHate", (double) Math.max(0, source.getHating(owner)));
			return new AcademyCampaign.Result("NO_PROGRESS", List.of(), (int) scene.left().stream().filter(member -> !member.isAlikeDead()).count(),
				(int) scene.monsters().stream().filter(npc -> !npc.isAlikeDead()).count(),
				TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), metrics, opening);
		}
		final var atom = new AcademyEffectTrace.Atom(owner.getObjectId(), owner.getNativeWorkOwner().epoch(),
			source.getObjectId(), expected.getObjectId(), source.getInstanceId(), rank.getId(), rank.getLevel(), -1,
			"INTRINSIC", redirects ? "SearchingMaster" : "AttackableAI", "OBSERVE",
			redirects ? "OWNER_PRESSURE" : "COMPANION_PRESSURE", 0, 1);
		final var actions = new ArrayList<AcademyCampaign.Action>();
		if (redirects && scene.left().size() > 1)
		{
			// The normal party response sees the real target, while the pet keeps its own hate entry.
			AcademyRaidReinforcement068.respond(scene.left(), scene.monsters(), actions, java.util.Set.of(), start,
				Math.min(deadline, System.nanoTime() + TimeUnit.SECONDS.toNanos(6)), knowledge, cancelled);
		}
		return new AcademyCampaign.Result("MEASURED", actions, (int) scene.left().stream().filter(member -> !member.isAlikeDead()).count(),
			(int) scene.monsters().stream().filter(npc -> !npc.isAlikeDead()).count(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start),
			metrics, opening, List.of(atom), Map.of());
	}
}
