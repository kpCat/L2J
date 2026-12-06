package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.stream.Collectors;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.config.custom.AutoPlayConfig;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.conditions.ConditionGameTime;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.enums.SkillFinishType;
import org.l2jmobius.gameserver.phantoms.background.PhantomVisibleAutoPlay;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSoloUtility058.Support;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalDecision.OrdinaryBoundary;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Small stock-opening control driven by authenticated 059 demand. */
public final class CombatTraining060Preflight
{
	private static final String PRIOR_CAMPAIGN = "8f0f7ee5e894d33b18b07e87da72e8f2137ae3cff5412c8d218da3e1437c8db9";
	private static final String PRIOR_DEMAND = "1ea9408fef245ac618a2a60a613a8b5ee28a1d1be413ca76687192ce275320bc";
	private static final String SOURCE = "DEMAND_STOCK_RECONSTRUCTED";
	private static final int MAX_RECIPES = 16;
	private static final int CONTACT = 8;
	private static final long CONTROL_SEED = 60;

	private record Recipe(int profession, int level, int weapon, int npc, int npcLevel) { }

	private CombatTraining060Preflight() { }

	public static void main(String[] args)
	{
		int exit = 1;
		try
		{
			if (args.length < 2 || args.length > 3)
			{
				throw new IllegalArgumentException("Expected prior 059 learned directory, isolated stock datapack and optional owned control output");
			}
			final Path control = args.length == 3 ? Path.of(args[2]).toRealPath() : null;
			verify(Path.of(args[0]).toRealPath(), Path.of(args[1]).toRealPath(), control);
			exit = 0;
		}
		catch (Exception | LinkageError | AssertionError failure) { failure.printStackTrace(System.err); }
		finally
		{
			ThreadPool.shutdown();
			System.exit(exit);
		}
	}

	private static void verify(Path prior, Path stock, Path control) throws Exception
	{
		final var envelope = PhantomCombatCampaign059.readEnvelope(prior, PRIOR_CAMPAIGN);
		final var seal = PhantomCombatCampaign059.readSeal(prior, envelope);
		if (!seal.demand().equals(PRIOR_DEMAND)) { throw new IOException("PRIOR_059_DEMAND_PIN"); }
		final var demand = PhantomCombatCampaign059.demand(prior, seal);
		final var frequency = new HashMap<Recipe, Long>();
		long replayable = 0;
		long missingGearOrRank = 0;
		for (var row : demand.rows())
		{
			final var facts = row.facts();
			if (row.fixture() != null) { replayable += row.count(); }
			if (facts.gear().isEmpty() || facts.ranks().isEmpty()) { missingGearOrRank += row.count(); }
			if (facts.weapon() <= 0) { continue; }
			final var recipe = new Recipe(facts.profession(), facts.level(), facts.weapon(), facts.npc(), facts.npcLevel());
			frequency.merge(recipe, row.count(), Long::sum);
		}
		final var recipes = frequency.keySet().stream().sorted(Comparator.comparingLong((Recipe recipe) -> frequency.get(recipe)).reversed()
			.thenComparingInt(Recipe::profession).thenComparingInt(Recipe::level)
			.thenComparingInt(Recipe::weapon).thenComparingInt(Recipe::npc).thenComparingInt(Recipe::npcLevel)).limit(MAX_RECIPES).toList();
		System.out.printf("PRIOR_059 hash=%s observations=%d distinctTuples=%d priorReplayable=%d missingGearOrRank=%d%n",
			seal.demand(), demand.observedRecords(), frequency.size(), replayable, missingGearOrRank);

		final String nativeGeo = System.getProperty("phantom.test.060.nativeGeo");
		final Path geoRoot = nativeGeo == null ? stock.resolve("no-model-geodata") : Path.of(nativeGeo).toRealPath();
		if (nativeGeo != null && (!stock.startsWith(geoRoot.getParent()) || !Path.of(".").toRealPath().equals(stock)
			|| !Files.isRegularFile(geoRoot.getParent().resolve(".codex-owned.json"))))
		{ throw new IllegalArgumentException("NATIVE_GEOMETRY_REQUIRES_OWNED_STOCK"); }
		StockCombatTrainingCapture.start053Audit(stock, geoRoot);
		final var generator = new PhantomCombatScenarioGenerator(PhantomCombatContextCatalog.load(stock));
		final List<String> basic = new ArrayList<>();
		final List<String> magic = new ArrayList<>();
		final List<Recipe> legal = new ArrayList<>();
		boolean qualified = false;
		for (var recipe : recipes)
		{
			final var profession = PlayerClass.getPlayerClass(recipe.profession());
			final String name = recipe.profession() + "/" + recipe.level() + "/" + recipe.weapon() + "/" + recipe.npc();
			try
			{
				final var context = capture(generator, recipe, profession, 1);
				final var actions = context.fixture().actions();
				if (actions.stream().noneMatch(action -> action.id() == 0)) { throw new AssertionError("NATIVE_BASIC_MISSING"); }
				final boolean openingSkill = actions.stream().anyMatch(action -> action.id() != 0 && action.magic() == profession.isMage());
				if (!openingSkill) { throw new IllegalArgumentException("MISSING_EXPECTED_DIRECT_SKILL"); }
				if (!capture(generator, recipe, profession, 1).key().equals(context.key()))
				{ throw new AssertionError("STOCK_RECAPTURE_CHANGED"); }
				for (int opening = 0; opening < actions.size(); opening++)
				{
					final var result = context.simulate(opening, CONTROL_SEED);
					if (result.first() != actions.get(opening).id() || !result.equals(context.simulate(opening, CONTROL_SEED)))
					{ throw new AssertionError("DIRECT_OPENING_REPLAY_CHANGED"); }
				}
				final String ranks = actions.stream().map(action -> action.id() + "/" + action.rank()).collect(Collectors.joining(","));
				System.out.printf("%s %s count=%d distance=%d fullHp=%s fullMp=%s direct=%s key=%s%n",
					SOURCE, name, frequency.get(recipe), CONTACT, context.fixture().hp(), context.fixture().mp(), ranks, context.key());
				(profession.isMage() ? magic : basic).add(name);
				legal.add(recipe);
				if (control != null && !qualified) { qualified = CombatTraining060Control.confirm(context, control); }
			}
			catch (IllegalArgumentException refusal)
			{
				System.out.printf("%s %s count=%d refused=%s%n", SOURCE, name, frequency.get(recipe), refusal.getMessage());
			}
		}
		if (control != null && !qualified)
		{
			qualified = exerciseOpeningUnderPressure(generator, legal, control);
		}
		verifyOrdinaryPolicy(generator, recipes, nativeGeo != null);
		StockCombatTrainingCapture.requireDatabaseFree();
		if (basic.isEmpty() || magic.isEmpty()) { throw new AssertionError("STOCK_OPENINGS basic=" + basic + " magic=" + magic); }
		if (control != null && !qualified) { throw new AssertionError("CONTROL_060_NO_QUALIFIED_OPENING"); }
		System.out.printf("PASS 060 stock preflight full-resource direct-only controls basic=%d magic=%d%n", basic.size(), magic.size());
	}

	private static boolean exerciseOpeningUnderPressure(PhantomCombatScenarioGenerator generator, List<Recipe> legal, Path control) throws Exception
	{
		// A stock actor can enter its next ordinary encounter after prior damage. This exact state stays in the isolated control.
		for (double hpFraction : List.of(.30, .15, .05))
		{
			for (var recipe : legal)
			{
				final var context = capture(generator, recipe, PlayerClass.getPlayerClass(recipe.profession()), hpFraction);
				if (CombatTraining060Control.confirm(context, control)) { return true; }
			}
		}
		return false;
	}

	private static void verifyOrdinaryPolicy(PhantomCombatScenarioGenerator generator, List<Recipe> recipes, boolean nativeGeometry) throws Exception
	{
		AutoPlayConfig.load();
		final var fighter = new Recipe(31, 5, 2369, 20532, 2);
		final var beforePowerStrike = new Recipe(31, 3, 2369, 20532, 2);
		final var mage = new Recipe(25, 4, 6, 18342, 1);
		if (!recipes.containsAll(List.of(fighter, beforePowerStrike, mage)))
		{ throw new AssertionError("ORDINARY_CONTROLS_MUST_COME_FROM_PRIOR_DEMAND"); }

		audit(fighter, PlayerClass.DARK_FIGHTER, (player, npc) ->
		{
			checkNpcStock(npc);
			final boolean normalAttack = alignOrdinary(player, npc, 3);
			if (!normalAttack) { throw new AssertionError("ORDINARY_PHYSICAL_AUTO_ACTION"); }
			final var context = ordinaryContext(generator, player, npc, normalAttack);
			final var ids = context.fixture().actions().stream().map(PhantomUtilityRollout058.Action::id).toList();
			if (!ids.containsAll(List.of(0, 3)) || context.fixture().hp() != context.fixture().maximumHp()
				|| context.fixture().mp() != context.maximumMp()) { throw new AssertionError("ORDINARY_PHYSICAL_ALTERNATIVES " + ids); }
			System.out.printf("%s ordinary class=31 level=5 npc=20532 autoAction2=true primary=3 actions=%s facts=%s%n",
				SOURCE, ids, PhantomOpeningProjection060.inspectActions(player, npc, normalAttack, skill -> ordinaryAllowed(player, skill)));
			if (nativeGeometry) { verifySpawnedContact(generator, player, npc, normalAttack, ids); }

			verifyStockStatEffects(generator, player, npc, context, normalAttack);
			// Brown Keltir drops Herb of Vampiric Rage (10655), which grants the native 2512:1.
			applyStockEffect(player, SkillData.getInstance().getSkill(2512, 1));
			expectOrdinaryRefusal(generator, player, npc, normalAttack, "ACTOR_EFFECT_UNMODELED");
			return null;
		});

		audit(beforePowerStrike, PlayerClass.DARK_FIGHTER, (player, npc) ->
		{
			checkNpcStock(npc);
			final boolean normalAttack = alignOrdinary(player, npc, 0);
			if (!normalAttack) { throw new AssertionError("ORDINARY_FIGHTER_WITHOUT_SKILL_AUTO_ACTION"); }
			expectOrdinaryRefusal(generator, player, npc, normalAttack, "NO_SECOND_NATIVE_READY_ACTION");
			return null;
		});

		audit(mage, PlayerClass.ELVEN_MAGE, (player, npc) ->
		{
			checkNpcStock(npc);
			final boolean normalAttack = alignOrdinary(player, npc, 1177);
			if (normalAttack) { throw new AssertionError("ORDINARY_MAGIC_ADMITTED_BASIC"); }
			expectOrdinaryRefusal(generator, player, npc, normalAttack, "ALTERNATIVES_CONTROLLER_RESTRICTED");
			return null;
		});
	}

	private static void verifyStockStatEffects(PhantomCombatScenarioGenerator generator, Player player, Monster npc,
		PhantomSoloOpening060.Context base, boolean normalAttack)
	{
		applyStockEffect(player, player.getKnownSkill(91));
		// Brown Keltir also drops Herb of Power (8606), the native 2280:1.
		applyStockEffect(player, SkillData.getInstance().getSkill(2280, 1));
		final var snapshot = PhantomOpeningProjection060.capture(player, npc, normalAttack, skill -> ordinaryAllowed(player, skill), 0);
		final var result = PhantomOpeningProjection060.project(generator, snapshot);
		final var ids = result.fixture().actions().stream().map(PhantomUtilityRollout058.Action::id).toList();
		if (!ids.equals(List.of(0, 3)) || !snapshot.effects().equals(List.of(new PhantomOpeningProjection060.EffectRank(true, 91, 1),
			new PhantomOpeningProjection060.EffectRank(true, 2280, 1))) || result.key().equals(base.key())
			|| result.fixture().actions().getFirst().forCharge(DirectShot.NONE).normal()
				<= base.fixture().actions().getFirst().forCharge(DirectShot.NONE).normal()
			|| result.fixture().incoming().swing().normal().beforeSpread() >= base.fixture().incoming().swing().normal().beforeSpread())
		{ throw new AssertionError("ORDINARY_FIXED_STAT_EFFECTS " + snapshot.effects() + " " + ids); }
		System.out.printf("%s ordinary class=31 level=5 npc=20532 fixedEffects=91/1,2280/1 actions=%s%n", SOURCE, ids);
	}

	private static void applyStockEffect(Player player, Skill skill)
	{
		PlayerNativeWork.run(player, "PREFLIGHT_060_STOCK_EFFECT", () -> skill.applyEffects(player, player));
		if (player.getEffectList().getEffects().stream().noneMatch(effect -> effect.isInUse() && effect.getSkill() == skill))
		{ throw new AssertionError("STOCK_EFFECT_DID_NOT_APPLY " + skill.getId()); }
	}

	private static void verifySpawnedContact(PhantomCombatScenarioGenerator generator, Player player, Monster npc, boolean normalAttack,
		List<Integer> expected) throws IOException
	{
		final var geo = GeoEngine.getInstance();
		final int x = player.getX(), y = player.getY(), z = geo.getHeight(x, y, player.getZ());
		if (!geo.hasGeo(x, y)) { throw new AssertionError("ORDINARY_FIXTURE_MISSING_GEODATA"); }
		player.setOnlineStatus(true, false);
		player.spawnMe(x, y, z);
		try
		{
			npc.disableCoreAI(true);
			npc.spawnMe(x + CONTACT, y, z);
			player.setTarget(npc);
			player.fullRestore();
			player.getStatus().stopHpMpRegeneration();
			npc.fullRestore();
			npc.getStatus().stopHpMpRegeneration();
			// Exercise the live legality and geometry guards separately from the observer timing budget.
			final var snapshot = PhantomOpeningProjection060.capture(player, npc, normalAttack, skill -> ordinaryAllowed(player, skill),
				System.nanoTime() + Duration.ofSeconds(1).toNanos());
			final var context = PhantomOpeningProjection060.project(generator, snapshot);
			final var ids = context.fixture().actions().stream().map(PhantomUtilityRollout058.Action::id).toList();
			if (!ids.equals(expected) || context.phase() != PhantomSoloOpening060.Phase.OPENING || !snapshot.geometry().incomingContact()
				|| !snapshot.geometry().outgoingContact()) { throw new AssertionError("ORDINARY_LIVE_GEOMETRY " + ids); }
			System.out.printf("%s ordinary stock geo+spawn class=%d level=%d npc=%d phase=%s actions=%s%n",
				SOURCE, player.getActiveClass(), player.getLevel(), npc.getId(), context.phase(), ids);
			verifyObserver(generator, player, npc, normalAttack, context);
		}
		finally
		{
			player.getAI().setIntention(Intention.IDLE);
			player.setOnlineStatus(false, false);
			player.decayMe();
			npc.decayMe();
		}
	}

	private static void verifyObserver(PhantomCombatScenarioGenerator generator, Player player, Monster npc, boolean normalAttack,
		PhantomSoloOpening060.Context exact) throws IOException
	{
		final long start = System.nanoTime();
		final var observer = new PhantomCombatDemand060(start);
		observer.prepare(generator);
		// Alternate the same two ordinary boundaries in one bounded fixture to exercise the warmed capture path.
		for (int i = 0; i < 16; i++)
		{
			observer.observe(player, npc, OrdinaryBoundary.SELECTED, normalAttack, skill -> ordinaryAllowed(player, skill));
			observer.observe(player, npc, OrdinaryBoundary.COMMAND, normalAttack, skill -> ordinaryAllowed(player, skill));
		}
		applyStockEffect(player, SkillData.getInstance().getSkill(2512, 1));
		try
		{
			observer.observe(player, npc, OrdinaryBoundary.ATTACK_READY, normalAttack, skill -> ordinaryAllowed(player, skill));
		}
		finally
		{
			PlayerNativeWork.run(player, "PREFLIGHT_060_REMOVE_HERB", () -> player.stopSkillEffects(SkillFinishType.REMOVED, 2512));
		}
		final var document = PhantomCombatDemand060.decode(observer.snapshot(start + PhantomCombatDemand060.WINDOW_NANOS));
		final var metrics = document.metrics();
		final boolean replay = document.rows().stream().anyMatch(row -> row.context() != null && row.context().key().equals(exact.key())
			&& row.observed() != null && row.observed().gear().stream().anyMatch(gear -> gear.item() == 2369));
		final boolean refusal = document.rows().stream().anyMatch(row -> row.context() == null && "ACTOR_EFFECT_UNMODELED".equals(row.refusal())
			&& row.observed() != null && row.observed().actorEffects().stream().anyMatch(effect -> effect.skill() == 2512 && effect.rank() == 1));
		System.out.printf("%s isolated observer captured=%d projected=%d replayable=%d p95CaptureNs=%d maxCaptureNs=%d rows=%s%n",
			SOURCE, metrics.captures(), metrics.projected(), metrics.replayable(), metrics.captureP95(), metrics.captureMax(),
			document.rows().stream().map(row -> (row.refusal() == null ? "REPLAY" : row.refusal()) + "/" + row.count()).toList());
		if (!document.sealed() || !replay || !refusal) { throw new AssertionError("ORDINARY_OBSERVER_PROOF replay=" + replay + " refusal=" + refusal); }
	}

	private static boolean alignOrdinary(Player player, Monster npc, int expected)
	{
		final var primary = PhantomNativeCombatCapability.preparationSkill(player, npc);
		final int id = primary == null ? 0 : primary.getId();
		if (id != expected) { throw new AssertionError("ORDINARY_PRIMARY_SKILL expected=" + expected + " actual=" + id); }
		PhantomNativeCombatCapability.alignAutoSkills(player.getAutoUseSettings(), List.of(), id, primary != null && primary.isMagic());
		return player.getAutoUseSettings().getAutoActions().contains(2);
	}

	private static void checkNpcStock(Monster npc)
	{
		if (npc.getTemplate().getSkills().values().stream().anyMatch(Skill::isActive))
		{ throw new AssertionError("ORDINARY_FIXTURE_NPC_HAS_ACTIVE_SKILL " + npc.getId()); }
	}

	private static PhantomSoloOpening060.Context ordinaryContext(PhantomCombatScenarioGenerator generator, Player player, Monster npc, boolean normalAttack)
	{
		return PhantomOpeningProjection060.project(generator, PhantomOpeningProjection060.capture(player, npc, normalAttack,
			skill -> ordinaryAllowed(player, skill), 0));
	}

	private static boolean ordinaryAllowed(Player player, Skill skill)
	{
		return PhantomVisibleAutoPlay.ordinarySkillAllowed(player, skill, true);
	}

	private static void expectOrdinaryRefusal(PhantomCombatScenarioGenerator generator, Player player, Monster npc,
		boolean normalAttack, String expected)
	{
		try { ordinaryContext(generator, player, npc, normalAttack); }
		catch (IllegalArgumentException refused)
		{
			if (!expected.equals(refused.getMessage())) { throw refused; }
			System.out.printf("%s ordinary class=%d level=%d npc=%d autoAction2=%s refused=%s facts=%s%n",
				SOURCE, player.getActiveClass(), player.getLevel(), npc.getId(), normalAttack, expected,
				PhantomOpeningProjection060.inspectActions(player, npc, normalAttack, skill -> ordinaryAllowed(player, skill)));
			return;
		}
		throw new AssertionError("ORDINARY_EXPECTED_REFUSAL " + expected);
	}

	private static PhantomSoloOpening060.Context capture(PhantomCombatScenarioGenerator generator, Recipe recipe, PlayerClass profession,
		double hpFraction) throws Exception
	{
		// Stock contact, native class book, no offhand or charges. Only the recipe identity comes from 059.
		return audit(recipe, profession, (player, npc) ->
		{
			if (hpFraction < 1)
			{
				player.setCurrentHp(player.getMaxHp() * hpFraction);
				player.getStatus().stopHpMpRegeneration();
			}
			final var context = PhantomUtilityProjection058.captureOpening060(generator, player, npc, true,
				skill -> skill.isDamage() && !PhantomSoloUtility058.inspect(skill).supported());
			final var fixture = context.fixture();
			if (context.phase() != PhantomSoloOpening060.Phase.OPENING || context.pending() != null
				|| fixture.hp() != fixture.maximumHp() * hpFraction || fixture.mp() != context.maximumMp()
				|| fixture.actions().stream().anyMatch(action -> action.kind() != Support.DIRECT_DAMAGE))
			{ throw new AssertionError("FULL_RESOURCE_DIRECT_OPENING"); }
			return context;
		});
	}

	private static <T> T audit(Recipe recipe, PlayerClass profession, StockCombatTrainingCapture.StockRead<T> read) throws Exception
	{
		if (profession == null) { throw new IllegalArgumentException("UNKNOWN_STOCK_CLASS"); }
		final var item = ItemData.getInstance().getTemplate(recipe.weapon());
		final var weapon = PhantomCombatStockLoadout.describe(item instanceof Weapon held ? held : null,
			PhantomCombatStockLoadout.expertiseAt(profession, recipe.level()));
		if (!weapon.mayModelAfterEquipCheck() || weapon.family().isRanged())
		{ throw new IllegalArgumentException(weapon.family().isRanged() ? "STOCK_AMMUNITION_UNSPECIFIED" : weapon.status()); }
		return ConditionGameTime.withStockCaptureNight(false, () -> StockCombatTrainingCapture.audit058(recipe.profession(), recipe.level(),
			weapon, recipe.npc(), CONTACT, 0, 0, 0, (player, npc) ->
		{
			if (npc.getLevel() != recipe.npcLevel()) { throw new IllegalArgumentException("NPC_STOCK_LEVEL_CHANGED"); }
			return read.capture(player, npc);
		}));
	}
}
