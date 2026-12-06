package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.isHash;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.line;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.read;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomReserveCourse056.require;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.l2jmobius.gameserver.phantoms.combat.PhantomSoloUtility058.Support;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityRollout058.Witness;

/** Immutable 058 plan, paired-witness verifier and one-generation index. */
final class PhantomUtilityCourse058
{
	static final String DIRECTORY = "combat-training-058";
	static final String SCHEMA = "utility-course/058/1";
	static final String ARTIFACTS = "combat-training-artifacts/058/1";
	static final String PROPERTY = "phantom.combat.sim058";
	static final int MAX_CELLS = 65_536, MAX_BLOCKS = 4_194_304;
	static final int MAX_BYTES = 128 * 1024 * 1024, MAX_PLAN = 24 * 1024 * 1024, MAX_PROOF = 16 * 1024;
	static final List<String> JARS = List.of("HikariCP-7.0.2.jar", "PhantomCombatTrainer.jar", "TrainerCore.jar",
		"slf4j-api-2.0.17.jar", "slf4j-simple-2.0.17.jar");
	static final PhantomPublishedModelCompatibility.Model MODEL = new PhantomPublishedModelCompatibility.Model("058",
		PhantomSoloUtility058.MODEL, PhantomSoloUtility058.POLICY,
		List.of(PhantomSoloUtility058.class.getName(),
			PhantomCombatScenarioGenerator.class.getName(), PhantomCombatPairedEvidence.class.getName(), PhantomSkillInventory.class.getName(),
			PhantomCombatScalarTraining.class.getName(), PhantomCombatStockLoadout.class.getName(),
			PhantomDirectCombat057.class.getName(), PhantomNativeCombatCapability.class.getName(),
			"org.l2jmobius.gameserver.model.stats.Formulas", "org.l2jmobius.gameserver.model.stats.Calculator",
			"org.l2jmobius.gameserver.model.skill.Skill", "org.l2jmobius.gameserver.model.effects.AbstractEffect"),
		List.of(PhantomUtilityRollout058.class.getName(), PhantomPaidCombatProjection.class.getName(), PhantomReserveShots055.class.getName(),
			PhantomUtilityProjection058.class.getName(), PhantomUtilityCourse058.class.getName(),
			PhantomUtilityAdvisor058.class.getName(), PhantomTacticalDecision.class.getName(),
			L2jCombatBackend.class.getName(), PhantomAreaControl131.class.getName(),
			"org.l2jmobius.gameserver.model.actor.Player", "org.l2jmobius.gameserver.model.actor.Creature",
			"org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence", "org.l2jmobius.gameserver.model.actor.PlayerNativeWork",
			"org.l2jmobius.gameserver.phantoms.background.PhantomVisibleAutoPlay", "org.l2jmobius.gameserver.taskmanagers.AutoUseTaskManager"),
		"8b77bb89f5375218fe83752b329b2da7271d0f8f6da4777319629ebe740d09fa");

	enum Version
	{
		HISTORICAL(SCHEMA, PhantomSoloUtility058.MODEL, PhantomSoloUtility058.POLICY, MAX_CELLS, MAX_BLOCKS, Duration.ofHours(24)),
		OBSERVED("utility-course/059/1", "solo-class-utility-observed/059/1", PhantomSoloUtility058.POLICY,
			PhantomCombatCampaign059.MAX_CELLS, PhantomCombatCampaign059.MAX_BLOCKS, PhantomCombatCampaign059.COURSE),
		OPENING("utility-course/060/1", PhantomSoloOpening060.MODEL, PhantomSoloUtility058.POLICY,
			PhantomCombatCampaign060.MAX_CELLS, PhantomCombatCampaign060.MAX_BLOCKS, PhantomCombatCampaign060.COURSE);

		final String schema, model, policy;
		final int cells, blocks;
		final Duration duration;

		Version(String schema, String model, String policy, int cells, int blocks, Duration duration)
		{
			this.schema = schema;
			this.model = model;
			this.policy = policy;
			this.cells = cells;
			this.blocks = blocks;
			this.duration = duration;
		}
	}

	record Prefix(int profession, int level, int weapon, int npc) { }
	record Opening(int id, int rank, Support kind)
	{
		@Override public String toString() { return id + ":" + rank + ":" + kind; }
	}
	record Cell(Prefix prefix, String key, String recipe, List<Opening> actions)
	{
		Cell { actions = List.copyOf(actions); }
		String row() { return line(prefix.profession(), prefix.level(), prefix.weapon(), prefix.npc(), key, recipe,
			actions.stream().map(Opening::toString).collect(Collectors.joining(","))); }
	}
	record Plan(String pin, String source, String artifact, String stock, String coverage, String signer, boolean live, List<Cell> cells,
		Version version)
	{
		Plan { cells = List.copyOf(cells); }
		Plan(String pin, String source, String artifact, String stock, String coverage, String signer, boolean live, List<Cell> cells)
		{
			this(pin, source, artifact, stock, coverage, signer, live, cells, Version.HISTORICAL);
		}
		String encode()
		{
			final var text = new StringBuilder(line(version.schema, version.model, version.policy,
				source, artifact, stock, coverage, signer, live, cells.size()));
			cells.forEach(cell -> text.append(cell.row()));
			return text.toString();
		}
	}
	record Launch(Instant start, Instant deadline, String exact) { }
	record Proof(int blocks, String outcome, int winner, byte[] witnesses, byte[] pairs)
	{
		String encode() { return line(blocks, outcome, winner, HexFormat.of().formatHex(witnesses), Base64.getUrlEncoder().withoutPadding().encodeToString(pairs)); }
	}
	record Generation(Set<Prefix> prefixes, Map<String, Opening> rows, String index, String terminal, String declaration) { }

	private PhantomUtilityCourse058() { }

	static Plan readPlan(Path root, String expected) throws IOException
	{
		return readPlan(root, expected, Version.HISTORICAL);
	}

	static Plan readPlan(Path root, String expected, Version version) throws IOException
	{
		final String body = read(root.resolve("plan.tsv"), MAX_PLAN);
		require(isHash(expected) && expected.equals(digest(body)), "UTILITY_PLAN_PIN");
		final var rows = body.lines().toList();
		final var h = fields(rows.getFirst(), 10);
		require(h[0].equals(version.schema) && h[1].equals(version.model) && h[2].equals(version.policy)
			&& h[3].matches("[a-f0-9]{40}") && isHash(h[4]) && isHash(h[5]) && isHash(h[6])
			&& (h[8].equals("true") || h[8].equals("false")) && (rows.size() > 1 || version == Version.OBSERVED) && rows.size() <= version.cells + 1
			&& Integer.parseInt(h[9]) == rows.size() - 1, "UTILITY_PLAN");
		publicKey(h[7]);
		final var seen = new HashSet<String>();
		final var cells = new ArrayList<Cell>();
		for (int i = 1; i < rows.size(); i++)
		{
			final var f = fields(rows.get(i), 7);
			final var prefix = new Prefix(Integer.parseInt(f[0]), Integer.parseInt(f[1]), Integer.parseInt(f[2]), Integer.parseInt(f[3]));
			require(prefix.profession() >= 0 && prefix.level() >= 1 && prefix.level() <= 85 && prefix.weapon() > 0 && prefix.npc() > 0
				&& isHash(f[4]) && seen.add(f[4]) && f[5].matches("[0-9.,:/_-]{1,240}"), "UTILITY_CELL");
			final var ids = new HashSet<Integer>();
			final var arms = new ArrayList<Opening>();
			for (String item : f[6].split(",", -1))
			{
				final var values = item.split(":", -1);
				require(values.length == 3, "UTILITY_ACTION");
				final var arm = new Opening(Integer.parseInt(values[0]), Integer.parseInt(values[1]), Support.valueOf(values[2]));
				require(arm.id() >= 0 && (arm.id() == 0 ? arm.rank() == 0 : arm.rank() > 0 && arm.rank() < 100) && ids.add(arm.id())
					&& (arm.kind().supported() || arm.kind() == Support.DIRECT_DAMAGE), "UTILITY_ACTION");
				arms.add(arm);
			}
			require(arms.size() > 1 && arms.size() <= 16
				&& (version == Version.OPENING ? f[5].equals(Boolean.parseBoolean(h[8]) ? "0" : "1")
					: arms.stream().anyMatch(arm -> arm.kind().supported()))
				&& arms.stream().anyMatch(arm -> arm.kind() == Support.DIRECT_DAMAGE), "UTILITY_COMPARISON_SET");
			cells.add(new Cell(prefix, f[4], f[5], arms));
		}
		final var plan = new Plan(expected, h[3], h[4], h[5], h[6], h[7], Boolean.parseBoolean(h[8]), cells, version);
		require(plan.encode().equals(body), "UTILITY_PLAN_CANONICAL");
		return plan;
	}

	static String launchLine(Plan plan, Instant started)
	{
		return line(plan.version().schema, plan.pin(), started, started.plus(plan.version().duration));
	}

	static Launch readLaunch(Path root, Plan plan) throws IOException
	{
		final String exact = read(root.resolve("launch.tsv"), 512);
		final String body = signedBody(plan, exact);
		final String[] f = fields(body.stripTrailing(), 4);
		final Instant start = Instant.parse(f[2]), deadline = Instant.parse(f[3]);
		require(!start.isAfter(Instant.now()) && body.equals(launchLine(plan, start)), "UTILITY_LAUNCH");
		return new Launch(start, deadline, exact);
	}

	static Proof proof(String payload, Cell cell) throws IOException
	{
		final var f = fields(payload.stripTrailing(), 5);
		final var proof = new Proof(Integer.parseInt(f[0]), f[1], Integer.parseInt(f[2]), HexFormat.of().parseHex(f[3]),
			Base64.getUrlDecoder().decode(f[4]));
		final int actions = cell.actions().size();
		require(proof.encode().equals(payload) && (proof.blocks() == 8 || proof.blocks() == 16 || proof.blocks() == 32 || proof.blocks() == 64)
			&& proof.witnesses().length == actions * proof.blocks() && proof.pairs().length == actions * (actions - 1) / 2 * PhantomCombatPairedEvidence.BYTES,
			"UTILITY_PAIRED_DIMENSIONS");
		final int[] wins = new int[actions], executed = new int[actions];
		for (int index = 0; index < proof.witnesses().length; index++)
		{
			final int arm = index % actions;
			final int verdict = proof.witnesses()[index];
			require(Witness.legal(cell.actions().get(arm).kind(), verdict), "UTILITY_WITNESS_CATEGORY");
			if ((verdict & Witness.EXECUTED) != 0) { executed[arm]++; }
		}
		boolean equivalent = true;
		int offset = 0;
		for (int a = 0; a < actions; a++)
		{
			for (int b = a + 1; b < actions; b++)
			{
				final var pair = PhantomCombatPairedEvidence.Pair.decode(proof.pairs(), offset);
				offset += PhantomCombatPairedEvidence.BYTES;
				require(pair.samples() == proof.blocks() && pair.leftExecuted() == executed[a] && pair.rightExecuted() == executed[b],
					"UTILITY_SHARED_LOOK_OR_EXECUTION");
				final double alpha = PhantomCombatPairedEvidence.alpha(actions);
				final int direction = pair.direction(alpha);
				if (direction != 0) { wins[direction > 0 ? a : b]++; }
				equivalent &= pair.samples() == proof.blocks() && pair.equivalent(alpha);
			}
		}
		int winner = -1;
		for (int a = 0; a < actions; a++)
		{
			if (wins[a] == actions - 1)
			{
				require(winner < 0, "UTILITY_AMBIGUOUS_PREFERENCE");
				winner = a;
			}
		}
		final String outcome = winner >= 0 ? "PREFERRED" : equivalent ? "EQUIVALENT" : "BUDGET_INCONCLUSIVE";
		require(winner == proof.winner() && outcome.equals(proof.outcome()), "UTILITY_OUTCOME_PROOF");
		return proof;
	}

	static Opening qualified(Cell cell, Proof proof)
	{
		final int preferred = proof.winner();
		if (preferred < 0) { return null; }
		final var action = cell.actions().get(preferred);
		for (int index = preferred; index < proof.witnesses().length; index += cell.actions().size())
		{
			if (Witness.confirms(action.kind(), proof.witnesses()[index])) { return action; }
		}
		return null;
	}

	static Path segment(Path root, int index)
	{
		return root.resolve("segments").resolve(String.format(Locale.ROOT, "%05d.tsv", index));
	}

	static String frame(Plan plan, int ordinal, String head, String payload)
	{
		final String body = line(plan.version().schema, plan.pin(), ordinal, head) + payload;
		return body + line("sha256", digest(body));
	}

	static Proof readProof(Path root, Plan plan, int ordinal, String head, String exact) throws IOException
	{
		final String body = signedBody(plan, exact);
		final int end = body.lastIndexOf("\nsha256\t");
		final String header = line(plan.version().schema, plan.pin(), ordinal, head);
		require(end >= header.length() && body.startsWith(header), "UTILITY_SEGMENT_CHAIN");
		final String payload = body.substring(header.length(), end + 1);
		require(body.equals(frame(plan, ordinal, head, payload)), "UTILITY_SEGMENT_HASH");
		return proof(payload, plan.cells().get(ordinal));
	}

	private static String signedBody(Plan plan, String exact) throws IOException
	{
		final String marker = "\nsignature\t";
		final int end = exact.lastIndexOf(marker);
		require(end >= 0, "UTILITY_MISSING_SIGNATURE");
		final String body = exact.substring(0, end + 1);
		verifySignature(plan.signer(), body, exact.substring(end + marker.length()));
		return body;
	}

	static String indexLine(Cell cell, Opening opening, String proof) { return line(cell.key(), opening, proof); }

	static String terminalLine(Plan plan, Launch launch, String state, int closed, int blocks, String head, Instant at)
	{
		return line(plan.version().schema, plan.pin(), digest(launch.exact()), state, closed, blocks, head, at);
	}

	static String publicationLine(Plan plan, Launch launch, String terminal, String index, int rows)
	{
		return line(plan.version().schema, plan.pin(), digest(launch.exact()), digest(terminal), digest(index), rows);
	}

	/** The approved plan pins this key before any course outcomes exist. */
	static PublicKey publicKey(String encoded) throws IOException
	{
		try
		{
			require(encoded.matches("[A-Za-z0-9_-]{59}"), "UTILITY_SIGNER");
			final byte[] bytes = Base64.getUrlDecoder().decode(encoded);
			final var key = KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(bytes));
			require(encoded.equals(Base64.getUrlEncoder().withoutPadding().encodeToString(key.getEncoded())), "UTILITY_SIGNER_ENCODING");
			return key;
		}
		catch (GeneralSecurityException | IllegalArgumentException invalid) { throw new IOException("UTILITY_SIGNER", invalid); }
	}

	static void verifySignature(String signer, String declaration, String encoded) throws IOException
	{
		try
		{
			require(encoded.matches("[A-Za-z0-9_-]{86}\n"), "UTILITY_SIGNATURE_ENCODING");
			final byte[] signature = Base64.getUrlDecoder().decode(encoded.stripTrailing());
			final var verifier = Signature.getInstance("Ed25519");
			verifier.initVerify(publicKey(signer));
			verifier.update(declaration.getBytes(StandardCharsets.UTF_8));
			require(verifier.verify(signature), "UTILITY_SIGNATURE");
		}
		catch (GeneralSecurityException | IllegalArgumentException invalid) { throw new IOException("UTILITY_SIGNATURE", invalid); }
	}

	static Generation verify(Path root, Plan plan) throws IOException
	{
		final var launch = readLaunch(root, plan);
		final String declaration = read(root.resolve("publication.tsv"), 1024);
		verifySignature(plan.signer(), declaration, read(root.resolve("publication.sig"), 128));
		final String terminal = read(root.resolve("terminal.tsv"), 1024);
		final var t = fields(terminal.stripTrailing(), 8);
		final int closed = Integer.parseInt(t[4]), expectedBlocks = Integer.parseInt(t[5]);
		final Instant at = Instant.parse(t[7]);
		require(closed >= 0 && closed <= plan.cells().size() && expectedBlocks >= 0 && expectedBlocks <= plan.version().blocks
			&& !at.isBefore(launch.start()) && !at.isAfter(Instant.now())
			&& switch (t[3])
			{
				case "COURSE_COMPLETE" -> closed == plan.cells().size();
				case "COURSE_NO_NEW_TRAIN_CELLS" -> plan.version() == Version.OBSERVED && plan.cells().isEmpty() && closed == 0;
				case "COURSE_DEADLINE" -> closed < plan.cells().size() && !at.isBefore(launch.deadline());
				case "COURSE_DISK_LIMIT" -> closed < plan.cells().size();
				default -> false;
			}, "UTILITY_TERMINAL");
		final Path segments = root.resolve("segments");
		require(segments.equals(segments.toRealPath()) && Files.isDirectory(segments, LinkOption.NOFOLLOW_LINKS), "UTILITY_SEGMENTS_PATH");
		try (var files = Files.list(segments))
		{
			require(files.limit(closed + 1L).count() == closed, "UTILITY_SEGMENT_COUNT");
		}
		final var rows = new HashMap<String, Opening>();
		final var prefixes = new HashSet<Prefix>();
		final var index = new StringBuilder(line(plan.version().schema, plan.pin(), digest(terminal)));
		String head = plan.pin();
		int blocks = 0;
		for (int i = 0; i < closed; i++)
		{
			final String exact = read(segment(root, i), MAX_PROOF);
			final var proof = readProof(root, plan, i, head, exact);
			head = digest(exact);
			blocks = Math.addExact(blocks, proof.blocks());
			final var cell = plan.cells().get(i);
			final var opening = qualified(cell, proof);
			if (opening != null)
			{
				rows.put(cell.key(), opening);
				prefixes.add(cell.prefix());
				index.append(indexLine(cell, opening, head));
			}
		}
		require(blocks == expectedBlocks && terminal.equals(terminalLine(plan, launch, t[3], closed, blocks, head, at)), "UTILITY_TERMINAL_CHAIN");
		final String exported = read(root.resolve("index.tsv"), MAX_PLAN);
		require(exported.contentEquals(index) && declaration.equals(publicationLine(plan, launch, terminal, exported, rows.size())),
			"UTILITY_PUBLICATION");
		return new Generation(Set.copyOf(prefixes), Map.copyOf(rows), digest(exported), digest(terminal), declaration);
	}

	static void attest(Path dist, Plan plan, Launch launch, Generation generation) throws IOException
	{
		final Path tool = dist.resolve("tools").resolve(DIRECTORY);
		final String listed = read(tool.resolve("artifacts.tsv"), 4096);
		require(digest(listed).equals(plan.artifact()) && plan.live(), "UTILITY_ARTIFACT");
		final var expected = new StringBuilder(ARTIFACTS + "\n");
		for (String name : JARS) { expected.append(line(name, PhantomSimCompatibility052.fileFingerprint(tool.resolve("runner").resolve(name)))); }
		require(listed.contentEquals(expected), "UTILITY_ARTIFACT_JAR");
		final Path core = tool.resolve("runner/TrainerCore.jar");
		final var source = new PhantomPublishedModelCompatibility.Source(plan.pin(), plan.source(), plan.artifact(), plan.stock(),
			digest(launch.exact()), generation.terminal(), digest(generation.declaration()), generation.index(),
			PhantomSimCompatibility052.fileFingerprint(core));
		PhantomPublishedModelCompatibility.check(dist, MODEL, core, source);
	}

	private static String[] fields(String text, int size) throws IOException
	{
		final String[] fields = text.split("\t", -1);
		require(fields.length == size, "UTILITY_FIELDS");
		return fields;
	}
}
