package org.l2jmobius.gameserver.phantoms.combat;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Sample;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledgeStore.Generation;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledgeStore.Receipt;

/** Optional off-tick export of already committed ordinary native observations. Independent of Academy use in decisions. */
final class AcademyLiveFeedback
{
	private static final long BUDGET = 256L * 1024 * 1024;
	private static final int BATCH_BYTES = 1024 * 1024;
	private final Path root;
	private final String engine;
	private final String stock;
	private long bytes;

	static AcademyLiveFeedback open(Path game, Path v2) throws IOException
	{
		if (!Boolean.getBoolean("phantom.academy.liveFeedback")) { return null; }
		final Path dist = game.getParent();
		if (dist == null || !game.endsWith("game") || !dist.endsWith("dist") || !v2.equals(dist.resolve("learned/combat-v2")))
		{ throw new IOException("ACADEMY_LIVE_SOURCE_LAYOUT"); }
		final Path root = dist.resolve("learned/combat-academy/native-live");
		for (Path part : List.of(dist, v2.getParent(), root.getParent(), root))
		{
			if (Files.notExists(part, NOFOLLOW_LINKS)) { Files.createDirectory(part); }
			if (!Files.isDirectory(part, NOFOLLOW_LINKS) || Files.readAttributes(part, java.nio.file.attribute.BasicFileAttributes.class, NOFOLLOW_LINKS).isOther()
				|| !part.equals(part.toRealPath())) { throw new IOException("ACADEMY_LIVE_DIRECTORY"); }
		}
		return new AcademyLiveFeedback(root, AcademyKnowledge.enginePin(), AcademyKnowledge.stockPin(game, true));
	}

	private AcademyLiveFeedback(Path root, String engine, String stock) throws IOException
	{
		this.root = root;
		this.engine = engine;
		this.stock = stock;
		try (var entries = Files.newDirectoryStream(root))
		{
			int count = 0;
			for (Path path : entries)
			{
				if (++count > 65536 || !Files.isRegularFile(path, NOFOLLOW_LINKS) || !path.equals(path.toRealPath()))
				{ throw new IOException("ACADEMY_LIVE_STORAGE_LAYOUT"); }
				bytes = Math.addExact(bytes, Files.size(path));
				if (bytes > BUDGET) { throw new IOException("ACADEMY_LIVE_STORAGE_BUDGET"); }
			}
		}
	}

	void committed(Generation generation, List<Sample> observations) throws IOException
	{
		if (observations.isEmpty()) { return; }
		if (generation == null || generation.lineage() == null) { throw new IOException("ACADEMY_LIVE_SOURCE_GENERATION"); }
		final StringBuilder body = new StringBuilder("NATIVE_LIVE/066/1\t").append(engine).append('\t').append(stock).append('\t')
			.append(generation.contentFingerprint()).append('\t').append(generation.lineage()).append('\t').append(generation.revision()).append('\n');
		for (var sample : observations)
		{
			if (sample.source != PhantomCombatKnowledge.Source.NATIVE) { throw new IOException("ACADEMY_LIVE_SOURCE_DOMAIN"); }
			final ByteBuffer key = ByteBuffer.allocate(Receipt.BYTES);
			Receipt.of(sample).write(key);
			body.append(HexFormat.of().formatHex(key.array())).append('\t').append(sample.skill.id()).append('\t').append(sample.skill.rank())
				.append('\t').append(sample.skill.definition()).append('\t').append(sample.time).append('\t').append(sample.expected)
				.append('\t').append(sample.observed).append('\t').append(sample.context).append('\t')
				.append(sample.nativeLink == null ? "-" : sample.nativeLink).append('\t').append(sample.decisionShots).append('\n');
			if (body.length() > BATCH_BYTES) { throw new IOException("ACADEMY_LIVE_BATCH_LIMIT"); }
		}
		final String text = body.toString();
		final byte[] data = text.getBytes(StandardCharsets.UTF_8);
		final Path file = root.resolve(PhantomCombatScenarioGenerator.digest(text) + ".tsv");
		if (Files.exists(file, NOFOLLOW_LINKS))
		{
			if (!PhantomCombatTrainingCampaign.read(file, BATCH_BYTES).equals(text)) { throw new IOException("ACADEMY_LIVE_BATCH_CONFLICT"); }
			return;
		}
		if (data.length > BATCH_BYTES || bytes + data.length > BUDGET) { throw new IOException("ACADEMY_LIVE_STORAGE_BUDGET"); }
		final Path temp = root.resolve("." + UUID.randomUUID() + ".pending");
		try
		{
			try (var channel = FileChannel.open(temp, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE, NOFOLLOW_LINKS))
			{
				final ByteBuffer buffer = ByteBuffer.wrap(data);
				while (buffer.hasRemaining()) { channel.write(buffer); }
				channel.force(true);
			}
			Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE);
			bytes += data.length;
		}
		finally { Files.deleteIfExists(temp); }
	}
}
