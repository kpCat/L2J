package org.l2jmobius.gameserver.phantoms.combat;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.digest;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.require;

import java.io.BufferedReader;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Set;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Phase;
import org.l2jmobius.gameserver.phantoms.combat.AcademyStockLocalTransition072.Kind;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Native parity from existing, independently reserved FIT recipes. This seals no course receipts. */
public final class AcademyStockLocalTransitionChecks072
{
	public static void main(String[] args)
	{
		int exit = 1;
		try
		{
			run(args);
			exit = 0;
		}
		catch (Exception | AssertionError | LinkageError failure) { failure.printStackTrace(System.err); }
		finally
		{
			ThreadPool.shutdown();
			System.exit(exit);
		}
	}

	private static void run(String[] args) throws Exception
	{
		final boolean resume = args.length >= 7 && args[5].equals("--reuse");
		final int firstFixture = resume ? 7 : 5;
		require(args.length >= firstFixture + 2 && args.length <= firstFixture + 12 && args[4].matches("[a-z][a-z0-9-]{0,39}")
			&& Boolean.getBoolean("phantom.academy.standalone") && !Boolean.getBoolean("phantom.academy.live"),
			"<owned run> <source plan> <plan SHA> <Geo> <output name> [--reuse <owned previous parity>] <two to twelve FIT fixture pins>");
		final var root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final var plan = AcademyCampaign.plain(Path.of(args[1]));
		final var game = AcademyCampaign.plain(Path.of("."));
		final var geo = AcademyCampaign.plain(Path.of(args[3]));
		require(plan.startsWith(root) && game.startsWith(root) && geo.startsWith(root) && !plan.equals(root)
			&& !game.equals(root) && !geo.equals(root), "owned DB-free local transition inputs");
		final var manifest = AcademyPassiveFamily072.manifest(plan, args[2], AcademyInitialCurriculum072.SCHEMA);
		final var environment = AcademyPassiveFamily072.field(manifest, "environment");
		AcademyStockLocalTransition072.requireEngine(environment);
		require(environment.equals(String.join("\t", AcademyKnowledge.enginePin(), AcademyKnowledge.stockPin(game, true),
			AcademyOrdinaryGeometry.fingerprint(geo))), "exact native transition environment");
		final var selected = new LinkedHashMap<String, String[]>();
		for (String fixture : Arrays.copyOfRange(args, firstFixture, args.length))
		{
			require(fixture.matches("[a-f0-9]{64}") && !selected.containsKey(fixture), "distinct FIT fixtures");
			selected.put(fixture, null);
		}
		final var orders = AcademyDiscoveryPlan072.table(plan, manifest, "initial-orders.tsv");
		try (BufferedReader in = AcademyDiscoveryPlan072.reader(orders))
		{
			require(AcademyInitialCurriculum072.ORDERS.equals(in.readLine()), "sealed FIT order columns");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				if (!f[0].equals("FIT")) { break; }
				if (f[1].equals("PRIMITIVE") && f[4].equals("0") && selected.containsKey(f[3])) { selected.putIfAbsent(f[3], f); }
			}
		}
		require(selected.values().stream().allMatch(java.util.Objects::nonNull), "each parity fixture is a primary FIT order");
		final var recipes = AcademyInitialCurriculumFit072.readRecipeBook(
			AcademyDiscoveryPlan072.table(plan, manifest, AcademyInitialCurriculumFit072.RECIPES));
		final String scope = AcademyInitialEvidence072.fitScope(manifest, args[2]);
		final var output = root.resolve(args[4]);
		final var prior = resume ? AcademyCampaign.plain(Path.of(args[6])) : null;
		require(prior == null || prior.startsWith(root) && !prior.equals(root), "owned earlier parity results");
		final var certificate = new ArrayList<>(java.util.List.of(AcademyStockLocalTransition072.SCHEMA, environment));
		final var qualified = new EnumMap<Kind, Set<String>>(Kind.class);
		try (var channel = FileChannel.open(root.resolve("initial-fit.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE, NOFOLLOW_LINKS);
			var lease = AcademyReleaseLineage.exclusive(channel))
		{
			System.setProperty("phantom.academy.root", root.toString());
			AcademyActors.bootstrap(game, geo);
			Files.createDirectory(output);
			final var idle = AcademyActors.idleBaseline();
			for (var row : selected.values())
			{
				final var objective = AcademyObjectivePlan.decode(row[2]);
				final var entry = recipes.get(row[2]);
				require(entry != null && entry.stage() == AcademyInitialCurriculum072.Stage.FIT, "exact stage recipe");
				final var original = entry.originalRecipe();
				require(objective.matchesFixture(original) && objective.fixturePin().equals(row[3])
					&& objective.blindFixturePin().isEmpty() && Job.fixturePin(original).equals(row[3]), "original non-holdout fit input");
				final var executor = AcademyInitialCurriculum072.receiptExecutor(original.setup(), AcademyInitialComposition072.ordinaryScene(original.setup()));
				final var kind = AcademyStockLocalTransition072.bind(objective, original, executor);
				require(kind != null, "stock local transition for this actual recipe and role");
				final var ranks = qualified.computeIfAbsent(kind, unused -> new HashSet<>());
				final var rank = objective.first() + ":" + objective.firstRank();
				if (ranks.size() >= 2 || ranks.contains(rank)) { continue; }
				final var contrast = kind == Kind.FLIGHT ? flightContrast(objective, original) : new Contrast(objective, original);
				final var fixture = contrast.objective().fixturePin();
				final long seed = Long.parseLong(row[5]);
				final var job = new Job(0, 0, 0, false, Job.schedule(contrast.recipe(), seed, Integer.parseInt(row[7]), false, false),
					Phase.FIT, contrast.objective().id());
				final var priorFile = prior == null ? null : prior.resolve(fixture + ".tsv");
				final String nativeResult;
				if (priorFile != null && Files.exists(priorFile, NOFOLLOW_LINKS))
				{
					final var file = AcademyCampaign.plain(priorFile);
					require(Files.size(file) <= AcademyCampaign.RESULT_LIMIT, "bounded native input for replay");
					nativeResult = Files.readString(file);
				}
				else
				{
					AcademyInitialEvidence072.issue(root, fixture, AcademyInitialCurriculum072.Stage.FIT, args[2], scope);
					final var measured = AcademyScenario066.observeInitialPrimitive(job.recipe(), contrast.objective());
					AcademyActors.requireIdle(idle);
					StockCombatTrainingCapture.requireDatabaseFree();
					nativeResult = AcademyCampaignWorker.encode(scope, job, measured);
				}
				final var measured = AcademyCampaignWorker.decode(nativeResult, scope, job);
				final var saved = output.resolve(fixture + ".tsv");
				AcademyCourseStorage.seal(saved, nativeResult, AcademyCampaign.RESULT_LIMIT);
				final var witness = AcademyStockLocalTransition072.measure(kind, contrast.objective(), seed, measured);
				System.out.printf("ACADEMY_LOCAL_TRANSITION_PARITY\t%s\t%s\t%s\t%s\t%s\t%d%n",
					kind, rank, measured.outcome(), witness == null ? "NO_WITNESS" : witness.observed(),
					priorFile != null && Files.exists(priorFile, NOFOLLOW_LINKS) ? "REPLAY" : "NATIVE", contrast.objective().distance());
				if (witness != null)
				{
					certificate.add(witness.row() + "\t" + digest(saved));
					ranks.add(rank);
				}
			}
			require(!qualified.isEmpty() && qualified.values().stream().allMatch(ranks -> ranks.size() == 2),
				"native parity for two different exact ranks in each requested local write family");
			final var summary = output.resolve("summary.tsv");
			AcademyCourseStorage.seal(summary, String.join("\n", certificate) + "\n", 16 * 1024);
			require(AcademyStockLocalTransition072.readParity(summary, digest(summary), environment).equals(qualified.keySet()),
				"independent sealed transition reader");
		}
	}

	private record Contrast(Objective objective, Recipe recipe) { }

	private static Contrast flightContrast(Objective objective, Recipe original) throws Exception
	{
		final var rank = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
		final int minimum = AcademyStockLocalTransition072.minimumFlightDistance(rank);
		if (minimum == 0 || objective.distance() >= minimum) { return new Contrast(objective, original); }
		final int maximum = Math.min(rank.getCastRange(), 300);
		require(maximum > minimum, "representative distance within the loaded skill limits and fixture codec");
		final int distance = (minimum + maximum) / 2;
		final long seed = Long.parseUnsignedLong(PhantomCombatScenarioGenerator.digest(
			AcademyStockLocalTransition072.SCHEMA + "/DISTANCE/" + objective.fixturePin() + "/" + distance).substring(0, 16), 16);
		final var variant = new Recipe(original.arena(), original.leftClasses(), original.rightClasses(), original.level(), original.npcCount(),
			original.seed(), original.loadout(), original.durationSeconds(), false, seed, original.setup());
		final String[] id = objective.id().substring(0, objective.id().indexOf('^')).split("_", 10);
		id[8] = Integer.toString(distance);
		final var derived = AcademyObjectivePlan.decode(String.join("_", id) + "^" + Job.fixturePin(variant));
		require(derived.matchesFixture(variant) && derived.distance() == distance, "exact representative distance recipe");
		return new Contrast(derived, variant);
	}

	private AcademyStockLocalTransitionChecks072() { }
}
