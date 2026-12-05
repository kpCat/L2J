package org.l2jmobius.gameserver.phantoms.combat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;

import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalCombat.Action;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalCombat.Effect;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalCombat.Kind;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalCombat.Scene;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalCombat.Source;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScalarTraining.Fixture;

/** Admission of a SIM preference is independent of the damage forecast. */
public final class PhantomMatchedOpening049Checks
{
	public record ProbePin(String sha, String stock) { }

	/** Reuses exact v041 model trials and the committed targeted journal used to obtain the earlier real preference. */
	public static ProbePin prove(Path root, Path stock, Path legacy, String oldSha, String stockPin, int plan, int recipe,
		Fixture fixture, List<Integer> alternatives, int nativeOpening) throws Exception
	{
		final var inherited = PhantomSimTactics.MatchedSnapshot.open(legacy, oldSha, stockPin);
		final var id = new CombatTrainingAdaptive.FixtureId(plan, recipe, fixture.fingerprint());
		final var candidate = new CombatTrainingAdaptive.Candidate(id, fixture);
		final Path corpus = Files.createDirectory(root.resolve("p" + plan + "-r" + recipe));
		final var job = CombatTrainingAdaptive.open(corpus, stock, inherited.legacyCutoff(), 256, 256L * 1024 * 1024,
			Clock.systemUTC(), true, () -> List.of(candidate), _ -> candidate);
		try (var workers = new PhantomCombatTrainingWorkers(4))
		{
			job.run(workers, () -> 4, _ -> null, () -> {});
		}
		final Path directory = Files.createDirectory(corpus.resolve("export"));
		final var exported = job.publish(directory, stockPin, inherited.input(), inherited.artifact(), 64L * 1024);
		final String sha = (String) exported.get("sha256");
		final var snapshot = PhantomSimTactics.MatchedSnapshot.open(directory.resolve(sha + ".matched-sim"), sha, stockPin);
		for (var row : snapshot.rows())
		{
			if (row.bands().hp() != 1 || row.bands().mp() != 1 || !alternatives.contains(row.actions().get(row.preferred()).id())) { continue; }
			final var nativeAction = row.actions().stream().filter(action -> action.id() == nativeOpening).findFirst().orElse(null);
			if (nativeAction != null && snapshot.prefer(row.scene(), row.bands(), row.actions(), nativeAction, java.time.Instant.now()).isPresent())
			{
				final Path export = root.resolve("combat-training/export");
				Files.createDirectories(export);
				Files.copy(directory.resolve(sha + ".matched-sim"), export.resolve(sha + ".matched-sim"));
				return new ProbePin(sha, stockPin);
			}
		}
		return null;
	}

	public static boolean closeOpening(double hp, double maximumHp, double mp, double maximumMp, double enemyHp, Action stock, Action other)
	{
		final var scene = new Scene(hp, maximumHp, 0, mp, maximumMp, 0, 0, enemyHp, enemyHp, 0, false, false, List.of());
		return PhantomTacticalDecision.matchedOpening(scene, PhantomTacticalCombat.threat(scene), stock, List.of(stock, other), other.id()) == other;
	}

	public static void main(String[] args)
	{
		final var scene = new Scene(600, 600, 0, 200, 200, 0, 0, 400, 400, 0, false, false, List.of());
		final var threat = PhantomTacticalCombat.threat(scene);
		final var stock = damage(3, 120, true);
		final var basic = damage(0, 114, true);
		check(PhantomTacticalDecision.matchedOpening(scene, threat, stock, List.of(stock, basic), 0) == basic,
			"exact qualified ordinary attack can replace a close legal skill");
		final var weaker = damage(0, 60, true);
		check(PhantomTacticalDecision.matchedOpening(scene, threat, stock, List.of(stock, weaker), 0) == null,
			"049 retains its utility fence");
		check(PhantomTacticalDecision.survivesPaidOpening(scene, threat, weaker, 1),
			"a weaker direct action can still be safe for qualified 053 advice");
		final var threatened = new Scene(600, 600, 0, 200, 200, 0, 0, 400, 400, 0, false, false,
			List.of(new Source(180, 0, true, true, false, true, 0, 1, false)));
		check(!PhantomTacticalDecision.survivesPaidOpening(threatened, PhantomTacticalCombat.threat(threatened), weaker, 4),
			"053 must cover the real native action time even when the shorter tactical estimate is safe");
		check(PhantomTacticalDecision.matchedOpening(scene, threat, stock, List.of(stock, damage(0, 114, false)), 0) == null,
			"SIM cannot authorize a native action on reuse");
		final var heal = new Action(-2, -2, true, true, 0.5, 1, 0, 0, 0, 0, 0, false,
			List.of(new Effect(Kind.HEAL, 100, 0, 1)));
		check(PhantomTacticalDecision.matchedOpening(scene, threat, heal, List.of(heal, basic), 0) == null,
			"SIM cannot replace the native defensive choice");
		System.out.println("049 matched opening legal action and utility gap: PASS");
	}

	private static Action damage(int id, int amount, boolean ready)
	{
		return new Action(id, id, ready, true, 0.5, 1, 0, 0, 0, 0, 0, false,
			List.of(new Effect(Kind.PHYSICAL, amount, 0, 1)));
	}

	private static void check(boolean value, String message)
	{
		if (!value) { throw new AssertionError(message); }
	}
}
