package org.l2jmobius.gameserver.phantoms.combat;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.model.effects.EffectType;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Compares the evaluator with stock target handlers on real, private native parties. */
public final class AcademyTargetModelChecks
{
	public static void main(String[] args)
	{
		int exit = 1;
		try
		{
			run(args);
			exit = 0;
		}
		catch (Exception | LinkageError | AssertionError failure) { failure.printStackTrace(System.err); }
		finally
		{
			ThreadPool.shutdown();
			System.exit(exit);
		}
	}

	private static void run(String[] args) throws Exception
	{
		if (args.length != 4 || !Boolean.getBoolean("phantom.academy.standalone"))
		{ throw new IllegalArgumentException("Usage: AcademyTargetModelChecks <owned run> <geo subdirectory> <engine SHA> <stock SHA>"); }
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final Path game = AcademyCampaign.plain(Path.of("."));
		final Path geo = AcademyCampaign.plain(Path.of(args[1]));
		if (!game.startsWith(root) || game.equals(root) || !geo.startsWith(root) || geo.equals(root)
			|| !AcademyKnowledge.enginePin().equals(args[2]) || !AcademyKnowledge.stockPin(game, true).equals(args[3]))
		{ throw new IllegalArgumentException("ACADEMY_072_TARGET_INPUT_PIN"); }
		System.setProperty("phantom.academy.root", root.toString());
		AcademyActors.bootstrap(game, geo);
		final var baseline = new AcademyActors.WorldBaseline();
		checkParty(2, false);
		checkParty(9, true);
		AcademyActors.requireIdle(baseline);
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkParty(int size, boolean pvp) throws Exception
	{
		final int[] classes = new int[size];
		Arrays.fill(classes, 88);
		classes[0] = 97;
		try (var scene = AcademyActors.open("coliseum", classes, pvp ? new int[] { 88, 88 } : new int[0],
			79, pvp ? 0 : 1, 1912L + size, "good", 0, 36, null, "ordinary", false))
		{
			final var caster = scene.left().getFirst();
			final var mate = scene.left().get(1);
			final var opponent = pvp ? scene.right().getFirst() : scene.monsters().getFirst();
			final var skills = AcademyTactics.trainingSkills(caster);
			final var heal = skills.stream().filter(skill -> skill.getTargetType() == TargetType.PARTY
				&& skill.getAffectRange() > 0 && skill.hasEffectType(EffectType.HEAL)).filter(skill -> !AcademyTargetModel.handler(skill).isEmpty())
				.findFirst().orElseThrow();
			final var single = skills.stream().filter(skill -> skill.getTargetType() == TargetType.ONE
				&& !AcademyTargetModel.handler(skill).isEmpty()).findFirst().orElseThrow();
			final var self = skills.stream().filter(skill -> skill.getTargetType() == TargetType.SELF
				&& !AcademyTargetModel.handler(skill).isEmpty()).findFirst().orElseThrow();
			for (var member : scene.left()) { member.setXYZ(caster.getX(), caster.getY(), caster.getZ()); }
			mate.setCurrentHp(mate.getMaxHp() * .4);
			final double beforeHp = mate.getCurrentHp();
			final var all = AcademyMechanisticModel.recipients(caster, mate, heal).orElseThrow();
			require(all.equals(heal.getTargetList(caster, false, mate)) && all.size() == size && all.containsAll(scene.left())
				&& !all.contains(opponent), "stock party enumeration");
			require(AcademyMechanisticModel.partyHeal(caster, mate, heal).orElseThrow() > 0
				&& mate.getCurrentHp() == beforeHp, "shared AI heal estimate");
			require(AcademyMechanisticModel.recipients(caster, opponent, single).orElseThrow().equals(single.getTargetList(caster, false, opponent))
				&& AcademyMechanisticModel.recipients(caster, null, single).isEmpty(), "single selection and refusal");
			require(AcademyMechanisticModel.recipients(caster, opponent, self).orElseThrow().equals(self.getTargetList(caster, false, opponent)),
				"self selection");

			mate.setXYZ(caster.getX() + heal.getAffectRange() + 50, caster.getY(), caster.getZ());
			final var outside = AcademyMechanisticModel.recipients(caster, mate, heal).orElseThrow();
			require(outside.equals(heal.getTargetList(caster, false, mate)) && outside.size() == size - 1 && !outside.contains(mate)
				&& AcademyMechanisticModel.partyHeal(caster, mate, heal).isEmpty(), "range boundary");
			System.out.printf(Locale.ROOT, "ACADEMY_072_TARGET_PARITY party=%d pvp=%s heal=%d:%d inRange=%d outRange=%d single=%d self=%d%n",
				size, pvp, heal.getId(), heal.getLevel(), all.size(), outside.size(), single.getId(), self.getId());
		}
	}

	private static void require(boolean condition, String description)
	{
		if (!condition) { throw new AssertionError(description); }
	}

	private AcademyTargetModelChecks() { }
}
