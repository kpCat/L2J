package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.digest;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.reader;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.require;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.table;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Execution;
import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Stage;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Phase;

/** Reuse only the exact component of an initial member. The independent native audit never issues course credit. */
final class AcademySupplementTransfer072
{
	private static final String FAMILY = "e397409fb472aaf6c0a7a235370dd4885dfbdbf93774b389811e3794e36e11c2";
	private static final String OUTCOMES = "70819dd3cee33fe4296cd380848868bb0752296742d5482e32ace6564032e646";
	private static final int PER_DOMAIN = 3;

	record Proof(String unit, String work, String contract, String boundary, String evidence)
	{
		boolean reusable()
		{
			return switch (work)
			{
				case "APPLICABILITY", "PRIVATE_EXECUTOR" -> boundary.equals("ACCEPTED");
				case "MECHANICAL_LAW" -> boundary.equals("COHORT_CALIBRATED");
				default -> false;
			};
		}
	}

	record Member(String driver, String fixture, Set<String> dependencies)
	{
		boolean reuses(String id, String scene, Proof proof)
		{
			return driver.equals(id) && fixture.equals(scene) && dependencies.contains(proof.unit()) && proof.reusable();
		}

		/** Subtract proven components only. Unscheduled obligations and failed panels survive intact. */
		Set<String> remaining(String id, String scene, Map<String, Proof> decisions)
		{
			final var pending = new HashSet<>(dependencies);
			pending.removeIf(unit -> {
				final var proof = decisions.get(unit);
				return proof != null && unit.equals(proof.unit()) && reuses(id, scene, proof);
			});
			return Set.copyOf(pending);
		}
	}

	private record Prediction(Job job, Proof proof) { }

	private static Map<String, Proof> proofs(Path program, Path bank, List<String> summary) throws IOException
	{
		final Path path = AcademyCampaign.plain(program.resolve("family-outcomes-" + FAMILY + ".tsv"));
		require(digest(path).equals(OUTCOMES), "sealed family decisions");
		final var lines = Files.readAllLines(path);
		final var header = lines.getFirst().split("\t");
		require(header[1].equals(FAMILY) && header[5].equals(AcademySupplement072.PLAN)
			&& digest(AcademyCampaign.plain(program.resolve("family-panels-" + FAMILY + ".tsv"))).equals(header[2]), "same panels and plan");
		final var rows = new HashMap<String, String[]>();
		for (String line : lines.subList(2, lines.size()))
		{
			final var f = line.split("\t");
			require(rows.put(f[0], f) == null, "unique outcome");
		}
		final var result = new TreeMap<String, Proof>();
		try (var input = reader(table(bank, summary, "initial-units.tsv")))
		{
			for (String line; (line = input.readLine()) != null;)
			{
				final var unit = line.split("\t");
				final var f = rows.get(unit[0]);
				if (f == null || !unit[6].equals("FIT")) { continue; }
				final var proof = new Proof(f[0], unit[1], unit[2], f[2], f[3]);
				require(!proof.reusable() || f[1].equals("BLIND") && f[7].equals("STOCK")
					&& List.of(f[3], f[4], f[5], f[6]).stream().allMatch(pin -> pin.matches("[a-f0-9]{64}")), "three independent stages");
				result.put(f[0], proof);
			}
		}
		require(result.size() == rows.size(), "all family decisions bound to the plan");
		return result;
	}

	private static String contract(char domain) { return "dispatch/" + domain + "/BASIC_OR_SCENE/BASIC_OR_SCENE/executor/ACTOR"; }

	static final String AUDIT = "271de43e1cd1467b7a191cbb11b5ae7abece0c787f7bab0032bb749ed1643704";
	static final String BOUNDARY = "8127670ec7c59b623fdc73a55e1268b63433710f4f7a2dffa8e3293a4f25acc5";
	static final String PVE = "a24790c4e6650590150514df24888e5879aca8d576bbe4745731dd5ed0be884b";
	static final String PVP = "c05a71afbcac97db4099ada1cf1ee81ae00a26578af4e590ada6a447a2610a94";

	static String transferHeader(String engine)
	{
		return "ACADEMY_COMPONENT_PASS_072/1\t" + BOUNDARY + "\t" + engine + "\t" + AUDIT + "\tNO_COURSE_CREDIT_FOR_SCREENING\n";
	}

	/** Freeze only the missing native work. Existing applicability witnesses are never run as new lessons. */
	public static void main(String[] args) throws Exception
	{
		final var program = AcademyCampaign.plain(Path.of(args[0]));
		final var bank = AcademyCampaign.plain(Path.of(args[1]));
		final var previous = AcademyFactorizedPlan.ownedRun(Path.of(args[2]));
		final var output = AcademyFactorizedPlan.ownedRun(Path.of(args[3]));
		final var summary = AcademyPassiveFamily072.manifest(bank, AcademySupplement072.PLAN, AcademyInitialCurriculum072.SCHEMA);
		final var decisions = proofs(program, bank, summary);
		require(digest(AcademyCampaign.plain(previous.resolve("transfer.result.tsv"))).equals(AUDIT)
			&& digest(AcademyCampaign.plain(previous.resolve("transfer.residual.tsv"))).equals(
				"fc17a5bd54ff2989c1117e1db12db15676cbbe8a59ddea4473604cc63458a69c"), "six independently audited transfers");
		final var used = new HashSet<String>();
		for (String line : Files.readAllLines(table(bank, summary, "initial-orders.tsv"))) { used.add(line.split("\t")[3]); }
		for (String line : Files.readAllLines(table(bank, summary, "issued-fixtures.tsv"))) { used.add(line.split("\t")[0]); }
		try (var plans = Files.newDirectoryStream(previous, "*.plan.tsv"))
		{
			for (var plan : plans)
			{
				final var body = CombatTrainingCourseLedger.checked(Files.readString(AcademyCampaign.plain(plan)));
				for (String row : body.lines().toList())
				{
					final int pin = row.indexOf('^');
					if (pin >= 0) { used.add(row.substring(pin + 1, pin + 65)); }
				}
			}
		}
		final var candidates = new HashMap<String, Member>();
		try (var input = reader(table(bank, summary, "initial-members.tsv.gz")))
		{
			input.readLine();
			for (String row; (row = input.readLine()) != null;)
			{
				if (!row.contains(PVE) && !row.contains(PVP)) { continue; }
				final var f = row.split("\t");
				if (used.contains(f[1]) || f[2].equals("PRESERVE_NATIVE_HISTORY") || !f[3].equals("MECHANICAL_PROGRAM")
					|| !f[7].equals("NONE") || AcademyInitialCurriculum072.stage(f[1]) != Stage.FIT) { continue; }
				candidates.put(f[0], new Member(f[0], f[1], Set.copyOf(List.of(f[6].split(",")))));
			}
		}
		final var catalogue = AcademyProgram070.candidateCatalogue(program, BOUNDARY);
		final var text = new StringBuilder(transferHeader(AcademyCampaignWorker.SERVITOR_ENGINE));
		for (int shard : List.of(136, 137))
		{
			final var slice = catalogue.slice(shard);
			require(slice.trials().isEmpty(), "fresh component shard");
			final var counts = new HashMap<Character, Integer>();
			for (String id : slice.target().drivers())
			{
				final var member = candidates.get(id);
				if (member == null) { continue; }
				final var o = AcademyObjectivePlan.decode(id);
				final var recipe = slice.target().fixtures().get(o.fixturePin());
				if (recipe == null || recipe.holdout() || recipe.setup() == null || !recipe.setup().statuses().isEmpty()
					|| !recipe.setup().encounter().equals("ordinary") || !o.matchesFixture(recipe) || !o.fixturePin().equals(Job.fixturePin(recipe))
					|| !AcademyInitialEffectOutcome072.directObjective(o) || o.leftSize() != 1 || o.rightSize() != 1 || o.distance() > 50
					|| o.level() < 40 || counts.getOrDefault(o.domain(), 0) >= 4) { continue; }
				final String inherited = o.domain() == 'o' ? PVE : PVP;
				final var proof = decisions.get(inherited);
				final var pending = member.remaining(id, o.fixturePin(), decisions);
				if (!member.reuses(id, o.fixturePin(), proof) || !proof.contract().equals(contract(o.domain()))
					|| !pending.contains(AcademySupplement072.BASIC) || !used.add(o.fixturePin())) { continue; }
				text.append(shard).append('\t').append(slice.catalogue()).append('\t').append(id).append('\t').append(inherited).append('\n');
				counts.merge(o.domain(), 1, Integer::sum);
			}
			System.out.println("TRANSFER_SHARD " + shard + " " + counts);
			require(counts.equals(Map.of('o', 4, 'p', 4)), "balanced fresh component selection");
		}
		AcademyProgram070.candidateCatalogue(program, BOUNDARY);
		AcademyCourseStorage.seal(output.resolve("component.pass.tsv"), text.toString(), 32768);
		System.out.println("TRANSFER_PASS " + PhantomCombatScenarioGenerator.digest(text.toString()));
	}

	static void run(Path output, Path program, Path bank, List<String> summary, String index, boolean replay) throws Exception
	{
		final var proofs = proofs(program, bank, summary);
		final var used = new HashSet<String>();
		for (String line : Files.readAllLines(table(bank, summary, "initial-orders.tsv"))) { used.add(line.split("\t")[3]); }
		for (String line : Files.readAllLines(table(bank, summary, "issued-fixtures.tsv"))) { used.add(line.split("\t")[0]); }
		final var candidates = new HashMap<String, Member>();
		final var counts = new TreeMap<String, Integer>();
		final var outstanding = new TreeMap<String, Integer>();
		int total = 0, partial = 0, blocked = 0, blockedBasic = 0, complete = 0;
		try (var input = reader(table(bank, summary, "initial-members.tsv.gz")))
		{
			input.readLine();
			for (String line; (line = input.readLine()) != null;)
			{
				final var f = line.split("\t");
				require(f[7].equals("NONE"), "separate course accounting");
				total++;
				if (f[3].equals("ORIGINAL_BLIND")) { continue; }
				final var member = new Member(f[0], f[1], Set.copyOf(List.of(f[6].split(","))));
				final var pending = member.remaining(f[0], f[1], proofs);
				int inherited = 0;
				boolean failed = false, dispatch = false;
				for (String key : member.dependencies())
				{
					final var proof = proofs.get(key);
					if (proof == null) { continue; }
					if (pending.contains(key))
					{
						outstanding.merge(key, 1, Integer::sum);
						failed = true;
						if (key.equals(AcademySupplement072.BASIC)) { blockedBasic++; }
						continue;
					}
					counts.merge(key, 1, Integer::sum);
					inherited++;
					dispatch |= proof.contract().equals(contract('o')) || proof.contract().equals(contract('p'));
				}
				if (inherited > 0)
				{
					if (inherited == member.dependencies().size()) { complete++; }
					else { partial++; }
				}
				if (failed) { blocked++; }
				if (dispatch && !used.contains(f[1]) && AcademyInitialCurriculum072.stage(f[1]) == Stage.BLIND)
				{ candidates.put(f[0], member); }
			}
		}
		final var list = new ArrayList<Prediction>();
		final var classes = Map.of('o', new HashSet<Integer>(), 'p', new HashSet<Integer>());
		final var baseline = AcademyProgram070.visitDriverRecipes(program, o -> candidates.containsKey(o.id()), (o, recipe) -> {
			if (recipe == null || recipe.holdout() || recipe.setup() == null || !recipe.setup().statuses().isEmpty()
				|| !AcademyInitialComposition072.ordinaryScene(recipe.setup()) || !AcademyInitialEffectOutcome072.directObjective(o)
				|| o.leftSize() != 1 || o.rightSize() != 1 || o.distance() > 50 || o.level() < 40
				|| !classes.containsKey(o.domain()) || classes.get(o.domain()).size() >= PER_DOMAIN
				|| !o.matchesFixture(recipe) || !o.fixturePin().equals(Job.fixturePin(recipe))) { return; }
			final var member = candidates.get(o.id());
			for (String key : member.dependencies())
			{
				final var proof = proofs.get(key);
				if (proof == null || !proof.contract().equals(contract(o.domain())) || !member.reuses(o.id(), o.fixturePin(), proof)) { continue; }
				if (used.contains(o.fixturePin()) || !classes.get(o.domain()).add(o.professions().getFirst())) { return; }
				used.add(o.fixturePin());
				final long seed = AcademyInitialCurriculum072.orderSeed(index, Stage.BLIND, Execution.PRIMITIVE, o.fixturePin(), o.id(), 0);
				list.add(new Prediction(new Job(0, 0, 0, false, Job.schedule(recipe, seed, o.domain() == 'p' ? 24 : 12, true, false),
					Phase.BLIND_EFFECT, o.id()), proof));
				return;
			}
		});
		require(baseline.index().equals(index) && list.size() == 2 * PER_DOMAIN, "complete independent dispatch sample " + classes);
		final var plan = new StringBuilder("ACADEMY_TRANSFER_AUDIT/1\t" + index + "\t" + OUTCOMES + "\tNO_COURSE_CREDIT\n");
		for (var prediction : list)
		{
			plan.append(prediction.proof().unit()).append('\t').append(prediction.proof().evidence()).append('\t')
				.append(prediction.job().encode()).append('\n');
		}
		final var path = output.resolve("transfer.plan.tsv");
		require(!replay || Files.isRegularFile(path), "missing predictions");
		AcademyCourseStorage.seal(path, CombatTrainingCourseLedger.seal(plan.toString()), 1024 * 1024);
		final String scope = digest(path);
		final var report = new StringBuilder("ACADEMY_TRANSFER_RESULT/1\t" + scope + "\n");
		int matched = 0;
		for (var prediction : list)
		{
			final var job = prediction.job();
			final var o = AcademyObjectivePlan.decode(job.objectiveId());
			final var receipt = output.resolve("transfer-" + o.fixturePin() + ".tsv");
			if (!Files.exists(receipt))
			{
				require(!replay, "missing transfer receipt");
				Files.createFile(output.resolve(o.fixturePin() + ".claim"));
				final var result = AcademyScenario066.observeInitialPrimitive(job.recipe(), o);
				AcademyCourseStorage.seal(receipt, CombatTrainingCourseLedger.seal(AcademyCampaignWorker.encode(scope, job, result)), 1024 * 1024);
			}
			final var result = AcademyCampaignWorker.decode(CombatTrainingCourseLedger.checked(Files.readString(AcademyCampaign.plain(receipt))), scope, job);
			final var m = result.metrics();
			final var opening = result.opening();
			final boolean ok = result.outcome().equals("MEASURED") && opening != null && !opening.compared()
				&& opening.skillId() == o.first() && AcademyKnowledge.validComponentContext(opening.relation())
				&& result.atoms().stream().anyMatch(atom -> atom.handler().equals("BasicAttack") && atom.phase().equals("HIT")
					&& atom.skillId() == o.first() && atom.rank() == o.firstRank()
					&& atom.ownerId() == m.getOrDefault("primitiveOwnerId", -1d) && atom.sourceId() == atom.ownerId()
					&& atom.ownerEpoch() == m.getOrDefault("primitiveOwnerEpoch", -1d)
					&& atom.instanceId() == m.getOrDefault("primitiveInstanceId", -1d)
					&& atom.targetId() == m.getOrDefault("primitiveTargetId", -1d) && atom.skillId() == 0);
			if (ok) { matched++; }
			report.append(o.id()).append('\t').append(digest(receipt)).append('\t').append(ok).append('\n');
			System.out.println("DISPATCH " + o.id() + " " + result.outcome() + " " + ok);
		}
		final String stats = String.join("\t", "COVERAGE", index, OUTCOMES, Integer.toString(proofs.size()), Integer.toString(counts.size()),
			Integer.toString(total), Integer.toString(partial), Integer.toString(complete), Integer.toString(blocked),
			Integer.toString(blockedBasic), Integer.toString(matched), Integer.toString(list.size()));
		System.out.println(stats);
		report.append(stats).append('\n');
		require(!replay || Files.isRegularFile(output.resolve("transfer.result.tsv")), "missing transfer result");
		AcademyCourseStorage.seal(output.resolve("transfer.result.tsv"), CombatTrainingCourseLedger.seal(report.toString()), 1024 * 1024);
		require(matched == list.size(), "unconfirmed transfer, abstain");

		// One row per root cause, not one new experiment for every dependent member.
		// The index refers to the original membership table. No policy is published.
		final var residual = new StringBuilder("ACADEMY_FAMILY_RESIDUAL/1\t" + index + "\t" + AcademySupplement072.PLAN + "\t"
			+ OUTCOMES + "\t" + digest(output.resolve("transfer.result.tsv")) + "\tNO_COURSE_CREDIT\n");
		residual.append("decision\tunit\tmembers\twork\tboundary\tevidence\tcontract\n");
		for (var entry : proofs.values().stream().sorted(Comparator.comparingInt((Proof proof) ->
			outstanding.getOrDefault(proof.unit(), 0)).reversed().thenComparing(Proof::unit)).toList())
		{
			final boolean reuse = entry.reusable();
			residual.append(reuse ? "REUSE_COMPONENT" : "NEEDS_EVIDENCE").append('\t').append(entry.unit()).append('\t')
				.append((reuse ? counts : outstanding).getOrDefault(entry.unit(), 0)).append('\t').append(entry.work()).append('\t')
				.append(entry.boundary()).append('\t').append(entry.evidence()).append('\t').append(entry.contract()).append('\n');
		}
		AcademyCourseStorage.seal(output.resolve("transfer.residual.tsv"), CombatTrainingCourseLedger.seal(residual.toString()), 1024 * 1024);
	}
}
