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
	static final String PRODUCT_SCHEMA = "ACADEMY_NATIVE/066/1";
	static final String PRODUCT_BLIND_SCHEMA = "ACADEMY_NATIVE/066/BLIND/1";
	public enum Product { EFFECT, CHOICE, SEQUENCE, GROUP }
	public record ComponentEstimate(String feature, double change, int fittedBlocks, int qualifiedBlocks)
	{
		public ProbabilityInterval probabilityInterval()
		{ return probabilityFeature(feature) ? AcademyKnowledge.probabilityInterval(change, fittedBlocks) : null; }
	}
	public record ProbabilityInterval(double lower, double upper) { }

	static boolean probabilityFeature(String feature) { return feature.contains(":TRIAL:"); }

	/** Two-sided 95% Wilson interval. Each observed trial is from a distinct resolved scene. */
	static ProbabilityInterval probabilityInterval(double rate, int n)
	{
		if (!Double.isFinite(rate) || rate < 0 || rate > 1 || n < 1) { throw new IllegalArgumentException("ACADEMY_PROBABILITY_SAMPLE"); }
		final double z = 1.959963984540054, zz = z * z;
		final double scale = 1 + zz / n;
		final double center = (rate + zz / (2 * n)) / scale;
		final double radius = z * Math.sqrt(rate * (1 - rate) / n + zz / (4d * n * n)) / scale;
		return new ProbabilityInterval(Math.max(0, center - radius), Math.min(1, center + radius));
	}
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
	private static final String POOL_LEVEL = "(?:[1-9]|[1-7][0-9]|8[0-5])";
	private static final Pattern EXTENDED_RELATION = Pattern.compile("(?:P|R(?:[0-9]+|[BM][LNH][GS]?)|E[0-9]+|C(?:RED|BLUE)[0-9]+"
		+ "|F[NBR][AP][RM][GS][LNH]:[0-9]{1,3}:" + POOL_LEVEL + ":[1-9])\\|[0-9]+:[0-9]+:(?:NONE|SS|SPS|BSS)"
		+ "\\|[0-9]+:[0-9]+:(?:NONE|SS|SPS|BSS)\\|[A-Z_]+:(?:NONE|D|C|B|A|S|S80|S84)\\|(?:FRONT|REAR|SIDE)\\|(?:U|[0-3]):[0-3]\\|T0");
	private static final Pattern COMPONENT_CONTEXT = Pattern.compile("K@(?:0:0|[1-9][0-9]{0,5}:[1-9][0-9]{0,3})@[0-9]{1,3}:" + POOL_LEVEL
		+ "@[0-9]{1,9}:[0-9]{1,5}:[0-9]{1,6}:[0-7]:[0-9]{1,12}:[0-9]{1,12}:[0-9a-f]{64}"
		+ "(?::TALISMAN:[1-9][0-9]{0,8}:[0-9]{1,9})?"
		+ "(?::AGATHION:[1-9][0-9]{0,8})?"
		+ "(?:@LINK:[0-9]{1,9}:[0-9]{1,3}:[0-9]{1,12}:[0-9]{1,12}:[0-3](?::(?:P[1-9][0-9]{0,8}|S[1-9][0-9]{0,5}:[1-9][0-9]{0,3}):[0-3]:[0-7]:[0-3](?::H)?)?)?"
		+ "(?:@NPC_CAST:(?:[1-9][0-9]{0,8}:[1-9][0-9]{0,2}:(?:NORMAL|BLUE|RED)|R[BM][LNH]))?"
		+ "(?:@STATUS:[0-9a-f]{64})?"
		+ "@(?:PVP:UNKNOWN:(?:FRONT|REAR|SIDE):[0-3]:-?[0-9]{1,10}|NPC_RAID_SELF:[0-3]:[0-3]:-?[0-9]{1,10}:-?[0-9]{1,10}|(?:SELF|ALLY|SUMMON|TRAP|EPIC|RAID|RED|BLUE|NPC)"
		+ ":[0-9]{1,9}:[0-9]{1,3}:[0-9]{1,12}:[0-9]{1,12}:[0-3]:[0-3]:-?[0-9]{1,10}:-?[0-9]{1,10})"
		+ "(?:@(?:ITEM|GROUND|ZONE):[1-9][0-9]{0,8})?(?:@AREA:[1-9]x[1-9])?");
	private static final Pattern COMPONENT_ATOM = Pattern.compile("(?:-1|[0-9]{1,3}):[A-Z_]{1,32}:[A-Za-z][A-Za-z0-9_]{0,79}:[A-Z_]{1,32}:[A-Z0-9_]{1,48}:(?:OWNER|SOURCE|TARGET|SECONDARY_ALLY|SECONDARY_ENEMY|LINKED_NEW)");
	private static final Pattern CAST_MP_CONTEXT = Pattern.compile("K@[1-9][0-9]{0,5}:[1-9][0-9]{0,3}@CAST_MP");
	private static final Pattern NPC_BURST_CONTEXT = Pattern.compile("K@[1-9][0-9]{0,5}:[1-9][0-9]{0,3}@NPC_BURST:(?:NORMAL|BLUE|RED|RB|RM)[LNH]");
	static final String MP_RESIDUAL = "-1:INTRINSIC:Cast:DEBIT:MP_RESIDUAL:OWNER";
	static final String NPC_BURST_FACTOR = "-1:INTRINSIC:NpcBurst:INSTANT:HP_FACTOR:OWNER";
	static final String MP_DEBIT = "-1:INTRINSIC:Cast:DEBIT:MP_COST:OWNER";
	private static final Pattern POLICY_ROSTER = Pattern.compile("[SG]@[0-9]{1,3}:[1-9][0-9]?(?::[0-9]{1,3}:[1-9][0-9]?){0,8}(?::(?:H[1-8]:[1-9][0-9]{0,5}:[1-9][0-9]{0,3}|D[1-8]:(?:0:0|[1-9][0-9]{0,5}:[1-9][0-9]{0,3})))?@");
	private static final AcademyKnowledge EMPTY = new AcademyKnowledge(Map.of(), Map.of(), Map.of(), false, false);
	private final Map<String, List<ComponentEstimate>> components;
	private final Set<Long> componentRanks;
	private final boolean products;
	private final Map<String, Double> factors;
	private final List<Relation> legacyRelations;
	private final Map<String, Relation> indexedRelations;
	private final Map<Incumbent, Set<Integer>> opponents;

	private record Incumbent(boolean support, int id) { }

	record Relation(String key, int first, int second, int preference)
	{
		boolean support() { final String value = bare(key); return supportDomain(value.substring(0, value.indexOf('|'))); }
		int winner() { return preference < 0 ? first : second; }
	}

	private AcademyKnowledge(Map<String, Double> factors, Map<String, Relation> relations, Map<String, List<ComponentEstimate>> components,
		boolean indexed, boolean products)
	{
		this.components = Map.copyOf(components);
		final var ranks = new HashSet<Long>();
		for (String context : components.keySet())
		{
			final int colon = context.indexOf(':'), end = context.indexOf('@', colon);
			ranks.add(((long) Integer.parseInt(context.substring(2, colon)) << 32) | Integer.parseInt(context.substring(colon + 1, end)));
		}
		componentRanks = Set.copyOf(ranks);
		this.products = products;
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
	boolean products() { return products; }
	public boolean hasComponents(String context) { return components.containsKey(context); }
	boolean hasComponentRank(int skill, int rank) { return componentRanks.contains(((long) skill << 32) | rank); }
	public List<ComponentEstimate> components(String context) { return components.getOrDefault(context, List.of()); }
	void forEachComponent(java.util.function.Consumer<ComponentEstimate> accept)
	{ components.values().forEach(bucket -> bucket.forEach(accept)); }
	static boolean validComponentContext(String key) { return COMPONENT_CONTEXT.matcher(key).matches(); }
	static String areaContext(String key, int allies, int enemies) { return key + "@AREA:" + allies + "x" + enemies; }
	static boolean validNpcBurstFactor(double value) { return value >= .25 && value <= 4; }
	static boolean validComponent(String feature)
	{
		final int split = feature.indexOf('!');
		if (split <= 0) { return false; }
		final String context = feature.substring(0, split), atom = feature.substring(split + 1);
		if (CAST_MP_CONTEXT.matcher(context).matches()) { return atom.equals(MP_RESIDUAL); }
		if (NPC_BURST_CONTEXT.matcher(context).matches()) { return atom.equals(NPC_BURST_FACTOR); }
		return validComponentContext(context) && COMPONENT_ATOM.matcher(atom).matches()
			&& (!atom.contains(":EffectZone:") || context.contains("@ZONE:")
				&& atom.matches("-1:INTRINSIC:EffectZone:(?:TRIAL:ZONE_PULSE|ADMISSION:ZONE_CONDITION):(?:OWNER|SOURCE)")
				&& (!atom.endsWith(":SOURCE") || context.contains("@NPC_CAST:")))
			&& (!probabilityFeature(atom) || atom.equals("-1:INTRINSIC:BasicAttack:TRIAL:HIT:TARGET")
				|| atom.equals("-1:INTRINSIC:BasicAttack:TRIAL:CRIT_GIVEN_HIT:TARGET")
				|| atom.equals("-1:INTRINSIC:EffectZone:TRIAL:ZONE_PULSE:OWNER")
				|| context.contains("@ZONE:") && context.contains("@NPC_CAST:")
					&& (atom.equals("-1:INTRINSIC:EffectZone:TRIAL:ZONE_PULSE:SOURCE") || atom.endsWith(":TRIAL:RESIST:SOURCE"))
				|| atom.endsWith(":TRIAL:RESIST:TARGET") || atom.endsWith(":TRIAL:RESIST:OWNER")
				|| atom.endsWith(":TRIAL:INSTANT_RESIST:TARGET") || atom.endsWith(":TRIAL:INSTANT_RESIST:OWNER")
				|| context.matches("K@(?:9049|905[0-4]):1@.*@ITEM:1547[4-9]")
					&& atom.matches("-1:INTRINSIC:BeastFarm:TRIAL:BEAST_(?:GROWTH|TAMED):TARGET")
				|| context.matches("K@(?:27|3155):[0-9]{1,2}@.*@NPC:21240003:.*")
					&& atom.matches("[0-9]{1,3}:GENERAL:OpenDoor:TRIAL:DOOR_UNLOCK:TARGET")
				|| atom.matches("[0-9]{1,3}:PASSIVE:TriggerSkillByDamageDealt:TRIAL:PROC_ROLL:OWNER")
				|| context.contains("@NPC_CAST:") && atom.matches("[0-9]{1,3}:PASSIVE:TriggerSkillByDamageReceived:TRIAL:PROC_ROLL:SOURCE")
				|| atom.matches("[0-9]{1,3}:(?:GENERAL|PASSIVE):TriggerSkillByDamageReceived:TRIAL:PROC_ROLL(?:_CHILD_[1-9][0-9]*_[1-9][0-9]*_[0-9]{1,3})?:(?:OWNER|TARGET|SECONDARY_ALLY)")
				|| atom.matches("-1:EQUIPMENT:(?:Weapon[1-9][0-9]{0,8}:TRIAL:PROC_(?:MAGIC|CRITICAL)"
					+ "|Option[1-9][0-9]{0,8}:TRIAL:PROC_(?:MAGIC|ATTACK|CRITICAL))_CHILD_[1-9][0-9]*_[1-9][0-9]*"
					+ ":(?:OWNER|TARGET|SECONDARY_ALLY|SECONDARY_ENEMY)")
				|| atom.matches("-1:EQUIPMENT:Weapon[1-9][0-9]{0,8}:TRIAL:(?:ATTACK_MP_DISCOUNT|SS_(?:DISCOUNT|PAID)_[1-9][0-9]{0,8}):OWNER")
				|| atom.matches("[0-9]{1,3}:[A-Z_]{1,32}:SummonCubic:TRIAL:CUBIC_ACTIVATION:(?:OWNER|SECONDARY_ALLY)"))
			&& context.contains("@AREA:") == (atom.endsWith(":SECONDARY_ALLY") || atom.endsWith(":SECONDARY_ENEMY"))
			&& (!atom.endsWith(":LINKED_NEW") || atom.equals("-1:INTRINSIC:Summon:LINK:SUMMON_CREATED:LINKED_NEW"));
	}
	static boolean validRelation(String key)
	{
		return validComponentContext(key) || policyRelation(Product.CHOICE, key) || policyRelation(Product.SEQUENCE, key) || policyRelation(Product.GROUP, key);
	}
	static String bare(String key) { return key.substring(key.lastIndexOf('@') + 1); }
	private static boolean supportDomain(String domain)
	{ return domain.equals("H") || domain.equals("B") || domain.equals("HPVP") || domain.equals("BPVP"); }
	static boolean policyRelation(Product product, String key)
	{
		if (product == Product.CHOICE)
		{
			final int separator = key.indexOf('|');
			return RELATION_KEY.matcher(key).matches()
				|| separator > 0 && supportDomain(key.substring(0, separator)) && RELATION_KEY.matcher("H" + key.substring(separator)).matches()
				|| EXTENDED_RELATION.matcher(key).matches() && key.startsWith("P|") == key.contains("|U:");
		}
		if (!(product == Product.SEQUENCE && key.startsWith("S@") || product == Product.GROUP && key.startsWith("G@"))) { return false; }
		final int at = key.lastIndexOf('@');
		final String roster = key.substring(0, at + 1);
		return POLICY_ROSTER.matcher(roster).matches()
			&& (!roster.contains(":H") && !roster.contains(":D") || product == Product.GROUP
				&& (!roster.contains(":H") || !supportDomain(key.substring(at + 1).split("\\|", 2)[0])))
			&& policyRelation(Product.CHOICE, key.substring(at + 1));
	}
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

	static String stockPin(Path datapack, boolean adaptive) throws IOException
	{
		final String legacy = stockPin(datapack);
		if (!adaptive) { return legacy; }
		final Path root = datapack.toRealPath();
		final var proof = new StringBuilder(PRODUCT_SCHEMA).append('\n').append(AcademyMechanics.VERSION).append('\n').append(legacy).append('\n');
		for (String relative : List.of("data/SkillLearn.xml", "data/PetSkillData.xml", "data/CategoryData.xml",
			"data/EnchantItemData.xml", "data/EnchantItemGroups.xml", "data/EnchantItemOptions.xml"))
		{
			final Path input = root.resolve(relative);
			if (!input.equals(input.toRealPath()) || !Files.isRegularFile(input, LinkOption.NOFOLLOW_LINKS)) { throw new IOException("ACADEMY_PRODUCT_DEFINITIONS"); }
			proof.append(relative).append('\t').append(PhantomSimCompatibility052.fileFingerprint(input)).append('\n');
		}
		return PhantomCombatScenarioGenerator.digest(proof.toString());
	}

	public static AcademyKnowledge load(Path generation) throws IOException
	{
		final java.io.File datapack = org.l2jmobius.gameserver.config.ServerConfig.DATAPACK_ROOT;
		final boolean products;
		try (var channel = FileChannel.open(generation, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS))
		{
			final var prefix = ByteBuffer.allocate(PRODUCT_SCHEMA.length() + 1);
			readFully(channel, prefix);
			products = (PRODUCT_SCHEMA + "\t").equals(StandardCharsets.US_ASCII.decode(prefix.flip()).toString());
		}
		return load(generation, stockPin(datapack == null ? Path.of(".") : datapack.toPath(), products));
	}

	static AcademyKnowledge load(Path generation, String expectedStock) throws IOException
	{
		return load(generation, expectedStock, false, false);
	}

	static AcademyKnowledge loadPublished(Path generation, String expectedStock) throws IOException
	{
		return load(generation, expectedStock, false, true);
	}

	/** Used only by the isolated blind worker with the frozen provisional generation. */
	static AcademyKnowledge loadBlind(Path generation, String expectedStock) throws IOException
	{
		return load(generation, expectedStock, true, false);
	}

	private static AcademyKnowledge load(Path generation, String expectedStock, boolean blind, boolean published) throws IOException
	{
		final Path file = generation.toAbsolutePath().normalize();
		if (!file.equals(file.toRealPath()) || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)
			|| !file.getFileName().toString().matches("[0-9a-f]{64}\\.academy")) { throw new IOException("ACADEMY_GENERATION_PATH"); }
		final String body = readGeneration(file, blind);
		if (!file.getFileName().toString().equals(PhantomCombatScenarioGenerator.digest(body) + ".academy") || !body.endsWith("\n"))
		{ throw new IOException("ACADEMY_GENERATION_DIGEST"); }
		final var lines = body.lines().iterator();
		final String[] header = lines.next().split("\t", 6);
		final boolean products = (blind ? PRODUCT_BLIND_SCHEMA : PRODUCT_SCHEMA).equals(header[0]);
		final boolean curriculum = products || (blind ? CURRICULUM_BLIND_SCHEMA : CURRICULUM_SCHEMA).equals(header[0]);
		final boolean objectives = !blind && OBJECTIVE_SCHEMA.equals(header[0]);
		if (header.length != 5 || !(curriculum || objectives || !blind && SCHEMA.equals(header[0]))
			|| !header[4].equals(expectedStock) || curriculum && (body.indexOf('\r') >= 0 || !header[4].matches("[a-f0-9]{64}"))
			|| !header[1].equals(enginePin()) || !header[2].matches("[a-f0-9]{64}") || !header[3].matches("[a-f0-9]{64}"))
		{ throw new IOException("ACADEMY_GENERATION_BINDING"); }
		if (published)
		{
			if (!products || !lines.hasNext()) { throw new IOException("ACADEMY_PUBLICATION_EMPTY_OR_SCHEMA"); }
			final String name = file.getFileName().toString();
			final String receipt = PhantomCombatTrainingCampaign.read(file.resolveSibling(name + ".published"), 256);
			final String members = PhantomCombatTrainingCampaign.read(file.resolveSibling(name + ".members"), 1024 * 1024);
			if (!receipt.equals(publicationReceipt(name, header[3])) || !header[3].equals(PhantomCombatScenarioGenerator.digest(members))
				|| !members.endsWith("\n")) { throw new IOException("ACADEMY_PUBLICATION_PROOF"); }
			String previous = "";
			for (var iterator = members.lines().iterator(); iterator.hasNext();)
			{
				final String[] member = iterator.next().split("\t", -1);
				if (member.length != 2 || !member[0].matches("066-[A-Za-z0-9][A-Za-z0-9_-]{0,31}") || !member[1].matches("[0-9a-f]{64}")
					|| previous.compareTo(member[0]) >= 0) { throw new IOException("ACADEMY_PUBLICATION_MEMBERS"); }
				previous = member[0];
			}
		}
		final int maximumRows = curriculum ? CURRICULUM_MAX_ROWS : MAX_ROWS;
		final var factors = new HashMap<String, Double>();
		final Map<String, Relation> relations = curriculum ? new HashMap<>() : new TreeMap<>();
		final Map<String, List<ComponentEstimate>> components = new HashMap<>();
		try
		{
			int rows = 0;
			while (lines.hasNext())
			{
				if (++rows > maximumRows) { throw new IOException("ACADEMY_GENERATION_ROW_LIMIT"); }
				final String line = lines.next();
				if (curriculum && line.length() > CURRICULUM_MAX_LINE) { throw new IOException("ACADEMY_GENERATION_ROW_LENGTH"); }
				final String[] f = line.split("\t", 6);
				if (products && f.length == 5 && f[0].equals("COMPONENT") && validComponent(f[1]))
				{
					final double estimate = Double.parseDouble(f[2]);
					final int fit = Integer.parseInt(f[3]), qual = Integer.parseInt(f[4]);
					final String context = f[1].substring(0, f[1].indexOf('!'));
					final var bucket = components.computeIfAbsent(context, ignored -> new java.util.ArrayList<>());
					if (!Double.isFinite(estimate) || Math.abs(estimate) > 1e12 || fit < 24 || qual < 24 || bucket.size() >= 32
						|| f[1].endsWith("!" + MP_RESIDUAL) && Math.abs(estimate) > .10
						|| f[1].endsWith("!" + NPC_BURST_FACTOR) && !validNpcBurstFactor(estimate)
						|| probabilityFeature(f[1]) && (estimate < 0 || estimate > 1 || Math.abs(estimate * fit - Math.rint(estimate * fit)) > 1e-8)
						|| bucket.stream().anyMatch(e -> e.feature().equals(f[1]))) { throw new IOException("ACADEMY_COMPONENT_ESTIMATE"); }
					bucket.add(new ComponentEstimate(f[1], estimate, fit, qual));
					continue;
				}
				final boolean policy = f[0].equals("CHOICE") || products && (f[0].equals("SEQUENCE") || f[0].equals("GROUP"));
				if (f.length == 5 && policy && (objectives || curriculum) && policyRelation(Product.valueOf(f[0]), f[1])
					&& (products || RELATION_KEY.matcher(f[1]).matches()))
				{
					final String[] key = bare(f[1]).split("\\|");
					final String[] a = key[1].split(":"), b = key[2].split(":");
					final int first = Integer.parseInt(a[0]), second = Integer.parseInt(b[0]);
					final int preference = Integer.parseInt(f[2]);
					final int minimum = products ? 24 : preference == 0 ? 16 : 8;
					if (first >= second || preference < -1 || preference > 1 || Integer.parseInt(f[3]) < minimum
						|| Integer.parseInt(f[4]) < minimum || !curriculum && relations.size() >= 128
						|| curriculum && !validCurriculumRelation(key, a, b, first, second)
						|| relations.putIfAbsent(f[1], new Relation(f[1], first, second, preference)) != null)
					{ throw new IOException("ACADEMY_GENERATION_CHOICE"); }
					continue;
				}
				if (f.length != 5 || !publishable(f[0], f[1])) { throw new IOException("ACADEMY_GENERATION_FEATURE"); }
				final double factor = Double.parseDouble(f[2]);
				final int minimum = products ? 24 : 2;
				if (!(factor >= .9 && factor <= 1.1) || Integer.parseInt(f[3]) < minimum || Integer.parseInt(f[4]) < minimum
					|| factors.putIfAbsent(f[0] + "\t" + f[1], factor) != null) { throw new IOException("ACADEMY_GENERATION_ROW"); }
			}
		}
		catch (NumberFormatException error) { throw new IOException("ACADEMY_GENERATION_NUMERIC", error); }
		components.replaceAll((context, estimates) -> List.copyOf(estimates));
		return new AcademyKnowledge(factors, relations, components, curriculum, products);
	}

	private static boolean validCurriculumRelation(String[] key, String[] a, String[] b, int first, int second)
	{
		final boolean support = supportDomain(key[0]);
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

	static String publicationReceipt(String name, String memberDigest)
	{
		return "ACADEMY_PUBLISHED/066/1\t" + name + "\t" + memberDigest + "\n";
	}

	private static String readGeneration(Path file, boolean blind) throws IOException
	{
		try (var channel = FileChannel.open(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS))
		{
			final long size = channel.size();
			if (size < 1 || size > CURRICULUM_MAX_BYTES) { throw new IOException("ACADEMY_GENERATION_BYTE_LIMIT"); }
			ByteBuffer prefix = null;
			if (size > MAX_BYTES)
			{
				// Only the explicitly requested new schema may allocate beyond the legacy cold-read budget.
				final String marker = (blind ? CURRICULUM_BLIND_SCHEMA : CURRICULUM_SCHEMA) + "\t";
				final String productMarker = (blind ? PRODUCT_BLIND_SCHEMA : PRODUCT_SCHEMA) + "\t";
				prefix = ByteBuffer.allocate(marker.length());
				readFully(channel, prefix);
				final String found = StandardCharsets.US_ASCII.decode(prefix.flip()).toString();
				if (!marker.equals(found) && !productMarker.equals(found))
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
