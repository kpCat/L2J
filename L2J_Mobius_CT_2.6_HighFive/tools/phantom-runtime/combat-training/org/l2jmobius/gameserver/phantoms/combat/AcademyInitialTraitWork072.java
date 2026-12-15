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

import java.io.IOException;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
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
import org.l2jmobius.gameserver.model.skill.enums.SkillFinishType;
import org.l2jmobius.gameserver.phantoms.combat.AcademyConditionalEffects072.TraitCallback;
import org.l2jmobius.gameserver.phantoms.combat.AcademyConditionalEffects072.TraitState;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Stage;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Independent stock callback parity for the trait-state calculation, without course evidence. */
public final class AcademyInitialTraitWork072
{
	static final String SCHEMA = "ACADEMY_INITIAL_TRAIT_PARITY/1";
	private static final String FILE = "trait-parity.tsv";
	private static final Set<String> HANDLERS = Set.of("AttackTrait", "DefenceTrait");
	private static final String[] COLUMNS = { "handler", "stage", "driver", "fixture", "exactRank", "before",
		"modelAttach", "nativeAttach", "modelExit", "nativeExit", "result" };
	private static final String[] CALCULATOR_COLUMNS = java.util.stream.Stream.concat(java.util.Arrays.stream(COLUMNS),
		java.util.stream.Stream.of("calculatorChanged")).toArray(String[]::new);

	private record Witness(Objective objective, Skill rank, TraitCallback callback) { }
	private record Frame(TraitState traits, Map<String, Double> stats) { }
	private record Transfer(Frame before, Frame attached, Frame removed) { }
	private record Outcome(boolean matches, boolean calculatorChanged) { }

	public static void main(String[] args) throws Exception
	{
		try { compare(args); }
		finally { ThreadPool.shutdown(); }
	}

	private static void compare(String[] args) throws Exception
	{
		final boolean composed = args.length == 5 && args[4].equals("--calculator");
		require((args.length == 4 || composed) && args[3].matches("[a-z][a-z0-9-]{0,39}")
			&& Boolean.getBoolean("phantom.academy.standalone") && !Boolean.getBoolean("phantom.academy.live"),
			"<owned run> <initial plan> <plan SHA> <new parity output> [--calculator]");
		final var root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final var plan = AcademyCampaign.plain(Path.of(args[1]));
		final var initial = manifest(plan, args[2], AcademyInitialCurriculum072.SCHEMA);
		final var stock = Path.of(".").toRealPath();
		final var output = root.resolve(args[3]);
		final String[] environment = field(initial, "environment").split("\t", -1);
		require(plan.startsWith(root) && stock.startsWith(root) && !stock.equals(root) && Files.notExists(output, NOFOLLOW_LINKS)
			&& environment.length == 3 && environment[0].equals(AcademyKnowledge.enginePin()), "exact private stock parity inputs");
		AcademyCampaign.loadCatalogueStock(stock, true);
		require(environment[1].equals(AcademyKnowledge.stockPin(stock, true)), "exact stock script and configuration fingerprint");
		final var contracts = AcademyInitialNativeReduction072.units(plan, initial, "MECHANICAL_LAW");
		final var panels = new TreeMap<String, Map<Stage, Map<String, Witness>>>();
		final var holdouts = new HashSet<String>();
		final var originalBlind = new TreeMap<String, String>();
		try (var in = reader(table(plan, initial, "original-blind.tsv")))
		{
			header(in, "driver", "fitFixture", "blindFixture", "jobsPerStage");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(holdouts.add(f[1]) && holdouts.add(f[2]) && originalBlind.putIfAbsent(f[0], f[2]) == null
					&& f[1].equals(AcademyObjectivePlan.decode(f[0]).fixturePin()), "distinct original holdout inputs");
			}
		}
		require(holdouts.size() == 2 * AcademyProgram070.HOLDOUT_COUNT, "complete untouched holdout bank");
		try (var in = reader(table(plan, initial, "initial-orders.tsv")))
		{
			require(AcademyInitialCurriculum072.ORDERS.equals(in.readLine()), "sealed parity reservation columns");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 9 && !holdouts.contains(f[3]), "new parity must exclude the original holdouts");
				if (!f[1].equals("PRIMITIVE") || !f[4].equals("0")) { continue; }
				for (String unit : f[8].split(",", -1))
				{
					final String contract = contracts.getOrDefault(unit, "");
					if (!contract.contains("/PASSIVE/AttackTrait/") && !contract.contains("/PASSIVE/DefenceTrait/")) { continue; }
					final var objective = AcademyObjectivePlan.decode(f[2]);
					final var rank = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
					if (rank == null || rank.getAbnormalTime() > 0 || !rank.hasEffects(EffectScope.PASSIVE)
						|| !composed && rank.getEffects(EffectScope.PASSIVE).size() != 1) { continue; }
					final var slots = AcademyInitialObservedLaw072.slots(contract, objective);
					if (slots.size() != 1) { continue; }
					final int slot = slots.values().iterator().next().inScope();
					final var program = AcademyConditionalEffects072.passiveTraitCallback(rank, EffectScope.PASSIVE, slot).orElse(null);
					if (program == null || program.calculator() != composed
						|| rank.getEffects(EffectScope.PASSIVE).get(slot).hasAttachCondition()) { continue; }
					final var stage = Stage.valueOf(f[0]);
					panels.computeIfAbsent(program.handler(), unused -> new EnumMap<>(Stage.class))
						.computeIfAbsent(stage, unused -> new TreeMap<>())
						.putIfAbsent(rankKey(objective), new Witness(objective, rank, program));
				}
			}
		}
		Files.createDirectory(output);
		final var parity = output.resolve(FILE);
		final var qualified = new TreeSet<String>();
		try (var out = writer(parity))
		{
			row(out, (Object[]) (composed ? CALCULATOR_COLUMNS : COLUMNS));
			for (var entry : panels.entrySet())
			{
				if (!entry.getValue().keySet().equals(Set.of(Stage.values()))
					|| entry.getValue().values().stream().anyMatch(ranks -> ranks.size() < 2)) { continue; }
				boolean matched = true;
				for (Stage stage : Stage.values())
				{
					final var choices = List.copyOf(entry.getValue().get(stage).values());
					final var first = compare(out, stage, choices.getFirst());
					final var second = compare(out, stage, choices.getLast());
					matched &= first.matches() && second.matches() && (!composed || first.calculatorChanged() || second.calculatorChanged());
				}
				if (matched) { qualified.add(entry.getKey()); }
			}
		}
		final var summary = new StringWriter();
		try (var out = new java.io.BufferedWriter(summary))
		{
			row(out, SCHEMA);
			row(out, "sourcePlan", args[2]);
			row(out, "index", field(initial, "index"));
			row(out, "catalogue", field(initial, "catalogue"));
			row(out, "environment", field(initial, "environment"));
			row(out, "reader", AcademyCampaign.trainerPin());
			row(out, "qualifiedTraitCallbacks", String.join(",", qualified));
			row(out, "scope", AcademyConditionalEffects072.traitSchema(composed), "NATIVE_LIFECYCLE_PARITY", "NO_COURSE_CREDIT");
			row(out, "originalBlind", holdoutFingerprint(originalBlind));
			row(out, "fileSha256", FILE, digest(parity));
		}
		StockCombatTrainingCapture.requireDatabaseFree();
		AcademyCourseStorage.seal(output.resolve("summary.tsv"), summary.toString(), 16 * 1024);
	}

	private static Outcome compare(java.io.BufferedWriter out, Stage stage, Witness witness) throws Exception
	{
		final var objective = witness.objective();
		final var observed = StockCombatTrainingCapture.auditBook058(objective.professions().getFirst(), objective.level(), actor ->
		{
			final var before = frame(actor, witness);
			final var info = new BuffInfo(actor, actor, witness.rank());
			final var attached = new Frame[1];
			PlayerNativeWork.run(actor, SCHEMA, () ->
			{
				if (witness.callback().calculator())
				{
					final var effect = witness.rank().getEffects(EffectScope.PASSIVE).get(witness.callback().index());
					// Isolate the admitted slot of a mixed rank and let BuffInfo execute its normal lifecycle.
					if (effect.canStart(actor, actor, witness.rank())) { info.addEffect(effect); }
				}
				else { witness.rank().applyEffectScope(EffectScope.PASSIVE, info, false, true); }
				if (info.getEffects().size() != 1) { return; }
				info.setInUse(true);
				try
				{
					info.initializeEffects();
					attached[0] = frame(actor, witness);
				}
				finally { info.stopAllEffects(SkillFinishType.SILENT, false); }
			});
			return new Transfer(before, attached[0], frame(actor, witness));
		});
		final var model = StockCombatTrainingCapture.auditBook058(objective.professions().getFirst(), objective.level(), scratch ->
		{
			final var before = frame(scratch, witness);
			final var attached = AcademyConditionalEffects072.passiveTraitState(scratch, witness.rank(), witness.callback(), observed.before().traits(), true);
			final var removed = attached.flatMap(input ->
				AcademyConditionalEffects072.passiveTraitState(scratch, witness.rank(), witness.callback(), input, false));
			final var installed = attached.map(traits -> projection(scratch, witness, traits, true)).orElse(null);
			final var settled = removed.map(traits -> projection(scratch, witness, traits, false)).orElse(null);
			require(before.equals(frame(scratch, witness)), "projection must restore the original unpublished actor");
			return new Transfer(before, installed, settled);
		});
		final boolean changed = observed.attached() != null && !observed.before().stats().equals(observed.attached().stats());
		final boolean matched = observed.attached() != null && !observed.before().traits().equals(observed.attached().traits())
			&& observed.before().stats().values().stream().allMatch(Double::isFinite)
			&& observed.attached().stats().values().stream().allMatch(Double::isFinite)
			&& observed.removed().stats().values().stream().allMatch(Double::isFinite) && model.equals(observed);
		final Object[] fields = { witness.callback().handler(), stage, objective.id(), objective.fixturePin(), rankKey(objective), pin(observed.before()),
			pin(model.attached()), pin(observed.attached()), pin(model.removed()), pin(observed.removed()), matched ? "MATCHED" : "OPEN" };
		if (witness.callback().calculator()) { row(out, java.util.stream.Stream.concat(java.util.Arrays.stream(fields), java.util.stream.Stream.of(changed)).toArray()); }
		else { row(out, fields); }
		return new Outcome(matched, changed);
	}

	private static Frame frame(Player actor, Witness witness)
	{
		return new Frame(TraitState.capture(actor), witness.callback().calculator()
			? calculator(actor, witness) : Map.of());
	}

	private static Frame projection(Player scratch, Witness witness, TraitState traits, boolean attached)
	{
		if (!witness.callback().calculator()) { return new Frame(traits, Map.of()); }
		return AcademyConditionalEffects072.passiveTraitCalculator(scratch, witness.rank(), witness.callback(), traits, attached,
			() -> calculator(scratch, witness)).map(stats -> new Frame(traits, stats)).orElse(null);
	}

	private static Map<String, Double> calculator(Player actor, Witness witness)
	{
		return AcademyPassiveStats.programSnapshot(actor, witness.rank().getEffects(EffectScope.PASSIVE)
			.get(witness.callback().index()).getFuncTemplates());
	}

	static Set<String> read(Path path, String sha, String index, String catalogue, String environment, String originalBlind, boolean calculator) throws IOException
	{
		final var proof = manifest(path, sha, SCHEMA);
		require(field(proof, "index").equals(index) && field(proof, "catalogue").equals(catalogue)
			&& field(proof, "environment").equals(environment) && field(proof, "originalBlind").equals(originalBlind)
			&& field(proof, "scope").equals(AcademyConditionalEffects072.traitSchema(calculator) + "\tNATIVE_LIFECYCLE_PARITY\tNO_COURSE_CREDIT"),
			"same stock input boundary and independent originals");
		final String declared = field(proof, "qualifiedTraitCallbacks");
		final var callbacks = declared.isEmpty() ? Set.<String>of() : Set.of(declared.split(",", -1));
		require(HANDLERS.containsAll(callbacks), "only stock trait transitions have this proof type");
		final var stages = new HashMap<String, Map<Stage, Set<String>>>();
		final var changed = new HashMap<String, Set<Stage>>();
		final var fixtures = new HashSet<String>();
		try (var in = reader(table(path, proof, FILE)))
		{
			header(in, calculator ? CALCULATOR_COLUMNS : COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == (calculator ? CALCULATOR_COLUMNS.length : COLUMNS.length) && HANDLERS.contains(f[0]), "one typed native parity row");
				if (!callbacks.contains(f[0])) { continue; }
				final var objective = AcademyObjectivePlan.decode(f[2]);
				require(objective.component() && objective.blindFixturePin().isEmpty() && objective.fixturePin().equals(f[3])
					&& f[4].equals(rankKey(objective)) && f[5].matches("[a-f0-9]{64}") && !f[5].equals(f[6])
					&& f[6].matches("[a-f0-9]{64}") && f[6].equals(f[7]) && f[8].matches("[a-f0-9]{64}") && f[8].equals(f[9])
					&& f[10].equals("MATCHED") && fixtures.add(f[3]) && stages.computeIfAbsent(f[0], unused -> new EnumMap<>(Stage.class))
						.computeIfAbsent(Stage.valueOf(f[1]), unused -> new HashSet<>()).add(f[4]),
					"distinct matching native attach and exit contrast in each phase");
				if (calculator && f[11].equals("true"))
				{ changed.computeIfAbsent(f[0], unused -> java.util.EnumSet.noneOf(Stage.class)).add(Stage.valueOf(f[1])); }
			}
		}
		require(callbacks.stream().allMatch(handler -> stages.containsKey(handler)
			&& stages.get(handler).keySet().equals(Set.of(Stage.values()))
			&& stages.get(handler).values().stream().allMatch(ranks -> ranks.size() == 2)
			&& (!calculator || changed.getOrDefault(handler, Set.of()).equals(Set.of(Stage.values())))), "two different stock ranks per independent phase");
		return callbacks;
	}

	static String originalBlind(Path references) throws IOException
	{
		final var originals = new TreeMap<String, String>();
		try (var in = reader(references))
		{
			header(in, "driver", "immutableFixturePin");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 2 && originals.putIfAbsent(f[0], f[1]) == null, "unique original holdout reference");
			}
		}
		return holdoutFingerprint(originals);
	}

	private static String holdoutFingerprint(Map<String, String> originals) throws IOException
	{
		require(originals.size() == AcademyProgram070.HOLDOUT_COUNT, "all original holdouts match");
		final var reference = new StringBuilder();
		for (var entry : originals.entrySet())
		{
			final var objective = AcademyObjectivePlan.decode(entry.getKey());
			require(objective.blindFixturePin().equals(entry.getValue()) && !objective.fixturePin().isEmpty()
				&& !objective.blindFixturePin().isEmpty(), "exact original source and independent fixture");
			reference.append(entry.getKey()).append('\t').append(objective.fixturePin()).append('\t').append(entry.getValue()).append('\n');
		}
		return PhantomCombatScenarioGenerator.digest(reference.toString());
	}

	private static String rankKey(Objective objective) { return objective.first() + ":" + objective.firstRank(); }

	private static String pin(Frame state) { return state == null ? "-" : PhantomCombatScenarioGenerator.digest(state.toString()); }

	private AcademyInitialTraitWork072() { }
}
