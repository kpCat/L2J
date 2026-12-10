package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.l2jmobius.gameserver.model.item.enums.WeaponType;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Limits;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Phase;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Actor;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Npc;

public final class AcademyCourse069Checks
{
	public static void main(String[] args) throws Exception
	{
		final Path root = AcademyCampaign.owned(Path.of(args[0]));
		final Path repository = AcademyCourseStorage.fullRepository(root);
		require(repository.equals(root.resolve("academy-repository")), "private QA repository");
		try
		{
			AcademyCourseStorage.validate(root, root);
			throw new AssertionError("worker root admitted as durable course");
		}
		catch (IOException expected) { require(expected.getMessage().equals("ACADEMY_069_DURABLE_PATH"), "path guard"); }

		final Path draft = Files.createTempDirectory(root, "contract-");
		final Path store = Files.createDirectory(draft.resolve("store"));
		final var shortRecipe = recipe(8, 91, 20432);
		final var longRecipe = recipe(185, 92, 20432);
		final var holdout = recipe(29, 92, 20433);
		final String shortPin = Job.fixturePin(shortRecipe);
		final String longPin = Job.fixturePin(longRecipe);
		final String holdoutPin = Job.fixturePin(holdout);
		final String component = AcademyObjectivePlan.id("n-1", 0, 16, 16, 3, 1, 3, 1, 22, WeaponType.SWORD) + "@o11^";
		final var objectives = List.of(component + shortPin, component + longPin);
		final var fixtures = Map.of(shortPin, shortRecipe, longPin, longRecipe);
		final Limits limits = new Limits(8, 2, 600, 600, 512, 1536, 2, 69069,
			List.of("coliseum", "giran"), List.of("ordinary", "budget"), objectives, true, true, true);
		final Path frontierFile = draft.resolve(AcademyCourseStorage.PLAN);
		new AcademyCurriculumObjectives.Plan(objectives, objectives, true, Set.of(), fixtures).write(frontierFile);
		for (String file : List.of(AcademyCourseStorage.CATALOG, AcademyCourseStorage.SUMMARY, AcademyCourseStorage.CAPABILITIES,
			AcademyFitHistory.FILE, AcademyLivePrior.FILE))
		{ Files.writeString(draft.resolve(file), "069 catalogue pin fixture\n"); }
		Files.writeString(draft.resolve(AcademyCourseStorage.COVERAGE_EXPORT), scene(0, shortRecipe) + scene(1, longRecipe) + scene(2, holdout));

		final String pin = AcademyCourseStorage.coverageCataloguePin(draft);
		AcademyCourseStorage.retainCatalogue(draft, store, pin, true);
		final Path retained = store.resolve(pin);
		require(AcademyCourseStorage.coverageCataloguePin(retained).equals(pin), "retained export/frontier pin");
		final var frontier = AcademyCurriculumObjectives.readFrontier(retained.resolve(AcademyCourseStorage.PLAN));
		require(frontier.fixtures().get(shortPin).durationSeconds() == 1, "stable 068 fixture codec");
		final var timed = AcademyCourseStorage.timedFixtures(retained, frontier.fixtures(), limits.seconds());
		final var planner = new AcademyAdaptivePlanner(limits, frontier.open(), null, frontier.closed(), timed);
		final var reservations = planner.next(0, 2).stream().map(Job::encode).map(Job::decode).toList();
		require(reservations.getFirst().recipe().durationSeconds() == 8 && reservations.getLast().recipe().durationSeconds() == 185,
			"short and long reservations retain recipe duration");
		final var replay = new AcademyAdaptivePlanner(limits, frontier.open(), null, frontier.closed(), timed);
		require(replay.next(0, 2).stream().map(Job::encode).toList().equals(reservations.stream().map(Job::encode).toList()), "cold reservation replay");
		final String transfer = AcademyObjectivePlan.id("cb", 0, 16, 16, 0, 0, 3, 1, 22, WeaponType.SWORD) + "@o11^" + longPin + "^" + holdoutPin;
		final var blind = new Job(2, 0, 0, false, Job.schedule(holdout, 42, holdout.durationSeconds(), true, false), Phase.BLIND_CHOICE, transfer);
		final Job reloaded = Job.decode(blind.encode());
		require(reloaded.recipe().durationSeconds() == 29 && AcademyObjectivePlan.objective(limits, reloaded).fixturePin(reloaded.phase()).equals(holdoutPin),
			"independent BLIND fixture and duration");
		Files.writeString(retained.resolve(AcademyCourseStorage.COVERAGE_EXPORT), scene(0, shortRecipe));
		require(!AcademyCourseStorage.coverageCataloguePin(retained).equals(pin), "modified export rejected by pin");
		System.out.println("ACADEMY_069_CONTRACT pathGuard=true retention=true replay=true recipeSeconds=8,185 blindSeconds=29");
	}

	private static Recipe recipe(int seconds, long seed, int npc)
	{
		final var setup = new AcademyScenarioSpec(List.of(new Actor(16, "ordinary")), List.of(), List.of(new Npc(npc, 16)));
		return new Recipe("coliseum", new int[] { 0 }, new int[0], 16, 1, seed, "ordinary", seconds, false, seed, setup);
	}

	private static String scene(int index, Recipe recipe)
	{
		return "SCENE\tDURATION_CHECK\t" + new Job(index, 0, 0, false, recipe).encode() + "\n";
	}

	private static void require(boolean condition, String message)
	{
		if (!condition) { throw new AssertionError(message); }
	}

	private AcademyCourse069Checks() { }
}
