package org.l2jmobius.gameserver.phantoms.combat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Comparator;
import java.util.Map;
import java.util.TreeMap;
import java.util.Set;

import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** Offline, outcome-free stock screen. Only untouched shards can supply recipients. */
public final class AcademyFieldScenes087
{
	static final String INDEX = "5a3e21c2f56f01cc51b02696ec600cb63c4a0f0b7b1d1066be3b5597708fd7c9";
	static final String BASE = "a51b86f45d503eb480c7236e75bb9ea5916868c9bc3869ec067949e8debfd7fc";
	static final String PLAN = "0195ee2bed70dabe6171de0274cc45a049b7952232bcf7384179eb6b21ae334c";
	static final Set<Integer> DONORS = Set.of(0, 136, 137, 151, 158);

	public static void main(String[] args) throws Exception
	{
		if (args.length == 3 && args[0].equals("select")) { select(Path.of(args[1]), Path.of(args[2])); return; }
		try { screen(Path.of(args[0]).toRealPath(), Path.of(args[1]).toRealPath()); }
		finally { org.l2jmobius.commons.threads.ThreadPool.shutdown(); }
	}

	private static void screen(Path program, Path out) throws Exception
	{
		if (!Files.isRegularFile(out.resolve(".codex-owned.json")) || !AcademyKnowledge.enginePin().equals(AcademyCampaignWorker.SERVITOR_ENGINE))
		{ throw new IllegalArgumentException("Field engine or scratch"); }
		final var catalogue = AcademyProgram070.candidateCatalogue(program, INDEX);
		final var index = Files.readAllLines(program.resolve("index.tsv"));
		final Path stock = Path.of(".").toRealPath();
		AcademyActors.bootstrap(stock, Path.of(System.getProperty("phantom.academy.geo")));
		final var idle = AcademyActors.idleBaseline();
		final var knowledge = AcademyCampaignWorker.loadWorkerGeneration(program.resolve("baselines/" + BASE + ".academy"), AcademyKnowledge.stockPin(stock, true), false);
		final var accepted = new java.util.HashSet<String>();
		knowledge.forEachComponent(row -> accepted.add(row.feature()));
		final var report = new StringBuilder();
		int opened = 0;
		for (int i = 0; i < catalogue.size(); i++)
		{
			final String[] slot = index.get(i + 1).split("\t");
			final boolean donor = DONORS.contains(i);
			if (!donor && !slot[1].equals("-")) { continue; }
			final String pattern = "n-1_[0-9]+_" + (donor ? "[0-9]+" : "(?:[1-9]|1[0-9])") + "_[0-9]+_0_0_0_0_22_"
				+ (donor ? "[a-z]+" : "(?:sword|blunt|dagger)") + "@o11\\^[a-f0-9]{64}";
			if (Files.readAllLines(program.resolve("catalogue/" + slot[0] + ".tsv")).stream().noneMatch(line -> line.matches("driver\t" + pattern))) { continue; }
			final var slice = catalogue.slice(i);
			if (!donor && !slice.trials().isEmpty()) { throw new IllegalStateException("Prior recipient"); }
			for (String id : slice.target().drivers().stream().sorted().toList())
			{
				if (!id.matches(pattern)) { continue; }
				final var objective = AcademyObjectivePlan.decode(id);
				final var recipe = slice.target().fixtures().get(objective.fixturePin());
				if (recipe.setup() == null || recipe.setup().npcs().size() != 1 || !recipe.setup().linkedActors().isEmpty()
					|| !AcademyBasicAttackModel.directDriver(objective)
					|| !objective.matchesFixture(recipe) || !objective.fixturePin().equals(AcademyCampaignPlan.Job.fixturePin(recipe))) { continue; }
				if (++opened > 900) { throw new IllegalStateException("Screen budget"); }
				try (var scene = AcademyActors.open(recipe, 0, objective.distance(), objective.weaponFamily(), recipe.setup().encounter(), true, null, false, null))
				{
					final var actor = scene.left().getFirst();
					final var npc = scene.monsters().getFirst();
					final String key = AcademyTactics.componentKey(actor, npc, null);
					final String context = AcademyTactics.context(actor, npc, false, null);
					final boolean known = accepted.contains(key + "!" + AcademyHitFamilyFit072.COMPONENT);
					final double day = (Formulas.physicalHitChance(actor, npc, false) + 1) / 1000d;
					final double night = (Formulas.physicalHitChance(actor, npc, true) + 1) / 1000d;
					final double critical = AcademyBasicAttackModel.criticalRolls(Formulas.physicalCriticalRate(actor, npc)) / 1000d;
					if (known == donor && key.contains("@NPC:") && AcademyBasicAttackModel.route(actor.getAttackType()) == AcademyBasicAttackModel.Route.SINGLE)
					{
						report.append(String.join("\t", known ? "SOURCE" : "FRESH", "" + i, slice.catalogue(), id, key, context,
							"" + day, "" + night, "" + critical, "" + npc.getLevel(), actor.getAttackType().name())).append('\n');
					}
				}
				catch (AcademyActors.Unsupported unavailable) { System.out.println("SKIP " + id + " " + unavailable.getMessage()); }
				AcademyActors.requireIdle(idle);
			}
		}
		AcademyProgram070.candidateCatalogue(program, INDEX);
		Files.writeString(out.resolve("scenes.tsv"), report, StandardOpenOption.CREATE_NEW);
		System.out.println("FIELD_SCENES opened=" + opened + " retained=" + report.toString().lines().count());
	}

	static String sealed(Path directory, String model) throws Exception
	{
		final String[] proof = Files.readString(directory.resolve("sealed.tsv")).stripTrailing().split("\t");
		final String events = PhantomCombatTrainingCampaign.read(directory.resolve("events.tsv"), 8 << 20);
		if (proof.length != 6 || !proof[0].equals("DETACHED") || !proof[3].equals(model)
			|| !proof[4].equals(PhantomCombatScenarioGenerator.digest(events)) || !events.startsWith(AcademyField087.HEADER + "\n")
			|| Files.exists(directory.resolve("failure.txt"))) { throw new IllegalStateException("Unsealed observations"); }
		return events;
	}

	// Match an invariant native first roll. Never generalize damage, shot use or another action.
	static String bucket(String weapon, double chance)
	{
		return weapon + ":" + chance;
	}

	private static void select(Path program, Path out) throws Exception
	{
		final String events = sealed(out.resolve("field/selection"), "-");
		final var support = new TreeMap<String, Set<String>>();
		for (String row : events.lines().skip(1).toList())
		{
			// Deliberately ignore all outcomes, including misses.
			final String[] f = row.split("\t", 12);
			if (Integer.parseInt(f[2]) <= 19 && f[4].equals("NONE"))
			{ support.computeIfAbsent(bucket(f[3], Double.parseDouble(f[10])), k -> new java.util.TreeSet<>()).add(f[0]); }
		}
		final var candidates = new TreeMap<String, Map<Integer, java.util.List<String>>>();
		final var inventory = Files.readAllLines(out.resolve("scenes.tsv"));
		final var forecasts = new TreeMap<String, AcademyKnowledge.ComponentEstimate>();
		AcademyKnowledge.load(program.resolve("baselines/" + BASE + ".academy"), AcademyShadowModel072.SOURCE)
			.forEachComponent(row -> forecasts.put(row.feature(), row));
		AcademyProgram070.candidateCatalogue(program, INDEX);
		for (String line : inventory)
		{
			final String[] t = line.split("\t");
			final double nativeHit = Double.parseDouble(t[6]);
			final String group = bucket(t[10], nativeHit);
			if (!t[0].equals("FRESH") || !t[6].equals(t[7]) || !t[5].startsWith("PVE/READY/W:" + t[10] + ":NONE:")
				|| support.getOrDefault(group, Set.of()).size() < 2) { continue; }
			final String feature = t[4] + "!" + AcademyHitFamilyFit072.COMPONENT;
			if (forecasts.containsKey(feature)) { continue; }
			for (String source : inventory)
			{
				final String[] s = source.split("\t");
				if (!s[0].equals("SOURCE") || !s[6].equals(t[6]) || !s[7].equals(t[7])) { continue; }
				final var donor = forecasts.get(s[4] + "!" + AcademyHitFamilyFit072.COMPONENT);
				if (donor == null || !AcademyPreFit085.usable(donor, feature, nativeHit)) { continue; }
				final String proposal = String.join("|", t[4], AcademyObjectivePlan.decode(s[3]).fixturePin(),
					PhantomCombatScenarioGenerator.digest(donor.feature()), "" + donor.change(), t[6]);
				candidates.computeIfAbsent(group, k -> new TreeMap<>()).computeIfAbsent(Integer.parseInt(t[1]), k -> new java.util.ArrayList<>())
					.add(String.join("\t", t[1], t[2], t[3], proposal));
				break;
			}
		}
		final StringBuilder pass = new StringBuilder(AcademyPreFit085.header(INDEX));
		final var chosen = new java.util.HashSet<Integer>();
		for (String group : candidates.keySet().stream().sorted(Comparator.<String>comparingInt(g -> support.get(g).size()).reversed()).toList())
		{
			final var options = candidates.get(group);
			// Prefer a pair in one untouched shard. Ties use catalogue order, never rewards.
			final var shard = options.keySet().stream().filter(i -> !chosen.contains(i) && options.get(i).size() >= 2).findFirst();
			if (shard.isEmpty()) { continue; }
			chosen.add(shard.get());
			options.get(shard.get()).stream().limit(2).forEach(row -> pass.append(row).append('\n'));
			System.out.println("FIELD " + group + " encounters=" + support.get(group).size() + " shard=" + shard.get());
			if (chosen.size() == 2) { break; }
		}
		if (chosen.size() != 2) { throw new IllegalStateException("Insufficient independent roll support " + support); }
		Files.writeString(out.resolve("pass.tsv"), pass, StandardOpenOption.CREATE_NEW);
		System.out.println("PASS " + PhantomCombatScenarioGenerator.digest(pass.toString()));
	}

	private AcademyFieldScenes087() { }
}
