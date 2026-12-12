package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyOpeningHitPlan.require;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyOpeningHitPlan.row;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.GZIPOutputStream;

import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.options.OptionSkillHolder;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.combat.AcademyOpeningHitPlan.Opening;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Augment;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Attribute;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.AcademyEquipment066;
import org.l2jmobius.gameserver.phantoms.player.AcademyEquipment066.AugmentRoutes;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Factorizes the stock preparation of an ordinary opening, before any augmentation action or proc can execute. */
final class AcademyAugmentOpeningPlan
{
	private static final String SCHEMA = "ACADEMY_OPENING_AUGMENT_WORK/1";
	private record Base(int clazz, int level, int item, int enchant, List<Attribute> attributes, WeaponType weapon) { }
	private record Target(int npc, int separation) { }
	private record Driver(String id, String fixture, Target target) { }
	private record Variant(Recipe recipe, List<Driver> drivers)
	{
		Variant(Recipe recipe) { this(recipe, new ArrayList<>()); }
	}
	private record Group(Recipe sample, Map<Augment, Variant> variants)
	{
		Group(Recipe sample) { this(sample, new LinkedHashMap<>()); }
	}
	private record Probe(Opening opening, Map<String, Double> stats, Map<Integer, Skill> book, Map<Integer, OptionSkillHolder> triggers) { }

	private static final class Work
	{
		final AugmentRoutes routes = new AugmentRoutes();
		final Map<Integer, Monster> targets = new HashMap<>();
		final Map<String, Integer> statuses = new TreeMap<>();
		final Map<String, Integer> dependencies = new TreeMap<>();
		int sharedBases;
		int freshPreparations;
		int sharedVariants;
		int calculations;
	}

	static void export(Path programme, Path output, String index, String engine, String stock) throws Exception
	{
		final long start = System.nanoTime();
		final var groups = new LinkedHashMap<Base, Group>();
		final int[] candidates = { 0 };
		final var baseline = AcademyProgram070.visitDriverRecipes(programme, AcademyOpeningHitPlan::candidate, (driver, recipe) ->
		{
			if (recipe == null || pieceAugment(recipe) == null) { return; }
			candidates[0]++;
			if (!AcademyActors.detachedAugmentFixture(recipe) || !driver.matchesFixture(recipe)) { return; }
			final var piece = recipe.setup().left().getFirst().gear().pieces().getFirst();
			final var base = new Base(recipe.leftClasses()[0], recipe.level(), piece.id(), piece.enchant(), piece.attributes(), driver.weaponFamily());
			final var target = new Target(recipe.setup().npcs().getFirst().id(), AcademyOpeningHitPlan.separation(recipe, driver));
			groups.computeIfAbsent(base, key -> new Group(recipe)).variants().computeIfAbsent(piece.augment(), key -> new Variant(recipe))
				.drivers().add(new Driver(driver.id(), driver.fixturePin(), target));
		});
		require(baseline.index().equals(index), "pinned augmentation catalogue");
		final Path data = output.resolve("opening-augment-drivers.tsv.gz");
		final var work = new Work();
		try (var out = new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(data,
			StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)), StandardCharsets.UTF_8)))
		{
			row(out, "driver", "fixture", "base", "item", "stone", "firstOption", "secondOption", "dependencies", "npc", "separation",
				"preparation", "status", "equipment", "dayAccuracy", "dayEvasion", "nightAccuracy", "nightEvasion", "criticalProfile", "nativeQualification");
			int group = 0;
			for (var entry : groups.entrySet()) { prepareGroup(out, ++group, entry.getKey(), entry.getValue(), work); }
		}
		finally { work.targets.values().forEach(Monster::deleteMe); }
		StockCombatTrainingCapture.requireDatabaseFree();
		final int mapped = work.statuses.values().stream().mapToInt(Integer::intValue).sum();
		final int variants = groups.values().stream().mapToInt(group -> group.variants().size()).sum();
		try (var out = Files.newBufferedWriter(output.resolve("summary.tsv"), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE))
		{
			row(out, SCHEMA);
			row(out, "index", index);
			row(out, "engine", engine);
			row(out, "stock", stock);
			row(out, "trainer", AcademyCampaign.trainerPin());
			row(out, "denominator", AcademyProgram070.DRIVER_COUNT);
			row(out, "baselineClosures", baseline.closed());
			row(out, "soloBasicAugmentCandidates", candidates[0]);
			row(out, "mappedRecipes", mapped);
			row(out, "unresolvedPreparation", candidates[0] - mapped);
			row(out, "distinctVariants", variants);
			row(out, "sharedBases", work.sharedBases);
			row(out, "sharedVariants", work.sharedVariants);
			row(out, "freshPreparations", work.freshPreparations);
			row(out, "basePreparationsAvoidedVsOnePerVariant", variants - work.sharedBases - work.freshPreparations);
			row(out, "nativeStockRefineRoutes", work.routes.routes());
			row(out, "numericOpeningCalculations", work.calculations);
			row(out, "frozenInputs", work.statuses.getOrDefault("PRE_SPAWN", 0));
			row(out, "provenNativeJobsSaved", 0);
			row(out, "verifiedClosures", 0);
			row(out, "elapsedNanos", System.nanoTime() - start);
			for (var e : work.statuses.entrySet()) { row(out, "status", e.getKey(), e.getValue()); }
			for (var e : work.dependencies.entrySet()) { row(out, "optionDependencies", e.getKey(), e.getValue()); }
			row(out, "fileSha256", data.getFileName(), PhantomSimCompatibility052.fileFingerprint(data));
		}
		System.out.printf("ACADEMY_OPENING_AUGMENT_WORK candidates=%d mapped=%d sharedBases=%d sharedVariants=%d fresh=%d routes=%d statuses=%s%n",
			candidates[0], mapped, work.sharedBases, work.sharedVariants, work.freshPreparations, work.routes.routes(), work.statuses);
	}

	private static void prepareGroup(BufferedWriter out, int group, Base base, Group entry, Work work) throws Exception
	{
		final var fresh = new LinkedHashMap<Augment, Variant>();
		work.sharedBases++;
		try
		{
			AcademyActors.readDetachedAugmented(entry.sample(), base.weapon(), true, work.routes, actor ->
			{
				final String paperdoll = AcademyMechanics.equipmentFingerprint(actor);
				for (var variant : entry.variants().entrySet())
				{
					final Augment augment = variant.getKey();
					if (!AcademyEquipment066.canReuseAugment(actor, augment))
					{
						fresh.put(augment, variant.getValue());
						continue;
					}
					final var result = variant.getValue();
					work.sharedVariants++;
					try
					{
						final var values = AcademyEquipment066.readDetachedAugment(actor, base.item(), augment, work.routes,
							owner -> capture(work, owner, result.drivers()));
						write(out, group, base.item(), augment, result, "SHARED_BASE", values, null, work);
					}
					catch (AcademyActors.Unsupported unavailable)
					{
						write(out, group, base.item(), augment, result, "SHARED_BASE", Map.of(), AcademyOpeningHitPlan.refusedOpening(unavailable), work);
					}
					require(paperdoll.equals(AcademyMechanics.equipmentFingerprint(actor)), "restored augmentation paperdoll");
				}
				return null;
			});
		}
		catch (AcademyActors.Unsupported unavailable)
		{
			final var refusal = AcademyOpeningHitPlan.refusedOpening(unavailable);
			for (var variant : entry.variants().entrySet())
			{
				write(out, group, base.item(), variant.getKey(), variant.getValue(), "BASE_REFUSED", Map.of(), refusal, work);
			}
			return;
		}
		for (var variant : fresh.entrySet())
		{
			final var result = variant.getValue();
			work.freshPreparations++;
			try
			{
				final var values = AcademyActors.readDetachedAugmented(result.recipe(), base.weapon(), false, work.routes,
					actor -> capture(work, actor, result.drivers()));
				write(out, group, base.item(), variant.getKey(), result, "FRESH_BASE", values, null, work);
			}
			catch (AcademyActors.Unsupported unavailable)
			{
				write(out, group, base.item(), variant.getKey(), result, "FRESH_BASE", Map.of(), AcademyOpeningHitPlan.refusedOpening(unavailable), work);
			}
		}
	}

	private static Map<Target, Opening> capture(Work work, Player owner, List<Driver> drivers) throws Exception
	{
		final var values = new HashMap<Target, Opening>();
		for (var driver : drivers)
		{
			final var target = driver.target();
			if (values.containsKey(target)) { continue; }
			final var npc = work.targets.computeIfAbsent(target.npc(), id -> new Monster(NpcData.getInstance().getTemplate(id)));
			values.put(target, AcademyOpeningHitPlan.captureOpening(owner, npc, target.separation()));
		}
		work.calculations += values.size();
		return values;
	}

	private static void write(BufferedWriter out, int group, int item, Augment augment, Variant variant, String preparation,
		Map<Target, Opening> values, Opening refusal, Work work) throws IOException
	{
		final var dependencies = dependencies(augment);
		for (var driver : variant.drivers())
		{
			final var value = refusal == null ? values.get(driver.target()) : refusal;
			work.statuses.merge(value.status(), 1, Integer::sum);
			work.dependencies.merge(dependencies, 1, Integer::sum);
			final boolean computed = value.day() != null;
			row(out, driver.id(), driver.fixture(), group, item, augment.stone(), augment.first(), augment.second(), dependencies,
				driver.target().npc(), driver.target().separation(), preparation, value.status(), value.equipment(),
				computed ? value.day().accuracy() : "-", computed ? value.day().evasion() : "-",
				computed ? value.night().accuracy() : "-", computed ? value.night().evasion() : "-",
				computed ? value.critical().key() : "-", "REQUIRED");
		}
	}

	private static String dependencies(Augment augment)
	{
		final var kinds = new java.util.TreeSet<String>();
		for (var option : AcademyEquipment066.stockAugmentOptions(augment))
		{
			if (option.hasFuncs()) { kinds.add("STAT"); }
			if (option.hasActiveSkill()) { kinds.add("ACTIVE"); }
			if (option.hasPassiveSkill()) { kinds.add("PASSIVE"); }
			for (var trigger : option.getActivationSkills()) { kinds.add("TRIGGER_" + trigger.getSkillType()); }
		}
		return kinds.isEmpty() ? "UNRESOLVED" : String.join(",", kinds);
	}

	static Opening checkPrivate(Objective driver, Recipe recipe) throws Exception
	{
		final var spec = recipe.setup().npcs().getFirst();
		final var target = new Monster(NpcData.getInstance().getTemplate(spec.id()));
		final var routes = new AugmentRoutes();
		final var piece = recipe.setup().left().getFirst().gear().pieces().getFirst();
		final int separation = AcademyOpeningHitPlan.separation(recipe, driver);
		try
		{
			final var fresh = AcademyActors.readDetachedAugmented(recipe, driver.weaponFamily(), false, routes, owner ->
			{
				checkInstalled(owner, recipe);
				return probe(owner, target, separation);
			});
			AcademyActors.readDetachedAugmented(recipe, driver.weaponFamily(), true, routes, owner ->
			{
				final var augment = piece.augment();
				final boolean shared = AcademyEquipment066.canReuseAugment(owner, augment);
				if (shared)
				{
					final var invalid = new Augment(augment.stone(), 65535, augment.second());
					try
					{
						AcademyEquipment066.readDetachedAugment(owner, piece.id(), invalid, routes, ignored ->
						{
							throw new AssertionError("unknown stock option accepted");
						});
					}
					catch (AcademyActors.Unsupported unavailable)
					{
						require(unavailable.getMessage().startsWith("EXACT_STOCK_AUGMENT_UNREACHABLE"), "expected native refinery refusal");
					}
					final var same = AcademyEquipment066.readDetachedAugment(owner, piece.id(), augment, routes,
						actor -> probe(actor, target, separation));
					require(fresh.equals(same), "fresh and shared augmentation stats, book, triggers and opening");
				}
				System.out.printf("ACADEMY_AUGMENT_PARITY driver=%s dependencies=%s mode=%s%n",
					driver.id(), dependencies(augment), shared ? "SHARED_BASE" : "FRESH_BASE");
				return null;
			});
			return fresh.opening();
		}
		finally { target.deleteMe(); }
	}

	static void checkInstalled(Player owner, Recipe recipe) throws IOException
	{
		final var augment = pieceAugment(recipe);
		final var options = AcademyEquipment066.stockAugmentOptions(augment);
		require(options.size() == 2, "stock augmentation loaded");
		for (var option : options)
		{
			if (option.hasActiveSkill())
			{ require(owner.getKnownSkill(option.getActiveSkill().getId()) == option.getActiveSkill(), "stock active rank installed"); }
			if (option.hasPassiveSkill())
			{ require(owner.getKnownSkill(option.getPassiveSkill().getId()) == option.getPassiveSkill(), "stock passive rank installed"); }
			for (var trigger : option.getActivationSkills())
			{ require(owner.getTriggerSkills().get(trigger.getSkill().getId()) == trigger, "stock trigger installed"); }
		}
	}

	private static Probe probe(Player owner, Monster target, int separation) throws Exception
	{
		return new Probe(AcademyOpeningHitPlan.captureOpening(owner, target, separation), AcademyEquipment066.measure(owner),
			Map.copyOf(owner.getSkills()), Map.copyOf(owner.getTriggerSkills()));
	}

	private static Augment pieceAugment(Recipe recipe)
	{
		final var gear = recipe.setup().left().getFirst().gear();
		return gear == null || gear.pieces().size() != 1 ? null : gear.pieces().getFirst().augment();
	}

	private AcademyAugmentOpeningPlan() { }
}
