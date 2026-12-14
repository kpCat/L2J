package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.enums.npc.AISkillScope;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.actor.templates.NpcTemplate;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** Observes a timing-only stock cast selected by ordinary AI after a real player root. */
public final class AcademyQuietField068
{
	static final int REPTILIKON = 6411;
	static final int ROOT = 1201;
	private static final int BOOMI = 5793;
	static final int DISTANCE = 2;
	static final int SECONDS = 24;

	private AcademyQuietField068() { }

	public static boolean exercise(AcademyScenarioSpec setup)
	{
		return setup != null && setup.npcCast() != null && setup.npcCast().id() == REPTILIKON
			&& setup.npcCast().rank() == 1 && setup.npcCast().recipient() == -1;
	}

	static boolean rank(Skill marker)
	{
		return marker != null && (marker.getId() == REPTILIKON || marker.getId() == BOOMI) && marker.getLevel() == 1
			&& marker.getTargetType() == TargetType.SELF && marker.getHitTime() > 0
			&& AcademyMechanics.bindings(marker).stream().allMatch(binding -> binding.observation() == AcademyMechanics.Observation.NONE);
	}

	static boolean supplies(NpcTemplate source, Skill marker)
	{
		return rank(marker) && source != null && (marker.getId() == BOOMI
			? source.isFlying() && (source.getId() == AcademyGraciaCombat068.FIRST_ZOMBIE || source.getId() == AcademyGraciaCombat068.SECOND_ZOMBIE)
			: source.getId() == 22754 || source.getId() == 22757)
			&& source.getSkills().get(marker.getId()) == marker && source.getAISkills(AISkillScope.UNIVERSAL).contains(marker);
	}

	static Skill airMarker() { return SkillData.getInstance().getExactSkill(BOOMI, 1); }

	static AcademyCampaign.Result measureAir(AcademyActors scene, AcademyCampaign.Recipe recipe, Monster source,
		Skill root, double travel, AcademyKnowledge knowledge, BooleanSupplier cancelled) throws InterruptedException
	{
		final var actor = scene.left().getFirst();
		final Skill marker = airMarker();
		if (!AcademyGraciaCombat068.CONTROL.equals(recipe.setup().encounter()) || !actor.isFlying() || !source.isFlying()
			|| root.getId() != AcademyGraciaCombat068.SKY_CLUTCH || actor.getTransformSkill(root.getId()) != root)
		{ throw new AcademyActors.Unsupported("EXACT_AIR_QUIET_CAST_SOURCE"); }
		if (!supplied(scene, source, marker))
		{ throw new AcademyActors.Unsupported("EXACT_AIR_QUIET_CAST_APPROACH"); }
		return observe(scene, recipe, source, marker, root, travel, knowledge, cancelled);
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Monster source, Skill marker,
		AcademyKnowledge knowledge, BooleanSupplier cancelled) throws InterruptedException
	{
		final var actor = scene.left().getFirst();
		final var exact = recipe.setup().npcCast();
		final Skill root = AcademyTactics.trainingSkill(actor, ROOT);
		if (root == null || !admits(scene, source, marker)
			|| !recipe.setup().encounter().equals("ordinary") || exact.source() != 0 || exact.recipient() != -1
			|| exact.id() != marker.getId() || exact.rank() != marker.getLevel())
		{ throw new AcademyActors.Unsupported("EXACT_FIELD_QUIET_CAST_SOURCE"); }
		return observe(scene, recipe, source, marker, root, 0, knowledge, cancelled);
	}

	private static boolean admits(AcademyActors scene, Monster source, Skill marker)
	{
		final var actor = scene.left().getFirst();
		return supplied(scene, source, marker)
			&& source.calculateDistance2D(actor) < marker.getCastRange() + actor.getTemplate().getCollisionRadius();
	}

	private static boolean supplied(AcademyActors scene, Monster source, Skill marker)
	{
		return AcademyEffectTrace.privateOwner(scene.left().getFirst()) && supplies(source.getTemplate(), marker)
			&& source.getKnownSkill(marker.getId()) == marker && scene.contains(source);
	}

	private static AcademyCampaign.Result observe(AcademyActors scene, AcademyCampaign.Recipe recipe, Monster source,
		Skill marker, Skill root, double travel, AcademyKnowledge knowledge, BooleanSupplier cancelled) throws InterruptedException
	{
		final var actor = scene.left().getFirst();
		final long start = System.nanoTime(), deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		final String initial = AcademyNativeEpisode.initialDigest(scene.left(), scene.monsters(), recipe.setup());
		final var metrics = AcademyNpcScenario068.identity(source, actor, source);
		if (travel > 0) { metrics.put("nativeQuietNpcAirTravel", travel); }
		final var actions = new ArrayList<AcademyCampaign.Action>();
		source.disableCoreAI(true);
		final long rootDeadline = Math.min(deadline, start + TimeUnit.SECONDS.toNanos(16));
		final var rootAtoms = new ArrayList<AcademyEffectTrace.Atom>();
		final int[] issued = { 0 };
		try (var trace = travel > 0 ? AcademyEffectTrace.open(actor.getNativeWorkOwner(), actor, source, root,
			Set.of(actor, source), AcademyActions::arenaPath) : null)
		{
			while (!source.isRooted() && !source.isAlikeDead() && System.nanoTime() < rootDeadline)
			{
				if (!actor.isCastingNow() && !actor.isCastingSimultaneouslyNow() && !actor.isSkillDisabled(root))
				{
					PlayerNativeWork.run(actor, List.of(source), "ACADEMY_FIELD_QUIET_ROOT", () ->
					{
						actor.setTarget(source);
						if (actor.useMagic(root, false, false)) { issued[0]++; }
					});
				}
				AcademyNpcScenario068.pause(cancelled);
			}
			if (trace != null) { rootAtoms.addAll(trace.atoms()); }
		}
		final var applied = source.getEffectList().getBuffInfoBySkillId(root.getId());
		final long resists = rootAtoms.stream().filter(atom -> atom.operation().contains("RESIST")).count();
		if (travel > 0)
		{
			metrics.put("nativeQuietNpcRootStarts", (double) issued[0]);
			metrics.put("nativeQuietNpcRootResists", (double) resists);
			metrics.put("nativeQuietNpcRootDamage", rootAtoms.stream()
				.filter(atom -> atom.operation().equals("HP") && atom.after() < atom.before())
				.mapToDouble(atom -> atom.before() - atom.after()).sum());
		}
		if (!source.isRooted() || applied == null || applied.getEffector() != actor || applied.getSkill() != root)
		{
			if (travel == 0) { throw AcademyActors.Unsupported.beforeEvent("EXACT_FIELD_QUIET_CAST_ROOT_RESISTED"); }
			metrics.put("nativeQuietNpcRootTargetHp", source.getCurrentHp());
			metrics.put("nativeQuietNpcRange", source.calculateDistance3D(actor));
			return new AcademyCampaign.Result(resists > 0 ? "UNSUPPORTED_EXACT_AIR_ROOT_RESISTED" : "UNSUPPORTED_EXACT_AIR_ROOT_UNSETTLED",
				List.of(), 0, 0, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), metrics);
		}
		if (travel > 0)
		{
			PlayerNativeWork.run(source, List.of(actor), "ACADEMY_GRACIA_ROOTED_STOP", () -> source.stopMove(null));
			AcademyGraciaCombat068.moveNear(actor, source, cancelled);
		}
		// A low MP snapshot allows the AI to choose its free option while still checking native range and ROOT.
		PlayerNativeWork.run(source, List.of(actor), "ACADEMY_FIELD_QUIET_PRESSURE", () ->
		{
			source.setCurrentMp(marker.getId() == BOOMI ? 4 : 50);
			source.addDamageHate(actor, 0, 1);
			actor.setCurrentHp(actor.getMaxHp() * .32);
		});
		final List<Integer> threats = List.of(source.getObjectId());
		final int before = PhantomTacticalDecision.supportDangerMillis(actor, threats, deadline, knowledge).orElse(0);
		PlayerNativeWork.run(source, List.of(actor), "ACADEMY_FIELD_QUIET_AI", () ->
		{
			source.stopMove(null);
			source.disableCoreAI(false);
			source.getAI().setIntention(Intention.ATTACK, actor);
		});
		long window = 0;
		int pendingRank = 0;
		final long castDeadline = Math.min(deadline, System.nanoTime() + TimeUnit.SECONDS.toNanos(4));
		while (window <= 0 && System.nanoTime() < castDeadline && source.isRooted() && !actor.isAlikeDead())
		{
			final var task = source.observeNativeMagicUse(1).primary();
			if (task != null && task.skill() != null) { pendingRank = task.skill().getId(); }
			if (task != null && task.skill() == marker) { window = PhantomTacticalDecision.observedQuietNpcCastMillis(source); }
			if (window <= 0) { AcademyNpcScenario068.pause(cancelled); }
		}
		if (window <= 0)
		{
			metrics.put("nativeQuietNpcPendingRank", (double) pendingRank);
			metrics.put("nativeQuietNpcLastRank", source.getLastSkillCast() == null ? 0d : (double) source.getLastSkillCast().getId());
			metrics.put("nativeQuietNpcRange", source.calculateDistance2D(actor));
			metrics.put("nativeQuietNpcRooted", source.isRooted() ? 1d : 0d);
			metrics.put("nativeQuietNpcTarget", source.getMostHated() == actor ? 1d : 0d);
			metrics.put("nativeQuietNpcMp", source.getCurrentMp());
			return new AcademyCampaign.Result("UNSUPPORTED_EXACT_FIELD_QUIET_CAST_NOT_SELECTED", List.of(), 0, 0,
				TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), metrics);
		}
		metrics.put("nativeQuietNpcRootRank", (double) root.getLevel());
		metrics.put("nativeQuietNpcMp", source.getCurrentMp());
		metrics.put("nativeQuietNpcWindowMs", (double) window);
		metrics.put("nativeQuietNpcBeforeDangerMs", (double) before);
		metrics.put("nativeQuietNpcDuringDangerMs", (double) PhantomTacticalDecision.supportDangerMillis(actor, threats, deadline, knowledge).orElse(0));
		if (scene.left().size() > 1)
		{
			final var support = AcademyActions.recoverFromThreat(scene.left().get(1), actor, knowledge);
			if (support != null)
			{
				try (support)
				{
					final long supportDeadline = Math.min(deadline, System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(window));
					while (System.nanoTime() < supportDeadline)
					{
						final var receipt = support.poll();
						if (receipt != null)
						{
							if (receipt.verified())
							{
								metrics.put("nativeQuietNpcHealHp", receipt.amount());
								actions.add(AcademyCampaign.Action.from(receipt, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)));
							}
							break;
						}
						AcademyNpcScenario068.pause(cancelled);
					}
				}
			}
		}
		final var atom = new AcademyEffectTrace.Atom(actor.getObjectId(), actor.getNativeWorkOwner().epoch(), source.getObjectId(),
			source.getObjectId(), source.getInstanceId(), marker.getId(), marker.getLevel(), -1, "INTRINSIC", "AttackableAI",
			"OBSERVE", "NEXT_NATIVE_PHASE_MS", 0, window);
		return new AcademyCampaign.Result("MEASURED", actions, scene.left().size(), scene.monsters().size(),
			TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), metrics,
			new AcademyCampaign.Opening("", initial, marker.getId(), -1, false, false), List.of(atom), Map.of());
	}
}
