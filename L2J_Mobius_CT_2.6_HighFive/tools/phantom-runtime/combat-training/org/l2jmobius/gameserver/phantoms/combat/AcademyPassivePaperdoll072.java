package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.*;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.field;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.manifest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyEnchantWork072.PassiveEntry;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.AcademyEquipment066;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Resolve deterministic opening observations for remaining passive ranks supplied by exact stock equipment. */
public final class AcademyPassivePaperdoll072
{
	static final String WORK = "MODEL_ON_EXACT_PAPERDOLL_PASSIVE";
	static final String PROGRAM_WORK = "MODEL_ON_STOCK_PASSIVE_CALCULATOR";
	static final String PREPARED_PROGRAM_WORK = "MODEL_ON_PREPARED_PASSIVE_CALCULATOR";
	private static final String SCHEMA = "ACADEMY_PASSIVE_PAPERDOLL_WORK/1";
	private static final String PROGRAM_SCHEMA = "ACADEMY_PASSIVE_CALCULATOR_PROGRAM_WORK/1";
	private static final String PREPARED_PROGRAM_SCHEMA = "ACADEMY_PREPARED_PASSIVE_CALCULATOR_PROGRAM_WORK/1";
	private static final String BOOK_SCHEMA = "ACADEMY_CLASS_BOOK_PASSIVE_PROGRAM_WORK/1";
	private static final String BOOK_SCOPE = "STOCK_CLASS_BOOK_CALCULATOR_OR_TRAIT_STATE";
	private static final String INACTIVE_SCHEMA = "ACADEMY_PREPARED_INACTIVE_PASSIVE_WORK/1";
	private static final String REMAINING_SCHEMA = "ACADEMY_REMAINING_PASSIVE_CALCULATORS/1";
	private static final String INACTIVE_SCOPE = "INSTALLED_CALCULATOR_PROGRAM_DISABLED_BY_PAPERDOLL";
	private static final String INACTIVE_OUTCOME = "UNSUPPORTED_STOCK_PASSIVE_INACTIVE";
	private static final String MEMBERS = "members.tsv";
	private static final String NATIVE = "native.tsv";
	private static final int MAX_NATIVE_CHECKS = 8;
	private static final int MAX_PROGRAM_NATIVE_CHECKS = 12;
	private record Member(Objective objective, Recipe recipe, AcademyPassiveExact072.Projection projection, PassiveEntry acquisition) { }
	private record EquipmentInput(int profession, AcademyScenarioSpec.Actor owner, WeaponType weapon,
		boolean playerOpponent, int skill, int rank, long presetSeed) { }
	record Opening(String fixture, String family, String paperdoll, String work, String values, String acquisitionLaw) { }
	enum Mode
	{
		EQUIPMENT(SCHEMA, WORK, MAX_NATIVE_CHECKS),
		PROGRAM(PROGRAM_SCHEMA, PROGRAM_WORK, MAX_PROGRAM_NATIVE_CHECKS),
		PREPARED(PREPARED_PROGRAM_SCHEMA, PREPARED_PROGRAM_WORK, MAX_PROGRAM_NATIVE_CHECKS),
		BOOK(BOOK_SCHEMA, "MODEL_ON_STOCK_CLASS_BOOK_PROGRAM", MAX_PROGRAM_NATIVE_CHECKS),
		INACTIVE(INACTIVE_SCHEMA, "MODEL_ON_INACTIVE_PREPARED_PASSIVE", MAX_PROGRAM_NATIVE_CHECKS),
		REMAINING(REMAINING_SCHEMA, "MODEL_ON_COMPLETE_PASSIVE_PROGRAM", 24);

		final String schema;
		final String work;
		final int checks;

		Mode(String schema, String work, int checks)
		{
			this.schema = schema;
			this.work = work;
			this.checks = checks;
		}

		boolean prepared() { return this == PREPARED || this == INACTIVE; }
	}

	public static void main(String[] args)
	{
		int exit = 1;
		try
		{
			compile(args);
			exit = 0;
		}
		catch (Exception | LinkageError failure) { failure.printStackTrace(System.err); }
		finally
		{
			ThreadPool.shutdown();
			System.exit(exit);
		}
	}

	private static void compile(String[] args) throws Exception
	{
		final boolean inactive = args.length == 11 && args[8].equals("--stock-prepared-inactive");
		final boolean prepared = inactive || args.length == 11 && args[8].equals("--stock-prepared-program");
		final boolean book = args.length == 9 && args[8].equals("--stock-class-book");
		final boolean remaining = args.length == 9 && args[8].equals("--remaining-calculators");
		final boolean program = prepared || remaining || args.length == 9 && args[8].equals("--stock-program");
		require(Boolean.getBoolean("phantom.academy.standalone") && (args.length == 8 || program || book) && args[1].matches("[a-z][a-z0-9-]{0,39}"),
			"<owned run> <output> <catalogue> <catalogue SHA> <queue> <queue SHA> <programme> <owned geo>"
				+ " [--stock-program | --stock-class-book | --stock-prepared-program <enchant work> <enchant SHA>"
				+ " | --stock-prepared-inactive <enchant work> <enchant SHA> | --remaining-calculators]");
		final Mode mode = inactive ? Mode.INACTIVE : prepared ? Mode.PREPARED : book ? Mode.BOOK
			: remaining ? Mode.REMAINING : program ? Mode.PROGRAM : Mode.EQUIPMENT;
		final String schema = mode.schema;
		DatabaseFactory.disableForProcess();
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0])), output = root.resolve(args[1]);
		final Path stock = AcademyCampaign.plain(Path.of(".")), geo = AcademyCampaign.plain(Path.of(args[7]));
		require(stock.startsWith(root) && !root.equals(stock) && geo.startsWith(root) && !root.equals(geo), "owned stock and geometry");
		final String engine = AcademyKnowledge.enginePin(), data = AcademyKnowledge.stockPin(stock, true), geometry = AcademyOrdinaryGeometry.fingerprint(geo);
		final String environment = String.join("\t", engine, data, geometry);
		final Path catalogue = Path.of(args[2]), queue = Path.of(args[4]), programme = Path.of(args[6]);
		final var cat = manifest(catalogue, args[3], "ACADEMY_FACTORIZED_PLAN/25");
		final var agenda = manifest(queue, args[5], remaining ? "ACADEMY_CANDIDATE_NATIVE_FRONTIER_FULL/2" : "ACADEMY_FACTORIZED_QUEUE/1");
		final String index = field(agenda, "index");
		require(field(agenda, remaining ? "stockCataloguePin" : "catalogue").equals(args[3]) && field(agenda, "environment").equals(environment)
			&& field(cat, "ordinaryGeometryGeo").equals(geometry), "same stock, catalogue and geometry");
		final var placements = AcademyPassiveWork072.readGeometry(table(catalogue, cat, AcademyOrdinaryGeometry.FILE),
			field(cat, "engine"), field(cat, "stock"), geometry, index);
		final var acceptedHistory = AcademyProgram070.observedDriversAt(programme, index);
		final var fresh = remaining ? remainingFixtures(queue, agenda, acceptedHistory)
			: freshFixtures(table(queue, agenda, "driver-agenda.tsv.gz"), book || inactive);
		if (remaining) { fresh.values().removeAll(protectedFixtures(table(catalogue, cat, "holdout-references.tsv"))); }
		fresh.keySet().removeAll(acceptedHistory);
		final var acquisitions = prepared ? preparedEntries(Path.of(args[9]), args[10], index, engine, data, fresh) : Map.<String, PassiveEntry>of();
		if (prepared) { fresh.keySet().retainAll(acquisitions.keySet()); }
		final var candidates = openingCandidates(table(catalogue, cat, "drivers.tsv.gz"), fresh, placements);
		System.setProperty("phantom.academy.root", root.toString());
		AcademyActors.bootstrap(stock, geo);
		if (remaining)
		{
			candidates.keySet().removeIf(id ->
			{
				final var objective = AcademyObjectivePlan.decode(id);
				final var rank = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
				return rank == null || !rank.isPassive();
			});
		}
		final int requested = candidates.size();
		final var idle = AcademyActors.idleBaseline();
		final Map<String, List<Member>> groups = new TreeMap<>();
		final Map<String, Integer> residual = new TreeMap<>();
		final Map<EquipmentInput, Optional<AcademyPassiveExact072.Projection>> computed = new HashMap<>();
		final var augmentRoutes = new AcademyEquipment066.AugmentRoutes();
		final long started = System.nanoTime();
		final var baseline = AcademyProgram070.visitDriverRecipes(programme, o -> candidates.containsKey(o.id()), (objective, recipe) ->
		{
			final String fixture = candidates.remove(objective.id());
			if (fixture == null) { return; }
			require(recipe != null && fixture.equals(objective.fixturePin()) && objective.matchesFixture(recipe), "same original owner fixture");
			if (!AcademyFactorizedPlan.passiveFixture(objective, recipe) || !recipe.loadout().equals("ordinary"))
			{ residual.merge("FIXTURE", 1, Integer::sum); return; }
			final var setup = recipe.setup();
			if (!setup.equals(new AcademyScenarioSpec(setup.left(), setup.right(), setup.npcs())))
			{ residual.merge("FIXTURE", 1, Integer::sum); return; }
			final var owner = setup.left().getFirst();
			final var gear = owner.gear();
			final var rank = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
			if (book && !bookFixture(objective, recipe)) { residual.merge("NOT_CLASS_BOOK_FIXTURE", 1, Integer::sum); return; }
			if (mode == Mode.EQUIPMENT && gear == null) { residual.merge("PRESET", 1, Integer::sum); return; }
			if (owner.beastShots() != null || objective.distance() < 1) { residual.merge("FIXTURE", 1, Integer::sum); return; }
			final boolean calculate = (program || book) && (!(book || remaining) || !AcademyPassiveStats.traitDefinition(rank));
			if (rank == null || (rank.getLevel() >= 100) != prepared || prepared && gear != null || (calculate ? AcademyPassiveStats.program(rank).isEmpty()
				: !(AcademyPassiveStats.calculatorDefinition(rank) || AcademyPassiveStats.traitDefinition(rank))))
			{ residual.merge("DEFINITION_OR_OBSERVED_FIELDS", 1, Integer::sum); return; }
			if (mode == Mode.EQUIPMENT && AcademyEquipment066.optionGrant(gear, rank) == null && AcademyEquipment066.itemGrant(gear, rank) == null
				&& AcademyEquipment066.setGrant(gear, rank) == null)
			{ residual.merge("EQUIPMENT_RANK_NOT_ATTESTED", 1, Integer::sum); return; }
			try
			{
				final var acquisition = acquisitions.get(objective.id());
				// Exact equipment preparation uses the ordered paperdoll directly, without the generated loadout RNG.
				final var input = new EquipmentInput(recipe.leftClasses()[0], owner, objective.weaponFamily(),
					recipe.rightClasses().length > 0, rank.getId(), rank.getLevel(), gear == null ? recipe.fixtureSeed() : 0L);
				var evaluation = computed.get(input);
				if (evaluation == null)
				{
					final var prediction = calculate ? AcademyPassiveExact072.predictProgram(recipe, objective, rank, augmentRoutes, acquisition)
						: AcademyPassiveExact072.predict(recipe, objective, rank, augmentRoutes);
					evaluation = prediction != null && prediction.day() != null && prediction.day().equals(prediction.night())
						? Optional.of(prediction.day()) : Optional.empty();
					computed.put(input, evaluation);
				}
				if (evaluation.isEmpty())
				{ residual.merge("DETACHED_ACTOR_OR_LIGHT_PHASE", 1, Integer::sum); return; }
				final var projection = evaluation.get();
				if (mode == Mode.EQUIPMENT && projection.providers().isEmpty() || book && !projection.providers().isEmpty())
				{ residual.merge("EQUIPMENT_RANK_NOT_ATTESTED", 1, Integer::sum); return; }
				final boolean disabled = projection.inactive();
				final boolean unchanged = projection.contrast().without().equals(projection.contrast().with());
				if (projection.dependency().isEmpty() || projection.dependency().contains("OTHER")
					|| (inactive ? !disabled : unchanged && !(remaining && disabled)))
				{ residual.merge(inactive ? "INACTIVITY_NOT_PROVEN" : "NO_OBSERVED_CHANGE", 1, Integer::sum); return; }
				final String providers = projection.providers().stream().map(p -> p.kind() + "-" + p.operation()).sorted()
					.collect(java.util.stream.Collectors.joining("+"));
				final String equipment = gear == null ? "PRESET" : gear.shot().name();
				final String source = book || remaining && providers.isEmpty() ? "CLASS_BOOK" : prepared ? "PREPARED_CLASS_BOOK"
					: providers.isEmpty() ? "ACQUIRED_RANK" : providers;
				final String family = (remaining ? disabled ? "INACTIVE/" : "ACTIVE/" : "")
					+ objective.domain() + "/" + equipment + "/" + source + "/" + projection.dependency();
				groups.computeIfAbsent(family, unused -> new ArrayList<>()).add(new Member(objective, recipe, projection, acquisition));
			}
			catch (Exception failure) { throw new IOException("Exact passive paperdoll " + objective.id(), failure); }
		});
		require(candidates.isEmpty() && baseline.index().equals(index), "same accepted catalogue");
		AcademyActors.requireIdle(idle);
		final long modelNanos = System.nanoTime() - started;
		final var reserved = reserve(groups, mode.checks);
		Files.createDirectory(output);
		final var matched = new HashSet<String>();
		try (var out = writer(output.resolve(NATIVE)))
		{
			row(out, schema, index, args[5], AcademyCampaign.trainerPin());
			if (prepared) { row(out, "family", "role", "driver", "fixture", "seed", "outcome", "matched", "sceneNanos", "acquisitionLaw"); }
			else { row(out, "family", "role", "driver", "fixture", "seed", "outcome", "matched", "sceneNanos"); }
			for (var family : reserved.entrySet())
			{
				boolean pass = true;
				for (int i = 0; i < family.getValue().size(); i++)
				{
					final var member = family.getValue().get(i);
					final String role = i == 0 ? "REPRESENTATIVE" : "INDEPENDENT_BOUNDARY";
					final long seed = sampleSeed(schema, family.getKey(), role, member.objective().fixturePin());
					final var recipe = Job.schedule(member.recipe(), seed, member.recipe().durationSeconds(), false, false);
					final long begin = System.nanoTime();
					final var observed = switch (mode)
					{
						case PREPARED, INACTIVE -> AcademyScenario066.observePreparedPassive(recipe, member.objective(), member.acquisition(), true);
						case PROGRAM -> AcademyScenario066.observePassiveProgram(recipe, member.objective());
						case EQUIPMENT -> AcademyScenario066.runBootstrapped(recipe, member.objective(), 0, AcademyKnowledge.empty(), () -> false, true);
						case BOOK, REMAINING -> member.projection().observer().endsWith("/TRAIT_STATE")
							? AcademyScenario066.runBootstrapped(recipe, member.objective(), 0, AcademyKnowledge.empty(), () -> false, true)
							: AcademyScenario066.observePassiveProgram(recipe, member.objective());
					};
					final var values = observed.opening() == null ? Map.<String, Double>of()
						: AcademyAdaptivePlanner.componentValues(member.objective(), observed);
					final boolean matches = inactive || remaining && member.projection().inactive()
						? observed.outcome().equals(INACTIVE_OUTCOME) && observed.atoms().isEmpty()
						&& observed.metrics().getOrDefault(AcademyPassiveExact072.inactiveMarker(member.objective().fixturePin(), member.projection()), 0d) == 1d
						: AcademyPassiveFamily072.matches(member.objective(), member.projection(), observed, values)
							&& matchesCalculatedChanges(member, observed);
					pass &= matches;
					final var cells = new ArrayList<>(List.of(family.getKey(), role, member.objective().id(),
						member.objective().fixturePin(), Long.toString(seed), observed.outcome(), Boolean.toString(matches),
						Long.toString(System.nanoTime() - begin)));
					if (prepared) { cells.add(member.acquisition().law()); }
					row(out, cells.toArray());
					AcademyActors.requireIdle(idle);
				}
				if (pass) { matched.add(family.getKey()); }
			}
		}
		StockCombatTrainingCapture.requireDatabaseFree();
		int openings = 0;
		try (var out = writer(output.resolve(MEMBERS)))
		{
			if (prepared) { row(out, "driver", "fixture", "family", "paperdoll", "values", "acquisitionLaw"); }
			else { row(out, "driver", "fixture", "family", "paperdoll", "values"); }
			for (String family : new java.util.TreeSet<>(matched))
			{
				for (var member : groups.get(family))
				{
					final var p = member.projection();
					final var values = new AcademyPassiveStats.FixtureResult("MODEL", p.equipment(), 0, p.contrast());
					if (prepared)
					{ row(out, member.objective().id(), member.objective().fixturePin(), family, p.equipment(), values.values(), member.acquisition().law()); }
					else { row(out, member.objective().id(), member.objective().fixturePin(), family, p.equipment(), values.values()); }
					openings++;
				}
			}
		}
		try (var out = writer(output.resolve("summary.tsv")))
		{
			row(out, schema);
			if (program) { row(out, "scope", inactive ? INACTIVE_SCOPE : "REGISTERED_PASSIVE_STOCK_CALCULATOR"); }
			if (book) { row(out, "scope", BOOK_SCOPE); }
			if (prepared) { row(out, "enchantWork", args[10]); }
			row(out, "index", index);
			row(out, "catalogue", args[3]);
			row(out, "inputQueue", args[5]);
			row(out, "environment", environment);
			row(out, "trainer", AcademyCampaign.trainerPin());
			row(out, "freshCandidates", requested);
			row(out, "guardedEvaluations", groups.values().stream().mapToInt(List::size).sum());
			row(out, "distinctEquipmentInputsEvaluated", computed.size());
			row(out, "candidateFamilies", groups.size());
			row(out, "matchedFamilies", matched.size());
			row(out, "nativeChecks", 2 * reserved.size());
			row(out, "modelOpeningObservations", openings);
			row(out, "modelPreparationAndEvaluationNanos", modelNanos);
			row(out, "verifiedRows", 0);
			row(out, "qualificationAndBlindCredit", 0);
			for (var reason : residual.entrySet()) { row(out, "originalWorkRetained", reason.getKey(), reason.getValue()); }
			for (String file : List.of(MEMBERS, NATIVE)) { row(out, "fileSha256", file, digest(output.resolve(file))); }
		}
		System.out.printf("ACADEMY_PASSIVE_PAPERDOLL candidates=%d families=%d matched=%d native=%d modelOpenings=%d%n",
			requested, groups.size(), matched.size(), 2 * reserved.size(), openings);
	}

	private static boolean matchesCalculatedChanges(Member member, AcademyCampaign.Result observed)
	{
		final var contrast = member.projection().contrast();
		final var changed = new HashSet<String>();
		for (var entry : contrast.with().entrySet())
		{
			if (!entry.getValue().equals(contrast.without().get(entry.getKey()))) { changed.add(entry.getKey()); }
		}
		for (var atom : observed.atoms())
		{
			if (!atom.phase().equals("PAIRED")) { continue; }
			final String operation = atom.operation();
			if (!changed.remove(operation) || atom.before() != contrast.without().get(operation)
				|| atom.after() != contrast.with().get(operation)) { return false; }
		}
		return changed.isEmpty();
	}

	private static Map<String, List<Member>> reserve(Map<String, List<Member>> groups, int maxChecks)
	{
		final var reserved = new TreeMap<String, List<Member>>();
		final var order = Comparator.comparingInt((Member m) -> m.recipe().level()).thenComparing(m -> m.objective().id());
		for (var entry : groups.entrySet().stream().sorted(Comparator.<Map.Entry<String, List<Member>>>comparingInt(e -> e.getValue().size())
			.reversed().thenComparing(Map.Entry::getKey)).toList())
		{
			if (reserved.size() * 2 == maxChecks) { break; }
			final var ordered = entry.getValue().stream().sorted(order).toList();
			final var first = ordered.getFirst();
			final boolean levelsVary = ordered.getLast().recipe().level() != first.recipe().level();
			final boolean ranksVary = ordered.stream().anyMatch(m -> differentRank(first, m));
			final boolean classesVary = ordered.stream().anyMatch(m -> m.recipe().leftClasses()[0] != first.recipe().leftClasses()[0]);
			final boolean paperdollsVary = ordered.stream().anyMatch(m -> !m.projection().equipment().equals(first.projection().equipment()));
			ordered.reversed().stream().filter(m -> !m.objective().fixturePin().equals(first.objective().fixturePin())
				&& (!classesVary || m.recipe().leftClasses()[0] != first.recipe().leftClasses()[0])
				&& (!levelsVary || m.recipe().level() != first.recipe().level()) && (!ranksVary || differentRank(first, m))
				&& (!paperdollsVary || !m.projection().equipment().equals(first.projection().equipment())))
				.findFirst().ifPresent(last -> reserved.put(entry.getKey(), List.of(first, last)));
		}
		return reserved;
	}

	private static boolean differentRank(Member left, Member right)
	{
		return left.objective().first() != right.objective().first() || left.objective().firstRank() != right.objective().firstRank();
	}

	static boolean bookFixture(Objective objective, Recipe recipe)
	{
		return AcademyFactorizedPlan.passiveFixture(objective, recipe) && objective.selector().isEmpty() && objective.rightSize() == 1
			&& (objective.domain() == 'o' || objective.domain() == 'p') && objective.first() > 0
			&& objective.firstRank() > 0 && objective.firstRank() < 100 && recipe.loadout().equals("ordinary")
			&& recipe.setup().left().getFirst().gear() == null && recipe.setup().left().getFirst().beastShots() == null
			&& recipe.setup().equals(new AcademyScenarioSpec(recipe.setup().left(), recipe.setup().right(), recipe.setup().npcs()));
	}

	private static long sampleSeed(String schema, String family, String role, String fixture)
	{
		final String pin = PhantomCombatScenarioGenerator.digest(String.join("\n", schema, family, role, fixture));
		return Long.parseUnsignedLong(pin.substring(0, 16), 16);
	}

	private static Map<String, String> remainingFixtures(Path frontier, List<String> fields, Set<String> observed) throws IOException
	{
		final var fresh = new HashMap<String, String>();
		final Set<String> lanes = Set.of("PASSIVE_CALCULATOR_WITH_NATIVE_RESIDUAL", "STOCK_PASSIVE_WITH_ADMISSION_GUARD");
		try (var in = reader(table(frontier, fields, "native-work.tsv.gz")))
		{
			header(in, "shard", "objective", "phase", "openingWork");
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] row = line.split("\t", -1);
				require(row.length == 4, "sealed residual native row");
				if (!row[2].equals("NATIVE") || !lanes.contains(row[3]) || observed.contains(row[1])
					|| !AcademyProgram070.driver(row[1]).equals(row[1])) { continue; }
				final var objective = AcademyObjectivePlan.decode(row[1]);
				if (objective.first() <= 0 || objective.firstRank() >= 100 || !objective.selector().isEmpty()
					|| !objective.blindFixturePin().isEmpty() || objective.itemId() != 0 || !objective.linkedSource().isEmpty()) { continue; }
				require(fresh.putIfAbsent(row[1], objective.fixturePin()) == null, "one fresh unresolved passive candidate");
			}
		}
		return fresh;
	}

	private static Set<String> protectedFixtures(Path holdouts) throws IOException
	{
		final var protectedFixtures = new HashSet<String>();
		int count = 0;
		try (var in = reader(holdouts))
		{
			header(in, "driver", "immutableFixturePin");
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] row = line.split("\t", -1);
				require(row.length == 2 && row[1].matches("[a-f0-9]{64}"), "immutable holdout reference");
				final var objective = AcademyObjectivePlan.decode(row[0]);
				require(objective.blindFixturePin().equals(row[1]), "same original holdout");
				protectedFixtures.add(objective.fixturePin());
				protectedFixtures.add(row[1]);
				count++;
			}
		}
		require(count == AcademyProgram070.HOLDOUT_COUNT, "all independent holdouts");
		return protectedFixtures;
	}

	private static Map<String, String> freshFixtures(Path queue, boolean book) throws IOException
	{
		final var fresh = new HashMap<String, String>();
		final var protectedFixtures = new HashSet<String>();
		int total = 0, holdouts = 0;
		try (var in = reader(queue))
		{
			require(in.readLine().startsWith("driver\tfixture\toriginalRequirement\tindependentBlind\topeningWork\tacceptedNativeMeasurement\t"),
				"exact opening queue columns");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", 7);
				require(f.length == 7 && (f[3].equals("true") || f[3].equals("false")), "original opening row");
				total++;
				if (f[3].equals("true"))
				{
					holdouts++;
					if (book)
					{
						protectedFixtures.add(f[1]);
						protectedFixtures.add(AcademyObjectivePlan.decode(f[0]).blindFixturePin());
					}
				}
				if (f[4].equals("EXACT_NATIVE_DISCOVERY"))
				{ require(f[3].equals("false") && f[5].equals("false") && fresh.putIfAbsent(f[0], f[1]) == null, "fresh exact discovery only"); }
			}
		}
		require(total == AcademyProgram070.DRIVER_COUNT && holdouts == AcademyProgram070.HOLDOUT_COUNT, "complete original queue");
		fresh.values().removeAll(protectedFixtures);
		return fresh;
	}

	private static Map<String, PassiveEntry> preparedEntries(Path work, String pin, String index, String engine, String stock,
		Map<String, String> fresh) throws IOException
	{
		final var fields = manifest(work, pin, AcademyEnchantWork072.SCHEMA);
		require(field(fields, "index").equals(index) && field(fields, "engine").equals(engine) && field(fields, "stock").equals(stock),
			"same stock acquisition source for prepared passive calculation");
		final var inputs = AcademyPassiveFamily072.enchantInputs(table(work, fields, AcademyEnchantWork072.INPUTS));
		final var laws = AcademyPassiveFamily072.enchantLaws(table(work, fields, AcademyEnchantWork072.LAWS));
		final var result = new HashMap<String, PassiveEntry>();
		try (var in = reader(table(work, fields, AcademyEnchantWork072.FRONTIER)))
		{
			require(in.readLine().endsWith("\tacquisitionInputs\tacquisitionWork\tcombatAfterRank"), "prepared acquisition columns");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 15, "prepared acquisition row");
				if (!fresh.containsKey(f[0]) || !f[14].equals(AcademyEnchantWork072.CONDITIONED)
					|| !f[12].matches("0:[0-9]+:[0-9]+:[0-9]+:[0-9]+")) { continue; }
				require(f[1].equals(fresh.get(f[0])) && f[3].equals("false") && f[13].equals("STOCK_DISTRIBUTION"),
					"unchanged fresh fixture and single prepared owner rank");
				final var law = laws.get(inputs.get(f[12].substring(2)));
				require(law != null && law.success() > 0 && result.putIfAbsent(f[0], law) == null, "one reachable law for the prepared owner");
			}
		}
		return result;
	}

	private static Map<String, String> openingCandidates(Path table, Map<String, String> fresh, Set<String> placements) throws IOException
	{
		final var candidates = new HashMap<String, String>();
		try (var in = reader(table))
		{
			header(in, "driver", "fixture", "levelMin", "levelMax", "distance", "source", "firstRank", "secondRank",
				"definitionObligation", "contextObligation", "candidateRules", "nativeObligation", "diagnosticFamily", "geometryWitness");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 14, "original catalogue row");
				if (f[5].equals("ACTION") && f[6].equals(f[7]) && placements.contains(f[13])
					&& (f[12].startsWith("o/1x1/") || f[12].startsWith("p/1x1/")) && fresh.containsKey(f[0]))
				{ require(f[1].equals(fresh.get(f[0])) && candidates.putIfAbsent(f[0], f[1]) == null, "exact passive candidate"); }
			}
		}
		return candidates;
	}

	static Map<String, Opening> read(Path root, String pin, String index, String catalogue, String environment, Mode mode) throws IOException
	{
		final String schema = mode.schema;
		final var source = manifest(root, pin, schema);
		require(field(source, "index").equals(index) && field(source, "catalogue").equals(catalogue)
			&& field(source, "environment").equals(environment) && field(source, "verifiedRows").equals("0")
			&& field(source, "qualificationAndBlindCredit").equals("0")
			&& (mode == Mode.EQUIPMENT || field(source, "scope").equals(mode == Mode.BOOK ? BOOK_SCOPE
				: mode == Mode.INACTIVE ? INACTIVE_SCOPE : "REGISTERED_PASSIVE_STOCK_CALCULATOR"))
			&& (!mode.prepared() || field(source, "enchantWork").matches("[0-9a-f]{64}")), "same exact passive scope");
		final var confirmed = new HashMap<String, Set<String>>();
		final var fixtures = new HashSet<String>();
		final var seeds = new HashSet<Long>();
		final var witnessLaws = new HashMap<String, String>();
		final var witnessMembership = new HashMap<String, String>();
		final boolean prepared = mode.prepared();
		int checks = 0;
		try (var in = reader(table(root, source, NATIVE)))
		{
			require(String.join("\t", schema, index, field(source, "inputQueue"), field(source, "trainer")).equals(in.readLine()),
				"same native passive capture");
			if (prepared) { header(in, "family", "role", "driver", "fixture", "seed", "outcome", "matched", "sceneNanos", "acquisitionLaw"); }
			else { header(in, "family", "role", "driver", "fixture", "seed", "outcome", "matched", "sceneNanos"); }
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == (prepared ? 9 : 8) && ++checks <= mode.checks
					&& fixtures.add(f[3]) && AcademySemantic071.obligation(f[2]).holdout().isEmpty()
					&& AcademyObjectivePlan.decode(f[2]).fixturePin().equals(f[3]) && Set.of("REPRESENTATIVE", "INDEPENDENT_BOUNDARY").contains(f[1])
					&& f[4].equals(Long.toString(sampleSeed(schema, f[0], f[1], f[3]))) && seeds.add(Long.parseLong(f[4]))
					&& Set.of("true", "false").contains(f[6]) && (!prepared || f[8].matches("[0-9a-f]{64}")), "independent native witness");
				if (f[6].equals("true"))
				{
					final boolean inactive = mode == Mode.INACTIVE || mode == Mode.REMAINING && f[0].startsWith("INACTIVE/");
					require(f[5].equals(inactive ? INACTIVE_OUTCOME : "MEASURED")
						&& confirmed.computeIfAbsent(f[0], unused -> new HashSet<>()).add(f[1]), "matched independent passive roles");
					if (prepared) { witnessLaws.put(f[2], f[8]); }
					if (mode == Mode.REMAINING) { require(witnessMembership.putIfAbsent(f[2], f[0]) == null, "one witnessed residual family"); }
				}
			}
		}
		final var result = new HashMap<String, Opening>();
		try (var in = reader(table(root, source, MEMBERS)))
		{
			if (prepared) { header(in, "driver", "fixture", "family", "paperdoll", "values", "acquisitionLaw"); }
			else { header(in, "driver", "fixture", "family", "paperdoll", "values"); }
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == (prepared ? 6 : 5) && confirmed.getOrDefault(f[2], Set.of()).size() == 2 && !f[4].equals("-")
					&& (mode != Mode.INACTIVE || stockProgramValues(f[4], true))
					&& (mode != Mode.REMAINING || residualMember(f, witnessMembership))
					&& (!prepared || f[5].matches("[0-9a-f]{64}") && witnessLaws.getOrDefault(f[0], f[5]).equals(f[5]))
					&& result.putIfAbsent(f[0], new Opening(f[1], f[2], f[3], mode.work, f[4], prepared ? f[5] : "-")) == null,
					"only witnessed passive calculations");
			}
		}
		require(field(source, "nativeChecks").equals(Integer.toString(checks))
			&& field(source, "modelOpeningObservations").equals(Integer.toString(result.size())), "exact passive workload");
		for (var witness : witnessMembership.entrySet())
		{
			if (confirmed.get(witness.getValue()).size() < 2) { continue; }
			require(result.containsKey(witness.getKey()) && result.get(witness.getKey()).family().equals(witness.getValue()),
				"accepted residual evidence is anchored in the member map");
		}
		return result;
	}

	private static boolean residualMember(String[] row, Map<String, String> witnesses)
	{
		final var objective = AcademyObjectivePlan.decode(row[0]);
		return objective.first() > 0 && objective.firstRank() < 100 && objective.blindFixturePin().isEmpty() && objective.selector().isEmpty()
			&& objective.fixturePin().equals(row[1]) && row[3].matches("[a-f0-9]{64}")
			&& (row[2].startsWith("ACTIVE/") || row[2].startsWith("INACTIVE/"))
			&& witnesses.getOrDefault(row[0], row[2]).equals(row[2]) && stockProgramValues(row[4], row[2].startsWith("INACTIVE/"));
	}

	private static boolean stockProgramValues(String values, boolean inactive)
	{
		final var names = new HashSet<String>();
		boolean changed = false;
		for (String entry : values.split(";", -1))
		{
			final var pair = entry.split(":", -1);
			if (pair.length != 3 || !pair[0].matches("[A-Z][A-Z0-9_]*") || !names.add(pair[0])) { return false; }
			try
			{
				for (int i = 1; i <= 2; i++)
				{
					final double value = Double.parseDouble(pair[i]);
					if (!Double.isFinite(value) || !Double.toHexString(value).equals(pair[i])) { return false; }
				}
				changed |= !pair[1].equals(pair[2]);
			}
			catch (NumberFormatException malformed) { return false; }
		}
		return !names.isEmpty() && changed != inactive;
	}

	private AcademyPassivePaperdoll072() { }
}
