package org.l2jmobius.gameserver.phantoms.player;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.config.NpcConfig;
import org.l2jmobius.gameserver.config.custom.ClassBalanceConfig;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.phantoms.combat.L2jCombatBackend;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatExperience;
import org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatAdvisor047Checks;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimCompatibility052;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalDecision;

/** Controlled real native A/B against the configured, verified 053 index. Its inputs are one actual source row. */
final class PhantomPaidSimNative054Checks
{
	private static final int X = 7050, Y = 3711, PROFILE = 49;

	static void run(String[] args) throws Exception
	{
		run(args, false);
	}

	static void run(String[] args, boolean reserve) throws Exception
	{
		check(args.length == 12 && args[1].matches("[a-f0-9]{64}"), "need owned root, index SHA and one exact source recipe");
		final Path ownerRoot = Path.of(args[0]).toRealPath();
		final Path game = Path.of(".").toRealPath();
		final Path v2 = game.resolveSibling("learned").resolve("combat-v2");
		check(game.startsWith(ownerRoot) && game.endsWith("dist/game") && Files.isRegularFile(ownerRoot.resolve(".codex-owned.json"))
			&& !Files.exists(v2) && !DatabaseFactory.isInitialized(), "native054 requires a fresh owned DB-free dist/game");
		final var profession = PlayerClass.getPlayerClass(Integer.parseInt(args[2]));
		final int level = Integer.parseInt(args[3]), weapon = Integer.parseInt(args[4]), npc = Integer.parseInt(args[5]);
		final int distance = Integer.parseInt(args[6]), shotId = Integer.parseInt(args[7]), initialCount = Integer.parseInt(args[8]);
		final double mana = Double.parseDouble(args[9]);
		final int price = Integer.parseInt(args[10]);
		final Set<Integer> actions = Arrays.stream(args[11].split(",")).map(Integer::parseInt).collect(Collectors.toUnmodifiableSet());
		check(actions.contains(0) && price > 0 && initialCount == (reserve ? 2 : 4) * price && mana >= .02 && mana < 1, "bounded uncharged stock fixture");
		System.setProperty("phantom.combat.knowledgeV2.shadow", "true");
		System.setProperty("phantom.combat.knowledgeV2.directory", v2.toString());
		System.setProperty("phantom.combat.knowledgeV2.decisionMode", "OFF");
		NpcConfig.load();
		ClassBalanceConfig.load();
		PhantomPickup109Checks.loadRecallDatapack(ownerRoot.resolve("geo"));
		final var geo = GeoEngine.getInstance();
		check(geo.hasGeo(X, Y), "missing isolated geodata");
		final int z = geo.getHeight(X, Y, -2640);
		int stock = -1;
		final String property = reserve ? "phantom.combat.sim055" : "phantom.combat.sim053";
		final String statusKey = reserve ? "paidSim055" : "paidSim053";
		for (String mode : List.of("OFF", "SHADOW", "ADVISE"))
		{
			System.setProperty(property, mode.equals("OFF") ? mode : mode + ":" + args[1]);
			PhantomCombatExperience.start(game);
			try (var managed = new PhantomPickup109Checks.Managed(profession, PROFILE);
				var outbound = managed.player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512)))
			{
				final var actor = managed.player;
				PhantomMatchedNative049Checks.equipStock(actor, profession, level, weapon);
				final var shots = new Item(shotId) { @Override public void updateDatabase(boolean force) { } };
				shots.setCount(initialCount);
				check(actor.getInventory().addItem(ItemProcessType.REWARD, shots, actor, null) == shots, "exact shot stack unavailable");
				if (reserve) { actor.addAutoSoulShot(shotId); }
				managed.scope.requireOffensiveShots(true);
				final var target = new Monster(NpcData.getInstance().getTemplate(npc));
				target.disableCoreAI(true);
				actor.setOnlineStatus(true, false);
				actor.spawnMe(X, Y, z);
				target.spawnMe(X + distance, Y, z);
				try
				{
					actor.setTarget(target);
					actor.setAutoPlayingRegistration(true);
					actor.setCurrentHpMp(.85 * actor.getMaxHp(), mana * actor.getMaxMp());
					target.fullRestore();
					actor.getStatus().stopHpMpRegeneration();
					target.getStatus().stopHpMpRegeneration();
					PhantomNativeCombatAdvisor047Checks.refresh();
					final var choice = PhantomMatchedNative049Checks.pick(actor, target, mode.equals("ADVISE"), true, _ -> true);
					check(choice != null, "native stock chooser yielded no opening");
					final int selected = choice.decision().first().id();
					System.out.printf("%s CONTROL %s action=%d advised=%s hp=%.3f mp=%.3f reserve=%d%n",
						reserve ? "055" : "054", mode, selected, choice.matchedAdvised(), actor.getCurrentHp(), actor.getCurrentMp(), shots.getCount());
					if (mode.equals("OFF")) { stock = selected; }
					if (mode.equals("SHADOW")) { check(selected == stock && !choice.matchedAdvised(), "SHADOW changed stock choice"); }
					if (!mode.equals("ADVISE")) { continue; }
					PhantomNativeCombatAdvisor047Checks.refresh();
					final Path status = v2.resolve("runtime-status.json");
					final String admission = Files.readString(status);
					if (!"OFF".equals(System.getProperty("phantom.combat.sim049.follow", "OFF")))
					{
						check(admission.contains("\"compatibility\":\"VERIFIED_STOCK_MODEL_POLICY_052\""),
							"049 FOLLOW did not coexist with the verified 053 pin");
					}
					if (!choice.matchedAdvised())
					{
						System.out.println(admission.strip());
						throw new AssertionError("no legal changed opening from the indicated source row");
					}
					check(selected != stock && actions.contains(stock) && actions.contains(selected) && shots.getCount() == initialCount,
						"selected advice must use a changed source-admitted opening and keep the reserve until native dispatch");
					shots.setCount(initialCount + price);
					check(!choice.current(actor, target), "excess reserve passed recheck");
					shots.setCount(initialCount - price);
					check(!choice.current(actor, target), "insufficient reserve passed recheck");
					shots.setCount(initialCount);
					if (reserve)
					{
						actor.removeAutoSoulShot(shotId);
						check(!choice.current(actor, target), "changed auto state passed recheck");
						actor.addAutoSoulShot(shotId);
					}
					final double hp = target.getCurrentHp();
					target.setCurrentHp(hp - 1);
					check(!choice.current(actor, target), "damaged target passed recheck");
					target.setCurrentHp(hp);
					dispatch(managed, target, choice, shots, initialCount, price, reserve);
					PhantomNativeCombatAdvisor047Checks.refresh();
					final String proof = Files.readString(status);
					check(proof.matches("(?s).*\"" + statusKey + "\":\\{.*\"lastReceiptProof\":\"[a-f0-9]{64}\".*\"APPLIED\":1[,}].*"),
						"positive native damage did not bind exactly one source receipt");
					if (reserve)
					{
						check(proof.contains("\"lastReceiptStock\":{\"item\":" + shotId + ",\"before\":" + initialCount
							+ ",\"impact\":" + (initialCount - price) + ",\"after\":0}"), "055 receipt did not distinguish initial payment from next recharge");
						System.out.printf(java.util.Locale.ROOT, "055 NATIVE APPLIED action=%d hp=%.3f item=%d count=%d->%d->0%n",
							selected, managed.scope.evidence().lastDamage().hp(), shotId, initialCount, initialCount - price);
					}
					PhantomSimCompatibility052.invalidateForReload();
					check(!choice.dispatchMatched(() -> { throw new AssertionError("revoked generation reached native dispatch"); }, false),
						"reload did not fence selected generation");
					check(!DatabaseFactory.isInitialized() && managed.scope.firstNativeIncident() == null, "native fixture escaped ownership");
				}
				finally
				{
					actor.setAutoPlayingRegistration(false);
					target.deleteMe();
				}
			}
			finally { PhantomCombatExperience.stop(); }
		}
	}

	private static void dispatch(PhantomPickup109Checks.Managed managed, Monster target, PhantomTacticalDecision.Choice choice,
		Item shots, int initialCount, int price, boolean reserve) throws Exception
	{
		final var actor = managed.player;
		final var evidence = managed.scope.evidence();
		final var prior = evidence.lastDamage();
		check(choice.dispatchMatched(() ->
		{
			check(choice.current(actor, target), "choice changed before native dispatch");
			if (choice.attack())
			{
				actor.getAI().setIntention(Intention.ATTACK, target);
				actor.getAI().setIntention(Intention.IDLE);
			}
			else
			{
				final var skill = choice.skill();
				check(L2jCombatBackend.nativePveSkillReady(actor, target, skill)
					&& PhantomTacticalDecision.observeCast(actor, target, choice, () -> actor.useMagic(skill, false, true)), "native cast refused");
			}
			PhantomTacticalDecision.submitted(reserve ? "055-isolated-native" : "054-isolated-native", PROFILE, actor, target, choice);
			return true;
		}, false), "approved generation refused dispatch");
		final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
		while (System.nanoTime() < deadline)
		{
			final var observed = evidence.lastDamage();
			if (observed != null && observed != prior && (!reserve || shots.getCount() == 0) && (choice.attack() ? evidence.lastBasicAttack() != null
				: observed.skill() != null && !observed.skill().shotPending())) { break; }
			Thread.sleep(10);
		}
		final var hit = evidence.lastDamage();
		check(hit != null && hit != prior && hit.target().equals(target.getNativeEvidenceTarget()) && hit.hp() > 0
			&& shots.getCount() == initialCount - (reserve ? 2 : 1) * price, "native payment/positive damage did not match");
		if (choice.attack())
		{
			final var actual = evidence.lastBasicAttack();
			check(actual != null && actual.action().soulshot(), "basic damage lacked actual SS");
		}
		else
		{
			final var skill = hit.skill();
			check(skill != null && skill.skillId() == choice.skill().getId() && skill.skillLevel() == choice.skill().getLevel()
				&& skill.actualShot() != null && skill.actualShot() != PlayerNativeEvidence.DirectShot.NONE, "cast damage lacked actual paid shot");
			PhantomNativeCombatAdvisor047Checks.observe(hit);
			PhantomNativeCombatAdvisor047Checks.observe(hit);
		}
		System.out.printf("054 NATIVE_RECEIPT action=%d spawn=%d hpLoss=%.3f units=%d→%d%n",
			choice.decision().first().id(), hit.target().spawnGeneration(), hit.hp(), initialCount, shots.getCount());
	}

	private static void check(boolean condition, String reason)
	{
		if (!condition) { throw new AssertionError(reason); }
	}
}
