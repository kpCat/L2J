package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.digest;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.header;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.reader;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.require;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.table;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyInitialRemainingWork072.exact;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.field;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.manifest;

import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.CodeTransform;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.jar.JarFile;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Execution;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Stage;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Work;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialRemainingWork072.Input;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialRemainingWork072.Phase;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialRemainingWork072.Unit;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions.RolePolicy;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** A role is a decision of the isolated dispatcher, never a component row or an exact GROUP action pair. */
final class AcademyFamilyOutcome072
{
	private static final String NONE = "NO_COURSE_CREDIT";
	private static final String STOCK = "STOCK_POLICY/";
	private static final int LIMIT = 1024 * 1024;
	private final Map<String, RolePolicy> roles;
	private final Map<String, String> members;
	private final Map<String, String> representatives;
	private final String environment;
	private final String trainer;
	private final String profile;
	private final Map<String, AcademyInitialCurriculumFit072.RecipeEntry> practiceInputs;
	private final Map<String, String> applications;

	private AcademyFamilyOutcome072(Map<String, RolePolicy> roles, Map<String, String> members, String environment, String trainer,
		String profile, Map<String, AcademyInitialCurriculumFit072.RecipeEntry> practiceInputs, Map<String, String> applications,
		Map<String, String> representatives)
	{
		this.roles = Map.copyOf(roles);
		this.members = Map.copyOf(members);
		this.representatives = Map.copyOf(representatives);
		this.environment = environment;
		this.trainer = trainer;
		this.profile = profile;
		this.practiceInputs = Map.copyOf(practiceInputs);
		this.applications = Map.copyOf(applications);
	}

	Map<String, String> applications() { return applications; }
	RolePolicy policy(String unit) { return roles.getOrDefault(unit, RolePolicy.STOCK); }

	private static final class Review
	{
		final Input input;
		final Map<String, Unit> units;
		final Map<Phase, String> phases = new TreeMap<>();
		final Map<String, RolePolicy> roles = new TreeMap<>();
		final Map<String, List<String>> candidates = new TreeMap<>();
		final Map<String, String> outcomes = new TreeMap<>();
		final Path recovery;
		final Path orders;
		final Path representatives;
		final Path membership;
		final Path recipes;
		final String fitScope;
		final String environment;
		final String profile;

		Review(Path owner, String[] schedule) throws IOException
		{
			final var directory = AcademyCampaign.plain(owner.resolve(schedule[8]));
			final var plan = manifest(directory, schedule[2], AcademyInitialCurriculum072.SCHEMA);
			final var reduced = AcademyCampaign.plain(owner.resolve(schedule[9]));
			final var agenda = manifest(reduced, schedule[3], AcademyInitialNativeReduction072.SCHEMA);
			environment = field(plan, "environment");
			profile = field(plan, "policyFitRuntimeProfile");
			recovery = table(directory, plan, "initial-policy-recovery.tsv");
			representatives = table(directory, plan, AcademyInitialPolicyFixtures072.FILE);
			fitScope = field(plan, "policyFitEvidenceScope");
			recipes = table(directory, plan, AcademyInitialCurriculumFit072.RECIPES);
			orders = table(reduced, agenda, "initial-orders.tsv");
			input = AcademyInitialRemainingWork072.input(owner, schedule[2], plan, digest(orders));
			require(input.stockInterventions() && input.directionalPolicy() && input.index().equals(schedule[12])
				&& schedule[4].equals(input.orders()) && schedule[6].equals(input.trainer()) && environment.startsWith(schedule[5] + "\t")
				&& field(agenda, "base").startsWith(input.plan() + "\t") && field(agenda, "base").endsWith("\t" + input.index() + "\t" + environment),
				"exact policy bank and frozen physical agenda");
			membership = table(directory, plan, "initial-members.tsv.gz");
			units = AcademyInitialRemainingWork072.units(table(directory, plan, "initial-units.tsv"));
			units.values().removeIf(unit -> !unit.work().needsNativeOrders() || unit.work() == Work.STOCK_ROLL);
		}

		void accept(String id, Path result, String pin, String expected) throws IOException
		{
			final var unit = units.get(id);
			require(unit != null && !outcomes.containsKey(id), "one final observation per scheduled family");
			final var lines = exact(result, pin, 4096);
			final var role = AcademyInitialRemainingWork072.replayUnit(input, id, unit, lines, phases);
			final var tail = lines.getLast().split("\t", -1);
			final String outcome = tail[0] + "\t" + tail[1];
			require(expected == null || expected.equals(outcome), "the supervisor must reproduce the last native outcome");
			if (unit.contract().startsWith(STOCK))
			{
				require(unit.work() == Work.POLICY && id.equals(PhantomCombatScenarioGenerator.digest("POLICY\n" + unit.contract())),
					"exact role family identity");
				if (role != RolePolicy.STOCK) { candidates.put(id, verifyWinner(input, unit, role, lines, recovery)); }
				roles.put(id, role);
			}
			else { require(role == RolePolicy.STOCK, "no intervention from an unrelated gate"); }
			final StringBuilder row = new StringBuilder(outcome).append('\t').append(pin);
			for (Stage stage : Stage.values()) { row.append('\t').append(phases.getOrDefault(new Phase(id, stage), "-")); }
			outcomes.put(id, row.append('\t').append(role.name()).toString());
		}

		AcademyFamilyOutcome072 bind(boolean terminal) throws IOException
		{
			require(!terminal || outcomes.keySet().equals(units.keySet()), "no missing family in the final native pass");
			final var members = new HashMap<String, String>();
			int count = 0;
			try (var in = reader(membership))
			{
				header(in, AcademyInitialNativeReduction072.MEMBER_COLUMNS);
				for (String line; (line = in.readLine()) != null;)
				{
					final var f = line.split("\t", -1);
					require(f.length == 8 && f[7].equals("NONE"), "exact family membership without synthetic credit");
					count++;
					for (String id : f[6].split(","))
					{
						if (!roles.containsKey(id)) { continue; }
						require(!f[3].equals("ORIGINAL_BLIND") && members.putIfAbsent(f[0], id) == null
							&& AcademyObjectivePlan.decode(f[0]).fixturePin().equals(f[1]), "unique role route outside original controls");
					}
				}
			}
			require(count == AcademyProgram070.DRIVER_COUNT, "full membership retained");
			// Frozen substitutions are inputs to the same policy, not additional catalogue members.
			final var variants = new TreeMap<String, String>();
			final var recipeBook = AcademyInitialCurriculumFit072.readRecipeBook(recipes);
			try (var in = reader(representatives))
			{
				header(in, AcademyInitialPolicyFixtures072.COLUMNS);
				for (String line; (line = in.readLine()) != null;)
				{
					final var f = line.split("\t", -1);
					require(f.length == AcademyInitialPolicyFixtures072.COLUMNS.length, "representative shape");
					if (!f[2].equals("FIT") || !members.containsKey(f[1])) { continue; }
					final var entry = recipeBook.get(f[0]);
					if (entry == null || !entry.executions().contains(Execution.POLICY_EPISODE)) { continue; }
					require(entry.stage() == Stage.FIT && !members.containsKey(f[0])
						&& !AcademyInitialPolicyFixtures072.Variation.valueOf(f[3]).variesStartingHealth()
						&& AcademyObjectivePlan.decode(f[0]).blindFixturePin().isEmpty()
						&& variants.putIfAbsent(f[0], members.get(f[1])) == null, "one sealed FIT representative and source");
				}
			}
			final var practice = new TreeMap<String, AcademyInitialCurriculumFit072.RecipeEntry>();
			for (var entry : recipeBook.entrySet())
			{
				if (entry.getValue().stage() != Stage.FIT || !entry.getValue().executions().contains(Execution.POLICY_EPISODE)
					|| !members.containsKey(entry.getKey()) && !variants.containsKey(entry.getKey())) { continue; }
				final var issue = input.issued().get(AcademyObjectivePlan.decode(entry.getKey()).fixturePin());
				if (issue != null && issue.stage() == Stage.FIT && issue.plan().equals(input.plan()) && issue.scope().equals(fitScope))
				{ practice.put(entry.getKey(), entry.getValue()); }
			}
			final Map<String, String> assignments = new TreeMap<>();
			if (terminal)
			{
				for (var entry : candidates.entrySet())
				{
					// Follow the order of the frozen FIT panel, never order by measured reward.
					for (String source : entry.getValue())
					{
						if (practice.containsKey(source) && entry.getKey().equals(members.getOrDefault(source, variants.get(source))))
						{
							assignments.put(entry.getKey(), source);
							break;
						}
					}
				}
			}
			return new AcademyFamilyOutcome072(terminal ? roles : Map.of(), members, environment, input.trainer(), profile, practice, assignments, variants);
		}
	}

	/** Reapply the original fixed-sample rules to the actual matched arms, without using the verdict as a score. */
	private static List<String> verifyWinner(Input input, Unit unit, RolePolicy role, List<String> lines, Path recovery) throws IOException
	{
		final String[] domain = unit.contract().split("/", -1);
		require(domain.length == 3 && Set.of("PARTY", "SOLO").contains(domain[2]), "exact stock context");
		final var portfolio = AcademyStockRoleIntervention072.portfolio(domain[1], domain[2].equals("PARTY"));
		require(portfolio.contains(role), "selected intervention in the original portfolio");
		final var physical = new HashSet<String>();
		final var matched = new ArrayList<String>();
		boolean spare = false;
		final int size = AcademyStockRoleIntervention072.SAMPLE;
		for (Stage stage : Stage.values())
		{
			final var row = lines.get(stage.ordinal() + 2).split("\t", -1);
			final var proof = exact(input.root().resolve(row[5]), row[6], 128 * 1024);
			final var fit = new EnumMap<RolePolicy, List<Double>>(RolePolicy.class);
			for (var alternative : portfolio) { fit.put(alternative, new ArrayList<>()); }
			final List<Double> scores = fit.get(role);
			final boolean first = stage == Stage.FIT;
			final String columns = "driver\tfixture\tseed\tfirstPhysical\tsecondPhysical\tadmission\t"
				+ (first ? "nativeRoleObservations" : "rawNativeDelta\tprojectedChoiceNativeDelta");
			int start = proof.indexOf(columns);
			require(start > 0 && start == proof.lastIndexOf(columns), "one paired native sample");
			for (String record : proof.subList(start + 1, proof.size()))
			{
				final var f = record.split("\t", -1);
				require(f.length == (first ? 7 : 8), "original intervention record");
				if (!f[5].equals("MATCHED")) { continue; }
				final var issue = input.issued().get(f[1]);
				// The first issue survives compatible plans. The pinned replay above binds the current plan and evaluator.
				require(issue != null && issue.stage() == stage
					&& AcademyObjectivePlan.decode(f[0]).fixturePin().equals(f[1]), "matched native pair from this phase");
				if (first)
				{
					final String[] arms = f[6].split(",", -1);
					matched.add(f[0]);
					final var order = AcademyStockRoleIntervention072.issueOrder(portfolio, Long.parseLong(f[2]));
					require(arms.length == order.size(), "complete portfolio plus stock control");
					for (int i = 0; i < arms.length; i++)
					{
						final var arm = arms[i].split("=", -1);
						final var alternative = order.get(i);
						require(arm.length == 3 && arm[0].equals(alternative.name()) && arm[1].matches("[a-f0-9]{64}")
							&& (i >= 2 || arm[1].equals(f[i + 3])) && physical.add(arm[1]), "distinct native control and alternatives");
						final double value = Double.parseDouble(arm[2]);
						require(Double.isFinite(value) && (alternative != RolePolicy.STOCK || value == 0), "finite paired reward");
						if (alternative != RolePolicy.STOCK && fit.get(alternative).size() < size) { fit.get(alternative).add(value); }
					}
				}
				else
				{
					require(f[3].matches("[a-f0-9]{64}") && f[4].matches("[a-f0-9]{64}") && physical.add(f[3]) && physical.add(f[4])
						&& f[6].equals(f[7]) && Double.isFinite(Double.parseDouble(f[7])), "frozen positive orientation, independent arms");
					if (scores.size() < size) { scores.add(Double.parseDouble(f[7])); }
				}
			}
			require(row[4].equals(Integer.toString(scores.size())), "exact matched sample count");
			if (first)
			{
				require(AcademyStockRoleIntervention072.fit(fit).filter(c -> c.role() == role && c.direction() == 1).isPresent(),
					"same winning FIT intervention under the portfolio correction");
				spare = unusedFitPair(proof, lines.getFirst().split("\t", -1)[4], recovery);
			}
			else
			{
				final boolean blind = stage == Stage.BLIND;
				require(AcademyAdaptivePlanner.stockPolicyGuaranteed(blind, scores) || scores.size() == size
					&& (blind ? AcademyAdaptivePlanner.policyBlindAccepts(scores) : AcademyAdaptivePlanner.preference(scores) == 1d),
					"independent native policy gate");
			}
		}
		return spare ? List.copyOf(matched) : List.of();
	}

	static boolean unusedFitPair(List<String> proof, String unit, Path recovery) throws IOException
	{
		final String[] budget = field(proof, "sharedRecovery").split("\t", -1);
		require(budget.length == 4 && budget[0].equals("pairsAtCursor") && budget[2].equals("phaseLimit")
			&& budget[1].matches("0|[1-9][0-9]{0,4}") && budget[3].matches("0|[1-9][0-9]{0,4}"), "bounded FIT recovery ledger");
		int reserved = 0;
		try (var in = reader(recovery))
		{
			header(in, AcademyInitialCurriculum072.POLICY_RECOVERY_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				if (f[0].equals(unit) && f[1].equals("FIT") && f[2].equals("POLICY_EPISODE")) { reserved++; }
			}
		}
		final int consumed = Integer.parseInt(budget[1]);
		require(reserved == Integer.parseInt(budget[3]) && consumed <= reserved, "recovery belongs to the exact FIT unit");
		return consumed < reserved;
	}

	static AcademyFamilyOutcome072 complete(Path program, Path owner, String[] schedule, String[] terminal) throws IOException
	{
		final String selection = terminal[1];
		final var inventory = exact(program.resolve("family-panels-" + selection + ".tsv"), terminal[4], LIMIT);
		final String journal = digest(AcademyCampaign.plain(program.resolve(terminal[2] + ".outcomes.json")));
		require(!inventory.isEmpty() && inventory.getFirst().equals(String.join("\t", "ACADEMY_FAMILY_PANELS/1", selection,
			terminal[3], journal, NONE)), "the selected terminal, panel index and durable journal agree");
		try (var channel = FileChannel.open(AcademyCampaign.plain(owner.resolve("initial-fit.lock")), StandardOpenOption.WRITE,
			LinkOption.NOFOLLOW_LINKS); var lease = AcademyReleaseLineage.exclusive(channel))
		{
			final var review = new Review(owner, schedule);
			final var pages = new HashMap<Path, Set<String>>();
			for (String line : inventory.subList(1, inventory.size()))
			{
				final String[] f = line.split("\t", -1);
				require(f.length == 7 && f[0].matches("[a-f0-9]{64}") && f[4].matches("family-[a-f0-9]{32}")
					&& Set.of("BLIND", "INDEPENDENT").contains(f[5]) && f[6].matches("0|[1-9][0-9]{0,6}"), "bounded final sweep address");
				final Path page = AcademyCampaign.plain(owner.resolve(f[4]).resolve(f[5]).resolve("page-" + f[6]));
				if (!pages.containsKey(page)) { pages.put(page, finalPage(page, f[5], f[6], review.input, Integer.parseInt(schedule[10]))); }
				require(pages.get(page).contains(f[0] + "\t" + f[3]), "panel belongs to its terminal replay");
				review.accept(f[0], page.resolve(f[0] + ".tsv"), f[3], f[1] + "\t" + f[2]);
			}
			final var book = review.bind(true);
			final var out = new StringBuilder(String.join("\t", "ACADEMY_FAMILY_OUTCOMES/1", selection, terminal[4],
				schedule[1], review.input.index(), review.input.plan(), review.input.orders(), review.input.trainer(),
				digest(review.membership), review.profile, NONE)).append('\n');
			out.append("unit\tlastStage\tboundary\treplaySha256\tfit\tqualification\tblind\tisolatedRole\n");
			review.outcomes.forEach((id, row) -> out.append(id).append('\t').append(row).append('\n'));
			AcademyCourseStorage.seal(program.resolve("family-outcomes-" + selection + ".tsv"), out.toString(), LIMIT);
			return book;
		}
	}

	/** The scheduler closes each pass only after a full rotation with no new physical work. */
	private static Set<String> finalPage(Path page, String phase, String number, Input input, int limit) throws IOException
	{
		final String position = PhantomCombatTrainingCampaign.read(AcademyCampaign.plain(page.resolve("position.tsv")), 1024);
		final var row = position.stripTrailing().split("\t", -1);
		final boolean primitive = phase.equals("BLIND");
		require(row.length == 10 && row[0].equals("ACADEMY_INITIAL_SWEEP_PAGE/1") && row[1].equals(input.plan())
			&& row[2].equals(input.orders()) && row[3].equals(primitive ? "BLIND" : "INDEPENDENT_FAMILY_GATES")
			&& row[4].equals(number) && row[7].equals("0"), "last visit must be a zero-issue replay");
		final var rows = exact(page.resolve("summary.tsv"), row[9], 65536);
		require(rows.size() >= 5 && rows.getFirst().equals(String.join("\t", "ACADEMY_INITIAL_BATCH/2", input.plan(),
			input.index(), input.trainer(), NONE)), "the replay comes from the frozen evaluator");
		final var cursor = rows.getLast().split("\t", -1);
		require(cursor.length == 5 && cursor[0].equals("autoCursor") && cursor[1].equals(row[5]) && cursor[4].equals(input.orders())
			&& (!primitive || rows.get(rows.size() - 2).equals("primitivePhaseSweep\tBLIND\tEARLIER_PHASES_REPLAY_ONLY")),
			"final replay phase and order book");
		final int end = rows.size() - (primitive ? 3 : 2);
		final String[] totals = rows.get(end).split("\t", -1);
		// A live sweep still has an allowance when the last eligible job is exhausted.
		require(totals.length == 6 && totals[2].matches("[1-9][0-9]?") && row[8].matches("[1-9][0-9]{0,8}")
			&& Integer.parseInt(totals[2]) == Math.min(limit, Integer.parseInt(row[8])),
			"remaining allowance on a zero-issue live page");
		return batch(rows, end);
	}

	private static Set<String> batch(List<String> rows, int end) throws IOException
	{
		require(rows.get(1).equals("unit\twork\tfreshNativeWork\tresult\tresultSha256"), "frozen native columns");
		final Set<String> pairs = new HashSet<>();
		for (String line : rows.subList(2, end))
		{
			final String[] f = line.split("\t", -1);
			require(f.length == 5 && f[0].matches("[a-f0-9]{64}") && f[2].equals("0") && f[3].equals(f[0] + ".tsv") && pairs.add(f[0] + "\t" + f[4]),
				"each replayed family issued zero new attempts");
		}
		final String[] totals = rows.get(end).split("\t", -1);
		require(totals.length == 6 && totals[0].equals("totals") && totals[1].equals("0") && !pairs.isEmpty()
			&& pairs.size() <= AcademyInitialFamilyAgenda072.MAX_FAMILIES && totals[3].equals(Integer.toString(pairs.size())),
			"last sweep has no fresh work");
		return pairs;
	}

	private String family(String id) { return members.getOrDefault(id, representatives.get(id)); }

	private String route(AcademyObjectivePlan.Objective source, AcademyCampaign.Recipe recipe)
	{
		if (recipe.holdout() || !source.blindFixturePin().isEmpty()
			|| !source.matchesFixture(recipe) || !source.fixturePin().equals(AcademyCampaignPlan.Job.fixturePin(recipe))
			|| !AcademyNativeEpisode.stockPolicyContextSource(source) || AcademyNativeEpisode.equivalentStockRoleVariants(recipe))
		{ return ""; }
		final String unit = family(source.id());
		if (unit == null) { return ""; }
		final String context = AcademyNativeEpisode.stockPolicyContext(recipe.setup());
		final String contract = STOCK + context + "/" + (recipe.leftClasses().length == 1 ? "SOLO" : "PARTY");
		return !context.isEmpty() && unit.equals(PhantomCombatScenarioGenerator.digest("POLICY\n" + contract)) ? unit : "";
	}

	boolean acceptsRuntime(String runtime, String evaluator)
	{
		return environment.equals(runtime) && trainer.equals(evaluator) && profile.equals(AcademyInitialEvidence072.policyFitRuntimeProfile());
	}

	private RolePolicy choose(AcademyObjectivePlan.Objective source, AcademyCampaign.Recipe recipe, String runtime, String evaluator)
	{
		if (!acceptsRuntime(runtime, evaluator)) { return RolePolicy.STOCK; }
		final var role = roles.getOrDefault(route(source, recipe), RolePolicy.STOCK);
		return AcademyStockRoleIntervention072.portfolio(recipe).contains(role) ? role : RolePolicy.STOCK;
	}

	record Practice(RolePolicy role, AcademyCampaign.Result result, String refusal) { }

	/** Dispatch only a separately budgeted practice scene. Never substitute for a control, retained trial or qualification. */
	Practice practice(String id, Path game, Path geo, Path evaluator)
		throws Exception
	{
		final var entry = practiceInputs.get(id);
		require(entry != null && entry.stage() == Stage.FIT && entry.executions().contains(Execution.POLICY_EPISODE)
			&& Boolean.getBoolean("phantom.academy.standalone") && !Boolean.getBoolean("phantom.academy.live"), "isolated FIT practice only");
		final var source = AcademyObjectivePlan.decode(id);
		final var recipe = entry.originalRecipe();
		require(!route(source, recipe).isEmpty() && practiceDuration(recipe), "bounded member practice");
		final String runtime = String.join("\t", AcademyKnowledge.enginePin(), AcademyKnowledge.stockPin(game, true),
			AcademyOrdinaryGeometry.fingerprint(geo));
		final var active = PhantomSimCompatibility052.strictLoadedJar(AcademyCampaign.class);
		final var role = sameDispatcher(AcademyCampaign.plain(evaluator), active)
			? choose(source, recipe, runtime, digest(evaluator)) : RolePolicy.STOCK;
		final var idle = AcademyActors.idleBaseline();
		final var episode = AcademyNativeEpisode.runStockPolicyEpisode(recipe, source, role == RolePolicy.STOCK, role);
		AcademyActors.requireIdle(idle);
		StockCombatTrainingCapture.requireDatabaseFree();
		final var refusal = AcademyInitialCurriculumFit072.stockArmRefusal(role == RolePolicy.STOCK, episode.result(), episode.initial());
		return new Practice(role, episode.result(), refusal);
	}

	// The isolated family JAR includes QA probes deliberately excluded from a successor.
	// Both archives must contain the same actors, action selection, portfolio and scoring code.
	private static boolean sameDispatcher(Path family, Path active) throws IOException
	{
		try (var original = new JarFile(family.toFile()); var current = new JarFile(active.toFile()))
		{
			final var names = new HashSet<String>();
			for (var jar : List.of(original, current))
			{
				jar.stream().map(java.util.jar.JarEntry::getName).filter(name -> name.endsWith(".class")
					&& (name.contains("/phantoms/player/") || name.contains("/AcademyNativeEpisode")
						|| name.contains("/AcademyScenario066") || name.contains("/AcademyScenarioSpec")
						|| name.contains("/AcademyStockRole") || name.contains("/AcademyAdaptivePlanner")
						|| name.contains("/AcademyObjectivePlan") || name.contains("/AcademyTactics")
						|| name.contains("/AcademyCampaign$Recipe") || name.contains("/AcademyCampaign$Action")
						|| name.contains("/AcademyCampaign$Result") || name.contains("/AcademyInitialEvidence072"))).forEach(names::add);
			}
			if (!names.contains(AcademyActors.class.getName().replace('.', '/') + ".class")
				|| !names.contains(AcademyNativeEpisode.class.getName().replace('.', '/') + ".class")
				|| !names.contains(RolePolicy.class.getName().replace('.', '/') + ".class")) { return false; }
			for (String name : names)
			{
				final var a = original.getJarEntry(name);
				final var b = current.getJarEntry(name);
				if (a == null || b == null) { return false; }
				try (var left = original.getInputStream(a); var right = current.getInputStream(b))
				{
					final byte[] before = left.readAllBytes(), after = right.readAllBytes();
					if (!Arrays.equals(before, after) && !sameFamilyRewards(name, before, after)) { return false; }
				}
			}
			return true;
		}
	}

	/** Compare data only. No generated bytes are defined, loaded, or written to either archive. */
	private static boolean sameFamilyRewards(String name, byte[] before, byte[] after)
	{
		final String actor = AcademyActors.class.getName();
		if (!name.startsWith(actor.replace('.', '/') + "$") || !AcademyActors.transientInventoryRequested()) { return false; }
		final var codec = ClassFile.of().withOptions(ClassFile.ConstantPoolSharingOption.NEW_POOL);
		final var source = codec.parse(before);
		if (!name.equals(source.thisClass().asInternalName() + ".class")
			|| !source.superclass().orElseThrow().asInternalName().equals("org/l2jmobius/gameserver/model/actor/instance/Monster")) { return false; }
		// The historical engine lacks the inventory API. On this frozen family profile the added
		// return is unreachable. Derive the entire expected class from the original evaluator.
		final boolean[] inserted = { false };
		final var guard = ClassTransform.transformingMethodBodies(method -> method.methodName().equalsString("calculateRewards")
			&& method.methodType().equalsString("(Lorg/l2jmobius/gameserver/model/actor/Creature;)V"), (code, element) ->
		{
			if (!inserted[0])
			{
				final var resume = code.newLabel();
				code.invokestatic(ClassDesc.of(actor), "transientInventoryRequested", MethodTypeDesc.ofDescriptor("()Z"))
					.ifne(resume).return_().labelBinding(resume);
				inserted[0] = true;
			}
			code.with(element);
		});
		final byte[] expected = codec.transformClass(source, guard);
		// Apply the same constant-pool ordering to both inputs after constructing the reference.
		return inserted[0] && Arrays.equals(codec.transformClass(codec.parse(expected), ClassTransform.ACCEPT_ALL),
			codec.transformClass(codec.parse(after), ClassTransform.ACCEPT_ALL));
	}

	/** Read-only check of real, incomplete native batches. Cannot create a terminal or grant a role. */
	public static void main(String[] args) throws Exception
	{
		DatabaseFactory.disableForProcess();
		final boolean exercise = args.length > 0 && args[0].equals("--exercise-fit");
		final boolean check = args.length > 0 && args[0].equals("--review-application");
		require(args.length >= 6 && args.length % 2 == 0 && (args[0].equals("--review") || exercise || check)
			&& Boolean.getBoolean("phantom.academy.standalone") && !Boolean.getBoolean("phantom.academy.live"), "isolated reader only");
		final Path owner = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
		final var game = AcademyCampaign.plain(Path.of("."));
		final var plan = AcademyCampaign.plain(Path.of(args[2]));
		require(game.equals(owner.resolve("game")) && plan.startsWith(owner), "owned review paths");
		final var schedule = exact(plan, args[3], 4096).getFirst().split("\t", -1);
		require(schedule.length == 13 && schedule[0].equals("ACADEMY_RELEASE_FAMILY_EXECUTION/2")
			&& schedule[7].equals(owner.getFileName().toString()) && schedule[8].matches("[a-z][a-z0-9-]{0,39}")
			&& schedule[9].matches("[a-z][a-z0-9-]{0,39}"), "pinned family schedule");
		try (var channel = FileChannel.open(AcademyCampaign.plain(owner.resolve("initial-fit.lock")), StandardOpenOption.WRITE,
			LinkOption.NOFOLLOW_LINKS); var lease = AcademyReleaseLineage.exclusive(channel))
		{
			final var review = new Review(owner, schedule);
			for (int i = 4; i < args.length; i += 2)
			{
				final var directory = AcademyCampaign.plain(Path.of(args[i]));
				require(directory.startsWith(owner), "owned reader page");
				final var rows = exact(directory.resolve("summary.tsv"), args[i + 1], 65536);
				require(rows.size() >= 4 && rows.getFirst().equals(String.join("\t", "ACADEMY_INITIAL_BATCH/2", review.input.plan(),
					review.input.index(), review.input.trainer(), NONE)), "original evaluator page");
				int end = rows.size() - 1;
				if (rows.get(end).startsWith("autoCursor\t"))
				{
					require(rows.get(end--).endsWith("\t" + review.input.orders()), "same physical agenda");
					if (rows.get(end).endsWith("\tEARLIER_PHASES_REPLAY_ONLY")) { end--; }
				}
				require(rows.get(end).startsWith("totals\t0\t0\t"), "read-only batch with zero allowance");
				for (String pair : batch(rows, end))
				{
					final String id = pair.substring(0, 64);
					review.accept(id, directory.resolve(id + ".tsv"), pair.substring(65), null);
				}
			}
			require(review.outcomes.size() < review.units.size() && !review.roles.isEmpty(), "partial check with actual policies");
			try
			{
				review.bind(true);
				throw new IOException("incomplete book admitted");
			}
			catch (IOException expected)
			{
				if (!expected.getMessage().contains("no missing family")) { throw expected; }
			}
			final var book = review.bind(false);
			require(book.environment.equals(String.join("\t", AcademyKnowledge.enginePin(), AcademyKnowledge.stockPin(game, true),
				AcademyOrdinaryGeometry.fingerprint(owner.resolve("geo")))), "exact decision environment");
			if (exercise)
			{
				require(available(owner), "practice governor");
				System.setProperty("phantom.academy.root", owner.toString());
				AcademyActors.bootstrap(game, owner.resolve("geo"));
			}
			else { AcademyCampaign.loadCatalogueStock(game, true); }
			final var recipes = AcademyInitialCurriculumFit072.readRecipeBook(review.recipes);
			final Set<String> seen = new HashSet<>();
			int checked = 0, longest = 0;
			String example = null;
			for (var entry : new TreeMap<>(recipes).entrySet())
			{
				final String id = entry.getKey();
				if (entry.getValue().stage() != Stage.FIT || !entry.getValue().executions().contains(Execution.POLICY_EPISODE)
					|| book.family(id) == null) { continue; }
				final var source = AcademyObjectivePlan.decode(id);
				final var recipe = entry.getValue().originalRecipe();
				require(book.choose(source, recipe, book.environment, book.trainer) == RolePolicy.STOCK, "no role from partial evidence");
				require(book.family(id).equals(book.route(source, recipe)) && practiceDuration(recipe), "exact stock family and runtime fixture");
				longest = Math.max(longest, recipe.durationSeconds());
				// Exercise a previously issued party input. Do not expose a new condition or an independent control.
				if (example == null && recipe.leftClasses().length >= 2 && book.practiceInputs.containsKey(id))
				{ example = id; }
				seen.add(book.family(id));
				checked++;
			}
			require(seen.equals(review.roles.keySet()), "all reviewed role families have actual FIT inputs");
			if (check) { book.checkApplication(owner, review); }
			if (exercise)
			{
				require(example != null && available(owner), "one eligible stock party practice");
				final Path original = owner.resolve("build/AcademyStockRoleInterventionTrainer.jar");
				require(digest(AcademyCampaign.plain(original)).equals(book.trainer)
					&& sameDispatcher(original, PhantomSimCompatibility052.strictLoadedJar(AcademyCampaign.class)), "pinned reference policy implementation");
				final var dispatch = book.practice(example, game, owner.resolve("geo"), original);
				final var result = dispatch.result();
				require(dispatch.role() == RolePolicy.STOCK && dispatch.refusal().isEmpty(), "native practice " + dispatch.refusal());
				System.out.printf("ACADEMY_ROLE_PRACTICE fixture=%s role=STOCK result=%s actions=%d left=%.0f candidate=%.0f elapsedMs=%d credit=NONE%n",
					AcademyObjectivePlan.decode(example).fixturePin(), result.outcome(), result.actions().size(),
					result.metrics().getOrDefault("leftDispatches", 0d), result.metrics().getOrDefault("initialPolicyCandidateDispatches", 0d),
					result.elapsedMillis());
				require(!result.actions().isEmpty(), "real stock fallback dispatch");
			}
			StockCombatTrainingCapture.requireDatabaseFree();
			System.out.printf("ACADEMY_ROLE_REVIEW units=%d/%d phases=%d roles=%d members=%d fitFallback=%d maxSeconds=%d incompleteRejected=true credit=NONE%n",
				review.outcomes.size(), review.units.size(), review.phases.size(), seen.size(), book.members.size(), checked, longest);
		}
		finally { ThreadPool.shutdown(); }
	}

	private void checkApplication(Path owner, Review review) throws IOException
	{
		require(applications.isEmpty() && roles.isEmpty(), "incomplete bank cannot arm the consumer");
		final Path original = AcademyCampaign.plain(owner.resolve("build/AcademyStockRoleInterventionTrainer.jar"));
		final Path active = PhantomSimCompatibility052.strictLoadedJar(AcademyCampaign.class);
		require(digest(original).equals(trainer) && sameDispatcher(original, active), "the frozen family dispatcher must be usable");
		final String inventory = System.getProperty("phantom.academy.transientInventory");
		require(inventory != null && AcademyActors.transientInventoryRequested(), "private inventory profile");
		try
		{
			System.clearProperty("phantom.academy.transientInventory");
			require(!sameDispatcher(original, active), "historical inventory profile cannot transfer the guarded callback");
		}
		finally { System.setProperty("phantom.academy.transientInventory", inventory); }
		require(!sameDispatcher(active, original), "the new protection cannot be removed");
		System.out.println("ACADEMY_FAMILY_DISPATCH_PROFILE_OK inventory=true unguardedRejected=true reversedRejected=true");
		final Path scratch = AcademyFactorizedPlan.ownedRun(Path.of(System.getProperty("java.io.tmpdir")));
		require(!scratch.equals(owner) && scratch.getParent().equals(owner.getParent()), "separate owned recovery check");
		final Path audit = Files.createTempDirectory(scratch, "role-replay-");
		for (String unit : review.roles.keySet())
		{
			final int pairs = AcademyStockRoleIntervention072.SAMPLE;
			final String last = "sharedRecovery\tpairsAtCursor\t" + (pairs - 1) + "\tphaseLimit\t" + pairs;
			final String spent = "sharedRecovery\tpairsAtCursor\t" + pairs + "\tphaseLimit\t" + pairs;
			require(unusedFitPair(List.of(last), unit, review.recovery) && !unusedFitPair(List.of(spent), unit, review.recovery),
				"no delivery after the last FIT reserve");
		}
		int blocks = 0, variants = 0, actions = 0;
		for (var item : new TreeMap<>(practiceInputs).entrySet())
		{
			final String unit = family(item.getKey());
			final var matched = AcademyInitialCurriculumFit072.recordedRoleFit(owner, review.orders, review.input.index(), review.fitScope,
				unit, item.getKey(), item.getValue());
			if (matched.isEmpty()) { continue; }
			blocks++;
			final String fixture = AcademyObjectivePlan.decode(item.getKey()).fixturePin();
			for (var entry : new TreeMap<>(matched).entrySet())
			{
				final String key = String.join("\t", "REPLAYED_FIT_ONLY", review.input.plan(), unit, entry.getKey().name(), fixture);
				final var slot = new AcademyFamilyDispatch072.Slot(audit, key);
				require(slot.recover() == null, "empty exercise journal");
				slot.claim();
				final var afterClaim = new AcademyFamilyDispatch072.Slot(audit, key);
				require(afterClaim.recover().equals("UNKNOWN"), "interruption cannot certify or reissue");
				boolean refused = false;
				try { afterClaim.claim(); }
				catch (IOException e) { refused = e.getMessage().contains("one FIT application"); }
				require(refused, "second dispatch refused");
				final boolean variant = entry.getKey() != RolePolicy.STOCK;
				final String state = slot.finish(variant, variant ? "-" : "STOCK_GUARD", entry.getValue());
				require(state.equals(variant ? "APPLIED" : "FALLBACK") && state.equals(new AcademyFamilyDispatch072.Slot(audit, key).recover()),
					"observed FIT dispatch survives a new reader");
				if (variant) { variants++; }
				actions += entry.getValue().actions().size();
			}
		}
		require(blocks > 0 && variants > 0 && actions > 0, "real observed intervention and control");
		System.out.printf("ACADEMY_REPLAYED_FIT_ONLY blocks=%d variants=%d actions=%d exhaustedRejected=%d duplicateRejected=true qualified=0 issued=0 credit=NONE%n",
			blocks, variants, actions, review.roles.size());
	}

	private static boolean practiceDuration(AcademyCampaign.Recipe recipe)
	{
		// Preserve the original, sealed duration of a policy input, including long party and raid scenes.
		return recipe.durationSeconds() > 0 && recipe.durationSeconds() <= 600;
	}

	private static boolean available(Path owner) throws IOException { return pauseReason(owner).isEmpty(); }

	static String pauseReason(Path owner) throws IOException
	{
		if (!Files.notExists(owner.resolve("STOP"), LinkOption.NOFOLLOW_LINKS)) { return "PAUSED_STOP"; }
		final int slots = AcademyCampaign.availableSlots(1, Math.ceilDiv(Runtime.getRuntime().maxMemory(), 1024L * 1024L), true, true);
		if (slots < 1) { return slots == -2 ? "PAUSED_MEMORY" : "PAUSED_RESOURCES"; }
		return Files.getFileStore(owner).getUsableSpace() < 20L * 1024 * 1024 * 1024 + 2L * AcademyCampaign.RESULT_LIMIT
			? "PAUSED_STORAGE" : "";
	}
}
