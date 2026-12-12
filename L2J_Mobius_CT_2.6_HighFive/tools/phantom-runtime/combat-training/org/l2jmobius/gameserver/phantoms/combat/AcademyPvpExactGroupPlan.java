package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyPvpAdmissionCheck.require;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPvpAdmissionCheck.row;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyKnowledge.Product;
import org.l2jmobius.gameserver.phantoms.combat.AcademyPvpAdmissionCheck.Frame;
import org.l2jmobius.gameserver.phantoms.combat.AcademyPvpDecisionPlan.Stage;
import org.l2jmobius.gameserver.phantoms.player.AcademyArena;

/** Predeclared within-roster qualification proposal, kept outside the accepted programme and evidence store. */
final class AcademyPvpExactGroupPlan
{
	static final String SCHEMA = "ACADEMY_PVP_EXACT_GROUP_PLAN/2";
	record Plan(String text, List<Frame> frames, Map<String, Long> equipmentSeeds) { }

	static Plan derive(String original, List<Frame> frames, String parent, String pin, String geo) throws IOException
	{
		final int perStage = AcademyAdaptivePlanner.eligibleJobsPerStage(Product.GROUP);
		require(perStage == AcademyAdaptivePlanner.eligibleJobsPerStage(Product.CHOICE), "unchanged paired GROUP stage quota");
		final var assigned = new HashSet<Long>();
		for (String line : original.lines().filter(text -> text.startsWith("block\t")).toList())
		{
			final var fields = line.split("\t", -1);
			require(fields.length == 10, "parent block fields");
			assigned.add(Long.parseLong(fields[4]));
			assigned.add(Long.parseLong(fields[5]));
		}
		require(!assigned.isEmpty(), "parent seed exclusion");
		final var out = new StringBuilder(SCHEMA + "\n");
		row(out, "parent", parent, pin, geo);
		row(out, "scope", "FIT_ROSTERS_AND_STOCK_EQUIPMENT_FIXED_WITHIN_LAYOUT",
			"NATIVE_PHASE_GATES_AND_26_ORIGINAL_BLIND_PRESERVED", "NO_EVIDENCE_CREDIT");
		row(out, "independence", "FRESH_PHYSICAL_BLOCK_SEEDS", "THREE_STOCK_FORMATION_GAPS", "TWO_PHYSICAL_BLIND_CONTROLS");
		row(out, "blocksPerDirectionPerStage", perStage / 2);
		row(out, "frameFields", "layout", "stage", "sourceFitFixture", "recipeFixture", "frameFixture", "formationGap", "equipmentSeed", "leftSource", "rightSource",
			"leftSkill", "leftRank", "rightSkill", "rightRank", "recipeJob");
		row(out, "blockFields", "layout", "stage", "block", "leftSeed", "rightSeed", "leftControl", "rightControl", "leftCandidate", "rightCandidate");
		final var result = new ArrayList<Frame>();
		final var equipment = new TreeMap<String, Long>();
		for (Frame fit : frames.stream().filter(frame -> frame.stage() == Stage.FIT).toList())
		{
			final int distance = fit.left().source().distance();
			final long equipmentSeed = fit.recipe().fixtureSeed();
			equipment.put(fit.layout(), equipmentSeed);
			final var placements = otherPlacements(fit, parent, distance).iterator();
			for (Stage stage : Stage.values())
			{
				final var recipe = stage == Stage.FIT ? fit.recipe() : withPlacement(fit.recipe(), placements.next());
				final String recipePin = Job.fixturePin(recipe);
				final String fixture = PhantomCombatScenarioGenerator.digest(SCHEMA + "\n" + recipePin + "\n" + equipmentSeed);
				result.add(new Frame(fit.layout(), stage, fixture, recipe, fit.left(), fit.right()));
				row(out, "frame", fit.layout(), stage, fit.fixture(), recipePin, fixture, AcademyArena.formationGap(recipe.fixtureSeed(), distance), equipmentSeed,
					fit.left().source().id(), fit.right().source().id(), fit.left().skill(), fit.left().rank(),
					fit.right().skill(), fit.right().rank(), new Job(0, 0, 0, false, recipe).encode());
				AcademyPvpSharedControls.writeBlocks(out, "exact-group-v2/", fit.layout(), stage, fixture, assigned);
			}
			require(!placements.hasNext(), "exact number of independent formation inputs");
		}
		require(result.size() == frames.size(), "preserved derived layout and stage coverage");
		return new Plan(out.toString(), List.copyOf(result), Map.copyOf(equipment));
	}

	private static List<Long> otherPlacements(Frame fit, String parent, int distance) throws IOException
	{
		require(distance > 0, "ordinary exact GROUP opening distance");
		final int existing = AcademyArena.formationGap(fit.recipe().fixtureSeed(), distance);
		final int count = Stage.values().length - 1;
		final var alternatives = new TreeMap<Integer, Long>();
		for (int attempt = 0; attempt < 96 && alternatives.size() < count; attempt++)
		{
			final String hash = PhantomCombatScenarioGenerator.digest(SCHEMA + "\n" + parent + "\n" + fit.layout()
				+ "\n" + fit.fixture() + "\n" + attempt);
			final long seed = Long.parseUnsignedLong(hash.substring(0, 16), 16);
			final int gap = AcademyArena.formationGap(seed, distance);
			if (gap != existing) { alternatives.putIfAbsent(gap, seed); }
		}
		require(alternatives.size() == count, "distinct stock formation gaps before execution");
		return List.copyOf(alternatives.values());
	}

	private static Recipe withPlacement(Recipe fit, long seed)
	{
		return new Recipe(fit.arena(), fit.leftClasses(), fit.rightClasses(), fit.level(), fit.npcCount(), fit.seed(), fit.loadout(),
			fit.durationSeconds(), fit.holdout(), seed, fit.setup());
	}

	private AcademyPvpExactGroupPlan() { }
}
