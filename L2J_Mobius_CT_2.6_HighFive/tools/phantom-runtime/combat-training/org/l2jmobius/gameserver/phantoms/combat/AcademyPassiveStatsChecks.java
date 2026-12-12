package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.config.custom.SkillEquipmentFreedomConfig;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.conditions.ConditionGameTime;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Native stat reads on actual stock acquisitions. This route creates no encounter and executes no attacks. */
public final class AcademyPassiveStatsChecks
{
	private record Sample(PlayerClass profession, int level) { }
	private record Timing(int ranks, int changed, long modelNanos, long nativeNanos) { }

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
		final boolean fixtures = args.length == 9 && args[3].equals("--fixtures");
		final boolean ordered = args.length >= 8 && args.length <= 48 && args[3].equals("--ordered");
		final boolean lighting = args.length == 8 && args[3].equals("--lighting");
		require((args.length == 3 || fixtures || ordered || lighting) && Boolean.getBoolean("phantom.academy.standalone"),
			"expected <owned run> <engine SHA> <stock SHA> [--fixtures|--ordered|--lighting <programme> <index SHA> <drivers...>]");
		final Path owned = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final Path stock = AcademyCampaign.plain(Path.of("."));
		require(stock.startsWith(owned) && !stock.equals(owned) && AcademyKnowledge.enginePin().equals(args[1])
			&& AcademyKnowledge.stockPin(stock, true).equals(args[2]), "isolated actor pins");
		AcademyCampaign.loadCatalogueStock(stock, true);
		if (lighting)
		{
			checkLighting(Path.of(args[4]), args[5], Set.of(args[6], args[7]));
			StockCombatTrainingCapture.requireDatabaseFree();
			return;
		}
		if (ordered)
		{
			checkOrdering(Path.of(args[4]), args[5], Set.of(Arrays.copyOfRange(args, 6, args.length)));
			StockCombatTrainingCapture.requireDatabaseFree();
			return;
		}
		if (fixtures)
		{
			checkFixtures(Path.of(args[4]), args[5], Set.of(Arrays.copyOfRange(args, 6, 9)));
			StockCombatTrainingCapture.requireDatabaseFree();
			return;
		}
		final var unique = new TreeSet<String>();
		int frames = 0, contrast = 0;
		long modelNanos = 0, nativeNanos = 0;
		for (var sample : java.util.List.of(new Sample(PlayerClass.GLADIATOR, 55), new Sample(PlayerClass.GLADIATOR, 72),
			new Sample(PlayerClass.BISHOP, 72)))
		{
			final var timing = StockCombatTrainingCapture.auditBook058(sample.profession().getId(), sample.level(), actor -> check(actor, unique));
			frames += timing.ranks();
			contrast += timing.changed();
			modelNanos += timing.modelNanos();
			nativeNanos += timing.nativeNanos();
			System.out.printf(Locale.ROOT, "ACADEMY_072_PASSIVE_ACTOR class=%s level=%d ranks=%d changed=%d%n",
				sample.profession(), sample.level(), timing.ranks(), timing.changed());
		}
		require(contrast >= 3 && unique.size() >= 3, "stock contrast diversity");
		checkWeaponMastery();
		StockCombatTrainingCapture.requireDatabaseFree();
		System.out.printf(Locale.ROOT, "ACADEMY_072_PASSIVE_STAT_PARITY frames=%d effectFrames=%d uniqueRanks=%d modelNs=%d directStockNs=%d nativeCombatJobs=0 verifiedRows=0%n",
			frames, contrast, unique.size(), modelNanos, nativeNanos);
	}

	private static void checkWeaponMastery() throws Exception
	{
		require(!SkillEquipmentFreedomConfig.isEnabled(), "stock equipment condition mode");
		final var sword = PhantomCombatStockLoadout.describe((Weapon) ItemData.getInstance().getTemplate(1), 0);
		final var bow = PhantomCombatStockLoadout.variants(0).stream()
			.filter(variant -> variant.family() == WeaponType.BOW && variant.modeled()).findFirst().orElseThrow();
		final double swordDelta = bowMasteryDelta(sword);
		final double bowDelta = bowMasteryDelta(bow);
		require(swordDelta == 0 && bowDelta > 0, "bow mastery applies only with a bow");
		System.out.printf(Locale.ROOT, "ACADEMY_072_PASSIVE_WEAPON_MASTERY swordDelta=%.6f bowDelta=%.6f nativeCombatJobs=0%n",
			swordDelta, bowDelta);
	}

	private static double bowMasteryDelta(PhantomCombatStockLoadout.Variant weapon) throws Exception
	{
		return StockCombatTrainingCapture.audit057(PlayerClass.HAWKEYE.getId(), 72, weapon, 20048, 100, 0, 0, (actor, unused) ->
		{
			final var rank = actor.getKnownSkill(208);
			require(AcademyPassiveStats.stockDefinition(rank), "stock bow mastery acquired");
			final var model = AcademyPassiveStats.onDetachedActor(actor, rank).orElseThrow();
			require(model.equals(directStock(actor, rank)), "gear-specific stock contrast");
			return model.with().get("P_ATK") - model.without().get("P_ATK");
		});
	}

	private static void checkFixtures(Path programme, String index, Set<String> ids) throws IOException
	{
		final var fingerprints = new TreeSet<String>();
		final var ranks = new TreeSet<String>();
		final var levels = new TreeSet<Integer>();
		final var baseline = AcademyProgram070.visitDriverRecipes(programme, o -> ids.contains(o.id()), (objective, recipe) ->
		{
			if (recipe == null) { return; }
			final var rank = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
			final var first = AcademyPassiveStats.onFixture(objective, recipe, rank);
			final var second = AcademyPassiveStats.onFixture(objective, recipe, rank);
			require(first.equals(second) && first.disposition().equals("COMPUTED_PRE_SPAWN") && first.equipment().matches("[a-f0-9]{64}")
				&& first.weapon() > 0 && !first.contrast().with().equals(first.contrast().without()), "exact recipe repeat " + objective.id());
			fingerprints.add(first.equipment());
			ranks.add(objective.first() + ":" + objective.firstRank());
			levels.add(recipe.level());
			System.out.printf("ACADEMY_072_PASSIVE_FIXTURE driver=%s gear=%s weapon=%d%n", objective.id(), first.equipment(), first.weapon());
		});
		require(baseline.index().equals(index) && fingerprints.size() == ids.size() && ranks.size() >= 2 && levels.size() >= 2,
			"pinned and distinct recipe states");
	}

	private static Timing check(Player actor, Set<String> unique) throws IOException
	{
		final var ranks = actor.getAllSkills().stream().filter(AcademyPassiveStats::stockDefinition)
			.sorted(Comparator.comparingInt(Skill::getId)).toList();
		final var active = actor.getAllSkills().stream().filter(Skill::isActive).findFirst().orElseThrow();
		require(AcademyPassiveStats.onDetachedActor(actor, active).isEmpty(), "active action is not a stat passive");
		final double hp = actor.getCurrentHp(), mp = actor.getCurrentMp(), cp = actor.getCurrentCp();
		int changed = 0;
		long modelNanos = 0, nativeNanos = 0;
		for (Skill rank : ranks)
		{
			final long modelStart = System.nanoTime();
			final var model = AcademyPassiveStats.onDetachedActor(actor, rank).orElseThrow();
			modelNanos += System.nanoTime() - modelStart;
			require(actor.getKnownSkill(rank.getId()) == rank && actor.getCurrentHp() == hp && actor.getCurrentMp() == mp
				&& actor.getCurrentCp() == cp && AcademyScenario066.optionStats(actor).equals(model.with()), "model scope restored the actor");
			final long controlStart = System.nanoTime();
			final var direct = directStock(actor, rank);
			nativeNanos += System.nanoTime() - controlStart;
			require(model.equals(direct), "stock read differs for " + rank.getId() + ":" + rank.getLevel());
			if (!model.with().equals(model.without()))
			{
				changed++;
				unique.add(rank.getId() + ":" + rank.getLevel());
			}
		}
		return new Timing(ranks.size(), changed, modelNanos, nativeNanos);
	}

	private static void checkLighting(Path programme, String index, Set<String> ids) throws IOException
	{
		final var skills = new TreeSet<Integer>();
		final var baseline = AcademyProgram070.visitDriverRecipes(programme, o -> ids.contains(o.id()), (objective, recipe) ->
		{
			if (recipe == null) { return; }
			require(AcademyFactorizedPlan.passiveFixture(objective, recipe), "exact lighting fixture");
			final var rank = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
			final var day = lightingContrast(objective, recipe, rank, false);
			final var night = lightingContrast(objective, recipe, rank, true);
			final String accuracy = "ACCURACY_COMBAT";
			final double baseShift = night.without().get(accuracy) - day.without().get(accuracy);
			final double dayDelta = day.with().get(accuracy) - day.without().get(accuracy);
			final double nightDelta = night.with().get(accuracy) - night.without().get(accuracy);
			require(rank.getId() == 294 ? baseShift == 0 && dayDelta == 0 && nightDelta == 3
				: baseShift == 3 && dayDelta == nightDelta, "stock day/night accuracy " + objective.id());
			skills.add(rank.getId());
			System.out.printf(Locale.ROOT, "ACADEMY_072_PASSIVE_LIGHT driver=%s baseShift=%.1f dayDelta=%.1f nightDelta=%.1f%n",
				objective.id(), baseShift, dayDelta, nightDelta);
		});
		require(baseline.index().equals(index) && skills.equals(Set.of(141, 294)), "pinned lighting sample");
		System.out.println("ACADEMY_072_PASSIVE_LIGHT_PARITY cases=2 stockReads=4 nativeCombatJobs=0 verifiedRows=0");
	}

	private static AcademyPassiveStats.Contrast lightingContrast(AcademyObjectivePlan.Objective objective, AcademyCampaign.Recipe recipe,
		Skill rank, boolean night) throws IOException
	{
		final var result = AcademyPassiveStats.onFixture(objective, recipe, rank, night);
		require(result.disposition().equals("COMPUTED_PRE_SPAWN"), "computed lighting result");
		try
		{
			final var reference = ConditionGameTime.withStockCaptureNight(night, () ->
				AcademyActors.readDetachedOrdinaryOwner(recipe, objective.distance(), objective.weaponFamily(), actor -> directStock(actor, rank)));
			require(result.contrast().equals(reference), "native day/night stat contrast " + objective.id());
		}
		catch (Exception failure) { throw new IOException("ACADEMY_PASSIVE_LIGHT " + objective.id(), failure); }
		return result.contrast();
	}

	private static void checkOrdering(Path programme, String index, Set<String> ids) throws IOException
	{
		final var observed = new TreeSet<String>();
		final var unstable = new TreeSet<String>();
		final long[] timings = new long[2];
		final var baseline = AcademyProgram070.visitDriverRecipes(programme, o -> ids.contains(o.id()), (objective, recipe) ->
		{
			if (recipe == null) { return; }
			require(AcademyFactorizedPlan.passiveFixture(objective, recipe), "ordinary exact fixture");
			final var rank = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
			try
			{
				AcademyActors.readDetachedOrdinaryOwner(recipe, objective.distance(), objective.weaponFamily(), actor ->
				{
					final double hp = actor.getCurrentHp(), mp = actor.getCurrentMp(), cp = actor.getCurrentCp();
					final String gear = AcademyMechanics.equipmentFingerprint(actor);
					final var before = AcademyScenario066.optionStats(actor);
					final long modelStart = System.nanoTime();
					final var predicted = AcademyPassiveStats.onDetachedActor(actor, rank).orElseThrow();
					timings[0] += System.nanoTime() - modelStart;
					require(actor.getKnownSkill(rank.getId()) == rank && actor.getCurrentHp() == hp && actor.getCurrentMp() == mp
						&& actor.getCurrentCp() == cp && gear.equals(AcademyMechanics.equipmentFingerprint(actor))
						&& before.equals(AcademyScenario066.optionStats(actor)), "read-only calculator contrast");
					final long nativeStart = System.nanoTime();
					final var nativeRead = directStock(actor, rank);
					timings[1] += System.nanoTime() - nativeStart;
					require(predicted.equals(nativeRead), "stat pairs against native removal " + objective.id());
					final var after = AcademyScenario066.optionStats(actor);
					for (var entry : before.entrySet())
					{
						if (!entry.getValue().equals(after.get(entry.getKey())))
						{
							unstable.add(objective.id());
							System.out.printf("ACADEMY_072_PASSIVE_REINSTALL_DRIFT driver=%s stat=%s initial=%s restored=%s%n",
								objective.id(), entry.getKey(), Double.toHexString(entry.getValue()), Double.toHexString(after.get(entry.getKey())));
						}
					}
					return null;
				});
			}
			catch (Exception failure) { throw new IOException("ACADEMY_PASSIVE_ORDERING " + objective.id(), failure); }
			observed.add(objective.id());
		});
		require(baseline.index().equals(index) && observed.equals(ids) && !unstable.isEmpty(), "pinned observed ordering contrast");
		System.out.printf("ACADEMY_072_PASSIVE_ORDERED compared=%d oldReinstallDrift=%d modelNs=%d directStockNs=%d nativeCombatJobs=0 verifiedRows=0%n",
			observed.size(), unstable.size(), timings[0], timings[1]);
	}

	static AcademyPassiveStats.Contrast directStock(Player actor, Skill rank)
	{
		final var without = new java.util.TreeMap<String, Double>();
		final Map<String, Double> with = AcademyScenario066.optionStats(actor);
		PlayerNativeWork.run(actor, "ACADEMY_PASSIVE_PARITY_REFERENCE", () ->
		{
			final double hp = actor.getCurrentHp(), mp = actor.getCurrentMp(), cp = actor.getCurrentCp();
			actor.removeSkill(rank, false, true);
			try { without.putAll(AcademyScenario066.optionStats(actor)); }
			finally
			{
				actor.addSkill(rank, false);
				actor.setCurrentHpMp(hp, mp);
				actor.setCurrentCp(cp);
			}
		});
		return new AcademyPassiveStats.Contrast(without, with);
	}

	private static void require(boolean condition, String message) throws IOException
	{
		if (!condition) { throw new IOException("ACADEMY_PASSIVE_CHECK " + message); }
	}

	private AcademyPassiveStatsChecks() { }
}
