package org.l2jmobius.gameserver.phantoms.combat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.item.enums.ShotType;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.model.stats.Stat;
import org.l2jmobius.gameserver.model.stats.functions.AbstractFunction;
import org.l2jmobius.gameserver.model.stats.functions.FuncAdd;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;
import org.l2jmobius.gameserver.util.LocationUtil;

/** Samples the actual PhysicalDamage gate and native formula on private stock actors. */
public final class AcademyPhysicalDamageLawChecks
{
	public static void main(String[] args)
	{
		if (args.length == 1 && args[0].equals("--numeric-zero-frame"))
		{
			final var forecast = new AcademyImpactNumericForecast072.Forecast(AcademyImpactNumericForecast072.Model.MAGICAL, 0, 10,
				List.of(new AcademyImpactNumericForecast072.Cut(0, .25), new AcademyImpactNumericForecast072.Cut(10, 1),
					new AcademyImpactNumericForecast072.Cut(10, 1)), java.util.Set.of(0, 10));
			final String prefix = AcademyImpactNumericForecast072.METRIC;
			require(forecast.metrics(0).get(prefix + "submitted") == 0 && forecast.metrics(0).get(prefix + "supported") == 1
				&& forecast.metrics(2).get(prefix + "supported") == 0 && !forecast.metrics(Double.NaN).containsKey(prefix + "submitted")
				&& forecast.metrics(Double.NaN).containsKey(prefix + "model"), "zero, out-of-support and invalid numeric outcomes stay distinct");
			System.out.println("ACADEMY_NUMERIC_ZERO_FRAME_OK");
			return;
		}
		int exit = 1;
		try
		{
			run(args);
			exit = 0;
		}
		catch (Exception | AssertionError | LinkageError failure) { failure.printStackTrace(System.err); }
		finally
		{
			ThreadPool.shutdown();
			System.exit(exit);
		}
	}

	private static void run(String[] args) throws Exception
	{
		if (args.length == 11 && args[0].equals("--numeric-impact"))
		{
			checkNumericImpact(args);
			return;
		}
		if (args.length != 4 || !Boolean.getBoolean("phantom.academy.standalone"))
		{ throw new IllegalArgumentException("AcademyPhysicalDamageLawChecks <owned run> <geo> <engine SHA> <stock SHA>"); }
		final var root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final var game = AcademyCampaign.plain(Path.of("."));
		final var geo = AcademyCampaign.plain(Path.of(args[1]));
		if (!game.startsWith(root) || game.equals(root) || !geo.startsWith(root) || geo.equals(root)
			|| !AcademyKnowledge.enginePin().equals(args[2]) || !AcademyKnowledge.stockPin(game, true).equals(args[3]))
		{ throw new IllegalArgumentException("ACADEMY_PHYSICAL_DAMAGE_PINS"); }
		System.setProperty("phantom.academy.root", root.toString());
		AcademyActors.bootstrap(game, geo);
		final var baseline = new AcademyActors.WorldBaseline();
		checkCaster(16021, 69, 4232, 59, "ordinary", true);
		for (String encounter : List.of("ordinary", "blue", "red")) { checkCaster(18212, 78, 4605, 80, encounter, false); }
		checkPlayer();
		checkPveRanged();
		AcademyActors.requireIdle(baseline);
		StockCombatTrainingCapture.requireDatabaseFree();
		writeRanks(root, args[2], args[3]);
	}

	private static void checkNumericImpact(String[] args) throws Exception
	{
		final var root = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
		final var game = AcademyCampaign.plain(Path.of("."));
		final var geo = AcademyCampaign.plain(Path.of(args[2]));
		final var plan = AcademyCampaign.plain(Path.of(args[7]));
		require(Boolean.getBoolean("phantom.academy.standalone") && !Boolean.getBoolean("phantom.academy.live")
			&& game.startsWith(root) && !game.equals(root) && geo.startsWith(root) && !geo.equals(root)
			&& plan.startsWith(root) && !plan.equals(root)
			&& AcademyKnowledge.enginePin().equals(args[3]) && AcademyKnowledge.stockPin(game, true).equals(args[4]), "owned numeric impact inputs");
		final var manifest = AcademyPassiveFamily072.manifest(plan, args[8], AcademyInitialCurriculum072.SCHEMA);
		require(AcademyPassiveFamily072.field(manifest, "index").equals(args[6]), "exact programme and holdout index");
		final var prior = Files.readAllLines(AcademyDiscoveryPlan072.table(plan, manifest, "original-blind.tsv"));
		final var wanted = java.util.Set.of(args[9], args[10]);
		final var protectedFixtures = new java.util.HashSet<String>();
		for (String line : prior.subList(1, prior.size()))
		{
			final var f = line.split("\t", -1);
			protectedFixtures.add(f[1]);
			protectedFixtures.add(f[2]);
		}
		require(protectedFixtures.size() == 2 * AcademyProgram070.HOLDOUT_COUNT, "original holdout exclusions");
		final var recipes = new TreeMap<String, AcademyCampaign.Recipe>();
		final var baseline = AcademyProgram070.visitDriverRecipes(Path.of(args[5]), o -> wanted.contains(o.id()), (objective, recipe) ->
		{
			if (!wanted.contains(objective.id())) { return; }
			require(recipe != null && !recipe.holdout() && objective.blindFixturePin().isEmpty()
				&& !protectedFixtures.contains(objective.fixturePin()), "numeric acceptance excludes historical holdouts");
			recipes.put(objective.id(), recipe);
		});
		require(baseline.index().equals(args[6]) && recipes.keySet().equals(wanted), "exact original numeric proof recipes");
		System.setProperty("phantom.academy.root", root.toString());
		System.setProperty("phantom.academy.impactNumericForecast", "true");
		AcademyActors.bootstrap(game, geo);
		final var world = AcademyActors.idleBaseline();
		final var samples = new java.util.ArrayList<AcademyNumericImpactGate072.Observation>();
		for (String id : List.of(args[9], args[10]))
		{
			final var objective = AcademyObjectivePlan.decode(id);
			final var recipe = recipes.get(id);
			final var rank = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
			final var contracts = AcademyMechanics.bindings(rank).stream().map(AcademyInitialCurriculum072::bindingKey)
				.filter(AcademyNumericImpactGate072::supports).toList();
			require(contracts.size() == 1 && recipe.durationSeconds() <= 15, "one bounded numerical impact");
			final var measured = AcademyScenario066.observeInitialPrimitive(recipe, objective);
			final var observed = AcademyNumericImpactGate072.read(objective, measured, contracts.getFirst());
			System.out.printf("ACADEMY_NUMERIC_IMPACT_PROBE\t%s\t%s\t%s\t%s\t%s%n",
				id, contracts.getFirst(), measured.outcome(), observed, measured.metrics());
			require(observed.comparable(), "real numerical prediction and native settlement attribution");
			samples.add(observed);
			AcademyActors.requireIdle(world);
		}
		require(!AcademyNumericImpactGate072.calibrated(samples), "two observations cannot satisfy an independent numerical panel");
		StockCombatTrainingCapture.requireDatabaseFree();
	}

	private static void checkPveRanged() throws Exception
	{
		try (var scene = AcademyActors.open("coliseum", new int[] { PlayerClass.SAGITTARIUS.getId() }, new int[0], 79, 1,
			8457L, "good", 0, 340, WeaponType.BOW, "ordinary", false))
		{
			final var caster = scene.left().getFirst();
			final var target = scene.monsters().getFirst();
			final var skill = AcademyTactics.trainingSkill(caster, 19);
			require(skill != null && caster.getActiveWeaponItem().getItemType() == WeaponType.BOW, "learned ranged physical skill");
			final var stock = compare(caster, target, skill, 384, "PVE_BOW");
			final var bonus = new FuncAdd(Stat.PVE_BOW_SKILL_DMG, 32, caster, .35, null);
			caster.addStatFunc(bonus);
			try
			{
				final var configured = compare(caster, target, skill, 384, "PVE_BOW_MODIFIER");
				require(configured.expectedDamage() > stock.expectedDamage(), "after-roll PvE bow multiplier");
			}
			finally { caster.removeStatFuncs(new AbstractFunction[] { bonus }); }
		}
	}

	private static void checkCaster(int npc, int npcLevel, int skillId, int level, String encounter, boolean activeCast) throws Exception
	{
		final var actors = List.of(new AcademyScenarioSpec.Actor(level, "good"));
		final var setup = new AcademyScenarioSpec(actors, List.of(), List.of(new AcademyScenarioSpec.Npc(npc, npcLevel)), encounter, List.of());
		final var recipe = new AcademyCampaign.Recipe("coliseum", new int[] { PlayerClass.PALADIN.getId() }, new int[0],
			level, 1, 21701L, "good", 12, false, 21701L, setup);
		try (var scene = AcademyActors.open(recipe, 0, 36, WeaponType.SWORD, encounter, false, null, false, null))
		{
			final var caster = scene.monsters().getFirst();
			final var target = scene.left().getFirst();
			final var skill = caster.getKnownSkill(skillId);
			require(skill != null && caster.getTemplate().getSkills().get(skillId) == skill, "acquired stock NPC rank");
			require((skill.getEffects(EffectScope.GENERAL).size() > 1) == (skillId == 4605), "extra debuff is a separate effect");
			caster.setHeading(LocationUtil.calculateHeadingFrom(caster, target));
			target.setHeading(LocationUtil.calculateHeadingFrom(target, caster));
			final var forecast = compare(caster, target, skill, 384, npc + "_" + encounter);
			final var baseline = AcademyTactics.npcBurst(target, caster, skill);
			require(baseline != null && AcademyTactics.projectNpcBurst(baseline, target, caster, skill, null, true).amount() == baseline.stock(),
				"opt-in default preserves the existing threat");
			System.setProperty("phantom.academy.physicalDamageModel", "true");
			try
			{
				final var modeled = AcademyTactics.projectNpcBurst(baseline, target, caster, skill, null, true);
				require(modeled.amount() == forecast.maximum() && modeled.estimate() == null, "model supplies the conservative branch");
				require(AcademyTactics.projectNpcBurst(baseline, target, caster, skill, null, false).amount() == baseline.stock()
					&& AcademyTactics.announcedNpcBurst(target, caster, null, true) == null, "fallback or no active cast");
				if (activeCast)
				{
					PlayerNativeWork.run(caster, List.of(target), "ACADEMY_PHYSICAL_CONSUMER", () ->
					{
						caster.setTarget(target);
						caster.doCast(skill);
						try
						{
							final var announced = AcademyTactics.announcedNpcBurst(target, caster, null, true);
							require(announced != null && announced.amount() == forecast.maximum() && announced.estimate() == null,
								"native hostile announced cast reads the model");
						}
						finally { caster.abortCast(); }
					});
				}
				System.out.printf(Locale.ROOT, "ACADEMY_PHYSICAL_CONSUMER npc=%d encounter=%s activeCast=%s legacy=%.3f projected=%.0f%n",
					npc, encounter, activeCast, baseline.stock(), modeled.amount());
			}
			finally { System.clearProperty("phantom.academy.physicalDamageModel"); }
		}
	}

	private static void checkPlayer() throws Exception
	{
		final var shield = new AcademyScenarioSpec.Gear(List.of(new AcademyScenarioSpec.Piece(1, 0), new AcademyScenarioSpec.Piece(19, 0)),
			List.of(), AcademyScenarioSpec.Shot.NONE, 0);
		final var setup = new AcademyScenarioSpec(List.of(new AcademyScenarioSpec.Actor(45, "good")),
			List.of(new AcademyScenarioSpec.Actor(45, "good", shield)), List.of());
		final var recipe = new AcademyCampaign.Recipe("coliseum", new int[] { PlayerClass.GLADIATOR.getId() },
			new int[] { PlayerClass.PALADIN.getId() }, 45, 0, 7041L, "good", 12, false, 7041L, setup);
		try (var scene = AcademyActors.open(recipe, 0, 36, WeaponType.SWORD, "ordinary", false, null, false, null))
		{
			final var caster = scene.left().getFirst();
			final var target = scene.right().getFirst();
			final var skill = AcademyTactics.trainingSkill(caster, 190);
			require(skill != null && skill.getBaseCritRate() > 0, "learned player critical branch");
			require(!AcademyPhysicalDamageLaw.supports(SkillData.getInstance().getExactSkill(1230, 1)), "magic falls back");
			target.setHeading(LocationUtil.calculateHeadingFrom(target, caster));
			require(Formulas.trainingShieldRate(caster, target) > 0, "stock shield equipped and facing");
			final var ordinary = compare(caster, target, skill, 384, "PVP_DOUBLE_SPREAD");
			caster.setChargedShot(ShotType.SOULSHOTS, true);
			final var charged = compare(caster, target, skill, 384, "PVP_SOULSHOT");
			require(charged.expectedDamage() > ordinary.expectedDamage(), "native soulshot changes the law");
			final var power = new FuncAdd(Stat.PHYSICAL_SKILL_POWER, 32, caster, 17.5, null);
			final var dodge = new FuncAdd(Stat.P_SKILL_EVASION, 32, target, 37.1, null);
			final boolean priorFlat = PlayerConfig.ALT_GAME_SHIELD_BLOCKS;
			final boolean priorSpread = PlayerConfig.RANDOMIZE_PHYSICAL_SKILL_DAMAGE;
			try
			{
				caster.addStatFunc(power);
				final var additive = compare(caster, target, skill, 384, "PVP_SKILL_POWER");
				require(additive.expectedDamage() > charged.expectedDamage(), "post-roll native skill power consumes the offered amount");
				target.addStatFunc(dodge);
				PlayerConfig.ALT_GAME_SHIELD_BLOCKS = true;
				PlayerConfig.RANDOMIZE_PHYSICAL_SKILL_DAMAGE = false;
				final var powerStrike = AcademyTactics.trainingSkill(caster, 3);
				require(powerStrike != null && !powerStrike.ignoreShield(), "learned physical rank that permits shield defence");
				final var flat = compare(caster, target, powerStrike, 384, "PVP_FLAT_SHIELD_EVASION_ONE_DRAW");
				require(flat.evasion() >= .38 && flat.minimum() == 0,
					"explicit evasion and one spread draw");
			}
			finally
			{
				caster.removeStatFuncs(new AbstractFunction[] { power });
				target.removeStatFuncs(new AbstractFunction[] { dodge });
				PlayerConfig.ALT_GAME_SHIELD_BLOCKS = priorFlat;
				PlayerConfig.RANDOMIZE_PHYSICAL_SKILL_DAMAGE = priorSpread;
			}
			final var wider = new FuncAdd(Stat.RANDOM_DAMAGE, 32, caster, 65, null);
			caster.addStatFunc(wider);
			try { require(AcademyPhysicalDamageLaw.maximumThreat(caster, target, skill).isEmpty(), "bounded threat reader refuses excessive enumeration"); }
			finally { caster.removeStatFuncs(new AbstractFunction[] { wider }); }
			final long start = System.nanoTime();
			double total = 0;
			for (int i = 0; i < 512; i++) { total += AcademyPhysicalDamageLaw.forecast(caster, target, skill).orElseThrow().expectedDamage(); }
			System.out.printf(Locale.ROOT, "ACADEMY_PHYSICAL_BENCH evaluations=512 wallNs=%d checksum=%.3f%n", System.nanoTime() - start, total);
		}
	}

	private static AcademyPhysicalDamageLaw.Forecast compare(Creature caster, Creature target, Skill skill, int calls, String name)
	{
		final var forecast = AcademyPhysicalDamageLaw.forecast(caster, target, skill).orElseThrow();
		require(Math.abs(forecast.mass().values().stream().mapToDouble(Double::doubleValue).sum() - 1) < 1e-10, "total mass");
		final double variance = forecast.mass().entrySet().stream().mapToDouble(e -> e.getValue()
			* Math.pow(e.getKey() - forecast.expectedDamage(), 2)).sum();
		final var effect = skill.getEffects(EffectScope.GENERAL).getFirst();
		final boolean soulshot = skill.isPhysical() && caster.isChargedShot(ShotType.SOULSHOTS);
		final double hp = target.getCurrentHp(), mp = caster.getCurrentMp();
		int min = Integer.MAX_VALUE, max = 0, evaded = 0, critical = 0, shielded = 0;
		long total = 0;
		for (int i = 0; i < calls; i++)
		{
			int observed = 0;
			if (effect.calcSuccess(caster, target, skill))
			{
				final byte shield = Formulas.calcShldUse(caster, target, skill, false);
				final boolean crit = skill.getBaseCritRate() > 0 && Formulas.calcCrit(caster, target, skill);
				if (shield > 0) { shielded++; }
				if (crit) { critical++; }
				observed = Math.max(0, (int) Formulas.calcPhysDam(caster, target, skill, shield, crit, soulshot));
			}
			else { evaded++; }
			require(forecast.mass().containsKey(observed), "native result outside support " + name + ": " + observed);
			min = Math.min(min, observed);
			max = Math.max(max, observed);
			total += observed;
		}
		final double mean = total / (double) calls;
		require(Math.abs(mean - forecast.expectedDamage()) <= 6 * Math.sqrt(variance / calls) + 1e-8, "native sample mean");
		if (PlayerConfig.ALT_GAME_SHIELD_BLOCKS && !skill.ignoreShield() && Formulas.trainingShieldRate(caster, target) >= 10)
		{ require(shielded > 0, "observed the native flat shield mode"); }
		require(Math.abs(evaded / (double) calls - forecast.evasion()) <= 6 * Math.sqrt(forecast.evasion() * (1 - forecast.evasion()) / calls) + 1e-8
			&& target.getCurrentHp() == hp && caster.getCurrentMp() == mp, "native evasion and unchanged pools");
		System.out.printf(Locale.ROOT, "ACADEMY_PHYSICAL_PARITY case=%s skill=%d:%d calls=%d exact=%d..%d observed=%d..%d expected=%.4f "
			+ "mean=%.4f evasion=%.4f evaded=%d crit=%d shield=%d support=%d%n", name, skill.getId(), skill.getLevel(), calls,
			forecast.minimum(), forecast.maximum(), min, max, forecast.expectedDamage(), mean, forecast.evasion(), evaded, critical, shielded, forecast.mass().size());
		return forecast;
	}

	private static void writeRanks(Path root, String engine, String stock) throws Exception
	{
		final var definitions = new TreeMap<String, String>();
		for (Skill skill : SkillData.getInstance().getLoadedDefinitions())
		{
			if (AcademyMechanisticModel.candidates(skill, List.of()).contains(AcademyMechanisticModel.Rule.PHYSICAL_DAMAGE_LAW))
			{ definitions.put(skill.getId() + ":" + skill.getLevel(), skill.getTargetType().name()); }
		}
		try (var out = Files.newBufferedWriter(root.resolve("physical-damage-ranks.tsv"), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE))
		{
			out.write(AcademyPhysicalDamageLaw.SCHEMA + "\t" + AcademyMechanisticModel.schema() + "\t" + engine + "\t" + stock + "\n");
			out.write("rank\ttarget\n");
			for (var row : definitions.entrySet()) { out.write(row.getKey() + "\t" + row.getValue() + "\n"); }
		}
	}

	private static void require(boolean condition, String label)
	{
		if (!condition) { throw new AssertionError(label); }
	}

	private AcademyPhysicalDamageLawChecks() { }
}
