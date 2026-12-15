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
import java.lang.invoke.MethodHandles;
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
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.actor.instance.Servitor;
import org.l2jmobius.gameserver.model.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.item.type.ArmorType;
import org.l2jmobius.gameserver.model.itemcontainer.Inventory;
import org.l2jmobius.gameserver.model.skill.BuffInfo;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.enums.SkillFinishType;
import org.l2jmobius.gameserver.phantoms.combat.AcademyConditionalEffects072.CalculatorCallback;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Stage;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.AcademyLinked066;
import org.l2jmobius.gameserver.phantoms.player.AcademyPreparedEnchant072;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Independent parity of a stock calculator query and real BuffInfo installation on private actors. */
public final class AcademyInitialCalculatorWork072
{
	private static final String SCHEMA = "ACADEMY_INITIAL_CALCULATOR_PAYLOAD_PARITY/1";
	private static final String RESOURCE_SCHEMA = "ACADEMY_INITIAL_RESOURCE_CALCULATOR_PARITY/1";
	private static final String OWNER_RESOURCE_SCHEMA = "ACADEMY_INITIAL_RESOURCE_CALCULATOR_PARITY/2";
	private static final String LINKED_RESOURCE_SCHEMA = "ACADEMY_INITIAL_RESOURCE_CALCULATOR_PARITY/3";
	static final String LINKED_FACING_ATTACHMENT = "Buff/LINKED/FACING_ATTACHMENT_PARITY";
	private static final String FILE = "calculator-parity.tsv";
	private static final Set<String> FAMILIES = Set.of("Buff/PASSIVE", "Buff/ACTIVE", "Debuff/ACTIVE");
	private static final String[] COLUMNS = { "family", "stage", "driver", "fixture", "rank", "receiver", "input", "projected", "attached",
		"removed", "refusedExistingOwner", "result" };
	private static final String[] RESOURCE_COLUMNS = { "family", "stage", "driver", "fixture", "rank", "resource", "current", "maximum",
		"input", "projected", "attached", "removed", "effect", "refusedExistingOwner", "result" };

	private record Witness(Objective objective, Skill rank, CalculatorCallback callback)
	{
		String family() { return AcademyConditionalEffects072.calculatorFamily(callback.scope(), callback.handler()); }
		String rankKey() { return objective.first() + ":" + objective.firstRank(); }
	}
	private record Parity(boolean matches, boolean changed) { }
	private record ResourceState(double current, double maximum) { }
	private record ResourceParity(ResourceState resource, Map<String, Double> input, Map<String, Double> projected,
		Map<String, Double> attached, Map<String, Double> removed, boolean refusedInstalled)
	{
		Map<String, Double> effect()
		{
			final var changes = new TreeMap<>(attached);
			changes.replaceAll((stat, value) -> value - input.get(stat));
			return changes;
		}

		boolean matches()
		{
			return refusedInstalled && input.equals(removed) && projected.equals(attached)
				&& attached.values().stream().allMatch(Double::isFinite);
		}
	}

	public static void main(String[] args) throws Exception
	{
		try
		{
			final boolean linked = args.length == 8 && args[4].equals("--linked-facing-resources");
			final boolean active = linked || args.length == 8 && args[4].equals("--active-owner-resources");
			if (active || (args.length == 5 || args.length == 8) && args[4].equals("--current-resources"))
			{ run(java.util.Arrays.copyOf(args, 4), true, java.util.Arrays.copyOfRange(args, 5, args.length), active, linked); }
			else { run(args, false, new String[0], false, false); }
		}
		finally { ThreadPool.shutdown(); }
	}

	private static void run(String[] args, boolean resources, String[] continuation, boolean active, boolean linked) throws Exception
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
		final String originalBlindPin = PhantomCombatScenarioGenerator.digest(originalBlind.toString());
		final var contracts = AcademyInitialNativeReduction072.units(plan, initial, "MECHANICAL_LAW");
		final var recipes = AcademyInitialCurriculumFit072.readRecipeBook(table(plan, initial, AcademyInitialCurriculumFit072.RECIPES));
		final var cohorts = new TreeMap<String, Map<Stage, Map<String, Witness>>>();
		final var sourceRecipes = new java.util.HashMap<String, AcademyCampaign.Recipe>();
		final var retained = new java.util.ArrayList<String>();
		final var qualified = new TreeSet<String>();
		if (continuation.length != 0)
		{
			final var previous = AcademyCampaign.plain(Path.of(continuation[1]));
			require(previous.startsWith(root) && !previous.equals(root), "owned prior stock calculator proof");
			qualified.addAll(readResources(previous, continuation[2], field(initial, "index"), field(initial, "catalogue"),
				field(initial, "environment"), originalBlindPin));
			qualified.remove(LINKED_FACING_ATTACHMENT);
			final var prior = manifest(previous, continuation[2], resourceSchema(previous));
			require(field(prior, "sourcePlan").equals(args[2]), "retained calculator cases use the original phase assignments");
			try (var in = reader(table(previous, prior, FILE)))
			{
				header(in, RESOURCE_COLUMNS);
				for (String line; (line = in.readLine()) != null;)
				{
					final String family = line.split("\t", 2)[0];
					if (qualified.contains(family) || active && family.startsWith(linked ? "Buff/LINKED/" : "Buff/ACTIVE/"))
					{
						retained.add(line);
						if (!qualified.contains(family)) { cohorts.putIfAbsent(family, new EnumMap<>(Stage.class)); }
					}
				}
			}
			resourceCandidates(root, plan, initial, Path.of(continuation[0]), originals, qualified, cohorts, sourceRecipes, active, linked);
		}
		else
		try (var in = reader(table(plan, initial, "initial-orders.tsv")))
		{
			require(AcademyInitialCurriculum072.ORDERS.equals(in.readLine()), "sealed physical orders");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 9 && !originals.contains(f[3]), "reserve is disjoint from original holdouts");
				if (!f[1].equals("PRIMITIVE") || !f[4].equals("0")) { continue; }
				final var objective = AcademyObjectivePlan.decode(f[2]);
				if ((!resources && !AcademyInitialComposition072.ordinarySource(objective)) || !objective.fixturePin().equals(f[3])) { continue; }
				final var rank = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
				if (rank == null) { continue; }
				if (resources)
				{
					if (!rank.hasEffects(EffectScope.PASSIVE)) { continue; }
					// Any exact, already partitioned opening can exercise a declarative input.
					// Do not select a new observation panel for each value the calculator reads.
					final var effects = rank.getEffects(EffectScope.PASSIVE);
					for (int i = 0; i < effects.size(); i++)
					{
						final var callback = AcademyConditionalEffects072.calculatorCallback(rank, EffectScope.PASSIVE, i, true).orElse(null);
						if (callback == null || callback.resources().size() != 1 || !callback.handler().equals("Buff")) { continue; }
						final var witness = new Witness(objective, rank, callback);
						final var stage = cohorts.computeIfAbsent(resourceFamily(witness), unused -> new EnumMap<>(Stage.class))
							.computeIfAbsent(Stage.valueOf(f[0]), unused -> new TreeMap<>());
						stage.putIfAbsent(witness.rankKey() + "/" + objective.fixturePin(), witness);
					}
					continue;
				}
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
		try (var out = writer(file))
		{
			row(out, (Object[]) (resources ? RESOURCE_COLUMNS : COLUMNS));
			final var used = new HashSet<String>();
			final var measured = new TreeMap<String, Map<Stage, Set<String>>>();
			for (String line : retained)
			{
				final var fields = line.split("\t", 6);
				used.add(fields[3]);
				measured.computeIfAbsent(fields[0], unused -> new EnumMap<>(Stage.class))
					.computeIfAbsent(Stage.valueOf(fields[1]), unused -> new HashSet<>()).add(fields[4]);
				out.write(line);
				out.newLine();
			}
			for (var family : cohorts.entrySet())
			{
				boolean valid = true;
				for (Stage stage : Stage.values())
				{
					final var choices = family.getValue().getOrDefault(stage, Map.of()).values().stream()
						.filter(w -> !used.contains(w.objective().fixturePin())).toList();
					if (resources)
					{
						final var checked = new HashSet<>(measured.getOrDefault(family.getKey(), Map.of()).getOrDefault(stage, Set.of()));
						int attempts = 0;
						for (var candidate : choices)
						{
							if (checked.size() == 2) { break; }
							if (checked.contains(candidate.rankKey()) || used.contains(candidate.objective().fixturePin())) { continue; }
							if (active && attempts++ == 6) { break; }
							final String id = candidate.objective().id();
							final var setup = continuation.length == 0 ? recipes.get(id).originalRecipe() : sourceRecipes.get(id);
							if (resourceSample(out, stage, candidate, setup))
							{
								used.add(candidate.objective().fixturePin());
								checked.add(candidate.rankKey());
							}
						}
						valid &= checked.size() == 2;
						continue;
					}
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
			row(out, linked ? LINKED_RESOURCE_SCHEMA : active ? OWNER_RESOURCE_SCHEMA : resources ? RESOURCE_SCHEMA : SCHEMA);
			for (String key : List.of("index", "catalogue", "environment")) { row(out, key, field(initial, key)); }
			row(out, "sourcePlan", args[2]);
			row(out, "reader", AcademyCampaign.trainerPin());
			row(out, "scope", resources ? AcademyConditionalEffects072.RESOURCE_CALCULATOR_PAYLOAD : AcademyConditionalEffects072.CALCULATOR_PAYLOAD,
				"ADMITTED_SLOT_ONLY", "NO_COURSE_CREDIT");
			row(out, "originalBlind", originalBlindPin);
			if (continuation.length != 0) { row(out, "retainedCalculatorProof", continuation[2]); }
			row(out, "qualified", String.join(",", qualified));
			row(out, "fileSha256", FILE, digest(file));
		}
		StockCombatTrainingCapture.requireDatabaseFree();
		AcademyCourseStorage.seal(output.resolve("summary.tsv"), summary.toString(), 16 * 1024);
	}

	private static String resourceFamily(Witness witness)
	{
		if (AcademyConditionalEffects072.linkedFacingScope(witness.rank(), witness.callback().scope()))
		{ return "Buff/LINKED/" + witness.callback().resources().iterator().next(); }
		return witness.family() + "/" + witness.callback().resources().iterator().next();
	}

	private static void resourceCandidates(Path root, Path plan, List<String> initial, Path programme, Set<String> originals, Set<String> qualified,
		Map<String, Map<Stage, Map<String, Witness>>> cohorts, Map<String, AcademyCampaign.Recipe> recipes, boolean active, boolean linked)
		throws IOException
	{
		final var phaseAssignments = new TreeMap<String, Stage>();
		try (var in = reader(table(plan, initial, "phase-assignments.tsv")))
		{
			header(in, "fixture", "originalStage", "reservedStage");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 3 && phaseAssignments.putIfAbsent(f[0], Stage.valueOf(f[2])) == null, "unique sealed phase assignment");
			}
		}
		final var issued = AcademyInitialEvidence072.issued(root);
		final var byRank = new java.util.HashMap<String, List<CalculatorCallback>>();
		final var baseline = AcademyProgram070.visitDriverRecipes(programme, objective ->
		{
			if (!objective.component() || !objective.single()
				|| active && (!AcademyInitialComposition072.ordinarySource(objective)
					|| objective.firstRank() >= 100 && objective.firstRank() % 100 != 1)
				|| originals.contains(objective.fixturePin())
				|| issued.containsKey(objective.fixturePin()) || !objective.blindFixturePin().isEmpty()) { return false; }
			return !byRank.computeIfAbsent(objective.first() + ":" + objective.firstRank(), unused ->
			{
				final var rank = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
				if (rank == null) { return List.of(); }
				final var callbacks = new java.util.ArrayList<CalculatorCallback>();
				for (var scope : active ? List.of(EffectScope.SELF, EffectScope.GENERAL) : List.of(EffectScope.PASSIVE))
				{
					if (!rank.hasEffects(scope) || !(linked ? AcademyConditionalEffects072.linkedFacingScope(rank, scope)
						: AcademyConditionalEffects072.ownerResourceScope(rank, scope))) { continue; }
					for (int i = 0; i < rank.getEffects(scope).size(); i++)
					{
						final var callback = AcademyConditionalEffects072.calculatorCallback(rank, scope, i, true).orElse(null);
						if (callback == null || callback.resources().size() != 1 || !callback.handler().equals("Buff")) { continue; }
						if (linked && !callback.resources().contains(AcademyPassiveStats.Resource.FACING)) { continue; }
						if (!qualified.contains(resourceFamily(new Witness(objective, rank, callback)))) { callbacks.add(callback); }
					}
				}
				return List.copyOf(callbacks);
			}).isEmpty();
		}, (objective, recipe) ->
		{
			if (recipe == null || recipe.setup() == null || !objective.matchesFixture(recipe)
				|| !AcademyInitialComposition072.ordinaryScene(recipe.setup())) { return; }
			final String fixture = objective.fixturePin();
			final Stage stage = phaseAssignments.getOrDefault(fixture, AcademyInitialCurriculum072.stage(fixture));
			final var rank = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
			for (var callback : byRank.get(objective.first() + ":" + objective.firstRank()))
			{
				final var witness = new Witness(objective, rank, callback);
				cohorts.computeIfAbsent(resourceFamily(witness), unused -> new EnumMap<>(Stage.class))
					.computeIfAbsent(stage, unused -> new TreeMap<>()).putIfAbsent(witness.rankKey() + "/" + fixture, witness);
			}
			recipes.put(objective.id(), recipe);
		});
		require(baseline.index().equals(field(initial, "index")), "additional calculator inputs use the accepted index");
	}

	private static boolean resourceSample(BufferedWriter out, Stage stage, Witness witness, AcademyCampaign.Recipe recipe) throws Exception
	{
		final var objective = witness.objective();
		final List<ResourceParity> paired;
		try
		{
			paired = AcademyActors.readDetachedPassiveOwner(recipe, objective.distance(), objective.weaponFamily(), null, actor ->
				StockCombatTrainingCapture.auditBook058(objective.professions().getFirst(), objective.level(),
					target -> ownerResourceParity(witness, actor, target)));
		}
		catch (AcademyActors.Unsupported unavailable)
		{
			if (unavailable.getSuppressed().length != 0) { throw unavailable; }
			return false;
		}
		if (paired.isEmpty()) { return false; }
		require(paired.stream().allMatch(ResourceParity::matches), "counterexample to stock resource calculator " + witness.rankKey());
		final var low = paired.getFirst().resource();
		final var high = paired.getLast().resource();
		if (low.maximum() <= 0 || low.maximum() != high.maximum() || low.current() / low.maximum() >= 0.1
			|| high.current() / high.maximum() <= 0.9 || paired.getFirst().effect().equals(paired.getLast().effect())) { return false; }
		final String family = resourceFamily(witness);
		for (var sample : paired)
		{
			row(out, family, stage, objective.id(), objective.fixturePin(), witness.rankKey(), witness.callback().resources().iterator().next(),
				Double.toHexString(sample.resource().current()), Double.toHexString(sample.resource().maximum()),
				pin(sample.input()), pin(sample.projected()), pin(sample.attached()), pin(sample.removed()), pin(sample.effect()),
				sample.refusedInstalled(), "MATCHED");
		}
		return true;
	}

	private static List<ResourceParity> ownerResourceParity(Witness witness, Player owner, Player target) throws ReflectiveOperationException
	{
		final var rank = witness.rank();
		if (rank.isPassive() || rank.getLevel() < 100) { return evaluateResource(witness, owner, target); }
		final var initial = owner.getKnownSkill(rank.getId());
		final var path = AcademyPreparedEnchant072.forecast(owner, rank);
		if (initial == null || !path.available() || path.steps().size() != 1 || path.success() <= 0) { return List.of(); }
		PlayerNativeWork.run(owner, OWNER_RESOURCE_SCHEMA, () -> owner.addSkill(rank, false));
		try { return evaluateResource(witness, owner, target); }
		finally { PlayerNativeWork.run(owner, OWNER_RESOURCE_SCHEMA, () -> owner.addSkill(initial, false)); }
	}

	private static List<ResourceParity> evaluateResource(Witness witness, Player owner, Player target) throws ReflectiveOperationException
	{
		if (!AcademyConditionalEffects072.linkedFacingScope(witness.rank(), witness.callback().scope()))
		{ return resourceParity(witness, owner, target); }
		if (owner.getKnownSkill(witness.rank().getId()) != witness.rank() || owner.getSummon() != null) { return List.of(); }
		final var source = owner.getSkills().values().stream().sorted(java.util.Comparator.comparingInt(Skill::getId))
			.filter(skill -> AcademyLinked066.servitor(skill) != null).findFirst().orElse(null);
		if (source == null) { return List.of(); }
		final var recipient = new Servitor(AcademyLinked066.servitor(source), owner);
		final var effect = witness.rank().getEffects(witness.callback().scope()).get(witness.callback().index());
		final var paired = new java.util.ArrayList<ResourceParity>();
		try
		{
			recipient.setReferenceSkill(source);
			recipient.setXYZ(owner.getX(), owner.getY(), owner.getZ());
			recipient.fullRestore();
			owner.setPet(recipient);
			target.setXYZ(recipient.getX() + witness.objective().distance(), recipient.getY(), recipient.getZ());
			final Supplier<Map<String, Double>> read = () -> AcademyPassiveStats.programSnapshot(recipient, effect.getFuncTemplates(), target);
			for (int facing : List.of(32768, 0))
			{
				target.setHeading((recipient.calculateHeadingTo(target) + facing) & 0xffff);
				final var state = new ResourceState(recipient.isBehind(target) ? 1 : 0, 1);
				final var sample = compareResource(witness, owner, recipient, state, read);
				if (sample == null) { return List.of(); }
				paired.add(sample);
			}
			return List.copyOf(paired);
		}
		finally
		{
			owner.setPet(null);
			recipient.deleteMe();
		}
	}

	private static ResourceParity compareResource(Witness witness, Player source, Creature recipient, ResourceState resource,
		Supplier<Map<String, Double>> read)
	{
		final var rank = witness.rank();
		final var callback = witness.callback();
		final var effect = rank.getEffects(callback.scope()).get(callback.index());
		final var before = read.get();
		final var candidate = AcademyMechanisticModel.admittedCalculator(source, recipient, rank, callback, read).orElseThrow();
		if (!effect.canStart(source, recipient, rank)) { return null; }
		final var info = new BuffInfo(source, recipient, rank);
		info.addEffect(effect);
		info.setInUse(true);
		final Map<String, Double> attached;
		final boolean refusedInstalled;
		try
		{
			info.initializeEffects();
			attached = read.get();
			refusedInstalled = AcademyMechanisticModel.admittedCalculator(source, recipient, rank, callback, read).isEmpty();
		}
		finally { info.stopAllEffects(SkillFinishType.SILENT, false); }
		return new ResourceParity(resource, before, candidate, attached, read.get(), refusedInstalled);
	}

	private static List<ResourceParity> resourceParity(Witness witness, Player actor, Player target) throws ReflectiveOperationException
	{
		final var paired = new java.util.ArrayList<ResourceParity>();
		final var rank = witness.rank();
		final var callback = witness.callback();
		final var resource = callback.resources().iterator().next();
		final var effect = rank.getEffects(callback.scope()).get(callback.index());
		final Supplier<Map<String, Double>> read = () -> AcademyPassiveStats.programSnapshot(actor, effect.getFuncTemplates(), target);
		final var move = resource == AcademyPassiveStats.Resource.LOCOMOTION
			? MethodHandles.privateLookupIn(Creature.class, MethodHandles.lookup()).findVarHandle(Creature.class, "_move", Creature.MoveData.class)
			: null;
		PlayerNativeWork.run(actor, RESOURCE_SCHEMA, () ->
		{
			if (actor.getKnownSkill(rank.getId()) != rank) { return; }
			actor.removeSkill(rank, false, true);
			final var saved = resource(actor, target, resource);
			try
			{
				final var inventory = actor.getInventory();
				final var chest = inventory.getPaperdollItem(Inventory.PAPERDOLL_CHEST);
				final var legs = inventory.getPaperdollItem(Inventory.PAPERDOLL_LEGS);
				final var robe = resource == AcademyPassiveStats.Resource.NEGATED_GEAR ? resourceRobe(actor) : null;
				target.setXYZ(actor.getX() + witness.objective().distance(), actor.getY(), actor.getZ());
				for (double fraction : List.of(0.05, 0.95))
				{
					if (move != null) { move.set(actor, fraction > 0.5 ? new Creature.MoveData() : null); }
					switch (resource)
					{
						case HP, MP, CP -> setResource(actor, resource, saved.maximum() * fraction);
						case RESTING -> actor.setSitting(fraction > 0.5);
						case LOCOMOTION -> { if (fraction > 0.5) { actor.setRunning(); } else { actor.setWalking(); } }
						case FACING -> target.setHeading((actor.calculateHeadingTo(target) + (fraction > 0.5 ? 0 : 32768)) & 0xffff);
						case NEGATED_GEAR ->
						{
							if (fraction > 0.5) { inventory.equipItem(robe); }
							else
							{
								inventory.unEquipItemInSlot(Inventory.PAPERDOLL_CHEST);
								inventory.unEquipItemInSlot(Inventory.PAPERDOLL_LEGS);
							}
						}
					}
					final var state = resource(actor, target, resource);
					final var sample = compareResource(witness, actor, actor, state, read);
					if (sample == null || !state.equals(resource(actor, target, resource))) { paired.clear(); return; }
					paired.add(sample);
				}
				if (robe != null)
				{
					inventory.unEquipItemInSlot(Inventory.PAPERDOLL_CHEST);
					if (chest != null) { inventory.equipItem(chest); }
					if (legs != null) { inventory.equipItem(legs); }
				}
			}
			finally
			{
				if (move != null) { move.set(actor, null); actor.setWalking(); }
				if (resource == AcademyPassiveStats.Resource.RESTING) { actor.setSitting(saved.current() != 0); }
				if (saved.maximum() > 1) { setResource(actor, resource, saved.current()); }
				actor.addSkill(rank, false);
			}
		});
		return List.copyOf(paired);
	}

	private static Item resourceRobe(Player actor)
	{
		// A real one-piece cloth item furnishes the second paperdoll in this calculator contrast.
		final int cottonRobe = 427;
		if (ItemData.getInstance().getTemplate(cottonRobe).getItemType() != ArmorType.MAGIC)
		{ throw new IllegalStateException("unexpected stock cloth fixture"); }
		final var robe = new Item(cottonRobe) { @Override public void updateDatabase(boolean force) { } };
		robe.setCount(1);
		if (actor.getInventory().addItem(ItemProcessType.REWARD, robe, actor, null) != robe)
		{ throw new IllegalStateException("private calculator paperdoll rejected cloth fixture"); }
		return robe;
	}

	private static ResourceState resource(Player actor, Player target, AcademyPassiveStats.Resource resource)
	{
		return switch (resource)
		{
			case HP -> new ResourceState(actor.getCurrentHp(), actor.getMaxHp());
			case MP -> new ResourceState(actor.getCurrentMp(), actor.getMaxMp());
			case CP -> new ResourceState(actor.getCurrentCp(), actor.getMaxCp());
			case RESTING -> new ResourceState(actor.isSitting() ? 1 : 0, 1);
			case LOCOMOTION -> new ResourceState(actor.isMoving() && actor.isRunning() ? 1 : 0, 1);
			case FACING -> new ResourceState(actor.isBehind(target) ? 1 : 0, 1);
			case NEGATED_GEAR ->
			{
				final var armor = actor.getInventory().getPaperdollItem(Inventory.PAPERDOLL_CHEST);
				yield new ResourceState(armor != null && armor.getTemplate().getItemType() == ArmorType.MAGIC ? 1 : 0, 1);
			}
		};
	}

	private static void setResource(Player actor, AcademyPassiveStats.Resource resource, double amount)
	{
		switch (resource)
		{
			case HP -> actor.setCurrentHp(amount);
			case MP -> actor.setCurrentMp(amount);
			case CP -> actor.setCurrentCp(amount);
			default -> throw new IllegalArgumentException("not a resource " + resource);
		}
		actor.getStatus().stopHpMpRegeneration();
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

	static Set<String> readResources(Path path, String sha, String index, String catalogue, String environment, String originalBlind)
		throws IOException
	{
		final String schema = resourceSchema(path);
		final var proof = manifest(path, sha, schema);
		require(field(proof, "index").equals(index) && field(proof, "catalogue").equals(catalogue)
			&& field(proof, "environment").equals(environment) && field(proof, "originalBlind").equals(originalBlind)
			&& field(proof, "scope").equals(AcademyConditionalEffects072.RESOURCE_CALCULATOR_PAYLOAD + "\tADMITTED_SLOT_ONLY\tNO_COURSE_CREDIT"),
			"exact independent resource calculator evidence");
		final String declared = field(proof, "qualified");
		final var qualified = declared.isEmpty() ? Set.<String>of() : Set.of(declared.split(",", -1));
		final var phases = new TreeMap<String, Map<Stage, Set<String>>>();
		final var fixtures = new HashSet<String>();
		try (var in = reader(table(path, proof, FILE)))
		{
			header(in, RESOURCE_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final var low = resourceRow(line);
				final var high = resourceRow(in.readLine());
				final var objective = AcademyObjectivePlan.decode(low[2]);
				final var stage = Stage.valueOf(low[1]);
				final boolean activeFamily = !RESOURCE_SCHEMA.equals(schema) && low[0].equals("Buff/ACTIVE/" + low[5]);
				final boolean linkedFamily = LINKED_RESOURCE_SCHEMA.equals(schema) && low[0].equals("Buff/LINKED/FACING") && low[5].equals("FACING");
				require(java.util.Arrays.equals(low, 0, 6, high, 0, 6)
					&& (low[0].equals("Buff/PASSIVE/" + low[5]) || (activeFamily || linkedFamily) && AcademyInitialComposition072.ordinarySource(objective))
					&& AcademyPassiveStats.Resource.valueOf(low[5]).name().equals(low[5])
					&& objective.blindFixturePin().isEmpty() && objective.fixturePin().equals(low[3])
					&& low[4].equals(objective.first() + ":" + objective.firstRank()) && fixtures.add(low[3])
					&& low[7].equals(high[7]) && Double.valueOf(low[6]) / Double.valueOf(low[7]) < 0.1
					&& Double.valueOf(high[6]) / Double.valueOf(high[7]) > 0.9 && !low[12].equals(high[12]),
					"two real resource states of one independent rank and fixture");
				require(phases.computeIfAbsent(low[0], unused -> new EnumMap<>(Stage.class))
					.computeIfAbsent(stage, unused -> new HashSet<>()).add(low[4]), "distinct ranks within each calculator phase");
			}
		}
		require(qualified.stream().allMatch(family -> phases.containsKey(family) && phases.get(family).keySet().equals(Set.of(Stage.values()))
			&& phases.get(family).values().stream().allMatch(skills -> skills.size() == 2)),
			"all qualified resource families have independent native phase contrasts");
		if (LINKED_RESOURCE_SCHEMA.equals(schema) && qualified.contains("Buff/ACTIVE/FACING")
			&& phases.getOrDefault("Buff/LINKED/FACING", Map.of()).values().stream().anyMatch(ranks -> ranks.size() == 2))
		{
			// This attests the receiver-specific attachment path. It does not qualify a linked outcome law.
			final var componentProofs = new TreeSet<>(qualified);
			componentProofs.add(LINKED_FACING_ATTACHMENT);
			return Set.copyOf(componentProofs);
		}
		return qualified;
	}

	private static String resourceSchema(Path path) throws IOException
	{
		try (var in = reader(AcademyCampaign.plain(path.resolve("summary.tsv"))))
		{
			final String schema = in.readLine();
			require(RESOURCE_SCHEMA.equals(schema) || OWNER_RESOURCE_SCHEMA.equals(schema) || LINKED_RESOURCE_SCHEMA.equals(schema),
				"known resource calculator proof schema");
			return schema;
		}
	}

	private static String[] resourceRow(String line) throws IOException
	{
		require(line != null, "paired native resource evidence");
		final var f = line.split("\t", -1);
		require(f.length == RESOURCE_COLUMNS.length && f[6].matches("0x[01]\\.[0-9a-f]+p-?[0-9]+")
			&& f[7].matches("0x1\\.[0-9a-f]+p-?[0-9]+") && Double.valueOf(f[7]) > 0 && Double.isFinite(Double.valueOf(f[7]))
			&& Double.isFinite(Double.valueOf(f[6])) && f[8].equals(f[11]) && f[9].equals(f[10])
			&& java.util.Arrays.stream(f, 8, 13).allMatch(pin -> pin.matches("[a-f0-9]{64}")) && f[13].equals("true")
			&& f[14].equals("MATCHED"), "native calculator attachment, projection and reversal agree");
		return f;
	}

	private static String pin(Map<String, Double> state) { return PhantomCombatScenarioGenerator.digest(new TreeMap<>(state).toString()); }

	private AcademyInitialCalculatorWork072() { }
}
