package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

import org.l2jmobius.commons.threads.ThreadPool;

/** Immutable opt-in for using already qualified stock laws in a rolling segment. */
final class AcademyRollFitBinding072
{
	static final String FILE = "roll-fit.tsv";
	private static final String SCHEMA = "ACADEMY_ROLL_FIT_BINDING/1";
	private static final String KERNEL_SCHEMA = "ACADEMY_ROLL_FIT_BINDING/2";
	private static final String KERNEL_ENTRY = "firstRollKernel";
	private static final int LIMIT = 64 * 1024;
	private record Kernel(String queue, String controls, String result, String launch, String plain, String prepared) { }
	private record Binding(String index, Map<String, List<String>> proofs, Kernel kernel) { }

	/** Prepare a candidate attachment from existing native certificates, without touching a course. */
	public static void main(String[] args) throws Exception
	{
		final boolean composed = args.length >= 6 && args[5].equals("--compose-joint");
		final boolean kernel = composed || args.length >= 6 && args[5].equals("--first-roll-kernel");
		final int firstProof = kernel ? 12 : 5;
		require(args.length >= firstProof + (kernel ? 0 : 2) && (args.length - firstProof) % 2 == 0 && Boolean.getBoolean("phantom.academy.standalone")
			&& (!composed || args.length == firstProof) && args[1].matches("[a-z][a-z0-9-]{0,39}\\.tsv"),
			"<owned run> <new filename> <programme> <owned admissions> <owned geo>"
			+ " [--first-roll-kernel|--compose-joint <queue SHA> <controls SHA> <result SHA> <launch SHA> <plain SHA> <prepared SHA>]"
			+ " [<plan SHA> <result SHA>...]");
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final Path stock = AcademyCampaign.plain(Path.of(".")), geo = AcademyCampaign.plain(Path.of(args[4]));
		final Path admissions = AcademyCampaign.plain(Path.of(args[3]));
		require(stock.startsWith(root) && geo.startsWith(root) && admissions.startsWith(root) && !root.equals(stock),
			"owned stock, geodata and candidate admissions");
		final Path index = AcademyCampaign.plain(Path.of(args[2]).resolve("index.tsv"));
		final String indexPin = PhantomSimCompatibility052.fileFingerprint(index);
		final var contents = new StringBuilder(kernel ? KERNEL_SCHEMA : SCHEMA).append('\t').append(indexPin).append('\n');
		if (kernel)
		{
			contents.append(KERNEL_ENTRY);
			for (int i = 6; i < firstProof; i++) { contents.append('\t').append(args[i]); }
			contents.append('\n');
		}
		for (int i = firstProof; i < args.length; i += 2) { contents.append(args[i]).append('\t').append(args[i + 1]).append('\n'); }
		final var expected = composed ? compose(admissions, args[6], indexPin, contents) : Map.<String, AcademyHitFamilyFit072.Route>of();
		final String raw = contents.toString();
		require(raw.length() <= LIMIT, "binding size");
		try
		{
			AcademyCampaign.loadCatalogueStock(stock, true);
			final var rules = load(admissions, raw, stock, geo, null);
			require(rules.members() > 0, "qualified stock evidence");
			if (composed)
			{
				require(rules.members() == expected.size(), "complete bank contains exactly the qualified queue routes");
				for (var route : expected.values())
				{ require(rules.admits(route), "missing or different qualified route for " + route.driver()); }
			}
			Files.writeString(root.resolve(args[1]), raw, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
			System.out.printf("ACADEMY_ROLL_FIT_BINDING members=%d critical=%d pin=%s%n", rules.members(), rules.membersWithCritical(), digest(raw));
		}
		finally { ThreadPool.shutdown(); }
	}

	private static Map<String, AcademyHitFamilyFit072.Route> compose(Path admissions, String queuePin, String index, StringBuilder attachment)
		throws IOException
	{
		require(hash(queuePin), "qualified queue pin");
		final Path queue = AcademyCampaign.plain(admissions.resolve("roll-fit").resolve(queuePin));
		final var fields = AcademyPassiveFamily072.manifest(queue, queuePin, "ACADEMY_FACTORIZED_QUEUE/1");
		require(AcademyDiscoveryProbe072.entry(fields, "index").equals(index), "same accepted queue index");
		final var expected = new HashMap<String, AcademyHitFamilyFit072.Route>();
		final var sources = new TreeSet<String>();
		AcademyHitFamilyFit072.visitQualified(queue, fields, null, route ->
		{
			require(hash(route.plan()) && hash(route.result()) && expected.putIfAbsent(route.driver(), route) == null,
				"one qualified route per driver");
			if (!route.kernel()) { sources.add(route.plan() + "\t" + route.result()); }
		});
		for (String source : sources) { attachment.append(source).append('\n'); }
		return expected;
	}

	static boolean present(Path catalogue) { return !Files.notExists(catalogue.resolve(FILE), LinkOption.NOFOLLOW_LINKS); }

	static String snapshot(Path catalogue) throws IOException
	{
		return present(catalogue) ? read(AcademyCampaign.plain(catalogue.resolve(FILE)), LIMIT) : null;
	}

	/** Only copy a sidecar named by the authorized release's exact admission plan. */
	static void freeze(Path admissions, Path catalogue, String admissionPlan, String acceptedIndex) throws IOException
	{
		require(hash(admissionPlan) && hash(acceptedIndex), "authorized plan and index");
		final String summary = read(AcademyCampaign.plain(admissions.resolve(admissionPlan + ".plan.tsv")), 4 * 1024 * 1024);
		require(digest(summary).equals(admissionPlan), "admission plan pin");
		final List<String> declarations = summary.lines().filter(line -> line.startsWith("fileSha256\t" + FILE + "\t")).toList();
		if (declarations.isEmpty()) { return; }
		require(AcademyReleaseModelPlan.isFactorized(summary) && declarations.size() == 1, "declared model sidecar");
		final String pin = declarations.getFirst().substring(("fileSha256\t" + FILE + "\t").length());
		final String raw = read(AcademyCampaign.plain(admissions.resolve(admissionPlan).resolve(FILE)), LIMIT);
		require(hash(pin) && pin.equals(digest(raw)), "approved sidecar pin");
		final var binding = binding(raw);
		require(binding.index().equals(acceptedIndex), "same accepted model boundary");
		AcademyCourseStorage.seal(catalogue.resolve(FILE), raw, LIMIT);
	}

	static AcademyHitFamilyFit072 load(Path admissions, String frozen, Path stock, Path geo, List<String> frontier) throws IOException
	{
		if (frozen == null) { return AcademyHitFamilyFit072.NONE; }
		final var binding = binding(frozen);
		final Path bank = AcademyCampaign.plain(admissions.resolve("roll-fit"));
		final Set<String> drivers = frontier == null ? null : frontier.stream().map(AcademyProgram070::driver).collect(Collectors.toUnmodifiableSet());
		final var evidence = new ArrayList<AcademyHitFamilyFit072>();
		for (var plan : binding.proofs().entrySet())
		{
			final var proofs = new ArrayList<AcademyHitFamilyFit072.Source>();
			for (String pin : plan.getValue())
			{
				proofs.add(new AcademyHitFamilyFit072.Source(bank.resolve(pin + ".tsv"), pin));
			}
			evidence.add(AcademyHitFamilyFit072.read(bank.resolve(plan.getKey()), plan.getKey(), binding.index(), stock, geo, proofs, drivers));
		}
		if (binding.kernel() != null) { evidence.add(loadKernel(bank, binding, stock, geo, drivers)); }
		return AcademyHitFamilyFit072.combine(evidence);
	}

	private static AcademyHitFamilyFit072 loadKernel(Path bank, Binding binding, Path stock, Path geo, Set<String> drivers) throws IOException
	{
		final Kernel pins = binding.kernel();
		final Path actual = AcademyCampaign.plain(stock);
		require(actual.equals(AcademyCampaign.plain(Path.of("."))), "exact stock working directory for the kernel");
		final String environment = String.join("\t", AcademyKnowledge.enginePin(), AcademyKnowledge.stockPin(actual, true),
			AcademyOrdinaryGeometry.fingerprint(AcademyCampaign.plain(geo)));
		try
		{
			final var kernel = AcademyFirstRollKernel072.read(bank.resolve(pins.controls()), pins.controls(), bank.resolve(pins.result()),
				pins.result(), bank.resolve(pins.launch()), pins.launch(), binding.index(), environment);
			final var plain = AcademyBasicCalibration072.readPlan(bank.resolve(pins.plain()), pins.plain());
			final var prepared = AcademyBasicCalibration072.readPlan(bank.resolve(pins.prepared()), pins.prepared());
			require(!plain.prepared() && prepared.prepared(), "distinct plain and prepared source roles");
			return AcademyHitFamilyFit072.readKernel(bank.resolve(pins.queue()), pins.queue(), List.of(plain, prepared), kernel,
				binding.index(), environment, drivers);
		}
		catch (IOException invalid) { throw invalid; }
		catch (Exception invalid) { throw new IOException("ACADEMY_ROLL_FIT_BINDING kernel evidence", invalid); }
	}

	private static Binding binding(String raw) throws IOException
	{
		final var lines = raw.lines().toList();
		require(lines.size() >= 2 && raw.endsWith("\n"), "source list");
		final var header = lines.getFirst().split("\t", -1);
		require(header.length == 2 && (header[0].equals(SCHEMA) || header[0].equals(KERNEL_SCHEMA)) && hash(header[1]), "binding header");
		final boolean kernelSchema = header[0].equals(KERNEL_SCHEMA);
		final var proofs = new TreeMap<String, List<String>>();
		final var unique = new HashSet<String>();
		Kernel kernel = null;
		for (String line : lines.subList(1, lines.size()))
		{
			final var fields = line.split("\t", -1);
			if (fields[0].equals(KERNEL_ENTRY))
			{
				require(kernelSchema && kernel == null && fields.length == 7, "one versioned kernel source");
				for (int i = 1; i < fields.length; i++) { require(hash(fields[i]), "kernel source pin"); }
				kernel = new Kernel(fields[1], fields[2], fields[3], fields[4], fields[5], fields[6]);
				continue;
			}
			require(fields.length == 2 && hash(fields[0]) && hash(fields[1]) && unique.add(fields[1]), "one proof source");
			proofs.computeIfAbsent(fields[0], unused -> new ArrayList<>()).add(fields[1]);
		}
		require(!kernelSchema || kernel != null, "kernel source required by binding version");
		return new Binding(header[1], proofs, kernel);
	}

	private static boolean hash(String value) { return value.matches("[a-f0-9]{64}"); }

	private static void require(boolean valid, String detail) throws IOException
	{ if (!valid) { throw new IOException("ACADEMY_ROLL_FIT_BINDING " + detail); } }

	private AcademyRollFitBinding072() { }
}
