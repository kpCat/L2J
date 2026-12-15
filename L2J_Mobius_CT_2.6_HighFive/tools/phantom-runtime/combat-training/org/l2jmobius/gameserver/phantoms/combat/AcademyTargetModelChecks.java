package org.l2jmobius.gameserver.phantoms.combat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.ai.AttackableAI;
import org.l2jmobius.gameserver.config.GeneralConfig;
import org.l2jmobius.gameserver.config.custom.ClassBalanceConfig;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.WorldObject;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.actor.holders.creature.EffectList.AbnormalSlot;
import org.l2jmobius.gameserver.model.effects.EffectType;
import org.l2jmobius.gameserver.model.item.enums.ShotType;
import org.l2jmobius.gameserver.model.itemcontainer.Inventory;
import org.l2jmobius.gameserver.model.skill.BuffInfo;
import org.l2jmobius.gameserver.model.skill.CommonSkill;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.enums.SkillFinishType;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Compares the evaluator with stock target handlers on real, private native parties. */
public final class AcademyTargetModelChecks
{
	public static void main(String[] args)
	{
		int exit = 1;
		try
		{
			run(args);
			exit = 0;
		}
		catch (Exception | LinkageError | AssertionError failure) { failure.printStackTrace(System.err); }
		finally
		{
			ThreadPool.shutdown();
			System.exit(exit);
		}
	}

	private static void run(String[] args) throws Exception
	{
		final String mode = args.length == 5 ? args[4] : "";
		if (args.length != 4 && !mode.equals("--heal") && !mode.equals("--status") && !mode.equals("--abnormal-slot")
			&& !mode.equals("--duration") && !mode.equals("--area") && !mode.equals("--direct-composition") && !mode.equals("--effect-point")
			&& !mode.equals("--effect-point-source") && !mode.equals("--effect-point-linked") && !mode.equals("--zone-admission")
			&& !mode.equals("--toggle-entry") && !mode.equals("--expertise-book")
			|| !Boolean.getBoolean("phantom.academy.standalone"))
		{ throw new IllegalArgumentException("Usage: AcademyTargetModelChecks <owned run> <geo subdirectory> <engine SHA> <stock SHA> [--heal|--status|--abnormal-slot|--duration|--area|--direct-composition|--effect-point|--effect-point-source|--effect-point-linked|--zone-admission|--toggle-entry|--expertise-book]"); }
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final Path game = AcademyCampaign.plain(Path.of("."));
		final Path geo = AcademyCampaign.plain(Path.of(args[1]));
		if (!game.startsWith(root) || game.equals(root) || !geo.startsWith(root) || geo.equals(root)
			|| !AcademyKnowledge.enginePin().equals(args[2]) || !AcademyKnowledge.stockPin(game, true).equals(args[3]))
		{ throw new IllegalArgumentException("ACADEMY_072_TARGET_INPUT_PIN"); }
		final boolean linkedThreat = mode.equals("--effect-point-linked");
		final var threatLaw = mode.equals("--effect-point") || linkedThreat ? AcademyStockThreat072.load() : null;
		final var threatSource = mode.equals("--effect-point-source") ? AcademyStockThreat072.sourcePin() : null;
		System.setProperty("phantom.academy.root", root.toString());
		AcademyActors.bootstrap(game, geo);
		final var baseline = new AcademyActors.WorldBaseline();
		String threatProof = null;
		String zoneProof = null;
		String toggleProof = null;
		if (mode.equals("--expertise-book"))
		{
			final int warrior = checkExpertiseBook(PlayerClass.WARRIOR, 39, 950621L);
			final int duelist = checkExpertiseBook(PlayerClass.DUELIST, 79, 950629L);
			require(warrior > 0 && duelist > warrior, "independent stock class books use different acquired grades");
		}
		else if (mode.equals("--toggle-entry"))
		{
			final String environment = String.join("\t", args[2], args[3], AcademyOrdinaryGeometry.fingerprint(geo));
			toggleProof = String.join("\n", AcademyStockToggle072.SCHEMA, environment + "\t" + AcademyStockToggle072.authority(environment),
				checkToggleEntry(PlayerClass.WARRIOR, 39, 256, 944017L),
				checkToggleEntry(PlayerClass.ADVENTURER, 79, 60, 944023L)) + "\n";
		}
		else if (mode.equals("--zone-admission"))
		{
			final String environment = String.join("\t", args[2], args[3], AcademyOrdinaryGeometry.fingerprint(geo));
			final var guard = AcademyInitialZoneAdmission072.load(game, environment);
			zoneProof = String.join("\n", AcademyInitialZoneAdmission072.SCHEMA, environment + "\t" + guard.authority(),
				checkZoneAdmission(guard, PlayerClass.CLERIC, 39, 9057, 943879L),
				checkZoneAdmission(guard, PlayerClass.DUELIST, 79, 9058, 943891L)) + "\n";
		}
		else if (mode.equals("--heal"))
		{
			checkHealing(PlayerClass.CLERIC, PlayerClass.WARRIOR, 39);
			checkHealing(PlayerClass.CARDINAL, PlayerClass.DUELIST, 79);
		}
		else if (mode.equals("--status"))
		{
			checkContinuous(39, false);
			checkContinuous(79, true);
		}
		else if (mode.equals("--abnormal-slot"))
		{
			checkAbnormalSlot(false);
			checkAbnormalSlot(true);
		}
		else if (mode.equals("--duration"))
		{
			checkDuration(false);
			checkDuration(true);
		}
		else if (mode.equals("--area"))
		{
			checkArea(false);
			checkArea(true);
		}
		else if (mode.equals("--direct-composition"))
		{
			checkDirectComposition(false);
			checkDirectComposition(true);
		}
		else if (mode.equals("--effect-point"))
		{
			threatProof = String.join("\n", AcademyStockThreat072.SCHEMA,
				String.join("\t", args[2], args[3], AcademyOrdinaryGeometry.fingerprint(geo), threatLaw.sourcePin()),
				checkEffectPoint(threatLaw, PlayerClass.CLERIC, 39, 803273L),
				checkEffectPoint(threatLaw, PlayerClass.CARDINAL, 79, 803293L)) + "\n";
		}
		else if (linkedThreat)
		{
			threatProof = String.join("\n", AcademyStockThreat072.LINKED_SCHEMA,
				String.join("\t", args[2], args[3], AcademyOrdinaryGeometry.fingerprint(geo), AcademyStockThreat072.linkedSourcePin()),
				checkLinkedEffectPoint(threatLaw, true, 934433L), checkLinkedEffectPoint(threatLaw, false, 934441L)) + "\n";
		}
		else if (threatSource != null)
		{
			threatProof = String.join("\n", AcademyStockThreat072.SOURCE_SCHEMA,
				String.join("\t", args[2], args[3], AcademyOrdinaryGeometry.fingerprint(geo), threatSource),
				checkNpcEffectPoint(20292, 20, 2, 1, 934403L), checkNpcEffectPoint(20657, 64, 6, 2, 934409L)) + "\n";
		}
		else
		{
			checkParty(2, false);
			checkParty(9, true);
		}
		AcademyActors.requireIdle(baseline);
		StockCombatTrainingCapture.requireDatabaseFree();
		if (zoneProof != null) { AcademyCourseStorage.seal(root.resolve("stock-zone-admission-parity.tsv"), zoneProof, 4096); }
		if (toggleProof != null) { AcademyCourseStorage.seal(root.resolve("stock-toggle-entry-parity.tsv"), toggleProof, 4096); }
		if (mode.equals("--area")) { writeAreaRanks(root, args[2], args[3]); }
		if (threatProof != null)
		{
			final var name = linkedThreat ? "stock-effect-point-linked-parity.tsv"
				: threatSource == null ? "stock-effect-point-parity.tsv" : "stock-effect-point-source-parity.tsv";
			AcademyCourseStorage.seal(root.resolve(name), threatProof, 4096);
		}
	}

	private static int checkExpertiseBook(PlayerClass profession, int level, long seed) throws Exception
	{
		try (var scene = AcademyActors.open("coliseum", new int[] { profession.getId() }, new int[0], level, 1, seed, "good",
			0, 36, null, "ordinary", false))
		{
			final var actor = scene.left().getFirst();
			final var rank = actor.getKnownSkill(CommonSkill.EXPERTISE.getId());
			final var grade = AcademyMechanisticModel.preparedExpertise(profession, level, rank);
			require(grade.isPresent() && actor.getExpertiseLevel() == grade.getAsInt()
				&& AcademyMechanisticModel.preparedExpertise(profession, 1, rank).isEmpty(),
				"native class book agrees with the stock entitlement and rejects a mismatched level");
			System.out.printf("ACADEMY_STOCK_ACQUIRED_EXPERTISE_PARITY\t%s\t%d\t%d\t%d%n", profession, level, seed, grade.getAsInt());
			return grade.getAsInt();
		}
	}

	private static String checkToggleEntry(PlayerClass profession, int level, int skill, long seed) throws Exception
	{
		try (var scene = AcademyActors.open("coliseum", new int[] { profession.getId() }, new int[0], level, 1, seed, "good",
			0, 36, null, "ordinary", false))
		{
			final var actor = scene.left().getFirst();
			scene.monsters().getFirst().disableCoreAI(true);
			final var rank = AcademyTactics.trainingSkill(actor, skill);
			final var inactive = AcademyStockToggle072.atNativeEntry(actor, rank);
			require(inactive == AcademyStockToggle072.Entry.DISPATCH_IF_ADMITTED
				&& AcademyInitialComposition072.lifecycleOrder(rank, AcademyMechanics.bindings(rank))
					.startsWith(AcademyInitialComposition072.LIFECYCLE_ORDER), "conditional stock toggle program for the learned exact rank");
			final boolean[] issued = { false };
			PlayerNativeWork.run(actor, "ACADEMY_TOGGLE_NATIVE_ENTRY", () -> issued[0] = actor.useMagic(rank, false, false));
			require(issued[0], "native initial toggle cast issued");
			final long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
			while ((!actor.isAffectedBySkill(skill) || actor.isCastingNow()) && System.nanoTime() < end) { Thread.sleep(20); }
			final var active = AcademyStockToggle072.atNativeEntry(actor, rank);
			require(!actor.isCastingNow() && active == AcademyStockToggle072.Entry.REMOVE_EXISTING_EFFECTS, "actual toggle attachment");
			PlayerNativeWork.run(actor, "ACADEMY_TOGGLE_NATIVE_REMOVAL", () -> issued[0] = actor.useMagic(rank, false, false));
			require(!issued[0] && !actor.isAffectedBySkill(skill)
				&& AcademyStockToggle072.atNativeEntry(actor, rank) == inactive, "second command removes the actual toggle");
			final String row = String.join("\t", profession.name(), Long.toString(seed), rank.getId() + ":" + rank.getLevel(),
				inactive.name(), "NATIVE_ATTACHMENT", active.name(), "NATIVE_REMOVAL");
			System.out.println("ACADEMY_STOCK_TOGGLE_ENTRY_PARITY\t" + row);
			return row;
		}
	}

	private static String checkZoneAdmission(AcademyInitialZoneAdmission072 guard, PlayerClass profession, int level, int skill, long seed)
		throws Exception
	{
		final String arena = "coliseum";
		final var rank = AcademyMechanisticModel.rank(skill, 1);
		final var excluded = guard.exclusion(arena, rank);
		final var venue = org.l2jmobius.gameserver.phantoms.player.AcademyArena.stockZone(arena);
		require(!excluded.isEmpty() && venue != null, "independent ordinary exclusion inside the scoped stock arena");
		try (var scene = AcademyActors.open(arena, new int[] { profession.getId() }, new int[0], level, 1, seed, "good",
			0, 36, null, "ordinary", false))
		{
			final var owner = scene.left().getFirst();
			require(!owner.isGM() && !owner.isFakePlayer() && venue.isInsideZone(owner), "actual nonexempt actor in stock arena");
			final var absent = new org.l2jmobius.gameserver.model.conditions.ConditionPlayerInsideZoneId(excluded);
			final var available = new org.l2jmobius.gameserver.model.conditions.ConditionPlayerInsideZoneId(java.util.Set.of(venue.getId()));
			require(!absent.testImpl(owner, owner, rank, null) && available.testImpl(owner, owner, rank, null)
				&& !rank.checkCondition(owner, owner, false, false), "native named-zone predicate refuses while actual arena inclusion holds");
			final var proof = String.join("\t", arena, Long.toString(seed), skill + ":1", new java.util.TreeSet<>(excluded).toString(),
				"NATIVE_CAST_REFUSED", "NATIVE_ARENA_ZONE_PRESENT");
			System.out.println("ACADEMY_STOCK_ZONE_ADMISSION_PARITY\t" + proof);
			return proof;
		}
	}

	private static String checkLinkedEffectPoint(AcademyStockThreat072.Law law, boolean pet, long seed) throws Exception
	{
		final int level = pet ? 85 : 76;
		final var skill = AcademyMechanisticModel.rank(pet ? 5590 : 4261, pet ? 6 : 8);
		final var summoning = pet ? null : AcademyMechanisticModel.rank(1227, 18);
		final int[] classes = { (pet ? PlayerClass.SAGITTARIUS : PlayerClass.ELEMENTAL_MASTER).getId() };
		try (var scene = AcademyActors.open("coliseum", classes, new int[0], level, 1, seed, "good", pet ? 14064 : 0,
			36, null, "ordinary", !pet, skill, pet, summoning))
		{
			final var owner = scene.left().getFirst();
			final var caster = owner.getSummon();
			final var observer = scene.monsters().getFirst().asAttackable();
			final Creature target = pet ? owner : observer;
			final var targets = skill.getTargetList(caster, false, target);
			require(AcademyStockThreat072.linkedCastSource(caster) && AcademyTactics.legalLinkedRank(owner, caster, skill)
				&& targets.equals(List.of(target)) && caster.isPet() == pet, "exact owners, stock linked ranks and recipients");
			require(!AcademyStockThreat072.linkedCastSource(owner)
				&& !AcademyStockThreat072.linkedCastSource(observer), "source contract refuses nonlinked actors");
			observer.disableCoreAI(true);
			PlayerNativeWork.run(owner, List.of(caster, observer), "ACADEMY_LINKED_EFFECT_POINT_PREPARE", () ->
			{
				owner.setCurrentHp(owner.getMaxRecoverableHp() * .5);
				observer.addDamageHate(caster, 0, 203);
				observer.getAI().setIntention(org.l2jmobius.gameserver.ai.Intention.ATTACK, owner);
				observer.setTarget(owner);
				owner.setTarget(target);
				caster.setTarget(target);
			});
			final var before = AcademyStockThreat072.current(caster, observer);
			final var ownerBefore = AcademyStockThreat072.current(owner, observer);
			final var expected = (pet ? AcademyStockThreat072.seen(law, skill, caster, observer, targets, target)
				: AcademyStockThreat072.direct(law, skill, caster, observer)).orElseThrow();
			require(before.present() && expected.hate() > before.hate(), "nonzero local stock hate prediction");
			final var roster = java.util.Set.<Creature>of(owner, caster, observer);
			try (var trace = AcademyEffectTrace.open(owner.getNativeWorkOwner(), caster, target, skill, roster, AcademyActions::arenaPath))
			{
				final boolean[] issued = { false };
				PlayerNativeWork.run(owner, List.of(caster, observer), "ACADEMY_LINKED_EFFECT_POINT_CAST",
					() -> issued[0] = caster.useMagic(skill, false, false));
				require(issued[0], "stock linked cast dispatched");
				final long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
				while ((!trace.primaryCastFinished() || trace.impact().settlement() == null) && System.nanoTime() < end) { Thread.sleep(20); }
				final String phase = pet ? "SKILL_SEEN" : "CAST_TARGET";
				final var writes = trace.atoms().stream().filter(atom -> atom.handler().equals("EffectPoint")).toList();
				require(trace.primaryCastFinished() && trace.impact().settlement() != null && writes.size() == 1,
					"one attributed write for the finished linked cast: " + writes);
				final var write = writes.getFirst();
				require(write.ownerId() == owner.getObjectId() && write.ownerEpoch() == owner.getNativeWorkOwner().epoch()
					&& write.sourceId() == caster.getObjectId() && write.targetId() == observer.getObjectId()
					&& write.instanceId() == caster.getInstanceId() && write.skillId() == skill.getId() && write.rank() == skill.getLevel()
					&& write.phase().equals(phase) && write.before() == before.hate() && write.after() == expected.hate()
					&& AcademyStockThreat072.current(owner, observer).equals(ownerBefore), "stock write belongs to the linked actor");
				final var result = String.join("\t", pet ? "PET" : "SERVITOR", Long.toString(seed), skill.getId() + ":" + skill.getLevel(), phase,
					Integer.toString(owner.getObjectId()), Integer.toString(caster.getObjectId()), Long.toString(before.hate()),
					Long.toString(expected.hate()), Long.toString((long) write.after()));
				System.out.println("ACADEMY_STOCK_EFFECT_POINT_LINKED_PARITY\t" + result);
				return result;
			}
		}
	}

	private static String checkNpcEffectPoint(int template, int level, int rank, int party, long seed) throws Exception
	{
		final int[] classes = new int[party];
		Arrays.fill(classes, PlayerClass.WARRIOR.getId());
		final var actor = new AcademyScenarioSpec.Actor(level, "good");
		final var npc = new AcademyScenarioSpec.Npc(template, level);
		final var cast = AcademyScenarioSpec.NpcCast.healAlly(0, 1, 4065, rank);
		final var setup = new AcademyScenarioSpec(java.util.Collections.nCopies(party, actor), List.of(), List.of(npc, npc),
			"ordinary", List.of(), cast);
		final var recipe = new AcademyCampaign.Recipe("coliseum", classes, new int[0], level, 2, seed, "good", 8, false, seed, setup);
		final var skill = AcademyInitialCurriculum072.npcThreatRank(setup);
		require(skill != null && skill.getEffectPoint() > 0, "known positive EffectPoint on the NPC stock rank");
		final var wrongRank = new AcademyScenarioSpec(setup.left(), setup.right(), setup.npcs(), setup.encounter(), setup.statuses(),
			AcademyScenarioSpec.NpcCast.healAlly(0, 1, skill.getId(), rank + 1));
		require(AcademyInitialCurriculum072.npcThreatRank(wrongRank) == null, "reject a stock rank the source template does not own");
		try (var scene = AcademyActors.open(recipe, 0, 36, null, "ordinary", false, null, false, null))
		{
			final var owner = scene.left().getFirst();
			final var caster = scene.monsters().getFirst();
			final var target = scene.monsters().getLast();
			caster.disableCoreAI(true);
			target.disableCoreAI(true);
			PlayerNativeWork.run(caster, List.of(target), "ACADEMY_NPC_EFFECT_POINT_PREPARE", () ->
			{
				target.setCurrentHp(target.getMaxRecoverableHp() * .5);
				target.addDamageHate(caster, 0, 203);
				target.getAI().setIntention(org.l2jmobius.gameserver.ai.Intention.ATTACK, caster);
				target.setTarget(caster);
				caster.setTarget(target);
			});
			final var hp = target.getCurrentHp();
			final var expected = AcademyStockThreat072.npcLocal(skill, caster, target).orElseThrow();
			require(expected.present() && expected.hate() > 0 && caster.getKnownSkill(skill.getId()) == skill
				&& AttackableAI.canHealClanMember(caster, target, skill) && skill.checkCondition(caster, target, false, false)
				&& skill.getTargetList(caster, false, target).equals(List.of(target)),
				"real NPC ally cast with an existing local hate entry");
			require(AcademyStockThreat072.npcLocal(skill, owner, target).isEmpty(), "player source cannot use the NPC role law");
			final var roster = new java.util.HashSet<Creature>(scene.left());
			roster.addAll(scene.monsters());
			try (var trace = AcademyEffectTrace.openOpponent(owner.getNativeWorkOwner(), caster, target, skill, roster, AcademyActions::arenaPath))
			{
				PlayerNativeWork.run(caster, List.of(owner, target), "ACADEMY_NPC_EFFECT_POINT_CAST", () -> caster.doCast(skill));
				final long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
				while ((!trace.primaryCastFinished() || trace.impact().settlement() == null) && System.nanoTime() < end) { Thread.sleep(20); }
				final var actual = AcademyStockThreat072.current(caster, target);
				final var healed = target.getCurrentHp();
				require(trace.primaryCastFinished() && trace.impact().settlement() != null && healed > hp
					&& expected.equals(actual) && trace.atoms().stream().noneMatch(atom -> atom.handler().equals("EffectPoint")),
					"completed stock NPC heal without either local EffectPoint write");
				final var proof = String.join("\t", Integer.toString(template), Long.toString(seed), skill.getId() + ":" + skill.getLevel(),
					Long.toString(expected.hate()), Long.toString(actual.hate()), Double.toString(hp), Double.toString(healed));
				System.out.println("ACADEMY_STOCK_EFFECT_POINT_SOURCE_PARITY\t" + proof);
				return proof;
			}
		}
	}

	private static String checkEffectPoint(AcademyStockThreat072.Law law, PlayerClass profession, int level, long seed) throws Exception
	{
		try (var scene = AcademyActors.open("coliseum", new int[] { profession.getId(), PlayerClass.WARRIOR.getId() },
			new int[0], level, 1, seed, "good", 0, 36, null, "ordinary", false))
		{
			final var caster = scene.left().getFirst();
			final var ally = scene.left().get(1);
			final var observer = scene.monsters().getFirst().asAttackable();
			final var skills = AcademyTactics.trainingSkills(caster);
			final var gain = skills.stream().filter(skill -> skill.getEffectPoint() > 0
				&& skill.getTargetType() == TargetType.ONE && AcademyMechanisticModel.plainHeal(skill)).findFirst().orElseThrow();
			final var provoke = skills.stream().filter(skill -> skill.getEffectPoint() < 0).findFirst().orElseThrow();
			final String[] proof = new String[1];
			PlayerNativeWork.run(caster, List.of(ally, observer), "ACADEMY_EFFECT_POINT_CHECK", () ->
			{
				final var expected = AcademyStockThreat072.direct(law, provoke, caster, observer).orElseThrow();
				observer.addDamageHate(caster, 0, -provoke.getEffectPoint());
				final var added = AcademyStockThreat072.current(caster, observer);
				require(added.equals(expected) && added.present() && added.hate() > 0, "negative EffectPoint creates native hate");
				final var reduced = AcademyStockThreat072.direct(law, gain, caster, observer).orElseThrow();
				observer.reduceHate(caster, gain.getEffectPoint());
				final var actual = AcademyStockThreat072.current(caster, observer);
				require(actual.equals(reduced) && actual.hate() != added.hate(), "positive direct EffectPoint uses native existing entry");
				observer.getAI().setIntention(org.l2jmobius.gameserver.ai.Intention.ATTACK, caster);
				observer.setTarget(caster);
				final var forecast = AcademyStockThreat072.seen(law, gain, caster, observer, List.of(caster), caster).orElseThrow();
				require(forecast.hate() > actual.hate() && gain.checkCondition(caster, caster, false, false), "lawful visible heal with aggro");
				final var unrelated = AcademyStockThreat072.seen(law, gain, caster, observer, List.of(ally), ally).orElseThrow();
				caster.callSkill(gain, List.of(ally));
				require(unrelated.equals(actual) && unrelated.equals(AcademyStockThreat072.current(caster, observer)),
					"an unrelated native recipient does not credit an observer");
				caster.callSkill(gain, List.of(caster));
				final var observed = AcademyStockThreat072.current(caster, observer);
				require(forecast.equals(observed), "the native Skill See write matches the stock projection");
				proof[0] = String.join("\t", Integer.toString(level), Long.toString(seed),
					provoke.getId() + ":" + provoke.getLevel(), gain.getId() + ":" + gain.getLevel(),
					Long.toString(added.hate()), Long.toString(actual.hate()), Long.toString(forecast.hate()), Long.toString(observed.hate()));
			});
			System.out.println("ACADEMY_STOCK_EFFECT_POINT_PARITY\t" + proof[0]);
			return proof[0];
		}
	}

	private static void checkDirectComposition(boolean party) throws Exception
	{
		final int[] allies = party ? new int[] { PlayerClass.ARCHMAGE.getId(), PlayerClass.DUELIST.getId(), PlayerClass.HIEROPHANT.getId() }
			: new int[] { PlayerClass.ARCHMAGE.getId() };
		final int[] opponents = party ? new int[4] : new int[0];
		Arrays.fill(opponents, PlayerClass.DUELIST.getId());
		try (var scene = AcademyActors.open("coliseum", allies, opponents, 79, party ? 0 : 1, party ? 728L : 729L,
			"good", 0, 36, null, "ordinary", false))
		{
			final var caster = scene.left().getFirst();
			final List<? extends Creature> enemies = party ? scene.right() : scene.monsters();
			final var target = enemies.getLast();
			final var program = AcademyTactics.trainingSkills(caster).stream()
				.filter(skill -> skill.getTargetType() == TargetType.ONE && skill.hasNegativeEffect())
				.map(AcademyTargetModelChecks::directComposition).flatMap(Optional::stream).findFirst().orElseThrow();
			final var stock = program.skill().getTargetList(caster, false, target);
			require(stock.equals(List.of(target))
				&& AcademyMechanisticModel.directCompositionRecipient(program, caster, target).orElseThrow() == target,
				"the registered handler selects the same sole recipient in the actual roster");
			require(AcademyMechanisticModel.directCompositionRecipient(program, caster, caster).isEmpty(),
				"the conditional structure does not admit hostile self targeting");
			final var singleOperator = AcademyTactics.trainingSkills(caster).stream()
				.filter(skill -> skill.getTargetType() == TargetType.ONE && skill.hasNegativeEffect())
				.map(AcademyTargetModelChecks::directComposition).flatMap(Optional::stream)
				.filter(candidate -> candidate.schema().equals(AcademyMechanisticModel.SINGLE_OPERATOR_SCHEMA)).findFirst().orElseThrow();
			require(singleOperator.skill().getTargetList(caster, false, target).equals(List.of(target))
				&& AcademyMechanisticModel.directCompositionRecipient(singleOperator, caster, target).orElseThrow() == target,
				"single operator reuses the stock recipient without a model for its outcome");
			System.out.printf(Locale.ROOT, "ACADEMY_SINGLE_OPERATOR target=%s skill=%d:%d handler=%s credit=NONE%n",
				singleOperator.skill().getTargetType(), singleOperator.skill().getId(), singleOperator.skill().getLevel(), singleOperator.effectHandler());
			if (party)
			{
				final var ally = scene.left().get(1);
				require(AcademyMechanisticModel.directCompositionRecipient(program, ally, target).isEmpty(),
					"an unacquired rank stays outside the local program");
				final var area = AcademyTactics.trainingSkill(caster, 1296);
				require(area != null && area.getTargetType() == TargetType.AREA && directComposition(area).isEmpty(),
					"area effects keep their roster-dependent work");
				final var self = directComposition(AcademyTactics.trainingSkill(ally, 78)).orElseThrow();
				require(self.skill().getTargetType() == TargetType.SELF && self.skill().getTargetList(ally, false, target).equals(List.of(ally))
					&& AcademyMechanisticModel.directCompositionRecipient(self, ally, target).orElseThrow() == ally,
					"the self handler selects the caster even with a different object selected");
				System.out.printf(Locale.ROOT, "ACADEMY_DIRECT_COMPOSITION_SELF skill=%d:%d contract=%s credit=NONE%n",
					self.skill().getId(), self.skill().getLevel(), self.contract());
				final var support = scene.left().getLast();
				final var partyMember = directComposition(AcademyTactics.trainingSkill(support, 1411)).orElseThrow();
				require(partyMember.schema().equals(AcademyMechanisticModel.SINGLE_OPERATOR_SCHEMA)
					&& partyMember.skill().getTargetList(support, false, ally).equals(List.of(ally))
					&& AcademyMechanisticModel.directCompositionRecipient(partyMember, support, ally).orElseThrow() == ally
					&& partyMember.skill().getTargetList(support, false, target).isEmpty()
					&& AcademyMechanisticModel.directCompositionRecipient(partyMember, support, target).isEmpty(),
					"party member reuses the stock selection and rejects a non-member");
				System.out.printf(Locale.ROOT, "ACADEMY_SINGLE_OPERATOR_PARTY skill=%d:%d handler=%s credit=NONE%n",
					partyMember.skill().getId(), partyMember.skill().getLevel(), partyMember.effectHandler());
			}
			System.out.printf(Locale.ROOT, "ACADEMY_DIRECT_COMPOSITION allies=%d opponents=%d skill=%d:%d contract=%s credit=NONE%n",
				allies.length, enemies.size(), program.skill().getId(), program.skill().getLevel(), program.contract());
		}
	}

	private static Optional<AcademyMechanisticModel.DirectComposition> directComposition(Skill skill)
	{
		if (skill == null) { return Optional.empty(); }
		final var bindings = AcademyMechanics.bindings(skill);
		return AcademyMechanisticModel.directComposition(skill, bindings, AcademyMechanisticModel.candidates(skill, bindings));
	}

	private static void checkArea(boolean pvp) throws Exception
	{
		final int[] opponents = new int[9];
		Arrays.fill(opponents, PlayerClass.DUELIST.getId());
		try (var scene = AcademyActors.open("coliseum", new int[] { PlayerClass.ARCHMAGE.getId(), PlayerClass.DUELIST.getId() },
			pvp ? opponents : new int[0], 79, pvp ? 0 : 9, 8671L, "good", 0, 36, null, "ordinary", false))
		{
			final Player caster = scene.left().getFirst(), ally = scene.left().getLast();
			final List<? extends Creature> enemies = pvp ? scene.right() : scene.monsters();
			ally.setXYZ(caster.getX(), caster.getY(), caster.getZ());
			for (Creature enemy : enemies) { enemy.setXYZ(caster.getX() + 40, caster.getY(), caster.getZ()); }
			final Creature primary = enemies.getFirst();
			final Skill area = AcademyTactics.trainingSkill(caster, 1296), aura = AcademyTactics.trainingSkill(caster, 1417);
			require(area != null && area.getTargetType() == TargetType.AREA && aura != null && aura.getTargetType() == TargetType.AURA,
				"acquired Rain of Fire and Aura Flash at level 79");
			require(AcademyMechanisticModel.areaRecipients(ally, primary, area).isEmpty(), "unacquired rank refused");
			require(AcademyMechanisticModel.areaRecipients(caster, ally, area).orElseThrow().outcomes().getFirst().recipients().isEmpty()
				&& area.getTargetList(caster, false, ally).isEmpty(), "party primary refused by both paths");
			final var areaFull = compareArea(caster, primary, area, enemies, true, pvp, false);
			final var auraFull = compareArea(caster, primary, aura, enemies, false, pvp, false);
			final Skill cappedAura = SkillData.getInstance().getExactSkill(5875, 1);
			require(cappedAura != null && cappedAura.getTargetType() == TargetType.AURA && cappedAura.appliesAuraAffectLimit(),
				"stock Death Worm caps the AURA handler");
			// This NPC rank exercises the paired handlers only. The player wrapper must refuse it.
			require(AcademyMechanisticModel.areaRecipients(caster, primary, cappedAura).isEmpty(), "NPC rank is outside player acquisition");
			compareArea(caster, primary, cappedAura, enemies, false, pvp, true);
			final Creature moved = enemies.getLast();
			moved.setXYZ(caster.getX() + Math.max(area.getAffectRange(), aura.getAffectRange()) + 100, caster.getY(), caster.getZ());
			require(areaFull.contains(moved) && auraFull.contains(moved)
				&& AcademyMechanisticModel.areaRecipients(caster, primary, area).orElseThrow().outcomes().stream()
					.noneMatch(outcome -> outcome.recipients().contains(moved))
				&& !aura.getTargetList(caster, false, primary).contains(moved), "observed range contrast");
			final int count = 4096;
			long checksum = 0;
			final long start = System.nanoTime();
			for (int i = 0; i < count; i++)
			{
				checksum += AcademyMechanisticModel.areaRecipients(caster, primary, area).orElseThrow().outcomes().size();
			}
			System.out.printf(Locale.ROOT, "ACADEMY_072_AREA_BENCH pvp=%s evaluations=%d modelWallNs=%d checksum=%d%n",
				pvp, count, System.nanoTime() - start, checksum);
		}
	}

	private static List<WorldObject> compareArea(Player caster, Creature primary, Skill skill, List<? extends Creature> enemies,
		boolean checkPrimary, boolean pvp, boolean handlerOnly)
	{
		final var expected = handlerOnly ? AcademyTargetModel.areaRecipients(caster, primary, skill).orElseThrow()
			: AcademyMechanisticModel.areaRecipients(caster, primary, skill).orElseThrow();
		final var cap = AcademyTargetModel.areaCap(skill).orElseThrow();
		final var longest = expected.outcomes().getLast().recipients();
		require(!longest.isEmpty() && enemies.containsAll(longest) && (!checkPrimary || longest.getFirst() == primary)
			&& (cap.base() == 0 || checkPrimary || skill.appliesAuraAffectLimit()), "ordered opponent recipients only");
		require(expected.outcomes().stream().mapToInt(AcademyTargetModel.RecipientOutcome::weight).sum() == expected.denominator(),
			"normalized integer probability");
		final Map<Integer, Integer> observed = new TreeMap<>();
		final int calls = expected.outcomes().size() > 1 ? 160 : 8;
		for (int i = 0; i < calls; i++)
		{
			final var actual = skill.getTargetList(caster, false, primary);
			require(expected.outcomes().stream().anyMatch(outcome -> outcome.recipients().equals(actual)), "native ordered support");
			observed.merge(actual.size(), 1, Integer::sum);
		}
		if (checkPrimary)
		{
			require(expected.denominator() == 12 && expected.outcomes().size() == 5
				&& expected.outcomes().getFirst().recipients().size() == 5 && longest.size() == enemies.size()
				&& expected.outcomes().getLast().weight() == 8 && observed.size() == expected.outcomes().size(),
				"native 5-12 cap with nine enemies has four singleton rolls and eight full lists");
		}
		final var weights = new TreeMap<Integer, Integer>();
		for (var outcome : expected.outcomes()) { weights.put(outcome.recipients().size(), outcome.weight()); }
		System.out.printf(Locale.ROOT, "ACADEMY_072_AREA_PARITY pvp=%s target=%s rank=%d:%d scopedHandlerOnly=%s base=%d bound=%d weights=%s denominator=%d native=%s%n",
			pvp, skill.getTargetType(), skill.getId(), skill.getLevel(), handlerOnly, cap.base(), cap.randomBound(), weights, expected.denominator(), observed);
		return longest;
	}

	private static void writeAreaRanks(Path root, String engine, String stock) throws Exception
	{
		final var lines = new TreeMap<String, String>();
		for (Skill skill : SkillData.getInstance().getLoadedDefinitions())
		{
			final var cap = AcademyTargetModel.areaCap(skill);
			if (cap.isEmpty()) { continue; }
			lines.put(skill.getId() + ":" + skill.getLevel(),
				skill.getTargetType() + "\t" + cap.get().base() + "\t" + cap.get().randomBound());
		}
		require(!lines.isEmpty(), "stock route inventory");
		try (var out = Files.newBufferedWriter(root.resolve("area-ranks.tsv"), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE))
		{
			out.write("ACADEMY_AREA_RANKS/1\t" + AcademyTargetModel.SCHEMA + "\t" + engine + "\t" + stock + "\n");
			out.write("rank\ttarget\tbase\trandomBound\n");
			for (var row : lines.entrySet()) { out.write(row.getKey() + "\t" + row.getValue() + "\n"); }
		}
	}

	private static void checkDuration(boolean pvp) throws Exception
	{
		final var profession = pvp ? PlayerClass.CARDINAL : PlayerClass.CLERIC;
		final var teammate = pvp ? PlayerClass.DUELIST : PlayerClass.WARRIOR;
		final int level = pvp ? 79 : 39;
		try (var scene = AcademyActors.open("coliseum", new int[] { profession.getId(), teammate.getId() },
			pvp ? new int[] { profession.getId() } : new int[0], level, pvp ? 0 : 1, 7489L + level, "good", 0, 32, null, "ordinary", false))
		{
			final Player caster = scene.left().getFirst(), ally = scene.left().getLast();
			final Creature enemy = pvp ? scene.right().getFirst() : scene.monsters().getFirst();
			final Skill might = AcademyTactics.trainingSkill(caster, 1068), root = AcademyTactics.trainingSkill(caster, 1201);
			require(might != null && root != null && root.isDebuff(), "lawful continuously applied buff and debuff ranks");
			require(AcademyMechanisticModel.duration(caster, enemy, might).isEmpty()
				&& AcademyMechanisticModel.duration(caster, ally, root).isEmpty()
				&& AcademyMechanisticModel.duration(ally, caster, might).isEmpty(), "opposed role and unacquired rank refused");

			final var stock = sampleDuration(caster, ally, might, 64);
			require((stock.masteryProbability() > 0) == pvp, "known stock mastery present only at high level");
			final boolean resistSetting = GeneralConfig.DEBUFF_DURATION_USES_RESISTS;
			final float priorMultiplier = ClassBalanceConfig.SKILL_MASTERY_CHANCE_MULTIPLIERS[profession.getId()];
			try
			{
				ClassBalanceConfig.SKILL_MASTERY_CHANCE_MULTIPLIERS[profession.getId()] = 0;
				GeneralConfig.DEBUFF_DURATION_USES_RESISTS = false;
				final var raw = sampleDuration(caster, enemy, root, 40);
				require(raw.ordinarySeconds() == root.getAbnormalTime() && raw.masteryProbability() == 0, "stock XML time without resistance");
				GeneralConfig.DEBUFF_DURATION_USES_RESISTS = true;
				if (enemy instanceof Player player)
				{
					final Skill shield = AcademyTactics.trainingSkill(player, 1035);
					require(shield != null, "stock Mental Shield rank");
					shield.applyEffects(player, player);
					require(player.getEffectList().getBuffInfoBySkillId(shield.getId()) != null, "native resistance buff applied");
				}
				final var resisted = sampleDuration(caster, enemy, root, 48);
				require(resisted.ordinarySeconds() <= raw.ordinarySeconds(), "resistance does not lengthen the debuff");
				if (pvp)
				{
					ClassBalanceConfig.SKILL_MASTERY_CHANCE_MULTIPLIERS[profession.getId()] = 10_000;
					final var doubled = sampleDuration(caster, ally, might, 2);
					final var masteredResist = sampleDuration(caster, enemy, root, 48);
					require(doubled.masteryProbability() == 1 && doubled.masteredSeconds() == 2 * stock.ordinarySeconds()
						&& masteredResist.masteryProbability() == 1 && masteredResist.masteredSeconds() > resisted.ordinarySeconds(),
						"native mastery branch under a guaranteed class multiplier");
					require(resisted.ordinarySeconds() < raw.ordinarySeconds(), "actual PvP resistance contrast");
				}
				enemy.setInvul(true);
				require(AcademyMechanisticModel.duration(caster, enemy, root).isEmpty(), "hostile invulnerability rejects duration projection");
				root.applyEffects(caster, enemy);
				require(enemy.getEffectList().getBuffInfoBySkillId(root.getId()) == null, "native invulnerability rejects the debuff");
			}
			finally
			{
				GeneralConfig.DEBUFF_DURATION_USES_RESISTS = resistSetting;
				ClassBalanceConfig.SKILL_MASTERY_CHANCE_MULTIPLIERS[profession.getId()] = priorMultiplier;
			}
		}
	}

	private static Formulas.TrainingEffectDuration sampleDuration(Player caster, Creature target, Skill skill, int samples)
	{
		final var expected = AcademyMechanisticModel.duration(caster, target, skill).orElseThrow();
		// Exercise the native constructor even when every independent landing roll resists.
		requireDuration(expected, new BuffInfo(caster, target, skill).getAbnormalTime());
		int installed = 0, mastered = 0;
		for (int i = 0; i < samples; i++)
		{
			skill.applyEffects(caster, target);
			final var info = target.getEffectList().getBuffInfoBySkillId(skill.getId());
			if (info == null) { continue; }
			installed++;
			final int observed = info.getAbnormalTime();
			requireDuration(expected, observed);
			if (expected.masteryProbability() > 0 && observed == expected.masteredSeconds()) { mastered++; }
			target.stopSkillEffects(SkillFinishType.REMOVED, skill.getId());
		}
		require(skill.isDebuff() || installed == samples, "guaranteed buff installations must be observed");
		System.out.printf(Locale.ROOT, "ACADEMY_072_DURATION skill=%d:%d pvp=%s resistSetting=%s normal=%d mastery=%d rate=%.2f "
			+ "applied=%d/%d mastered=%d%n", skill.getId(), skill.getLevel(), target instanceof Player player && !AcademyActors.allies(caster, player),
			GeneralConfig.DEBUFF_DURATION_USES_RESISTS, expected.ordinarySeconds(), expected.masteredSeconds(),
			expected.masteryProbability(), installed, samples, mastered);
		return expected;
	}

	private static void requireDuration(Formulas.TrainingEffectDuration expected, int observed)
	{
		require(expected.masteryProbability() < 1 && observed == expected.ordinarySeconds()
			|| expected.masteryProbability() > 0 && observed == expected.masteredSeconds(), "native BuffInfo configured duration");
	}

	private static void checkAbnormalSlot(boolean pvp) throws Exception
	{
		try (var scene = AcademyActors.open("coliseum", new int[] { PlayerClass.CLERIC.getId(), PlayerClass.DOOMCRYER.getId(), PlayerClass.DUELIST.getId() },
			pvp ? new int[] { PlayerClass.DUELIST.getId() } : new int[0], 79, pvp ? 0 : 1, 7457L, "good", 0, 32, null, "ordinary", false))
		{
			final Player cleric = scene.left().getFirst(), doomcryer = scene.left().get(1), recipient = scene.left().getLast();
			final Skill might = AcademyTactics.trainingSkill(cleric, 1068), chant = AcademyTactics.trainingSkill(doomcryer, 1007);
			require(might != null && chant != null && chant.getAbnormalType() == might.getAbnormalType()
				&& chant.getAbnormalLevel() > might.getAbnormalLevel(), "lawful unequal stock ranks sharing the same slot");
			final var effects = recipient.getEffectList();
			final var slot = might.getAbnormalType();
			require(AcademyTactics.maintenanceReady(cleric, recipient, might), "unblocked support remains eligible");
			require(AcademyMechanisticModel.abnormalSlot(cleric, recipient, might).orElseThrow() == AbnormalSlot.FREE, "free slot");
			might.applyEffects(cleric, recipient);
			final var first = effects.getBuffInfoByAbnormalType(slot);
			require(first != null && first.getSkill() == might && first.isInUse(), "native first installation");
			require(AcademyMechanisticModel.abnormalSlot(cleric, recipient, might).orElseThrow() == AbnormalSlot.REFRESH, "same-rank refresh");
			might.applyEffects(cleric, recipient);
			final var refreshed = effects.getBuffInfoByAbnormalType(slot);
			require(refreshed != null && refreshed != first && refreshed.getSkill() == might, "native refresh replaced the previous instance");
			require(AcademyMechanisticModel.abnormalSlot(doomcryer, recipient, chant).orElseThrow() == AbnormalSlot.REPLACE, "different-skill replacement");
			chant.applyEffects(doomcryer, recipient);
			final var replacement = effects.getBuffInfoByAbnormalType(slot);
			require(replacement != null && replacement.getSkill() == chant && effects.getBuffInfoBySkillId(might.getId()) == null,
				"native replacement removed the earlier skill");
			require(AcademyMechanisticModel.abnormalSlot(cleric, recipient, might).orElseThrow() == AbnormalSlot.STACK_BLOCKED, "lower slot strength refused");
			might.applyEffects(cleric, recipient);
			require(effects.getBuffInfoByAbnormalType(slot) == replacement, "native lower-strength attempt preserved the incumbent");
			recipient.stopSkillEffects(SkillFinishType.REMOVED, chant.getId());
			effects.addBlockedAbnormalTypes(Set.of(slot));
			try
			{
				require(AcademyMechanisticModel.abnormalSlot(cleric, recipient, might).orElseThrow() == AbnormalSlot.SLOT_BLOCKED
					&& !AcademyTactics.maintenanceReady(cleric, recipient, might), "slot lock used by the support consumer");
				might.applyEffects(cleric, recipient);
				require(effects.getBuffInfoByAbnormalType(slot) == null, "native blocked slot remains free");
			}
			finally { effects.removeBlockedAbnormalTypes(Set.of(slot)); }
			require(AcademyTactics.maintenanceReady(cleric, recipient, might), "unblocking restores the existing support route");
			final Creature enemy = pvp ? scene.right().getFirst() : scene.monsters().getFirst();
			require(AcademyMechanisticModel.abnormalSlot(cleric, enemy, might).isEmpty(), "no prediction for an illegal positive recipient");
			System.out.printf(Locale.ROOT, "ACADEMY_072_ABNORMAL_SLOT pvp=%b rank=%d:%d replacement=%d:%d nativeChecks=5 supportConsumer=true%n",
				pvp, might.getId(), might.getLevel(), chant.getId(), chant.getLevel());
		}
	}

	private static void checkContinuous(int level, boolean pvp) throws Exception
	{
		final var healer = pvp ? PlayerClass.CARDINAL : PlayerClass.CLERIC;
		final var mage = pvp ? PlayerClass.NECROMANCER : PlayerClass.WIZARD;
		try (var scene = AcademyActors.open("coliseum", new int[] { healer.getId(), mage.getId() },
			pvp ? new int[] { healer.getId() } : new int[0], level, pvp ? 0 : 1, 4213L + level, "good",
			0, 36, null, "ordinary", false))
		{
			final Player caster = scene.left().getFirst(), wizard = scene.left().get(1);
			final Creature target = pvp ? scene.right().getFirst() : scene.monsters().getFirst();
			final Skill shield = AcademyTactics.trainingSkill(caster, 1035), root = AcademyTactics.trainingSkill(caster, 1201);
			final Skill sleep = AcademyTactics.trainingSkill(wizard, 1069);
			require(shield != null && root != null && sleep != null, "lawful stock ranks for shield, root and sleep");
			final double rootChance = sampleContinuous(caster, target, root, 256);
			final double sleepChance = sampleContinuous(wizard, target, sleep, 256);
			require(sampleContinuous(caster, wizard, shield, 48) == 1, "guaranteed positive roll");
			wizard.setChargedShot(ShotType.BLESSED_SPIRITSHOTS, true);
			require(wizard.isChargedShot(ShotType.BLESSED_SPIRITSHOTS), "real BSS charge");
			final double chargedChance = sampleContinuous(wizard, target, sleep, 256);
			wizard.setChargedShot(ShotType.BLESSED_SPIRITSHOTS, false);
			require(chargedChance >= sleepChance, "BSS weakly increases stock chance");

			target.setInvul(true);
			require(AcademyMechanisticModel.continuousLand(wizard, target, sleep).isEmpty(), "hostile invulnerability");
			sleep.applyEffects(wizard, target);
			require(target.getEffectList().getBuffInfoBySkillId(sleep.getId()) == null, "native hostile invulnerability");
			target.setInvul(false);
			require(AcademyMechanisticModel.continuousLand(caster, wizard, root).isEmpty()
				&& AcademyMechanisticModel.continuousLand(wizard, caster, shield).isEmpty(), "ally and unacquired-rank boundaries");

			if (target instanceof Player player)
			{
				final Skill mentalShield = AcademyTactics.trainingSkill(player, 1035);
				require(mentalShield != null && AcademyMechanisticModel.continuousLand(player, player, mentalShield).orElseThrow() == 1,
					"lawful Mental Shield rank");
				mentalShield.applyEffects(player, player);
				require(player.getEffectList().getBuffInfoBySkillId(mentalShield.getId()) != null, "actual Mental Shield");
				final double protectedRoot = sampleContinuous(caster, target, root, 256);
				final double protectedSleep = sampleContinuous(wizard, target, sleep, 256);
				require(protectedRoot < rootChance || protectedSleep < sleepChance, "actual target trait resistance changes the forecast");
				player.stopSkillEffects(SkillFinishType.REMOVED, mentalShield.getId());
				final var inventory = player.getInventory();
				final double mdef = player.getMDef(null, null);
				final var necklace = inventory.unEquipItemInSlot(Inventory.PAPERDOLL_NECK);
				require(necklace != null && mdef > player.getMDef(null, null), "real jewellery changes magic defence");
				final double bareNeck = sampleContinuous(wizard, target, sleep, 256);
				inventory.equipItem(necklace);
				require(player.getMDef(null, null) == mdef && bareNeck >= sleepChance, "restored native equipment");
				require(chargedChance > sleepChance || bareNeck > sleepChance, "chance changes with actual charge or gear");
				System.out.printf(Locale.ROOT, "ACADEMY_072_CONTINUOUS_CONTRAST protectedRoot=%.2f protectedSleep=%.2f bareNeck=%.2f mdef=%.2f%n",
					protectedRoot, protectedSleep, bareNeck, mdef);
			}
			System.out.printf(Locale.ROOT, "ACADEMY_072_CONTINUOUS_PARITY level=%d pvp=%s root=%d:%d chance=%.2f sleep=%d:%d chance=%.2f charged=%.2f samples=%d%n",
				level, pvp, root.getId(), root.getLevel(), rootChance, sleep.getId(), sleep.getLevel(), sleepChance, chargedChance,
				256 * (pvp ? 6 : 3) + 48);
		}
	}

	private static double sampleContinuous(Player actor, Creature target, Skill skill, int count)
	{
		final double probability = AcademyMechanisticModel.continuousLand(actor, target, skill).orElseThrow();
		final double threshold = Formulas.trainingEffectRate(actor, target, skill, actor.isChargedShot(ShotType.BLESSED_SPIRITSHOTS));
		int eligibleRolls = 0;
		for (int roll = 0; roll < 100; roll++)
		{
			if (threshold > roll) { eligibleRolls++; }
		}
		require(probability == eligibleRolls / 100d, "discrete stock threshold");
		final double hp = target.getCurrentHp(), mp = actor.getCurrentMp();
		int landed = 0;
		for (int sample = 0; sample < count; sample++)
		{
			require(target.getEffectList().getBuffInfoBySkillId(skill.getId()) == null, "fresh native status slot");
			skill.applyEffects(actor, target);
			if (target.getEffectList().getBuffInfoBySkillId(skill.getId()) == null) { continue; }
			landed++;
			target.stopSkillEffects(SkillFinishType.REMOVED, skill.getId());
		}
		require(target.getCurrentHp() == hp && actor.getCurrentMp() == mp, "only status handling was executed");
		require(probability == 0 ? landed == 0 : probability == 1 ? landed == count
			: Math.abs(landed / (double) count - probability) <= .20, "native status frequency " + skill.getId() + " " + landed + "/" + count);
		System.out.printf(Locale.ROOT, "ACADEMY_072_CONTINUOUS_SAMPLE skill=%d:%d forecast=%.2f raw=%.6f landed=%d calls=%d%n",
			skill.getId(), skill.getLevel(), probability, threshold, landed, count);
		return probability;
	}

	private static void checkHealing(PlayerClass healer, PlayerClass teammate, int level) throws Exception
	{
		try (var scene = AcademyActors.open("coliseum", new int[] { healer.getId(), teammate.getId() },
			new int[0], level, 1, 3201L + level, "good", 0, 36, null, "ordinary", false))
		{
			final Player caster = scene.left().getFirst(), mate = scene.left().get(1);
			mate.setXYZ(caster.getX(), caster.getY(), caster.getZ());
			final var skills = AcademyTactics.trainingSkills(caster).stream()
				.filter(skill -> AcademyMechanisticModel.candidates(skill, java.util.List.of()).contains(AcademyMechanisticModel.Rule.DIRECT_HEAL))
				.toList();
			final var single = skills.stream().filter(skill -> skill.getTargetType() == TargetType.ONE
				&& AcademyMechanisticModel.heal(caster, mate, skill).isPresent()).findFirst().orElseThrow();
			final double wounded = mate.getMaxRecoverableHp() * .15;
			int separatedCriticals = 0, cases = 0, parties = 0;
			for (Skill skill : skills)
			{
				final Player patient = skill.getTargetType() == TargetType.SELF ? caster : mate;
				if (AcademyMechanisticModel.heal(caster, patient, skill).isEmpty()) { continue; }
				separatedCriticals += compareHealing(caster, patient, skill, patient.getMaxRecoverableHp() * .15, 48);
				cases++;
				if (skill.getTargetType() == TargetType.PARTY) { parties++; }
			}
			require(cases > 1 && parties > 0, "stock single and party ranks");
			mate.setCurrentHp(wounded);
			final double withoutShot = AcademyMechanisticModel.heal(caster, mate, single).orElseThrow().noncritical();
			caster.setChargedShot(ShotType.BLESSED_SPIRITSHOTS, true);
			require(caster.isChargedShot(ShotType.BLESSED_SPIRITSHOTS)
				&& AcademyMechanisticModel.heal(caster, mate, single).orElseThrow().noncritical() > withoutShot, "observed BSS state");
			separatedCriticals += compareHealing(caster, mate, single, wounded, 96);
			caster.setChargedShot(ShotType.BLESSED_SPIRITSHOTS, false);
			compareHealing(caster, mate, single, mate.getMaxRecoverableHp() - 2.25, 1);

			boolean prayerApplied = false;
			if (healer == PlayerClass.CARDINAL)
			{
				final Skill prayer = AcademyTactics.trainingSkill(caster, 1307);
				require(prayer != null, "stock Prayer acquired");
				prayer.applyEffects(caster, mate);
				mate.setCurrentHp(wounded);
				require(Formulas.hasHealEffectModifier(mate)
					&& AcademyMechanisticModel.heal(caster, mate, single).orElseThrow().noncritical() > withoutShot, "actual recipient buff");
				separatedCriticals += compareHealing(caster, mate, single, wounded, 96);
				prayerApplied = true;
			}

			final double before = mate.getCurrentHp();
			mate.setInvul(true);
			single.getEffects(EffectScope.GENERAL).getFirst().onStart(caster, mate, single);
			require(mate.getCurrentHp() == before && AcademyMechanisticModel.heal(caster, mate, single).isEmpty(), "invulnerability");
			mate.setInvul(false);
			mate.setXYZ(caster.getX() + 2000, caster.getY(), caster.getZ());
			require(AcademyMechanisticModel.heal(caster, mate, single).isEmpty(), "out of reach");
			mate.setXYZ(caster.getX(), caster.getY(), caster.getZ());
			mate.setCurrentHp(wounded);
			final int evaluations = 1024;
			double checksum = 0;
			final long start = System.nanoTime();
			for (int i = 0; i < evaluations; i++)
			{ checksum += AcademyMechanisticModel.heal(caster, mate, single).orElseThrow().expected(); }
			System.out.printf(Locale.ROOT, "ACADEMY_072_HEAL_PARITY level=%d ranks=%d partyRanks=%d nativeCalls=%d separateCriticals=%d "
				+ "prayer=%s bss=true refusals=2 evaluations=%d modelWallNs=%d checksum=%.3f%n",
				level, cases, parties, 48 * cases + 98 + (prayerApplied ? 96 : 0), separatedCriticals, prayerApplied,
				evaluations, System.nanoTime() - start, checksum);
		}
	}

	private static int compareHealing(Player caster, Player patient, Skill skill, double before, int repetitions)
	{
		patient.setCurrentHp(before);
		final double mana = caster.getCurrentMp();
		final var expected = AcademyMechanisticModel.heal(caster, patient, skill).orElseThrow();
		require(patient.getCurrentHp() == before && caster.getCurrentMp() == mana && expected.expected() + 1e-8 >= expected.noncritical()
			&& expected.expected() <= expected.critical() + 1e-8, "read-only finite recovery");
		final var effect = skill.getEffects(EffectScope.GENERAL).getFirst();
		int critical = 0;
		for (int attempt = 0; attempt < repetitions; attempt++)
		{
			patient.setCurrentHp(before);
			effect.onStart(caster, patient, skill);
			final double recovered = patient.getCurrentHp() - before;
			if (Math.abs(recovered - expected.noncritical()) <= 1e-8) { continue; }
			require(expected.criticalChance() > 0 && Math.abs(recovered - expected.critical()) <= 1e-8, "native Heal branch");
			critical++;
		}
		require(caster.getCurrentMp() == mana, "heal handler boundary excludes activation debit");
		return critical;
	}

	private static void checkParty(int size, boolean pvp) throws Exception
	{
		final int[] classes = new int[size];
		Arrays.fill(classes, 88);
		classes[0] = 97;
		try (var scene = AcademyActors.open("coliseum", classes, pvp ? new int[] { 88, 88 } : new int[0],
			79, pvp ? 0 : 1, 1912L + size, "good", 0, 36, null, "ordinary", false))
		{
			final var caster = scene.left().getFirst();
			final var mate = scene.left().get(1);
			final var opponent = pvp ? scene.right().getFirst() : scene.monsters().getFirst();
			final var skills = AcademyTactics.trainingSkills(caster);
			final var heal = skills.stream().filter(skill -> skill.getTargetType() == TargetType.PARTY
				&& skill.getAffectRange() > 0 && skill.hasEffectType(EffectType.HEAL)).filter(skill -> !AcademyTargetModel.handler(skill).isEmpty())
				.findFirst().orElseThrow();
			final var single = skills.stream().filter(skill -> skill.getTargetType() == TargetType.ONE
				&& !AcademyTargetModel.handler(skill).isEmpty()).findFirst().orElseThrow();
			final var self = skills.stream().filter(skill -> skill.getTargetType() == TargetType.SELF
				&& !AcademyTargetModel.handler(skill).isEmpty()).findFirst().orElseThrow();
			for (var member : scene.left()) { member.setXYZ(caster.getX(), caster.getY(), caster.getZ()); }
			mate.setCurrentHp(mate.getMaxHp() * .4);
			final double beforeHp = mate.getCurrentHp();
			final var all = AcademyMechanisticModel.recipients(caster, mate, heal).orElseThrow();
			require(all.equals(heal.getTargetList(caster, false, mate)) && all.size() == size && all.containsAll(scene.left())
				&& !all.contains(opponent), "stock party enumeration");
			require(AcademyMechanisticModel.partyHeal(caster, mate, heal).orElseThrow() > 0
				&& mate.getCurrentHp() == beforeHp, "shared AI heal estimate");
			require(AcademyMechanisticModel.recipients(caster, opponent, single).orElseThrow().equals(single.getTargetList(caster, false, opponent))
				&& AcademyMechanisticModel.recipients(caster, null, single).isEmpty(), "single selection and refusal");
			require(AcademyMechanisticModel.recipients(caster, opponent, self).orElseThrow().equals(self.getTargetList(caster, false, opponent)),
				"self selection");

			mate.setXYZ(caster.getX() + heal.getAffectRange() + 50, caster.getY(), caster.getZ());
			final var outside = AcademyMechanisticModel.recipients(caster, mate, heal).orElseThrow();
			require(outside.equals(heal.getTargetList(caster, false, mate)) && outside.size() == size - 1 && !outside.contains(mate)
				&& AcademyMechanisticModel.partyHeal(caster, mate, heal).isEmpty(), "range boundary");
			System.out.printf(Locale.ROOT, "ACADEMY_072_TARGET_PARITY party=%d pvp=%s heal=%d:%d inRange=%d outRange=%d single=%d self=%d%n",
				size, pvp, heal.getId(), heal.getLevel(), all.size(), outside.size(), single.getId(), self.getId());
		}
	}

	private static void require(boolean condition, String description)
	{
		if (!condition) { throw new AssertionError(description); }
	}

	private AcademyTargetModelChecks() { }
}
