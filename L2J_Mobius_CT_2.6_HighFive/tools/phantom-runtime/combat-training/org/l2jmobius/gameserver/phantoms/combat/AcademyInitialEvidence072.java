package org.l2jmobius.gameserver.phantoms.combat;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.require;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.field;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Stage;

/** A scene stays in its first issued phase, including when its claim did not settle. */
final class AcademyInitialEvidence072
{
	static final String STATUS_PREPARATION_REFUSAL = "initialStatusPreparationRefusal";
	static final String EVENT_NOT_REACHED = "initialEventNotReached";
	private static final String FIT_SCHEMA = "ACADEMY_INITIAL_FIT_EVIDENCE/1";
	private static final String ISSUE_SCHEMA = "ACADEMY_INITIAL_FIXTURE_ISSUE/1";
	private static final String FIELD = "fitEvidenceScope";
	private static final String ISSUES = "initial-fixture-issues";
	private static final int ISSUE_LIMIT = 512;

	record Issue(Stage stage, String plan, String scope) { }

	static boolean permitsPreparationReserve(String contract)
	{
		final var parts = contract.split("/", 3);
		if (parts.length != 3 || !parts[0].equals("setup")) { return false; }
		final int separator = parts[2].indexOf('=');
		if (separator < 0) { return false; }
		return switch (parts[2].substring(0, separator))
		{
			case "encounter", "venue", "loadout", "paperdoll", "raid" -> true;
			default -> false;
		};
	}

	static boolean mayUseAdmissionReserve(AcademyCampaign.Result result)
	{
		return markedRefusal(result, STATUS_PREPARATION_REFUSAL);
	}

	static boolean mayUseEventReserve(AcademyCampaign.Result result)
	{
		return markedRefusal(result, EVENT_NOT_REACHED);
	}

	private static boolean markedRefusal(AcademyCampaign.Result result, String marker)
	{
		return result.metrics().getOrDefault(marker, 0d) == 1d && result.outcome().startsWith("UNSUPPORTED_")
			&& result.opening() == null && result.actions().isEmpty() && result.atoms().isEmpty();
	}

	static String fitScope(String index, String environment, String trainer)
	{
		return PhantomCombatScenarioGenerator.digest(String.join("\n", FIT_SCHEMA, index, environment, trainer));
	}

	static String fitScope(String index, String environment, String trainer, String preparedRankSource)
	{
		final String original = fitScope(index, environment, trainer);
		return preparedRankSource.isEmpty() ? original
			: PhantomCombatScenarioGenerator.digest("ACADEMY_INITIAL_PREPARED_FIT/1\n" + original + "\n" + preparedRankSource);
	}

	static String rankSource(List<String> manifest) throws IOException
	{
		if (manifest.stream().noneMatch(line -> line.startsWith("preparedRankSource\t"))) { return ""; }
		final String pin = field(manifest, "preparedRankSource");
		require(pin(pin), "exact prepared rank source SHA");
		return pin;
	}

	static String fitScope(List<String> manifest, String plan) throws IOException
	{
		if (manifest.stream().noneMatch(line -> line.startsWith(FIELD + "\t"))) { return plan; }
		final String expected = fitScope(field(manifest, "index"), field(manifest, "environment"), field(manifest, "compiler"), rankSource(manifest));
		require(field(manifest, FIELD).equals(expected), "FIT evidence uses the exact accepted inputs and trainer");
		return expected;
	}

	/** Caller holds the native lease. The first issue survives a crash before the native result. */
	static void issue(Path root, String fixture, Stage stage, String plan, String scope) throws IOException
	{
		require(pin(fixture) && pin(plan) && pin(scope), "exact fixture issue identity");
		final var directory = root.resolve(ISSUES);
		if (Files.notExists(directory, NOFOLLOW_LINKS)) { Files.createDirectory(directory); }
		AcademyCampaign.plain(directory);
		final var path = directory.resolve(fixture + ".tsv");
		if (Files.notExists(path, NOFOLLOW_LINKS))
		{
			final String body = String.join("\t", ISSUE_SCHEMA, fixture, stage.name(), plan, scope) + "\n";
			AcademyCourseStorage.seal(path, CombatTrainingCourseLedger.seal(body), ISSUE_LIMIT);
		}
		require(read(path, fixture).stage() == stage, "issued fixture must stay in its original independent phase");
	}

	/** The compiler snapshots this bank under the same lease as the native writer. */
	static Map<String, Issue> issued(Path root) throws IOException
	{
		final var directory = root.resolve(ISSUES);
		if (Files.notExists(directory, NOFOLLOW_LINKS)) { return Map.of(); }
		final var result = new TreeMap<String, Issue>();
		try (var paths = Files.newDirectoryStream(AcademyCampaign.plain(directory)))
		{
			for (var path : paths)
			{
				final String name = path.getFileName().toString();
				// A claim is usable only after the writer has published the sealed record.
				if (name.matches("\\.academy-[a-f0-9-]{36}\\.new")) { continue; }
				require(name.endsWith(".tsv") && pin(name.substring(0, name.length() - 4)), "exact fixture issue filename");
				final String fixture = name.substring(0, name.length() - 4);
				result.put(fixture, read(path, fixture));
			}
		}
		return result;
	}

	private static Issue read(Path path, String fixture) throws IOException
	{
		final var file = AcademyCampaign.plain(path);
		require(Files.isRegularFile(file, NOFOLLOW_LINKS) && Files.size(file) <= ISSUE_LIMIT, "bounded fixture issue");
		final var body = CombatTrainingCourseLedger.checked(Files.readString(file));
		final var f = body.stripTrailing().split("\t", -1);
		require(f.length == 5 && f[0].equals(ISSUE_SCHEMA) && f[1].equals(fixture) && pin(f[3]) && pin(f[4]), "sealed fixture issue");
		return new Issue(Stage.valueOf(f[2]), f[3], f[4]);
	}

	private static boolean pin(String value) { return value.matches("[a-f0-9]{64}"); }

	private AcademyInitialEvidence072() { }
}
