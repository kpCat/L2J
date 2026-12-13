package org.l2jmobius.gameserver.phantoms.combat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.config.custom.ClassBalanceConfig;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.actor.holders.npc.MinionHolder;
import org.l2jmobius.gameserver.model.item.enums.ShotType;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;
import org.l2jmobius.gameserver.util.LocationUtil;

/** Uses native casts' damage formula with its own rolls, and checks the existing incoming-threat projection. */
public final class AcademyMagicDamageLawChecks
{
	public static void main(String[] args)
	{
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
		final boolean bridge = args.length == 6 && args[4].equals("--bridge");
		if ((!bridge && args.length != 4) || !Boolean.getBoolean("phantom.academy.standalone"))
		{ throw new IllegalArgumentException("AcademyMagicDamageLawChecks <owned run> <geo> <engine SHA> <stock SHA> [--bridge <Geo SHA>]"); }
		final var root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final var game = AcademyCampaign.plain(Path.of("."));
		final var geo = AcademyCampaign.plain(Path.of(args[1]));
		if (!game.startsWith(root) || game.equals(root) || !geo.startsWith(root) || geo.equals(root)
			|| !AcademyKnowledge.enginePin().equals(args[2]) || !AcademyKnowledge.stockPin(game, true).equals(args[3])
			|| bridge && !AcademyOrdinaryGeometry.fingerprint(geo).equals(args[5]))
		{ throw new IllegalArgumentException("ACADEMY_MAGIC_DAMAGE_PINS"); }
		System.setProperty("phantom.academy.root", root.toString());
		AcademyActors.bootstrap(game, geo);
		final var baseline = new AcademyActors.WorldBaseline();
		if (!bridge)
		{
			checkMonster(20067, 25, 4158, 1);
			checkMonster(25528, 22, 5265, 6);
		}
		checkPlayer(bridge);
		checkPlayerPve(bridge);
		AcademyActors.requireIdle(baseline);
		StockCombatTrainingCapture.requireDatabaseFree();
		writeRanks(root, args[2], args[3]);
		if (bridge)
		{
			System.out.printf("ACADEMY_MAGIC_DAMAGE_BRIDGE\t%s\t%s\t%s\t%s%n", args[2], args[3], args[5], AcademyCampaign.trainerPin());
		}
	}

	private static void checkMonster(int npc, int level, int skillId, int party) throws Exception
	{
		final String encounter = party == 1 ? "ordinary" : "raid:stock";
		final var npcs = new ArrayList<AcademyScenarioSpec.Npc>();
		npcs.add(new AcademyScenarioSpec.Npc(npc, level, 1000, party > 1));
		if (party > 1)
		{
			final var data = NpcData.getInstance();
			for (var minion : data.getTemplate(npc).getParameters().getMinionList("Privates").stream()
				.sorted(Comparator.comparingInt(MinionHolder::getId)).toList())
			{
				npcs.addAll(Collections.nCopies(minion.getCount(),
					new AcademyScenarioSpec.Npc(minion.getId(), data.getTemplate(minion.getId()).getLevel())));
			}
		}
		final var specification = new AcademyScenarioSpec(Collections.nCopies(party, new AcademyScenarioSpec.Actor(level, "good")),
			List.of(), npcs, encounter, List.of());
		final int[] classes = new int[party];
		Arrays.fill(classes, PlayerClass.KNIGHT.getId());
		final var recipe = new AcademyCampaign.Recipe("coliseum", classes, new int[0], level, npcs.size(), 13825L, "good", 12, false, 13825L, specification);
		try (var scene = AcademyActors.open(recipe, 0, 36, WeaponType.SWORD, encounter, false, null, false, null))
		{
			final var target = scene.left().getFirst();
			final var caster = scene.monsters().getFirst();
			final var skill = caster.getKnownSkill(skillId);
			require(skill != null && caster.getTemplate().getSkills().get(skillId) == skill && caster.isRaid() == (party > 1),
				"native ordinary or raid caster, exact template rank");
			final var forecast = compare(caster, target, skill, 480, "NPC_" + npc);
			final var old = AcademyTactics.npcBurst(target, caster, skill);
			require(old != null && AcademyTactics.projectNpcBurst(old, target, caster, skill, null, true).amount() == old.stock(),
				"default preserves stock fallback");
			System.setProperty("phantom.academy.magicDamageModel", "true");
			try
			{
				final var withModel = AcademyTactics.projectNpcBurst(old, target, caster, skill, null, true);
				require(withModel.amount() == forecast.maximum() && withModel.estimate() == null, "existing consumer uses branch maximum");
				require(AcademyTactics.projectNpcBurst(old, target, caster, skill, null, false).amount() == old.stock()
					&& AcademyTactics.announcedNpcBurst(target, caster, null, true) == null, "explicit stock opt-in and active native cast required");
				if (party == 1)
				{
					PlayerNativeWork.run(caster, List.of(target), "ACADEMY_MAGIC_CONSUMER", () ->
					{
						caster.setTarget(target);
						caster.doCast(skill);
						try
						{
							final var announced = AcademyTactics.announcedNpcBurst(target, caster, null, true);
							require(announced != null && announced.amount() == forecast.maximum()
								&& announced.estimate() == null, "actual native advertised hostile cast consumed the law");
						}
						finally { caster.abortCast(); }
					});
				}
				System.out.printf(Locale.ROOT, "ACADEMY_MAGIC_CONSUMER npc=%d party=%d guards=%d activeCast=%s legacy=%.3f projected=%.0f%n",
					npc, party, npcs.size() - 1, party == 1, old.stock(), withModel.amount());
			}
			finally { System.clearProperty("phantom.academy.magicDamageModel"); }
		}
	}

	private static void checkPlayerPve(boolean bridge) throws Exception
	{
		try (var scene = AcademyActors.open("coliseum", new int[] { PlayerClass.ARCHMAGE.getId() }, new int[0],
			79, 1, 8253L, "good", 0, 36, null, "ordinary", false))
		{
			final var caster = scene.left().getFirst();
			final var target = scene.monsters().getFirst();
			final var skill = AcademyTactics.trainingSkill(caster, 1230);
			if (bridge)
			{
				compare(caster, target, skill, 192, "BRIDGE_PVE");
				return;
			}
			final var ordinary = compare(caster, target, skill, 480, "PVE_PLAYER");
			caster.setChargedShot(ShotType.SPIRITSHOTS, true);
			final var charged = compare(caster, target, skill, 480, "PVE_PLAYER_CHARGE");
			require(charged.expectedDamage() > ordinary.expectedDamage(), "native spiritshot changes the PvE law");
		}
	}

	private static void checkPlayer(boolean bridge) throws Exception
	{
		final int profession = PlayerClass.ARCHMAGE.getId();
		final var shieldGear = new AcademyScenarioSpec.Gear(List.of(new AcademyScenarioSpec.Piece(1, 0),
			new AcademyScenarioSpec.Piece(19, 0)), List.of(), AcademyScenarioSpec.Shot.NONE, 0);
		final var setup = new AcademyScenarioSpec(List.of(new AcademyScenarioSpec.Actor(79, "good")),
			List.of(new AcademyScenarioSpec.Actor(79, "good", shieldGear)), List.of());
		final var recipe = new AcademyCampaign.Recipe("coliseum", new int[] { profession }, new int[] { PlayerClass.PHOENIX_KNIGHT.getId() },
			79, 0, 8251L, "good", 12, false, 8251L, setup);
		try (var scene = AcademyActors.open(recipe, 0, 36, WeaponType.SWORD, "ordinary", false, null, false, null))
		{
			final var caster = scene.left().getFirst();
			final var target = scene.right().getFirst();
			final var skill = AcademyTactics.trainingSkill(caster, 1230);
			require(skill != null && AcademyMagicDamageLaw.supports(skill), "lawful pure player damage rank");
			require(!AcademyMagicDamageLaw.supports(AcademyTactics.trainingSkill(caster, 1231)), "extra effects stay outside the law");
			target.setHeading(LocationUtil.calculateHeadingFrom(target, caster));
			require(Formulas.trainingShieldRate(caster, target) > 0, "native shield active");
			if (bridge)
			{
				caster.setChargedShot(ShotType.BLESSED_SPIRITSHOTS, true);
				compare(caster, target, skill, 192, "BRIDGE_PVP");
				return;
			}
			final var ordinary = compare(caster, target, skill, 480, "PVP_SHIELD");
			caster.setChargedShot(ShotType.BLESSED_SPIRITSHOTS, true);
			final var charged = compare(caster, target, skill, 480, "PVP_SHIELD_CHARGE");
			require(charged.expectedDamage() > ordinary.expectedDamage(), "actual shot state changes the law");
			final float prior = ClassBalanceConfig.PVP_MAGICAL_SKILL_DAMAGE_MULTIPLIERS[profession];
			final boolean priorSpread = PlayerConfig.RANDOMIZE_MAGICAL_SKILL_DAMAGE;
			final int priorPerfect = PlayerConfig.ALT_PERFECT_SHLD_BLOCK;
			try
			{
				ClassBalanceConfig.PVP_MAGICAL_SKILL_DAMAGE_MULTIPLIERS[profession] = prior * 1.87f;
				PlayerConfig.RANDOMIZE_MAGICAL_SKILL_DAMAGE = false;
				final var modified = compare(caster, target, skill, 480, "PVP_CLASS_BALANCE_NO_SPREAD");
				require(modified.expectedDamage() > charged.expectedDamage(), "native class multiplier after the spread boundary");
				PlayerConfig.ALT_PERFECT_SHLD_BLOCK = 101;
				final var perfect = compare(caster, target, skill, 8, "PVP_ALWAYS_PERFECT");
				require(perfect.mass().size() == 1 && perfect.minimum() == 1 && perfect.maximum() == 1, "perfect shield precedes every later factor");
			}
			finally
			{
				ClassBalanceConfig.PVP_MAGICAL_SKILL_DAMAGE_MULTIPLIERS[profession] = prior;
				PlayerConfig.RANDOMIZE_MAGICAL_SKILL_DAMAGE = priorSpread;
				PlayerConfig.ALT_PERFECT_SHLD_BLOCK = priorPerfect;
			}
			final long start = System.nanoTime();
			double total = 0;
			for (int i = 0; i < 4096; i++) { total += AcademyMagicDamageLaw.forecast(caster, target, skill).orElseThrow().expectedDamage(); }
			System.out.printf(Locale.ROOT, "ACADEMY_MAGIC_BENCH evaluations=4096 wallNs=%d checksum=%.3f%n", System.nanoTime() - start, total);
		}
	}

	private static AcademyMagicDamageLaw.Forecast compare(Creature caster, Creature target, Skill skill, int calls, String name)
	{
		final var forecast = AcademyMagicDamageLaw.forecast(caster, target, skill).orElseThrow();
		require(Math.abs(forecast.mass().values().stream().mapToDouble(Double::doubleValue).sum() - 1) < 1e-10, "total mass");
		final double variance = forecast.mass().entrySet().stream().mapToDouble(e -> e.getValue()
			* Math.pow(e.getKey() - forecast.expectedDamage(), 2)).sum();
		final boolean sps = skill.useSpiritShot() && caster.isChargedShot(ShotType.SPIRITSHOTS);
		final boolean bss = skill.useSpiritShot() && caster.isChargedShot(ShotType.BLESSED_SPIRITSHOTS);
		final double mana = caster.getCurrentMp(), hp = target.getCurrentHp();
		long total = 0;
		int minimum = Integer.MAX_VALUE, maximum = 0;
		final var shields = new TreeMap<Byte, Integer>();
		for (int i = 0; i < calls; i++)
		{
			final boolean crit = Formulas.calcMCrit(caster.getMCriticalHit(target, skill));
			final byte shield = Formulas.calcShldUse(caster, target, skill, false);
			shields.merge(shield, 1, Integer::sum);
			final int observed = Math.max(0, (int) Formulas.calcMagicDam(caster, target, skill, shield, sps, bss, crit));
			require(forecast.mass().containsKey(observed), "independent native roll outside modeled support " + name + ": " + observed);
			minimum = Math.min(minimum, observed);
			maximum = Math.max(maximum, observed);
			total += observed;
		}
		final double mean = total / (double) calls;
		require(Math.abs(mean - forecast.expectedDamage()) <= 6 * Math.sqrt(variance / calls) + 1e-8
			&& target.getCurrentHp() == hp && caster.getCurrentMp() == mana, "stationary native mean and preservation of pools");
		System.out.printf(Locale.ROOT, "ACADEMY_MAGIC_PARITY case=%s skill=%d:%d calls=%d exact=%d..%d observed=%d..%d expected=%.4f mean=%.4f shields=%s%n",
			name, skill.getId(), skill.getLevel(), calls, forecast.minimum(), forecast.maximum(), minimum, maximum, forecast.expectedDamage(), mean, shields);
		return forecast;
	}

	private static void writeRanks(Path root, String engine, String stock) throws Exception
	{
		final var definitions = new TreeMap<String, String>();
		for (Skill skill : SkillData.getInstance().getLoadedDefinitions())
		{
			if (AcademyMechanisticModel.candidates(skill, List.of()).contains(AcademyMechanisticModel.Rule.MAGICAL_DAMAGE_LAW))
			{ definitions.put(skill.getId() + ":" + skill.getLevel(), skill.getTargetType().name()); }
		}
		try (var out = Files.newBufferedWriter(root.resolve("magic-damage-ranks.tsv"), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE))
		{
			out.write(AcademyMagicDamageLaw.SCHEMA + "\t" + AcademyMechanisticModel.schema() + "\t" + engine + "\t" + stock + "\n");
			out.write("rank\ttarget\n");
			for (var row : definitions.entrySet()) { out.write(row.getKey() + "\t" + row.getValue() + "\n"); }
		}
	}

	private static void require(boolean condition, String description)
	{
		if (!condition) { throw new AssertionError(description); }
	}

	private AcademyMagicDamageLawChecks() { }
}
