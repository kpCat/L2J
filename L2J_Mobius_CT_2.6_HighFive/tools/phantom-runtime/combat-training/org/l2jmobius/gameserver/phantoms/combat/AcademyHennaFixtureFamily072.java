package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.*;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.field;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.manifest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.model.actor.AcademyImpact;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.conditions.ConditionGameTime;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicAttackModel.Forecast;
import org.l2jmobius.gameserver.phantoms.combat.AcademyBasicAttackModel.Route;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.combat.AcademyOrdinaryGeometry.MeleeContact;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.AcademyEquipment066;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;
import org.l2jmobius.gameserver.taskmanagers.GameTimeTaskManager;

/** Identical ordinary first-swing laws after independently applying exact stock Henna programs. */
public final class AcademyHennaFixtureFamily072
{
	private static final String LAW = "ACADEMY_UNARMED_HENNA_OPENING/1", PROJECTIONS = "henna-opening-members.tsv.gz";
	private record Base(int profession, int level) { }
	private record Candidate(Objective objective, Recipe recipe, List<Integer> dyes, MeleeContact primary, MeleeContact reverse)
	{
		String id() { return objective.id(); }
		String preparation() { return "henna:" + dyes.stream().map(String::valueOf).collect(Collectors.joining(",")); }
	}
	private record Projection(String context, String band, List<Forecast> laws) { }
	private record Group(Projection projection, List<Candidate> members) { }
	private record Probe(String outcome, boolean hit) { }

	public static void main(String[] args) throws Exception
	{
		try { run(args); }
		finally { ThreadPool.shutdown(); }
	}

	private static void run(String[] args) throws Exception
	{
		require(args.length == 9 && args[1].matches("[a-z][a-z0-9-]{0,39}") && Boolean.getBoolean("phantom.academy.standalone")
			&& Boolean.getBoolean("phantom.academy.basicAudit"),
			"<owned run> <output> <frontier> <SHA> <programme> <owned Geo> <prior families> <SHA> <prior trainer SHA>");
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0])), stock = AcademyCampaign.plain(Path.of("."));
		final Path frontier = AcademyCampaign.plain(Path.of(args[2])), programme = AcademyCampaign.plain(Path.of(args[4]));
		final Path geo = AcademyCampaign.plain(Path.of(args[5])), priorPath = AcademyCampaign.plain(Path.of(args[6]));
		require(stock.startsWith(root) && !stock.equals(root) && geo.startsWith(root) && !geo.equals(root), "owned stock and Geo");
		final var front = manifest(frontier, args[3], "ACADEMY_CANDIDATE_NATIVE_FRONTIER_FULL/2");
		final String index = field(front, "index"), environment = field(front, "environment");
		require(environment.equals(String.join("\t", AcademyKnowledge.enginePin(), AcademyKnowledge.stockPin(stock, true),
			AcademyOrdinaryGeometry.fingerprint(geo))), "same engine, stock and Geo");
		final var priorSummary = manifest(priorPath, args[7], AcademyBasicFixtureFamily072.SCHEMA);
		final var prior = AcademyBasicFixtureFamily072.read(priorPath, args[7], index, environment, args[3], args[8]);
		final var fresh = AcademyBasicFixtureFamily072.fresh(frontier, front, AcademyProgram070.observedDriversAt(programme, index));
		require(fresh.containsAll(prior.keySet()) && fresh.containsAll(prior.values()), "keep all existing native family addresses");
		final var priorMembers = new HashSet<>(prior.keySet());
		priorMembers.addAll(prior.values());
		final long start = System.nanoTime();
		System.setProperty("phantom.academy.root", root.toString());
		AcademyActors.bootstrap(stock, geo);
		final var bases = new TreeMap<Base, List<Candidate>>(java.util.Comparator.comparingInt(Base::profession).thenComparingInt(Base::level));
		final var geometry = new HashMap<String, MeleeContact>();
		final var baseline = AcademyProgram070.visitDriverRecipes(programme, o -> fresh.contains(o.id()) && !priorMembers.contains(o.id())
			&& o.weaponFamily() == WeaponType.NONE && AcademyOpeningHitPlan.candidate(o), (objective, recipe) ->
		{
			if (!AcademyActors.detachedDyeFixture(recipe) || !objective.matchesFixture(recipe)) { return; }
			final var gear = recipe.setup().left().getFirst().gear();
			if (!gear.pieces().isEmpty()) { return; }
			final int distance = objective.distance();
			final var reverse = Job.schedule(recipe, recipe.seed(), recipe.durationSeconds(), false, true);
			final var primaryFrame = geometry.computeIfAbsent(AcademyOrdinaryGeometry.key(recipe, distance), unused -> AcademyOrdinaryGeometry.meleeContact(recipe, distance));
			final var reverseFrame = geometry.computeIfAbsent(AcademyOrdinaryGeometry.key(reverse, distance), unused -> AcademyOrdinaryGeometry.meleeContact(reverse, distance));
			bases.computeIfAbsent(new Base(recipe.leftClasses()[0], recipe.level()), unused -> new ArrayList<>())
				.add(new Candidate(objective, recipe, gear.dyes(), primaryFrame, reverseFrame));
		});
		require(baseline.index().equals(index), "same accepted Henna catalogue");
		final var groups = new TreeMap<String, Group>();
		final var profiles = new HashMap<String, String>();
		final var refused = new HashMap<String, String>();
		final var targets = new HashMap<Integer, Monster>();
		try
		{
			for (var base : bases.values()) { capture(base, groups, profiles, refused, targets); }
		}
		finally { targets.values().forEach(Monster::deleteMe); }
		final var witnesses = new TreeMap<String, Map.Entry<String, Group>>();
		for (var entry : groups.entrySet())
		{
			final var group = entry.getValue();
			group.members().sort(java.util.Comparator.comparing(Candidate::id));
			if (contrast(group) != null) { witnesses.putIfAbsent(group.projection().band(), entry); }
		}
		final Path out = Files.createDirectory(root.resolve(args[1]));
		final var qualified = new HashSet<String>();
		try (var log = writer(out.resolve(AcademyBasicFixtureFamily072.WITNESSES));
			var previous = reader(table(priorPath, priorSummary, AcademyBasicFixtureFamily072.WITNESSES)))
		{
			for (String line; (line = previous.readLine()) != null;) { log.write(line + "\n"); }
			for (var entry : witnesses.entrySet())
			{
				final String band = entry.getKey();
				final var group = entry.getValue().getValue();
				final var first = group.members().getFirst();
				final var second = contrast(group);
				final Probe a = observe(index, first, group.projection().laws()), b = observe(index, second, group.projection().laws());
				final boolean passed = a.outcome().equals("MATCHED") && b.outcome().equals("MATCHED") && (a.hit() || b.hit());
				if (passed) { qualified.add(band); }
				row(log, band, entry.getValue().getKey(), first.id(), second.id(), a.outcome(), b.outcome(), a.hit(), b.hit(),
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
				row(rows, f[0], f[1], f[2], f[3], "augment:" + f[4], "augment:" + f[5], f[6]);
			}
			for (var entry : groups.entrySet())
			{
				final var group = entry.getValue();
				if (contrast(group) == null || !qualified.contains(group.projection().band())) { continue; }
				final var first = group.members().getFirst();
				require(reps.add(first.id()), "distinct retained representative");
				for (var alias : group.members().subList(1, group.members().size()))
				{
					require(added.add(alias.id()), "distinct deferred Henna fixture");
					row(rows, alias.id(), first.id(), entry.getKey(), group.projection().band(), alias.preparation(), first.preparation(), "NONE");
				}
			}
		}
		try (var work = AcademyFactorizedQueue072.compressed(out.resolve(PROJECTIONS)))
		{
			row(work, "driver", "fixture", "stockOpeningLaw", "firstDiscoveryWork", "qualificationCredit", "refusal");
			for (var scope : bases.values())
			{
				for (var member : scope)
				{
					row(work, member.id(), member.objective().fixturePin(), profiles.getOrDefault(member.id(), "-"),
						added.contains(member.id()) ? "WAIT_FOR_SHARED_OPENING" : "KEEP_ORIGINAL", "NONE", refused.getOrDefault(member.id(), "-"));
				}
			}
		}
		require(digest(AcademyCampaign.plain(programme.resolve("index.tsv"))).equals(index), "same accepted boundary after experiments");
		StockCombatTrainingCapture.requireDatabaseFree();
		final int before = Integer.parseInt(field(front, "candidateEligibleNativeObjectives"));
		final int deferred = prior.size() + added.size();
		final Path pending = out.resolve("summary.pending.tsv");
		try (var log = writer(pending))
		{
			row(log, AcademyBasicFixtureFamily072.MIXED_SCHEMA);
			row(log, "index", index);
			row(log, "environment", environment);
			row(log, "trainer", AcademyCampaign.trainerPin());
			row(log, "sourceNativeFrontier", args[3]);
			row(log, "scope", "INITIAL_BASIC_ATTACK_DISCOVERY");
			row(log, "hennaRule", LAW);
			row(log, "priorFamilyWork", args[7], args[8]);
			row(log, "originalDrivers", AcademyProgram070.DRIVER_COUNT);
			row(log, "independentBlind", AcademyProgram070.HOLDOUT_COUNT);
			row(log, "retainedPendingStates", field(front, "retainedPendingStates"));
			row(log, "hennaCandidates", bases.values().stream().mapToInt(List::size).sum());
			row(log, "distinctBasePreparations", bases.size());
			row(log, "stockOpeningProjections", profiles.size());
			final var refusals = new TreeMap<String, Integer>();
			refused.values().forEach(reason -> refusals.merge(reason, 1, Integer::sum));
			for (var refusal : refusals.entrySet()) { row(log, "stockOpeningRefusal", refusal.getKey(), refusal.getValue()); }
			row(log, "distinctOpeningLaws", groups.size());
			row(log, "nativeWitnessJobs", witnesses.size() * 2);
			row(log, "qualifiedHennaBands", qualified.size());
			row(log, "qualifiedRepresentativeStarts", reps.size());
			row(log, "deferredDuplicateStarts", deferred);
			row(log, "additionalDeferredStarts", added.size());
			row(log, "readyBefore", before - prior.size());
			row(log, "readyAfter", before - deferred);
			row(log, "qualificationAndBlindCredit", 0);
			row(log, "verifiedRows", 0);
			row(log, "fullCourseEta", "UNAVAILABLE");
			for (String file : List.of(AcademyBasicFixtureFamily072.WITNESSES, AcademyBasicFixtureFamily072.ALIASES, PROJECTIONS))
			{ row(log, "fileSha256", file, digest(out.resolve(file))); }
		}
		Files.move(pending, out.resolve("summary.tsv"), StandardCopyOption.ATOMIC_MOVE);
		System.out.printf("ACADEMY_HENNA_FIXTURE_FAMILY projections=%d laws=%d native=%d additionalDeferred=%d ready=%d elapsedNs=%d%n",
			profiles.size(), groups.size(), witnesses.size() * 2, added.size(), before - deferred, System.nanoTime() - start);
	}

	private static Candidate contrast(Group group)
	{
		final var first = group.members().getFirst();
		return group.members().stream().skip(1).filter(c -> !c.dyes().equals(first.dyes())).findFirst().orElse(null);
	}

	private static void capture(List<Candidate> candidates, Map<String, Group> groups, Map<String, String> profiles,
		Map<String, String> refused, Map<Integer, Monster> targets) throws Exception
	{
		final var first = candidates.getFirst();
		try
		{
			AcademyActors.readDetachedDyeBase(first.recipe(), WeaponType.NONE, actor ->
			{
				if (!plainUnarmed(actor))
				{
					candidates.forEach(member -> refused.put(member.id(), "OWNER_REACTIONS_OR_EQUIPMENT"));
					return null;
				}
				final var book = Map.copyOf(actor.getSkills());
				for (var member : candidates)
				{
					if (member.primary() == null || member.reverse() == null)
					{
						refused.put(member.id(), "NO_STATIONARY_GEOMETRY");
						continue;
					}
					try
					{
						AcademyEquipment066.readDetachedDyes(actor, member.dyes(), dyed ->
						{
							if (!book.equals(dyed.getSkills()) || !plainUnarmed(dyed))
							{
								refused.put(member.id(), "DYED_OWNER_CHANGED");
								return null;
							}
							final var enemy = member.recipe().setup().npcs().getFirst();
							final var target = targets.computeIfAbsent(enemy.id(), id -> new Monster(NpcData.getInstance().getTemplate(id)));
							final var firstLaws = contact(dyed, target, member.primary());
							final var reverseLaws = contact(dyed, target, member.reverse());
							if (firstLaws.isEmpty() || reverseLaws.isEmpty())
							{
								refused.put(member.id(), "OUTSIDE_STOCK_CONTACT_OR_LAUNCH_LAW");
								return null;
							}
							final var laws = List.of(firstLaws.getFirst(), firstLaws.getLast(), reverseLaws.getFirst(), reverseLaws.getLast());
							final String band = "HENNA:" + laws.getFirst().route() + ":" + (PlayerClass.getPlayerClass(member.recipe().leftClasses()[0]).isMage() ? "MAGE" : "FIGHTER");
							final String context = String.join("\n", member.id().split("\\^", 2)[0], member.recipe().arena(), enemy.encode(),
								Integer.toString(member.recipe().durationSeconds()), member.primary().orientation(), member.reverse().orientation());
							final var projection = new Projection(context, band, laws);
							final String key = PhantomCombatScenarioGenerator.digest(LAW + "\n" + projection);
							final var group = groups.computeIfAbsent(key, unused -> new Group(projection, new ArrayList<>()));
							require(group.projection().equals(projection) && profiles.putIfAbsent(member.id(), key) == null, "exact unique stock Henna projection");
							group.members().add(member);
							return null;
						});
					}
					catch (AcademyActors.Unsupported unavailable)
					{
						if (unavailable.getSuppressed().length > 0) { throw unavailable; }
						refused.put(member.id(), "HENNA_PREPARATION_REFUSED");
					}
				}
				return null;
			});
		}
		catch (AcademyActors.Unsupported unavailable)
		{
			if (unavailable.getSuppressed().length > 0) { throw unavailable; }
			candidates.stream().filter(member -> !profiles.containsKey(member.id()))
				.forEach(member -> refused.putIfAbsent(member.id(), "BASE_PREPARATION_REFUSED"));
		}
	}

	private static boolean plainUnarmed(Player actor)
	{
		return actor.getActiveWeaponItem() == null && !actor.isTransformed() && !actor.hasSummon() && actor.getTriggerSkills().isEmpty()
			&& actor.getSkills().values().stream().filter(skill -> skill.isPassive()).flatMap(skill -> AcademyMechanics.bindings(skill).stream())
				.noneMatch(binding -> binding.absorbsFromAttack() || switch (binding.mechanism())
				{
					case PROC, REFLECT, TRANSFER_DAMAGE -> true;
					default -> false;
				});
	}

	private static List<Forecast> contact(Player actor, Monster target, MeleeContact frame) throws Exception
	{
		actor.setXYZ(frame.owner());
		target.setXYZ(frame.target());
		actor.setHeading(actor.calculateHeadingTo(target));
		target.setHeading(frame.target().getHeading());
		return opening(actor, target);
	}

	private static List<Forecast> opening(Player actor, Monster target) throws Exception
	{
		final var route = AcademyBasicAttackModel.route(actor.getAttackType());
		if (route != Route.SINGLE && route != Route.DUAL || !PhantomDirectCombat057.attackRange(actor, target))
		{ return List.of(); }
		final var day = ConditionGameTime.withStockCaptureNight(false, () -> AcademyBasicAttackModel.launch(actor, target, false, false, true));
		final var night = ConditionGameTime.withStockCaptureNight(true, () -> AcademyBasicAttackModel.launch(actor, target, false, true, true));
		return day.isPresent() && night.isPresent() ? List.of(day.get(), night.get()) : List.of();
	}

	private static Probe observe(String index, Candidate candidate, List<Forecast> expected) throws Exception
	{
		final var objective = candidate.objective();
		final var original = candidate.recipe();
		final long seed = Long.parseUnsignedLong(PhantomCombatScenarioGenerator.digest(LAW + "\n" + index + "\n" + candidate.id())
			.substring(0, 16), 16);
		final var recipe = Job.schedule(original, seed, original.durationSeconds(), false, false);
		try (var scene = AcademyActors.open(recipe, 0, objective.distance(), WeaponType.NONE, objective.encounter(), false, null, false, null);
			var audit = AcademyImpact.requestBasicAudit())
		{
			final var actor = scene.left().getFirst();
			final var target = scene.monsters().getFirst();
			if (!plainUnarmed(actor)) { return new Probe("NATIVE_SCOPE_CHANGED", false); }
			for (int i = 0; i < candidate.dyes().size(); i++)
			{
				if (actor.getHenna(i + 1) == null || actor.getHenna(i + 1).getDyeId() != candidate.dyes().get(i))
				{ return new Probe("NATIVE_HENNA_CHANGED", false); }
			}
			final var position = actor.getLocation();
			actor.setHeading(actor.calculateHeadingTo(target));
			final var placed = opening(actor, target);
			actor.setHeading(position.getHeading());
			if (!placed.equals(expected.subList(0, 2))) { return new Probe("NATIVE_PROFILE_CHANGED", false); }
			final boolean night = GameTimeTaskManager.getInstance().isNight();
			final var result = AcademyScenario066.measure(scene, recipe, null, AcademyScenario066.target(null), AcademyKnowledge.empty(), () -> false);
			if (!result.outcome().equals("MEASURED") || !result.metrics().containsKey("basicAuditVersion"))
			{ return new Probe(result.outcome() + "_NO_FRAME", false); }
			if (actor.getX() != position.getX() || actor.getY() != position.getY() || actor.getZ() != position.getZ())
			{ return new Probe("NATIVE_APPROACH", false); }
			final var trace = AcademyBasicAudit072.read(result.metrics());
			return new Probe(AcademyBasicAudit072.compare(trace, expected.get(night ? 1 : 0), false, false).isEmpty()
				? "MATCHED" : "NATIVE_FRAME_CHANGED", trace.parts().stream().anyMatch(AcademyBasicAudit072.Part::hit));
		}
		catch (AcademyActors.Unsupported unavailable)
		{
			if (unavailable.getSuppressed().length > 0) { throw unavailable; }
			return new Probe("NATIVE_HENNA_REFUSED", false);
		}
	}

	private AcademyHennaFixtureFamily072() { }
}
