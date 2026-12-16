package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.require;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace.Atom;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.skill.BuffInfo;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Execution;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Probe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Stage;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Unit;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Work;
import org.l2jmobius.gameserver.phantoms.combat.AcademyFamilyScheduler072.CurriculumProgress;
import org.l2jmobius.gameserver.phantoms.combat.AcademyFamilyScheduler072.FamilyPass;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Evidence contracts and bounded checks of native phase boundaries. */
public final class AcademyInitialEvidence072Checks
{
	public static void main(String[] args) throws Exception
	{
		if (args.length == 1 && args[0].equals("--policy-fit-scope"))
		{
			checkPolicyFitScope();
			return;
		}
		if (args.length == 1 && args[0].equals("--family-curriculum"))
		{
			require(AcademyFamilyPool072.batches(List.of(Set.of("a"), Set.of("b"), Set.of("a", "c"), Set.of("c")))
				.equals(List.of(List.of(0, 1), List.of(2), List.of(3))), "shared fixture must be observed once and in order");
			require(AcademyFamilyPool072.capacity(16, 16, 128L << 30, .1) == 16
				&& AcademyFamilyPool072.capacity(16, 16, 4L << 30, .1) == 0
				&& AcademyFamilyPool072.capacity(16, 16, 128L << 30, .98) == 0, "worker budget must honor CPU and memory");
			require(AcademyFamilyPool072.cleanupAbort().outcome().equals("ABORTED_NATIVE_CLEANUP")
				&& AcademyFamilyPool072.cleanupAbort().atoms().isEmpty(), "quarantine has zero evidence");
			final var lost = AcademyFamilyPool072.ownerLost();
			require(lost.outcome().equals("ABORTED_OWNER_LOST") && lost.opening() == null && lost.atoms().isEmpty()
				&& lost.actions().isEmpty() && lost.metrics().isEmpty() && lost.elapsedMillis() == 0, "worker loss carries no evidence");
			try
			{
				new AcademyCampaign.Result("UNSUPPORTED_EXACT_RAID_PAIR_FIRST_FALL_DIST_30_HP_100_LOS_true_ATTACKABLE_false", List.of(), 0, 0, 0);
				throw new AssertionError("invalid refusal must still fail result validation");
			}
			catch (IllegalArgumentException invalid)
			{
				require(!AcademyFamilyPool072.malformedRefusal(invalid), "unrelated result validation stays fatal");
				final var frames = invalid.getStackTrace();
				frames[frames.length - 1] = new StackTraceElement(AcademyScenario066.class.getName(), "refused", null, -1);
				invalid.setStackTrace(frames);
				require(AcademyFamilyPool072.malformedRefusal(invalid), "pinned trainer refused an invalid code");
				invalid.addSuppressed(new IOException("cleanup"));
				require(!AcademyFamilyPool072.malformedRefusal(invalid), "never mask a suppressed failure");
			}
			final var refusal = AcademyFamilyPool072.raidRefusal();
			require(refusal.outcome().equals("UNSUPPORTED_RAID_RECOVERY_REFUSAL") && refusal.opening() == null
				&& refusal.atoms().isEmpty() && refusal.actions().isEmpty() && refusal.metrics().isEmpty(), "raid refusal carries no evidence");
			final String eof = "java.util.concurrent.ExecutionException: java.util.concurrent.ExecutionException: java.io.EOFException";
			require(AcademyFamilyScheduler072.workerEof("warning\r\n" + eof + "\r\n")
				&& !AcademyFamilyScheduler072.workerEof(eof + "\nother failure") && !AcademyFamilyScheduler072.workerEof("java.io.EOFException"),
				"only the terminal nested worker EOF qualifies for explicit recovery");
			var progress = new CurriculumProgress(FamilyPass.FIT, 0, 0);
			for (var phase : List.of(FamilyPass.FIT, FamilyPass.QUALIFICATION, FamilyPass.BLIND, FamilyPass.INDEPENDENT, FamilyPass.STOCK_APPLICATION))
			{
				final long prior = progress.attempts();
				require(progress.pass() == phase && progress.cursor() == 0, "each phase begins at the first reserved family");
				progress = progress.next(4, 2, "PHYSICAL_ARM_BUDGET");
				require(progress.equals(new CurriculumProgress(phase, 4, prior + 2)), "the budget boundary keeps the active phase");
				progress = progress.next(5, 1, "STOP_AT_PAGE_BOUNDARY");
				require(progress.equals(new CurriculumProgress(phase, 5, prior + 3)), "drain keeps the durable page boundary");
				progress = progress.next(5, 0, "PAUSED_RESOURCES");
				require(progress.equals(new CurriculumProgress(phase, 5, prior + 3)), "a resource pause cannot advance the phase");
				progress = progress.next(5, 0, "NO_ELIGIBLE_ARM_ON_SWEEP");
			}
			require(progress.equals(new CurriculumProgress(FamilyPass.COMPLETE, 0, 15)), "completion of traversal does not add attempts");
			System.out.println("ACADEMY_FAMILY_CURRICULUM_PHASES_OK");
			return;
		}
		final boolean intrinsicReplay = args.length == 6 && args[0].equals("--intrinsic-replay");
		final boolean privateReplay = args.length == 4 && args[0].equals("--private-replay");
		final boolean basicReplay = args.length == 6 && args[0].equals("--basic-residual-replay");
		if (intrinsicReplay || privateReplay || basicReplay)
		{
			final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
			final Path stock = Path.of(".").toRealPath();
			require(stock.startsWith(root) && !stock.equals(root) && Boolean.getBoolean("phantom.academy.standalone")
				&& !Boolean.getBoolean("phantom.academy.live"), "owned stock for native trace replay");
			try
			{
				AcademyCampaign.loadCatalogueStock(stock, true);
				if (privateReplay)
				{
					final String suffix = "/GENERAL/OpenDoor/NONE/EXTERNAL_WORLD/EXCLUDED";
					final String prefix = AcademyInitialPrivateDispatch072.VERSION + "/";
					final var lock = replayObserved(root, args[2], args[3], prefix + "LOCKPICK" + suffix);
					require(lock.entrySet().stream().anyMatch(entry -> entry.getKey().endsWith(":TRIAL:DOOR_UNLOCK:SELECTED_TARGET")
						&& entry.getValue() == 1d), "the actual native door roll belongs to its lockpick scene");
					require(replayObserved(root, args[2], args[3], prefix + "INSTANCE_KEY" + suffix).isEmpty(),
						"the same handler and rank do not authorize a different private executor");
					System.out.println("ACADEMY_INITIAL_PRIVATE_OUTPUT_REPLAY_OK");
				}
				else if (basicReplay)
				{
					final String contract = AcademyInitialEffectOutcome072.Residual.POLE_SECONDARY.contract;
					final var outputs = replayObserved(root, args[2], args[3], contract);
					require(outputs.size() == 1 && outputs.entrySet().stream().anyMatch(entry ->
						entry.getKey().endsWith(":HIT:CP_LOSS:SECONDARY_ENEMY") && entry.getValue() == 381d),
						"the native sweep retains only the two attributed secondary writes");
					require(replayObserved(root, args[4], args[5], contract).isEmpty(),
						"a single-recipient primary hit cannot substitute for a secondary result");
					System.out.println("ACADEMY_INITIAL_BASIC_RESIDUAL_REPLAY_OK");
				}
				else
				{
					final var status = replayObserved(root, args[2], args[3], "null/AbnormalState/NONE/BUFF/PRIVATE_SCENE_REQUIRED");
					require(status.keySet().stream().anyMatch(key -> key.endsWith(":STATUS:STATUS_INSTALLED:EFFECT_SOURCE"))
						&& status.keySet().stream().anyMatch(key -> key.endsWith(":TRIAL:RESIST:EFFECT_SOURCE")),
						"existing native frames retain installed status and the actual trial");
					require(replayObserved(root, args[4], args[5], "null/EffectPoint/NONE/THREAT/CAST").isEmpty(),
						"an opening without the attributed threat write contributes no sample");
					System.out.println("ACADEMY_INITIAL_INTRINSIC_REPLAY_OK " + status.keySet());
				}
				StockCombatTrainingCapture.requireDatabaseFree();
			}
			finally { ThreadPool.shutdown(); }
			return;
		}
		if (args.length == 2 && args[0].equals("--lifecycle-order"))
		{
			final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
			final Path stock = Path.of(".").toRealPath();
			require(stock.startsWith(root) && !stock.equals(root) && Boolean.getBoolean("phantom.academy.standalone")
				&& !Boolean.getBoolean("phantom.academy.live"), "owned stock for native phase check");
			try
			{
				AcademyCampaign.loadCatalogueStock(stock, true);
				checkLifecycleOrder(88, 76, 5901);
				checkLifecycleOrder(90, 84, 6830);
				StockCombatTrainingCapture.requireDatabaseFree();
				System.out.println("ACADEMY_INITIAL_LIFECYCLE_ORDER_OK");
			}
			finally { ThreadPool.shutdown(); }
			return;
		}
		if (args.length == 2 && args[0].equals("--shared-law"))
		{
			final var run = AcademyFactorizedPlan.ownedRun(Path.of(args[1]));
			final var root = Files.createDirectory(run.resolve("shared-law-contract"));
			final String order = pin("exact physical order"), a = pin("first family"), b = pin("second family"), late = pin("late family");
			final var first = new AcademyInitialEvidence072.FrozenLaw(pin("first FIT"), "-");
			final var second = new AcademyInitialEvidence072.FrozenLaw(pin("second FIT"), "-");
			final var original = AcademyInitialEvidence072.authorizeSharedLaw(root, order, Stage.QUALIFICATION, Map.of(a, first, b, second));
			require(original.permits(a, first) && original.permits(b, second) && !original.permits(late, first)
				&& !original.permits(a, second) && original.equals(AcademyInitialEvidence072.sharedLaw(root, order, Stage.QUALIFICATION)),
				"only exact prior forecasts frozen together can share the native arm");
			try
			{
				AcademyInitialEvidence072.authorizeSharedLaw(root, order, Stage.QUALIFICATION, Map.of(a, first, b, second, late, first));
				throw new AssertionError("late qualification attachment");
			}
			catch (IOException refused)
			{
				require(original.equals(AcademyInitialEvidence072.sharedLaw(root, order, Stage.QUALIFICATION)),
					"a late family cannot alter the first authorization");
			}
			try
			{
				AcademyInitialEvidence072.sharedLaw(root, order, Stage.BLIND);
				throw new AssertionError("qualification read as blind");
			}
			catch (IOException refused)
			{
				require(refused.getMessage().contains("exact post-FIT physical order"), "sharing preserves the independent phase");
			}
			System.out.println("ACADEMY_INITIAL_SHARED_LAW_OK");
			return;
		}
		if (args.length == 1 && args[0].equals("--observed-law"))
		{
			final String trial = "0:GENERAL:SomeEffect:TRIAL:EFFECT_RESIST:TARGET";
			final String amount = "0:GENERAL:SomeEffect:START:AMOUNT:TARGET";
			final int size = AcademyInitialObservedLaw072.SAMPLE;
			final var balanced = java.util.stream.IntStream.range(0, size).mapToObj(i -> (double) (i % 2)).toList();
			final var values = java.util.Collections.nCopies(size, 10d);
			final var fit = AcademyInitialObservedLaw072.fit(Map.of(trial, balanced, amount, values));
			require(fit.size() == 2 && fit.stream().allMatch(estimate -> estimate.accepts(estimate.output().equals(trial) ? balanced : values)),
				"fixed independent phase sample reproduces both native output estimates");
			require(fit.stream().noneMatch(estimate -> estimate.accepts(java.util.Collections.nCopies(size, 0d)))
				&& AcademyInitialObservedLaw072.fit(Map.of(trial, balanced.subList(0, size - 1))).isEmpty(),
				"held-out change and undersized FIT stay open");
			final var damage = new AcademyInitialObservedLaw072.Domain(Set.of("PV", "GROUP"),
				Map.of("PV", Set.of("a", "b"), "GROUP", Set.of("b")), size, 2);
			final var resource = new AcademyInitialObservedLaw072.Domain(Set.of("SOLO"), Map.of("SOLO", Set.of("c")), size, 2);
			require(damage.canSample() && damage.unwitnessed(Set.of("a")).equals(Set.of("GROUP"))
				&& damage.unwitnessed(Set.of("b")).isEmpty() && resource.unwitnessed(Set.of("c")).isEmpty()
				&& resource.unwitnessed(Set.of("a", "b")).equals(Set.of("SOLO")),
				"each channel needs its applicable strata and can use a predeclared alternate witness");
			require(!new AcademyInitialObservedLaw072.Domain(damage.strata(), damage.witnesses(), size - 1, 2).canSample()
				&& !new AcademyInitialObservedLaw072.Domain(damage.strata(), damage.witnesses(), size, 1).canSample()
				&& !new AcademyInitialObservedLaw072.Domain(damage.strata(), Map.of("PV", Set.of("a", "b")), size, 2).canSample(),
				"capacity fails closed on missing draws, starting states, or conditions");
			require(damage.remainingCapacity(size - 2, Set.of("a"), List.of("b", "b")).canSample()
				&& !damage.remainingCapacity(size - 2, Set.of("a"), List.of("b")).canSample()
				&& !damage.remainingCapacity(size - 2, Set.of("a"), List.of("a", "a")).canSample()
				&& damage.remainingCapacity(size - 2, Set.of("a", "c"), List.of("c", "c")).unwitnessableConditions().equals(Set.of("GROUP")),
				"stop issuing only when the sealed phase cannot reach its sample, distinct states, or named conditions");
			final var reserved = new java.util.ArrayList<>(java.util.Collections.nCopies(size, "a"));
			reserved.addAll(List.of("b", "c"));
			final var domain = new AcademyInitialObservedLaw072.Domain(damage.strata(), damage.witnesses(), reserved.size(), 3);
			final var original = AcademyInitialObservedLaw072.order(reserved, java.util.function.Function.identity(), domain, false);
			final var priority = AcademyInitialObservedLaw072.order(reserved, java.util.function.Function.identity(), domain, true);
			require(original.orders().equals(reserved) && original.successfulPrefix() == size + 1
				&& priority.orders().getFirst().equals("b") && priority.successfulPrefix() == size
				&& priority.orders().stream().sorted().toList().equals(reserved),
				"schedule a rare witness first and preserve the complete predeclared phase");
			require(!AcademyInitialObservedLaw072.witnessesFirst(List.of("previousPlan"))
				&& AcademyInitialObservedLaw072.witnessesFirst(List.of(AcademyInitialObservedLaw072.AGENDA_FIELD + "\t"
					+ AcademyInitialObservedLaw072.WITNESSES_FIRST)), "only newly sealed plans use the new phase ordering");
			final var actorCast = Map.of("primitiveOwnerId", 1d, "primitiveSourceId", 1d, "primitiveTargetId", 2d);
			final var npcCast = Map.of("primitiveOwnerId", 1d, "primitiveSourceId", 3d, "primitiveTargetId", 1d);
			require(AcademyInitialObservedLaw072.effectRecipient("OWNER", actorCast).equals("EFFECT_SOURCE")
				&& AcademyInitialObservedLaw072.effectRecipient("SOURCE", npcCast).equals("EFFECT_SOURCE")
				&& AcademyInitialObservedLaw072.effectRecipient("OWNER", npcCast).equals("SELECTED_TARGET")
				&& AcademyInitialObservedLaw072.effectRecipient("TARGET", actorCast).equals("SELECTED_TARGET")
				&& AcademyInitialObservedLaw072.effectRecipient("SECONDARY_ALLY", npcCast).equals("SECONDARY_ALLY"),
				"attributed self recipient is the source, even when the viewpoint actor differs");
			System.out.println("ACADEMY_INITIAL_OBSERVED_LAW_OK");
			return;
		}
		if (args.length == 1 && args[0].equals("--stock-swing-outcome"))
		{
			final var mass = new AcademyInitialEffectOutcome072.Mass(new java.util.TreeMap<>(Map.of(0, .25, 2, .5, 5, .25)));
			require(mass.cdf(-1, false) == 0 && mass.cdf(0, false) == .25 && mass.cdf(4, false) == .75 && mass.cdf(5, false) == 1,
				"stock CDF keeps a true zero and the exact single-strike gaps");
			require(mass.cdf(0, true) == .0625 && mass.cdf(2, true) == .3125 && mass.cdf(4, true) == .5625
				&& mass.cdf(6, true) == .6875 && mass.cdf(7, true) == .9375 && mass.cdf(10, true) == 1,
				"sum of two parts preserves the probability mass of all independent rolls");
			System.out.println("ACADEMY_INITIAL_STOCK_SWING_OUTCOME_OK");
			return;
		}
		require(args.length == 1, "<owned run>");
		final var run = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final var root = Files.createDirectory(run.resolve("initial-evidence-contract"));
		final String fixture = pin("fixture");
		final String first = pin("first plan");
		final String revised = pin("revised plan");
		final String engine = pin("engine");
		final String stock = pin("stock");
		final String geo = pin("geo");
		final String environment = String.join("\t", engine, stock, geo);
		final String trainer = pin("trainer");
		final String index = pin("index");
		final String scope = AcademyInitialEvidence072.fitScope(index, environment, trainer);
		require(!scope.equals(AcademyInitialEvidence072.fitScope(index, environment, pin("other trainer")))
			&& !scope.equals(AcademyInitialEvidence072.fitScope(index, environment + "changed", trainer)),
			"changed executor and inputs cannot reuse mechanical FIT evidence");
		require(AcademyInitialEvidence072.fitScope(List.of(), first).equals(first), "legacy FIT remains plan scoped");
		require(AcademyInitialEvidence072.fitScope(List.of("index\t" + index, "environment\t" + environment,
			"compiler\t" + trainer, "fitEvidenceScope\t" + scope), revised).equals(scope), "replan keeps the exact FIT evidence scope");
		final String rankSource = pin("qualified prepared ranks");
		final String prepared = AcademyInitialEvidence072.fitScope(index, environment, trainer, rankSource);
		require(!prepared.equals(scope) && !prepared.equals(AcademyInitialEvidence072.fitScope(index, environment, trainer, pin("other ranks")))
			&& AcademyInitialEvidence072.fitScope(List.of("index\t" + index, "environment\t" + environment,
				"compiler\t" + trainer, "preparedRankSource\t" + rankSource, "fitEvidenceScope\t" + prepared), revised).equals(prepared),
			"prepared ranks cannot replay unconditioned FIT observations or another acquisition proof");

		AcademyInitialEvidence072.issue(root, fixture, Stage.FIT, first, scope);
		final var issued = AcademyInitialEvidence072.issued(root);
		AcademyInitialEvidence072.issue(root, fixture, Stage.FIT, revised, scope);
		try
		{
			AcademyInitialEvidence072.issue(root, fixture, Stage.BLIND, revised, revised);
			throw new AssertionError("issued FIT fixture crossed into BLIND");
		}
		catch (IOException refused)
		{
			require(refused.getMessage().contains("original independent phase"), "phase conflict is the cause of refusal");
		}
		require(issued.equals(AcademyInitialEvidence072.issued(root)) && issued.get(fixture).plan().equals(first),
			"the first claim remains intact across retries and refused phase changes");
		final var namedRefusal = new AcademyCampaign.Result("UNSUPPORTED_EXACT_STATUS_NOT_APPLIED", List.of(), 0, 0, 0);
		final var marker = Map.of(AcademyInitialEvidence072.STATUS_PREPARATION_REFUSAL, 1d);
		final var tracedRefusal = new AcademyCampaign.Result(namedRefusal.outcome(), List.of(), 0, 0, 0, marker);
		final var observed = new AcademyCampaign.Result("WIN", List.of(), 1, 0, 0, marker);
		require(AcademyInitialEvidence072.mayUseAdmissionReserve(tracedRefusal)
			&& !AcademyInitialEvidence072.mayUseAdmissionReserve(namedRefusal)
			&& !AcademyInitialEvidence072.mayUseAdmissionReserve(observed), "only the native pre-action preparation boundary releases a reserve");
		require(AcademyInitialEvidence072.permitsPreparationReserve("setup/o/loadout=ordinary")
			&& !AcademyInitialEvidence072.permitsPreparationReserve("setup/o/status=CHAIN")
			&& !AcademyInitialEvidence072.permitsPreparationReserve("setup/o/statusProvider=ACQUIRED")
			&& !AcademyInitialEvidence072.permitsPreparationReserve("dispatch/o/ACTION/SELF/true/true/false"),
			"status and dispatch claims cannot substitute a failed preparation witness");
		final var eventRefusal = new AcademyCampaign.Result("UNSUPPORTED_EVENT_BEFORE_TRIGGER", List.of(), 0, 0, 0,
			Map.of(AcademyInitialEvidence072.EVENT_NOT_REACHED, 1d));
		final var reached = new AcademyCampaign.Result("UNSUPPORTED_EVENT_AFTER_TRIGGER", List.of(), 0, 0, 0,
			Map.of(AcademyInitialEvidence072.EVENT_NOT_REACHED, 1d),
			new AcademyCampaign.Opening("", "f".repeat(64), 6427, -1, false, false));
		require(AcademyInitialEvidence072.mayUseEventReserve(eventRefusal)
			&& !AcademyInitialEvidence072.mayUseAdmissionReserve(eventRefusal)
			&& !AcademyInitialEvidence072.mayUseEventReserve(tracedRefusal)
			&& !AcademyInitialEvidence072.mayUseEventReserve(namedRefusal)
			&& !AcademyInitialEvidence072.mayUseEventReserve(reached), "only an unstarted native event releases its own reserve");
		checkSharedRoll();
		checkResistedDispatch();
		checkContinuationWork();
		checkPhaseExchange(false);
		checkPhaseExchange(true);
		checkReservationReuse();
		checkReceiptExecutors();
		System.out.println("ACADEMY_INITIAL_EVIDENCE_OK");
	}

	private static Map<String, Double> replayObserved(Path root, String opaqueId, String sha, String contract) throws IOException
	{
		require(opaqueId.matches("[a-f0-9]{64}") && sha.matches("[a-f0-9]{64}"), "exact native observation reference");
		final Path file = AcademyCampaign.plain(root.resolve("initial-fit-observations").resolve(opaqueId + ".tsv"));
		require(Files.size(file) <= AcademyCampaign.RESULT_LIMIT + 256 && AcademyDiscoveryPlan072.digest(file).equals(sha),
			"unchanged recorded native observation");
		final String sealed = CombatTrainingCourseLedger.checked(Files.readString(file));
		final String[] fields = sealed.split("\n", 4);
		require(fields.length == 4 && fields[0].startsWith("projection\t") && fields[1].matches("[a-f0-9]{64}"),
			"native observation envelope");
		final var job = AcademyCampaignPlan.Job.decode(fields[2]);
		final var result = AcademyCampaignWorker.decode(sealed.substring(fields[0].length() + 1), fields[1], job);
		final var objective = AcademyObjectivePlan.decode(job.objectiveId());
		require(result.outcome().equals("MEASURED"), "exact native opening");
		final var nativeOutcome = AcademyInitialEventLaw072.nativeOutcome(contract);
		if (nativeOutcome != null) { return nativeOutcome.measure(objective, job.recipe(), result); }
		final var slots = AcademyInitialObservedLaw072.slots(contract, objective);
		require(slots.size() == 1, "exact native callback");
		return AcademyInitialObservedLaw072.measure(slots, objective, job.recipe(), result, AcademyInitialObservedLaw072.privateBoundary(contract));
	}

	private static void checkLifecycleOrder(int profession, int level, int skillId) throws Exception
	{
		final var rank = AcademyMechanisticModel.rank(skillId, 1);
		require(rank != null, "exact stock lifecycle rank");
		final String contract = AcademyInitialComposition072.lifecycleOrder(rank, AcademyMechanics.bindings(rank));
		require(contract.startsWith(AcademyInitialComposition072.LIFECYCLE_ORDER + "/CAST_START="), "stock scope program for this rank");
		final String general = java.util.Arrays.stream(contract.split("/")).filter(part -> part.startsWith("APPLY_GENERAL="))
			.findFirst().orElseThrow().substring("APPLY_GENERAL=".length());
		final var expected = java.util.Arrays.stream(general.split(">"))
			.filter(step -> step.contains(":GENERAL:") && step.endsWith(":ATTACH"))
			.toList();
		require(expected.size() >= 2, "multi-effect order rather than a singleton comparison");
		StockCombatTrainingCapture.auditBook058(profession, level, actor ->
		{
			final var admitted = new BuffInfo(actor, actor, rank);
			final var skipped = new BuffInfo(actor, actor, rank);
			PlayerNativeWork.run(actor, AcademyInitialComposition072.LIFECYCLE_ORDER, () ->
			{
				rank.applyEffectScope(EffectScope.GENERAL, admitted, false, true);
				rank.applyEffectScope(EffectScope.GENERAL, skipped, false, false);
			});
			final var actual = admitted.getEffects().stream().map(effect -> AcademyMechanics.ordinalOf(rank, EffectScope.GENERAL, effect)
				+ ":GENERAL:" + effect.getClass().getSimpleName() + ":ATTACH").toList();
			require(expected.equals(actual) && skipped.getEffects().isEmpty(), "observed order is conditional on native scope admission");
			System.out.println("ACADEMY_SCOPE_ORDER rank=" + skillId + ":1 actual=" + actual);
			return null;
		});
	}

	private static void checkReservationReuse() throws IOException
	{
		final var unit = new Unit(Work.APPLICABILITY, "two requisite conditions", 2, 1);
		final var both = coverageProbe("new-job", Stage.QUALIFICATION, "first", "second");
		final var first = coverageProbe("shared-first", Stage.QUALIFICATION, "first");
		final var second = coverageProbe("shared-second", Stage.QUALIFICATION, "second");
		final var candidates = List.of(both, first, second);
		for (var probe : candidates) { unit.include(probe, false); }
		final var chosen = new HashMap<String, Probe>();
		final var shared = Set.of(first, second);
		AcademyInitialCurriculum072.fillReservations(unit, shared::contains, probe -> false, candidates, chosen);
		require(Set.copyOf(chosen.values()).equals(shared),
			"two independent named strata reuse existing physical jobs and keep the distinct witness minimum");
	}

	private static void checkPolicyFitScope() throws IOException
	{
		final String fit = PhantomCombatScenarioGenerator.digest("exact FIT native inputs");
		final String first = PhantomCombatScenarioGenerator.digest("first reservation");
		final String replanned = PhantomCombatScenarioGenerator.digest("next reservation");
		final String runtime = AcademyInitialEvidence072.policyFitRuntimeProfile();
		final String scope = AcademyInitialEvidence072.policyFitScope(fit, runtime);
		final String screen = "policyFrameScreen\t" + AcademyInitialCurriculum072.POLICY_FRAME_SCREEN + "\tBEFORE_NATIVE_OPENING_NO_NATIVE_CREDIT";
		final var manifest = List.of(screen, "policyFitRuntimeProfile\t" + runtime, "policyFitEvidenceScope\t" + scope);
		require(AcademyInitialEvidence072.policyFitScope(manifest, first, fit).equals(scope)
			&& AcademyInitialEvidence072.policyFitScope(manifest, replanned, fit).equals(scope),
			"unchanged native FIT inputs survive a replan");
		require(AcademyInitialEvidence072.policyFitScope(List.of(), first, fit).equals(first), "legacy FIT remains plan scoped");
		final String changedRuntime = PhantomCombatScenarioGenerator.digest("different runtime");
		try
		{
			AcademyInitialEvidence072.policyFitScope(List.of(screen, "policyFitRuntimeProfile\t" + changedRuntime,
				"policyFitEvidenceScope\t" + scope), replanned, fit);
			throw new AssertionError("different runtime accepted the prior FIT scope");
		}
		catch (IOException expected)
		{
			require(expected.getMessage().contains("exact accepted inputs, native runtime and trainer"), "changed FIT runtime refused");
		}
		System.out.println("ACADEMY_INITIAL_POLICY_FIT_SCOPE_OK");
	}

	private static void checkReceiptExecutors() throws IOException
	{
		final var team = List.of(new AcademyScenarioSpec.Actor(76, "ordinary"));
		final var npcs = List.of(new AcademyScenarioSpec.Npc(20001, 76));
		final var ordinary = new AcademyScenarioSpec(team, List.of(), npcs, "ordinary", List.of());
		final var first = new AcademyScenarioSpec(team, List.of(), npcs, "ordinary", List.of(), new AcademyScenarioSpec.NpcCast(0, 0, 4999, 1));
		final var second = new AcademyScenarioSpec(team, List.of(), npcs, "ordinary", List.of(), new AcademyScenarioSpec.NpcCast(0, 0, 4999, 2));
		final String actor = AcademyInitialCurriculum072.receiptExecutor(ordinary, AcademyInitialComposition072.ordinaryScene(ordinary));
		final String npc = AcademyInitialCurriculum072.receiptExecutor(first, AcademyInitialComposition072.ordinaryScene(first));
		require(!actor.equals(npc) && npc.equals(AcademyInitialCurriculum072.receiptExecutor(second, AcademyInitialComposition072.ordinaryScene(second))),
			"the independent execution family separates an explicit NPC settlement from a player cast across rank inputs");
	}

	private static void checkPhaseExchange(boolean lockReplacement) throws IOException
	{
		final var target = new Unit(Work.MECHANICAL_LAW, "target", 24, 1);
		final var other = new Unit(Work.MECHANICAL_LAW, "shared", 24, 1);
		target.include(coverageProbe("moving", Stage.FIT, "rare"), false);
		other.include(coverageProbe("moving", Stage.FIT, "anchor"), false);
		target.include(coverageProbe("keep-fit", Stage.FIT, "rare"), false);
		target.include(coverageProbe("keep-qualification", Stage.QUALIFICATION, "common"), false);
		target.include(coverageProbe("keep-fit-common", Stage.FIT, "common"), false);
		target.include(coverageProbe("held", Stage.BLIND, "rare", "common"), false);
		other.include(coverageProbe("held", Stage.BLIND, "anchor"), false);
		other.include(coverageProbe("replacement", Stage.QUALIFICATION, "anchor"), false);
		final var fixed = new java.util.HashSet<>(Set.of("keep-fit", "keep-fit-common", "keep-qualification", "held"));
		if (lockReplacement) { fixed.add("replacement"); }
		final var phases = new HashMap<String, Stage>();
		final var repaired = AcademyInitialCurriculum072.repairCoverage(List.of(target, other), fixed, phases);
		require(repaired.before() == 1 && repaired.afterSingleMoves() == 1
			&& other.count(Stage.FIT, "anchor") == 1 && other.count(Stage.QUALIFICATION, "anchor") == 1
			&& target.count(Stage.BLIND, "rare") == 1, "phase repair retains the shared witness and the locked holdout");
		require(lockReplacement ? repaired.residual().size() == 1 && repaired.exchanges() == 0 && phases.isEmpty()
			: repaired.residual().isEmpty() && repaired.exchanges() == 1
				&& phases.equals(Map.of("moving", Stage.QUALIFICATION, "replacement", Stage.FIT)),
			"an exact replacement completes the sparse phase only when both fixtures may move");
	}

	private static Probe coverageProbe(String fixture, Stage stage, String... strata)
	{
		return new Probe(fixture, fixture, stage, Execution.PRIMITIVE, List.of(strata));
	}

	private static void checkContinuationWork() throws IOException
	{
		final var driver = AcademyObjectivePlan.decode("n-1_90_84_84_6825_1_6825_1_22_sword@t61^" + pin("retained driver"));
		final var component = AcademyObjectivePlan.decode(driver.id() + "~" + pin("retained component"));
		final var discovery = AcademyInitialContinuations072.demand(driver, history("FIT", 8, 0));
		final var qualification = AcademyInitialContinuations072.demand(component, history("QUALIFICATION", 6, 4));
		final var blind = AcademyInitialContinuations072.demand(component, history("BLIND_EFFECT", 10, 8));
		final var exhausted = AcademyInitialContinuations072.demand(component, history("FIT", 47, 7));
		final int sample = AcademyAdaptivePlanner.eligibleJobsPerStage(AcademyKnowledge.Product.EFFECT);
		final int limit = AcademyAdaptivePlanner.discoveryAttemptLimit();
		require(discovery.successfulJobs() == 1 && discovery.cappedJobsToTerminal() == limit - 8
			&& qualification.successfulJobs() == 2 * sample - 4 && qualification.cappedJobsToTerminal() == 2 * limit - 6
			&& blind.successfulJobs() == sample - 8 && blind.cappedJobsToTerminal() == limit - 10
			&& !exhausted.currentMinimumReachable() && exhausted.successfulJobs() == 0 && exhausted.cappedJobsToTerminal() == 1,
			"phase-specific residual work never restarts completed phases or prices impossible success");
	}

	private static AcademyContinuation.State history(String phase, int attempts, int observations)
	{
		final String feature = AcademyContinuation.field("retained test feature");
		final String header = String.join("\t", phase, "", feature, "", "", "0x0.0p0", Integer.toString(attempts), "0", "0", "0", "", "false");
		return new AcademyContinuation.State("-", pin("history binding"), header + "\n"
			+ ("sample\t" + feature + "\t0x0.0p0\n").repeat(observations), "-");
	}

	private static void checkSharedRoll() throws IOException
	{
		final var objective = AcademyObjectivePlan.decode("n-1_90_84_84_6825_1_6825_1_22_sword@t61^" + pin("roll fixture"));
		final String relation = "K@6825:1@90:84@1:0:0:0:0:0:" + pin("frame") + "@NPC:20432:84:0:0:0:0:0:0";
		final var opening = new AcademyCampaign.Opening(relation, pin("state"), 6825, -1, false, false);
		final var metrics = Map.of(AcademyInitialRoll072.PROBABILITY, .65, "primitiveOwnerId", 1d, "primitiveSourceId", 1d,
			"primitiveTargetId", 2d, "primitiveOwnerEpoch", 3d, "primitiveInstanceId", 4d);
		final var first = new Atom(1, 3, 1, 2, 4, 6825, 1, 0, "GENERAL", "Slow", "TRIAL", "RESIST", 0, 0);
		final var second = new Atom(1, 3, 1, 2, 4, 6825, 1, 1, "GENERAL", "Weakness", "TRIAL", "RESIST", 0, 0);
		final var contradictory = new Atom(1, 3, 1, 2, 4, 6825, 1, 1, "GENERAL", "Weakness", "TRIAL", "RESIST", 0, 1);
		final var result = new AcademyCampaign.Result("MEASURED", List.of(), 1, 1, 1, metrics, opening, List.of(first, second));
		final var duplicate = new AcademyCampaign.Result("MEASURED", List.of(), 1, 1, 1, metrics, opening, List.of(first, first));
		final var conflict = new AcademyCampaign.Result("MEASURED", List.of(), 1, 1, 1, metrics, opening, List.of(first, contradictory));
		final String contract = AcademyInitialRoll072.VERSION + "/t/MAGIC/MEN";
		require(new AcademyInitialRoll072.Draw(.65, true).equals(AcademyInitialRoll072.read(objective, result, contract))
			&& AcademyInitialRoll072.read(objective, duplicate, contract) == null && AcademyInitialRoll072.read(objective, conflict, contract) == null
			&& AcademyInitialRoll072.read(objective, result, AcademyInitialRoll072.INSTANT_VERSION + "/t") == null,
			"multiple callbacks of the same roll are one observation; duplicate or conflicting traces cannot calibrate it");
		final var balanced = java.util.stream.IntStream.range(0, AcademyInitialRoll072.PANEL)
			.mapToObj(i -> new AcademyInitialRoll072.Draw(.5, i % 2 == 0)).toList();
		require(AcademyInitialRoll072.PANEL == 72
			&& AcademyBasicCalibration072.balancedRollPower(AcademyInitialRoll072.PANEL) >= AcademyInitialRoll072.PLANNED_BALANCED_POWER
			&& AcademyBasicCalibration072.independentRollGate(balanced) == AcademyBasicCalibration072.Gate.MATCHED_RESERVED_SAMPLE
			&& AcademyBasicCalibration072.independentRollGate(balanced.subList(0, 24)) != AcademyBasicCalibration072.Gate.MATCHED_RESERVED_SAMPLE,
			"the panel remains attainable near a balanced roll without weakening the gate");
	}

	private static void checkResistedDispatch() throws IOException
	{
		final var route = AcademyInitialPrivateDispatch072.Route.STOCK_SPOIL;
		final var resisted = new Atom(1, 3, 1, 2, 4, 254, 1, 0, "GENERAL", "Spoil", "TRIAL", "INSTANT_RESIST", 0, 1);
		final var refusal = new Atom(1, 3, 1, 2, 4, 254, 1, 0, "GENERAL", "Spoil", "ADMISSION", "EFFECT_RESIST", 0, 1);
		require(route.witnesses(resisted) && !route.witnesses(refusal), "a completed resist roll witnesses dispatch but preliminary refusal does not");
	}

	private static String pin(String value) { return PhantomCombatScenarioGenerator.digest(value); }

	private AcademyInitialEvidence072Checks() { }
}
