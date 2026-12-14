package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.*;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.field;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.manifest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.concurrent.TimeUnit;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.model.actor.AcademyImpact;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.actor.holders.creature.EffectList.AbnormalSlot;
import org.l2jmobius.gameserver.model.conditions.ConditionGameTime;
import org.l2jmobius.gameserver.model.events.EventDispatcher;
import org.l2jmobius.gameserver.model.events.EventType;
import org.l2jmobius.gameserver.model.item.enums.ShotType;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.options.OptionSkillType;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.model.stats.Stat;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicAttackModel.Forecast;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicAttackModel.FixedPools;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicAttackModel.OpeningComponent;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicAttackModel.PositiveHitBranches;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicAttackModel.Route;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCastComponentFamily072.BuffOverlay;
import org.l2jmobius.gameserver.phantoms.combat.AcademyNativeWorkWave072.RankOrder;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.combat.AcademyOrdinaryGeometry.MeleeContact;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Augment;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Piece;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.AcademyEquipment066;
import org.l2jmobius.gameserver.phantoms.player.AcademyEquipment066.AugmentRoutes;
import org.l2jmobius.gameserver.phantoms.player.AcademyPreparedEnchant072;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;
import org.l2jmobius.gameserver.taskmanagers.GameTimeTaskManager;

/** Share initial discovery after independently preparing the stock state of each original fixture. */
public final class AcademyPreparedOpeningFamily072
{
	private enum Mode
	{
		HENNA("ACADEMY_UNARMED_HENNA_OPENING/1", "henna"),
		AUGMENT("ACADEMY_AUGMENT_PROJECTED_OPENING/1", "augment"),
		COMPONENTS(AcademyBasicFixtureFamily072.COMPONENT_LAW, "components"),
		IMPACT(AcademyBasicFixtureFamily072.IMPACT_COMPONENT_LAW, "components"),
		STOCK(AcademyBasicFixtureFamily072.STOCK_CONTACT_LAW, "components"),
		SETTLEMENT(AcademyBasicFixtureFamily072.STOCK_SETTLEMENT_LAW, "components"),
		STATUS(AcademyBasicFixtureFamily072.STOCK_STATUS_OPENING_LAW, "components"),
		PARTY_STATUS(AcademyBasicFixtureFamily072.STOCK_PARTY_STATUS_LAW, "components"),
		DIRECTIONAL(AcademyBasicFixtureFamily072.DIRECTIONAL_REACTION_LAW, "components"),
		STATUS_CHAIN(AcademyStatusChain072.VERSION, "components"),
		OPPONENT_STATUS(AcademyStatusChain072.OPPONENT_VERSION, "components"),
		EXTENDED_OPPONENT_STATUS(AcademyStatusChain072.EXTENDED_OPPONENT_VERSION, "components"),
		OPTION_REACTION(AcademyOptionContact072.VERSION, "components"),
		FRESH_AUGMENT(AcademyBasicFixtureFamily072.FRESH_AUGMENT_LAW, "components"),
		COMPOSED_STATUS_CHAIN(AcademyBasicFixtureFamily072.COMPOSED_STATUS_CHAIN_LAW, "components");

		final String law, name;
		Mode(String law, String name) { this.law = law; this.name = name; }
		boolean components() { return this == COMPONENTS || inspectReactions(); }
		boolean inspectReactions() { return this == IMPACT || this == OPTION_REACTION || this == FRESH_AUGMENT || stockContact(); }
		boolean stockContact() { return this == STOCK || settlement(); }
		boolean settlement() { return this == SETTLEMENT || this == DIRECTIONAL || projectsStatus() || projectsChain(); }
		boolean projectsStatus() { return this == STATUS || this == PARTY_STATUS; }
		boolean projectsChain() { return this == STATUS_CHAIN || this == COMPOSED_STATUS_CHAIN || opponentStatus(); }
		boolean directional() { return this == DIRECTIONAL || opponentStatus(); }
		boolean opponentStatus() { return this == OPPONENT_STATUS || this == EXTENDED_OPPONENT_STATUS; }
	}

	private enum Preparation { EXACT, HENNA, AUGMENT, EQUIPMENT, STOCK }
	private record Base(int profession, int level, String equipment) { }
	private record StatusInput(Skill skill, RankOrder rankOrder, int source, int recipient)
	{
		String family() { return (rankOrder == null ? "OWNED" : "PREPARED") + ":" + skill.getTargetType(); }
	}
	private record StatusProjection(List<Forecast> laws, boolean leadAffected) { }
	private record Candidate(Objective objective, Recipe recipe, Preparation type, List<Integer> dyes, Piece piece,
		MeleeContact primary, MeleeContact reverse, Recipe baseRecipe, StatusInput status, AcademyStatusChain072.Program chain)
	{
		String id() { return objective.id(); }
		Augment augment() { return piece == null ? null : piece.augment(); }
		String equipment()
		{
			return piece == null ? "" : new Piece(piece.id(), piece.enchant(), piece.attributes(), null, piece.mana()).encode();
		}
		String preparation(Mode mode)
		{
			if (mode.components()) { return "fixture:" + objective.fixturePin(); }
			final var aug = augment();
			return aug == null ? "henna:" + dyes.stream().map(String::valueOf).collect(Collectors.joining(","))
				: "augment:" + aug.stone() + ":" + aug.first() + ":" + aug.second();
		}
	}
	private record Projection(String context, String band, List<?> laws) { }
	private record Profile(String family, String forecast) { }
	private record Boundary(Candidate member, List<Forecast> laws, double expectedDamage, List<Set<Integer>> footprints,
		AcademyOptionContact072.Trigger option) { }
	private record Pair(Boundary first, Boundary second) { }
	private static final Comparator<Boundary> BOUNDARY_ORDER = Comparator.<Boundary>comparingInt(boundary ->
		boundary.member().chain() == null ? 0 : boundary.member().chain().steps().size()).thenComparingDouble(Boundary::expectedDamage)
		.thenComparing(boundary -> boundary.member().id());
	private static final class Group
	{
		final Projection projection;
		final List<Candidate> members = new ArrayList<>();
		final List<Forecast> commonLaws;
		Boundary leastDamage;
		Boundary mostDamage;

		Group(Projection projection, List<Forecast> commonLaws)
		{
			this.projection = projection;
			this.commonLaws = commonLaws;
		}

		void add(Candidate candidate, List<Forecast> laws, List<Set<Integer>> footprints, AcademyOptionContact072.Trigger option, boolean challenge)
		{
			members.add(candidate);
			if (commonLaws != null || !challenge) { return; }
			final var day = laws.getFirst();
			final var edge = new Boundary(candidate, laws, day.hitChance() * day.expectedRawDamage().upper(), footprints, option);
			if (leastDamage == null || BOUNDARY_ORDER.compare(edge, leastDamage) < 0) { leastDamage = edge; }
			if (mostDamage == null || BOUNDARY_ORDER.compare(edge, mostDamage) > 0) { mostDamage = edge; }
		}

		Pair pair()
		{
			if (members.size() < 2) { return null; }
			if (commonLaws == null)
			{
				if (leastDamage == null || leastDamage.member().id().equals(mostDamage.member().id())) { return null; }
				if ((leastDamage.member().status() != null || leastDamage.member().chain() != null || leastDamage.option() != null)
					&& leastDamage.member().objective().fixturePin().equals(mostDamage.member().objective().fixturePin())) { return null; }
				return new Pair(leastDamage, mostDamage);
			}
			final var first = members.getFirst();
			return members.stream().skip(1)
				.filter(c -> !c.dyes().equals(first.dyes()) || !Objects.equals(c.augment(), first.augment())).findFirst()
				.map(c -> new Pair(new Boundary(first, commonLaws, 0, List.of(), null), new Boundary(c, commonLaws, 0, List.of(), null))).orElse(null);
		}
	}
	private record Probe(String outcome, boolean hit, int optionRolls)
	{
		Probe(String outcome, boolean hit) { this(outcome, hit, 0); }
	}
	private record AugmentedVariant(List<Candidate> members, String kind) { }
	private record Capture(Mode mode, Set<String> previousRefusals, Map<String, Group> groups, Map<String, Profile> profiles, Map<String, String> refused,
		Map<Integer, Monster> targets, Map<String, AcademyOptionContact072.Trigger> options, List<String> retiredControls, Map<String, Boundary> replay)
	{
		void project(Player owner, Candidate member, String augmentKind) throws Exception
		{
			final int npcId = member.recipe().setup().npcs().getFirst().id();
			project(owner, targets.computeIfAbsent(npcId, id -> new Monster(NpcData.getInstance().getTemplate(id))), member, augmentKind);
		}

		void project(Player owner, Creature target, Candidate member, String augmentKind) throws Exception
		{
			project(owner, target, member, augmentKind, List.of(owner), List.of());
		}

		void project(Player owner, Creature target, Candidate member, String augmentKind, List<Player> left, List<Player> right) throws Exception
		{
			if (mode.components() && mode != Mode.FRESH_AUGMENT
				&& previousRefusals.contains("AUGMENT:" + member.objective().weaponFamily() + ":" + augmentKind))
			{
				refused.put(member.id(), "PRIOR_NATIVE_COUNTEREXAMPLE");
				return;
			}
			if (!openingOwner(mode, owner, member.objective().weaponFamily()))
			{
				refused.put(member.id(), "OWNER_REACTIONS_OR_EQUIPMENT");
				return;
			}
			if (member.primary() == null || !mode.stockContact() && member.reverse() == null)
			{
				refused.put(member.id(), "NO_STATIONARY_GEOMETRY");
				return;
			}
			if (mode.components() && !quietTarget(target))
			{
				refused.put(member.id(), target.isPlayer() ? "PLAYER_IMPACT_GUARD" : "NPC_IMPACT_GUARD");
				return;
			}
			final var status = mode.projectsStatus() ? statusContact(target, member, left, right) : null;
			final var chain = mode.projectsChain() ? chainContact(mode, target, member, left, right) : null;
			final var laws = mode.projectsChain() ? chain == null ? List.<Forecast>of() : chain.value()
				: mode.projectsStatus() ? status == null ? List.<Forecast>of() : status.laws() : projectContact(owner, target, member);
			if (laws.isEmpty())
			{
				refused.put(member.id(), "OUTSIDE_STOCK_CONTACT_OR_LAUNCH_LAW");
				return;
			}
			if (mode.components())
			{
				final var positive = AcademyBasicAttackModel.positiveHitBranches(laws);
				final var option = mode == Mode.OPTION_REACTION ? AcademyOptionContact072.capture(owner, laws) : null;
				if (mode == Mode.OPTION_REACTION && option == null)
				{
					refused.put(member.id(), "OPTION_BRANCH_OR_CHILD_UNPROVEN");
					return;
				}
				if (mode == Mode.DIRECTIONAL && noReachableReaction(owner, target, positive, laws, false)
					|| mode != Mode.COMPOSED_STATUS_CHAIN && mode.inspectReactions()
						&& !noReachableReaction(owner, target, positive, laws, mode.directional(), option != null))
				{
					refused.put(member.id(), "REACHABLE_OUTGOING_OR_INCOMING_REACTION");
					return;
				}
				final var signature = components(mode, laws, target, member.recipe());
				if (signature.stream().anyMatch(Set::isEmpty))
				{
					refused.put(member.id(), "OUTSIDE_ORDINARY_COMPONENT_SUPPORT");
					return;
				}
				final var objective = member.objective();
				final var gear = member.recipe().setup().left().getFirst().gear();
				final String preparation = mode.settlement() && gear != null ? "FIXED" : member.type().name();
				final String stockPath = switch (mode)
				{
					case STATUS -> "PREPARED_STATUS:" + member.status().family() + ":";
					case PARTY_STATUS -> "PARTY_STATUS:" + member.status().family() + ":"
						+ (member.status().source() == 0 ? "LEAD_SOURCE:" : "ALLY_SOURCE:")
						+ (status.leadAffected() ? "ON_LEAD:" : "ON_ALLIES:");
					case SETTLEMENT -> "SETTLEMENT:";
					case DIRECTIONAL -> "DIRECTIONAL:";
					case STATUS_CHAIN, COMPOSED_STATUS_CHAIN -> (mode == Mode.STATUS_CHAIN ? "STATUS_CHAIN:" : "COMPOSED_STATUS_CHAIN:")
						+ member.chain().family() + ":"
						+ (chain.footprints().stream().anyMatch(seats -> seats.contains(0)) ? "ON_LEAD:" : "ON_ALLIES:");
					case OPPONENT_STATUS, EXTENDED_OPPONENT_STATUS -> "OPPONENT_STATUS:"
						+ (mode == Mode.EXTENDED_OPPONENT_STATUS ? "EXTENDED:" : "") + member.chain().family() + ":"
						+ (target instanceof Monster npc && npc.isAggressive() ? "AUTONOMOUS:" : "STATIONARY:");
					default -> "";
				};
				final String band = (mode == Mode.FRESH_AUGMENT ? AcademyBasicFixtureFamily072.FRESH_AUGMENT_BAND
					: option != null ? "COMPONENTS:OPTION_REACTION:" + option.event() + ":"
					: mode.stockContact() ? "COMPONENTS:STOCK_CONTACT:" + stockPath
					+ (target.isPlayer() ? "PVP:" : "PVE:")
					+ (objective.leftSize() == 1 && objective.rightSize() == 1 ? "SOLO:" : "PARTY:") : "COMPONENTS:")
					+ laws.getFirst().route() + ":" + preparation
					+ (augmentKind == null ? "" : ":" + augmentKind)
					+ (mode.inspectReactions() ? ":IMPACT:" + (positive.normal() ? "N" : "_") + (positive.critical() ? "C" : "_") : "")
					+ ":" + componentSignature(signature);
				add(member, laws, new Projection(mode.stockContact() ? "STATIONARY_STOCK_LEAD" : "STATIONARY_SOLO_PVE_MELEE",
					band, signature), chain == null ? List.of() : chain.footprints(), option);
				return;
			}
			final String band = mode == Mode.HENNA
				? "HENNA:" + laws.getFirst().route() + ":" + (PlayerClass.getPlayerClass(member.recipe().leftClasses()[0]).isMage() ? "MAGE" : "FIGHTER")
				: "AUGMENT:" + member.objective().weaponFamily() + ":" + augmentKind;
			final String scene = String.join("\n", member.id().split("\\^", 2)[0], member.recipe().arena(),
				member.recipe().setup().npcs().getFirst().encode(),
				Integer.toString(member.recipe().durationSeconds()), member.primary().orientation(), member.reverse().orientation());
			final String context = mode == Mode.HENNA ? scene : scene + "\n" + member.equipment();
			add(member, laws, new Projection(context, band, laws), List.of(), null);
		}

		private List<Forecast> projectContact(Player owner, Creature target, Candidate member) throws Exception
		{
			final var first = contact(owner, target, member.primary(), mode.components(), false);
			if (first.isEmpty()) { return List.of(); }
			final var alternate = mode.stockContact() ? contact(owner, target, member.primary(), true, true)
				: contact(owner, target, member.reverse(), mode.components(), false);
			return alternate.isEmpty() ? List.of() : List.of(first.getFirst(), first.getLast(), alternate.getFirst(), alternate.getLast());
		}

		private void add(Candidate member, List<Forecast> laws, Projection projection, List<Set<Integer>> footprints,
			AcademyOptionContact072.Trigger option) throws Exception
		{
			final String key = PhantomCombatScenarioGenerator.digest(mode.law + "\n" + projection);
			final var group = groups.computeIfAbsent(key, unused -> new Group(projection, mode.components() ? null : laws));
			final String forecast = PhantomCombatScenarioGenerator.digest(option != null ? laws + "\n" + option : footprints.isEmpty() ? laws.toString()
				: laws + "\n" + footprints.stream().map(seats -> seats.stream().sorted().toList()).toList());
			require(group.projection.equals(projection) && profiles.putIfAbsent(member.id(), new Profile(key, forecast)) == null,
				"exact unique prepared opening projection");
			final boolean replayControl = retiredControls.contains(member.id());
			group.add(member, laws, footprints, option, !replayControl);
			if (replayControl) { replay.put(member.id(), new Boundary(member, laws, 0, footprints, option)); }
			if (option != null) { options.put(member.id(), option); }
		}

		void refuse(List<Candidate> members, String reason)
		{
			members.stream().filter(member -> !profiles.containsKey(member.id()))
				.forEach(member -> refused.putIfAbsent(member.id(), reason));
		}
	}

	public static void main(String[] args) throws Exception
	{
		try { run(args); }
		finally { ThreadPool.shutdown(); }
	}

	private static void run(String[] args) throws Exception
	{
		final Mode mode = args.length == 9 ? Mode.HENNA
			: args.length == 10 && args[9].equals("--augment") ? Mode.AUGMENT
				: args.length == 10 && args[9].equals("--components") ? Mode.COMPONENTS
					: args.length == 10 && args[9].equals("--impact-conditions") ? Mode.IMPACT
			: args.length == 10 && args[9].equals("--stock-contact") ? Mode.STOCK
			: args.length == 10 && args[9].equals("--melee-settlement") ? Mode.SETTLEMENT
			: args.length == 12 && args[9].equals("--prepared-status") ? Mode.STATUS
			: args.length == 12 && args[9].equals("--party-status") ? Mode.PARTY_STATUS
			: args.length == 12 && args[9].equals("--status-chain") ? Mode.STATUS_CHAIN
			: args.length == 12 && args[9].equals("--compose-status-chain") ? Mode.COMPOSED_STATUS_CHAIN
			: args.length == 12 && args[9].equals("--opponent-status") ? Mode.OPPONENT_STATUS
			: args.length == 12 && args[9].equals("--extended-opponent-status") ? Mode.EXTENDED_OPPONENT_STATUS
			: args.length == 10 && args[9].equals("--option-reactions") ? Mode.OPTION_REACTION
			: args.length == 10 && args[9].equals("--fresh-augment") ? Mode.FRESH_AUGMENT
			: args.length == 10 && args[9].equals("--directional-reactions") ? Mode.DIRECTIONAL : null;
		require(mode != null && args[1].matches("[a-z][a-z0-9-]{0,39}") && Boolean.getBoolean("phantom.academy.standalone")
			&& Boolean.getBoolean("phantom.academy.basicAudit"),
			"<owned run> <output> <frontier> <SHA> <programme> <owned Geo> <prior families> <SHA> <prior trainer SHA>"
				+ " [--augment|--components|--impact-conditions|--stock-contact|--melee-settlement|--prepared-status <ranks> <SHA>"
				+ "|--party-status <ranks> <SHA>|--directional-reactions|--status-chain <ranks> <SHA>|--compose-status-chain <ranks> <SHA>"
				+ "|--opponent-status <ranks> <SHA>|--extended-opponent-status <ranks> <SHA>|--option-reactions|--fresh-augment]");
		final boolean support = mode.components();
		final boolean cumulative = mode.inspectReactions();
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0])), stock = AcademyCampaign.plain(Path.of("."));
		final Path frontier = AcademyCampaign.plain(Path.of(args[2])), programme = AcademyCampaign.plain(Path.of(args[4]));
		final Path geo = AcademyCampaign.plain(Path.of(args[5])), priorPath = AcademyCampaign.plain(Path.of(args[6]));
		require(stock.startsWith(root) && !stock.equals(root) && geo.startsWith(root) && !geo.equals(root), "owned stock and Geo");
		final var front = manifest(frontier, args[3], "ACADEMY_CANDIDATE_NATIVE_FRONTIER_FULL/2");
		final String index = field(front, "index"), environment = field(front, "environment");
		require(environment.equals(String.join("\t", AcademyKnowledge.enginePin(), AcademyKnowledge.stockPin(stock, true),
			AcademyOrdinaryGeometry.fingerprint(geo))), "same engine, stock and Geo");
		final var priorSummary = AcademyBasicFixtureFamily072.summary(priorPath, args[7]);
		final var prior = AcademyBasicFixtureFamily072.read(priorPath, priorSummary, index, environment, args[3], args[8]);
		require(cumulative == priorSummary.getFirst().equals(AcademyBasicFixtureFamily072.COMPONENT_SCHEMA),
			"preserve prior component family evidence");
		final boolean extendStock = mode == Mode.STOCK
			&& field(priorSummary, "componentsRule").equals(AcademyBasicFixtureFamily072.PVE_STOCK_CONTACT_LAW);
		if (mode == Mode.STOCK && !extendStock)
		{ require(field(priorSummary, "componentsRule").equals(AcademyBasicFixtureFamily072.IMPACT_COMPONENT_LAW), "prior reaction guard law"); }
		if (mode == Mode.SETTLEMENT)
		{ require(field(priorSummary, "componentsRule").equals(AcademyBasicFixtureFamily072.STOCK_CONTACT_LAW), "prior melee component laws"); }
		if (mode == Mode.DIRECTIONAL)
		{ require(field(priorSummary, "componentsRule").equals(AcademyBasicFixtureFamily072.STOCK_PARTY_STATUS_LAW), "same historical party status work"); }
		if (mode == Mode.OPTION_REACTION)
		{ require(field(priorSummary, "componentsRule").equals(AcademyStatusChain072.EXTENDED_OPPONENT_VERSION), "same historical status work"); }
		if (mode == Mode.FRESH_AUGMENT)
		{ require(field(priorSummary, "componentsRule").equals(AcademyOptionContact072.VERSION), "same historical option work"); }
		final Map<String, RankOrder> orders;
		if (mode.projectsStatus() || mode.projectsChain())
		{
			final String parentRule = switch (mode)
			{
				case STATUS -> AcademyBasicFixtureFamily072.STOCK_SETTLEMENT_LAW;
				case PARTY_STATUS -> AcademyBasicFixtureFamily072.STOCK_STATUS_OPENING_LAW;
				case OPPONENT_STATUS -> AcademyStatusChain072.VERSION;
				case EXTENDED_OPPONENT_STATUS -> AcademyStatusChain072.OPPONENT_VERSION;
				case COMPOSED_STATUS_CHAIN -> AcademyBasicFixtureFamily072.FRESH_AUGMENT_LAW;
				default -> AcademyBasicFixtureFamily072.DIRECTIONAL_REACTION_LAW;
			};
			require(field(priorSummary, "componentsRule").equals(parentRule), "prior stock component work");
			final Path conditioned = AcademyCampaign.plain(Path.of(args[10]));
			final var ranks = manifest(conditioned, args[11], "ACADEMY_QUALIFIED_CONDITIONED_DISCOVERY/1");
			require(field(ranks, "index").equals(index) && field(ranks, "environment").equals(environment)
				&& field(ranks, "sourceNativeFrontier").equals(args[3]) && field(ranks, "verifiedRows").equals("0")
				&& field(ranks, "qualifiedAcquisitionReceipt").equals(field(front, "acquisitionNativeProof"))
				&& (mode == Mode.STATUS || field(priorSummary, "conditioned").equals(args[11])), "sealed combat rank condition");
			orders = AcademyNativeWorkWave072.readRanks(conditioned, ranks);
		}
		else { orders = Map.of(); }
		final var priorRefusals = new HashSet<String>();
		final var retiredControls = new ArrayList<String>();
		final var earlierControls = new HashSet<String>();
		try (var previous = reader(table(priorPath, priorSummary, AcademyBasicFixtureFamily072.WITNESSES)))
		{
			previous.readLine();
			for (String line; (line = previous.readLine()) != null;)
			{
				if (line.endsWith("\tKEEP_EXACT")) { priorRefusals.add(line.split("\t", 2)[0]); }
				if (mode == Mode.COMPOSED_STATUS_CHAIN)
				{
					final var f = line.split("\t", -1);
					for (String id : List.of(f[2], f[3])) { earlierControls.add(AcademyObjectivePlan.decode(id).fixturePin()); }
				}
				if (mode == Mode.FRESH_AUGMENT && AcademyBasicFixtureFamily072.augmentRefusal(line.split("\t", -1)))
				{
					final var fields = line.split("\t", -1);
					retiredControls.addAll(List.of(fields[2], fields[3]));
				}
			}
		}
		require(mode != Mode.FRESH_AUGMENT || retiredControls.size() == 2, "one historical sword augmentation counterexample pair");
		if (mode == Mode.COMPOSED_STATUS_CHAIN)
		{
			final var blind = new HashSet<String>();
			final var baseline = AcademyProgram070.visitDriverRecipes(programme, goal -> false, (goal, unused) ->
			{
				if (!goal.blindFixturePin().isEmpty())
				{
					require(blind.add(goal.blindFixturePin()), "unique independent holdout pin");
					earlierControls.add(goal.fixturePin());
					earlierControls.add(goal.blindFixturePin());
				}
			});
			require(baseline.index().equals(index) && blind.size() == AcademyProgram070.HOLDOUT_COUNT, "same independent holdouts");
		}
		final var fresh = AcademyBasicFixtureFamily072.fresh(frontier, front, AcademyProgram070.observedDriversAt(programme, index));
		require(fresh.containsAll(prior.keySet()) && fresh.containsAll(prior.values()), "keep all existing native family addresses");
		final var priorMembers = new HashSet<>(prior.keySet());
		if (mode != Mode.COMPONENTS) { priorMembers.addAll(prior.values()); }
		final long start = System.nanoTime();
		System.setProperty("phantom.academy.root", root.toString());
		AcademyActors.bootstrap(stock, geo);
		final var bases = new TreeMap<Base, List<Candidate>>(Comparator.comparingInt(Base::profession).thenComparingInt(Base::level)
			.thenComparing(Base::equipment));
		final var geometry = new HashMap<String, MeleeContact>();
		final var baseline = AcademyProgram070.visitDriverRecipes(programme, o -> fresh.contains(o.id()) && !priorMembers.contains(o.id())
			&& (mode != Mode.HENNA || o.weaponFamily() == WeaponType.NONE)
			&& (mode != Mode.FRESH_AUGMENT || o.weaponFamily() == WeaponType.SWORD)
			&& (mode != Mode.COMPOSED_STATUS_CHAIN || o.domain() == 'p' && !earlierControls.contains(o.fixturePin()))
			&& (mode.stockContact() ? AcademyBasicFixtureFamily072.stockContactCandidate(o) : AcademyOpeningHitPlan.candidate(o)), (objective, recipe) ->
		{
			if (recipe == null || !objective.matchesFixture(recipe)) { return; }
			final var status = mode.projectsStatus() ? statusInput(mode, objective, recipe, orders.get(objective.id())) : null;
			if (mode.projectsStatus() && status == null) { return; }
			final var chain = mode.opponentStatus() ? AcademyStatusChain072.compileOpponent(objective, recipe, orders.get(objective.id()),
				mode == Mode.EXTENDED_OPPONENT_STATUS)
				: mode.projectsChain() ? AcademyStatusChain072.compile(objective, recipe, orders.get(objective.id())) : null;
			if (mode.projectsChain() && chain == null) { return; }
			final var baseRecipe = status == null && chain == null ? recipe : withoutStatuses(recipe);
			final var preparation = preparation(mode, baseRecipe);
			if (preparation == null) { return; }
			if (extendStock && objective.domain() == 'o' && recipe.setup().left().stream().allMatch(a -> a.loadout().equals("ordinary")))
			{ return; }
			final var gear = recipe.setup().left().getFirst().gear();
			if (mode == Mode.HENNA && !gear.pieces().isEmpty()) { return; }
			final int distance = objective.distance();
			// Formation depends on arena, seats and seed. The numeric status is evaluated after placement.
			final var primaryFrame = geometry.computeIfAbsent(AcademyOrdinaryGeometry.key(baseRecipe, distance), unused -> mode.stockContact()
				? AcademyOrdinaryGeometry.leadContact(baseRecipe, distance) : AcademyOrdinaryGeometry.meleeContact(baseRecipe, distance));
			final var reverse = mode.stockContact() ? null : Job.schedule(recipe, recipe.seed(), recipe.durationSeconds(), false, true);
			final var reverseFrame = reverse == null ? null : geometry.computeIfAbsent(AcademyOrdinaryGeometry.key(reverse, distance),
				unused -> AcademyOrdinaryGeometry.meleeContact(reverse, distance));
			final var candidate = new Candidate(objective, recipe, preparation, gear == null ? List.of() : gear.dyes(),
				gear == null || gear.pieces().isEmpty() ? null : gear.pieces().getFirst(), primaryFrame, reverseFrame, baseRecipe, status, chain);
			final boolean fixedOwner = mode.settlement() && gear != null && recipe.npcCount() == 1;
			final String stockPreparation = objective.domain() + ":" + recipe.loadout() + ":"
				+ (fixedOwner ? gear.encode() : Long.toString(recipe.fixtureSeed()));
			final String equipment = preparation + ":" + objective.weaponFamily() + ":"
				+ (preparation == Preparation.STOCK ? stockPreparation
					: preparation == Preparation.EQUIPMENT ? gear.encode() : candidate.equipment());
			bases.computeIfAbsent(new Base(recipe.leftClasses()[0], recipe.level(), equipment), unused -> new ArrayList<>()).add(candidate);
		});
		require(baseline.index().equals(index), "same accepted preparation catalogue");
		final var groups = new TreeMap<String, Group>();
		final var profiles = new HashMap<String, Profile>();
		final var refused = new HashMap<String, String>();
		final var targets = new HashMap<Integer, Monster>();
		final var options = new TreeMap<String, AcademyOptionContact072.Trigger>();
		final var replay = new HashMap<String, Boundary>();
		try
		{
			final var routes = new AugmentRoutes();
			final var capture = new Capture(mode, priorRefusals, groups, profiles, refused, targets, options, retiredControls, replay);
			for (var base : bases.values())
			{
				switch (base.getFirst().type())
				{
					case AUGMENT -> captureAugments(base, capture, routes);
					case HENNA -> captureDyes(base, capture);
					case EXACT, EQUIPMENT, STOCK -> captureOrdinary(base, capture, routes);
				}
			}
		}
		finally { targets.values().forEach(Monster::deleteMe); }
		final var witnesses = new TreeMap<String, Map.Entry<String, Group>>();
		for (var entry : groups.entrySet())
		{
			final var group = entry.getValue();
			group.members.sort(Comparator.comparing(Candidate::id));
			if (group.pair() != null)
			{
				witnesses.merge(group.projection.band(), entry,
					(a, b) -> mode != Mode.HENNA && b.getValue().members.size() > a.getValue().members.size() ? b : a);
			}
		}
		final Path out = Files.createDirectory(root.resolve(args[1]));
		final var qualified = new HashSet<String>();
		final boolean controlMatched;
		if (mode == Mode.FRESH_AUGMENT)
		{
			final var first = replay.get(retiredControls.getFirst());
			final var second = replay.get(retiredControls.getLast());
			final Probe a = first == null ? new Probe("PROJECTION_REFUSED", false) : observe(mode, index, first, "", false);
			final Probe b = second == null ? new Probe("PROJECTION_REFUSED", false) : observe(mode, index, second, "", true);
			controlMatched = a.outcome().equals("MATCHED") && b.outcome().equals("MATCHED") && (a.hit() || b.hit());
			try (var log = writer(out.resolve(AcademyBasicFixtureFamily072.AUGMENT_REPLAY)))
			{
				row(log, "first", "second", "firstOutcome", "secondOutcome", "firstHit", "secondHit");
				row(log, retiredControls.getFirst(), retiredControls.getLast(), a.outcome(), b.outcome(), a.hit(), b.hit());
			}
		}
		else { controlMatched = true; }
		final var selected = mode.projectsStatus() || mode.directional() || mode.projectsChain() || mode == Mode.OPTION_REACTION ? witnesses.entrySet().stream()
			.sorted(Comparator.<Map.Entry<String, Map.Entry<String, Group>>>comparingInt(entry -> entry.getValue().getValue().members.size())
				.reversed().thenComparing(Map.Entry::getKey)).limit(mode.projectsChain() ? 6 : 12).toList() : List.copyOf(witnesses.entrySet());
		try (var log = writer(out.resolve(AcademyBasicFixtureFamily072.WITNESSES));
			var previous = reader(table(priorPath, priorSummary, AcademyBasicFixtureFamily072.WITNESSES));
			var optionWitnesses = mode == Mode.OPTION_REACTION ? writer(out.resolve(AcademyOptionContact072.WITNESSES)) : null)
		{
			final String header = previous.readLine();
			log.write((support ? header.replace("sameStockState", "sameDiscoveryRule") : header) + "\n");
			for (String line; (line = previous.readLine()) != null;) { log.write(line + "\n"); }
			if (optionWitnesses != null) { row(optionWitnesses, (Object[]) AcademyOptionContact072.WITNESS_COLUMNS); }
			for (var entry : selected)
			{
				final String band = entry.getKey();
				final var group = entry.getValue().getValue();
				final Pair pair = group.pair();
				final Probe a = observe(mode, index, pair.first(), band, false);
				final Probe b = observe(mode, index, pair.second(), band, mode != Mode.HENNA && !mode.stockContact());
				final boolean passed = controlMatched && a.outcome().equals("MATCHED") && b.outcome().equals("MATCHED") && (a.hit() || b.hit())
					&& (optionWitnesses == null || a.optionRolls() + b.optionRolls() > 0);
				if (passed) { qualified.add(band); }
				if (optionWitnesses != null)
				{ row(optionWitnesses, band, pair.first().member().id(), pair.second().member().id(), a.optionRolls(), b.optionRolls()); }
				row(log, band, entry.getValue().getKey(), pair.first().member().id(), pair.second().member().id(),
					a.outcome(), b.outcome(), a.hit(), b.hit(),
					a.outcome().equals("MATCHED") && b.outcome().equals("MATCHED"), passed ? "MATCHED" : "KEEP_EXACT");
			}
		}
		final var added = new HashSet<String>();
		final var reps = new HashSet<>(prior.values());
		try (var rows = AcademyFactorizedQueue072.compressed(out.resolve(AcademyBasicFixtureFamily072.ALIASES));
			var previous = reader(table(priorPath, priorSummary, AcademyBasicFixtureFamily072.ALIASES)))
		{
			row(rows, "alias", "representative", "family", "band", "aliasPreparation", "representativePreparation", "nativeCredit");
			previous.readLine();
			for (String line; (line = previous.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				if (!priorSummary.getFirst().equals(AcademyBasicFixtureFamily072.SCHEMA)) { rows.write(line + "\n"); }
				else { row(rows, f[0], f[1], f[2], f[3], "augment:" + f[4], "augment:" + f[5], f[6]); }
			}
			for (var entry : groups.entrySet())
			{
				final var group = entry.getValue();
				if (group.pair() == null || !qualified.contains(group.projection.band())) { continue; }
				final var first = group.members.getFirst();
				require(reps.add(first.id()) || mode == Mode.COMPONENTS, "distinct retained representative");
				for (var alias : group.members.subList(1, group.members.size()))
				{
					require(added.add(alias.id()), "distinct deferred prepared fixture");
					row(rows, alias.id(), first.id(), entry.getKey(), group.projection.band(), alias.preparation(mode), first.preparation(mode), "NONE");
				}
			}
		}
		if (mode == Mode.COMPONENTS) { reps.removeAll(added); }
		final String projections = support ? AcademyBasicFixtureFamily072.COMPONENT_MEMBERS : mode.name + "-opening-members.tsv.gz";
		int retainedProjections = 0;
		try (var work = AcademyFactorizedQueue072.compressed(out.resolve(projections)))
		{
			if (support) { row(work, "driver", "fixture", "componentFamily", "stockOpeningLaw", "firstDiscoveryWork", "qualificationCredit", "refusal"); }
			else { row(work, "driver", "fixture", "stockOpeningLaw", "firstDiscoveryWork", "qualificationCredit", "refusal"); }
			if (cumulative)
			{
				final var revisited = new HashSet<String>();
				for (var scope : bases.values()) { scope.forEach(member -> revisited.add(member.id())); }
				try (var original = reader(table(priorPath, priorSummary, projections)))
				{
					original.readLine();
					for (String line; (line = original.readLine()) != null;)
					{
						final String[] f = line.split("\t", -1);
						if (revisited.contains(f[0])) { continue; }
						work.write(line + "\n");
						if (!f[2].equals("-")) { retainedProjections++; }
					}
				}
			}
			for (var scope : bases.values())
			{
				for (var member : scope)
				{
					final var profile = profiles.getOrDefault(member.id(), new Profile("-", "-"));
					final String workType = added.contains(member.id()) ? "WAIT_FOR_SHARED_OPENING" : "KEEP_ORIGINAL";
					if (support)
					{
						row(work, member.id(), member.objective().fixturePin(), profile.family(), profile.forecast(), workType, "NONE",
							refused.getOrDefault(member.id(), "-"));
					}
					else { row(work, member.id(), member.objective().fixturePin(), profile.family(), workType, "NONE", refused.getOrDefault(member.id(), "-")); }
				}
			}
		}
		require(digest(AcademyCampaign.plain(programme.resolve("index.tsv"))).equals(index), "same accepted boundary after experiments");
		if (mode == Mode.OPTION_REACTION)
		{
			try (var rows = AcademyFactorizedQueue072.compressed(out.resolve(AcademyOptionContact072.WORK)))
			{
				row(rows, (Object[]) AcademyOptionContact072.WORK_COLUMNS);
				for (var entry : options.entrySet())
				{
					final var trigger = entry.getValue();
					row(rows, entry.getKey(), AcademyObjectivePlan.decode(entry.getKey()).fixturePin(), profiles.get(entry.getKey()).family(),
						trigger.option(), trigger.event(), trigger.child() + ":" + trigger.rank(), trigger.chance(), AcademyOptionContact072.RESIDUAL);
				}
			}
		}
		if (mode == Mode.FRESH_AUGMENT || mode == Mode.COMPOSED_STATUS_CHAIN)
		{
			for (String file : List.of(AcademyOptionContact072.WORK, AcademyOptionContact072.WITNESSES))
			{ Files.copy(table(priorPath, priorSummary, file), out.resolve(file)); }
		}
		if (mode == Mode.COMPOSED_STATUS_CHAIN)
		{
			Files.copy(table(priorPath, priorSummary, AcademyBasicFixtureFamily072.AUGMENT_REPLAY),
				out.resolve(AcademyBasicFixtureFamily072.AUGMENT_REPLAY));
		}
		StockCombatTrainingCapture.requireDatabaseFree();
		final int before = Integer.parseInt(field(front, "candidateEligibleNativeObjectives"));
		final int deferred = prior.size() + added.size();
		final Path pending = out.resolve("summary.pending.tsv");
		try (var log = writer(pending))
		{
			row(log, support ? AcademyBasicFixtureFamily072.COMPONENT_SCHEMA : AcademyBasicFixtureFamily072.MIXED_SCHEMA);
			row(log, "index", index);
			row(log, "environment", environment);
			row(log, "trainer", AcademyCampaign.trainerPin());
			row(log, "sourceNativeFrontier", args[3]);
			row(log, "scope", "INITIAL_BASIC_ATTACK_DISCOVERY");
			row(log, mode.name + "Rule", mode.law);
			row(log, "priorFamilyWork", args[7], args[8]);
			if (extendStock) { row(log, "rootAttackFamilyWork", field(priorSummary, "priorFamilyWork")); }
			if (mode.settlement() || mode == Mode.OPTION_REACTION || mode == Mode.FRESH_AUGMENT)
			{ row(log, "rootAttackFamilyWork", field(priorSummary, "rootAttackFamilyWork")); }
			if (mode.projectsStatus() || mode.projectsChain()) { row(log, "conditioned", args[11]); }
			if (mode == Mode.DIRECTIONAL || mode == Mode.OPTION_REACTION || mode == Mode.FRESH_AUGMENT)
			{ row(log, "conditioned", field(priorSummary, "conditioned")); }
			row(log, "originalDrivers", AcademyProgram070.DRIVER_COUNT);
			row(log, "independentBlind", AcademyProgram070.HOLDOUT_COUNT);
			row(log, "retainedPendingStates", field(front, "retainedPendingStates"));
			row(log, mode.name + "Candidates", bases.values().stream().mapToInt(List::size).sum());
			row(log, "distinctBasePreparations", bases.size());
			row(log, "stockOpeningProjections", retainedProjections + profiles.size());
			if (cumulative) { row(log, "newStockOpeningProjections", profiles.size()); }
			final var refusals = new TreeMap<String, Integer>();
			refused.values().forEach(reason -> refusals.merge(reason, 1, Integer::sum));
			for (var refusal : refusals.entrySet()) { row(log, "stockOpeningRefusal", refusal.getKey(), refusal.getValue()); }
			row(log, support ? "distinctComponentFamilies" : "distinctOpeningLaws", groups.size());
			row(log, "nativeWitnessJobs", selected.size() * 2 + replay.size());
			row(log, "qualified" + (support ? "Component" : mode == Mode.AUGMENT ? "Augment" : "Henna") + "Bands", qualified.size());
			row(log, "qualifiedRepresentativeStarts", reps.size());
			row(log, "deferredDuplicateStarts", deferred);
			row(log, "additionalDeferredStarts", added.size());
			row(log, "readyBefore", before - prior.size());
			row(log, "readyAfter", before - deferred);
			row(log, "qualificationAndBlindCredit", 0);
			row(log, "verifiedRows", 0);
			row(log, "fullCourseEta", "UNAVAILABLE");
			for (String file : List.of(AcademyBasicFixtureFamily072.WITNESSES, AcademyBasicFixtureFamily072.ALIASES, projections))
			{ row(log, "fileSha256", file, digest(out.resolve(file))); }
			if (mode == Mode.OPTION_REACTION || mode == Mode.FRESH_AUGMENT || mode == Mode.COMPOSED_STATUS_CHAIN)
			{
				for (String file : List.of(AcademyOptionContact072.WORK, AcademyOptionContact072.WITNESSES))
				{ row(log, "fileSha256", file, digest(out.resolve(file))); }
			}
			if (mode == Mode.FRESH_AUGMENT || mode == Mode.COMPOSED_STATUS_CHAIN)
			{
				row(log, "inheritedOptionWitnessJobs", field(priorSummary,
					mode == Mode.FRESH_AUGMENT ? "nativeWitnessJobs" : "inheritedOptionWitnessJobs"));
				row(log, "inheritedOptionProjections", field(priorSummary,
					mode == Mode.FRESH_AUGMENT ? "newStockOpeningProjections" : "inheritedOptionProjections"));
				row(log, "fileSha256", AcademyBasicFixtureFamily072.AUGMENT_REPLAY, digest(out.resolve(AcademyBasicFixtureFamily072.AUGMENT_REPLAY)));
			}
		}
		Files.move(pending, out.resolve("summary.tsv"), StandardCopyOption.ATOMIC_MOVE);
		System.out.printf("ACADEMY_PREPARED_OPENING_FAMILY %s projections=%d laws=%d native=%d additionalDeferred=%d ready=%d elapsedNs=%d%n",
			mode.name, profiles.size(), groups.size(), selected.size() * 2 + replay.size(), added.size(), before - deferred, System.nanoTime() - start);
	}

	private static Preparation preparation(Mode mode, Recipe recipe)
	{
		if (mode == Mode.OPTION_REACTION) { return AcademyActors.detachedAugmentFixture(recipe) ? Preparation.AUGMENT : null; }
		if (mode == Mode.FRESH_AUGMENT)
		{
			if (!AcademyActors.detachedAugmentFixture(recipe)) { return null; }
			final var augment = recipe.setup().left().getFirst().gear().pieces().getFirst().augment();
			final var options = AcademyEquipment066.stockAugmentOptions(augment);
			return options.size() == 2 && options.stream().anyMatch(option -> option.hasActiveSkill())
				&& options.stream().noneMatch(option -> option.hasPassiveSkill() || option.hasActivationSkills()) ? Preparation.AUGMENT : null;
		}
		if (mode.stockContact())
		{ return AcademyActors.stockContactFixture(recipe, mode.settlement(), mode.opponentStatus()) ? Preparation.STOCK : null; }
		if (mode != Mode.HENNA && AcademyActors.detachedAugmentFixture(recipe)) { return Preparation.AUGMENT; }
		if (mode != Mode.AUGMENT && AcademyActors.detachedDyeFixture(recipe)) { return Preparation.HENNA; }
		if (mode.components() && AcademyActors.detachedBasicFixture(recipe)) { return Preparation.EXACT; }
		if (mode == Mode.IMPACT && AcademyActors.detachedEquipmentOpeningFixture(recipe)
			&& recipe.setup().left().getFirst().gear().pieces().stream().noneMatch(piece -> piece.augment() != null))
		{ return Preparation.EQUIPMENT; }
		return null;
	}

	private static StatusInput statusInput(Mode mode, Objective objective, Recipe recipe, RankOrder order) throws IOException
	{
		final var setup = recipe.setup();
		if (setup == null || setup.statuses().size() != 1 || !setup.encounter().equals("ordinary")
			|| !setup.equals(new AcademyScenarioSpec(setup.left(), setup.right(), setup.npcs(), setup.encounter(), setup.statuses())))
		{ return null; }
		final var step = setup.statuses().getFirst();
		if (step.source() >= setup.left().size() || step.recipient() >= setup.left().size()
			|| step.sourceLink() != null || step.recipientLink() != null || !step.retain() || step.itemId() != 0 || step.agathionId() != 0)
		{ return null; }
		final var skill = AcademyMechanisticModel.rank(step.id(), step.rank());
		if (!AcademyCastComponentFamily072.numericBuff(skill) || skill.getAbnormalTime() <= 0 || skill.getFlyRadius() != 0 || skill.getFlyType() != null
			|| skill.getChargeConsumeCount() != 0 || skill.getMaxSoulConsumeCount() != 0 || skill.getHpConsume() != 0
			|| skill.getItemConsumeId() != 0 || skill.getItemConsumeCount() != 0)
		{ return null; }
		final var targetType = skill.getTargetType();
		if (mode == Mode.PARTY_STATUS)
		{
			if (setup.left().size() < 2 || !switch (targetType)
			{
				case SELF -> step.source() == step.recipient() && step.source() != 0;
				case ONE, PARTY_MEMBER, PARTY -> true;
				default -> false;
			}) { return null; }
		}
		else if (step.source() != 0 || step.recipient() != 0
			|| targetType != TargetType.SELF && !(targetType == TargetType.PARTY && objective.leftSize() == 1)) { return null; }
		if (!step.acquire()) { return new StatusInput(skill, null, step.source(), step.recipient()); }
		if (order == null || !order.fixture().equals(objective.fixturePin()) || order.laws().size() != 1) { return null; }
		final var rank = AcademyEnchantWork072.initialRanks(objective, recipe, order.inputs());
		return rank.size() == 1 && rank.getFirst().seat() == step.source() && rank.getFirst().skill() == skill
			? new StatusInput(skill, order, step.source(), step.recipient()) : null;
	}

	private static Recipe withoutStatuses(Recipe recipe)
	{
		final var setup = recipe.setup();
		return new Recipe(recipe.arena(), recipe.leftClasses(), recipe.rightClasses(), recipe.level(), recipe.npcCount(),
			recipe.seed(), recipe.loadout(), recipe.durationSeconds(), recipe.holdout(), recipe.fixtureSeed(),
			new AcademyScenarioSpec(setup.left(), setup.right(), setup.npcs()));
	}

	/** A buff on the lead composes with the launch calculators. Other recipients keep their own native obligations. */
	private static StatusProjection statusContact(Creature target, Candidate member, List<Player> left, List<Player> right) throws Exception
	{
		final var status = member.status();
		final var skill = status.skill();
		final var actor = left.getFirst();
		final var source = left.get(status.source());
		final var recipient = left.get(status.recipient());
		if (status.rankOrder() == null ? AcademyTactics.trainingSkill(source, skill.getId()) != skill
			: !stockStatusRank(source, status)) { return null; }
		final var frame = member.primary();
		for (int i = 0; i < left.size(); i++) { place(left.get(i), frame.positions().get(i)); }
		for (int i = 0; i < right.size(); i++) { place(right.get(i), frame.positions().get(left.size() + i)); }
		place(target, frame.target());
		actor.setHeading(actor.calculateHeadingTo(target));
		final var dispatcher = EventDispatcher.getInstance();
		if (dispatcher.hasListener(EventType.ON_CREATURE_SKILL_USE, source)
			|| source.getTriggerSkills().values().stream().anyMatch(holder -> holder.getSkillType() == OptionSkillType.MAGIC))
		{ return null; }
		final var laws = new ArrayList<Forecast>(4);
		List<Player> footprint = null;
		for (boolean shot : List.of(false, true))
		{
			for (boolean night : List.of(false, true))
			{
				final var targets = ConditionGameTime.withStockCaptureNight(night, () ->
				{
					if (!source.checkDoCastConditions(skill) || !skill.checkCondition(source, recipient, false, false)
						|| !skill.checkCondition(source, recipient, true, false)
						|| source != recipient && (!GeoEngine.getInstance().canSeeTarget(source, recipient)
							|| skill.getCastRange() > 0 && source.calculateDistance3D(recipient) > skill.getCastRange()))
					{ return List.<Player>of(); }
					final var admitted = statusTargets(skill, source, recipient, left);
					if (admitted.isEmpty() || admitted.stream().anyMatch(memberTarget -> memberTarget.getEffectList().inspectAbnormalSlot(skill) != AbnormalSlot.FREE
						|| Formulas.trainingEffectDuration(source, memberTarget, skill).ordinarySeconds() <= member.recipe().durationSeconds()))
					{ return List.<Player>of(); }
					final var result = projectStatusLaunch(actor, target, source, skill, admitted, shot, night);
					result.ifPresent(laws::add);
					return result.isPresent() ? admitted : List.<Player>of();
				});
				if (targets.isEmpty() || footprint != null && !footprint.equals(targets)) { return null; }
				footprint = targets;
			}
		}
		return new StatusProjection(List.copyOf(laws), footprint.contains(actor));
	}

	private static AcademyStatusChain072.Projection<List<Forecast>> chainContact(Mode mode, Creature target, Candidate member, List<Player> left,
		List<Player> right) throws Exception
	{
		final var frame = member.primary();
		for (int i = 0; i < left.size(); i++) { place(left.get(i), frame.positions().get(i)); }
		for (int i = 0; i < right.size(); i++) { place(right.get(i), frame.positions().get(left.size() + i)); }
		place(target, frame.target());
		final var owner = left.getFirst();
		owner.setHeading(owner.calculateHeadingTo(target));
		final var phases = new ArrayList<AcademyStatusChain072.Projection<List<Forecast>>>(2);
		for (boolean night : List.of(false, true))
		{
			final java.util.function.Supplier<List<Forecast>> compute = () ->
			{
				if (!canOpen(owner, target, true) || !chainPools(owner, target)) { return null; }
				final var plain = AcademyBasicAttackModel.launch(owner, target, false, night, true);
				final var charged = AcademyBasicAttackModel.launch(owner, target, true, night, true);
				if (plain.isEmpty() || charged.isEmpty()) { return null; }
				final var laws = List.of(plain.get(), charged.get());
				return mode != Mode.COMPOSED_STATUS_CHAIN || composedStatusReactionsExcluded(owner, target, laws) ? laws : null;
			};
			final var phase = mode.opponentStatus()
				? AcademyStatusChain072.evaluateOpponent(member.chain(), left, target, night, member.recipe().durationSeconds(), compute)
				: AcademyStatusChain072.evaluate(member.chain(), left, night, member.recipe().durationSeconds(), compute);
			if (phase == null) { return null; }
			phases.add(phase);
		}
		final var day = phases.getFirst();
		final var night = phases.getLast();
		return day.footprints().equals(night.footprints())
			? new AcademyStatusChain072.Projection<>(List.of(day.value().getFirst(), night.value().getFirst(),
				day.value().getLast(), night.value().getLast()), day.footprints()) : null;
	}

	private static boolean chainPools(Player actor, Creature target)
	{
		return actor.calcStat(Stat.ABSORB_DAMAGE_PERCENT, 0, null, null) == 0
			&& actor.calcStat(Stat.ABSORB_MANA_DAMAGE_PERCENT, 0, null, null) == 0
			&& target.calcStat(Stat.REFLECT_DAMAGE_PERCENT, 0, null, null) == 0;
	}

	private static void place(Creature creature, org.l2jmobius.gameserver.model.Location point)
	{
		creature.setXYZ(point);
		creature.setHeading(point.getHeading());
	}

	private static List<Player> statusTargets(Skill skill, Player source, Player recipient, List<Player> party)
	{
		final var selected = skill.getTargetList(source, false, recipient);
		if (!selected.contains(recipient) || !selected.stream().allMatch(party::contains)
			|| new HashSet<>(selected).size() != selected.size()) { return List.of(); }
		return selected.stream().map(Player.class::cast).toList();
	}

	private static Optional<Forecast> projectStatusLaunch(Player actor, Creature target, Player source, Skill skill,
		List<Player> footprint, boolean shot, boolean night) throws IOException
	{
		final java.util.function.Supplier<Optional<Forecast>> launch = () -> canOpen(actor, target, true)
			? AcademyBasicAttackModel.launch(actor, target, shot, night, true) : Optional.empty();
		final boolean affectsLead = footprint.contains(actor);
		final var baseline = affectsLead ? Optional.<Forecast>empty() : launch.get();
		if (!affectsLead && baseline.isEmpty()) { return Optional.empty(); }
		final var effect = skill.getEffects(EffectScope.GENERAL).getFirst();
		final var overlays = new ArrayList<BuffOverlay>(footprint.size());
		for (var recipient : footprint)
		{
			final var functions = effect.getStatFuncs(source, recipient, skill);
			if (functions.size() != effect.getFuncTemplates().size()) { return Optional.empty(); }
			overlays.add(new BuffOverlay(recipient, functions));
		}
		final var projected = AcademyCastComponentFamily072.readBuffOverlays(source, overlays, launch).flatMap(value -> value);
		return affectsLead || baseline.equals(projected) ? projected : Optional.empty();
	}

	private static boolean stockStatusRank(Player actor, StatusInput status)
	{
		return status.skill().matchesScalarWeaponConditions(actor.getActiveWeaponItem())
			&& status.rankOrder().laws().getFirst().equals(
				AcademyEnchantWork072.availableLawPin(AcademyPreparedEnchant072.forecast(actor, status.skill())));
	}

	private static void captureOrdinary(List<Candidate> candidates, Capture capture, AugmentRoutes routes) throws Exception
	{
		final var first = candidates.getFirst();
		final StockCombatTrainingCapture.StockBookRead<Void> read = owner ->
		{
			for (var candidate : candidates) { capture.project(owner, candidate, null); }
			return null;
		};
		try
		{
			if (capture.mode() == Mode.PARTY_STATUS || capture.mode().projectsChain())
			{
				for (var member : candidates)
				{
					AcademyActors.readDetachedStockParties(member.baseRecipe(), member.objective().distance(), member.objective().weaponFamily(),
						capture.mode().opponentStatus(),
						(left, right) ->
						{
							final Creature target = right.isEmpty() ? capture.targets().computeIfAbsent(
								member.recipe().setup().npcs().getFirst().id(), id -> new Monster(NpcData.getInstance().getTemplate(id)))
								: right.getFirst();
							capture.project(left.getFirst(), target, member, null, left, right);
							return null;
						});
				}
			}
			else if (first.type() == Preparation.STOCK)
			{
				if (first.recipe().npcCount() > 0)
				{
					AcademyActors.readDetachedStockContactLead(first.baseRecipe(), first.objective().distance(), first.objective().weaponFamily(),
						capture.mode().settlement(), read);
				}
				else
				{
					// The right lead's equipment draw follows the entire left roster.
					for (var member : candidates)
					{
						AcademyActors.readDetachedStockContactPair(member.baseRecipe(), member.objective().distance(), member.objective().weaponFamily(),
							capture.mode().settlement(), (attacker, defender) -> { capture.project(attacker, defender, member, null); return null; });
					}
				}
			}
			else if (first.type() == Preparation.EQUIPMENT)
			{
				AcademyActors.readDetachedEquippedPassiveOwner(first.recipe(), first.objective().distance(), first.objective().weaponFamily(), routes, read);
			}
			else { AcademyActors.readDetachedBasicOwner(first.recipe(), first.objective().weaponFamily(), read); }
		}
		catch (AcademyActors.Unsupported unavailable)
		{
			if (unavailable.getSuppressed().length > 0) { throw unavailable; }
			capture.refuse(candidates, "BASE_PREPARATION_REFUSED");
		}
	}

	private static void captureDyes(List<Candidate> candidates, Capture capture) throws Exception
	{
		final var first = candidates.getFirst();
		final var weapon = first.objective().weaponFamily();
		try
		{
			AcademyActors.readDetachedDyeBase(first.recipe(), weapon, actor ->
			{
				if (!openingOwner(capture.mode(), actor, weapon))
				{
					capture.refuse(candidates, "OWNER_REACTIONS_OR_EQUIPMENT");
					return null;
				}
				final var book = Map.copyOf(actor.getSkills());
				for (var member : candidates)
				{
					if (member.primary() == null || member.reverse() == null)
					{
						capture.refused().put(member.id(), "NO_STATIONARY_GEOMETRY");
						continue;
					}
					try
					{
						AcademyEquipment066.readDetachedDyes(actor, member.dyes(), dyed ->
						{
							if (!book.equals(dyed.getSkills()))
							{
								capture.refused().put(member.id(), "DYED_OWNER_CHANGED");
								return null;
							}
							capture.project(dyed, member, null);
							return null;
						});
					}
					catch (AcademyActors.Unsupported unavailable)
					{
						if (unavailable.getSuppressed().length > 0) { throw unavailable; }
						capture.refused().put(member.id(), "HENNA_PREPARATION_REFUSED");
					}
				}
				return null;
			});
		}
		catch (AcademyActors.Unsupported unavailable)
		{
			if (unavailable.getSuppressed().length > 0) { throw unavailable; }
			capture.refuse(candidates, "BASE_PREPARATION_REFUSED");
		}
	}

	private static void captureAugments(List<Candidate> candidates, Capture capture, AugmentRoutes routes) throws Exception
	{
		final var variants = new LinkedHashMap<Augment, List<Candidate>>();
		for (var candidate : candidates)
		{
			variants.computeIfAbsent(candidate.augment(), unused -> new ArrayList<>()).add(candidate);
		}
		final var base = candidates.getFirst();
		if (capture.mode() == Mode.FRESH_AUGMENT)
		{
			for (var members : variants.values())
			{
				captureAugmentedVariant(new AugmentedVariant(members, "ACTIVE"), capture, routes, null);
			}
			return;
		}
		final var fresh = new ArrayList<AugmentedVariant>();
		try
		{
			AcademyActors.readDetachedAugmented(base.recipe(), base.objective().weaponFamily(), true, routes, owner ->
			{
				for (var entry : variants.entrySet())
				{
					final var members = entry.getValue();
					final var aug = entry.getKey();
					final var options = AcademyEquipment066.stockAugmentOptions(aug);
					final boolean activated = options.stream().anyMatch(option -> option.hasActivationSkills());
					if (options.size() != 2 || capture.mode() == Mode.OPTION_REACTION && !activated
						|| capture.mode() != Mode.IMPACT && capture.mode() != Mode.OPTION_REACTION && activated)
					{
						capture.refuse(members, "AUGMENT_TRIGGER_OR_UNRESOLVED");
						continue;
					}
					final String kind = activated ? "TRIGGER" : options.stream().anyMatch(option -> option.hasPassiveSkill()) ? "PASSIVE"
						: options.stream().anyMatch(option -> option.hasActiveSkill()) ? "ACTIVE" : "STATS";
					final var variant = new AugmentedVariant(members, kind);
					// Passive skills and rank collisions require the ordinary preparation order on a fresh player.
					if (AcademyEquipment066.canReuseAugment(owner, aug))
					{
						captureAugmentedVariant(variant, capture, routes, owner);
					}
					else { fresh.add(variant); }
				}
				return null;
			});
		}
		catch (AcademyActors.Unsupported unavailable)
		{
			if (unavailable.getSuppressed().length > 0) { throw unavailable; }
			capture.refuse(candidates, "BASE_PREPARATION_REFUSED");
			return;
		}
		for (var variant : fresh) { captureAugmentedVariant(variant, capture, routes, null); }
	}

	private static void captureAugmentedVariant(AugmentedVariant variant, Capture capture, AugmentRoutes routes, Player base) throws Exception
	{
		final var first = variant.members().getFirst();
		final StockCombatTrainingCapture.StockBookRead<Void> read = equipped ->
		{
			AcademyAugmentOpeningPlan.checkInstalled(equipped, first.recipe());
			for (var member : variant.members()) { capture.project(equipped, member, variant.kind()); }
			return null;
		};
		try
		{
			if (base == null) { AcademyActors.readDetachedAugmented(first.recipe(), first.objective().weaponFamily(), false, routes, read); }
			else { AcademyEquipment066.readDetachedAugment(base, first.piece().id(), first.augment(), routes, read); }
		}
		catch (AcademyActors.Unsupported unavailable)
		{
			if (unavailable.getSuppressed().length > 0) { throw unavailable; }
			capture.refuse(variant.members(), "AUGMENT_PREPARATION_REFUSED");
		}
	}

	private static boolean openingOwner(Mode mode, Player actor, WeaponType weapon)
	{
		final boolean matchingWeapon = weapon == WeaponType.NONE ? actor.getActiveWeaponItem() == null : actor.getAttackType() == weapon;
		if (!matchingWeapon || actor.isTransformed() || actor.hasSummon()) { return false; }
		if (mode.components() && !quietEquipment(actor, mode.inspectReactions(), mode.stockContact())) { return false; }
		return mode.inspectReactions() || actor.getTriggerSkills().isEmpty() && !reactivePassiveSkills(actor.getSkills().values());
	}

	private static boolean reactivePassiveSkills(Collection<Skill> skills)
	{
		return skills.stream().filter(Skill::isPassive).flatMap(skill -> AcademyMechanics.bindings(skill).stream())
			.anyMatch(binding -> binding.absorbsFromAttack() || switch (binding.mechanism())
			{
				case PROC, REFLECT, TRANSFER_DAMAGE -> true;
				default -> false;
			});
	}

	private static boolean quietEquipment(Player actor, boolean checkCriticalAfterForecast, boolean supplied)
	{
		final var weapon = actor.getActiveWeaponItem();
		return (weapon == null || weapon.isAttackWeapon() && !weapon.useWeaponSkillsOnly()
			&& (checkCriticalAfterForecast || weapon.getOnCriticalSkillReference() == null))
			&& (supplied || actor.getAutoSoulShot().isEmpty() && !actor.isChargedShot(ShotType.SOULSHOTS));
	}

	private static boolean quietTarget(Creature target)
	{
		if (target.isInvul()) { return false; }
		return target instanceof Player player
			? !player.hasSummon() && !player.isTransformed() && !reactivePassiveSkills(player.getSkills().values())
			: target instanceof Monster monster && !reactivePassiveSkills(monster.getTemplate().getSkills().values());
	}

	private static boolean noReachableReaction(Player actor, Creature target, PositiveHitBranches damage, List<Forecast> laws,
		boolean directional) throws Exception
	{
		return noReachableReaction(actor, target, damage, laws, directional, false);
	}

	private static boolean noReachableReaction(Player actor, Creature target, PositiveHitBranches damage, List<Forecast> laws,
		boolean directional, boolean separateOption) throws Exception
	{
		final boolean noReturn = directional && target instanceof Player defender
			&& !defender.isAttackingOrCastingNow() && defender.getTransferingDamageTo() == null && !defender.isInDuel()
			&& ConditionGameTime.withStockCaptureNight(false, () -> zeroReflection(defender))
			&& ConditionGameTime.withStockCaptureNight(true, () -> zeroReflection(defender));
		// Stock processes absorption before notifying the defender's AI.
		final boolean noAbsorbWrite = directional && (noReturn || target instanceof Monster && laws.getFirst().route() == Route.SINGLE
			&& ConditionGameTime.withStockCaptureNight(false, () -> zeroReflection(target))
			&& ConditionGameTime.withStockCaptureNight(true, () -> zeroReflection(target)))
			&& ConditionGameTime.withStockCaptureNight(false, () -> recoverablePoolsFull(actor))
			&& ConditionGameTime.withStockCaptureNight(true, () -> recoverablePoolsFull(actor));
		return reactionsExcluded(actor, target, laws, damage, noReturn, noAbsorbWrite, separateOption);
	}

	private static boolean composedStatusReactionsExcluded(Player actor, Creature target, List<Forecast> laws)
	{
		// The caller observes the same day/night scope as the attached stock effects.
		// With zero absorption rates the stock hit callback cannot write either owner pool.
		return target instanceof Player defender && !defender.isAttackingOrCastingNow() && defender.getTransferingDamageTo() == null
			&& !defender.isInDuel() && chainPools(actor, defender) && reactionsExcluded(actor, defender, laws,
				AcademyBasicAttackModel.positiveHitBranches(laws), true, true, false);
	}

	private static boolean reactionsExcluded(Player actor, Creature target, List<Forecast> laws, PositiveHitBranches damage,
		boolean noReturn, boolean noAbsorbWrite, boolean separateOption)
	{
		final var dispatcher = EventDispatcher.getInstance();
		if (laws.stream().anyMatch(law -> law.hitChance() < 1) && dispatcher.hasListener(EventType.ON_CREATURE_ATTACK_AVOID, target)
			|| damage.any() && (dispatcher.hasListener(EventType.ON_CREATURE_DAMAGE_DEALT, actor)
				|| dispatcher.hasListener(EventType.ON_CREATURE_DAMAGE_RECEIVED, target))
			|| !noReturn && dispatcher.hasListener(EventType.ON_CREATURE_DAMAGE_RECEIVED, actor)) { return false; }
		final var weapon = actor.getActiveWeaponItem();
		if (damage.critical() && weapon != null && weapon.getOnCriticalSkillReference() != null) { return false; }
		if (!separateOption && actor.getTriggerSkills().values().stream().anyMatch(holder -> optionCanTrigger(holder.getSkillType(), damage))) { return false; }
		return actor.getSkills().values().stream().filter(Skill::isPassive).flatMap(skill -> AcademyMechanics.bindings(skill).stream())
			.noneMatch(binding -> ownerBindingCanReact(binding, damage, noReturn, noAbsorbWrite));
	}

	private static boolean zeroReflection(Creature target)
	{
		return target.getStat().calcStat(Stat.REFLECT_DAMAGE_PERCENT, 0, null, null) == 0;
	}

	private static boolean recoverablePoolsFull(Player actor)
	{
		return actor.getCurrentHp() >= actor.getStat().getMaxRecoverableHp()
			&& actor.getCurrentMp() >= actor.getStat().getMaxRecoverableMp();
	}

	private static boolean optionCanTrigger(OptionSkillType type, PositiveHitBranches damage)
	{
		// Creature.onHitTarget enters option rolls only for positive normal/critical hits.
		return switch (type)
		{
			case ATTACK -> damage.normal();
			case CRITICAL -> damage.critical();
			case MAGIC -> false;
		};
	}

	private static boolean ownerBindingCanReact(AcademyMechanics.Binding binding, PositiveHitBranches damage, boolean noReturn, boolean noAbsorbWrite)
	{
		if (binding.absorbsFromAttack()) { return damage.any() && !noAbsorbWrite; }
		return switch (binding.mechanism())
		{
			case PROC -> switch (binding.handler())
			{
				case "TriggerSkillBySkill" -> false;
				case "TriggerSkillByDamageDealt" -> damage.any();
				case "TriggerSkillByDamageReceived", "TriggerSkillByAvoid" -> !noReturn;
				default -> true;
			};
			case REFLECT, TRANSFER_DAMAGE -> !noReturn;
			default -> false;
		};
	}

	private static List<Set<OpeningComponent>> components(Mode mode, List<Forecast> laws, Creature target, Recipe recipe)
	{
		final long window = TimeUnit.SECONDS.toMillis(recipe.durationSeconds());
		final boolean player = target.isPlayer();
		final var pools = new FixedPools(target.getMaxHp(), player ? target.getMaxCp() : 0, player);
		final var result = new ArrayList<Set<OpeningComponent>>();
		for (int index = 0; index < laws.size(); index++)
		{
			result.add(AcademyBasicAttackModel.openingComponents(laws.get(index), pools, window, mode.settlement(),
				mode.stockContact() && index >= 2));
		}
		return result;
	}

	private static String componentSignature(List<Set<OpeningComponent>> components)
	{
		return components.stream()
			.map(state -> state.stream().map(Enum::name).sorted().collect(Collectors.joining("+")))
			.collect(Collectors.joining("/"));
	}

	private static List<Forecast> contact(Player actor, Creature target, MeleeContact frame, boolean guarded, boolean shot) throws Exception
	{
		actor.setXYZ(frame.owner());
		target.setXYZ(frame.target());
		actor.setHeading(actor.calculateHeadingTo(target));
		target.setHeading(frame.target().getHeading());
		return opening(actor, target, guarded, shot);
	}

	private static List<Forecast> opening(Player actor, Creature target, boolean guarded, boolean shot) throws Exception
	{
		if (!canOpen(actor, target, guarded)) { return List.of(); }
		final var day = ConditionGameTime.withStockCaptureNight(false, () -> AcademyBasicAttackModel.launch(actor, target, shot, false, true));
		final var night = ConditionGameTime.withStockCaptureNight(true, () -> AcademyBasicAttackModel.launch(actor, target, shot, true, true));
		return day.isPresent() && night.isPresent() ? List.of(day.get(), night.get()) : List.of();
	}

	private static boolean canOpen(Player actor, Creature target, boolean guarded)
	{
		final var route = AcademyBasicAttackModel.route(actor.getAttackType());
		final boolean contact = target instanceof Monster monster ? PhantomDirectCombat057.attackRange(actor, monster)
			: actor.isInsideRadius2D(target, actor.getPhysicalAttackRange());
		if (route != Route.SINGLE && route != Route.DUAL || !contact)
		{ return false; }
		return !guarded || target.isTargetable() && !target.isInsidePeaceZone(actor)
			&& GeoEngine.getInstance().canSeeTarget(actor, target)
			&& !EventDispatcher.getInstance().hasListener(EventType.ON_CREATURE_ATTACK, actor)
			&& !EventDispatcher.getInstance().hasListener(EventType.ON_CREATURE_ATTACKED, target);
	}

	private static Probe observe(Mode mode, String index, Boundary boundary, String band, boolean reverse) throws Exception
	{
		final var candidate = boundary.member();
		final var expected = boundary.laws();
		final var objective = candidate.objective();
		final var original = candidate.recipe();
		final long seed = Long.parseUnsignedLong(PhantomCombatScenarioGenerator.digest(mode.law + "\n" + index + "\n" + candidate.id())
			.substring(0, 16), 16);
		final var recipe = Job.schedule(original, seed, original.durationSeconds(), false, reverse);
		try (var scene = AcademyActors.open(recipe, 0, objective.distance(), objective.weaponFamily(), objective.encounter(),
			mode.stockContact(), null, false, null);
			var audit = AcademyImpact.requestBasicAudit())
		{
			final var actor = scene.left().getFirst();
			final Creature target = scene.right().isEmpty() ? scene.monsters().getFirst() : scene.right().getFirst();
			if (mode.projectsChain())
			{
				if (!AcademyStatusChain072.books(candidate.chain(), scene.left(), true)) { return new Probe("NATIVE_CHAIN_BOOK_CHANGED", false); }
				AcademyScenario066.applyStatusProgram(scene, recipe, () -> false);
				final boolean matched = mode.opponentStatus()
					? AcademyStatusChain072.active(target, actor, candidate.chain().steps().getFirst().skill())
					: AcademyStatusChain072.matches(candidate.chain(), scene.left(), boundary.footprints());
				if (!matched || !chainPools(actor, target))
				{ return new Probe("NATIVE_CHAIN_STATE_CHANGED", false); }
			}
			if (mode.projectsStatus())
			{
				final var status = candidate.status();
				final var source = scene.left().get(status.source());
				final var recipient = scene.left().get(status.recipient());
				if (status.rankOrder() != null && (!stockStatusRank(source, status) || !status.rankOrder().laws().getFirst()
					.equals(AcademyEnchantWork072.availableLawPin(AcademyPreparedEnchant072.condition(source, status.skill())))))
				{ return new Probe("NATIVE_PREPARED_STATUS_BOOK_CHANGED", false); }
				final var footprint = statusTargets(status.skill(), source, recipient, scene.left());
				if (footprint.isEmpty() || mode == Mode.PARTY_STATUS && footprint.contains(actor) != band.contains(":ON_LEAD:"))
				{ return new Probe("NATIVE_STATUS_TARGETS_CHANGED", false); }
				AcademyScenario066.applyStatusProgram(scene, recipe, () -> false);
				for (var ally : scene.left())
				{
					final var effect = ally.getEffectList().getBuffInfoBySkillId(status.skill().getId());
					if (AcademyScenario066.statusActive(effect, source, status.skill().getId(), status.skill().getLevel()) != footprint.contains(ally))
					{ return new Probe("NATIVE_PREPARED_STATUS_FOOTPRINT_CHANGED", false); }
				}
			}
			final var option = boundary.option();
			if (!openingOwner(mode, actor, objective.weaponFamily()) || (target.isPlayer() || option != null) && !quietTarget(target))
			{ return new Probe("NATIVE_SCOPE_CHANGED", false); }
			if (option != null && !option.equals(AcademyOptionContact072.capture(actor, expected)))
			{ return new Probe("NATIVE_OPTION_CHANGED", false); }
			if (mode == Mode.COMPOSED_STATUS_CHAIN
				? !(ConditionGameTime.withStockCaptureNight(false, () -> composedStatusReactionsExcluded(actor, target, List.of(expected.get(0), expected.get(2))))
					&& ConditionGameTime.withStockCaptureNight(true, () -> composedStatusReactionsExcluded(actor, target, List.of(expected.get(1), expected.get(3)))))
				: mode.inspectReactions() && !noReachableReaction(actor, target, AcademyBasicAttackModel.positiveHitBranches(expected), expected, mode.directional(),
					option != null))
			{ return new Probe("NATIVE_REACHABLE_REACTION", false); }
			if (candidate.type() == Preparation.AUGMENT)
			{
				final var items = actor.getInventory().getPaperdollItems(item -> item.isAugmented());
				if (items.size() != 1 || items.iterator().next().getAugmentation().getAugmentationId() != candidate.augment().packed())
				{ return new Probe("NATIVE_AUGMENT_CHANGED", false); }
				AcademyAugmentOpeningPlan.checkInstalled(actor, recipe);
			}
			for (int i = 0; i < candidate.dyes().size(); i++)
			{
				if (actor.getHenna(i + 1) == null || actor.getHenna(i + 1).getDyeId() != candidate.dyes().get(i))
				{ return new Probe("NATIVE_HENNA_CHANGED", false); }
			}
			final var position = actor.getLocation();
			final var targetPosition = target.getLocation();
			actor.setHeading(actor.calculateHeadingTo(target));
			final var placed = opening(actor, target, mode.components(), false);
			final var charged = mode.stockContact() ? opening(actor, target, true, true) : List.<Forecast>of();
			actor.setHeading(position.getHeading());
			final int offset = reverse ? 2 : 0;
			if (!placed.equals(expected.subList(offset, offset + 2)) || mode.stockContact() && !charged.equals(expected.subList(2, 4)))
			{ return new Probe("NATIVE_PROFILE_CHANGED", false); }
			final boolean night = GameTimeTaskManager.getInstance().isNight();
			final var result = AcademyScenario066.measure(scene, recipe, null, AcademyScenario066.target(null), AcademyKnowledge.empty(), () -> false);
			if (!result.outcome().equals("MEASURED") || !result.metrics().containsKey("basicAuditVersion"))
			{ return new Probe(result.outcome() + "_NO_FRAME", false); }
			if (actor.getX() != position.getX() || actor.getY() != position.getY() || actor.getZ() != position.getZ())
			{ return new Probe("NATIVE_APPROACH", false); }
			if ((target.isPlayer() || mode.opponentStatus()) && (target.getX() != targetPosition.getX() || target.getY() != targetPosition.getY()
				|| target.getZ() != targetPosition.getZ())) { return new Probe("NATIVE_TARGET_MOVED", false); }
			final var trace = AcademyBasicAudit072.read(result.metrics());
			final boolean shot = mode.stockContact() && trace.parts().getFirst().shot();
			final int light = night ? 1 : 0;
			if (mode.components())
			{
				final var support = components(mode, expected, target, recipe).get((shot ? 2 : offset) + light);
				final var features = AcademyAdaptivePlanner.componentValues(objective, result).keySet().stream()
					.map(feature -> feature.substring(feature.indexOf('!') + 1))
					.filter(feature -> option == null || !feature.startsWith("-1:EQUIPMENT:" + option.handler() + ":"))
					.collect(Collectors.toUnmodifiableSet());
				final var allowed = support.stream().map(component -> component.atom).collect(Collectors.toUnmodifiableSet());
				if (!features.contains(OpeningComponent.HIT.atom) || !allowed.containsAll(features))
				{
					final String extra = features.stream().filter(feature -> !allowed.contains(feature)).sorted().collect(Collectors.joining(","));
					return new Probe(mode.settlement() ? "NATIVE_COMPONENT_SUPPORT_CHANGED/" + extra : "NATIVE_COMPONENT_SUPPORT_CHANGED", false);
				}
			}
			if (option != null)
			{
				if (!AcademyBasicAudit072.compareFirst(trace, expected.get(offset + light), shot, false).isEmpty())
				{ return new Probe("NATIVE_PRIMARY_IMPACT_CHANGED", false); }
				final int rolls = AcademyOptionContact072.observe(result, trace, option);
				return rolls < 0 ? new Probe("NATIVE_OPTION_ADMISSION_CHANGED", false)
					: new Probe("MATCHED", trace.parts().stream().anyMatch(AcademyBasicAudit072.Part::hit), rolls);
			}
			return new Probe(AcademyBasicAudit072.compare(trace, expected.get((shot ? 2 : offset) + light), shot, target.isPlayer()).isEmpty()
				? "MATCHED" : "NATIVE_FRAME_CHANGED", trace.parts().stream().anyMatch(AcademyBasicAudit072.Part::hit));
		}
		catch (AcademyActors.Unsupported unavailable)
		{
			if (unavailable.getSuppressed().length > 0) { throw unavailable; }
			return new Probe(mode.projectsStatus() || mode.projectsChain()
				? "NATIVE_PREPARATION_REFUSED/" + unavailable.getMessage() : "NATIVE_PREPARATION_REFUSED", false);
		}
	}

	private AcademyPreparedOpeningFamily072() { }
}
