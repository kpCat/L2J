package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.atomicWrite;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.line;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.require;

import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.conditions.ConditionGameTime;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.phantoms.combat.CombatTraining053Plan.Actor;
import org.l2jmobius.gameserver.phantoms.combat.CombatTraining053Plan.Phase;
import org.l2jmobius.gameserver.phantoms.combat.CombatTraining053Plan.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.CombatTraining055Supplement.Scene;
import org.l2jmobius.gameserver.phantoms.combat.CombatTraining055Supplement.SceneKey;
import org.l2jmobius.gameserver.phantoms.combat.CombatTraining055Supplement.Shots;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Skill;
import org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.Cell;
import org.l2jmobius.gameserver.phantoms.combat.PhantomReserveShots055.Channel;
import org.l2jmobius.gameserver.phantoms.combat.PhantomReserveShots055.Stock;
import org.l2jmobius.gameserver.phantoms.combat.PhantomShotAwareCombatTraining.Fixture;
import org.l2jmobius.gameserver.phantoms.combat.PhantomShotAwareCombatTraining.Mode;
import org.l2jmobius.gameserver.phantoms.combat.PhantomShotSimIndex.Bands;
import org.l2jmobius.gameserver.phantoms.combat.PhantomShotSimIndex.Key;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Source attestation on the original 053 classpath and plan generation on the 056 classpath. */
final class CombatTraining056Plan
{
	private static final Set<String> FAMILIES = Set.of("SWORD", "BLUNT", "DAGGER", "ANCIENTSWORD", "RAPIER");
	private static final int SOURCE_LIMIT = 8 * PhantomReserveCourse056.MIB;
	private static final int MAX_EXTRA_DEMAND = 128;
	private static final int ABUNDANT = PhantomReserveShots055.ABUNDANT_USES;
	private static final Shots NONE = new Shots(Mode.NONE, 0, false, false);
	private static final Shots SS = new Shots(Mode.SS, ABUNDANT, true, false);
	private record Source(Actor actor, Recipe recipe, int ordinal, String capture, String frame, int demand, Phase phase) { }
	private record Captured(Source source, String portable, Fixture fixture, List<Skill> actions) { }
	private record Regime(boolean prepares, Shots physical, Shots magic) { }

	private CombatTraining056Plan() { }

	static void sources(Path dist, Path tool, Path stock) throws Exception
	{
		final var previous = CombatTraining053Course.verifyForExport(dist);
		require(previous.header().terminalProof().equals(PhantomReserveCourse056.LEGACY_TERMINAL)
			&& previous.header().sourcePublicationSha().equals(PhantomReserveCourse056.LEGACY_PUBLICATION)
			&& previous.plan().levels() == 4271 && previous.plan().professions() == 103, "LEGACY_SOURCE");
		final var generator = new PhantomCombatScenarioGenerator(PhantomCombatContextCatalog.load(stock));
		final var frames = new LinkedHashMap<List<Integer>, Source>();
		final var refused = new HashMap<Actor, String>();
		final var slots = previous.plan().slots();
		final var closed = previous.ledger().closed();
		for (int i = 0; i < closed.size(); i++)
		{
			final var slot = slots.get(i);
			final String body = closed.get(i);
			if (!body.startsWith("CAPTURED\t"))
			{
				if (slot.phase() == Phase.BREADTH) { refused.put(slot.actor(), "SEALED_053_" + body.split("\t", 2)[0]); }
				continue;
			}
			final var fields = body.substring(0, body.indexOf('\n')).split("\t", -1);
			if (!FAMILIES.contains(fields[11]) || !fields[14].equals("0") || !fields[15].equals("0") || !fields[19].contains(","))
			{
				if (slot.phase() == Phase.BREADTH) { refused.put(slot.actor(), "UNSUPPORTED_055_WEAPON_OR_NO_DIRECT_ALTERNATIVE"); }
				continue;
			}
			final var recipe = new Recipe(Integer.parseInt(fields[7]), Integer.parseInt(fields[8]));
			final var source = new Source(slot.actor(), recipe, i, fields[5], digest(body), 0, slot.phase());
			frames.merge(recipeKey(slot.actor(), recipe), source, (a, b) -> b.phase() == Phase.BREADTH ? b : a);
		}
		final var demand = CombatTraining053Plan.readDemand(tool.resolve("demand.tsv"));
		final var output = new StringBuilder(line("combat-reserve-sources/056/1", previous.header().terminalProof()));
		final var covered = new HashSet<List<Integer>>();
		final var legal = slots.stream().filter(slot -> slot.phase() == Phase.BREADTH).map(CombatTraining053Plan.Slot::actor).toList();
		final var legalActors = Set.copyOf(legal);
		int acceptedDemand = 0, extra = 0;
		for (var row : demand)
		{
			if (!legalActors.contains(row.actor()) || acceptedDemand >= MAX_EXTRA_DEMAND) { continue; }
			final var key = recipeKey(row.actor(), row.recipe());
			if (!covered.add(key)) { continue; }
			final Source old = frames.get(key);
			if (old != null)
			{
				recapture053(generator, old);
				append(output, new Source(old.actor(), old.recipe(), old.ordinal(), old.capture(), old.frame(), row.count(), Phase.DEMAND));
				acceptedDemand++;
				continue;
			}
			if (extra >= MAX_EXTRA_DEMAND) { continue; }
			extra++;
			try
			{
				final var fixture = capture053(generator, row.actor(), row.recipe());
				if (!FAMILIES.contains(fixture.scalar().basic().family().name()) || fixture.actions().size() < 2) { continue; }
				final String capture = fixture.fingerprint();
				append(output, new Source(row.actor(), row.recipe(), -1, capture,
					digest(line("CURRENT_STOCK_CAPTURE", key, capture)), row.count(), Phase.DEMAND));
				acceptedDemand++;
			}
			catch (IllegalArgumentException unavailable)
			{
				output.append(line("D", row.actor().classId(), row.actor().level(), row.recipe().weapon(), row.recipe().npc(),
					CombatTrainingCurriculum.reason(unavailable.getMessage())));
			}
		}
		for (var value : frames.entrySet())
		{
			if (covered.contains(value.getKey())) { continue; }
			final Source source = value.getValue();
			recapture053(generator, source);
			append(output, source);
		}
		for (Actor actor : legal)
		{
			output.append(line("G", actor.classId(), actor.level(), refused.getOrDefault(actor, "NO_SUPPORTED_RESERVE_CAPTURE")));
		}
		StockCombatTrainingCapture.requireDatabaseFree();
		atomicWrite(tool.resolve("sources.tsv"), output.toString(), SOURCE_LIMIT, false);
		System.out.printf("SEALED_053_RECAPTURE levels=%d sourceRecipes=%d demand=%d extraAttempted=%d%n",
			legal.size(), frames.size(), acceptedDemand, extra);
	}

	private static List<Integer> recipeKey(Actor actor, Recipe recipe)
	{
		return List.of(actor.classId(), actor.level(), recipe.weapon(), recipe.npc());
	}

	private static Fixture capture053(PhantomCombatScenarioGenerator generator, Actor actor, Recipe recipe) throws Exception
	{
		final var template = ItemData.getInstance().getTemplate(recipe.weapon());
		final int expertise = PhantomCombatStockLoadout.expertiseAt(PlayerClass.getPlayerClass(actor.classId()), actor.level());
		final var weapon = PhantomCombatStockLoadout.describe(template instanceof Weapon item ? item : null, expertise);
		return ConditionGameTime.withStockCaptureNight(false, () -> StockCombatTrainingCapture.audit053(actor.classId(), actor.level(),
			weapon, recipe.npc(), (player, target) -> PhantomShotAwareCombatTraining.capture(generator, player, target)));
	}

	private static void recapture053(PhantomCombatScenarioGenerator generator, Source source) throws Exception
	{
		require(capture053(generator, source.actor(), source.recipe()).fingerprint().equals(source.capture()), "SEALED_RECAPTURE");
	}

	private static void append(StringBuilder out, Source value)
	{
		out.append(line("S", value.phase(), value.actor().classId(), value.actor().level(), value.recipe().weapon(), value.recipe().npc(),
			value.ordinal(), value.capture(), value.frame(), value.demand()));
	}

	static void prepare(Path dist, Path tool, Path corpus, Path stock, String sourceCommit, String artifact, boolean live) throws Exception
	{
		final var exact = PhantomReserveCourse056.read(tool.resolve("sources.tsv"), SOURCE_LIMIT).lines().toList();
		require(exact.getFirst().equals("combat-reserve-sources/056/1\t" + PhantomReserveCourse056.LEGACY_TERMINAL), "SOURCE_INVENTORY");
		StockCombatTrainingCapture.start053Audit(stock, stock.resolve("no-model-geodata"));
		final var generator = new PhantomCombatScenarioGenerator(PhantomCombatContextCatalog.load(stock));
		final var gaps = new LinkedHashMap<Actor, String>();
		final var extraGaps = new ArrayList<String>();
		final var captures = new ArrayList<Captured>();
		for (String entry : exact.subList(1, exact.size()))
		{
			final var row = entry.split("\t", -1);
			if (row[0].equals("G"))
			{
				gaps.put(new Actor(Integer.parseInt(row[1]), Integer.parseInt(row[2])), row[3]);
				continue;
			}
			if (row[0].equals("D")) { extraGaps.add(entry); continue; }
			if (!live && captures.size() >= 96) { continue; }
			require(row.length == 10 && row[0].equals("S"), "SOURCE_ROW");
			final var actor = new Actor(Integer.parseInt(row[2]), Integer.parseInt(row[3]));
			final var source = new Source(actor, new Recipe(Integer.parseInt(row[4]), Integer.parseInt(row[5])), Integer.parseInt(row[6]),
				row[7], row[8], Integer.parseInt(row[9]), Phase.valueOf(row[1]));
			try
			{
				final Captured captured = neutral(generator, source);
				captures.add(captured);
			}
			catch (IllegalArgumentException refused)
			{
				if (source.phase() == Phase.DEMAND)
				{
					extraGaps.add(line("D", actor.classId(), actor.level(), source.recipe().weapon(), source.recipe().npc(),
						CombatTrainingCurriculum.reason(refused.getMessage())).stripTrailing());
				}
			}
		}
		require(gaps.size() == 4271 && gaps.keySet().stream().map(Actor::classId).distinct().count() == 103, "LEGAL_DENOMINATOR");
		final var coverage = new StringBuilder(line("combat-reserve-coverage/056/1", 103, gaps.size(), digest(String.join("\n", exact) + "\n")));
		final var used = new HashSet<Key>();
		final var inherited = oldKeys(dist, used);
		coverage.append(inherited);
		final var cells = new ArrayList<Cell>();
		final var planned = new HashSet<Actor>();
		final var observed = new HashMap<List<Integer>, Bands>();
		final var context = PhantomReserveCourse056.read(tool.resolve("demand-contexts.tsv"), 64 * 1024).lines().toList();
		coverage.append(line("OBSERVED", context.getFirst()));
		for (String entry : context.subList(1, context.size()))
		{
			final var row = entry.split("\t", -1);
			require(row.length == 9 && row[8].equals("UNKNOWN_STOCK_FLAGS"), "OBSERVED_DEMAND");
			final var bands = new Bands(Integer.parseInt(row[4]), Integer.parseInt(row[5]));
			if (bands.hp() == 1 && bands.mp() >= 0 && bands.mp() <= 1)
			{
				observed.putIfAbsent(List.of(Integer.parseInt(row[0]), Integer.parseInt(row[1]), Integer.parseInt(row[2]), Integer.parseInt(row[3])), bands);
			}
			coverage.append(line("OBSERVED_BAND", entry));
		}
		final var order = Comparator.comparingInt((Captured c) -> c.source().actor().level()).thenComparingInt(c -> c.source().actor().classId());
		final var priority = captures.stream().filter(c -> c.source().demand() > 0)
			.sorted(Comparator.comparing((Captured c) -> c.source().actor().level() > 15)
				.thenComparing(Comparator.comparingInt((Captured c) -> c.source().demand()).reversed()).thenComparing(order)).toList();
		final var primary = new LinkedHashMap<Actor, Captured>();
		for (Captured c : priority)
		{
			final var high = high(c);
			final var sampled = observed.getOrDefault(recipeKey(c.source().actor(), c.source().recipe()), high);
			if (add(cells, used, c, "DEMAND", primary(c), high.mp() == 0 ? high : sampled)) { planned.add(c.source().actor()); }
			primary.putIfAbsent(c.source().actor(), c);
		}
		captures.stream().sorted(Comparator.comparing((Captured c) -> c.source().phase() != Phase.BREADTH).thenComparing(order))
			.forEach(c -> primary.putIfAbsent(c.source().actor(), c));
		for (Captured c : primary.values().stream().sorted(order).toList())
		{
			if (planned.contains(c.source().actor()) && priority.stream().anyMatch(p -> p.source().actor().equals(c.source().actor()))) { continue; }
			if (add(cells, used, c, c.source().ordinal() < 0 ? "DEMAND" : "BREADTH", primary(c), high(c))
				|| supports(c, primary(c))) { planned.add(c.source().actor()); }
		}
		for (Captured c : primary.values().stream().sorted(order).toList())
		{
			final var bands = high(c);
			for (Regime regime : variations(c))
			{
				add(cells, used, c, "VARIATION", regime, bands);
			}
			if (bands.mp() == 1) { add(cells, used, c, "VARIATION", primary(c), new Bands(1, 0)); }
		}
		for (Captured c : captures.stream().filter(c -> c.source().phase() == Phase.VARIATION).sorted(order).toList())
		{
			add(cells, used, c, "VARIATION", primary(c), high(c));
		}
		for (var pair : gaps.entrySet())
		{
			final var actor = pair.getKey();
			coverage.append(line("L", actor.classId(), actor.level(), planned.contains(actor) ? "PLANNED_OR_REUSED" : pair.getValue()));
		}
		for (String gap : extraGaps) { coverage.append(gap).append('\n'); }
		coverage.append(line("LIMITS", PhantomReserveCourse056.MAX_CELLS, PhantomReserveCourse056.BLOCK_LIMIT, 36,
			PhantomReserveCourse056.DISK_LIMIT, "HP_LOW_OUTSIDE_LIVE_RISK", "SAVED_COUNTS_ARE_NOT_LIVE_FLAGS"));
		// Fixtures exercise the real model and proof path while keeping the course bounded.
		final int count = live ? cells.size() : Math.min(64, cells.size());
		final String demand = demandIdentity(tool);
		final var plan = new StringBuilder(PhantomReserveCourse056.planHeader(sourceCommit, artifact, demand, digest(coverage.toString()),
			Instant.now().truncatedTo(ChronoUnit.MILLIS), live, count));
		for (Cell cell : cells.subList(0, count)) { plan.append(PhantomReserveCourse056.cellLine(cell)); }
		StockCombatTrainingCapture.requireDatabaseFree();
		atomicWrite(corpus.resolve("coverage.tsv"), coverage.toString(), PhantomReserveCourse056.MIB, false);
		atomicWrite(corpus.resolve(PhantomReserveCourse056.PLAN), plan.toString(), PhantomReserveCourse056.MAX_PLAN, false);
		final String sha = digest(plan.toString());
		PhantomReserveCourse056.readPlan(corpus, sha);
		System.out.printf("SEALED_056 plan=%s legal=%d eligible=%d sources=%d cells=%d worstBlocks=%d inherited=20%n",
			sha, gaps.size(), planned.size(), captures.size(), count, count * 64);
	}

	static String demandIdentity(Path tool) throws Exception
	{
		return digest(line(CombatTraining053Course.sha(tool.resolve("demand.tsv")),
			CombatTraining053Course.sha(tool.resolve("demand-contexts.tsv"))));
	}

	private static Captured neutral(PhantomCombatScenarioGenerator generator, Source source) throws Exception
	{
		final var key = new SceneKey(source.actor(), source.recipe());
		return CombatTraining055Supplement.audit(key, (player, target) ->
		{
			final var legacy = PhantomShotAwareCombatTraining.capture(generator, player, target);
			require(source.capture().equals(legacy.fingerprint()), "CANDIDATE_RECAPTURE");
			final var fixture = PhantomShotAwareCombatTraining.capture(generator, player, target, true);
			final String portable = PhantomPaidCombatProjection.portableFingerprint(fixture.fingerprint(), player);
			final var moves = CombatTraining055Supplement.moves(fixture);
			if (portable == null || moves.size() < 2 || moves.size() > 64 || !PhantomReserveShots055.supported(fixture.scalar().basic().family()))
			{ throw new IllegalArgumentException("NO_SUPPORTED_RESERVE_ALTERNATIVE"); }
			return new Captured(source, portable, fixture, moves.stream().map(PhantomCombatScalarTraining.Move::skill).toList());
		});
	}

	private static Regime primary(Captured captured)
	{
		return supports(captured, new Regime(true, SS, NONE)) ? new Regime(true, SS, NONE)
			: new Regime(true, NONE, new Shots(Mode.SPS, ABUNDANT, true, false));
	}

	private static Bands high(Captured captured) { return new Bands(1, captured.fixture().scalar().mp() > 0 ? 1 : 0); }

	private static List<Regime> variations(Captured c)
	{
		final var sps = new Shots(Mode.SPS, ABUNDANT, true, false);
		return List.of(new Regime(true, new Shots(Mode.SS, ABUNDANT, true, true), NONE),
			new Regime(false, SS, NONE), new Regime(true, new Shots(Mode.SS, 1, true, false), NONE),
			new Regime(true, new Shots(Mode.SS, 2, true, false), NONE),
			new Regime(false, new Shots(Mode.SS, 1, false, true), NONE),
			new Regime(true, NONE, sps), new Regime(true, NONE, new Shots(Mode.SPS, ABUNDANT, true, true)),
			new Regime(true, NONE, new Shots(Mode.BSS, ABUNDANT, true, false)), new Regime(true, NONE, new Shots(Mode.BSS, 2, true, true)),
			new Regime(true, SS, sps), new Regime(true, SS, new Shots(Mode.BSS, 1, true, false)));
	}

	private static boolean supports(Captured c, Regime regime)
	{
		return supported(c, regime.physical().mode()) && supported(c, regime.magic().mode());
	}

	private static boolean supported(Captured c, Mode mode)
	{
		return mode == Mode.NONE || c.fixture().stock().containsKey(mode) && !c.fixture().gaps().containsKey(mode);
	}

	private static boolean add(List<Cell> cells, Set<Key> used, Captured captured, String phase, Regime setup, Bands bands)
	{
		if (cells.size() >= PhantomReserveCourse056.MAX_CELLS || !supports(captured, setup)) { return false; }
		final var source = captured.source();
		final var key = PhantomReserveShots055.key(source.actor().classId(), source.actor().level(), source.recipe().weapon(), source.recipe().npc(),
			captured.portable(), setup.prepares(), stock(captured, setup.physical()), stock(captured, setup.magic()), bands);
		if (!used.add(key)) { return false; }
		cells.add(new Cell(phase, source.ordinal(), source.capture(), source.frame(), setup.prepares(), shots(setup.physical()),
			shots(setup.magic()), key, captured.actions()));
		return true;
	}

	private static Stock stock(Captured captured, Shots shots)
	{
		final var reserve = captured.fixture().stock().get(shots.mode());
		return shots.mode() == Mode.NONE ? new Stock(DirectShot.NONE, 0, null, null)
			: new Stock(DirectShot.valueOf(shots.mode().name()), reserve.item(), null,
				new Channel((long) reserve.price() * shots.uses(), reserve.price(), shots.auto(), shots.charged()));
	}

	private static String shots(Shots shots)
	{
		return shots.mode() + "/" + shots.uses() + "/" + shots.auto() + "/" + shots.charged();
	}

	static Shots shots(String value)
	{
		final var parts = value.split("/", -1);
		return new Shots(Mode.valueOf(parts[0]), Integer.parseInt(parts[1]), Boolean.parseBoolean(parts[2]), Boolean.parseBoolean(parts[3]));
	}

	static Scene scene(Cell cell)
	{
		final var key = cell.key();
		return new Scene(new SceneKey(new Actor(key.classId(), key.level()), new Recipe(key.weaponId(), key.npcId())),
			cell.legacyOrdinal(), cell.capture(), cell.frame(), 0, cell.phase(), key.magic() != DirectShot.NONE);
	}

	private static String oldKeys(Path dist, Set<Key> keys) throws Exception
	{
		final var dir = dist.resolve("learned/combat-training-055");
		final var index = PhantomShotSimIndex.open(dir.resolve(PhantomReserveCourse056.RESERVE_INDEX + ".shot-sim"), PhantomReserveCourse056.RESERVE_INDEX, true);
		final String proof = PhantomReserveCourse056.read(dir.resolve(PhantomReserveCourse056.RESERVE_PROOF + ".reserve-proof"), 256 * 1024);
		require(digest(proof).equals(PhantomReserveCourse056.RESERVE_PROOF), "OLD_RESERVE_PIN");
		index.verifyReserveProof(proof);
		final var scenes = new HashMap<Integer, int[]>();
		final var plans = new HashMap<Integer, String[]>();
		final var inherited = new StringBuilder();
		for (String entry : proof.lines().toList())
		{
			final var fields = entry.split("\t", -1);
			switch (fields[0])
			{
				case "S" -> scenes.put(Integer.parseInt(fields[5]), new int[] { Integer.parseInt(fields[1]), Integer.parseInt(fields[2]),
					Integer.parseInt(fields[3]), Integer.parseInt(fields[4]) });
				case "P" -> plans.put(Integer.parseInt(fields[1]), fields);
				case "C" ->
				{
					final var plan = plans.get(Integer.parseInt(fields[1]));
					final var scene = scenes.get(Integer.parseInt(plan[2]));
					require(fields.length == 12, "OLD_RESERVE_EXACT_KEY");
					final Stock p = oldStock(fields[8]), m = oldStock(fields[9]);
					final var key = new Key(scene[0], scene[1], scene[2], scene[3], fields[7], p.mode(), m.mode(), p.itemId(), p.cost(),
						p.keyCount(), m.itemId(), m.cost(), m.keyCount(), new Bands(Integer.parseInt(plan[4]), Integer.parseInt(plan[5])));
					require(keys.add(key), "OLD_RESERVE_DUPLICATE");
					inherited.append(line("I", fields[1], fields[2], scene[0], scene[1], scene[2], scene[3], digest(entry + "\n"),
						PhantomReserveCourse056.RESERVE_PROOF));
				}
				default -> { }
			}
		}
		require(keys.size() == 20, "OLD_RESERVE_COUNT");
		return inherited.toString();
	}

	private static Stock oldStock(String value)
	{
		if ("NONE".equals(value)) { return new Stock(DirectShot.NONE, 0, null, null); }
		final var parts = value.split("/", -1);
		return new Stock(DirectShot.valueOf(parts[0]), Integer.parseInt(parts[1]), null,
			new Channel(Long.parseLong(parts[3]), Integer.parseInt(parts[2]), parts[4].charAt(0) == 'a', parts[4].charAt(1) == 'c'));
	}
}
