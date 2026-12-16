import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.constantpool.MemberRefEntry;
import java.lang.classfile.constantpool.MethodHandleEntry;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeDynamicInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.jar.JarFile;

/** Standalone JDK 25 inspection, outside the trainer. No archive class loading or release authority output. */
public final class AcademyCompatibilityReview072
{
	private static final String PREVIOUS = "c3ea6d9e735d031bb5aa9714212f6aa5ab3f8b5405883192bf4ee4e3b5ffed06";
	private static final String REJECTED = "c25feef5c7844d904cb4695f5060f1536df8ddc0867b941546d0d1785549d682";
	private static final String CANDIDATE = "15720c90585854fd665018813dab2940b85d33118191d9509d9d3b089656937c";
	private static final String DISPATCH = "908f6c6335bb9a37c75a97013f10b20d5529a1c512680a90e616c17f5a0b2451";
	private static final String INVENTORY = "c1d5f470f3c8b1bc76e854ccf2b5e113aac8cff37447d216a6d106c3e70f7d12";
	private static final String COURSE_ENGINE = "98c60ef3b0e0e2bab8977e37872e054471e6a1dd6708a3b538d3c257e14771ce";
	private static final String FAMILY_ENGINE = "eb096de00967455ee52ee4330ed8b26c00b086358c9503dfc0026659593b51ea";

	private static String hash(byte[] bytes) throws Exception
	{
		return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
	}

	private static Map<String, byte[]> read(Path path, String expected) throws Exception
	{
		if (!expected.equals(hash(Files.readAllBytes(path)))) { throw new IOException("Archive pin " + path); }
		final var result = new TreeMap<String, byte[]>();
		try (var jar = new JarFile(path.toFile()))
		{
			final var unique = new HashSet<String>();
			for (var entry : java.util.Collections.list(jar.entries()))
			{
				if (!unique.add(entry.getName())) { throw new IOException("Duplicate " + entry.getName()); }
				if (entry.isDirectory()) { continue; }
				try (var input = jar.getInputStream(entry)) { result.put(entry.getName(), input.readAllBytes()); }
			}
		}
		if (!expected.equals(hash(Files.readAllBytes(path)))) { throw new IOException("Archive drift " + path); }
		return result;
	}

	private static Map<String, Integer> signatures(ClassModel type)
	{
		final var result = new TreeMap<String, Integer>();
		type.fields().forEach(f -> result.put(f.fieldName().stringValue() + ":" + f.fieldType().stringValue(), f.flags().flagsMask()));
		type.methods().forEach(m -> result.put(m.methodName().stringValue() + ":" + m.methodType().stringValue(), m.flags().flagsMask()));
		return result;
	}

	private static String header(ClassModel type)
	{
		return type.flags().flagsMask() + "/" + type.superclass().map(ClassEntry::asInternalName)
			+ "/" + type.interfaces().stream().map(ClassEntry::asInternalName).toList();
	}

	// Include method references and potential callbacks on constructed objects. This deliberately
	// follows both arms of guards. It does not infer external dispatch, reflection or actual execution.
	private static void courseReferences(Map<String, Set<String>> graph, Set<String> added)
	{
		final var queue = new ArrayDeque<String>();
		final var paths = new TreeMap<String, String>();
		final String combat = "org/l2jmobius/gameserver/phantoms/combat/";
		for (String key : graph.keySet())
		{
			if (key.equals(combat + "AcademyCampaign.main:([Ljava/lang/String;)V")
				|| key.startsWith(combat + "AcademyProgram070.inspectReleaseExecution:")
				|| key.startsWith(combat + "AcademyProgram070.applyRelease:"))
			{
				queue.add(key);
				paths.put(key, shortName(key));
			}
		}
		if (queue.size() != 3) { throw new IllegalStateException("Course entry points"); }
		final var references = new TreeSet<String>();
		while (!queue.isEmpty())
		{
			final String caller = queue.remove();
			for (String target : graph.get(caller))
			{
				if (added.contains(target)) { references.add(paths.get(caller) + " -> " + shortName(target)); }
				if (graph.containsKey(target) && !paths.containsKey(target))
				{
					paths.put(target, paths.get(caller) + " -> " + shortName(target));
					queue.add(target);
				}
			}
		}
		if (paths.keySet().stream().noneMatch(k -> k.startsWith(combat + "AcademyCampaignWorker.episode:"))
			|| paths.keySet().stream().noneMatch(k -> k.contains("/AcademyActors$") && k.contains(".calculateRewards:")))
		{ throw new IllegalStateException("Worker or reward callback omitted"); }
		references.forEach(path -> System.err.println("Course path " + path));
		System.err.printf("Course paths=%d reached=%d methods=%d%n", references.size(), paths.size(), graph.size());
	}

	private static String shortName(String key)
	{
		final String symbol = key.substring(0, key.indexOf(':'));
		return symbol.substring(symbol.lastIndexOf('/') + 1);
	}

	private static void reference(Set<String> edges, MemberRefEntry ref)
	{
		final String owner = ref.owner().asInternalName();
		edges.add(owner + "." + ref.name().stringValue() + ":" + ref.type().stringValue());
		edges.add(owner + ".<clinit>:()V");
	}

	private static void engineReferences(Map<String, byte[]> trainer, Path course, Path family) throws Exception
	{
		final var old = read(course, COURSE_ENGINE);
		final var current = read(family, FAMILY_ENGINE);
		final var added = new HashSet<String>();
		for (var entry : current.entrySet())
		{
			final var prior = old.get(entry.getKey());
			if (!entry.getKey().endsWith(".class") || Arrays.equals(prior, entry.getValue())) { continue; }
			final var type = ClassFile.of().parse(entry.getValue());
			final var delta = signatures(type);
			if (prior != null) { delta.keySet().removeAll(signatures(ClassFile.of().parse(prior)).keySet()); }
			delta.keySet().forEach(name -> added.add(type.thisClass().asInternalName() + "." + name));
		}
		final var uses = new TreeSet<String>();
		final var graph = new TreeMap<String, Set<String>>();
		for (var entry : trainer.entrySet())
		{
			if (!entry.getKey().endsWith(".class")) { continue; }
			final var type = ClassFile.of().parse(entry.getValue());
			final String owner = type.thisClass().asInternalName();
			final var callbacks = new TreeSet<String>();
			for (var method : type.methods())
			{
				final int flags = method.flags().flagsMask();
				if (!Modifier.isStatic(flags) && !Modifier.isPrivate(flags) && !method.methodName().equalsString("<init>"))
				{ callbacks.add(owner + "." + method.methodName().stringValue() + ":" + method.methodType().stringValue()); }
			}
			for (var method : type.methods())
			{
				if (method.code().isEmpty()) { continue; }
				final var edges = new TreeSet<String>();
				graph.put(owner + "." + method.methodName().stringValue() + ":" + method.methodType().stringValue(), edges);
				if (method.methodName().equalsString("<init>")) { edges.addAll(callbacks); }
				for (var instruction : method.code().get())
				{
					if (instruction instanceof InvokeDynamicInstruction dynamic)
					{
						for (var arg : dynamic.invokedynamic().bootstrap().arguments())
						{
							if (arg instanceof MethodHandleEntry handle) { reference(edges, handle.reference()); }
						}
					}
					final MemberRefEntry ref = instruction instanceof InvokeInstruction call ? call.method()
						: instruction instanceof FieldInstruction field ? field.field() : null;
					if (ref == null) { continue; }
					reference(edges, ref);
					final String symbol = ref.owner().asInternalName() + "." + ref.name().stringValue() + ":" + ref.type().stringValue();
					if (added.contains(symbol))
					{ uses.add(type.thisClass().asInternalName() + "." + method.methodName().stringValue() + " -> " + symbol); }
				}
			}
		}
		uses.forEach(System.err::println);
		System.err.println("Direct family engine references=" + uses.size());
		courseReferences(graph, added);
	}

	public static void main(String[] args) throws Exception
	{
		if (args.length != 6 && args.length != 7)
		{ throw new IllegalArgumentException("previous.jar rejected.jar candidate.jar inventory.txt course.jar family.jar [dispatch.jar]"); }
		final var old = read(Path.of(args[0]), PREVIOUS);
		final var rejected = read(Path.of(args[1]), REJECTED);
		final var guarded = read(Path.of(args[2]), CANDIDATE);
		final var next = args.length == 7 ? read(Path.of(args[6]), DISPATCH) : guarded;
		if (!guarded.keySet().equals(next.keySet())) { throw new IOException("Dispatch entry set"); }
		if (!next.keySet().containsAll(old.keySet()) || !next.keySet().equals(rejected.keySet())) { throw new IOException("Entry set"); }
		final var changes = new StringBuilder();
		final var table = new StringBuilder("change\tentry\tsha256_071\tsha256_c25feef5\tsha256_15720c90");
		if (args.length == 7) { table.append("\tsha256_908f6c63"); }
		table.append('\n');
		final var removed = new HashSet<String>();
		int unchanged = 0, added = 0, modified = 0, differences = 0, checked = 0;
		for (var entry : next.entrySet())
		{
			final String name = entry.getKey();
			final byte[] before = old.get(name), after = entry.getValue();
			final byte[] original = rejected.get(name);
			if (!Arrays.equals(after, guarded.get(name)))
			{
				if (!name.equals("org/l2jmobius/gameserver/phantoms/combat/AcademyFamilyOutcome072.class"))
				{ throw new IOException("Unexpected dispatcher change " + name); }
				System.err.println("Dispatcher change " + name);
			}
			if (Arrays.equals(before, after) != Arrays.equals(before, original)) { throw new IOException("Delta membership " + name); }
			if (!Arrays.equals(after, original)) { System.err.println("Revised entry " + name); }
			if (Arrays.equals(before, after)) { unchanged++; continue; }
			if (!name.matches("org/l2jmobius/gameserver/phantoms/(combat|player)/[A-Za-z0-9_$]+[.]class"))
			{ throw new IOException("Unexpected change " + name); }
			final var current = ClassFile.of().parse(after);
			final String owner = current.thisClass().asInternalName();
			if (!name.equals(owner + ".class") || current.majorVersion() != 69) { throw new IOException("Class identity " + name); }
			changes.append(name).append('\n');
			table.append(before == null ? "ADD" : "MODIFY").append('\t').append(name).append('\t')
				.append(before == null ? "-" : hash(before)).append('\t').append(hash(original)).append('\t').append(hash(guarded.get(name)));
			if (args.length == 7) { table.append('\t').append(hash(after)); }
			table.append('\n');
			if (before == null) { added++; continue; }
			modified++;
			final var previous = ClassFile.of().parse(before);
			if (!owner.equals(previous.thisClass().asInternalName()) || !header(previous).equals(header(current)))
			{
				System.err.println("Changed class header " + owner + " " + header(previous) + " -> " + header(current));
				differences++;
			}
			final var members = signatures(current);
			for (var member : signatures(previous).entrySet())
			{
				final String key = owner + "." + member.getKey();
				final Integer flags = members.get(member.getKey());
				if (flags == null) { removed.add(key); }
				if (Modifier.isPrivate(member.getValue())) { continue; }
				checked++;
				if (!member.getValue().equals(flags))
				{
					System.err.println("Changed signature or flags " + key + " " + member.getValue() + " -> " + flags);
					differences++;
				}
			}
		}
		final byte[] bytes = changes.toString().getBytes(StandardCharsets.UTF_8);
		if (!INVENTORY.equals(hash(bytes)) || !Arrays.equals(bytes, Files.readAllBytes(Path.of(args[3]))))
		{ throw new IOException("Inventory mismatch"); }
		int stale = 0;
		for (var entry : next.entrySet())
		{
			if (!entry.getKey().endsWith(".class")) { continue; }
			for (var constant : ClassFile.of().parse(entry.getValue()).constantPool())
			{
				if (constant instanceof MemberRefEntry ref && removed.contains(ref.owner().asInternalName() + "."
					+ ref.name().stringValue() + ":" + ref.type().stringValue()))
				{
					System.err.println("Reference to removed member " + entry.getKey() + " " + ref.name());
					stale++;
				}
			}
		}
		engineReferences(next, Path.of(args[4]), Path.of(args[5]));
		System.err.printf("unchanged=%d added=%d modified=%d nonPrivate=%d differences=%d removedMembers=%d staleReferences=%d%n",
			unchanged, added, modified, checked, differences, removed.size(), stale);
		System.out.print(table);
		if (differences != 0 || stale != 0) { throw new IOException("Not a drop-in replacement. Requires manual review"); }
	}
}
