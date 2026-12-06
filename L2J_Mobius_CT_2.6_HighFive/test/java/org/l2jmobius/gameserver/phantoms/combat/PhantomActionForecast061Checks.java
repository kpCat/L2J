package org.l2jmobius.gameserver.phantoms.combat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Acquisition;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Context;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Effects;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Episode;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Sample;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Skill;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Source;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledgeStore.Query;

/** Store contract. Genuine dispatch controls run in the native player fixture. */
public final class PhantomActionForecast061Checks
{
	private static final double STOCK = 100;
	private static final String CATALOG = "1".repeat(64);

	public static double[] prediction(PhantomTacticalDecision.Choice choice)
	{
		final var action = choice.ordinaryAction();
		return new double[] { action.stock(), action.forecast().damage(), action.forecast().episodes(), action.critical() };
	}

	public static void verifyNativeStore(Path path, String catalog, List<PhantomTacticalDecision.Choice> witnessed) throws Exception
	{
		try (var store = PhantomCombatKnowledgeStore.openNative(path, catalog))
		{
			check(store.fault() == null && store.receiptCount() >= 29, "native action receipts were not persisted");
			final var projections = witnessed.stream().map(PhantomTacticalDecision.Choice::ordinaryAction).toList();
			final var view = store.nativeDecisionView(projections.stream().map(PhantomOrdinaryActionForecast.Projection::query).distinct().toList());
			for (var projection : projections)
			{
				final var answer = view.nativeDecision(projection.query(), view.generation(), projection.stock(), System.currentTimeMillis());
				check(answer.forecast().episodes() + answer.knownMisses() > 0, "missing native row for " + projection.query());
				System.out.println("061 cold action=" + projection.query().skill().id() + " rank=" + projection.query().skill().rank()
					+ " weapon=" + projection.weapon().getId() + " shot=" + projection.shot()
					+ " hits=" + answer.forecast().episodes() + " misses=" + answer.knownMisses());
			}
			System.out.println("061 native cold receipts=" + store.receiptCount() + " lineage=" + store.nativeLineage());
		}
	}

	public static void main(String[] args) throws Exception
	{
		final Path root = Path.of(args[0]);
		if (!root.isAbsolute() || !root.toRealPath().equals(root) || !Files.isRegularFile(root.resolve(".codex-owned.json")))
		{
			throw new IllegalArgumentException("061 requires a fresh owned test directory");
		}
		final var storePath = root.resolve("action061-v2-" + UUID.randomUUID());
		final var boot = UUID.randomUUID();
		final var time = System.currentTimeMillis();
		final var plain = query(2369, DirectShot.NONE);
		final var paid = query(2369, DirectShot.SS);
		final var foreign = query(1, DirectShot.NONE);
		final var samples = new ArrayList<Sample>();
		for (int i = 1; i <= 12; i++)
		{
			samples.add(Sample.nativeAction(new Episode(boot, 1, 1, i, 0, i), 1, plain, STOCK, 115, false, time));
		}
		final var miss = Sample.nativeAction(new Episode(boot, 1, 1, 13, 0, 13), 1, plain, STOCK, 0, true, time);
		final var paidHit = Sample.nativeAction(new Episode(boot, 1, 1, 1, 0, 1), 1, paid, 200, 210, false, time);
		final UUID lineage;
		try (var store = PhantomCombatKnowledgeStore.openNative(storePath, CATALOG))
		{
			store.initializeNativeRuntime(null, false);
			lineage = store.nativeLineage();
			store.appendNative(samples);
			final var result = store.appendNative(List.of(samples.getFirst(), miss, paidHit));
			check(result.commit().accepted() == 2 && store.receiptCount() == 14, "replayed receipt or paid/unpaid identity");
			checkForecasts(store, plain, paid, foreign, time);
			store.compact();
		}
		try (var store = PhantomCombatKnowledgeStore.openNative(storePath, CATALOG))
		{
			check(store.receiptCount() == 14 && lineage.equals(store.nativeLineage()), "cold receipt integrity");
			checkForecasts(store, plain, paid, foreign, time);
		}
		System.out.println("061 action store: cold reopen, 12 hits, known miss, paid isolation, duplicate and bounded correction PASS");
	}

	private static Query query(int weapon, DirectShot shot)
	{
		final var context = new Context(PhantomCombatKnowledge.ORDINARY_ACTION_ROUTE, 18, 8, weapon, 18342, 0,
			0, 0, Effects.EMPTY, null, 0, 8, weapon, Acquisition.OTHER_NATIVE);
		return new Query(Source.NATIVE, 0, Skill.basicAttack(PhantomCombatKnowledge.basicActionDefinition(weapon, shot)),
			context, PhantomCombatKnowledge.normalizedShotKey(shot));
	}

	private static void checkForecasts(PhantomCombatKnowledgeStore store, Query plain, Query paid, Query foreign, long time) throws Exception
	{
		final var advisor = new PhantomNativeCombatAdvisor(store, "NATIVE");
		final var tick = System.nanoTime();
		for (var query : List.of(plain, paid, foreign))
		{
			check(advisor.actionForecast(query, STOCK, time, tick).source() == PhantomNativeCombatAdvisor.ActionSource.STOCK_NATIVE,
				"cold decision should use stock");
		}
		advisor.refresh(tick);
		final var result = advisor.actionForecast(plain, STOCK, time, tick);
		check(result.source() == PhantomNativeCombatAdvisor.ActionSource.NATIVE_CALIBRATED && result.damage() > STOCK
			&& result.damage() <= 1.10 * STOCK && result.episodes() == 12 && result.knownMisses() == 1, "miss polluted conditional damage forecast");
		check(advisor.actionForecast(paid, STOCK, time, tick).damage() == STOCK, "unpaid hits leaked into the paid forecast");
		check(advisor.actionForecast(foreign, STOCK, time, tick).damage() == STOCK, "foreign weapon inherited calibration");
		for (String mode : List.of("OFF", "SHADOW"))
		{
			final var disabled = new PhantomNativeCombatAdvisor(store, mode);
			disabled.actionForecast(plain, STOCK, time, tick);
			disabled.refresh(tick);
			check(disabled.actionForecast(plain, STOCK, time, tick).damage() == STOCK, mode + " applied native correction");
		}
		check(!advisor.current(result.generation(), tick + java.util.concurrent.TimeUnit.MINUTES.toNanos(3)), "stale generation remained legal");
	}

	private static void check(boolean accepted, String reason)
	{
		if (!accepted) { throw new AssertionError(reason); }
	}

	private PhantomActionForecast061Checks() { }
}
