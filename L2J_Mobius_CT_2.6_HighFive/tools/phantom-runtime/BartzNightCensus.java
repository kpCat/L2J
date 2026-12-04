/* Copyright (c) 2013 L2jMobius */
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.TreeMap;
import java.util.regex.Pattern;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;

import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundCatchupState;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundCatchupStateCodec;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundChampionFarm.Outcome;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundStateCodec;
import org.l2jmobius.gameserver.phantoms.population.PhantomPopulationEcologyState;
import org.l2jmobius.gameserver.phantoms.population.PhantomPopulationEcologyStateCodec;
import org.l2jmobius.gameserver.phantoms.population.PhantomPopulationState;
import org.l2jmobius.gameserver.phantoms.population.PhantomPopulationStateCodec;
import org.l2jmobius.gameserver.model.actor.enums.npc.ChampionType;

/** Finite SQL reader for the attested Bartz listener. Emits one anonymized census on stdout. */
public final class BartzNightCensus
{
    private static final String SCHEMA = "l2jmobiush5_phantom_test_131";
    private static final String JDBC = "jdbc:mysql://127.0.0.1:33331/" + SCHEMA;
    private static final Pattern OWNER_URL = Pattern.compile(Pattern.quote(JDBC) +
        "\\?useSSL=false(?:&allowPublicKeyRetrieval=true)?(?:&serverTimezone=UTC)?(?:&connectTimeout=10000)?");
    private static final int PROFILE_LIMIT = 12000;
    private static final int ITEM_LIMIT = 350000;
    private static final String ROSTER = """
        SELECT p.profile_id,p.character_object_id,s.component_schema_version,s.payload,c.charId,c.account_name,
               c.level,c.exp,c.sp,c.curHp,c.online
          FROM phantom_profile_components s JOIN phantom_profiles p ON p.profile_id=s.profile_id
          LEFT JOIN characters c ON c.charId=p.character_object_id
         WHERE s.component_type='population.state' LIMIT 12001
        """;
    private static final String COMPONENTS = """
        SELECT profile_id,component_type,component_schema_version,row_version,payload
          FROM phantom_profile_components WHERE component_type IN ('population.ecology','background.catchup','background.farm.settlement')
         LIMIT 36001
        """;
    private static final String ITEMS = """
        SELECT i.owner_id,i.item_id,i.loc,i.count FROM phantom_profiles p
          JOIN items i ON i.owner_id=p.character_object_id WHERE i.loc IN ('INVENTORY','PAPERDOLL') LIMIT 350001
        """;

    private static final class Profile
    {
        long id, character, exp, sp;
        int level, hp, online, carried, equipped;
        long adena, inventoryUnits, equippedUnits, load;
        boolean unknownWeight;
        Long debt, ecologyRevision, catchupRevision, cursor, target, receiptRevision;
        String request, requestStatus, receiptKey, receiptOutcome;
    }

    private record ItemFact(boolean weapon, int weight) { }

    public static void main(String[] args)
    {
        Thread.ofPlatform().daemon().start(() -> {
            try { Thread.sleep(30_000); }
            catch (InterruptedException finished) { return; }
            System.out.println("CENSUS_DEADLINE");
            System.exit(124);
        });
        try
        {
            if (args.length != 4 || !args[1].matches("[A-F0-9]{64}") || !List.of("economy", "progress", "safety049").contains(args[3]))
            {
                throw new IllegalArgumentException("ARGUMENTS");
            }
            final Path game = Path.of(args[0]).toRealPath();
            final Path config = game.resolve("config/Database.ini");
            final byte[] configBytes = Files.readAllBytes(config);
            if (!HexFormat.of().withUpperCase().formatHex(MessageDigest.getInstance("SHA-256").digest(configBytes)).equals(args[1]))
            {
                throw new IllegalArgumentException("JDBC_CONFIG_HASH");
            }
            final Properties properties = new Properties();
            try (var reader = new java.io.StringReader(new String(configBytes, java.nio.charset.StandardCharsets.UTF_8)))
            {
                properties.load(reader);
            }
            if (!"com.mysql.cj.jdbc.Driver".equals(properties.getProperty("Driver")) ||
                !OWNER_URL.matcher(properties.getProperty("URL", "")).matches() ||
                properties.getProperty("Login", "").isBlank() || properties.getProperty("Password") == null)
            {
                throw new IllegalArgumentException("JDBC_CONFIG_IDENTITY");
            }
            final boolean economy = "economy".equals(args[3]);
            final boolean safety = "safety049".equals(args[3]);
            final var baseSlots = economy ? baseSlots(game) : null;
            Map<Integer, ItemFact> catalog = Map.of();
            if (economy)
            {
                try { catalog = readCatalog(game); }
                catch (Exception unavailable) { /* SQL counts remain authoritative without templates. */ }
            }
            final var census = read(properties, Path.of(args[2]), economy, safety, baseSlots, catalog);
            System.out.println(json(census));
        }
        catch (SQLException failure)
        {
            System.out.println("SQL_" + failure.getSQLState() + "_" + failure.getErrorCode());
            System.exit(1);
        }
        catch (Exception failure)
        {
            final String reason = failure.getMessage();
            System.out.println("CENSUS_" + (reason != null && reason.matches("[A-Z][A-Z_]{3,40}") ? reason : failure.getClass().getSimpleName()));
            System.exit(1);
        }
    }

    private static Map<String, Object> read(Properties properties, Path datadir, boolean economy, boolean safety, Integer baseSlots,
        Map<Integer, ItemFact> catalog) throws Exception
    {
        final var profiles = new TreeMap<Long, Profile>();
        final var rosterCounts = new TreeMap<String, Long>();
        final var unknown = new TreeMap<String, Long>();
        final var equippedWeapons = new TreeMap<Integer, Long>();
        final var result = new LinkedHashMap<String, Object>();
        final var jdbc = new Properties();
        jdbc.setProperty("user", properties.getProperty("Login"));
        jdbc.setProperty("password", properties.getProperty("Password"));
        jdbc.setProperty("sslMode", "DISABLED");
        jdbc.setProperty("allowPublicKeyRetrieval", "true");
        jdbc.setProperty("connectionTimeZone", "UTC");
        jdbc.setProperty("connectTimeout", "1800");
        jdbc.setProperty("socketTimeout", "6500");
        jdbc.setProperty("autoReconnect", "false");

        try (Connection connection = DriverManager.getConnection(JDBC, jdbc); Statement statement = connection.createStatement())
        {
            try (ResultSet rows = statement.executeQuery("SELECT DATABASE(),@@port,@@datadir,@@version,@@tx_isolation"))
            {
                if (!rows.next() || !SCHEMA.equals(rows.getString(1)) || rows.getInt(2) != 33331 ||
                    !Path.of(rows.getString(3)).toAbsolutePath().normalize().equals(datadir.toAbsolutePath().normalize()) ||
                    !rows.getString(4).contains("MariaDB") || !"REPEATABLE-READ".equals(rows.getString(5)))
                {
                    throw new IllegalArgumentException("DATABASE_IDENTITY");
                }
            }
            statement.execute("START TRANSACTION WITH CONSISTENT SNAPSHOT, READ ONLY");
            try
            {
                result.put("sourceUtc", Instant.now().toString());
                result.put("consistency", "mariadb_repeatable_read_snapshot");
                result.put("schema", SCHEMA);
                result.put("port", 33331);
                final boolean shopsInSnapshot = verifyEngines(statement, economy);
                readRoster(statement, profiles, rosterCounts, unknown);
                if (!safety) { readComponents(statement, profiles, unknown); }
                if (safety)
                {
                    if (!shopsInSnapshot) { throw new IllegalStateException("OFFLINE_SHOP_SNAPSHOT_ENGINE"); }
                    final var byCharacter = new HashMap<Long, Profile>();
                    for (Profile profile : profiles.values()) { byCharacter.put(profile.character, profile); }
                    result.put("shops", Objects.requireNonNull(readShops(statement, byCharacter)));
                    result.put("protectedProfile", protected049(statement));
                }
                if (economy)
                {
                    final var byCharacter = new HashMap<Long, Profile>();
                    for (Profile profile : profiles.values()) { byCharacter.put(profile.character, profile); }
                    readItems(statement, byCharacter, catalog, equippedWeapons);
                    result.put("economy", economy(profiles, equippedWeapons, baseSlots,
                        shopsInSnapshot ? readShops(statement, byCharacter) : null, !catalog.isEmpty()));
                }
            }
            finally { statement.execute("ROLLBACK"); }
        }
        result.put("finishedUtc", Instant.now().toString());
        result.put("population", rosterCounts);
        result.put("unknownComponents", unknown);
        if (safety) { return result; }
        result.put("profiles", profiles.values().stream().map(profile -> Arrays.asList(profile.id, profile.level, profile.exp, profile.sp,
            profile.hp, profile.online, profile.debt, profile.ecologyRevision, profile.request, profile.catchupRevision, profile.cursor,
            profile.target, profile.requestStatus, profile.receiptRevision, profile.receiptKey, profile.receiptOutcome,
            economy ? profile.adena : null, economy ? profile.carried : null, economy ? profile.equipped : null)).toList());
        return result;
    }

    private static Map<String, Object> protected049(Statement statement) throws Exception
    {
        final String protectedProfile = """
            SELECT c.online,c.lastAccess,c.level,c.exp,c.sp,c.curHp,c.curMp,s.row_version,s.component_schema_version,s.payload
              FROM phantom_profiles p JOIN characters c ON c.charId=p.character_object_id
              JOIN phantom_profile_components s ON p.profile_id=s.profile_id AND s.component_type='background.state'
             WHERE p.profile_id=7 LIMIT 2
            """;
        try (ResultSet row = select(statement, protectedProfile))
        {
            if (!row.next() || row.getInt(9) != PhantomBackgroundState.SCHEMA_VERSION)
            {
                throw new IllegalStateException("PROTECTED_PROFILE_SCHEMA");
            }
            for (int column = 1; column <= 10; column++)
            {
                if (row.getObject(column) == null) { throw new IllegalStateException("PROTECTED_PROFILE_INCOMPLETE"); }
            }
            final byte[] payload = row.getBytes(10);
            final var state = new PhantomBackgroundStateCodec().decode(payload).state().name();
            final String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(payload));
            final var result = new TreeMap<String, Object>(Map.of("profile", 7, "online", row.getInt(1), "lastAccess", row.getLong(2),
                "level", row.getInt(3), "exp", row.getLong(4), "sp", row.getLong(5), "hp", row.getInt(6), "mp", row.getInt(7),
                "revision", row.getLong(8), "state", state));
            result.put("backgroundSha256", hash);
            if (row.next()) { throw new IllegalStateException("PROTECTED_PROFILE_AMBIGUOUS"); }
            return result;
        }
    }

    // Per-statement MariaDB time limit keeps the JDBC driver from issuing out-of-band KILL QUERY.
    private static ResultSet select(Statement statement, String sql) throws SQLException
    {
        // Connector/J classifies the MariaDB SET STATEMENT prefix as an update in executeQuery().
        if (!statement.execute("SET STATEMENT max_statement_time=4 FOR " + sql))
        {
            throw new IllegalStateException("MISSING_QUERY_RESULT");
        }
        return statement.getResultSet();
    }

    private static boolean verifyEngines(Statement statement, boolean economy) throws SQLException
    {
        final var tables = new java.util.HashSet<>(List.of("phantom_profiles", "phantom_profile_components", "characters"));
        if (economy) { tables.add("items"); }
        boolean shops = false;
        try (ResultSet rows = select(statement, "SELECT TABLE_NAME,ENGINE FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE()"))
        {
            while (rows.next())
            {
                if ("InnoDB".equalsIgnoreCase(rows.getString(2)))
                {
                    tables.remove(rows.getString(1));
                    shops |= "character_offline_trade".equals(rows.getString(1));
                }
            }
        }
        if (!tables.isEmpty()) { throw new IllegalStateException("SNAPSHOT_ENGINE"); }
        return shops;
    }

    private static void readRoster(Statement statement, Map<Long, Profile> profiles, Map<String, Long> states,
        Map<String, Long> unknown) throws SQLException
    {
        final var codec = new PhantomPopulationStateCodec();
        try (ResultSet rows = select(statement, ROSTER))
        {
            int count = 0;
            while (rows.next())
            {
                if (++count > PROFILE_LIMIT) { throw new IllegalStateException("ROSTER_LIMIT"); }
                final PhantomPopulationState state;
                try
                {
                    if (rows.getInt(3) < 1 || rows.getInt(3) > PhantomPopulationState.SCHEMA_VERSION) { throw new IllegalArgumentException(); }
                    state = codec.decode(rows.getBytes(4));
                }
                catch (IllegalArgumentException invalid) { increment(unknown, "population.state"); continue; }
                increment(states, state.state().name());
                if (state.state() != PhantomPopulationState.State.READY) { continue; }
                final var profile = new Profile();
                profile.character = rows.getLong(5);
                if (profile.character <= 0 || profile.character != rows.getLong(2) ||
                    !Objects.equals(state.actualCharacterObjectId(), (int) profile.character) || !state.reservedAccount().equals(rows.getString(6)))
                {
                    increment(unknown, "ready_character_identity");
                    continue;
                }
                profile.id = rows.getLong(1);
                profile.level = rows.getInt(7);
                profile.exp = rows.getLong(8);
                final boolean unknownExp = rows.wasNull();
                profile.sp = rows.getLong(9);
                profile.hp = rows.getInt(10);
                final boolean unknownHp = rows.wasNull();
                final int storedOnline = rows.getInt(11);
                if (unknownExp || unknownHp || rows.wasNull() || profile.level <= 0 || profile.exp < 0 || profile.sp < 0 ||
                    storedOnline < 0 || storedOnline > 2)
                {
                    increment(unknown, "canonical_progress_fields");
                    continue;
                }
                // Player.isOnlineInt() persists 2 for detached and headless players.
                profile.online = storedOnline == 0 ? 0 : 1;
                profiles.put(profile.id, profile);
            }
        }
        if (profiles.isEmpty()) { throw new IllegalStateException("EMPTY_READY_COHORT"); }
    }

    private static void readComponents(Statement statement, Map<Long, Profile> profiles, Map<String, Long> unknown) throws SQLException
    {
        final var ecology = new PhantomPopulationEcologyStateCodec();
        final var catchup = new PhantomBackgroundCatchupStateCodec();
        try (ResultSet rows = select(statement, COMPONENTS))
        {
            int count = 0;
            while (rows.next())
            {
                if (++count > PROFILE_LIMIT * 3) { throw new IllegalStateException("COMPONENT_LIMIT"); }
                final Profile profile = profiles.get(rows.getLong(1));
                if (profile == null) { continue; }
                final String component = rows.getString(2);
                final int schemaVersion = rows.getInt(3);
                final long revision = rows.getLong(4);
                final byte[] payload = rows.getBytes(5);
                try
                {
                    switch (component)
                    {
                        case "population.ecology" -> {
                            if (schemaVersion != PhantomPopulationEcologyState.SCHEMA_VERSION) { throw new IllegalArgumentException(); }
                            final var state = ecology.decode(payload);
                            profile.debt = Math.max(0, state.initialTargetEpochMinute() - state.calendarCursorEpochMinute());
                            profile.ecologyRevision = revision;
                        }
                        case "background.catchup" -> {
                            if (schemaVersion != PhantomBackgroundCatchupState.SCHEMA_VERSION) { throw new IllegalArgumentException(); }
                            final var state = catchup.decode(payload);
                            profile.request = state.requestId();
                            profile.cursor = state.cursorEpochMinute();
                            profile.target = state.targetEpochMinute();
                            profile.requestStatus = state.status().name();
                            profile.catchupRevision = revision;
                        }
                        case "background.farm.settlement" -> readReceipt(profile, schemaVersion, revision, payload);
                        default -> throw new IllegalArgumentException();
                    }
                }
                catch (IllegalArgumentException invalid) { increment(unknown, component); }
            }
        }
    }

    private static void readReceipt(Profile profile, int version, long revision, byte[] payload)
    {
        // Schema 1 layout from PhantomBackgroundTransaction.farmSettlementPayload.
        if (version != 1 || payload.length < 96) { throw new IllegalArgumentException(); }
        final var header = ByteBuffer.wrap(payload).position(80);
        final int normal = header.getInt();
        final int tier = header.getInt();
        final int outcome = header.getInt();
        final int itemCount = header.getInt();
        final var outcomes = Outcome.values();
        final var tiers = ChampionType.values();
        if (normal < 0 || itemCount < 0 || itemCount != (payload.length - 96) / 20 || (payload.length - 96) % 20 != 0 ||
            (tier == -1 ? outcome != -1 || normal == 0 : tier < 0 || tier >= tiers.length ||
                tiers[tier] == ChampionType.NORMAL || outcome < 0 || outcome >= outcomes.length))
        {
            throw new IllegalArgumentException();
        }
        final var action = tier < 0 ? "NORMAL.VICTORY" : tiers[tier].name() + "." + outcomes[outcome].name();
        profile.receiptOutcome = normal > 0 && tier >= 0 ? "NORMAL.VICTORY+" + action : action;
        profile.receiptKey = HexFormat.of().formatHex(payload, 0, 32);
        profile.receiptRevision = revision;
    }

    private static void readItems(Statement statement, Map<Long, Profile> byCharacter, Map<Integer, ItemFact> catalog,
        Map<Integer, Long> equippedWeapons) throws SQLException
    {
        try (ResultSet rows = select(statement, ITEMS))
        {
            int count = 0;
            while (rows.next())
            {
                if (++count > ITEM_LIMIT) { throw new IllegalStateException("INVENTORY_LIMIT"); }
                final var profile = byCharacter.get(rows.getLong(1));
                if (profile == null) { continue; }
                final int itemId = rows.getInt(2);
                final long quantity = rows.getLong(4);
                if (itemId <= 0 || quantity < 0) { throw new IllegalStateException("CANONICAL_ITEM"); }
                final var item = catalog.get(itemId);
                if (item == null) { profile.unknownWeight = true; }
                else { profile.load = Math.addExact(profile.load, Math.multiplyExact(quantity, item.weight())); }
                if ("PAPERDOLL".equals(rows.getString(3)))
                {
                    profile.equipped++;
                    profile.equippedUnits = Math.addExact(profile.equippedUnits, quantity);
                    if (item != null && item.weapon()) { equippedWeapons.merge(itemId, quantity, Math::addExact); }
                }
                else
                {
                    profile.carried++;
                    profile.inventoryUnits = Math.addExact(profile.inventoryUnits, quantity);
                    if (itemId == 57) { profile.adena = Math.addExact(profile.adena, quantity); }
                }
            }
        }
    }

    private static Map<String, Integer> readShops(Statement statement, Map<Long, Profile> byCharacter) throws SQLException
    {
        int total = 0;
        int ready = 0;
        try (ResultSet rows = select(statement, "SELECT charId FROM character_offline_trade LIMIT 12001"))
        {
            while (rows.next())
            {
                if (++total > PROFILE_LIMIT) { return null; }
                if (byCharacter.containsKey(rows.getLong(1))) { ready++; }
            }
        }
        return Map.of("durableOwners", total, "readyOwners", ready);
    }

    private static Map<String, Object> economy(Map<Long, Profile> profiles, Map<Integer, Long> equippedWeapons,
        Integer baseSlots, Map<String, Integer> shops, boolean catalogAvailable)
    {
        final var result = new LinkedHashMap<String, Object>();
        result.put("baseSlots", baseSlots);
        result.put("shops", shops);
        result.put("equippedWeaponsByItemId", catalogAvailable ? equippedWeapons : null);
        result.put("upgradeEligibility", null);
        result.put("weightPressure", null);
        result.put("marketPrice", null);
        result.put("ready", economyGroup(new ArrayList<>(profiles.values()), baseSlots, catalogAvailable));
        result.put("offline", economyGroup(profiles.values().stream().filter(p -> p.online == 0).toList(), baseSlots, catalogAvailable));
        result.put("online", economyGroup(profiles.values().stream().filter(p -> p.online == 1).toList(), baseSlots, catalogAvailable));
        return result;
    }

    private static Map<String, Object> economyGroup(List<Profile> profiles, Integer baseSlots, boolean catalogAvailable)
    {
        final var result = new LinkedHashMap<String, Object>();
        result.put("profiles", profiles.size());
        result.put("adenaTotal", profiles.stream().mapToLong(p -> p.adena).reduce(0, Math::addExact));
        result.put("adena", distribution(profiles.stream().mapToLong(p -> p.adena).sorted().toArray()));
        result.put("inventoryObjects", profiles.stream().mapToLong(p -> p.carried).sum());
        result.put("paperdollObjects", profiles.stream().mapToLong(p -> p.equipped).sum());
        result.put("inventoryUnits", profiles.stream().mapToLong(p -> p.inventoryUnits).reduce(0, Math::addExact));
        result.put("paperdollUnits", profiles.stream().mapToLong(p -> p.equippedUnits).reduce(0, Math::addExact));
        final var weights = profiles.stream().filter(p -> catalogAvailable && !p.unknownWeight).mapToLong(p -> p.load).sorted().toArray();
        result.put("knownTemplateWeightProfiles", weights.length);
        result.put("templateWeight", distribution(weights));
        result.put("inventoryAt90PctBase", baseSlots == null ? null : profiles.stream().filter(p -> p.carried * 10 >= baseSlots * 9).count());
        result.put("inventoryAtBase", baseSlots == null ? null : profiles.stream().filter(p -> p.carried >= baseSlots).count());
        result.put("combinedAt90PctBase", baseSlots == null ? null : profiles.stream().filter(p -> (p.carried + p.equipped) * 10 >= baseSlots * 9).count());
        result.put("combinedAtBase", baseSlots == null ? null : profiles.stream().filter(p -> p.carried + p.equipped >= baseSlots).count());
        return result;
    }

    private static Map<String, Long> distribution(long[] sorted)
    {
        if (sorted.length == 0) { return null; }
        return Map.of("p10", quantile(sorted, .10), "p50", quantile(sorted, .50), "p90", quantile(sorted, .90),
            "p95", quantile(sorted, .95), "min", sorted[0], "max", sorted[sorted.length - 1]);
    }

    private static long quantile(long[] sorted, double fraction)
    {
        return sorted[(int) Math.ceil(sorted.length * fraction) - 1];
    }

    private static Integer baseSlots(Path game)
    {
        try
        {
            final var config = properties(game.resolve("config/Player.ini"));
            final int slots = Integer.parseInt(config.getProperty("MaximumSlotsForNoDwarf"));
            return slots > 0 && slots == Integer.parseInt(config.getProperty("MaximumSlotsForDwarf")) ? slots : null;
        }
        catch (IOException | NumberFormatException unavailable) { return null; }
    }

    private static Map<Integer, ItemFact> readCatalog(Path game) throws Exception
    {
        final var result = new HashMap<Integer, ItemFact>();
        final var ambiguous = new java.util.HashSet<Integer>();
        final var xml = XMLInputFactory.newFactory();
        xml.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        xml.setProperty("javax.xml.stream.isSupportingExternalEntities", false);
        final Path stock = game.resolve("data/stats/items");
        final var folders = new ArrayList<>(List.of(stock));
        if (Boolean.parseBoolean(properties(game.resolve("config/General.ini")).getProperty("CustomItemsLoad", "false")))
        {
            folders.add(stock.resolve("custom"));
        }
        for (Path folder : folders)
        {
            try (var files = Files.newDirectoryStream(folder, "*.xml"))
            {
                for (Path file : files)
                {
                    if (Files.isSymbolicLink(file) || Files.size(file) > 2_000_000) { throw new IOException("ITEM_XML_BOUND"); }
                    try (var input = Files.newInputStream(file))
                    {
                        final var reader = xml.createXMLStreamReader(input);
                        try
                        {
                            int itemId = 0;
                            int weight = 0;
                            boolean weapon = false;
                            while (reader.hasNext())
                            {
                                final int event = reader.next();
                                if (event == XMLStreamConstants.START_ELEMENT && "item".equals(reader.getLocalName()))
                                {
                                    itemId = Integer.parseInt(reader.getAttributeValue(null, "id"));
                                    weapon = "Weapon".equals(reader.getAttributeValue(null, "type"));
                                    weight = 0;
                                }
                                else if (event == XMLStreamConstants.START_ELEMENT && itemId > 0 && "set".equals(reader.getLocalName()) &&
                                    "weight".equals(reader.getAttributeValue(null, "name")))
                                {
                                    weight = Integer.parseInt(reader.getAttributeValue(null, "val"));
                                }
                                else if (event == XMLStreamConstants.END_ELEMENT && "item".equals(reader.getLocalName()))
                                {
                                    final var fact = new ItemFact(weapon, weight);
                                    final var prior = result.putIfAbsent(itemId, fact);
                                    if (weight < 0 || prior != null && !prior.equals(fact)) { ambiguous.add(itemId); }
                                    itemId = 0;
                                }
                            }
                        }
                        finally { reader.close(); }
                    }
                }
            }
        }
        ambiguous.forEach(result::remove);
        return result;
    }

    private static Properties properties(Path path) throws IOException
    {
        final var values = new Properties();
        try (var reader = Files.newBufferedReader(path)) { values.load(reader); }
        return values;
    }

    private static void increment(Map<String, Long> map, String key) { map.merge(key, 1L, Long::sum); }

    private static String json(Object value)
    {
        if (value == null) { return "null"; }
        if (value instanceof Number) { return value.toString(); }
        if (value instanceof Map<?, ?> map)
        {
            return map.entrySet().stream().map(e -> json(e.getKey().toString()) + ":" + json(e.getValue()))
                .collect(java.util.stream.Collectors.joining(",", "{", "}"));
        }
        if (value instanceof List<?> list)
        {
            return list.stream().map(BartzNightCensus::json).collect(java.util.stream.Collectors.joining(",", "[", "]"));
        }
        final String text = value.toString();
        // Output strings are bounded identifiers, numeric keys, enums and ISO timestamps.
        if (!text.matches("[A-Za-z0-9:+_.-]{1,128}")) { throw new IllegalArgumentException("JSON_FIELD"); }
        return '"' + text + '"';
    }
}
