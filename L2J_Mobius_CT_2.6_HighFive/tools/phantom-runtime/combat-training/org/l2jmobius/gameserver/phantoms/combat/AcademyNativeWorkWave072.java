package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.*;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.field;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyPassiveFamily072.manifest;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Limits;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Phase;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Materialize the next scheduler wave from qualified work, without opening a rolling course or issuing a receipt. */
public final class AcademyNativeWorkWave072
{
	private static final String SCHEMA = "ACADEMY_NATIVE_WORK_WAVE/1";
	private static final String NATIVE = "native-work.tsv.gz", MODEL = "model-exclusions.tsv.gz";
	private static final String BATCH = "native-orders.tsv", SHARDS = "shards.tsv";
	private static final String STOCK_OPENINGS = "stock-complete-openings.tsv";
	private static final String EXACT_OPENINGS = "exact-opening-composition.tsv";
	private static final int CAPACITY = 4;

	private record Frontier(List<List<String>> nativeIds, List<Set<String>> stockIds) { }
	record RankOrder(String fixture, String inputs, List<String> laws, double successUpperBound) { }

	public static void main(String[] args) throws Exception
	{
		try { compile(args); }
		finally { ThreadPool.shutdown(); }
	}

	private static void compile(String[] request) throws Exception
	{
		final int tail = request.length - 4;
		final boolean pvp = tail >= 26 && request[tail].equals("--stock-pvp")
			&& request[tail + 2].matches("[a-f0-9]{64}") && request[tail + 3].matches("[a-f0-9]{64}");
		final var args = pvp ? java.util.Arrays.copyOf(request, tail) : request;
		final boolean inheritExact = args.length == 39 && args[34].equals("--inherit-exact-openings")
			&& args[36].matches("[a-f0-9]{64}") && args[38].matches("[a-f0-9]{64}");
		final boolean composeOpenings = (args.length == 34 || inheritExact) && args[33].equals("--compose-stock-openings");
		final boolean inheritedOpening = (args.length == 33 || composeOpenings) && args[30].equals("--opening-family")
			&& args[32].matches("[a-f0-9]{64}");
		final boolean historicalDamage = (args.length == 30 || inheritedOpening) && args[29].matches("[a-f0-9]{64}");
		final boolean stockDamage = (args.length == 29 || historicalDamage) && args[26].equals("--stock-damage") && args[28].matches("[a-f0-9]{64}");
		final boolean stockOpenings = (args.length == 26 || stockDamage) && args[22].equals("--complete-stock-openings") && args[24].matches("[a-f0-9]{64}");
		final boolean discoveryCohorts = (args.length == 22 || stockOpenings) && args[20].equals("--discovery-cohorts") && args[21].matches("[a-f0-9]{64}");
		final boolean passive = args.length == 20 || discoveryCohorts;
		final boolean contact = args.length == 17 || passive;
		final boolean casts = args.length == 14 || contact;
		final boolean shared = args.length == 12 || casts;
		require((args.length == 10 || shared) && (!pvp || composeOpenings)
			&& args[1].matches("[a-z][a-z0-9-]{0,39}") && Boolean.getBoolean("phantom.academy.standalone"),
			"<owned run> <output> <frontier> <SHA> <conditioned orders> <SHA> <programme> <source manifest> <SHA> <owned Geo>"
				+ " [basic families <SHA> [cast families <SHA> [cumulative basic families <SHA> <historical cast trainer SHA>"
				+ " [complete passive families <SHA> <historical contact trainer SHA> [--discovery-cohorts <passive trainer SHA>"
				+ " [--complete-stock-openings <roll binding> <SHA> <admissions> [--stock-damage <proof> <SHA>"
				+ " [<proof trainer SHA> [--opening-family <prior family> <SHA> [--compose-stock-openings"
				+ " [--inherit-exact-openings <henna proof> <SHA> <augment proof> <SHA>]]]]]]]]]]"
				+ " [--stock-pvp <proof> <SHA> <trainer SHA>]");
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0])), output = root.resolve(args[1]);
		final Path frontierRoot = AcademyCampaign.plain(Path.of(args[2])), conditioned = AcademyCampaign.plain(Path.of(args[4]));
		final Path programme = AcademyCampaign.plain(Path.of(args[6])), game = AcademyCampaign.plain(Path.of("."));
		final Path geo = AcademyCampaign.plain(Path.of(args[9])), indexFile = AcademyCampaign.plain(programme.resolve("index.tsv"));
		require(game.startsWith(root) && !game.equals(root) && geo.startsWith(root) && !geo.equals(root), "owned stock and Geo");
		final var front = manifest(frontierRoot, args[3], "ACADEMY_CANDIDATE_NATIVE_FRONTIER_FULL/2");
		final var orders = manifest(conditioned, args[5], "ACADEMY_QUALIFIED_CONDITIONED_DISCOVERY/1");
		final String index = field(front, "index"), environment = field(front, "environment");
		require(index.equals(digest(indexFile)) && field(orders, "index").equals(index) && field(orders, "environment").equals(environment)
			&& field(orders, "sourceNativeFrontier").equals(args[3]) && field(orders, "verifiedRows").equals("0")
			&& field(front, "acceptedNativeRowsWritten").equals("0")
			&& field(orders, "qualifiedAcquisitionReceipt").equals(field(front, "acquisitionNativeProof"))
			&& environment.equals(String.join("\t", AcademyKnowledge.enginePin(), AcademyKnowledge.stockPin(game, true),
				AcademyOrdinaryGeometry.fingerprint(geo))), "same qualified work, candidate engine and accepted index");
		final Path manifestFile = AcademyCampaign.plain(Path.of(args[7]));
		final String frozen = PhantomCombatTrainingCampaign.read(manifestFile, AcademyCampaign.MANIFEST_LIMIT);
		require(PhantomCombatScenarioGenerator.digest(frozen).equals(args[8]), "source limits pin");
		final var source = AcademyCampaign.Manifest.parse(frozen).limits();
		require(source.coverage() && source.workers() <= CAPACITY, "ordinary coverage scheduler and resource bounds");
		final var limits = new Limits(source.episodes(), source.workers(), source.seconds(), source.deadlineSeconds(), source.storageMiB(),
			source.heapMiB(), source.strata(), source.seed(), source.arenas(), source.loadouts(), List.of(), true, true, true);
		final Map<String, String> waiting = new HashMap<>();
		int castWaiting = 0;
		int contactWaiting = 0;
		if (shared)
		{
			final Path basic = AcademyCampaign.plain(Path.of(args[10]));
			if (casts)
			{
				final var cast = AcademyCastComponentFamily072.read(AcademyCampaign.plain(Path.of(args[12])), args[13],
					index, environment, args[3], args[5], args[11], contact ? args[16] : AcademyCampaign.trainerPin());
				waiting.putAll(AcademyBasicFixtureFamily072.read(basic, args[11], index, environment, args[3], cast.basicTrainer()));
				if (contact)
				{
					final var cumulative = AcademyCampaign.plain(Path.of(args[14]));
					final var proof = AcademyBasicFixtureFamily072.summary(cumulative, args[15]);
					final String rule = field(proof, "componentsRule");
					final String directParent = field(proof, "priorFamilyWork");
					final String rootFamily = proof.stream().filter(line -> line.startsWith("rootAttackFamilyWork\t"))
						.map(line -> line.substring("rootAttackFamilyWork\t".length())).findFirst().orElse(directParent);
				require(List.of(AcademyBasicFixtureFamily072.STOCK_CONTACT_LAW, AcademyBasicFixtureFamily072.PVE_STOCK_CONTACT_LAW,
					AcademyBasicFixtureFamily072.STOCK_SETTLEMENT_LAW, AcademyBasicFixtureFamily072.STOCK_STATUS_OPENING_LAW,
					AcademyBasicFixtureFamily072.STOCK_PARTY_STATUS_LAW, AcademyBasicFixtureFamily072.DIRECTIONAL_REACTION_LAW,
					AcademyStatusChain072.VERSION, AcademyStatusChain072.OPPONENT_VERSION, AcademyStatusChain072.EXTENDED_OPPONENT_VERSION,
					AcademyOptionContact072.VERSION, AcademyBasicFixtureFamily072.FRESH_AUGMENT_LAW,
					AcademyBasicFixtureFamily072.COMPOSED_STATUS_CHAIN_LAW).contains(rule)
						&& rootFamily.equals(args[11] + "\t" + cast.basicTrainer()),
						"stock contact must extend the same historical attack families");
					if (List.of(AcademyBasicFixtureFamily072.STOCK_STATUS_OPENING_LAW, AcademyBasicFixtureFamily072.STOCK_PARTY_STATUS_LAW,
					AcademyBasicFixtureFamily072.DIRECTIONAL_REACTION_LAW, AcademyStatusChain072.VERSION, AcademyStatusChain072.OPPONENT_VERSION,
					AcademyStatusChain072.EXTENDED_OPPONENT_VERSION, AcademyOptionContact072.VERSION,
					AcademyBasicFixtureFamily072.FRESH_AUGMENT_LAW, AcademyBasicFixtureFamily072.COMPOSED_STATUS_CHAIN_LAW).contains(rule))
					{ require(field(proof, "conditioned").equals(args[5]), "same prepared status rank work"); }
					final var extended = AcademyBasicFixtureFamily072.read(cumulative, proof, index, environment, args[3],
						passive ? args[19] : AcademyCampaign.trainerPin());
					require(extended.entrySet().containsAll(waiting.entrySet()), "unchanged historical attack representatives");
					contactWaiting = extended.size() - waiting.size();
					waiting.putAll(extended);
				}
				for (var link : cast.aliases().entrySet())
				{ require(waiting.putIfAbsent(link.getKey(), link.getValue()) == null, "disjoint launch and cast discovery"); }
				castWaiting = cast.aliases().size();
			}
			else { waiting.putAll(AcademyBasicFixtureFamily072.read(basic, args[11], index, environment, args[3])); }
			require(java.util.Collections.disjoint(waiting.keySet(), waiting.values()), "retain every shared discovery representative");
		}
		if (pvp)
		{
			// The native reserve predicate also checks the registered SoulShots item handler.
			System.setProperty("phantom.academy.root", root.toString());
			AcademyActors.bootstrap(game, geo);
		}
		else { AcademyCampaign.loadCatalogueStock(game, true); }
		final var catalogue = AcademyProgram070.candidateCatalogue(programme, index);
		final var frontier = readFrontier(frontierRoot, front, catalogue.size());
		final var ranks = readRanks(conditioned, orders);
		final var observed = AcademyProgram070.observedDriversAt(programme, index);
		final String passiveTrainer = discoveryCohorts ? args[21] : passive ? AcademyCampaign.trainerPin() : "-";
		final var completePassives = passive ? passiveSupplement(Path.of(args[17]), args[18], args[3], field(front, "stockCataloguePin"),
			index, environment, passiveTrainer) : new HashMap<String, AcademyPassivePaperdoll072.Opening>();
		final int passiveCount = completePassives.size();
		final String openingFamilyPin = inheritedOpening ? args[32] : stockOpenings ? args[15] : "-";
		final Map<String, AcademyBasicFixtureFamily072.OpeningBoundary> completeOpeningCandidates;
		final Set<String> composedOpeningCandidates;
		final Set<String> pvpOpeningCandidates;
		final Map<String, AcademyBasicFixtureFamily072.ExactOpening> exactOpenings;
		final AcademyHitFamilyFit072 rollRules;
		final Set<AcademyStockDamageCalibration072.Shape> damageShapes;
		if (stockOpenings)
		{
			final Path family = AcademyCampaign.plain(Path.of(inheritedOpening ? args[31] : args[14]));
			final var openingFamily = AcademyBasicFixtureFamily072.summary(family, openingFamilyPin);
			if (inheritedOpening)
			{
				final var previousOpenings = AcademyBasicFixtureFamily072.read(family, openingFamily, index, environment, args[3], field(openingFamily, "trainer"));
				require(waiting.entrySet().containsAll(previousOpenings.entrySet()), "each previously attested opening retains its representative");
			}
			final var originalCandidates = AcademyBasicFixtureFamily072.stockOpenings(family, openingFamily, waiting, stockDamage);
			final Set<AcademyStockDamageCalibration072.Shape> historicalShapes = stockDamage
				? AcademyStockDamageCalibration072.read(AcademyCampaign.plain(Path.of(args[27])), args[28],
				index, environment, openingFamilyPin, originalCandidates,
				historicalDamage ? args[29] : AcademyCampaign.trainerPin()) : Set.of();
			if (composeOpenings)
			{
				final Path extension = AcademyCampaign.plain(Path.of(args[14]));
				final var extensionProof = AcademyBasicFixtureFamily072.summary(extension, args[15]);
				final var additional = AcademyBasicFixtureFamily072.stockOpenings(extension, extensionProof, waiting, true);
				final var all = new HashMap<>(originalCandidates);
				additional.keySet().removeAll(originalCandidates.keySet());
				all.putAll(additional);
				if (pvp)
				{
					final var pvpCandidates = AcademyBasicFixtureFamily072.pvpStockOpenings(extension, extensionProof, waiting, true);
					require(java.util.Collections.disjoint(all.keySet(), pvpCandidates.keySet()), "disjoint PvE and PvP mechanics");
					final var qualifiedPvp = AcademyStockDamageCalibration072.read(AcademyCampaign.plain(Path.of(request[tail + 1])),
						request[tail + 2], index, environment, args[15], pvpCandidates, request[tail + 3], args[5]);
					final var allShapes = new HashSet<>(historicalShapes);
					allShapes.addAll(qualifiedPvp);
					damageShapes = Set.copyOf(allShapes);
					all.putAll(pvpCandidates);
					pvpOpeningCandidates = pvpCandidates.keySet();
				}
				else
				{
					damageShapes = historicalShapes;
					pvpOpeningCandidates = Set.of();
				}
				completeOpeningCandidates = all;
				composedOpeningCandidates = additional.keySet();
			}
			else
			{
				completeOpeningCandidates = originalCandidates;
				composedOpeningCandidates = Set.of();
				pvpOpeningCandidates = Set.of();
				damageShapes = historicalShapes;
			}
			final Path binding = AcademyCampaign.plain(Path.of(args[23])), admissions = AcademyCampaign.plain(Path.of(args[25]));
			require(binding.startsWith(root) && admissions.startsWith(root)
				&& binding.getFileName().toString().equals(AcademyRollFitBinding072.FILE) && digest(binding).equals(args[24]),
				"own pinned roll binding and admissions");
			final String raw = AcademyRollFitBinding072.snapshot(binding.getParent());
			require(raw != null && raw.lines().findFirst().orElseThrow().matches("ACADEMY_ROLL_FIT_BINDING/[12]\\t" + index)
				&& !completeOpeningCandidates.isEmpty(), "exact opening scope and roll binding on the accepted index");
			if (inheritExact)
			{
				final Path extension = AcademyCampaign.plain(Path.of(args[14]));
				exactOpenings = AcademyBasicFixtureFamily072.exactStockOpenings(extension,
					AcademyBasicFixtureFamily072.summary(extension, args[15]), AcademyCampaign.plain(Path.of(args[35])), args[36],
					AcademyCampaign.plain(Path.of(args[37])), args[38], index, environment, args[3], completeOpeningCandidates);
			}
			else { exactOpenings = Map.of(); }
			final var rollInputs = new ArrayList<>(completeOpeningCandidates.keySet());
			rollInputs.addAll(exactOpenings.keySet());
			rollRules = AcademyRollFitBinding072.load(admissions, raw, game, geo, rollInputs);
		}
		else
		{
			completeOpeningCandidates = Map.of();
			composedOpeningCandidates = Set.of();
			pvpOpeningCandidates = Set.of();
			exactOpenings = Map.of();
			rollRules = AcademyHitFamilyFit072.NONE;
			damageShapes = Set.of();
		}
		if (shared)
		{
			final var fresh = AcademyBasicFixtureFamily072.fresh(frontierRoot, front, observed);
			require(fresh.containsAll(waiting.keySet()) && fresh.containsAll(waiting.values()), "defer only proven fresh originals and retain their representatives");
			require(fresh.containsAll(completePassives.keySet()) && java.util.Collections.disjoint(completePassives.keySet(), waiting.keySet())
				&& java.util.Collections.disjoint(completePassives.keySet(), waiting.values()), "only fresh disjoint passive work can leave the native queue");
		}
		final int window = Math.min(limits.strata(), limits.episodes() / 2);
		final long started = System.nanoTime();
		final var exactAnchors = certifiedAnchors(programme, index, exactOpenings, completeOpeningCandidates, rollRules, damageShapes);
		Files.createDirectory(output);
		final var discovery = discoveryCohorts ? new AcademyDiscoveryCohorts072(index, output) : null;
		int control = 0, candidate = 0, preserved = 0, blind = 0, jobs = 0, prepared = 0, partial = 0, deferred = 0;
		int completedOpenings = 0;
		try (var batch = writer(output.resolve(BATCH)); var shards = writer(output.resolve(SHARDS));
			var openingWork = stockOpenings ? writer(output.resolve(STOCK_OPENINGS)) : null;
			var exactWork = inheritExact ? writer(output.resolve(EXACT_OPENINGS)) : null)
		{
			row(batch, "shard", "job", "driver", "phase", "initialState", "rankInputs", "rankLaws", "nativeCourseCredit");
			row(shards, "shard", "catalogue", "nativeBefore", "nativeAfter", "partialRetained", "pendingScheduled", "firstJobs", "preparedRankJobs");
			if (openingWork != null)
			{
				row(openingWork, "shard", "driver", "fixture", "representative", "openingFamily", "stockForecast",
					"rollPlan", "rollEvidence", "rollInputScope", "knownProducts", "nativeCourseCredit");
			}
			if (exactWork != null)
			{
				row(exactWork, "driver", "fixture", "exactAnchor", "anchorFixture", "exactFamily", "exactForecast", "exactProof",
					"anchorFamily", "anchorForecast", "nativeCourseCredit");
			}
			for (int shard = 0; shard < catalogue.size(); shard++)
			{
				final var slice = catalogue.slice(shard);
				final var pending = new TreeMap<String, AcademyContinuation.State>();
				slice.trials().forEach((id, trial) -> { if (trial.active() != null) { pending.put(id, trial.active()); } });
				final var sealed = frontier.stockIds().get(shard);
				validateStock(slice, sealed);
				final var before = AcademyProgram070.nativeFrontier(slice.target(), slice.trials(), pending, Set.of(), window);
				final var after = AcademyProgram070.nativeFrontier(slice.target(), slice.trials(), pending, sealed, window);
				require(after.eligible().equals(frontier.nativeIds().get(shard)) && after.eligible().containsAll(pending.keySet())
					&& before.eligible().size() - after.eligible().size() == sealed.size(), "same sealed candidate native work");
				final var excluded = passive ? supplementalExclusions(slice, sealed, after.eligible(), completePassives) : sealed;
				if (stockOpenings)
				{
					completedOpenings += settleStockOpenings(shard, slice, after.eligible(), excluded, waiting, completeOpeningCandidates,
						exactOpenings, exactAnchors, rollRules, damageShapes, ranks, openingWork, exactWork);
				}
				final var seed = limits.forCourse("072-wave-" + args[3] + "-" + shard);
				final String baseline = AcademyContinuation.baseline(pending, seed);
				final var compatible = new TreeMap<>(pending);
				compatible.values().removeIf(state -> baseline == null || !state.binding().equals(AcademyContinuation.binding(seed, baseline)));
				final var selected = AcademyProgram070.nativeFrontier(slice.target(), slice.trials(), compatible, excluded, window);
				final int afterModel = after.eligible().size() - (excluded.size() - sealed.size());
				final var ready = shared ? selected.eligible().stream().filter(id -> !waiting.containsKey(id)).toList() : selected.eligible();
				if (discovery != null) { discovery.collect(slice.target(), ready, excluded, waiting, observed); }
				deferred += selected.eligible().size() - ready.size();
				final List<Job> first;
				if (ready.isEmpty()) { first = List.of(); }
				else
				{
					final var scheduler = new AcademyCampaignPlan(seed.freeze(ready.stream().limit(window).toList()), ready, null,
						selected.closed(), selected.fixtures());
					scheduler.objectives().restoreContinuation(compatible, args[3], baseline == null ? "-" : baseline);
					first = scheduler.next(0, limits.workers());
				}
				int preparedHere = 0, partialHere = 0;
				for (var job : first)
				{
					final var objective = AcademyObjectivePlan.objective(seed, job);
					final String id = job.objectiveId();
					require(!excluded.contains(AcademyProgram070.driver(id)) && !waiting.containsKey(id) && after.eligible().contains(id),
						"only ready reserved native work is issued");
					final var rank = ranks.get(id);
					final boolean useRank = rank != null && !observed.contains(id) && job.phase() == Phase.FIT && job.round() == 0
						&& !job.recipe().holdout() && objective.blindFixturePin().isEmpty() && objective.matchesFixture(job.recipe())
						&& rank.fixture().equals(Job.fixturePin(job.recipe()));
					if (useRank)
					{
						require(AcademyEnchantWork072.initialRanks(objective, job.recipe(), rank.inputs()).size() == rank.laws().size(),
							"exact rank inputs for the selected native job");
						preparedHere++;
					}
					final boolean continuation = compatible.containsKey(id);
					if (continuation)
					{
						require(job.phase() == compatible.get(id).phase() && !useRank, "same continuing phase and original native route");
						partialHere++;
					}
					row(batch, shard, AcademyContinuation.field(job.encode()), id, job.phase(),
						useRank ? "PREPARED_RANK" : continuation ? "CONTINUATION" : "ORIGINAL",
						useRank ? rank.inputs() : "-", useRank ? String.join(",", rank.laws()) : "-", "NONE");
				}
				row(shards, shard, slice.catalogue(), before.eligible().size(), afterModel, pending.size(), partialHere,
					first.size(), preparedHere);
				control += before.eligible().size();
				candidate += after.eligible().size();
				preserved += pending.size();
				blind += (int) slice.target().drivers().stream().filter(id -> !AcademyObjectivePlan.decode(id).blindFixturePin().isEmpty()).count();
				jobs += first.size();
				prepared += preparedHere;
				partial += partialHere;
			}
		}
		require(completePassives.isEmpty() && blind == AcademyProgram070.HOLDOUT_COUNT && digest(indexFile).equals(index)
			&& control == Integer.parseInt(field(front, "controlEligibleNativeObjectives"))
			&& candidate == Integer.parseInt(field(front, "candidateEligibleNativeObjectives"))
			&& deferred == waiting.size() && preserved == Integer.parseInt(field(front, "retainedPendingStates")), "whole original native frontier and history");
		StockCombatTrainingCapture.requireDatabaseFree();
		final int stockComplete = passiveCount + completedOpenings;
		if (discovery != null) { discovery.seal(control, candidate - stockComplete - deferred); }
		final Path summary = output.resolve("summary.pending.tsv");
		try (var out = writer(summary))
		{
			row(out, SCHEMA);
			row(out, "index", index);
			row(out, "environment", environment);
			row(out, "frontier", args[3]);
			row(out, "conditioned", args[5]);
			row(out, "sourceLimits", args[8]);
			row(out, "originalDrivers", AcademyProgram070.DRIVER_COUNT);
			row(out, "independentBlind", blind);
			row(out, "nativeBefore", control);
			row(out, "nativeAfter", candidate - stockComplete);
			row(out, "modelStartsRemoved", control - candidate + stockComplete);
			if (shared)
			{
				row(out, "familyWork", args[11]);
				if (casts)
				{
					row(out, "castFamilyWork", args[13]);
					row(out, "waitingForSharedCastDiscovery", castWaiting);
				}
				row(out, "waitingForSharedDiscovery", deferred);
				row(out, "readyNativeStarts", candidate - stockComplete - deferred);
				row(out, "sharedDiscoveryCourseCredit", "NONE");
			}
			if (contact)
			{
				row(out, "stockContactFamilyWork", args[15]);
				row(out, "waitingForSharedStockContact", contactWaiting);
			}
			if (passive)
			{
				row(out, "sealedNativeAfter", candidate);
				row(out, "completePassiveFamilyWork", args[18]);
				row(out, "nativeStartsRemovedByAdditionalPassives", passiveCount);
			}
			row(out, "retainedPartial", preserved);
			row(out, "scheduledPartial", partial);
			row(out, "firstNativeJobOrders", jobs);
			row(out, "preparedRankOrders", prepared);
			row(out, "nativeReceipts", 0);
			if (stockOpenings)
			{
				row(out, "completeStockOpenings", completedOpenings);
				row(out, "openingCandidates", completeOpeningCandidates.size());
				row(out, "stockOpeningRollBinding", args[24]);
				if (inheritedOpening) { row(out, "stockOpeningFamily", openingFamilyPin); }
				if (composeOpenings)
				{
					row(out, "stockOpeningExtension", args[15]);
					row(out, "composedOpeningCandidates", composedOpeningCandidates.size());
					row(out, "composedStockOpenings", composedOpeningCandidates.stream().filter(id -> !waiting.containsKey(id)).count());
				}
				if (inheritExact)
				{
					row(out, "exactOpeningProofs", args[36], args[38]);
					row(out, "exactOpeningCandidates", exactOpenings.size());
					row(out, "exactOpeningAnchors", exactAnchors.size());
					row(out, "exactStockOpenings", exactOpenings.keySet().stream().filter(id -> !waiting.containsKey(id)).count());
					row(out, "fileSha256", EXACT_OPENINGS, digest(output.resolve(EXACT_OPENINGS)));
				}
				row(out, "stockOpeningRule", stockDamage ? "CALIBRATED_FIRST_ROLL_AND_STOCK_DAMAGE_SETTLEMENT/1"
					: "CALIBRATED_FIRST_ROLL_WITH_ZERO_DAMAGE_SETTLEMENT/1");
				if (stockDamage)
				{
					row(out, "stockDamageCalibration", args[28]);
					if (historicalDamage) { row(out, "stockDamageTrainer", args[29]); }
					row(out, "stockDamageShapes", damageShapes.stream().sorted().map(Enum::name).collect(java.util.stream.Collectors.joining(",")));
				}
				if (pvp)
				{
					row(out, "pvpStockDamageProof", request[tail + 2], request[tail + 3]);
					row(out, "pvpStockCandidates", pvpOpeningCandidates.size());
					row(out, "pvpStockOpenings", pvpOpeningCandidates.stream().filter(id -> !waiting.containsKey(id)).count());
				}
				row(out, "fileSha256", STOCK_OPENINGS, digest(output.resolve(STOCK_OPENINGS)));
			}
			if (discovery != null)
			{
				row(out, "discoveryCohorts", digest(output.resolve(AcademyDiscoveryCohorts072.SUMMARY)));
				row(out, "discoveryEvaluator", AcademyCampaign.trainerPin());
				row(out, "historicalPassiveTrainer", passiveTrainer);
			}
			row(out, "qualifiedFullCourseEta", "UNAVAILABLE");
			row(out, "plannerNanos", System.nanoTime() - started);
			for (String file : List.of(BATCH, SHARDS)) { row(out, "fileSha256", file, digest(output.resolve(file))); }
		}
		Files.move(summary, output.resolve("summary.tsv"), java.nio.file.StandardCopyOption.ATOMIC_MOVE);
		System.out.printf("ACADEMY_NATIVE_WORK_WAVE eligible=%d->%d firstOrders=%d preparedRank=%d retainedPartial=%d scheduledPartial=%d%n",
			control, candidate - stockComplete, jobs, prepared, preserved, partial);
	}

	private static int settleStockOpenings(int shard, AcademyProgram070.CandidateSlice slice, List<String> eligible, Set<String> excluded,
		Map<String, String> waiting, Map<String, AcademyBasicFixtureFamily072.OpeningBoundary> candidates,
		Map<String, AcademyBasicFixtureFamily072.ExactOpening> equivalents, Map<String, AcademyCampaign.Recipe> anchors,
		AcademyHitFamilyFit072 rolls, Set<AcademyStockDamageCalibration072.Shape> damageShapes,
		Map<String, RankOrder> ranks, BufferedWriter work, BufferedWriter exactWork) throws IOException
	{
		int completed = 0;
		for (String id : eligible)
		{
			var boundary = candidates.get(id);
			final var equivalent = equivalents.get(id);
			if (boundary == null && (equivalent == null || !anchors.containsKey(equivalent.anchor()))) { continue; }
			final var objective = AcademyObjectivePlan.decode(id);
			final var recipe = slice.target().fixtures().get(objective.fixturePin());
			if (equivalent != null)
			{
				final var anchor = candidates.get(equivalent.anchor());
				if (!sameExactOpening(recipe, anchors.get(equivalent.anchor()), equivalent.henna())
					|| !anchor.representative().equals(waiting.get(id))) { continue; }
				boundary = new AcademyBasicFixtureFamily072.OpeningBoundary(objective.fixturePin(), anchor.representative(),
					equivalent.family(), equivalent.forecast(), anchor.band(), anchor.products());
			}
			require(recipe != null && !recipe.holdout() && objective.blindFixturePin().isEmpty() && objective.selector().isEmpty()
				&& boundary.fixture().equals(objective.fixturePin()) && objective.matchesFixture(recipe) && !excluded.contains(id),
				"exact fresh opening fixture");
			final var calibration = openingRolls(objective, recipe, boundary, rolls, damageShapes, ranks.get(id));
			if (calibration == null) { continue; }
			require(Objects.equals(waiting.remove(id), boundary.representative()) && excluded.add(id),
				"replace only the applicable shared discovery with its complete stock obligation");
			row(work, shard, id, boundary.fixture(), boundary.representative(), boundary.family(), boundary.forecast(),
				calibration.plan(), calibration.nativeEvidence(), calibration.inputScope(),
				boundary.dealsDamage() ? String.join(",", new java.util.TreeSet<>(boundary.products())) : "HIT,CRITICAL,CONTACT,MISS", "NONE");
			if (equivalent != null)
			{
				final var anchor = candidates.get(equivalent.anchor());
				row(exactWork, id, boundary.fixture(), equivalent.anchor(), anchor.fixture(), equivalent.family(), equivalent.forecast(),
					equivalent.proof(), anchor.family(), anchor.forecast(), "NONE");
			}
			completed++;
		}
		return completed;
	}

	private static Map<String, AcademyCampaign.Recipe> certifiedAnchors(Path programme, String index,
		Map<String, AcademyBasicFixtureFamily072.ExactOpening> equivalents, Map<String, AcademyBasicFixtureFamily072.OpeningBoundary> candidates,
		AcademyHitFamilyFit072 rolls, Set<AcademyStockDamageCalibration072.Shape> shapes) throws IOException
	{
		if (equivalents.isEmpty()) { return Map.of(); }
		final var requested = equivalents.values().stream().map(AcademyBasicFixtureFamily072.ExactOpening::anchor)
			.collect(java.util.stream.Collectors.toUnmodifiableSet());
		final var anchors = new HashMap<String, AcademyCampaign.Recipe>();
		final var baseline = AcademyProgram070.visitDriverRecipes(programme, objective -> requested.contains(objective.id()), (objective, recipe) ->
		{
			if (!requested.contains(objective.id())) { return; }
			final var direct = candidates.get(objective.id());
			require(recipe != null && direct.fixture().equals(objective.fixturePin()) && objective.matchesFixture(recipe),
				"same exact stock anchor");
			if (openingRolls(objective, recipe, direct, rolls, shapes, null) != null) { anchors.put(objective.id(), recipe); }
		});
		require(baseline.index().equals(index), "same stock opening anchor catalogue");
		return anchors;
	}

	private static boolean sameExactOpening(AcademyCampaign.Recipe recipe, AcademyCampaign.Recipe anchor, boolean henna)
	{
		if (recipe == null || anchor == null || recipe.setup() == null || !recipe.arena().equals(anchor.arena())
			|| recipe.durationSeconds() != anchor.durationSeconds()
			|| !java.util.Arrays.equals(recipe.leftClasses(), anchor.leftClasses()) || !recipe.setup().npcs().equals(anchor.setup().npcs()))
		{ return false; }
		if (henna)
		{
			return AcademyActors.detachedDyeFixture(recipe) && AcademyActors.detachedDyeFixture(anchor)
				&& recipe.setup().left().getFirst().gear().pieces().isEmpty() && anchor.setup().left().getFirst().gear().pieces().isEmpty();
		}
		if (!AcademyActors.detachedAugmentFixture(recipe) || !AcademyActors.detachedAugmentFixture(anchor)) { return false; }
		final var item = recipe.setup().left().getFirst().gear().pieces().getFirst();
		final var base = anchor.setup().left().getFirst().gear().pieces().getFirst();
		return item.id() == base.id() && item.enchant() == base.enchant() && item.attributes().equals(base.attributes());
	}

	private static AcademyHitFamilyFit072.OpeningRollProof openingRolls(AcademyObjectivePlan.Objective objective,
		AcademyCampaign.Recipe recipe, AcademyBasicFixtureFamily072.OpeningBoundary boundary, AcademyHitFamilyFit072 rolls,
		Set<AcademyStockDamageCalibration072.Shape> damageShapes, RankOrder ranks) throws IOException
	{
		final boolean pvp = objective.domain() == 'p';
		final var gear = recipe.setup().left().getFirst().gear();
		if (!pvp && (!recipe.setup().statuses().isEmpty()
			|| gear != null && (gear.shot() != AcademyScenarioSpec.Shot.NONE || !gear.supplies().isEmpty())))
		{ return null; }
		if (boundary.dealsDamage())
		{
			final var shape = AcademyStockDamageCalibration072.shape(objective, AcademyBasicAttackModel.plan(objective, recipe).route());
			if (shape == null || !damageShapes.contains(shape) || shape != AcademyStockDamageCalibration072.shape(objective, boundary)
				|| !(pvp ? AcademyStockDamageCalibration072.pvpApplicable(objective, recipe, ranks, true)
					: AcademyStockDamageCalibration072.ordinary(objective, recipe))) { return null; }
		}
		final var proof = rolls.completeOpeningRolls(objective, recipe);
		return proof != null && (!pvp || AcademyStockDamageCalibration072.pvpShotReserve(objective, recipe)) ? proof : null;
	}

	private static HashMap<String, AcademyPassivePaperdoll072.Opening> passiveSupplement(Path path, String pin, String frontier,
		String catalogue, String index, String environment, String trainer) throws IOException
	{
		final var mode = AcademyPassivePaperdoll072.Mode.REMAINING;
		final var proof = manifest(path, pin, mode.schema);
		require(field(proof, "inputQueue").equals(frontier) && field(proof, "trainer").equals(trainer),
			"same pinned frontier and trainer for complete passive work");
		return new HashMap<>(AcademyPassivePaperdoll072.read(path, pin, index, catalogue, environment, mode));
	}

	private static Set<String> supplementalExclusions(AcademyProgram070.CandidateSlice slice, Set<String> sealed, List<String> eligible,
		Map<String, AcademyPassivePaperdoll072.Opening> remaining) throws IOException
	{
		final var added = new HashSet<String>();
		for (String id : eligible)
		{
			final var fact = remaining.remove(id);
			if (fact == null) { continue; }
			final var objective = AcademyObjectivePlan.decode(id);
			final var recipe = slice.target().fixtures().get(fact.fixture());
			final var rank = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
			require(objective.selector().isEmpty() && objective.firstRank() < 100 && AcademyFactorizedPlan.passiveFixture(objective, recipe)
				&& objective.matchesFixture(recipe) && (AcademyPassiveStats.traitDefinition(rank)
					|| !AcademyPassiveStats.program(rank).isEmpty()), "complete stock calculator applies to the same original passive recipe");
			added.add(id);
		}
		added.addAll(sealed);
		return added;
	}

	private static Frontier readFrontier(Path path, List<String> fields, int shards) throws IOException
	{
		final List<List<String>> nativeIds = new ArrayList<>();
		final List<Set<String>> stockIds = new ArrayList<>();
		for (int i = 0; i < shards; i++) { nativeIds.add(new ArrayList<>()); stockIds.add(new HashSet<>()); }
		try (var in = reader(table(path, fields, NATIVE)))
		{
			header(in, "shard", "objective", "phase", "openingWork");
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				require(f.length == 4, "native frontier row");
				nativeIds.get(Integer.parseInt(f[0])).add(f[1]);
			}
		}
		final var unique = new HashSet<String>();
		try (var in = reader(table(path, fields, MODEL)))
		{
			header(in, "shard", "driver", "fixture", "proof", "acquisitionLaw", "acquisitionProof");
			for (String line; (line = in.readLine()) != null;)
			{
				final String[] f = line.split("\t", -1);
				require(f.length == 6 && unique.add(f[1]) && f[3].matches("[a-f0-9]{64}")
					&& (f[4].equals("-") && f[5].equals("-") || f[4].matches("[a-f0-9]{64}") && f[5].equals(field(fields, "acquisitionNativeProof")))
					&& AcademyObjectivePlan.decode(f[1]).fixturePin().equals(f[2]), "qualified model exclusion row");
				stockIds.get(Integer.parseInt(f[0])).add(f[1]);
			}
		}
		return new Frontier(nativeIds, stockIds);
	}

	static Map<String, RankOrder> readRanks(Path path, List<String> fields) throws IOException
	{
		final var orders = new HashMap<String, RankOrder>();
		try (var in = reader(table(path, fields, "conditioned-discovery.tsv.gz")))
		{
			header(in, "driver", "fixture", "priorOpeningWork", "acquisitionInputs", "orderedLaws", "leastRankSuccessPerOriginalStart",
				"probeSeed", "courseCredit");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 8 && f[7].equals("NONE") && AcademyObjectivePlan.decode(f[0]).fixturePin().equals(f[1]),
					"exact conditioned route without receipt credit");
				final var laws = List.of(f[4].split(",", -1));
				final double successUpperBound = Double.parseDouble(f[5]);
				require(laws.stream().allMatch(law -> law.matches("[a-f0-9]{64}"))
					&& successUpperBound > 0 && successUpperBound <= 1
					&& orders.putIfAbsent(f[0], new RankOrder(f[1], f[3], laws, successUpperBound)) == null, "one sealed rank order per fixture");
			}
		}
		require(orders.size() == Integer.parseInt(field(fields, "sameCombatRowsWithPreparedRank")), "all qualified prepared routes");
		return orders;
	}

	record PreparedJob(Job job, String inputs, List<String> laws) { }

	static Map<String, PreparedJob> preparedJobs(Path path, String pin, String conditioned, String index, String environment,
		Set<String> wanted) throws IOException
	{
		final var fields = manifest(path, pin, SCHEMA);
		require(field(fields, "conditioned").equals(conditioned) && field(fields, "index").equals(index)
			&& field(fields, "environment").equals(environment) && field(fields, "nativeReceipts").equals("0"),
			"same reserved wave and evidence inputs");
		final var result = new HashMap<String, PreparedJob>();
		try (var in = reader(table(path, fields, BATCH)))
		{
			header(in, "shard", "job", "driver", "phase", "initialState", "rankInputs", "rankLaws", "nativeCourseCredit");
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == 8 && f[7].equals("NONE"), "reserved worker order");
				if (!wanted.contains(f[2])) { continue; }
				final var objective = AcademyObjectivePlan.decode(f[2]);
				final var job = Job.decode(AcademyContinuation.unfield(f[1]));
				require(f[4].equals("PREPARED_RANK") && f[3].equals("FIT") && job.phase() == Phase.FIT && job.round() == 0
					&& objective.component() && objective.blindFixturePin().isEmpty() && !job.recipe().holdout()
					&& job.objectiveId().equals(f[2]) && objective.matchesFixture(job.recipe())
					&& result.putIfAbsent(f[2], new PreparedJob(job, f[5], List.of(f[6].split(",", -1)))) == null,
					"only the prepared job selected in the first FIT wave");
			}
		}
		require(result.keySet().equals(wanted), "all requested prepared worker orders present");
		return result;
	}

	private static void validateStock(AcademyProgram070.CandidateSlice slice, Set<String> excluded) throws IOException
	{
		require(slice.target().drivers().containsAll(excluded), "stock facts belong to this original shard");
		for (String id : excluded)
		{
			final var objective = AcademyObjectivePlan.decode(id);
			final var recipe = slice.target().fixtures().get(objective.fixturePin());
			require(AcademyFactorizedPlan.passiveFixture(objective, recipe) && objective.matchesFixture(recipe), "same exact passive fixture");
		}
	}

	private AcademyNativeWorkWave072() { }
}
