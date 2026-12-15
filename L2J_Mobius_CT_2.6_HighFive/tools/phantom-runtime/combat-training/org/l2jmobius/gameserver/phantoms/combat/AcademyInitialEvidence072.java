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
	private static final String POLICY_FIT_FIELD = "policyFitEvidenceScope";
	private static final String POLICY_RUNTIME_FIELD = "policyFitRuntimeProfile";
	private static final String ISSUES = "initial-fixture-issues";
	private static final int ISSUE_LIMIT = 512;
	private static final String LAW_SHARING = "ACADEMY_INITIAL_SHARED_LAW_OBSERVATION/1";
	private static final int LAW_SHARING_LIMIT = 32 * 1024;

	record Issue(Stage stage, String plan, String scope) { }
	record FrozenLaw(String fit, String qualification) { }
	record SharedLaw(String scope, Map<String, FrozenLaw> admitted)
	{
		boolean permits(String unit, FrozenLaw prior) { return prior.equals(admitted.get(unit)); }
	}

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

	static String policyFitRuntimeProfile()
	{
		return PhantomCombatScenarioGenerator.digest(String.join("\n", "ACADEMY_INITIAL_POLICY_RUNTIME/1",
			Boolean.toString(Boolean.getBoolean("phantom.academy.transientInventory")),
			Boolean.toString(Boolean.getBoolean("phantom.academy.componentTrace")),
			Boolean.toString(Boolean.getBoolean("phantom.academy.basicAudit")),
			Integer.getInteger("phantom.academy.petControl", 0).toString(),
			PhantomCombatScenarioGenerator.digest(System.getProperty("phantom.academy.servitors", "auto")),
			PhantomCombatScenarioGenerator.digest(System.getProperty("phantom.academy.encounter", "stock"))));
	}

	static String policyFitScope(String fitScope, String runtime)
	{
		return PhantomCombatScenarioGenerator.digest(String.join("\n", "ACADEMY_INITIAL_POLICY_FIT_EVIDENCE/1", fitScope, runtime));
	}

	static String policyFitScope(List<String> manifest, String plan, String fitScope) throws IOException
	{
		if (manifest.stream().noneMatch(line -> line.startsWith(POLICY_FIT_FIELD + "\t"))) { return plan; }
		final String runtime = field(manifest, POLICY_RUNTIME_FIELD);
		final String expected = policyFitScope(fitScope, runtime);
		require(pin(runtime) && AcademyInitialCurriculum072.policyFrameScreen(manifest) && field(manifest, POLICY_FIT_FIELD).equals(expected),
			"policy FIT evidence uses the exact accepted inputs, native runtime and trainer");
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

	static SharedLaw sharedLaw(Path root, String order, Stage stage) throws IOException
	{
		final var path = sharedLawPath(root, order, stage);
		if (Files.notExists(path, NOFOLLOW_LINKS)) { return null; }
		final var file = AcademyCampaign.plain(path);
		require(Files.isRegularFile(file, NOFOLLOW_LINKS) && Files.size(file) <= LAW_SHARING_LIMIT, "bounded shared observation authorization");
		final String body = CombatTrainingCourseLedger.checked(Files.readString(file));
		final var rows = body.lines().toList();
		require(rows.size() >= 3 && rows.getFirst().equals(sharedLawHeader(order, stage)), "same exact post-FIT physical order");
		final var admitted = new TreeMap<String, FrozenLaw>();
		for (String row : rows.subList(1, rows.size()))
		{
			final var f = row.split("\t", -1);
			require(f.length == 3, "one prerequisite chain per sharing family");
			final var prior = new FrozenLaw(f[1], f[2]);
			require(validFrozenLaw(f[0], prior, stage) && admitted.putIfAbsent(f[0], prior) == null, "sealed independent prerequisites");
		}
		return new SharedLaw(PhantomCombatScenarioGenerator.digest(body), Map.copyOf(admitted));
	}

	/** Persist the authorized families before requesting the one physical native arm. Caller holds the native lease. */
	static SharedLaw authorizeSharedLaw(Path root, String order, Stage stage, Map<String, FrozenLaw> admitted) throws IOException
	{
		require(admitted.size() >= 2, "sharing needs two frozen families");
		final var path = sharedLawPath(root, order, stage);
		final var directory = path.getParent();
		if (Files.notExists(directory, NOFOLLOW_LINKS)) { Files.createDirectory(directory); }
		AcademyCampaign.plain(directory);
		final var body = new StringBuilder(sharedLawHeader(order, stage)).append('\n');
		for (var entry : new TreeMap<>(admitted).entrySet())
		{
			final var prior = entry.getValue();
			require(validFrozenLaw(entry.getKey(), prior, stage), "prior phase frozen before sharing");
			body.append(String.join("\t", entry.getKey(), prior.fit(), prior.qualification())).append('\n');
		}
		AcademyCourseStorage.seal(path, CombatTrainingCourseLedger.seal(body.toString()), LAW_SHARING_LIMIT);
		return sharedLaw(root, order, stage);
	}

	private static Path sharedLawPath(Path root, String order, Stage stage) throws IOException
	{
		require(pin(order) && stage != Stage.FIT, "exact independent post-FIT order");
		final var directory = root.resolve("initial-shared-law-observations");
		if (Files.exists(directory, NOFOLLOW_LINKS)) { AcademyCampaign.plain(directory); }
		return directory.resolve(order + ".tsv");
	}

	private static boolean validFrozenLaw(String unit, FrozenLaw prior, Stage stage)
	{
		return pin(unit) && pin(prior.fit()) && (stage == Stage.QUALIFICATION ? prior.qualification().equals("-") : pin(prior.qualification()));
	}

	private static String sharedLawHeader(String order, Stage stage) { return String.join("\t", LAW_SHARING, order, stage.name()); }

	private static boolean pin(String value) { return value.matches("[a-f0-9]{64}"); }

	private AcademyInitialEvidence072() { }
}
