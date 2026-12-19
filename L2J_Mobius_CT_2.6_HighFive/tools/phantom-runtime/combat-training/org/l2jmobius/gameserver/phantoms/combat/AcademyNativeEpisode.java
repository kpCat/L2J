package org.l2jmobius.gameserver.phantoms.combat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.item.type.ActionType;
import org.l2jmobius.gameserver.model.item.type.EtcItemType;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.phantoms.combat.AcademyKnowledge.Product;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions.RolePolicy;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;
import org.l2jmobius.gameserver.util.LocationUtil;

/** Orchestrates one native encounter. The engine owns AI, movement, combat clocks and impacts. */
public final class AcademyNativeEpisode
{
	static final String PROJECTED_OPENING_ENACTED = "independentProjectedOpeningEnacted";
	private static final ThreadLocal<StartingHealthAudit> STARTING_HEALTH = new ThreadLocal<>();

	static final class StartingHealthAudit implements AutoCloseable
	{
		private final Set<String> witnessed = new HashSet<>();

		StartingHealthAudit()
		{
			if (STARTING_HEALTH.get() != null) { throw new IllegalStateException("ACADEMY_NESTED_STARTING_HEALTH"); }
			STARTING_HEALTH.set(this);
		}

		boolean witnessed(AcademyCampaign.Opening opening) { return opening != null && witnessed.contains(opening.initial()); }

		@Override
		public void close() { STARTING_HEALTH.remove(); }
	}

	private record Fighter(Player actor, List<Player> allies, List<? extends Creature> opponents, boolean learner) { }
	private record Stock(long shots, long ammo, long potions, long materials)
	{
		static Stock snapshot(List<Player> team)
		{
			long shots = 0, ammo = 0, potions = 0, materials = 0;
			for (var actor : team)
			{
				for (var item : actor.getInventory().getItems())
				{
					if (item.getOwnerId() != actor.getObjectId() || !item.isEtcItem()) { continue; }
					final var type = item.getEtcItem().getItemType();
					final var action = item.getTemplate().getDefaultAction();
					if (action == ActionType.SOULSHOT || action == ActionType.SPIRITSHOT) { shots += item.getCount(); }
					else if (type == EtcItemType.ARROW || type == EtcItemType.BOLT) { ammo += item.getCount(); }
					else if (type == EtcItemType.POTION) { potions += item.getCount(); }
					else { materials += item.getCount(); }
				}
			}
			return new Stock(shots, ammo, potions, materials);
		}

		void consumptionSince(Stock start, Map<String, Double> into)
		{
			into.put("shotsConsumed", (double) Math.max(0, start.shots() - shots));
			into.put("ammoConsumed", (double) Math.max(0, start.ammo() - ammo));
			into.put("potionsConsumed", (double) Math.max(0, start.potions() - potions));
			into.put("materialsConsumed", (double) Math.max(0, start.materials() - materials));
		}
	}

	record PvpArm(WeaponType weapon, int skill, int rank, boolean candidate)
	{
		int action() { return candidate ? skill : 0; }
		int actionRank() { return candidate ? rank : 0; }
	}

	record PvpConditions(String initial, String leftRelation, String rightRelation)
	{
		boolean current(String actualInitial, PvpLeader left, PvpLeader right)
		{
			return initial.equals(actualInitial) && leftRelation.equals(PhantomCombatScenarioGenerator.digest(left.relation()))
				&& rightRelation.equals(PhantomCombatScenarioGenerator.digest(right.relation()));
		}
	}

	record BilateralResult(AcademyCampaign.Result physical, AcademyCampaign.Opening rightOpening, Map<String, Double> rightScoreInputs,
		boolean leftFirst)
	{
		String rightOutcome()
		{
			return switch (physical.outcome()) { case "WIN" -> "LOSS"; case "LOSS" -> "WIN"; default -> physical.outcome(); };
		}
	}

	record GroupAdmission(AcademyActions.OpeningAdmission opening, AcademyTactics.GroupStep continuation)
	{
		boolean ready()
		{
			return opening.status() == AcademyActions.OpeningReadiness.READY && continuation != null
				&& opening.relation().contains(continuation.marker() + "@");
		}
	}

	private record PvpLeader(Player actor, Player target, PvpArm arm, String relation, long epoch, AcademyTactics.GroupStep continuation)
	{
		static PvpLeader prepare(Player actor, Player target, PvpArm arm, Product product)
		{
			final var group = product == Product.GROUP ? inspectPvpGroup(actor, target, arm.skill(), arm.rank()) : null;
			final var admission = group == null ? AcademyActions.inspectPvPOpening(actor, target, arm.skill(), arm.rank()) : group.opening();
			if (admission.status() != AcademyActions.OpeningReadiness.READY || actor.getAttackType() != arm.weapon())
			{ throw new AcademyActors.Unsupported("BILATERAL_ADMISSION:" + admission.status()); }
			if (group != null && !group.ready()) { throw new AcademyActors.Unsupported("BILATERAL_GROUP_ROLE"); }
			return new PvpLeader(actor, target, arm, admission.relation(), actor.getNativeWorkOwner().epoch(),
				group == null ? null : group.continuation());
		}

		void verify(AcademyActions.Receipt receipt)
		{
			if (receipt.actorId() != actor.getObjectId() || receipt.ownerId() != actor.getObjectId() || receipt.ownerEpoch() != epoch
				|| receipt.targetId() != target.getObjectId() || receipt.skillId() != arm.action() || receipt.academyApplied())
			{ throw new IllegalStateException("ACADEMY_BILATERAL_RECEIPT_IDENTITY"); }
		}
	}

	private record Bilateral(PvpLeader left, PvpLeader right, String initial, boolean leftFirst) { }

	private final class GroupContinuation
	{
		private final AcademyTactics.GroupStep _role;
		private final long _epoch;
		private boolean _attempted;
		private AcademyActions.Pending _handle;

		GroupContinuation(AcademyTactics.GroupStep role)
		{
			_role = role;
			_epoch = role.performer().getNativeWorkOwner().epoch();
		}

		void advance(Player leader, int opening, Map<String, Double> metrics, String side, BooleanSupplier current)
		{
			if (_attempted || _pending.containsKey(leader)) { return; }
			final var partner = _role.performer();
			if (partner.isAttackingOrCastingNow() || partner.isCastingSimultaneouslyNow() || partner.getQueuedSkill() != null) { return; }
			_attempted = true;
			if (opening < 0 || _settled.get(opening).effective() <= 0)
			{
				metrics.put("trajectoryOpeningWithoutEffect", 1d);
				return;
			}
			if (current != null && (!AcademyActors.current(partner) || partner.getNativeWorkOwner().epoch() != _epoch || !current.getAsBoolean()))
			{
				metrics.put("trajectoryFollowupRefused", 1d);
				return;
			}
			final int skill = _role.skillId();
			final int rank = _role.rank();
			final var lesson = AcademyActions.lessonOpening(partner, _role.target(), skill, rank, skill, rank, _role.healing(), skill,
				AcademyKnowledge.empty());
			_handle = lesson.pending();
			if (_handle == null)
			{
				metrics.put("trajectoryFollowupRefused", 1d);
				return;
			}
			_pending.put(partner, _handle);
			if (lesson.skillId() != skill || _handle.skillRank() != rank) { throw new IllegalStateException("ACADEMY_GROUP_FOLLOWUP_RANK"); }
			add(side + "Dispatches", 1);
		}

		boolean waiting()
		{
			return !_attempted || _handle != null && _pending.containsKey(_role.performer());
		}

		boolean settle(AcademyActions.Pending handle, AcademyActions.Receipt receipt, int index, Map<String, Double> metrics)
		{
			if (handle != _handle) { return false; }
			if (receipt.actorId() != _role.performer().getObjectId() || receipt.ownerId() != receipt.actorId() || receipt.ownerEpoch() != _epoch
				|| receipt.targetId() != _role.target().getObjectId() || receipt.skillId() != _role.skillId() || receipt.academyApplied())
			{ throw new IllegalStateException("ACADEMY_GROUP_FOLLOWUP_IDENTITY"); }
			metrics.put("trajectoryRoleTarget", (double) receipt.targetId());
			metrics.put("trajectoryRoleOwner", (double) receipt.ownerId());
			metrics.put("trajectoryRoleEpoch", (double) receipt.ownerEpoch());
			metrics.put("trajectoryReceipt", (double) index);
			metrics.put("trajectoryRank", (double) handle.skillRank());
			return true;
		}
	}

	private final List<Fighter> _fighters = new ArrayList<>();
	private final Map<Player, AcademyActions.Pending> _pending = new HashMap<>();
	private final List<AcademyCampaign.Action> _settled = new ArrayList<>();
	private final Map<String, Double> _metrics = new HashMap<>();
	private AcademyActions.LessonOpening _opening;
	private int _openingReceipt = -1;
	private AcademyActions.Pending _continuation;
	private Bilateral _bilateral;
	private AcademyActions.LessonOpening _rightOpening;
	private int _rightOpeningReceipt = -1;
	private Map<String, Double> _rightScoreInputs;
	private GroupContinuation _leftGroup;
	private GroupContinuation _rightGroup;
	private GroupContinuation _projectedGroup;

	private AcademyNativeEpisode(AcademyActors actors, boolean pvp)
	{
		final var left = actors.left();
		final var right = actors.right();
		// Interleave turns across the two parties. Rotate the first actor on the next decision boundary.
		for (int i = 0; i < Math.max(left.size(), right.size()); i++)
		{
			if (i < left.size()) { _fighters.add(new Fighter(left.get(i), left, pvp ? right : actors.monsters(), true)); }
			if (i < right.size()) { _fighters.add(new Fighter(right.get(i), right, left, false)); }
		}
	}

	static BilateralResult fightBilateral(AcademyActors actors, AcademyCampaign.Recipe recipe, PvpArm leftArm, PvpArm rightArm,
		Product product, PvpConditions conditions, BooleanSupplier cancelled) throws InterruptedException
	{
		StockCombatTrainingCapture.requireDatabaseFree();
		if (!Boolean.getBoolean("phantom.academy.standalone") || cancelled.getAsBoolean()) { throw new InterruptedException("Academy bilateral admission stopped"); }
		final var setup = recipe.setup();
		if (recipe.holdout() || !actors.monsters().isEmpty() || recipe.npcCount() != 0 || setup == null
			|| !setup.equals(new AcademyScenarioSpec(setup.left(), setup.right(), List.of()))
			|| actors.left().size() != recipe.leftClasses().length || actors.right().size() != recipe.rightClasses().length
			|| actors.left().isEmpty() || actors.right().isEmpty() || leftArm.candidate() && rightArm.candidate()
			|| product != Product.CHOICE && product != Product.GROUP)
		{ throw new AcademyActors.Unsupported("BILATERAL_PVP_FIXTURE"); }
		final var episode = new AcademyNativeEpisode(actors, true);
		final var left = actors.left().getFirst();
		final var right = actors.right().getFirst();
		focusPvp(left, right);
		if (product == Product.GROUP) { preparePvpGroup(actors); }
		final String initial = initialDigest(actors.left(), actors.right(), setup);
		final var a = PvpLeader.prepare(left, right, leftArm, product);
		final var b = PvpLeader.prepare(right, left, rightArm, product);
		if (conditions != null && !conditions.current(initial, a, b))
		{ throw new AcademyActors.Unsupported("BILATERAL_SEALED_FIT_CONTEXT"); }
		if (!initial.equals(initialDigest(actors.left(), actors.right(), setup)))
		{ throw new AcademyActors.Unsupported("BILATERAL_PREPARATION_DRIFT"); }
		final int turn = Math.floorMod(recipe.seed(), episode._fighters.size());
		final boolean leftFirst = episode._fighters.get(turn).learner();
		episode._bilateral = new Bilateral(a, b, initial, leftFirst);
		if (product == Product.GROUP)
		{
			episode._leftGroup = episode.new GroupContinuation(a.continuation());
			episode._rightGroup = episode.new GroupContinuation(b.continuation());
		}
		try
		{
			final var physical = episode.fight(actors, recipe, true, AcademyKnowledge.empty(), true, cancelled, null, null, null, null, null);
			return new BilateralResult(physical, opening(episode._rightOpening, initial, episode._rightOpeningReceipt),
				Map.copyOf(episode._rightScoreInputs), leftFirst);
		}
		finally
		{
			for (var handle : episode._pending.values()) { handle.close(); }
		}
	}

	static void focusPvp(Player left, Player right)
	{
		left.setHeading(LocationUtil.calculateHeadingFrom(left, right));
		right.setHeading(LocationUtil.calculateHeadingFrom(right, left));
		left.setTarget(right);
		right.setTarget(left);
	}

	static void preparePvpGroup(AcademyActors actors)
	{
		if (actors.left().size() < 2 || actors.right().size() < 2) { throw new AcademyActors.Unsupported("GROUP_ROSTERS"); }
		final var left = actors.left().getFirst();
		final var right = actors.right().getFirst();
		final var leftPartner = actors.left().get(1);
		final var rightPartner = actors.right().get(1);
		if (left.getPlayerClass() != leftPartner.getPlayerClass()) { prepareGroupTarget(left, leftPartner, right, left.getLevel()); }
		if (right.getPlayerClass() != rightPartner.getPlayerClass()) { prepareGroupTarget(right, rightPartner, left, right.getLevel()); }
	}

	static GroupAdmission inspectPvpGroup(Player actor, Player target, int skill, int rank)
	{
		final var opening = AcademyActions.inspectPvPOpening(actor, target, skill, rank, Product.GROUP);
		return new GroupAdmission(opening, AcademyTactics.groupStep(actor, target));
	}

	static void prepareGroupTarget(Player leader, Player partner, Creature enemy, int level)
	{
		leader.setTarget(enemy);
		partner.setTarget(enemy);
		if (level >= 7) { leader.setCurrentHp(.35 * leader.getMaxHp()); }
	}

	public static AcademyCampaign.Result run(Path stock, AcademyCampaign.Recipe recipe, boolean baseline,
		AcademyKnowledge knowledge) throws Exception
	{
		final Path geo = Path.of(System.getProperty("phantom.academy.geo", stock.resolve("data/geodata").toString()));
		AcademyActors.bootstrap(stock, geo);
		return runBootstrapped(recipe, baseline, knowledge);
	}

	static AcademyCampaign.Result runBootstrapped(AcademyCampaign.Recipe recipe, boolean baseline, AcademyKnowledge knowledge)
		throws Exception
	{
		return runBootstrapped(recipe, baseline, knowledge, () -> false);
	}

	static AcademyCampaign.Result runBootstrapped(AcademyCampaign.Recipe recipe, boolean baseline, AcademyKnowledge knowledge, BooleanSupplier cancelled)
		throws Exception
	{
		return runBootstrapped(recipe, baseline, knowledge, cancelled, null, null);
	}

	static AcademyCampaign.Result runBootstrapped(AcademyCampaign.Recipe recipe, boolean baseline, AcademyKnowledge knowledge,
		BooleanSupplier cancelled, AcademyObjectivePlan.Objective objective, Integer forced)
		throws Exception
	{
		return runBootstrapped(recipe, baseline, knowledge, cancelled, objective, forced, null);
	}

	static AcademyCampaign.Result runBootstrapped(AcademyCampaign.Recipe recipe, boolean baseline, AcademyKnowledge knowledge,
		BooleanSupplier cancelled, AcademyObjectivePlan.Objective objective, Integer forced,
		Consumer<AcademyTacticalProjection.Input> projection)
		throws Exception
	{
		return runBootstrapped(recipe, baseline, knowledge, cancelled, objective, forced,
			projection == null ? null : new OpeningProjection(projection, false, false), null, null);
	}

	private record OpeningProjection(Consumer<AcademyTacticalProjection.Input> capture, boolean independent, boolean enact,
		Consumer<AcademyTacticalProjection.Comparison> screen)
	{
		OpeningProjection(Consumer<AcademyTacticalProjection.Input> capture, boolean independent, boolean enact)
		{ this(capture, independent, enact, null); }
	}

	record ProjectedEpisode(AcademyCampaign.Result result, AcademyTacticalProjection.Input input) { }
	record ScreenedPolicyEpisode(AcademyCampaign.Result nativeResult, AcademyTacticalProjection.Comparison comparison) { }

	/** A refused projection returns no native result and dispatches neither opening. */
	static ScreenedPolicyEpisode runScreenedPolicy(AcademyCampaign.Recipe recipe, Objective objective, boolean baseline, boolean blind)
		throws Exception
	{
		if (blind && !recipe.holdout() || !objective.matchesFixture(recipe) || !independentProjectionAvailable(objective, blind)
			|| !objective.fixturePin().equals(AcademyCampaignPlan.Job.fixturePin(recipe)))
		{ throw new IllegalArgumentException("ACADEMY_SCREENED_POLICY_SCOPE"); }
		final var comparison = new AcademyTacticalProjection.Comparison[1];
		final var request = new OpeningProjection(unused -> { }, recipe.holdout(), blind, value -> comparison[0] = value);
		final Integer forced = blind ? null : objective.arm(baseline);
		final var result = runBootstrapped(recipe, baseline, AcademyKnowledge.empty(), () -> false, objective, forced, request, null, null);
		if (result == null && (comparison[0] == null || AcademyTacticalProjection.preferredOpening(objective, comparison[0]) >= 0))
		{ throw new IllegalStateException("ACADEMY_SCREENED_POLICY_REFUSAL"); }
		return new ScreenedPolicyEpisode(result, comparison[0]);
	}

	/** The phase reader admits a frozen rule before it requests an independent native episode. */
	static ProjectedEpisode runIndependentProjection(AcademyCampaign.Recipe recipe, Objective objective,
		boolean baseline, boolean blind) throws Exception
	{
		if (!recipe.holdout() || !objective.matchesFixture(recipe) || !independentProjectionAvailable(objective, blind)
			|| !objective.fixturePin().equals(AcademyCampaignPlan.Job.fixturePin(recipe)))
		{ throw new IllegalArgumentException("ACADEMY_INDEPENDENT_PROJECTED_OPENING_SCOPE"); }
		final var captured = new AcademyTacticalProjection.Input[1];
		final var projection = new OpeningProjection(input -> captured[0] = input, true, blind);
		final Integer forced = blind ? null : objective.arm(baseline);
		final var result = runBootstrapped(recipe, baseline, AcademyKnowledge.empty(), () -> false, objective, forced, projection, null, null);
		return new ProjectedEpisode(result, captured[0]);
	}

	static boolean independentProjectionAvailable(Objective objective, boolean blind)
	{
		return AcademyTacticalProjection.projectableOpening(objective)
			&& (!blind || objective.product() == Product.CHOICE || objective.product() == Product.GROUP && objective.leftSize() > 1);
	}

	record PreparedPvpContrast(String initial, AcademyActions.DirectContrast contrast, String refusal) { }

	static PreparedPvpContrast preparePvpContrast(AcademyCampaign.Recipe recipe, AcademyObjectivePlan.Objective objective) throws Exception
	{
		final var setup = recipe.setup();
		if (objective.domain() != 'p' || objective.first() != 0 || objective.second() <= 0 || objective.support()
			|| !objective.blindFixturePin().isEmpty() || !objective.matchesFixture(recipe) || recipe.holdout()
			|| !setup.equals(new AcademyScenarioSpec(setup.left(), setup.right(), List.of()))
			|| objective.product() != Product.CHOICE && objective.product() != Product.GROUP)
		{ throw new IllegalArgumentException("ACADEMY_INITIAL_PVP_PREPARATION_SCOPE"); }
		final PreparedPvpContrast[] found = new PreparedPvpContrast[1];
		final var result = runBootstrapped(recipe, true, AcademyKnowledge.empty(), () -> false, objective, 0, null, fit -> found[0] = fit, null);
		return found[0] == null ? new PreparedPvpContrast("", null, result.outcome()) : found[0];
	}

	record PolicyEpisode(AcademyCampaign.Result result, String initial) { }

	private static final class PolicyTrace
	{
		final Objective source;
		final RolePolicy challenger;
		String initial = "";

		PolicyTrace(Objective source, RolePolicy challenger)
		{
			this.source = source;
			this.challenger = challenger;
		}
	}

	static PolicyEpisode runStockPolicyEpisode(AcademyCampaign.Recipe recipe, Objective source, boolean baseline, RolePolicy challenger) throws Exception
	{
		if (!source.blindFixturePin().isEmpty() || !source.matchesFixture(recipe) || !stockPolicyContextSource(source)
			|| stockPolicyContext(recipe.setup()).isEmpty() || challenger == RolePolicy.STOCK && !baseline)
		{ throw new IllegalArgumentException("ACADEMY_INITIAL_POLICY_SCENE"); }
		final var trace = new PolicyTrace(source, challenger);
		final var result = runBootstrapped(recipe, baseline, AcademyKnowledge.empty(), () -> false, null, null, null, null, trace);
		return new PolicyEpisode(result, trace.initial);
	}

	static String stockPolicyContext(AcademyScenarioSpec setup)
	{
		if (setup == null || setup.npcCast() != null || setup.pairedRaid() || setup.fieldPull() != null
			|| setup.groundHerb() != 0 || setup.maguenPlasma() != null) { return ""; }
		return switch (setup.encounter())
		{
			case "ordinary" -> setup.npcs().isEmpty() ? "PVP" : "PVE";
			case "raid:stock" -> setup.npcs().size() > 1 ? "RAID_WITH_GUARDS" : "RAID_UNGUARDED";
			case "red", "blue" -> setup.encounter();
			default -> "";
		};
	}

	static final String STOCK_ROLE_EQUIVALENCE = "ACADEMY_STOCK_ROLE_EQUIVALENCE/1/SAME_KNOWLEDGE/SINGLETON_ROSTER";

	/** The native stock pair supplies the same knowledge to both variants and a fixed opponent list to each fighter. */
	static boolean equivalentStockRoleVariants(AcademyCampaign.Recipe recipe)
	{
		final var setup = recipe.setup();
		if (setup == null || recipe.holdout() || stockPolicyContext(setup).isEmpty()
			|| !setup.equals(new AcademyScenarioSpec(setup.left(), setup.right(), setup.npcs(), setup.encounter(), setup.statuses())))
		{ return false; }
		final int seats = setup.left().size();
		return AcademyActions.sameStockRolePolicy(seats, setup.right().size() + setup.npcs().size(), AcademyActors.hasTrainingParty(seats));
	}

	static boolean stockPolicyContextSource(Objective source)
	{
		return source.domain() == 't' || source.component() && source.first() == 0 && source.second() == 0;
	}

	private static AcademyCampaign.Result runBootstrapped(AcademyCampaign.Recipe recipe, boolean baseline, AcademyKnowledge knowledge,
		BooleanSupplier cancelled, AcademyObjectivePlan.Objective objective, Integer forced,
		OpeningProjection projection, Consumer<PreparedPvpContrast> preparation, PolicyTrace policy)
		throws Exception
	{
		if (cancelled.getAsBoolean()) { throw new InterruptedException("Academy episode cancelled before admission"); }
		final var initialObjects = new AcademyActors.WorldBaseline();
		final int pet = Integer.getInteger("phantom.academy.petControl", 0);
		Throwable primary = null;
		final var npcCast = recipe.setup() == null ? null : recipe.setup().npcCast();
		final boolean seed = recipe.setup() != null && AcademySeedInfinity068.template(recipe.setup().encounter()) > 0;
		final boolean keg = recipe.setup() != null && AcademyPailakaPowderKeg068.template(recipe.setup().encounter()) > 0;
		final boolean dragon = recipe.setup() != null && AcademyPailakaDragon068.template(recipe.setup().encounter()) > 0;
		final var chamber = recipe.setup() == null ? null : AcademyChamberTreasure068.stage(recipe.setup().encounter());
		final Objective scene = policy == null ? objective : policy.source;
		final int distance = scene != null ? scene.distance() : npcCast != null ? AcademyNpcScenario068.OPENING_DISTANCE
			: recipe.setup() != null && recipe.setup().fieldPull() != null ? AcademySocialPull068.OPENING_DISTANCE : 0;
		try (var actors = AcademyActors.open(recipe, pet, distance,
			scene != null ? scene.weaponFamily() : npcCast == null ? null : npcCast.reflectWeapon(),
			objective != null && objective.adaptive() && !seed && !keg && !dragon && chamber == null ? objective.encounter()
				: recipe.setup() != null ? recipe.setup().encounter()
					: objective == null ? System.getProperty("phantom.academy.encounter", "stock") : "ordinary",
			!seed && !keg && !dragon && chamber == null, null, false, null, cancelled))
		{
			AcademyScenario066.applyStatusProgram(actors, recipe, cancelled);
			if (chamber != null) { return AcademyChamberTreasure068.measure(actors, recipe, chamber, chamber.rank(), knowledge, cancelled); }
			if (dragon)
			{
				return AcademyPailakaDragon068.measure(actors, recipe, AcademyPailakaDragon068.rank(recipe.setup().encounter()), knowledge, cancelled);
			}
			if (keg)
			{
				return AcademyPailakaPowderKeg068.measure(actors, recipe,
					org.l2jmobius.gameserver.model.actor.PailakaPowderKeg.rank(), knowledge, cancelled);
			}
			if (recipe.setup() != null && recipe.setup().maguenPlasma() != null)
			{
				if (objective == null) { throw new AcademyActors.Unsupported("EXACT_MAGUEN_OBJECTIVE"); }
				final var rank = org.l2jmobius.gameserver.data.xml.SkillData.getInstance().getExactSkill(objective.first(), objective.firstRank());
				return AcademyMaguen068.measure(actors, recipe, rank, knowledge, cancelled);
			}
			if (recipe.setup() != null && recipe.setup().groundHerb() != 0)
			{
				final var rank = objective == null ? AcademyGroundHerb068.ranks(recipe.setup().groundHerb()).stream().findFirst().orElse(null)
					: org.l2jmobius.gameserver.data.xml.SkillData.getInstance().getExactSkill(objective.first(), objective.firstRank());
				return AcademyGroundHerb068.measure(actors, recipe, rank, knowledge, cancelled);
			}
			if (recipe.setup() != null && recipe.setup().fieldPull() != null)
			{ return AcademySocialPull068.measure(actors, recipe, knowledge, cancelled); }
			if (recipe.setup() != null && recipe.setup().pairedRaidRecovery())
			{ return AcademyRaidPairRecovery068.measure(actors, recipe, AcademyRaidPairRecovery068.rank(), knowledge, cancelled); }
			if (recipe.setup() != null && recipe.setup().pairedRaid())
			{ return AcademyRaidPair068.measure(actors, recipe, knowledge, cancelled); }
			if (npcCast != null)
			{
				final var rank = org.l2jmobius.gameserver.data.xml.SkillData.getInstance().getExactSkill(npcCast.id(), npcCast.rank());
				return AcademyNpcScenario068.measure(actors, recipe, rank, knowledge, cancelled);
			}
			final boolean pvp = actors.monsters().isEmpty();
			final var episode = new AcademyNativeEpisode(actors, pvp);
			try
			{
				return episode.fight(actors, recipe, baseline, knowledge, pvp, cancelled, objective, forced, projection, preparation, policy);
			}
			finally
			{
				for (var handle : episode._pending.values()) { handle.close(); }
			}
		}
		catch (AcademyActors.Unsupported unsupported)
		{
			if (unsupported.getSuppressed().length > 0) { primary = unsupported; throw unsupported; }
			final String reason = unsupported.getMessage().split(":", 2)[0];
			return new AcademyCampaign.Result("UNSUPPORTED_" + reason, List.of(), 0, 0, 0);
		}
		catch (Exception | Error failure)
		{
			primary = failure;
			throw failure;
		}
		finally
		{
			try
			{
				StockCombatTrainingCapture.requireDatabaseFree();
				initialObjects.requireRestored("ACADEMY_WORLD_CLEANUP");
			}
			catch (RuntimeException | Error cleanup)
			{
				if (primary == null) { throw cleanup; }
				primary.addSuppressed(cleanup);
			}
		}
	}

	private AcademyCampaign.Result fight(AcademyActors actors, AcademyCampaign.Recipe recipe, boolean baseline,
		AcademyKnowledge knowledge, boolean pvp, BooleanSupplier cancelled, AcademyObjectivePlan.Objective objective, Integer forced,
		OpeningProjection projection, Consumer<PreparedPvpContrast> preparation, PolicyTrace policy)
		throws InterruptedException
	{
		final List<? extends Creature> opponents = pvp ? actors.right() : actors.monsters();
		final Player focal = actors.left().getFirst();
		final int raidFocus = recipe.setup() == null ? -1 : recipe.setup().raidFocusSlot();
		final Objective rosterObjective = policy == null ? objective : policy.source;
		if (raidFocus >= 0 && (rosterObjective == null || !rosterObjective.matchesFixture(recipe) || pvp))
		{ throw new AcademyActors.Unsupported("EXACT_RAID_FOCUS_OBJECTIVE"); }
		final Creature enemy = opponents.get(Math.max(0, raidFocus));
		final boolean raidAssist = raidFocus >= 0;
		if (raidAssist && (!(opponents.getFirst() instanceof org.l2jmobius.gameserver.model.actor.instance.RaidBoss)
			|| !(enemy instanceof org.l2jmobius.gameserver.model.actor.instance.Monster monster)
			|| raidFocus > 0 && (!monster.isRaidMinion() || monster.getLeader() != opponents.getFirst())))
		{ throw new AcademyActors.Unsupported("EXACT_RAID_FOCUS_NATIVE_ROSTER"); }
		final boolean evaluating = objective != null && objective.adaptive() && objective.product() != AcademyKnowledge.Product.EFFECT && forced == null;
		Player secondOwner = objective == null || !objective.trajectory() ? null :
			objective.product() == AcademyKnowledge.Product.GROUP ? (actors.left().size() >= 2 ? actors.left().get(1) : null) : focal;
		if (objective != null && objective.trajectory() && secondOwner == null) { throw new AcademyActors.Unsupported("TRAJECTORY_ROSTER"); }
		final Player patient = objective == null || !objective.support() ? null : lessonPatient(actors.left(), focal, objective);
		AcademyTactics.GroupStep groupStep = null;
		String initial = "";
		final Creature target = patient == null ? enemy : patient;
		if (objective != null)
		{
			final boolean farmTransfer = objective.domain() == 'o' && !objective.blindFixturePin().isEmpty();
			if (farmTransfer && objective.product() == AcademyKnowledge.Product.CHOICE)
			{
				final long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(4);
				final var contact = AcademyRaidReinforcement068.hitThatDamages(focal, (org.l2jmobius.gameserver.model.actor.instance.Monster) enemy,
					until, cancelled);
				while (focal.isAttackingOrCastingNow() && System.nanoTime() < until) { AcademyNpcScenario068.pause(cancelled); }
				if (contact == null || !focal.isInCombat() || enemy.isAlikeDead() || focal.isAttackingOrCastingNow())
				{ throw new AcademyActors.Unsupported("EXACT_SOLO_FARM_CONTACT"); }
				add("lessonFarmContactHp", contact.hp());
			}
			if (farmTransfer && objective.product() == AcademyKnowledge.Product.GROUP && focal.calculateDistance3D(enemy) > 28)
			{
				if (!AcademyActions.arenaPath(focal, enemy.getLocation())) { throw new AcademyActors.Unsupported("EXACT_GROUP_FARM_APPROACH"); }
				final long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
				org.l2jmobius.gameserver.model.actor.PlayerNativeWork.run(focal, List.of(enemy), "ACADEMY_FARM_GROUP_APPROACH",
					() -> focal.moveToLocation(enemy.getX(), enemy.getY(), enemy.getZ(), 16));
				// Both arms must reach the native destination before hashing the opening.
				// Stopping on the first in-range tick gives identical fixtures different positions.
				while (focal.isMoving() && System.nanoTime() < until)
				{ AcademyNpcScenario068.pause(cancelled); }
				if (focal.isMoving() || focal.calculateDistance3D(enemy) > 28)
				{
					focal.stopMove(null);
					throw new AcademyActors.Unsupported("EXACT_GROUP_FARM_APPROACH");
				}
			}
			if (objective.product() == AcademyKnowledge.Product.GROUP && (raidAssist || secondOwner.getPlayerClass() != focal.getPlayerClass()))
			{
				if (patient != null) { patient.setTarget(enemy); }
				else
				{
					if (raidAssist || farmTransfer) { actors.left().forEach(actor -> actor.setTarget(enemy)); }
					else
					{
						prepareGroupTarget(focal, secondOwner, enemy, recipe.level());
					}
				}
				groupStep = AcademyTactics.groupStep(focal, target);
				if (groupStep == null || (raidAssist || farmTransfer) && groupStep.healing())
				{ throw new AcademyActors.Unsupported("GROUP_COMPLEMENTARY_CAPABILITY"); }
				secondOwner = groupStep.performer();
				add("trajectoryRoleTarget", groupStep.target().getObjectId());
				add("trajectoryRoleOwner", secondOwner.getObjectId());
				add("trajectoryRoleEpoch", secondOwner.getNativeWorkOwner().epoch());
			}
			if (objective.effect().equals("CONTROL") && java.util.stream.IntStream.of(objective.first(), objective.second())
				.filter(id -> id > 0).mapToObj(id -> AcademyTactics.trainingSkill(focal, id)).filter(java.util.Objects::nonNull)
				.anyMatch(skill -> AcademyMechanics.bindings(skill).stream().anyMatch(b -> b.handler().equals("TargetCancel"))))
			{ AcademyScenario066.announcedCast(actors, enemy, focal, cancelled); }
			if (pvp && patient != null) { patient.setTarget(enemy); }
			if (objective.effect().equals("AGGRO"))
			{
				if (!(enemy instanceof org.l2jmobius.gameserver.model.actor.instance.Monster monster) || actors.left().size() < 2)
				{ throw new AcademyActors.Unsupported("THREAT_PARTY_RECIPIENT"); }
				final var ally = actors.left().get(1);
				if (!AcademyActors.opponents(ally, monster) || !monster.isAutoAttackable(ally)
					|| !org.l2jmobius.gameserver.geoengine.GeoEngine.getInstance().canSeeTarget(ally, monster))
				{ throw new AcademyActors.Unsupported("THREAT_PARTY_ATTACK"); }
				final var attack = org.l2jmobius.gameserver.ai.Intention.ATTACK;
				org.l2jmobius.gameserver.model.actor.PlayerNativeWork.run(ally, "ACADEMY_THREAT_SETUP", () ->
				{
					ally.setTarget(monster);
					ally.getAI().setIntention(attack, monster);
				});
				final long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(Math.min(6, recipe.durationSeconds()));
				while (!monster.isDead() && !ally.isDead() && System.nanoTime() < until
					&& (monster.getMostHated() != ally || !monster.hasAI() || monster.getAI().getAttackTarget() != ally))
				{
					if (cancelled.getAsBoolean()) { throw new InterruptedException("Academy threat setup cancelled"); }
					Thread.sleep(20);
				}
				ally.abortAttack();
				ally.getAI().setIntention(org.l2jmobius.gameserver.ai.Intention.IDLE);
				if (monster.isDead() || ally.isDead() || monster.getMostHated() != ally || !monster.hasAI() || monster.getAI().getAttackTarget() != ally)
				{ throw new AcademyActors.Unsupported("NATIVE_PRIOR_THREAT"); }
			}
			if (patient != null && !objective.effect().equals("BUFF")) { patient.setCurrentHp(.12 * patient.getMaxHp()); }
			if (focal != target) { focal.setHeading(org.l2jmobius.gameserver.util.LocationUtil.calculateHeadingFrom(focal, target)); }
			enemy.setHeading(org.l2jmobius.gameserver.util.LocationUtil.calculateHeadingFrom(enemy, focal));
			initial = initialDigest(actors.left(), opponents, recipe.setup());
			add("lessonOpeningNeed", patient == null ? enemy.getCurrentHp() + enemy.getCurrentCp()
				: patient.getMaxRecoverableHp() - patient.getCurrentHp());
			add("lessonHorizonMs", 1000d * recipe.durationSeconds());
			add("lessonOpeningDistance", focal.calculateDistance3D(target));
			add("lessonOpeningMp", focal.getCurrentMp());
			add("lessonOpeningWeapon", focal.getActiveWeaponItem() == null ? 0 : focal.getActiveWeaponItem().getId());
			if (raidAssist)
			{
				add("lessonRaidFocusTarget", enemy.getObjectId());
				add("lessonRaidFocusSlot", raidFocus);
			}
		}
		if (preparation != null)
		{
			focal.setTarget(target);
			final var choice = AcademyActions.preparePvPDirectContrast(focal, target.asPlayer(), objective.second(), objective.secondRank(), objective.product());
			preparation.accept(new PreparedPvpContrast(initial, choice, choice.admission().status().name()));
			return new AcademyCampaign.Result("UNSUPPORTED_PREPARATION_ONLY", List.of(), 0, 0, 0);
		}
		final boolean enactProjection = projection != null && projection.enact();
		int projectedOpening = -1;
		String projectedRelation = null;
		if (projection != null && objective != null && (forced != null || enactProjection) && recipe.holdout() == projection.independent()
			&& AcademyTacticalProjection.projectableOpening(objective))
		{
			// Only the hostile lesson selects its target before checking the native relation.
			if (!objective.support()) { focal.setTarget(target); }
			final var frame = AcademyTacticalProjection.capture(objective, focal, target, opponents);
			projection.capture().accept(frame);
			if (enactProjection || projection.screen() != null)
			{
				final var comparison = AcademyTacticalProjection.evaluate(objective, frame);
				final int preferred = AcademyTacticalProjection.preferredOpening(objective, comparison);
				if (projection.screen() != null)
				{
					projection.screen().accept(comparison);
					if (preferred < 0) { return null; }
				}
				if (enactProjection)
				{
					projectedOpening = preferred;
					if (projectedOpening >= 0) { projectedRelation = frame.relation(); }
				}
			}
		}
		if (enactProjection && projectedOpening < 0)
		{
			return new AcademyCampaign.Result("UNSUPPORTED_INDEPENDENT_OPENING_PROJECTION", List.of(), 0, 0, 0, _metrics);
		}
		final boolean projectedActor = enactProjection && !baseline;
		final var projectedParty = projectedActor && objective.product() == Product.GROUP ? focal.getParty() : null;
		final var projectedRoster = projectedParty == null ? List.<Player>of() : List.copyOf(projectedParty.getMembers());
		final var admittedGroupStep = groupStep;
		if (projectedActor && objective.product() == Product.GROUP)
		{
			final var role = projectedGroupStep(objective, projectedRelation, projectedOpening, secondOwner, target, groupStep);
			if (role == null || projectedParty == null || !projectedRoster.contains(role.performer()))
			{ return new AcademyCampaign.Result("UNSUPPORTED_INDEPENDENT_GROUP_CONTINUATION", List.of(), 0, 0, 0, _metrics); }
			_projectedGroup = new GroupContinuation(role);
		}
		if (policy != null) { policy.initial = initialDigest(actors.left(), opponents, recipe.setup()); }
		final RolePolicy challenger = policy == null ? RolePolicy.COMBINED : policy.challenger;
		final var starting = Stock.snapshot(actors.left());
		final Stock rightStarting = _bilateral == null ? null : Stock.snapshot(actors.right());
		final long started = System.nanoTime();
		if (objective != null)
		{
			add("lessonOpeningAmmo", starting.ammo());
			_opening = evaluating && !projectedActor ? AcademyActions.evaluationOpening(focal, actors.left(), opponents, target,
				objective.first(), objective.firstRank(), objective.second(), objective.secondRank(), objective.support(), pvp, knowledge, objective.product())
				: AcademyActions.lessonOpening(focal, target,
				objective.first(), objective.firstRank(), objective.second(), objective.secondRank(), objective.support(),
				projectedActor ? Integer.valueOf(projectedOpening) : forced, knowledge,
				objective.trajectory() ? objective.product() : AcademyKnowledge.Product.CHOICE, projectedRelation);
			if (_opening.pending() == null)
			{
				return new AcademyCampaign.Result("UNSUPPORTED_" + _opening.refusal(), List.of(), 0, 0, 0, _metrics);
			}
			_pending.put(focal, _opening.pending());
			add("leftDispatches", 1);
			if (projectedActor && _opening.skillId() == projectedOpening) { add(PROJECTED_OPENING_ENACTED, 1); }
		}
		if (_bilateral != null)
		{
			initial = _bilateral.initial();
			add("lessonHorizonMs", 1000d * recipe.durationSeconds());
			add("lessonOpeningNeed", enemy.getCurrentHp() + enemy.getCurrentCp());
			_rightScoreInputs = new HashMap<>();
			_rightScoreInputs.put("lessonHorizonMs", 1000d * recipe.durationSeconds());
			_rightScoreInputs.put("lessonOpeningNeed", focal.getCurrentHp() + focal.getCurrentCp());
			if (_bilateral.leftFirst())
			{
				_opening = dispatchPvp(_bilateral.left(), "left");
				_rightOpening = dispatchPvp(_bilateral.right(), "right");
			}
			else
			{
				_rightOpening = dispatchPvp(_bilateral.right(), "right");
				_opening = dispatchPvp(_bilateral.left(), "left");
			}
		}
		final long duration = TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		final long idleLimit = Math.min(duration, TimeUnit.SECONDS.toNanos(18));
		long lastProgress = started;
		int turn = Math.floorMod(recipe.seed(), _fighters.size());
		boolean secondAttempted = false;
		String outcome;
		while (true)
		{
			if (Thread.interrupted() || cancelled.getAsBoolean()) { throw new InterruptedException("Academy episode interrupted"); }
			final long now = System.nanoTime();
			for (var fighter : _fighters)
			{
				if (settle(fighter, TimeUnit.NANOSECONDS.toMillis(now - started))) { lastProgress = now; }
			}
			if (!evaluating && groupStep != null && !secondAttempted && !_pending.containsKey(focal) && _openingReceipt < 0)
			{
				secondAttempted = true;
				add("trajectoryOpeningWithoutEffect", 1);
			}
			final int left = alive(actors.left());
			final int right = alive(opponents);
			if (left == 0 || right == 0)
			{
				outcome = left == right ? "DRAW" : right == 0 ? "WIN" : "LOSS";
				final long drainUntil = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(250);
				while (!_pending.isEmpty() && System.nanoTime() < drainUntil && !cancelled.getAsBoolean())
				{
					for (var fighter : _fighters) { settle(fighter, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)); }
					if (!_pending.isEmpty()) { Thread.sleep(10); }
				}
				break;
			}
			if (_settled.size() >= AcademyCampaign.MAX_EPISODE_ACTIONS - _fighters.size())
			{ outcome = "EVENT_BUDGET"; break; }
			if (now - started >= duration) { outcome = "TIMEOUT"; break; }
			if (now - lastProgress >= idleLimit) { outcome = "NO_PROGRESS"; break; }
			if (_leftGroup != null && advanceBilateralGroup())
			{
				Thread.sleep(100);
				continue;
			}
			if (_projectedGroup != null && _projectedGroup.waiting())
			{
				_projectedGroup.advance(focal, _openingReceipt, _metrics, "left",
					() -> focal.getParty() == projectedParty && projectedRoster.equals(projectedParty.getMembers())
						&& projectedRoster.stream().allMatch(AcademyActors::current) && !focal.isAlikeDead() && focal.getTarget() == target
						&& (admittedGroupStep == null || legalProjectedRole(focal, target, admittedGroupStep)));
			}
			for (int i = 0; i < _fighters.size(); i++)
			{
				final var f = _fighters.get((turn + i) % _fighters.size());
				if (f.actor().isDead() || _pending.containsKey(f.actor())) { continue; }
				if (_projectedGroup != null && f.actor() == _projectedGroup._role.performer() && _projectedGroup.waiting()) { continue; }
				// Give both arms the same response window, including direct group checks.
				if (evaluating && groupStep != null && (!objective.blindFixturePin().isEmpty() || !pvp && groupStep.healing())
					&& f.actor() == secondOwner && _pending.containsKey(focal) && _openingReceipt < 0) { continue; }
				// A self cast changes the leader's target, invalidating the outstanding
				// group proposal. Let the healer choose once before a second leader action.
				if (evaluating && !pvp && groupStep != null && groupStep.healing() && _openingReceipt >= 0 && !secondAttempted)
				{
					if (f.actor() == focal && !secondOwner.isAlikeDead()) { continue; }
					if (f.actor() == secondOwner) { secondAttempted = true; }
				}
				// Let the prescribed partners resolve the intervention before free play can
				// kill its target or spend the same healing opportunity.
				if (!evaluating && groupStep != null && (!secondAttempted || _continuation != null && _pending.containsKey(secondOwner))
					&& f.actor() != secondOwner
					&& !secondOwner.isAlikeDead()) { continue; }
				if (!evaluating && !secondAttempted && f.actor() == secondOwner)
				{
					if (_openingReceipt < 0 || secondOwner.isAttackingOrCastingNow() || secondOwner.isCastingSimultaneouslyNow()
						|| secondOwner.getQueuedSkill() != null) { continue; }
					secondAttempted = true;
					if (groupStep != null && _settled.get(_openingReceipt).effective() <= 0)
					{
						add("trajectoryOpeningWithoutEffect", 1);
						continue;
					}
					final boolean useSecond = _opening.skillId() == objective.first();
					final int next = groupStep != null ? groupStep.skillId() : useSecond ? objective.second() : objective.first();
					final int rank = groupStep != null ? groupStep.rank() : useSecond ? objective.secondRank() : objective.firstRank();
					final var follow = AcademyActions.lessonOpening(secondOwner, groupStep != null ? groupStep.target() : target,
						next, rank, next, rank, groupStep != null ? groupStep.healing() : objective.support(), next, AcademyKnowledge.empty(),
						!pvp && groupStep != null ? AcademyKnowledge.Product.GROUP : AcademyKnowledge.Product.CHOICE);
					_continuation = follow.pending();
					if (_continuation != null)
					{
						_pending.put(secondOwner, _continuation);
						add("leftDispatches", 1);
					}
					else { add("trajectoryFollowupRefused", 1); }
					continue;
				}
				final boolean candidate = objective == null && f.learner() && !baseline;
				final var handle = AcademyActions.chooseAndDispatch(f.actor(), f.allies(), f.opponents(), pvp,
					candidate ? challenger : RolePolicy.STOCK, candidate || evaluating && f.learner() ? knowledge : AcademyKnowledge.empty());
				if (handle != null)
				{
					if (policy != null && candidate) { add("initialPolicyCandidateDispatches", 1); }
					if (evaluating && f.actor() == secondOwner && _continuation == null && handle.continues(_opening.pending()))
					{ _continuation = handle; add("trajectoryApplied", 1); }
					_pending.put(f.actor(), handle);
					add(f.learner() ? "leftDispatches" : "rightDispatches", 1);
				}
			}
			turn = (turn + 1) % _fighters.size();
			// Wake for receipts and new legal actions; never advance the native engine's clock.
			Thread.sleep(100);
		}
		add("unsettledAtEnd", _pending.size());
		add("unsettledMpAtEnd", _pending.values().stream().mapToDouble(AcademyActions.Pending::unsettledNativeMp).sum());
		Stock.snapshot(actors.left()).consumptionSince(starting, _metrics);
		add("leftVitalityFraction", vitality(actors.left()));
		add("rightVitalityFraction", vitality(opponents));
		add("leftRemainingMp", actors.left().stream().mapToDouble(Player::getCurrentMp).sum());
		if (objective != null || _bilateral != null || policy != null)
		{
			add("lessonRemainingMp", mpFraction(focal));
			if (patient != null) { add("lessonPatientVitality", Math.clamp(patient.getCurrentHp() / Math.max(1d, patient.getMaxHp()), 0d, 1d)); }
		}
		if (_bilateral != null)
		{
			Stock.snapshot(actors.right()).consumptionSince(rightStarting, _rightScoreInputs);
			_rightScoreInputs.put("leftVitalityFraction", _metrics.get("rightVitalityFraction"));
			_rightScoreInputs.put("rightVitalityFraction", _metrics.get("leftVitalityFraction"));
			_rightScoreInputs.put("lessonRemainingMp", mpFraction(_bilateral.right().actor()));
		}
		final var opening = opening(_opening, initial, _openingReceipt);
		return new AcademyCampaign.Result(outcome, List.copyOf(_settled), alive(actors.left()), alive(opponents),
			TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started), Map.copyOf(_metrics), opening);
	}

	private static AcademyTactics.GroupStep projectedGroupStep(Objective objective, String relation, int opening,
		Player partner, Creature target, AcademyTactics.GroupStep role)
	{
		if (!AcademyKnowledge.policyRelation(Product.GROUP, relation) || partner == null) { return null; }
		final String roster = relation.substring(0, relation.lastIndexOf('@'));
		if (role != null) { return roster.endsWith(role.marker()) ? role : null; }
		if (roster.contains(":H") || roster.contains(":D")) { return null; }
		// The homogeneous group contract uses the other admitted opening through the designated partner.
		final boolean second = opening == objective.first();
		final int id = second ? objective.second() : objective.first(), rank = second ? objective.secondRank() : objective.firstRank();
		final var skill = id == 0 ? null : AcademyTactics.trainingSkill(partner, id);
		return id == 0 || skill != null && skill.getLevel() == rank
			? new AcademyTactics.GroupStep(partner, target, skill, 1, objective.support()) : null;
	}

	private static boolean legalProjectedRole(Player opener, Creature target, AcademyTactics.GroupStep role)
	{
		// Native conditions can invalidate the frozen step. A new priority order cannot replace it after the opening.
		final var hostile = target instanceof Player patient && AcademyActors.allies(opener, patient) ? patient.getTarget() : target;
		return AcademyTactics.legalFollowup(role.performer(), role.target(), role.skill(), role.healing())
			&& (role.healing() ? role.target() == opener && AcademyTactics.groupHeal(opener, target) != null
				: role.target() == hostile && role.performer().getTarget() == hostile);
	}

	private AcademyActions.LessonOpening dispatchPvp(PvpLeader leader, String side)
	{
		final var arm = leader.arm();
		final var opening = AcademyActions.lessonOpening(leader.actor(), leader.target(), 0, 0, arm.skill(), arm.rank(), false, arm.action(),
			AcademyKnowledge.empty(), leader.continuation() == null ? Product.CHOICE : Product.GROUP, leader.relation());
		if (opening.pending() == null)
		{
			final String expected = PhantomCombatScenarioGenerator.digest(leader.relation());
			final String observed = opening.relation().isEmpty() ? "-" : PhantomCombatScenarioGenerator.digest(opening.relation());
			throw new AcademyActors.Unsupported("BILATERAL_DISPATCH:" + side + ":" + opening.refusal() + ":" + expected + ":" + observed);
		}
		_pending.put(leader.actor(), opening.pending());
		if (opening.skillId() != arm.action() || opening.pending().skillRank() != arm.actionRank() || !opening.relation().equals(leader.relation())
			|| opening.compared() || opening.effectConsulted())
		{ throw new AcademyActors.Unsupported("BILATERAL_OPENING_MISMATCH:" + side); }
		add(side + "Dispatches", 1);
		return opening;
	}

	private boolean advanceBilateralGroup()
	{
		if (_bilateral.leftFirst())
		{
			_leftGroup.advance(_bilateral.left().actor(), _openingReceipt, _metrics, "left", null);
			_rightGroup.advance(_bilateral.right().actor(), _rightOpeningReceipt, _rightScoreInputs, "right", null);
		}
		else
		{
			_rightGroup.advance(_bilateral.right().actor(), _rightOpeningReceipt, _rightScoreInputs, "right", null);
			_leftGroup.advance(_bilateral.left().actor(), _openingReceipt, _metrics, "left", null);
		}
		return _leftGroup.waiting() || _rightGroup.waiting();
	}

	private static AcademyCampaign.Opening opening(AcademyActions.LessonOpening opening, String initial, int index)
	{
		return opening == null ? null : new AcademyCampaign.Opening(opening.relation(), initial, opening.skillId(), index,
			opening.compared(), opening.effectConsulted());
	}

	private static double mpFraction(Player actor)
	{
		return Math.clamp(actor.getCurrentMp() / Math.max(1d, actor.getMaxMp()), 0d, 1d);
	}

	private static Player lessonPatient(List<Player> team, Player focal, AcademyObjectivePlan.Objective objective)
	{
		final var skill = focal.getKnownSkill(objective.second());
		if (objective.single() && skill != null && skill.getTargetType() == TargetType.SELF) { return focal; }
		if (team.size() < 2) { throw new AcademyActors.Unsupported("OBJECTIVE_PATIENT_UNAVAILABLE"); }
		return team.get(1);
	}

	private boolean settle(Fighter fighter, long elapsedMillis)
	{
		final var handle = _pending.get(fighter.actor());
		if (handle == null) { return false; }
		final var receipt = handle.poll();
		if (receipt == null) { return false; }
		_pending.remove(fighter.actor());
		handle.close();
		if (!receipt.verified())
		{
			add("unconfirmed", 1);
			add("unconfirmedNativeMp", handle.unsettledNativeMp());
			return false;
		}
		final String side = fighter.learner() ? "left" : "right";
		add(side + "Settlements", 1);
		add(side + "MpSpent", receipt.mpSpent());
		add("settled" + receipt.mechanic().replace("_", ""), 1);
		switch (receipt.reason())
		{
			case "native-hit-pool-write", "native-cast-pool-write" ->
			{
				add(side + "HpDamage", receipt.hp());
				add(side + "CpDamage", receipt.cp());
			}
			case "native-attack-evaded" -> add("confirmedMisses", 1);
			case "native-contact-without-pool-write", "native-cast-without-pool-write" -> add("withoutPoolWrite", 1);
			case "exact-native-heal-write", "native-party-heal-aggregate" -> add("effectiveHealing", receipt.amount());
			case "native-movement" -> add("distanceMoved", receipt.amount());
			default -> { }
		}
		if (receipt.academyApplied()) { add("appliedSettlements", 1); }
		if (_opening != null && handle == _opening.pending())
		{
			if (_bilateral != null) { _bilateral.left().verify(receipt); }
			_openingReceipt = _settled.size();
			if (_opening.compared()) { add("comparedSettlements", 1); }
		}
		if (_rightOpening != null && handle == _rightOpening.pending())
		{
			_bilateral.right().verify(receipt);
			_rightOpeningReceipt = _settled.size();
		}
		if (_leftGroup != null)
		{
			if (fighter.learner()) { _leftGroup.settle(handle, receipt, _settled.size(), _metrics); }
			else { _rightGroup.settle(handle, receipt, _settled.size(), _rightScoreInputs); }
		}
		if (_projectedGroup != null && _projectedGroup.settle(handle, receipt, _settled.size(), _metrics)) { add("trajectoryApplied", 1); }
		if (handle == _continuation)
		{
			add("trajectoryReceipt", _settled.size());
			add("trajectoryRank", handle.skillRank());
			final double paid = handle.paidHealHp(receipt);
			if (paid > 0) { _metrics.put("trajectoryHealHpPaid", paid); }
		}
		_settled.add(AcademyCampaign.Action.from(receipt, elapsedMillis, fighter.learner()));
		return receipt.amount() > 0 || receipt.reason().equals("native-attack-evaded");
	}

	private void add(String name, double value) { _metrics.merge(name, value, Double::sum); }

	private static int alive(List<? extends Creature> actors)
	{
		return (int) actors.stream().filter(actor -> actor.isSpawned() && !actor.isDead()).count();
	}

	static String initialDigest(List<Player> players, List<? extends Creature> enemies)
	{
		return initialDigest(players, enemies, null);
	}

	static String initialDigest(List<Player> players, List<? extends Creature> enemies, AcademyScenarioSpec spec)
	{
		return initialDigest(players, enemies, spec, true);
	}

	static String initialDigest(List<Player> players, List<? extends Creature> enemies, AcademyScenarioSpec spec, boolean withPlacement)
	{
		final int declaredHp = spec == null ? 0 : spec.left().getFirst().initialHpPermille();
		final var health = declaredHp == 0 ? null : STARTING_HEALTH.get();
		if (health != null)
		{
			if (players.isEmpty()) { throw new AcademyActors.Unsupported("INITIAL_REPRESENTATIVE_LEAD_MISSING"); }
			final var lead = players.getFirst();
			final double actualHp = 1000 * lead.getCurrentHp() / lead.getMaxRecoverableHp();
			// Non-overlapping bands allow a small native regeneration tick.
			if (!Double.isFinite(actualHp) || lead.isAlikeDead() || Math.abs(actualHp - declaredHp) > 20)
			{ throw new AcademyActors.Unsupported("INITIAL_REPRESENTATIVE_HP_DRIFT"); }
		}
		final var text = new StringBuilder();
		java.util.stream.Stream.concat(players.stream(), enemies.stream()).forEach(actor ->
		{
			text.append(actor.getId()).append('/').append(actor.getLevel()).append('/');
			if (withPlacement)
			{
				text.append(actor.getX()).append('/').append(actor.getY()).append('/').append(actor.getZ()).append('/')
					.append(actor.getHeading()).append('/');
			}
			text.append(actor.getCurrentHp()).append('/').append(actor.getCurrentCp()).append('/').append(actor.getCurrentMp()).append('\n');
			if (actor instanceof Player player)
			{
				text.append(player.getActiveClass()).append('\n');
				player.getInventory().getItems().stream().map(item -> item.getId() + "/" + item.getCount() + "/"
					+ item.getEnchantLevel() + "/" + item.isEquipped()).sorted().forEach(item -> text.append(item).append('\n'));
				final var weapon = player.getActiveWeaponInstance();
				if (weapon != null) { text.append(weapon.getAttackElementType()).append('/').append(weapon.getAttackElementPower()).append('\n'); }
				player.getInventory().getItems().stream().filter(item -> item.isAugmented()).map(item ->
					"augment/" + item.getId() + "/" + item.getAugmentation().getAugmentationId()).sorted().forEach(value -> text.append(value).append('\n'));
				for (int slot = 1; slot <= 3; slot++)
				{
					final var henna = player.getHenna(slot);
					if (henna != null) { text.append("henna/").append(slot).append('/').append(henna.getDyeId()).append('\n'); }
				}
			}
			else if (actor instanceof org.l2jmobius.gameserver.model.actor.instance.Monster monster)
			{ text.append(monster.getChampionType()).append('\n'); }
			if (spec != null)
			{
				appendInitialEffects(text, actor);
				if (actor instanceof Player player)
				{
					player.getAutoSoulShot().stream().sorted().forEach(id -> text.append("auto/").append(id).append('\n'));
					if (player.getAgathionId() > 0) { text.append("agathion/").append(player.getAgathionId()).append('\n'); }
					if (player.getTransformation() != null) { text.append("form/").append(player.getTransformation().getId()).append('\n'); }
					player.getInventory().getItems().stream().filter(item -> item.isEquipped() && item.isShadowItem())
						.map(item -> item.getId() + "/" + item.getMana()).sorted().forEach(state -> text.append("item-mana/").append(state).append('\n'));
				}
			}
		});
		if (spec != null)
		{
			for (int slot : spec.linkedActors().keySet())
			{
				final var owner = slot < players.size() ? players.get(slot) : enemies.get(slot - players.size()).asPlayer();
				final var summon = owner.getSummon();
				if (summon == null || !summon.isSpawned()) { throw new AcademyActors.Unsupported("EXACT_STATUS_COMPANION_LOST:" + slot); }
				text.append("linked/").append(slot).append('/').append(summon.getId()).append('/').append(summon.getLevel())
					.append('/').append(summon.getCurrentHp()).append('/').append(summon.getCurrentMp()).append('\n');
				final var actor = slot < players.size() ? spec.left().get(slot) : spec.right().get(slot - players.size());
				if (actor.beastShots() != null)
				{
					for (var type : org.l2jmobius.gameserver.model.item.enums.ShotType.values())
					{
						if (summon.isChargedShot(type)) { text.append("linked-shot/").append(type).append('\n'); }
					}
				}
				appendInitialEffects(text, summon);
			}
		}
		final String digest = PhantomCombatScenarioGenerator.digest(text.toString());
		if (health != null) { health.witnessed.add(digest); }
		return digest;
	}

	private static void appendInitialEffects(StringBuilder text, Creature actor)
	{
		actor.getEffectList().getEffects().stream().filter(effect -> effect.isInUse())
			.map(effect -> effect.getSkill().getId() + "/" + effect.getSkill().getLevel()).sorted()
			.forEach(effect -> text.append("effect/").append(effect).append('\n'));
	}

	private static double vitality(List<? extends Creature> team)
	{
		return team.stream().mapToDouble(actor -> actor.isDead() ? 0 :
			Math.clamp((actor.getCurrentHp() + actor.getCurrentCp()) / Math.max(1, actor.getMaxHp() + actor.getMaxCp()), 0, 1))
			.average().orElse(0);
	}
}
