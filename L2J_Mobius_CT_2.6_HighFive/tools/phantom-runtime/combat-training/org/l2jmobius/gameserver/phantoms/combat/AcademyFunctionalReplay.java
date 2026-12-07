package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** One catalogue-derived heal in an owned disposable journal. No course or generation is created. */
public final class AcademyFunctionalReplay
{
	public static void main(String[] args) throws Exception
	{
		final Path root = AcademyCampaign.owned(Path.of(args[0]));
		final Path game = AcademyCampaign.plain(Path.of(args[1]));
		final Path geo = AcademyCampaign.plain(Path.of(args[2]));
		if (!game.startsWith(root) || !geo.startsWith(root)) { throw new IllegalArgumentException("ACADEMY_FIXTURE_ROOT"); }
		try
		{
			AcademyActors.bootstrap(game, geo);
			final var baseline = new AcademyActors.WorldBaseline();
			final var catalog = AcademySkillCurriculum.load();
			final var definitions = org.l2jmobius.gameserver.data.xml.SkillData.getInstance().getLoadedDefinitions();
			long components = 0, intrinsicWithoutHandler = 0;
			for (var definition : definitions)
			{
				final var bindings = AcademyMechanics.bindings(definition);
				components += bindings.size();
				intrinsicWithoutHandler += bindings.stream().filter(b -> b.mechanism() == AcademyMechanics.Mechanism.NO_MEASURED_HANDLER).count();
			}
			System.out.printf("ACADEMY_STOCK_COVERAGE ranks=%d components=%d withoutMeasuredHandler=%d%n", definitions.size(), components, intrinsicWithoutHandler);
			final int clazz = 10, level = 9;
			final var heal = catalog.ordinaryBook(clazz, level).stream().filter(skill -> skill.getId() == 1011).findFirst().orElseThrow();
			final var component = AcademyMechanics.bindings(heal).stream().filter(binding -> binding.mechanism() == AcademyMechanics.Mechanism.HEAL)
				.findFirst().orElseThrow();
			final String id = AcademyObjectivePlan.id("n" + component.ordinal(), clazz, level, level, heal.getId(), heal.getLevel(),
				heal.getId(), heal.getLevel(), 36, AcademyActors.weaponFamily(org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass.getPlayerClass(clazz)))
				+ "@o21~" + AcademyObjectivePlan.componentSelector(component.ordinal() + ":" + component.scope() + ":" + component.handler() + ":INSTANT:HP:TARGET");
			final var limits = new AcademyCampaignPlan.Limits(2, 1, 8, 90, 32, 1024, 1, 660066, List.of("coliseum", "giran"),
				List.of("good"), List.of(id), true, true);
			final var plan = new AcademyCampaignPlan(limits, List.of(id));
			final var job = plan.next(0, 1).getFirst();
			final var scene = AcademyScenario066.runBootstrapped(job.recipe(), AcademyObjectivePlan.objective(limits, job), 0, AcademyKnowledge.empty(), () -> false);
			baseline.requireRestored("ACADEMY_REPLAY_WORLD");
			if (scene.atoms().isEmpty()) { throw new IllegalStateException("ACADEMY_FUNCTIONAL_NO_SETTLEMENT " + scene.outcome()); }
			final Path directory = Files.createTempDirectory(root, "native-replay-");
			final var store = new AcademyCourseStorage(directory, true);
			final String pin = digest("FUNCTIONAL_CHECK/066\n" + id + "\n" + AcademyKnowledge.enginePin() + "\n" + AcademyCampaign.trainerPin());
			final String body = AcademyCampaignWorker.encode(pin, job, scene);
			AcademyCourseStorage.seal(store.result(0), body, AcademyCampaign.RESULT_LIMIT);
			final var writer = new CombatTrainingCourseLedger(directory, pin, 2, true, true);
			writer.save(job.encode() + "\n" + digest(body) + "\n");
			writer.commit();
			writer.finish("COURSE_FUNCTIONAL_CHECK");
			final var reader = new CombatTrainingCourseLedger(directory, pin, 2, false, true);
			final String persisted = PhantomCombatTrainingCampaign.read(store.result(0), AcademyCampaign.RESULT_LIMIT);
			if (!reader.proof().equals(writer.proof()) || !reader.closed().equals(List.of(job.encode() + "\n" + digest(persisted) + "\n")))
			{ throw new IllegalStateException("ACADEMY_REPLAY_PROOF"); }
			plan.accept(job, AcademyCampaignWorker.decode(persisted, pin, job));
			final var status = new StringBuilder();
			plan.objectives().status(status, true);
			if (!status.toString().contains("/stageEligible\t1\n") || !plan.objectives().rows().isEmpty())
			{ throw new IllegalStateException("ACADEMY_FUNCTIONAL_QUALIFICATION " + status); }
			System.out.printf("ACADEMY_FUNCTIONAL_REPLAY rank=%d:%d atoms=%d fitBlocks=1 qualified=0 proof=%s%n",
				heal.getId(), heal.getLevel(), scene.atoms().size(), reader.proof());
		}
		finally { ThreadPool.shutdown(); StockCombatTrainingCapture.requireDatabaseFree(); }
	}

	private AcademyFunctionalReplay() { }
}
