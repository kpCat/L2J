package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** One catalogue-derived heal in an owned disposable journal. No course or generation is created. */
public final class AcademyFunctionalReplay
{
	static AcademyCurriculumObjectives.Plan focus(AcademySkillCurriculum catalog, AcademyCampaignPlan.Limits limits,
		Map<String, AcademyContinuation.State> continuation)
	{
		final int mage = 10, fighter = 0, level = 9;
		final var heal = catalog.ordinaryBook(mage, level).stream().filter(s -> s.getId() == 1011).findFirst().orElseThrow();
		final var strike = catalog.ordinaryBook(fighter, level).stream().filter(s -> s.getId() == 3).findFirst().orElseThrow();
		final var mageWeapon = AcademyActors.weaponFamily(org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass.getPlayerClass(mage));
		final var fighterWeapon = AcademyActors.weaponFamily(org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass.getPlayerClass(fighter));
		final String primitive = AcademyObjectivePlan.id("n-1", mage, level, level, heal.getId(), heal.getLevel(),
			heal.getId(), heal.getLevel(), 36, mageWeapon) + "@o21";
		final String group = AcademyObjectivePlan.id("gp", fighter, level, level, strike.getId(), strike.getLevel(),
			0, 0, 22, fighterWeapon) + "@o21";
		final var closed = new java.util.TreeSet<String>();
		final var order = new java.util.LinkedHashSet<String>();
		continuation.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry ->
		{
			order.add(entry.getKey());
			if (entry.getValue().terminal()) { closed.add(entry.getKey()); }
		});
		order.add(primitive);
		order.add(group);
		return new AcademyCurriculumObjectives.Plan(List.copyOf(order), order.stream().filter(id -> !closed.contains(id))
			.limit(Math.min(limits.strata(), limits.episodes() / 2)).toList(), true, closed);
	}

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
			if (args.length == 4 && args[3].equals("group067"))
			{
				checkGroupFollowup(game, Files.createTempDirectory(root, "group-fixture-"));
				baseline.requireRestored("ACADEMY_GROUP_WORLD");
				return;
			}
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
			checkChangedCastMp(game, directory, scene, heal.getId(), heal.getLevel());
			baseline.requireRestored("ACADEMY_TRANSFER_WORLD");
		}
		finally { ThreadPool.shutdown(); StockCombatTrainingCapture.requireDatabaseFree(); }
	}

	private static void checkChangedCastMp(Path game, Path directory, AcademyCampaign.Result original, int id, int rank) throws Exception
	{
		final String stock = AcademyKnowledge.stockPin(game, true);
		final String fixture = digest("FIXTURE_ONLY/067/CAST_MP");
		final String feature = "K@" + id + ":" + rank + "@CAST_MP!" + AcademyKnowledge.MP_RESIDUAL;
		final String body = AcademyCampaignLearning.render(fixture, fixture, stock,
			List.of("COMPONENT\t" + feature + "\t0.0\t24\t24"), AcademyKnowledge.PRODUCT_BLIND_SCHEMA);
		final Path staged = AcademyCampaignLearning.publish(directory, body, stock, true);
		try
		{
			AcademyKnowledge.load(staged, stock);
			throw new AssertionError("Calibration fixture reached the ordinary reader");
		}
		catch (java.io.IOException refusal)
		{
			if (!"ACADEMY_GENERATION_BINDING".equals(refusal.getMessage())) { throw refusal; }
		}
		AcademyTactics.start(game, directory);
		final var model = AcademyKnowledge.loadBlind(staged, stock);
		final var recipe = new AcademyCampaign.Recipe("giran", new int[] { 10, 31 }, new int[0], 9, 1, 4125, "budget", 8, true);
		try (var actors = AcademyActors.open(recipe.arena(), recipe.leftClasses(), recipe.rightClasses(), recipe.level(),
			recipe.npcCount(), recipe.fixtureSeed(), recipe.loadout(), 0, 36, null, "ordinary"))
		{
			final var actor = actors.left().getFirst();
			final var patient = actors.left().get(1);
			final var heal = AcademyTactics.trainingSkill(actor, id);
			if (heal == null || heal.getLevel() != rank) { throw new AssertionError("Changed scene lacks exact acquired Heal rank"); }
			patient.setCurrentHp(.35 * patient.getMaxHp());
			final String changed = AcademyTactics.componentKey(actor, patient, heal);
			if (changed.isEmpty() || changed.equals(original.opening().relation())) { throw new AssertionError("Context did not change"); }
			final double nativeStock = AcademyTactics.stockCastMp(actor, patient, heal, changed);
			final var prediction = AcademyTactics.componentPredictions(model, actor, patient, heal);
			if (nativeStock <= 0 || prediction.size() != 1 || prediction.getFirst().change() != -nativeStock || AcademyTactics.live() != null)
			{ throw new AssertionError("Stock residual or Academy OFF admission"); }

			final double mp = actor.getCurrentMp();
			actor.setCurrentMp(0);
			if (!AcademyTactics.componentPredictions(model, actor, patient, heal).isEmpty())
			{ throw new AssertionError("Insufficient resources must refuse transferred prediction"); }
			actor.setCurrentMp(mp);

			final var measured = AcademyScenario066.measure(actors, recipe, heal, AcademyScenario066.Target.ALLY, model, () -> false);
			final double paid = measured.atoms().stream().filter(a -> a.operation().equals("MP_COST")).mapToDouble(a -> a.before() - a.after()).sum();
			final double originalPaid = original.atoms().stream().filter(a -> a.operation().equals("MP_COST")).mapToDouble(a -> a.before() - a.after()).sum();
			if (measured.opening() == null || measured.opening().effectConsulted() || !measured.actions().isEmpty()
				|| measured.metrics().getOrDefault(AcademyAdaptivePlanner.consultedComponent(feature, 0d), 0d) != 1d
				|| Math.abs(paid - nativeStock) > 1e-6
				|| Math.abs(originalPaid - original.metrics().getOrDefault("primitiveStockCastMp", 0d)) > 1e-6)
			{ throw new AssertionError("Calibration must match independently settled native debit"); }
			System.out.printf("ACADEMY_067_NATIVE_MP_TRANSFER source=FIXTURE_ONLY rank=%d:%d stock=%.4f paid=%.4f changedStock=%.4f changedPaid=%.4f"
				+ " changedExact=true resourceFallback=true academyOff=true calibrated=true applied=false%n",
				id, rank, original.metrics().get("primitiveStockCastMp"), originalPaid, nativeStock, paid);
		}
	}

	private static void checkGroupFollowup(Path game, Path directory) throws Exception
	{
		final String stock = AcademyKnowledge.stockPin(game, true);
		try (var actors = AcademyActors.open("giran", new int[] { 0, 10 }, new int[0], 9, 1, -6442054138766806716L, "good", 0, 22,
			org.l2jmobius.gameserver.model.item.type.WeaponType.SWORD, "ordinary"))
		{
			final var attacker = actors.left().getFirst();
			final var enemy = actors.monsters().getFirst();
			final var strike = AcademyTactics.trainingSkill(attacker, 3);
			attacker.setTarget(enemy);
			attacker.setCurrentHp(.35 * attacker.getMaxHp());
			attacker.setHeading(org.l2jmobius.gameserver.util.LocationUtil.calculateHeadingFrom(attacker, enemy));
			enemy.setHeading(org.l2jmobius.gameserver.util.LocationUtil.calculateHeadingFrom(enemy, attacker));
			final var heal = AcademyTactics.groupHeal(attacker, enemy);
			final String relation = AcademyTactics.policyKey(AcademyKnowledge.Product.GROUP, attacker, enemy, null, strike, false);
			if (heal == null || !relation.contains(heal.marker() + "@") || strike == null || strike.getLevel() != 3)
			{ throw new AssertionError("The witnessed group has no lawful mixed-role plan"); }
			final var stockChoice = PhantomTacticalDecision.chooseTrainingOpening(attacker, enemy, true, s -> s == strike,
				AcademyKnowledge.empty(), AcademyActors::current);
			if (stockChoice == null || stockChoice.decision().first() == null) { throw new AssertionError("No native group opening"); }
			final int preferred = stockChoice.decision().first().id();
			final String fixture = digest("FIXTURE_ONLY/067/GROUP_HEAL");
			final String body = AcademyCampaignLearning.render(fixture, fixture, stock, List.of("GROUP\t" + relation
				+ "\t" + (preferred == 0 ? -1 : 1) + "\t24\t24"), AcademyKnowledge.PRODUCT_BLIND_SCHEMA);
			final var model = AcademyKnowledge.loadBlind(AcademyCampaignLearning.publish(directory, body, stock, true), stock);
			final var opening = AcademyActions.lessonOpening(attacker, enemy, 0, 0, 3, 3, false, null, model, AcademyKnowledge.Product.GROUP);
			final var action = opening.pending();
			if (action == null || !opening.compared()) { throw new AssertionError("Group fixture did not reach the shared solver " + opening.refusal()); }
			try (action)
			{
				final var impact = await(action);
				if (impact == null || !impact.verified() || impact.amount() <= 0)
				{ throw new AssertionError("Opening has no settled native impact"); }
				if (AcademyFollowup.healProposal(attacker, attacker, heal.skill(), model) != null)
				{ throw new AssertionError("A different party member acquired the token"); }
				final double hp = attacker.getCurrentHp();
				attacker.setCurrentHp(attacker.getMaxHp());
				if (AcademyFollowup.healProposal(heal.performer(), attacker, heal.skill(), model) != null)
				{ throw new AssertionError("The group token survived recovery of its patient"); }
				attacker.setCurrentHp(hp);
				try (var followup = AcademyActions.chooseAndDispatch(heal.performer(), actors.left(), actors.monsters(), false, 0, model))
				{
					if (followup == null || !followup.continues(action)) { throw new AssertionError("Native healer did not consume the bound handoff"); }
					final var receipt = await(followup);
					if (receipt == null || !receipt.verified() || receipt.targetId() != attacker.getObjectId()
						|| receipt.actorId() != heal.performer().getObjectId() || receipt.mpSpent() <= 0 || receipt.amount() <= 0)
					{ throw new AssertionError("Group continuation did not settle its native effect and debit"); }
					System.out.printf("ACADEMY_067_NATIVE_GROUP source=FIXTURE_ONLY opening=%d heal=%d:%d hp=%.2f mp=%.2f"
						+ " wrongPartner=refused recoveredPatient=refused applied=true%n",
						preferred, heal.skill().getId(), heal.skill().getLevel(), receipt.amount(), receipt.mpSpent());
				}
			}
		}
	}

	private static AcademyActions.Receipt await(AcademyActions.Pending action) throws InterruptedException
	{
		final long until = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(8);
		for (AcademyActions.Receipt receipt; System.nanoTime() < until; Thread.sleep(20))
		{
			receipt = action.poll();
			if (receipt != null) { return receipt; }
		}
		return null;
	}

	private AcademyFunctionalReplay() { }
}
