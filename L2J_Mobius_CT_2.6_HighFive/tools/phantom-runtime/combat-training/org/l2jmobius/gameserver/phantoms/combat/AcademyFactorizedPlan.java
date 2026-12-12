package org.l2jmobius.gameserver.phantoms.combat;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.zip.GZIPOutputStream;

import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.data.xml.SkillTreeData;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.AcademyKnowledge.Product;
import org.l2jmobius.gameserver.phantoms.combat.AcademyMechanics.Binding;
import org.l2jmobius.gameserver.phantoms.combat.AcademyMechanisticModel.DurationScope;
import org.l2jmobius.gameserver.phantoms.combat.AcademyMechanisticModel.Rule;
import org.l2jmobius.gameserver.phantoms.combat.AcademyProgram070.PlanBaseline;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

import static java.nio.file.StandardOpenOption.CREATE_NEW;
import static java.nio.file.StandardOpenOption.WRITE;

/** Compile the sealed source curriculum without running scenes or opening any BLIND evidence. */
public final class AcademyFactorizedPlan
{
	static final String TASK = "PHANTOM-ACADEMY-FACTORIZED-COMBAT-MODEL-072";
	static final String SCHEMA = "ACADEMY_FACTORIZED_PLAN/23";
	static final String OPENING_SCHEMA = "ACADEMY_FACTORIZED_PLAN/24";
	private static final int BASELINE_JOBS_PER_HOUR = 206, UTILIZATION_PERCENT = 80;

	enum NativeWork
	{
		DISCOVER_AND_QUALIFY(null),
		CHOICE(Product.CHOICE),
		EFFECT(Product.EFFECT),
		GROUP(Product.GROUP),
		SEQUENCE(Product.SEQUENCE);

		private final int stageJobs;

		NativeWork(Product product) { stageJobs = product == null ? 0 : AcademyAdaptivePlanner.eligibleJobsPerStage(product); }

		long successfulCycle(long units) { return units * (long) stageJobs * 3; }
	}

	private record Rank(Skill skill, List<Binding> bindings, List<Rule> rules, String shape, String targetRule, boolean reflectionFixture) { }
	private record PvpLayout(int discoveries, int comparisons)
	{
		PvpLayout include(NativeWork work)
		{
			return switch (work)
			{
				case DISCOVER_AND_QUALIFY -> new PvpLayout(discoveries + 1, comparisons);
				case CHOICE, GROUP, SEQUENCE -> new PvpLayout(discoveries, comparisons + 1);
				case EFFECT -> this;
			};
		}
	}
	private record Diagnostic(String driver, String fixture, int level, int rank, int distance) { }
	private static final Comparator<Diagnostic> BOUNDARY = Comparator.comparingInt(Diagnostic::level)
		.thenComparingInt(Diagnostic::rank).thenComparingInt(Diagnostic::distance).thenComparing(Diagnostic::driver);

	private record Family(String key, NativeWork nativeWork, int drivers, Diagnostic lower, Diagnostic upper)
	{
		Family add(Diagnostic next)
		{
			if (BOUNDARY.compare(next, lower) < 0)
			{
				final Diagnostic contrast = upper != null && !upper.fixture().equals(next.fixture()) ? upper
					: lower.fixture().equals(next.fixture()) ? null : lower;
				return new Family(key, nativeWork, drivers + 1, next, contrast);
			}
			if (!next.fixture().equals(lower.fixture()) && (upper == null || BOUNDARY.compare(next, upper) > 0))
			{ return new Family(key, nativeWork, drivers + 1, lower, next); }
			return new Family(key, nativeWork, drivers + 1, lower, upper);
		}

		int diagnosticUnits() { return upper == null ? 1 : 2; }
	}

	public static void main(String[] args) throws Exception
	{
		final boolean withControls = args.length >= 6 && args[args.length - 1].equals("--pvp-shared-controls");
		final int length = args.length - (withControls ? 1 : 0);
		final boolean withOpening = length >= 7 && args[length - 2].equals("--opening-projections");
		final int baseLength = length - (withOpening ? 2 : 0);
		final boolean planPassives = baseLength == 6 && args[5].equals("--plan-passives");
		final boolean ordinaryGeometry = baseLength == 7 && List.of("--ordinary-geometry", "--passive-geometry").contains(args[5]);
		if ((baseLength != 5 && !planPassives && !ordinaryGeometry) || !Boolean.getBoolean("phantom.academy.standalone"))
		{ throw new IllegalArgumentException("Usage: AcademyFactorizedPlan <programme> <owned run> <output name> <engine SHA> <stock SHA>"
			+ " [--plan-passives | --ordinary-geometry <geo SHA>] [--opening-projections <opening-inputs SHA>] [--pvp-shared-controls]"); }
		final long started = System.nanoTime();
		final Path programme = AcademyCampaign.plain(Path.of(args[0]));
		final Path owner = ownedRun(Path.of(args[1]));
		final Path stock = AcademyCampaign.plain(Path.of("."));
		if (!stock.startsWith(owner) || stock.equals(owner) || !args[2].matches("[a-z0-9-]{1,32}"))
		{ throw new IOException("ACADEMY_072_ISOLATION"); }
		final String enginePin = AcademyKnowledge.enginePin(), stockPin = AcademyKnowledge.stockPin(stock, true);
		if (!enginePin.equals(args[3]) || !stockPin.equals(args[4])) { throw new IOException("ACADEMY_072_INPUT_PINS"); }
		final var opening = withOpening ? AcademyOpeningWork.readInputs(owner, args[length - 1], enginePin, stockPin,
			PhantomSimCompatibility052.fileFingerprint(AcademyCampaign.plain(programme.resolve("index.tsv")))) : null;
		final AcademyOrdinaryGeometry geometry;
		if (ordinaryGeometry)
		{
			final Path geo = AcademyCampaign.plain(owner.resolve("geo"));
			if (!AcademyOrdinaryGeometry.fingerprint(geo).equals(args[6])) { throw new IOException("ACADEMY_072_GEOMETRY_PIN"); }
			System.setProperty("phantom.academy.root", owner.toString());
			AcademyActors.bootstrap(stock, geo);
			geometry = new AcademyOrdinaryGeometry(args[6]);
		}
		else
		{
			AcademyCampaign.loadCatalogueStock(stock, true);
			geometry = null;
		}
		final Path output = Files.createDirectory(owner.resolve(args[2]));
		compile(programme, output, enginePin, stockPin, planPassives, geometry, opening, withControls);
		System.out.printf("ACADEMY_072_PLAN wallMillis=%d%n", (System.nanoTime() - started) / 1_000_000);
		// The dedicated stock loader owns fixture executors for the life of this CLI process.
		System.exit(0);
	}

	static Path ownedRun(Path candidate) throws IOException
	{
		final Path root = AcademyCampaign.plain(candidate);
		if (root.getParent() == null || !root.getParent().endsWith(Path.of("Codex", "PhantomWorld", TASK)))
		{ throw new IOException("ACADEMY_072_OWNER_PATH"); }
		for (Path path = root; path != null; path = path.getParent())
		{
			if (Files.exists(path.resolve(".git"), java.nio.file.LinkOption.NOFOLLOW_LINKS)) { throw new IOException("ACADEMY_072_IN_CHECKOUT"); }
		}
		final Path marker = AcademyCampaign.plain(root.resolve(".codex-owned.json"));
		final String content = PhantomCombatTrainingCampaign.read(marker, 4096);
		final var fields = Map.of("project", "PhantomWorld", "task", TASK, "run", root.getFileName().toString(),
			"absolute_root", root.toString().replace("\\", "\\\\"));
		for (var field : fields.entrySet())
		{
			final String pattern = "\"" + field.getKey() + "\"\\s*:\\s*\"" + java.util.regex.Pattern.quote(field.getValue()) + "\"";
			if (!java.util.regex.Pattern.compile(pattern).matcher(content).find()) { throw new IOException("ACADEMY_072_OWNER_MARKER"); }
		}
		return root;
	}

	private static void compile(Path programme, Path output, String engine, String stock, boolean planPassives,
		AcademyOrdinaryGeometry geometry, AcademyOpeningWork opening, boolean withControls) throws IOException
	{
		final Map<String, Rank> ranks = new TreeMap<>();
		final var rules = new EnumMap<Rule, Integer>(Rule.class);
		final Map<String, Integer> targetRuleRanks = new TreeMap<>();
		for (Skill skill : SkillData.getInstance().getLoadedDefinitions())
		{
			final var bindings = AcademyMechanics.bindings(skill);
			final var candidates = AcademyMechanisticModel.candidates(skill, bindings);
			final String targets = AcademyTargetModel.handler(skill);
			ranks.put(key(skill.getId(), skill.getLevel()), new Rank(skill, bindings, candidates, shape(skill, bindings), targets,
				AcademyNpcScenario068.supportsReflect(skill)));
			for (Rule rule : candidates) { rules.merge(rule, 1, Integer::sum); }
			if (!targets.isEmpty()) { targetRuleRanks.merge(targets, 1, Integer::sum); }
		}
		final Map<String, Family> frontier = new TreeMap<>();
		final var groups = new EnumMap<NativeWork, Integer>(NativeWork.class);
		final var holdouts = new TreeMap<String, String>();
		final var holdoutWork = new TreeMap<String, NativeWork>();
		final var unique = new HashSet<String>();
		final var professions = new TreeSet<Integer>();
		final var pairs = new HashSet<Integer>();
		final var referenced = new HashSet<String>();
		final var referencesPerRule = new EnumMap<Rule, Integer>(Rule.class);
		final Map<String, Integer> basicWork = new TreeMap<>();
		final Map<String, Integer> reflectionWork = new TreeMap<>();
		final Map<String, Integer> passiveWork = new TreeMap<>();
		final Map<String, Integer> passiveResults = new TreeMap<>();
		final long[] passiveNanos = { 0 };
		final Map<String, Integer> targetRuleDrivers = new TreeMap<>();
		final Map<String, Integer> soulRuleDrivers = new TreeMap<>();
		final var castWorkCounts = new EnumMap<Rule, Integer>(Rule.class);
		final Map<String, Integer> slotWorkCounts = new TreeMap<>();
		final var tacticWork = new EnumMap<AcademyTacticalProjection.Scope, Integer>(AcademyTacticalProjection.Scope.class);
		final var pressureFamilies = new TreeMap<String, Family>();
		final var pvpWork = new TreeMap<String, PvpLayout>();
		final var controls = withControls ? new AcademyPvpSharedControls.Builder() : null;
		final var pvpDecisions = new AcademyPvpDecisionPlan.Builder(controls);
		final var durationWork = new EnumMap<DurationScope, Integer>(DurationScope.class);
		final boolean defaultReuse = AcademyStockDebit071.defaultClassReuse();
		final PlanBaseline baseline;
		try (var drivers = compressed(output.resolve("drivers.tsv.gz"));
			var attacks = compressed(output.resolve("basic-work.tsv.gz"));
			var reflection = compressed(output.resolve("reflection-work.tsv.gz"));
			var passives = compressed(output.resolve("passive-work.tsv.gz"));
			var souls = compressed(output.resolve("soul-work.tsv.gz"));
			var cast = compressed(output.resolve("cast-work.tsv.gz"));
			var slots = compressed(output.resolve("abnormal-work.tsv.gz"));
			var durations = compressed(output.resolve("duration-work.tsv.gz"));
			var tactics = compressed(output.resolve("tactics-work.tsv.gz")))
		{
			row(drivers, "driver", "fixture", "levelMin", "levelMax", "distance", "source", "firstRank", "secondRank",
				"definitionObligation", "contextObligation", "candidateRules", "nativeObligation", "diagnosticFamily", "geometryWitness");
			row(attacks, "driver", "primaryFixture", "domain", "party", "route", "weaponFamily", "encounter", "gear",
				"mechanisticObligation", "poolTransition", "nativeResidual", "projectileRule", "projectileAdmission",
				"firstImpactRule", "firstImpactConditions", "randomOutcomeQualification", "fixedSwingRule", "fixedSwingConditions");
			row(reflection, "driver", "primaryFixture", "rank", "weaponFamily", "encounter", "stockRule", "guard", "nativeResidual");
			row(passives, "driver", "primaryFixture", "rank", "playerClass", "level", "gear", "stockRule", "modelUnits",
				"modelResult", "equipmentFingerprint", "weaponId", "statPairs", "remaining", "geometryWitness",
				"nightResult", "nightEquipmentFingerprint", "nightWeaponId", "nightStatPairs");
			row(souls, "driver", "primaryFixture", "rank", "rankLimit", "rule", "nativeWitness", "otherObligations");
			row(cast, "driver", "primaryFixture", "rank", "rule", "parameter", "value", "nativeWitness", "otherObligations");
			row(slots, "driver", "primaryFixture", "rank", "rule", "abnormalType", "abnormalLevel", "requiredState", "otherObligations");
			row(durations, "driver", "primaryFixture", "rank", "rule", "durationScope", "xmlSeconds",
				"fixtureRoute", "calculation", "residual", "qualification");
			row(tactics, "driver", "primaryFixture", "independentBlindFixture", "firstRank", "secondRank", "product",
				"projectionScope", "fitJobs", "qualJobs", "blindJobs", "qualification", "rosterReactionFamily");
			final Predicate<AcademyObjectivePlan.Objective> modelFixture = o -> AcademyBasicAttackModel.directDriver(o)
				|| AcademyPvpDecisionPlan.source(o) || durationDriver(o, ranks) || reflectionDriver(o, ranks) || passiveDriver(o, ranks);
			baseline = AcademyProgram070.visitDriverRecipes(programme, o -> modelFixture.test(o)
				|| geometry != null && AcademyOrdinaryGeometry.candidate(o), (objective, fixture) ->
			{
				final var recipe = geometry == null || modelFixture.test(objective) ? fixture : null;
				if (opening != null) { opening.bind(objective, recipe); }
				pvpDecisions.include(objective, recipe);
				final String id = objective.id();
				final var source = AcademySemantic071.obligation(id);
				if (!unique.add(id)) { throw new IOException("ACADEMY_072_DUPLICATE_DRIVER"); }
				for (int profession : objective.professions())
				{
					professions.add(profession);
					for (int level = objective.level(); level <= objective.lastLevel(); level++) { pairs.add(profession * 100 + level); }
				}
				final String first = key(objective.first(), objective.firstRank());
				final String second = key(objective.second(), objective.secondRank());
				final Rank a = ranks.get(first), b = ranks.get(second);
				final var possible = EnumSet.noneOf(Rule.class);
				if (a != null) { referenced.add(first); possible.addAll(a.rules()); }
				if (b != null) { referenced.add(second); possible.addAll(b.rules()); }
				for (Rule rule : possible) { referencesPerRule.merge(rule, 1, Integer::sum); }
				if (source.holdout().isEmpty())
				{
					if (a != null && !a.targetRule().isEmpty()) { targetRuleDrivers.merge(a.targetRule(), 1, Integer::sum); }
					if (b != null && !b.targetRule().isEmpty() && (a == null || !a.targetRule().equals(b.targetRule())))
					{ targetRuleDrivers.merge(b.targetRule(), 1, Integer::sum); }
				}

				final String sourceKind = objective.itemId() > 0 ? "ITEM" : !objective.linkedSource().isEmpty() ? "LINKED"
					: objective.first() > 0 ? "ACTION" : "BASIC_OR_SCENE";
				final String context = objective.domain() + "/" + objective.leftSize() + "x" + objective.rightSize()
					+ "/" + (objective.support() ? "SUPPORT" : "OFFENSE");
				final NativeWork nativeWork = objective.component() ? NativeWork.DISCOVER_AND_QUALIFY : NativeWork.valueOf(source.requirement());
				final String need = "NATIVE_" + nativeWork;
				final String geometryWitness = geometry == null || !source.holdout().isEmpty() ? "-" : geometry.inspect(fixture, objective, nativeWork);
				if (a != null && a.rules().contains(Rule.PASSIVE_STATS) && passiveFixture(objective, recipe))
				{
					final int profession = recipe.leftClasses()[0];
					final var learn = SkillTreeData.getInstance().getCompleteClassSkillTree(PlayerClass.getPlayerClass(profession))
						.get(SkillData.getSkillHashCode(objective.first(), objective.firstRank()));
					if (learn != null && learn.getGetLevel() <= recipe.level() && !learn.isLearnedByFS())
					{
						final var gear = recipe.setup().left().getFirst().gear();
						final String preparation = gear == null ? "STOCK_PRESET" : "EXACT_GEAR";
						passiveWork.merge(preparation, 1, Integer::sum);
						final long started = System.nanoTime();
						if (planPassives)
						{
							passiveResults.merge("MODEL_PENDING", 1, Integer::sum);
							row(passives, id, source.recipe(), first, profession, recipe.level(), preparation, Rule.PASSIVE_STATS, 2,
								"MODEL_PENDING", "-", 0, "-", "MODEL_PREPARATION_AND_INDEPENDENT_POST_SPAWN_STATE_PARITY", geometryWitness,
								"MODEL_PENDING", "-", 0, "-");
						}
						else
						{
							final var result = AcademyPassiveStats.onFixture(objective, recipe, a.skill());
							final var night = AcademyPassiveStats.onFixture(objective, recipe, a.skill(), true);
							passiveNanos[0] += System.nanoTime() - started;
							passiveResults.merge(result.disposition().equals(night.disposition()) ? result.disposition() : "PARTIAL_LIGHTING", 1, Integer::sum);
							row(passives, id, source.recipe(), first, profession, recipe.level(), preparation, Rule.PASSIVE_STATS, 2,
								result.disposition(), result.equipment(), result.weapon(), result.values(),
								result.contrast() == null || night.contrast() == null ? "NATIVE_PREPARATION_OR_ACQUISITION" : "INDEPENDENT_POST_SPAWN_STATE_PARITY",
								geometryWitness, night.disposition(), night.equipment(), night.weapon(), night.values());
						}
					}
				}
				if (source.holdout().isEmpty() && recipe != null && recipe.setup() != null && recipe.setup().npcCast() != null
					&& recipe.setup().npcCast().reflectWeapon() != null)
				{
					final var weapon = recipe.setup().npcCast().reflectWeapon();
					final boolean model = AcademyMechanisticModel.supportsBasicReflection();
					final String rule = model ? Rule.BASIC_REFLECTION.name() : "NATIVE_ONLY";
					reflectionWork.merge(weapon.name(), 1, Integer::sum);
					if (model) { referencesPerRule.merge(Rule.BASIC_REFLECTION, 1, Integer::sum); }
					row(reflection, id, source.recipe(), first, weapon, recipe.setup().encounter(), rule,
						weapon.isRanged() ? "ADMITTED_RANGED_STRIKE" : "LANDED_RAW_DAMAGE_MAX_HP_LIVE_REFLECT_PERCENT_AND_RAID_LEVEL",
						"ADMISSION_EFFECT_INSTALLATION_HIT_AND_POST_SUBMISSION_POOL_WRITES");
				}
				if (objective.domain() == 'p')
				{
					final String layout = objective.leftSize() + "x" + objective.rightSize();
					pvpWork.compute(layout, (key, counts) -> (counts == null ? new PvpLayout(0, 0) : counts).include(nativeWork));
				}
				if (source.holdout().isEmpty() && objective.component() && objective.single() && sourceKind.equals("ACTION") && a != null)
				{
					if (a.rules().contains(Rule.STATUS_DURATION))
					{
						final var scope = AcademyMechanisticModel.durationScope(a.skill());
						final boolean ordinary = ordinaryDurationFixture(objective, recipe);
						durationWork.merge(ordinary ? scope : DurationScope.UNSUPPORTED, 1, Integer::sum);
						row(durations, id, source.recipe(), first, Rule.STATUS_DURATION, scope, a.skill().getAbnormalTime(),
							ordinary ? "ORDINARY_OWNER_CAST" : "UNRESOLVED_ROUTE",
							ordinary ? "STOCK_ON_ORDINARY_APPLIED_RECIPIENT" : "NATIVE_ROUTE",
							"ADMISSION_INSTALLATION_INTERRUPTION_AND_EXPIRY", "NO_EVIDENCE_CREDIT");
					}
					if (a.rules().contains(Rule.ABNORMAL_SLOT))
					{
						final String slot = a.skill().getAbnormalType().name();
						slotWorkCounts.merge(slot, 1, Integer::sum);
						row(slots, id, source.recipe(), first, Rule.ABNORMAL_SLOT, slot, a.skill().getAbnormalLevel(),
							"ADMITTED_RECIPIENT_WITH_CURRENT_SLOT", need);
					}
					if (a.rules().contains(Rule.SOUL_DEPLETION))
					{
						soulRuleDrivers.merge(first, 1, Integer::sum);
						row(souls, id, source.recipe(), first, a.skill().getMaxSoulConsumeCount(), Rule.SOUL_DEPLETION,
							"FIRST_ADMITTED_OWNER_FIT_BLOCK", need);
					}
					if (a.rules().contains(Rule.OWNER_ITEM_DEBIT))
					{
						castWorkCounts.merge(Rule.OWNER_ITEM_DEBIT, 1, Integer::sum);
						row(cast, id, source.recipe(), first, Rule.OWNER_ITEM_DEBIT, a.skill().getItemConsumeId(), a.skill().getItemConsumeCount(),
							"FIRST_ADMITTED_OWNER_ITEM_TRACE", need);
					}
					if (a.rules().contains(Rule.OWNER_CAST_MP))
					{
						castWorkCounts.merge(Rule.OWNER_CAST_MP, 1, Integer::sum);
						row(cast, id, source.recipe(), first, Rule.OWNER_CAST_MP, "STATE_DERIVED_PHASE_COSTS", "-",
							"FIRST_ADMITTED_OWNER_IMPACT_AND_MATCHED_MP_WRITES", need);
					}
					if (a.rules().contains(Rule.CAST_SCHEDULE))
					{
						castWorkCounts.merge(Rule.CAST_SCHEDULE, 1, Integer::sum);
						final var fixed = AcademyCastTiming072.fixed(a.skill());
						row(cast, id, source.recipe(), first, Rule.CAST_SCHEDULE,
							!AcademyCastTiming072.available() ? "NATIVE_ONLY" : fixed.isPresent() ? "FIXED_REQUESTED_MS" : "CASTER_SNAPSHOT",
							fixed.isPresent() ? Integer.toString(fixed.getAsInt()) : "-", "NATIVE_ADMISSION_IMPACT_AND_WALL_RESIDUAL", need);
					}
					if (defaultReuse && a.rules().contains(Rule.OWNER_FIXED_REUSE))
					{
						castWorkCounts.merge(Rule.OWNER_FIXED_REUSE, 1, Integer::sum);
						row(cast, id, source.recipe(), first, Rule.OWNER_FIXED_REUSE, "MILLISECONDS", AcademyStockDebit071.fixedReuse(a.skill()),
							"FIRST_ADMITTED_OWNER_CLOCK_TRACE", need);
					}
				}
				final String mechanics = (a == null ? "NO_BINDING" : a.shape())
					+ (first.equals(second) ? "" : "+" + (b == null ? "NO_BINDING" : b.shape()));
				final String family = context + "/" + sourceKind + "/" + need + "/" + mechanics;
				if (AcademyTacticalProjection.paired(objective))
				{
					final var scope = AcademyTacticalProjection.scope(objective);
					tacticWork.merge(scope, 1, Integer::sum);
					final boolean pressure = AcademyTacticalProjection.rosterReaction(objective);
					if (pressure)
					{
						final var diagnostic = new Diagnostic(id, source.recipe(), objective.level(), objective.firstRank(), objective.distance());
						pressureFamilies.compute(family, (key, existing) -> existing == null
							? new Family(key, nativeWork, 1, diagnostic, null) : existing.add(diagnostic));
					}
					row(tactics, id, source.recipe(), source.holdout().isEmpty() ? "-" : source.holdout(), first, second,
						objective.product(), scope, nativeWork.stageJobs, nativeWork.stageJobs, nativeWork.stageJobs,
						"REQUIRES_NATIVE_COMPARISON", pressure ? family : "-");
				}
				if (AcademyBasicAttackModel.directDriver(objective))
				{
					final var work = AcademyBasicAttackModel.plan(objective, recipe);
					basicWork.merge(work.scope() + "/" + work.route() + "/" + objective.domain(), 1, Integer::sum);
					final boolean firstImpact = work.scope() == AcademyBasicAttackModel.Scope.LAUNCH_MODEL;
					final String transition = firstImpact ? Rule.DAMAGE_POOLS.name() : "NATIVE_ONLY";
					final boolean projectile = firstImpact
						&& work.route() == AcademyBasicAttackModel.Route.RANGED && work.family() == objective.weaponFamily();
					final boolean fixedSwing = firstImpact && work.route() == AcademyBasicAttackModel.Route.DUAL;
					if (projectile) { referencesPerRule.merge(Rule.OWNER_PROJECTILE_DEBIT, 1, Integer::sum); }
					if (firstImpact) { referencesPerRule.merge(Rule.BASIC_FIRST_IMPACT, 1, Integer::sum); }
					if (fixedSwing) { referencesPerRule.merge(Rule.BASIC_FIXED_SWING, 1, Integer::sum); }
					row(attacks, id, source.recipe(), objective.domain(), objective.leftSize() + "x" + objective.rightSize(),
						work.route(), work.family() == null ? "-" : work.family(), work.encounter(), work.equipment(), work.scope(), transition, need,
						projectile ? Rule.OWNER_PROJECTILE_DEBIT.name() : "-", projectile ? "ONE_ADMITTED_OWNER_DEBIT" : "-",
						firstImpact ? Rule.BASIC_FIRST_IMPACT.name() : "-",
						firstImpact ? "ADMITTED_LAUNCH_FIXED_POOLS_NO_REDIRECT_FIRST_PART" : "-", "NATIVE_FIT_QUAL_BLIND",
						fixedSwing ? Rule.BASIC_FIXED_SWING.name() : "-",
						fixedSwing ? "ADMITTED_TWO_PARTS_FIXED_POOLS_NO_INTERVENING_EFFECTS" : "-");
				}
				groups.merge(nativeWork, 1, Integer::sum);
				if (!source.holdout().isEmpty())
				{
					holdouts.put(id, source.holdout());
					holdoutWork.put(id, nativeWork);
				}
				else
				{
					final var diagnostic = new Diagnostic(id, source.recipe(), objective.level(), objective.firstRank(), objective.distance());
					frontier.compute(family, (key, existing) -> existing == null ? new Family(key, nativeWork, 1, diagnostic, null) : existing.add(diagnostic));
				}
				row(drivers, id, source.recipe(), objective.level(), objective.lastLevel(), objective.distance(), sourceKind,
					first, second, a == null ? "NO_PRIMARY_SKILL_DEFINITION" : "RANK_DEFINITION",
					"NATIVE_CONTEXT_ELIGIBILITY", possible, need, family, geometryWitness);
			});
		}
		if (unique.size() != AcademyProgram070.DRIVER_COUNT || holdouts.size() != AcademyProgram070.HOLDOUT_COUNT
			|| professions.size() != 103 || pairs.size() != 4271) { throw new IOException("ACADEMY_072_DENOMINATOR"); }
		try (var out = compressed(output.resolve("ranks.tsv.gz")))
		{
			row(out, "rank", "target", "active", "castCondition", "itemCondition", "baseHp", "baseInitialMp", "baseFinishMp",
				"item", "count", "charges", "souls", "castRange", "effectRange", "affectRange", "affectLimitSource", "appliesAuraLimit", "hitMs", "coolMs",
				"baseReuseMs", "abnormal", "abnormalLevel", "baseAbnormalTime", "activateRate", "elementPower", "channelSkill", "baseUpkeepMp", "rules");
			for (var entry : ranks.entrySet())
			{
				final var skill = entry.getValue().skill();
				row(out, entry.getKey(), skill.getTargetType(), skill.isActive(), skill.hasCastPreconditions(), skill.hasItemCastPreconditions(),
					skill.getHpConsume(), skill.getMpInitialConsume(), skill.getMpConsume(), skill.getItemConsumeId(), skill.getItemConsumeCount(),
					skill.getChargeConsumeCount(), skill.getMaxSoulConsumeCount(), skill.getCastRange(), skill.getEffectRange(), skill.getAffectRange(),
					"NATIVE_DRAW", skill.appliesAuraAffectLimit(), skill.getHitTime(), skill.getCoolTime(), skill.getReuseDelay(), skill.getAbnormalType(), skill.getAbnormalLevel(),
					skill.getAbnormalTime(), skill.getActivateRate(), skill.getElementPower(), skill.getChannelingSkillId(), skill.getMpPerChanneling(),
					entry.getValue().rules());
			}
		}
		try (var out = compressed(output.resolve("bindings.tsv.gz")))
		{
			row(out, "rank", "ordinal", "scope", "handler", "effectType", "mechanism", "execution", "statDependencies");
			for (var entry : ranks.entrySet())
			{
				for (Binding binding : entry.getValue().bindings())
				{
					row(out, entry.getKey(), binding.ordinal(), binding.scope(), binding.handler(), binding.type(),
						binding.mechanism(), binding.execution(), binding.statDependencies());
				}
			}
		}
		try (var out = Files.newBufferedWriter(output.resolve("families.tsv"), CREATE_NEW, WRITE))
		{
			row(out, "family", "nonHoldoutDrivers", "lowerDiagnostic", "upperContrast", "status");
			for (Family family : frontier.values())
			{
				row(out, family.key(), family.drivers(), family.lower().driver(), family.upper() == null ? "" : family.upper().driver(),
					"UNVALIDATED_NO_TRANSFER");
			}
		}
		try (var out = Files.newBufferedWriter(output.resolve("holdout-references.tsv"), CREATE_NEW, WRITE))
		{
			row(out, "driver", "immutableFixturePin");
			for (var entry : holdouts.entrySet()) { row(out, entry.getKey(), entry.getValue()); }
		}
		try (var out = Files.newBufferedWriter(output.resolve("target-work.tsv"), CREATE_NEW, WRITE))
		{
			row(out, "handler", "stockRanks", "nonHoldoutDriverReferences", "sharedRuleProofs", "remainingNativeObligations");
			for (var entry : targetRuleRanks.entrySet())
			{
				row(out, entry.getKey(), entry.getValue(), targetRuleDrivers.getOrDefault(entry.getKey(), 0), 1,
					"ADMISSION_EFFECT_EXECUTION_AND_QUALITY");
			}
		}
		writePressureDiagnostics(output.resolve("tactics-diagnostics.tsv"), pressureFamilies);
		final var pvpDecisionsPlan = pvpDecisions.build(baseline.index(), engine, stock);
		AcademyPvpDecisionPlan.write(output.resolve("pvp-decision-plan.tsv"), pvpDecisionsPlan);
		final var pvpControlWork = controls == null ? null : controls.write(output.resolve(AcademyPvpSharedControls.FILE), pvpDecisionsPlan);
		final var openingStats = opening == null ? null : opening.write(output, baseline.index());
		writeWorkload(output.resolve("workload.tsv"), baseline, frontier, groups, holdoutWork,
			referencesPerRule.getOrDefault(Rule.OWNER_PROJECTILE_DEBIT, 0), tacticWork, pressureFamilies, pvpWork, pvpDecisionsPlan, durationWork, geometry,
			openingStats, pvpControlWork);
		if (geometry != null) { geometry.write(output, engine, stock, baseline.index()); }
		// Write the completion marker last. Presence of other files does not indicate a complete export.
		try (var out = Files.newBufferedWriter(output.resolve("summary.tsv"), CREATE_NEW, WRITE))
		{
			row(out, pvpControlWork != null ? AcademyPvpSharedControls.FACTORIZED_SCHEMA : openingStats == null ? SCHEMA : OPENING_SCHEMA);
			if (pvpControlWork != null)
			{
				for (var field : new TreeMap<>(pvpControlWork.fields()).entrySet()) { row(out, field.getKey(), field.getValue()); }
				row(out, "fileSha256", AcademyPvpSharedControls.FILE,
					PhantomSimCompatibility052.fileFingerprint(output.resolve(AcademyPvpSharedControls.FILE)));
			}
			if (openingStats != null)
			{
				openingStats.write(out);
				for (String file : AcademyOpeningWork.FILES.stream().sorted().toList())
				{ row(out, "fileSha256", file, PhantomSimCompatibility052.fileFingerprint(output.resolve(file))); }
			}
			row(out, "model", AcademyMechanisticModel.schema());
			row(out, "basicAttackModel", AcademyBasicAttackModel.SCHEMA);
			row(out, "fixedSwingModel", AcademyBasicAttackModel.FIXED_SWING_SCHEMA);
			row(out, "passiveStatModel", AcademyPassiveStats.SCHEMA);
			if (geometry != null)
			{
				row(out, "ordinaryGeometryGeo", geometry.geoPin());
				row(out, "ordinaryGeometryGroups", geometry.groups());
				row(out, "ordinaryGeometryReferencedDrivers", geometry.references());
				row(out, "ordinaryGeometryConfirmedGroups", geometry.confirmed());
				row(out, "ordinaryGeometryConfirmedReferences", geometry.confirmedReferences());
				row(out, "fileSha256", AcademyOrdinaryGeometry.FILE, PhantomSimCompatibility052.fileFingerprint(output.resolve(AcademyOrdinaryGeometry.FILE)));
				System.out.printf("ACADEMY_072_GEOMETRY_WORK groups=%d drivers=%d confirmedGroups=%d confirmedDrivers=%d wallNanos=%d%n",
					geometry.groups(), geometry.references(), geometry.confirmed(), geometry.confirmedReferences(), geometry.formationNanos());
			}
			row(out, "passiveModelTimeInputs", "DAY_AND_NIGHT");
			row(out, "conditionalPassiveModelRecipes", passiveWork.values().stream().mapToInt(Integer::intValue).sum());
			row(out, "conditionalPassiveModelUnits", 2 * passiveWork.values().stream().mapToInt(Integer::intValue).sum());
			for (var entry : passiveWork.entrySet()) { row(out, "passiveModelPreparation", entry.getKey(), entry.getValue()); }
			row(out, "passiveModelComputed", passiveResults.getOrDefault("COMPUTED_PRE_SPAWN", 0));
			row(out, "passiveModelPending", passiveResults.getOrDefault("MODEL_PENDING", 0));
			System.out.printf("ACADEMY_072_PASSIVE_MODEL_WORK wallNanos=%d statuses=%s%n", passiveNanos[0], passiveResults);
			for (var entry : passiveResults.entrySet()) { row(out, "passiveModelResult", entry.getKey(), entry.getValue()); }
			row(out, "conditionalBasicFirstImpactDriverReferences", referencesPerRule.getOrDefault(Rule.BASIC_FIRST_IMPACT, 0));
			row(out, "conditionalBasicFixedSwingDriverReferences", referencesPerRule.getOrDefault(Rule.BASIC_FIXED_SWING, 0));
			row(out, "conditionalReflectionDriverReferences", referencesPerRule.getOrDefault(Rule.BASIC_REFLECTION, 0));
			for (var entry : reflectionWork.entrySet()) { row(out, "reflectionFixture", entry.getKey(), entry.getValue()); }
			row(out, "targetModel", AcademyTargetModel.SCHEMA);
			row(out, "tacticalProjection", AcademyTacticalProjection.SCHEMA);
			row(out, "targetRuleProofs", targetRuleRanks.size());
			row(out, "targetRuleDriverReferences", targetRuleDrivers.values().stream().mapToInt(Integer::intValue).sum());
			row(out, "conditionalSoulDriverReferences", soulRuleDrivers.values().stream().mapToInt(Integer::intValue).sum());
			row(out, "conditionalSoulRankReferences", soulRuleDrivers.size());
			row(out, "defaultClassReuse", defaultReuse);
			for (var entry : castWorkCounts.entrySet()) { row(out, "conditionalOwnerCastReferences", entry.getKey(), entry.getValue()); }
			row(out, "conditionalAbnormalSlotDriverReferences", slotWorkCounts.values().stream().mapToInt(Integer::intValue).sum());
			row(out, "representedAbnormalSlots", slotWorkCounts.size());
			row(out, "conditionalDurationDriverReferences", durationWork.entrySet().stream()
				.filter(e -> e.getKey() != DurationScope.UNSUPPORTED).mapToInt(Map.Entry::getValue).sum());
			row(out, "nativeDurationRouteReferences", durationWork.getOrDefault(DurationScope.UNSUPPORTED, 0));
			row(out, "stock", stock);
			row(out, "engine", engine);
			row(out, "trainer", AcademyCampaign.trainerPin());
			row(out, "drivers", unique.size());
			row(out, "holdouts", holdouts.size());
			row(out, "professions", professions.size());
			row(out, "classLevelPairs", pairs.size());
			row(out, "stockRanks", ranks.size());
			row(out, "referencedStockRanks", referenced.size());
			row(out, "rankReferenceDrivers", referencesPerRule.getOrDefault(Rule.RANK_DEFINITION, 0));
			row(out, "diagnosticFamilies", frontier.size());
			row(out, "diagnosticCandidates", frontier.values().stream().mapToInt(Family::diagnosticUnits).sum());
			row(out, "observedBaselineJobsPerHour", BASELINE_JOBS_PER_HOUR);
			row(out, "observedBaselineClosuresPerHour", 1.67);
			row(out, "illustrativeUtilization", UTILIZATION_PERCENT / 100d);
			row(out, "illustrative7DayJobBudget", capacity(7));
			row(out, "illustrative14DayJobBudget", capacity(14));
			row(out, "validatedModelDriverClosures", 0);
			row(out, "provenNativeJobsSaved", 0);
			row(out, "qualifiedWorkloadUpperBound", "UNKNOWN");
			for (var entry : groups.entrySet()) { row(out, "nativeObligation", "NATIVE_" + entry.getKey(), entry.getValue()); }
			for (var entry : basicWork.entrySet()) { row(out, "basicWork", entry.getKey(), entry.getValue()); }
			for (var entry : tacticWork.entrySet()) { row(out, "tacticalWork", entry.getKey(), entry.getValue()); }
			for (Rule rule : Rule.values())
			{
				row(out, "rule", rule, rules.getOrDefault(rule, 0), referencesPerRule.getOrDefault(rule, 0),
					rule.source, rule.inputs, rule.outputs, rule.domain);
			}
			for (String file : List.of("drivers.tsv.gz", "ranks.tsv.gz", "bindings.tsv.gz", "families.tsv", "holdout-references.tsv", "basic-work.tsv.gz",
				"target-work.tsv", "soul-work.tsv.gz", "workload.tsv", "cast-work.tsv.gz", "abnormal-work.tsv.gz", "tactics-work.tsv.gz",
				"tactics-diagnostics.tsv", "pvp-decision-plan.tsv", "duration-work.tsv.gz", "reflection-work.tsv.gz", "passive-work.tsv.gz"))
			{ row(out, "fileSha256", file, PhantomSimCompatibility052.fileFingerprint(output.resolve(file))); }
		}
	}

	private static long capacity(int days) { return days * 24L * BASELINE_JOBS_PER_HOUR * UTILIZATION_PERCENT / 100; }

	private static boolean durationDriver(AcademyObjectivePlan.Objective objective, Map<String, Rank> ranks)
	{
		if (!objective.component() || !objective.single() || objective.first() == 0 || objective.itemId() != 0
			|| !objective.linkedSource().isEmpty() || objective.fixturePin().isEmpty() || !objective.blindFixturePin().isEmpty())
		{ return false; }
		final var rank = ranks.get(key(objective.first(), objective.firstRank()));
		return rank != null && rank.rules().contains(Rule.STATUS_DURATION);
	}

	private static boolean ordinaryDurationFixture(AcademyObjectivePlan.Objective objective, AcademyCampaign.Recipe recipe)
	{
		if (recipe == null || recipe.holdout() || !objective.matchesFixture(recipe)) { return false; }
		final var setup = recipe.setup();
		return List.of("ordinary", "red", "blue", "raid:stock").contains(setup.encounter())
			&& setup.equals(new AcademyScenarioSpec(setup.left(), setup.right(), setup.npcs(), setup.encounter(), setup.statuses()));
	}

	private static boolean reflectionDriver(AcademyObjectivePlan.Objective objective, Map<String, Rank> ranks)
	{
		if (!objective.component() || !objective.single() || objective.itemId() != 0 || !objective.linkedSource().isEmpty()
			|| objective.domain() == 'p' || objective.first() <= 0 || !objective.blindFixturePin().isEmpty()) { return false; }
		final var rank = ranks.get(key(objective.first(), objective.firstRank()));
		return rank != null && rank.reflectionFixture();
	}

	private static boolean passiveDriver(AcademyObjectivePlan.Objective objective, Map<String, Rank> ranks)
	{
		if (!objective.component() || !objective.single() || objective.itemId() != 0 || !objective.linkedSource().isEmpty()
			|| objective.leftSize() != 1 || !objective.blindFixturePin().isEmpty()) { return false; }
		final var rank = ranks.get(key(objective.first(), objective.firstRank()));
		return rank != null && rank.rules().contains(Rule.PASSIVE_STATS);
	}

	static boolean passiveFixture(AcademyObjectivePlan.Objective objective, AcademyCampaign.Recipe recipe)
	{
		return recipe != null && !recipe.holdout() && objective.component() && objective.single() && objective.itemId() == 0
			&& objective.linkedSource().isEmpty() && objective.blindFixturePin().isEmpty() && objective.leftSize() == 1
			&& recipe.setup() != null && recipe.setup().encounter().equals("ordinary") && recipe.setup().statuses().isEmpty()
			&& ordinaryDurationFixture(objective, recipe);
	}

	private static void writePressureDiagnostics(Path path, Map<String, Family> pressureFamilies) throws IOException
	{
		try (var out = Files.newBufferedWriter(path, CREATE_NEW, WRITE))
		{
			row(out, "family", "drivers", "representative", "representativeFixture", "contrast", "contrastFixture",
				"nativePairedProbeJobs", "purpose");
			for (Family family : pressureFamilies.values())
			{
				final Diagnostic contrast = family.upper();
				row(out, family.key(), family.drivers(), family.lower().driver(), family.lower().fixture(),
					contrast == null ? "-" : contrast.driver(), contrast == null ? "-" : contrast.fixture(),
					2 * family.diagnosticUnits(), "OBSERVED_AND_ENGAGED_ROSTER_DIAGNOSTIC_ONLY");
			}
		}
	}

	private static void writeWorkload(Path path, PlanBaseline baseline, Map<String, Family> frontier, Map<NativeWork, Integer> groups,
		Map<String, NativeWork> holdouts, int projectileCandidates, Map<AcademyTacticalProjection.Scope, Integer> tacticWork,
		Map<String, Family> pressureFamilies, Map<String, PvpLayout> pvpWork, AcademyPvpDecisionPlan.Plan pvpDecisions,
		Map<DurationScope, Integer> durationWork, AcademyOrdinaryGeometry geometry, AcademyOpeningWork.Statistics opening,
		AcademyPvpSharedControls.Work pvpControlWork) throws IOException
	{
		final var families = new EnumMap<NativeWork, Long>(NativeWork.class);
		final var originalHoldouts = new EnumMap<NativeWork, Long>(NativeWork.class);
		for (Family family : frontier.values()) { families.merge(family.nativeWork(), 1L, Long::sum); }
		for (NativeWork work : holdouts.values()) { originalHoldouts.merge(work, 1L, Long::sum); }
		long knownSeparateCycles = 0, separatePairedCycles = 0, assumedFamilyCycles = 0;
		try (var out = Files.newBufferedWriter(path, CREATE_NEW, WRITE))
		{
			row(out, "ACADEMY_PLAN_WORKLOAD/1");
			row(out, "acceptedIndexSha256", baseline.index());
			row(out, "acceptedSegment", baseline.segment());
			row(out, "acceptedDriverClosures", baseline.closed());
			row(out, "acceptedClosureBreakdown", "DIRECT", baseline.direct(), "TRANSFER", baseline.transfer(), "NEUTRAL", baseline.neutral(), "EXACT", baseline.exact());
			row(out, "acceptedHoldoutClosures", baseline.holdoutsVerified());
			row(out, "acceptedJobs", baseline.jobs());
			row(out, "acceptedJobsByStage", "FIT", baseline.fit(), "QUAL", baseline.qualification(), "BLIND", baseline.blind());
			row(out, "nativeScenario", "SUCCESSFUL_CYCLES_ONLY_NO_RETRIES_OR_INCUMBENT_COMPARISON");
			row(out, "familyScenario", "ASSUMED_ONE_REPRESENTATIVE_PER_FAMILY_PLUS_EACH_ORIGINAL_HOLDOUT");
			row(out, "familyTransfer", "UNPROVEN");
			row(out, "discoveryJobs", "UNKNOWN");
			if (opening != null) { opening.write(out); }
			if (geometry != null)
			{
				row(out, "geometryModelChecks", geometry.groups());
				row(out, "geometryConfirmedChecks", geometry.confirmed());
				row(out, "geometryReferencedDrivers", geometry.references());
				row(out, "geometryConfirmedDrivers", geometry.confirmedReferences());
				row(out, "geometryUnconfirmedDrivers", AcademyProgram070.DRIVER_COUNT - geometry.confirmedReferences());
				row(out, "geometryCourseNativeJobsSaved", "UNPROVEN");
				for (var entry : new TreeMap<>(geometry.confirmedByWork()).entrySet())
				{ row(out, "geometryConfirmedByNativeWork", entry.getKey(), entry.getValue()); }
			}
			for (var entry : durationWork.entrySet()) { row(out, "durationDriverReferences", entry.getKey(), entry.getValue()); }
			row(out, "durationNumericalRefit", "UNNEEDED_ON_ADMITTED_ORDINARY_STOCK_RULE");
			row(out, "durationProjectedMarginalNativeJobsSaved", "UNKNOWN");
			row(out, "incumbentControlJobs", "CONDITIONAL_INDEPENDENT_STAGE");
			final long screenedComparisons = groups.entrySet().stream()
				.filter(e -> e.getKey() == NativeWork.CHOICE || e.getKey() == NativeWork.GROUP || e.getKey() == NativeWork.SEQUENCE)
				.mapToLong(e -> e.getValue() - originalHoldouts.getOrDefault(e.getKey(), 0L)).sum();
			row(out, "firstArmScreenStages", "FIT_OR_QUALIFICATION");
			row(out, "firstArmScreenScope", "FRESH_EXACT_COMPARISONS_EXCEPT_ORIGINAL_BLIND");
			row(out, "firstArmScreenComparisonsBeforeAcceptedCredit", screenedComparisons);
			row(out, "firstArmScreenJobsPerRejectedFirstArm", 1);
			row(out, "firstArmScreenProjectedSavings", "UNKNOWN");
			row(out, "projectileDriverCandidates", projectileCandidates);
			row(out, "projectileAdmission", "ONE_ADMITTED_OWNER_DEBIT_FOR_FRESH_COMPONENT");
			row(out, "projectileJobsAfterAdmission", 0);
			row(out, "projectileProjectedMarginalCourseSavings", "UNKNOWN");
			row(out, "ownerCastMpRule", AcademyOwnerMp072.SCHEMA);
			row(out, "ownerCastMpJobsAfterAdmittedPhaseProof", 0);
			row(out, "ownerCastMpProjectedMarginalCourseSavings", "UNKNOWN");
			row(out, "castScheduleRule", AcademyCastTiming072.SCHEMA);
			row(out, "castScheduleEvaluatorAvailable", AcademyCastTiming072.available());
			row(out, "castRequestedDelayNumericalRefit", "UNNEEDED_FOR_ADMITTED_ORDINARY_CAST");
			row(out, "castWallResidualQualification", "NATIVE_FIT_QUAL_BLIND");
			row(out, "castScheduleProjectedMarginalCourseSavings", "UNKNOWN");
			row(out, "tacticalOpeningCandidates", tacticWork.getOrDefault(AcademyTacticalProjection.Scope.HOSTILE_OPENING, 0));
			row(out, "tacticalProjectionJobsPerCapturedOpeningPair", 1);
			row(out, "tacticalProjectionCourseNativeSavings", "UNKNOWN");
			row(out, "tacticalRosterReactionDrivers", pressureFamilies.values().stream().mapToInt(Family::drivers).sum());
			row(out, "tacticalRosterDiagnosticFamilies", pressureFamilies.size());
			row(out, "tacticalRosterDiagnosticNativeJobs", 2 * pressureFamilies.values().stream().mapToInt(Family::diagnosticUnits).sum());
			row(out, "tacticalRosterDiagnosticCredit", "NONE");
			row(out, "pvpDiscoveryDrivers", pvpWork.values().stream().mapToInt(PvpLayout::discoveries).sum());
			final int pairedPvp = pvpWork.values().stream().mapToInt(PvpLayout::comparisons).sum();
			row(out, "pvpPairedDrivers", pairedPvp);
			row(out, "pvpDecisionExperimentBudget", "UNKNOWN");
			row(out, "pvpOpeningDiagnosticLayoutSlots", pvpDecisions.scheduled());
			row(out, "pvpOpeningDiagnosticConditionalModelFrames", pvpDecisions.frames());
			row(out, "pvpOpeningDiagnosticSuccessfulCycleJobs", pvpDecisions.jobs());
			row(out, "pvpOpeningDiagnosticCredit", "NONE");
			if (pvpControlWork != null)
			{
				for (var field : new TreeMap<>(pvpControlWork.fields()).entrySet()) { row(out, field.getKey(), field.getValue()); }
			}
			final long missingPvpLayouts = pvpWork.values().stream().filter(layout -> layout.comparisons() == 0).count();
			row(out, "pvpLayoutsWithoutPairedDriver", missingPvpLayouts);
			row(out, "pvpSeparateLayoutScenario", "ONE_SUCCESSFUL_PAIRED_CYCLE_PER_MISSING_LAYOUT_NO_RETRIES");
			row(out, "pvpSeparateLayoutScenarioJobs", NativeWork.CHOICE.successfulCycle(missingPvpLayouts));
			row(out, "pvpLayoutColumns", "leftByRight", "discoveries", "comparisons");
			for (var entry : pvpWork.entrySet())
			{
				row(out, "pvpLayout", entry.getKey(), entry.getValue().discoveries(), entry.getValue().comparisons());
			}
			row(out, "qualifiedEta", "UNKNOWN");
			row(out, "fullScopeCompression", "UNPROVEN");
			row(out, "qualifiedWorkloadUpperBound", "UNKNOWN");
			row(out, "baselineJobsPerHour", BASELINE_JOBS_PER_HOUR);
			row(out, "illustrativeUtilizationPercent", UTILIZATION_PERCENT);
			row(out, "capacity7Days", capacity(7));
			row(out, "capacity14Days", capacity(14));
			row(out, "modelDiagnosticCandidates", frontier.values().stream().mapToInt(Family::diagnosticUnits).sum());
			row(out, "modelDiagnosticUnit", "PRIMARY_FIXTURE_HYPOTHESIS");
			row(out, "modelFullySatisfiedDrivers", 0);
			row(out, "modelWorkloadUpperBound", "UNKNOWN");
			row(out, "nativeClassColumns", "kind", "drivers", "families", "originalHoldouts", "idealFitJobsPerUnit", "idealQualJobsPerUnit",
				"idealBlindJobsPerUnit", "noSharedJobsPerDriverScenario", "hypotheticalFamilyScenario");
			for (var entry : groups.entrySet())
			{
				final NativeWork work = entry.getKey();
				final long units = entry.getValue(), count = families.getOrDefault(work, 0L), independent = originalHoldouts.getOrDefault(work, 0L);
				final long separate = work.successfulCycle(units), shared = work.successfulCycle(count + independent);
				final Object perStage = work.stageJobs == 0 ? "UNKNOWN" : work.stageJobs;
				row(out, "nativeClass", work, units, count, independent, perStage, perStage, perStage,
					work.stageJobs == 0 ? "UNKNOWN" : separate, work.stageJobs == 0 ? "UNKNOWN" : shared);
				knownSeparateCycles += separate;
				assumedFamilyCycles += shared;
				if (work == NativeWork.CHOICE || work == NativeWork.GROUP || work == NativeWork.SEQUENCE) { separatePairedCycles += separate; }
			}
			final long pairedFloor = Math.max(0, separatePairedCycles
				- baseline.closed() * NativeWork.CHOICE.successfulCycle(1) - baseline.jobs());
			row(out, "pairedSeparateJobs", separatePairedCycles);
			row(out, "pairedSeparateJobsOptimisticAcceptedCredit", pairedFloor);
			row(out, "pairedSeparateContinuousHoursAtObservedRate", Math.ceil(pairedFloor / (double) BASELINE_JOBS_PER_HOUR));
			row(out, "knownSeparateJobs", knownSeparateCycles);
			row(out, "hypotheticalKnownFamilyJobs", assumedFamilyCycles);
			row(out, "hypotheticalRemaining14DayCapacity", capacity(14) - assumedFamilyCycles);
			row(out, "familyColumns", "family", "kind", "drivers", "modelDiagnosticCandidates", "idealFitJobsPerRepresentative",
				"idealQualJobsPerRepresentative", "idealBlindJobsPerRepresentative", "status");
			for (Family family : frontier.values())
			{
				final Object stageJobs = family.nativeWork().stageJobs == 0 ? "UNKNOWN" : family.nativeWork().stageJobs;
				row(out, "family", family.key(), family.nativeWork(), family.drivers(), family.diagnosticUnits(), stageJobs, stageJobs, stageJobs,
					"UNVALIDATED_NO_TRANSFER");
			}
			row(out, "holdoutColumns", "driver", "kind", "idealFitJobs", "idealQualJobs", "idealBlindJobs", "status");
			for (var entry : holdouts.entrySet())
			{
				final Object stageJobs = entry.getValue().stageJobs == 0 ? "UNKNOWN" : entry.getValue().stageJobs;
				row(out, "holdout", entry.getKey(), entry.getValue(), stageJobs, stageJobs, stageJobs, "NATIVE_INDEPENDENT");
			}
		}
	}

	private static String shape(Skill skill, List<Binding> bindings)
	{
		return skill.getTargetType() + ":" + bindings.stream().map(binding -> binding.mechanism().name()).distinct().sorted()
			.collect(java.util.stream.Collectors.joining(","));
	}

	private static String key(int id, int rank) { return id + ":" + rank; }

	private static BufferedWriter compressed(Path path) throws IOException
	{
		return new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(path, CREATE_NEW, WRITE)), StandardCharsets.UTF_8));
	}

	private static void row(BufferedWriter out, Object... cells) throws IOException
	{
		for (int index = 0; index < cells.length; index++)
		{
			if (index != 0) { out.write('\t'); }
			out.write(String.valueOf(cells[index]));
		}
		out.write('\n');
	}

	private AcademyFactorizedPlan() { }
}
