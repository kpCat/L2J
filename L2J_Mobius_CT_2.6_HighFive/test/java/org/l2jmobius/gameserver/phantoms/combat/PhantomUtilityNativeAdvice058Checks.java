package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.line;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.read;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.require;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.instance.Monster;

/** Bind a real bounded fixture proof inside the test JVM without opening a production FOLLOW path. */
public final class PhantomUtilityNativeAdvice058Checks
{
	public record Recipe(int classId, int level, int weapon, int shield, int npc, int distance, int ammo, int count,
		double hpFraction, double mpFraction, int shotItem, int shotCount, int shotFlags,
		int skillId, int rank, boolean self, PhantomSoloUtility058.Support kind, String key) { }

	public static final class Binding implements AutoCloseable
	{
		private final PhantomUtilityAdvisor058 _advisor;
		private final PhantomUtilityCourse058.Generation _generation;
		private final Field _slot;
		private final Field _generatorSlot;
		private final List<Recipe> _recipes;

		private Binding(PhantomUtilityAdvisor058 advisor, PhantomUtilityCourse058.Generation generation, Field slot,
			Field generatorSlot, List<Recipe> recipes)
		{
			_advisor = advisor;
			_generation = generation;
			_slot = slot;
			_generatorSlot = generatorSlot;
			_recipes = List.copyOf(recipes);
		}

		public List<Recipe> recipes() { return _recipes; }

		public String projectionStatus(Recipe recipe, Player actor, Monster target) throws IllegalAccessException
		{
			try
			{
				final var generator = (PhantomCombatScenarioGenerator) _generatorSlot.get(_advisor);
				final var actual = PhantomUtilityProjection058.capture(generator, actor, target, System.nanoTime() + TimeUnit.SECONDS.toNanos(1));
				return recipe.key().equals(actual.key()) ? "EXACT_KEY" : "DIFFERENT_KEY " + actual.key();
			}
			catch (IllegalArgumentException | ArithmeticException refused)
			{
				return refused.getMessage();
			}
		}

		@Override
		public void close() throws IllegalAccessException
		{
			if (_slot.get(_advisor) == _generation)
			{
				_slot.set(_advisor, null);
				_generatorSlot.set(_advisor, null);
			}
		}
	}

	public static Binding bind(Path scratch, Path game, Path tool, Path corpus, String approved) throws Exception
	{
		final Path root = scratch.toRealPath(), dist = game.toRealPath().getParent();
		final Path fixtureTool = tool.toRealPath(), fixtureCorpus = corpus.toRealPath();
		final Path fixtureRun = fixtureTool.getParent();
		require(dist.startsWith(root) && fixtureRun.equals(fixtureCorpus.getParent())
			&& (fixtureRun.equals(root) || fixtureRun.getParent().equals(root.getParent()))
			&& Files.isRegularFile(fixtureRun.resolve(".codex-owned.json"), LinkOption.NOFOLLOW_LINKS)
			&& !fixtureTool.startsWith(dist) && !fixtureCorpus.startsWith(dist) && !fixtureTool.equals(fixtureCorpus),
			"NATIVE058_FIXTURE_ROOT");
		final var plan = PhantomUtilityCourse058.readPlan(fixtureCorpus, approved);
		require(!plan.live(), "NATIVE058_EXPECTED_BOUNDED_PLAN");
		final var manifest = new StringBuilder(PhantomUtilityCourse058.ARTIFACTS + "\n");
		for (String name : PhantomUtilityCourse058.JARS)
		{
			manifest.append(line(name, PhantomSimCompatibility052.fileFingerprint(fixtureTool.resolve("runner").resolve(name))));
		}
		final String listed = read(fixtureTool.resolve("artifacts.tsv"), 4096);
		require(listed.contentEquals(manifest) && plan.artifact().equals(digest(listed)), "NATIVE058_ARTIFACT_BINDING");
		final Path loaded = PhantomPublishedModelCompatibility.loadedCore(dist);
		require(PhantomSimCompatibility052.fileFingerprint(loaded)
			.equals(PhantomSimCompatibility052.fileFingerprint(fixtureTool.resolve("runner/TrainerCore.jar"))), "NATIVE058_LOADED_CORE");
		final var generator = new PhantomCombatScenarioGenerator(PhantomCombatContextCatalog.load(game));
		require(plan.stock().equals(generator.gradedFingerprint())
			&& plan.coverage().equals(PhantomSimCompatibility052.fileFingerprint(fixtureCorpus.resolve("coverage.tsv"))), "NATIVE058_STOCK_AND_COVERAGE");
		final var generation = PhantomUtilityCourse058.verify(fixtureCorpus, plan);
		final var recipes = new ArrayList<Recipe>();
		for (var cell : plan.cells())
		{
			final var opening = generation.rows().get(cell.key());
			if (opening == null || !opening.kind().supported()) { continue; }
			final var recipe = CombatTraining058Course.recipe(cell);
			recipes.add(new Recipe(recipe.classId(), recipe.level(), recipe.weapon(), recipe.offhand(), recipe.npc(),
				recipe.distance(), recipe.ammoId(), recipe.count(), recipe.hpFraction(), recipe.mpFraction(),
				recipe.shotItem(), recipe.shotCount(), recipe.shotFlags(), opening.id(), opening.rank(),
				opening.kind().self(), opening.kind(), cell.key()));
		}
		require(!recipes.isEmpty(), "NATIVE058_NO_QUALIFIED_UTILITY");
		final var advisor = PhantomCombatExperience.active().nativeAdvisor().utilitySim();
		require(advisor.current() == null, "NATIVE058_EXPECTED_EMPTY_GENERATION");
		PhantomPaidCombatProjection.warmStock();
		// Only the test class can attach a verified non-live plan. Production refresh still requires attest().
		final Field slot = PhantomUtilityAdvisor058.class.getDeclaredField("_generation");
		final Field generatorSlot = PhantomUtilityAdvisor058.class.getDeclaredField("_generator");
		slot.setAccessible(true);
		generatorSlot.setAccessible(true);
		require(slot.get(advisor) == null && generatorSlot.get(advisor) == null, "NATIVE058_EXPECTED_EMPTY_GENERATION");
		final var binding = new Binding(advisor, generation, slot, generatorSlot, recipes);
		generatorSlot.set(advisor, generator);
		slot.set(advisor, generation);
		System.out.printf("NATIVE058_FIXTURE plan=%s terminal=%s index=%s utilityRows=%d%n",
			plan.pin(), generation.terminal(), generation.index(), recipes.size());
		return binding;
	}

	private PhantomUtilityNativeAdvice058Checks() { }
}
