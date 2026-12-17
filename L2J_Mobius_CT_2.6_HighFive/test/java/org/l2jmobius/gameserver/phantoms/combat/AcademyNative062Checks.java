package org.l2jmobius.gameserver.phantoms.combat;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.config.PvpConfig;
import org.l2jmobius.gameserver.config.RatesConfig;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.events.EventType;
import org.l2jmobius.gameserver.model.events.holders.actor.creature.OnCreatureAttackAvoid;
import org.l2jmobius.gameserver.model.events.holders.actor.creature.OnCreatureDamageDealt;
import org.l2jmobius.gameserver.model.events.listeners.ConsumerEventListener;
import org.l2jmobius.gameserver.model.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.skill.holders.SkillHolder;
import org.l2jmobius.gameserver.phantoms.player.AcademyAcquisition066;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** Short, native lifecycle checks in a disposable Academy worker. */
public final class AcademyNative062Checks
{
	public static void main(String[] args) throws Exception
	{
		final Path game = Path.of(args[0]).toRealPath();
		if (args.length == 1)
		{
			try
			{
				AcademyActors.bootstrap(game, game.resolve("data/geodata"));
			}
			catch (IllegalStateException | IllegalArgumentException expected)
			{
				if (DatabaseFactory.isInitialized()) { throw new AssertionError("Unexpected DB pool", expected); }
				System.out.println("ACADEMY_STANDALONE_REFUSED " + expected.getMessage());
				return;
			}
			throw new AssertionError("Unmarked worker accepted");
		}
		final Path geo = Path.of(args[1]).toRealPath();
		try
		{
			if (args.length == 2 || args[2].equals("suite"))
			{
				try
				{
					AcademyActors.bootstrap(game, geo.getParent().getParent());
					throw new AssertionError("Foreign geodata root accepted");
				}
				catch (IllegalStateException expected)
				{ if (!"FRESH_OWNED_GAME_REQUIRED".equals(expected.getMessage())) { throw expected; } }
				AcademyActors.bootstrap(game, geo);
				checkOffline();
				final var catalog = PhantomCombatContextCatalog.load(game);
				final var professions = AcademyActors.professions();
				if (!catalog.professions().keySet().equals(java.util.Set.copyOf(professions)))
				{ throw new AssertionError("Stock profession catalogue differs from Academy"); }
				final long pairs = professions.stream().mapToLong(id -> java.util.stream.IntStream.rangeClosed(1, 85)
					.filter(level -> catalog.band(id, level) != PhantomCombatKnowledge.UNKNOWN).count()).sum();
				System.out.printf("ACADEMY_CATALOG professions=%d legalClassLevels=%d%n", professions.size(), pairs);
				checkArenas();
				if (args.length > 2)
				{
					for (String mode : List.of("pve", "duel", "asymmetric", "party", "pve-group")) { checkBattle(mode); }
				}
			}
			else if (args[2].equals("cadence"))
			{
				AcademyActors.bootstrap(game, geo);
				final var stock = cadence(false);
				final var academy = cadence(true);
				System.out.println("ACADEMY_CADENCE_NATIVE stockIntervalsMs=" + stock + " academyIntervalsMs=" + academy);
			}
			else if (args[2].equals("private-death"))
			{
				AcademyActors.bootstrap(game, geo);
				checkPrivateDeath();
			}
			else if (args[2].equals("earned-cast-drain"))
			{
				AcademyActors.bootstrap(game, geo);
				checkEarnedCastDrain();
			}
			else if (args[2].equals("private-inventory-retire"))
			{
				AcademyActors.bootstrap(game, geo);
				checkPrivateInventoryRetire();
			}
			else if (args[2].equals("servitor-quarantine"))
			{
				AcademyActors.bootstrap(game, geo);
				try (var scene = AcademyActors.open("coliseum", new int[] { 96 }, new int[0], 80, 1, 64, "ordinary",
					0, 0, null, "ordinary", true))
				{
					final var owner = scene.left().getFirst();
					if (owner.getSummon() == null) { throw new AssertionError("Expected native servitor"); }
					owner.getNativeWorkOwner().recordFailure(new IllegalStateException("servitor-test-incident"));
				}
				catch (AcademyActors.CleanupFailure failure)
				{
					if (!"ACADEMY_WORKER_QUARANTINED".equals(failure.getMessage()) || failure.getCause() == null
						|| !failure.getCause().getMessage().contains("servitor-test-incident") || DatabaseFactory.isInitialized())
					{ throw new AssertionError("First native failure lost during quarantine", failure); }
					System.out.println("ACADEMY_SERVITOR_QUARANTINED firstIncident=true");
					return;
				}
				throw new AssertionError("A failed owner must quarantine this worker");
			}
			else if (args.length == 4 && args[2].equals("servitor-cleanup"))
			{
				final var lines = java.nio.file.Files.readAllLines(Path.of(args[3]));
				final var job = AcademyCampaignPlan.Job.decode(lines.getLast());
				if (lines.size() != 2 || job.phase() != AcademyObjectivePlan.Phase.FIT || job.baseline())
				{ throw new IllegalArgumentException("Expected a private FIT scene"); }
				final var objective = AcademyObjectivePlan.decode(job.objectiveId());
				AcademyActors.bootstrap(game, geo);
				final var idle = AcademyActors.idleBaseline();
				final var result = AcademyNativeEpisode.runBootstrapped(job.recipe(), false, AcademyKnowledge.empty(), () -> false, objective,
					objective.arm(objective.firstArm(job.phase(), false)));
				AcademyActors.requireIdle(idle);
				checkOffline();
				System.out.println("ACADEMY_SERVITOR_CLEANUP job=" + job.index() + " outcome=" + result.outcome());
			}
			else if (args[2].equals("exact-private-ranks"))
			{
				AcademyActors.bootstrap(game, geo);
				final var valid = AcademyAcquisition066.exactRank(new SkillHolder(9086, 1));
				if (valid == null || valid.getId() != 9086 || valid.getLevel() != 1
					|| AcademyAcquisition066.exactRank(new SkillHolder(9086, 2)) != null
					|| AcademyAcquisition066.exactRank(new SkillHolder(0, 1)) != null
					|| AcademyAcquisition066.hasForgottenScroll(valid) || DatabaseFactory.isInitialized())
				{ throw new AssertionError("Private skill lookup accepted a missing rank or an invalid source"); }
				System.out.println("ACADEMY_EXACT_PRIVATE_RANKS valid=1 rejected=2");
			}
			else if (args[2].equals("ranged-opening"))
			{
				AcademyActors.bootstrap(game, geo);
				checkRangedOpening();
			}
			else if (args[2].equals("curriculum-low"))
			{
				AcademyActors.bootstrap(game, geo);
				final String[] inputs = { "34", "1", "12", "1800", "128", "1024", "1", "650065", "coliseum,giran", "good",
					"curriculum", "p_18_10_14_3_6_0_0_22_sword" };
				final var limits = AcademyCampaignPlan.Limits.parse(inputs, 0);
				final var objective = AcademyObjectivePlan.objective(limits, 0);
				final var recipe = new AcademyCampaign.Recipe("coliseum", new int[] { 18 }, new int[0], 12, 1, 650065, "good", 12, false);
				final var result = AcademyNativeEpisode.runBootstrapped(recipe, false, AcademyKnowledge.empty(), () -> false, objective, 3);
				if (result.opening() == null || result.opening().skillId() != 3 || result.opening().receiptIndex() < 0)
				{ throw new AssertionError("A generated low-level objective did not settle natively: " + result.outcome()); }
				final var action = result.actions().get(result.opening().receiptIndex());
				checkOffline();
				System.out.printf("ACADEMY_CURRICULUM_LOW class=18 level=12 skill=3:6 reason=%s hp=%.2f mp=%.2f%n",
					action.reason(), action.hp(), action.mpSpent());
			}
			else if (args[2].equals("advanced"))
			{
				AcademyActors.bootstrap(game, geo);
				final int before = World.getInstance().getVisibleObjectsCount();
				System.setProperty("phantom.academy.encounter", "red");
				try (var episode = AcademyActors.open("coliseum", new int[] { 5 }, new int[0], 55, 2, 64, "form"))
				{
					if (episode.left().getFirst().getTransformation() == null || episode.monsters().size() != 2 ||
						episode.monsters().stream().anyMatch(m -> m.getChampionType() != org.l2jmobius.gameserver.model.actor.enums.npc.ChampionType.RED))
					{ throw new AssertionError("Missing stock transformation or champion group"); }
					System.out.println("ACADEMY_ADVANCED form=" + episode.left().getFirst().getTransformation().getId() + " nativeRedChampions=2");
				}
				final var formed = AcademyNativeEpisode.runBootstrapped(new AcademyCampaign.Recipe("coliseum",
					new int[] { 5 }, new int[0], 55, 2, 64, "form", 20, false), false, AcademyKnowledge.empty());
				final var offense = formed.actions().stream().filter(action -> action.context().contains(":T312")
					&& List.of("BASIC", "P_DAMAGE", "M_DAMAGE").contains(action.mechanic())
					&& (action.effective() > 0 || action.reason().equals("native-attack-evaded"))).findFirst();
				if (offense.isEmpty()) { throw new AssertionError("No settled offensive action in Vanguard: " + formed.metrics()); }
				System.out.println("ACADEMY_FORM_OFFENSE " + offense.get());
				System.setProperty("phantom.academy.encounter", "raid:missing");
				try (var refused = AcademyActors.open("coliseum", new int[] { 5 }, new int[0], 55, 1, 64, "ordinary"))
				{ throw new AssertionError("Unregistered raid admitted"); }
				catch (AcademyActors.Unsupported expected)
				{
					if (!expected.getMessage().startsWith("NO_APPROVED_DB_FREE_RAID_PROVIDER:") || expected.getSuppressed().length > 0) { throw expected; }
					System.out.println("ACADEMY_RAID_REFUSED " + expected.getMessage());
				}
				if (World.getInstance().getVisibleObjectsCount() != before) { throw new AssertionError("Advanced arena cleanup"); }
			}
			else
			{
				AcademyActors.bootstrap(game, geo);
				checkBattle(args[2]);
			}
		}
		finally { ThreadPool.shutdown(); }
	}

	private static void checkRangedOpening() throws Exception
	{
		final int before = World.getInstance().getVisibleObjectsCount();
		final String encounter = System.getProperty("phantom.academy.encounter");
		try
		{
			// Force the otherwise randomly proposed champion profile in the test worker only.
			System.setProperty("phantom.academy.encounter", "red");
			try (var episode = AcademyActors.open("giran", new int[] { 24 }, new int[0], 41, 1,
				-4641001354549804647L, "good", 0, 300))
			{
				if (episode.monsters().getFirst().isChampion()) { throw new AssertionError("Matched objective admitted a champion"); }
			}
			System.setProperty("phantom.academy.encounter", "ordinary");
			for (int arm : new int[] { 0, 19 })
			{
				try (var episode = AcademyActors.open("coliseum", new int[] { 37 }, new int[0], 42, 1,
					2597827026667419943L, "good", 0, 300))
				{
					final var actor = episode.left().getFirst();
					final var opponent = episode.monsters().getFirst();
					final var bow = actor.getActiveWeaponItem();
					if (!bow.isBow() || bow.getReducedSoulShot() > 0 && bow.getReducedSoulShotChance() > 0)
					{ throw new AssertionError("Matched ranged objective admitted uncertain Soulshot cost: " + bow.getId()); }
					final var opening = AcademyActions.lessonOpening(actor, opponent, 0, 19, false, arm, AcademyKnowledge.empty());
					final var receipt = requireOpening(opening, arm);
					System.out.println("ACADEMY_NATIVE_RANGED_OPENING arm=" + arm + " rank=" + actor.getKnownSkill(19).getLevel()
						+ " weapon=" + bow.getId() + " target=" + opponent.getId() + " receipt=" + receipt.reason());
				}
			}
			try (var episode = AcademyActors.open("coliseum", new int[] { 92 }, new int[0], 85, 1, 64L, "ordinary", 0, 220, WeaponType.BOW))
			{
				final var actor = episode.left().getFirst();
				final var opponent = episode.monsters().getFirst();
				if (actor.getExpertiseWeaponPenalty() != 0 || actor.getActiveWeaponItem().getItemType() != WeaponType.BOW
					|| Math.abs(opponent.getLevel() - actor.getLevel()) > 2) { throw new AssertionError("Level 85 opening lacks legal stock gear or target"); }
				final var wrongRank = AcademyActions.lessonOpening(actor, opponent, 19, 36, 19, 36, false, 19, AcademyKnowledge.empty());
				if (wrongRank.pending() != null || !wrongRank.refusal().equals("OBJECTIVE_SKILL_RANK"))
				{ throw new AssertionError("Wrong Double Shot rank admitted: " + wrongRank); }
				final var exactRank = AcademyActions.lessonOpening(actor, opponent, 19, 37, 19, 37, false, 19, AcademyKnowledge.empty());
				if (exactRank.compared() || !exactRank.relation().isEmpty()) { throw new AssertionError("Single action recorded a comparison"); }
				final var receipt = requireOpening(exactRank, 19);
				System.out.println("ACADEMY_NATIVE_RANGED_SINGLE level=85 rank=37 targetLevel=" + opponent.getLevel()
					+ " weapon=" + actor.getActiveWeaponItem().getId() + " receipt=" + receipt.reason());
			}
		}
		finally
		{
			if (encounter == null) { System.clearProperty("phantom.academy.encounter"); }
			else { System.setProperty("phantom.academy.encounter", encounter); }
		}
		if (World.getInstance().getVisibleObjectsCount() != before || DatabaseFactory.isInitialized())
		{ throw new AssertionError("Ranged lesson left world objects or initialized JDBC"); }
	}

	private static AcademyActions.Receipt requireOpening(AcademyActions.LessonOpening opening, int arm) throws InterruptedException
	{
		if (opening.pending() == null) { throw new AssertionError("Ranged opening refused: " + opening.refusal()); }
		try (var pending = opening.pending())
		{
			if (opening.skillId() != arm) { throw new AssertionError("Forced ranged arm not dispatched: " + arm); }
			final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
			AcademyActions.Receipt receipt = null;
			while (receipt == null && System.nanoTime() < deadline)
			{
				receipt = pending.poll();
				if (receipt == null) { Thread.sleep(50); }
			}
			if (receipt == null || !receipt.verified() || receipt.skillId() != arm)
			{ throw new AssertionError("No native ranged settlement for arm " + arm + ": " + receipt); }
			return receipt;
		}
	}

	private static List<Long> cadence(boolean academy) throws Exception
	{
		try (var scene = AcademyActors.open("giran", new int[] { 0 }, new int[] { 0 }, 8, 0, 64, "ordinary"))
		{
			final var actor = scene.left().getFirst();
			final var target = scene.right().getFirst();
			final var times = new LinkedBlockingQueue<Long>(16);
			final var landed = actor.addListener(new ConsumerEventListener(actor, EventType.ON_CREATURE_DAMAGE_DEALT,
				(OnCreatureDamageDealt e) -> {
					if (e.getAttacker() == actor && e.getTarget() == target && e.getSkill() == null && !e.isDamageOverTime())
					{ times.offer(System.nanoTime()); }
				}, scene));
			final var missed = target.addListener(new ConsumerEventListener(target, EventType.ON_CREATURE_ATTACK_AVOID,
				(OnCreatureAttackAvoid e) -> {
					if (e.getAttacker() == actor && e.getTarget() == target && !e.isDamageOverTime()) { times.offer(System.nanoTime()); }
				}, scene));
			AcademyActions.Pending pending = null;
			final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(12);
			try
			{
				if (!academy)
				{
					actor.setTarget(target);
					actor.getAI().setIntention(Intention.ATTACK, target);
				}
				while (times.size() < 4 && System.nanoTime() < deadline)
				{
					if (academy && pending != null && pending.poll() != null) { pending.close(); pending = null; }
					if (academy && pending == null) { pending = AcademyActions.chooseAndDispatch(actor, scene.left(), scene.right(), true, 0); }
					Thread.sleep(100);
				}
				if (times.size() < 4) { throw new AssertionError("Too few scheduled native callbacks: " + times.size() + ", Academy=" + academy); }
				final var intervals = new java.util.ArrayList<Long>();
				long previous = times.remove();
				for (int i = 0; i < 3; i++)
				{
					final long next = times.remove();
					intervals.add(TimeUnit.NANOSECONDS.toMillis(next - previous));
					previous = next;
				}
				return intervals;
			}
			finally
			{
				if (pending != null) { pending.close(); }
				if (actor.hasAI() && actor.getAI().getAttackTarget() == target) { actor.getAI().setIntention(Intention.IDLE); }
				actor.removeListener(landed);
				target.removeListener(missed);
			}
		}
	}

	private static void checkPrivateDeath() throws Exception
	{
		if (PvpConfig.KARMA_LIST_NONDROPPABLE_ITEMS == null || PvpConfig.KARMA_LIST_NONDROPPABLE_PET_ITEMS == null)
		{ throw new AssertionError("Private native death requires the stock PvP tables"); }
		if (RatesConfig.PLAYER_RATE_DROP != 0 || RatesConfig.KARMA_RATE_DROP != 0)
		{ throw new AssertionError("An isolated Academy death must not drop training inventory into the world"); }
		final int worldBefore = World.getInstance().getVisibleObjectsCount();
		try (var scene = AcademyActors.open("coliseum", new int[] { 96, 103 }, new int[0], 83, 7, 8288985901748984684L, "depleted"))
		{
			final var victim = scene.left().getFirst();
			final var monster = scene.monsters().getFirst();
			final var itemsBefore = java.util.Set.copyOf(victim.getInventory().getItems());
			// Start this focused death fixture within stock melee reach. The course continues to use its normal formation.
			monster.teleToLocation(victim.getX() + 12, victim.getY(), victim.getZ(), monster.getHeading(), scene.instanceId(), false);
			PlayerNativeWork.run(victim, "ACADEMY_DEATH_FIXTURE", () -> victim.setCurrentHp(1));
			monster.setTarget(victim);
			final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(12);
			while (victim.nativeDeathKillerObjectId() == 0 && System.nanoTime() < deadline)
			{
				if (!victim.isDead() && !monster.isAttackingOrCastingNow()) { monster.doAttack(victim); }
				Thread.sleep(50);
			}
			if (!victim.isDead() || victim.nativeDeathKillerObjectId() != -1 || itemsBefore.isEmpty()
				|| !itemsBefore.equals(java.util.Set.copyOf(victim.getInventory().getItems())))
			{
				throw new AssertionError("Private NPC death incomplete: hp=" + victim.getCurrentHp() + ", dead=" + victim.isDead()
					+ ", killer=" + victim.nativeDeathKillerObjectId() + ", distance=" + monster.calculateDistance3D(victim)
					+ ", items=" + itemsBefore.size() + "/" + victim.getInventory().getItems().size());
			}
		}
		if (World.getInstance().getVisibleObjectsCount() != worldBefore || DatabaseFactory.isInitialized())
		{ throw new AssertionError("Private lethal fixture left world objects or initialized JDBC"); }
		System.out.println("ACADEMY_PRIVATE_DEATH nativeNpcKill=true inventoryDrops=0 worldCleanup=true");
	}

	private static void checkPrivateInventoryRetire() throws Exception
	{
		final int before = World.getInstance().getVisibleObjectsCount();
		final var stored = new java.util.concurrent.atomic.AtomicBoolean();
		final var stopped = new java.util.concurrent.atomic.AtomicBoolean();
		final Item returned;
		try (var scene = AcademyActors.open("coliseum", new int[] { 0 }, new int[0], 8, 1, 64, "ordinary"))
		{
			final var player = scene.left().getFirst();
			// Beast Farm can return a picked-up item outside AcademyActors.add.
			returned = new Item(15474)
			{
				@Override public void updateDatabase(boolean force) { stored.set(true); }
				@Override public void stopAllTasks() { super.stopAllTasks(); stopped.set(true); }
			};
			returned.setCount(1);
			if (player.getInventory().addItem(ItemProcessType.REWARD, returned, player, null) != returned)
			{ throw new AssertionError("Private spice fixture refused"); }
			stored.set(false);
			stopped.set(false);
		}
		if (stored.get() || !stopped.get() || World.getInstance().findObject(returned.getObjectId()) != null
			|| World.getInstance().getVisibleObjectsCount() != before || DatabaseFactory.isInitialized())
		{ throw new AssertionError("Private item retirement: store=" + stored.get() + " stopped=" + stopped.get()); }
		System.out.println("ACADEMY_PRIVATE_INVENTORY store=false stopped=true worldCleanup=true");
	}

	private static void checkEarnedCastDrain() throws Exception
	{
		final int worldBefore = World.getInstance().getVisibleObjectsCount();
		final var retired = new java.util.concurrent.atomic.AtomicBoolean();
		try (var scene = AcademyActors.open("coliseum", new int[] { 0 }, new int[0], 8, 1, 64, "ordinary"))
		{
			final var player = scene.left().getFirst();
			final var owner = player.getNativeWorkOwner();
			final var opponent = scene.monsters().getFirst();
			// Exercise owner retirement with an earned NPC-to-player ticket and a deliberately long scheduler delay.
			// This callback has no skill effect and produces no combat evidence.
			PlayerNativeWork.run(player, "ACADEMY_EARNED_DRAIN_FIXTURE", () ->
			{
				final var future = PlayerNativeWork.schedule(opponent, List.of(player), "cast-launch", PlayerNativeWork.Semantics.EARNED,
					() -> retired.set(PlayerNativeWork.current(owner) != null), 20000);
				if (future == null || future.isDone()) { throw new AssertionError("Earned cast launch was not reserved"); }
			});
		}
		if (!retired.get() || World.getInstance().getVisibleObjectsCount() != worldBefore || DatabaseFactory.isInitialized())
		{ throw new AssertionError("Earned cast launch did not retire under its owner before private World cleanup"); }
		System.out.println("ACADEMY_EARNED_CAST_DRAIN scheduledDelayMs=20000 retired=true worldCleanup=true");
	}

	private static void checkOffline()
	{
		if (!DatabaseFactory.isDisabledForProcess() || DatabaseFactory.isInitialized()) { throw new AssertionError("Database boundary missing"); }
		for (Runnable attempt : List.<Runnable>of(DatabaseFactory::init, () -> DatabaseFactory.initFromConfig("absent-academy.ini")))
		{
			try { attempt.run(); throw new AssertionError("Database initialization accepted"); }
			catch (IllegalStateException expected)
			{ if (!"Database disabled for this process".equals(expected.getMessage())) { throw expected; } }
		}
		System.out.println("ACADEMY_DB_INITIALIZATION_REFUSED routes=2");
	}

	private static void checkBattle(String mode) throws Exception
	{
		final boolean pve = mode.equals("pve") || mode.equals("pve-group");
		final int[] left = switch (mode)
		{
			case "pve", "duel" -> new int[] { 0 };
			case "party" -> new int[] { 88, 90, 92, 93, 94, 95, 96, 97, 98 };
			case "asymmetric" -> new int[] { 40, 16, 14 };
			case "pve-group" -> new int[] { 5, 16, 14 };
			default -> throw new IllegalArgumentException("Unknown native check " + mode);
		};
		final int[] right = pve ? new int[0] : mode.equals("asymmetric") ? new int[] { 5, 12 } : left;
		final int level = mode.equals("party") ? 85 : left.length == 3 ? 56 : 8;
		final var recipe = new AcademyCampaign.Recipe(mode.equals("duel") ? "giran" : "coliseum",
			left, right, level, mode.equals("pve-group") ? 5 : pve ? 1 : 0, 64, "ordinary", 12, false);
		final var result = AcademyNativeEpisode.runBootstrapped(recipe, false, AcademyKnowledge.empty());
		System.out.printf("ACADEMY_NATIVE mode=%s result=%s left=%d right=%d elapsed=%d stats=%s mechanics=%s%n",
			mode, result.outcome(), result.leftSurvivors(), result.rightSurvivors(), result.elapsedMillis(), result.metrics(),
			result.actions().stream().map(AcademyCampaign.Action::mechanic).distinct().toList());
		if (result.outcome().startsWith("UNSUPPORTED_") || result.metrics().getOrDefault("leftDispatches", 0d) < 1
			|| result.actions().stream().noneMatch(a -> a.effective() > 0 && !a.mechanic().equals("MOVE"))
			|| (!pve && result.metrics().getOrDefault("rightSettlements", 0d) < 1))
		{ throw new AssertionError("Missing native action witnesses for " + mode); }
		if (mode.equals("duel"))
		{
			final var hits = result.actions().stream().filter(a -> a.mechanic().equals("BASIC") && a.reason().equals("native-hit-pool-write")).toList();
			if (hits.stream().noneMatch(a -> a.hp() > 0) || hits.stream().noneMatch(a -> a.cp() > 0)
				|| hits.stream().anyMatch(a -> a.ownerId() != a.actorId() || a.effective() != a.hp() + a.cp()))
			{ throw new AssertionError("PvP basic attacks require attributed HP and CP writes: " + hits); }
		}
	}

	private static void checkArenas() throws Exception
	{
		final var world = World.getInstance();
		final int before = world.getVisibleObjectsCount();
		final int[] team = { 88, 90, 92, 93, 94, 95, 96, 97, 98 };
		try (var ignored = AcademyActors.open("prison", new int[] { 0 }, new int[] { 0 }, 1, 0, 62, "budget"))
		{
			throw new AssertionError("Stock prison restrictions were bypassed");
		}
		catch (AcademyActors.Unsupported expected)
		{
			if (!"PRISON_PEACE_ZONE".equals(expected.getMessage()) || expected.getSuppressed().length > 0
				|| world.getVisibleObjectsCount() != before) { throw new AssertionError("Unclean arena refusal", expected); }
			System.out.println("ACADEMY_PRISON_REFUSED " + expected.getMessage());
		}
		for (var arena : List.of("coliseum", "giran"))
		{
			try (var episode = AcademyActors.open(arena, team, team, 85, 0, 62, "ordinary"))
			{
				if (episode.left().size() != 9 || episode.right().size() != 9 || !episode.monsters().isEmpty()
					|| episode.left().getFirst().getParty() == episode.right().getFirst().getParty())
				{ throw new AssertionError("Invalid independent native sides"); }
				for (var side : List.of(episode.left(), episode.right()))
				{
					for (var player : side)
					{
						if (player.getLevel() != 85 || player.getParty() == null || player.getParty().getMemberCount() != 9
							|| world.findObject(player.getObjectId()) != player || player.getActiveWeaponInstance() == null
							|| player.getAllSkills().isEmpty())
						{ throw new AssertionError("Incomplete native actor " + player.getObjectId()); }
					}
				}
			}
			if (world.getVisibleObjectsCount() != before || DatabaseFactory.isInitialized())
			{ throw new AssertionError("Arena left entities or database state behind"); }
			System.out.println("ACADEMY_ARENA_CLOSED arena=" + arena + " players=18 level=85");
		}
	}
}
