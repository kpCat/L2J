package org.l2jmobius.gameserver.phantoms.combat;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Native-live frequency steers a fraction of future research. It is never an independent private outcome. */
final class AcademyLivePrior
{
	static final String FILE = "prior-live.tsv";
	static final int LIMIT = 8 * 1024 * 1024;
	private final Map<Long, Integer> ranks = new TreeMap<>();
	private final List<String> members = new ArrayList<>();

	static AcademyLivePrior load(Path repository, String stock, String engine) throws IOException
	{
		final var result = new AcademyLivePrior();
		if (repository == null) { return result; }
		final Path live = AcademyCampaign.plain(repository).resolve("native-live");
		if (Files.notExists(live, NOFOLLOW_LINKS)) { return result; }
		final var receipts = new HashMap<PhantomCombatKnowledgeStore.Receipt, String>();
		try (var stream = Files.list(AcademyCampaign.plain(live)))
		{
			final var files = stream.limit(65537).sorted().toList();
			if (files.size() > 65536) { throw new IOException("ACADEMY_LIVE_PRIOR_COUNT"); }
			long bytes = 0;
			for (Path file : files)
			{
				final String name = file.getFileName().toString();
				if (name.startsWith(".") && name.endsWith(".pending")) { continue; }
				if (!name.matches("[0-9a-f]{64}\\.tsv") || (bytes += Files.size(AcademyCampaign.plain(file))) > 256L * 1024 * 1024)
				{ throw new IOException("ACADEMY_LIVE_PRIOR_LAYOUT"); }
				final String body = PhantomCombatTrainingCampaign.read(file, 1024 * 1024);
				if (!name.equals(PhantomCombatScenarioGenerator.digest(body) + ".tsv")) { throw new IOException("ACADEMY_LIVE_PRIOR_DIGEST"); }
				final var lines = body.lines().iterator();
				final String[] header = lines.hasNext() ? lines.next().split("\t", -1) : new String[0];
				if (header.length != 6 || !header[0].equals("NATIVE_LIVE/066/1") || !header[3].matches("[0-9a-f]{64}"))
				{ throw new IOException("ACADEMY_LIVE_PRIOR_SCHEMA"); }
				if (!header[1].equals(engine) || !header[2].equals(stock)) { continue; }
				java.util.UUID.fromString(header[4]);
				if (Long.parseLong(header[5]) < 0) { throw new IOException("ACADEMY_LIVE_PRIOR_REVISION"); }
				result.members.add(name);
				while (lines.hasNext())
				{
					final String row = lines.next();
					final String[] f = row.split("\t", -1);
					if (f.length != 10 || f[0].length() != 2 * PhantomCombatKnowledgeStore.Receipt.BYTES) { throw new IOException("ACADEMY_LIVE_PRIOR_ROW"); }
					final var receipt = PhantomCombatKnowledgeStore.Receipt.read(ByteBuffer.wrap(HexFormat.of().parseHex(f[0])), 0);
					final var skill = new PhantomCombatKnowledge.Skill(Integer.parseInt(f[1]), Integer.parseInt(f[2]), Long.parseLong(f[3]));
					final long key = PhantomCombatKnowledge.pair(skill.id(), skill.rank());
					if (!receipt.valid() || receipt.source() != PhantomCombatKnowledge.Source.NATIVE.ordinal()
						|| receipt.skill() != (skill.id() == 0 ? Long.MIN_VALUE | skill.definition() : key))
					{ throw new IOException("ACADEMY_LIVE_PRIOR_IDENTITY"); }
					final String proof = PhantomCombatScenarioGenerator.digest(row);
					final String previous = receipts.putIfAbsent(receipt, proof);
					if (previous == null) { result.ranks.merge(key, 1, Math::addExact); }
					else if (!previous.equals(proof)) { throw new IOException("ACADEMY_LIVE_PRIOR_COLLISION"); }
				}
			}
		}
		return result;
	}

	String encode()
	{
		final var body = new StringBuilder("ACADEMY_LIVE_RELEVANCE/066/1\n");
		members.forEach(name -> body.append("batch\t").append(name).append('\n'));
		ranks.forEach((rank, count) -> body.append("rank\t").append(rank).append('\t').append(count).append('\n'));
		return CombatTrainingCourseLedger.seal(body.toString());
	}

	void prioritize(List<String> frontier)
	{
		if (ranks.isEmpty()) { return; }
		// Keep the existing fairness and coverage order in three positions of every four.
		// Reorder only the fourth-position subsequence by real frequency, stably on ties.
		record Interest(String id, int frequency) { }
		final var ordered = new ArrayList<Interest>();
		for (int i = 3; i < frontier.size(); i += 4)
		{
			final var id = frontier.get(i);
			final var o = AcademyObjectivePlan.decode(id);
			final int first = o.first() == 0 && o.second() > 0 ? 0 : ranks.getOrDefault(PhantomCombatKnowledge.pair(o.first(), o.firstRank()), 0);
			final int second = ranks.getOrDefault(PhantomCombatKnowledge.pair(o.second(), o.secondRank()), 0);
			ordered.add(new Interest(id, Math.max(first, second)));
		}
		ordered.sort(java.util.Comparator.comparingInt(Interest::frequency).reversed());
		for (int i = 0; i < ordered.size(); i++) { frontier.set(3 + 4 * i, ordered.get(i).id()); }
	}
}
