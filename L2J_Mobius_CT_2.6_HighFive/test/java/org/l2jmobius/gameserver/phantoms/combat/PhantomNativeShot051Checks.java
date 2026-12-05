package org.l2jmobius.gameserver.phantoms.combat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DamageReceipt;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Episode;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Sample;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Source;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledgeStore.HotStatus;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledgeStore.Query;

public final class PhantomNativeShot051Checks
{
	public record Probe(Query query, double prior, long count) { }

	public static Probe probe(PhantomCombatContextCatalog catalog, Player actor, Monster target, Skill skill, DirectShot mode,
		double prior, long count)
	{
		final var identity = new PhantomCombatKnowledge.Skill(skill.getId(), skill.getLevel(),
			PhantomTacticalDecision.directCastDefinition(skill, PhantomSkillInventory.composition(skill), false));
		final var context = catalog.capture(actor, skill, new PhantomCombatExperience.Context(1, actor.getActiveClass(),
			actor.getActiveWeaponItem().getCrystalType().getLevel(), target.getId(), 0, 15, 0));
		check(context != null, "could not reconstruct the stock key");
		return new Probe(new Query(Source.NATIVE, 0, identity, context, PhantomCombatKnowledge.normalizedShotKey(mode)), prior, count);
	}

	public static double qualifiedMultiplier(PhantomCombatContextCatalog catalog, Path directory, Probe probe) throws Exception
	{
		try (var store = PhantomCombatKnowledgeStore.openNative(directory, catalog.fingerprint()))
		{
			final var view = store.nativeDecisionView(List.of(probe.query()));
			final var answer = view.nativeDecision(probe.query(), view.generation(), probe.prior(), System.currentTimeMillis());
			check(answer.status() == HotStatus.HIT && answer.forecast().episodes() == probe.count() - 1,
				"cold BSS forecast was not qualified before native A/B: " + answer);
			final double multiplier = answer.forecast().predicted() / probe.prior();
			check(Double.isFinite(multiplier), "cold BSS forecast was not finite");
			return Math.clamp(multiplier, 0.90, 1.10);
		}
	}

	public static void verify(PhantomCombatContextCatalog catalog, Path datapack, Path directory, List<Probe> probes,
		List<DamageReceipt> receipts) throws Exception
	{
		final var legacy = PhantomCombatLegacyKnowledge.read(datapack.resolve("data/phantoms/combat/learned/experience-v1.bin"));
		check(legacy.samples().size() == receipts.size() && receipts.stream().map(DamageReceipt::target).distinct().count() == receipts.size(),
			"V1 did not retain one result per independently spawned target");
		try (var store = PhantomCombatKnowledgeStore.openNative(directory, catalog.fingerprint()))
		{
			check(store.receiptCount() == receipts.size(), "V2 did not retain exactly one receipt per HP outcome");
			for (var witness : receipts)
			{
				final var skill = witness.skill();
				final var row = legacy.samples().stream().filter(sample -> sample.target() == witness.target().objectId()
					&& sample.spawn() == witness.target().spawnGeneration()).findFirst().orElseThrow();
				final var key = legacy.shared().keySet().stream().filter(candidate -> candidate.route() == 1
					&& candidate.skill() == skill.skillId() && candidate.rank() == skill.skillLevel()).findFirst().orElseThrow();
				final var episode = new Episode(row.boot(), row.actor(), row.epoch(), row.target(), row.instance(), row.spawn());
				final var identity = new PhantomCombatKnowledge.Skill(key.skill(), key.rank(), key.definition());
				check(PhantomCombatRuntime043Checks.hasNativeReceipt(store, episode, identity), "missing exact cold receipt");
			}
			for (var probe : probes)
			{
				final var query = probe.query();
				final var noShot = new Query(Source.NATIVE, 0, query.skill(), query.context(), PhantomCombatKnowledge.normalizedShotKey(DirectShot.NONE));
				final var sps = new Query(Source.NATIVE, 0, query.skill(), query.context(), PhantomCombatKnowledge.normalizedShotKey(DirectShot.SPS));
				final var legacyBss = new Query(Source.NATIVE, 0, query.skill(), query.context(), 4);
				final var legacyNoShot = new Query(Source.NATIVE, 0, query.skill(), query.context(), 0);
				store.compact();
				final var view = store.nativeDecisionView(List.of(query, noShot, sps, legacyBss, legacyNoShot));
				final var now = System.currentTimeMillis();
				final var actual = view.nativeDecision(query, view.generation(), probe.prior(), now);
				check(actual.status() == HotStatus.HIT && actual.forecast().episodes() == probe.count(),
					"cold normalized BSS row counted a mismatch or missed an episode: " + actual);
				check(view.nativeDecision(noShot, view.generation(), probe.prior(), now).status() == HotStatus.INSUFFICIENT
					&& view.nativeDecision(sps, view.generation(), probe.prior(), now).status() == HotStatus.INSUFFICIENT
					&& view.nativeDecision(legacyBss, view.generation(), probe.prior(), now).status() == HotStatus.UNKNOWN
					&& view.nativeDecision(legacyNoShot, view.generation(), probe.prior(), now).status() == HotStatus.UNKNOWN,
					"shot modes or legacy coefficients pooled");
				check(view.lookup(noShot, view.generation(), probe.prior(), now).forecast().episodes() == 1
					&& view.lookup(sps, view.generation(), probe.prior(), now).forecast().episodes() == 1,
					"late mismatch or unrelated observations entered a normalized row");
				final var root = store.forecast(Source.NATIVE, 0, query.skill(), query.context(), probe.prior(), now);
				check(root.episodes() == receipts.stream().filter(receipt -> receipt.skill().skillId() == query.skill().id()).count(),
					"normalized rows inflated generic confidence");
				check(root.predicted() > actual.forecast().predicted(), "normalized estimate was conflated with the original uncharged V2 estimate");
				final var witness = receipts.stream().filter(receipt -> receipt.skill().actualShot() == DirectShot.BSS).findFirst().orElseThrow();
				final var row = legacy.samples().stream().filter(sample -> sample.target() == witness.target().objectId()
					&& sample.spawn() == witness.target().spawnGeneration()).findFirst().orElseThrow();
				final var episode = new Episode(row.boot(), row.actor(), row.epoch(), row.target(), row.instance(), row.spawn());
				final var replay = store.appendNative(List.of(Sample.nativeShotDamage(episode, 47, query.skill(), query.context(),
					probe.prior() / 2, witness.hp(), now, query.decisionShots(), probe.prior()))).commit();
				check(replay.accepted() == 0 && replay.duplicate() == 1 && store.receiptCount() == receipts.size(), "replay changed the ledger");
				final long reads = store.metrics().pageReads();
				final long started = System.nanoTime();
				for (int i = 0; i < 10_000; i++)
				{
					check(view.nativeDecision(query, view.generation(), probe.prior(), now).status() == HotStatus.HIT, "hot lookup drift");
				}
				check(store.metrics().pageReads() == reads, "hot lookup read disk pages");
				System.out.printf("051 cold receipts=%d normalizedBSS=%d duplicate=%d hotMeanNs=%d reads=0%n", receipts.size(),
					probe.count(), replay.duplicate(), (System.nanoTime() - started) / 10_000);
			}
		}
		final var status = Files.readString(directory.resolve("runtime-status.json"));
		check(status.contains("\"state\":\"CLOSED\""), "051 fixture failed to drain");
	}

	private static void check(boolean condition, String message) { if (!condition) { throw new AssertionError(message); } }
}
