package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.l2jmobius.gameserver.phantoms.combat.AcademyMechanisticModel.Rule;
import org.l2jmobius.gameserver.phantoms.combat.AcademyReleaseLineage.Approval;
import org.l2jmobius.gameserver.phantoms.combat.AcademyReleaseLineage.Boundary;
import org.l2jmobius.gameserver.phantoms.combat.AcademyReleaseLineage.NativeInputs;
import org.l2jmobius.gameserver.phantoms.combat.AcademyReleaseLineage.Release;

/** No native execution or publication. The benchmark reads definitions for identical catalogue rank references. */
public final class AcademyModel072Checks
{
	public static void main(String[] args) throws Exception
	{
		if (args.length != 3 || !Boolean.getBoolean("phantom.academy.standalone"))
		{ throw new IllegalArgumentException("Usage: AcademyModel072Checks <owned run> <plan directory> <sealed course069>"); }
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final Path plan = AcademyCampaign.plain(Path.of(args[1]));
		final Path stock = AcademyCampaign.plain(Path.of("."));
		require(plan.startsWith(root) && stock.startsWith(root) && !plan.equals(root) && !stock.equals(root));
		final Path scratch = Files.createDirectory(root.resolve("release-check"));
		checkLineage(scratch);
		final String stockPin = AcademyKnowledge.stockPin(stock, true);
		reject(() -> AcademyKnowledge.load(plan.resolve("summary.tsv"), stockPin));
		AcademyCampaign.loadCatalogueStock(stock, true);
		checkStock();
		AcademyStockDebit071.checkLoadedRankParity(stock, AcademyCampaign.plain(Path.of(args[2])), AcademyMechanisticModel::rank);
		benchmark(plan);
		System.out.println("ACADEMY_072_CHECKS_OK releaseEdges=2 wrongParent=1 wrongSchema=1 wrongDelta=1 replacedBoundary=1 oldDescriptor=1 modelRejectedByReader=1");
		System.exit(0);
	}

	private static void checkStock()
	{
		final var first = AcademyMechanisticModel.rank(10, 1);
		final var second = AcademyMechanisticModel.rank(10, 2);
		require(first != null && second != null && first.getItemConsumeCount() != second.getItemConsumeCount()
			&& AcademyMechanisticModel.rank(9, 1022) == null && AcademyMechanisticModel.rank(0, 0) == null);
	}

	private static void benchmark(Path plan) throws IOException
	{
		final var refs = new HashMap<Long, Integer>();
		final var drivers = new HashSet<String>();
		try (var file = new BufferedReader(new InputStreamReader(new GZIPInputStream(Files.newInputStream(plan.resolve("drivers.tsv.gz"))), StandardCharsets.UTF_8)))
		{
			require(file.readLine().startsWith("driver\tfixture\t"));
			String line;
			while ((line = file.readLine()) != null)
			{
				final var f = line.split("\t", -1);
				require(f.length == 13 && drivers.add(f[0]));
				reference(refs, f[6]);
				if (!f[7].equals(f[6])) { reference(refs, f[7]); }
			}
		}
		require(drivers.size() == AcademyProgram070.DRIVER_COUNT);
		final var clock = ManagementFactory.getThreadMXBean();
		final long cpu = clock.getCurrentThreadCpuTime(), start = System.nanoTime();
		final var onDemand = new EnumMap<Rule, Long>(Rule.class);
		for (var entry : refs.entrySet())
		{
			final int id = (int) (entry.getKey() >>> 32), rank = entry.getKey().intValue();
			for (int repetition = 0; repetition < entry.getValue(); repetition++)
			{
				for (Rule rule : rules(id, rank)) { onDemand.merge(rule, 1L, Long::sum); }
			}
		}
		final long onDemandTime = System.nanoTime() - start, onDemandCpu = clock.getCurrentThreadCpuTime() - cpu;
		final long foldedCpu = clock.getCurrentThreadCpuTime(), foldedStart = System.nanoTime();
		final var folded = new EnumMap<Rule, Long>(Rule.class);
		for (var entry : refs.entrySet())
		{
			final int id = (int) (entry.getKey() >>> 32), rank = entry.getKey().intValue();
			for (Rule rule : rules(id, rank)) { folded.merge(rule, entry.getValue().longValue(), Long::sum); }
		}
		final long foldedTime = System.nanoTime() - foldedStart, elapsedCpu = clock.getCurrentThreadCpuTime() - foldedCpu;
		require(onDemand.equals(folded) && folded.keySet().equals(Set.of(Rule.values())));
		System.out.printf("ACADEMY_072_RANK_BENCH refs=%d unique=%d wallNs=%d/%d threadCpuNs=%d/%d rules=%s%n",
			refs.values().stream().mapToLong(Integer::longValue).sum(), refs.size(), onDemandTime, foldedTime, onDemandCpu, elapsedCpu, folded);
	}

	private static List<Rule> rules(int id, int rank)
	{
		final var skill = AcademyMechanisticModel.rank(id, rank);
		return skill == null ? List.of() : AcademyMechanisticModel.candidates(skill, AcademyMechanics.bindings(skill));
	}

	private static void reference(HashMap<Long, Integer> refs, String key)
	{
		final var parts = key.split(":", -1);
		final int id = Integer.parseInt(parts[0]), rank = Integer.parseInt(parts[1]);
		if (id > 0 && rank > 0) { refs.merge(((long) id << 32) | Integer.toUnsignedLong(rank), 1, Integer::sum); }
	}

	private static void checkLineage(Path scratch) throws IOException
	{
		final Path versions = Files.createDirectory(scratch.resolve("versions"));
		final Path records = Files.createDirectory(scratch.resolve("records"));
		final String a = entry(AcademyMechanisticModel.class), b = entry(AcademyFactorizedPlan.class), c = entry(AcademyReleaseLineage.class);
		final String first = jar(scratch, versions, 1, List.of(a));
		final String second = jar(scratch, versions, 2, List.of(a, b));
		final String third = jar(scratch, versions, 3, List.of(a, b, c));
		final var inputs = new NativeInputs(digest("engine"), digest("stock"), digest("geo"), digest("deps"), digest("source"));
		final var boundary = boundary("original");
		final var nextBoundary = boundary("next segment");
		final var n = release(71, digest("anchor"), first, inputs, "NATIVE/1", boundary);
		final var n1 = release(72, n.pin(), second, inputs, "NATIVE/1", boundary);
		final var n2 = release(73, n1.pin(), third, inputs, "NATIVE/1", nextBoundary);
		final var one = new Approval(n.pin(), n1.pin(), Set.of(b));
		final var two = new Approval(n1.pin(), n2.pin(), Set.of(c));
		AcademyReleaseLineage.inspect(n, n1, one, boundary, versions);
		AcademyReleaseLineage.inspect(n1, n2, two, nextBoundary, versions);
		for (var release : List.of(n, n1, n2, n2)) { AcademyReleaseLineage.retain(records, release); }
		final var historic = AcademyReleaseLineage.readRelease(records, n.pin());
		require(historic.equals(n));
		AcademyReleaseLineage.validate(List.of(historic, AcademyReleaseLineage.readRelease(records, n1.pin()),
			AcademyReleaseLineage.readRelease(records, n2.pin())), n.pin(), List.of(one, two), versions);
		final var wrongParent = release(73, n.pin(), third, inputs, "NATIVE/1", nextBoundary);
		reject(() -> AcademyReleaseLineage.inspect(n1, wrongParent, new Approval(n1.pin(), wrongParent.pin(), Set.of(c)), nextBoundary, versions));
		final var wrongSchema = release(73, n1.pin(), third, inputs, "NATIVE/2", nextBoundary);
		reject(() -> AcademyReleaseLineage.inspect(n1, wrongSchema, new Approval(n1.pin(), wrongSchema.pin(), Set.of(c)), nextBoundary, versions));
		reject(() -> AcademyReleaseLineage.inspect(n1, n2, new Approval(n1.pin(), n2.pin(), Set.of(b, c)), nextBoundary, versions));
		reject(() -> AcademyReleaseLineage.inspect(n1, n2, two, boundary, versions));
	}

	private static String entry(Class<?> type) { return type.getName().replace('.', '/') + ".class"; }

	private static String jar(Path scratch, Path versions, int index, List<String> entries) throws IOException
	{
		final Path file = scratch.resolve(index + ".jar");
		try (var zip = new ZipOutputStream(Files.newOutputStream(file, java.nio.file.StandardOpenOption.CREATE_NEW)))
		{
			for (String entry : entries)
			{
				zip.putNextEntry(new ZipEntry(entry));
				try (var resource = AcademyModel072Checks.class.getResourceAsStream("/" + entry))
				{ resource.transferTo(zip); }
				zip.closeEntry();
			}
		}
		final String pin = PhantomSimCompatibility052.fileFingerprint(file);
		final Path version = Files.createDirectory(versions.resolve(pin));
		Files.move(file, version.resolve("PhantomCombatTrainer.jar"));
		return pin;
	}

	private static Boundary boundary(String seed)
	{
		return new Boundary(digest(seed + "/index"), digest(seed + "/manifest"), digest(seed + "/checkpoint"),
			digest(seed + "/acceptance"), digest(seed + "/baseline"), digest(seed + "/continuation"));
	}

	private static Release release(long ordinal, String predecessor, String jar, NativeInputs inputs, String schema, Boundary boundary)
	{
		return new Release("fixture", ordinal, predecessor, jar, jar, inputs, schema,
			digest("prepared/" + ordinal), digest("plan/" + ordinal), digest("admission/" + ordinal), boundary);
	}

	private interface Checked { void run() throws IOException; }

	private static void reject(Checked attempt) throws IOException
	{
		try { attempt.run(); }
		catch (IOException expected) { return; }
		throw new AssertionError("An incompatible input was admitted");
	}

	private static void require(boolean condition)
	{
		if (!condition) { throw new AssertionError("ACADEMY_072_CHECK"); }
	}
}
