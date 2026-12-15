package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.require;

import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.Instruction;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.zip.ZipFile;

import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.ai.FortSiegeGuardAI;
import org.l2jmobius.gameserver.ai.SiegeGuardAI;
import org.l2jmobius.gameserver.config.custom.FakePlayersConfig;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.WorldObject;
import org.l2jmobius.gameserver.model.actor.Attackable;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Npc;
import org.l2jmobius.gameserver.model.actor.Playable;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.Summon;
import org.l2jmobius.gameserver.model.actor.holders.npc.AggroInfo;
import org.l2jmobius.gameserver.model.actor.instance.Pet;
import org.l2jmobius.gameserver.model.actor.instance.Servitor;
import org.l2jmobius.gameserver.model.skill.Skill;

/** The local write at a stock EffectPoint call site. World selection and subsequent AI stay native. */
final class AcademyStockThreat072
{
	static final String SCHEMA = "ACADEMY_STOCK_EFFECT_POINT/1";
	static final String SOURCE_SCHEMA = "ACADEMY_STOCK_EFFECT_POINT_SOURCE/1";
	static final String LINKED_SCHEMA = "ACADEMY_STOCK_EFFECT_POINT_LINKED/1";
	static final String LINKED_LOCAL = LINKED_SCHEMA + "/AFTER_NATIVE_LINKED_CAST_ADMISSION";
	static final String NPC_LOCAL = SOURCE_SCHEMA + "/NO_LOCAL_WRITE_AFTER_EXACT_NPC_CAST_ADMISSION";
	private static final String THREAT = "null/EffectPoint/NONE/THREAT/CAST";
	private static final Map<Class<?>, String> STOCK = Map.of(
		Creature.class, "9ca503624ba18ba28aec1ad9b91c1e960cbdd9162d41d68fac73ef82c17ac857",
		Attackable.class, "de030a558f88b91b6fa8e98a36900e0d695d1236d0d1153c6176a9755cf3ab4d",
		AggroInfo.class, "5cc08e1a6b30b3f056ee7f27e10a3e779f259a5597558d189020942211bfe5e6",
		Skill.class, "1d30bef523006bd6cc0ec4d3f2d52d856b66c995f95f84b795796df53fac4c4d",
		World.class, "648161b9ad1030995092ae7b4f8bbf90716837ccd8f3d5ca53db2e4f852523b3");

	record Law(int perceptionRadius, int levelMultiplier, int levelOffset, String sourcePin)
	{
		int observedAmount(Skill rank, int npcLevel)
		{
			return rank.getEffectPoint() * levelMultiplier / (npcLevel + levelOffset);
		}
	}

	/** At the individual native write boundary, using current facts from the same phase and source. */
	record Entry(boolean present, long hate) { }

	static boolean intrinsic(String operator) { return operator.equals(THREAT); }

	/** The same local law applies after dispatch when the native cast uses the summon identity. */
	static boolean linkedCastSource(Creature caster)
	{
		return caster instanceof Summon summon && (caster instanceof Pet || caster instanceof Servitor)
			&& linkedCallbacks(caster.getClass()) && summon.getOwner() != null
			&& caster.isPlayable() && caster.isSummon() && caster.asPlayer() == summon.getOwner();
	}

	private static boolean linkedCallbacks(Class<?> type)
	{
		try
		{
			return type.getMethod("isPlayable").getDeclaringClass() == Playable.class
				&& type.getMethod("isSummon").getDeclaringClass() == Summon.class
				&& type.getMethod("asPlayer").getDeclaringClass() == Summon.class
				&& type.getMethod("callSkill", Skill.class, List.class).getDeclaringClass() == Creature.class;
		}
		catch (NoSuchMethodException incompatible) { return false; }
	}

	static String linkedSourcePin() throws Exception
	{
		require(linkedCallbacks(Pet.class) && linkedCallbacks(Servitor.class), "stock linked cast predicates and call site");
		final var engine = PhantomSimCompatibility052.strictLoadedJar(Creature.class);
		final var pins = new TreeMap<String, String>();
		try (var jar = new ZipFile(engine.toFile()))
		{
			for (var type : List.of(Playable.class, Summon.class, Pet.class, Servitor.class))
			{
				require(engine.equals(PhantomSimCompatibility052.strictLoadedJar(type)), "one linked stock engine");
				final var entry = jar.getEntry(type.getName().replace('.', '/') + ".class");
				require(entry != null && entry.getSize() > 0 && entry.getSize() <= 512 * 1024, "bounded linked authority");
				try (var in = jar.getInputStream(entry))
				{
					final byte[] bytes = in.readNBytes(512 * 1024 + 1);
					pins.put(type.getName(), HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
				}
			}
		}
		return PhantomCombatScenarioGenerator.digest(LINKED_SCHEMA + "\n" + load().sourcePin() + "\n" + pins);
	}

	static String readLinkedParity(Path path, String pin, String environment) throws Exception
	{
		require(Files.size(path) <= 4096 && AcademyDiscoveryPlan072.digest(path).equals(pin), "sealed linked EffectPoint parity");
		final var rows = Files.readAllLines(path);
		final var authority = linkedSourcePin();
		require(rows.size() == 4 && rows.getFirst().equals(LINKED_SCHEMA) && rows.get(1).equals(environment + "\t" + authority),
			"linked EffectPoint parity belongs to this exact environment");
		final var pet = rows.get(2).split("\t", -1);
		final var servitor = rows.get(3).split("\t", -1);
		require(matchesLinked(pet, "PET", "SKILL_SEEN") && matchesLinked(servitor, "SERVITOR", "CAST_TARGET")
			&& !pet[1].equals(servitor[1]) && !pet[2].equals(servitor[2]), "independent linked source and phase contrasts");
		return authority;
	}

	private static boolean matchesLinked(String[] sample, String source, String phase)
	{
		return sample.length == 9 && sample[0].equals(source) && sample[1].matches("[1-9][0-9]*")
			&& sample[2].matches("[1-9][0-9]*:[1-9][0-9]*") && sample[3].equals(phase)
			&& sample[4].matches("[1-9][0-9]*") && sample[5].matches("[1-9][0-9]*")
			&& !sample[4].equals(sample[5]) && sample[6].matches("[1-9][0-9]{0,17}") && sample[7].matches("[1-9][0-9]{0,17}")
			&& Long.parseLong(sample[7]) > Long.parseLong(sample[6]) && sample[7].equals(sample[8]);
	}

	/** The two stock call sites are disabled for this source. Other hate writers still execute. */
	static boolean npcLocalWriteInactive(Class<?> source)
	{
		if (!Npc.class.isAssignableFrom(source)) { return false; }
		try
		{
			return source.getMethod("isPlayable").getDeclaringClass() == WorldObject.class
				&& source.getMethod("asPlayer").getDeclaringClass() == WorldObject.class;
		}
		catch (NoSuchMethodException incompatible) { return false; }
	}

	/** One actual source and one entry, regardless of recipient role or signed rank points. */
	static Optional<Entry> npcLocal(Skill rank, Creature source, Attackable recipient)
	{
		return exactRank(rank) && sameScene(source, recipient) && npcLocalWriteInactive(source.getClass())
			&& !source.isPlayable() && source.asPlayer() == null ? Optional.of(current(source, recipient)) : Optional.empty();
	}

	static String sourcePin() throws Exception
	{
		final var law = load();
		final var engine = PhantomSimCompatibility052.strictLoadedJar(WorldObject.class);
		require(engine.equals(PhantomSimCompatibility052.strictLoadedJar(Creature.class)), "one stock engine for EffectPoint source");
		try (var jar = new ZipFile(engine.toFile()))
		{
			final var entry = jar.getEntry(WorldObject.class.getName().replace('.', '/') + ".class");
			require(entry != null && entry.getSize() > 0 && entry.getSize() <= 512 * 1024, "bounded EffectPoint source authority");
			try (var in = jar.getInputStream(entry))
			{
				final var code = in.readNBytes(512 * 1024 + 1);
				final var model = ClassFile.of().parse(code);
				require(operations(model, "isPlayable").equals(List.of(Opcode.ICONST_0, Opcode.IRETURN))
					&& operations(model, "asPlayer").equals(List.of(Opcode.ACONST_NULL, Opcode.ARETURN)), "stock NPC source predicates");
				final var pin = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(code));
				return PhantomCombatScenarioGenerator.digest(SOURCE_SCHEMA + "\n" + law.sourcePin() + "\n" + pin);
			}
		}
	}

	static String readSourceParity(Path path, String pin, String environment) throws Exception
	{
		require(Files.size(path) <= 4096 && AcademyDiscoveryPlan072.digest(path).equals(pin), "sealed EffectPoint source parity");
		final var rows = Files.readAllLines(path);
		final var sourcePin = sourcePin();
		require(rows.size() == 4 && rows.getFirst().equals(SOURCE_SCHEMA) && rows.get(1).equals(environment + "\t" + sourcePin),
			"EffectPoint source parity belongs to this exact observation environment");
		final var first = rows.get(2).split("\t", -1);
		final var second = rows.get(3).split("\t", -1);
		require(matchesSource(first) && matchesSource(second) && !first[0].equals(second[0]) && !first[1].equals(second[1])
			&& !first[2].equals(second[2]), "independent NPC cast source contrasts");
		return sourcePin;
	}

	private static boolean matchesSource(String[] row)
	{
		return row.length == 7 && row[0].matches("[1-9][0-9]*") && row[1].matches("[1-9][0-9]*")
			&& row[2].matches("[1-9][0-9]*:[1-9][0-9]*") && Long.parseLong(row[3]) > 0 && row[3].equals(row[4])
			&& Double.isFinite(Double.parseDouble(row[5])) && Double.isFinite(Double.parseDouble(row[6]))
			&& Double.parseDouble(row[6]) > Double.parseDouble(row[5]) && Double.parseDouble(row[5]) > 0;
	}

	static boolean stockTemplate(int id)
	{
		final var template = NpcData.getInstance().getTemplate(id);
		if (template == null) { return false; }
		try
		{
			final var type = Class.forName("org.l2jmobius.gameserver.model.actor.instance." + template.getType(),
				false, Attackable.class.getClassLoader());
			return !Attackable.class.isAssignableFrom(type) || stockReceiver(type);
		}
		catch (ClassNotFoundException | LinkageError incompatible) { return false; }
	}

	static String readParity(Path path, String pin, String environment) throws Exception
	{
		require(Files.size(path) <= 4096 && AcademyDiscoveryPlan072.digest(path).equals(pin), "sealed stock EffectPoint parity");
		final var rows = Files.readAllLines(path);
		final var law = load();
		require(rows.size() == 4 && rows.getFirst().equals(SCHEMA) && rows.get(1).equals(environment + "\t" + law.sourcePin()),
			"stock EffectPoint parity belongs to this exact observation environment");
		final var first = rows.get(2).split("\t", -1);
		final var second = rows.get(3).split("\t", -1);
		require(matches(first) && matches(second) && !first[0].equals(second[0]) && !first[1].equals(second[1]),
			"independent native EffectPoint contrasts");
		return law.sourcePin();
	}

	private static boolean matches(String[] sample)
	{
		return sample.length == 8 && sample[0].matches("[1-9][0-9]*") && sample[1].matches("[1-9][0-9]*")
			&& sample[2].matches("[1-9][0-9]*:[1-9][0-9]*") && sample[3].matches("[1-9][0-9]*:[1-9][0-9]*")
			&& Long.parseLong(sample[4]) > 0 && Long.parseLong(sample[5]) > Long.parseLong(sample[4])
			&& Long.parseLong(sample[6]) > Long.parseLong(sample[5]) && sample[6].equals(sample[7]);
	}

	static boolean stockReceiver(Class<?> receiver)
	{
		if (!Attackable.class.isAssignableFrom(receiver)) { return false; }
		try
		{
			return receiver.getMethod("addDamageHate", Creature.class, long.class, long.class).getDeclaringClass() == Attackable.class
				&& receiver.getMethod("reduceHate", Creature.class, long.class).getDeclaringClass() == Attackable.class;
		}
		catch (NoSuchMethodException incompatible) { return false; }
	}

	/** Called after the native cast target is admitted, before any aggro list or AI re-evaluation. */
	static Optional<Entry> direct(Law law, Skill rank, Creature source, Attackable recipient)
	{
		if (law == null || !exactRank(rank) || !sameScene(source, recipient) || !source.isPlayable()
			|| !(source instanceof Player) && !linkedCastSource(source)
			|| recipient.isPlayable() || !stockReceiver(recipient.getClass())) { return Optional.empty(); }
		final Entry before = current(source, recipient);
		final int points = rank.getEffectPoint();
		if (points > 0)
		{
			if (!recipient.hasAI() || recipient.getAI() instanceof SiegeGuardAI || recipient.getAI() instanceof FortSiegeGuardAI)
			{ return Optional.empty(); }
			return before.present() ? add(source, before, points) : Optional.of(before);
		}
		return points == 0 ? Optional.of(before) : credit(source, recipient, before, -points);
	}

	/** The caller supplies one observer already visited by the native visibility procedure. */
	static Optional<Entry> seen(Law law, Skill rank, Creature caster, Attackable observer, List<WorldObject> actualRecipients,
		WorldObject recipient)
	{
		if (law == null || !exactRank(rank) || !sameScene(caster, observer) || !stockReceiver(observer.getClass())
			|| actualRecipients == null || recipient == null || !actualRecipients.contains(recipient)
			|| !(caster instanceof Player) && !linkedCastSource(caster)
			|| observer.getLevel() <= 0 || observer.getLevel() + law.levelOffset() <= 0)
		{ return Optional.empty(); }
		final var player = caster.asPlayer();
		if (player == null) { return Optional.empty(); }
		final Creature source = caster.isSummon() ? caster : player;
		final var before = current(source, observer);
		if (rank.getEffectPoint() <= 0 || !observer.hasAI() || observer.getAI().getIntention() != Intention.ATTACK
			|| player.hasSummon() && actualRecipients.size() == 1 && actualRecipients.contains(player.getSummon())
			|| recipient != observer && recipient != observer.getTarget()) { return Optional.of(before); }
		return credit(source, observer, before, law.observedAmount(rank, observer.getLevel()));
	}

	private static Optional<Entry> credit(Creature source, Attackable recipient, Entry before, int amount)
	{
		if (source == recipient || recipient.isFakePlayer() && !FakePlayersConfig.FAKE_PLAYER_AGGRO_FPC && source.isFakePlayer())
		{ return Optional.of(before); }
		final var player = source.asPlayer();
		final var trap = player == null ? null : player.getTrap();
		return add(source, before, trap != null && trap.isTriggered() ? 0 : amount == 0 ? 1 : amount);
	}

	private static boolean sameScene(Creature first, Creature second)
	{
		return first != null && second != null && first.getInstanceId() == second.getInstanceId();
	}

	static Entry current(Creature source, Attackable observer)
	{
		final var entry = observer.getAggroList().get(source);
		return entry == null ? new Entry(false, 0) : new Entry(true, entry.getHate());
	}

	private static boolean exactRank(Skill rank)
	{
		return rank != null && rank == AcademyMechanisticModel.rank(rank.getId(), rank.getLevel());
	}

	private static Optional<Entry> add(Creature source, Entry before, long delta)
	{
		if (!before.present() && before.hate() != 0) { return Optional.empty(); }
		// The detached holder cannot be found in the stock aggro map and emits no native receipt.
		final var counter = new AggroInfo(source);
		counter.addHate(before.hate());
		if (counter.getHate() != before.hate()) { return Optional.empty(); }
		counter.addHate(delta);
		return Optional.of(new Entry(true, counter.getHate()));
	}

	/** Load the approved stock call sites. Balance operands come from bytecode, not planner constants. */
	static Law load() throws Exception
	{
		require(Runtime.version().feature() == 25, "JDK25 stock EffectPoint reader");
		final var engine = PhantomSimCompatibility052.strictLoadedJar(Creature.class);
		final var inputs = new TreeMap<String, String>();
		byte[] creature = null;
		try (var jar = new ZipFile(engine.toFile()))
		{
			for (var entry : STOCK.entrySet())
			{
				final var type = entry.getKey();
				require(engine.equals(PhantomSimCompatibility052.strictLoadedJar(type)), "one stock engine for EffectPoint");
				final var member = jar.getEntry(type.getName().replace('.', '/') + ".class");
				require(member != null && member.getSize() > 0 && member.getSize() <= 512 * 1024, "bounded EffectPoint authority bytecode");
				try (var in = jar.getInputStream(member))
				{
					final byte[] code = in.readNBytes(512 * 1024 + 1);
					final String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(code));
					require(hash.equals(entry.getValue()), "changed EffectPoint authority " + type.getName());
					inputs.put(type.getName(), hash);
					if (type == Creature.class) { creature = code; }
				}
			}
		}
		final var model = ClassFile.of().parse(creature);
		final var call = instructions(model, "callSkillNative");
		final var sight = instructions(model, "lambda$callSkillNative$0");
		final int scan = invocation(call, World.class, "forEachVisibleObjectInRange");
		final int add = invocation(sight, Attackable.class, "addDamageHate");
		require(scan >= 7 && call.get(scan - 1).opcode() == Opcode.INVOKEDYNAMIC && add >= 9
			&& sight.get(add - 7).opcode() == Opcode.IMUL && sight.get(add - 3).opcode() == Opcode.IADD
			&& sight.get(add - 2).opcode() == Opcode.IDIV && sight.get(add - 1).opcode() == Opcode.I2L,
			"expected stock EffectPoint argument expressions");
		return new Law(integer(call.get(scan - 6)), integer(sight.get(add - 8)), integer(sight.get(add - 4)),
			PhantomCombatScenarioGenerator.digest(SCHEMA + "\n" + AcademyKnowledge.enginePin() + "\n" + inputs));
	}

	private static List<Instruction> instructions(java.lang.classfile.ClassModel model, String name) throws IOException
	{
		final var matches = model.methods().stream().filter(method -> method.methodName().equalsString(name)).toList();
		require(matches.size() == 1 && matches.getFirst().code().isPresent(), "one stock method " + name);
		return matches.getFirst().code().orElseThrow().elementStream().filter(Instruction.class::isInstance)
			.map(Instruction.class::cast).toList();
	}

	private static List<Opcode> operations(java.lang.classfile.ClassModel model, String name) throws IOException
	{
		return instructions(model, name).stream().map(Instruction::opcode).toList();
	}

	private static int invocation(List<Instruction> code, Class<?> owner, String name) throws IOException
	{
		int found = -1;
		for (int i = 0; i < code.size(); i++)
		{
			if (code.get(i) instanceof InvokeInstruction invoke && invoke.owner().asInternalName().equals(owner.getName().replace('.', '/'))
				&& invoke.name().equalsString(name))
			{
				require(found < 0, "one stock call for " + name);
				found = i;
			}
		}
		require(found >= 0, "missing stock call for " + name);
		return found;
	}

	private static int integer(Instruction instruction) throws IOException
	{
		if (instruction instanceof ConstantInstruction constant && constant.constantValue() instanceof Integer value) { return value; }
		throw new IOException("Missing stock EffectPoint integer operand");
	}

	private AcademyStockThreat072() { }
}
