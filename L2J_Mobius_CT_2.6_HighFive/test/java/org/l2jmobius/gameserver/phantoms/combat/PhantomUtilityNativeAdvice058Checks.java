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
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.instance.Monster;

/** Bind a real bounded fixture proof inside the test JVM without opening a production FOLLOW path. */
public final class PhantomUtilityNativeAdvice058Checks
{
	private static final String HISTORICAL_058 = "4ae8413dc1dbd9c73a4d999548808cc45d298d5d157a596d7e87912bc5695e64";
	private static final Pattern NATIVE_EFFECTS = Pattern.compile("\"NATIVE_EFFECT\":([0-9]+)");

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

		public long nativeEffects()
		{
			final var value = NATIVE_EFFECTS.matcher(_advisor.status());
			if (!value.find()) { throw new AssertionError("NATIVE059_RECEIPT_STATUS"); }
			return Long.parseLong(value.group(1));
		}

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

		public String verifyMechanicalTransfer(Recipe recipe, Player actor, Monster target) throws Exception
		{
			final var generator = (PhantomCombatScenarioGenerator) _generatorSlot.get(_advisor);
			final int sourceX = target.getX(), y = target.getY(), z = target.getZ();
			final var sealedRecipe = new CombatTraining058Plan.Recipe(recipe.classId(), recipe.level(), recipe.weapon(), recipe.shield(),
				recipe.npc(), recipe.distance(), recipe.ammo(), recipe.count(), recipe.hpFraction(), recipe.mpFraction(),
				recipe.shotItem(), recipe.shotCount(), recipe.shotFlags());
			final var recaptured = CombatTraining058Plan.recapture059(generator, sealedRecipe);
			require(recipe.key().equals(recaptured.fixture().key()), "NATIVE059_RECAPTURED_HISTORICAL_KEY");
			final var source = PhantomUtilityProjection058.capture059(generator, actor, target, deadline());
			if (source.mechanicalKey() == null || !recipe.key().equals(source.fixture().key())
				|| !source.mechanicalKey().equals(recaptured.mechanicalKey())) { return null; }
			final int playerReach = actor.getPhysicalAttackRange() + actor.getTemplate().getCollisionRadius()
				+ target.getTemplate().getCollisionRadius();
			final int npcReach = target.getPhysicalAttackRange() + target.getTemplate().getCollisionRadius()
				+ actor.getTemplate().getCollisionRadius();
			final int inReach = Math.min(playerReach, npcReach);
			final int second = source.distance() < 25 && inReach > 25 ? 26 : recipe.distance() + 1;
			if (second >= inReach) { return null; }
			final int shiftedX = actor.getX() + second;
			try
			{
				target.setXYZ(shiftedX, y, z);
				final var shifted = PhantomUtilityProjection058.capture059(generator, actor, target, deadline());
				require(source.distance() != shifted.distance() && !source.fixture().key().equals(shifted.fixture().key())
					&& !_generation.rows().containsKey(shifted.fixture().key())
					&& source.mechanicalKey().equals(shifted.mechanicalKey()), "NATIVE059_MECHANICAL_TRANSFER");
				for (int action = 0; action < source.fixture().actions().size(); action++)
				{
					for (long seed = 0; seed < 8; seed++)
					{
						require(PhantomUtilityRollout058.simulate(source.fixture(), action, seed)
							.equals(PhantomUtilityRollout058.simulate(shifted.fixture(), action, seed)), "NATIVE059_PAIRED_PARITY");
					}
				}
				final double mp = actor.getCurrentMp();
				actor.setCurrentMp(mp - 1);
				actor.getStatus().stopHpMpRegeneration();
				try
				{
					require(!source.mechanicalKey().equals(PhantomUtilityProjection058.capture059(generator, actor, target, deadline()).mechanicalKey()),
						"NATIVE059_TRUTHFUL_MP");
				}
				finally
				{
					actor.setCurrentMp(mp);
					actor.getStatus().stopHpMpRegeneration();
				}
				final int heading = target.getHeading();
				target.setHeading((heading + 32768) & 65535);
				try
				{
					require(!source.mechanicalKey().equals(PhantomUtilityProjection058.capture059(generator, actor, target, deadline()).mechanicalKey()),
						"NATIVE059_FACING");
				}
				finally { target.setHeading(heading); }
				target.setXYZ(actor.getX() + inReach - 1, y, z);
				require(source.mechanicalKey().equals(PhantomUtilityProjection058.capture059(generator, actor, target, deadline()).mechanicalKey()),
					"NATIVE059_INSIDE_REACH");
				target.setXYZ(actor.getX() + inReach + 1, y, z);
				try
				{
					require(PhantomUtilityProjection058.capture059(generator, actor, target, deadline()).mechanicalKey() == null, "NATIVE059_REACH");
				}
				catch (IllegalArgumentException outside)
				{
					require("BASIC_OUTSIDE_RANGE".equals(outside.getMessage()), "NATIVE059_REACH_" + outside.getMessage());
				}
				target.setXYZ(shiftedX, y, z);
				_advisor.installCompatibility(_generation, Map.of(shifted.mechanicalKey(), recipe.key()));
				System.out.printf(java.util.Locale.ROOT,
					"NATIVE059_MECHANICAL_PARITY sourceKey=%s key=%s distance=%.1f->%.1f reach=%d exactKeysDiffer=true%n",
					recipe.key(), shifted.mechanicalKey(), source.distance(), shifted.distance(), inReach);
				return shifted.mechanicalKey();
			}
			catch (Exception | AssertionError failed)
			{
				target.setXYZ(sourceX, y, z);
				throw failed;
			}
		}

		private static long deadline() { return System.nanoTime() + TimeUnit.SECONDS.toNanos(1); }

		public void verifyRetiredRefuses(BooleanSupplier current) throws IllegalAccessException
		{
			_slot.set(_advisor, null);
			try
			{
				if (current.getAsBoolean()) { throw new AssertionError("NATIVE059_RETIRED_GENERATION"); }
			}
			finally { _slot.set(_advisor, _generation); }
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
		final boolean transfer = Boolean.getBoolean("phantom.test.combat059");
		require(dist.startsWith(root) && !fixtureTool.startsWith(dist) && !fixtureCorpus.startsWith(dist)
			&& !fixtureTool.equals(fixtureCorpus), "NATIVE058_FIXTURE_ROOT");
		if (transfer)
		{
			require(approved.equals(HISTORICAL_058) && fixtureRun.endsWith("tools")
				&& fixtureTool.endsWith(PhantomUtilityCourse058.DIRECTORY)
				&& fixtureCorpus.equals(fixtureRun.getParent().resolve("learned").resolve(PhantomUtilityCourse058.DIRECTORY)),
				"NATIVE059_HISTORICAL_058");
		}
		else
		{
			require(fixtureRun.equals(fixtureCorpus.getParent()) && (fixtureRun.equals(root) || fixtureRun.getParent().equals(root.getParent()))
				&& Files.isRegularFile(fixtureRun.resolve(".codex-owned.json"), LinkOption.NOFOLLOW_LINKS), "NATIVE058_FIXTURE_ROOT");
		}
		final var plan = PhantomUtilityCourse058.readPlan(fixtureCorpus, approved);
		require(plan.live() == transfer, "NATIVE058_EXPECTED_PLAN_DOMAIN");
		final var manifest = new StringBuilder(PhantomUtilityCourse058.ARTIFACTS + "\n");
		for (String name : PhantomUtilityCourse058.JARS)
		{
			manifest.append(line(name, PhantomSimCompatibility052.fileFingerprint(fixtureTool.resolve("runner").resolve(name))));
		}
		final String listed = read(fixtureTool.resolve("artifacts.tsv"), 4096);
		require(listed.contentEquals(manifest) && plan.artifact().equals(digest(listed)), "NATIVE058_ARTIFACT_BINDING");
		if (!transfer)
		{
			final Path loaded = PhantomPublishedModelCompatibility.loadedCore(dist);
			require(PhantomSimCompatibility052.fileFingerprint(loaded)
				.equals(PhantomSimCompatibility052.fileFingerprint(fixtureTool.resolve("runner/TrainerCore.jar"))), "NATIVE058_LOADED_CORE");
		}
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
		// Only this isolated fixture route attaches a verified plan directly; production refresh still requires attest().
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
		if (transfer)
		{
			System.out.println("NATIVE059_JAR " + PhantomSimCompatibility052.fileFingerprint(
				PhantomSimCompatibility052.strictLoadedJar(PhantomMechanicalContext059.class)));
		}
		return binding;
	}

	private PhantomUtilityNativeAdvice058Checks() { }
}
