package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** A frozen native donor with counterexamples for private fixture placement. No fixture result is published. */
public final class AcademyFamilyTransfer071Checks
{
	public static void main(String[] args) throws Exception
	{
		if (args.length == 3 && args[0].equals("--native-consumer"))
		{
			try { nativeConsumer(Path.of(args[1]), Path.of(args[2])); }
			finally { ThreadPool.shutdown(); }
			return;
		}
		final Path source = Path.of(args[0]);
		final String generation = read(source.resolve("staged.tsv"), 129).strip();
		final var stock = AcademyCampaign.Manifest.parse(read(source.resolve("manifest.tsv"), AcademyCampaign.MANIFEST_LIMIT)).stockPin();
		final var baseline = AcademyKnowledge.load(source.resolve("generations").resolve(generation), stock);
		final var rows = new ArrayList<AcademyKnowledge.ComponentEstimate>();
		baseline.forEachComponent(rows::add);
		final var nativeDonor = rows.stream().filter(row -> row.feature().startsWith("K@3:3@0:5@")
			&& row.feature().contains("@NPC:20119:") && row.feature().endsWith("!0:GENERAL:PhysicalDamage:INSTANT:HP:TARGET"))
			.findFirst().orElseThrow();
		final String target = nativeDonor.feature().replace("@NPC:20119:", "@NPC:20120:");
		final var profile = new AcademyFamilyTransfer071.Profile(3, "ANIMAL", "FIGHTER", 81, 39, 32, 40, false, 0, List.of(28), List.of("4408:1"));
		final var otherRace = new AcademyFamilyTransfer071.Profile(3, "HUMANOID", "FIGHTER", 81, 39, 32, 40, false, 0, List.of(28), List.of("4408:1"));
		final var otherModifier = new AcademyFamilyTransfer071.Profile(3, "ANIMAL", "FIGHTER", 81, 39, 32, 40, false, 0, List.of(28), List.of("4408:2"));
		final var family = new AcademyFamilyTransfer071(baseline, npc -> npc == 20119 || npc == 20120 ? profile : null);
		final var counter = new AcademyFamilyTransfer071(baseline, npc -> npc == 20119 ? profile : npc == 20120 ? otherRace : null);
		final var passive = new AcademyFamilyTransfer071(baseline, npc -> npc == 20119 ? profile : npc == 20120 ? otherModifier : null);
		final String selector = AcademyObjectivePlan.componentSelector("0:GENERAL:PhysicalDamage:INSTANT:HP:TARGET");
		final var objective = AcademyObjectivePlan.decode("n0_0_5_5_3_3_3_3_22_sword@o11^" + "a".repeat(64) + "~" + selector);
		final var setup = new AcademyScenarioSpec(List.of(new AcademyScenarioSpec.Actor(5, "ordinary")), List.of(),
			List.of(new AcademyScenarioSpec.Npc(20120, 3)));
		final var recipe = new AcademyCampaign.Recipe("coliseum", new int[] { 0 }, new int[0], 5, 1, 11L, "ordinary", 12, false, 11L, setup);
		final var holdout = new AcademyCampaign.Recipe("coliseum", new int[] { 0 }, new int[0], 5, 1, 11L, "ordinary", 12, true, 11L, setup);
		final List<Double> observations = Collections.nCopies(24, nativeDonor.change());
		final var proposal = family.candidate(objective, recipe, target, observations);
		if (proposal == null || !proposal.donor().equals(nativeDonor) || !proposal.rule().matches("[a-f0-9]{64}"))
		{ throw new AssertionError("The frozen native donor must propose an estimate for the matched NPC family"); }
		if (family.candidate(objective, recipe, target, observations.subList(0, 23)) != null
			|| family.candidate(objective, holdout, target, observations) != null
			|| family.candidate(objective, recipe, target.replace("K@3:3", "K@3:4"), observations) != null
			|| family.candidate(objective, recipe, target.replace("@0:5@", "@0:6@"), observations) != null
			|| family.candidate(objective, recipe, target, Collections.nCopies(24, nativeDonor.change() - 15d)) != null
			|| counter.candidate(objective, recipe, target, observations) != null
			|| passive.candidate(objective, recipe, target, observations) != null)
		{ throw new AssertionError("Rank, actor level, profile and observed FIT support are mandatory transfer boundaries"); }
		System.out.println("ACADEMY_071_FAMILY_CHECK_OK nativeDonor=1 candidateFixture=1 acceptedTransfers=0 counterexamples=7");
		if (args.length == 2)
		{
			try { stockProfiles(Path.of(args[1]), stock); }
			finally { ThreadPool.shutdown(); }
		}
	}

	private static void nativeConsumer(Path archive, Path measured) throws Exception
	{
		final Path root = AcademyCampaign.owned(measured);
		final Path nativeStore = AcademyCampaign.plain(root.resolve("academy-campaign-bench-warm/durable"));
		final String raw = read(nativeStore.resolve("manifest.tsv"), AcademyCampaign.MANIFEST_LIMIT);
		final var manifest = AcademyCampaign.Manifest.parse(raw);
		if (!AcademyBenchmark071.privateRun(root) || !manifest.trainer().equals(AcademyCampaign.trainerPin())
			|| !Path.of(".").toRealPath().equals(manifest.stock()))
		{ throw new AssertionError("The consumer probe must use the measured private estate"); }
		final var durable = new AcademyCourseStorage(nativeStore, false);
		final var request = read(durable.reservation(0), Job.REQUEST_LIMIT).lines().toList();
		final Job job = Job.decode(request.get(1));
		if (request.size() != 2 || !request.getFirst().equals(digest(raw)) || !AcademyCampaignWorker.decode(read(durable.result(0),
			AcademyCampaign.RESULT_LIMIT), digest(raw), job).outcome().equals("MEASURED"))
		{ throw new AssertionError("Expected the verified native Power Strike scene"); }
		final Path source = AcademyCampaign.plain(archive);
		final String generation = read(source.resolve("staged.tsv"), 129).strip();
		if (!generation.matches("[a-f0-9]{64}\\.academy")) { throw new AssertionError("Invalid donor generation pin"); }
		final var model = AcademyKnowledge.load(source.resolve("generations").resolve(generation), manifest.stockPin());
		final var observed = new ArrayList<AcademyKnowledge.ComponentEstimate>();
		model.forEachComponent(observed::add);
		final var donor = observed.stream().filter(row -> row.feature().startsWith("K@3:3@0:5@")
			&& row.feature().contains("@NPC:20119:") && row.feature().endsWith("!0:GENERAL:PhysicalDamage:INSTANT:HP:TARGET"))
			.findFirst().orElseThrow();
		AcademyActors.bootstrap(manifest.stock(), manifest.geo());
		final var baseline = AcademyActors.idleBaseline();
		final var profile = AcademyFamilyTransfer071.stock(20119);
		if (profile == null || profile.equals(AcademyFamilyTransfer071.stock(20120)))
		{ throw new AssertionError("Expected distinct stock Elder Fox and Wolf profiles"); }
		final int peer = NpcData.getInstance().getAllNpcOfClassType("Monster").stream().mapToInt(npc -> npc.getId())
			.filter(id -> id != 20119 && profile.equals(AcademyFamilyTransfer071.stock(id)))
			.filter(id -> observed.stream().noneMatch(row -> row.feature().equals(donor.feature().replace("@NPC:20119:", "@NPC:" + id + ":"))))
			.min().orElseThrow();
		final var objective = AcademyObjectivePlan.decode(job.objectiveId());
		checkReader(job.recipe(), objective, model, donor, 20119, profile.level(), true);
		AcademyActors.requireIdle(baseline);
		checkReader(job.recipe(), objective, model, donor, peer, profile.level(), false);
		AcademyActors.requireIdle(baseline);
		checkReader(job.recipe(), objective, model, donor, 20120, AcademyFamilyTransfer071.stock(20120).level(), false);
		AcademyActors.requireIdle(baseline);
		System.out.printf("ACADEMY_071_NATIVE_CONSUMER_CHECK_OK exact=20119 unconfirmedPeer=%d rejectedNonEquivalent=20120 readerFallback=true published=0%n", peer);
	}

	private static void checkReader(AcademyCampaign.Recipe source, AcademyObjectivePlan.Objective objective, AcademyKnowledge model,
		AcademyKnowledge.ComponentEstimate donor, int id, int level, boolean matches) throws Exception
	{
		final var setup = new AcademyScenarioSpec(source.setup().left(), List.of(), List.of(new AcademyScenarioSpec.Npc(id, level)));
		final var recipe = new AcademyCampaign.Recipe(source.arena(), source.leftClasses(), source.rightClasses(), source.level(),
			source.npcCount(), source.seed(), source.loadout(), source.durationSeconds(), false, source.fixtureSeed(), setup);
		final var skill = SkillData.getInstance().getSkill(objective.first(), objective.firstRank());
		try (var scene = AcademyActors.open(recipe, 0, objective.distance(), objective.weaponFamily(), setup.encounter(), true, skill, false, null))
		{
			final var actor = scene.left().getFirst();
			final var target = scene.monsters().getFirst();
			final String feature = donor.feature().replace("@NPC:20119:", "@NPC:" + id + ":");
			final var predicted = AcademyTactics.componentPredictions(model, actor, target, skill);
			if (target.getId() != id || actor.getKnownSkill(skill.getId()) != skill ||
				predicted.stream().anyMatch(row -> row.feature().equals(feature)) != matches)
			{ throw new AssertionError("Unexpected native reader decision for NPC " + id + " in " + AcademyTactics.componentKey(actor, target, skill)); }
		}
	}

	private static void stockProfiles(Path data, String pin) throws Exception
	{
		if (!Path.of(".").toRealPath().equals(data.toRealPath()) || !AcademyKnowledge.stockPin(data, true).equals(pin))
		{ throw new AssertionError("Stock profile path or pin"); }
		AcademyCampaign.loadCatalogueStock(data.toRealPath(), true);
		final var fox = AcademyFamilyTransfer071.stock(20119);
		final var wolf = AcademyFamilyTransfer071.stock(20120);
		if (fox == null || wolf == null || fox.level() != 3 || wolf.level() != 4 || fox.equals(wolf))
		{ throw new AssertionError("Stock Elder Fox and Wolf are different families"); }
		final var groups = new java.util.HashMap<AcademyFamilyTransfer071.Profile, Integer>();
		for (var monster : NpcData.getInstance().getAllNpcOfClassType("Monster"))
		{
			final var profile = AcademyFamilyTransfer071.stock(monster.getId());
			if (profile != null) { groups.merge(profile, 1, Integer::sum); }
		}
		final long shared = groups.values().stream().filter(n -> n > 1).count();
		final int foxPeers = groups.getOrDefault(fox, 1) - 1;
		if (foxPeers < 1) { throw new AssertionError("The archived donor has no ordinary stock peers"); }
		System.out.printf("ACADEMY_071_STOCK_PROFILE_CHECK_OK profiles=%d shared=%d foxPeers=%d%n",
			groups.size(), shared, foxPeers);
	}

	private AcademyFamilyTransfer071Checks() { }
}
