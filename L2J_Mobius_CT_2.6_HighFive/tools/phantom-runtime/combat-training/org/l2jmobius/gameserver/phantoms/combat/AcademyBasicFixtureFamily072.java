package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.*;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.field;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.manifest;

import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.GZIPOutputStream;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.model.actor.AcademyImpact;
import org.l2jmobius.gameserver.model.item.enums.ShotType;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.options.Options;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.stats.functions.FuncAdd;
import org.l2jmobius.gameserver.model.stats.functions.FuncDiv;
import org.l2jmobius.gameserver.model.stats.functions.FuncMul;
import org.l2jmobius.gameserver.model.stats.functions.FuncSet;
import org.l2jmobius.gameserver.model.stats.functions.FuncSub;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Augment;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.AcademyArena;
import org.l2jmobius.gameserver.phantoms.player.AcademyEquipment066;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;
import org.l2jmobius.gameserver.taskmanagers.GameTimeTaskManager;

/** Ordered stock augmentation program on the same admitted ordinary basic-attack fixture. */
public final class AcademyBasicFixtureFamily072
{
	private static final String SCHEMA = "ACADEMY_BASIC_FIXTURE_FAMILY/1";
	private static final String ALIASES = "shared-discovery.tsv.gz", WITNESSES = "native-pairs.tsv";
	private static final Set<Class<?>> FUNCTIONS = Set.of(FuncAdd.class, FuncSub.class, FuncMul.class, FuncDiv.class, FuncSet.class);
	private record Candidate(Objective objective, Recipe recipe, Augment augment, String band) { }
	private record Pair(String family, Candidate first, Candidate second) { }
	private record State(Map<String, Double> stats, Map<Integer, Skill> skills, List<AcademyBasicAttackModel.Forecast> frame) { }
	private record Probe(State state, String result, boolean hit) { }

	public static void main(String[] args) throws Exception
	{
		int exit = 1;
		try { run(args); exit = 0; }
		catch (Exception | LinkageError | AssertionError failure) { failure.printStackTrace(System.err); }
		finally { ThreadPool.shutdown(); System.exit(exit); }
	}

	private static void run(String[] args) throws Exception
	{
		require(args.length == 6 && args[1].matches("[a-z][a-z0-9-]{0,39}") && Boolean.getBoolean("phantom.academy.standalone")
			&& Boolean.getBoolean("phantom.academy.basicAudit"),
			"<owned run> <output> <frontier> <SHA> <programme> <owned Geo>");
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0])), game = AcademyCampaign.plain(Path.of("."));
		final Path frontier = AcademyCampaign.plain(Path.of(args[2])), programme = AcademyCampaign.plain(Path.of(args[4]));
		final Path geo = AcademyCampaign.plain(Path.of(args[5]));
		require(game.startsWith(root) && !game.equals(root) && geo.startsWith(root) && !geo.equals(root), "owned stock and Geo");
		final var parent = manifest(frontier, args[3], "ACADEMY_CANDIDATE_NATIVE_FRONTIER_FULL/2");
		final String index = field(parent, "index"), environment = field(parent, "environment");
		require(environment.equals(String.join("\t", AcademyKnowledge.enginePin(), AcademyKnowledge.stockPin(game, true),
			AcademyOrdinaryGeometry.fingerprint(geo))), "same engine, stock and Geo");
		final var observed = AcademyProgram070.observedDriversAt(programme, index);
		final var eligible = fresh(frontier, parent, observed);
		final long start = System.nanoTime();
		System.setProperty("phantom.academy.root", root.toString());
		AcademyActors.bootstrap(game, geo);
		final var groups = new TreeMap<String, TreeMap<String, Candidate>>();
		final var routes = new HashMap<Integer, List<AcademyEquipment066.AugmentRoute>>();
		final var options = new HashMap<Augment, String>();
		final var baseline = AcademyProgram070.visitDriverRecipes(programme,
			o -> eligible.contains(o.id()) && AcademyOpeningHitPlan.candidate(o), (objective, recipe) ->
		{
			if (!AcademyActors.detachedAugmentFixture(recipe) || !objective.matchesFixture(recipe)
				|| AcademyBasicAttackModel.route(objective.weaponFamily()) == AcademyBasicAttackModel.Route.NATIVE_ONLY) { return; }
			final var piece = recipe.setup().left().getFirst().gear().pieces().getFirst();
			final var aug = piece.augment();
			final var allowed = routes.computeIfAbsent(piece.id(), id -> AcademyEquipment066.retailAugments(ItemData.getInstance().getTemplate(id)));
			if (allowed.stream().noneMatch(r -> r.stone() == aug.stone() && recipe.level() >= r.minimumLevel()
				&& r.options().supports(aug.first(), aug.second()))) { return; }
			final String program = options.computeIfAbsent(aug, AcademyBasicFixtureFamily072::program);
			if (program.isEmpty()) { return; }
			final int gap = AcademyArena.formationGap(recipe.fixtureSeed(), objective.distance());
			final int reverseGap = AcademyArena.formationGap(~recipe.fixtureSeed(), objective.distance());
			final var base = new AcademyScenarioSpec.Piece(piece.id(), piece.enchant(), piece.attributes(), null, piece.mana());
			final String key = PhantomCombatScenarioGenerator.digest(String.join("\n", SCHEMA, objective.id().split("\\^", 2)[0],
				objective.selector(), recipe.arena(), Integer.toString(recipe.leftClasses()[0]), Integer.toString(recipe.level()),
				recipe.loadout(), Integer.toString(recipe.durationSeconds()), recipe.setup().npcs().getFirst().encode(), base.encode(),
				Integer.toString(gap), Integer.toString(reverseGap), program));
			final boolean skills = AcademyEquipment066.stockAugmentOptions(aug).stream().anyMatch(o -> o.hasActiveSkill() || o.hasPassiveSkill());
			final String band = objective.weaponFamily() + ":" + (skills ? "SKILLS" : "STATS");
			groups.computeIfAbsent(key, ignored -> new TreeMap<>()).put(objective.id(), new Candidate(objective, recipe, aug, band));
		});
		require(baseline.index().equals(index), "same whole catalogue");
		final var pairs = new TreeMap<String, Pair>();
		int candidateAliases = 0;
		for (var group : groups.entrySet())
		{
			final var members = group.getValue();
			if (members.size() < 2) { continue; }
			candidateAliases += members.size() - 1;
			final var first = members.firstEntry().getValue();
			final var second = members.values().stream().skip(1).filter(c -> !c.augment().equals(first.augment())).findFirst();
			second.ifPresent(c -> pairs.putIfAbsent(first.band(), new Pair(group.getKey(), first, c)));
		}
		require(!pairs.isEmpty(), "representative stock families available");
		final Path output = Files.createDirectory(root.resolve(args[1]));
		final Set<String> qualified = new HashSet<>();
		try (var out = writer(output.resolve(WITNESSES)))
		{
			row(out, "band", "family", "first", "second", "firstOutcome", "secondOutcome", "firstHit", "secondHit", "sameStockState", "finding");
			for (var entry : pairs.entrySet())
			{
				final var pair = entry.getValue();
				final Probe a = observe(index, pair.first()), b = observe(index, pair.second());
				final boolean same = a.state() != null && a.state().equals(b.state());
				final boolean proven = same && a.result().equals("MATCHED") && b.result().equals("MATCHED") && (a.hit() || b.hit());
				if (proven) { qualified.add(entry.getKey()); }
				row(out, entry.getKey(), pair.family(), pair.first().objective().id(), pair.second().objective().id(),
					a.result(), b.result(), a.hit(), b.hit(), same, proven ? "MATCHED" : "KEEP_EXACT");
			}
		}
		int deferred = 0, representatives = 0;
		try (var out = new java.io.BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(
			Files.newOutputStream(output.resolve(ALIASES), StandardOpenOption.CREATE_NEW)), StandardCharsets.UTF_8)))
		{
			row(out, "alias", "representative", "family", "band", "aliasStoneAndOptions", "representativeStoneAndOptions", "nativeCredit");
			for (var group : groups.entrySet())
			{
				final var first = group.getValue().firstEntry().getValue();
				if (group.getValue().size() < 2 || !qualified.contains(first.band())) { continue; }
				representatives++;
				for (Candidate alias : group.getValue().tailMap(first.objective().id(), false).values())
				{
					row(out, alias.objective().id(), first.objective().id(), group.getKey(), first.band(),
						augmentation(alias.augment()), augmentation(first.augment()), "NONE");
					deferred++;
				}
			}
		}
		StockCombatTrainingCapture.requireDatabaseFree();
		final Path pending = output.resolve("summary.pending.tsv");
		try (var out = writer(pending))
		{
			row(out, SCHEMA);
			row(out, "index", index);
			row(out, "environment", environment);
			row(out, "trainer", AcademyCampaign.trainerPin());
			row(out, "sourceNativeFrontier", args[3]);
			row(out, "originalDrivers", AcademyProgram070.DRIVER_COUNT);
			row(out, "independentBlind", AcademyProgram070.HOLDOUT_COUNT);
			row(out, "coveredFreshFixtures", groups.values().stream().mapToInt(Map::size).sum());
			row(out, "candidateAliases", candidateAliases);
			row(out, "qualifiedBands", qualified.size());
			row(out, "nativeWitnessJobs", pairs.size() * 2);
			row(out, "qualifiedRepresentativeStarts", representatives);
			row(out, "deferredDuplicateStarts", deferred);
			row(out, "readyBefore", field(parent, "candidateEligibleNativeObjectives"));
			row(out, "readyAfter", Integer.parseInt(field(parent, "candidateEligibleNativeObjectives")) - deferred);
			row(out, "retainedPendingStates", field(parent, "retainedPendingStates"));
			row(out, "scope", "INITIAL_BASIC_ATTACK_DISCOVERY");
			row(out, "fallback", "ORIGINAL_FRONTIER_WITHOUT_FAMILY_PLAN");
			row(out, "qualificationAndBlindCredit", 0);
			row(out, "verifiedRows", 0);
			row(out, "fullCourseEta", "UNAVAILABLE");
			row(out, "wallNanos", System.nanoTime() - start);
			for (String file : List.of(ALIASES, WITNESSES)) { row(out, "fileSha256", file, digest(output.resolve(file))); }
		}
		Files.move(pending, output.resolve("summary.tsv"), StandardCopyOption.ATOMIC_MOVE);
		System.out.printf("ACADEMY_BASIC_FIXTURE_FAMILY aliases=%d/%d representatives=%d witnessPairs=%d qualifiedBands=%d%n",
			deferred, candidateAliases, representatives, pairs.size(), qualified.size());
	}

	private static String augmentation(Augment aug) { return aug.stone() + ":" + aug.first() + ":" + aug.second(); }

	private static String program(Augment aug)
	{
		final var pair = AcademyEquipment066.stockAugmentOptions(aug);
		if (pair.size() != 2 || pair.getFirst() == pair.getLast()) { return ""; }
		final String first = program(pair.getFirst()), second = program(pair.getLast());
		return first.isEmpty() || second.isEmpty() ? "" : first + "\n" + second;
	}

	private static String program(Options option)
	{
		if (option.hasActivationSkills()) { return ""; }
		final var result = new StringBuilder("active=").append(skill(option.getActiveSkill())).append(";passive=")
			.append(skill(option.getPassiveSkill()));
		// OptionData.parseFuncs constructs unconditional templates with no attach or apply conditions.
		final var functions = option.getStatFuncs(null, null);
		if (option.hasFuncs() && functions.isEmpty()) { return ""; }
		for (var f : functions)
		{
			if (!FUNCTIONS.contains(f.getClass()) || f.getApplyCond() != null || f.getFuncOwner() != option || !Double.isFinite(f.getValue())) { return ""; }
			result.append(';').append(f.getClass().getSimpleName()).append(':').append(f.getStat().name())
				.append(':').append(f.getOrder()).append(':').append(Double.toHexString(f.getValue()));
		}
		return result.toString();
	}

	private static String skill(Skill skill) { return skill == null ? "-" : skill.getId() + ":" + skill.getLevel(); }

	private static Probe observe(String index, Candidate candidate) throws Exception
	{
		final var driver = candidate.objective();
		final long seed = Long.parseUnsignedLong(PhantomCombatScenarioGenerator.digest(String.join("\n", SCHEMA, index, driver.id())).substring(0, 16), 16);
		final var recipe = Job.schedule(candidate.recipe(), seed, candidate.recipe().durationSeconds(), false, false);
		try (var scene = AcademyActors.open(recipe, 0, driver.distance(), driver.weaponFamily(), driver.encounter(), false, null, false, null);
			var audit = AcademyImpact.requestBasicAudit())
		{
			final var actor = scene.left().getFirst();
			final var target = scene.monsters().getFirst();
			final var equipped = actor.getInventory().getPaperdollItems(i -> i.isAugmented());
			require(equipped.size() == 1 && equipped.iterator().next().getAugmentation().getAugmentationId() == candidate.augment().packed(),
				"exact native refinery and equip");
			AcademyAugmentOpeningPlan.checkInstalled(actor, recipe);
			final boolean night = GameTimeTaskManager.getInstance().isNight(), shot = actor.isChargedShot(ShotType.SOULSHOTS);
			final var dayFrame = AcademyBasicAttackModel.launch(actor, target, shot, false, true);
			final var nightFrame = AcademyBasicAttackModel.launch(actor, target, shot, true, true);
			// The exact paperdoll names the empty weapon slot NONE. The native launch uses class fists.
			final boolean weaponMatches = driver.weaponFamily() == WeaponType.NONE ? actor.getActiveWeaponInstance() == null
				: actor.getAttackType() == driver.weaponFamily();
			if (!weaponMatches || dayFrame.isEmpty() || nightFrame.isEmpty())
			{ return new Probe(null, "LAUNCH_UNSUPPORTED", false); }
			final State state = new State(AcademyEquipment066.measure(actor), Map.copyOf(actor.getSkills()), List.of(dayFrame.get(), nightFrame.get()));
			final var result = AcademyScenario066.measure(scene, recipe, null, AcademyScenario066.target(null), AcademyKnowledge.empty(), () -> false);
			if (!result.outcome().equals("MEASURED") || !result.metrics().containsKey("basicAuditVersion"))
			{ return new Probe(state, result.outcome() + "_NO_FRAME", false); }
			final var trace = AcademyBasicAudit072.read(result.metrics());
			final var differences = AcademyBasicAudit072.compare(trace, (night ? nightFrame : dayFrame).orElseThrow(), shot, false);
			return new Probe(state, differences.isEmpty() ? "MATCHED" : differences.stream().sorted().map(Enum::name)
				.collect(java.util.stream.Collectors.joining("+")), trace.parts().stream().anyMatch(AcademyBasicAudit072.Part::hit));
		}
		catch (AcademyActors.Unsupported unsupported) { return new Probe(null, "NATIVE_PREPARATION_UNSUPPORTED", false); }
	}

	private static Set<String> fresh(Path frontier, List<String> parent, Set<String> observed) throws IOException
	{
		final var result = new HashSet<String>();
		try (var in = reader(table(frontier, parent, "native-work.tsv.gz")))
		{
			header(in, "shard", "objective", "phase", "openingWork");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 4, "sealed native work row");
				if (f[2].equals("NATIVE") && !observed.contains(f[1]) && AcademyProgram070.driver(f[1]).equals(f[1]))
				{ require(result.add(f[1]), "unique fresh native work"); }
			}
		}
		return result;
	}

	static Map<String, String> read(Path path, String pin, String index, String environment, String frontier) throws IOException
	{
		final var proof = manifest(path, pin, SCHEMA);
		require(field(proof, "index").equals(index) && field(proof, "environment").equals(environment)
			&& field(proof, "sourceNativeFrontier").equals(frontier) && field(proof, "trainer").equals(AcademyCampaign.trainerPin())
			&& field(proof, "scope").equals("INITIAL_BASIC_ATTACK_DISCOVERY")
			&& field(proof, "qualificationAndBlindCredit").equals("0") && field(proof, "verifiedRows").equals("0"), "same native discovery frontier");
		final var qualified = new HashSet<String>();
		try (var in = reader(table(path, proof, WITNESSES)))
		{
			header(in, "band", "family", "first", "second", "firstOutcome", "secondOutcome", "firstHit", "secondHit", "sameStockState", "finding");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 10, "native witness format");
				if (f[9].equals("MATCHED"))
				{ require(f[4].equals("MATCHED") && f[5].equals("MATCHED") && (f[6].equals("true") || f[7].equals("true"))
					&& f[8].equals("true") && qualified.add(f[0]), "two matching independently prepared native fixtures"); }
			}
		}
		final var aliases = new HashMap<String, String>();
		final var reps = new HashMap<String, String>();
		try (var in = reader(table(path, proof, ALIASES)))
		{
			header(in, "alias", "representative", "family", "band", "aliasStoneAndOptions", "representativeStoneAndOptions", "nativeCredit");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 7 && f[6].equals("NONE") && f[2].matches("[a-f0-9]{64}") && qualified.contains(f[3])
					&& f[0].compareTo(f[1]) > 0 && AcademyOpeningHitPlan.candidate(AcademyObjectivePlan.decode(f[0]))
					&& AcademyOpeningHitPlan.candidate(AcademyObjectivePlan.decode(f[1])) && aliases.putIfAbsent(f[0], f[1]) == null,
					"one exact fresh representative per deferred original");
				final String family = reps.putIfAbsent(f[1], f[2]);
				require(family == null || family.equals(f[2]), "unambiguous representative");
			}
		}
		require(aliases.size() == Integer.parseInt(field(proof, "deferredDuplicateStarts"))
			&& reps.size() == Integer.parseInt(field(proof, "qualifiedRepresentativeStarts"))
			&& java.util.Collections.disjoint(aliases.keySet(), reps.keySet()), "all originals and independent representatives");
		return Map.copyOf(aliases);
	}

	private AcademyBasicFixtureFamily072() { }
}
