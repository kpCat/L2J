package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.*;

import java.io.IOException;
import java.io.BufferedWriter;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Supplier;
import java.util.zip.GZIPOutputStream;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.conditions.ConditionGameTime;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.AcademyEquipment066;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Route ordinary acquired, non-reactive passive observations through the stock calculator ownership view. */
public final class AcademyPassiveCalculatorWork072
{
	static final String SCOPE = "STOCK_PASSIVE_CALCULATOR_ON_ADMITTED_PAPERDOLL";
	private static final String SCHEMA = "ACADEMY_PASSIVE_CALCULATOR_WORK/1";
	private static final String WORK = "calculator-work.tsv.gz";
	private static final String[] COLUMNS = { "driver", "fixture", "rank", "observer", "equipment", "dayValues" };
	private record Inputs(String fixture, String rank) { }
	private record Read(String observer, String equipment, String values, boolean parity) { }
	private record Sample(String observer, String driver, String rank, int profession, String fixture, boolean matched) { }
	record Provider(String kind, String handler, String operation)
	{
		String suffix() { return "-1:EQUIPMENT:" + handler + ":PROVENANCE:" + operation + ":OWNER"; }
	}
	record Observer(String route, String equipment, Supplier<Map<String, Double>> snapshot, boolean option, boolean supplied,
		boolean playerOpponent, List<Provider> providers) { }

	public static void main(String[] args) throws Exception
	{
		if (args.length != 9 || !Boolean.getBoolean("phantom.academy.standalone"))
		{ throw new IllegalArgumentException("AcademyPassiveCalculatorWork072 <owned run> <output> <catalogue> <catalogue SHA>"
			+ " <previous work> <previous SHA> <programme> <engine SHA> <stock SHA>"); }
		DatabaseFactory.disableForProcess();
		try { compile(args); }
		finally { ThreadPool.shutdown(); }
	}

	private static void compile(String[] args) throws Exception
	{
		final long started = System.nanoTime();
		final var root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final var stock = AcademyCampaign.plain(Path.of("."));
		require(stock.startsWith(root) && !stock.equals(root) && args[1].matches("[a-z][a-z0-9-]{0,39}")
			&& AcademyKnowledge.enginePin().equals(args[7]) && AcademyKnowledge.stockPin(stock, true).equals(args[8]), "isolated passive stock");
		final var output = root.resolve(args[1]);
		require(!Files.exists(output, java.nio.file.LinkOption.NOFOLLOW_LINKS), "new passive numeric work");
		final Path catalogue = AcademyCampaign.plain(Path.of(args[2]));
		final var cat = manifest(catalogue, args[3]);
		final var before = AcademyCampaign.plain(Path.of(args[4]));
		final var work = manifest(before, args[5]);
		final String index = field(work, "index");
		// The catalogue selects original fixtures. The actual calculator and gear are read from the separately pinned model stock.
		require(work.getFirst().equals("ACADEMY_CURRICULUM_WORK/1") && field(work, "catalogue").equals(args[3])
			&& field(work, "sharedStockHitEngineStockGeo").startsWith(args[7] + "\t" + args[8] + "\t"),
			"same pinned passive curriculum and stock");
		final var programme = AcademyCampaign.plain(Path.of(args[6]));
		require(digest(AcademyCampaign.plain(programme.resolve("index.tsv"))).equals(index), "same accepted passive index");
		final var wanted = candidates(catalogue, cat, before, work);
		AcademyCampaign.loadCatalogueStock(stock, true);
		final var eligible = new HashMap<String, Boolean>();
		final var resolved = new TreeMap<String, Read>();
		final var seen = new HashSet<String>();
		final var probes = new TreeMap<String, List<Sample>>();
		final var routes = new AcademyEquipment066.AugmentRoutes();
		final var boundary = AcademyProgram070.visitDriverRecipes(programme, o -> wanted.containsKey(o.id()), (objective, recipe) ->
		{
			if (!wanted.containsKey(objective.id())) { return; }
			final var input = wanted.get(objective.id());
			require(seen.add(objective.id()) && objective.fixturePin().equals(input.fixture())
				&& input.rank().equals(objective.first() + ":" + objective.firstRank()), "exact ordinary passive recipe");
			if (!AcademyFactorizedPlan.passiveFixture(objective, recipe)) { return; }
			final var rank = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
			if (!eligible.computeIfAbsent(input.rank(), unused -> AcademyPassiveStats.calculatorDefinition(rank))) { return; }
			final int clazz = recipe.leftClasses()[0];
			try
			{
				final Read projected = read(objective, recipe, rank, routes, false, false);
				if (projected == null) { return; }
				resolved.put(objective.id(), projected);
				final var group = probes.computeIfAbsent(projected.observer(), unused -> new ArrayList<>());
				if (group.size() >= 2 || group.stream().anyMatch(s -> s.rank().equals(input.rank()) || s.profession() == clazz
					|| s.fixture().equals(input.fixture()))) { return; }
				final Read daylight = read(objective, recipe, rank, routes, false, true);
				final Read afterDark = read(objective, recipe, rank, routes, true, true);
				group.add(new Sample(projected.observer(), objective.id(), input.rank(), clazz, input.fixture(),
					daylight != null && afterDark != null && daylight.parity() && afterDark.parity()
					&& projected.equipment().equals(daylight.equipment()) && projected.values().equals(daylight.values())
					&& projected.equipment().equals(afterDark.equipment()) && projected.observer().equals(afterDark.observer())));
			}
			catch (AcademyActors.Unsupported refused)
			{
				if (refused.getSuppressed().length != 0) { throw new IOException("ACADEMY_PASSIVE_CALCULATOR_CLEANUP", refused); }
			}
			catch (Exception failure) { throw new IOException("ACADEMY_PASSIVE_CALCULATOR " + objective.id(), failure); }
		});
		require(boundary.index().equals(index) && seen.size() == wanted.size(), "all passive candidates checked");
		StockCombatTrainingCapture.requireDatabaseFree();
		final var supported = new HashSet<String>();
		probes.forEach((observer, samples) ->
		{
			if (corroborated(samples)) { supported.add(observer); }
		});
		Files.createDirectory(output);
		int ready = 0;
		try (var out = new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(output.resolve(WORK),
			StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)), StandardCharsets.UTF_8)))
		{
			row(out, (Object[]) COLUMNS);
			for (var entry : resolved.entrySet())
			{
				final var value = entry.getValue();
				if (!supported.contains(value.observer())) { continue; }
				final var input = wanted.get(entry.getKey());
				row(out, entry.getKey(), input.fixture(), input.rank(), value.observer(), value.equipment(), value.values());
				ready++;
			}
		}
		try (var out = writer(output.resolve("summary.tsv")))
		{
			row(out, SCHEMA);
			row(out, "catalogue", args[3]);
			row(out, "previousWork", args[5]);
			row(out, "index", index);
			row(out, "engine", args[7]);
			row(out, "stock", args[8]);
			row(out, "trainer", AcademyCampaign.trainerPin());
			row(out, "scope", SCOPE);
			row(out, "candidates", wanted.size());
			row(out, "prepared", resolved.size());
			row(out, "ready", ready);
			row(out, "nativeCombatJobs", 0);
			row(out, "verifiedRows", 0);
			row(out, "qualificationAndBlindCredit", 0);
			for (var list : probes.values())
			{
				for (var sample : list)
				{
					row(out, "sample", sample.observer(), sample.driver(), sample.rank(), sample.profession(), sample.fixture(), sample.matched());
				}
			}
			row(out, "fileSha256", WORK, digest(output.resolve(WORK)));
		}
		System.out.printf("ACADEMY_PASSIVE_CALCULATOR candidates=%d prepared=%d ready=%d observers=%d elapsedNs=%d%n",
			wanted.size(), resolved.size(), ready, supported.size(), System.nanoTime() - started);
	}

	private static Map<String, Inputs> candidates(Path catalogue, List<String> cat, Path previous, List<String> work) throws IOException
	{
		final var residual = new HashSet<String>();
		try (var in = reader(table(previous, work, "work-by-driver.tsv.gz")))
		{
			header(in, "driver", "fixture", "originalRequirement", "independentBlind", "family", "nextWork", "numericScope", "nativeResidual", "evidenceSha");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				if (f[5].equals("EXACT_NATIVE_DISCOVERY") && f[4].equals("-") && f[3].equals("false"))
				{ require(residual.add(f[0]), "unique native fallback"); }
			}
		}
		final var result = new HashMap<String, Inputs>();
		try (var in = reader(table(catalogue, cat, "drivers.tsv.gz")))
		{
			header(in, "driver", "fixture", "levelMin", "levelMax", "distance", "source", "firstRank", "secondRank",
				"definitionObligation", "contextObligation", "candidateRules", "nativeObligation", "diagnosticFamily", "geometryWitness");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				if (residual.contains(f[0]) && f[5].equals("ACTION") && f[6].equals(f[7]) && !f[13].equals("-")
					&& (f[10].equals("[RANK_DEFINITION]") || f[10].equals("[RANK_DEFINITION, PASSIVE_STATS]")))
				{ require(result.putIfAbsent(f[0], new Inputs(f[1], f[6])) == null, "unique ordinary passive candidate"); }
			}
		}
		return result;
	}

	private static Read read(Objective objective, Recipe recipe, Skill rank, AcademyEquipment066.AugmentRoutes routes, boolean night,
		boolean parity) throws Exception
	{
		return ConditionGameTime.withStockCaptureNight(night, () ->
			AcademyActors.readDetachedPassiveOwner(recipe, objective.distance(), objective.weaponFamily(), routes, actor ->
			{
				final var observer = observer(actor, recipe, rank);
				if (observer == null) { return null; }
				final var estimate = AcademyPassiveStats.calculatorContrast(actor, rank, observer.snapshot());
				if (estimate.isEmpty()) { return null; }
				final var result = estimate.orElseThrow();
				final boolean matched = !parity || parity(actor, rank, observer.snapshot(), observer.equipment(), result);
				final var weapon = actor.getActiveWeaponItem();
				return new Read(observer.route(), observer.equipment(), new AcademyPassiveStats.FixtureResult("MODEL", observer.equipment(),
					weapon == null ? 0 : weapon.getId(), result).values(), matched);
			}));
	}

	static Observer observer(Player actor, Recipe recipe, Skill rank)
	{
		final var gear = recipe.setup().left().getFirst().gear();
		final var option = AcademyEquipment066.optionGrant(gear, rank);
		final var set = AcademyEquipment066.setGrant(gear, rank);
		final var item = AcademyEquipment066.itemGrant(gear, rank);
		if (actor.getKnownSkill(rank.getId()) != rank || option != null && option.item(actor) == null
			|| set != null && !set.active(actor) || item != null && item.item(actor) == null) { return null; }
		final boolean expanded = set != null || item != null;
		final boolean pvp = expanded && recipe.rightClasses().length > 0;
		final String route = expanded ? pvp ? "EQUIPMENT_PVP" : "EQUIPMENT_PVE"
			: option != null ? "AUGMENT" : gear != null ? "PAPERDOLL" : "CLASS_BOOK";
		final boolean traits = AcademyPassiveStats.traitDefinition(rank);
		return new Observer(route + (traits ? "/TRAIT_STATE" : AcademyPassiveStats.stockDefinition(rank) ? "/LEGACY_STATS" : "/EXTRA_STATS"),
			AcademyMechanics.equipmentFingerprint(actor), () -> AcademyScenario066.passiveStats(actor, option != null, expanded, pvp, traits),
			option != null, expanded, pvp, providers(option, set, item));
	}

	static List<Provider> providers(AcademyEquipment066.EquippedOption option, AcademyEquipment066.EquippedSet set,
		AcademyEquipment066.EquippedItemRank item)
	{
		final var providers = new ArrayList<Provider>();
		if (option != null)
		{
			providers.add(new Provider(option.piece().augment() == null ? "ENCHANT_OPTION" : "AUGMENT",
				"Option" + option.optionId(), "RANK_EQUIPPED"));
		}
		if (set != null) { providers.add(new Provider("SET", "ArmorSet" + set.set().getChestId(), set.bonus().name())); }
		if (item != null)
		{
			providers.add(new Provider("ITEM", "Item" + item.piece().id(),
				item.rank().minimumEnchant() == 0 ? "RANK_EQUIPPED" : "RANK_ENCHANT_4"));
		}
		return List.copyOf(providers);
	}

	private static boolean parity(Player actor, Skill rank, Supplier<Map<String, Double>> snapshot, String equipment,
		AcademyPassiveStats.Contrast estimate)
	{
		final var nativeValues = AcademyPassiveStats.compare(actor, rank, snapshot, r -> actor.addSkill(r, false));
		return estimate.equals(nativeValues) && actor.getKnownSkill(rank.getId()) == rank
			&& equipment.equals(AcademyMechanics.equipmentFingerprint(actor)) && estimate.with().equals(snapshot.get());
	}

	record Ready(String fixture, String observer, boolean changed) { }

	static Map<String, Ready> ready(Path root, String pin, String catalogue, String index, String stockLaws) throws IOException
	{
		final var rows = manifest(root, pin);
		require(rows.getFirst().equals(SCHEMA) && field(rows, "catalogue").equals(catalogue) && field(rows, "index").equals(index)
			&& field(rows, "engine").equals(AcademyKnowledge.enginePin()) && stockLaws.endsWith("\t" + field(rows, "stock"))
			&& field(rows, "scope").equals(SCOPE) && rows.contains("verifiedRows\t0") && rows.contains("qualificationAndBlindCredit\t0"),
			"same passive calculator model and stock");
		final var witnessed = new HashMap<String, List<Sample>>();
		for (String line : rows)
		{
			if (!line.startsWith("sample\t")) { continue; }
			final var f = line.split("\t", -1);
			require(f.length == 7 && f[3].matches("[0-9]+:[0-9]+") && f[5].matches("[0-9a-f]{64}")
				&& (f[6].equals("true") || f[6].equals("false")), "passive calculator evidence");
			witnessed.computeIfAbsent(f[1], unused -> new ArrayList<>())
				.add(new Sample(f[1], f[2], f[3], Integer.parseInt(f[4]), f[5], Boolean.parseBoolean(f[6])));
		}
		final var result = new HashMap<String, Ready>();
		try (var in = reader(table(AcademyCampaign.plain(root), rows, WORK)))
		{
			header(in, COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == COLUMNS.length && f[1].matches("[0-9a-f]{64}") && f[4].matches("[0-9a-f]{64}")
					&& corroborated(witnessed.getOrDefault(f[3], List.of()))
					&& result.putIfAbsent(f[0], new Ready(f[1], f[3], changed(f[5]))) == null,
					"model row with matched observer");
			}
		}
		require(result.size() == Integer.parseInt(field(rows, "ready")), "passive calculator work count");
		return result;
	}

	private static boolean changed(String values) throws IOException
	{
		boolean changed = false;
		final var names = new java.util.HashSet<String>();
		for (String entry : values.split(";", -1))
		{
			final String[] fields = entry.split(":", -1);
			require(fields.length == 3 && fields[0].matches("[A-Z][A-Z0-9_]*") && names.add(fields[0]), "stock contrast stat");
			try
			{
				final double before = Double.valueOf(fields[1]), after = Double.valueOf(fields[2]);
				require(Double.toHexString(before).equals(fields[1]) && Double.toHexString(after).equals(fields[2])
					&& Double.isFinite(before) && Double.isFinite(after), "canonical finite stock contrast");
				changed |= before != after;
			}
			catch (NumberFormatException invalid) { throw new IOException("Invalid passive calculator stat", invalid); }
		}
		return changed;
	}

	private static List<String> manifest(Path root, String pin) throws IOException
	{
		final var file = AcademyCampaign.plain(AcademyCampaign.plain(root).resolve("summary.tsv"));
		require(digest(file).equals(pin), "exact calculator input summary");
		return Files.readAllLines(file);
	}

	private static boolean corroborated(List<Sample> samples)
	{
		if (samples.size() != 2) { return false; }
		final var first = samples.getFirst();
		final var second = samples.getLast();
		return first.matched() && second.matched() && first.profession() != second.profession() && !first.rank().equals(second.rank())
			&& !first.driver().equals(second.driver()) && !first.fixture().equals(second.fixture());
	}

	private static String field(List<String> rows, String name) throws IOException { return AcademyDiscoveryProbe072.entry(rows, name); }

	private AcademyPassiveCalculatorWork072() { }
}
