package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.phantoms.combat.CombatTraining053Plan.Actor;
import org.l2jmobius.gameserver.phantoms.combat.CombatTraining053Plan.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.CombatTraining055Supplement.SceneKey;
import org.l2jmobius.gameserver.phantoms.combat.PhantomReserveShots055.Channel;
import org.l2jmobius.gameserver.phantoms.combat.PhantomReserveShots055.Stock;
import org.l2jmobius.gameserver.phantoms.combat.PhantomShotAwareCombatTraining.Mode;
import org.l2jmobius.gameserver.phantoms.combat.PhantomShotSimIndex.Bands;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSoloUtility058.Support;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityCourse058.Opening;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Run unchanged with the original 056 JARs and with the reviewed candidate. */
public final class PhantomReserveCompatibility057Checks
{
	static final int UTILITY_PARITY_CELLS = 4;
	private static final String REPLAY_SHA = "7fa4c15e6b21c47ce13650bda035dd952270bf137d6f273f3f586c05bb96ca2d";
	public static void main(String[] args) throws Exception
	{
		switch (args[0])
		{
			case "manifest" -> manifest();
			case "parity" -> parity();
			case "parity-direct" -> parityDirect(Path.of(args[1]).toRealPath(), args[2]);
			case "parity-utility" -> parityUtility(Path.of(args[1]).toRealPath(), args[2]);
			case "cold", "cold-direct" -> cold(Path.of(args[1]).toRealPath(), args[2], args[0].equals("cold-direct"));
			default -> throw new IllegalArgumentException("Unknown 057 compatibility check");
		}
	}

	private static void manifest() throws Exception
	{
		final String jar = "1".repeat(64), code = "2".repeat(64), oldModel = "3".repeat(64), model = "4".repeat(64);
		final String terminal = "6".repeat(64), publication = "7".repeat(64), index = "8".repeat(64);
		final String approved = String.join("\n", "combat-sim-reviewed/054/1", "jar\t" + jar, "code\t" + code,
			"oldModel\t" + oldModel, "newModel\t" + model,
			String.join("\t", "049", PhantomSimCompatibility052.GENERATION, PhantomSimCompatibility052.PLAN,
				PhantomSimCompatibility052.INPUT, PhantomSimCompatibility052.ARTIFACT, PhantomSimCompatibility052.STOCK,
				PhantomSimCompatibility052.CUTOFF, PhantomSimCompatibility052.TERMINAL,
				PhantomSimCompatibility052.START.toString(), PhantomSimCompatibility052.LEGACY_PARITY)) + '\n';
		final String paid = approved + PhantomSimCompatibility052.SHOT_REVIEW_PREFIX
			+ String.join("\t", terminal, publication, index) + '\n';
		final String reserve = String.join("\t", "056", "a".repeat(64), "b".repeat(40), "c".repeat(64),
			PhantomShotSimIndex.STOCK, PhantomReserveShots055.MODEL, PhantomShotSimIndex.RESERVE_POLICY,
			"d".repeat(64), "e".repeat(64), REPLAY_SHA) + '\n';
		check(PhantomSimCompatibility052.parseReview(paid + reserve).jar().equals(jar), "review with 056 proof");
		for (String bad : List.of(approved + reserve, paid + reserve + reserve,
			paid + reserve.replace(PhantomShotSimIndex.STOCK, "0".repeat(64)),
			paid + reserve.replace(PhantomReserveShots055.MODEL, "tampered-model"),
			paid + reserve.replace(REPLAY_SHA, "0".repeat(64))))
		{
			try { PhantomSimCompatibility052.parseReview(bad); }
			catch (IOException expected) { continue; }
			throw new AssertionError("Invalid 056 review admitted");
		}
		final String direct = String.join("\t", "model", "057", "solo-direct-ranged-magic-reserve/057/1", "stock-direct-native-reserve/057/1",
			"a".repeat(64), "b".repeat(40), "c".repeat(64), PhantomShotSimIndex.STOCK, "d".repeat(64), terminal, publication,
			index, jar, oldModel, "9".repeat(64), model, REPLAY_SHA) + '\n';
		final String reviewed = paid.replace("combat-sim-reviewed/054/1", "combat-sim-reviewed/058/1");
		check(PhantomSimCompatibility052.parseReview(reviewed + direct).jar().equals(jar), "versioned 057 review with exact closure and proof");
		for (String bad : List.of(reviewed + direct + direct, reviewed + direct.replace(index, "missing-index"),
			reviewed + direct.replace("057\tsolo-direct-ranged-magic-reserve/057/1", "57\tsolo-direct-ranged-magic-reserve/057/1"),
			paid + direct))
		{
			try { PhantomSimCompatibility052.parseReview(bad); }
			catch (IOException expected) { continue; }
			throw new AssertionError("Invalid versioned model review admitted");
		}
		System.out.println("057_MANIFEST exact legacy and versioned proof pins and negative controls: PASS");
	}

	private static void parity() throws Exception
	{
		final Path stock = Path.of(".").toRealPath();
		try
		{
			StockCombatTrainingCapture.start(stock);
			final var generator = new PhantomCombatScenarioGenerator(PhantomCombatContextCatalog.load(stock));
			final var proof = new StringBuilder();
			int comparisons = 0;
			for (int[] recipe : List.of(new int[] { 18, 7, 2369, 20525 }, new int[] { 4, 22, 2499, 18320 },
				new int[] { 10, 1, 1, 18003 }, new int[] { 25, 1, 1, 18003 }))
			{
				final var scene = new SceneKey(new Actor(recipe[0], recipe[1]), new Recipe(recipe[2], recipe[3]));
				comparisons += CombatTraining055Supplement.audit(scene, (player, target) ->
				{
					final var legacy = PhantomShotAwareCombatTraining.capture(generator, player, target);
					final var fixture = PhantomShotAwareCombatTraining.capture(generator, player, target, true);
					final var moves = CombatTraining055Supplement.moves(fixture);
					final String mechanics = PhantomPaidCombatProjection.portableFingerprint(fixture.fingerprint(), player);
					check(mechanics != null && moves.size() >= 2, "historical stock contender set");
					proof.append(scene).append('\t').append(legacy.fingerprint()).append('\t').append(fixture.fingerprint())
						.append('\t').append(mechanics).append('\t').append(moves.stream().map(PhantomCombatScalarTraining.Move::skill).toList()).append('\n');
					int count = 0;
					for (DirectShot shot : List.of(DirectShot.SS, DirectShot.SPS, DirectShot.BSS))
					{
						final var mode = Mode.valueOf(shot.name());
						final var reserve = fixture.stock().get(mode);
						if (reserve == null || fixture.gaps().containsKey(mode)) { continue; }
						for (boolean prepaid : List.of(false, true))
						{
							final var charged = new Stock(shot, reserve.item(), null, new Channel(2L * reserve.price(), reserve.price(), true, prepaid));
							final var none = new Stock(DirectShot.NONE, 0, null, null);
							final Stock physical = shot == DirectShot.SS ? charged : none, magic = shot == DirectShot.SS ? none : charged;
							final var key = PhantomReserveShots055.key(recipe[0], recipe[1], recipe[2], recipe[3], mechanics, true, physical, magic, new Bands(1, 1));
							proof.append(key).append('\n');
							for (var move : moves)
							{
								for (long seed = 57056; seed <= 57059; seed++)
								{
									final var trial = PhantomShotAwareCombatTraining.reserveTrial(fixture, physical, magic, true, moves,
										move, fixture.scalar().hp(), fixture.scalar().mp(), seed);
									proof.append(move.skill()).append('\t').append(seed).append('\t').append(trial).append('\n');
									count++;
								}
							}
						}
					}
					return count;
				});
			}
			final String witness = PhantomCombatScenarioGenerator.digest(proof.toString());
			System.out.println("056_PARITY comparisons=" + comparisons + " sha256=" + witness);
			check(comparisons == 128 && REPLAY_SHA.equals(witness), "candidate diverged from the sealed 056 paid replay");
			parityReceipt("056", "fixed-stock-056", comparisons, witness, PhantomCombatScalarTraining.class);
		}
		finally { ThreadPool.shutdown(); }
	}

	private static void parityDirect(Path corpus, String approved) throws Exception
	{
		final var plan = PhantomReserveCourse056.readPlan(corpus, approved, true);
		check(plan.live(), "sealed 057 plan required");
		final Path stock = Path.of(".").toRealPath();
		try
		{
			StockCombatTrainingCapture.start053Audit(stock, stock.resolve("no-model-geodata"));
			final var generator = new PhantomCombatScenarioGenerator(PhantomCombatContextCatalog.load(stock));
			final var selected = new TreeMap<String, Integer>();
			for (int ordinal = 0; ordinal < plan.cells().size(); ordinal++)
			{
				final var cell = plan.cells().get(ordinal);
				final var key = cell.key();
				final var weapon = (Weapon) ItemData.getInstance().getTemplate(key.weaponId());
				final boolean basic = cell.actions().stream().anyMatch(action -> action.id() == 0);
				if (!basic && (key.magic() == DirectShot.SPS || key.magic() == DirectShot.BSS))
				{
					selected.putIfAbsent(key.magic().name(), ordinal);
				}
				else if (basic && key.physical() == DirectShot.SS && key.magic() == DirectShot.NONE && weapon.getItemType().isRanged())
				{
					selected.putIfAbsent(weapon.getItemType().name() + (cell.context().endsWith("/1") ? "_LAST" : "_STOCK"), ordinal);
				}
			}
			check(selected.keySet().containsAll(List.of("BOW_LAST", "BOW_STOCK", "CROSSBOW_LAST", "CROSSBOW_STOCK", "SPS", "BSS")),
				"sealed replay needs both ranged weapon families, finite ammo and both magic charges");
			final var proof = new StringBuilder();
			try (var workers = new PhantomCombatTrainingWorkers(1))
			{
				for (var sample : selected.entrySet())
				{
					final int ordinal = sample.getValue();
					final var cell = plan.cells().get(ordinal);
					final var result = CombatTraining057Plan.train(generator, workers, cell, System.nanoTime() + TimeUnit.SECONDS.toNanos(5), 1);
					check(result.rounds() > 0 && result.charged() > 0 && result.status() != CombatTrainingAdaptive.Status.RUNNING,
						"bounded stock comparison completed: " + sample.getKey());
					proof.append(PhantomReserveCourse056.line(sample.getKey(), ordinal, cell.capture(), cell.key(), cell.actions(), result));
				}
			}
			parityReceipt("057", approved, selected.size(), PhantomCombatScenarioGenerator.digest(proof.toString()), PhantomDirectCombat057.class);
		}
		finally { ThreadPool.shutdown(); }
	}

	private static void parityUtility(Path corpus, String approved) throws Exception
	{
		final var plan = PhantomUtilityCourse058.readPlan(corpus, approved);
		check(plan.live(), "sealed 058 plan required");
		final var generation = PhantomUtilityCourse058.verify(corpus, plan);
		final var kinds = EnumSet.of(Support.DEFENSE, Support.DAMAGE_STUN, Support.DRAIN, Support.DIRECT_DAMAGE);
		final var selected = new EnumMap<Support, Integer>(Support.class);
		for (int ordinal = 0; ordinal < plan.cells().size() && selected.size() < UTILITY_PARITY_CELLS; ordinal++)
		{
			final var opening = generation.rows().get(plan.cells().get(ordinal).key());
			if (opening != null && kinds.contains(opening.kind())) { selected.putIfAbsent(opening.kind(), ordinal); }
		}
		check(selected.keySet().equals(kinds), "sealed 058 witnesses for each published action kind required");
		final Path stock = Path.of(".").toRealPath();
		try
		{
			StockCombatTrainingCapture.start053Audit(stock, stock.resolve("no-model-geodata"));
			final var generator = new PhantomCombatScenarioGenerator(PhantomCombatContextCatalog.load(stock));
			check(plan.stock().equals(generator.gradedFingerprint()), "exact 058 stock catalog");
			final var witness = new StringBuilder();
			try (var workers = new PhantomCombatTrainingWorkers(1))
			{
				for (var sample : selected.entrySet())
				{
					final int ordinal = sample.getValue();
					final var cell = plan.cells().get(ordinal);
					final var fixture = CombatTraining058Plan.capture(generator, CombatTraining058Course.recipe(cell));
					final var actions = fixture.actions().stream().map(move -> new Opening(move.id(), move.rank(), move.kind())).toList();
					check(cell.key().equals(fixture.key()) && cell.actions().equals(actions), "exact 058 recapture for " + sample.getKey());
					final String prior = ordinal == 0 ? plan.pin() : PhantomSimCompatibility052.fileFingerprint(PhantomUtilityCourse058.segment(corpus, ordinal - 1));
					final String segment = PhantomReserveCourse056.read(PhantomUtilityCourse058.segment(corpus, ordinal), PhantomUtilityCourse058.MAX_PROOF);
					final var historic = PhantomUtilityCourse058.readProof(corpus, plan, ordinal, prior, segment);
					final var replay = CombatTraining058Course.train(fixture, workers, 1, cell.key());
					check(historic.encode().equals(replay.encode()), "sealed 058 paired witnesses changed for " + sample.getKey());
					witness.append(PhantomReserveCourse056.line(sample.getKey(), ordinal, cell.key(), actions,
						PhantomCombatScenarioGenerator.digest(segment), PhantomCombatScenarioGenerator.digest(replay.encode())));
				}
			}
			parityReceipt("058", approved, selected.size(), PhantomCombatScenarioGenerator.digest(witness.toString()), PhantomUtilityProjection058.class);
		}
		finally { ThreadPool.shutdown(); }
	}

	private static void parityReceipt(String id, String input, int count, String witness, Class<?> model) throws Exception
	{
		final Path jar = Path.of(model.getProtectionDomain().getCodeSource().getLocation().toURI()).toRealPath();
		System.out.print(PhantomReserveCourse056.line("058_MODEL_PARITY", id, PhantomSimCompatibility052.fileFingerprint(jar), input, count, witness));
	}

	private static void cold(Path corpus, String approved, boolean direct) throws Exception
	{
		final var follow = direct ? new PhantomReserveCourse056.Follow(corpus, approved, true) : new PhantomReserveCourse056.Follow(corpus, approved);
		final var publication = follow.poll(plan -> check(plan.sha().equals(approved), "approved plan"));
		check(publication != null, "terminal publication available");
		final var index = publication.index();
		final var proof = new StringBuilder();
		for (var row : index.reserveRows())
		{
			final var matched = index.lookup(row.key(), row.actions());
			check(row.equals(matched.row()), "exact qualified row");
			check(index.lookup(row.key(), row.actions().reversed()).state() == PhantomShotSimIndex.State.POLICY_MISMATCH, "old action order pinned");
			proof.append(row).append('\n').append(matched).append('\n');
		}
		try
		{
			PhantomReserveCourse056.verify(corpus, publication.plan(), publication.declaration().replace(approved, "0".repeat(64)));
			throw new AssertionError("Foreign terminal proof declaration admitted");
		}
		catch (IOException expected) { check("RESERVE_COURSE_PUBLICATION_BINDING".equals(expected.getMessage()), "wrong declaration rejection"); }
		System.out.printf("%s_COLD plan=%s terminal=%s closed=%d rows=%d witness=%s%n", direct ? "057" : "056", approved,
			index.header().terminalProof(), index.header().closed(), index.rowCount(), PhantomCombatScenarioGenerator.digest(proof.toString()));
	}

	private static void check(boolean pass, String evidence)
	{
		if (!pass) { throw new AssertionError(evidence); }
	}
}
