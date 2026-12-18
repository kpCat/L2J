package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.require;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.TreeMap;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** A finite, independently admitted set of fresh group comparisons on the original 072 catalogue. */
record AcademyGroupPass072(String pin, Map<Integer, String> shards, Map<String, Integer> targets)
{
	static final int LIMIT = 64;
	static final String PREVIOUS = "e20385b229af815a510186d514bcd437b2f868525c26528ec11465773adb6730";
	static final String PIN = "0b1767d19082054d326be64703dc89b47fa95d4b5f36a58345138b624d7ebe6e";
	static final String INDEX = "408d935c27f99a209d1729b778600b10761c819954f2ab7a3228f953abf6f96c";
	private static final String GROUP = "gb_[0-9]+_[0-9]+_[0-9]+_0_0_[0-9]+_[0-9]+_22_[a-z]+@o[2-9][1-9]\\^[a-f0-9]{64}";

	static String header(String index, String engine)
	{
		return "ACADEMY_GROUP_PASS_072/1\t" + index + "\t" + engine + "\tNO_COURSE_CREDIT_FOR_SCREENING\n";
	}

	boolean permits(int shard, String id) { return Integer.valueOf(shard).equals(targets.get(id)); }

	static AcademyGroupPass072 read(Path program) throws IOException
	{
		final Path bank = AcademyCampaign.plain(program.resolve("admissions"));
		final String text = PhantomCombatTrainingCampaign.read(AcademyCampaign.plain(bank.resolve(PIN + ".pass.tsv")), 32768);
		final var pass = parse(text, INDEX, AcademyCampaignWorker.SERVITOR_ENGINE);
		require(pass.pin().equals(PIN), "exact screened pass");
		return pass;
	}

	static AcademyGroupPass072 parse(String text, String index, String engine) throws IOException
	{
		final String header = header(index, engine);
		require(text.startsWith(header) && text.endsWith("\n") && !text.contains("\r"), "exact group pass boundary and engine");
		final var shards = new TreeMap<Integer, String>();
		final var ids = new TreeMap<String, Integer>();
		final var fixtures = new HashSet<String>();
		for (String line : text.substring(header.length()).lines().toList())
		{
			final String[] f = line.split("\t", -1);
			require(f.length == 4 && f[0].matches("0|[1-9][0-9]{0,3}") && f[1].matches("[a-f0-9]{64}")
				&& f[2].matches(GROUP) && f[3].matches("[HD]"), "screened PvE group, one original fixture");
			final int shard = Integer.parseInt(f[0]);
			require(shards.computeIfAbsent(shard, ignored -> f[1]).equals(f[1]) && ids.putIfAbsent(f[2], shard) == null
				&& fixtures.add(f[2].substring(f[2].indexOf('^') + 1)) && ids.size() <= LIMIT, "bounded distinct group assignments");
		}
		require(!ids.isEmpty(), "no empty group pass");
		return new AcademyGroupPass072(PhantomCombatScenarioGenerator.digest(text), Map.copyOf(shards), Map.copyOf(ids));
	}

	// This screen checks actor ownership and action availability without running a fight or reading any reward.
	private static String screen(String id, AcademyCampaign.Recipe recipe) throws Exception
	{
		final var objective = AcademyObjectivePlan.decode(id);
		if (recipe == null || recipe.holdout() || recipe.setup() == null || !recipe.setup().statuses().isEmpty()
			|| !recipe.setup().encounter().equals("ordinary") || !objective.matchesFixture(recipe)) { return null; }
		try (var actors = AcademyActors.open(recipe, 0, objective.distance(), objective.weaponFamily(), objective.encounter()))
		{
			final var leader = actors.left().getFirst();
			final var partner = actors.left().get(1);
			if (leader.getPlayerClass() == partner.getPlayerClass()) { return null; }
			final var enemy = actors.monsters().getFirst();
			AcademyNativeEpisode.prepareGroupTarget(leader, partner, enemy, recipe.level());
			final var step = AcademyTactics.groupStep(leader, enemy);
			if (step == null) { return null; }
			final var known = AcademyTactics.trainingSkill(leader, objective.second());
			final var product = AcademyKnowledge.Product.GROUP;
			if (known == null || known.getLevel() != objective.secondRank()
				|| !AcademyKnowledge.policyRelation(product, AcademyTactics.policyKey(product, leader, enemy, null, known, false))) { return null; }
			for (int skill : new int[] { objective.first(), objective.second() })
			{
				final var choice = PhantomTacticalDecision.chooseTrainingOpening(leader, enemy, skill == 0,
					s -> s == known && s.getId() == skill && AcademyTactics.legalFollowup(leader, enemy, s, false),
					AcademyKnowledge.empty(), AcademyActors::current);
				if (choice == null || choice.decision().first().id() != skill || !choice.current(leader, enemy)) { return null; }
			}
			return step.healing() ? "H" : "D";
		}
		catch (AcademyActors.Unsupported unavailable) { return null; }
	}

	/** Offline only. A read-only catalogue and an explicit shard order fix the candidate population. */
	public static void main(String[] args) throws Exception
	{
		try
		{
			require(args.length == 4 && args[1].matches("[0-9]+(,[0-9]+)*"), "programme, shard order, worker engine, output");
			final Path program = AcademyCampaign.plain(Path.of(args[0]));
			final var catalogue = AcademyProgram070.candidateCatalogue(program, INDEX);
			require(AcademyKnowledge.enginePin().equals(args[2]), "actual private engine");
			final Path output = Path.of(args[3]);
			AcademyFactorizedPlan.ownedRun(output.getParent());
			AcademyActors.bootstrap(Path.of(".").toRealPath(), Path.of(System.getProperty("phantom.academy.geo")));
			final var text = new StringBuilder(header(INDEX, args[2]));
			int screened = 0, selected = 0;
			for (String token : args[1].split(","))
			{
				final var slice = catalogue.slice(Integer.parseInt(token));
				require(slice.trials().isEmpty(), "fresh shard without historical trials");
				for (String id : slice.target().drivers())
				{
					if (!id.matches(GROUP)) { continue; }
					screened++;
					final String role = screen(id, slice.target().fixtures().get(AcademyObjectivePlan.decode(id).fixturePin()));
					if (role == null) { continue; }
					text.append(token).append('\t').append(slice.catalogue()).append('\t').append(id).append('\t').append(role).append('\n');
					if (++selected == LIMIT) { break; }
				}
				System.out.printf("GROUP_SCREEN shard=%s screened=%d selected=%d%n", token, screened, selected);
				if (selected == LIMIT) { break; }
			}
			final var pass = parse(text.toString(), INDEX, args[2]);
			AcademyProgram070.candidateCatalogue(program, INDEX);
			Files.writeString(output, text, java.nio.file.StandardOpenOption.CREATE_NEW);
			System.out.println("ACADEMY_GROUP_PASS " + pass.pin());
		}
		finally { ThreadPool.shutdown(); }
	}
}
