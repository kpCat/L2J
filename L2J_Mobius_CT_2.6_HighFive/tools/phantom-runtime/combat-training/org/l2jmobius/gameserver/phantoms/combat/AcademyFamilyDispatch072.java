package org.l2jmobius.gameserver.phantoms.combat;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.digest;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.require;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.TreeMap;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions.RolePolicy;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Spend at most one unused FIT recovery arm per independently successful role. No course receipts. */
final class AcademyFamilyDispatch072
{
	private static final String NONE = "NO_COURSE_CREDIT";
	private static final int LIMIT = 4096;

	public static void main(String[] args) throws Exception
	{
		DatabaseFactory.disableForProcess();
		require(args.length == 2 && args[0].equals("--deliver") && Boolean.getBoolean("phantom.academy.standalone")
			&& !Boolean.getBoolean("phantom.academy.live"), "selected offline programme only");
		final Path worker = AcademyCampaign.owned(Path.of(args[1]));
		final var execution = AcademyProgram070.releaseExecution(worker, true);
		require(execution != null && execution.family() != null, "approved family execution required");
		execution.requireSelectedTrainer();
		final String selection = PhantomCombatScenarioGenerator.digest(execution.history().selection().encode());
		final String[] schedule = execution.family().split("\t", -1);
		require(schedule.length == 13 && schedule[0].equals("ACADEMY_RELEASE_FAMILY_EXECUTION/2"), "successor family execution");
		final Path program = AcademyProgram070.programme(worker);
		final Path owner = AcademyFactorizedPlan.ownedRun(worker.getParent().getParent().resolve(AcademyFactorizedPlan.TASK).resolve(schedule[7]));
		final Path game = AcademyCampaign.plain(Path.of("."));
		final Path geo = AcademyCampaign.plain(owner.resolve("geo"));
		require(game.equals(owner.resolve("game")) && schedule[5].equals(AcademyKnowledge.enginePin()), "frozen family game and engine");
		final Path evaluator = AcademyProgram070.pinnedTrainer(execution.versions(), schedule[6]);
		final Path terminal = program.resolve("family-terminal-" + selection + ".tsv");
		final String terminalPin = pin(terminal);
		boundary(program, selection, schedule[1]);
		final var book = AcademyReleaseAdmission.familyOutcomes(worker, program, selection, execution.family());
		final String outcomes = pin(program.resolve("family-outcomes-" + selection + ".tsv"));
		final String identity = String.join("\t", selection, terminalPin, outcomes, AcademyCampaign.trainerPin());
		try (var channel = AcademyReleaseLineage.lockChannel(owner, "initial-fit.lock"); var lease = AcademyReleaseLineage.exclusive(channel))
		{
			require(terminalPin.equals(pin(terminal)), "unchanged terminal during family lease acquisition");
			boundary(program, selection, schedule[1]);
			final String runtime = String.join("\t", AcademyKnowledge.enginePin(), AcademyKnowledge.stockPin(game, true),
				AcademyOrdinaryGeometry.fingerprint(geo));
			require(book.acceptsRuntime(runtime, schedule[6]), "frozen environment and policy runtime");
			final Path done = program.resolve("family-use-" + selection + ".tsv");
			boolean warm = false;
			int charged = 0, applied = 0, fallback = 0, unknown = 0;
			final var rows = new StringBuilder();
			for (var assignment : new TreeMap<>(book.applications()).entrySet())
			{
				final String unit = assignment.getKey(), id = assignment.getValue();
				final RolePolicy role = book.policy(unit);
				require(role != RolePolicy.STOCK && unit.matches("[a-f0-9]{64}"), "qualified isolated role only");
				final String key = String.join("\t", identity, unit, role.name(), AcademyObjectivePlan.decode(id).fixturePin());
				final var slot = new Slot(program, key);
				String state = slot.recover();
				if (state == null)
				{
					require(Files.notExists(done, NOFOLLOW_LINKS), "an already closed delivery cannot be reissued");
					if (!allowed(program, owner)) { return; }
					if (!warm)
					{
						System.setProperty("phantom.academy.root", owner.toString());
						AcademyActors.bootstrap(game, geo);
						warm = true;
					}
					boundary(program, selection, schedule[1]);
					if (!allowed(program, owner)) { return; }
					slot.claim();
					final var use = book.practice(id, game, geo, evaluator);
					final var result = use.result();
					final boolean accepted = use.role() == role && use.refusal().isEmpty() && !result.actions().isEmpty();
					final String reason = !use.refusal().isEmpty() ? use.refusal()
						: use.role() != role ? "STOCK_GUARD" : !accepted ? "NO_ACTION" : "-";
					state = slot.finish(accepted, reason, result);
				}
				charged++;
				if (state.equals("APPLIED")) { applied++; }
				else if (state.equals("UNKNOWN")) { unknown++; }
				else { fallback++; }
				rows.append(unit).append('\t').append(state).append('\t').append(slot.proof()).append('\n');
			}
			boundary(program, selection, schedule[1]);
			StockCombatTrainingCapture.requireDatabaseFree();
			final String summary = String.join("\t", "ACADEMY_FAMILY_USE/1", identity, Integer.toString(charged),
				Integer.toString(applied), Integer.toString(fallback), Integer.toString(unknown), NONE) + "\n" + rows;
			AcademyCourseStorage.seal(done, CombatTrainingCourseLedger.seal(summary), LIMIT);
			System.out.printf("ACADEMY_FAMILY_USE reserved=%d applied=%d fallback=%d unknown=%d credit=NONE%n",
				charged, applied, fallback, unknown);
		}
		finally { ThreadPool.shutdown(); }
	}

	private static String pin(Path path) throws IOException { return digest(AcademyCampaign.plain(path)); }

	private static boolean allowed(Path program, Path owner) throws IOException
	{
		if (Files.exists(program.resolve("STOP.flag"), NOFOLLOW_LINKS)) { return false; }
		final String reason = AcademyFamilyOutcome072.pauseReason(owner);
		if (reason.isEmpty()) { return true; }
		System.out.println("ACADEMY_FAMILY_USE_PAUSED " + reason);
		return false;
	}

	private static void boundary(Path program, String selection, String index) throws IOException
	{
		AcademyProgram070.requireReadyRelease(program);
		require(pin(program.resolve("executor-selection.tsv")).equals(selection) && pin(program.resolve("index.tsv")).equals(index),
			"delivery precedes the first exact segment of this selection");
	}

	/** A crash after the durable claim consumes that slot. Missing outcome is neither success nor permission to repeat. */
	static final class Slot
	{
		private final String key;
		private final Path claim;
		private final Path result;

		Slot(Path directory, String key)
		{
			this.key = key;
			final String prefix = "role-" + PhantomCombatScenarioGenerator.digest(key);
			claim = directory.resolve(prefix + ".claim");
			result = directory.resolve(prefix + ".tsv");
		}

		private String reservation() { return CombatTrainingCourseLedger.seal("ACADEMY_FAMILY_USE_CLAIM/1\t" + key + "\t" + NONE + "\n"); }

		void claim() throws IOException
		{
			require(Files.notExists(result, NOFOLLOW_LINKS) && Files.notExists(claim, NOFOLLOW_LINKS), "one FIT application per approved role");
			AcademyCourseStorage.atomicWrite(claim, reservation(), LIMIT, false);
		}

		String recover() throws IOException
		{
			if (Files.notExists(claim, NOFOLLOW_LINKS))
			{
				require(Files.notExists(result, NOFOLLOW_LINKS), "no unclaimed dispatch");
				return null;
			}
			require(read(AcademyCampaign.plain(claim), LIMIT).equals(reservation()), "exact application reservation");
			if (Files.notExists(result, NOFOLLOW_LINKS)) { return "UNKNOWN"; }
			final String header = "ACADEMY_FAMILY_USE_RESULT/1\t" + key + "\t" + pin(claim) + "\t";
			final String text = CombatTrainingCourseLedger.checked(read(AcademyCampaign.plain(result), LIMIT));
			require(text.startsWith(header), "dispatch binds the same release, input, decision and reservation");
			final String[] fields = text.substring(header.length()).split("\t", -1);
			require(fields.length == 7 && fields[6].equals(NONE + "\n") && fields[1].matches("[A-Z0-9_]+|-")
				&& fields[2].matches("[^\\t\\r\\n]{1,512}") && fields[3].matches("[0-9]+") && fields[4].matches("[0-9]+")
				&& fields[5].matches("[0-9]+"), "bounded native application result");
			require(fields[0].equals("FALLBACK") && !fields[1].equals("-") || fields[0].equals("APPLIED") && fields[1].equals("-")
				&& AcademyAdaptivePlanner.eligibleOutcome(fields[2]) && Long.parseLong(fields[3]) > 0
				&& Long.parseLong(fields[4]) > 0 && Long.parseLong(fields[5]) > 0, "native dispatch recorded for the frozen variant");
			return fields[0];
		}

		String finish(boolean applied, String reason, AcademyCampaign.Result observation) throws IOException
		{
			final String body = String.join("\t", "ACADEMY_FAMILY_USE_RESULT/1", key, pin(claim), applied ? "APPLIED" : "FALLBACK",
				reason, observation.outcome(), Integer.toString(observation.actions().size()),
				Long.toString(observation.metrics().getOrDefault("leftDispatches", 0d).longValue()),
				Long.toString(observation.metrics().getOrDefault("initialPolicyCandidateDispatches", 0d).longValue()), NONE) + "\n";
			AcademyCourseStorage.atomicWrite(result, CombatTrainingCourseLedger.seal(body), LIMIT, false);
			return recover();
		}

		String proof() throws IOException { return pin(Files.notExists(result, NOFOLLOW_LINKS) ? claim : result); }
	}

	private AcademyFamilyDispatch072() { }
}
