/* Copyright (c) 2013 L2jMobius */
package org.l2jmobius.gameserver.phantoms.player;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.config.NpcConfig;
import org.l2jmobius.gameserver.config.custom.ClassBalanceConfig;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.data.xml.SkillTreeData;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.managers.IdManager;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.BasicAttackReceipt;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.actor.instance.RaidBoss;
import org.l2jmobius.gameserver.model.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.skill.enums.SkillFinishType;
import org.l2jmobius.gameserver.model.stats.Stat;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatContextCatalog;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatExperience;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.ActionKind;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Context;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Episode;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Skill;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Source;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledgeStore;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatLegacyKnowledge;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatLegacyKnowledge.Snapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatRuntime043Checks;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTraining038Checks;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTraining038Checks.Witness;
import org.l2jmobius.gameserver.phantoms.player.PhantomPickup109Checks.Managed;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionModel.SkillRef;
import org.l2jmobius.gameserver.taskmanagers.GameTimeTaskManager;

/** Drives ordinary PlayerAI through the earned hit and the stock status writer. */
final class PhantomBasicAttackNative041Checks
{
	private static final int X = 7050;
	private static final int Y = 3711;
	private static final int BOW = 276;
	private static final int BONE_ARROW = 1341;
	private static final long PROFILE = 25;
	private static final String GIT_V1_SHA256 = "c556ac9604e7866386d0536822d3fef8890000a5ff0e2daf11ed9b02e973c3f7";

	private record Encounter(BasicAttackReceipt basic, Witness skill) { }

	static void run(Path root, boolean runtime) throws Exception
	{
		final long started = System.nanoTime();
		final var datapack = Path.of(".").toRealPath();
		check(root.isAbsolute() && root.equals(root.toRealPath()) && datapack.startsWith(root)
			&& Files.isRegularFile(root.resolve(".codex-owned.json")), "native041 needs a marked isolated shadow");
		final var shadow = runtime ? runtimeDirectory(datapack) : root.resolve("native041-v2");
		final var current = currentCheckpoint(datapack);
		final Snapshot baseline = runtime ? gitBaseline(root) : null;
		check(shadow.equals(configuredDirectory()) && !Files.exists(shadow), "Stock fixture requires a fresh, isolated shadow");
		if (runtime) { check(Files.mismatch(current, gitCheckpoint(root)) == -1, "The first boot must start from the Git checkpoint"); }
		else { check(!Files.exists(current), "native041 requires fresh V1 scratch"); }
		NpcConfig.load();
		ClassBalanceConfig.load();
		PhantomPickup109Checks.loadRecallDatapack(root.resolve("geo"));
		final var catalog = PhantomCombatContextCatalog.load(datapack);
		final var geo = GeoEngine.getInstance();
		check(geo.hasGeo(X, Y), "native041 stock fixture geodata missing");
		final int ground = geo.getHeight(X, Y, -2640);
		if (!runtime)
		{
			System.clearProperty("phantom.combat.knowledgeV2.shadow");
			PhantomCombatExperience.start(datapack);
			try { encounter(ground, false, false, false, catalog); }
			finally { PhantomCombatExperience.stop(); }
			check(!Files.exists(shadow), "default OFF created a V2 store");
			System.setProperty("phantom.combat.knowledgeV2.shadow", "true");
		}
		PhantomCombatExperience.start(datapack);
		final Encounter melee, ranged;
		RuntimeStatus initial = null;
		try
		{
			if (runtime)
			{
				initial = readStatus(shadow, "ACTIVE", 0, 0, 0, 0);
				initial.checkPin(baseline, baseline.revision(), catalog.fingerprint());
				check(Files.mismatch(current, gitCheckpoint(root)) == -1, "V2 startup changed the V1 checkpoint");
				verifyArchive(shadow, gitCheckpoint(root), baseline);
			}
			melee = encounter(ground, false, true, true, catalog);
			if (runtime)
			{
				// The existing stock skill helper ran the production checkpoint after the genuine cast.
				final var active = readStatus(shadow, "ACTIVE", 3, 2, 1, 2);
				active.checkPin(baseline, baseline.revision() + 1, catalog.fingerprint());
				active.checkContinuity(initial, false);
				// The existing 038 skill helper uses a raid route even with one acting Player.
				active.checkKinds("soloSkill", 0, 0);
				active.checkKinds("other", 1, 1);
				active.checkKinds("soloBasic", 2, 1);
			}
			ranged = encounter(ground, true, false, true, catalog);
		}
		finally { PhantomCombatExperience.stop(); }
		if (runtime)
		{
			final var closed = readStatus(shadow, "CLOSED", 5, 3, 2, 3);
			closed.checkContinuity(initial, false);
			closed.checkPin(baseline, baseline.revision() + 1, catalog.fingerprint());
			closed.checkKinds("soloSkill", 0, 0);
			closed.checkKinds("other", 1, 1);
			closed.checkKinds("soloBasic", 4, 2);
			check(Files.mismatch(current.resolveSibling("experience-v1.previous"), gitCheckpoint(root)) == -1,
				"V1 checkpoint did not rotate the untouched initial bytes to previous");
			verifyArchive(shadow, gitCheckpoint(root), baseline);
		}
		try (var cold = new PhantomCombatKnowledgeStore(shadow, catalog.fingerprint()))
		{
			check(cold.fault() == null && cold.receiptCount() == 3 && java.util.Objects.equals(cold.legacy(), baseline),
				"expected two genuine basic attacks plus the separate native skill after cold open, got " + cold.receiptCount());
			for (BasicAttackReceipt witness : List.of(melee.basic(), ranged.basic()))
			{
				final var action = witness.action();
				final long now = System.currentTimeMillis();
				final var forecast = cold.forecast(Source.NATIVE, PROFILE, action.action(), action.context(), action.expected(), now);
				check(action.action().kind() == ActionKind.BASIC_ATTACK && forecast.episodes() == 1 && forecast.personalEpisodes() == 1
					&& forecast.situationEpisodes() == 1 && Math.abs(forecast.meanObserved() - witness.hp()) < 0.01,
					"cold typed basic evidence differs from its committed HP write: " + forecast);
				if (runtime)
				{
					check(PhantomCombatRuntime043Checks.hasNativeReceipt(cold, action.episode(), action.action()),
						"Cold V2 ledger is missing the exact basic attack receipt");
				}
				check(cold.forecast(Source.SIMULATED, PROFILE, action.action(), action.context(), action.expected(), now).episodes() == 0,
					"native ordinary credit escaped into simulated evidence");
				System.out.printf(java.util.Locale.ROOT, "TRAINING041_NATIVE actor=%d epoch=%d target=%d spawn=%d weapon=%d grade=%d hp=%.3f arrow=%d/%d%n",
					action.episode().actor(), action.episode().epoch(), action.episode().target(), action.episode().spawn(), action.context().gear(),
					action.context().situation() & 7, witness.hp(), action.ammunitionId(), action.ammunitionSpent());
			}
			if (runtime) { verifySkill(cold, catalog, baseline, PhantomCombatLegacyKnowledge.read(current), melee.skill()); }
		}
		check(!DatabaseFactory.isInitialized(), "native041 initialized SQL");
		System.out.printf(java.util.Locale.ROOT, "TRAINING041_NATIVE_COLD_PASS receipts=3 basic=2 skill=1 SQL=0 sockets=0 wallSeconds=%.3f%n",
			(System.nanoTime() - started) / 1e9);
	}

	private static Encounter encounter(int ground, boolean ranged, boolean castSkill, boolean observe, PhantomCombatContextCatalog catalog) throws Exception
	{
		try (var managed = new Managed(PlayerClass.MAGE, PROFILE); var outbound = managed.player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512)))
		{
			final var actor = managed.player;
			PhantomPickup109Checks.setup038(actor, 20);
			final var generator = new PhantomCombatScenarioGenerator(catalog);
			final var plan = generator.actor(PlayerClass.MAGE.getId(), 20, 1);
			final var windRank = plan.candidates().stream().map(PhantomCombatScenarioGenerator.Candidate::rank)
				.filter(skill -> skill.skillId() == 1177).findFirst().orElseThrow();
			final var wind = SkillData.getInstance().getSkill(windRank.skillId(), windRank.skillLevel());
			actor.addSkill(wind, false);
			Item arrows = null;
			if (ranged)
			{
				equipDWeapon(actor, BOW);
				arrows = add(actor, BONE_ARROW, 20);
			}
			actor.setOnlineStatus(true, false);
			actor.spawnMe(X, Y, ground);
			final int reserved = IdManager.getInstance().getNextId();
			final var boss = new RaidBoss(NpcData.getInstance().getTemplate(25372));
			boss.setCurrentHpMp(boss.getMaxHp(), boss.getMaxMp());
			boss.disableCoreAI(true);
			boss.spawnMe(X + 25, Y, ground);
			try
			{
				check(GeoEngine.getInstance().canSeeTarget(actor, boss), "native041 target is unavailable");
				actor.setTarget(boss);
				final var witness = attack(actor, boss, arrows, observe);
				if (!observe) { return null; }
				attack(actor, boss, arrows, true); // A second genuine swing in the same episode spends no extra study credit.
				final var evidence = managed.scope.evidence();
				final var latest = evidence.lastBasicAttack();
				PlayerNativeWork.run(actor, "native041-unattributed", () -> boss.reduceCurrentHp(1, actor, null));
				check(evidence.lastBasicAttack() == latest, "unattributed HP damage produced a basic attack witness");
				Witness skillWitness = null;
				if (castSkill)
				{
					skillWitness = PhantomCombatTraining038Checks.nativeCast(actor, boss, wind);
					refusedAttacks(actor, boss);
				}
				check(evidence.lastBasicAttack() == latest, "a stock skill or unattributed HP write reused the ordinary hit witness");
				check(managed.scope.firstNativeIncident() == null && !actor.isDead() && !boss.isDead(), "native041 fixture ended invalid");
				return new Encounter(witness, skillWitness);
			}
			finally
			{
				actor.getAI().setIntention(Intention.IDLE);
				actor.abortCast();
				actor.abortAttack();
				boss.stopAllEffects();
				boss.deleteMe();
				IdManager.getInstance().releaseId(reserved);
				actor.setOnlineStatus(false, false);
				if (actor.isSpawned()) { actor.decayMe(); }
			}
		}
	}

	private static void verifySkill(PhantomCombatKnowledgeStore store, PhantomCombatContextCatalog catalog, Snapshot baseline,
		Snapshot current, Witness witness) throws IOException
	{
		final var receipt = witness.receipt();
		final var target = receipt.target();
		final var hit = receipt.skill();
		check(current.revision() == baseline.revision() + 1 && current.samples().size() == baseline.samples().size() + 1
			&& current.samples().containsAll(baseline.samples()), "V1 failed to retain independent skill evidence");
		final var nativeSample = current.samples().stream().filter(sample -> !baseline.samples().contains(sample)
			&& sample.actor() == receipt.actorObjectId() && sample.epoch() == receipt.epoch() && sample.target() == target.objectId()
			&& sample.instance() == target.instanceId() && sample.spawn() == target.spawnGeneration()
			&& sample.skill() == hit.skillId() && sample.rank() == hit.skillLevel()).findFirst().orElseThrow();
		final var key = current.shared().keySet().stream().filter(k -> !baseline.shared().containsKey(k)
			&& k.skill() == hit.skillId() && k.rank() == hit.skillLevel() && k.previous() == 0).findFirst().orElseThrow();
		final var skill = new Skill(hit.skillId(), hit.skillLevel(), key.definition());
		final var episode = new Episode(nativeSample.boot(), nativeSample.actor(), nativeSample.epoch(), nativeSample.target(),
			nativeSample.instance(), nativeSample.spawn());
		check(PhantomCombatRuntime043Checks.hasNativeReceipt(store, episode, skill), "Cold V2 ledger is missing the exact skill receipt");
		final var origin = catalog.professions().get(key.classId()).originOfKnownRank(witness.level(), new SkillRef(skill.id(), skill.rank()));
		final var context = new Context(key.route(), key.classId(), catalog.band(key.classId(), witness.level()), key.gear(), key.target(),
			key.targetGear(), key.resources(), key.situation(), witness.effects(), null, 0, witness.level(), witness.weaponTraits(), origin);
		final long now = System.currentTimeMillis();
		final var forecast = store.forecast(Source.NATIVE, PROFILE, skill, context, 1, now);
		check(forecast.personalEpisodes() == 1 && Math.abs(forecast.meanObserved() - receipt.hp()) < 0.01
			&& store.forecast(Source.SIMULATED, PROFILE, skill, context, 1, now).episodes() == 0,
			"V2 skill receipt differs from the native HP write or leaked to SIM: " + forecast);
		System.out.printf(java.util.Locale.ROOT, "COMBAT043_NATIVE_SKILL actor=%d epoch=%d target=%d spawn=%d skill=%d:%d hp=%.3f v1Revision=%d%n",
			receipt.actorObjectId(), receipt.epoch(), target.objectId(), target.spawnGeneration(), hit.skillId(), hit.skillLevel(), receipt.hp(), current.revision());
	}

	static Path runtimeDirectory(Path datapack) throws Exception
	{
		final var directory = datapack.getParent().resolve("learned/combat-v2");
		check(Boolean.getBoolean("phantom.combat.knowledgeV2.shadow") && Boolean.getBoolean("phantom.combat.knowledgeV2.linkedAttacks")
			&& configuredDirectory().equals(directory), "043 fixture requires all three production JVM flags and the isolated sibling path");
		final var loadedJar = Path.of(PhantomCombatExperience.class.getProtectionDomain().getCodeSource().getLocation().toURI());
		check(Files.isSameFile(loadedJar, datapack.getParent().resolve("libs/GameServer.jar")),
			"043 must exercise the exact candidate GameServer.jar");
		return directory;
	}

	private static Path configuredDirectory()
	{
		final String directory = System.getProperty("phantom.combat.knowledgeV2.directory");
		check(directory != null, "V2 directory JVM flag is missing");
		return Path.of(directory);
	}

	static Path currentCheckpoint(Path datapack) { return datapack.resolve("data/phantoms/combat/learned/experience-v1.bin"); }

	static Path gitCheckpoint(Path root) { return root.resolve("experience-v1-baseline.bin"); }

	static Snapshot gitBaseline(Path root) throws IOException
	{
		final var source = PhantomCombatLegacyKnowledge.read(gitCheckpoint(root));
		check(source.sha256().equals(GIT_V1_SHA256) && source.bytes() == 274464 && source.crc() == 0xe5c81b99L
			&& source.shared().size() == 298 && source.personal().values().stream().mapToInt(java.util.Map::size).sum() == 1542
			&& source.samples().size() == 2196 && source.revision() == 2196, "Unexpected Git V1 input");
		return source;
	}

	static void verifyArchive(Path shadow, Path source, Snapshot baseline) throws IOException
	{
		final var archive = Files.readAllBytes(shadow.resolve("legacy-v1.archive"));
		final var original = Files.readAllBytes(source);
		final var digest = HexFormat.of().parseHex(baseline.sha256());
		check(archive.length == digest.length + original.length && Arrays.equals(archive, 0, digest.length, digest, 0, digest.length)
			&& Arrays.equals(archive, digest.length, archive.length, original, 0, original.length), "Archive does not contain the exact pinned V1 bytes");
	}

	static RuntimeStatus readStatus(Path shadow, String state, long accepted, long committed, long duplicate, long receipts) throws IOException
	{
		final var status = new RuntimeStatus(Files.readString(shadow.resolve("runtime-status.json")));
		check(status.string("state").equals(state) && status.number("queue") == 0 && status.number("pending") == 0
			&& status.number("accepted") == accepted && status.number("committed") == committed && status.number("duplicate") == duplicate
			&& status.number("receipts") == receipts && status.number("nativeReceipts") == receipts, "Incorrect runtime state or receipt accounting: " + status.json());
		System.out.println("COMBAT043_RUNTIME_STATUS " + status.json().strip());
		return status;
	}

	record RuntimeStatus(String json)
	{
		String string(String key) { return field(json, key, "\"([^\"]+)\""); }
		long number(String key) { return Long.parseLong(field(json, key, "([0-9]+)")); }

		void checkPin(Snapshot baseline, long currentRevision, String fingerprint)
		{
			check(string("legacySha256").equals(baseline.sha256()) && number("legacyRevision") == baseline.revision()
				&& number("v1Revision") == currentRevision && string("catalogFingerprint").equals(fingerprint), "Status lost independent V1/V2 identity: " + json);
		}

		void checkContinuity(RuntimeStatus earlier, boolean newBoot)
		{
			check(UUID.fromString(string("lineage")).equals(UUID.fromString(earlier.string("lineage")))
				&& UUID.fromString(string("serverBoot")).equals(UUID.fromString(earlier.string("serverBoot"))) != newBoot,
				"Unexpected runtime boot or lineage change: " + json);
		}

		void checkKinds(String kind, long admitted, long committed)
		{
			final String admission = field(json, "admittedByKind", "\\{([^}]*)}");
			final String commits = field(json, "committedByKind", "\\{([^}]*)}");
			check(Long.parseLong(field(admission, kind, "([0-9]+)")) == admitted
				&& Long.parseLong(field(commits, kind, "([0-9]+)")) == committed, "Incorrect runtime attribution: " + json);
		}

		private static String field(String json, String key, String value)
		{
			final var match = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*" + value).matcher(json);
			check(match.find(), "Missing status field " + key + ": " + json);
			return match.group(1);
		}
	}

	private static void refusedAttacks(Player actor, RaidBoss target) throws InterruptedException
	{
		final var sword = actor.getActiveWeaponInstance();
		final var hammer = add(actor, 87, 1);
		refusedHit(actor, target, () -> actor.getInventory().equipItem(sword), () -> actor.getInventory().equipItem(hammer), "stale weapon");
		actor.getInventory().equipItem(sword);
		refusedHit(actor, target, () -> actor.setTarget(target), () -> actor.setTarget(null), "stale selected target");
		actor.setTarget(target);

		target.setMortal(false);
		try
		{
			final double delta = refusedHit(actor, target, () ->
			{
				target.setCurrentHp(target.getMaxHp());
				target.setCurrentHp(0.75);
			}, () -> { }, "clipping");
			check(delta == 0.75 && target.getCurrentHp() == 0, "native clipping did not commit its real floor HP delta");
		}
		finally { target.setCurrentHp(target.getMaxHp()); target.setMortal(true); }

		final var reflect = SkillData.getInstance().getSkill(948, 1);
		equipDWeapon(actor, 129);
		try
		{
			actor.setCurrentCp(0);
			final double originalHp = actor.getCurrentHp();
			refusedHit(actor, target, () ->
			{
				// Misses can extend the retry window beyond the ten-second stock buff.
				target.stopSkillEffects(SkillFinishType.REMOVED, reflect.getId());
				reflect.applyEffects(target, target);
				check(target.getStat().calcStat(Stat.REFLECT_DAMAGE_PERCENT, 0, null, null) > 0, "stock reflect buff was not active");
			}, () -> { }, "reflection");
			check(actor.getCurrentHp() < originalHp, "stock swing did not cause reflected damage");
		}
		finally { target.stopSkillEffects(SkillFinishType.REMOVED, reflect.getId()); }
		System.out.println("TRAINING041_NATIVE_REFUSALS staleWeapon=true staleTarget=true clipping=true reflected=true unattributed=true skillSeparate=true");
	}

	private static double refusedHit(Player actor, RaidBoss target, Runnable prepare, Runnable change, String reason) throws InterruptedException
	{
		final var evidence = actor.getNativeWorkOwner().evidence();
		final var ordinaryBefore = evidence.lastDamage();
		final var typedBefore = evidence.lastBasicAttack();
		final long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(14);
		while (evidence.lastDamage() == ordinaryBefore && System.nanoTime() < until)
		{
			if (actor.isAttackDisabled() || actor.isCastingNow()) { Thread.sleep(15); continue; }
			prepare.run();
			actor.getAI().setIntention(Intention.ATTACK, target);
			actor.getAI().setIntention(Intention.IDLE);
			change.run();
			final long hitDeadline = Math.min(until, System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(actor.calculateTimeBetweenAttacks() + 300));
			while (evidence.lastDamage() == ordinaryBefore && System.nanoTime() < hitDeadline) { Thread.sleep(10); }
		}
		final var actual = evidence.lastDamage();
		check(actual != ordinaryBefore && actual.skill() == null && actual.hp() > 0, "negative fixture needs committed ordinary damage for " + reason);
		final var callbackFinished = new CountDownLatch(1);
		ThreadPool.schedule(callbackFinished::countDown, 0);
		check(callbackFinished.await(2, TimeUnit.SECONDS), "stock hit executor did not reach the assertion barrier");
		check(evidence.lastBasicAttack() == typedBefore, "native basic witness accepted " + reason);
		return actual.hp();
	}

	private static void equipDWeapon(Player actor, int itemId)
	{
		if (actor.getExpertiseLevel() == 0)
		{
			final var rank = SkillTreeData.getInstance().getAvailableAutoGetSkills(actor).stream()
				.filter(skill -> skill.getSkillId() == 239).findFirst().orElseThrow();
			actor.addSkill(SkillData.getInstance().getSkill(rank.getSkillId(), rank.getSkillLevel()), false);
		}
		final var weapon = add(actor, itemId, 1);
		check(weapon.getTemplate().checkCondition(actor, actor, false), "stock D weapon conditions rejected actor: " + itemId);
		actor.getInventory().equipItem(weapon);
		check(actor.getActiveWeaponInstance() == weapon && actor.getExpertiseLevel() >= weapon.getTemplate().getCrystalType().getLevel(),
			"native actor did not legally equip the D weapon: " + itemId);
	}

	private static Item add(Player actor, int itemId, long count)
	{
		final var item = new Item(itemId) { @Override public void updateDatabase(boolean force) { } };
		item.setCount(count);
		check(actor.getInventory().addItem(ItemProcessType.REWARD, item, actor, null) == item, "stock item not present: " + itemId);
		return item;
	}

	private static BasicAttackReceipt attack(Player actor, RaidBoss target, Item arrows, boolean observe) throws InterruptedException
	{
		final var evidence = actor.getNativeWorkOwner().evidence();
		final var prior = evidence.lastDamage();
		final var priorBasic = evidence.lastBasicAttack();
		final long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(14);
		while (System.nanoTime() < until)
		{
			if (actor.isAttackDisabled() || arrows != null && actor.getBowAttackEndTime() > GameTimeTaskManager.getInstance().getGameTicks())
			{ Thread.sleep(15); continue; }
			final long before = arrows == null ? 0 : arrows.getCount();
			actor.getAI().setIntention(Intention.ATTACK, target);
			actor.getAI().setIntention(Intention.IDLE);
			if (arrows != null) { check(arrows.getCount() == before - 1, "native bow failed to debit exactly one stock arrow"); }
			final long hitDeadline = Math.min(until, System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(actor.calculateTimeBetweenAttacks() + 100));
			while (evidence.lastDamage() == prior && System.nanoTime() < hitDeadline) { Thread.sleep(10); }
			if (evidence.lastDamage() != prior) { break; }
		}
		final var receipt = evidence.lastDamage();
		check(receipt != null && receipt != prior && receipt.skill() == null && receipt.hp() > 0 && receipt.target().equals(target.getNativeEvidenceTarget()),
			"native ordinary attack did not damage the requested spawn");
		if (observe)
		{
			while (evidence.lastBasicAttack() == priorBasic && System.nanoTime() < until) { Thread.sleep(10); }
			final var basic = evidence.lastBasicAttack();
			check(basic != null && basic != priorBasic && basic.hp() == receipt.hp(), "ordinary positive HP write did not yield a typed native witness");
			check(basic.action().profile() == PROFILE && basic.action().weaponObjectId() == actor.getActiveWeaponInstance().getObjectId()
				&& basic.action().episode().spawn() == receipt.target().spawnGeneration()
				&& basic.action().ammunitionId() == (arrows == null ? 0 : BONE_ARROW)
				&& basic.action().ammunitionSpent() == (arrows == null ? 0 : 1), "native witness lost owner, weapon, spawn or ammunition identity");
			return basic;
		}
		check(evidence.lastBasicAttack() == null && evidence.basicAttackMisses() == 0, "default OFF still collected native basic evidence");
		return null;
	}

	private static void check(boolean condition, String message)
	{
		if (!condition) { throw new AssertionError(message); }
	}
}
