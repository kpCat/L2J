/* Copyright (c) 2013 L2jMobius */
package org.l2jmobius.gameserver.phantoms.progression;

import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.data.xml.SkillTreeData;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.instance.Trainer;
import org.l2jmobius.gameserver.model.actor.templates.NpcTemplate;
import org.l2jmobius.gameserver.model.groups.Party;
import org.l2jmobius.gameserver.model.groups.PartyDistributionType;
import org.l2jmobius.gameserver.phantoms.activity.PhantomActivityState;
import org.l2jmobius.gameserver.phantoms.decision.PhantomCandidateRegistry;
import org.l2jmobius.gameserver.phantoms.decision.PhantomCapabilitySet;
import org.l2jmobius.gameserver.phantoms.decision.PhantomDomainRef;
import org.l2jmobius.gameserver.phantoms.decision.PhantomGoal;
import org.l2jmobius.gameserver.phantoms.decision.PhantomGoalStateCodec;
import org.l2jmobius.gameserver.phantoms.decision.PhantomGoalStatus;
import org.l2jmobius.gameserver.phantoms.decision.PhantomJourneyLifetime;
import org.l2jmobius.gameserver.phantoms.decision.PhantomPlanningContext;
import org.l2jmobius.gameserver.phantoms.decision.PhantomStepContext;
import org.l2jmobius.gameserver.phantoms.decision.PhantomStepHandlerRegistry;
import org.l2jmobius.gameserver.phantoms.decision.PhantomStepResult;
import org.l2jmobius.gameserver.phantoms.decision.PhantomUtilitySelector;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeAuthority;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.SpawnFact;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.SpawnPointKind;
import org.l2jmobius.gameserver.phantoms.navigation.PhantomNativeTravelActions;
import org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationService;
import org.l2jmobius.gameserver.phantoms.player.PhantomMaterializationService;
import org.l2jmobius.gameserver.phantoms.profile.PhantomProfileComponent;
import org.l2jmobius.gameserver.phantoms.profile.PhantomProfileRepository;

/** Production provider, selector, handler, codec, actor and navigation. Only component rows are in memory. */
public final class PhantomJourney073Scenario
{
	private PhantomJourney073Scenario() { }

	/** The paid fixture uses a real component row, the same legacy codec and one controlled Trainer spawn. */
	public static void seedPaidJourney(long id, PhantomGoal root, Player player, PhantomProfileRepository profiles, L2jPhantomLearningJourney journey,
		org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeSnapshot snapshot, Trainer trainer) throws Exception
	{
		final int npc = trainer.getId();
		final var spawn = new SpawnFact(npc, 0, 0, trainer.getX(), trainer.getY(), trainer.getZ(), 1, 0, SpawnPointKind.EXACT, null, null, PhantomGameKnowledgeAuthority.SERVER_LOADER_FACT);
		bind(snapshot, "_spawnFactsByNpc", Map.of(npc, List.of(spawn)));
		check(journey.start(), "Paid journey did not start");
		final var values = Map.of("class.id", (long) player.getActiveClass(), "class.index", 0L, "owner.object", (long) player.getObjectId(),
			"owner.revision", root.revision(), "field.x", (long) player.getX(), "field.y", (long) player.getY(), "field.z", (long) player.getZ(), "field.instance", 0L,
			"retry.after", System.currentTimeMillis() - 1000, "route.context", journey.routeContext(player, root));
		profiles.insertComponent(id, PhantomAutonomousLearning.COMPONENT, 1, new PhantomGoalStateCodec().encode(failed(root, values, "learning.route.deadline")));
	}

	public static void run(long id, PhantomGoal root, Player player, Player elf, PhantomProfileRepository profiles, PhantomMaterializationService actors,
		PhantomProgressionService progression, PhantomNavigationService navigation, L2jPhantomLearningJourney journey) throws Exception
	{
		final var template = NpcData.getInstance().getTemplates(value -> "Trainer".equals(value.getType()) && value.canTeach(player.getLearningClass()))
			.stream().min(Comparator.comparingInt(NpcTemplate::getId)).orElseThrow();
		final var spawn = new SpawnFact(template.getId(), 0, 0, 2176, 1008, -32, 1, 0, SpawnPointKind.EXACT, null, null, PhantomGameKnowledgeAuthority.SERVER_LOADER_FACT);
		bind(journey, "_trainers", List.of(spawn));
		final var rows = new Rows();
		final var allowed = new AtomicBoolean(true);
		final var automatic = new PhantomAutonomousLearning(profiles, actors, progression, journey, (_, _) -> true, _ -> allowed.get(),
			new PhantomAutonomousLearningPolicy(true, 30, 8, 100, 1), rows);
		bind(journey, "_automatic", automatic);
		check(elf.getActiveClass() == 18 && automatic.requiredSp(elf, new L2jPhantomLearningJourney.Request(18, 0, 3, 1, PhantomNativeTravelActions.point(elf))) == 150,
			"Second class did not qualify for the stock lesson");
		final var preparation = new AtomicBoolean();
		automatic.deferWhen((_, _) -> preparation.get());
		final long now = System.currentTimeMillis();
		final long route = journey.routeContext(player, root);
		final var values = new LinkedHashMap<>(Map.of("class.id", (long) player.getActiveClass(), "class.index", 0L, "owner.object", (long) player.getObjectId(),
			"owner.revision", root.revision(), "field.x", (long) player.getX(), "field.y", (long) player.getY(), "field.z", (long) player.getZ(), "field.instance", 0L,
			"retry.after", now + 60_000, "route.context", route));
		final var revised = root.withStatus(PhantomGoalStatus.ACTIVE);
		final String reason = "learning.route.deadline";
		rows.seed(id, failed(root, values, reason));
		check(!journey.needsOrOwnsAutomaticIntent(id, root), "Premature retry");
		player.setSp(151);
		automatic.intent(id + 1);
		check(!journey.needsOrOwnsAutomaticIntent(id, revised) && !journey.ownsAutomaticIntent(id, root), "SP, eviction or FARM revision bypassed retry");
		check(rows.writes == 0 && !player.isMoving() && journey.acceptedProfiles().isEmpty(), "Waiting retained FARM");
		player.setSp(150);
		values.put("retry.after", now - 60_000);
		for (String invalid : List.of("retry.count", "owner.object", "unexpected"))
		{
			final var corrupt = new LinkedHashMap<>(values);
			corrupt.put(invalid, 7L);
			rows.seed(id, failed(root, corrupt, reason));
			automatic.clear();
			check(!journey.needsOrOwnsAutomaticIntent(id, root), "Accepted " + invalid);
		}
		rows.seed(id, failed(root, values, "learning.trainer.unsupported"));
		automatic.clear();
		check(!journey.needsOrOwnsAutomaticIntent(id, revised), "Unsupported class reopened");
		rows.seed(id, failed(root, values, reason));
		automatic.clear();
		preparation.set(true);
		check(!journey.needsOrOwnsAutomaticIntent(id, root), "Required preparation lost priority");
		preparation.set(false);
		player.setParty(new Party(player, PartyDistributionType.RANDOM));
		try { check(!journey.needsOrOwnsAutomaticIntent(id, root), "Parallel lesson in a party"); }
		finally { player.setParty(null); }
		allowed.set(false);
		check(!journey.needsOrOwnsAutomaticIntent(id, root), "Foreign execution owner");
		allowed.set(true);
		final var cost = SkillTreeData.getInstance().getAvailableSkills(player, player.getLearningClass(), false, false).stream()
			.filter(skill -> skill.getSkillId() == 3 && skill.getSkillLevel() == 1).findFirst().orElseThrow();
		check(cost.getCalculatedLevelUpSp(player.getPlayerClass(), player.getLearningClass()) == 50 && cost.getRequiredItems().isEmpty(), "Stock price changed");
		final var candidates = new PhantomCandidateRegistry(); journey.registerCandidates(candidates); candidates.seal();
		final var handlers = new PhantomStepHandlerRegistry(); journey.registerHandlers(handlers); handlers.seal();
		final var planning = new PhantomPlanningContext(id, root, PhantomCapabilitySet.empty(), PhantomActivityState.ACTIVE, System.nanoTime(), 1);
		final var selected = new PhantomUtilitySelector().select(candidates.snapshot(), planning).candidate();
		check(selected != null && journey.permitsAutomaticVisibleDecision(id, root), "Expired route deadline suppressed the lesson");
		final var plan = selected.planFactory().create(planning);
		final var step = plan.steps().getFirst();
		final var handler = handlers.snapshot().get(step.actionKey());
		final java.util.function.LongFunction<PhantomStepResult> tick = time -> handler.execute(new PhantomStepContext(id, root, plan, step, PhantomActivityState.ACTIVE, time, 1, () -> false));
		final var cancelled = new PhantomStepContext(id, root, plan, step, PhantomActivityState.ACTIVE, System.nanoTime(), 1, () -> true);
		check(handler.execute(cancelled).type() == PhantomStepResult.Type.CANCELLED && rows.writes == 0, "Cancelled acceptance");
		final var field = PhantomNativeTravelActions.point(player);
		player.setImmobilized(true);
		final long start = System.nanoTime();
		check(tick.apply(start).reasonKey().equals("learning.navigation.requested"), "First WALK missing " + rows.goal());
		final var accepted = rows.goal();
		check(accepted.target().key().equals("3:1") && accepted.revision() == 10 && rows.writes == 1, "Wrong lesson");
		System.out.println("073 K1 object=" + player.getObjectId() + " class=" + player.getActiveClass() + " level=" + player.getLevel() + " SP=" + player.getSp()
			+ " weapon=" + player.getActiveWeaponInstance().getId() + " before=false after=true intent=" + accepted.goalId() + "/" + accepted.revision() + " target=" + accepted.target() + " cost=50 items=0");
		automatic.intent(id + 1);
		tick.apply(start + 1);
		check(rows.writes == 1 && journey.ownsAutomaticIntent(id, root), "Repeated acceptance after eviction");
		final long stalled = start + navigation.policy().stuckWindowNanos() + 2;
		check(tick.apply(stalled).reasonKey().equals("learning.navigation.detour"), "No replan on stall");
		player.setImmobilized(false);
		final var trainer = new Trainer(template);
		try
		{
			check(player.calculateDistance3D(spawn.x(), spawn.y(), spawn.z()) > org.l2jmobius.gameserver.model.actor.Npc.INTERACTION_DISTANCE, "Started in contact range");
			final long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(45);
			boolean moving = false, returned = false;
			String last = "";
			while (System.nanoTime() < until)
			{
				final var result = tick.apply(System.nanoTime() + navigation.policy().stuckWindowNanos());
				if (!last.equals(result.reasonKey()))
				{
					last = result.reasonKey();
					System.out.println("073 " + last + " at=" + PhantomNativeTravelActions.point(player) + " destinationX=" + player.getXdestination());
				}
				if (!moving && player.isMoving())
				{
					check(player.getXdestination() == 1536 && player.getYdestination() == 1008, "Proven first MOVE missing");
					moving = true;
				}
				if (last.equals("learning.trainer.replan") && !trainer.isSpawned())
				{
					// The first approach had no contact. Make the same compatible spawn available on the next attempt.
					trainer.spawnMe(spawn.x(), spawn.y(), spawn.z());
					check(trainer.canInteract(player), "No native Trainer contact on alternative");
					final var atContact = new PhantomStepContext(id, root, plan, step, PhantomActivityState.ACTIVE, System.nanoTime() + navigation.policy().stuckWindowNanos(),
						1, () -> player.getLastFolkNPC() == trainer);
					check(handler.execute(atContact).type() == PhantomStepResult.Type.CANCELLED && player.getLastFolkNPC() == trainer
						&& player.getSp() == 150 && player.getSkillLevel(3) < 1, "Cancellation after NPC interaction spent SP");
					System.out.println("073 K6 trainer=" + trainer.getId() + " class=0,18 eligible, cancelled at contact SP=150->150");
					player.setSp(149); // Another expense now prevents the lesson, even though the gross SP covers it.
				}
				if (result.type() == PhantomStepResult.Type.SUCCESS) { returned = true; break; }
				if (result.type() == PhantomStepResult.Type.REPLAN && !journey.ownsAutomaticIntent(id, root)) { break; }
				Thread.sleep(100);
			}
			final var terminal = rows.goal();
			check(moving && trainer.isSpawned() && returned && field.distanceTo(PhantomNativeTravelActions.point(player)) <= navigation.arrivalRadius(), "No native return: " + last);
			check(terminal.status() == PhantomGoalStatus.FAILED && terminal.reasonKey().equals("learning.lesson.unavailable")
				&& terminal.constraints().get("journey.return") == 2 && terminal.constraints().get("retry.count") == 2, "Failed settlement changed authority");
			check(!journey.ownsAutomaticIntent(id, root) && !journey.needsOrOwnsAutomaticIntent(id, root) && journey.acceptedProfiles().isEmpty()
				&& !player.isMoving() && player.getSp() == 149 && player.getSkillLevel(3) < 1, "FARM, MOVE or spending leak");
			System.out.println("073 K3/K4/K6 failed return settled once, SP=149->149 rank absent writes=" + rows.writes);
		}
		finally { trainer.deleteMe(); }
		checkClocks(root, accepted);

		// A second, cold episode without an available NPC. STORE pauses the same child, then a local timeout releases it.
		player.setSp(150);
		values.put("field.x", (long) player.getX());
		rows.seed(id, failed(root, values, reason));
		automatic.clear();
		final long cold = System.nanoTime();
		check(tick.apply(cold).reasonKey().equals("learning.navigation.requested"), "Second episode unavailable");
		tick.apply(cold + 1);
		check(player.isMoving(), "No owned WALK before STORE");
		journey.beforeStore(id, player);
		check(!player.isMoving() && PhantomJourneyLifetime.paused(rows.goal()) && journey.acceptedProfiles().isEmpty(), "STORE retained MOVE/demand");
		automatic.executionCheckpointCommitted(id);
		check(tick.apply(cold + 2).reasonKey().equals("learning.navigation.requested"), "No resume");
		check(tick.apply(cold + TimeUnit.MINUTES.toNanos(3)).reasonKey().equals(reason), "Missing bounded timeout");
		final var timedOut = rows.goal();
		check(timedOut.status() == PhantomGoalStatus.FAILED && timedOut.constraints().get("retry.after") > System.currentTimeMillis()
			&& !journey.needsOrOwnsAutomaticIntent(id, revised) && journey.acceptedProfiles().isEmpty() && !player.isMoving(), "Timeout leaked ownership");
		final var other = NpcData.getInstance().getTemplates(value -> "Trainer".equals(value.getType()) && !value.canTeach(player.getLearningClass())).getFirst();
		bind(journey, "_trainers", List.of(new SpawnFact(other.getId(), 0, 0, 2176, 1008, -32, 1, 0, SpawnPointKind.EXACT, null, null, PhantomGameKnowledgeAuthority.SERVER_LOADER_FACT)));
		rows.seed(id, failed(root, values, reason));
		automatic.clear();
		check(tick.apply(System.nanoTime()).reasonKey().equals("learning.trainer.unsupported") && player.getSp() == 150 && !player.isMoving(), "Incompatible teacher");
		final var careerValues = new LinkedHashMap<>(values);
		careerValues.put("class.from", careerValues.remove("class.id"));
		final var career = new PhantomGoal(root.goalId(), "class.transfer", PhantomGoalStatus.ACTIVE, root.subject(), null,
			1, 0, null, List.of(), null, "career.autonomous", 600, 0, 0, System.currentTimeMillis() + 60_000, careerValues, "career.return", 1);
		final int before = rows.writes;
		check(journey.returnCareerToField(id, root, career, () -> false, System.nanoTime()).type() == PhantomStepResult.Type.COMPLETE_GOAL
			&& rows.writes == before && player.getSkillLevel(3) < 1, "Shared Career return created a lesson");
		System.out.println("073 K4 STORE resumed, deadline released, party, incompatible Trainer and Career return checked");
	}

	private static void checkClocks(PhantomGoal root, PhantomGoal accepted)
	{
		final var values = new LinkedHashMap<>(accepted.constraints());
		final var codec = new PhantomGoalStateCodec();
		values.remove("retry.count");
		for (long expected : new long[] {120, 240, 480, 960, 960})
		{
			PhantomAutonomousLearning.recordOutcome(values, false, 30, 1000);
			final long due = 1000 + 1000 * expected;
			final var failure = codec.decode(codec.encode(failed(root, values, "learning.route.deadline")));
			check(L2jPhantomLearningJourney.validChild(failure) && PhantomAutonomousLearning.waiting(failure, due - 1)
				&& !PhantomAutonomousLearning.waiting(failure, due), "Bad retry " + expected);
		}
		final long now = accepted.constraints().get("journey.started") + 500;
		final var paused = codec.decode(codec.encode(PhantomJourneyLifetime.pause(accepted, now)));
		final var resumed = PhantomJourneyLifetime.resume(paused, now + 6000);
		check(PhantomJourneyLifetime.paused(paused) && L2jPhantomLearningJourney.validChild(paused)
			&& resumed.deadlineEpochMillis() == accepted.deadlineEpochMillis() + 6000, "STORE changed active budget");
		System.out.println("073 K2 backoff=120/240/480/960/960 seconds, STORE codec and revision OK");
	}

	private static PhantomGoal failed(PhantomGoal root, Map<String, Long> constraints, String reason)
	{
		return new PhantomGoal(root.goalId(), "skill.learn", PhantomGoalStatus.FAILED, root.subject(), new PhantomDomainRef("skill", "3:1"),
			1, 0, null, List.of(), null, "learning.autonomous", 600, 0, 0, 1, constraints, reason, 9);
	}

	private static void bind(Object journey, String name, Object value) throws Exception
	{
		final var field = journey.getClass().getDeclaredField(name);
		field.setAccessible(true);
		field.set(journey, value);
	}

	private static void check(boolean value, String message) { if (!value) { throw new AssertionError(message); } }

	private static final class Rows implements PhantomAutonomousLearning.IntentRows
	{
		private final PhantomGoalStateCodec codec = new PhantomGoalStateCodec();
		private PhantomProfileComponent row;
		private int writes;

		void seed(long id, PhantomGoal goal)
		{
			row = new PhantomProfileComponent(id, "learning.intent", 1, 9, codec.encode(goal), Instant.EPOCH, Instant.EPOCH);
		}
		PhantomGoal goal() { return codec.decode(row.payload()); }
		@Override public PhantomProfileComponent load(long id) { return id == row.profileId() ? row : null; }
		@Override public long write(long id, PhantomProfileRepository.ComponentMutation mutation)
		{
			check(row.profileId() == id && mutation.expectedRowVersion() == row.rowVersion() && row.componentType().equals(mutation.componentType()), "CAS conflict");
			row = new PhantomProfileComponent(id, mutation.componentType(), mutation.componentSchemaVersion(), row.rowVersion() + 1, mutation.payload(), Instant.EPOCH, Instant.EPOCH);
			writes++;
			return row.rowVersion();
		}
	}
}
