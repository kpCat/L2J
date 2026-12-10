package org.l2jmobius.gameserver.phantoms.combat;

import java.util.List;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.managers.InstanceManager;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.skill.AbnormalType;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** The Pailaka spear charges only through native critical hits, and spends the active slot on Storm. */
public final class AcademyPailakaSilenos068
{
	private static final String PREFIX = "pailaka-silenos:";
	public static final int TEMPLATE = 45;
	static final int MIN_LEVEL = 73, MAX_LEVEL = 77;
	static final int CRITICAL_UP = 8239, CHARGE = 5760, STORM = 8240;
	static final int SECONDS = 38;
	public static final List<Integer> WEAPONS = List.of(13052, 13053, 13054);
	static final List<Integer> OPPONENTS = List.of(18635, 18636, 18642, 18646, 18649, 18650);

	private AcademyPailakaSilenos068() { }

	static String encounter(int spear) { return PREFIX + spear; }

	public static int spear(String encounter)
	{
		if (encounter == null || !encounter.startsWith(PREFIX)) { return 0; }
		for (int spear : WEAPONS) { if (encounter.equals(encounter(spear))) { return spear; } }
		return 0;
	}

	static int stormRank(int spear) { return WEAPONS.indexOf(spear) + 1; }

	static boolean admits(List<AcademyScenarioSpec.Actor> allies, List<AcademyScenarioSpec.Npc> opponents)
	{
		return allies.size() == 1 && allies.getFirst().level() >= MIN_LEVEL && allies.getFirst().level() <= MAX_LEVEL
			&& !opponents.isEmpty() && opponents.stream().allMatch(npc -> OPPONENTS.contains(npc.id()));
	}

	private static int stage(Player actor)
	{
		final var info = actor.getEffectList().getBuffInfoByAbnormalType(AbnormalType.SEED_OF_CRITICAL);
		if (info == null || !info.isInUse() || info.getEffector() != actor) { return 0; }
		final Skill rank = info.getSkill();
		return rank.getId() == CRITICAL_UP ? 1 : rank.getId() == CHARGE && rank.getLevel() <= 7 ? rank.getAbnormalLevel() : 0;
	}

	static boolean preparedStorm(AcademyScenarioSpec setup, Player actor, Skill storm)
	{
		return setup != null && storm != null && storm.getId() == STORM && storm.getLevel() == stormRank(spear(setup.encounter()))
			&& stage(actor) >= 2 * storm.getLevel() + 2;
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill storm, int spear,
		AcademyKnowledge knowledge, BooleanSupplier cancelled) throws InterruptedException
	{
		final var owner = scene.left().getFirst();
		final var world = InstanceManager.getInstance().getPlayerWorld(owner);
		final var critical = SkillData.getInstance().getExactSkill(CRITICAL_UP, 1);
		if (world == null || world.getTemplateId() != TEMPLATE || world.getInstanceId() != scene.instanceId()
			|| owner.getActiveWeaponItem() == null || owner.getActiveWeaponItem().getId() != spear
			|| storm == null || storm.getId() != STORM || storm.getLevel() != stormRank(spear) || critical == null
			|| AcademyTactics.trainingSkill(owner, STORM) != storm || AcademyTactics.trainingSkill(owner, CRITICAL_UP) != critical
			|| stage(owner) != 0 || recipe.durationSeconds() < 10)
		{ throw new AcademyActors.Unsupported("EXACT_SILENOS_STOCK_SOURCE"); }
		final long start = System.nanoTime();
		final long deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		final long chargeDeadline = deadline - TimeUnit.SECONDS.toNanos(6);
		final double speedBefore = owner.getPAtkSpd();
		final boolean[] cast = { false };
		PlayerNativeWork.run(owner, "ACADEMY_SILENOS_CRITICAL_UP", () ->
		{
			owner.setTarget(owner);
			cast[0] = owner.useMagic(critical, false, false);
		});
		while (cast[0] && (stage(owner) == 0 || owner.isCastingNow()) && System.nanoTime() < chargeDeadline)
		{ AcademyNpcScenario068.pause(cancelled); }
		if (stage(owner) != 1 || storm.checkCondition(owner, owner, false, false))
		{ throw new AcademyActors.Unsupported("EXACT_SILENOS_UNCHARGED_THRESHOLD"); }
		final double baseSpeed = owner.getPAtkSpd();
		final int required = 2 * storm.getLevel() + 2;
		int landed = 0;
		double basicDamage = 0;
		while (stage(owner) < required && System.nanoTime() < chargeDeadline && !owner.isAlikeDead())
		{
			final var opponent = scene.monsters().stream().filter(npc -> !npc.isAlikeDead()).findFirst().orElse(null);
			if (opponent == null) { break; }
			if (!owner.isAttackDisabled())
			{
				final var hit = AcademyNpcScenario068.basicAttack(owner, opponent, false, chargeDeadline, cancelled);
				if (hit != null && hit.hp() > 0) { landed++; basicDamage += hit.hp(); }
			}
			AcademyNpcScenario068.pause(cancelled);
		}
		final int charged = stage(owner);
		if (charged < required || !storm.checkCondition(owner, owner, false, false) || landed == 0)
		{ throw new AcademyActors.Unsupported("EXACT_SILENOS_CHARGE_NOT_OBSERVED"); }
		final double chargedSpeed = owner.getPAtkSpd();
		final var probe = AcademyCampaignPlan.Job.schedule(recipe, recipe.seed(), 6, recipe.holdout(), false);
		final var result = AcademyScenario066.measure(scene, probe, storm, AcademyScenario066.Target.SELF, knowledge, cancelled);
		final var metrics = new TreeMap<String, Double>(result.metrics());
		metrics.put("nativeSilenosSpear", (double) spear);
		metrics.put("nativeSilenosStageBefore", (double) charged);
		metrics.put("nativeSilenosStageAfter", (double) stage(owner));
		metrics.put("nativeSilenosBuffSpeed", baseSpeed - speedBefore);
		metrics.put("nativeSilenosChargedSpeed", chargedSpeed - speedBefore);
		metrics.put("nativeSilenosHits", (double) landed);
		metrics.put("nativeSilenosBasicDamage", basicDamage);
		return new AcademyCampaign.Result(result.outcome(), result.actions(), result.leftSurvivors(), result.rightSurvivors(),
			TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), metrics, result.opening(), result.atoms(), result.recipients());
	}
}
