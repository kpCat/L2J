package org.l2jmobius.gameserver.phantoms.combat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.item.type.WeaponType;

/** Pins the arithmetic subsequently exercised by the DB-free native controls. */
public final class PhantomDirectCombat057Checks
{
	public record Charge(DirectShot mode, int item, int cost, long uses, boolean auto, boolean prepared) { }
	public record Opening(int ordinal, int classId, int level, int weapon, int npc, int distance, int ammo, int ammoCount,
		boolean prepares, Charge physical, Charge magic, int preferred) { }

	public static void main(String[] args)
	{
		check(PhantomDirectCombat057.damageAfterDistance(WeaponType.BOW, true, 14.99, 350.5) == 12,
			"Bow distance must scale the already truncated native hit");
		check(PhantomDirectCombat057.damageAfterDistance(WeaponType.BOW, false, 14.99, 350.5) == 14,
			"Distance option off");
		check(PhantomDirectCombat057.damageAfterDistance(WeaponType.CROSSBOW, true, 14.99, 350.5) == 14,
			"Crossbow does not use the bow multiplier");
		System.out.println("DIRECT_057_RANGED_ROUNDING_OK");
	}

	public static boolean basicReady(Player actor, Monster target)
	{
		return PhantomPaidCombatProjection.ready(actor, target, 0, true, true);
	}

	public static double rangedMp(Player actor)
	{
		return PhantomDirectCombat057.rangedMp(actor, actor.getActiveWeaponItem());
	}

	public static void stockRanged(PhantomCombatScenarioGenerator generator, Player actor, Monster target, int ammunition, int count)
	{
		final var scalar = PhantomCombatScalarTraining.projectDirect057(generator, actor, target, deadline());
		final var facts = PhantomPaidCombatProjection.mechanical(actor, target, scalar, deadline(), true, true);
		final var action = facts.actions().get(0);
		check(action != null && scalar.basic().ammunitionItem() == ammunition && scalar.basic().ammunition() == count
			&& action.damage().get(DirectShot.SS).normal() > action.damage().get(DirectShot.NONE).normal(), "exact paid ranged capture missing");
	}

	public static void stockMagic(PhantomCombatScenarioGenerator generator, Player actor, Monster target, int id, DirectShot shot)
	{
		final var scalar = PhantomCombatScalarTraining.projectDirect057(generator, actor, target, deadline());
		final var facts = PhantomPaidCombatProjection.mechanical(actor, target, scalar, deadline(), true, true);
		final var action = facts.actions().get(id);
		check(!facts.actions().containsKey(0) && "BASIC_OUTSIDE_RANGE".equals(facts.actionGaps().get("0/0"))
			&& action != null && action.magic() && action.damage().get(shot).cast() < action.damage().get(DirectShot.NONE).cast(),
			"exact paid magic capture outside basic range missing");
		if (facts.actions().size() == 1)
		{
			final var capture = PhantomPaidCombatProjection.captureLive(generator, actor, target, deadline(), true, true);
			check(capture.refusal() == PhantomPaidCombatProjection.Refusal.ONLY_ONE_LEGAL_ACTION,
				"one legal spell incorrectly treated as a choice");
		}
	}

	/** Installs only the validated index of an actual bounded runner. The live reader rejects fixture plans. */
	public static List<Opening> loadFixture(Path learned, String approved) throws Exception
	{
		final Path corpus = learned.toRealPath();
		check(Files.isRegularFile(corpus.getParent().resolve(".codex-owned.json")), "057 fixture ownership required");
		final var follow = new PhantomReserveCourse056.Follow(corpus, approved, true);
		final var publication = follow.poll(plan -> check(!plan.live(), "057 expects a bounded fixture plan"));
		check(publication != null, "057 fixture has no verified terminal");
		final var advisor = PhantomCombatExperience.active().nativeAdvisor().directSim();
		check(advisor.enabled() && advisor.current() == null, "057 expects a fresh fixture advisor");
		final var install = PhantomPaidSimAdvisor.class.getDeclaredMethod("install", PhantomShotSimIndex.class);
		install.setAccessible(true);
		install.invoke(advisor, publication.index());
		return publication.index().reserveRows().stream().filter(row -> row.key().bands().hp() == 1 && row.key().bands().mp() == 1).map(row ->
		{
			final var cell = publication.plan().cells().get(row.ordinal());
			final var key = row.key();
			final String[] context = cell.context().split("/");
			return new Opening(row.ordinal(), key.classId(), key.level(), key.weaponId(), key.npcId(), Integer.parseInt(context[0]),
				Integer.parseInt(context[1]), Integer.parseInt(context[2]), cell.prepares(), charge(cell.physical(), key.physicalItem(), key.physicalCost()),
				charge(cell.magic(), key.magicItem(), key.magicCost()), row.preferred().id());
		}).toList();
	}

	public static String fixtureStatus() { return PhantomCombatExperience.active().nativeAdvisor().directSim().status(); }

	public static long sameChoices()
	{
		final var counter = java.util.regex.Pattern.compile("\"SAME_CHOICE\":([0-9]+)").matcher(fixtureStatus());
		check(counter.find(), "057 same-choice counter missing");
		return Long.parseLong(counter.group(1));
	}

	public static boolean exactFixtureOpening(Opening opening, Player player, Monster target)
	{
		final var generation = PhantomCombatExperience.active().nativeAdvisor().directSim().current();
		if (generation == null) { return false; }
		final var projected = PhantomPaidCombatProjection.captureLive(generation.generator(), player, target, deadline(), true, true).context();
		if (projected == null) { return false; }
		final var row = generation.index().lookup(projected.key(), projected.actions()).row();
		return row != null && row.ordinal() == opening.ordinal() && row.preferred().id() == opening.preferred();
	}

	private static Charge charge(String encoded, int item, int cost)
	{
		final String[] fields = encoded.split("/");
		return new Charge(DirectShot.valueOf(fields[0]), item, cost, Long.parseLong(fields[1]), Boolean.parseBoolean(fields[2]), Boolean.parseBoolean(fields[3]));
	}

	private static long deadline() { return System.nanoTime() + TimeUnit.SECONDS.toNanos(1); }

	private static void check(boolean condition, String message)
	{
		if (!condition) { throw new AssertionError(message); }
	}
}
