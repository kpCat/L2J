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
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Supplier;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.skill.BuffInfo;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.enums.SkillFinishType;
import org.l2jmobius.gameserver.phantoms.combat.AcademyConditionalEffects072.CalculatorCallback;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Stage;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Independent parity of a stock calculator query and real BuffInfo installation on private actors. */
public final class AcademyInitialCalculatorWork072
{
	private static final String SCHEMA = "ACADEMY_INITIAL_CALCULATOR_PAYLOAD_PARITY/1";
	private static final String FILE = "calculator-parity.tsv";
	private static final Set<String> FAMILIES = Set.of("Buff/PASSIVE", "Buff/ACTIVE", "Debuff/ACTIVE");
	private static final String[] COLUMNS = { "family", "stage", "driver", "fixture", "rank", "receiver", "input", "projected", "attached",
		"removed", "refusedExistingOwner", "result" };

	private record Witness(Objective objective, Skill rank, CalculatorCallback callback)
	{
		String family() { return AcademyConditionalEffects072.calculatorFamily(callback.scope(), callback.handler()); }
		String rankKey() { return objective.first() + ":" + objective.firstRank(); }
	}
	private record Parity(boolean matches, boolean changed) { }

	public static void main(String[] args) throws Exception
	{
		try { run(args); }
		finally { ThreadPool.shutdown(); }
	}

	private static void run(String[] args) throws Exception
	{
		require(args.length == 4 && args[3].matches("[a-z][a-z0-9-]{0,39}")
			&& Boolean.getBoolean("phantom.academy.standalone") && !Boolean.getBoolean("phantom.academy.live"),
			"<owned run> <initial plan> <SHA> <new output>");
		final var root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final var plan = AcademyCampaign.plain(Path.of(args[1]));
		final var stock = Path.of(".").toRealPath();
		final var output = root.resolve(args[3]);
		final var initial = manifest(plan, args[2], AcademyInitialCurriculum072.SCHEMA);
		final var environment = field(initial, "environment").split("\t", -1);
		require(plan.startsWith(root) && stock.startsWith(root) && !stock.equals(root) && Files.notExists(output, NOFOLLOW_LINKS)
			&& environment.length == 3 && environment[0].equals(AcademyKnowledge.enginePin()), "exact stock and new isolated result");
		AcademyCampaign.loadCatalogueStock(stock, true);
		require(environment[1].equals(AcademyKnowledge.stockPin(stock, true)), "exact callback script and configuration fingerprint");
		final var originals = new HashSet<String>();
		final var originalRefs = new TreeMap<String, String>();
		try (var in = reader(table(plan, initial, "original-blind.tsv")))
		{
			header(in, "driver", "fitFixture", "blindFixture", "jobsPerStage");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(originals.add(f[1]) && originals.add(f[2]) && originalRefs.putIfAbsent(f[0], f[2]) == null
					&& f[1].equals(AcademyObjectivePlan.decode(f[0]).fixturePin()) && f[2].equals(AcademyObjectivePlan.decode(f[0]).blindFixturePin()),
					"immutable disjoint original inputs");
			}
		}
		require(originalRefs.size() == AcademyProgram070.HOLDOUT_COUNT, "exact independent original bank");
		final var originalBlind = new StringBuilder();
		for (var entry : originalRefs.entrySet())
		{ originalBlind.append(entry.getKey()).append('\t').append(AcademyObjectivePlan.decode(entry.getKey()).fixturePin())
			.append('\t').append(entry.getValue()).append('\n'); }
		final var contracts = AcademyInitialNativeReduction072.units(plan, initial, "MECHANICAL_LAW");
		final var recipes = AcademyInitialCurriculumFit072.readRecipeBook(table(plan, initial, AcademyInitialCurriculumFit072.RECIPES));
		final var cohorts = new TreeMap<String, Map<Stage, Map<String, Witness>>>();
		try (var in = reader(table(plan, initial, "initial-orders.tsv")))
		{
			require(AcademyInitialCurriculum072.ORDERS.equals(in.readLine()), "sealed physical orders");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 9 && !originals.contains(f[3]), "reserve is disjoint from original holdouts");
				if (!f[1].equals("PRIMITIVE") || !f[4].equals("0")) { continue; }
				final var objective = AcademyObjectivePlan.decode(f[2]);
				if (!AcademyInitialComposition072.ordinarySource(objective) || !objective.fixturePin().equals(f[3])) { continue; }
				final var rank = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
				if (rank == null) { continue; }
				for (String id : f[8].split(",", -1))
				{
					final String contract = contracts.getOrDefault(id, "");
					if (!contract.contains("/Buff/") && !contract.contains("/Debuff/")) { continue; }
					final var slots = AcademyInitialObservedLaw072.slots(contract, objective);
					if (slots.size() != 1) { continue; }
					final var slot = slots.values().iterator().next();
					final var callback = AcademyConditionalEffects072.calculatorCallback(rank, slot.scope(), slot.inScope()).orElse(null);
					if (callback == null) { continue; }
					final var witness = new Witness(objective, rank, callback);
					if (!FAMILIES.contains(witness.family())) { continue; }
					cohorts.computeIfAbsent(witness.family(), unused -> new EnumMap<>(Stage.class))
						.computeIfAbsent(Stage.valueOf(f[0]), unused -> new TreeMap<>()).putIfAbsent(witness.rankKey(), witness);
				}
			}
		}
		Files.createDirectory(output);
		final var file = output.resolve(FILE);
		final var qualified = new TreeSet<String>();
		try (var out = writer(file))
		{
			row(out, (Object[]) COLUMNS);
			final var used = new HashSet<String>();
			for (var family : cohorts.entrySet())
			{
				boolean valid = true;
				for (Stage stage : Stage.values())
				{
					final var choices = family.getValue().getOrDefault(stage, Map.of()).values().stream()
						.filter(w -> !used.contains(w.objective().fixturePin())).toList();
					if (choices.size() < 2) { valid = false; continue; }
					final var first = choices.getFirst();
					var second = choices.getLast();
					int npc = 0;
					if (family.getKey().equals("Debuff/ACTIVE"))
					{
						for (var candidate : choices.reversed())
						{
							if (candidate == first || candidate.callback().scope() == EffectScope.SELF) { continue; }
							final var setup = recipes.get(candidate.objective().id()).originalRecipe().setup();
							if (setup == null) { continue; }
							final var template = setup.npcs().stream().map(n -> NpcData.getInstance().getTemplate(n.id()))
								.filter(t -> t != null && t.isType("Monster")).findFirst().orElse(null);
							if (template == null) { continue; }
							second = candidate;
							npc = template.getId();
							break;
						}
						if (npc == 0) { valid = false; continue; }
					}
					used.add(first.objective().fixturePin());
					used.add(second.objective().fixturePin());
					final var one = sample(out, stage, first, 0);
					final var two = sample(out, stage, second, npc);
					valid &= one.matches() && two.matches() && (one.changed() || two.changed());
				}
				if (valid) { qualified.add(family.getKey()); }
			}
		}
		final var summary = new StringWriter();
		try (var out = new BufferedWriter(summary))
		{
			row(out, SCHEMA);
			for (String key : List.of("index", "catalogue", "environment")) { row(out, key, field(initial, key)); }
			row(out, "sourcePlan", args[2]);
			row(out, "reader", AcademyCampaign.trainerPin());
			row(out, "scope", AcademyConditionalEffects072.CALCULATOR_PAYLOAD, "ADMITTED_SLOT_ONLY", "NO_COURSE_CREDIT");
			row(out, "originalBlind", PhantomCombatScenarioGenerator.digest(originalBlind.toString()));
			row(out, "qualified", String.join(",", qualified));
			row(out, "fileSha256", FILE, digest(file));
		}
		StockCombatTrainingCapture.requireDatabaseFree();
		AcademyCourseStorage.seal(output.resolve("summary.tsv"), summary.toString(), 16 * 1024);
	}

	private static Parity sample(BufferedWriter out, Stage stage, Witness witness, int npc) throws Exception
	{
		final var objective = witness.objective();
		final int profession = objective.professions().getFirst(), level = objective.level();
		return StockCombatTrainingCapture.auditBook058(profession, level, source ->
		{
			if (witness.callback().scope() == EffectScope.PASSIVE || witness.callback().scope() == EffectScope.SELF)
			{ return compare(out, stage, witness, source, source); }
			if (npc == 0)
			{ return StockCombatTrainingCapture.auditBook058(profession, level, recipient -> compare(out, stage, witness, source, recipient)); }
			final var template = NpcData.getInstance().getTemplate(npc);
			require(template != null && template.isType("Monster"), "ordinary stock monster calculator witness");
			final var recipient = new Monster(template);
			try
			{
				recipient.setCurrentHpMp(recipient.getMaxHp(), recipient.getMaxMp());
				return compare(out, stage, witness, source, recipient);
			}
			finally { recipient.deleteMe(); }
		});
	}

	private static Parity compare(BufferedWriter out, Stage stage, Witness witness, Player source, Creature recipient) throws IOException
	{
		final var rank = witness.rank();
		final var callback = witness.callback();
		final var effect = rank.getEffects(callback.scope()).get(callback.index());
		final Player workOwner = recipient instanceof Player player ? player : source;
		final String receiver = recipient instanceof Player ? "PLAYER" : "NPC";
		final Supplier<Map<String, Double>> read = () -> AcademyPassiveStats.programSnapshot(recipient, effect.getFuncTemplates());
		final var nativeState = new java.util.ArrayList<Map<String, Double>>();
		final var rejectsInstalled = new boolean[1];
		PlayerNativeWork.run(workOwner, SCHEMA, () ->
		{
			if (rank.isPassive() && recipient instanceof Player player && player.getKnownSkill(rank.getId()) != null)
			{ player.removeSkill(player.getKnownSkill(rank.getId()), false, true); }
			final var before = read.get();
			final var model = AcademyMechanisticModel.admittedCalculator(source, recipient, rank, callback, read).orElseGet(Map::of);
			final var info = new BuffInfo(source, recipient, rank);
			if (!before.equals(read.get()) || !effect.canStart(source, recipient, rank)) { return; }
			info.addEffect(effect);
			info.setInUse(true);
			try
			{
				info.initializeEffects();
				nativeState.addAll(List.of(before, model, read.get()));
				rejectsInstalled[0] = AcademyMechanisticModel.admittedCalculator(source, recipient, rank, callback, read).isEmpty();
			}
			finally { info.stopAllEffects(SkillFinishType.SILENT, false); }
			nativeState.add(read.get());
		});
		if (nativeState.isEmpty())
		{
			row(out, witness.family(), stage, witness.objective().id(), witness.objective().fixturePin(), witness.rankKey(),
				receiver, "-", "-", "-", "-", false, "OPEN");
			return new Parity(false, false);
		}
		final var before = nativeState.get(0);
		final var projected = nativeState.get(1);
		final var attached = nativeState.get(2);
		final var removed = nativeState.get(3);
		final boolean matches = before.equals(removed) && projected.equals(attached)
			&& attached.values().stream().allMatch(Double::isFinite) && rejectsInstalled[0] && before.equals(read.get());
		row(out, witness.family(), stage, witness.objective().id(), witness.objective().fixturePin(), witness.rankKey(),
			receiver, pin(before), pin(projected), pin(attached), pin(removed), rejectsInstalled[0], matches ? "MATCHED" : "OPEN");
		return new Parity(matches, !before.equals(attached));
	}

	static Set<String> read(Path path, String sha, String index, String catalogue, String environment, String originalBlind) throws IOException
	{
		final var proof = manifest(path, sha, SCHEMA);
		require(field(proof, "index").equals(index) && field(proof, "catalogue").equals(catalogue)
			&& field(proof, "environment").equals(environment) && field(proof, "originalBlind").equals(originalBlind)
			&& field(proof, "scope").equals(AcademyConditionalEffects072.CALCULATOR_PAYLOAD + "\tADMITTED_SLOT_ONLY\tNO_COURSE_CREDIT"),
			"exact independent stock calculator evidence");
		final var declared = field(proof, "qualified");
		final var qualified = declared.isEmpty() ? Set.<String>of() : Set.of(declared.split(",", -1));
		require(FAMILIES.containsAll(qualified), "known declarative calculator families");
		final var phases = new TreeMap<String, Map<Stage, Set<String>>>();
		final var changed = new TreeMap<String, Set<Stage>>();
		final var npc = new HashSet<Stage>();
		final var fixtures = new HashSet<String>();
		try (var in = reader(table(path, proof, FILE)))
		{
			header(in, COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == COLUMNS.length && FAMILIES.contains(f[0]), "one attributed calculator contrast");
				if (!qualified.contains(f[0])) { continue; }
				final var objective = AcademyObjectivePlan.decode(f[2]);
				final var stage = Stage.valueOf(f[1]);
				require(AcademyInitialComposition072.ordinarySource(objective) && objective.blindFixturePin().isEmpty()
					&& objective.fixturePin().equals(f[3]) && f[4].equals(objective.first() + ":" + objective.firstRank()) && fixtures.add(f[3])
					&& Set.of("PLAYER", "NPC").contains(f[5]) && f[6].matches("[a-f0-9]{64}") && f[7].matches("[a-f0-9]{64}")
					&& f[6].equals(f[9]) && f[7].equals(f[8]) && f[10].equals("true") && f[11].equals("MATCHED")
					&& phases.computeIfAbsent(f[0], unused -> new EnumMap<>(Stage.class))
						.computeIfAbsent(stage, unused -> new HashSet<>()).add(f[4]), "matching projection, installed state and reversal");
				if (!f[6].equals(f[7])) { changed.computeIfAbsent(f[0], unused -> new HashSet<>()).add(stage); }
				if (f[0].equals("Debuff/ACTIVE") && f[5].equals("NPC")) { npc.add(stage); }
			}
		}
		require(qualified.stream().allMatch(family -> phases.containsKey(family) && phases.get(family).keySet().equals(Set.of(Stage.values()))
			&& phases.get(family).values().stream().allMatch(ranks -> ranks.size() == 2)
			&& changed.getOrDefault(family, Set.of()).equals(Set.of(Stage.values())))
			&& (!qualified.contains("Debuff/ACTIVE") || npc.equals(Set.of(Stage.values()))), "independent ranks and phases for each certified family");
		return qualified;
	}

	private static String pin(Map<String, Double> state) { return PhantomCombatScenarioGenerator.digest(new TreeMap<>(state).toString()); }

	private AcademyInitialCalculatorWork072() { }
}
