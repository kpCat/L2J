package org.l2jmobius.gameserver.phantoms.combat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Set;

import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** Replay only the initial state of new solo sword fixtures for the two most observed sword classes.
 * No decisions are executed here. Outcomes never enter the screen. */
public final class AcademyActionScenes088
{
	static final String INDEX = "047b115812a8ab1eed12d32ccc7189ca8cf1a49ed036510940a1b058c58f38fe";
	static final String BASE = "af946ec9b1f5f39b311a5a51e79457c0b66a122d2470bff84145a9c5e3289285";

	private static boolean ready(String id, AcademyCampaign.Recipe recipe) throws Exception
	{
		var objective = AcademyObjectivePlan.decode(id);
		if (recipe == null || recipe.holdout() || recipe.setup() == null || !recipe.setup().linkedActors().isEmpty()
			|| recipe.setup().npcs().size() != 1 || !recipe.setup().statuses().isEmpty()
			|| !recipe.setup().encounter().equals("ordinary") || !objective.matchesFixture(recipe)
			|| !objective.fixturePin().equals(AcademyCampaignPlan.Job.fixturePin(recipe))) { return false; }
		try (var scene = AcademyActors.open(recipe, 0, objective.distance(), objective.weaponFamily(), recipe.setup().encounter(), true, null, false, null))
		{
			var actor = scene.left().getFirst();
			var target = scene.monsters().getFirst();
			String key = AcademyTactics.context(actor, target, false, null);
			var skill = objective.second() == 0 ? null : AcademyTactics.trainingSkill(actor, objective.second());
			var product = AcademyKnowledge.Product.CHOICE;
			System.out.println(id.split("\\^")[0] + " " + key + " skill=" + (skill == null ? "-" : skill.getLevel()));
			if (!key.startsWith("PVE/READY/W:SWORD:NONE:") || objective.second() != 0 && (skill == null || skill.getLevel() != objective.secondRank()
				|| !AcademyKnowledge.policyRelation(product, AcademyTactics.policyKey(product, actor, target, null, skill, false)))) { return false; }
			for (int action : Set.copyOf(List.of(0, objective.second())))
			{
				var choice = PhantomTacticalDecision.chooseTrainingOpening(actor, target, action == 0,
					s -> s == skill && s.getId() == action && AcademyTactics.legalFollowup(actor, target, s, false),
					AcademyKnowledge.empty(), AcademyActors::current);
				if (choice == null || choice.decision().first().id() != action || !choice.current(actor, target)) { return false; }
			}
			return true;
		}
		catch (AcademyActors.Unsupported unavailable) { return false; }
	}

	public static void main(String[] args) throws Exception
	{
		if (args.length == 2 && "check".equals(args[0]))
		{
			String text = Files.readString(Path.of(args[1]));
			String engine = AcademyCampaignWorker.SERVITOR_ENGINE;
			var pass = AcademyGroupPass072.parse(text, INDEX, engine);
			if (!pass.pin().equals(AcademyGroupPass072.selection(88)) || pass.targets().size() != 8
				|| !pass.shards().keySet().equals(Set.of(185, 254)) || AcademyPreFit085.known(pass.pin()))
			{ throw new IllegalStateException("Wrong action pass"); }
			for (String changed : List.of(text.replace("CHOICE", "BASIC"), text.replaceFirst("cb_18", "cb_31"), text.replace(INDEX, BASE)))
			{
				try { AcademyGroupPass072.parse(changed, INDEX, engine); }
				catch (java.io.IOException rejected) { continue; }
				throw new IllegalStateException("Changed pass accepted");
			}
			System.out.println("ACTION_088_CHECK_OK accepted=8 rejected=3");
			return;
		}
		Path program = Path.of(args[0]).toRealPath(), out = Path.of(args[1]).toRealPath();
		if (!Files.isRegularFile(out.resolve(".codex-owned.json")) || !AcademyKnowledge.enginePin().equals(AcademyCampaignWorker.SERVITOR_ENGINE))
		{ throw new IllegalArgumentException("Worker engine or scratch"); }
		var catalogue = AcademyProgram070.candidateCatalogue(program, INDEX);
		var text = new StringBuilder(AcademyGroupPass072.header(INDEX, AcademyCampaignWorker.SERVITOR_ENGINE));
		try
		{
			AcademyActors.bootstrap(Path.of(".").toRealPath(), Path.of(System.getProperty("phantom.academy.geo")));
			var idle = AcademyActors.idleBaseline();
			for (int shard : List.of(185, 254))
			{
				var slice = catalogue.slice(shard);
				if (!slice.trials().isEmpty()) { throw new IllegalStateException("Prior trials"); }
				for (String id : slice.target().drivers().stream().sorted().toList())
				{
					if (!id.matches("[ec]b_(18|31)_[1-8]_[1-8]_0_0_(0_0|3_3)_22_sword@o11\\^[a-f0-9]{64}")) { continue; }
					if (ready(id, slice.target().fixtures().get(AcademyObjectivePlan.decode(id).fixturePin())))
					{
						text.append(shard).append('\t').append(slice.catalogue()).append('\t').append(id)
							.append(id.startsWith("eb") ? "\tBASIC\n" : "\tCHOICE\n");
					}
					AcademyActors.requireIdle(idle);
				}
			}
			AcademyProgram070.candidateCatalogue(program, INDEX);
			Files.writeString(out.resolve("pass.tsv"), text, StandardOpenOption.CREATE_NEW);
			System.out.println("ACTION_PASS " + PhantomCombatScenarioGenerator.digest(text.toString()));
		}
		finally { org.l2jmobius.commons.threads.ThreadPool.shutdown(); }
	}

	private AcademyActionScenes088() { }
}
