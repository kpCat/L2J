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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.GZIPOutputStream;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.model.actor.AcademyImpact;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.conditions.ConditionGameTime;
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
	static final String SCHEMA = "ACADEMY_BASIC_FIXTURE_FAMILY/1", MIXED_SCHEMA = "ACADEMY_BASIC_FIXTURE_FAMILY/2";
	static final String COMPONENT_SCHEMA = "ACADEMY_BASIC_FIXTURE_FAMILY/3";
	static final String COMPONENT_LAW = "ACADEMY_MELEE_DISCOVERY_COMPONENTS/1";
	static final String IMPACT_COMPONENT_LAW = "ACADEMY_MELEE_DISCOVERY_COMPONENTS/2";
	static final String PVE_STOCK_CONTACT_LAW = "ACADEMY_MELEE_DISCOVERY_COMPONENTS/3";
	static final String STOCK_CONTACT_LAW = "ACADEMY_MELEE_DISCOVERY_COMPONENTS/4";
	static final String STOCK_SETTLEMENT_LAW = "ACADEMY_MELEE_DISCOVERY_COMPONENTS/5";
	static final String STOCK_STATUS_OPENING_LAW = "ACADEMY_MELEE_DISCOVERY_COMPONENTS/6";
	static final String STOCK_PARTY_STATUS_LAW = "ACADEMY_MELEE_DISCOVERY_COMPONENTS/7";
	static final String DIRECTIONAL_REACTION_LAW = "ACADEMY_MELEE_DISCOVERY_COMPONENTS/8";
	static final String FRESH_AUGMENT_LAW = "ACADEMY_INACTIVE_AUGMENT_CONTACT/1";
	static final String FRESH_AUGMENT_BAND = "COMPONENTS:FRESH_AUGMENT:";
	static final String COMPOSED_STATUS_CHAIN_LAW = "ACADEMY_COMPOSED_STATUS_CHAIN_CONTACT/1";
	private static final String COMPOSED_STATUS_CHAIN_BAND = "COMPONENTS:STOCK_CONTACT:COMPOSED_STATUS_CHAIN:";
	static final String AUGMENT_REPLAY = "augment-counterexample-replay.tsv";
	static final String COMPONENT_MEMBERS = "components-opening-members.tsv.gz";
	static final String ALIASES = "shared-discovery.tsv.gz", WITNESSES = "native-pairs.tsv";
	private static final Set<Class<?>> FUNCTIONS = Set.of(FuncAdd.class, FuncSub.class, FuncMul.class, FuncDiv.class, FuncSet.class);
	private record Candidate(Objective objective, Recipe recipe, Augment augment, String band) { }
	private record Pair(String family, Candidate first, Candidate second) { }
	private record ContactPair(AcademyOrdinaryGeometry.MeleeContact forward, AcademyOrdinaryGeometry.MeleeContact reverse) { }
	private record State(Map<String, Double> stats, Map<Integer, Skill> skills, List<AcademyBasicAttackModel.Forecast> frame) { }
	private record Probe(State state, String result, boolean hit) { }
	private record ComponentMember(String fixture, String family, String forecast, boolean waiting) { }
	record OpeningBoundary(String fixture, String representative, String family, String forecast, String band, Set<String> products)
	{
		boolean dealsDamage() { return products.contains("HP_LOSS") || products.contains("CP_LOSS"); }
	}
	record ExactOpening(String anchor, String family, String forecast, String proof, boolean henna) { }
	private record ExactForecast(String fixture, String law, boolean waiting) { }

	public static void main(String[] args) throws Exception
	{
		int exit = 1;
		try { run(args); exit = 0; }
		catch (Exception | LinkageError | AssertionError failure) { failure.printStackTrace(System.err); }
		finally { ThreadPool.shutdown(); System.exit(exit); }
	}

	private static void run(String[] args) throws Exception
	{
		final boolean reuse = args.length == 14 && args[10].equals("--reuse-contact");
		final boolean contact = (args.length == 10 || reuse) && args[6].equals("--contact");
		require((args.length == 6 || contact) && args[1].matches("[a-z][a-z0-9-]{0,39}") && Boolean.getBoolean("phantom.academy.standalone")
			&& Boolean.getBoolean("phantom.academy.basicAudit"),
			"<owned run> <output> <frontier> <SHA> <programme> <owned Geo> [--contact <prior family proof> <proof SHA> <trainer SHA>"
				+ " [--reuse-contact <contact evidence> <SHA> <trainer SHA>]]");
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
		final Path priorPath = contact ? AcademyCampaign.plain(Path.of(args[7])) : null;
		final var prior = contact ? read(priorPath, args[8], index, environment, args[3], args[9]) : Map.<String, String>of();
		require(eligible.containsAll(prior.keySet()) && eligible.containsAll(prior.values()), "preserve previously admitted fresh families");
		final long start = System.nanoTime();
		System.setProperty("phantom.academy.root", root.toString());
		AcademyActors.bootstrap(game, geo);
		final var rawGroups = new TreeMap<String, TreeMap<String, Candidate>>();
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
			final String core = String.join("\n", SCHEMA, objective.id().split("\\^", 2)[0],
				objective.selector(), recipe.arena(), Integer.toString(recipe.leftClasses()[0]), Integer.toString(recipe.level()),
				recipe.loadout(), Integer.toString(recipe.durationSeconds()), recipe.setup().npcs().getFirst().encode(), base.encode(),
				contact ? "stationary-melee" : Integer.toString(gap), contact ? "contact-checked" : Integer.toString(reverseGap), program);
			final String key = PhantomCombatScenarioGenerator.digest(core);
			final boolean skills = AcademyEquipment066.stockAugmentOptions(aug).stream().anyMatch(o -> o.hasActiveSkill() || o.hasPassiveSkill());
			final String band = objective.weaponFamily() + ":" + (skills ? "SKILLS" : "STATS") + (contact ? ":CONTACT" : "");
			rawGroups.computeIfAbsent(key, ignored -> new TreeMap<>()).put(objective.id(), new Candidate(objective, recipe, aug, band));
		});
		require(baseline.index().equals(index), "same whole catalogue");
		final var groups = contact ? contactGroups(rawGroups, prior) : rawGroups;
		final var pairs = new TreeMap<String, Pair>();
		int candidateAliases = 0;
		for (var group : groups.entrySet())
		{
			final var members = group.getValue();
			if (members.size() < 2) { continue; }
			candidateAliases += members.size() - 1;
			final var first = members.firstEntry().getValue();
			final var second = members.values().stream().skip(1).filter(c -> !c.augment().equals(first.augment())
				&& (!contact || gap(c) != gap(first))).findFirst();
			second.ifPresent(c -> pairs.putIfAbsent(first.band(), new Pair(group.getKey(), first, c)));
		}
		require(!pairs.isEmpty(), "representative stock families available");
		final Map<String, String> reused = reuse ? contactWitnesses(args, index, environment, groups) : Map.of();
		final Path output = Files.createDirectory(root.resolve(args[1]));
		final Set<String> qualified = new HashSet<>();
		int newWitnessJobs = 0;
		try (var out = writer(output.resolve(WITNESSES)))
		{
			row(out, "band", "family", "first", "second", "firstOutcome", "secondOutcome", "firstHit", "secondHit", "sameStockState", "finding");
			if (contact) { copyRows(priorPath, args[8], WITNESSES, out, Set.of()); }
			for (var certified : reused.entrySet())
			{
				out.write(certified.getValue());
				out.newLine();
				if (certified.getValue().endsWith("\tMATCHED")) { qualified.add(certified.getKey()); }
			}
			for (var entry : pairs.entrySet())
			{
				if (reuse) { continue; }
				final var pair = entry.getValue();
				final Probe a = observe(index, pair.first()), b = observe(index, pair.second());
				newWitnessJobs += 2;
				final boolean same = a.state() != null && a.state().equals(b.state());
				final boolean proven = same && a.result().equals("MATCHED") && b.result().equals("MATCHED") && (a.hit() || b.hit());
				if (proven) { qualified.add(entry.getKey()); }
				row(out, entry.getKey(), pair.family(), pair.first().objective().id(), pair.second().objective().id(),
					a.result(), b.result(), a.hit(), b.hit(), same, proven ? "MATCHED" : "KEEP_EXACT");
			}
		}
		final var replaced = new HashSet<String>();
		final var representativeIds = new HashSet<String>();
		int deferred = 0;
		try (var out = new java.io.BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(
			Files.newOutputStream(output.resolve(ALIASES), StandardOpenOption.CREATE_NEW)), StandardCharsets.UTF_8)))
		{
			row(out, "alias", "representative", "family", "band", "aliasStoneAndOptions", "representativeStoneAndOptions", "nativeCredit");
			for (var group : groups.entrySet())
			{
				final var first = group.getValue().firstEntry().getValue();
				if (group.getValue().size() < 2 || !qualified.contains(first.band())) { continue; }
				representativeIds.add(first.objective().id());
				replaced.addAll(group.getValue().keySet());
				for (Candidate alias : group.getValue().tailMap(first.objective().id(), false).values())
				{
					row(out, alias.objective().id(), first.objective().id(), group.getKey(), first.band(),
						augmentation(alias.augment()), augmentation(first.augment()), "NONE");
					deferred++;
				}
			}
			if (contact)
			{
				copyRows(priorPath, args[8], ALIASES, out, replaced);
				for (var previous : prior.entrySet())
				{
					if (replaced.contains(previous.getKey())) { continue; }
					representativeIds.add(previous.getValue());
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
			row(out, "nativeWitnessJobs", newWitnessJobs);
			row(out, "qualifiedRepresentativeStarts", representativeIds.size());
			row(out, "deferredDuplicateStarts", deferred);
			row(out, "readyBefore", field(parent, "candidateEligibleNativeObjectives"));
			row(out, "readyAfter", Integer.parseInt(field(parent, "candidateEligibleNativeObjectives")) - deferred);
			row(out, "retainedPendingStates", field(parent, "retainedPendingStates"));
			row(out, "scope", "INITIAL_BASIC_ATTACK_DISCOVERY");
			row(out, "fallback", "ORIGINAL_FRONTIER_WITHOUT_FAMILY_PLAN");
			row(out, "qualificationAndBlindCredit", 0);
			row(out, "verifiedRows", 0);
			row(out, "fullCourseEta", "UNAVAILABLE");
			if (contact)
			{
				row(out, "inheritedExactFamily", args[8], args[9], prior.size());
				row(out, "additionalDeferredStarts", deferred - prior.size());
				row(out, "openingGeometry", "SAME_STOCK_REACH_BRANCH_HEADING_HEIGHT_ZONES_AND_LAUNCH_LAW");
				if (reuse) { row(out, "reusedContactEvidence", args[12], args[13], reused.size()); }
			}
			row(out, "wallNanos", System.nanoTime() - start);
			for (String file : List.of(ALIASES, WITNESSES)) { row(out, "fileSha256", file, digest(output.resolve(file))); }
		}
		Files.move(pending, output.resolve("summary.tsv"), StandardCopyOption.ATOMIC_MOVE);
		System.out.printf("ACADEMY_BASIC_FIXTURE_FAMILY deferred=%d additional=%d candidateAliases=%d representatives=%d nativeJobs=%d qualifiedBands=%d%n",
			deferred, deferred - prior.size(), candidateAliases, representativeIds.size(), newWitnessJobs, qualified.size());
	}

	private static String augmentation(Augment aug) { return aug.stone() + ":" + aug.first() + ":" + aug.second(); }

	private static int gap(Candidate candidate)
	{
		return AcademyArena.formationGap(candidate.recipe().fixtureSeed(), candidate.objective().distance());
	}

	private static Map<String, TreeMap<String, Candidate>> contactGroups(Map<String, TreeMap<String, Candidate>> groups,
		Map<String, String> prior) throws Exception
	{
		final var result = new TreeMap<String, TreeMap<String, Candidate>>();
		final var geometry = new HashMap<String, AcademyOrdinaryGeometry.MeleeContact>();
		final var oldChildren = new HashMap<String, Set<String>>();
		prior.forEach((alias, representative) -> oldChildren.computeIfAbsent(representative, unused -> new HashSet<>()).add(alias));
		for (var group : groups.entrySet())
		{
			final var first = group.getValue().firstEntry().getValue();
			if (group.getValue().values().stream().noneMatch(candidate -> gap(candidate) != gap(first))) { continue; }
			final var positions = new HashMap<String, ContactPair>();
			final var partitions = new TreeMap<String, TreeMap<String, Candidate>>();
			for (var member : group.getValue().values())
			{
				final int distance = member.objective().distance();
				final var recipe = member.recipe();
				final var reverse = Job.schedule(recipe, recipe.seed(), recipe.durationSeconds(), false, true);
				final var forwardFrame = geometry.computeIfAbsent(AcademyOrdinaryGeometry.key(recipe, distance),
					unused -> AcademyOrdinaryGeometry.meleeContact(recipe, distance));
				final var reverseFrame = geometry.computeIfAbsent(AcademyOrdinaryGeometry.key(reverse, distance),
					unused -> AcademyOrdinaryGeometry.meleeContact(reverse, distance));
				if (forwardFrame == null || reverseFrame == null) { continue; }
				positions.put(member.objective().id(), new ContactPair(forwardFrame, reverseFrame));
				final String shape = forwardFrame.orientation() + "\n" + reverseFrame.orientation();
				partitions.computeIfAbsent(shape, unused -> new TreeMap<>()).put(member.objective().id(), member);
			}
			for (var partition : partitions.entrySet())
			{
				final var members = partition.getValue();
				final var base = members.firstEntry().getValue();
				if (members.values().stream().noneMatch(member -> gap(member) != gap(base))) { continue; }
				// Retain proof history as complete groups. A partial contact group cannot replace
				// an earlier representative or leave one of its aliases pointing at an alias.
				if (!members.keySet().stream().allMatch(id -> members.keySet().containsAll(oldChildren.getOrDefault(id, Set.of()))
					&& members.containsKey(prior.getOrDefault(id, id)))) { continue; }
				if (!sameContactLaw(base, members.keySet(), positions)) { continue; }
				final String key = PhantomCombatScenarioGenerator.digest(group.getKey() + "\n" + partition.getKey());
				require(result.putIfAbsent(key, members) == null, "distinct contact family");
			}
		}
		return result;
	}

	private static boolean sameContactLaw(Candidate base, Set<String> members, Map<String, ContactPair> positions) throws Exception
	{
		final var target = new Monster(NpcData.getInstance().getTemplate(base.recipe().setup().npcs().getFirst().id()));
		final var geometry = new HashSet<AcademyOrdinaryGeometry.MeleeContact>();
		for (String member : members)
		{
			geometry.add(positions.get(member).forward());
			geometry.add(positions.get(member).reverse());
		}
		try
		{
			return AcademyActors.readDetachedAugmented(base.recipe(), base.objective().weaponFamily(), false, null, actor ->
			{
				final var route = AcademyBasicAttackModel.route(actor.getAttackType());
				if (route != AcademyBasicAttackModel.Route.SINGLE && route != AcademyBasicAttackModel.Route.DUAL) { return false; }
				List<AcademyBasicAttackModel.Forecast> reference = null;
				for (var frame : geometry)
				{
					actor.setXYZ(frame.owner());
					target.setXYZ(frame.target());
					actor.setHeading(actor.calculateHeadingTo(target));
					target.setHeading(frame.target().getHeading());
					if (frame.requiredReach() > actor.getPhysicalAttackRange()) { return false; }
					final var day = contactLaunch(actor, target, false);
					final var night = contactLaunch(actor, target, true);
					if (day.isEmpty() || night.isEmpty()) { return false; }
					final var current = List.of(day.get(), night.get());
					if (reference != null && !reference.equals(current)) { return false; }
					reference = current;
				}
				return true;
			});
		}
		catch (AcademyActors.Unsupported unsupported)
		{
			if (unsupported.getSuppressed().length > 0) { throw unsupported; }
			return false;
		}
	}

	private static Optional<AcademyBasicAttackModel.Forecast> contactLaunch(Player actor, Monster target, boolean night) throws Exception
	{
		return ConditionGameTime.withStockCaptureNight(night, () -> AcademyBasicAttackModel.launch(actor, target, false, night, true));
	}

	private static Map<String, String> contactWitnesses(String[] args, String index, String environment,
		Map<String, TreeMap<String, Candidate>> groups) throws IOException
	{
		final Path path = AcademyCampaign.plain(Path.of(args[11]));
		read(path, args[12], index, environment, args[3], args[13]);
		final var proof = manifest(path, args[12], SCHEMA);
		require(field(proof, "inheritedExactFamily").equals(args[8] + "\t" + args[9] + "\t"
			+ field(manifest(Path.of(args[7]), args[8], SCHEMA), "deferredDuplicateStarts")), "same inherited native evidence");
		final var groupByMember = new HashMap<String, String>();
		groups.forEach((key, members) -> members.keySet().forEach(id -> groupByMember.put(id, key)));
		final var result = new LinkedHashMap<String, String>();
		try (var in = reader(table(path, proof, WITNESSES)))
		{
			in.readLine();
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				if (!f[0].endsWith(":CONTACT")) { continue; }
				final var members = groups.get(groupByMember.get(f[2]));
				if (f[9].equals("MATCHED") && (members == null || !members.containsKey(f[3]) || !members.get(f[2]).band().equals(f[0])
					|| gap(members.get(f[2])) == gap(members.get(f[3])))) { continue; }
				require(result.putIfAbsent(f[0], line) == null, "one sealed contact witness per band");
			}
		}
		return result;
	}

	private static void copyRows(Path prior, String pin, String name, java.io.BufferedWriter out, Set<String> replaced) throws IOException
	{
		try (var in = reader(table(prior, manifest(prior, pin, SCHEMA), name)))
		{
			in.readLine();
			for (String line; (line = in.readLine()) != null;)
			{
				if (replaced.contains(line.substring(0, line.indexOf('\t')))) { continue; }
				out.write(line);
				out.newLine();
			}
		}
	}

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
			final boolean contact = candidate.band().endsWith(":CONTACT");
			final var initial = actor.getLocation();
			if (contact && !actor.isInsideRadius2D(target, actor.getPhysicalAttackRange()))
			{ return new Probe(null, "NATIVE_APPROACH_REQUIRED", false); }
			final State state = new State(AcademyEquipment066.measure(actor), Map.copyOf(actor.getSkills()), List.of(dayFrame.get(), nightFrame.get()));
			final var result = AcademyScenario066.measure(scene, recipe, null, AcademyScenario066.target(null), AcademyKnowledge.empty(), () -> false);
			if (contact && (actor.getX() != initial.getX() || actor.getY() != initial.getY() || actor.getZ() != initial.getZ()))
			{ return new Probe(state, "NATIVE_APPROACH_OCCURRED", false); }
			if (!result.outcome().equals("MEASURED") || !result.metrics().containsKey("basicAuditVersion"))
			{ return new Probe(state, result.outcome() + "_NO_FRAME", false); }
			final var trace = AcademyBasicAudit072.read(result.metrics());
			final var differences = AcademyBasicAudit072.compare(trace, (night ? nightFrame : dayFrame).orElseThrow(), shot, false);
			return new Probe(state, differences.isEmpty() ? "MATCHED" : differences.stream().sorted().map(Enum::name)
				.collect(java.util.stream.Collectors.joining("+")), trace.parts().stream().anyMatch(AcademyBasicAudit072.Part::hit));
		}
		catch (AcademyActors.Unsupported unsupported) { return new Probe(null, "NATIVE_PREPARATION_UNSUPPORTED", false); }
	}

	static Set<String> fresh(Path frontier, List<String> parent, Set<String> observed) throws IOException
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
		return read(path, pin, index, environment, frontier, AcademyCampaign.trainerPin());
	}

	static Map<String, String> read(Path path, String pin, String index, String environment, String frontier,
		String trainer) throws IOException
	{
		return read(path, summary(path, pin), index, environment, frontier, trainer);
	}

	static List<String> summary(Path path, String pin) throws IOException
	{
		final Path summary = AcademyCampaign.plain(path.resolve("summary.tsv"));
		require(digest(summary).equals(pin), "exact basic fixture family input");
		final var proof = Files.readAllLines(summary);
		require(!proof.isEmpty() && List.of(SCHEMA, MIXED_SCHEMA, COMPONENT_SCHEMA).contains(proof.getFirst()), "basic fixture family schema");
		return proof;
	}

	static Map<String, String> read(Path path, List<String> proof, String index, String environment, String frontier,
		String trainer) throws IOException
	{
		final boolean componentSchema = proof.getFirst().equals(COMPONENT_SCHEMA);
		final boolean typedPreparation = !proof.getFirst().equals(SCHEMA);
		require(field(proof, "index").equals(index) && field(proof, "environment").equals(environment)
			&& field(proof, "sourceNativeFrontier").equals(frontier) && trainer.matches("[a-f0-9]{64}") && field(proof, "trainer").equals(trainer)
			&& field(proof, "scope").equals("INITIAL_BASIC_ATTACK_DISCOVERY")
			&& field(proof, "qualificationAndBlindCredit").equals("0") && field(proof, "verifiedRows").equals("0"), "same native discovery frontier");
		final var qualified = new HashSet<String>();
		final var supportedFamilies = new HashMap<String, String>();
		final var statusWitnesses = new HashMap<String, String>();
		final var statusFixtures = new HashSet<String>();
		final boolean composedStatus = componentSchema && field(proof, "componentsRule").equals(COMPOSED_STATUS_CHAIN_LAW);
		final boolean freshAugment = composedStatus || componentSchema && field(proof, "componentsRule").equals(FRESH_AUGMENT_LAW);
		final boolean optionProof = freshAugment || componentSchema && field(proof, "componentsRule").equals(AcademyOptionContact072.VERSION);
		final var optionWitnesses = optionProof ? optionWitnesses(path, proof) : new HashMap<String, List<String>>();
		final var optionControls = new HashSet<String>();
		final var retiredAugment = new ArrayList<String>();
		final var freshControls = new HashSet<String>();
		final var priorFixtures = new HashSet<String>();
		final var composedFixtures = new HashSet<String>();
		try (var in = reader(table(path, proof, WITNESSES)))
		{
			header(in, "band", "family", "first", "second", "firstOutcome", "secondOutcome", "firstHit", "secondHit",
				componentSchema ? "sameDiscoveryRule" : "sameStockState", "finding");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 10, "native witness format");
				if (composedStatus)
				{
					for (String id : List.of(f[2], f[3]))
					{
						final var objective = AcademyObjectivePlan.decode(id);
						final String fixture = objective.fixturePin();
						if (f[0].startsWith(COMPOSED_STATUS_CHAIN_BAND))
						{
							require(approvedCandidate(proof, f[0], objective) && !priorFixtures.contains(fixture)
								&& composedFixtures.add(fixture), "independent status and attack boundary fixture");
							if (f[9].equals("MATCHED"))
							{ require(statusWitnesses.putIfAbsent(id, f[1]) == null, "one composed status family per native witness"); }
						}
						else
						{
							require(!composedFixtures.contains(fixture), "no prior fixture reused for composed status proof");
							priorFixtures.add(fixture);
						}
					}
				}
				if (freshAugment && augmentRefusal(f)) { retiredAugment.addAll(List.of(f[2], f[3])); }
				if (f[0].startsWith(FRESH_AUGMENT_BAND))
				{
					for (String id : List.of(f[2], f[3]))
					{
						final var objective = AcademyObjectivePlan.decode(id);
						require(freshAugment && approvedCandidate(proof, f[0], objective) && statusFixtures.add(objective.fixturePin())
							&& freshControls.add(id), "distinct native fresh augmentation fixtures");
						if (f[9].equals("MATCHED"))
						{ require(statusWitnesses.putIfAbsent(id, f[1]) == null, "native fresh boundary belongs to one family"); }
					}
				}
				if (optionBand(f[0]))
				{
					final var option = optionWitnesses.remove(f[0]);
					require(option != null && option.get(0).equals(f[2]) && option.get(1).equals(f[3])
						&& (!f[9].equals("MATCHED") || Integer.parseInt(option.get(2)) + Integer.parseInt(option.get(3)) > 0),
						"native option opportunity observed for the matched family");
					for (String id : List.of(f[2], f[3]))
					{
						final var objective = AcademyObjectivePlan.decode(id);
						require(approvedCandidate(proof, f[0], objective) && statusFixtures.add(objective.fixturePin())
							&& optionControls.add(id), "independent original option challenges");
						if (f[9].equals("MATCHED"))
						{ require(statusWitnesses.putIfAbsent(id, f[1]) == null, "one observed option family per witness"); }
					}
				}
				if (f[9].equals("MATCHED"))
				{
					require(f[4].equals("MATCHED") && f[5].equals("MATCHED") && (f[6].equals("true") || f[7].equals("true"))
						&& f[8].equals("true") && qualified.add(f[0]), "two matching independently prepared native fixtures");
					if (f[0].startsWith("COMPONENTS:"))
					{
						require(componentSchema && !f[2].equals(f[3]) && supportedFamilies.putIfAbsent(f[0], f[1]) == null,
							"distinct stock component boundary witnesses");
						if (f[0].startsWith("COMPONENTS:STOCK_CONTACT:PREPARED_STATUS:") || f[0].startsWith("COMPONENTS:STOCK_CONTACT:PARTY_STATUS:")
							|| f[0].startsWith("COMPONENTS:STOCK_CONTACT:OPPONENT_STATUS:"))
						{
							for (String driver : List.of(f[2], f[3]))
							{
								final var objective = AcademyObjectivePlan.decode(driver);
								require(approvedCandidate(proof, f[0], objective) && statusFixtures.add(objective.fixturePin())
									&& statusWitnesses.putIfAbsent(driver, f[1]) == null, "independent prepared status fixtures");
							}
						}
					}
				}
			}
		}
		if (freshAugment)
		{
			try (var in = reader(table(path, proof, AUGMENT_REPLAY)))
			{
				header(in, "first", "second", "firstOutcome", "secondOutcome", "firstHit", "secondHit");
				final String replay = in.readLine();
				require(replay != null && in.readLine() == null, "exact historical augmentation replay");
				final var f = replay.split("\t", -1);
				require(f.length == 6 && retiredAugment.equals(List.of(f[0], f[1])) && !f[0].equals(f[1])
					&& java.util.Collections.disjoint(retiredAugment, freshControls), "keep historical counterexamples and independent fresh boundaries");
				if (qualified.stream().anyMatch(band -> band.startsWith(FRESH_AUGMENT_BAND)))
				{
					require(f[2].equals("MATCHED") && f[3].equals("MATCHED") && (f[4].equals("true") || f[5].equals("true")),
						"historical augmentation counterexamples reproduced on the corrected path");
				}
			}
		}
		require(optionWitnesses.isEmpty(), "all option challenges bind to the native witness ledger");
		final var members = componentSchema ? componentMembers(path, proof) : Map.<String, ComponentMember>of();
		final var options = optionProof ? optionMembers(path, proof, members) : Map.<String, String>of();
		require(options.keySet().containsAll(optionControls), "option challenge has a sealed stock input");
		for (var witness : statusWitnesses.entrySet())
		{
			final var member = members.get(witness.getKey());
			require(member != null && member.family().equals(witness.getValue())
				&& member.fixture().equals(AcademyObjectivePlan.decode(witness.getKey()).fixturePin()),
				"prepared status witnesses belong to the projected family");
		}
		final var aliases = new HashMap<String, String>();
		final var reps = new HashMap<String, String>();
		final var componentReps = new HashMap<String, String>();
		try (var in = reader(table(path, proof, ALIASES)))
		{
			header(in, "alias", "representative", "family", "band", typedPreparation ? "aliasPreparation" : "aliasStoneAndOptions",
				typedPreparation ? "representativePreparation" : "representativeStoneAndOptions", "nativeCredit");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 7, "seven basic family fields");
				final var alias = AcademyObjectivePlan.decode(f[0]);
				final var representative = AcademyObjectivePlan.decode(f[1]);
				final boolean componentFamily = f[3].startsWith("COMPONENTS:");
				if (componentFamily)
				{
					final var modelAlias = members.get(f[0]);
					final var modelRepresentative = members.get(f[1]);
					require(f[2].equals(supportedFamilies.get(f[3])) && modelAlias != null && modelRepresentative != null
						&& modelAlias.waiting() && !modelRepresentative.waiting() && f[2].equals(modelAlias.family()) && f[2].equals(modelRepresentative.family())
						&& modelAlias.fixture().equals(alias.fixturePin()) && modelRepresentative.fixture().equals(representative.fixturePin()),
						"sealed first-discovery support for both fixtures");
				}
				if (optionBand(f[3]))
				{
					final String event = f[3].split(":", 4)[2];
					require(event.equals(options.get(f[0])) && event.equals(options.get(f[1])),
						"both opening members retain the matching native child obligation");
				}
				require(f[6].equals("NONE") && f[2].matches("[a-f0-9]{64}") && qualified.contains(f[3])
					&& f[0].compareTo(f[1]) > 0 && approvedCandidate(proof, f[3], alias)
					&& approvedCandidate(proof, f[3], representative)
					&& (!typedPreparation || samePreparationType(f, alias, representative)) && aliases.putIfAbsent(f[0], f[1]) == null,
					"one exact fresh representative per deferred original");
				final var representatives = componentFamily ? componentReps : reps;
				final String family = representatives.putIfAbsent(f[1], f[2]);
				require(family == null || family.equals(f[2]), "unambiguous representative");
			}
		}
		final var roots = new HashSet<>(reps.keySet());
		roots.addAll(componentReps.keySet());
		if (componentSchema)
		{
			// The exact-law edges stay in the artifact. Only the first-discovery representative
			// is resolved through the new component family, with the numerical and native stages untouched.
			final var resolved = new HashMap<String, String>();
			for (var alias : aliases.entrySet())
			{
				final var intermediate = alias.getValue();
				final var root = aliases.get(intermediate);
				if (root == null) { continue; }
				final var middle = members.get(intermediate);
				require(middle != null && middle.waiting() && componentReps.containsKey(root) && !aliases.containsKey(root),
					"bounded composition through a sealed component family");
				resolved.put(alias.getKey(), root);
			}
			aliases.putAll(resolved);
			roots.removeAll(aliases.keySet());
		}
		require(aliases.size() == Integer.parseInt(field(proof, "deferredDuplicateStarts"))
			&& roots.size() == Integer.parseInt(field(proof, "qualifiedRepresentativeStarts"))
			&& members.entrySet().stream().filter(entry -> entry.getValue().waiting()).allMatch(entry -> aliases.containsKey(entry.getKey()))
			&& java.util.Collections.disjoint(aliases.keySet(), roots), "all originals and independent representatives");
		return Map.copyOf(aliases);
	}

	private static boolean optionBand(String band) { return band.startsWith("COMPONENTS:OPTION_REACTION:"); }

	static boolean augmentRefusal(String[] row)
	{
		return row.length == 10 && row[0].equals("AUGMENT:SWORD:ACTIVE") && row[9].equals("KEEP_EXACT")
			&& row[4].equals("NATIVE_PROFILE_CHANGED") && row[5].equals("NATIVE_PROFILE_CHANGED");
	}

	private static HashMap<String, List<String>> optionWitnesses(Path path, List<String> proof) throws IOException
	{
		final var result = new HashMap<String, List<String>>();
		try (var in = reader(table(path, proof, AcademyOptionContact072.WITNESSES)))
		{
			header(in, AcademyOptionContact072.WITNESS_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 5 && optionBand(f[0]) && !f[1].equals(f[2]) && f[3].matches("[012]") && f[4].matches("[012]")
					&& result.putIfAbsent(f[0], List.of(f[1], f[2], f[3], f[4])) == null, "one sealed option witness pair");
			}
		}
		final String count = hasInheritedOptionProof(proof) ? "inheritedOptionWitnessJobs" : "nativeWitnessJobs";
		require(result.size() * 2 == Integer.parseInt(field(proof, count)), "complete native option attempts");
		return result;
	}

	private static Map<String, String> optionMembers(Path path, List<String> proof, Map<String, ComponentMember> members) throws IOException
	{
		final var result = new HashMap<String, String>();
		try (var in = reader(table(path, proof, AcademyOptionContact072.WORK)))
		{
			header(in, AcademyOptionContact072.WORK_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 8, "stock option input and residual");
				final var member = members.get(f[0]);
				final double chance = Double.parseDouble(f[6]);
				require(member != null && member.fixture().equals(f[1]) && member.family().equals(f[2])
					&& f[3].matches("[1-9][0-9]{0,8}") && List.of("ATTACK", "CRITICAL").contains(f[4])
					&& f[5].matches("[1-9][0-9]*:[1-9][0-9]*") && chance > 0d && chance <= 100d
					&& f[7].equals(AcademyOptionContact072.RESIDUAL) && result.putIfAbsent(f[0], f[4]) == null,
					"stock option and native child have the same fixture");
			}
		}
		final String count = hasInheritedOptionProof(proof) ? "inheritedOptionProjections" : "newStockOpeningProjections";
		require(result.size() == Integer.parseInt(field(proof, count)), "one residual per stock option projection");
		return result;
	}

	private static boolean hasInheritedOptionProof(List<String> proof) throws IOException
	{
		return List.of(FRESH_AUGMENT_LAW, COMPOSED_STATUS_CHAIN_LAW).contains(field(proof, "componentsRule"));
	}

	/** All reachable products in the validated ordinary solo PvE opening, excluding special writes and costs. */
	static Map<String, OpeningBoundary> stockOpenings(Path path, List<String> proof, Map<String, String> validated, boolean withDamage)
		throws IOException
	{
		require(proof.getFirst().equals(COMPONENT_SCHEMA), "component support proof for complete stock openings");
		final var members = componentMembers(path, proof);
		final var result = new HashMap<String, OpeningBoundary>();
		try (var in = reader(table(path, proof, ALIASES)))
		{
			header(in, "alias", "representative", "family", "band", "aliasPreparation", "representativePreparation", "nativeCredit");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 7 && validated.containsKey(f[0]), "previously validated basic family member");
				if (!f[3].startsWith("COMPONENTS:") || optionBand(f[3])) { continue; }
				final var products = stockProducts(f[3], withDamage);
				if (products.isEmpty()) { continue; }
				final var objective = AcademyObjectivePlan.decode(f[0]);
				if (objective.domain() != 'o' || objective.leftSize() != 1 || objective.rightSize() != 1) { continue; }
				final var model = members.get(f[0]);
				require(model != null && model.waiting() && model.family().equals(f[2]) && model.fixture().equals(objective.fixturePin())
					&& f[1].equals(validated.get(f[0])), "exact uncomposed member and stock state");
				result.put(f[0], new OpeningBoundary(model.fixture(), f[1], f[2], model.forecast(), f[3], products));
			}
		}
		return result;
	}

	/** Composable stock openings with no additional attack or settlement product. */
	static Map<String, OpeningBoundary> pvpStockOpenings(Path path, List<String> proof, Map<String, String> validated,
		boolean charged) throws IOException
	{
		final var members = componentMembers(path, proof);
		final var result = new HashMap<String, OpeningBoundary>();
		try (var in = reader(table(path, proof, ALIASES)))
		{
			header(in, "alias", "representative", "family", "band", "aliasPreparation", "representativePreparation", "nativeCredit");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 7 && validated.containsKey(f[0]), "previously validated basic family member");
				final String band = f[3];
				if (!band.startsWith("COMPONENTS:STOCK_CONTACT:") || !band.contains(":PVP:")
					|| !band.contains(":SINGLE:") || band.contains(":OPPONENT_STATUS:") || band.contains(":PREPARED_STATUS:")
					|| band.contains(":PARTY_STATUS:")) { continue; }
				final var pulses = band.substring(band.lastIndexOf(':') + 1).split("/", -1);
				if (pulses.length != 4) { continue; }
				final var products = new HashSet<String>();
				final int first = charged ? 2 : 0;
				for (int light = first; light < first + 2; light++) { products.addAll(List.of(pulses[light].split("\\+"))); }
				if (!Set.of("HIT", "CRITICAL", "MISS", "CONTACT", "CP_LOSS", "HP_LOSS", "SOULSHOT").containsAll(products)
					|| !products.containsAll(Set.of("HIT", "CRITICAL", "MISS", "CP_LOSS"))
					|| charged != products.contains("SOULSHOT")) { continue; }
				final var objective = AcademyObjectivePlan.decode(f[0]);
				final var model = members.get(f[0]);
				require(objective.domain() == 'p' && model != null && model.waiting() && model.family().equals(f[2])
					&& model.fixture().equals(objective.fixturePin()) && f[1].equals(validated.get(f[0])),
					"same PvP model input and representative");
				require(result.putIfAbsent(f[0], new OpeningBoundary(model.fixture(), f[1], f[2], model.forecast(), band,
					Set.copyOf(products))) == null, "one PvP scope per fixture");
			}
		}
		return result;
	}

	private static Set<String> stockProducts(String band, boolean withDamage)
	{
		final var pulses = band.substring(band.lastIndexOf(':') + 1).split("/", -1);
		if (pulses.length != 4) { return Set.of(); }
		final var known = withDamage ? Set.of("CONTACT", "CRITICAL", "HIT", "MISS", "HP_LOSS")
			: Set.of("CONTACT", "CRITICAL", "HIT", "MISS");
		final var all = new HashSet<String>();
		for (String pulse : pulses)
		{
			final var states = List.of(pulse.split("\\+", -1));
			if (!states.contains("HIT") || !known.containsAll(states)) { return Set.of(); }
			all.addAll(states);
		}
		return (all.contains("HP_LOSS") ? all.containsAll(Set.of("HIT", "CRITICAL", "MISS"))
			: all.equals(Set.of("HIT", "CRITICAL", "CONTACT", "MISS"))) ? Set.copyOf(all) : Set.of();
	}

	/** Preserve the exact edge before the native discovery reader resolves it to a wider family. */
	static Map<String, ExactOpening> exactStockOpenings(Path current, List<String> currentProof,
		Path henna, String hennaPin, Path augment, String augmentPin, String index, String environment, String frontier,
		Map<String, OpeningBoundary> direct) throws IOException
	{
		final var hennaProof = summary(henna, hennaPin);
		final var augmentProof = summary(augment, augmentPin);
		final String hennaTrainer = field(hennaProof, "trainer");
		require(hennaProof.getFirst().equals(MIXED_SCHEMA) && augmentProof.getFirst().equals(MIXED_SCHEMA)
			&& field(hennaProof, "hennaRule").equals("ACADEMY_UNARMED_HENNA_OPENING/1")
			&& field(augmentProof, "augmentRule").equals("ACADEMY_AUGMENT_PROJECTED_OPENING/1")
			&& field(augmentProof, "priorFamilyWork").equals(hennaPin + "\t" + hennaTrainer),
			"same historical exact opening projection chain");
		read(henna, hennaProof, index, environment, frontier, hennaTrainer);
		read(augment, augmentProof, index, environment, frontier, field(augmentProof, "trainer"));
		final var hennaAliases = exactAliasRows(henna, hennaProof, "HENNA:");
		final var augmentAliases = exactAliasRows(augment, augmentProof, "AUGMENT:");
		final var hennaForecasts = exactForecasts(henna, hennaProof, "henna");
		final var augmentForecasts = exactForecasts(augment, augmentProof, "augment");
		final var work = new HashMap<String, ExactOpening>();
		try (var in = reader(table(current, currentProof, ALIASES)))
		{
			header(in, "alias", "representative", "family", "band", "aliasPreparation", "representativePreparation", "nativeCredit");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				final boolean dye = f[3].startsWith("HENNA:");
				if (!dye && !f[3].startsWith("AUGMENT:") || direct.containsKey(f[0]) || !direct.containsKey(f[1])) { continue; }
				final var known = dye ? hennaAliases : augmentAliases;
				final var forecasts = dye ? hennaForecasts : augmentForecasts;
				final var member = forecasts.get(f[0]);
				final var anchor = forecasts.get(f[1]);
				require(line.equals(known.get(f[0])) && member != null && anchor != null && member.waiting() && !anchor.waiting()
					&& member.fixture().equals(AcademyObjectivePlan.decode(f[0]).fixturePin())
					&& f[0].substring(0, f[0].indexOf('^')).equals(f[1].substring(0, f[1].indexOf('^')))
					&& anchor.fixture().equals(direct.get(f[1]).fixture()) && member.law().equals(anchor.law()),
					"same retained exact opening edge and forecast");
				require(work.putIfAbsent(f[0], new ExactOpening(f[1], f[2], member.law(), dye ? hennaPin : augmentPin, dye)) == null,
					"one exact opening proof per fixture");
			}
		}
		return work;
	}

	private static Map<String, String> exactAliasRows(Path path, List<String> proof, String band) throws IOException
	{
		final var result = new HashMap<String, String>();
		try (var in = reader(table(path, proof, ALIASES)))
		{
			in.readLine();
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				if (f[3].startsWith(band)) { result.put(f[0], line); }
			}
		}
		return result;
	}

	private static Map<String, ExactForecast> exactForecasts(Path path, List<String> proof, String name) throws IOException
	{
		final var forecasts = new HashMap<String, ExactForecast>();
		try (var in = reader(table(path, proof, name + "-opening-members.tsv.gz")))
		{
			header(in, "driver", "fixture", "stockOpeningLaw", "firstDiscoveryWork", "qualificationCredit", "refusal");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 6 && f[4].equals("NONE"), "exact historical model forecast row");
				if (f[2].equals("-")) { continue; }
				require(f[2].matches("[a-f0-9]{64}") && f[5].equals("-")
					&& (f[3].equals("WAIT_FOR_SHARED_OPENING") || f[3].equals("KEEP_ORIGINAL"))
					&& forecasts.putIfAbsent(f[0], new ExactForecast(f[1], f[2], f[3].equals("WAIT_FOR_SHARED_OPENING"))) == null,
					"one admitted exact opening forecast");
			}
		}
		require(forecasts.size() == Integer.parseInt(field(proof, "stockOpeningProjections")), "complete historical opening projections");
		return forecasts;
	}

	static boolean stockContactCandidate(Objective driver)
	{
		return (driver.domain() == 'p' || driver.domain() == 'o' && driver.rightSize() == 1) && driver.distance() > 0
			&& !driver.fixturePin().isEmpty() && driver.blindFixturePin().isEmpty() && AcademyBasicAttackModel.directDriver(driver)
			&& switch (AcademyBasicAttackModel.route(driver.weaponFamily()))
			{
				case SINGLE, DUAL -> true;
				default -> false;
			};
	}

	private static boolean approvedCandidate(List<String> proof, String band, Objective driver) throws IOException
	{
		if (optionBand(band))
		{
			return List.of(AcademyOptionContact072.VERSION, FRESH_AUGMENT_LAW, COMPOSED_STATUS_CHAIN_LAW).contains(field(proof, "componentsRule"))
				&& AcademyOpeningHitPlan.candidate(driver)
				&& band.matches("COMPONENTS:OPTION_REACTION:(ATTACK|CRITICAL):(SINGLE|DUAL):AUGMENT:TRIGGER:IMPACT:[_NC]{2}:.*");
		}
		if (band.startsWith(FRESH_AUGMENT_BAND))
		{
			return List.of(FRESH_AUGMENT_LAW, COMPOSED_STATUS_CHAIN_LAW).contains(field(proof, "componentsRule"))
				&& driver.weaponFamily() == WeaponType.SWORD
				&& AcademyOpeningHitPlan.candidate(driver) && band.matches(FRESH_AUGMENT_BAND + "SINGLE:AUGMENT:ACTIVE:IMPACT:[_NC]{2}:.*");
		}
		if (!band.startsWith("COMPONENTS:STOCK_CONTACT:")) { return AcademyOpeningHitPlan.candidate(driver); }
		final String rule = field(proof, "componentsRule");
		final boolean extendedOpponent = List.of(AcademyStatusChain072.EXTENDED_OPPONENT_VERSION, AcademyOptionContact072.VERSION,
			FRESH_AUGMENT_LAW, COMPOSED_STATUS_CHAIN_LAW).contains(rule);
		final boolean opponent = rule.equals(AcademyStatusChain072.OPPONENT_VERSION) || extendedOpponent;
		final boolean chain = rule.equals(AcademyStatusChain072.VERSION) || opponent;
		final boolean directional = rule.equals(DIRECTIONAL_REACTION_LAW) || chain;
		final boolean partyStatus = rule.equals(STOCK_PARTY_STATUS_LAW) || directional;
		if (band.startsWith(COMPOSED_STATUS_CHAIN_BAND))
		{
			return rule.equals(COMPOSED_STATUS_CHAIN_LAW) && driver.domain() == 'p' && stockContactCandidate(driver)
				&& band.matches(COMPOSED_STATUS_CHAIN_BAND + "(OWNED|PREPARED):(SINGLE|CHAIN):(TRAIT|NO_TRAIT):"
					+ "(IMMOBILE|MOBILE):(ON_LEAD|ON_ALLIES):PVP:(SOLO|PARTY):.*");
		}
		if (band.startsWith("COMPONENTS:STOCK_CONTACT:OPPONENT_STATUS:"))
		{
			return opponent && stockContactCandidate(driver)
				&& band.matches("COMPONENTS:STOCK_CONTACT:OPPONENT_STATUS:" + (extendedOpponent ? "(EXTENDED:)?" : "")
					+ "(OWNED|PREPARED):(AUTONOMOUS|STATIONARY):(PVE|PVP):(SOLO|PARTY):.*")
				&& (driver.domain() == 'o' || !band.contains(":AUTONOMOUS:"));
		}
		if (band.startsWith("COMPONENTS:STOCK_CONTACT:STATUS_CHAIN:"))
		{
			return chain && stockContactCandidate(driver)
				&& band.matches("COMPONENTS:STOCK_CONTACT:STATUS_CHAIN:(OWNED|PREPARED):(SINGLE|CHAIN):(TRAIT|NO_TRAIT):"
					+ "(IMMOBILE|MOBILE):(ON_LEAD|ON_ALLIES):(PVE|PVP):(SOLO|PARTY):.*");
		}
		if (band.startsWith("COMPONENTS:STOCK_CONTACT:DIRECTIONAL:"))
		{
			return directional && stockContactCandidate(driver);
		}
		if (band.startsWith("COMPONENTS:STOCK_CONTACT:PARTY_STATUS:"))
		{
			return partyStatus && stockContactCandidate(driver) && driver.leftSize() > 1
				&& band.matches("COMPONENTS:STOCK_CONTACT:PARTY_STATUS:(OWNED|PREPARED):(SELF|ONE|PARTY|PARTY_MEMBER):"
					+ "(LEAD_SOURCE|ALLY_SOURCE):(ON_LEAD|ON_ALLIES):(PVE|PVP):PARTY:.*");
		}
		if (band.startsWith("COMPONENTS:STOCK_CONTACT:PREPARED_STATUS:"))
		{
			return (rule.equals(STOCK_STATUS_OPENING_LAW) || partyStatus) && stockContactCandidate(driver)
				&& band.matches("COMPONENTS:STOCK_CONTACT:PREPARED_STATUS:(OWNED|PREPARED):(SELF|PARTY):.*")
				&& (!band.contains(":PARTY:PVE:") && !band.contains(":PARTY:PVP:") || driver.leftSize() == 1);
		}
		if (band.startsWith("COMPONENTS:STOCK_CONTACT:SETTLEMENT:"))
		{ return (rule.equals(STOCK_SETTLEMENT_LAW) || rule.equals(STOCK_STATUS_OPENING_LAW) || partyStatus) && stockContactCandidate(driver); }
		return stockContactCandidate(driver) && (rule.equals(STOCK_CONTACT_LAW) || rule.equals(STOCK_SETTLEMENT_LAW) || rule.equals(STOCK_STATUS_OPENING_LAW) || partyStatus
			|| rule.equals(PVE_STOCK_CONTACT_LAW) && driver.domain() == 'o');
	}

	private static boolean samePreparationType(String[] fields, Objective alias, Objective representative)
	{
		if (fields[3].startsWith("COMPONENTS:"))
		{
			return fields[4].equals("fixture:" + alias.fixturePin()) && fields[5].equals("fixture:" + representative.fixturePin());
		}
		if (fields[3].startsWith("HENNA:"))
		{
			final String pattern = "henna:[1-9][0-9]*(?:,[1-9][0-9]*){0,2}";
			return alias.weaponFamily() == WeaponType.NONE && representative.weaponFamily() == WeaponType.NONE
				&& fields[4].matches(pattern) && fields[5].matches(pattern);
		}
		final String pattern = "augment:[1-9][0-9]*:[1-9][0-9]*:[1-9][0-9]*";
		return fields[4].matches(pattern) && fields[5].matches(pattern);
	}

	private static Map<String, ComponentMember> componentMembers(Path path, List<String> proof) throws IOException
	{
		require(List.of(COMPONENT_LAW, IMPACT_COMPONENT_LAW, PVE_STOCK_CONTACT_LAW, STOCK_CONTACT_LAW, STOCK_SETTLEMENT_LAW,
			STOCK_STATUS_OPENING_LAW, STOCK_PARTY_STATUS_LAW, DIRECTIONAL_REACTION_LAW, AcademyStatusChain072.VERSION,
			AcademyStatusChain072.OPPONENT_VERSION, AcademyStatusChain072.EXTENDED_OPPONENT_VERSION, AcademyOptionContact072.VERSION,
			FRESH_AUGMENT_LAW, COMPOSED_STATUS_CHAIN_LAW)
			.contains(field(proof, "componentsRule")),
			"versioned reachability of first-discovery products");
		final var members = new HashMap<String, ComponentMember>();
		try (var in = reader(table(path, proof, COMPONENT_MEMBERS)))
		{
			header(in, "driver", "fixture", "componentFamily", "stockOpeningLaw", "firstDiscoveryWork", "qualificationCredit", "refusal");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 7 && f[1].matches("[a-f0-9]{64}") && f[5].equals("NONE")
					&& (f[4].equals("KEEP_ORIGINAL") || f[4].equals("WAIT_FOR_SHARED_OPENING")), "no model qualification credit");
				if (f[2].equals("-"))
				{
					require(f[3].equals("-") && f[4].equals("KEEP_ORIGINAL"), "retain unmapped original work");
					continue;
				}
				require(f[2].matches("[a-f0-9]{64}") && f[3].matches("[a-f0-9]{64}") && f[6].equals("-")
					&& members.putIfAbsent(f[0], new ComponentMember(f[1], f[2], f[3], f[4].equals("WAIT_FOR_SHARED_OPENING"))) == null,
					"unique calculated first-discovery member");
			}
		}
		require(members.size() == Integer.parseInt(field(proof, "stockOpeningProjections")), "complete component family member table");
		return members;
	}

	private AcademyBasicFixtureFamily072() { }
}
