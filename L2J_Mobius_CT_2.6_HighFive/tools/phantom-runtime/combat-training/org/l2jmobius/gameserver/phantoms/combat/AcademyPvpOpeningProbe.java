package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyPvpAdmissionCheck.focus;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPvpAdmissionCheck.require;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPvpAdmissionCheck.row;

import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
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
		int leftSkill, int leftRank, int rightSkill, int rightRank) throws Exception
	{
		final String key = "2x3/FIT/0";
		final var block = controls.lines().filter(line -> line.startsWith("block\t2x3\tFIT\t0\t"))
			.map(line -> line.split("\t", -1)).toList();
		require(block.size() == 1, "unique FIT probe block");
		final String[] fields = block.getFirst();
		require(fields.length == 10 && fields[4].equals(fields[5]) && fields[6].equals(key + "/control-left") && fields[6].equals(fields[7])
			&& fields[8].equals(key + "/candidate-left") && fields[9].equals(key + "/candidate-right"), "FIT probe exact common control");
		final long seed = Long.parseLong(fields[4]);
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
				focus(left, right);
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
