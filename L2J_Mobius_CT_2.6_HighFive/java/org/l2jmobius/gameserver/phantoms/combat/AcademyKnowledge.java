package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

import org.l2jmobius.gameserver.model.item.type.WeaponType;

/** Read only an explicitly selected, immutable native academy generation, outside the combat tick. */
public final class AcademyKnowledge
{
	static final String SCHEMA = "ACADEMY_NATIVE/063/1";
	static final String OBJECTIVE_SCHEMA = "ACADEMY_NATIVE/064/1";
	static final String CURRICULUM_SCHEMA = "ACADEMY_NATIVE/065/1";
	static final String CURRICULUM_BLIND_SCHEMA = "ACADEMY_NATIVE/065/BLIND/1";
	static final int MAX_BYTES = 4 * 1024 * 1024;
	static final int MAX_ROWS = 8192;
	static final int CURRICULUM_MAX_BYTES = 16 * 1024 * 1024;
	static final int CURRICULUM_MAX_ROWS = 65_536;
	private static final int CURRICULUM_MAX_LINE = 512;
	private static final Set<String> MECHANICS = Set.of("BASIC", "P_DAMAGE", "M_DAMAGE", "HEAL", "BUFF", "CONTROL", "AGGRO", "SUMMON", "MOVE", "POTION");
	private static final String DOMAIN = "(?:PVE|PVP)/";
	private static final String GEAR = "[A-Z_]+:(?:NONE|D|C|B|A|S|S80|S84):";
	private static final String SHOT = "(?:NONE|SS|SPS|BSS):";
	private static final String TARGET = "(?:NPC|PLAYER_HP|PLAYER_CP):";
	private static final String ANGLE = "(?:FRONT|SIDE|REAR):";
	private static final String FORM = "T[0-9]+";
	private static final String RANK = "[1-9][0-9]*:[1-9][0-9]*:";
	private static final Pattern OBSERVATION = Pattern.compile(DOMAIN + "UNMODELED:" + FORM);
	private static final Map<String, Pattern> FEATURES = Map.of(
		"BASIC", Pattern.compile(DOMAIN + "READY/W:" + GEAR + SHOT + ANGLE + TARGET + FORM),
		"P_DAMAGE", Pattern.compile(DOMAIN + "READY/PD:" + RANK + GEAR + SHOT + ANGLE + TARGET + FORM),
		"M_DAMAGE", Pattern.compile(DOMAIN + "READY/MD:" + RANK + GEAR + SHOT + "ANY:" + TARGET + FORM),
		"HEAL", Pattern.compile(DOMAIN + "READY/H:" + RANK + "(?:ONE|SELF|PARTY|PARTY_MEMBER|PARTY_OTHER):" + GEAR + SHOT
			+ "(?:MAGE|OTHER):(?:ALLY|SELF):" + FORM));
	private static final Pattern RELATION_KEY = Pattern.compile("(?:H|O)\\|[0-9]+:[0-9]+:" + SHOT.substring(0, SHOT.length() - 1)
		+ "\\|[0-9]+:[0-9]+:" + SHOT.substring(0, SHOT.length() - 1)
		+ "\\|[A-Z_]+:(?:NONE|D|C|B|A|S|S80|S84)\\|(?:FRONT|REAR|SIDE|ALLY|SELF)\\|[0-3]:[0-3]\\|T[0-9]+");
	private static final AcademyKnowledge EMPTY = new AcademyKnowledge(Map.of(), Map.of(), false);
	private final Map<String, Double> factors;
	private final List<Relation> legacyRelations;
	private final Map<String, Relation> indexedRelations;
	private final Map<Incumbent, Set<Integer>> opponents;

	private record Incumbent(boolean support, int id) { }

	record Relation(String key, int first, int second, int preference)
	{
		boolean support() { return key.startsWith("H|"); }
		int winner() { return preference < 0 ? first : second; }
	}

	private AcademyKnowledge(Map<String, Double> factors, Map<String, Relation> relations, boolean indexed)
	{
		this.factors = indexed ? Collections.unmodifiableMap(factors) : Map.copyOf(factors);
		legacyRelations = indexed ? List.of() : List.copyOf(relations.values());
		indexedRelations = indexed ? Collections.unmodifiableMap(relations) : Map.of();
		final var candidates = new HashMap<Incumbent, Set<Integer>>();
		for (var relation : indexedRelations.values())
		{
			candidates.computeIfAbsent(new Incumbent(relation.support(), relation.first()), ignored -> new HashSet<>()).add(relation.second());
			candidates.computeIfAbsent(new Incumbent(relation.support(), relation.second()), ignored -> new HashSet<>()).add(relation.first());
		}
		candidates.replaceAll((ignored, ids) -> Set.copyOf(ids));
		opponents = Map.copyOf(candidates);
	}
	public static AcademyKnowledge empty() { return EMPTY; }
	public int size() { return factors.size(); }
	List<Relation> legacyRelations() { return legacyRelations; }
	Set<Integer> opponents(boolean support, int incumbent) { return opponents.getOrDefault(new Incumbent(support, incumbent), Set.of()); }
	Relation relation(String key) { return indexedRelations.get(key); }
	static boolean validRelation(String key) { return RELATION_KEY.matcher(key).matches(); }
	public boolean contains(String mechanic, String context) { return factors.containsKey(mechanic + "\t" + context); }

	public double factor(String mechanic, String context)
	{
		return factors.getOrDefault(mechanic + "\t" + context, 1d);
	}

	static boolean valid(String mechanic, String context)
	{
		return MECHANICS.contains(mechanic) && (OBSERVATION.matcher(context).matches() || publishable(mechanic, context));
	}

	static boolean publishable(String mechanic, String context)
	{
		final var pattern = FEATURES.get(mechanic);
		return pattern != null && pattern.matcher(context).matches();
	}

	static String enginePin() throws IOException
	{
		return PhantomSimCompatibility052.fileFingerprint(PhantomSimCompatibility052.strictLoadedJar(AcademyKnowledge.class));
	}

	/** Bind definitions used by the native stock forecast. Compute only when staging or loading a generation. */
	static String stockPin(Path datapack) throws IOException
	{
		final Path root = datapack.toRealPath();
		try
		{
			final var digest = java.security.MessageDigest.getInstance("SHA-256");
			for (String relative : List.of("data/stats", "data/scripts/handlers", "data/zones", "data/ElementalAttributeData.xml", "data/EnchantSkillGroups.xml",
				"config/Player.ini", "config/NPC.ini", "config/Rates.ini", "config/General.ini", "config/GeoEngine.ini", "config/Custom/ClassBalance.ini",
				"config/Custom/ServitorShare.ini", "config/Custom/ChampionMonsters.ini"))
			{
				final Path input = root.resolve(relative);
				if (!Files.exists(input, LinkOption.NOFOLLOW_LINKS))
				{
					if (relative.equals("data/stats") || relative.equals("data/scripts/handlers") || relative.equals("data/zones"))
					{ throw new IOException("ACADEMY_STOCK_DEFINITIONS_ABSENT"); }
					continue;
				}
				if (!input.equals(input.toRealPath())) { throw new IOException("ACADEMY_STOCK_ALIAS"); }
				if (Files.isRegularFile(input, LinkOption.NOFOLLOW_LINKS)) { PhantomCombatContextCatalog.hashFile(root, input, digest); continue; }
				try (var stream = Files.walk(input, 12))
				{
					final String extension = relative.equals("data/scripts/handlers") ? ".java" : ".xml";
					final List<Path> files = stream.filter(f -> f.getFileName().toString().endsWith(extension)).limit(32001).sorted().toList();
					if (files.isEmpty() || files.size() > 32000) { throw new IOException("ACADEMY_DEFINITION_LIMIT"); }
					for (Path file : files)
					{
						if (!file.equals(file.toRealPath()) || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
						{ throw new IOException("ACADEMY_STOCK_ALIAS"); }
						PhantomCombatContextCatalog.hashFile(root, file, digest);
					}
				}
			}
			return java.util.HexFormat.of().formatHex(digest.digest());
		}
		catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
	}

	public static AcademyKnowledge load(Path generation) throws IOException
	{
		final java.io.File datapack = org.l2jmobius.gameserver.config.ServerConfig.DATAPACK_ROOT;
		return load(generation, stockPin(datapack == null ? Path.of(".") : datapack.toPath()));
	}

	static AcademyKnowledge load(Path generation, String expectedStock) throws IOException
	{
		return load(generation, expectedStock, false);
	}

	/** Used only by the isolated blind worker with the frozen provisional generation. */
	static AcademyKnowledge loadBlind(Path generation, String expectedStock) throws IOException
	{
		return load(generation, expectedStock, true);
	}

	private static AcademyKnowledge load(Path generation, String expectedStock, boolean blind) throws IOException
	{
		final Path file = generation.toAbsolutePath().normalize();
		if (!file.equals(file.toRealPath()) || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)
			|| !file.getFileName().toString().matches("[0-9a-f]{64}\\.academy")) { throw new IOException("ACADEMY_GENERATION_PATH"); }
		final String body = readGeneration(file, blind ? CURRICULUM_BLIND_SCHEMA : CURRICULUM_SCHEMA);
		if (!file.getFileName().toString().equals(PhantomCombatScenarioGenerator.digest(body) + ".academy") || !body.endsWith("\n"))
		{ throw new IOException("ACADEMY_GENERATION_DIGEST"); }
		final var lines = body.lines().iterator();
		final String[] header = lines.next().split("\t", 6);
		final boolean curriculum = (blind ? CURRICULUM_BLIND_SCHEMA : CURRICULUM_SCHEMA).equals(header[0]);
		final boolean objectives = !blind && OBJECTIVE_SCHEMA.equals(header[0]);
		if (header.length != 5 || !(curriculum || objectives || !blind && SCHEMA.equals(header[0]))
			|| !header[4].equals(expectedStock) || curriculum && (body.indexOf('\r') >= 0 || !header[4].matches("[a-f0-9]{64}"))
			|| !header[1].equals(enginePin()) || !header[2].matches("[a-f0-9]{64}") || !header[3].matches("[a-f0-9]{64}"))
		{ throw new IOException("ACADEMY_GENERATION_BINDING"); }
		final int maximumRows = curriculum ? CURRICULUM_MAX_ROWS : MAX_ROWS;
		final var factors = new HashMap<String, Double>();
		final Map<String, Relation> relations = curriculum ? new HashMap<>() : new TreeMap<>();
		try
		{
			int rows = 0;
			while (lines.hasNext())
			{
				if (++rows > maximumRows) { throw new IOException("ACADEMY_GENERATION_ROW_LIMIT"); }
				final String line = lines.next();
				if (curriculum && line.length() > CURRICULUM_MAX_LINE) { throw new IOException("ACADEMY_GENERATION_ROW_LENGTH"); }
				final String[] f = line.split("\t", 6);
				if (f.length == 5 && f[0].equals("CHOICE") && (objectives || curriculum) && validRelation(f[1]))
				{
					final String[] key = f[1].split("\\|");
					final String[] a = key[1].split(":"), b = key[2].split(":");
					final int first = Integer.parseInt(a[0]), second = Integer.parseInt(b[0]);
					final int preference = Integer.parseInt(f[2]);
					final int minimum = preference == 0 ? 16 : 8;
					if (first >= second || preference < -1 || preference > 1 || Integer.parseInt(f[3]) < minimum
						|| Integer.parseInt(f[4]) < minimum || !curriculum && relations.size() >= 128
						|| curriculum && !validCurriculumRelation(key, a, b, first, second)
						|| relations.putIfAbsent(f[1], new Relation(f[1], first, second, preference)) != null)
					{ throw new IOException("ACADEMY_GENERATION_CHOICE"); }
					continue;
				}
				if (f.length != 5 || !publishable(f[0], f[1])) { throw new IOException("ACADEMY_GENERATION_FEATURE"); }
				final double factor = Double.parseDouble(f[2]);
				if (!(factor >= .9 && factor <= 1.1) || Integer.parseInt(f[3]) < 2 || Integer.parseInt(f[4]) < 2
					|| factors.putIfAbsent(f[0] + "\t" + f[1], factor) != null) { throw new IOException("ACADEMY_GENERATION_ROW"); }
			}
		}
		catch (NumberFormatException error) { throw new IOException("ACADEMY_GENERATION_NUMERIC", error); }
		return new AcademyKnowledge(factors, relations, curriculum);
	}

	private static boolean validCurriculumRelation(String[] key, String[] a, String[] b, int first, int second)
	{
		final boolean support = key[0].equals("H");
		final boolean recipientPosition = key[4].equals("ALLY") || key[4].equals("SELF");
		if (support != recipientPosition || support && first == 0 || !canonicalRank(a, first) || !canonicalRank(b, second)
			|| !key[6].equals("T" + Integer.parseInt(key[6].substring(1)))) { return false; }
		try { WeaponType.valueOf(key[3].substring(0, key[3].indexOf(':'))); }
		catch (IllegalArgumentException unknownWeapon) { return false; }
		return true;
	}

	private static boolean canonicalRank(String[] action, int id)
	{
		final int rank = Integer.parseInt(action[1]);
		return (id == 0 ? rank == 0 : rank > 0) && action[0].equals(Integer.toString(id)) && action[1].equals(Integer.toString(rank));
	}

	private static String readGeneration(Path file, String extendedSchema) throws IOException
	{
		try (var channel = FileChannel.open(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS))
		{
			final long size = channel.size();
			if (size < 1 || size > CURRICULUM_MAX_BYTES) { throw new IOException("ACADEMY_GENERATION_BYTE_LIMIT"); }
			ByteBuffer prefix = null;
			if (size > MAX_BYTES)
			{
				// Only the explicitly requested new schema may allocate beyond the legacy cold-read budget.
				final String marker = extendedSchema + "\t";
				prefix = ByteBuffer.allocate(marker.length());
				readFully(channel, prefix);
				if (!marker.equals(StandardCharsets.US_ASCII.decode(prefix.flip()).toString()))
				{ throw new IOException("ACADEMY_GENERATION_BYTE_LIMIT"); }
			}
			final var bytes = ByteBuffer.allocate((int) size);
			if (prefix != null) { bytes.put(prefix.rewind()); }
			readFully(channel, bytes);
			if (channel.size() != size) { throw new IOException("ACADEMY_GENERATION_BYTE_LIMIT"); }
			return StandardCharsets.UTF_8.newDecoder().decode(bytes.flip()).toString();
		}
	}

	private static void readFully(FileChannel channel, ByteBuffer bytes) throws IOException
	{
		while (bytes.hasRemaining())
		{
			if (channel.read(bytes) < 0) { throw new IOException("ACADEMY_GENERATION_TRUNCATED"); }
		}
	}
}
