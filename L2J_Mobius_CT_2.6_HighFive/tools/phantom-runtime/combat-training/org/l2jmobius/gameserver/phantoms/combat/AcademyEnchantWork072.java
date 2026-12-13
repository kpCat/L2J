package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.*;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryProbe072.entry;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.zip.GZIPOutputStream;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.actor.AcademyImpact;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.player.AcademyAcquisition066;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.AcademyPreparedEnchant072;
import org.l2jmobius.gameserver.phantoms.player.AcademyPreparedEnchant072.Forecast;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Keeps normal acquisition and combat at a pre-existing rank as separate work across the original catalogue. */
public final class AcademyEnchantWork072
{
	static final String SCHEMA = "ACADEMY_ENCHANT_WORK/1";
	private static final String FRONTIER = "work-by-driver.tsv.gz";
	static final String LAWS = "enchant-laws.tsv";
	static final String INPUTS = "enchant-inputs.tsv";
	static final String CONDITIONED = "CONDITIONED_COMBAT_CANDIDATE";
	static final int NATIVE_BUDGET_14D = 55372;

	private record Profile(int profession, int level) { }
	private record Rank(int skill, int rank) { }
	private record Use(int seat, Profile profile, Rank rank)
	{
		String key() { return profile.profession() + ":" + profile.level() + ":" + rank.skill() + ":" + rank.rank(); }
	}
	private record Case(Objective objective, Recipe recipe, List<Use> uses) { }
	record PassiveEntry(String law, int initialRank, double success) { }

	static PassiveEntry passiveEntry(String[] f) throws IOException
	{
		require(f.length == 5 && f[0].equals(lawPin(String.join("\t", Arrays.copyOfRange(f, 1, 5)))), "canonical stock enchant law");
		final int initial = Integer.parseInt(f[1]);
		final double chance = Double.parseDouble(f[3]);
		require(initial > 0 && Double.isFinite(chance) && chance >= 0 && chance <= 1, "stock enchant law domain");
		return new PassiveEntry(f[0], initial, chance);
	}

	public static void main(String[] args) throws Exception
	{
		DatabaseFactory.disableForProcess();
		if (!Boolean.getBoolean("phantom.academy.standalone")) { throw new IllegalArgumentException("STANDALONE_REQUIRED"); }
		try
		{
			if (args.length == 8 && args[0].equals("--plan")) { plan(args); }
			else if (args.length == 9 && args[0].equals("--native")) { nativeChecks(args); }
			else
			{
				throw new IllegalArgumentException("--plan <owned run> <output> <frontier> <frontier SHA> <programme> <engine SHA> <stock SHA>"
					+ " | --native <owned run> <plan> <plan SHA> <programme> <geo> <output> <driver> <driver>");
			}
		}
		finally { ThreadPool.shutdown(); }
	}

	private static void plan(String[] args) throws Exception
	{
		final long start = System.nanoTime();
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
		final Path out = named(root, args[2]), stock = isolatedStock(root, args[6], args[7]);
		final Path previous = AcademyCampaign.plain(Path.of(args[3]));
		final var previousManifest = manifest(previous, args[4], "ACADEMY_BASIC_CALIBRATION_FRONTIER/1");
		AcademyCampaign.loadCatalogueStock(stock, true);
		final Map<String, List<Use>> byDriver = new HashMap<>();
		final Map<Profile, HashSet<Rank>> inputs = new HashMap<>();
		final var index = AcademyProgram070.visitDriverRecipes(Path.of(args[5]), objective -> !objective.fixturePin().isEmpty(), (objective, recipe) ->
		{
			if (recipe == null) { return; }
			require(!recipe.holdout() && objective.matchesFixture(recipe) && objective.fixturePin().equals(Job.fixturePin(recipe)),
				"pinned original non-holdout enchant recipe");
			final var uses = uses(objective, recipe);
			if (uses.isEmpty()) { return; }
			require(byDriver.putIfAbsent(objective.id(), uses) == null, "one original enchant member");
			for (var use : uses) { inputs.computeIfAbsent(use.profile(), unused -> new HashSet<>()).add(use.rank()); }
		});
		require(index.index().equals(entry(previousManifest, "index")), "unchanged accepted boundary");
		final var laws = new TreeMap<String, Forecast>();
		for (var group : inputs.entrySet())
		{
			final var profile = group.getKey();
			final var profession = PlayerClass.getPlayerClass(profile.profession());
			if (profession == null || profession.equalsOrChildOf(PlayerClass.INSPECTOR))
			{
				for (var rank : group.getValue())
				{ laws.put(new Use(0, profile, rank).key(), new Forecast("SUBCLASS_OR_UNKNOWN_BOOK", 0, 0, List.of())); }
				continue;
			}
			StockCombatTrainingCapture.auditBook058(profile.profession(), profile.level(), owner ->
			{
				for (var rank : group.getValue())
				{
					final var forecast = AcademyPreparedEnchant072.forecast(owner, SkillData.getInstance().getExactSkill(rank.skill(), rank.rank()));
					laws.put(new Use(0, profile, rank).key(), forecast);
				}
				return null;
			});
		}
		StockCombatTrainingCapture.requireDatabaseFree();
		Files.createDirectory(out);
		final var numericLaws = new TreeMap<String, String>();
		try (var references = writer(out.resolve(INPUTS)))
		{
			row(references, "actorSkillRank", "availability", "law");
			for (var item : laws.entrySet())
			{
				final var forecast = item.getValue();
				if (!forecast.available())
				{
					row(references, item.getKey(), forecast.rejection(), "-");
					continue;
				}
				final String value = law(forecast);
				final String pin = lawPin(value);
				final var previousValue = numericLaws.putIfAbsent(pin, value);
				require(previousValue == null || previousValue.equals(value), "one canonical enchant law");
				row(references, item.getKey(), "STOCK_CONDITIONAL", pin);
			}
		}
		try (var models = writer(out.resolve(LAWS)))
		{
			row(models, "law", "initialRank", "failureRank", "successPerStart", "chain");
			for (var item : numericLaws.entrySet()) { row(models, item.getKey(), item.getValue()); }
		}
		final var counts = new TreeMap<String, Integer>();
		final var seen = new HashSet<String>();
		int holdouts = 0;
		try (var input = reader(table(previous, previousManifest, FRONTIER)); var output = new BufferedWriter(new OutputStreamWriter(
			new GZIPOutputStream(Files.newOutputStream(out.resolve(FRONTIER), StandardOpenOption.CREATE_NEW)), StandardCharsets.UTF_8)))
		{
			final String head = input.readLine();
			require(head != null && head.startsWith("driver\tfixture\toriginalRequirement\tindependentBlind\t"), "source frontier columns");
			output.write(head + "\tacquisitionInputs\tacquisitionWork\tcombatAfterRank\n");
			for (String line; (line = input.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 12 && seen.add(f[0]), "one original driver row");
				if (f[3].equals("true")) { holdouts++; }
				final var uses = byDriver.remove(f[0]);
				if (uses == null)
				{
					output.write(line + "\t-\t-\tKEEP_ORIGINAL\n");
					continue;
				}
				require(f[3].equals("false") && AcademyObjectivePlan.decode(f[0]).fixturePin().equals(f[1]), "exact original member and untouched BLIND");
				final boolean available = uses.stream().allMatch(use -> laws.get(use.key()).available());
				final boolean reachable = available && uses.stream().allMatch(use -> laws.get(use.key()).success() > 0
					&& !laws.get(use.key()).steps().isEmpty()) && distinctSeats(uses);
				final String work = available ? "STOCK_DISTRIBUTION" : "NATIVE_ACQUISITION_REMAINS";
				final String combat = reachable ? CONDITIONED : "KEEP_ORIGINAL";
				counts.merge(work, 1, Integer::sum);
				counts.merge(combat, 1, Integer::sum);
				if (reachable && uses.stream().anyMatch(use -> laws.get(use.key()).success() < 1d / NATIVE_BUDGET_14D))
				{ counts.merge("oneRankExceeds14DayExpectedStarts", 1, Integer::sum); }
				row(output, line, uses.stream().map(use -> use.seat() + ":" + use.key()).collect(Collectors.joining(",")), work, combat);
			}
		}
		require(byDriver.isEmpty() && seen.size() == 319108 && holdouts == 26, "full scope and original independent BLIND");
		try (var summary = writer(out.resolve("summary.tsv")))
		{
			row(summary, SCHEMA);
			row(summary, "law", AcademyPreparedEnchant072.SCHEMA);
			row(summary, "sourceFrontier", args[4]);
			row(summary, "index", index.index());
			row(summary, "engine", args[6]);
			row(summary, "stock", args[7]);
			row(summary, "trainer", AcademyCampaign.trainerPin());
			row(summary, "originalDrivers", seen.size());
			row(summary, "originalIndependentHoldouts", holdouts);
			row(summary, "stockInputs", laws.size());
			row(summary, "distinctNumericLaws", numericLaws.size());
			row(summary, "state", "ACQUISITION_AND_COMBAT_SEPARATE_NO_QUALIFICATION");
			for (var item : counts.entrySet()) { row(summary, "drivers", item.getKey(), item.getValue()); }
			row(summary, "expectedStartsBudget", NATIVE_BUDGET_14D);
			row(summary, "withdrawnNativeJobs", 0);
			row(summary, "verifiedRows", 0);
			row(summary, "closedOriginalDrivers", 0);
			for (String file : List.of(FRONTIER, INPUTS, LAWS)) { row(summary, "fileSha256", file, digest(out.resolve(file))); }
		}
		System.out.printf("ACADEMY_ENCHANT_WORK bookProfiles=%d modelInputs=%d drivers=%s elapsedNs=%d%n",
			inputs.size(), laws.size(), counts, System.nanoTime() - start);
	}

	private static List<Use> uses(Objective objective, Recipe recipe)
	{
		final var setup = recipe.setup();
		if (setup == null) { return List.of(); }
		final var result = new ArrayList<Use>();
		for (var status : setup.statuses())
		{
			if (!status.acquire() || status.rank() < 100 || status.source() >= recipe.leftClasses().length + recipe.rightClasses().length)
			{ continue; }
			result.add(use(recipe, status.source(), status.id(), status.rank()));
		}
		if (objective.component() && objective.firstRank() >= 100 && objective.itemId() == 0 && objective.linkedSource().isEmpty())
		{ result.add(use(recipe, 0, objective.first(), objective.firstRank())); }
		return result.stream().distinct().toList();
	}

	private static Use use(Recipe recipe, int seat, int skill, int rank)
	{
		final int left = recipe.leftClasses().length;
		final var profile = seat < left ? new Profile(recipe.leftClasses()[seat], recipe.setup().left().get(seat).level())
			: new Profile(recipe.rightClasses()[seat - left], recipe.setup().right().get(seat - left).level());
		return new Use(seat, profile, new Rank(skill, rank));
	}

	private static boolean distinctSeats(List<Use> uses)
	{
		return uses.stream().map(use -> use.seat() + ":" + use.rank().skill()).distinct().count() == uses.size();
	}

	static List<AcademyScenario066.InitialRank> initialRanks(Objective objective, Recipe recipe, String inputs) throws IOException
	{
		final var ranks = uses(objective, recipe);
		require(!ranks.isEmpty() && distinctSeats(ranks)
			&& ranks.stream().map(use -> use.seat() + ":" + use.key()).collect(Collectors.joining(",")).equals(inputs),
			"exact enrolled prepared ranks");
		final var result = new ArrayList<AcademyScenario066.InitialRank>(ranks.size());
		for (var use : ranks)
		{
			final var rank = SkillData.getInstance().getExactSkill(use.rank().skill(), use.rank().rank());
			require(rank != null, "exact prepared stock rank");
			result.add(new AcademyScenario066.InitialRank(use.seat(), rank));
		}
		return List.copyOf(result);
	}

	private static String law(Forecast forecast)
	{
		final String chain = forecast.steps().stream().map(step -> step.previous() + ":" + step.rank() + ":" + step.winningRolls()
			+ ":" + step.sp() + ":" + step.adena() + ":" + step.book()).collect(Collectors.joining(","));
		return forecast.initialRank() + "\t" + forecast.failureRank() + "\t" + forecast.success() + "\t" + chain;
	}

	private static String lawPin(String value)
	{
		return PhantomCombatScenarioGenerator.digest(AcademyPreparedEnchant072.SCHEMA + "\n" + value);
	}

	static String availableLawPin(Forecast forecast)
	{
		return forecast.available() && !forecast.steps().isEmpty() && forecast.success() > 0 ? lawPin(law(forecast)) : "";
	}

	private static void nativeChecks(String[] args) throws Exception
	{
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
		final Path plan = AcademyCampaign.plain(Path.of(args[2]));
		final var fields = manifest(plan, args[3], SCHEMA);
		final Path stock = isolatedStock(root, entry(fields, "engine"), entry(fields, "stock")), geo = AcademyCampaign.plain(Path.of(args[5]));
		require(geo.startsWith(root) && !geo.equals(root) && AcademyCampaign.trainerPin().equals(entry(fields, "trainer"))
			&& Boolean.getBoolean("phantom.academy.basicAudit"), "isolated native authority and diagnostic frame");
		final var wanted = java.util.Set.of(args[7], args[8]);
		final var cases = new TreeMap<String, Case>();
		final var accepted = AcademyProgram070.visitDriverRecipes(Path.of(args[4]), objective -> wanted.contains(objective.id()), (objective, recipe) ->
		{
			if (!wanted.contains(objective.id())) { return; }
			require(recipe != null && !recipe.holdout() && objective.matchesFixture(recipe) && objective.fixturePin().equals(Job.fixturePin(recipe)),
				"pinned primary fixture for conditioned contrast");
			final var ranks = uses(objective, recipe);
			require(ranks.size() == 1 && AcademyBasicAttackModel.directDriver(objective), "single known rank for opening contrast");
			cases.put(objective.id(), new Case(objective, recipe, ranks));
		});
		require(accepted.index().equals(entry(fields, "index")) && cases.keySet().equals(wanted), "same accepted index and requested drivers");
		try (var input = reader(table(plan, fields, FRONTIER)))
		{
			final var admitted = new HashSet<String>();
			for (String line; (line = input.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				if (wanted.contains(f[0]) && f[14].equals(CONDITIONED)) { admitted.add(f[0]); }
			}
			require(admitted.equals(wanted), "requested contrast belongs to the sealed work plan");
		}
		final var requested = cases.values().stream().map(test -> test.uses().getFirst().key()).collect(Collectors.toSet());
		final var expectedLaws = new HashMap<String, String>();
		try (var input = reader(table(plan, fields, INPUTS)))
		{
			header(input, "actorSkillRank", "availability", "law");
			for (String line; (line = input.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				if (!requested.contains(f[0])) { continue; }
				require(f.length == 3 && f[1].equals("STOCK_CONDITIONAL") && f[2].matches("[a-f0-9]{64}")
					&& expectedLaws.putIfAbsent(f[0], f[2]) == null, "one model law for native contrast");
			}
		}
		require(expectedLaws.keySet().equals(requested), "all contrast laws sealed");
		table(plan, fields, LAWS);
		System.setProperty("phantom.academy.root", root.toString());
		AcademyActors.bootstrap(stock, geo);
		final var world = AcademyActors.idleBaseline();
		try (var log = writer(named(root, args[6] + ".tsv")))
		{
			row(log, "ACADEMY_ENCHANT_CONTRAST/1", args[3], AcademyOrdinaryGeometry.fingerprint(geo));
			for (var test : cases.values())
			{
				final var objective = test.objective();
				final var use = test.uses().getFirst();
				final var rank = SkillData.getInstance().getExactSkill(use.rank().skill(), use.rank().rank());
				contrast(log, test, use, rank, expectedLaws.get(use.key()));
				AcademyActors.requireIdle(world);
			}
			row(log, "verifiedRows", 0);
		}
	}

	private static void contrast(BufferedWriter log, Case test, Use use, org.l2jmobius.gameserver.model.skill.Skill rank, String lawPin)
		throws Exception
	{
		final long start = System.nanoTime();
		try (var scene = AcademyActors.open(test.recipe(), 0, test.objective().distance(), test.objective().weaponFamily(), test.recipe().setup().encounter()))
		{
			final var roster = new ArrayList<>(scene.left());
			roster.addAll(scene.right());
			final var owner = roster.get(use.seat());
			final var forecast = AcademyPreparedEnchant072.forecast(owner, rank);
			require(forecast.available() && !forecast.steps().isEmpty() && lawPin(law(forecast)).equals(lawPin),
				"native book and detached model agree on exact enchant law");
			final var first = forecast.steps().getFirst();
			final var firstRank = SkillData.getInstance().getExactSkill(rank.getId(), first.rank());
			final var outcome = AcademyAcquisition066.prepare(owner, firstRank);
			require(outcome.isEmpty() && owner.getKnownSkill(rank.getId()) == firstRank
				|| outcome.equals("NATIVE_ENCHANT_ROLL_FAILED") && owner.getSkillLevel(rank.getId()) == forecast.failureRank(),
				"native normal enchant returns one of the stock-law endpoints");
			row(log, "NATIVE_FIRST_STEP", test.objective().id(), use.key(), forecast.success(), first.chance(),
				outcome.isEmpty() ? "SUCCESS" : outcome, owner.getSkillLevel(rank.getId()), System.nanoTime() - start);
		}
		final AcademyScenario066.ConditionedObservation conditioned;
		try (var audit = AcademyImpact.requestBasicAudit())
		{
			conditioned = AcademyScenario066.observeWithInitialRanks(test.recipe(), test.objective(),
				List.of(new AcademyScenario066.InitialRank(use.seat(), rank)));
		}
		final var parts = conditioned.metrics().containsKey("basicAuditVersion") ? AcademyBasicAudit072.read(conditioned.metrics()).parts() : List.<AcademyBasicAudit072.Part>of();
		require(conditioned.initializedRanks() == 1 && parts.stream().allMatch(AcademyBasicAudit072::stockConditionMatches),
			"conditioned rank and any observed stock attack inputs");
		row(log, "CONDITIONED_COMBAT", test.objective().id(), use.key(), conditioned.outcome(), conditioned.initializedRanks(),
			conditioned.opening(), parts.size(), System.nanoTime() - start);
	}

	private static Path isolatedStock(Path root, String enginePin, String stockPin) throws IOException
	{
		final Path stock = AcademyCampaign.plain(Path.of("."));
		require(stock.startsWith(root) && !stock.equals(root) && AcademyKnowledge.enginePin().equals(enginePin)
			&& AcademyKnowledge.stockPin(stock, true).equals(stockPin), "pinned isolated stock and engine");
		return stock;
	}

	private static List<String> manifest(Path path, String pin, String schema) throws IOException
	{
		final Path file = AcademyCampaign.plain(path.resolve("summary.tsv"));
		require(digest(file).equals(pin), "exact data summary");
		final var lines = Files.readAllLines(file);
		require(!lines.isEmpty() && lines.getFirst().equals(schema), "exact data schema");
		return lines;
	}

	private static Path named(Path root, String name) throws IOException
	{
		require(name.matches("[a-z][a-z0-9-]{0,39}(\\.tsv)?"), "owned output name");
		return root.resolve(name);
	}

	private AcademyEnchantWork072() { }
}
