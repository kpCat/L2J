package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.*;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.field;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.manifest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.holders.creature.EffectList.AbnormalSlot;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.conditions.ConditionGameTime;
import org.l2jmobius.gameserver.model.effects.EffectFlag;
import org.l2jmobius.gameserver.model.events.EventDispatcher;
import org.l2jmobius.gameserver.model.events.EventType;
import org.l2jmobius.gameserver.model.item.enums.ShotType;
import org.l2jmobius.gameserver.model.Location;
import org.l2jmobius.gameserver.model.options.OptionSkillType;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.model.stats.Stat;
import org.l2jmobius.gameserver.model.stats.functions.AbstractFunction;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Result;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyNativeWorkWave072.RankOrder;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.AcademyEquipment066;
import org.l2jmobius.gameserver.phantoms.player.AcademyPreparedEnchant072;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Initial primary cast discovery from actual stock state and independent native boundaries. */
public final class AcademyCastComponentFamily072
{
	private static final String SCHEMA = "ACADEMY_CAST_DISCOVERY_FAMILY/1";
	private static final String SETTLEMENT_SCHEMA = "ACADEMY_CAST_DISCOVERY_FAMILY/2";
	private static final String STATUS_SCHEMA = "ACADEMY_CAST_DISCOVERY_FAMILY/3";
	private static final String POOL_SCHEMA = "ACADEMY_CAST_DISCOVERY_FAMILY/4";
	private static final String AREA_SCHEMA = "ACADEMY_CAST_DISCOVERY_FAMILY/5";
	private static final String CONTINUOUS_SCHEMA = "ACADEMY_CAST_DISCOVERY_FAMILY/6";
	private static final String CONTRAST_SCHEMA = "ACADEMY_CAST_DISCOVERY_FAMILY/7";
	private static final String AUTONOMOUS_SCHEMA = "ACADEMY_CAST_DISCOVERY_FAMILY/8";
	private static final String AUTONOMOUS_CONTRAST_SCHEMA = "ACADEMY_CAST_DISCOVERY_FAMILY/9";
	private static final String CONTRAST_RULE = "ACADEMY_CONTINUOUS_BOUNDARY_CONTINUATION/1";
	private static final String AUTONOMOUS_RULE = "ACADEMY_STATIONARY_FIRST_CAST/1";
	private static final String POOL_RULE = "STOCK_FIRST_DAMAGE_WITH_DEPLETION/1";
	private static final String MEMBERS = "cast-members.tsv.gz", PAIRS = "native-cast-pairs.tsv";
	private static final String RESIDUAL = "KEEP_ADMISSION_COMPLETION_AND_NATIVE_QUALIFICATION";
	private static final List<ShotType> SHOTS = List.of(ShotType.SOULSHOTS, ShotType.SPIRITSHOTS, ShotType.BLESSED_SPIRITSHOTS);

	private enum Payload { BUFF, PHYSICAL_DAMAGE, MAGICAL_DAMAGE, CONTINUOUS }
	private record Candidate(Objective objective, Recipe recipe, Skill rank, Payload payload, RankOrder preparation)
	{
		String id() { return objective.id(); }
	}

	private record Forecast(String family, Set<Stat> stats, int damageMaximum, int requestedMaximum, boolean zeroDamage,
		BitSet offeredDamage, String pin, AcademyStatusCastProgram072.Forecast status, ImpactPools pools, Map<Integer, BitSet> scheduledLoss,
		AcademyAreaImpact072.Forecast area, AcademyContinuousStatusProgram072.Forecast continuous) { }
	private record ImpactPools(int hp, int cp, int enemies)
	{
		int capacity() { return Math.addExact(hp, cp); }

		AcademyMechanisticModel.DamagePools after(int damage)
		{ return AcademyMechanisticModel.damagePools(hp, cp, damage, cp > 0).orElseThrow(); }
	}
	private record Projected(Candidate candidate, Forecast forecast) { }
	private record Probe(String outcome, int observed) { }
	private record Witness(String first, String second) { }
	private record Link(String family, String representative, boolean deferred, String forecast) { }
	private record PriorPair(String first, String second, int observed) { }
	private record Contrast(Map<String, PriorPair> pairs, Map<String, Link> members, Set<String> usedFixtures) { }
	private static final int CONTRAST_ATTEMPTS = 4;
	private static final String[] CONTRAST_COLUMNS = { "family", "driver", "fixture", "forecast", "outcome", "payload" };
	record Work(String basicTrainer, Map<String, String> aliases) { }

	public static void main(String[] args) throws Exception
	{
		try { compile(args); }
		finally { ThreadPool.shutdown(); }
	}

	private static void compile(String[] args) throws Exception
	{
		final boolean status = args.length == 15 && args[14].equals("--status-program");
		final boolean autonomousContrast = args.length == 15 && args[14].equals("--complete-autonomous-boundaries");
		final boolean autonomous = autonomousContrast || args.length == 15 && args[14].equals("--autonomous-opening");
		final boolean pool = autonomous || args.length == 15 && args[14].equals("--pool-projection");
		final boolean area = args.length == 15 && args[14].equals("--area-impact");
		final boolean contrast = autonomousContrast || args.length == 15 && args[14].equals("--complete-continuous-boundaries");
		final boolean continuous = contrast && !autonomous || args.length == 15 && args[14].equals("--continuous-status");
		final boolean settlement = args.length == 14 || status || pool || area || continuous;
		final boolean qualifiedProgram = status || pool || area || continuous;
		final String schema = autonomousContrast ? AUTONOMOUS_CONTRAST_SCHEMA : autonomous ? AUTONOMOUS_SCHEMA
			: contrast ? CONTRAST_SCHEMA : continuous ? CONTINUOUS_SCHEMA : area ? AREA_SCHEMA : pool ? POOL_SCHEMA : status ? STATUS_SCHEMA
			: settlement ? SETTLEMENT_SCHEMA : SCHEMA;
		require((args.length == 11 || settlement) && args[1].matches("[a-z][a-z0-9-]{0,39}") && Boolean.getBoolean("phantom.academy.standalone"),
			"<owned run> <output> <frontier> <SHA> <conditioned ranks> <SHA> <programme> <owned geo> <basic family> <SHA> <basic trainer>"
				+ " [<prior cast family> <SHA> <cast trainer> [--status-program|--pool-projection|--area-impact|--continuous-status"
				+ "|--complete-continuous-boundaries|--autonomous-opening|--complete-autonomous-boundaries]]");
		final long started = System.nanoTime();
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0])), stock = AcademyCampaign.plain(Path.of("."));
		final Path frontier = AcademyCampaign.plain(Path.of(args[2])), conditioned = AcademyCampaign.plain(Path.of(args[4]));
		final Path programme = AcademyCampaign.plain(Path.of(args[6])), geo = AcademyCampaign.plain(Path.of(args[7]));
		require(stock.startsWith(root) && !stock.equals(root) && geo.startsWith(root) && !geo.equals(root), "isolated stock and Geo");
		final var front = manifest(frontier, args[3], "ACADEMY_CANDIDATE_NATIVE_FRONTIER_FULL/2");
		final var rankManifest = manifest(conditioned, args[5], "ACADEMY_QUALIFIED_CONDITIONED_DISCOVERY/1");
		final String index = field(front, "index"), environment = field(front, "environment");
		require(field(rankManifest, "index").equals(index) && field(rankManifest, "environment").equals(environment)
			&& field(rankManifest, "sourceNativeFrontier").equals(args[3]) && field(rankManifest, "verifiedRows").equals("0")
			&& environment.equals(String.join("\t", AcademyKnowledge.enginePin(), AcademyKnowledge.stockPin(stock, true),
				AcademyOrdinaryGeometry.fingerprint(geo))), "same accepted index, prepared ranks and native environment");
		final var basic = AcademyBasicFixtureFamily072.read(Path.of(args[8]), args[9], index, environment, args[3], args[10]);
		final var fresh = AcademyBasicFixtureFamily072.fresh(frontier, front, AcademyProgram070.observedDriversAt(programme, index));
		require(fresh.containsAll(basic.keySet()) && fresh.containsAll(basic.values()), "preserve original shared attack work");
		final Path prior = settlement ? AcademyCampaign.plain(Path.of(args[11])) : null;
		final var inherited = settlement ? readVersion(prior, args[12], index, environment, args[3], args[5], args[9], args[13],
			parentSchema(schema)).aliases() : Map.<String, String>of();
		require(fresh.containsAll(inherited.keySet()) && fresh.containsAll(inherited.values()), "preserve original shared cast work");
		final var previous = contrast ? readContrast(prior, args[12], parentSchema(schema)) : null;
		final var retained = new HashSet<>(inherited.values());
		final var orders = AcademyNativeWorkWave072.readRanks(conditioned, rankManifest);
		System.setProperty("phantom.academy.root", root.toString());
		AcademyActors.bootstrap(stock, geo);
		final var npcIds = AcademyActors.ordinaryTemplates().stream().map(template -> template.getId()).collect(Collectors.toUnmodifiableSet());
		final var groups = new TreeMap<String, List<Projected>>();
		final var candidates = new TreeMap<String, Candidate>();
		final var protectedFixtures = new HashSet<String>();
		final var holdouts = new HashSet<String>();
		final var refused = new TreeMap<String, String>();
		final var targets = new HashMap<Integer, Monster>();
		final var geometry = new HashMap<String, AcademyOrdinaryGeometry.MeleeContact>();
		final var augmentRoutes = new AcademyEquipment066.AugmentRoutes();
		try
		{
			final var accepted = AcademyProgram070.visitDriverRecipes(programme,
				o -> fresh.contains(o.id()) && candidate(o, settlement, qualifiedProgram)
					&& (!autonomous || !o.blindFixturePin().isEmpty() || autonomousCandidate(o))
					&& !basic.containsKey(o.id())
					&& !inherited.containsKey(o.id()) && !retained.contains(o.id()), (objective, recipe) ->
			{
				if (qualifiedProgram && !objective.blindFixturePin().isEmpty())
				{
					protectedFixtures.add(objective.fixturePin());
					protectedFixtures.add(objective.blindFixturePin());
					holdouts.add(objective.id());
					if (autonomous) { return; }
				}
				if (previous != null && !previous.members().containsKey(objective.id())) { return; }
				if (recipe == null || pool && !autonomous && (recipe.npcCount() > 1 || recipe.npcCount() == 1
					&& !quietPoolFixture(recipe))
					|| !(autonomous ? objective.matchesFixture(recipe) && autonomousFixture(recipe, npcIds)
						: area || continuous ? areaFixture(objective, recipe, npcIds)
						: status ? statusFixture(objective, recipe, npcIds)
						: fixture(objective, recipe, npcIds, settlement))) { return; }
				final var rank = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
				final var payload = continuous ? AcademyContinuousStatusProgram072.supports(rank) ? Payload.CONTINUOUS : null
					: status ? AcademyStatusCastProgram072.supports(rank) ? Payload.BUFF : null
					: autonomous && AcademyContinuousStatusProgram072.supports(rank) && !AcademyContinuousStatusProgram072.area(rank)
						? Payload.CONTINUOUS : payload(rank, objective, settlement, pool, area);
				if (payload == null || continuous && !AcademyContinuousStatusProgram072.area(rank)
					&& !AcademyActors.stockContactFixture(recipe, true)) { return; }
				final var member = new Candidate(objective, recipe, rank, payload, orders.get(objective.id()));
				require(candidates.putIfAbsent(member.id(), member) == null, "unique original cast fixture");
			});
			require(accepted.index().equals(index), "same original discovery recipes");
			if (qualifiedProgram)
			{
				require(holdouts.size() == AcademyProgram070.HOLDOUT_COUNT, "all independent selectors protected");
				candidates.values().removeIf(member -> protectedFixtures.contains(member.objective().fixturePin()));
			}
			final var idle = area || continuous ? AcademyActors.idleBaseline() : null;
			for (var member : candidates.values())
			{
				try
				{
					final AcademyActors.StockContactRead<Void> capture = (owner, defender) ->
					{
						final var projected = project(member, List.of(owner), defender == null ? List.of() : List.of(defender),
							targets, geometry, refused, settlement, pool);
						if (projected != null) { groups.computeIfAbsent(projected.family(), unused -> new ArrayList<>()).add(new Projected(member, projected)); }
						return null;
					};
					final var recipe = member.recipe();
					final var objective = member.objective();
					if (area)
					{
						final Forecast projected;
						try (var scene = AcademyActors.open(recipe, 0, objective.distance(), objective.weaponFamily(), objective.encounter(), false, null, false, null))
						{
							projected = rankInputAvailable(member, scene.left().getFirst()) ? projectArea(member, scene) : null;
						}
						if (projected == null) { refused.put(member.id(), "AREA_ROSTER_OR_IMPACT_UNAVAILABLE"); }
						else { groups.computeIfAbsent(projected.family(), unused -> new ArrayList<>()).add(new Projected(member, projected)); }
					}
					else if (member.payload() == Payload.CONTINUOUS)
					{
						final Forecast projected;
						if (AcademyContinuousStatusProgram072.area(member.rank()))
						{
							try (var scene = AcademyActors.open(recipe, 0, objective.distance(), objective.weaponFamily(), objective.encounter(), false, null, false, null))
							{
								projected = projectContinuous(member, scene.left(), scene.right().isEmpty() ? scene.monsters() : scene.right());
							}
							AcademyActors.requireIdle(idle);
						}
						else
						{
							final var frame = geometry.computeIfAbsent(AcademyOrdinaryGeometry.key(recipe, objective.distance()),
								unused -> AcademyOrdinaryGeometry.leadContact(recipe, objective.distance()));
							projected = frame == null ? null : AcademyActors.readDetachedStockParties(recipe, objective.distance(),
								objective.weaponFamily(), autonomous, (left, right) -> projectDetachedContinuous(member, frame, left, right, targets));
						}
						if (projected == null) { refused.put(member.id(), "CONTINUOUS_GATE_OR_ATTACHMENT_UNAVAILABLE"); }
						else if (previous != null && (!previous.members().get(member.id()).forecast().equals(projected.pin())
							|| !previous.members().get(member.id()).family().equals(projected.family())))
						{ refused.put(member.id(), "HISTORICAL_PROJECTION_CHANGED"); }
						else { groups.computeIfAbsent(projected.family(), unused -> new ArrayList<>()).add(new Projected(member, projected)); }
					}
					else if (status)
					{
						final var frame = geometry.computeIfAbsent(AcademyOrdinaryGeometry.key(recipe, objective.distance()),
							unused -> AcademyOrdinaryGeometry.leadContact(recipe, objective.distance()));
						final AcademyActors.StockPartiesRead<Forecast> calculate = (left, ignored) ->
							frame == null || !rankInputAvailable(member, left.getFirst()) ? null : projectStatus(member, left, frame);
						final var projected = objective.leftSize() == 1
							? AcademyActors.readDetachedEquippedPassiveOwner(recipe, objective.distance(), objective.weaponFamily(), augmentRoutes,
								owner -> calculate.capture(List.of(owner), List.of()))
							: AcademyActors.readDetachedStockParties(recipe, objective.distance(), objective.weaponFamily(), calculate);
						if (projected == null) { refused.put(member.id(), "STATUS_PROGRAM_OR_EXACT_SEAT_UNAVAILABLE"); }
						else { groups.computeIfAbsent(projected.family(), unused -> new ArrayList<>()).add(new Projected(member, projected)); }
					}
					else if (pool && (objective.leftSize() > 1 || objective.rightSize() > 1))
					{
						AcademyActors.readDetachedStockParties(recipe, objective.distance(), objective.weaponFamily(), (left, right) ->
						{
							final var projected = project(member, left, right, targets, geometry, refused, true, true);
							if (projected != null) { groups.computeIfAbsent(projected.family(), unused -> new ArrayList<>()).add(new Projected(member, projected)); }
							return null;
						});
					}
					else if (settlement && objective.domain() == 'p')
					{
						AcademyActors.readDetachedStockContactPair(recipe, objective.distance(), objective.weaponFamily(), true, capture);
					}
					else if (settlement && objective.leftSize() > 1)
					{
						AcademyActors.readDetachedStockContactLead(recipe, objective.distance(), objective.weaponFamily(), true,
							owner -> capture.capture(owner, null));
					}
					else
					{
						AcademyActors.readDetachedEquippedPassiveOwner(recipe, objective.distance(), objective.weaponFamily(), augmentRoutes,
							owner -> capture.capture(owner, null));
					}
				}
				catch (AcademyActors.Unsupported unavailable)
				{
					if (unavailable.getSuppressed().length > 0) { throw unavailable; }
					refused.put(member.id(), "OWNER_PREPARATION_REFUSED");
				}
				if (area) { AcademyActors.requireIdle(idle); }
			}
		}
		finally { targets.values().forEach(Monster::deleteMe); }
		final long modelNanos = System.nanoTime() - started;
		final Path out = Files.createDirectory(root.resolve(args[1]));
		if (settlement)
		{
			Path source = prior, destination = out;
			for (String ancestor = parentSchema(schema); !ancestor.isEmpty(); ancestor = parentSchema(ancestor))
			{
				destination = Files.createDirectory(destination.resolve("prior"));
				for (String file : List.of("summary.tsv", MEMBERS, PAIRS))
				{ Files.copy(AcademyCampaign.plain(source.resolve(file)), destination.resolve(file)); }
				source = source.resolve("prior");
			}
			require(readVersion(out.resolve("prior"), args[12], index, environment, args[3], args[5], args[9], args[13], parentSchema(schema))
				.aliases().equals(inherited), "sealed historical cast proof");
		}
		final var qualified = new HashSet<String>();
		int witnessJobs = 0;
		if (previous != null)
		{
			witnessJobs = completeBoundaries(index, groups, previous, out.resolve(PAIRS), qualified, autonomous);
		}
		else try (var rows = writer(out.resolve(PAIRS)))
		{
			row(rows, "family", "first", "second", "firstOutcome", "secondOutcome", "firstPayload", "secondPayload", "finding");
			final var idle = AcademyActors.idleBaseline();
			final var witnessed = new HashSet<String>();
			final var scheduled = groups.entrySet().stream().filter(e -> e.getValue().size() >= 2)
				.sorted(Comparator.<Map.Entry<String, List<Projected>>>comparingInt(e -> e.getValue().size()).reversed()
					.thenComparing(Map.Entry::getKey)).limit(continuous ? 8 : settlement ? 12 : Long.MAX_VALUE).toList();
			for (var entry : scheduled)
			{
				final var members = entry.getValue();
				final var first = members.stream().filter(m -> !qualifiedProgram || !witnessed.contains(m.candidate().objective().fixturePin()))
					.min(boundaryOrder()).orElse(null);
				if (first == null) { continue; }
				final var second = members.stream().filter(m -> !m.candidate().id().equals(first.candidate().id())
					&& (!qualifiedProgram || !witnessed.contains(m.candidate().objective().fixturePin()))
					&& (!settlement || !m.candidate().objective().fixturePin().equals(first.candidate().objective().fixturePin())))
					.max(boundaryOrder()).orElse(null);
				if (second == null) { continue; }
				if (qualifiedProgram)
				{
					witnessed.add(first.candidate().objective().fixturePin());
					witnessed.add(second.candidate().objective().fixturePin());
				}
				final var a = observe(index, first, settlement, autonomous);
				AcademyActors.requireIdle(idle);
				final var b = observe(index, second, settlement, autonomous);
				AcademyActors.requireIdle(idle);
				witnessJobs += 2;
				final boolean pass = a.outcome().equals("MATCHED") && b.outcome().equals("MATCHED") && a.observed() > 0 && b.observed() > 0
					&& (first.forecast().continuous() == null || AcademyContinuousStatusProgram072.witnessesMatch(entry.getKey(), a.observed(), b.observed()))
					&& (!(pool || area) || !depletionFamily(entry.getKey()) || Math.max(a.observed(), b.observed()) == 2);
				if (pass) { qualified.add(entry.getKey()); }
				row(rows, entry.getKey(), first.candidate().id(), second.candidate().id(), a.outcome(), b.outcome(), a.observed(), b.observed(),
					pass ? "MATCHED" : "KEEP_ORIGINAL");
			}
		}
		int links = 0, projected = 0;
		try (var rows = AcademyFactorizedQueue072.compressed(out.resolve(MEMBERS)))
		{
			row(rows, "driver", "fixture", "rank", "payload", "family", "stockForecast", "representative", "work", "residual", "reason", "nativeCredit");
			for (var entry : groups.entrySet())
			{
				final var members = entry.getValue();
				final String representative = members.stream().map(m -> m.candidate().id()).min(Comparator.naturalOrder()).orElseThrow();
				for (var item : members)
				{
					final boolean defer = qualified.contains(entry.getKey()) && !item.candidate().id().equals(representative);
					if (defer) { links++; }
					projected++;
					writeMember(rows, item.candidate(), entry.getKey(), item.forecast().pin(), defer ? representative : "-", defer,
						qualified.contains(entry.getKey()) ? "-" : "NATIVE_BOUNDARY_NOT_QUALIFIED");
				}
			}
			for (var item : refused.entrySet())
			{ writeMember(rows, candidates.get(item.getKey()), "-", "-", "-", false, item.getValue()); }
		}
		require(projected + refused.size() == candidates.size() && digest(AcademyCampaign.plain(programme.resolve("index.tsv"))).equals(index),
			"one model or unresolved row for every candidate on the accepted boundary");
		StockCombatTrainingCapture.requireDatabaseFree();
		final int before = Integer.parseInt(field(front, "candidateEligibleNativeObjectives")) - basic.size() - inherited.size();
		final Path pending = out.resolve("summary.pending.tsv");
		try (var rows = writer(pending))
		{
			row(rows, schema);
			row(rows, "index", index);
			row(rows, "environment", environment);
			row(rows, "trainer", AcademyCampaign.trainerPin());
			row(rows, "sourceNativeFrontier", args[3]);
			row(rows, "conditioned", args[5]);
			row(rows, "basicFamily", args[9]);
			row(rows, "basicTrainer", args[10]);
			if (settlement)
			{
				row(rows, "priorCastFamily", args[12]);
				row(rows, "priorCastTrainer", args[13]);
				row(rows, "inheritedDuplicateStarts", inherited.size());
				row(rows, "newRule", contrast ? CONTRAST_RULE : autonomous ? AUTONOMOUS_RULE : continuous ? AcademyContinuousStatusProgram072.VERSION : area ? AcademyAreaImpact072.VERSION : pool ? POOL_RULE
					: status ? AcademyStatusCastProgram072.VERSION : "STOCK_FIRST_DAMAGE_AND_POOL_SETTLEMENT");
			}
			row(rows, "originalDrivers", AcademyProgram070.DRIVER_COUNT);
			row(rows, "independentBlind", AcademyProgram070.HOLDOUT_COUNT);
			row(rows, "retainedPendingStates", field(front, "retainedPendingStates"));
			row(rows, "candidateFixtures", candidates.size());
			row(rows, "stockProjections", projected);
			row(rows, "qualificationCredit", "NONE");
			row(rows, "verifiedRows", 0);
			row(rows, "qualifiedFamilies", qualified.size());
			row(rows, "nativeWitnessJobs", witnessJobs);
			row(rows, "deferredDuplicateStarts", links);
			row(rows, "readyBefore", before);
			row(rows, "readyAfter", before - links);
			row(rows, "modelNanos", modelNanos);
			for (String file : List.of(MEMBERS, PAIRS)) { row(rows, "fileSha256", file, digest(out.resolve(file))); }
		}
		Files.move(pending, out.resolve("summary.tsv"), StandardCopyOption.ATOMIC_MOVE);
		System.out.printf("ACADEMY_CAST_DISCOVERY_FAMILY candidates=%d projected=%d qualified=%d native=%d deferred=%d ready=%d elapsedNs=%d%n",
			candidates.size(), projected, qualified.size(), witnessJobs, links, before - links, System.nanoTime() - started);
	}

	private static Comparator<Projected> boundaryOrder()
	{
		return Comparator.<Projected>comparingDouble(item -> item.forecast().continuous() != null ? item.forecast().continuous().low()
			: item.forecast().area() == null ? 0d : item.forecast().area().defeatLower())
			.thenComparingDouble(item -> item.forecast().continuous() != null ? item.forecast().continuous().high()
				: item.forecast().area() == null ? 0d : item.forecast().area().defeatUpper())
			.thenComparingDouble(item -> item.forecast().pools() == null ? item.forecast().damageMaximum()
				: (double) item.forecast().damageMaximum() / item.forecast().pools().capacity())
			.thenComparingInt(item -> item.forecast().requestedMaximum()).thenComparing(item -> item.candidate().id());
	}

	private static Contrast readContrast(Path prior, String pin, String rootSchema) throws IOException
	{
		final var summary = manifest(prior, pin, rootSchema);
		final var pairs = new TreeMap<String, PriorPair>();
		final var used = new HashSet<String>();
		Path source = prior;
		for (String schema = rootSchema; !schema.isEmpty(); schema = parentSchema(schema))
		{
			try (var rows = reader(AcademyCampaign.plain(source.resolve(PAIRS))))
			{
				if (schema.equals(CONTRAST_SCHEMA))
				{
					header(rows, CONTRAST_COLUMNS);
					for (String line; (line = rows.readLine()) != null;)
					{ used.add(AcademyObjectivePlan.decode(line.split("\t", -1)[1]).fixturePin()); }
				}
				else { readBoundaryPairs(rows, schema.equals(rootSchema), pairs, used); }
			}
			source = source.resolve("prior");
		}
		final var members = new HashMap<String, Link>();
		try (var rows = reader(table(prior, summary, MEMBERS)))
		{
			header(rows, "driver", "fixture", "rank", "payload", "family", "stockForecast", "representative", "work", "residual", "reason", "nativeCredit");
			for (String line; (line = rows.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				if (pairs.containsKey(f[4]) && f[7].equals("KEEP_ORIGINAL") && f[9].equals("NATIVE_BOUNDARY_NOT_QUALIFIED"))
				{ require(members.putIfAbsent(f[0], new Link(f[4], "-", false, f[5])) == null, "one previously projected driver"); }
			}
		}
		for (var entry : pairs.entrySet())
		{
			for (String id : List.of(entry.getValue().first(), entry.getValue().second()))
			{ require(members.containsKey(id) && members.get(id).family().equals(entry.getKey()), "prior pair belongs to same admitted projection"); }
		}
		return new Contrast(Map.copyOf(pairs), Map.copyOf(members), used);
	}

	private static void readBoundaryPairs(java.io.BufferedReader rows, boolean extend, Map<String, PriorPair> pairs, Set<String> used) throws IOException
	{
		header(rows, "family", "first", "second", "firstOutcome", "secondOutcome", "firstPayload", "secondPayload", "finding");
		for (String line; (line = rows.readLine()) != null;)
		{
			final var f = line.split("\t", -1);
			final var first = AcademyObjectivePlan.decode(f[1]);
			final var second = AcademyObjectivePlan.decode(f[2]);
			used.add(first.fixturePin());
			used.add(second.fixturePin());
			if (!extend || !f[7].equals("KEEP_ORIGINAL") || !f[0].contains(":ROLL:")
				|| !f[3].equals("MATCHED") || !f[4].equals("MATCHED") || !f[5].equals(f[6]) || !Set.of("1", "2").contains(f[5])) { continue; }
			require(!first.fixturePin().equals(second.fixturePin()) && first.blindFixturePin().isEmpty() && second.blindFixturePin().isEmpty()
				&& pairs.putIfAbsent(f[0], new PriorPair(f[1], f[2], Integer.parseInt(f[5]))) == null, "prior independent partial boundary");
		}
	}

	private static int completeBoundaries(String index, Map<String, List<Projected>> groups, Contrast prior, Path file,
		Set<String> qualified, boolean autonomous) throws Exception
	{
		final var used = new HashSet<>(prior.usedFixtures());
		final var idle = AcademyActors.idleBaseline();
		int jobs = 0;
		try (var rows = writer(file))
		{
			row(rows, (Object[]) CONTRAST_COLUMNS);
			for (var entry : groups.entrySet())
			{
				final String family = entry.getKey();
				final int observed = prior.pairs().get(family).observed();
				// Select the best worst-case chance of the missing branch over legal shot and time-of-day states.
				final var order = Comparator.<Projected>comparingDouble(p -> observed == 2 ? p.forecast().continuous().high()
					: -p.forecast().continuous().low()).thenComparing(p -> p.candidate().id());
				int attempts = 0;
				for (var item : entry.getValue().stream().sorted(order).toList())
				{
					final var candidate = item.candidate();
					final String fixture = candidate.objective().fixturePin();
					if (!used.add(fixture)) { continue; }
					final var result = observe(index, item, true, autonomous);
					AcademyActors.requireIdle(idle);
					row(rows, family, candidate.id(), fixture, item.forecast().pin(), result.outcome(), result.observed());
					jobs++;
					if (!result.outcome().equals("MATCHED")) { break; }
					if (AcademyContinuousStatusProgram072.witnessesMatch(family, observed, result.observed()))
					{
						qualified.add(family);
						break;
					}
					if (++attempts == CONTRAST_ATTEMPTS) { break; }
				}
			}
		}
		return jobs;
	}

	private static Set<String> readCompletedBoundaries(Path file, Contrast prior, Map<String, Link> current, int jobs) throws IOException
	{
		for (var entry : current.entrySet())
		{
			final var old = prior.members().get(entry.getKey());
			require(old != null && old.family().equals(entry.getValue().family()) && old.forecast().equals(entry.getValue().forecast()),
				"unchanged proven numeric projection");
		}
		final var fixtures = new HashSet<>(prior.usedFixtures());
		final var stopped = new HashSet<String>();
		final var qualified = new HashSet<String>();
		final var counts = new HashMap<String, Integer>();
		int actual = 0;
		try (var rows = reader(file))
		{
			header(rows, CONTRAST_COLUMNS);
			for (String line; (line = rows.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == CONTRAST_COLUMNS.length, "complete contrast shape");
				final var link = current.get(f[1]);
				final var objective = AcademyObjectivePlan.decode(f[1]);
				require(link != null && link.family().equals(f[0]) && link.forecast().equals(f[3])
					&& objective.blindFixturePin().isEmpty() && objective.fixturePin().equals(f[2]) && fixtures.add(f[2])
					&& !stopped.contains(f[0]) && counts.merge(f[0], 1, Integer::sum) <= CONTRAST_ATTEMPTS, "fresh bounded contrast");
				final int mask = Integer.parseInt(f[5]);
				final boolean matched = f[4].equals("MATCHED");
				require(matched ? mask > 0 && mask <= 3 : mask == 0, "native branch mask");
				if (matched && AcademyContinuousStatusProgram072.witnessesMatch(f[0], prior.pairs().get(f[0]).observed(), mask))
				{
					qualified.add(f[0]);
					stopped.add(f[0]);
				}
				else if (!matched) { stopped.add(f[0]); }
				actual++;
			}
		}
		require(actual == jobs, "all attempted native contrast jobs");
		return qualified;
	}

	private static String parentSchema(String schema)
	{
		return switch (schema)
		{
			case AUTONOMOUS_CONTRAST_SCHEMA -> AUTONOMOUS_SCHEMA;
			case AUTONOMOUS_SCHEMA -> CONTRAST_SCHEMA;
			case CONTRAST_SCHEMA -> CONTINUOUS_SCHEMA;
			case CONTINUOUS_SCHEMA -> AREA_SCHEMA;
			case AREA_SCHEMA -> POOL_SCHEMA;
			case POOL_SCHEMA -> STATUS_SCHEMA;
			case STATUS_SCHEMA -> SETTLEMENT_SCHEMA;
			case SETTLEMENT_SCHEMA -> SCHEMA;
			default -> "";
		};
	}

	private static boolean depletionFamily(String family)
	{
		return family.endsWith(":MAY_DEPLETE") || family.endsWith(":ALWAYS_DEPLETES");
	}

	private static void writeMember(java.io.BufferedWriter rows, Candidate candidate, String family, String forecast, String representative,
		boolean defer, String reason) throws IOException
	{
		row(rows, candidate.id(), candidate.objective().fixturePin(), candidate.rank().getId() + ":" + candidate.rank().getLevel(),
			candidate.payload(), family, forecast, representative, defer ? "WAIT_FOR_SHARED_CAST_DISCOVERY" : "KEEP_ORIGINAL",
			RESIDUAL, reason, "NONE");
	}

	private static boolean candidate(Objective objective, boolean settlement, boolean status)
	{
		return AcademyActiveStat072.ownerCast(objective) && (objective.domain() == 'o' || objective.domain() == 'p')
			&& (settlement || objective.leftSize() == 1) && (status || objective.rightSize() == 1) && objective.distance() > 0;
	}

	private static boolean autonomousCandidate(Objective objective)
	{
		return objective.domain() == 'o' && objective.leftSize() == 1 && objective.rightSize() == 1 && objective.blindFixturePin().isEmpty();
	}

	private static boolean autonomousFixture(Recipe recipe, Set<Integer> ordinaryNpcs)
	{
		if (recipe.npcCount() != 1 || recipe.setup() == null || recipe.setup().npcs().size() != 1) { return false; }
		final var npc = recipe.setup().npcs().getFirst();
		final var template = NpcData.getInstance().getTemplate(npc.id());
		return ordinaryNpcs.contains(npc.id()) && template != null && template.isAggressive()
			&& AcademyActors.stockContactFixture(recipe, true, true);
	}

	private static boolean statusFixture(Objective objective, Recipe recipe, Set<Integer> ordinaryNpcs)
	{
		final var setup = recipe.setup();
		if (setup == null || recipe.holdout() || !objective.matchesFixture(recipe)
			|| !setup.equals(new AcademyScenarioSpec(setup.left(), setup.right(), setup.npcs())) || recipe.npcCount() > 1
			|| setup.left().getFirst().beastShots() != null)
		{ return false; }
		return objective.leftSize() > 1 ? AcademyActors.stockContactFixture(recipe, true)
			: recipe.npcCount() == 0 || ordinaryNpcs.contains(setup.npcs().getFirst().id());
	}

	private static boolean areaFixture(Objective objective, Recipe recipe, Set<Integer> ordinaryNpcs)
	{
		final var setup = recipe.setup();
		if (setup == null || recipe.holdout() || !objective.matchesFixture(recipe)
			|| !setup.equals(new AcademyScenarioSpec(setup.left(), setup.right(), setup.npcs()))
			|| java.util.stream.Stream.concat(setup.left().stream(), setup.right().stream()).anyMatch(seat -> seat.beastShots() != null))
		{ return false; }
		if (java.util.stream.IntStream.concat(java.util.Arrays.stream(recipe.leftClasses()), java.util.Arrays.stream(recipe.rightClasses()))
			.mapToObj(org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass::getPlayerClass)
			.anyMatch(profession -> profession == null || profession.isSummoner()))
		{ return false; }
		return setup.npcs().stream().allMatch(npc ->
		{
			final var template = NpcData.getInstance().getTemplate(npc.id());
			return ordinaryNpcs.contains(npc.id()) && npc.equals(new AcademyScenarioSpec.Npc(npc.id(), npc.level()))
				&& template != null && !template.isAggressive() && template.getLevel() == npc.level();
		});
	}

	private static Forecast projectArea(Candidate member, AcademyActors scene) throws Exception
	{
		final var area = AcademyAreaImpact072.capture(scene, member.rank(), member.payload() == Payload.PHYSICAL_DAMAGE, member.recipe().durationSeconds());
		if (area == null) { return null; }
		final String family = member.payload() + ":" + member.objective().domain() + ":" + (member.preparation() == null ? "OWNED" : "PREPARED")
			+ "_RANK:" + member.rank().getTargetType() + ":" + (area.recipients() == 1 ? "ONE" : "MULTIPLE")
			+ ":" + (member.rank().getEffects(EffectScope.GENERAL).size() == 1 ? "DIRECT" : "WITH_DEBUFF")
			+ (area.depletion() ? ":MAY_DEPLETE" : ":SURVIVES");
		return new Forecast(family, Set.of(), area.recipients(), area.requested(), false, new BitSet(), area.pin(), null, null, Map.of(), area, null);
	}

	private static Forecast projectStatus(Candidate member, List<Player> team, AcademyOrdinaryGeometry.MeleeContact frame) throws Exception
	{
		final var projected = AcademyStatusCastProgram072.capture(team, frame, member.rank(), member.recipe().durationSeconds());
		if (projected == null) { return null; }
		final String family = "BUFF:" + member.objective().domain() + ":" + (member.preparation() == null ? "OWNED" : "PREPARED")
			+ "_RANK:" + (team.size() == 1 ? "SOLO" : "PARTY") + ":" + member.rank().getTargetType() + ":" + projected.footprint().route();
		return new Forecast(family, projected.affected(), projected.footprint().size(),
			projected.requested().stream().mapToInt(Integer::intValue).max().orElseThrow(), false, new BitSet(), projected.pin(), projected, null,
			Map.of(), null, null);
	}

	private static Forecast projectDetachedContinuous(Candidate member, AcademyOrdinaryGeometry.MeleeContact frame, List<Player> left,
		List<Player> right, Map<Integer, Monster> targets) throws Exception
	{
		final List<? extends Creature> enemies;
		if (right.isEmpty())
		{
			final int npc = member.recipe().setup().npcs().getFirst().id();
			enemies = List.of(targets.computeIfAbsent(npc, id -> new Monster(NpcData.getInstance().getTemplate(id))));
		}
		else { enemies = right; }
		for (int seat = 0; seat < frame.positions().size(); seat++)
		{
			final var actor = seat < left.size() ? left.get(seat) : enemies.get(seat - left.size());
			final var point = frame.positions().get(seat);
			actor.setXYZ(point);
			actor.setHeading(point.getHeading());
		}
		return projectContinuous(member, left, enemies);
	}

	private static Forecast projectContinuous(Candidate member, List<Player> left, List<? extends Creature> enemies) throws Exception
	{
		if (!rankInputAvailable(member, left.getFirst())) { return null; }
		final var projected = AcademyContinuousStatusProgram072.capture(left, enemies, member.rank(), member.objective().domain(),
			member.preparation() != null, member.recipe().durationSeconds());
		return projected == null ? null : new Forecast(projected.family(), Set.of(), 0, projected.requestedMaximum(), false,
			new BitSet(), projected.pin(), null, null, Map.of(), null, projected);
	}

	private static boolean fixture(Objective objective, Recipe recipe, Set<Integer> ordinaryNpcs, boolean settlement)
	{
		final var setup = recipe.setup();
		if (setup == null || recipe.holdout() || !objective.matchesFixture(recipe)
			|| !setup.equals(new AcademyScenarioSpec(setup.left(), setup.right(), setup.npcs()))
			|| !recipe.loadout().equals("ordinary")) { return false; }
		if (settlement && (objective.domain() == 'p' || objective.leftSize() > 1))
		{ return AcademyActors.stockContactFixture(recipe, true); }
		final var owner = setup.left().getFirst();
		if (owner.beastShots() != null || !owner.loadout().equals("ordinary")) { return false; }
		if (setup.npcs().isEmpty()) { return true; }
		final var npc = setup.npcs().getFirst();
		return ordinaryNpcs.contains(npc.id()) && npc.equals(new AcademyScenarioSpec.Npc(npc.id(), npc.level()))
			&& NpcData.getInstance().getTemplate(npc.id()).getLevel() == npc.level();
	}

	private static boolean quietPoolFixture(Recipe recipe)
	{
		if (recipe.setup() == null || recipe.setup().npcs().size() != 1) { return false; }
		final var npc = recipe.setup().npcs().getFirst();
		final var template = NpcData.getInstance().getTemplate(npc.id());
		return npc.hpPermille() == 1000 && template != null && !template.isAggressive();
	}

	private static Payload payload(Skill rank, Objective objective, boolean settlement, boolean pool, boolean area)
	{
		if (!AcademyCastTiming072.stockDefinition(rank) || rank.isTransformation() || rank.isSuicideAttack()
			|| rank.getItemConsumeId() != 0 || rank.getItemConsumeCount() != 0 || rank.getChargeConsumeCount() != 0
			|| rank.getMaxSoulConsumeCount() != 0 || rank.getFlyRadius() > 0 || rank.getFlyType() != null) { return null; }
		if (area)
		{
			if ((rank.getTargetType() != TargetType.AREA && rank.getTargetType() != TargetType.AURA)
				|| AcademyScenario066.target(rank) != AcademyScenario066.Target.ENEMY) { return null; }
			if (AcademyPhysicalDamageLaw.supports(rank)) { return Payload.PHYSICAL_DAMAGE; }
			return AcademyMagicDamageLaw.supportsFirstImpact(rank) ? Payload.MAGICAL_DAMAGE : null;
		}
		if (rank.getTargetType() == TargetType.SELF)
		{ return !settlement && numericBuff(rank) ? Payload.BUFF : null; }
		if (rank.getTargetType() != TargetType.ONE || !rank.hasEffects(EffectScope.GENERAL)
			|| !settlement && (objective.domain() != 'o' || rank.getEffects(EffectScope.GENERAL).size() != 1)
			|| settlement && !pool && objective.domain() == 'o' && objective.leftSize() == 1 && rank.getEffects(EffectScope.GENERAL).size() == 1)
		{ return null; }
		if (AcademyPhysicalDamageLaw.supports(rank)) { return Payload.PHYSICAL_DAMAGE; }
		return (pool ? AcademyMagicDamageLaw.supportsFirstImpact(rank) : AcademyMagicDamageLaw.supports(rank)) ? Payload.MAGICAL_DAMAGE : null;
	}

	/** Inspect the pinned effect's stat program, without attaching an active effect or casting. */
	static boolean numericBuff(Skill rank)
	{
		if (!AcademyCastTiming072.stockDefinition(rank) || rank.isTransformation()
			|| !rank.isContinuous() || rank.isSelfContinuous() || rank.isAbnormalInstant() || rank.isDebuff()
			|| rank.hasNegativeEffect() || rank.getAbnormalType().isNone()
			|| rank.getStatFunctionTemplates() != null && !rank.getStatFunctionTemplates().isEmpty()
			|| !rank.hasEffects(EffectScope.GENERAL) || rank.getEffects(EffectScope.GENERAL).size() != 1) { return false; }
		for (EffectScope scope : EffectScope.values())
		{
			if (scope != EffectScope.GENERAL && rank.hasEffects(scope)) { return false; }
		}
		final var effect = rank.getEffects(EffectScope.GENERAL).getFirst();
		return effect.getClass().getName().equals("handlers.skill.effects.Buff") && !effect.hasAttachCondition()
			&& effect.getTicks() == 0 && effect.getEffectFlags() == EffectFlag.NONE.getMask()
			&& effect.getFuncTemplates() != null && !effect.getFuncTemplates().isEmpty()
			&& effect.getFuncTemplates().stream().allMatch(f -> f.getAttachCondition() == null && f.getApplyCondition() == null
				&& Double.isFinite(f.getValue()) && switch (f.getFunctionName())
				{
					case "FuncAdd", "FuncSub", "FuncMul", "FuncSet" -> true;
					case "FuncDiv" -> f.getValue() != 0;
					default -> false;
				});
	}

	private static Forecast project(Candidate member, List<Player> left, List<Player> right, Map<Integer, Monster> targets,
		Map<String, AcademyOrdinaryGeometry.MeleeContact> geometry, Map<String, String> refused, boolean settlement, boolean pool) throws Exception
	{
		final var owner = left.getFirst();
		final var defender = right.isEmpty() ? null : right.getFirst();
		final var skill = member.rank();
		if (!rankInputAvailable(member, owner))
		{
			refused.put(member.id(), "EXACT_CAST_RANK_UNPROVEN");
			return null;
		}
		final var weapon = owner.getActiveWeaponItem();
		final var events = EventDispatcher.getInstance();
		if (owner.hasSummon() || owner.getPlayerClass().isSummoner() || owner.isTransformed()
			|| weapon != null && weapon.hasTriggeredSkills()
			|| owner.getTriggerSkills().values().stream().anyMatch(trigger -> trigger.getSkillType() == OptionSkillType.MAGIC)
			|| events.hasListener(EventType.ON_CREATURE_SKILL_USE, owner) || events.hasListener(EventType.ON_CREATURE_DAMAGE_RECEIVED, owner))
		{
			refused.put(member.id(), "CAST_SETUP_OR_REACTION");
			return null;
		}
		final var recipe = member.recipe();
		final int distance = member.objective().distance();
		final var frame = geometry.computeIfAbsent(AcademyOrdinaryGeometry.key(recipe, distance), unused -> settlement
			? AcademyOrdinaryGeometry.leadContact(recipe, distance) : AcademyOrdinaryGeometry.meleeContact(recipe, distance));
		if (frame == null)
		{
			refused.put(member.id(), "ORIGINAL_GEOMETRY_UNAVAILABLE");
			return null;
		}
		owner.setXYZ(frame.owner());
		if (pool)
		{
			for (int i = 0; i < left.size(); i++) { place(left.get(i), frame.positions().get(i)); }
			for (int i = 0; i < right.size(); i++) { place(right.get(i), frame.positions().get(left.size() + i)); }
		}
		final Creature target;
		if (member.payload() == Payload.BUFF) { target = null; }
		else
		{
			target = defender != null ? defender : targets.computeIfAbsent(recipe.setup().npcs().getFirst().id(),
				id -> new Monster(NpcData.getInstance().getTemplate(id)));
			target.setXYZ(frame.target());
			target.setHeading(frame.target().getHeading());
			owner.setHeading(owner.calculateHeadingTo(target));
			if (target.isInvul() || target.isInsidePeaceZone(owner) || !target.isTargetable() || skill.getCastRange() <= 0
				|| owner.calculateDistance3D(target) > skill.getCastRange() || !GeoEngine.getInstance().canSeeTarget(owner, target)
				|| events.hasListener(EventType.ON_CREATURE_DAMAGE_DEALT, owner)
				|| events.hasListener(EventType.ON_CREATURE_DAMAGE_RECEIVED, target)
				|| (target instanceof Player player ? player.getSkills().values().stream() : target.getTemplate().getSkills().values().stream())
					.filter(Skill::isPassive).flatMap(s -> AcademyMechanics.bindings(s).stream())
					.anyMatch(binding -> switch (binding.mechanism())
					{
						case REFLECT, TRANSFER_DAMAGE, PROC -> true;
						default -> false;
					}))
			{
				refused.put(member.id(), "CAST_IMPACT_ADMISSION_OR_REDIRECTION");
				return null;
			}
		}
		final var forecast = new TreeMap<String, String>();
		final var stats = new HashSet<Stat>();
		final var offered = new BitSet();
		final var scheduledLoss = new TreeMap<Integer, BitSet>();
		final ImpactPools pools;
		if (pool)
		{
			final int hp = target.getMaxHp();
			final int cp = target instanceof Player player ? player.getMaxCp() : 0;
			if (hp <= 0 || cp < 0 || (long) hp + cp >= Integer.MAX_VALUE) { refused.put(member.id(), "INVALID_DIRECT_POOLS"); return null; }
			pools = new ImpactPools(hp, cp, Math.max(recipe.npcCount(), recipe.rightClasses().length));
		}
		else { pools = null; }
		int maximumDamage = 0, maximumRequested = 0;
		boolean zeroDamage = false;
		for (boolean night : List.of(false, true))
		{
			final var pair = ConditionGameTime.withStockCaptureNight(night,
				() -> projectPhase(member, owner, target, forecast, stats, offered, night, settlement, pools, scheduledLoss));
			if (pair == null)
			{
				refused.put(member.id(), "STOCK_CONDITION_OR_MODEL_UNAVAILABLE");
				return null;
			}
			maximumDamage = Math.max(maximumDamage, pair.damage());
			maximumRequested = Math.max(maximumRequested, pair.requested());
			zeroDamage |= pair.zeroDamage();
		}
		if (maximumRequested >= TimeUnit.SECONDS.toMillis(recipe.durationSeconds())
			|| target != null && (maximumDamage == 0 || !pool && maximumDamage >= target.getMaxHp() + (target instanceof Player p ? p.getMaxCp() : 0)))
		{
			refused.put(member.id(), "OUTSIDE_FIXED_FIRST_PAYLOAD");
			return null;
		}
		final String route = member.preparation() == null ? "OWNED_RANK" : "PREPARED_RANK";
		final String family = member.payload() + ":" + member.objective().domain() + ":" + route
			+ (settlement ? ":" + (member.objective().leftSize() == 1 ? "SOLO" : "PARTY")
				+ ":" + (skill.getEffects(EffectScope.GENERAL).size() == 1 ? "DIRECT" : "WITH_DEBUFF") : "")
			+ (target == null ? "" : zeroDamage ? ":ZERO_ALLOWED" : ":POSITIVE_DAMAGE")
			+ (pools == null ? "" : maximumDamage < pools.capacity() ? ":SURVIVES"
				: offered.nextSetBit(0) >= pools.capacity() ? ":ALWAYS_DEPLETES" : ":MAY_DEPLETE");
		return new Forecast(family, Set.copyOf(stats), maximumDamage, maximumRequested, zeroDamage, offered,
			PhantomCombatScenarioGenerator.digest((pool ? POOL_SCHEMA : settlement ? SETTLEMENT_SCHEMA : SCHEMA) + "\n" + family + "\n" + forecast),
			null, pools, Map.copyOf(scheduledLoss), null, null);
	}

	private static void place(Player actor, org.l2jmobius.gameserver.model.Location location)
	{
		actor.setXYZ(location);
		actor.setHeading(location.getHeading());
	}

	private record PhaseForecast(int damage, int requested, boolean zeroDamage) { }

	private static PhaseForecast projectPhase(Candidate member, Player owner, Creature target, Map<String, String> values,
		Set<Stat> stats, BitSet offered, boolean night, boolean settlement, ImpactPools pools, Map<Integer, BitSet> scheduledLoss) throws IOException
	{
		final var skill = member.rank();
		final var recipient = target == null ? owner : target;
		if (pools != null && (target.getMaxHp() != pools.hp() || (target.isPlayer() ? target.getMaxCp() : 0) != pools.cp()))
		{ return null; }
		if (settlement && (target.isChampion() || target.calcStat(Stat.VENGEANCE_SKILL_MAGIC_DAMAGE, 0, target, skill) != 0
			|| target.calcStat(Stat.VENGEANCE_SKILL_PHYSICAL_DAMAGE, 0, target, skill) != 0
			|| target.calcStat(Stat.MANA_SHIELD_PERCENT, 0, null, null) != 0
			|| target instanceof Player p && (p.hasSummon() || p.isInDuel() || pools != null && p.getTransferingDamageTo() != null)))
		{ return null; }
		if (!owner.checkDoCastConditions(skill) || !skill.checkCondition(owner, recipient, false, false)
			|| !skill.checkCondition(owner, recipient, true, false)) { return null; }
		final var picked = skill.getTargetList(owner, false, recipient);
		if (picked.size() != 1 || !picked.contains(recipient)) { return null; }
		final var before = SHOTS.stream().map(owner::isChargedShot).toList();
		int damage = 0, time = 0;
		boolean zeroDamage = false;
		final var shotStates = new ArrayList<ShotType>();
		// This is only a prediction over possible launch charges. Charging, debit and admission still belong to native work.
		shotStates.add(null);
		if (owner.getActiveWeaponItem() != null && (!owner.getAutoSoulShot().isEmpty() || before.contains(true)))
		{
			if (skill.isPhysical()) { shotStates.add(ShotType.SOULSHOTS); }
			if (skill.useSpiritShot()) { shotStates.addAll(List.of(ShotType.SPIRITSHOTS, ShotType.BLESSED_SPIRITSHOTS)); }
		}
		try
		{
			for (var charge : shotStates)
			{
				for (var shot : SHOTS) { owner.setChargedShot(shot, shot == charge); }
				final var clock = AcademyCastTiming072.forecastProjectedRank(owner, skill);
				if (clock.isEmpty()) { return null; }
				time = Math.max(time, clock.get().requestedMillis());
				final BitSet conditional = pools == null ? null : scheduledLoss.computeIfAbsent(clock.get().requestedMillis(), unused -> new BitSet());
				final String state = (night ? "night:" : "day:") + charge;
				if (member.payload() == Payload.BUFF)
				{
					final var program = projectBuffProgram(owner, skill, stats);
					if (program.isEmpty()) { return null; }
					values.put(state, clock.get() + ":" + program);
				}
				else if (member.payload() == Payload.PHYSICAL_DAMAGE)
				{
					final var payload = AcademyPhysicalDamageLaw.forecast(owner, target, skill);
					if (payload.isEmpty()) { return null; }
					damage = Math.max(damage, payload.get().maximum());
					zeroDamage |= payload.get().minimum() == 0;
					if (settlement) { addImpactSupport(offered, payload.get().mass().keySet(), pools, conditional); }
					values.put(state, clock.get() + ":" + payload.get());
				}
				else
				{
					final var payload = pools == null ? AcademyMagicDamageLaw.forecast(owner, target, skill)
						: AcademyMagicDamageLaw.firstImpact(owner, target, skill);
					if (payload.isEmpty()) { return null; }
					damage = Math.max(damage, payload.get().maximum());
					zeroDamage |= payload.get().minimum() == 0;
					if (settlement) { addImpactSupport(offered, payload.get().mass().keySet(), pools, conditional); }
					values.put(state, clock.get() + ":" + payload.get());
				}
			}
		}
		finally
		{
			for (int i = 0; i < SHOTS.size(); i++) { owner.setChargedShot(SHOTS.get(i), before.get(i)); }
		}
		if (settlement)
		{
			final double cp = target instanceof Player player ? player.getMaxCp() : 0;
			final var after = AcademyMechanisticModel.damagePools(target.getMaxHp(), cp, damage, target.isPlayer());
			if (after.isEmpty()) { return null; }
			values.put(night ? "night:pools" : "day:pools", target.getMaxHp() + ":" + cp + ":" + after.get());
		}
		return new PhaseForecast(damage, time, zeroDamage);
	}

	private static void addImpactSupport(BitSet support, Set<Integer> offered, ImpactPools pools, BitSet conditional)
	{
		if (pools == null) { offered.forEach(support::set); return; }
		for (int amount : offered)
		{
			final var impact = pools.after(amount);
			final int loss = (int) (pools.capacity() - impact.remainingHp() - impact.remainingCp());
			support.set(loss);
			conditional.set(loss);
		}
	}

	private static String projectBuffProgram(Player owner, Skill skill, Set<Stat> stats) throws IOException
	{
		if (!AcademyEffectTrace.privateOwner(owner) || owner.isSpawned() || owner.getEffectList().inspectAbnormalSlot(skill) != AbnormalSlot.FREE)
		{ return ""; }
		final var effect = skill.getEffects(EffectScope.GENERAL).getFirst();
		final var functions = effect.getStatFuncs(owner, owner, skill);
		if (functions.size() != effect.getFuncTemplates().size()) { return ""; }
		final var parameters = functions.stream().map(function -> function.getStat()).collect(Collectors.toCollection(java.util.TreeSet::new));
		final var before = programSnapshot(owner, parameters);
		final var after = readBuffOverlay(owner, functions, () -> programSnapshot(owner, parameters)).orElse("");
		if (after.isEmpty() || before.equals(after)) { return ""; }
		stats.addAll(parameters);
		return before + "->" + after;
	}

	static <T> Optional<T> readBuffOverlay(Player owner, List<AbstractFunction> functions, Supplier<T> read) throws IOException
	{
		return readBuffOverlays(owner, List.of(new BuffOverlay(owner, functions)), read);
	}

	record BuffOverlay(Player owner, List<AbstractFunction> functions) { }
	private record BuffSnapshot(BuffOverlay overlay, Set<Stat> stats, String before) { }

	static <T> Optional<T> readBuffOverlays(Player source, List<BuffOverlay> overlays, Supplier<T> read) throws IOException
	{
		if (!AcademyEffectTrace.privateOwner(source) || source.isSpawned() || overlays.isEmpty()) { return Optional.empty(); }
		final var recipients = new HashSet<Player>();
		final var snapshots = new ArrayList<BuffSnapshot>(overlays.size());
		for (var overlay : overlays)
		{
			final var owner = overlay.owner();
			if (!AcademyEffectTrace.privateOwner(owner) || owner.isSpawned() || overlay.functions().isEmpty()
				|| !recipients.add(owner)) { return Optional.empty(); }
			final var affected = overlay.functions().stream().map(AbstractFunction::getStat)
				.collect(Collectors.toCollection(java.util.TreeSet::new));
			snapshots.add(new BuffSnapshot(overlay, affected, programSnapshot(owner, affected)));
		}
		final var value = new ArrayList<T>(1);
		PlayerNativeWork.run(source, recipients, "ACADEMY_CAST_PAYLOAD_PROJECTION", () ->
		{
			try
			{
				for (var overlay : overlays) { overlay.functions().forEach(overlay.owner()::addStatFunc); }
				value.add(read.get());
			}
			finally
			{
				for (var overlay : overlays) { overlay.functions().forEach(overlay.owner()::removeStatFunc); }
			}
		});
		for (var snapshot : snapshots)
		{
			require(snapshot.before().equals(programSnapshot(snapshot.overlay().owner(), snapshot.stats())),
				"restore private buff program calculators");
		}
		return value.isEmpty() ? Optional.empty() : Optional.ofNullable(value.getFirst());
	}

	private static String programSnapshot(Player owner, Set<Stat> stats)
	{
		return stats.stream().map(stat -> stat.name() + ":" + Double.toHexString(owner.calcStat(stat, 0, null, null))
			+ ":" + Double.toHexString(owner.calcStat(stat, 1, null, null))).collect(Collectors.joining(","));
	}

	private static boolean rankInputAvailable(Candidate member, Player owner) throws IOException
	{
		final var skill = member.rank();
		final var entry = member.preparation();
		if (entry == null) { return owner.getKnownSkill(skill.getId()) == skill; }
		final var ranks = AcademyEnchantWork072.initialRanks(member.objective(), member.recipe(), entry.inputs());
		if (ranks.size() != 1 || ranks.getFirst().seat() != 0 || ranks.getFirst().skill() != skill || entry.laws().size() != 1)
		{ return false; }
		// The detached evaluator observes the original book. Only the native witness materializes
		// a reachable active rank, after checking the same law in its admitted private instance.
		return skill.matchesScalarWeaponConditions(owner.getActiveWeaponItem())
			&& entry.laws().getFirst().equals(AcademyEnchantWork072.availableLawPin(AcademyPreparedEnchant072.forecast(owner, skill)));
	}

	private static Probe observe(String index, Projected item, boolean settlement, boolean autonomous) throws Exception
	{
		final var member = item.candidate();
		final var forecast = item.forecast();
		final var original = member.recipe();
		final String schema = autonomous ? AUTONOMOUS_SCHEMA
			: forecast.continuous() != null ? CONTINUOUS_SCHEMA : forecast.area() != null ? AREA_SCHEMA : forecast.pools() != null ? POOL_SCHEMA
			: forecast.status() != null ? STATUS_SCHEMA : settlement ? SETTLEMENT_SCHEMA : SCHEMA;
		final long seed = Long.parseUnsignedLong(PhantomCombatScenarioGenerator.digest(schema + "\n" + index + "\n" + member.id())
			.substring(0, 16), 16);
		final var recipe = Job.schedule(original, seed, original.durationSeconds(), false, false);
		final var entry = member.preparation();
		final Result nativeResult;
		if (autonomous)
		{
			try { nativeResult = observeAutonomous(member, recipe); }
			catch (AcademyActors.Unsupported refusal)
			{
				if (refusal.getSuppressed().length != 0) { throw refusal; }
				return new Probe(refusal.getMessage().split(":", 2)[0], 0);
			}
		}
		else if (entry == null)
		{ nativeResult = AcademyScenario066.runBootstrapped(recipe, member.objective(), 0, AcademyKnowledge.empty(), () -> false); }
		else
		{
			final var prepared = AcademyScenario066.observeWithSealedRanks(recipe, member.objective(),
				AcademyEnchantWork072.initialRanks(member.objective(), recipe, entry.inputs()), entry.laws());
			if (prepared.initializedRanks() != 1) { return new Probe(prepared.outcome(), 0); }
			nativeResult = prepared.nativeResult();
		}
		if (!nativeResult.outcome().equals("MEASURED") || nativeResult.opening() == null
			|| nativeResult.opening().skillId() != member.rank().getId() || !matchesSchedule(nativeResult, forecast))
		{ return new Probe(nativeResult.outcome().equals("MEASURED") ? "NATIVE_CAST_CLOCK_OR_SOURCE_CHANGED" : nativeResult.outcome(), 0); }
		if (forecast.continuous() != null)
		{
			final int evidence = AcademyContinuousStatusProgram072.compare(nativeResult, forecast.continuous(), member.rank(), nativeDelay(nativeResult));
			return new Probe(evidence == 0 ? "NATIVE_CONTINUOUS_GATE_OR_ATTACHMENT_CHANGED" : "MATCHED", evidence);
		}
		if (forecast.status() != null)
		{
			final String finding = AcademyStatusCastProgram072.compare(forecast.status(), nativeResult);
			return new Probe(finding, finding.equals("MATCHED") ? forecast.status().footprint().size() : 0);
		}
		if (forecast.area() != null)
		{
			final int evidence = AcademyAreaImpact072.compare(nativeResult, forecast.area(), member.rank(),
				member.payload() == Payload.PHYSICAL_DAMAGE, nativeDelay(nativeResult));
			return new Probe(evidence == 0 ? "NATIVE_AREA_ROSTER_OR_DEBIT_CHANGED" : "MATCHED", evidence);
		}
		final var components = AcademyAdaptivePlanner.componentValues(member.objective(), nativeResult);
		if (settlement)
		{
			final String handler = member.payload() == Payload.PHYSICAL_DAMAGE ? "PhysicalDamage" : "MagicalDamage";
			final String prefix = "0:GENERAL:" + handler + ":";
			double hp = 0, cp = 0;
			boolean evaded = false;
			for (var component : components.entrySet())
			{
				final String suffix = component.getKey().split("!", 2)[1];
				if (suffix.equals(prefix + "INSTANT:HP:TARGET")) { hp -= component.getValue(); }
				if (suffix.equals(prefix + "INSTANT:CP:TARGET")) { cp -= component.getValue(); }
				if (suffix.equals(prefix + "TRIAL:INSTANT_RESIST:TARGET") && component.getValue() == 1) { evaded = true; }
			}
			final double loss = hp + cp;
			final int damage = (int) Math.round(loss);
			final var allowed = forecast.pools() == null ? forecast.offeredDamage() : forecast.scheduledLoss().get(nativeDelay(nativeResult));
			if (hp < 0 || cp < 0 || member.objective().domain() != 'p' && cp != 0 || Math.abs(loss - damage) > 1e-6
				|| !allowed.get(damage))
			{ return new Probe("NATIVE_FIRST_POOL_LOSS_OUTSIDE_STOCK_OFFER", 0); }
			if (damage == 0 && !evaded) { return new Probe("NATIVE_PRIMARY_PAYLOAD_MISSING", 0); }
			if (forecast.pools() != null)
			{
				final var pools = forecast.pools();
				final var after = pools.after(damage);
				final boolean depleted = after.remainingHp() == 0;
				if (pools.hp() - after.remainingHp() != hp || pools.cp() - after.remainingCp() != cp
					|| nativeResult.rightSurvivors() != pools.enemies() - (depleted ? 1 : 0))
				{ return new Probe("NATIVE_POOL_ORDER_OR_DEPLETION_CHANGED", 0); }
				return new Probe("MATCHED", depleted ? 2 : 1);
			}
			return new Probe("MATCHED", 1);
		}
		int observed = 0;
		for (var component : components.entrySet())
		{
			final String suffix = component.getKey().split("!", 2)[1];
			if (member.payload() == Payload.BUFF && suffix.equals("0:GENERAL:Buff:ATTACH:STATUS:OWNER") && component.getValue() == 1)
			{
				// Older engines do not emit STAT for every calculator stat. The observed native
				// attachment confirms this input path while its numeric program comes from stock.
				observed++;
			}
			else if (member.payload() == Payload.BUFF && suffix.startsWith("0:GENERAL:Buff:STAT:"))
			{
				final boolean expected = forecast.stats().stream().anyMatch(stat -> suffix.equals("0:GENERAL:Buff:STAT:" + stat + ":OWNER"));
				if (!expected || !Double.isFinite(component.getValue()) || component.getValue() == 0)
				{ return new Probe("NATIVE_BUFF_PAYLOAD_CHANGED", observed); }
			}
			else if (member.payload() != Payload.BUFF && suffix.equals("0:GENERAL:"
				+ (member.payload() == Payload.PHYSICAL_DAMAGE ? "PhysicalDamage" : "MagicalDamage") + ":INSTANT:HP:TARGET"))
			{
				if (component.getValue() >= 0 || -component.getValue() > forecast.damageMaximum())
				{ return new Probe("NATIVE_DAMAGE_OUTSIDE_STOCK_OFFER", observed); }
				observed++;
			}
			else if (member.payload() != Payload.BUFF && forecast.zeroDamage() && component.getValue() == 1
				&& suffix.equals("0:GENERAL:" + (member.payload() == Payload.PHYSICAL_DAMAGE ? "PhysicalDamage" : "MagicalDamage")
					+ ":TRIAL:INSTANT_RESIST:TARGET"))
			{
				observed++;
			}
		}
		return new Probe(observed == 0 ? "NATIVE_PRIMARY_PAYLOAD_MISSING" : "MATCHED", observed);
	}

	/** Observe the real primitive while keeping NPC movement and other actions in the admission residual. */
	private static Result observeAutonomous(Candidate member, Recipe recipe) throws Exception
	{
		final var objective = member.objective();
		final var frame = AcademyOrdinaryGeometry.leadContact(recipe, objective.distance());
		if (frame == null) { throw new AcademyActors.Unsupported("AUTONOMOUS_FORMATION_UNAVAILABLE"); }
		try (var scene = AcademyActors.open(recipe, 0, objective.distance(), objective.weaponFamily(), objective.encounter(),
			true, member.rank(), false, null))
		{
			final var owner = scene.left().getFirst();
			final var target = scene.monsters().getFirst();
			final var preparation = member.preparation();
			if (preparation != null)
			{
				final var initial = AcademyEnchantWork072.initialRanks(objective, recipe, preparation.inputs());
				if (!initial.equals(List.of(new AcademyScenario066.InitialRank(0, member.rank()))) || preparation.laws().size() != 1
					|| !rankInputAvailable(member, owner))
				{ throw new AcademyActors.Unsupported("AUTONOMOUS_EXACT_RANK_UNAVAILABLE"); }
				final var prepared = AcademyPreparedEnchant072.condition(owner, member.rank());
				if (!preparation.laws().getFirst().equals(AcademyEnchantWork072.availableLawPin(prepared)))
				{ throw new AcademyActors.Unsupported("AUTONOMOUS_EXACT_RANK_CHANGED"); }
			}
			if (AcademyTactics.trainingSkill(owner, member.rank().getId()) != member.rank() || !target.isAggressive()
				|| target.getCurrentHp() < target.getMaxHp() || target.isMoving() || target.isAttackingOrCastingNow()
				|| !positionMatches(owner, frame.owner()) || !positionMatches(target, frame.target()))
			{ throw new AcademyActors.Unsupported("AUTONOMOUS_OPENING_STATE_CHANGED"); }
			final var result = AcademyScenario066.measure(scene, recipe, member.rank(), AcademyScenario066.target(member.rank()),
				AcademyKnowledge.empty(), () -> false);
			if (!positionMatches(owner, frame.owner()) || !positionMatches(target, frame.target()))
			{ throw new AcademyActors.Unsupported("AUTONOMOUS_POSITION_CHANGED"); }
			return result;
		}
	}

	private static boolean positionMatches(Creature actor, Location position)
	{
		return actor.getX() == position.getX() && actor.getY() == position.getY() && actor.getZ() == position.getZ();
	}

	private static boolean matchesSchedule(Result result, Forecast forecast)
	{
		final var metrics = result.metrics();
		if (forecast.area() != null || forecast.continuous() != null)
		{ return nativeDelay(result) >= 0 && nativeDelay(result) <= forecast.requestedMaximum(); }
		if (forecast.pools() == null)
		{
			return AcademyCastTiming072.matchesRequestedDelay(metrics)
				&& metrics.get(AcademyCastTiming072.PROGRAMMED) <= forecast.requestedMaximum();
		}
		return forecast.scheduledLoss().containsKey(nativeDelay(result));
	}

	private static int nativeDelay(Result result)
	{
		// Shot charge may change between the pre-cast projection in the native log and actual admission.
		final var metrics = result.metrics();
		final double launch = metrics.getOrDefault(AcademyCastTiming072.LAUNCH, -1d);
		final double impact = metrics.getOrDefault(AcademyCastTiming072.IMPACT, -1d);
		return launch >= 0 && impact >= 0 && launch == Math.rint(launch) && impact == Math.rint(impact)
			&& launch + impact <= Integer.MAX_VALUE ? (int) (launch + impact) : -1;
	}

	static Work read(Path path, String pin, String index, String environment, String frontier, String conditioned, String basic,
		String trainer) throws IOException
	{
		final String schema;
		try (var summary = reader(AcademyCampaign.plain(path.resolve("summary.tsv"))))
		{ schema = summary.readLine(); }
		require(schema != null && List.of(SCHEMA, SETTLEMENT_SCHEMA, STATUS_SCHEMA, POOL_SCHEMA, AREA_SCHEMA, CONTINUOUS_SCHEMA, CONTRAST_SCHEMA,
			AUTONOMOUS_SCHEMA, AUTONOMOUS_CONTRAST_SCHEMA).contains(schema),
			"cast discovery schema");
		return readVersion(path, pin, index, environment, frontier, conditioned, basic, trainer, schema);
	}

	private static Work readVersion(Path path, String pin, String index, String environment, String frontier, String conditioned,
		String basic, String trainer, String schema) throws IOException
	{
		final boolean autonomous = AUTONOMOUS_SCHEMA.equals(schema) || AUTONOMOUS_CONTRAST_SCHEMA.equals(schema);
		final boolean status = STATUS_SCHEMA.equals(schema), pool = POOL_SCHEMA.equals(schema) || autonomous,
			area = AREA_SCHEMA.equals(schema), settlement = !SCHEMA.equals(schema);
		final boolean contrast = CONTRAST_SCHEMA.equals(schema) || AUTONOMOUS_CONTRAST_SCHEMA.equals(schema);
		final boolean continuous = contrast && !autonomous || CONTINUOUS_SCHEMA.equals(schema);
		final boolean qualifiedProgram = status || pool || area || continuous;
		final var proof = manifest(path, pin, schema);
		final String basicTrainer = field(proof, "basicTrainer");
		require(field(proof, "index").equals(index) && field(proof, "environment").equals(environment)
			&& field(proof, "sourceNativeFrontier").equals(frontier) && field(proof, "conditioned").equals(conditioned)
			&& field(proof, "basicFamily").equals(basic) && basicTrainer.matches("[a-f0-9]{64}")
			&& trainer.matches("[a-f0-9]{64}") && field(proof, "trainer").equals(trainer) && field(proof, "qualificationCredit").equals("NONE")
			&& field(proof, "verifiedRows").equals("0"), "same native cast and basic work boundary");
		final Map<String, String> inherited;
		if (settlement)
		{
			final var prior = readVersion(AcademyCampaign.plain(path.resolve("prior")), field(proof, "priorCastFamily"), index, environment,
				frontier, conditioned, basic, field(proof, "priorCastTrainer"), parentSchema(schema));
			inherited = prior.aliases();
			require(prior.basicTrainer().equals(basicTrainer) && inherited.size() == Integer.parseInt(field(proof, "inheritedDuplicateStarts"))
				&& field(proof, "newRule").equals(contrast ? CONTRAST_RULE : autonomous ? AUTONOMOUS_RULE
					: continuous ? AcademyContinuousStatusProgram072.VERSION : area ? AcademyAreaImpact072.VERSION : pool ? POOL_RULE
					: status ? AcademyStatusCastProgram072.VERSION : "STOCK_FIRST_DAMAGE_AND_POOL_SETTLEMENT"),
				"same historical cast aliases and stock inputs");
		}
		else { inherited = Map.of(); }
		final var witnesses = new HashMap<String, Witness>();
		final var witnessFixtures = new HashSet<String>();
		if (!contrast) try (var rows = reader(table(path, proof, PAIRS)))
		{
			header(rows, "family", "first", "second", "firstOutcome", "secondOutcome", "firstPayload", "secondPayload", "finding");
			for (String line; (line = rows.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				require(f.length == 8 && !f[1].equals(f[2]), "independent cast fixtures");
				if (qualifiedProgram)
				{
					for (String id : List.of(f[1], f[2]))
					{
						final var objective = AcademyObjectivePlan.decode(id);
						require(candidate(objective, true, true) && (!autonomous || autonomousCandidate(objective)) && objective.blindFixturePin().isEmpty()
							&& witnessFixtures.add(objective.fixturePin()), "exclusive status challenge fixtures");
					}
				}
				if (f[7].equals("MATCHED"))
				{
					require(!settlement || !AcademyObjectivePlan.decode(f[1]).fixturePin().equals(AcademyObjectivePlan.decode(f[2]).fixturePin()),
						"native cast settlement witnesses use different fixtures");
					require(f[3].equals("MATCHED") && f[4].equals("MATCHED") && Integer.parseInt(f[5]) > 0 && Integer.parseInt(f[6]) > 0
						&& witnesses.putIfAbsent(f[0], new Witness(f[1], f[2])) == null, "native cast boundary payload present");
					final boolean statusPayload = continuous || autonomous && f[0].startsWith(Payload.CONTINUOUS + ":");
					if ((pool || area) && !statusPayload)
					{
						final int greatest = Math.max(Integer.parseInt(f[5]), Integer.parseInt(f[6]));
						require(greatest == (depletionFamily(f[0]) ? 2 : 1), "observed defeat required for a depletion family");
					}
					if (statusPayload)
					{
						require(AcademyContinuousStatusProgram072.witnessesMatch(f[0], Integer.parseInt(f[5]), Integer.parseInt(f[6])),
							"each claimed branch observed in the independent casts");
					}
				}
				else { require(f[7].equals("KEEP_ORIGINAL"), "cast witness disposition"); }
			}
		}
		final var members = new HashMap<String, Link>();
		final var unique = new HashSet<String>();
		try (var rows = reader(table(path, proof, MEMBERS)))
		{
			header(rows, "driver", "fixture", "rank", "payload", "family", "stockForecast", "representative", "work", "residual", "reason", "nativeCredit");
			for (String line; (line = rows.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				require(f.length == 11 && RESIDUAL.equals(f[8]) && f[10].equals("NONE") && unique.add(f[0]), "unique first cast discovery scope");
				final var driver = AcademyObjectivePlan.decode(f[0]);
				final boolean deferred = f[7].equals("WAIT_FOR_SHARED_CAST_DISCOVERY");
				require(candidate(driver, settlement, qualifiedProgram) && (!autonomous || autonomousCandidate(driver))
					&& f[1].equals(driver.fixturePin()) && f[2].equals(driver.first() + ":" + driver.firstRank())
					&& (deferred || f[7].equals("KEEP_ORIGINAL") && f[6].equals("-")), "keep non-qualified original cast work");
				if (!f[4].equals("-"))
				{
					final var payload = Payload.valueOf(f[3]);
					final String outcomes = payload == Payload.BUFF ? "" : ":(ZERO_ALLOWED|POSITIVE_DAMAGE)";
					final String route = settlement ? ":" + (driver.leftSize() == 1 ? "SOLO" : "PARTY")
						+ (pool || payload == Payload.PHYSICAL_DAMAGE ? ":(DIRECT|WITH_DEBUFF)" : ":DIRECT") : "";
					final boolean family = continuous || autonomous && payload == Payload.CONTINUOUS
						? payload == Payload.CONTINUOUS && f[4].matches(payload + ":" + driver.domain()
						+ ":(OWNED|PREPARED)_RANK:(HOSTILE|FRIENDLY):(DIRECT|AREA):(ONE|MANY):(ROLL|RESIST|ATTACH):[A-Z_]+(?:\\+[A-Z_]+)*")
						: area ? payload != Payload.BUFF && f[4].matches(payload + ":" + driver.domain()
						+ ":(OWNED|PREPARED)_RANK:(AREA|AURA):(ONE|MULTIPLE):(DIRECT|WITH_DEBUFF):(MAY_DEPLETE|SURVIVES)")
						: status ? payload == Payload.BUFF && f[4].matches("BUFF:" + driver.domain() + ":(OWNED|PREPARED)_RANK:"
						+ (driver.leftSize() == 1 ? "SOLO" : "PARTY") + ":(SELF|ONE|PARTY|PARTY_MEMBER|PARTY_NOTME|PARTY_OTHER):(CASTER|NO_CASTER)(_SELECTED)?(_OTHERS)?")
						: (!settlement || payload != Payload.BUFF) && f[4].matches(payload + ":" + driver.domain() + ":(OWNED|PREPARED)_RANK" + route + outcomes
							+ (pool ? ":(SURVIVES|MAY_DEPLETE|ALWAYS_DEPLETES)" : ""));
					require(family
						&& f[5].matches("[a-f0-9]{64}"), "exact parameterized stock cast forecast");
					members.put(f[0], new Link(f[4], f[6], deferred, f[5]));
				}
				else { require(!deferred && f[5].equals("-"), "unsupported cast stays native"); }
			}
		}
		require(unique.size() == Integer.parseInt(field(proof, "candidateFixtures"))
			&& members.size() == Integer.parseInt(field(proof, "stockProjections")), "one cast disposition per original candidate");
		final var qualified = contrast ? readCompletedBoundaries(table(path, proof, PAIRS),
			readContrast(path.resolve("prior"), field(proof, "priorCastFamily"), parentSchema(schema)), members,
			Integer.parseInt(field(proof, "nativeWitnessJobs")))
			: witnesses.keySet();
		require(qualified.size() == Integer.parseInt(field(proof, "qualifiedFamilies")), "exact cast witness membership");
		for (var anchor : witnesses.entrySet())
		{
			final var first = members.get(anchor.getValue().first());
			final var second = members.get(anchor.getValue().second());
			require(first != null && second != null && anchor.getKey().equals(first.family()) && anchor.getKey().equals(second.family()),
				"both observed cast fixtures retain the same stock law");
		}
		final var aliases = new HashMap<String, String>();
		for (var item : members.entrySet())
		{
			final var link = item.getValue();
			if (!link.deferred()) { continue; }
			final var representative = members.get(link.representative());
			require(qualified.contains(link.family()) && representative != null && !representative.deferred()
				&& item.getKey().compareTo(link.representative()) > 0 && link.family().equals(representative.family()),
				"same witnessed cast family and retained representative");
			aliases.put(item.getKey(), link.representative());
		}
		require(aliases.size() == Integer.parseInt(field(proof, "deferredDuplicateStarts")), "complete first cast work");
		require(java.util.Collections.disjoint(unique, inherited.keySet()) && java.util.Collections.disjoint(unique, inherited.values()),
			"no rewrite of historical cast aliases or representatives");
		aliases.putAll(inherited);
		return new Work(basicTrainer, Map.copyOf(aliases));
	}

	private AcademyCastComponentFamily072() { }
}
