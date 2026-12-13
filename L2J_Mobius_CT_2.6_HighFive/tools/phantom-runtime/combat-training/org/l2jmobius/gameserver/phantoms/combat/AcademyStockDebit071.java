package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.function.BiFunction;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;

import org.l2jmobius.gameserver.config.custom.ClassBalanceConfig;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.model.itemcontainer.Inventory;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace.Atom;
import org.l2jmobius.gameserver.model.item.type.EtcItemType;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Result;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.w3c.dom.Element;

/** Conditional stock dependencies for a successful private Player cast. */
public final class AcademyStockDebit071
{
	static final String MANIFEST_069 = "f75a1c96ad067f46f11d073d607067472c6c13562446ee46d9693ba191268a3b";
	static final String TERMINAL_069 = "1ea8a26e6e975932ec434c6973fb40ca71f89b5bf060b813c091d6ec2426ef7c";
	private static final String SCHEMA = "ACADEMY_071_CAST_ITEM_DEBIT/2";
	static final String EXACT = "STOCK_EXACT";
	static final String CLOCK_COMPONENT = "-1:INTRINSIC:Cast:CLOCK:REUSE_MS:OWNER";
	static final String SOUL_COMPONENT = "-1:INTRINSIC:Cast:DEBIT:SOUL_COST:OWNER";
	private static final String NATIVE_DEBIT = "\tINTRINSIC\tCast\tDEBIT\tITEM_COST_";
	private static final String CLOCK_SCHEMA = "ACADEMY_071_STATIC_OWNER_REUSE/1";
	private static final String NATIVE_CLOCK = "\tINTRINSIC\tCast\tCLOCK\tREUSE_MS\t";
	private static final String SOUL_SCHEMA = "ACADEMY_072_FULL_SOUL_DEBIT/1";
	private static final String LOADED_DEBIT = "ACADEMY_072_LOADED_ITEM_DEBIT/1";
	private static final String LOADED_CLOCK = "ACADEMY_072_LOADED_STATIC_REUSE/1";
	private static final String NATIVE_SOUL = "\tINTRINSIC\tCast\tDEBIT\tSOUL_COST\t";
	private static final String PROJECTILE_SCHEMA = "ACADEMY_072_OWNER_PROJECTILE_DEBIT/1";
	private static final String PROJECTILE_COMPONENT = "!-1:INTRINSIC:BasicAttack:DEBIT:";
	static final String SETTLEMENT_SCHEMA = "ACADEMY_072_BASIC_SETTLEMENT_VALUE/1";
	static final String SETTLEMENT_VALUE = "STOCK_SETTLEMENT_PAYLOAD";
	static final String SETTLEMENT_COMPONENT = "!-1:INTRINSIC:BasicAttack:HIT:";
	private record Rank(int skill, int rank) { }
	record Debit(int item, int count)
	{
		String operation() { return "ITEM_COST_" + item; }
		String component() { return "-1:INTRINSIC:Cast:DEBIT:" + operation() + ":OWNER"; }
	}
	private record Rule(Debit debit, String pin) { }
	private record ClockRule(int millis, String pin) { }
	private record Proof(Rank rank, Debit debit, String receipt, int observations)
	{
		Proof additionalObservation() { return new Proof(rank, debit, receipt, observations + 1); }
	}
	private record ClockProof(Rank rank, int millis, String receipt, int observations)
	{
		ClockProof additionalObservation() { return new ClockProof(rank, millis, receipt, observations + 1); }
	}
	private record SoulProof(Rank rank, int limit, int paid, String receipt) { }
	private record SettlementWitness(Objective objective, Result result) { }
	private record Audit(AcademyCampaign.Manifest source, Map<String, Proof> proofs, int fit, int attested, int ranks,
		Map<String, ClockProof> clocks, int rejectedClocks, Map<Rank, SoulProof> souls, List<String> projectileProofs,
		Map<Rank, String> ownerMpWitnesses, Map<String, Map<Long, String>> settlementProofs, Map<String, SettlementWitness> settlementExamples) { }

	private static final class SoulRule
	{
		private final Path stock;
		private final String proof;
		private final Map<Rank, Integer> limits = new HashMap<>();

		private SoulRule(Path stock, Audit audit) throws IOException
		{
			this.stock = stock;
			final var witnesses = audit.souls().values().stream()
				.sorted(java.util.Comparator.comparingInt((SoulProof witness) -> witness.rank().skill()).thenComparingInt(witness -> witness.rank().rank()))
				.toList();
			if (witnesses.size() < 2 || witnesses.stream().map(SoulProof::paid).distinct().count() < 2)
			{ throw new IOException("ACADEMY_072_SOUL_PARITY_COVERAGE"); }
			final var pins = new StringBuilder(SOUL_SCHEMA).append('\n').append(audit.source().engine()).append('\n')
				.append(audit.source().stockPin()).append('\n').append(TERMINAL_069).append('\n');
			for (var witness : witnesses)
			{
				limits.put(witness.rank(), witness.limit());
				pins.append(witness.rank().skill()).append(':').append(witness.rank().rank()).append('\t')
					.append(witness.limit()).append('\t').append(witness.paid()).append('\t').append(witness.receipt()).append('\n');
			}
			proof = digest(pins.toString());
		}

		private String proof(Objective objective, Result result, Rank rank, double amount)
		{
			if (objective.itemId() != 0 || objective.first() <= 0 || !AcademyKnowledge.validComponentContext(result.opening().relation()))
			{ return ""; }
			final var atom = ownerCastAtom(result, rank, "DEBIT", "SOUL_COST");
			if (atom == null || atom.before() != -amount) { return ""; }
			final int limit = limits.computeIfAbsent(rank, key -> soulLimit(stock, key));
			return fullSoulDebit(atom, limit) ? digest(proof + "\n" + rank.skill() + ":" + rank.rank() + "\n" + limit + "\n") : "";
		}
	}

	static final class Rules
	{
		static final Rules NONE = new Rules(Map.of(), Map.of(), null, null);
		private final Map<Rank, Rule> rules;
		private final Map<Rank, ClockRule> clocks;
		private final SoulRule souls;
		private final NativeCastRules nativeCast;
		private final boolean passiveWitnesses;
		private final boolean equipmentWitnesses;
		private final boolean activeStatWitnesses;

		private Rules(Map<Rank, Rule> rules, Map<Rank, ClockRule> clocks, SoulRule souls, NativeCastRules nativeCast)
		{
			this(rules, clocks, souls, nativeCast, false, false, false);
		}

		private Rules(Map<Rank, Rule> rules, Map<Rank, ClockRule> clocks, SoulRule souls, NativeCastRules nativeCast,
			boolean passiveWitnesses, boolean equipmentWitnesses, boolean activeStatWitnesses)
		{
			this.rules = Map.copyOf(rules);
			this.clocks = Map.copyOf(clocks);
			this.souls = souls;
			this.nativeCast = nativeCast;
			this.passiveWitnesses = passiveWitnesses;
			this.equipmentWitnesses = equipmentWitnesses;
			this.activeStatWitnesses = activeStatWitnesses;
		}

		Rules withPassiveWitnesses() { return new Rules(rules, clocks, souls, nativeCast, true, equipmentWitnesses, activeStatWitnesses); }
		Rules withEquipmentWitnesses() { return new Rules(rules, clocks, souls, nativeCast, passiveWitnesses, true, activeStatWitnesses); }
		Rules withActiveStatWitnesses() { return new Rules(rules, clocks, souls, nativeCast, passiveWitnesses, equipmentWitnesses, true); }

		String proof(Objective objective, Result result, String component, double amount)
		{
			if (!objective.component() || !objective.single() || !objective.linkedSource().isEmpty()
				|| !objective.blindFixturePin().isEmpty() || !result.outcome().equals("MEASURED") || result.opening() == null) { return ""; }
			if (AcademyBasicAttackModel.directDriver(objective))
			{
				if (nativeCast == null) { return ""; }
				final String marker = nativeCast.settlement(objective, result, component, amount);
				return marker.isEmpty() ? nativeCast.projectile(objective, result, component, amount) : marker;
			}
			if (passiveWitnesses)
			{
				final String passive = AcademyPassiveExact072.proof(objective, result, component, amount);
				if (!passive.isEmpty()) { return passive; }
			}
			if (equipmentWitnesses)
			{
				final String equipment = AcademyStockEquipment072.proof(objective, result, component, amount);
				if (!equipment.isEmpty()) { return equipment; }
			}
			if (activeStatWitnesses)
			{
				final String mpResidual = AcademyOwnerMp072.residualProof(objective, result, component, amount);
				if (!mpResidual.isEmpty()) { return mpResidual; }
				final String stat = AcademyActiveStat072.proof(objective, result, component, amount);
				if (!stat.isEmpty()) { return stat; }
				final String gate = AcademyContinuousGate072.proof(objective, result, component, amount);
				if (!gate.isEmpty()) { return gate; }
			}
			final var rank = new Rank(objective.first(), objective.firstRank());
			if (souls != null && component.equals(result.opening().relation() + "!" + SOUL_COMPONENT))
			{ return souls.proof(objective, result, rank, amount); }
			final boolean clockComponent = component.equals(result.opening().relation() + "!" + CLOCK_COMPONENT);
			if (nativeCast != null)
			{
				if (component.endsWith("!" + AcademyKnowledge.MP_DEBIT))
				{ return AcademyOwnerMp072.proof(nativeCast.ownerMp, objective, result, component, amount); }
				final String proof = clockComponent ? nativeCast.clock(objective, result, rank, amount)
					: nativeCast.item(objective, result, rank, component, amount);
				if (!proof.isEmpty()) { return proof; }
			}
			if (clockComponent)
			{
				final var clock = clocks.get(rank);
				if (clock != null && amount == clock.millis())
				{
					final var armed = ownerClock(objective, result, rank);
					if (armed != null && armed.after() == clock.millis()) { return clock.pin(); }
				}
				return "";
			}
			final var rule = rules.get(rank);
			if (rule != null && amount == -rule.debit().count() && component.equals(result.opening().relation() + "!" + rule.debit().component()))
			{
				final var debits = directDebits(result, rank);
				if (debits.size() == 1 && matchesDebit(debits.getFirst(), rule.debit())) { return rule.pin(); }
			}
			return "";
		}
	}

	private static final class NativeCastRules
	{
		private final String debits, clocks, projectiles, ownerMp;
		private final Map<String, String> settlement;
		private final boolean defaultReuse;

		private NativeCastRules(Audit audit)
		{
			final String pins = audit.source().engine() + "\n" + audit.source().stockPin() + "\n" + TERMINAL_069 + "\n";
			debits = ruleFamily(LOADED_DEBIT, pins, audit.proofs().values().stream().map(Proof::receipt).toList());
			clocks = ruleFamily(LOADED_CLOCK, pins, audit.clocks().values().stream().map(ClockProof::receipt).toList());
			projectiles = ruleFamily(PROJECTILE_SCHEMA, pins, audit.projectileProofs());
			ownerMp = ruleFamily(AcademyOwnerMp072.SCHEMA, pins, List.copyOf(audit.ownerMpWitnesses().values()));
			final var markers = new HashMap<String, String>();
			audit.settlementProofs().forEach((operation, witnesses) ->
			{
				final String pin = ruleFamily(SETTLEMENT_SCHEMA + "\n" + operation, pins, List.copyOf(witnesses.values()));
				if (!pin.isEmpty()) { markers.put(operation, pin); }
			});
			settlement = Map.copyOf(markers);
			defaultReuse = defaultClassReuse();
		}

		private static String ruleFamily(String schema, String pins, List<String> receipts)
		{
			final var independent = receipts.stream().distinct().sorted().toList();
			return independent.size() < 2 ? "" : digest(schema + "\n" + pins + String.join("\n", independent) + "\n");
		}

		private String item(Objective objective, Result result, Rank rank, String component, double amount)
		{
			if (debits.isEmpty() || !ordinaryOpening(objective, result, rank) || !component.startsWith(result.opening().relation() + "!-1:INTRINSIC:Cast:DEBIT:ITEM_COST_"))
			{ return ""; }
			final Debit cost = itemCost(AcademyMechanisticModel.rank(rank.skill(), rank.rank()));
			if (cost == null || amount != -cost.count() || !component.equals(result.opening().relation() + "!" + cost.component())) { return ""; }
			final var paid = ownerCastAtom(result, rank, "DEBIT", cost.operation());
			return paid != null && directDebits(result, rank).size() == 1 && matchesDebit(paid, cost)
				? digest(debits + "\n" + rank.skill() + ":" + rank.rank() + "\n" + cost.item() + "\n" + cost.count() + "\n") : "";
		}

		private String clock(Objective objective, Result result, Rank rank, double amount)
		{
			if (!defaultReuse || clocks.isEmpty() || !ordinaryOpening(objective, result, rank)) { return ""; }
			final int delay = fixedReuse(AcademyMechanisticModel.rank(rank.skill(), rank.rank()));
			if (delay <= 10 || amount != delay) { return ""; }
			final var armed = ownerCastAtom(result, rank, "CLOCK", "REUSE_MS");
			return armed != null && armed.before() == 0 && armed.after() == delay
				? digest(clocks + "\n" + rank.skill() + ":" + rank.rank() + "\n" + delay + "\n") : "";
		}

		private String projectile(Objective objective, Result result, String component, double amount)
		{
			if (projectiles.isEmpty() || amount != -1d || !component.startsWith(result.opening().relation() + PROJECTILE_COMPONENT))
			{ return ""; }
			return component.equals(projectileComponent(objective, result))
				? digest(projectiles + "\n" + objective.weaponFamily() + "\n" + component + "\n") : "";
		}

		private String settlement(Objective objective, Result result, String feature, double amount)
		{
			if (settlement.isEmpty() || !settlementState(objective, feature, amount)) { return ""; }
			final String outcome = settlementOutcome(objective, result);
			final String pin = settlement.get(outcome);
			return pin != null && feature.equals(result.opening().relation() + SETTLEMENT_COMPONENT + outcome + ":TARGET")
				? digest(pin + "\n" + feature + "\n1\n") : "";
		}
	}

	static boolean settlementOperation(String operation) { return operation.equals("MISS") || operation.equals("CONTACT"); }

	/** Only the recorded unit payload. No probability or attribution is established by this state. */
	static boolean settlementState(Objective objective, String component, double amount)
	{
		return AcademyBasicAttackModel.directDriver(objective) && objective.single() && !objective.fixturePin().isEmpty()
			&& objective.blindFixturePin().isEmpty() && amount == 1d && component.startsWith("K@0:0@")
			&& !component.contains("@LINK:") && AcademyKnowledge.validComponent(component)
			&& (component.endsWith(SETTLEMENT_COMPONENT + "MISS:TARGET") || component.endsWith(SETTLEMENT_COMPONENT + "CONTACT:TARGET"));
	}

	/** The payload is one after a native outcome. Its incidence belongs to a separate trial. */
	private static String settlementOutcome(Objective objective, Result result)
	{
		if (!AcademyBasicAttackModel.directDriver(objective) || !objective.single() || !objective.blindFixturePin().isEmpty()
			|| !result.outcome().equals("MEASURED") || result.opening() == null || result.opening().skillId() != 0
			|| !AcademyKnowledge.validComponentContext(result.opening().relation()) || !result.opening().relation().startsWith("K@0:0@")
			|| result.opening().relation().contains("@LINK:")) { return ""; }
		final var metrics = result.metrics();
		final double owner = metrics.getOrDefault("primitiveOwnerId", -1d), target = metrics.getOrDefault("primitiveTargetId", -1d);
		final double epoch = metrics.getOrDefault("primitiveOwnerEpoch", -1d), instance = metrics.getOrDefault("primitiveInstanceId", -1d);
		if (owner <= 0 || target <= 0 || epoch <= 0 || instance < 0 || owner == target
			|| owner != metrics.getOrDefault("primitiveSourceId", -1d)) { return ""; }
		final var markers = result.atoms().stream().filter(atom -> atom.ordinal() == -1 && atom.scope().equals("INTRINSIC")
			&& atom.skillId() == 0 && atom.rank() == 0 && atom.handler().equals("BasicAttack") && atom.phase().equals("HIT")
			&& settlementOperation(atom.operation()) && atom.sourceId() == owner && atom.ownerId() == owner && atom.targetId() == target
			&& atom.ownerEpoch() == epoch && atom.instanceId() == instance).toList();
		return markers.size() == 1 && markers.getFirst().before() == 0d && markers.getFirst().after() == 1d
			? markers.getFirst().operation() : "";
	}

	static String projectileComponent(Objective objective, Result result)
	{
		if (!AcademyBasicAttackModel.directDriver(objective) || !objective.blindFixturePin().isEmpty()
			|| !result.outcome().equals("MEASURED") || result.opening() == null || result.opening().skillId() != 0
			|| !AcademyKnowledge.validComponentContext(result.opening().relation())) { return ""; }
		final WeaponType family = objective.weaponFamily();
		if (family != WeaponType.BOW && family != WeaponType.CROSSBOW
			|| result.metrics().getOrDefault("primitiveWeaponFamily", -1d) != family.ordinal()) { return ""; }
		final String prefix = family == WeaponType.BOW ? "ARROW_COST_" : "BOLT_COST_";
		final var debits = result.atoms().stream().filter(atom -> atom.ordinal() == -1 && atom.scope().equals("INTRINSIC")
			&& atom.skillId() == 0 && atom.rank() == 0 && atom.handler().equals("BasicAttack") && atom.phase().equals("DEBIT")
			&& (atom.operation().startsWith("ARROW_COST_") || atom.operation().startsWith("BOLT_COST_"))
			&& ownerAtom(result, atom)).toList();
		if (debits.size() != 1) { return ""; }
		final Atom debit = debits.getFirst();
		if (!debit.operation().startsWith(prefix) || debit.before() != Math.rint(debit.before())
			|| debit.after() < 0 || debit.before() - debit.after() != 1d) { return ""; }
		final String id = debit.operation().substring(prefix.length());
		if (!id.matches("[1-9][0-9]{0,8}")) { return ""; }
		final var ammo = ItemData.getInstance().getTemplate(Integer.parseInt(id));
		final var expected = family == WeaponType.BOW ? EtcItemType.ARROW : EtcItemType.BOLT;
		return ammo != null && ammo.isStackable() && ammo.getItemType() == expected
			? result.opening().relation() + PROJECTILE_COMPONENT + debit.operation() + ":OWNER" : "";
	}

	static boolean projectileState(Objective objective, String suffix, double amount)
	{
		if (!AcademyBasicAttackModel.directDriver(objective) || objective.fixturePin().isEmpty() || amount != -1d) { return false; }
		final var weapon = objective.weaponFamily();
		final String ammunition = weapon == WeaponType.BOW ? "ARROW" : weapon == WeaponType.CROSSBOW ? "BOLT" : "";
		return !ammunition.isEmpty() && suffix.matches("-1:INTRINSIC:BasicAttack:DEBIT:" + ammunition + "_COST_[1-9][0-9]{0,8}:OWNER");
	}

	private static boolean ordinaryOpening(Objective objective, Result result, Rank rank)
	{
		return objective.itemId() == 0 && rank.skill() > 0 && result.opening().skillId() == rank.skill()
			&& AcademyKnowledge.validComponentContext(result.opening().relation()) && !result.opening().relation().contains("@ITEM:")
			&& !result.opening().relation().contains("@LINK:");
	}

	private static boolean ordinaryCast(Skill skill)
	{
		return skill != null && skill.isActive() && !skill.isToggle() && !skill.isChanneling() && !skill.isSimultaneousCast() && !skill.isGMSkill();
	}

	static Debit itemCost(Skill skill)
	{
		if (!ordinaryCast(skill) || skill.getItemConsumeId() <= 0 || skill.getItemConsumeId() == Inventory.ADENA_ID || skill.getItemConsumeCount() <= 0)
		{ return null; }
		final var item = ItemData.getInstance().getTemplate(skill.getItemConsumeId());
		return item != null && item.isStackable() ? new Debit(item.getId(), skill.getItemConsumeCount()) : null;
	}

	static int fixedReuse(Skill skill)
	{
		return ordinaryCast(skill) && skill.isStatic() ? defaultClock(skill.getReuseDelay()) : 0;
	}

	static boolean defaultClassReuse()
	{
		for (float value : ClassBalanceConfig.SKILL_REUSE_MULTIPLIERS)
		{
			if (value != 1f) { return false; }
		}
		return ClassBalanceConfig.SKILL_REUSE_MULTIPLIERS.length > 0;
	}

	private static int defaultClock(int millis) { return (int) (millis * 1f); }

	static Rules auditedRules(Path stock, Path course) throws Exception
	{
		return rules(stock, audit(stock, course, false), false);
	}

	static Rules auditedRules072(Path stock, Path course) throws Exception
	{
		return rules(stock, audit(stock, course, true), true).withPassiveWitnesses().withEquipmentWitnesses().withActiveStatWitnesses();
	}

	private static Rules rules(Path stock, Audit audit, boolean includeSouls) throws IOException
	{
		final var rules = new HashMap<Rank, Rule>();
		new TreeMap<>(audit.proofs()).values().forEach(proof -> rules.computeIfAbsent(proof.rank(), rank ->
			new Rule(proof.debit(), digest(SCHEMA + "\n" + audit.source().engine() + "\n" + audit.source().stockPin() + "\n" + TERMINAL_069
				+ "\n" + rank.skill() + ":" + rank.rank() + "\n" + proof.debit().item() + ":" + proof.debit().count() + "\n" + proof.receipt() + "\n"))));
		final var clocks = new HashMap<Rank, ClockRule>();
		new TreeMap<>(audit.clocks()).values().forEach(proof -> clocks.computeIfAbsent(proof.rank(), rank ->
			new ClockRule(proof.millis(), digest(CLOCK_SCHEMA + "\n" + audit.source().engine() + "\n" + audit.source().stockPin() + "\n"
				+ TERMINAL_069 + "\n" + rank.skill() + ":" + rank.rank() + "\n" + proof.millis() + "\n" + proof.receipt() + "\n"))));
		return new Rules(rules, clocks, includeSouls ? new SoulRule(stock, audit) : null, includeSouls ? new NativeCastRules(audit) : null);
	}

	/** Contrast native-loaded parameters with the original pinned FIT witnesses. Does not authorize a new transfer. */
	static void checkLoadedRankParity(Path stock, Path course, BiFunction<Integer, Integer, Skill> rankAt) throws Exception
	{
		final var audit = audit(stock, course, false);
		for (var proof : audit.proofs().values())
		{
			final Skill rank = rankAt.apply(proof.rank().skill(), proof.rank().rank());
			if (rank == null || rank.getItemConsumeId() != proof.debit().item() || rank.getItemConsumeCount() != proof.debit().count())
			{ throw new IOException("ACADEMY_072_LOADED_DEBIT_PARITY " + proof.rank()); }
		}
		for (var proof : audit.clocks().values())
		{
			final Skill rank = rankAt.apply(proof.rank().skill(), proof.rank().rank());
			if (rank == null || !rank.isStatic() || rank.getReuseDelay() != proof.millis())
			{ throw new IOException("ACADEMY_072_LOADED_CLOCK_PARITY " + proof.rank()); }
		}
		System.out.printf("ACADEMY_072_FIT_PARITY fit=%d debitRanks=%d debitWitnesses=%d clockRanks=%d clockWitnesses=%d rejectedClockRanks=%d%n",
			audit.fit(), audit.ranks(), audit.attested(), audit.clocks().values().stream().map(ClockProof::rank).distinct().count(),
			audit.clocks().values().stream().mapToInt(ClockProof::observations).sum(), audit.rejectedClocks());
	}

	public static void main(String[] args) throws Exception
	{
		final boolean markers = args.length == 3 && args[2].equals("--settlement-markers");
		if (args.length != 2 && !markers) { throw new IllegalArgumentException("Usage: AcademyStockDebit071 <pinned stock> <course069> [--settlement-markers]"); }
		if (markers) { org.l2jmobius.commons.database.DatabaseFactory.disableForProcess(); }
		final Path stock = AcademyCampaign.plain(Path.of(args[0]));
		final var audit = audit(stock, Path.of(args[1]), false);
		if (markers)
		{
			final var rules = new Rules(Map.of(), Map.of(), null, new NativeCastRules(audit));
			for (String outcome : List.of("MISS", "CONTACT"))
			{
				final SettlementWitness witness = audit.settlementExamples().get(outcome);
				if (witness == null) { throw new IOException("ACADEMY_072_SETTLEMENT_NO_WITNESS " + outcome); }
				final var result = witness.result();
				final var objective = witness.objective();
				final String context = result.opening().relation();
				final String marker = context + SETTLEMENT_COMPONENT + outcome + ":TARGET";
				final String pin = rules.proof(objective, result, marker, 1);
				if (pin.isEmpty() || !rules.proof(objective, result, marker, 0).isEmpty()
					|| !rules.proof(objective, result, context + "!-1:INTRINSIC:BasicAttack:TRIAL:HIT:TARGET", 1).isEmpty()
					|| !rules.proof(objective, result, context + SETTLEMENT_COMPONENT + "HP_LOSS:TARGET", 1).isEmpty())
				{ throw new IOException("ACADEMY_072_SETTLEMENT_PROOF_SCOPE " + outcome); }
				System.out.printf("%s outcome=%s independentFitSeeds=%d proof=%s engine=%s stock=%s terminal=%s%n", SETTLEMENT_SCHEMA, outcome,
					audit.settlementProofs().get(outcome).size(), pin, audit.source().engine(), audit.source().stockPin(), TERMINAL_069);
			}
			return;
		}
		new TreeMap<>(audit.proofs()).forEach((driver, proof) -> System.out.printf("%s driver=%s skill=%d:%d item=%d count=%d receipt=%s observations=%d engine=%s stock=%s%n",
			SCHEMA, driver, proof.rank().skill(), proof.rank().rank(), proof.debit().item(), proof.debit().count(), proof.receipt(),
			proof.observations(), audit.source().engine(), audit.source().stockPin()));
		System.out.printf("ACADEMY_071_DEBIT_SUMMARY terminal=%s fitJobs=%d attested=%d contexts=%d ranks=%d%n",
			TERMINAL_069, audit.fit(), audit.attested(), audit.proofs().size(), audit.ranks());
		new TreeMap<>(audit.clocks()).forEach((driver, proof) -> System.out.printf("%s driver=%s skill=%d:%d millis=%d receipt=%s observations=%d%n",
			CLOCK_SCHEMA, driver, proof.rank().skill(), proof.rank().rank(), proof.millis(), proof.receipt(), proof.observations()));
		System.out.printf("ACADEMY_071_CLOCK_SUMMARY attested=%d contexts=%d ranks=%d rejectedRanks=%d%n",
			audit.clocks().values().stream().mapToInt(ClockProof::observations).sum(), audit.clocks().size(),
			audit.clocks().values().stream().map(ClockProof::rank).distinct().count(), audit.rejectedClocks());
		checkBoundary(stock);
	}

	private static Audit audit(Path stockPath, Path coursePath, boolean includeSouls) throws Exception
	{
		final Path stock = AcademyCampaign.plain(stockPath);
		final Path course = AcademyCampaign.plain(coursePath);
		final String manifest = read(course.resolve("manifest.tsv"), AcademyCampaign.MANIFEST_LIMIT);
		if (!digest(manifest).equals(MANIFEST_069)) { throw new IOException("ACADEMY_071_DEBIT_COURSE_PIN"); }
		final var source = AcademyCampaign.Manifest.parse(manifest);
		if (!source.engine().equals(AcademyKnowledge.enginePin()) || !source.stockPin().equals(AcademyKnowledge.stockPin(stock, true)))
		{ throw new IOException("ACADEMY_071_DEBIT_STOCK_PIN"); }

		final var ledger = new CombatTrainingCourseLedger(course, MANIFEST_069, source.limits().episodes(), false);
		if (!TERMINAL_069.equals(ledger.proof()) || ledger.active() != null)
		{ throw new IOException("ACADEMY_071_DEBIT_TERMINAL_PIN"); }
		final var dependencies = new HashMap<Rank, Debit>();
		final var proofs = new TreeMap<String, Proof>();
		final boolean ordinaryClassReuse = standardClassReuse(stock);
		final var clockMillis = new HashMap<Rank, Integer>();
		final var clockProofs = new TreeMap<String, ClockProof>();
		final var rejectedClocks = new HashSet<Rank>();
		final var soulProofs = new HashMap<Rank, SoulProof>();
		final var soulLimits = new HashMap<Rank, Integer>();
		final var projectileProofs = new java.util.ArrayList<String>();
		final var ownerMpWitnesses = new HashMap<Rank, String>();
		final var settlementProofs = new HashMap<String, Map<Long, String>>();
		final var settlementExamples = new HashMap<String, SettlementWitness>();
		int fit = 0, attested = 0;
		for (int index = 0; index < ledger.cursor(); index++)
		{
			final String[] frame = ledger.closed().get(index).split("\n", -1);
			if (frame.length != 3 || !frame[1].matches("[a-f0-9]{64}")) { throw new IOException("ACADEMY_071_DEBIT_LEDGER_PAYLOAD"); }
			final String[] jobFields = frame[0].split("\t", -1);
			// The phase and holdout bit come from the sealed ledger before any receipt is opened.
			if (jobFields.length < 15 || !jobFields[13].equals("FIT") || !jobFields[12].equals("false")) { continue; }
			fit++;
			if (!jobFields[14].startsWith("n")) { continue; }
			final String number = String.format(Locale.ROOT, "%05d", index);
			final String result = read(course.resolve("receipts").resolve(number + ".tsv"), AcademyCampaign.RESULT_LIMIT);
			final boolean hasDebit = result.contains(NATIVE_DEBIT), hasClock = ordinaryClassReuse && result.contains(NATIVE_CLOCK);
			final boolean hasSoul = includeSouls && result.contains(NATIVE_SOUL);
			final boolean hasProjectile = includeSouls && (result.contains("\tBasicAttack\tDEBIT\tARROW_COST_")
				|| result.contains("\tBasicAttack\tDEBIT\tBOLT_COST_"));
			final boolean hasOwnerMp = includeSouls && result.contains("\tINTRINSIC\tCast\tDEBIT\tMP_COST\t")
				&& result.contains("\nmetric\tprimitiveStockCastMp\t");
			final boolean hasSettlement = result.contains("\tINTRINSIC\tBasicAttack\tHIT\tMISS\t")
				|| result.contains("\tINTRINSIC\tBasicAttack\tHIT\tCONTACT\t");
			if (!hasDebit && !hasClock && !hasSoul && !hasProjectile && !hasOwnerMp && !hasSettlement) { continue; }
			final String resultPin = digest(result);
			final String request = read(course.resolve("receipts").resolve(number + ".request"), Job.REQUEST_LIMIT);
			final var job = Job.decode(frame[0]);
			if (!request.equals(MANIFEST_069 + "\n" + frame[0] + "\n") || job.index() != index || !frame[1].equals(resultPin)
				|| job.phase() != AcademyObjectivePlan.Phase.FIT || job.recipe().holdout())
			{ throw new IOException("ACADEMY_071_DEBIT_RECEIPT_BINDING " + number); }
			final var witness = AcademyCampaignWorker.decode(result, MANIFEST_069, job);
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			if (!objective.component() || !objective.linkedSource().isEmpty() || !witness.outcome().equals("MEASURED")) { continue; }
			if (hasSettlement)
			{
				final String outcome = settlementOutcome(objective, witness);
				if (!outcome.isEmpty())
				{
					settlementProofs.computeIfAbsent(outcome, unused -> new HashMap<>()).putIfAbsent(job.recipe().seed(), resultPin);
					settlementExamples.putIfAbsent(outcome, new SettlementWitness(objective, witness));
				}
			}
			if (hasProjectile && !projectileComponent(objective, witness).isEmpty()) { projectileProofs.add(resultPin); }
			final var rank = new Rank(objective.first(), objective.firstRank());
			if (hasOwnerMp && !ownerMpWitnesses.containsKey(rank) && AcademyOwnerMp072.archivedParity(objective, witness))
			{ ownerMpWitnesses.put(rank, resultPin); }
			if (hasSoul && objective.single() && objective.itemId() == 0 && objective.blindFixturePin().isEmpty() && witness.opening() != null
				&& AcademyKnowledge.validComponentContext(witness.opening().relation()))
			{
				final var soul = ownerCastAtom(witness, rank, "DEBIT", "SOUL_COST");
				if (soul != null)
				{
					final int limit = soulLimits.computeIfAbsent(rank, key -> soulLimit(stock, key));
					if (soul.before() > 0 && soul.before() <= limit)
					{
						if (!fullSoulDebit(soul, limit)) { throw new IOException("ACADEMY_072_SOUL_PARITY " + number); }
						soulProofs.putIfAbsent(rank, new SoulProof(rank, limit, (int) soul.before(), resultPin));
					}
				}
			}
			if (hasDebit)
			{
				final var debits = directDebits(witness, rank);
				if (debits.size() == 1)
				{
					if (!dependencies.containsKey(rank)) { dependencies.put(rank, dependency(stock, rank.skill(), rank.rank())); }
					final var debit = dependencies.get(rank);
					if (!matchesDebit(debits.getFirst(), debit)) { throw new IOException("ACADEMY_071_DEBIT_PARITY " + number); }
					proofs.compute(AcademyProgram070.driver(job.objectiveId()), (id, before) -> before == null ? new Proof(rank, debit, resultPin, 1) : before.additionalObservation());
					attested++;
				}
			}
			final Atom armed = hasClock ? ownerClock(objective, witness, rank) : null;
			if (armed != null && !rejectedClocks.contains(rank))
			{
				if (!clockMillis.containsKey(rank)) { clockMillis.put(rank, staticReuseMillis(stock, rank)); }
				final int millis = clockMillis.get(rank);
				if (millis <= 10) { continue; }
				if (armed.after() != millis) { rejectedClocks.add(rank); continue; }
				clockProofs.compute(AcademyProgram070.driver(job.objectiveId()), (id, before) -> before == null ? new ClockProof(rank, millis, resultPin, 1) : before.additionalObservation());
			}
		}
		if (proofs.isEmpty()) { throw new IOException("ACADEMY_071_DEBIT_NO_EVIDENCE"); }
		clockProofs.values().removeIf(proof -> rejectedClocks.contains(proof.rank()));
		return new Audit(source, Map.copyOf(proofs), fit, attested, dependencies.size(),
			Map.copyOf(clockProofs), rejectedClocks.size(), Map.copyOf(soulProofs), List.copyOf(projectileProofs), Map.copyOf(ownerMpWitnesses),
			Map.copyOf(settlementProofs), Map.copyOf(settlementExamples));
	}

	private static Atom ownerClock(Objective objective, Result result, Rank rank)
	{
		if (!objective.single() || objective.domain() != 'o' || objective.itemId() != 0 || !objective.blindFixturePin().isEmpty()
			|| result.opening() == null || !AcademyKnowledge.validComponentContext(result.opening().relation())) { return null; }
		final var clock = ownerCastAtom(result, rank, "CLOCK", "REUSE_MS");
		return clock != null && clock.before() == 0d ? clock : null;
	}

	private static Atom ownerCastAtom(Result result, Rank rank, String phase, String operation)
	{
		final var atoms = result.atoms().stream().filter(atom -> atom.ordinal() == -1 && atom.scope().equals("INTRINSIC")
			&& atom.handler().equals("Cast") && atom.phase().equals(phase) && atom.operation().equals(operation)
			&& ownerAtom(result, atom)
			&& atom.skillId() == rank.skill() && atom.rank() == rank.rank()).toList();
		return atoms.size() == 1 ? atoms.getFirst() : null;
	}

	private static boolean ownerAtom(Result result, Atom atom)
	{
		final var metrics = result.metrics();
		return atom.sourceId() == atom.ownerId() && atom.targetId() == atom.ownerId()
			&& atom.sourceId() == metrics.getOrDefault("primitiveSourceId", -1d) && atom.ownerId() == metrics.getOrDefault("primitiveOwnerId", -1d)
			&& atom.ownerEpoch() == metrics.getOrDefault("primitiveOwnerEpoch", -1d) && atom.instanceId() == metrics.getOrDefault("primitiveInstanceId", -1d);
	}

	private static boolean fullSoulDebit(Atom soul, int limit)
	{
		return soul.before() == (int) soul.before() && fullSoulCost(limit, (int) soul.before()) > 0 && soul.after() == 0;
	}

	/** A known branch of Player.decreaseSouls: the available pool is consumed in full. */
	static int fullSoulCost(int rankLimit, int available)
	{
		return available > 0 && available <= rankLimit ? available : 0;
	}

	private static int soulLimit(Path stock, Rank rank)
	{
		try
		{
			final Element skill = definition(stock, "skills", "skill", rank.skill());
			final int levels = positive(skill.getAttribute("levels"), "levels");
			return rank.rank() < 1 || rank.rank() > 99 || rank.rank() > levels ? 0 : property(skill, "soulMaxConsumeCount", rank.rank(), levels);
		}
		catch (Exception unsupported) { return 0; }
	}

	private static boolean standardClassReuse(Path stock) throws IOException
	{
		final var config = new Properties();
		try (var reader = Files.newBufferedReader(AcademyCampaign.plain(stock.resolve("config/Custom/ClassBalance.ini")), Charset.defaultCharset()))
		{ config.load(reader); }
		return config.getProperty("SkillReuseMultipliers", "").isBlank();
	}

	private static int staticReuseMillis(Path stock, Rank rank) throws Exception
	{
		try
		{
			final Element skill = definition(stock, "skills", "skill", rank.skill());
			final int levels = positive(skill.getAttribute("levels"), "levels");
			if (rank.rank() < 1 || rank.rank() > 99 || rank.rank() > levels || !"2".equals(propertyText(skill, "isMagic", rank.rank(), levels))) { return 0; }
			// Creature's Player path multiplies the static delay by the default class coefficient as a float.
			return defaultClock(property(skill, "reuseDelay", rank.rank(), levels));
		}
		catch (IOException unsupported) { return 0; }
	}

	private static List<Atom> directDebits(Result witness, Rank rank)
	{
		return witness.atoms().stream().filter(atom -> atom.scope().equals("INTRINSIC") && atom.ordinal() == -1
			&& atom.handler().equals("Cast") && atom.phase().equals("DEBIT") && atom.operation().startsWith("ITEM_COST_")
			&& atom.sourceId() == atom.ownerId() && atom.targetId() == atom.ownerId()
			&& atom.skillId() == rank.skill() && atom.rank() == rank.rank()).toList();
	}

	private static boolean matchesDebit(Atom observed, Debit debit)
	{
		return observed.operation().equals("ITEM_COST_" + debit.item()) && observed.before() >= debit.count()
			&& observed.after() >= 0 && observed.before() - observed.after() == debit.count();
	}

	private static Debit dependency(Path stock, int skillId, int rank) throws Exception
	{
		final Element skill = definition(stock, "skills", "skill", skillId);
		final int levels = positive(skill.getAttribute("levels"), "levels");
		if (rank < 1 || rank > 99 || rank > levels) { throw new IOException("ACADEMY_071_DEBIT_RANK"); }
		final int item = property(skill, "itemConsumeId", rank, levels), count = property(skill, "itemConsumeCount", rank, levels);
		if (item == Inventory.ADENA_ID) { throw new IOException("ACADEMY_071_DEBIT_ADENA_ROUTE"); }
		final Element reagent = definition(stock, "items", "item", item);
		final var settings = reagent.getElementsByTagName("set");
		for (int i = 0; i < settings.getLength(); i++)
		{
			final var setting = (Element) settings.item(i);
			if (setting.getParentNode() == reagent && setting.getAttribute("name").equals("is_stackable") && setting.getAttribute("val").equals("true"))
			{ return new Debit(item, count); }
		}
		throw new IOException("ACADEMY_071_DEBIT_STACKABILITY");
	}

	private static int property(Element skill, String name, int rank, int levels) throws IOException
	{
		return positive(propertyText(skill, name, rank, levels), name);
	}

	private static String propertyText(Element skill, String name, int rank, int levels) throws IOException
	{
		Element property = null;
		for (var node = skill.getFirstChild(); node != null; node = node.getNextSibling())
		{
			if (!(node instanceof Element child)) { continue; }
			if (child.getTagName().equalsIgnoreCase("set") && child.getAttribute("name").equalsIgnoreCase(name))
			{ throw new IOException("ACADEMY_071_DEBIT_SET_OVERRIDE " + name); }
			if (!child.getTagName().equalsIgnoreCase(name)) { continue; }
			if (property != null || !child.getTagName().equals(name) || child.hasAttributes())
			{ throw new IOException("ACADEMY_071_DEBIT_PROPERTY " + name); }
			property = child;
		}
		if (property == null) { throw new IOException("ACADEMY_071_DEBIT_PROPERTY " + name); }
		final String value = text(property);
		if (!value.startsWith("#")) { return value; }
		String[] table = null;
		for (var node = skill.getFirstChild(); node != null; node = node.getNextSibling())
		{
			if (!(node instanceof Element entry) || !entry.getTagName().equalsIgnoreCase("table") || !entry.getAttribute("name").equals(value)) { continue; }
			if (table != null) { throw new IOException("ACADEMY_071_DEBIT_TABLE_DUPLICATE " + name); }
			table = text(entry).split("\\s+");
		}
		if (table == null || table.length != levels) { throw new IOException("ACADEMY_071_DEBIT_TABLE_LENGTH " + name); }
		return table[rank - 1];
	}

	private static String text(Element node) throws IOException
	{
		final var child = node.getFirstChild();
		if (child == null || child.getNodeType() != org.w3c.dom.Node.TEXT_NODE || child.getNextSibling() != null)
		{ throw new IOException("ACADEMY_071_DEBIT_TEXT " + node.getTagName()); }
		return child.getNodeValue().strip();
	}

	private static int positive(String value, String name) throws IOException
	{
		if (!value.matches("[1-9][0-9]{0,8}")) { throw new IOException("ACADEMY_071_DEBIT_INTEGER " + name); }
		return Integer.parseInt(value);
	}

	private static void checkBoundary(Path stock) throws Exception
	{
		if (dependency(stock, 10, 1).equals(dependency(stock, 10, 2)))
		{ throw new IOException("ACADEMY_071_DEBIT_RANKS_COLLAPSED"); }
		try { dependency(stock, 1419, 2); }
		catch (IOException expected)
		{
			if (!expected.getMessage().equals("ACADEMY_071_DEBIT_RANK")) { throw expected; }
			System.out.println("ACADEMY_071_DEBIT_RANK_REFUSED skill=1419:2");
			return;
		}
		throw new AssertionError("An undefined rank was accepted");
	}

	private static Element definition(Path stock, String folder, String tag, int id) throws Exception
	{
		final int start = id / 100 * 100;
		final String file = String.format(Locale.ROOT, "%05d-%05d.xml", start, start + 99);
		final Path path = AcademyCampaign.plain(stock.resolve("data/stats").resolve(folder).resolve(file));
		final var factory = DocumentBuilderFactory.newInstance();
		factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
		factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
		factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
		final var nodes = factory.newDocumentBuilder().parse(path.toFile()).getDocumentElement().getElementsByTagName(tag);
		Element definition = null;
		for (int i = 0; i < nodes.getLength(); i++)
		{
			final var entry = (Element) nodes.item(i);
			if (entry.getParentNode() == entry.getOwnerDocument().getDocumentElement() && entry.getAttribute("id").equals(Integer.toString(id)))
			{
				if (definition != null) { throw new IOException("ACADEMY_071_DEBIT_DEFINITION_DUPLICATE " + id); }
				definition = entry;
			}
		}
		if (definition == null) { throw new IOException("ACADEMY_071_DEBIT_DEFINITION " + id); }
		return definition;
	}

	private AcademyStockDebit071() { }
}
