package org.l2jmobius.gameserver.phantoms.player;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.config.NpcConfig;
import org.l2jmobius.gameserver.config.custom.ClassBalanceConfig;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.data.xml.SkillTreeData;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.conditions.ConditionGameTime;
import org.l2jmobius.gameserver.model.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.itemcontainer.Inventory;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.L2jCombatBackend;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatExperience;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatContextCatalog;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatMode;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatStockLoadout;
import org.l2jmobius.gameserver.phantoms.combat.PhantomMatchedOpening049Checks;
import org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatAdvisor047Checks;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimPublication050Checks;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSimCompatibility052Checks;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalDecision;
import org.l2jmobius.gameserver.phantoms.player.PhantomPickup109Checks.Managed;

/** Genuine DB-free Player/NPC selection and execution against a previously exported matched comparison. */
final class PhantomMatchedNative049Checks
{
	private static final int X = 7050, Y = 3711, PROFILE = 49;
	private static final String MATCHED = "phantom.combat.sim049";
	private record Recipe(int plan, int index, PlayerClass profession, int level, int item, int npc, String fingerprint) { }
	private record Probe(Recipe recipe, PhantomMatchedOpening049Checks.ProbePin pin) { }
	private record Openings(int stock, List<Integer> alternatives) { }

	private PhantomMatchedNative049Checks() { }

	static void run(Path root, String pin, String stock, boolean search) throws Exception
	{
		run(root, root.resolve("combat-training/export").resolve(pin + ".matched-sim"), pin, stock, search, null);
	}

	static void replay(Path root, Path publication, String stock, int profession, int level, int item, int npc) throws Exception
	{
		final String name = publication.getFileName().toString();
		check(name.matches("[a-f0-9]{64}\\.matched-sim"), "049 replay needs an exact pinned file name");
		run(root, publication, name.substring(0, 64), stock, false,
			new Recipe(-1, -1, PlayerClass.getPlayerClass(profession), level, item, npc, ""));
	}

	private static void run(Path root, Path publication, String pin, String stock, boolean search, Recipe replay) throws Exception
	{
		final var datapack = Path.of(".").toRealPath();
		final Path source = publication.toRealPath();
		check(root.isAbsolute() && root.equals(root.toRealPath()) && datapack.startsWith(root)
			&& Files.isRegularFile(root.resolve(".codex-owned.json")) && Files.isRegularFile(source) && source.startsWith(root)
			&& !DatabaseFactory.isInitialized(), "049 native A/B requires an isolated fresh owned lane and the real matched export");
		final boolean fence = Boolean.getBoolean("phantom.test.sim050.fence");
		final String compatibility = System.getProperty("phantom.test.sim052.follow");
		final Path dist = datapack.getParent();
		check(!fence && compatibility == null || replay != null && dist.endsWith("dist") && datapack.endsWith("game"), "FOLLOW requires canonical shadow replay");
		final Path lane = fence || compatibility != null ? dist.resolve("learned")
			: search || replay != null ? Files.createTempDirectory(root, search ? "native-ab-probe-" : "native-ab-replay-") : root;
		final Path directory = lane.resolve("combat-v2");
		check(!Files.exists(directory), "049 native A/B requires a fresh isolated V2 store");
		if (replay != null)
		{
			final Path export = Files.createDirectories(lane.resolve("combat-training/export"));
			Files.copy(source, export.resolve(source.getFileName()));
		}
		NpcConfig.load();
		ClassBalanceConfig.load();
		PhantomPickup109Checks.loadRecallDatapack(root.resolve("geo"));
		final var geo = GeoEngine.getInstance();
		check(geo.hasGeo(X, Y), "049 fixture misses the exact melee geodata");
		final int z = geo.getHeight(X, Y, -2640);
		final var known = replay == null ? new Recipe(0, 1, PlayerClass.WARRIOR, 22, 2499, 18320, "") : replay;
		final Probe probe = search ? search(root, lane, datapack, source, pin, stock, z) :
			new Probe(known, new PhantomMatchedOpening049Checks.ProbePin(pin, stock));
		check(probe != null, "No qualified, native near-utility fixture in the bounded stock search");
		final var recipe = probe.recipe();
		final var handoff = fence ? PhantomSimPublication050Checks.prepareNativeFixture(dist, lane.resolve("combat-training/export"), pin, stock) : null;
		System.out.printf("049 CONTROL class=%d level=%d item=%d npc=%d fixture=%s sha=%s%n",
			recipe.profession().getId(), recipe.level(), recipe.item(), recipe.npc(), recipe.fingerprint(), probe.pin().sha());
		System.out.println("049 NATIVE_CODE_SOURCE " + PhantomTacticalDecision.class.getProtectionDomain().getCodeSource().getLocation());
		System.setProperty("phantom.combat.knowledgeV2.shadow", "true");
		System.setProperty("phantom.combat.knowledgeV2.directory", directory.toString());
		System.setProperty("phantom.combat.knowledgeV2.decisionMode", "OFF");
		if (compatibility != null && Boolean.getBoolean("phantom.test.sim052.probe"))
		{
			probeCompatible(datapack, source, compatibility, pin, stock, z);
			return;
		}
		int stockAction = -1;
		Predicate<Skill> enabled = _ -> true;
		for (String mode : List.of("OFF", "SHADOW", "ADVISE"))
		{
			System.setProperty(MATCHED, mode.equals("OFF") ? "OFF" : mode + ":" + probe.pin().sha() + ":" + probe.pin().stock());
			if (fence && mode.equals("ADVISE")) { System.setProperty(MATCHED + ".follow", handoff.configuration()); }
			if (compatibility != null && !mode.equals("OFF")) { System.setProperty(MATCHED + ".follow", compatibility); }
			PhantomCombatExperience.start(datapack);
			try (var managed = new Managed(recipe.profession(), PROFILE);
				var outbound = managed.player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512)))
			{
				final var actor = managed.player;
				equip(actor, recipe);
				final var target = new Monster(NpcData.getInstance().getTemplate(recipe.npc()));
				target.disableCoreAI(true);
				if (compatibility != null && mode.equals("OFF"))
				{
					final var contenders = PhantomSimCompatibility052Checks.pairedDistances(datapack, source, actor, target, X, Y, z);
					// Exercise the real stock chooser with the real course contenders enabled by the caller.
					enabled = skill -> contenders.contains(skill.getId());
				}
				actor.setOnlineStatus(true, false);
				actor.spawnMe(X, Y, z);
				target.spawnMe(X + (compatibility == null ? 8 : 12), Y, z);
				try
				{
					actor.setTarget(target);
					actor.fullRestore();
					target.fullRestore();
					actor.getStatus().stopHpMpRegeneration();
					target.getStatus().stopHpMpRegeneration();
					if (compatibility != null) { actor.setAutoPlayingRegistration(true); }
					PhantomNativeCombatAdvisor047Checks.refresh();
					final var choice = pick(actor, target, mode.equals("ADVISE"), true, enabled);
					check(choice != null, "049 no bounded stock decision in " + mode);
					final int first = choice.decision().first().id();
					System.out.printf("049 NATIVE mode=%s action=%d advised=%s hp=%.3f mp=%.3f targetHp=%.3f%n",
						mode, first, choice.matchedAdvised(), actor.getCurrentHp(), actor.getCurrentMp(), target.getCurrentHp());
					if (mode.equals("OFF")) { stockAction = first; }
					if (mode.equals("SHADOW"))
					{ check(first == stockAction && !choice.matchedAdvised(), "SHADOW changed the stock choice"); }
					if (mode.equals("ADVISE"))
					{
						PhantomNativeCombatAdvisor047Checks.refresh();
						final var status = Files.readString(directory.resolve("runtime-status.json"));
						if (!choice.matchedAdvised()) { System.out.println(status.strip()); }
						check(choice.matchedAdvised() && first != stockAction, "exact old export did not change a legal native action");
						final double mp = actor.getCurrentMp(), enemyHp = target.getCurrentHp();
						actor.setCurrentMp(mp - 1);
						check(!choice.current(actor, target), "SIM accepted changed resources");
						actor.setCurrentMp(mp);
						target.setCurrentHp(enemyHp - 1);
						check(!choice.current(actor, target), "SIM accepted an already-damaged target");
						target.setCurrentHp(enemyHp);
						final var held = actor.getActiveWeaponInstance();
						actor.getInventory().unEquipItemInSlot(Inventory.PAPERDOLL_RHAND);
						check(!choice.current(actor, target), "SIM accepted an unequipped weapon");
						actor.getInventory().equipItem(held);
						actor.refreshExpertisePenalty();
						final Skill cooldown = actor.getKnownSkill(choice.attack() ? stockAction : first);
						if (cooldown != null)
						{
							actor.disableSkill(cooldown, 2000);
							check(!choice.current(actor, target), "SIM accepted changed skill reuse");
							actor.enableSkill(cooldown);
						}
						if (handoff == null)
						{
							execute(actor, target, choice, managed);
							if (compatibility != null)
							{
								PhantomSimCompatibility052Checks.observeNativeReceipt(actor);
								PhantomNativeCombatAdvisor047Checks.refresh();
								final String telemetry = Files.readString(directory.resolve("runtime-status.json"));
								check(telemetry.contains("VERIFIED_STOCK_MODEL_POLICY_052")
									&& telemetry.contains("\"lastCompatibleSource\":{\"distance\":8,\"rowProof\":")
									&& telemetry.matches("(?s).*\"COMPATIBLE_HIT\":[1-9].*\"COMPATIBLE_SUBMITTED\":[1-9].*\"COMPATIBLE_APPLIED\":1.*"),
									"052 native action was not attributed to the compatible route");
							}
						}
						else
						{
							handoff.switchGeneration();
							check(!choice.current(actor, target), "v2 choice remained current after the v3 switch");
							final var replanned = pick(actor, target, true, true, _ -> true);
							check(replanned != null && replanned.matchedAdvised() && replanned.decision().first().id() == first, "v3 replan lost the same legal action");
							execute(actor, target, replanned, managed);
							PhantomNativeCombatAdvisor047Checks.refresh();
							final String telemetry = Files.readString(directory.resolve("runtime-status.json"));
							check(telemetry.contains("\"GENERATION_CHANGED\":1") && telemetry.matches("(?s).*\"PREFILTER_MATCH\":[1-9].*\"PROPOSED\":[1-9].*\"SUBMITTED\":[1-9].*"),
								"typed decision funnel did not classify the native fence and submission");
							System.out.println("050 native generation fence and replan: PASS");
						}
					}
					check(managed.scope.firstNativeIncident() == null && !DatabaseFactory.isInitialized(), "native fixture escaped its owner");
				}
				finally
				{
				if (compatibility != null) { actor.setAutoPlayingRegistration(false); }
					actor.abortCast();
					actor.abortAttack();
					actor.getAI().setIntention(Intention.IDLE);
					target.deleteMe();
					actor.setOnlineStatus(false, false);
					actor.decayMe();
					actor.getInventory().deleteMe();
				}
			}
			finally { PhantomCombatExperience.stop(); }
		}
		System.out.println("049 native matched A/B and actual dispatch receipt: PASS");
	}

	private static void probeCompatible(Path datapack, Path publication, String follow, String pin, String stock, int z) throws Exception
	{
		System.setProperty(MATCHED, "ADVISE:" + pin + ":" + stock);
		System.setProperty(MATCHED + ".follow", follow);
		PhantomCombatExperience.start(datapack);
		try
		{
			PhantomNativeCombatAdvisor047Checks.refresh();
			int tried = 0;
			for (var row : PhantomSimCompatibility052Checks.nativeRows(publication))
			{
				tried++;
				final var profession = PlayerClass.getPlayerClass(row.profession());
				try (var managed = new Managed(profession, PROFILE);
					var outbound = managed.player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512)))
				{
					final var actor = managed.player;
					final var target = new Monster(NpcData.getInstance().getTemplate(row.npc()));
					target.disableCoreAI(true);
					try
					{
						equip(actor, new Recipe(-1, -1, profession, row.level(), row.item(), row.npc(), ""));
						actor.setOnlineStatus(true, false);
						actor.spawnMe(X, Y, z);
						target.spawnMe(X + 12, Y, z);
						actor.setTarget(target);
						actor.fullRestore();
						target.fullRestore();
						actor.setAutoPlayingRegistration(true);
						final var choice = pick(actor, target, true, true, skill -> row.actions().contains(skill.getId()), 6);
						if (choice != null && choice.matchedAdvised())
						{
							System.out.printf("052 NATIVE CANDIDATE %d %d %d %d action=%d tried=%d%n",
								row.profession(), row.level(), row.item(), row.npc(), choice.decision().first().id(), tried);
							return;
						}
					}
					finally
					{
						actor.setAutoPlayingRegistration(false);
						target.deleteMe();
						actor.setOnlineStatus(false, false);
						actor.decayMe();
						actor.getInventory().deleteMe();
					}
				}
			}
			throw new AssertionError("No stock-legal utility candidate in " + tried + " real upper-band rows");
		}
		finally { PhantomCombatExperience.stop(); }
	}

	private static Probe search(Path root, Path lane, Path datapack, Path legacy, String oldPin, String stock, int z) throws Exception
	{
		final var history = root.resolve("trainer-corpus");
		final var proposals = new HashMap<Integer, String[]>();
		for (String row : Files.readAllLines(history.resolve("proposals.tsv")))
		{
			final var fields = row.split("\t");
			if (fields[0].equals("GRADED")) { proposals.put(Integer.parseInt(fields[1]), fields); }
		}
		final var inherited = new HashSet<String>();
		for (String row : Files.readAllLines(history.resolve("adaptive-049/plan.tsv")))
		{
			if (row.startsWith("F\t")) { inherited.add(row.split("\t")[3]); }
		}
		final List<Path> plans;
		try (var paths = Files.list(history.resolve("plans")))
		{ plans = paths.filter(path -> path.getFileName().toString().endsWith(".plan")).sorted().toList(); }
		final var generator = new PhantomCombatScenarioGenerator(PhantomCombatContextCatalog.load(datapack));
		int examined = 0, near = 0;
		for (Path path : plans)
		{
			final var lines = Files.readAllLines(path);
			final var header = lines.getFirst().split("\t");
			if (!header[2].equals("GRADED")) { continue; }
			for (String row : lines)
			{
				if (!row.startsWith("C\t")) { continue; }
				final var fields = row.split("\t");
				final int index = Integer.parseInt(fields[1]);
				final var proposal = proposals.get(index);
				if (proposal == null || proposal[2].equals("SELF_BUFF") || inherited.contains(fields[4])) { continue; }
				final var profession = PlayerClass.getPlayerClass(Integer.parseInt(proposal[3]));
				final var recipe = new Recipe(Integer.parseInt(header[1]), index, profession, Integer.parseInt(proposal[5]),
					Integer.parseInt(fields[2]), Integer.parseInt(fields[3]), fields[4]);
				final var weapon = PhantomCombatStockLoadout.variants(PhantomCombatStockLoadout.expertiseAt(profession, recipe.level())).stream()
					.filter(variant -> variant.itemId() == recipe.item() && !variant.weapon().isRange()).findFirst().orElse(null);
				if (weapon == null) { continue; }
				if (++examined > 160) { System.out.printf("049 PROBE checked=%d near=%d%n", examined - 1, near); return null; }
				final var outcome = probeOpenings(recipe, z);
				if (outcome == null) { continue; }
				near++;
				final org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScalarTraining.Fixture fixture;
				try
				{
					fixture = ConditionGameTime.withStockCaptureNight(false, () -> StockCombatTrainingCapture.capture(generator,
						null, profession.getId(), recipe.level(), weapon, recipe.npc(), false, null)).solo();
				}
				catch (IllegalArgumentException unavailable) { continue; }
				if (!fixture.fingerprint().equals(recipe.fingerprint()) || fixture.skills().size() >= 6 || fixture.skills().isEmpty()) { continue; }
				final var actual = fixture.skills().stream().mapToInt(skill -> skill.id()).boxed().toList();
				if (outcome.stock() != 0 && !actual.contains(outcome.stock())) { continue; }
				final var alternatives = outcome.alternatives().stream().filter(id -> id == 0 || actual.contains(id)).toList();
				if (alternatives.isEmpty()) { continue; }
				final var proof = PhantomMatchedOpening049Checks.prove(lane, datapack, legacy, oldPin, stock, recipe.plan(), index,
					fixture, alternatives, outcome.stock());
				if (proof != null)
				{
					System.out.printf("049 PROBE checked=%d near=%d recipe=%d stock=%d candidates=%s%n", examined, near, index, outcome.stock(), alternatives);
					return new Probe(recipe, proof);
				}
			}
		}
		System.out.printf("049 PROBE checked=%d near=%d%n", examined, near);
		return null;
	}

	private static Openings probeOpenings(Recipe recipe, int z) throws Exception
	{
		try (var managed = new Managed(recipe.profession(), PROFILE);
			var outbound = managed.player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512)))
		{
			final var actor = managed.player;
			equip(actor, recipe);
			final var target = new Monster(NpcData.getInstance().getTemplate(recipe.npc()));
			target.disableCoreAI(true);
			actor.setOnlineStatus(true, false);
			actor.spawnMe(X, Y, z);
			target.spawnMe(X + 8, Y, z);
			try
			{
				actor.setTarget(target);
				actor.fullRestore();
				target.fullRestore();
				final var baseline = pick(actor, target, false, true, _ -> true);
				if (baseline == null || baseline.decision().first().id() < 0) { return null; }
				final var first = baseline.decision().first();
				final var close = new ArrayList<Integer>();
				for (int id : java.util.stream.IntStream.concat(java.util.stream.IntStream.of(0),
					actor.getAllSkills().stream().filter(Skill::isDamage).mapToInt(Skill::getId)).distinct().sorted().toArray())
				{
					if (first.id() == id) { continue; }
					final var alternative = pick(actor, target, false, id == 0, skill -> skill.getId() == id);
					if (alternative != null && PhantomMatchedOpening049Checks.closeOpening(actor.getCurrentHp(), actor.getMaxHp(),
						actor.getCurrentMp(), actor.getMaxMp(), target.getMaxHp(), first, alternative.decision().first()))
					{ close.add(id); }
				}
				return close.isEmpty() ? null : new Openings(first.id(), List.copyOf(close));
			}
			finally
			{
				target.deleteMe();
				actor.setOnlineStatus(false, false);
				actor.decayMe();
				actor.getInventory().deleteMe();
			}
		}
	}

	private static void equip(Player actor, Recipe recipe) throws Exception
	{
		equipStock(actor, recipe.profession(), recipe.level(), recipe.item());
	}

	static void equipStock(Player actor, PlayerClass profession, int level, int weaponId) throws Exception
	{
		StockCombatTrainingCapture.setupStockActor(actor, level);
		SkillTreeData.getInstance().getAllAvailableSkills(actor, profession, false, true, false).stream()
			.filter(Objects::nonNull).sorted(Comparator.comparingInt(Skill::getId).thenComparingInt(Skill::getLevel))
			.forEach(skill -> actor.addSkill(skill, false));
		final var weapon = new Item(weaponId) { @Override public void updateDatabase(boolean force) { } };
		check(weapon.getTemplate().checkCondition(actor, actor, false)
			&& actor.getInventory().addItem(ItemProcessType.REWARD, weapon, actor, null) == weapon, "049 exact stock gear unavailable");
		actor.getInventory().equipItem(weapon);
		actor.refreshExpertisePenalty();
		check(actor.getActiveWeaponInstance() == weapon, "049 native slot admission rejected the stock item");
	}

	static PhantomTacticalDecision.Choice pick(Player actor, Monster target, boolean advise, boolean basic, Predicate<Skill> filter)
	{
		return pick(actor, target, advise, basic, filter, advise ? 64 : 12);
	}

	private static PhantomTacticalDecision.Choice pick(Player actor, Monster target, boolean advise, boolean basic, Predicate<Skill> filter, int attempts)
	{
		PhantomTacticalDecision.Choice observed = null;
		for (int attempt = 0; attempt < attempts; attempt++)
		{
			final var choice = PhantomTacticalDecision.choose(actor, target, false, basic, skill -> filter.test(skill)
				&& L2jCombatBackend.supportsPveSkill(actor, skill, skill.isMagic() ? PhantomCombatMode.RANGED_MAGIC : PhantomCombatMode.MELEE_PHYSICAL),
				_ -> null, false, false, PROFILE, true);
			if (choice == null || choice.decision().budgetLimited() || choice.experimental() || !choice.current(actor, target)) { continue; }
			observed = choice;
			if (!advise || choice.matchedAdvised()) { return choice; }
		}
		return observed;
	}

	private static void execute(Player actor, Monster target, PhantomTacticalDecision.Choice choice, Managed managed) throws Exception
	{
		final var evidence = managed.scope.evidence();
		final var prior = evidence.lastDamage();
		final long deadline = System.nanoTime() + Duration.ofSeconds(8).toNanos();
		while (System.nanoTime() < deadline && evidence.lastDamage() == prior)
		{
			if (!actor.isAttackingOrCastingNow())
			{
				check(choice.dispatchMatched(() ->
				{
					check(choice.current(actor, target), "accepted advice was no longer legal at native dispatch");
					if (choice.attack())
					{
						actor.getAI().setIntention(Intention.ATTACK, target);
						actor.getAI().setIntention(Intention.IDLE);
					}
					else
					{
						final var skill = choice.skill();
						check(L2jCombatBackend.nativePveSkillReady(actor, target, skill)
							&& PhantomTacticalDecision.observeCast(actor, target, choice, () -> actor.useMagic(skill, false, true)),
							"native selected skill refused dispatch");
					}
					PhantomTacticalDecision.submitted("049-isolated-native", PROFILE, actor, target, choice);
					return true;
				}, false), "generation fence denied current advice");
			}
			Thread.sleep(10);
		}
		final var receipt = evidence.lastDamage();
		check(receipt != null && receipt != prior && receipt.actorObjectId() == actor.getObjectId()
			&& receipt.epoch() == managed.scope.epoch() && receipt.target().equals(target.getNativeEvidenceTarget()) && receipt.hp() > 0
			&& (choice.attack() ? receipt.skill() == null : receipt.skill() != null && receipt.skill().skillId() == choice.skill().getId()
				&& receipt.skill().skillLevel() == choice.skill().getLevel()), "native HP receipt did not prove the matched choice");
		System.out.printf("049 NATIVE_RECEIPT action=%d sequence=%d spawn=%d hpLoss=%.3f%n",
			choice.decision().first().id(), receipt.sequence(), receipt.target().spawnGeneration(), receipt.hp());
	}

	private static void check(boolean condition, String message)
	{
		if (!condition) { throw new AssertionError(message); }
	}
}
