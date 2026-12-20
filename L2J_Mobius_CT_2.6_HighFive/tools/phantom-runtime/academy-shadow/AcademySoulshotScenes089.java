package org.l2jmobius.gameserver.phantoms.combat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** Select by the product and actual opening context, before seeing any result. */
public final class AcademySoulshotScenes089
{
	private static String screen(String id, AcademyCampaign.Recipe recipe) throws Exception
	{
		var objective = AcademyObjectivePlan.decode(id);
		if (recipe == null || recipe.holdout() || recipe.setup() == null || !recipe.setup().linkedActors().isEmpty()
			|| recipe.setup().npcs().size() != 1 || !recipe.setup().statuses().isEmpty()
			|| !recipe.setup().encounter().equals("ordinary") || !objective.matchesFixture(recipe)
			|| !objective.fixturePin().equals(AcademyCampaignPlan.Job.fixturePin(recipe))) { return null; }
		try (var scene = AcademyActors.open(recipe, 0, objective.distance(), objective.weaponFamily(), recipe.setup().encounter(), true, null, false, null))
		{
			var actor = scene.left().getFirst();
			var target = scene.monsters().getFirst();
			AcademySoulshot089.face(actor, target, target);
			String before = AcademyTactics.context(actor, target, false, null);
			String key = AcademySoulshot089.charge(actor, target);
			var choice = PhantomTacticalDecision.chooseTrainingOpening(actor, target, true, s -> false,
				AcademyKnowledge.empty(), AcademyActors::current);
			System.out.println(id + " weapon=" + actor.getActiveWeaponItem().getId() + " " + before + " -> " + key);
			if (choice == null || choice.decision().first().id() != 0 || !choice.current(actor, target)
				|| !key.equals(AcademyTactics.context(actor, target, false, null))) { return null; }
			return "BASIC\t" + key;
		}
		catch (AcademyActors.Unsupported unavailable) { System.out.println(id + " " + unavailable.getMessage()); return null; }
	}

	public static void main(String[] args) throws Exception
	{
		Path program = Path.of(args[0]).toRealPath(), out = Path.of(args[1]).toRealPath();
		String index = AcademySoulshot089.INDEX;
		String engine = AcademyCampaignWorker.SERVITOR_ENGINE;
		Path base = program.resolve("baselines").resolve(AcademySoulshot089.BASE + ".academy");
		if (!Files.isRegularFile(out.resolve(".codex-owned.json")) || !AcademyKnowledge.enginePin().equals(engine)
			|| !AcademyDiscoveryPlan072.digest(base).equals(AcademySoulshot089.BASE))
		{ throw new IllegalArgumentException("Worker engine, baseline or scratch"); }
		Set<String> seen = new HashSet<>();
		for (String line : Files.readAllLines(base))
		{
			var fields = line.split("\t", 3);
			if (fields.length == 3) { seen.add(fields[0] + "\t" + fields[1]); }
		}
		var catalogue = AcademyProgram070.candidateCatalogue(program, index);
		var text = new StringBuilder(AcademyGroupPass072.header(index, engine));
		int selected = 0, duplicates = 0;
		try
		{
			AcademyActors.bootstrap(Path.of(".").toRealPath(), Path.of(System.getProperty("phantom.academy.geo")));
			var idle = AcademyActors.idleBaseline();
			// Prefer the fixture with sword 2369 observed on the field, without looking at damage.
			for (int shard : List.of(350, 389, 313, 351, 394))
			{
				var slice = catalogue.slice(shard);
				if (!slice.trials().isEmpty()) { throw new IllegalStateException("Prior trials"); }
				for (String id : slice.target().drivers().stream().sorted().toList())
				{
					if (!id.matches("eb_(123|44|53|124)_[1-8]_[1-8]_0_0_0_0_22_sword@o11\\^[a-f0-9]{64}")) { continue; }
					var key = screen(id, slice.target().fixtures().get(AcademyObjectivePlan.decode(id).fixturePin()));
					AcademyActors.requireIdle(idle);
					if (key == null) { continue; }
					if (!seen.add(key)) { duplicates++; continue; }
					text.append(shard).append('\t').append(slice.catalogue()).append('\t').append(id).append("\tBASIC_SS\n");
					selected++;
				}
			}
			AcademyProgram070.candidateCatalogue(program, index);
			if (selected != 1 || duplicates < 1 || !text.toString().contains("\t" + AcademySoulshot089.DRIVER + "\t"))
			{ throw new IllegalStateException("Unexpected selection " + selected + " " + duplicates + " " + text); }
			Files.writeString(out.resolve("pass.tsv"), text, StandardOpenOption.CREATE_NEW);
			System.out.println("SS_PASS " + PhantomCombatScenarioGenerator.digest(text.toString()) + " duplicates=" + duplicates);
		}
		finally { org.l2jmobius.commons.threads.ThreadPool.shutdown(); }
	}

	private AcademySoulshotScenes089() { }
}
