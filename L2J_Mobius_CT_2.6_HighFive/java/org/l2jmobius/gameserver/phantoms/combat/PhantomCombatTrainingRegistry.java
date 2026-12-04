package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.BATCH;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.MAX_TRIALS;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.batchPath;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.validateTarget;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Source;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledgeStore.Generation;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledgeStore.Receipt;

/** Campaign admission and immutable outcome proofs. All access is under the corpus writer lock. */
final class PhantomCombatTrainingRegistry
{
	// The 045 graded curriculum has 3,559 proposals. A plan advances at least one proposal
	// and admits at most one campaign. The linked curriculum is smaller (775 proposals).
	static final int MAX_CAMPAIGNS = 3_559;
	private static final int MAX_MANIFEST_BYTES = 4_352; // Four header lines and 64 SHA-256 cell lines.
	private static final int MAX_ROW_BYTES = 256 + 4 * ((MAX_MANIFEST_BYTES + 2) / 3);
	static final int MAX_REGISTRY_BYTES = 256 + MAX_CAMPAIGNS * MAX_ROW_BYTES;
	private static final int MAX_BATCH_BYTES = BATCH * 4096 + 1024;
	private static final String VERSION = "combat-training-registry/040/1";
	private static final String BATCH_VERSION = "combat-training-proof/040/1";
	static final String NONE = "-";

	record State(UUID boot, String manifest, String origin, long evidenceTime, int cursor, String head, String pending)
	{
		String manifestHash() { return digest(manifest); }
		boolean hasPending() { return !NONE.equals(pending); }
	}

	record Proof(String hash, String outcomes, long queryTime, long commits, int count, String receipts, String payload) { }
	@FunctionalInterface interface CompletedProof { void accept(int cursor, Proof proof) throws IOException; }
	private record Audit(long receipts, long commits) { }

	/** Hashes the canonical 56-byte records in V2 order. An empty batch has a real empty-set digest. */
	static final class Membership
	{
		private final MessageDigest _digest = sha256();
		private final ByteBuffer _record = ByteBuffer.allocate(Receipt.BYTES);
		private int _count;

		void accept(Receipt receipt)
		{
			receipt.write(_record.clear());
			_digest.update(_record.array());
			_count++;
		}

		int count() { return _count; }
		String hash() { return HexFormat.of().formatHex(_digest.digest()); }
	}

	private final Path _root;
	private final String _domain, _stock, _manifestVersion;
	private final UUID _id;
	private final Map<UUID, State> _states = new TreeMap<>();
	List<State> states() { return List.copyOf(_states.values()); }

	private PhantomCombatTrainingRegistry(Path root, String domain, String stock, UUID id, String manifestVersion)
	{
		_root = root;
		_domain = domain;
		_stock = stock;
		_id = id;
		_manifestVersion = manifestVersion;
	}

	static PhantomCombatTrainingRegistry open(Path root, String domain, String stock) throws IOException
	{
		return open(root, domain, stock, PhantomCombatTrainingCampaign.manifestVersion(false));
	}

	static PhantomCombatTrainingRegistry open(Path root, String domain, String stock, String manifestVersion) throws IOException
	{
		final Path file = root.resolve("registry.tsv");
		if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS))
		{
			try (var entries = Files.list(root))
			{
				if (entries.anyMatch(path -> !path.equals(root.resolve("corpus.lock")) && !path.equals(root.resolve("registry.tsv.new"))))
				{ throw new IOException("A shared corpus exists without its registry"); }
			}
			final var registry = new PhantomCombatTrainingRegistry(root, domain, stock, UUID.randomUUID(), manifestVersion);
			registry.save();
			return registry;
		}
		final String raw = read(file, MAX_REGISTRY_BYTES);
		final var lines = raw.lines().limit(MAX_CAMPAIGNS + 3L).toList();
		try
		{
			final String[] header = lines.getFirst().split("\t", -1);
			if (header.length != 3 || !VERSION.equals(header[0]) || !domain.equals(header[1]) || lines.size() > MAX_CAMPAIGNS + 2)
			{ throw new IOException("Incompatible shared training registry"); }
			final var registry = new PhantomCombatTrainingRegistry(root, domain, stock, UUID.fromString(header[2]), manifestVersion);
			for (int index = 1; index < lines.size() - 1; index++)
			{
				final String[] fields = lines.get(index).split("\t", -1);
				if (fields.length != 7 || lines.get(index).length() >= MAX_ROW_BYTES
					|| fields[6].length() > 4 * ((MAX_MANIFEST_BYTES + 2) / 3))
				{ throw new IOException("Invalid campaign registration"); }
				final UUID boot = UUID.fromString(fields[0]);
				final String manifest = new String(Base64.getDecoder().decode(fields[6]), StandardCharsets.UTF_8);
				final var state = new State(boot, manifest, fields[1], Long.parseLong(fields[2]),
					Integer.parseInt(fields[3]), fields[4], fields[5]);
				registry.validate(state);
				if (registry._states.put(boot, state) != null) { throw new IOException("Repeated campaign boot"); }
			}
			if (!registry.encode().equals(raw)) { throw new IOException("Shared training registry checksum or encoding differs"); }
			return registry;
		}
		catch (IllegalArgumentException | java.util.NoSuchElementException e) { throw new IOException("Invalid shared training registry", e); }
	}

	private void validate(State state) throws IOException
	{
		if (state.manifest().getBytes(StandardCharsets.UTF_8).length > MAX_MANIFEST_BYTES)
		{ throw new IOException("Campaign manifest exceeds the registry bound"); }
		final var lines = state.manifest().lines().limit(69).toList();
		validateTarget(state.cursor());
		if (lines.size() < 5 || lines.size() > 68 || !_manifestVersion.equals(lines.getFirst())
			|| !_stock.equals(lines.get(1)) || Long.parseLong(lines.get(3)) != state.evidenceTime()
			|| !state.boot().equals(UUID.nameUUIDFromBytes(state.manifest().getBytes(StandardCharsets.UTF_8)))
			|| state.evidenceTime() <= 0 || !pin(state.origin()) || !pin(state.head()) || !pin(state.pending())
			|| (state.cursor() == 0) != NONE.equals(state.head()) || (state.hasPending() && state.cursor() == MAX_TRIALS)
			|| lines.subList(4, lines.size()).stream().anyMatch(line -> !sha(line)))
		{ throw new IOException("Invalid campaign provenance"); }
	}

	private static boolean pin(String value) { return NONE.equals(value) || sha(value); }
	private static boolean sha(String value) { return value.matches("[a-f0-9]{64}"); }

	private String encode()
	{
		final var body = new StringBuilder(VERSION).append('\t').append(_domain).append('\t').append(_id).append('\n');
		for (State state : _states.values())
		{
			body.append(state.boot()).append('\t').append(state.origin()).append('\t').append(state.evidenceTime()).append('\t')
				.append(state.cursor()).append('\t').append(state.head()).append('\t').append(state.pending()).append('\t')
				.append(Base64.getEncoder().encodeToString(state.manifest().getBytes(StandardCharsets.UTF_8))).append('\n');
		}
		return body + "sha256\t" + digest(body.toString()) + "\n";
	}

	private void save() throws IOException
	{
		PhantomCombatTrainingCampaign.atomicWrite(_root.resolve("registry.tsv"), encode(), MAX_REGISTRY_BYTES, true);
	}

	String storeFingerprint() { return digest(VERSION + "\n" + _domain + "\n" + _id + "\n"); }
	UUID id() { return _id; }
	String proofDigest() { return digest(encode()); }
	boolean registered() { return !_states.isEmpty(); }

	State admit(PhantomCombatTrainingCampaign campaign, String origin) throws IOException
	{
		final State existing = _states.get(campaign.boot());
		if (existing != null)
		{
			if (!existing.manifest().equals(campaign.manifest()) || !existing.origin().equals(origin))
			{ throw new IOException("Campaign boot is already registered with different provenance"); }
			return existing;
		}
		if (_states.size() >= MAX_CAMPAIGNS) { throw new IOException("Shared training registration capacity exceeded"); }
		final var state = new State(campaign.boot(), campaign.manifest(), origin, campaign.evidenceTime(), 0, NONE, NONE);
		validate(state);
		_states.put(state.boot(), state);
		save();
		return state;
	}

	Path directory(State state) { return _root.resolve(state.boot().toString()); }

	State prepare(State state, String outcomes, int count, String receipts, String payload, Generation generation, long queryTime) throws IOException
	{
		final Path directory = PhantomCombatTrainingCampaign.plainDirectory(directory(state), _root.resolve("knowledge"), true);
		final String planning = generation == null ? "-\t0\t0" : generation.lineage() + "\t" + generation.revision() + "\t" + generation.logicalCommits();
		final String text = String.join("\t", BATCH_VERSION, _id.toString(), state.boot().toString(), state.manifestHash(),
			state.origin(), Integer.toString(state.cursor()), state.head(), Long.toString(queryTime), planning,
			Integer.toString(count), receipts, payload) + "\n" + outcomes;
		PhantomCombatTrainingCampaign.atomicWrite(directory.resolve("staged.tsv"), text, MAX_BATCH_BYTES, true);
		final var pinned = new State(state.boot(), state.manifest(), state.origin(), state.evidenceTime(), state.cursor(), state.head(), digest(text));
		_states.put(pinned.boot(), pinned);
		save();
		return pinned;
	}

	void publishPending(State state) throws IOException
	{
		final Path completed = batchPath(directory(state), state.cursor());
		if (Files.notExists(completed, LinkOption.NOFOLLOW_LINKS))
		{ Files.move(directory(state).resolve("staged.tsv"), completed, StandardCopyOption.ATOMIC_MOVE); }
	}

	State advance(State state) throws IOException
	{
		final var advanced = new State(state.boot(), state.manifest(), state.origin(), state.evidenceTime(), state.cursor() + BATCH, state.pending(), NONE);
		_states.put(state.boot(), advanced);
		save();
		return advanced;
	}

	Proof pending(State state) throws IOException
	{
		final Path directory = directory(state);
		final Path published = batchPath(directory, state.cursor());
		final Path staged = directory.resolve("staged.tsv");
		final boolean publishedExists = Files.exists(published, LinkOption.NOFOLLOW_LINKS);
		if (publishedExists == Files.exists(staged, LinkOption.NOFOLLOW_LINKS)) { throw new IOException("Missing or ambiguous pending outcome proof"); }
		final Proof proof = readProof(publishedExists ? published : staged, state, state.cursor(), state.head());
		if (!state.pending().equals(proof.hash())) { throw new IOException("Pending outcome differs from the registry pin"); }
		return proof;
	}

	Proof readProof(Path file, State state, int cursor, String previous) throws IOException
	{
		final String text = read(file, MAX_BATCH_BYTES);
		final int end = text.indexOf('\n');
		if (end < 0) { throw new IOException("Missing batch proof header"); }
		final String[] fields = text.substring(0, end).split("\t", -1);
		try
		{
			if (fields.length != 14 || !BATCH_VERSION.equals(fields[0]) || !_id.toString().equals(fields[1])
				|| !state.boot().toString().equals(fields[2]) || !state.manifestHash().equals(fields[3])
				|| !state.origin().equals(fields[4]) || Integer.parseInt(fields[5]) != cursor || !previous.equals(fields[6])
				|| !sha(fields[12]) || !sha(fields[13])) { throw new IOException("Batch evidence provenance differs"); }
			final long queryTime = Long.parseLong(fields[7]), revision = Long.parseLong(fields[9]), commits = Long.parseLong(fields[10]);
			final int count = Integer.parseInt(fields[11]);
			if (NONE.equals(state.origin()) ? queryTime < state.evidenceTime() || revision < 0 || commits < 0
				|| !UUID.fromString(fields[8]).toString().equals(fields[8])
				: queryTime != 0 || !NONE.equals(fields[8]) || revision != 0 || commits != 0)
			{ throw new IOException("Invalid batch forecast pin"); }
			if (count < 0 || count > BATCH * PhantomCombatScalarTraining.MAX_ACTIONS) { throw new IOException("Invalid batch receipt count"); }
			final String outcomes = text.substring(end + 1);
			PhantomCombatTrainingCampaign.rows(outcomes);
			return new Proof(digest(text), outcomes, queryTime, commits, count, fields[12], fields[13]);
		}
		catch (IllegalArgumentException e) { throw new IOException("Invalid batch evidence proof", e); }
	}

	void visitCompleted(State state, CompletedProof visitor) throws IOException
	{
		if (state.hasPending()) { throw new IOException("Transfer requires a confirmed campaign boundary"); }
		String previous = NONE;
		for (int cursor = 0; cursor < state.cursor(); cursor += BATCH)
		{
			final var proof = readProof(batchPath(directory(state), cursor), state, cursor, previous);
			visitor.accept(cursor, proof);
			previous = proof.hash();
		}
		if (!state.head().equals(previous)) { throw new IOException("Transfer proof chain differs from the registry pin"); }
	}

	long audit(PhantomCombatKnowledgeStore store) throws IOException
	{
		long accounted = 0, batches = 0, latest = 0;
		final Generation generation = store.generation();
		if (generation == null) { throw new IOException("Shared V2 store is unavailable"); }
		for (State state : _states.values())
		{
			final Audit result = audit(state, store, generation.logicalCommits());
			accounted += result.receipts();
			batches += result.commits();
			if (result.receipts() > 0) { latest = Math.max(latest, state.evidenceTime()); }
		}
		if (accounted != store.receiptCount()) { throw new IOException("Shared V2 contains receipts without campaign provenance"); }
		if (batches != generation.logicalCommits()) { throw new IOException("Shared V2 logical commits do not match the campaign proofs"); }
		return latest;
	}

	private Audit audit(State state, PhantomCombatKnowledgeStore store, long commits) throws IOException
	{
		final Path directory = directory(state);
		final int completed = state.cursor() / BATCH;
		final var sets = new Membership[completed + (state.hasPending() ? 1 : 0)];
		store.visitReceipts(state.boot(), Source.SIMULATED, receipt ->
		{
			final long slot = (receipt.epoch() - 1) / BATCH;
			if (slot < 0 || slot >= sets.length) { throw new IOException("Unexpected receipt within registered boot"); }
			if (sets[(int) slot] == null) { sets[(int) slot] = new Membership(); }
			sets[(int) slot].accept(receipt);
		});
		if (sets.length == 0 && Files.notExists(directory, LinkOption.NOFOLLOW_LINKS)) { return new Audit(0, 0); }
		PhantomCombatTrainingCampaign.plainDirectory(directory, _root.resolve("knowledge"), false);
		final var files = PhantomCombatTrainingCampaign.completedBatches(directory);
		if (files.size() < completed || files.size() > sets.length) { throw new IOException("Unexpected campaign outcome inventory"); }
		String previous = NONE;
		long count = 0, batches = 0;
		for (int index = 0; index < sets.length; index++)
		{
			final boolean pending = index == completed;
			final Proof proof = pending ? pending(state) : readProof(files.get(index), state, index * BATCH, previous);
			final Membership actual = sets[index] == null ? new Membership() : sets[index];
			if (proof.commits() > commits || ((!pending || actual.count() != 0)
				&& (actual.count() != proof.count() || !actual.hash().equals(proof.receipts()))))
			{ throw new IOException("Campaign batch has missing, mixed or unknown V2 receipts"); }
			if (actual.count() > 0)
			{
				if (!store.hasSharedProof(proof.hash(), proof.payload())) { throw new IOException("Shared V2 commit proof differs from the pinned observations"); }
				batches++;
			}
			count += actual.count();
			if (!pending) { previous = proof.hash(); }
		}
		if (!state.head().equals(previous)) { throw new IOException("Completed ledger differs from the registry pin"); }
		return new Audit(count, batches);
	}

	private static MessageDigest sha256()
	{
		try { return MessageDigest.getInstance("SHA-256"); }
		catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
	}
}
