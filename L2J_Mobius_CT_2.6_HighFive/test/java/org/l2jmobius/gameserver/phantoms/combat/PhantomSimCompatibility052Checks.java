package org.l2jmobius.gameserver.phantoms.combat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatAdvisor.MatchedCounters;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.Gear;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.Matched;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.MatchedSnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.MatchedSnapshot.LookupState;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.MatchedSnapshot.Prefix;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.Scene;

/** Read-only course evidence and deterministic checks against the original export, without running the trainer. */
public final class PhantomSimCompatibility052Checks
{
	public static void main(String[] args) throws Exception
	{
		if (args[0].equals("model"))
		{
			System.out.println(PhantomSimCompatibility052.reviewedFingerprint(Path.of(args[1])));
			System.out.println(PhantomSimCompatibility052.gameCodeFingerprint(Path.of(args[1])));
			return;
		}
		final Path dist = Path.of(args[1]).toRealPath();
		final Path tools = dist.resolve("tools/combat-training");
		final Path corpus = dist.resolve("learned/combat-training");
		final Path course = corpus.resolve("adaptive-049-course");
		final String sha = PhantomSimCompatibility052.GENERATION, stock = PhantomSimCompatibility052.STOCK;
		final Path export = corpus.resolve("export");
		final var raw = MatchedSnapshot.open(export.resolve(sha + ".matched-sim"), sha, stock);
		if (args[0].equals("audit"))
		{
			audit(raw, course, args.length > 2 ? Path.of(args[2]) : null);
			return;
		}
		final Path scratch = Path.of(args[2]).toRealPath();
		check(Files.isRegularFile(scratch.resolve(".codex-owned.json")), "isolated scratch required");
		final Path lane = Files.createTempDirectory(scratch, "proof052-");
		final Path descriptor = Files.createDirectory(lane.resolve("combat-v2")).resolve("sim049-last-good-" + raw.plan() + ".tsv");
		final var start = raw.started();
		final var later = start.plus(Duration.ofDays(8));
		final var policy = new PhantomSimPublicationFollow.Policy(raw.plan(), raw.input(), raw.artifact(), start, raw.stock());
		final Path game = dist.resolve("game");
		final var proof = new PhantomSimCompatibility052(game, tools, course, game, game);
		if (args[0].equals("reject"))
		{
			refused(() -> proof.attest(sha, raw), args[3]);
			check(proof.state().equals(args[3]), "wrong compatibility rejection: " + proof.state());
			System.out.println("052 rejected " + proof.state());
			return;
		}
		final var follow = new PhantomSimPublicationFollow(policy, tools.resolve("trainer-status.json"), export, descriptor, proof);
		check(raw.fresh(start) && !raw.fresh(later) && !raw.fresh(start.minusMillis(1)), "legacy seven-day boundary");
		var loaded = follow.refresh(1, later);
		check(loaded != null, "real 049 proof refused: " + proof.state() + "/" + follow.state());
		final var attested = loaded.snapshot();
		check(attested.started().equals(start) && attested.rows().equals(raw.rows()) && !attested.fresh(start.minusMillis(1)),
			"attested generation changed original rows or start");
		final var cold = new PhantomSimPublicationFollow(policy, lane.resolve("absent"), export, descriptor,
			new PhantomSimCompatibility052(game, tools, course, game, game));
		check(cold.refresh(1, later) != null && cold.recovered(), "cold recovery at day 8");
		refused(() -> proof.attest("0".repeat(64), raw), "foreign generation");
		final Path foreignTools = Files.createDirectory(lane.resolve("foreign"));
		final byte[] manifest = Files.readAllBytes(tools.resolve("inputs.tsv"));
		manifest[0] ^= 1;
		Files.write(foreignTools.resolve("inputs.tsv"), manifest);
		refused(() -> new PhantomSimCompatibility052(game, foreignTools, course, game, game).attest(sha, raw), "changed stock input");
		refused(() -> new PhantomSimCompatibility052(game, tools, course, lane, game).attest(sha, raw), "foreign active datapack");
		refused(() -> new PhantomSimCompatibility052(game, tools, course, game, lane).attest(sha, raw), "foreign working stock configuration");
		aliasChecks(attested);
		demandBound();
		PhantomSimCompatibility052.invalidateForReload();
		check(!attested.fresh(later) && !PhantomSimCompatibility052.dispatch(() -> true, false), "an admitted reload left SIM usable");
		System.out.println("052 real 049 validity, cold day 8, foreign pins, distance scope and bounded demand: PASS");
	}

	private static void audit(MatchedSnapshot snapshot, Path course, Path demand) throws Exception
	{
		final var ledger = new CombatTrainingCourseLedger(course, snapshot.plan(), 4155, false);
		check(ledger.cursor() == 4155 && ledger.active() == null && "COURSE_COMPLETE".equals(ledger.terminal())
			&& snapshot.checkpoint().equals(ledger.proof()), "real terminal proof mismatch");
		final var demandCells = new HashMap<String, String>();
		if (demand != null)
		{
			for (String line : Files.readAllLines(demand)) { demandCells.put(line, "UNKNOWN"); }
		}
		final var counts = new TreeMap<String, Long>();
		for (String payload : ledger.closed())
		{
			final var lines = payload.lines().toList();
			final String[] header = lines.getFirst().split("\t");
			if (header[2].equals("true")) { continue; }
			String band = null, verdict = null;
			for (String line : lines.subList(1, lines.size()))
			{
				final String[] fields = line.split("\t");
				if (fields[0].equals("C"))
				{
					if (band != null) { tally(counts, demandCells, header, band, verdict); }
					band = fields[1] + "/" + fields[2];
					verdict = fields[3].equals("0".repeat(64)) ? "MISSING" : "INHERITED";
				}
				else if (fields[0].equals("L")) { verdict = fields[3]; }
			}
			if (band != null) { tally(counts, demandCells, header, band, verdict); }
		}
		System.out.println("terminal outcomes " + counts);
		System.out.println("qualified " + snapshot.rows().size());
		show("classes", snapshot, row -> row.scene().classId(), 12);
		show("levels", snapshot, row -> row.scene().level(), 32);
		show("weapon families", snapshot, row -> row.scene().gear().family(), 12);
		show("item ids", snapshot, row -> row.scene().gear().itemId(), 8);
		show("NPC ids", snapshot, row -> row.scene().target().npcId(), 8);
		show("source distances", snapshot, row -> row.scene().gear().distance(), 12);
		System.out.println("052 qualified class/level <=15 " + snapshot.rows().stream().filter(row -> row.scene().level() <= 15)
			.collect(Collectors.groupingBy(row -> "c" + row.scene().classId() + "_l" + row.scene().level(), TreeMap::new, Collectors.counting())));
		System.out.println("052 alternate native candidates (upper HP and MP): " + snapshot.rows().stream()
			.filter(row -> MatchedSnapshot.melee(row.scene()) != null && row.bands().hp() == 1 && row.bands().mp() == 1)
			.sorted(Comparator.comparingInt(row -> row.scene().level())).limit(12)
			.map(row -> row.scene().classId() + "/" + row.scene().level() + "/" + row.scene().gear().itemId() + "/"
				+ row.scene().target().npcId() + "/" + row.actions().get(row.preferred()).id()).toList());
		if (!demandCells.isEmpty()) { System.out.println("exact joined demand " + demandCells.values().stream()
			.collect(Collectors.groupingBy(Function.identity(), TreeMap::new, Collectors.counting()))); }
	}

	public record NativeRow(int profession, int level, int item, int npc, Set<Integer> actions) { }

	public static void observeNativeReceipt(Player actor)
	{
		final var receipt = actor.getNativeWorkOwner().evidence().lastDamage();
		PhantomCombatExperience.active().observe(receipt, System.nanoTime(), System.currentTimeMillis());
	}

	public static List<NativeRow> nativeRows(Path publication) throws Exception
	{
		final var snapshot = MatchedSnapshot.open(publication, PhantomSimCompatibility052.GENERATION, PhantomSimCompatibility052.STOCK);
		final var rows = snapshot.rows().stream().filter(row -> MatchedSnapshot.melee(row.scene()) != null
			&& row.bands().hp() == 1 && row.bands().mp() == 1).toList();
		final var chosen = new java.util.LinkedHashSet<NativeRow>();
		for (int offset = 0; offset < 4; offset++)
		{
			final var seen = new HashMap<Integer, Integer>();
			for (var row : rows)
			{
				final var scene = row.scene();
				if (seen.merge(scene.classId(), 1, Integer::sum) != offset + 1) { continue; }
				chosen.add(new NativeRow(scene.classId(), scene.level(), scene.gear().itemId(), scene.target().npcId(),
					row.actions().stream().map(PhantomCombatKnowledge.Skill::id).collect(Collectors.toUnmodifiableSet())));
			}
		}
		return chosen.stream().limit(48).toList();
	}

	private static void tally(Map<String, Long> counts, Map<String, String> demand, String[] header, String band, String verdict)
	{
		counts.merge(header[1] + "/" + verdict, 1L, Long::sum);
		demand.computeIfPresent(header[0] + "/" + band, (key, old) -> verdict);
	}

	private static void show(String label, MatchedSnapshot snapshot, Function<Matched, ?> field, int limit)
	{
		final var counts = snapshot.rows().stream().collect(Collectors.groupingBy(field, Collectors.counting()));
		System.out.println(label + " unique=" + counts.size() + " counts=" + counts.entrySet().stream()
			.sorted(Comparator.<Map.Entry<?, Long>, Long>comparing(Map.Entry::getValue).reversed()
				.thenComparing(entry -> entry.getKey().toString())).limit(limit).toList());
	}

	private static void aliasChecks(MatchedSnapshot snapshot)
	{
		int compatible = 0;
		for (var row : snapshot.rows())
		{
			final Scene scene = row.scene();
			final var gear = scene.gear();
			if (MatchedSnapshot.melee(scene) == null || gear.range() <= 1) { continue; }
			final var preferred = row.actions().get(row.preferred());
			final var stock = row.actions().stream().filter(skill -> !skill.equals(preferred)).findFirst().orElseThrow();
			final var now = snapshot.started();
			final var exact = snapshot.lookup(scene, row.bands(), row.actions(), stock, now);
			check(exact.state() == LookupState.PREFERENCE && !exact.compatible() && preferred.equals(exact.preference()), "exact lookup precedence");
			final int otherDistance = gear.distance() == 1 ? 2 : 1;
			final Scene near = distance(scene, otherDistance);
			final var alias = snapshot.lookup(near, row.bands(), row.actions(), stock, now);
			if (!alias.compatible() || alias.state() != LookupState.PREFERENCE) { continue; }
			if (compatible++ == 0)
			{
				System.out.printf("052 REAL ALIAS class=%d level=%d item=%d npc=%d hp=%d mp=%d distance=%d/%d range=%d action=%d stock=%d%n",
					scene.classId(), scene.level(), gear.itemId(), scene.target().npcId(), row.bands().hp(), row.bands().mp(),
					gear.distance(), otherDistance, gear.range(), preferred.id(), stock.id());
			}
			check(preferred.equals(alias.preference()) && alias.sourceDistance() == gear.distance() && row.proof().equals(alias.sourceProof()),
				"source evidence lost");
			check(snapshot.lookup(near, row.bands(), row.actions().reversed(), stock, now).state() == LookupState.ACTION_POLICY_MISMATCH,
				"distance alias ignored policy order");
			check(snapshot.lookup(distance(scene, gear.range() + 1), row.bands(), row.actions(), stock, now).preference() == null,
				"distance alias crossed melee range");
			final var target = new PhantomSimTactics.Target(scene.target().npcId(), scene.target().level(), "0".repeat(64));
			final var changed = new Scene(scene.profile(), scene.classId(), scene.level(), scene.levelBand(), near.gear(), target,
				scene.effect(), scene.policyEnvelope());
			check(snapshot.lookup(changed, row.bands(), row.actions(), stock, now).preference() == null, "changed target statistics");
			if (compatible == 1) { incompatibleScenes(snapshot, row, near, stock); }
		}
		check(compatible > 0, "no real compatibility-positive row");
		System.out.println("052 real compatible rows at alternate legal distance: " + compatible);
	}

	private static void incompatibleScenes(MatchedSnapshot snapshot, Matched row, Scene near, PhantomCombatKnowledge.Skill stock)
	{
		final var gear = near.gear();
		final var differentGear = new Gear(gear.itemId() + 1_000_000, gear.family(), gear.grade(), gear.slots(), gear.combatStats(), gear.distance(),
			gear.range(), gear.ammunitionItem(), gear.ammunition());
		final var effect = new PhantomSimTactics.Effect(1040, 1, near.effect().baselineTraits(), near.effect().candidateTraits());
		for (var changed : List.of(
			new Scene(65534, near.level(), near.levelBand(), gear, near.target(), near.effect(), near.policyEnvelope()),
			new Scene(near.classId(), near.level() + 100, near.levelBand(), gear, near.target(), near.effect(), near.policyEnvelope()),
			new Scene(near.classId(), near.level(), near.levelBand(), differentGear, near.target(), near.effect(), near.policyEnvelope()),
			new Scene(near.classId(), near.level(), near.levelBand(), gear, near.target(), effect, near.policyEnvelope())))
		{
			check(snapshot.lookup(changed, row.bands(), row.actions(), stock, snapshot.started()).preference() == null,
				"distance alias changed another identity field");
		}
		final var blocked = snapshot.attested(Set.of(new MatchedSnapshot.Key(MatchedSnapshot.melee(near), row.bands())));
		check(blocked.lookup(near, row.bands(), row.actions(), stock, snapshot.started()).state() == LookupState.AMBIGUOUS
			&& blocked.lookup(row.scene(), row.bands(), row.actions(), stock, snapshot.started()).state() == LookupState.PREFERENCE,
			"conflicting source refused its exact row or admitted a compatible one");
	}

	public static Set<Integer> pairedDistances(Path datapack, Path publication, Player actor, Monster target, int x, int y, int z) throws Exception
	{
		final var generator = new PhantomCombatScenarioGenerator(PhantomCombatContextCatalog.load(datapack));
		final var raw = MatchedSnapshot.open(publication, PhantomSimCompatibility052.GENERATION, PhantomSimCompatibility052.STOCK);
		actor.setXYZ(x, y, z);
		target.setXYZ(x + 8, y, z);
		final var source = PhantomCombatScalarTraining.captureGraded(generator, actor, target, null);
		target.setXYZ(x + 12, y, z);
		final var nearby = PhantomCombatScalarTraining.captureGraded(generator, actor, target, null);
		final var sourceScene = PhantomSimTactics.capture(source, source.move(-1));
		final var nearbyScene = PhantomSimTactics.capture(nearby, nearby.move(-1));
		final var actions = java.util.stream.Stream.concat(java.util.stream.Stream.of(source.ordinaryAction()), source.skills().stream()).toList();
		check(sourceScene.gear().distance() == 8 && nearbyScene.gear().distance() == 12
			&& MatchedSnapshot.melee(sourceScene).equals(MatchedSnapshot.melee(nearbyScene))
			&& raw.rows().stream().anyMatch(row -> row.scene().equals(sourceScene) && row.actions().equals(actions)),
			"scalar pair does not reproduce a real source row and its policy");
		for (int move = -1; move < source.skills().size(); move++)
		{
			for (long seed : List.of(52049L, 52050L, 52051L))
			{
				check(PhantomCombatScalarTraining.compare(source, move, seed).equals(PhantomCombatScalarTraining.compare(nearby, move, seed)),
					"distance changed the stock scalar rollout or witness");
			}
		}
		target.setXYZ(x + sourceScene.gear().range() + 2, y, z);
		try { PhantomCombatScalarTraining.captureGraded(generator, actor, target, null); }
		catch (IllegalArgumentException expected)
		{
			check(expected.getMessage().startsWith("BASIC_ATTACK_RANGE_OR_VISIBILITY"), "unexpected out-of-range refusal");
			System.out.println("052 actual stock capture 8/12: identical per-action paired rollouts, out-of-range refused");
			return actions.stream().map(PhantomCombatKnowledge.Skill::id).collect(Collectors.toUnmodifiableSet());
		}
		throw new AssertionError("stock scalar capture accepted an out-of-range distance");
	}

	private static Scene distance(Scene scene, int distance)
	{
		final var gear = scene.gear();
		return new Scene(scene.profile(), scene.classId(), scene.level(), scene.levelBand(),
			new Gear(gear.itemId(), gear.family(), gear.grade(), gear.slots(), gear.combatStats(), distance, gear.range(),
				gear.ammunitionItem(), gear.ammunition()), scene.target(), scene.effect(), scene.policyEnvelope());
	}

	private static void demandBound()
	{
		final var counters = new MatchedCounters();
		for (int i = 0; i < 1280; i++)
		{
			if (!counters.sampleDemand()) { continue; }
			counters.recordDemand(new MatchedCounters.Demand(0, 1, i, 1, new PhantomSimTactics.ResourceBands(1, 1),
				Prefix.GEAR, "PROJECTED", null));
		}
		final String result = counters.demandJson();
		check(result.contains("\"seen\":1280,\"sampled\":160") && result.contains("\"overflow\":32,\"busy\":0")
			&& result.split("\"count\":1", -1).length == 129, "sample accounting or 128-key cap");
	}

	private static void refused(Checked action, String reason) throws Exception
	{
		try { action.run(); }
		catch (java.io.IOException expected) { return; }
		throw new AssertionError("admitted " + reason);
	}

	@FunctionalInterface private interface Checked { void run() throws Exception; }
	private static void check(boolean ok, String description) { if (!ok) { throw new AssertionError(description); } }
}
