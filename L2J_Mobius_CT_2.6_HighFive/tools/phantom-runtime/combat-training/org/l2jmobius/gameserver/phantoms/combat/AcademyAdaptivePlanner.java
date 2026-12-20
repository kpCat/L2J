package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.TreeMap;

import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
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
	static final int STOCK_POLICY_POSITIVE_WITNESSES = java.util.stream.IntStream.rangeClosed(1, SAMPLE)
		.filter(AcademyAdaptivePlanner::exactMajority).findFirst().orElseThrow();
	// Selecting either sign in FIT must spend no more null-tail probability than the old single direction.
	static final int STOCK_POLICY_FIT_WITNESSES = stockPolicyFitWitnesses(2);
	private static final double MARGIN = .025;
	private static final String QUALIFICATION_FUTILE = "QUALIFICATION_FUTILE";
	private static final String FIT_UNATTAINABLE = "FIT_UNATTAINABLE";
	static final String MP_REUSED = "STOCK_MP_REUSED";

	private static boolean paired(Product product) { return product != Product.EFFECT; }

	static int eligibleJobsPerStage(Product product) { return paired(product) ? 2 * SAMPLE : SAMPLE; }
	static int maximumJobsPerStage(Product product) { return paired(product) ? 2 * ATTEMPTS : ATTEMPTS; }
	static int discoveryAttemptLimit() { return ATTEMPTS; }

	private final Limits limits;
	private final List<String> frontier;
	private final Map<String, Recipe> fixtures;
	private final AcademyKnowledge previous;
	private final AcademyTransfer066 transfer;
	private final Set<String> closed;
	private final Set<String> activated = new HashSet<>();
	private final Set<String> discovered = new HashSet<>();
	private final Map<String, List<Trial>> components = new TreeMap<>();
	private int frontierCursor;
	private int usefulScenes, reusedScenes, assignedBlocks;
	private int creditedPairs, pairsWithTimeout;
	private AcademyStockDebit071.Rules exactDebit = AcademyStockDebit071.Rules.NONE;
	private AcademyHitFamilyFit072 hitFamilies = AcademyHitFamilyFit072.NONE;
	private AcademyFamilyTransfer071 familyTransfer;
	private Map<String, AcademyPreFit085.Proposal> preFit = Map.of();
	private boolean jointPreFit;
	private static final String LOCAL_RETRY = "PREFIT_LOCAL_RETRY";
	private boolean qualificationFutility;
	private boolean stageBounds;
	private boolean discoverDuringFit;
	private boolean reuseQualifiedMp;
	private boolean screenPairedArms;
	private boolean groupPairs;
	private Map<String, AcademyContinuation.State> imported = Map.of();
	private final Map<String, List<String>> importedScenes = new TreeMap<>();
	private String source = "0".repeat(64), binding;
	private String baseline = AcademyContinuation.EMPTY;
	final AcademyFitHistory currentFit = new AcademyFitHistory();
	private final List<Trial> trials = new ArrayList<>();
	private final List<Integer> active = new ArrayList<>();

	private final class Trial
	{
		final Objective objective;
		final int index;
		final Map<String, List<Double>> observations = new TreeMap<>();
		final Map<Long, String> membership = new TreeMap<>();
		final Map<String, Integer> refusals = new TreeMap<>();
		final Map<Long, Double> blind = new TreeMap<>();
		final Map<Long, Double> previousBlind = new TreeMap<>();
		Phase phase = Phase.FIT;
		String terminal, key = "", row;
		String transferSource;
		String familyRule = "";
		String parent = AcademyContinuation.EMPTY;
		boolean dirty;
		String creditedFeature = "";
		String exactStockRule = "";
		String mpReuseProof = "";
		String hitFamilyProof = "";
		double estimate;
		Result pending;
		boolean pendingBaseline;
		int attempts, totalBlocks, eligibleBlocks;
		int observedLevel;
		String observedGear;
		Job collecting;

		Trial(String id, int index) { objective = AcademyObjectivePlan.decode(id); this.index = index; }
		boolean paired() { return AcademyAdaptivePlanner.paired(objective.product()); }
		boolean discovery() { return objective.component() && objective.selector().isEmpty(); }
		boolean transferValidation() { return phase.blind() && objective.transfersMp(); }
		void record(String feature, double value)
		{
			if (!Double.isFinite(value) || feature.isEmpty() || phase != Phase.FIT && !key.equals(feature)) { return; }
			final var values = observations.computeIfAbsent(feature, ignored -> new ArrayList<>());
			if (values.size() < SAMPLE)
			{
				values.add(value);
				creditedFeature = PhantomCombatScenarioGenerator.digest(feature);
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
	{ this(limits, frontier, previous, closed, Map.of()); }

	AcademyAdaptivePlanner(Limits limits, List<String> frontier, AcademyKnowledge previous, Set<String> closed, Map<String, Recipe> fixtures)
	{
		this.limits = limits;
		this.frontier = List.copyOf(frontier);
		this.fixtures = Map.copyOf(fixtures);
		this.previous = previous;
		this.transfer = new AcademyTransfer066(previous);
		this.closed = Set.copyOf(closed);
		binding = AcademyContinuation.binding(limits, baseline);
		final int window = limits.objectives().size();
		if (window > frontier.size() || !frontier.subList(0, window).equals(limits.objectives()))
		{ throw new IllegalArgumentException("ACADEMY_FRONTIER_BINDING"); }
		for (int i = 0; i < window; i++) { activate(); }
	}

	void bindExactDebit(AcademyStockDebit071.Rules rules) { exactDebit = rules; }
	void bindHitFamilies(AcademyHitFamilyFit072 families) { hitFamilies = families; }
	void bindFamilyTransfer() { familyTransfer = new AcademyFamilyTransfer071(previous, AcademyFamilyTransfer071::stock); }

	void bindPreFit(java.nio.file.Path bank, String pass) throws java.io.IOException
	{
		final var proposals = new TreeMap<>(AcademyPreFit085.read(bank, previous, pass));
		for (String id : frontier)
		{
			final var objective = AcademyObjectivePlan.decode(id);
			if (!objective.component() || objective.first() <= 0 || !objective.selector().isEmpty()) { continue; }
			final var recipe = fixtures.get(objective.fixturePin());
			if (recipe != null) { proposals.putAll(AcademyPreFit085.amounts(objective, recipe, previous, familyTransfer)); }
		}
		bindPreFit(proposals);
	}

	void bindPreFit(Map<String, AcademyPreFit085.Proposal> proposals)
	{
		preFit = Map.copyOf(proposals);
		List.copyOf(trials).forEach(this::propose);
	}

	private void propose(Trial trial)
	{
		if (preFit.isEmpty() || !trial.objective.component() || !trial.parent.equals(AcademyContinuation.EMPTY)
			|| trial.phase != Phase.FIT || trial.totalBlocks != 0 || trial.terminal != null) { return; }
		final String id = trial.objective.id();
		if (trial.discovery())
		{
			// Declare the children before the discovery job. Its outcome cannot choose or update their estimates.
			for (String child : new java.util.TreeSet<>(preFit.keySet()))
			{
				if (AcademyProgram070.driver(child).equals(id) && !closed.contains(child) && !activated.contains(child)
					&& !imported.containsKey(child))
				{
					discovered.add(child);
					activate(child);
				}
			}
			return;
		}
		final var proposal = preFit.get(id);
		if (proposal == null) { return; }
		final var recipe = fixtures.get(trial.objective.fixturePin());
		if (recipe == null || !trial.objective.matchesFixture(recipe) || recipe.holdout() || trial.objective.domain() != 'o'
			|| !trial.objective.blindFixturePin().isEmpty() || !id.equals(discoveredComponent(trial.objective, proposal.target()))
			|| !proposal.target().contains("@NPC:" + recipe.setup().npcs().getFirst().id() + ":")) { return; }
		trial.key = "COMPONENT\t" + proposal.target();
		trial.transferSource = proposal.donor().feature();
		trial.familyRule = proposal.proof();
		trial.estimate = proposal.donor().change();
		trial.phase = Phase.QUALIFICATION;
		trial.dirty = true;
	}
	void enableQualificationFutility() { qualificationFutility = true; }
	void enableStageBounds() { stageBounds = true; }
	void enableFitDiscovery() { discoverDuringFit = true; }
	void enableQualifiedMpReuse() { reuseQualifiedMp = true; }
	void enableFirstArmScreen() { screenPairedArms = true; }
	void enableGroupPairs() { groupPairs = true; }
	void enableJointPreFit() { jointPreFit = true; }

	private boolean parallelGroup(Trial trial)
	{
		return groupPairs && trial.objective.product() == Product.GROUP && !trial.objective.fixturePin().isEmpty()
			&& trial.objective.blindFixturePin().isEmpty();
	}

	private boolean screenFirstArm(Trial trial)
	{
		return screenPairedArms && !parallelGroup(trial) && trial.paired() && !trial.phase.blind() && trial.parent.equals(AcademyContinuation.EMPTY)
			&& !trial.objective.fixturePin().isEmpty() && trial.objective.blindFixturePin().isEmpty();
	}

	private void activate()
	{
		while (frontierCursor < frontier.size() && (activated.contains(frontier.get(frontierCursor)) || closed.contains(frontier.get(frontierCursor))))
		{ frontierCursor++; }
		if (frontierCursor < frontier.size()) { activateImportedScene(activate(frontier.get(frontierCursor++))); }
	}

	private void activateImportedScene(Trial trial)
	{
		if (!trial.objective.component()) { return; }
		for (String id : importedScenes.getOrDefault(componentScene(trial.objective), List.of()))
		{
			if (!activated.contains(id) && !closed.contains(id)) { activate(id); }
		}
	}

	private Trial activate(String id)
	{
		activated.add(id);
		final var trial = new Trial(id, trials.size());
		restore(trial);
		active.add(trial.index);
		trials.add(trial);
		if (trial.objective.component())
		{ components.computeIfAbsent(componentScene(trial.objective), ignored -> new ArrayList<>()).add(trial); }
		propose(trial);
		return trial;
	}

	/** All ordinals and selectors of an exact dispatch have the same scene design. */
	private static String componentScene(Objective objective)
	{
		return AcademySemantic071.componentScene(objective);
	}

	static String discoveredComponent(Objective objective, String feature)
	{
		final String suffix = feature.substring(feature.indexOf('!') + 1);
		return "n" + suffix.substring(0, suffix.indexOf(':')) + componentScene(objective)
			+ "~" + AcademyObjectivePlan.componentSelector(suffix);
	}

	Set<String> discoveredObjectives() { return Set.copyOf(discovered); }

	static String consultedComponent(String feature, double estimate)
	{ return "calibration_" + PhantomCombatScenarioGenerator.digest(feature + "\t" + Double.toHexString(estimate)).substring(0, 36); }

	int objectiveCount() { return trials.size(); }
	boolean hasOpen() { return !active.isEmpty(); }
	String state(int index) { return trials.get(index).terminal == null ? "RUNNING" : trials.get(index).terminal; }
	List<String> rows(int index)
	{
		final String row = trials.get(index).row;
		return row == null ? List.of() : List.of(row);
	}

	List<Job> next(int cursor, int slots)
	{
		return next(cursor, slots, false);
	}

	/** Diagnostic comparison stops before a scheduled job can enter an independent stage. */
	List<Job> nextFitProbe(int cursor, int slots)
	{
		return next(cursor, slots, true);
	}

	private List<Job> next(int cursor, int slots, boolean fitOnly)
	{
		final var ordered = active.stream().sorted(Comparator.comparingInt((Integer i) -> trials.get(i).pending == null ? 1 : 0)
			.thenComparingDouble(i -> priority(trials.get(i))).thenComparingInt(i -> i)).toList();
		final var jobs = new ArrayList<Job>();
		final var scheduledScenes = new HashSet<String>();
		int deferredMates = 0;
		for (int index : ordered)
		{
			final int left = limits.episodes() - cursor - jobs.size() - deferredMates;
			if (slots <= jobs.size() || left <= 0) { break; }
			final var t = trials.get(index);
			if (fitOnly && t.phase != Phase.FIT) { continue; }
			if (t.pending == null && t.paired() && left < 2) { continue; }
			if (jointPreFit && t.objective.component() && waitForCohort(t)) { continue; }
			// A committed result can change a whole cohort. Never reserve another job for it in this wave.
			if (t.objective.component() && !scheduledScenes.add(componentScene(t.objective))) { continue; }
			final boolean first = t.paired() && (t.pending != null ? !t.pendingBaseline : firstIsBaseline(index));
			jobs.add(job(index, cursor + jobs.size(), first));
			if (t.paired() && t.pending == null)
			{
				// Keep course budget available for each first arm that may still need its counterpart.
				if (screenFirstArm(t)) { deferredMates++; }
				else if (slots > jobs.size()) { jobs.add(job(index, cursor + jobs.size(), !first)); }
			}
		}
		// Finish the first round for every active objective before using spare lanes for independent pairs.
		if (groupPairs && !fitOnly && deferredMates == 0)
		{
			final int capacity = Math.min(slots, limits.episodes() - cursor);
			for (int extra = 1; jobs.size() + 2 <= capacity; extra++)
			{
				final int before = jobs.size();
				for (int index : ordered)
				{
					if (jobs.size() + 2 > capacity) { break; }
					final var t = trials.get(index);
					if (!parallelGroup(t) || extra >= safeGroupBlocks(t)) { continue; }
					final int attempt = t.attempts + extra;
					final boolean baseline = (seed(index, attempt) & 8) == 0;
					jobs.add(job(index, cursor + jobs.size(), baseline, attempt));
					jobs.add(job(index, cursor + jobs.size(), !baseline, attempt));
				}
				if (jobs.size() == before) { break; }
			}
		}
		return List.copyOf(jobs);
	}

	// Finish the earlier panel before spending an independent holdout on only part of the scene.
	// Keep the same driver through each shared holdout so the isolated worker can stay warm.
	private boolean waitForCohort(Trial trial)
	{
		if (trial.phase == Phase.FIT || preFit.isEmpty()) { return false; }
		final var scene = components.get(componentScene(trial.objective));
		if (scene.stream().noneMatch(t -> preFit.containsKey(t.objective.id()))) { return false; }
		for (Trial other : scene)
		{
			if (other.terminal != null || other.transferValidation() != trial.transferValidation()) { continue; }
			if (other.phase.compareTo(trial.phase) < 0 || other.phase == trial.phase && other.index < trial.index)
			{ return true; }
		}
		return false;
	}

	// Reserve through the earliest possible decision, even if every next result disqualifies the hypothesis.
	private int safeGroupBlocks(Trial t)
	{
		final int remaining = ATTEMPTS - t.attempts;
		final var sample = t.observations.getOrDefault(t.key, List.of());
		final int size = t.phase == Phase.FIT ? t.observations.values().stream().mapToInt(List::size).max().orElse(0) : sample.size();
		int count = Math.min(remaining, SAMPLE - size);
		if (stageBounds && t.parent.equals(AcademyContinuation.EMPTY))
		{
			// An unseen FIT context stays reachable until fewer than SAMPLE attempts remain.
			if (t.phase == Phase.FIT) { count = Math.min(count, remaining - SAMPLE + 1); }
			if (t.phase == Phase.QUALIFICATION)
			{
				if (t.estimate == 0) { return 1; }
				final int compatible = (int) sample.stream().filter(v -> t.estimate * v > MARGIN).count();
				count = Math.min(count, size + remaining - SAMPLE + 1);
				count = Math.min(count, compatible + SAMPLE - size - STOCK_POLICY_POSITIVE_WITNESSES + 1);
			}
		}
		return Math.max(1, count);
	}

	private double priority(Trial trial)
	{
		if (trial.totalBlocks == 0) { return 0; }
		final int current = trial.observations.values().stream().mapToInt(List::size).max().orElse(0);
		final double yield = (2d + trial.eligibleBlocks) / (4d + trial.totalBlocks);
		int products = 1;
		if (trial.objective.component() && trial.observedLevel > 0 && !trial.objective.fixturePin().isEmpty())
		{
			for (Trial other : components.get(componentScene(trial.objective)))
			{
				if (other != trial && !other.discovery() && other.terminal == null && other.phase == trial.phase
					&& other.transferValidation() == trial.transferValidation() && other.eligibleBlocks > 0
					&& other.observedLevel == trial.observedLevel && other.observedGear.equals(trial.observedGear)) { products++; }
			}
		}
		// Productive exact cohorts compete on expected work per product. The receipt and phase gates are unchanged.
		return (SAMPLE - current) * (trial.paired() ? 2 : 1) / (yield * products) - 3 * trial.phase.ordinal();
	}

	private long seed(int index, int attempt)
	{
		final var t = trials.get(index);
		final String block = PhantomCombatScenarioGenerator.digest("ACADEMY_BLOCK/067/1\n" + limits.seed() + "\n"
			+ t.objective.id() + "\n" + t.phase + "\n" + attempt + (t.refusals.containsKey(LOCAL_RETRY) ? "\n" + LOCAL_RETRY : ""));
		final long sample = Long.parseUnsignedLong(block.substring(0, 16), 16);
		return (sample & ~7L) | t.phase.ordinal();
	}
	private boolean firstIsBaseline(int index) { return (seed(index, trials.get(index).attempts) & 8) == 0; }
	void restore(Map<String, AcademyContinuation.State> states, String manifest, String baseline) throws java.io.IOException
	{
		source = manifest;
		this.baseline = baseline;
		binding = AcademyContinuation.binding(limits, baseline);
		imported = Map.copyOf(states);
		try
		{
			trials.forEach(this::restore);
			for (var entry : new TreeMap<>(imported).entrySet())
			{
				final var objective = AcademyObjectivePlan.decode(entry.getKey());
				if (objective.component() && !entry.getValue().terminal())
				{ importedScenes.computeIfAbsent(componentScene(objective), ignored -> new ArrayList<>()).add(entry.getKey()); }
			}
			List.copyOf(trials).forEach(this::activateImportedScene);
		}
		catch (IllegalArgumentException invalid) { throw new java.io.IOException("ACADEMY_CONTINUATION_INVALID", invalid); }
	}

	private void restore(Trial trial)
	{
		final var state = imported.get(trial.objective.id());
		if (state == null) { return; }
		if (!state.binding().equals(binding) || state.hasBaseline() && !state.baseline().equals(baseline))
		{ throw new IllegalArgumentException("ACADEMY_CONTINUATION_BASELINE_OR_DESIGN_CHANGED"); }
		trial.parent = state.pin();
		final var lines = state.data().lines().iterator();
		final String[] head = lines.next().split("\t", -1);
		if (head.length != 12) { throw new IllegalArgumentException("ACADEMY_CONTINUATION_HEADER"); }
		trial.phase = Phase.valueOf(head[0]);
		trial.terminal = head[1].isEmpty() ? null : head[1];
		trial.key = AcademyContinuation.unfield(head[2]);
		trial.row = head[3].isEmpty() ? null : AcademyContinuation.unfield(head[3]);
		trial.transferSource = head[4].isEmpty() ? null : AcademyContinuation.unfield(head[4]);
		trial.estimate = Double.valueOf(head[5]);
		trial.attempts = Integer.parseInt(head[6]);
		trial.totalBlocks = Integer.parseInt(head[7]);
		trial.eligibleBlocks = Integer.parseInt(head[8]);
		trial.observedLevel = Integer.parseInt(head[9]);
		trial.observedGear = head[10].isEmpty() ? null : head[10];
		final boolean orphan = head[11].equals("true");
		while (lines.hasNext())
		{
			final String[] row = lines.next().split("\t", -1);
			switch (row[0])
			{
				case "sample" -> trial.observations.computeIfAbsent(AcademyContinuation.unfield(row[1]), ignored -> new ArrayList<>()).add(Double.valueOf(row[2]));
				case "block" ->
				{
					final long seed = Long.parseLong(row[1]);
					final String[] entry = row[2].split("/", -1);
					if (entry.length != 5 || Phase.valueOf(entry[0]).ordinal() != (seed & 7) || !entry[1].matches("[a-f0-9]{64}")
						|| !entry[2].matches("[0-9]{1,5}") || !entry[3].matches("[a-f0-9]{64}") || !entry[4].matches("-|[a-f0-9]{64}"))
					{ throw new IllegalArgumentException("ACADEMY_CONTINUATION_BLOCK"); }
					trial.membership.put(seed, row[2]);
				}
				case "blind" -> trial.blind.put(Long.valueOf(row[1]), Double.valueOf(row[2]));
				case "previous" -> trial.previousBlind.put(Long.valueOf(row[1]), Double.valueOf(row[2]));
				case "refusal" -> trial.refusals.put(row[1], Integer.valueOf(row[2]));
				case "stock-exact" -> trial.exactStockRule = row[1];
				case "stock-mp-reused" -> trial.mpReuseProof = row[1] + "\t" + row[2];
				case "stock-hit-family" -> trial.hitFamilyProof = String.join("\t", java.util.Arrays.copyOfRange(row, 1, row.length));
				case "family-rule" -> trial.familyRule = row[1];
				default -> throw new IllegalArgumentException("ACADEMY_CONTINUATION_ROW");
			}
		}
		final String canonical = stateData(trial, orphan);
		if (!canonical.equals(state.data()) || trial.totalBlocks != trial.membership.size() || trial.attempts < 0 || trial.attempts > ATTEMPTS
			|| trial.eligibleBlocks < 0 || trial.eligibleBlocks > trial.totalBlocks || !Double.isFinite(trial.estimate)
			|| !trial.familyRule.isEmpty() && (trial.phase == Phase.FIT || trial.transferSource == null || !trial.familyRule.matches("[a-f0-9]{64}"))
			|| MP_REUSED.equals(trial.terminal) != !trial.mpReuseProof.isEmpty()
			|| !trial.mpReuseProof.isEmpty() && !validMpReuseProof(trial.mpReuseProof)
			|| AcademyHitFamilyFit072.STATE.equals(trial.terminal) != !trial.hitFamilyProof.isEmpty()
			|| !trial.hitFamilyProof.isEmpty() && !AcademyHitFamilyFit072.validProof(trial.hitFamilyProof, trial.key)
			|| trial.observations.values().stream().anyMatch(samples -> samples.size() >= SAMPLE || samples.stream().anyMatch(v -> !Double.isFinite(v)))
			|| !trial.membership.keySet().containsAll(trial.blind.keySet()) || !trial.membership.keySet().containsAll(trial.previousBlind.keySet()))
		{ throw new IllegalArgumentException("ACADEMY_CONTINUATION_MEMBERSHIP"); }
		// Through 075 only component scenes maintained this scheduling counter.
		// Reconstruct it from credited blocks after validating the original, sealed state.
		if (!trial.objective.component() && trial.eligibleBlocks == 0)
		{
			trial.eligibleBlocks = (int) trial.membership.values().stream().filter(block -> !block.endsWith("/-")).count();
		}
		// A single arm has no evidentiary value; continue with a fresh pair from the new course seed.
		if (orphan) { trial.refuse("ABANDONED_INCOMPLETE_PAIR"); }
	}

	private static String stateData(Trial trial, boolean orphan)
	{
		final var out = new StringBuilder(String.join("\t", trial.phase.name(), trial.terminal == null ? "" : trial.terminal,
			AcademyContinuation.field(trial.key), trial.row == null ? "" : AcademyContinuation.field(trial.row),
			trial.transferSource == null ? "" : AcademyContinuation.field(trial.transferSource), Double.toHexString(trial.estimate),
			"" + trial.attempts, "" + trial.totalBlocks, "" + trial.eligibleBlocks, "" + trial.observedLevel,
			trial.observedGear == null ? "" : trial.observedGear, "" + orphan)).append('\n');
		trial.observations.forEach((feature, values) -> values.forEach(value -> out.append("sample\t")
			.append(AcademyContinuation.field(feature)).append('\t').append(Double.toHexString(value)).append('\n')));
		trial.membership.forEach((seed, owner) -> out.append("block\t").append(seed).append('\t').append(owner).append('\n'));
		trial.blind.forEach((seed, value) -> out.append("blind\t").append(seed).append('\t').append(Double.toHexString(value)).append('\n'));
		trial.previousBlind.forEach((seed, value) -> out.append("previous\t").append(seed).append('\t').append(Double.toHexString(value)).append('\n'));
		trial.refusals.forEach((reason, count) -> out.append("refusal\t").append(reason).append('\t').append(count).append('\n'));
		if (!trial.exactStockRule.isEmpty()) { out.append("stock-exact\t").append(trial.exactStockRule).append('\n'); }
		if (!trial.mpReuseProof.isEmpty()) { out.append("stock-mp-reused\t").append(trial.mpReuseProof).append('\n'); }
		if (!trial.hitFamilyProof.isEmpty()) { out.append("stock-hit-family\t").append(trial.hitFamilyProof).append('\n'); }
		if (!trial.familyRule.isEmpty()) { out.append("family-rule\t").append(trial.familyRule).append('\n'); }
		return out.toString();
	}

	Map<String, AcademyContinuation.State> checkpoint()
	{
		final var states = new TreeMap<String, AcademyContinuation.State>();
		for (var trial : trials)
		{
			if (trial.dirty || trial.pending != null)
			{ states.put(trial.objective.id(), new AcademyContinuation.State(trial.parent, binding, stateData(trial, trial.pending != null), baseline)); }
		}
		return Map.copyOf(states);
	}

	private Job job(int index, int cursor, boolean baseline)
	{
		return job(index, cursor, baseline, trials.get(index).attempts);
	}

	private Job job(int index, int cursor, boolean baseline, int attempt)
	{
		final var t = trials.get(index);
		final Objective o = t.objective;
		final long seed = seed(index, attempt);
		final String pin = o.fixturePin(t.phase);
		if (!pin.isEmpty())
		{
			final Recipe template = fixtures.get(pin);
			if (template == null || !o.matchesFixture(template)) { throw new IllegalStateException("ACADEMY_EXACT_FIXTURE_NOT_FROZEN"); }
			if (template.durationSeconds() > limits.seconds()) { throw new IllegalStateException("ACADEMY_EXACT_FIXTURE_DURATION"); }
			final Recipe recipe = Job.schedule(template, seed, template.durationSeconds(), t.phase != Phase.FIT, t.transferValidation());
			final var reserved = new Job(cursor, index, attempt, baseline, recipe, t.phase, o.id());
			AcademyObjectivePlan.objective(limits, reserved);
			return reserved;
		}
		final String fixture = t.objective.component() ? componentScene(o) : o.id();
		final String fixtureHash = PhantomCombatScenarioGenerator.digest("ACADEMY_FIXTURE/067/1\n" + fixture);
		final long fixtureSeed = Long.parseUnsignedLong(fixtureHash.substring(0, 16), 16);
		final var random = new SplittableRandom(fixtureSeed);
		final int actor = o.professions().getFirst();
		final int sampledLevel = random.nextInt(o.level(), o.lastLevel() + 1);
		final int level = t.observedLevel > 0 ? t.observedLevel : sampledLevel;
		final int[] allies = roster(o.leftSize(), actor, level, fixture.hashCode());
		final boolean pvp = o.domain() == 'p';
		if (o.product() == Product.GROUP && o.support())
		{
			// A support opening is followed by the patient's own hostile action, using their acquired book.
			allies[1] = level >= 76 ? PlayerClass.DUELIST.getId() : level >= 40 ? PlayerClass.GLADIATOR.getId() : PlayerClass.FIGHTER.getId();
		}
		else if (o.product() == Product.GROUP && level >= 7)
		{
			// These careers have native direct heal ranks. The actual acquired rank, target and resources are checked in the scene.
			allies[1] = level >= 20 && actor != 15 ? 15 : actor == 10 ? 25 : 10;
		}
		else if (o.product() == Product.GROUP)
		{ allies[1] = (actor == PlayerClass.FIGHTER.getId() ? PlayerClass.ELVEN_FIGHTER : PlayerClass.FIGHTER).getId(); }
		final int[] enemies = pvp ? roster(o.rightSize(), -1, level, ~fixture.hashCode()) : new int[0];
		final String arena = limits.arenas().get(random.nextInt(limits.arenas().size()));
		final String sampledGear = limits.loadouts().get(random.nextInt(limits.loadouts().size()));
		final String gear = t.observedGear == null ? sampledGear : t.observedGear;
		final long setup = t.transferValidation() ? ~fixtureSeed : fixtureSeed;
		final var recipe = new AcademyCampaign.Recipe(arena, allies, enemies, level, pvp ? 0 : o.rightSize(), seed, gear,
			limits.seconds(), t.phase != Phase.FIT, setup);
		return new Job(cursor, index, attempt, baseline, recipe, t.phase, o.id());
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
	{ accept(submitted, result, PhantomCombatScenarioGenerator.digest(submitted.encode())); }

	void accept(Job submitted, Result result, String resultPin)
	{
		final int index = submitted.stratum();
		if (!active.contains(index)) { throw new IllegalStateException("ACADEMY_INACTIVE_OBJECTIVE"); }
		final var t = trials.get(index);
		final boolean baseline = t.paired() && (t.pending != null ? !t.pendingBaseline : firstIsBaseline(index));
		if (!job(index, submitted.index(), baseline).encode().equals(submitted.encode()))
		{ throw new IllegalStateException("ACADEMY_ADAPTIVE_REPLAY_DRIFT"); }
		if (t.paired() && t.pending == null)
		{
			final String refusal = screenFirstArm(t) ? firstArmRefusal(t.objective, baseline, result) : "";
			if (refusal.isEmpty())
			{
				t.pending = result;
				t.pendingBaseline = baseline;
			}
			else
			{
				// No possible mate can make this block eligible. Retain the real first receipt as an attempted block.
				t.refuse("FIRST_ARM_" + refusal);
				progress(t, submitted, resultPin);
			}
			return;
		}
		t.collecting = submitted;
		try
		{
			if (t.objective.component()) { share(t, submitted, result, resultPin); }
			else if (!t.paired()) { measure(t, result); }
			else
			{
				compare(t, baseline ? result : t.pending, baseline ? t.pending : result);
				t.pending = null;
			}
		}
		finally { t.collecting = null; }
		if (t.objective.component()) { return; }
		progress(t, submitted, resultPin);
	}

	private void progress(Trial t, Job submitted, String resultPin)
	{
		if (t.phase == Phase.FIT && t.observedLevel == 0 && !t.observations.isEmpty())
		{
			// Once a native hypothesis is observed, retain its lawful level and loadout. Each new block still gets a fresh seed.
			t.observedLevel = submitted.recipe().level();
			t.observedGear = submitted.recipe().loadout();
		}
		if (!t.objective.component() && !t.creditedFeature.isEmpty()) { t.eligibleBlocks++; }
		final String block = t.phase + "/" + source + "/" + submitted.index() + "/" + resultPin
			+ "/" + (t.creditedFeature.isEmpty() ? "-" : t.creditedFeature);
		t.creditedFeature = "";
		if (t.membership.putIfAbsent(submitted.recipe().seed(), block) != null)
		{ throw new IllegalStateException("ACADEMY_REPEATED_PRODUCT_BLOCK"); }
		t.dirty = true;
		t.attempts++;
		t.totalBlocks++;
		final String feature = t.phase == Phase.FIT ? t.observations.entrySet().stream()
			.filter(e -> e.getValue().size() == SAMPLE).map(Map.Entry::getKey).findFirst().orElse("") : t.key;
		final List<Double> sample = t.observations.getOrDefault(feature, List.of());
		if (t.terminal == null)
		{
			if (t.discovery())
			{
				if (t.attempts >= ATTEMPTS) { t.terminal = "NO_ELIGIBLE_DISCOVERY"; }
			}
			else if (sample.size() == SAMPLE) { advance(t, feature, sample, submitted.recipe()); }
			else if (qualificationFutility && qualificationCannotPass(t, sample)) { t.terminal = QUALIFICATION_FUTILE; }
			else if (stageBounds && t.attempts < ATTEMPTS && !t.phase.blind() && t.parent.equals(AcademyContinuation.EMPTY)
				&& t.objective.blindFixturePin().isEmpty() && !stageReachable(t, sample))
			{ t.terminal = t.phase == Phase.FIT ? FIT_UNATTAINABLE : QUALIFICATION_FUTILE; }
			else if (t.attempts >= ATTEMPTS)
			{ t.terminal = t.observations.isEmpty() ? "NO_ELIGIBLE_" + t.phase : "INSUFFICIENT_" + t.phase; }
		}
		if (t.terminal != null && !t.terminal.equals("BLIND_VERIFIED") && t.transferSource != null
			&& preFit.containsKey(t.objective.id()) && !t.refusals.containsKey(LOCAL_RETRY))
		{
			// Preserve the receipts and reason. Neither a failed prediction nor its holdout samples train the local model.
			t.refuse("PREFIT_" + t.terminal);
			t.refuse(LOCAL_RETRY);
			t.terminal = null;
			t.transferSource = null;
			t.familyRule = "";
			t.key = "";
			t.row = null;
			t.estimate = 0;
			t.phase = Phase.FIT;
			t.attempts = 0;
			t.observations.clear();
			t.blind.clear();
			t.previousBlind.clear();
		}
		if (t.terminal != null)
		{
			active.remove(Integer.valueOf(t.index));
			if (!QUALIFICATION_FUTILE.equals(t.terminal) && !FIT_UNATTAINABLE.equals(t.terminal)) { t.observations.clear(); }
			if (active.stream().map(i -> trials.get(i).objective).map(o -> o.component() ? componentScene(o) : o.id()).distinct().count()
				< limits.objectives().size()) { activate(); }
		}
	}

	private static boolean eligible(Result r)
	{
		return r.opening() != null && eligibleOutcome(r.outcome());
	}

	static boolean eligibleOutcome(String outcome)
	{
		return !outcome.startsWith("UNSUPPORTED_") && !outcome.startsWith("ABORTED_") && !outcome.equals("EVENT_BUDGET");
	}

	private void measure(Trial t, Result result)
	{
		if (!eligible(result)) { t.refuse("NO_NATIVE_OPENING"); return; }
		if (t.phase.blind() && !result.opening().effectConsulted()) { t.refuse("FROZEN_ESTIMATE_UNUSED"); return; }
		final int receipt = result.opening().receiptIndex();
		if (receipt < 0) { t.refuse("UNSETTLED_MECHANIC"); return; }
		final var action = result.actions().get(receipt);
		if (action.skillId() != t.objective.first() || !action.mechanic().equals(t.objective.effect()) || action.opportunity() <= 0
			|| !AcademyKnowledge.publishable(action.mechanic(), action.context())) { t.refuse("UNMODELED_PROJECTION"); return; }
		t.record(action.mechanic() + "\t" + action.context(), Math.clamp(action.effective() / action.opportunity(), 0d, 2d));
	}

	private List<Trial> cohort(Trial driver, Job job)
	{
		if (!driver.objective.component()) { return List.of(driver); }
		return components.get(componentScene(driver.objective)).stream().filter(t -> t.terminal == null && t.phase == job.phase()
			&& t.transferValidation() == driver.transferValidation()
			&& (t.observedLevel == 0 || t.observedLevel == job.recipe().level() && t.observedGear.equals(job.recipe().loadout()))).toList();
	}

	List<String> frozenRows(Job job)
	{
		final var rows = new TreeMap<String, String>();
		for (var target : cohort(trials.get(job.stratum()), job))
		{
			if (target.row == null) { continue; }
			final String prior = rows.putIfAbsent(target.key, target.row);
			if (prior != null && !prior.equals(target.row)) { throw new IllegalStateException("ACADEMY_CONFLICTING_FROZEN_ROWS"); }
		}
		return List.copyOf(rows.values());
	}

	private void share(Trial driver, Job submitted, Result result, String resultPin)
	{
		final var sampled = new ArrayList<>(cohort(driver, submitted));
		final Map<String, Double> values = eligible(result) ? componentValues(driver.objective, result) : Map.of();
		final boolean scanExactFit = discoverDuringFit && !driver.objective.fixturePin().isEmpty()
			&& driver.objective.blindFixturePin().isEmpty() && !submitted.recipe().holdout();
		if (submitted.phase() == Phase.FIT && (driver.discovery() || scanExactFit) && !values.isEmpty())
		{
			for (String component : values.keySet())
			{
				final String id = discoveredComponent(driver.objective, component);
				if (!AcademyObjectivePlan.supported(id, true)) { continue; }
				discovered.add(id);
				if (!closed.contains(id) && !activated.contains(id))
				{
					final Trial added = activate(id);
					if (!scanExactFit || added.terminal == null && added.phase == Phase.FIT
						&& (added.observedLevel == 0 || added.observedLevel == submitted.recipe().level()
							&& added.observedGear.equals(submitted.recipe().loadout())))
					{ sampled.add(added); }
				}
			}
			if (driver.discovery()) { driver.terminal = "DISCOVERY_SAMPLED"; }
		}
		int credited = 0;
		for (var trial : sampled)
		{
			if (trial.discovery() && !values.isEmpty()) { trial.terminal = "DISCOVERY_SAMPLED"; }
			trial.collecting = submitted;
			boolean measured = false;
			try
			{
				if (!trial.discovery())
				{
					for (var entry : values.entrySet())
					{
						final String component = entry.getKey();
						final String feature = "COMPONENT\t" + component;
						if (!trial.objective.selector().equals(AcademyObjectivePlan.componentSelector(component.substring(component.indexOf('!') + 1)))
							|| trial.phase != Phase.FIT && !trial.key.equals(feature)) { continue; }
						if (trial.phase.blind() && result.metrics().getOrDefault(consultedComponent(component, trial.estimate), 0d) != 1d)
						{ trial.refuse("UNCALIBRATED_COMPONENT"); continue; }
						if (trial.phase == Phase.FIT && trial.totalBlocks == 0 && trial.parent.equals(AcademyContinuation.EMPTY)
							&& !submitted.recipe().holdout())
						{
							final var calibrated = hitFamilies.match(submitted, trial.objective, result, component, entry.getValue());
							if (calibrated != null)
							{
								trial.hitFamilyProof = calibrated.proof();
								trial.key = feature;
								trial.estimate = calibrated.probability();
								trial.creditedFeature = PhantomCombatScenarioGenerator.digest(feature);
								trial.terminal = AcademyHitFamilyFit072.STATE;
								measured = true;
								break;
							}
							final String rule = exactDebit.proof(trial.objective, result, component, entry.getValue());
							final String reused = reuseQualifiedMp ? qualifiedMpProof(trial.objective, result, component, values) : "";
							if (!rule.isEmpty() || !reused.isEmpty())
							{
								trial.exactStockRule = rule;
								trial.mpReuseProof = reused;
								trial.key = feature;
								trial.estimate = entry.getValue();
								trial.creditedFeature = PhantomCombatScenarioGenerator.digest(feature);
								if (!reused.isEmpty()) { trial.terminal = MP_REUSED; }
								else if (AcademyStockDebit071.settlementState(trial.objective, component, entry.getValue()))
								{ trial.terminal = AcademyStockDebit071.SETTLEMENT_VALUE; }
								else { trial.terminal = AcademyStockDebit071.EXACT; }
								measured = true;
								break;
							}
						}
						trial.record(feature, entry.getValue());
						measured = true;
					}
					if (!measured) { trial.refuse(values.isEmpty() ? "NO_BOUND_COMPONENT" : "COMPONENT_MISMATCH"); }
				}
			}
			finally { trial.collecting = null; }
			if (measured) { trial.eligibleBlocks++; credited++; }
			progress(trial, submitted, resultPin);
		}
		if (credited > 0) { usefulScenes++; assignedBlocks += credited; }
		if (credited > 1) { reusedScenes++; }
	}

	/** Reuse an already qualified debit at the same native context, with a stock projection as a check. */
	private String qualifiedMpProof(Objective objective, Result result, String component, Map<String, Double> values)
	{
		if (previous == null || !previous.products() || baseline.equals(AcademyContinuation.EMPTY) || !objective.component()
			|| !objective.single() || objective.first() <= 0 || objective.itemId() != 0 || !objective.linkedSource().isEmpty()
			|| !objective.blindFixturePin().isEmpty() || !result.outcome().equals("MEASURED") || result.opening() == null
			|| result.opening().skillId() != objective.first() || !component.equals(result.opening().relation() + "!" + AcademyKnowledge.MP_DEBIT))
		{ return ""; }
		final double stock = result.metrics().getOrDefault("primitiveStockCastMp", 0d);
		if (!values.containsKey(AcademyOwnerMp072.context(objective) + "!" + AcademyKnowledge.MP_RESIDUAL)) { return ""; }
		return qualifiedMpProof(previous, baseline, objective, component, values.get(component), stock);
	}

	static String qualifiedMpProof(AcademyKnowledge knowledge, String baseline, Objective objective, String component, double observed,
		double stock)
	{
		if (!validStockMp(stock) || !(observed < 0) || !Double.isFinite(observed)) { return ""; }
		final String costContext = AcademyOwnerMp072.context(objective);
		final var prior = qualifiedMpRow(knowledge, component.substring(0, component.indexOf('!')), component, observed);
		final var calibration = qualifiedMpRow(knowledge, costContext, costContext + "!" + AcademyKnowledge.MP_RESIDUAL, mpResidual(observed, stock));
		// A rank residual is insufficient to retire a previously unqualified native context.
		if (prior == null || calibration == null) { return ""; }
		final String amount = Double.toHexString(stock);
		return amount + "\t" + PhantomCombatScenarioGenerator.digest("ACADEMY_072_QUALIFIED_MP_REUSE/1\n" + baseline + "\n" + rowPin(prior)
			+ rowPin(calibration) + amount + "\n");
	}

	static boolean validMpReuseProof(String proof)
	{
		return proof.matches("0x[01]\\.[0-9a-f]+p[0-9]{1,2}\t[a-f0-9]{64}");
	}

	private static boolean validStockMp(double stock)
	{
		return stock > 0 && stock <= Integer.MAX_VALUE && Math.rint(stock) == stock;
	}

	private static AcademyKnowledge.ComponentEstimate qualifiedMpRow(AcademyKnowledge knowledge, String context, String feature, double value)
	{
		return knowledge.components(context).stream().filter(row -> row.feature().equals(feature) && row.change() == value
			&& row.fittedBlocks() >= SAMPLE && row.qualifiedBlocks() >= SAMPLE).findFirst().orElse(null);
	}

	private static String rowPin(AcademyKnowledge.ComponentEstimate row)
	{
		return row.feature() + "\t" + Double.toHexString(row.change()) + "\t" + row.fittedBlocks() + "\t" + row.qualifiedBlocks() + "\n";
	}

	private static double mpResidual(double paid, double stock) { return (-paid - stock) / stock; }

	static Map<String, Double> componentValues(Objective objective, Result result)
	{
			final String key = result.opening().relation();
			if (!AcademyKnowledge.validComponentContext(key)) { return Map.of(); }
			final double source = result.metrics().getOrDefault("primitiveSourceId", -1d);
			final double trapSource = result.metrics().getOrDefault("primitiveTrapSourceId", -1d);
			final var cubicOwners = new java.util.HashSet<Integer>();
			for (int i = 0; i < 9; i++)
			{
				final var id = result.metrics().get("primitiveCubicOwner" + i);
				if (id != null) { cubicOwners.add(id.intValue()); }
			}
			final double owner = result.metrics().getOrDefault("primitiveOwnerId", source);
			final double target = result.metrics().getOrDefault("primitiveTargetId", -1d);
			final double instance = result.metrics().getOrDefault("primitiveInstanceId", -1d);
			final double epoch = result.metrics().getOrDefault("primitiveOwnerEpoch", -1d);
			final String area = AcademyKnowledge.areaContext(key, objective.leftSize(), objective.rightSize());
			final var amounts = new TreeMap<String, Map<Integer, java.util.DoubleSummaryStatistics>>();
			for (var atom : result.atoms())
			{
				final boolean trap = atom.sourceId() == trapSource && "SummonTrap".equals(atom.handler())
					&& (atom.operation().equals("TRAP_TRIGGERED") || atom.operation().contains("_CHILD_"));
				final boolean cubic = cubicOwners.contains(atom.sourceId()) && "SummonCubic".equals(atom.handler())
					&& (atom.operation().equals("CUBIC_ACTIVATION") || atom.operation().contains("_CHILD_"));
				if (atom.skillId() != objective.first() || atom.rank() != objective.firstRank()
					|| atom.sourceId() != source && !trap && !cubic || atom.ownerId() != owner || atom.ownerEpoch() != epoch || atom.instanceId() != instance) { continue; }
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
				amounts.computeIfAbsent(component, ignored -> new TreeMap<>()).computeIfAbsent(atom.targetId(), ignored -> new java.util.DoubleSummaryStatistics())
					.accept(atom.after() - atom.before());
			}
			// A block contributes once. Sum distinct recipients, averaging repeated writes per recipient except additive debits.
			final Map<String, Double> values = new TreeMap<>();
			amounts.forEach((feature, recipients) -> values.put(feature, recipients.values().stream()
				.mapToDouble(summary -> feature.contains(":DEBIT:") ? summary.getSum() : summary.getAverage()).sum()));
			npcBurstValue(objective, result, key, values);
			final double stock = result.metrics().getOrDefault("primitiveStockCastMp", 0d);
			final Double paid = values.get(key + "!" + AcademyKnowledge.MP_DEBIT);
			if (stock > 0 && paid != null && paid < 0 && !key.contains("@ITEM:") && !key.contains("@LINK:") && !key.contains("@PVP:"))
			{
				final double residual = mpResidual(paid, stock);
				final String feature = AcademyOwnerMp072.context(objective) + "!" + AcademyKnowledge.MP_RESIDUAL;
				if (AcademyKnowledge.validComponent(feature)) { values.put(feature, residual); }
			}
			return values;
	}

	private static void npcBurstValue(Objective objective, Result result, String key, Map<String, Double> values)
	{
		if (!key.contains("@NPC_CAST:")) { return; }
		final var stock = result.metrics().entrySet().stream()
			.filter(metric -> metric.getKey().startsWith(AcademyTactics.NPC_BURST_STOCK) && metric.getValue() > 0).toList();
		if (stock.size() != 1) { return; }
		final var baseline = stock.getFirst();
		final var damage = values.entrySet().stream().filter(row -> row.getKey().startsWith(key + "!0:GENERAL:")
			&& (row.getKey().endsWith(":MagicalDamage:INSTANT:HP:OWNER") || row.getKey().endsWith(":PhysicalDamage:INSTANT:HP:OWNER"))
			&& row.getValue() < 0).toList();
		if (damage.size() != 1 || result.atoms().stream().anyMatch(atom -> atom.targetId() == result.metrics().getOrDefault("primitiveOwnerId", -1d)
			&& atom.operation().equals("HP") && atom.after() == 0)) { return; }
		final double factor = -damage.getFirst().getValue() / baseline.getValue();
		final String domain = baseline.getKey().substring(AcademyTactics.NPC_BURST_STOCK.length());
		final String feature = "K@" + objective.first() + ":" + objective.firstRank() + "@NPC_BURST:" + domain + "!" + AcademyKnowledge.NPC_BURST_FACTOR;
		if (AcademyKnowledge.validNpcBurstFactor(factor) && AcademyKnowledge.validComponent(feature)) { values.put(feature, factor); }
	}

	private static boolean settledArm(Result result) { return eligible(result) && result.opening().receiptIndex() >= 0; }

	/** Each refusal is forced by one arm alone. No check uses reward, damage margins or a predicted winner. */
	static String firstArmRefusal(Objective objective, boolean baseline, Result result)
	{
		final String refusal = openingArmRefusal(objective.product(), objective.arm(baseline), result.outcome(), result.opening());
		if (!refusal.isEmpty()) { return refusal; }
		return objective.trajectory() && !trajectory(objective, result) ? "INCOMPLETE_TRAJECTORY" : "";
	}

	static String openingArmRefusal(Product product, int expected, String outcome, AcademyCampaign.Opening opening)
	{
		if (!eligibleOutcome(outcome) || opening == null || opening.receiptIndex() < 0) { return "UNSETTLED_PAIR"; }
		if (opening.relation().isEmpty() || !AcademyKnowledge.policyRelation(product, opening.relation()))
		{ return "UNMATCHED_PAIR"; }
		return opening.skillId() == expected ? "" : "WRONG_INTERVENTION";
	}

	private void compare(Trial t, Result stock, Result other)
	{
		if (!settledArm(stock) || !settledArm(other))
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
		if (!t.creditedFeature.isEmpty())
		{
			creditedPairs++;
			if (stock.outcome().equals("TIMEOUT") || other.outcome().equals("TIMEOUT")) { pairsWithTimeout++; }
		}
	}

	static boolean trajectory(Objective o, Result r)
	{
		return trajectory(o.product(), o.support(), o.first(), o.second(), r.opening(), r.actions(), r.metrics(), true);
	}

	static boolean trajectory(Product product, boolean support, int firstSkill, int secondSkill, AcademyCampaign.Opening opening,
		List<AcademyCampaign.Action> actions, Map<String, Double> metrics, boolean left)
	{
		final double idx = metrics.getOrDefault("trajectoryReceipt", -1d);
		if (opening == null || opening.receiptIndex() < 0 || idx != Math.rint(idx)
			|| idx <= opening.receiptIndex() || idx >= actions.size()) { return false; }
		final var first = actions.get(opening.receiptIndex());
		final var second = actions.get((int) idx);
		final String relation = opening.relation();
		final String roster = relation.substring(0, relation.lastIndexOf('@') + 1);
		final int healMarker = roster.indexOf(":H"), damageMarker = roster.indexOf(":D");
		if (product == Product.GROUP && (healMarker >= 0 || damageMarker >= 0))
		{
			final boolean heal = healMarker >= 0;
			final String[] step = roster.substring((heal ? healMarker : damageMarker) + 2, roster.length() - 1).split(":");
			return first.learningSide() == left && second.learningSide() == left && first.ownerId() > 0 && second.ownerId() > 0
				&& first.ownerEpoch() > 0 && second.ownerEpoch() > 0 && second.ownerId() != first.ownerId()
				&& second.targetId() == metrics.getOrDefault("trajectoryRoleTarget", -1d)
				&& second.ownerId() == metrics.getOrDefault("trajectoryRoleOwner", -1d)
				&& second.ownerEpoch() == metrics.getOrDefault("trajectoryRoleEpoch", -1d)
				&& second.elapsedMillis() >= first.elapsedMillis()
				&& (heal ? second.targetId() == first.actorId() && second.mechanic().equals("HEAL")
					: (first.targetId() != second.targetId()) == support
						&& Set.of("BASIC", "P_DAMAGE", "M_DAMAGE", "CONTROL").contains(second.mechanic()))
				&& second.skillId() == Integer.parseInt(step[1])
				&& metrics.getOrDefault("trajectoryRank", -1d) == Integer.parseInt(step[2])
				&& first.effective() > 0 && (heal ? second.effective() > 0 && paidGroupHeal(second, metrics)
					: second.effective() > 0 || second.reason().equals("native-attack-evaded"));
		}
		if (second.learningSide() != left || first.ownerId() <= 0 || second.ownerId() <= 0 || second.ownerEpoch() <= 0
			|| second.targetId() != first.targetId() || second.elapsedMillis() < first.elapsedMillis()
			|| second.skillId() != (first.skillId() == firstSkill ? secondSkill : firstSkill)) { return false; }
		return product == Product.GROUP ? second.actorId() != first.actorId() && second.ownerId() != first.ownerId()
			: second.actorId() == first.actorId() && second.ownerId() == first.ownerId() && second.ownerEpoch() == first.ownerEpoch();
	}

	private static boolean paidGroupHeal(AcademyCampaign.Action heal, Map<String, Double> metrics)
	{
		if (heal.skillId() != 69) { return heal.mpSpent() > 0; }
		final double paid = metrics.getOrDefault("trajectoryHealHpPaid", 0d);
		return heal.actorId() == heal.ownerId() && heal.mpSpent() == 0 && heal.reason().equals("exact-native-heal-write")
			&& Double.isFinite(paid) && paid > 0 && paid == Math.rint(paid);
	}

	static double utility(Objective objective, Result r)
	{
		if (!objective.trajectory()) { return AcademyObjectivePlan.score(r, objective.effect().equals("HEAL")); }
		return trajectoryUtility(r.outcome(), r.leftSurvivors(), objective.leftSize(), r.metrics());
	}

	static double trajectoryUtility(String outcome, int survivors, int teamSize, Map<String, Double> m)
	{
		final double allyHp = Math.clamp(m.getOrDefault("leftVitalityFraction", 0d), 0d, 1d);
		final double enemyHp = Math.clamp(m.getOrDefault("rightVitalityFraction", 1d), 0d, 1d);
		final double mp = Math.clamp(m.getOrDefault("lessonRemainingMp", 0d), 0d, 1d);
		final double survival = Math.clamp((double) survivors / teamSize, 0d, 1d);
		final double victory = switch (outcome) { case "WIN" -> 1d; case "LOSS" -> 0d; default -> .5d; };
		return .25 * victory + .25 * survival + .20 * allyHp + .20 * (1 - enemyHp) + .10 * mp;
	}

	private void advance(Trial t, String key, List<Double> values, Recipe recipe)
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
				t.estimate = t.objective.component() ? median : Math.abs(median - 1) <= .025 ? 1 : Math.clamp(median, .9d, 1.1d);
				if (key.endsWith("!" + AcademyKnowledge.MP_RESIDUAL) && Math.abs(t.estimate) > .10)
				{ t.terminal = "STOCK_RESIDUAL_OUT_OF_RANGE"; return; }
			}
			if (t.objective.component() && t.objective.domain() != 'p' && !t.refusals.containsKey(LOCAL_RETRY))
			{
				final String component = key.substring("COMPONENT\t".length());
				if (familyTransfer != null && t.parent.equals(AcademyContinuation.EMPTY))
				{
					final var proposal = familyTransfer.candidate(t.objective, recipe, component, values);
					if (proposal != null)
					{
						t.estimate = proposal.donor().change();
						t.transferSource = proposal.donor().feature();
						t.familyRule = proposal.rule();
					}
				}
				else
				{
					final var donor = transfer.candidate(component, values);
					if (donor != null) { t.estimate = donor.change(); t.transferSource = donor.feature(); }
				}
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
			final boolean accepted = t.paired() ? policyBlindAccepts(values)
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
		if (trial.key.endsWith("!" + AcademyKnowledge.MP_RESIDUAL))
		{ return exactMajority((int) values.stream().filter(v -> Math.abs(v - trial.estimate) <= .01).count()); }
		return calibrated(trial.objective.component(), trial.estimate, values);
	}

	private static boolean qualificationCannotPass(Trial trial, List<Double> sample)
	{
		if (trial.phase != Phase.QUALIFICATION || trial.paired() || sample.isEmpty() || !trial.parent.equals(AcademyContinuation.EMPTY)
			|| AcademyKnowledge.probabilityFeature(trial.key)) { return false; }
		// With a frozen amount the gate only counts values inside a fixed acceptance region. The estimate
		// itself is the best possible completion for all these regions, including the neutral margin.
		final var best = new ArrayList<Double>(SAMPLE);
		best.addAll(sample);
		best.addAll(java.util.Collections.nCopies(SAMPLE - sample.size(), trial.estimate));
		return !calibrated(trial, best);
	}

	private static boolean stageReachable(Trial trial, List<Double> sample)
	{
		final int remaining = ATTEMPTS - trial.attempts;
		if (trial.phase == Phase.FIT)
		{
			// A previously unseen FIT context can still acquire a complete sample.
			return remaining >= SAMPLE || trial.observations.values().stream().anyMatch(values -> values.size() + remaining >= SAMPLE
				&& (!trial.paired() || preferenceReachable(-1, values) || preferenceReachable(0, values) || preferenceReachable(1, values)));
		}
		if (sample.size() + remaining < SAMPLE) { return false; }
		if (trial.paired()) { return preferenceReachable((int) trial.estimate, sample); }
		return !AcademyKnowledge.probabilityFeature(trial.key) || probabilityReachable(trial.estimate, sample);
	}

	static boolean preferenceReachable(int preference, List<Double> sample)
	{
		if (preference == 0) { return sample.stream().allMatch(value -> Math.abs(value) <= MARGIN); }
		final int compatible = (int) sample.stream().filter(value -> preference * value > MARGIN).count();
		return exactMajority(compatible + SAMPLE - sample.size());
	}

	static boolean probabilityReachable(double estimate, List<Double> sample)
	{
		if (sample.stream().anyMatch(value -> value != 0d && value != 1d)) { return false; }
		final int successes = (int) sample.stream().filter(value -> value == 1d).count();
		for (int count = successes; count <= successes + SAMPLE - sample.size(); count++)
		{
			if (probabilityCalibrated(estimate, null, count)) { return true; }
		}
		return false;
	}

	static boolean probabilityHoldout(double estimate, Double incumbent, List<Double> values)
	{
		if (values.size() != SAMPLE || values.stream().anyMatch(v -> v != 0d && v != 1d)) { return false; }
		return probabilityCalibrated(estimate, incumbent, (int) values.stream().filter(value -> value == 1d).count());
	}

	private static boolean probabilityCalibrated(double estimate, Double incumbent, int successes)
	{
		final var interval = AcademyKnowledge.probabilityInterval((double) successes / SAMPLE, SAMPLE);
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

	static double preference(List<Double> values)
	{
		if (exactMajority((int) values.stream().filter(v -> v > MARGIN).count())) { return 1; }
		if (exactMajority((int) values.stream().filter(v -> v < -MARGIN).count())) { return -1; }
		return equivalent(values, 0, MARGIN) ? 0 : Double.NaN;
	}

	static boolean policyBlindAccepts(List<Double> values)
	{
		return values.size() == SAMPLE && exactMajority((int) values.stream().filter(v -> v >= -MARGIN).count());
	}

	static boolean policyBlindReachable(List<Double> values)
	{
		final int compatible = (int) values.stream().filter(v -> v >= -MARGIN).count();
		return exactMajority(compatible + SAMPLE - values.size());
	}

	/** Apply the same fixed-panel test with every unseen pair counted against the stock intervention. */
	static boolean stockPolicyGuaranteed(boolean blind, List<Double> oriented)
	{
		return oriented.stream().filter(value -> blind ? value >= -MARGIN : value > MARGIN).count()
			>= STOCK_POLICY_POSITIVE_WITNESSES;
	}

	static int stockPolicyFitDirection(List<Double> margins)
	{
		if (stockPolicyFitWitnesses(1, margins) >= STOCK_POLICY_FIT_WITNESSES) { return 1; }
		return stockPolicyFitWitnesses(-1, margins) >= STOCK_POLICY_FIT_WITNESSES ? -1 : 0;
	}

	static boolean stockPolicyFitReachable(List<Double> margins)
	{
		return Math.max(stockPolicyFitWitnesses(1, margins), stockPolicyFitWitnesses(-1, margins)) + SAMPLE - margins.size()
			>= STOCK_POLICY_FIT_WITNESSES;
	}

	static int stockPolicyFitWitnesses(int hypotheses)
	{
		return java.util.stream.IntStream.rangeClosed(STOCK_POLICY_POSITIVE_WITNESSES, SAMPLE)
			.filter(count -> hypotheses * majorityTail(count) <= majorityTail(STOCK_POLICY_POSITIVE_WITNESSES)).findFirst().orElseThrow();
	}

	static boolean stockPolicyWin(double margin) { return margin > MARGIN; }

	private static long stockPolicyFitWitnesses(int direction, List<Double> margins)
	{
		return margins.stream().filter(value -> direction * value > MARGIN).count();
	}

	private static boolean equivalent(List<Double> values, double center, double tolerance)
	{
		// Zero outside the equivalence margin in 24 independent trials bounds the out-of-margin rate below 12% at 95%.
		return values.size() == SAMPLE && values.stream().allMatch(v -> Math.abs(v - center) <= tolerance);
	}

	private static boolean exactMajority(int successes)
	{
		return 2d * majorityTail(successes) / (1L << SAMPLE) <= .05;
	}

	private static long majorityTail(int successes)
	{
		long term = 1, tail = 0;
		for (int i = 0; i <= SAMPLE; i++)
		{
			if (i >= successes) { tail += term; }
			term = term * (SAMPLE - i) / (i + 1);
		}
		return tail;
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
			.append("\nfrontier/discovered\t").append(discovered.size())
			.append("\ncomponents/usefulScenes\t").append(usefulScenes).append("\ncomponents/reusedScenes\t").append(reusedScenes)
			.append("\ncomponents/assignedBlocks\t").append(assignedBlocks)
			.append("\npairs/credited\t").append(creditedPairs).append("\npairs/withTimeout\t").append(pairsWithTimeout).append('\n');
		// The per-objective detail below is truncated. Count all trials, including earlier terminal ones.
		if (familyTransfer != null)
		{
			out.append("components/donorProposals\t").append(trials.stream().filter(t -> t.transferSource != null || t.refusals.containsKey(LOCAL_RETRY)).count())
				.append("\ncomponents/preFitFallbacks\t").append(trials.stream().filter(t -> t.refusals.containsKey(LOCAL_RETRY)).count())
				.append("\ncomponents/verifiedTransfers\t").append(verifiedTransfers().size()).append('\n');
			for (Phase phase : Phase.values())
			{
				out.append("components/active/").append(phase).append('\t')
					.append(trials.stream().filter(t -> t.terminal == null && t.phase == phase).count()).append('\n');
			}
		}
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
