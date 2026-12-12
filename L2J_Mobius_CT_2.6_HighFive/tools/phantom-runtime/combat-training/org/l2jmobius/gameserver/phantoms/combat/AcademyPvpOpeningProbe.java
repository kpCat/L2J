package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyPvpAdmissionCheck.require;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPvpAdmissionCheck.row;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyNativeEpisode.focusPvp;

import java.io.IOException;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyKnowledge.Product;
import org.l2jmobius.gameserver.phantoms.combat.AcademyNativeEpisode.PvpArm;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions.LessonOpening;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions.OpeningReadiness;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions.Receipt;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** One fixed FIT block exercising native bilateral opening dispatch in private non-course scenes. */
final class AcademyPvpOpeningProbe
{
	private record Focal(Player actor, Player target, WeaponType weapon, int skill, int rank)
	{
		String admission() throws IOException
		{
			final var result = AcademyActions.inspectPvPOpening(actor, target, skill, rank);
			require(actor.getAttackType() == weapon && result.status() == OpeningReadiness.READY, "FIT probe admission " + result.status());
			return result.relation();
		}

		LessonOpening open(boolean alternative)
		{
			return AcademyActions.lessonOpening(actor, target, 0, 0, skill, rank, false,
				alternative ? skill : 0, AcademyKnowledge.empty());
		}
	}

	static String run(String controls, String fixture, Recipe recipe, int distance, WeaponType leftWeapon, WeaponType rightWeapon,
		int leftSkill, int leftRank, int rightSkill, int rightRank, boolean bout, Product product) throws Exception
	{
		final String key = "2x3/FIT/0";
		final var block = controls.lines().filter(line -> line.startsWith("block\t2x3\tFIT\t0\t"))
			.map(line -> line.split("\t", -1)).toList();
		require(block.size() == 1, "unique FIT probe block");
		final String[] fields = block.getFirst();
		require(fields.length == 10 && fields[4].equals(fields[5]) && fields[6].equals(key + "/control-left") && fields[6].equals(fields[7])
			&& fields[8].equals(key + "/candidate-left") && fields[9].equals(key + "/candidate-right"), "FIT probe exact common control");
		final long seed = Long.parseLong(fields[4]);
		if (bout)
		{
			final var scheduled = AcademyCampaignPlan.Job.schedule(recipe, seed, recipe.durationSeconds(), false, false);
			return bouts(fields, fixture, scheduled, distance, new PvpArm(leftWeapon, leftSkill, leftRank, false),
				new PvpArm(rightWeapon, rightSkill, rightRank, false), product);
		}
		final boolean leftFirst = Math.floorMod(seed, recipe.leftClasses().length + recipe.rightClasses().length) < recipe.leftClasses().length;
		final var idle = AcademyActors.idleBaseline();
		final var out = new StringBuilder();
		row(out, "scope", "FIT_OPENINGS_ONLY", "NO_COURSE_JOBS_OR_EVIDENCE_CREDIT");
		row(out, "fixture", key, fixture, seed);
		String initial = null;
		for (String arm : new String[] { fields[6], fields[8], fields[9], "REVERSED_CONTROL_CONTRAST" })
		{
			final boolean reversal = arm.equals("REVERSED_CONTROL_CONTRAST");
			try (var actors = AcademyActors.open(recipe, 0, distance, leftWeapon, "ordinary", false, null, false, null))
			{
				final var left = actors.left().getFirst();
				final var right = actors.right().getFirst();
				focusPvp(left, right);
				final String digest = AcademyNativeEpisode.initialDigest(actors.left(), actors.right(), recipe.setup());
				if (initial == null) { initial = digest; }
				require(initial.equals(digest), "matched FIT openings initial stock state");
				final var a = new Focal(left, right, leftWeapon, leftSkill, leftRank);
				final var b = new Focal(right, left, rightWeapon, rightSkill, rightRank);
				final String leftRelation = a.admission();
				final String rightRelation = b.admission();
				require(initial.equals(AcademyNativeEpisode.initialDigest(actors.left(), actors.right(), recipe.setup())),
					"stable FIT opening preflight");
				final boolean firstIsLeft = leftFirst != reversal;
				row(out, "attempt", arm, digest, firstIsLeft ? "LEFT" : "RIGHT");
				if (firstIsLeft)
				{
					observe(out, arm, a, fields[8].equals(arm), leftRelation, b, fields[9].equals(arm), rightRelation, "LEFT", recipe);
				}
				else
				{
					observe(out, arm, b, fields[9].equals(arm), rightRelation, a, fields[8].equals(arm), leftRelation, "RIGHT", recipe);
				}
			}
			AcademyActors.requireIdle(idle);
		}
		return out.toString();
	}

	private record SideScore(AcademyCampaign.Opening opening, double utility) { }
	private record Bout(SideScore left, SideScore right, long sceneMillis, long wallMillis) { }

	private static String bouts(String[] block, String fixture, Recipe recipe, int distance, PvpArm left, PvpArm right, Product product)
		throws Exception
	{
		require(fixture.equals(AcademyCampaignPlan.Job.fixturePin(recipe)), "bout fixture preserved");
		final var idle = AcademyActors.idleBaseline();
		final var out = new StringBuilder();
		row(out, "scope", product == Product.GROUP ? "FIT_BOUT_GROUP_DIAGNOSTIC" : "FIT_BOUT_CHOICE_DIAGNOSTIC",
			"GROUP_CONTINUATION_REQUIRED", "NO_COURSE_JOBS_OR_EVIDENCE_CREDIT");
		row(out, "fixture", "2x3/FIT/0", fixture, recipe.seed(), recipe.durationSeconds());
		final var control = bout(out, block[6], recipe, distance, left, right, product);
		final var leftCandidate = bout(out, block[8], recipe, distance, new PvpArm(left.weapon(), left.skill(), left.rank(), true), right, product);
		final var rightCandidate = bout(out, block[9], recipe, distance, left, new PvpArm(right.weapon(), right.skill(), right.rank(), true), product);
		final var rightControl = bout(out, "INDEPENDENT_CONTROL_FOR_RIGHT", recipe, distance, left, right, product);
		AcademyActors.requireIdle(idle);
		contrast(out, "LEFT", "SHARED", control.left(), leftCandidate.left());
		contrast(out, "RIGHT", "SHARED", control.right(), rightCandidate.right());
		contrast(out, "RIGHT", "SEPARATE", rightControl.right(), rightCandidate.right());
		final long sharedScene = control.sceneMillis() + leftCandidate.sceneMillis() + rightCandidate.sceneMillis();
		final long sharedWall = control.wallMillis() + leftCandidate.wallMillis() + rightCandidate.wallMillis();
		row(out, "work", "SHARED", 3, sharedScene, sharedWall);
		row(out, "work", "SEPARATE", 4, sharedScene + rightControl.sceneMillis(), sharedWall + rightControl.wallMillis());
		return out.toString();
	}

	private static Bout bout(StringBuilder out, String arm, Recipe recipe, int distance, PvpArm left, PvpArm right, Product product)
		throws Exception
	{
		final var idle = AcademyActors.idleBaseline();
		final long start = System.nanoTime();
		final AcademyNativeEpisode.BilateralResult result;
		try (var actors = AcademyActors.open(recipe, 0, distance, left.weapon(), "ordinary", false, null, false, null))
		{
			result = AcademyNativeEpisode.fightBilateral(actors, recipe, left, right, product, Thread.currentThread()::isInterrupted);
		}
		catch (AcademyActors.Unsupported refusal)
		{
			if (refusal.getSuppressed().length != 0) { throw refusal; }
			AcademyActors.requireIdle(idle);
			final long wall = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
			row(out, "boutRefused", arm, refusal.getMessage(), wall);
			final var unknown = new SideScore(null, Double.NaN);
			return new Bout(unknown, unknown, 0, wall);
		}
		AcademyActors.requireIdle(idle);
		final long wall = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
		final var physical = result.physical();
		final long leftReceipts = physical.actions().stream().filter(AcademyCampaign.Action::learningSide).count();
		row(out, "bout", arm, result.leftFirst() ? "LEFT" : "RIGHT", physical.outcome(), result.rightOutcome(),
			physical.leftSurvivors(), physical.rightSurvivors(), leftReceipts, physical.actions().size() - leftReceipts,
			physical.elapsedMillis(), wall);
		final var leftScore = score(out, arm, "LEFT", left, physical.outcome(), physical.opening(), physical.metrics(), physical,
			product, recipe.leftClasses().length, physical.leftSurvivors());
		final var rightScore = score(out, arm, "RIGHT", right, result.rightOutcome(), result.rightOpening(), result.rightScoreInputs(), physical,
			product, recipe.rightClasses().length, physical.rightSurvivors());
		require(product == Product.GROUP || Double.isNaN(leftScore.utility()) || leftScore.utility() == AcademyObjectivePlan.score(physical, false),
			"left side and legacy score equivalence");
		return new Bout(leftScore, rightScore, physical.elapsedMillis(), wall);
	}

	private static SideScore score(StringBuilder out, String arm, String side, PvpArm requested, String outcome, AcademyCampaign.Opening opening,
		Map<String, Double> metrics, AcademyCampaign.Result physical, Product product, int teamSize, int survivors) throws IOException
	{
		String refusal = AcademyAdaptivePlanner.openingArmRefusal(product, requested.action(), outcome, opening);
		if (refusal.isEmpty() && product == Product.GROUP
			&& !groupTrace(out, arm, side, requested, opening, metrics, physical))
		{ refusal = "INCOMPLETE_TRAJECTORY"; }
		if (!refusal.isEmpty())
		{
			row(out, "scoreRefused", arm, side, refusal);
			return new SideScore(opening, Double.NaN);
		}
		final var action = physical.actions().get(opening.receiptIndex());
		require(action.learningSide() == side.equals("LEFT") && action.skillId() == requested.action() && action.ownerId() == action.actorId()
			&& action.ownerEpoch() > 0 && !action.academyApplied(), "score opening identity " + side);
		final double utility = product == Product.GROUP ? AcademyAdaptivePlanner.trajectoryUtility(outcome, survivors, teamSize, metrics)
			: AcademyObjectivePlan.score(outcome, physical.elapsedMillis(), metrics, action, false);
		row(out, "score", arm, side, opening.initial(), PhantomCombatScenarioGenerator.digest(opening.relation()), opening.receiptIndex(),
			action.actorId(), action.targetId(), action.ownerEpoch(), requested.action(), requested.actionRank(), action.reason(),
			action.elapsedMillis(), action.effective(), metrics.get("lessonOpeningNeed"), metrics.get("lessonHorizonMs"),
			metrics.get("leftVitalityFraction"), metrics.get("rightVitalityFraction"), metrics.get("lessonRemainingMp"),
			metrics.get("shotsConsumed"), metrics.get("ammoConsumed"), metrics.get("potionsConsumed"), metrics.get("materialsConsumed"), utility);
		return new SideScore(opening, utility);
	}

	private static boolean groupTrace(StringBuilder out, String arm, String side, PvpArm requested, AcademyCampaign.Opening opening,
		Map<String, Double> metrics, AcademyCampaign.Result physical) throws IOException
	{
		final boolean left = side.equals("LEFT");
		final var actions = physical.actions();
		if (!AcademyAdaptivePlanner.trajectory(Product.GROUP, false, 0, requested.skill(), opening, actions, metrics, left))
		{
			row(out, "groupRefused", arm, side, metrics.containsKey("trajectoryOpeningWithoutEffect") ? "OPENING_NO_EFFECT"
				: metrics.containsKey("trajectoryFollowupRefused") ? "FOLLOWUP_REFUSED" : "MISSING_OR_INCOMPATIBLE_FOLLOWUP");
			return false;
		}
		require(!AcademyAdaptivePlanner.trajectory(Product.GROUP, false, 0, requested.skill(), opening, actions, metrics, !left)
			&& !AcademyAdaptivePlanner.trajectory(Product.GROUP, false, 0, requested.skill(), opening, actions, Map.of(), left),
			"GROUP cross-side and missing continuation counterexamples");
		final int receipt = metrics.get("trajectoryReceipt").intValue();
		final var follow = actions.get(receipt);
		row(out, "group", arm, side, opening.receiptIndex(), receipt, follow.actorId(), follow.targetId(), follow.ownerEpoch(),
			follow.skillId(), metrics.get("trajectoryRank").intValue(), follow.mechanic(), follow.reason(), follow.effective(), follow.mpSpent());
		return true;
	}

	private static void contrast(StringBuilder out, String side, String design, SideScore control, SideScore candidate)
	{
		if (!Double.isFinite(control.utility()) || !Double.isFinite(candidate.utility())
			|| !control.opening().relation().equals(candidate.opening().relation()) || !control.opening().initial().equals(candidate.opening().initial()))
		{
			row(out, "contrastRefused", side, design, "UNMATCHED_OR_UNSETTLED_PAIR");
			return;
		}
		row(out, "contrast", side, design, control.utility(), candidate.utility(), candidate.utility() - control.utility());
	}

	private static void observe(StringBuilder out, String arm, Focal first, boolean changeFirst, String firstRelation,
		Focal second, boolean changeSecond, String secondRelation, String side, Recipe recipe) throws Exception
	{
		final long start = System.nanoTime();
		final var a = first.open(changeFirst);
		try (var firstHandle = a.pending())
		{
			final var b = second.open(changeSecond);
			try (var secondHandle = b.pending())
			{
				Receipt one = null, two = null;
				final long window = TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
				while (System.nanoTime() - start < window)
				{
					if (one == null && firstHandle != null) { one = firstHandle.poll(); }
					if (two == null && secondHandle != null) { two = secondHandle.poll(); }
					if ((one != null || firstHandle == null) && (two != null || secondHandle == null)) { break; }
					Thread.sleep(20);
				}
				final long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
				record(out, arm, side, first, changeFirst, firstRelation, a, one, millis);
				record(out, arm, side.equals("LEFT") ? "RIGHT" : "LEFT", second, changeSecond, secondRelation, b, two, millis);
			}
		}
	}

	private static void record(StringBuilder out, String arm, String side, Focal focal, boolean alternative, String relation,
		LessonOpening opened, Receipt receipt, long elapsedMillis) throws IOException
	{
		final int skill = alternative ? focal.skill() : 0;
		final int rank = alternative ? focal.rank() : 0;
		if (opened.pending() == null)
		{
			row(out, "refused", arm, side, skill, rank, opened.refusal());
			return;
		}
		require(opened.skillId() == skill && opened.pending().skillRank() == rank && Objects.equals(opened.relation(), relation)
			&& !opened.compared() && !opened.effectConsulted(), "forced FIT opening binding");
		if (receipt == null || !receipt.verified())
		{
			row(out, "unconfirmed", arm, side, skill, rank, receipt == null ? "WINDOW_END" : receipt.reason());
			return;
		}
		require(receipt.actorId() == focal.actor().getObjectId() && receipt.ownerId() == receipt.actorId()
			&& receipt.targetId() == focal.target().getObjectId() && receipt.skillId() == skill
			&& receipt.ownerEpoch() == focal.actor().getNativeWorkOwner().epoch() && !receipt.academyApplied(), "native FIT receipt identity");
		final var action = AcademyCampaign.Action.from(receipt, elapsedMillis, side.equals("LEFT"));
		row(out, "observed", arm, side, skill, rank, action.actorId(), action.targetId(), action.ownerEpoch(),
			PhantomCombatScenarioGenerator.digest(relation), action.reason(), action.effective(), action.hp(), action.cp(), action.mpSpent());
	}

	private AcademyPvpOpeningProbe() { }
}
