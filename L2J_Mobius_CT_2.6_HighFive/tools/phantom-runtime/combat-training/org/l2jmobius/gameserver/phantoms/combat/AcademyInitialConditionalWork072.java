package org.l2jmobius.gameserver.phantoms.combat;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.digest;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.header;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.reader;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.require;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.row;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.table;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.writer;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.field;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.manifest;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.skill.BuffInfo;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.AcademyConditionalEffects072.Callback;
import org.l2jmobius.gameserver.phantoms.combat.AcademyConditionalEffects072.State;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Stage;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Preserve each independent impact witness, replacing redundant complete numeric repeats only. */
public final class AcademyInitialConditionalWork072
{
	private static final String SCHEMA = "ACADEMY_INITIAL_CONDITIONAL_WORK/1";

	private record Order(String original, Stage stage, Objective objective, String fixture, int repeat, String unit, int seconds)
	{
		String lane() { return stage + "/" + objective.id() + "/" + fixture; }
	}

	private record Bound(Skill rank, Callback callback) { }

	static Set<String> qualifiedCallbacks(Path proof, String pin, String index, String environment) throws IOException
	{
		final var summary = manifest(proof, pin, AcademyInitialNativeReduction072.SCHEMA);
		final var base = field(summary, "base").split("\t", 4);
		require(base.length == 4 && base[2].equals(index) && base[3].equals(environment) && field(summary, "newCourseReceipts").equals("0")
			&& field(summary, "modelScope").equals(AcademyConditionalEffects072.SCHEMA + "\tIMPACT_STATE_PROVIDED\tNATIVE_ANCHOR_RETAINED\tNO_COURSE_CREDIT"),
			"conditional parity must bind the exact index and observation environment");
		final String allowed = field(summary, "qualifiedCallbacks");
		final var qualified = allowed.isEmpty() ? Set.<String>of() : Set.of(allowed.split(",", -1));
		final var fixtures = new HashMap<String, Set<String>>();
		final var cases = new HashMap<String, Set<String>>();
		try (var in = reader(table(proof, summary, "conditional-parity.tsv")))
		{
			header(in, "handler", "stage", "driver", "fixture", "rank", "field", "fraction", "before", "modeled", "stockScope", "result");
			for (String line; (line = in.readLine()) != null;)
			{
				final var fields = line.split("\t", -1);
				require(fields.length == 11, "complete conditional parity record");
				if (!qualified.contains(fields[0])) { continue; }
				final Stage stage = Stage.valueOf(fields[1]);
				final boolean saturated = fields[6].equals("1.0");
				final double before = Double.parseDouble(fields[7]), expected = Double.parseDouble(fields[8]);
				final double nativeValue = Double.parseDouble(fields[9]);
				require(fields[3].matches("[0-9a-f]{64}") && "MATCHED".equals(fields[10]) && Double.isFinite(before)
					&& Double.isFinite(expected) && expected == nativeValue && (saturated ? expected == before : expected > before)
					&& fixtures.computeIfAbsent(fields[0], unused -> new HashSet<>()).add(fields[3])
					&& cases.computeIfAbsent(fields[0], unused -> new HashSet<>()).add(stage + "/" + saturated),
					"independent stock parity for a progressing and saturated resource in every phase");
			}
		}
		require(qualified.stream().allMatch(handler -> cases.getOrDefault(handler, Set.of()).size() == 2 * Stage.values().length),
			"every compiled conditional resource has complete stock parity");
		return qualified;
	}

	public static void main(String[] args)
	{
		int exit = 1;
		try
		{
			run(args);
			exit = 0;
		}
		catch (Exception | LinkageError | AssertionError failure) { failure.printStackTrace(System.err); }
		finally
		{
			ThreadPool.shutdown();
			System.exit(exit);
		}
	}

	private static void run(String[] args) throws Exception
	{
		require(args.length == 6 && Boolean.getBoolean("phantom.academy.standalone") && !Boolean.getBoolean("phantom.academy.live")
			&& args[5].matches("[a-z][a-z0-9-]{0,39}"),
			"<owned run> <original plan> <plan SHA> <reduced agenda> <agenda SHA> <new name>");
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final Path plan = AcademyCampaign.plain(Path.of(args[1]));
		final Path agenda = AcademyCampaign.plain(Path.of(args[3]));
		require(plan.startsWith(root) && agenda.startsWith(root), "sealed inputs in owned run");
		final var initial = manifest(plan, args[2], AcademyInitialCurriculum072.SCHEMA);
		final var reduced = manifest(agenda, args[4], AcademyInitialNativeReduction072.SCHEMA);
		final String[] environment = field(initial, "environment").split("\t", -1);
		final Path stock = Path.of(".").toRealPath();
		final Path output = root.resolve(args[5]);
		require(stock.startsWith(root) && !stock.equals(root) && Files.notExists(output, NOFOLLOW_LINKS) && field(reduced, "base").startsWith(args[2] + "\t")
			&& environment[0].equals(AcademyKnowledge.enginePin()), "exact agenda, stock engine and new output");
		AcademyCampaign.loadCatalogueStock(stock, true);
		require(environment[1].equals(AcademyKnowledge.stockPin(stock, true)), "exact compiled stock callback sources and config");
		final var contracts = AcademyInitialNativeReduction072.units(plan, initial, "MECHANICAL_LAW");
		final var orders = new ArrayList<String>();
		final var candidates = new ArrayList<Order>();
		final var anchors = new HashMap<String, String>();
		final var panel = new TreeMap<String, Map<Stage, Map<String, Order>>>();
		final var bindingCache = new HashMap<String, Bound>();
		final Set<String> unsupported = new HashSet<>();
		final var originalFixtures = new HashSet<String>();
		try (var in = reader(table(plan, initial, "original-blind.tsv")))
		{
			header(in, "driver", "fitFixture", "blindFixture", "jobsPerStage");
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				require(originalFixtures.add(f[1]) && originalFixtures.add(f[2]), "preserve both original holdout inputs");
			}
			require(originalFixtures.size() == 52, "exact original holdout boundary");
		}
		try (var in = reader(table(agenda, reduced, "initial-orders.tsv")))
		{
			require(AcademyInitialCurriculum072.ORDERS.equals(in.readLine()), "sealed reduced orders");
			for (String line; (line = in.readLine()) != null;)
			{
				orders.add(line);
				final String[] f = line.split("\t", -1);
				require(f.length == 9 && !originalFixtures.contains(f[3]), "original holdouts stay disjoint");
				if (!f[1].equals("PRIMITIVE")) { continue; }
				final String lane = f[0] + "/" + f[2] + "/" + f[3];
				if (f[4].equals("0"))
				{
					require(anchors.putIfAbsent(lane, f[8]) == null, "one native impact witness per lane");
				}
				if (!contracts.containsKey(f[8]) || !f[6].equals("1")) { continue; }
				final var order = new Order(line, Stage.valueOf(f[0]), AcademyObjectivePlan.decode(f[2]), f[3],
					Integer.parseInt(f[4]), f[8], Integer.parseInt(f[7]));
				final Bound binding = bind(order, contracts.get(order.unit()), bindingCache, unsupported);
				if (binding == null) { continue; }
				if (order.repeat() > 0)
				{
					// Shaped observation panels retain their sealed native sample. The compiler binds the proved payload separately.
					if (AcademyInitialObservedLaw072.boundShape(contracts.get(order.unit())).isEmpty()) { candidates.add(order); }
				}
				else if (binding.rank().getEffects(binding.callback().scope()).size() == 1)
				{
					panel.computeIfAbsent(binding.callback().handler(), unused -> new TreeMap<>())
						.computeIfAbsent(order.stage(), unused -> new TreeMap<>()).put(order.fixture(), order);
				}
			}
		}

		final var proof = new StringWriter();
		final Set<String> qualified = new TreeSet<>();
		try (var out = new BufferedWriter(proof))
		{
			row(out, "handler", "stage", "driver", "fixture", "rank", "field", "fraction", "before", "modeled", "stockScope", "result");
			for (var family : panel.entrySet())
			{
				if (verify(family.getKey(), family.getValue(), contracts, bindingCache, unsupported, out)) { qualified.add(family.getKey()); }
			}
		}
		final var removed = new HashMap<String, Order>();
		final Set<String> affected = new TreeSet<>();
		long seconds = 0;
		for (Order order : candidates)
		{
			final Bound binding = bind(order, contracts.get(order.unit()), bindingCache, unsupported);
			final String anchor = anchors.get(order.lane());
			if (qualified.contains(binding.callback().handler()) && anchor != null && List.of(anchor.split(",")).contains(order.unit()))
			{
				removed.put(order.original(), order);
				affected.add(order.unit());
				seconds += order.seconds();
			}
		}
		Files.createDirectory(output);
		final Path filtered = output.resolve("initial-orders.tsv");
		final Path substitutions = output.resolve("conditional-substitutions.tsv");
		final Path parity = output.resolve("conditional-parity.tsv");
		Files.writeString(parity, proof.toString());
		try (var out = writer(filtered); var skips = writer(substitutions))
		{
			out.write(AcademyInitialCurriculum072.ORDERS);
			out.newLine();
			row(skips, "stage", "driver", "fixture", "replicate", "mechanicalUnit", "condition");
			for (String line : orders)
			{
				final Order cut = removed.get(line);
				if (cut != null)
				{
					row(skips, cut.stage(), cut.objective().id(), cut.fixture(), cut.repeat(), cut.unit(), AcademyConditionalEffects072.SCHEMA);
				}
				else { out.write(line); out.newLine(); }
			}
		}
		final var parents = field(reduced, "conditionalRemainingIncludingRetainedHistory").split("\t", -1);
		final long original = orders.stream().mapToLong(line -> Integer.parseInt(line.split("\t", -1)[6])).sum();
		final String[] previous = field(reduced, "wholeNativeJobsBeforeDisplacedAfter").split("\t", -1);
		require(original == Long.parseLong(previous[2]) && original + Long.parseLong(previous[1]) == Long.parseLong(previous[0]),
			"same original agenda arms");
		final var summary = new StringWriter();
		try (var out = new BufferedWriter(summary))
		{
			row(out, AcademyInitialNativeReduction072.SCHEMA);
			row(out, "base", field(reduced, "base"));
			row(out, "parentReduction", args[4], SCHEMA);
			row(out, "reductionReader", AcademyCampaign.trainerPin());
			for (String key : List.of("scope", "acceptedActualClosures", "independentOriginalBlind", "modelInputsToEvaluate",
				"qualifiedFullCourseEta", "rateAssumption")) { row(out, key, field(reduced, key)); }
			row(out, "wholeNativeJobsBeforeDisplacedAfter", previous[0], Long.parseLong(previous[1]) + removed.size(), original - removed.size());
			row(out, "additionalWholeNativeJobsBeforeDisplacedAfter", original, removed.size(), original - removed.size());
			row(out, "conditionallyReplacedSceneSeconds", seconds);
			row(out, "candidateRepeatsAndAffectedUnits", candidates.size(), affected.size());
			row(out, "qualifiedCallbacks", String.join(",", qualified));
			row(out, "modelScope", AcademyConditionalEffects072.SCHEMA, "IMPACT_STATE_PROVIDED", "NATIVE_ANCHOR_RETAINED", "NO_COURSE_CREDIT");
			row(out, "conditionalRemainingIncludingRetainedHistory", Long.parseLong(parents[0]) - removed.size(), Long.parseLong(parents[1]) - removed.size());
			row(out, "newCourseReceipts", 0);
			for (Path file : List.of(filtered, substitutions, parity)) { row(out, "fileSha256", file.getFileName(), digest(file)); }
		}
		StockCombatTrainingCapture.requireDatabaseFree();
		AcademyCourseStorage.seal(output.resolve("summary.tsv"), summary.toString(), 64 * 1024);
	}

	private static Bound bind(Order order, String contract, Map<String, Bound> known, Set<String> unsupported)
	{
		final var objective = order.objective();
		if (!AcademyInitialComposition072.ordinarySource(objective)) { return null; }
		final String key = objective.first() + ":" + objective.firstRank() + "/" + contract;
		if (known.containsKey(key) || unsupported.contains(key)) { return known.get(key); }
		final var rank = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
		if (rank != null)
		{
			final var bindings = AcademyMechanics.bindings(rank);
			if (!AcademyInitialObservedLaw072.boundShape(contract).isEmpty())
			{
				final var slots = AcademyInitialObservedLaw072.slots(contract, rank, bindings);
				if (slots.size() == 1)
				{
					final var slot = slots.values().iterator().next();
					final var callback = AcademyConditionalEffects072.deterministicSelfCallback(rank, slot.scope(), slot.inScope());
					if (callback.isPresent())
					{
						final var bound = new Bound(rank, callback.get());
						known.put(key, bound);
						return bound;
					}
				}
				unsupported.add(key);
				return null;
			}
			if (bindings.stream().filter(binding -> AcademyInitialCurriculum072.bindingKey(binding).equals(contract)).count() != 1)
			{
				unsupported.add(key);
				return null;
			}
			for (EffectScope scope : EffectScope.values())
			{
				final var matching = bindings.stream().filter(b -> b.scope() == scope).toList();
				for (int i = 0; i < matching.size(); i++)
				{
					final var candidate = AcademyConditionalEffects072.callback(rank, scope, i);
					if (candidate.isPresent() && AcademyInitialCurriculum072.bindingKey(matching.get(i)).equals(contract)
						&& allRecipientsArePlayers(rank, scope))
					{
						final Bound bound = new Bound(rank, candidate.get());
						known.put(key, bound);
						return bound;
					}
				}
			}
		}
		unsupported.add(key);
		return null;
	}

	private static boolean allRecipientsArePlayers(Skill rank, EffectScope scope)
	{
		return scope == EffectScope.SELF || rank.getTargetType() == org.l2jmobius.gameserver.model.skill.targets.TargetType.SELF;
	}

	private static boolean verify(String handler, Map<Stage, Map<String, Order>> stages, Map<String, String> contracts,
		Map<String, Bound> known, Set<String> unsupported, BufferedWriter out) throws Exception
	{
		final var used = new HashSet<String>();
		boolean matched = true;
		for (Stage stage : Stage.values())
		{
			final var inputs = stages.getOrDefault(stage, Map.of());
			if (inputs.size() < AcademyInitialCurriculum072.PARITY_FIXTURES) { return false; }
			final var probes = List.copyOf(inputs.values());
			for (int i = 0; i < 2; i++)
			{
				final Order order = probes.get(i == 0 ? 0 : probes.size() - 1);
				require(used.add(order.fixture()), "disjoint conditional callback phases");
				final Bound binding = bind(order, contracts.get(order.unit()), known, unsupported);
				final double fraction = i == 0 ? .25 + stage.ordinal() / 10d : 1d;
				final State[] observed = new State[2];
				final var model = StockCombatTrainingCapture.auditBook058(order.objective().professions().getFirst(), order.objective().level(),
					actor ->
					{
						prepare(actor, binding, fraction);
						return AcademyMechanisticModel.instantNumericState(actor, actor, binding.rank(), binding.callback()).orElseThrow();
					});
				StockCombatTrainingCapture.auditBook058(order.objective().professions().getFirst(), order.objective().level(), actor ->
				{
					prepare(actor, binding, fraction);
					observed[0] = State.of(actor);
					PlayerNativeWork.run(actor, SCHEMA, () -> binding.rank().applyEffectScope(binding.callback().scope(),
						new BuffInfo(actor, actor, binding.rank()), true, false));
					observed[1] = State.of(actor);
					return null;
				});
				final double nativeBefore = observed[0].value(model.field()), nativeAfter = observed[1].value(model.field());
				final boolean equal = model.before() == nativeBefore && model.after() == nativeAfter
					&& (i == 0 ? nativeAfter > nativeBefore : nativeAfter == nativeBefore);
				row(out, handler, stage, order.objective().id(), order.fixture(), binding.rank().getId() + ":" + binding.rank().getLevel(),
					model.field(), fraction, nativeBefore, model.after(), nativeAfter, equal ? "MATCHED" : "UNAVAILABLE_OR_COUNTEREXAMPLE");
				matched &= equal;
			}
		}
		return matched;
	}

	private static void prepare(Player actor, Bound binding, double fraction)
	{
		PlayerNativeWork.run(actor, SCHEMA, () ->
		{
			actor.setCurrentHpMp(actor.getMaxHp() * fraction, actor.getMaxMp() * fraction);
			actor.setCurrentCp(actor.getMaxCp() * fraction);
			if (fraction == 1d && (binding.callback().field() == AcademyConditionalEffects072.Field.CHARGES
				|| binding.callback().field() == AcademyConditionalEffects072.Field.SOULS))
			{
				// Reach the cap through the native update. The forecast starts at this observed state.
				for (int i = 0; i < 128; i++)
				{
					final double before = State.of(actor).value(binding.callback().field());
					binding.rank().applyEffectScope(binding.callback().scope(), new BuffInfo(actor, actor, binding.rank()), true, false);
					if (State.of(actor).value(binding.callback().field()) == before) { return; }
				}
				throw new IllegalStateException("stock resource cap not reached");
			}
		});
	}

	private AcademyInitialConditionalWork072() { }
}
