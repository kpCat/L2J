package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.*;

import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.instruction.InvokeInstruction;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarFile;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.stats.Formulas;

/** One conditional threshold obligation per actual stock attack dispatch branch. */
public final class AcademyBasicHitWork072
{
	private static final String SCHEMA = "ACADEMY_BASIC_HIT_WORK/1";
	private static final String EVIDENCE = "branches.tsv";
	static final String SCOPE = "CONDITIONAL_HIT_THRESHOLD";
	private static final String FORMULAS = Formulas.class.getName().replace('.', '/');
	private static final String CREATURE = Creature.class.getName().replace('.', '/');

	enum Branch
	{
		SIMPLE("doAttackHitSimple", 1),
		DUAL("doAttackHitByDual", 2),
		BOW("doAttackHitByBow", 1),
		CROSSBOW("doAttackHitByCrossBow", 1);

		final String method;
		final int rolls;

		Branch(String method, int rolls)
		{
			this.method = method;
			this.rolls = rolls;
		}
	}

	record Work(Map<Branch, String> confirmed, Set<String> results, String engine, String stock, String geo)
	{
		static final Work NONE = new Work(Map.of(), Set.of(), "-", "-", "-");
	}

	private record Observation(Branch branch, String witness, String reservation, String disposition) { }
	private record Bytecode(ClassModel model, String sha) { }
	record Dispatch(String creature, String formulas) { }

	public static void main(String[] args) throws Exception
	{
		if (args.length < 17 || (args.length - 9) % 8 != 0)
		{ throw new IllegalArgumentException("AcademyBasicHitWork072 <owned run> <output name> <owned plan run> <plan name> <plan SHA>"
			+ " <programme> <engine SHA> <stock SHA> <geo SHA> [<source plan> <SHA> <family> <reservation> <SHA> <result> <SHA> <owned native run>]..."); }
		DatabaseFactory.disableForProcess();
		final long started = System.nanoTime();
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final Path out = named(root, args[1], "");
		final Path planRun = AcademyFactorizedPlan.ownedRun(Path.of(args[2]));
		final var current = AcademyDiscoveryProbe072.manifest(named(planRun, args[3], ""), args[4]);
		final String index = field(current, "index");
		final Path programme = AcademyCampaign.plain(Path.of(args[5]));
		require(digest(AcademyCampaign.plain(programme.resolve("index.tsv"))).equals(index), "hit work accepted index");
		require(field(current, "laws").endsWith("\t" + args[7]), "stock threshold definition pin");
		final var dispatch = dispatch(args[6], false);
		final var observations = new EnumMap<Branch, Observation>(Branch.class);
		final var seen = new HashSet<String>();
		for (int i = 9; i < args.length; i += 8)
		{
			final var row = readObservation(planRun, current, index, args, i);
			require(seen.add(row.witness()) && observations.putIfAbsent(row.branch(), row) == null, "one independent pair per native hit path");
		}
		require(!observations.isEmpty() && !Files.exists(out), "new nonempty hit work");
		Files.createDirectory(out);
		try (var rows = writer(out.resolve(EVIDENCE)))
		{
			row(rows, "branch", "nativeThresholdCalls", "evidenceSha", "reservationSha", "result");
			for (var row : observations.values())
			{ row(rows, row.branch(), row.branch().rolls, row.witness(), row.reservation(), row.disposition()); }
		}
		try (var summary = writer(out.resolve("summary.tsv")))
		{
			row(summary, SCHEMA);
			row(summary, "planSha", args[4]);
			row(summary, "index", index);
			row(summary, "engine", args[6]);
			row(summary, "stock", args[7]);
			row(summary, "geo", args[8]);
			row(summary, "creatureClass", dispatch.creature());
			row(summary, "formulasClass", dispatch.formulas());
			row(summary, "scope", SCOPE);
			row(summary, "inputGuard", "ACTUAL_LAUNCH_ROUTE_ACCURACY_EVASION_LIGHT_HEIGHT_SIDE");
			row(summary, "verifiedRows", 0);
			row(summary, "qualificationAndBlindCredit", 0);
			row(summary, "fileSha256", EVIDENCE, digest(out.resolve(EVIDENCE)));
		}
		System.out.printf("ACADEMY_BASIC_HIT_WORK paths=%d matched=%d elapsedNs=%d%n", observations.size(),
			observations.values().stream().filter(row -> row.disposition().equals("NUMERIC_APPLICABILITY_CONFIRMED")).count(), System.nanoTime() - started);
	}

	static Dispatch dispatch(String enginePin, boolean joint) throws Exception
	{
		final Path engine = PhantomSimCompatibility052.strictLoadedJar(Formulas.class);
		require(engine.equals(PhantomSimCompatibility052.strictLoadedJar(Creature.class)) && digest(engine).equals(enginePin),
			"actual shared stock dispatch engine");
		final Bytecode creature, formulas;
		try (var jar = new JarFile(engine.toFile()))
		{
			creature = bytecode(jar, CREATURE);
			formulas = bytecode(jar, FORMULAS);
		}
		final String paired = "(L" + CREATURE + ";L" + CREATURE + ";)";
		for (var branch : Branch.values())
		{
			require(calls(creature, "doAttackNative", CREATURE, branch.method, null) >= 1
				&& calls(creature, branch.method, FORMULAS, "calcHitMiss", paired + "Z") == branch.rolls
				&& (!joint || calls(creature, branch.method, FORMULAS, "calcCrit", paired + "Z") == branch.rolls),
				"one common stock roll primitive for " + branch);
		}
		require(calls(formulas, "calcHitMiss", FORMULAS, "physicalHitChance", paired + "I") == 1
			&& calls(formulas, "calcHitMiss", FORMULAS, "physicalHitChance", "(ID)I") == 1
			&& calls(formulas, "physicalHitChance", FORMULAS, "applyPhysicalHitCondition", "(ID)I") == 3,
			"stock and audited hit paths use the same threshold calculation");
		if (joint)
		{
			final String critical = paired.substring(0, paired.length() - 1) + "Lorg/l2jmobius/gameserver/model/skill/Skill;)";
			require(calls(formulas, "calcCrit", FORMULAS, "calcCrit", critical + "Z") == 1
				&& calls(formulas, "calcCrit", FORMULAS, "physicalCriticalRate", critical + "D") == 1,
				"ordinary critical uses the native threshold");
		}
		return new Dispatch(creature.sha(), formulas.sha());
	}

	static Work read(Path path, String pin, String planPin, String index, String stockLaws) throws IOException
	{
		final Path root = AcademyCampaign.plain(path);
		final Path summary = AcademyCampaign.plain(root.resolve("summary.tsv"));
		require(digest(summary).equals(pin), "shared hit work pin");
		final var manifest = Files.readAllLines(summary);
		require(manifest.getFirst().equals(SCHEMA) && field(manifest, "planSha").equals(planPin)
			&& field(manifest, "index").equals(index) && stockLaws.endsWith("\t" + field(manifest, "stock"))
			&& field(manifest, "scope").equals(SCOPE) && manifest.contains("verifiedRows\t0")
			&& manifest.contains("qualificationAndBlindCredit\t0"), "same stock threshold curriculum");
		final var confirmed = new EnumMap<Branch, String>(Branch.class);
		final var seen = java.util.EnumSet.noneOf(Branch.class);
		final var results = new HashSet<String>();
		try (var in = reader(table(root, manifest, EVIDENCE)))
		{
			header(in, "branch", "nativeThresholdCalls", "evidenceSha", "reservationSha", "result");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 5 && f[2].matches("[0-9a-f]{64}") && f[3].matches("[0-9a-f]{64}")
					&& results.add(f[2]), "unique stock threshold observation");
				final Branch branch = Branch.valueOf(f[0]);
				require(seen.add(branch) && branch.rolls == Integer.parseInt(f[1]), "exact threshold branch");
				if (f[4].equals("NUMERIC_APPLICABILITY_CONFIRMED")) { confirmed.put(branch, f[2]); }
			}
		}
		return new Work(Map.copyOf(confirmed), Set.copyOf(results), field(manifest, "engine"), field(manifest, "stock"), field(manifest, "geo"));
	}

	static Branch branch(String binding) throws IOException
	{
		final String[] scope = binding.split("/", -1);
		require(scope.length == 6, "basic launch binding");
		final var type = WeaponType.valueOf(scope[3]);
		final var route = AcademyBasicAttackModel.route(type);
		require(route.name().equals(scope[2]) && route != AcademyBasicAttackModel.Route.NATIVE_ONLY, "exact stock basic route");
		return switch (route)
		{
			case SINGLE -> Branch.SIMPLE;
			case DUAL -> Branch.DUAL;
			case RANGED -> type == WeaponType.BOW ? Branch.BOW : Branch.CROSSBOW;
			default -> throw new IOException("ACADEMY_BASIC_HIT_ROUTE_UNKNOWN");
		};
	}

	private static Observation readObservation(Path planRun, List<String> current, String index, String[] args, int i) throws IOException
	{
		final Path source = named(planRun, args[i], "");
		final var manifest = AcademyDiscoveryProbe072.manifest(source, args[i + 1], true);
		for (String field : List.of("index", "catalogue", "laws"))
		{ require(field(manifest, field).equals(field(current, field)), "shared hit evidence " + field); }
		final var spec = AcademyDiscoveryProbe072.specification(source, manifest, args[i + 2]);
		require(spec.model() == Model.BASIC_LAUNCH, "only ordinary direct attack probes certify stock thresholds");
		final Path nativeRun = AcademyFactorizedPlan.ownedRun(Path.of(args[i + 7]));
		final Path request = AcademyCampaign.plain(named(nativeRun, args[i + 3], ".tsv"));
		final Path result = AcademyCampaign.plain(named(nativeRun, args[i + 5], ".tsv"));
		AcademyDiscoveryProbe072.verifyReservation(request, args[i + 4], args[i + 1], index, spec);
		final var assessment = AcademyDiscoveryProbe072.assessment(result, args[i + 6], args[i + 1], args[i + 4], spec);
		require(assessment.scope().equals(SCOPE) && assessment.engine().equals(args[6]) && assessment.stock().equals(args[7])
			&& assessment.geometry().equals(args[8]), "same native threshold dependency environment");
		return new Observation(branch(spec.path()), args[i + 6], args[i + 4], assessment.state());
	}

	private static long calls(Bytecode bytecode, String method, String owner, String target, String descriptor)
	{
		return bytecode.model().methods().stream().filter(m -> m.methodName().equalsString(method))
			.flatMap(m -> m.code().stream().flatMap(code -> code.elementStream()))
			.filter(InvokeInstruction.class::isInstance).map(InvokeInstruction.class::cast)
			.filter(call -> call.owner().asInternalName().equals(owner) && call.name().equalsString(target)
				&& (descriptor == null || call.type().equalsString(descriptor))).count();
	}

	private static Bytecode bytecode(JarFile jar, String name) throws Exception
	{
		final var entry = jar.getJarEntry(name + ".class");
		require(entry != null && entry.getSize() > 0 && entry.getSize() < 4 * 1024 * 1024, "pinned stock class in bounded jar entry");
		try (var stream = jar.getInputStream(entry))
		{
			final byte[] bytes = stream.readNBytes((int) entry.getSize() + 1);
			require(bytes.length == entry.getSize(), "complete stock bytecode");
			final String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
			return new Bytecode(ClassFile.of().parse(bytes), sha);
		}
	}

	private static String field(List<String> rows, String name) throws IOException { return AcademyDiscoveryProbe072.entry(rows, name); }

	private static Path named(Path root, String name, String suffix) throws IOException
	{
		require(name.matches("[a-z][a-z0-9-]{0,39}"), "owned hit work name");
		return root.resolve(name + suffix);
	}

	private AcademyBasicHitWork072() { }
}
