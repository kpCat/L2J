package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.l2jmobius.gameserver.phantoms.combat.AcademyShadowModel072.Pair;
import org.l2jmobius.gameserver.phantoms.combat.AcademyShadowModel072.Score;

/** Run offline against the actual destination API and audited fixture, without a world or database. */
public final class AcademyShadowChecks072
{
	public static void main(String[] args) throws IOException
	{
		final Path root = Path.of(args[0]).toRealPath();
		final var model = AcademyShadowModel072.read(root);
		final String body = Files.readString(root.resolve(AcademyShadowModel072.GENERATION + ".academy"));
		try
		{
			new AcademyShadowModel072(body.replace("\t0.9\t", "\t1.1\t"));
			throw new AssertionError("Modified snapshot accepted");
		}
		catch (IOException expected) { /* altered factor */ }
		final String key = "K@0:0@0:1@1298:0:0:0:24:3:bdca3682d51b2c0919e1bbd2e9bdb96bce9208ab6a7bc87a07a9fb15b938db5b@NPC:2502:1:287:256:3:3:0:0";
		if (model.factor != .9 || !model.candidate(0, 1, 1298, 2502) || model.probability(key.replace("2502", "2503"), "HIT", .9) != null
			|| model.probability(key, "HIT", .9).shadow() != .875 || model.probability(key, "HIT", .1).shadow() != .1)
		{ throw new AssertionError("Exact feature or stock guard"); }

		final Object victim = new Object();
		final var swing = new AcademyShadowObserver072.Swing(victim, 10, new Pair(100, 100 * model.factor), null, null);
		if (!swing.matches(victim, 11) || swing.matches(new Object(), 11) || swing.matches(victim, 9)
			|| swing.matches(victim, 10 + AcademyShadowObserver072.TTL)) { throw new AssertionError("Pairing"); }
		final var damage = new Score();
		damage.accept(swing.damage(), 92, false);
		damage.accept(swing.hit(), 1, true);
		damage.accept(swing.damage(), Double.NaN, false);
		final var brier = new Score();
		brier.accept(new Pair(.5, .75), 1, true);
		if (damage.size() != 1 || damage.baseline() != 8 || damage.learned() != 2 || brier.baseline() != .25 || brier.learned() != .0625)
		{ throw new AssertionError("Paired scoring"); }
		System.out.println("PASS snapshot, exact key, bounds, pairing and scores. NPC trial rows=" + model.trialCount());
	}

	private AcademyShadowChecks072() { }
}
