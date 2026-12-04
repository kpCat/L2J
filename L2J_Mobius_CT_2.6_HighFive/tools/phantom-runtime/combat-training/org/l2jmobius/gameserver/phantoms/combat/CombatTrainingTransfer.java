package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Skill;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Subject;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatLinkedTraining.End;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScalarTraining.Outcome;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.Cell;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.TransferPair;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.Arm;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.Effect;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.Gear;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.Link;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.LinkedArm;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.LinkedKey;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.Metric;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.Preference;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.Profile;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.Scene;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.SoloKey;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.Status;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.Target;

/** Streaming join of committed proof rows and the fixtures recreated from their pinned recipes. */
final class CombatTrainingTransfer
{
	private static final Pattern ATTACKS = Pattern.compile("Attacks\\[hits=(\\d+), misses=(\\d+), criticals=(\\d+), zeroDamage=(\\d+), ammunition=(\\d+), ammoRefusals=(\\d+)\\]");
	private static final int BATCH = PhantomCombatTrainingCampaign.BATCH;
	private static final int MAX_ACTIONS = PhantomCombatScalarTraining.MAX_ACTIONS;
	private static final long MAX_MILLIS = PhantomCombatScalarTraining.MAX_MILLIS;

	private record Key(Cell cell, Scene scene, Link link) { }

	record Verification(long qualifiedRows, long insufficientRows, long qualifiedScenes, int linkedRows, boolean wholeScene, int classId, int level, int targetId,
		int skillId, int rank, int hpBand, int mpBand, int pairs, int executions, Preference preference, int baselineWins,
		int candidateWins, int baselineDeaths, int candidateDeaths, double meanTimeMillis, double timeStandardErrorMillis,
		double meanHp, double meanMp, double meanEnemyHp, double meanAmmunition, long medianNanos, long p95Nanos) { }

	private static final class ProofStats
	{
		final SoloKey key;
		final int[] baseline = new int[Outcome.values().length], candidate = new int[Outcome.values().length];
		int pairs, executed;
		double time, timeSquared;

		ProofStats(SoloKey key) { this.key = key; }

		void add(Arm before, Arm after)
		{
			pairs++;
			baseline[before.outcome().ordinal()]++;
			candidate[after.outcome().ordinal()]++;
			if (after.firstAction() == key.action().id()) { executed++; }
			final long difference = after.millis() - before.millis();
			time += difference;
			timeSquared += (double) difference * difference;
		}

		void merge(ProofStats other)
		{
			pairs += other.pairs;
			executed += other.executed;
			time += other.time;
			timeSquared += other.timeSquared;
			for (int i = 0; i < baseline.length; i++)
			{
				baseline[i] += other.baseline[i];
				candidate[i] += other.candidate[i];
			}
		}
	}

	private final PhantomSimTactics.Builder _builder = new PhantomSimTactics.Builder();
	private final Set<UUID> _seen = new HashSet<>();
	private final Map<SoloKey, ProofStats> _observed = new HashMap<>();
	private PhantomCombatTrainingCampaign _campaign;
	private LinkedKey _observedLink;
	private List<Key> _keys = List.of();
	private long _pairs, _batches, _replayedPairs, _receipts;
	private int _nextCursor;

	PhantomSimTactics.Builder builder() { return _builder; }
	long pairs() { return _pairs; }
	long batches() { return _batches; }
	long replayedPairs() { return _replayedPairs; }
	long receipts() { return _receipts; }

	void addBatch(PhantomCombatTrainingCampaign campaign, int cursor, String outcomes, int receipts) throws IOException
	{
		if (campaign != _campaign)
		{
			if (cursor != 0 || !_seen.add(campaign.boot())) { throw new IOException("Repeated or incomplete SIM transfer campaign"); }
			_campaign = campaign;
			_nextCursor = 0;
			_keys = keys(campaign);
		}
		if (cursor != _nextCursor) { throw new IOException("SIM transfer batch gap or duplicate"); }
		// Every first batch regenerates both model arms. All batches also verify their exact identity and starting vitals.
		final boolean replay = cursor == 0;
		final var pairs = campaign.transferPairs(outcomes, cursor, replay);
		if (pairs.stream().mapToInt(TransferPair::receipts).sum() != receipts)
		{ throw new IOException("SIM transfer pair receipts disagree with their verified batch"); }
		for (TransferPair pair : pairs) { add(_keys.get(pair.cell()), pair); }
		_nextCursor += BATCH;
		_pairs += BATCH;
		_batches++;
		_receipts += receipts;
		if (replay) { _replayedPairs += BATCH; }
	}

	private static List<Key> keys(PhantomCombatTrainingCampaign campaign) throws IOException
	{
		final var keys = new ArrayList<Key>();
		try
		{
			for (Cell cell : campaign.cells())
			{
				final var linked = cell.linked();
				if (linked == null)
				{
					keys.add(new Key(cell, PhantomSimTactics.capture(cell.fixture(), cell.move()), null));
					continue;
				}
				final var proposal = linked.proposal();
				final Subject subject = switch (proposal.role())
				{
					case SERVITOR -> Subject.SERVITOR;
					case COMBAT_PET -> Subject.PET;
					default -> throw new IOException("Unrecognized linked training role");
				};
				final var summon = proposal.summon();
				final String activation = summon == null ? "CONTROL_ITEM/" + proposal.pet().controlItemId()
					: "SKILL/" + summon.skillId() + "/" + summon.skillLevel() + "/" + summon.summonItemId();
				final String controls = PhantomCombatScenarioGenerator.digest(linked.linkedBasic() + "/" + linked.linkedSkill());
				// The coupled fixture fingerprint binds captured body stats, activation cost/cooldown, upkeep and pet feed.
				final Link link = new Link(subject, proposal.npc(), proposal.level(), PhantomCombatScenarioGenerator.digest(activation), controls, linked.fingerprint());
				keys.add(new Key(cell, PhantomSimTactics.capture(cell.fixture()), link));
			}
		}
		catch (IllegalArgumentException e) { throw new IOException("Unsupported captured context for SIM transfer", e); }
		return List.copyOf(keys);
	}

	private void add(Key key, TransferPair pair) throws IOException
	{
		try
		{
			final var bands = PhantomSimTactics.resources(key.cell().fixture(), pair.startingHp(), pair.startingMp());
			if (key.link() == null)
			{
				final var action = key.cell().move().skill();
				final Arm baseline = scalarArm(pair.baseline());
				final Arm candidate = scalarArm(pair.candidate());
				checkTerminals(pair, baseline.outcome(), baseline.hp(), baseline.mp(), baseline.enemyHp());
				checkTerminals(pair, candidate.outcome(), candidate.hp(), candidate.mp(), candidate.enemyHp());
				if (candidate.outcome() != pair.outcome() || baseline.firstAction() > 0
					|| candidate.firstAction() >= 0 && candidate.firstAction() != action.id())
				{ throw new IllegalArgumentException("The scalar arms differ from the pinned opener comparison"); }
				_builder.add(key.scene(), action, bands, baseline, candidate);
				if (action.id() != 0)
				{
					final var observed = new SoloKey(key.scene(), action, bands);
					_observed.computeIfAbsent(observed, ProofStats::new).add(baseline, candidate);
				}
				return;
			}
			final LinkedArm ownerOnly = linkedArm(pair.baseline());
			final LinkedArm coupled = linkedArm(pair.candidate());
			checkTerminals(pair, ownerOnly.outcome(), ownerOnly.ownerHp(), ownerOnly.ownerMp(), ownerOnly.enemyHp());
			checkTerminals(pair, coupled.outcome(), coupled.ownerHp(), coupled.ownerMp(), coupled.enemyHp());
			if (coupled.outcome() != pair.outcome() || ownerOnly.end() != End.ABSENT || coupled.end() == End.ABSENT
				|| ownerOnly.activationItems() != 0 || ownerOnly.upkeepItems() != 0 || ownerOnly.food() != 0
				|| ownerOnly.linkedActions() != 0 || ownerOnly.linkedHp() != 0 || ownerOnly.linkedMp() != 0)
			{ throw new IllegalArgumentException("The linked arms differ from the owner-only comparison"); }
			_builder.addLinked(key.scene(), key.link(), bands, ownerOnly, coupled);
			if (_observedLink == null) { _observedLink = new LinkedKey(key.scene(), key.link(), bands); }
		}
		catch (IllegalArgumentException e)
		{ throw new IOException("Invalid committed paired result at trial " + pair.ordinal(), e); }
	}

	Verification verifyCold(PhantomSimTactics snapshot) throws IOException
	{
		final var bandWitness = snapshot.firstQualified();
		final boolean wholeScene = bandWitness.isEmpty();
		final SoloKey stored = bandWitness.or(snapshot::firstQualifiedScene)
			.orElseThrow(() -> new IOException("No qualified stock skill comparison in SIM export"));
		final ProofStats captured = _observed.get(stored);
		if (captured == null) { throw new IOException("SIM export has no corresponding captured stock skill"); }
		// Use the original stock-capture key to query the cold reader and compare independent counters from the proof rows.
		final SoloKey key = captured.key;
		final Scene scene = key.scene();
		final ProofStats expected = wholeScene ? new ProofStats(key) : captured;
		if (wholeScene)
		{
			_observed.values().stream().filter(row -> row.key.scene().equals(scene) && row.key.action().equals(key.action())).forEach(expected::merge);
		}
		final var positive = query(snapshot, key, wholeScene);
		final var totals = wholeScene ? positive.wholeScene() : positive.band();
		if (positive.status() != Status.QUALIFIED || totals == null || totals.pairs() != expected.pairs || totals.executions() != expected.executed
			|| !totals.baselineOutcomes().equals(Arrays.stream(expected.baseline).boxed().toList())
			|| !totals.candidateOutcomes().equals(Arrays.stream(expected.candidate).boxed().toList())
			|| totals.delta(Metric.TIME_MILLIS).sum() != expected.time || totals.delta(Metric.TIME_MILLIS).sumSquares() != expected.timeSquared
			|| _observedLink != null && snapshot.linkedAdvisory(_observedLink).isEmpty())
		{ throw new IOException("Cold SIM comparison disagrees with the committed paired outcomes"); }
		final Gear gear = scene.gear();
		final var wrongGear = new Gear(Integer.MAX_VALUE, gear.family(), gear.grade(), gear.slots(), gear.combatStats(), gear.distance(),
			gear.range(), gear.ammunitionItem(), gear.ammunition());
		final var wrongTarget = new Target(Integer.MAX_VALUE, scene.target().level(), scene.target().combatStats());
		final Effect effect = scene.effect();
		final var wrongEffect = new Effect(Integer.MAX_VALUE, 1, effect.baselineTraits(), effect.candidateTraits());
		final var wrongRank = new Skill(key.action().id(), key.action().rank() + 1, key.action().definition());
		final var linkedProfile = new Scene(Profile.LINKED_PVE, scene.classId(), scene.level(), scene.levelBand(), gear, scene.target(), effect, scene.policyEnvelope());
		if (snapshot.query(new Scene(scene.classId(), scene.level(), scene.levelBand(), wrongGear, scene.target(), effect, scene.policyEnvelope()),
			key.action(), key.bands()).status() != Status.MISMATCH
			|| snapshot.query(new Scene(scene.classId(), scene.level(), scene.levelBand(), gear, wrongTarget, effect, scene.policyEnvelope()),
				key.action(), key.bands()).status() != Status.MISMATCH
			|| snapshot.query(new Scene(scene.classId(), scene.level(), scene.levelBand(), gear, scene.target(), wrongEffect, scene.policyEnvelope()),
				key.action(), key.bands()).status() != Status.MISMATCH
			|| snapshot.query(scene, wrongRank, key.bands()).status() != Status.MISMATCH
			|| snapshot.query(linkedProfile, key.action(), key.bands()).status() != Status.REFUSED)
		{ throw new IOException("Cold SIM comparison admitted an incompatible stock context"); }
		for (int i = 0; i < 128; i++) { query(snapshot, key, wholeScene); }
		final long[] times = new long[1024];
		for (int i = 0; i < times.length; i++)
		{
			final long start = System.nanoTime();
			final var sample = query(snapshot, key, wholeScene);
			times[i] = System.nanoTime() - start;
			if (sample.status() != Status.QUALIFIED) { throw new IOException("Immutable SIM lookup changed"); }
		}
		Arrays.sort(times);
		final long qualified = snapshot.qualifiedRows();
		return new Verification(qualified, snapshot.soloKeys().size() - qualified, snapshot.qualifiedScenes(), snapshot.linkedRows(), wholeScene,
			scene.classId(), scene.level(), scene.target().npcId(), key.action().id(), key.action().rank(),
			wholeScene ? -1 : key.bands().hp(), wholeScene ? -1 : key.bands().mp(), totals.pairs(), totals.executions(),
			positive.preference(), expected.baseline[Outcome.KILL.ordinal()], expected.candidate[Outcome.KILL.ordinal()],
			expected.baseline[Outcome.DEATH.ordinal()], expected.candidate[Outcome.DEATH.ordinal()], totals.delta(Metric.TIME_MILLIS).mean(totals.pairs()),
			totals.delta(Metric.TIME_MILLIS).standardError(totals.pairs()), totals.delta(Metric.OWNER_HP).mean(totals.pairs()),
			totals.delta(Metric.OWNER_MP).mean(totals.pairs()), totals.delta(Metric.ENEMY_HP).mean(totals.pairs()),
			totals.delta(Metric.AMMUNITION).mean(totals.pairs()), times[times.length / 2],
			times[(int) Math.ceil(0.95 * times.length) - 1]);
	}

	private static PhantomSimTactics.Comparison query(PhantomSimTactics snapshot, SoloKey key, boolean wholeScene)
	{
		return wholeScene ? snapshot.queryScene(key.scene(), key.action()) : snapshot.query(key.scene(), key.action(), key.bands());
	}

	private static void checkTerminals(TransferPair pair, Outcome outcome, double hp, double mp, double enemyHp)
	{
		if (hp > pair.startingHp() || mp > pair.startingMp() || (outcome == Outcome.DEATH) != (hp == 0)
			|| (outcome == Outcome.KILL) != (enemyHp == 0))
		{ throw new IllegalArgumentException("Inconsistent paired arm terminal resources"); }
	}

	private static Arm scalarArm(String wire)
	{
		final String[] value = wire.split("/", -1);
		if (value.length != 8) { throw new IllegalArgumentException("Invalid graded arm framing"); }
		final var attacks = ATTACKS.matcher(value[7]);
		if (!attacks.matches()) { throw new IllegalArgumentException("Invalid graded attack statistics"); }
		final int hits = count(attacks.group(1), MAX_ACTIONS);
		final int misses = count(attacks.group(2), MAX_ACTIONS);
		count(attacks.group(3), hits);
		count(attacks.group(4), hits);
		final int ammunition = count(attacks.group(5), MAX_ACTIONS);
		final int refusals = count(attacks.group(6), 1);
		final int itemCost = count(value[5], MAX_ACTIONS);
		if (itemCost != ammunition || hits + misses > MAX_ACTIONS)
		{ throw new IllegalArgumentException("Inconsistent graded attack statistics"); }
		return new Arm(Outcome.valueOf(value[0]), number(value[1], MAX_MILLIS), decimal(value[2]),
			decimal(value[3]), decimal(value[4]), itemCost, ammunition, refusals, firstAction(value[6]));
	}

	private static int firstAction(String text)
	{
		if (text.equals("[]")) { return -1; }
		if (!text.startsWith("[") || !text.endsWith("]")) { throw new IllegalArgumentException("Invalid action sequence"); }
		final String[] actions = text.substring(1, text.length() - 1).split(", ", MAX_ACTIONS + 1);
		if (actions.length > MAX_ACTIONS) { throw new IllegalArgumentException("Graded action count exceeds model bound"); }
		for (String action : actions) { count(action, Integer.MAX_VALUE); }
		return Integer.parseInt(actions[0]);
	}

	private static LinkedArm linkedArm(String wire)
	{
		final String[] value = wire.split("/", -1);
		if (value.length != 19) { throw new IllegalArgumentException("Invalid linked arm framing"); }
		final long millis = number(value[1], MAX_MILLIS);
		decimal(value[7]);
		decimal(value[8]);
		for (int i = 16; i < 19; i++)
		{
			if (!value[i].equals("-1")) { number(value[i], millis); }
		}
		return new LinkedArm(Outcome.valueOf(value[0]), millis, decimal(value[2]), decimal(value[3]), decimal(value[6]),
			count(value[11], Integer.MAX_VALUE), number(value[12], Long.MAX_VALUE), count(value[13], Integer.MAX_VALUE),
			count(value[14], Integer.MAX_VALUE), decimal(value[4]), decimal(value[5]), count(value[9], (int) MAX_MILLIS),
			count(value[10], (int) MAX_MILLIS), End.valueOf(value[15]));
	}

	private static double decimal(String text)
	{
		final double value = Double.parseDouble(text);
		if (!Double.isFinite(value) || value < 0 || !Double.toString(value).equals(text))
		{ throw new IllegalArgumentException("Invalid arm scalar"); }
		return value;
	}

	private static int count(String text, int max) { return (int) number(text, max); }

	private static long number(String text, long max)
	{
		final long value = Long.parseLong(text);
		if (value < 0 || value > max || !Long.toString(value).equals(text))
		{ throw new IllegalArgumentException("Invalid arm counter"); }
		return value;
	}
}
