package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Read only an explicitly selected, immutable native academy generation, outside the combat tick. */
public final class AcademyKnowledge
{
	static final String SCHEMA = "ACADEMY_NATIVE/063/1";
	static final int MAX_BYTES = 4 * 1024 * 1024;
	static final int MAX_ROWS = 8192;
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
	private static final AcademyKnowledge EMPTY = new AcademyKnowledge(Map.of());
	private final Map<String, Double> factors;

	private AcademyKnowledge(Map<String, Double> factors) { this.factors = Map.copyOf(factors); }
	public static AcademyKnowledge empty() { return EMPTY; }
	public int size() { return factors.size(); }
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
		final Path file = generation.toAbsolutePath().normalize();
		if (!file.equals(file.toRealPath()) || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)
			|| !file.getFileName().toString().matches("[0-9a-f]{64}\\.academy")) { throw new IOException("ACADEMY_GENERATION_PATH"); }
		final String body = PhantomCombatTrainingCampaign.read(file, MAX_BYTES);
		if (!file.getFileName().toString().equals(PhantomCombatScenarioGenerator.digest(body) + ".academy") || !body.endsWith("\n"))
		{ throw new IOException("ACADEMY_GENERATION_DIGEST"); }
		final List<String> lines = body.lines().limit(MAX_ROWS + 2L).toList();
		final String[] header = lines.getFirst().split("\t", -1);
		if (lines.size() > MAX_ROWS + 1 || header.length != 5 || !SCHEMA.equals(header[0]) || !header[4].equals(expectedStock)
			|| !header[1].equals(enginePin()) || !header[2].matches("[a-f0-9]{64}") || !header[3].matches("[a-f0-9]{64}"))
		{ throw new IOException("ACADEMY_GENERATION_BINDING"); }
		final var factors = new HashMap<String, Double>();
		try
		{
			for (int i = 1; i < lines.size(); i++)
			{
				final String[] f = lines.get(i).split("\t", -1);
				if (f.length != 5 || !publishable(f[0], f[1])) { throw new IOException("ACADEMY_GENERATION_FEATURE"); }
				final double factor = Double.parseDouble(f[2]);
				if (!(factor >= .9 && factor <= 1.1) || Integer.parseInt(f[3]) < 2 || Integer.parseInt(f[4]) < 2
					|| factors.putIfAbsent(f[0] + "\t" + f[1], factor) != null) { throw new IOException("ACADEMY_GENERATION_ROW"); }
			}
		}
		catch (NumberFormatException error) { throw new IOException("ACADEMY_GENERATION_NUMERIC", error); }
		return new AcademyKnowledge(factors);
	}
}
