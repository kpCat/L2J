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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import org.l2jmobius.commons.threads.ThreadPool;

/** Immutable opt-in for using already qualified stock laws in a rolling segment. */
final class AcademyRollFitBinding072
{
	static final String FILE = "roll-fit.tsv";
	private static final String SCHEMA = "ACADEMY_ROLL_FIT_BINDING/1";
	private static final int LIMIT = 64 * 1024;
	private record Binding(String index, Map<String, List<String>> proofs) { }

	/** Prepare a candidate attachment from existing native certificates, without touching a course. */
	public static void main(String[] args) throws Exception
	{
		require(args.length >= 7 && (args.length - 5) % 2 == 0 && Boolean.getBoolean("phantom.academy.standalone")
			&& args[1].matches("[a-z][a-z0-9-]{0,39}\\.tsv"),
			"<owned run> <new filename> <programme> <owned admissions> <owned geo> <plan SHA> <result SHA>...");
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final Path stock = AcademyCampaign.plain(Path.of(".")), geo = AcademyCampaign.plain(Path.of(args[4]));
		final Path admissions = AcademyCampaign.plain(Path.of(args[3]));
		require(stock.startsWith(root) && geo.startsWith(root) && admissions.startsWith(root) && !root.equals(stock),
			"owned stock, geodata and candidate admissions");
		final Path index = AcademyCampaign.plain(Path.of(args[2]).resolve("index.tsv"));
		final var contents = new StringBuilder(SCHEMA).append('\t').append(PhantomSimCompatibility052.fileFingerprint(index)).append('\n');
		for (int i = 5; i < args.length; i += 2) { contents.append(args[i]).append('\t').append(args[i + 1]).append('\n'); }
		final String raw = contents.toString();
		require(raw.length() <= LIMIT, "binding size");
		try
		{
			AcademyCampaign.loadCatalogueStock(stock, true);
			final var rules = load(admissions, raw, stock, geo, null);
			require(rules.members() > 0, "qualified stock evidence");
			Files.writeString(root.resolve(args[1]), raw, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
			System.out.printf("ACADEMY_ROLL_FIT_BINDING members=%d critical=%d pin=%s%n", rules.members(), rules.membersWithCritical(), digest(raw));
		}
		finally { ThreadPool.shutdown(); }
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
		return AcademyHitFamilyFit072.combine(evidence);
	}

	private static Binding binding(String raw) throws IOException
	{
		final var lines = raw.lines().toList();
		require(lines.size() >= 2 && raw.endsWith("\n"), "source list");
		final var header = lines.getFirst().split("\t", -1);
		require(header.length == 2 && header[0].equals(SCHEMA) && hash(header[1]), "binding header");
		final var proofs = new TreeMap<String, List<String>>();
		final var unique = new HashSet<String>();
		for (String line : lines.subList(1, lines.size()))
		{
			final var fields = line.split("\t", -1);
			require(fields.length == 2 && hash(fields[0]) && hash(fields[1]) && unique.add(fields[1]), "one proof source");
			proofs.computeIfAbsent(fields[0], unused -> new ArrayList<>()).add(fields[1]);
		}
		return new Binding(header[1], proofs);
	}

	private static boolean hash(String value) { return value.matches("[a-f0-9]{64}"); }

	private static void require(boolean valid, String detail) throws IOException
	{ if (!valid) { throw new IOException("ACADEMY_ROLL_FIT_BINDING " + detail); } }

	private AcademyRollFitBinding072() { }
}
