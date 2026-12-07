package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.TreeMap;

import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Result;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Limits;
import org.l2jmobius.gameserver.phantoms.combat.AcademyKnowledge.Product;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Phase;

/** 066 fixed-sample comparisons. The independent unit is a scene or a complete matched pair. */
final class AcademyAdaptivePlanner
{
	private static final int SAMPLE = 24, ATTEMPTS = 48;
	private static final double MARGIN = .025;
	private final Limits limits;
	private final List<String> frontier;
	private final AcademyKnowledge previous;
	private final AcademyTransfer066 transfer;
	private final Set<String> closed;
	private final Set<String> activated = new HashSet<>();
	private final Set<String> discovered = new HashSet<>();
	private final java.util.LinkedHashMap<String, Job> queued = new java.util.LinkedHashMap<>();
	private int frontierCursor;
	private AcademyFitHistory priorFit = new AcademyFitHistory();
	final AcademyFitHistory currentFit = new AcademyFitHistory();
	private final List<Trial> trials = new ArrayList<>();
	private final List<Integer> active = new ArrayList<>();

	private final class Trial
	{
		final Objective objective;
		final Map<String, List<Double>> observations = new TreeMap<>();
		final Map<String, Integer> refusals = new TreeMap<>();
		final Map<Long, Double> blind = new TreeMap<>();
		final Map<Long, Double> previousBlind = new TreeMap<>();
		Phase phase = Phase.FIT;
		String terminal, key = "", row;
		String transferSource;
		double estimate;
		Result pending;
		boolean pendingBaseline;
		boolean observedChild;
		int attempts, totalBlocks;
		int observedLevel;
		String observedGear;
		Job collecting;

		Trial(String id) { objective = AcademyObjectivePlan.decode(id); }
		boolean paired() { return objective.product() != Product.EFFECT; }
		boolean discovery() { return objective.component() && objective.selector().isEmpty(); }
		void record(String feature, double value)
		{
			if (!Double.isFinite(value) || feature.isEmpty() || phase != Phase.FIT && !key.equals(feature)) { return; }
			final var values = observations.computeIfAbsent(feature, ignored -> new ArrayList<>());
			if (values.size() < SAMPLE)
			{
				values.add(value);
				if (phase.blind())
				{
					final var held = phase == Phase.PREVIOUS_EFFECT || phase == Phase.PREVIOUS_CHOICE ? previousBlind : blind;
					if (held.putIfAbsent(collecting.recipe().seed(), value) != null)
					{ throw new IllegalStateException("ACADEMY_REPEATED_BLIND_BLOCK"); }
				}
				if (phase == Phase.FIT && !paired())
				{
					final var r = collecting.recipe();
					currentFit.observe(AcademyFitHistory.key(objective.id(), feature, r.level(), r.loadout()), r.seed(), value);
				}
			}
		}
		void refuse(String reason) { refusals.merge(reason, 1, Integer::sum); }
	}

	AcademyAdaptivePlanner(Limits limits, List<String> frontier, AcademyKnowledge previous)
	{ this(limits, frontier, previous, Set.of()); }

	AcademyAdaptivePlanner(Limits limits, List<String> frontier, AcademyKnowledge previous, Set<String> closed)
	{
		this.limits = limits;
		this.frontier = List.copyOf(frontier);
		this.previous = previous;
		this.transfer = new AcademyTransfer066(previous);
		this.closed = Set.copyOf(closed);
		final int window = limits.objectives().size();
		if (window > frontier.size() || !frontier.subList(0, window).equals(limits.objectives()))
		{ throw new IllegalArgumentException("ACADEMY_FRONTIER_BINDING"); }
		for (int i = 0; i < window; i++) { activate(); }
	}

	private void activate()
	{
		final String id;
		Job origin = null;
		if (!queued.isEmpty())
		{
			final var entry = queued.pollFirstEntry();
			id = entry.getKey();
			origin = entry.getValue();
		}
		else
		{
			while (frontierCursor < frontier.size() && (activated.contains(frontier.get(frontierCursor)) || closed.contains(frontier.get(frontierCursor))))
			{ frontierCursor++; }
			if (frontierCursor == frontier.size()) { return; }
			id = frontier.get(frontierCursor++);
		}
		final var trial = new Trial(id);
		if (origin != null) { trial.observedLevel = origin.recipe().level(); trial.observedGear = origin.recipe().loadout(); }
		activated.add(id);
		active.add(trials.size());
		trials.add(trial);
	}

	Set<String> discoveredObjectives() { return Set.copyOf(discovered); }

	static String consultedComponent(String feature, double estimate)
	{ return "lookup_" + PhantomCombatScenarioGenerator.digest(feature + "\t" + Double.toHexString(estimate)).substring(0, 40); }

	int objectiveCount() { return trials.size(); }
	String state(int index) { return trials.get(index).terminal == null ? "RUNNING" : trials.get(index).terminal; }
	List<String> rows(int index)
	{
		final String row = trials.get(index).row;
		return row == null ? List.of() : List.of(row);
	}

	List<Job> next(int cursor, int slots)
	{
		final var ordered = active.stream().sorted(Comparator.comparingInt((Integer i) -> trials.get(i).pending == null ? 1 : 0)
			.thenComparingInt(i -> trials.get(i).totalBlocks).thenComparingInt(i -> i)).toList();
		final var jobs = new ArrayList<Job>();
		for (int index : ordered)
		{
			final int left = limits.episodes() - cursor - jobs.size();
			if (slots <= jobs.size() || left <= 0) { break; }
			final var t = trials.get(index);
			if (t.pending == null && t.paired() && left < 2) { continue; }
			final boolean first = t.paired() && (t.pending != null ? !t.pendingBaseline : firstIsBaseline(index));
			jobs.add(job(index, cursor + jobs.size(), first));
			if (t.paired() && t.pending == null && left > 1 && slots > jobs.size()) { jobs.add(job(index, cursor + jobs.size(), !first)); }
		}
		return List.copyOf(jobs);
	}

	private long seed(int index)
	{
		final var t = trials.get(index);
		final long sample = new SplittableRandom(limits.seed() ^ ((long) index << 32) ^ ((long) t.phase.ordinal() << 24) ^ t.attempts).nextLong();
		return (sample & ~7L) | t.phase.ordinal();
	}
	private boolean firstIsBaseline(int index) { return (seed(index) & 8) == 0; }
	void priorFit(AcademyFitHistory history) { priorFit = history; }

	private Job job(int index, int cursor, boolean baseline)
	{
		final var t = trials.get(index);
		final Objective o = t.objective;
		final long seed = seed(index);
		final var random = new SplittableRandom(seed);
		final int actor = o.professions().getFirst();
		final int sampledLevel = random.nextInt(o.level(), o.lastLevel() + 1);
		final int level = t.observedLevel > 0 ? t.observedLevel : sampledLevel;
		final int[] allies = roster(o.leftSize(), actor, level, o.id().hashCode());
		// The tested handoff needs a second actor with the exact alternatives. Other slots vary across lawful professions.
		if (o.product() == Product.GROUP) { allies[1] = actor; }
		final boolean pvp = o.domain() == 'p';
		final int[] enemies = pvp ? roster(o.rightSize(), -1, level, ~o.id().hashCode()) : new int[0];
		final String arena = limits.arenas().get(random.nextInt(limits.arenas().size()));
		final String sampledGear = limits.loadouts().get(random.nextInt(limits.loadouts().size()));
		final String gear = t.observedGear == null ? sampledGear : t.observedGear;
		final var recipe = new AcademyCampaign.Recipe(arena, allies, enemies, level, pvp ? 0 : o.rightSize(), seed, gear, limits.seconds(), t.phase != Phase.FIT);
		return new Job(cursor, index, t.attempts, baseline, recipe, t.phase, o.id());
	}

	private static int[] roster(int size, int lead, int level, int offset)
	{
		final var lawful = java.util.Arrays.stream(org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass.values())
			.filter(c -> org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionService.minimumProfessionLevel(c.level()) <= level).toList();
		final int[] ids = new int[size];
		for (int i = 0; i < size; i++) { ids[i] = i == 0 && lead >= 0 ? lead : lawful.get(Math.floorMod(offset + i * 7, lawful.size())).getId(); }
		return ids;
	}

	void accept(Job submitted, Result result)
	{
		final int index = submitted.stratum();
		if (!active.contains(index)) { throw new IllegalStateException("ACADEMY_INACTIVE_OBJECTIVE"); }
		final var t = trials.get(index);
		final boolean baseline = t.paired() && (t.pending != null ? !t.pendingBaseline : firstIsBaseline(index));
		if (!job(index, submitted.index(), baseline).encode().equals(submitted.encode()))
		{ throw new IllegalStateException("ACADEMY_ADAPTIVE_REPLAY_DRIFT"); }
		if (t.paired() && t.pending == null) { t.pending = result; t.pendingBaseline = baseline; return; }
		t.collecting = submitted;
		try
		{
			if (!t.paired()) { measure(t, result); }
			else
			{
				compare(t, baseline ? result : t.pending, baseline ? t.pending : result);
				t.pending = null;
			}
		}
		finally { t.collecting = null; }
		if (t.phase == Phase.FIT && t.observedLevel == 0 && !t.observations.isEmpty())
		{
			// Once a native hypothesis is observed, retain its lawful level and loadout. Each new block still gets a fresh seed.
			t.observedLevel = submitted.recipe().level();
			t.observedGear = submitted.recipe().loadout();
		}
		t.attempts++;
		t.totalBlocks++;
		final String feature = t.phase == Phase.FIT ? t.observations.entrySet().stream()
			.filter(e -> e.getValue().size() == SAMPLE).map(Map.Entry::getKey).findFirst().orElse("") : t.key;
		final List<Double> sample = t.observations.getOrDefault(feature, List.of());
		if (t.discovery())
		{
			if (t.attempts >= (t.observedChild ? SAMPLE : ATTEMPTS))
			{ t.terminal = t.observedChild ? "DISCOVERY_SAMPLED" : "NO_ELIGIBLE_DISCOVERY"; }
		}
		else if (sample.size() == SAMPLE) { advance(t, feature, sample); }
		else if (t.attempts >= ATTEMPTS)
		{ t.terminal = t.observations.isEmpty() ? "NO_ELIGIBLE_" + t.phase : "INSUFFICIENT_" + t.phase; }
		if (t.terminal != null)
		{
			active.remove(Integer.valueOf(index));
			t.observations.clear();
			activate();
		}
	}

	private static boolean eligible(Result r)
	{
		return r.opening() != null && !r.outcome().startsWith("UNSUPPORTED_") && !r.outcome().startsWith("ABORTED_")
			&& !r.outcome().equals("EVENT_BUDGET");
	}

	private void measure(Trial t, Result result)
	{
		if (!eligible(result)) { t.refuse("NO_NATIVE_OPENING"); return; }
		if (t.phase.blind() && !result.opening().effectConsulted()) { t.refuse("FROZEN_ESTIMATE_UNUSED"); return; }
		if (t.objective.component())
		{
			final String key = result.opening().relation();
			if (!AcademyKnowledge.validComponentContext(key)) { t.refuse("COMPONENT_CONTEXT"); return; }
			final double source = result.metrics().getOrDefault("primitiveSourceId", -1d);
			final double owner = result.metrics().getOrDefault("primitiveOwnerId", source);
			final double target = result.metrics().getOrDefault("primitiveTargetId", -1d);
			final double instance = result.metrics().getOrDefault("primitiveInstanceId", -1d);
			final double epoch = result.metrics().getOrDefault("primitiveOwnerEpoch", -1d);
			final String area = AcademyKnowledge.areaContext(key, t.objective.leftSize(), t.objective.rightSize());
			final var amounts = new TreeMap<String, Map<Integer, java.util.DoubleSummaryStatistics>>();
			for (var atom : result.atoms())
			{
				if (atom.skillId() != t.objective.first() || atom.rank() != t.objective.firstRank() || atom.ordinal() != t.objective.ordinal()
					|| atom.sourceId() != source || atom.ownerId() != owner || atom.ownerEpoch() != epoch || atom.instanceId() != instance) { continue; }
				String role = atom.targetId() == owner ? "OWNER" : atom.targetId() == source ? "SOURCE" : atom.targetId() == target ? "TARGET" : null;
				String context = key;
				if (role == null)
				{
					final var recipient = result.recipients().get(atom.targetId());
					if (recipient == null) { continue; }
					role = recipient.name();
					if (recipient != AcademyCampaign.Recipient.LINKED_NEW) { context = area; }
				}
				final String suffix = atom.ordinal() + ":" + atom.scope() + ":" + atom.handler() + ":" + atom.phase() + ":" + atom.operation() + ":" + role;
				final String component = context + "!" + suffix;
				if (!AcademyKnowledge.validComponent(component)) { continue; }
				// One resolved outcome per component, primary recipient and scene. Never manufacture a zero for a missing callback.
				final boolean binary = AcademyKnowledge.probabilityFeature(component);
				if (binary && (atom.before() != 0 || atom.after() != 0 && atom.after() != 1 || amounts.containsKey(component))) { continue; }
				if (!binary && (atom.operation().equals("EVADED") || atom.operation().equals("NORMAL") || atom.operation().equals("CRITICAL")
					|| atom.operation().equals("CONTINUOUS_RESIST") || atom.operation().equals("EFFECT_RESIST"))) { continue; }
				final String selector = AcademyObjectivePlan.componentSelector(suffix);
				if (t.discovery())
				{
					final String child = t.objective.id() + "~" + selector;
					t.observedChild = true;
					if (discovered.add(child) && !closed.contains(child) && !activated.contains(child))
					{ queued.put(child, t.collecting); }
					continue;
				}
				if (!selector.equals(t.objective.selector())) { continue; }
				if (t.phase.blind() && result.metrics().getOrDefault(consultedComponent(component, t.estimate), 0d) != 1d)
				{ t.refuse("UNCONSULTED_COMPONENT"); continue; }
				amounts.computeIfAbsent(component, ignored -> new TreeMap<>()).computeIfAbsent(atom.targetId(), ignored -> new java.util.DoubleSummaryStatistics())
					.accept(atom.after() - atom.before());
			}
			// A block contributes once. Sum distinct recipients, averaging repeated writes per recipient except additive debits.
			amounts.forEach((feature, recipients) -> t.record("COMPONENT\t" + feature, recipients.values().stream()
				.mapToDouble(values -> feature.contains(":DEBIT:") ? values.getSum() : values.getAverage()).sum()));
			if (amounts.isEmpty() && !t.discovery()) { t.refuse("NO_BOUND_COMPONENT"); }
			return;
		}
		final int receipt = result.opening().receiptIndex();
		if (receipt < 0) { t.refuse("UNSETTLED_MECHANIC"); return; }
		final var action = result.actions().get(receipt);
		if (action.skillId() != t.objective.first() || !action.mechanic().equals(t.objective.effect()) || action.opportunity() <= 0
			|| !AcademyKnowledge.publishable(action.mechanic(), action.context())) { t.refuse("UNMODELED_PROJECTION"); return; }
		t.record(action.mechanic() + "\t" + action.context(), Math.clamp(action.effective() / action.opportunity(), 0d, 2d));
	}

	private static void compare(Trial t, Result stock, Result other)
	{
		if (!eligible(stock) || !eligible(other) || stock.opening().receiptIndex() < 0 || other.opening().receiptIndex() < 0)
		{ t.refuse("UNSETTLED_PAIR"); return; }
		final var a = stock.opening();
		final var b = other.opening();
		if (!a.initial().equals(b.initial()) || a.relation().isEmpty() || !a.relation().equals(b.relation())
			|| !AcademyKnowledge.policyRelation(t.objective.product(), a.relation()))
		{ t.refuse("UNMATCHED_PAIR"); return; }
		if (t.phase.blind())
		{
			if (t.phase == Phase.BLIND_CHOICE && a.compared() || !b.compared()) { t.refuse("FROZEN_POLICY_UNUSED"); return; }
			if (t.estimate != 0 && b.skillId() != t.objective.arm(t.estimate < 0)) { t.refuse("FROZEN_OPENING_NOT_ENACTED"); return; }
			if (t.objective.trajectory() && t.estimate != 0 && (other.metrics().getOrDefault("trajectoryApplied", 0d) != 1d || !trajectory(t.objective, other)))
			{ t.refuse("FROZEN_CONTINUATION_NOT_ENACTED"); return; }
		}
		else if (a.skillId() != t.objective.first() || b.skillId() != t.objective.second())
		{ t.refuse("WRONG_INTERVENTION"); return; }
		if (!t.phase.blind() && t.objective.trajectory() && (!trajectory(t.objective, stock) || !trajectory(t.objective, other)))
		{ t.refuse("INCOMPLETE_TRAJECTORY"); return; }
		t.record(t.objective.product() + "\t" + a.relation(), utility(t.objective, other) - utility(t.objective, stock));
	}

	private static boolean trajectory(Objective o, Result r)
	{
		final double idx = r.metrics().getOrDefault("trajectoryReceipt", -1d);
		if (idx != Math.rint(idx) || idx <= r.opening().receiptIndex() || idx >= r.actions().size()) { return false; }
		final var first = r.actions().get(r.opening().receiptIndex());
		final var second = r.actions().get((int) idx);
		if (!second.learningSide() || first.ownerId() <= 0 || second.ownerId() <= 0 || second.ownerEpoch() <= 0
			|| second.targetId() != first.targetId() || second.elapsedMillis() < first.elapsedMillis()
			|| second.skillId() != (first.skillId() == o.first() ? o.second() : o.first())) { return false; }
		return o.product() == Product.GROUP ? second.actorId() != first.actorId() && second.ownerId() != first.ownerId()
			: second.actorId() == first.actorId() && second.ownerId() == first.ownerId() && second.ownerEpoch() == first.ownerEpoch();
	}

	private static double utility(Objective objective, Result r)
	{
		if (!objective.trajectory()) { return AcademyObjectivePlan.score(r, objective.effect().equals("HEAL")); }
		final var m = r.metrics();
		final double allyHp = Math.clamp(m.getOrDefault("leftVitalityFraction", 0d), 0d, 1d);
		final double enemyHp = Math.clamp(m.getOrDefault("rightVitalityFraction", 1d), 0d, 1d);
		final double mp = Math.clamp(m.getOrDefault("lessonRemainingMp", 0d), 0d, 1d);
		final double survival = Math.clamp((double) r.leftSurvivors() / objective.leftSize(), 0d, 1d);
		final double victory = switch (r.outcome()) { case "WIN" -> 1d; case "LOSS" -> 0d; default -> .5d; };
		return .25 * victory + .25 * survival + .20 * allyHp + .20 * (1 - enemyHp) + .10 * mp;
	}

	private void advance(Trial t, String key, List<Double> values)
	{
		// One predeclared look per stage; the fit key, signed prediction and policy freeze before qualification.
		if (t.phase == Phase.FIT)
		{
			t.key = key;
			if (t.paired())
			{
				t.estimate = preference(values);
				if (Double.isNaN(t.estimate)) { t.terminal = "FIT_INCONCLUSIVE"; return; }
			}
			else if (AcademyKnowledge.probabilityFeature(key))
			{
				t.estimate = values.stream().mapToDouble(Double::doubleValue).average().orElseThrow();
			}
			else
			{
				final var ordered = values.stream().sorted().toList();
				final double median = (ordered.get(SAMPLE / 2 - 1) + ordered.get(SAMPLE / 2)) / 2;
				final double fitted = priorFit.regularize(AcademyFitHistory.key(t.objective.id(), key, t.observedLevel, t.observedGear), ordered, median);
				t.estimate = t.objective.component() ? fitted : Math.abs(fitted - 1) <= .025 ? 1 : Math.clamp(fitted, .9d, 1.1d);
			}
			if (t.objective.component() && t.objective.domain() != 'p')
			{
				final var donor = transfer.candidate(key.substring("COMPONENT\t".length()), values);
				if (donor != null) { t.estimate = donor.change(); t.transferSource = donor.feature(); }
			}
			t.phase = Phase.QUALIFICATION;
		}
		else if (t.phase == Phase.QUALIFICATION)
		{
			if (t.paired() ? t.estimate != preference(values) : !calibrated(t, values))
			{ t.terminal = "QUALIFICATION_INCONCLUSIVE"; return; }
			final String prediction = t.paired() ? Integer.toString((int) t.estimate) : Double.toString(t.estimate);
			t.row = t.key + "\t" + prediction + "\t" + SAMPLE + "\t" + SAMPLE;
			t.phase = t.paired() ? Phase.BLIND_CHOICE : Phase.BLIND_EFFECT;
		}
		else
		{
			final Double incumbent = t.paired() || previous == null ? null : previousEstimate(t);
			final boolean accepted = t.paired() ? exactMajority((int) values.stream().filter(v -> v >= -MARGIN).count())
				: t.phase == Phase.PREVIOUS_EFFECT && incumbent != null
					? AcademyKnowledge.probabilityFeature(t.key) ? probabilityHoldout(t.estimate, incumbent, values)
						: exactMajority((int) values.stream().filter(v -> Math.abs(v - t.estimate) <= Math.abs(v - incumbent) + 1e-8).count())
					: calibrated(t, values);
			if (!accepted) { t.terminal = t.phase == Phase.PREVIOUS_EFFECT || t.phase == Phase.PREVIOUS_CHOICE ? "PREVIOUS_REJECTED" : "BLIND_REJECTED"; return; }
			if (previous != null && t.phase == Phase.BLIND_CHOICE) { t.phase = Phase.PREVIOUS_CHOICE; }
			else if (incumbent != null && t.phase == Phase.BLIND_EFFECT) { t.phase = Phase.PREVIOUS_EFFECT; }
			else { t.terminal = "BLIND_VERIFIED"; return; }
		}
		t.observations.clear();
		t.attempts = 0;
	}

	private Double previousEstimate(Trial trial)
	{
		final String[] feature = trial.key.split("\t", 2);
		if (!trial.objective.component()) { return previous.contains(feature[0], feature[1]) ? previous.factor(feature[0], feature[1]) : null; }
		final String context = feature[1].substring(0, feature[1].indexOf('!'));
		return previous.components(context).stream().filter(e -> e.feature().equals(feature[1])).map(AcademyKnowledge.ComponentEstimate::change).findFirst().orElse(null);
	}

	private static boolean calibrated(Trial trial, List<Double> values)
	{
		if (AcademyKnowledge.probabilityFeature(trial.key)) { return probabilityHoldout(trial.estimate, null, values); }
		return calibrated(trial.objective.component(), trial.estimate, values);
	}

	static boolean probabilityHoldout(double estimate, Double incumbent, List<Double> values)
	{
		if (values.size() != SAMPLE || values.stream().anyMatch(v -> v != 0d && v != 1d)) { return false; }
		final double actual = values.stream().mapToDouble(Double::doubleValue).average().orElseThrow();
		final var interval = AcademyKnowledge.probabilityInterval(actual, values.size());
		// Predeclared absolute calibration tolerance of 0.25 at n=24; the complete holdout interval must fit.
		if (interval.lower() < estimate - .25 || interval.upper() > estimate + .25) { return false; }
		if (incumbent == null) { return true; }
		// Expected paired Brier-loss difference is linear in the underlying event probability.
		final double worst = estimate >= incumbent ? interval.lower() : interval.upper();
		return (estimate - incumbent) * (estimate + incumbent - 2 * worst) <= .01;
	}

	static boolean calibrated(boolean component, double estimate, List<Double> values)
	{
		if (values.size() != SAMPLE) { return false; }
		if (component)
		{
			// Signed native changes can be fractional (e.g. a native multiplier). Zero has no relative tolerance.
			final double tolerance = Math.max(1e-8, .10 * Math.abs(estimate));
			return exactMajority((int) values.stream().filter(v -> Math.abs(v - estimate) <= tolerance).count());
		}
		return estimate == 1 ? equivalent(values, 1, .10) : exactMajority((int) values.stream()
			.filter(v -> Math.abs(v - estimate) + .005 < Math.abs(v - 1)).count());
	}

	private static double preference(List<Double> values)
	{
		if (exactMajority((int) values.stream().filter(v -> v > MARGIN).count())) { return 1; }
		if (exactMajority((int) values.stream().filter(v -> v < -MARGIN).count())) { return -1; }
		return equivalent(values, 0, MARGIN) ? 0 : Double.NaN;
	}

	private static boolean equivalent(List<Double> values, double center, double tolerance)
	{
		// Zero outside the equivalence margin in 24 independent trials bounds the out-of-margin rate below 12% at 95%.
		return values.size() == SAMPLE && values.stream().allMatch(v -> Math.abs(v - center) <= tolerance);
	}

	private static boolean exactMajority(int successes)
	{
		long term = 1, tail = 0;
		for (int i = 0; i <= SAMPLE; i++)
		{
			if (i >= successes) { tail += term; }
			term = term * (SAMPLE - i) / (i + 1);
		}
		return 2d * tail / (1L << SAMPLE) <= .05;
	}

	Set<String> verifiedObjectives()
	{
		final Set<String> accepted = Set.copyOf(rows());
		return trials.stream().filter(t -> "BLIND_VERIFIED".equals(t.terminal) && accepted.contains(t.row))
			.map(t -> t.objective.id()).collect(java.util.stream.Collectors.toUnmodifiableSet());
	}

	Set<String> verifiedTransfers()
	{
		final Set<String> accepted = Set.copyOf(rows());
		return trials.stream().filter(t -> t.transferSource != null && "BLIND_VERIFIED".equals(t.terminal) && accepted.contains(t.row))
			.map(t -> AcademyTransfer066.edge(t.transferSource, t.key.substring("COMPONENT\t".length())))
			.collect(java.util.stream.Collectors.toUnmodifiableSet());
	}

	List<AcademyRepository.Witness> witnesses()
	{
		final var result = new ArrayList<AcademyRepository.Witness>();
		for (var trial : trials)
		{
			if (trial.row == null || trial.terminal == null) { continue; }
			final var verdict = switch (trial.terminal)
			{
				case "BLIND_VERIFIED" -> AcademyRepository.Verdict.VERIFIED;
				case "BLIND_REJECTED" -> AcademyRepository.Verdict.BLIND_REJECTED;
				case "PREVIOUS_REJECTED" -> AcademyRepository.Verdict.PREVIOUS_REJECTED;
				default -> null;
			};
			if (verdict != null) { result.add(new AcademyRepository.Witness(trial.objective.id(), trial.row,
				verdict == AcademyRepository.Verdict.PREVIOUS_REJECTED ? trial.previousBlind : trial.blind, verdict)); }
		}
		return List.copyOf(result);
	}

	List<String> rows()
	{
		return AcademyRepository.localRows(witnesses());
	}

	void status(StringBuilder out, boolean ended)
	{
		out.append("frontier/open\t").append(frontier.size()).append("\nfrontier/activated\t").append(trials.size())
			.append("\nfrontier/discovered\t").append(discovered.size()).append("\nfrontier/discoveredPending\t").append(queued.size()).append('\n');
		for (int index = 0; index < trials.size(); index++)
		{
			final var t = trials.get(index);
			if (t.terminal != null && index < trials.size() - 32) { continue; }
			final String prefix = "objective/" + t.objective.id() + "/";
			out.append(prefix).append("state\t").append(t.terminal == null ? ended ? "BUDGET_INCONCLUSIVE" : t.phase : t.terminal).append('\n');
			out.append(prefix).append("blocks\t").append(t.totalBlocks).append('\n');
			out.append(prefix).append("stageEligible\t").append(t.observations.values().stream().mapToInt(List::size).max().orElse(0)).append('\n');
			t.refusals.forEach((reason, n) -> out.append(prefix).append("refusal/").append(reason).append('\t').append(n).append('\n'));
		}
	}
}
