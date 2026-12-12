package org.l2jmobius.gameserver.phantoms.combat;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

import org.l2jmobius.gameserver.phantoms.combat.AcademyRepository.Contribution;
import org.l2jmobius.gameserver.phantoms.combat.AcademyRepository.Offer;
import org.l2jmobius.gameserver.phantoms.combat.AcademyRepository.Witness;

/** A private baseline projection. Original verified offers stay in immutable,
 * feature-keyed buckets even when the resolver withholds their feature. */
final class AcademyBaseline070
{
	private static final String SCHEMA = "ACADEMY_070_BASELINE/1";
	private static final String BUCKET = "ACADEMY_070_BASELINE_BUCKET/1";
	private static final int BUCKETS = 256, BUCKET_LIMIT = 16 * 1024 * 1024, INDEX_LIMIT = 32768;

	record Summary(int rows, int conflicts) { }
	private record Snapshot(String[] buckets, Map<String, String> rows, int conflicts) { }

	static String append(Path bank, String previous, String scope, String stock, Contribution contribution) throws IOException
	{
		return append(bank, bank, previous, scope, stock, contribution);
	}

	static String append(Path bank, Path output, String previous, String scope, String stock, Contribution contribution) throws IOException
	{
		AcademyCampaign.plain(bank);
		AcademyCampaign.plain(output);
		final Snapshot prior = snapshot(bank, previous, scope, stock);
		final var updates = new TreeMap<Integer, Map<String, List<Offer>>>();
		for (Offer offer : AcademyRepository.offers(contribution))
		{
			final String feature = AcademyRepository.key(offer.row());
			updates.computeIfAbsent(bucket(feature), ignored -> new TreeMap<>()).computeIfAbsent(feature, ignored -> new ArrayList<>()).add(offer);
		}
		if (updates.isEmpty() && !previous.equals("-")) { return previous; }
		final var selected = new TreeMap<>(prior.rows());
		final String[] refs = prior.buckets();
		int conflicts = prior.conflicts();
		for (var update : updates.entrySet())
		{
			final int slot = update.getKey();
			final var existing = claims(bank, refs[slot], slot);
			for (var feature : update.getValue().entrySet())
			{
				final String key = feature.getKey();
				final var claims = existing.computeIfAbsent(key, ignored -> new ArrayList<>());
				if (!claims.isEmpty() && !selected.containsKey(key)) { conflicts--; }
				if (claims.stream().anyMatch(offer -> offer.course().equals(contribution.course())))
				{ throw new IOException("ACADEMY_070_BASELINE_DUPLICATE_MEMBER " + contribution.course()); }
				claims.addAll(feature.getValue());
				final String winner = AcademyRepository.resolve(claims);
				if (winner == null) { selected.remove(key); conflicts++; }
				else { selected.put(key, winner); }
			}
			final String body = encodeClaims(existing);
			refs[slot] = digest(body);
			AcademyCourseStorage.seal(output.resolve(refs[slot] + ".bucket"), CombatTrainingCourseLedger.seal(body), BUCKET_LIMIT);
		}
		final String proof = digest(contribution.encode());
		final String index = String.join("\t", SCHEMA, scope, previous, proof, Integer.toString(selected.size()), Integer.toString(conflicts))
			+ "\n" + String.join("\n", refs) + "\n";
		final String schema = AcademyKnowledge.PRODUCT_SCHEMA;
		final String content = AcademyCampaignLearning.render(scope, digest(index), stock, List.copyOf(selected.values()), schema);
		if (selected.size() > AcademyKnowledge.CURRICULUM_MAX_ROWS
			|| content.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > AcademyKnowledge.CURRICULUM_MAX_BYTES)
		{ throw new IOException("ACADEMY_070_CUMULATIVE_BASELINE_LIMIT rows=" + selected.size()); }
		final Path generation = AcademyCampaignLearning.publish(output, content, stock);
		final String name = generation.getFileName().toString();
		AcademyCourseStorage.seal(output.resolve(name + ".index"), CombatTrainingCourseLedger.seal(index), INDEX_LIMIT);
		return name;
	}

	static List<String> rows(Path bank, String name, String scope, String stock) throws IOException
	{
		return List.copyOf(snapshot(bank, name, scope, stock).rows().values());
	}

	static Summary summary(Path bank, String name, String scope, String stock) throws IOException
	{
		final Snapshot snapshot = snapshot(bank, name, scope, stock);
		return new Summary(snapshot.rows().size(), snapshot.conflicts());
	}

	/** Recompute selection from all original offers, including the withheld conflicts. */
	static Summary audit(Path bank, String name, String scope, String stock) throws IOException
	{
		return audit(bank, bank, name, scope, stock);
	}

	/** A staged bank stores changed buckets. Other immutable buckets still belong to its source. */
	static Summary audit(Path bank, Path source, String name, String scope, String stock) throws IOException
	{
		final Snapshot snapshot = snapshot(bank, name, scope, stock);
		final var resolved = new TreeMap<String, String>();
		int conflicts = 0;
		for (int slot = 0; slot < BUCKETS; slot++)
		{
			final String ref = snapshot.buckets()[slot];
			final Path owner = Files.notExists(bank.resolve(ref + ".bucket"), java.nio.file.LinkOption.NOFOLLOW_LINKS) ? source : bank;
			for (var feature : claims(owner, ref, slot).entrySet())
			{
				final String winner = AcademyRepository.resolve(feature.getValue());
				if (winner == null) { conflicts++; }
				else { resolved.put(feature.getKey(), winner); }
			}
		}
		if (!resolved.equals(snapshot.rows()) || conflicts != snapshot.conflicts()) { throw new IOException("ACADEMY_BASELINE_PROVENANCE_DRIFT"); }
		return new Summary(resolved.size(), conflicts);
	}

	private static Snapshot snapshot(Path bank, String name, String scope, String stock) throws IOException
	{
		if (name.equals("-"))
		{
			final String[] refs = new String[BUCKETS];
			Arrays.fill(refs, "-");
			return new Snapshot(refs, new TreeMap<>(), 0);
		}
		if (!name.matches("[a-f0-9]{64}\\.academy")) { throw new IOException("ACADEMY_070_BASELINE_NAME"); }
		final String proof = CombatTrainingCourseLedger.checked(read(AcademyCampaign.plain(bank.resolve(name + ".index")), INDEX_LIMIT));
		final var lines = proof.lines().toList();
		final String[] header = lines.getFirst().split("\t", -1);
		if (header.length != 6 || !header[0].equals(SCHEMA) || !header[1].equals(scope) || !header[2].matches("-|[a-f0-9]{64}\\.academy")
			|| !header[3].matches("[a-f0-9]{64}") || !header[4].matches("0|[1-9][0-9]{0,8}") || !header[5].matches("0|[1-9][0-9]{0,8}")
			|| lines.size() != BUCKETS + 1 || lines.stream().skip(1).anyMatch(ref -> !ref.matches("-|[a-f0-9]{64}")))
		{ throw new IOException("ACADEMY_070_BASELINE_INDEX"); }
		final Path generation = AcademyCampaign.plain(bank.resolve(name));
		final String body = read(generation, AcademyKnowledge.CURRICULUM_MAX_BYTES);
		final String expected = String.join("\t", AcademyKnowledge.PRODUCT_SCHEMA, AcademyKnowledge.enginePin(), scope, digest(proof), stock);
		if (!name.equals(digest(body) + ".academy") || !body.startsWith(expected + "\n"))
		{ throw new IOException("ACADEMY_070_BASELINE_PROOF"); }
		final var rows = new TreeMap<String, String>();
		for (String row : body.lines().skip(1).toList())
		{
			if (rows.put(AcademyRepository.key(row), row) != null) { throw new IOException("ACADEMY_070_BASELINE_DUPLICATE_FEATURE"); }
		}
		if (rows.size() != Integer.parseInt(header[4])) { throw new IOException("ACADEMY_070_BASELINE_ROW_COUNT"); }
		return new Snapshot(lines.subList(1, lines.size()).toArray(String[]::new), rows, Integer.parseInt(header[5]));
	}

	private static int bucket(String key) { return Integer.parseInt(digest(key).substring(0, 2), 16); }

	private static Map<String, List<Offer>> claims(Path bank, String ref, int slot) throws IOException
	{
		final Map<String, List<Offer>> result = new TreeMap<>();
		if (ref.equals("-")) { return result; }
		final String body = CombatTrainingCourseLedger.checked(read(AcademyCampaign.plain(bank.resolve(ref + ".bucket")), BUCKET_LIMIT));
		if (!digest(body).equals(ref) || !body.startsWith(BUCKET + "\n")) { throw new IOException("ACADEMY_070_BASELINE_BUCKET"); }
		for (String line : body.lines().skip(1).toList())
		{
			final String[] fields = line.split("\t", -1);
			if (fields.length != 3 || !fields[0].matches("069-course069a|070-seg[0-9]{6,18}"))
			{ throw new IOException("ACADEMY_070_BASELINE_OFFER"); }
			final String row = AcademyContinuation.unfield(fields[1]);
			final String key = AcademyRepository.key(row);
			if (bucket(key) != slot) { throw new IOException("ACADEMY_070_BASELINE_BUCKET_KEY"); }
			final var evidence = new ArrayList<Witness>();
			final var rowByPin = Map.of(digest(row), row);
			for (String witness : AcademyContinuation.unfield(fields[2]).lines().toList()) { evidence.add(Witness.parse(witness, rowByPin)); }
			result.computeIfAbsent(key, ignored -> new ArrayList<>()).add(new Offer(fields[0], row, evidence, java.util.Set.of()));
		}
		if (!encodeClaims(result).equals(body)) { throw new IOException("ACADEMY_070_BASELINE_BUCKET_CANONICAL"); }
		return result;
	}

	private static String encodeClaims(Map<String, List<Offer>> claims)
	{
		final var body = new StringBuilder(BUCKET).append('\n');
		claims.values().forEach(offers -> offers.forEach(offer ->
		{
			final String facts = offer.facts().stream().map(Witness::encode).sorted().collect(Collectors.joining("\n"));
			body.append(offer.course()).append('\t').append(AcademyContinuation.field(offer.row()))
				.append('\t').append(AcademyContinuation.field(facts)).append('\n');
		}));
		return body.toString();
	}

	private AcademyBaseline070() { }
}
