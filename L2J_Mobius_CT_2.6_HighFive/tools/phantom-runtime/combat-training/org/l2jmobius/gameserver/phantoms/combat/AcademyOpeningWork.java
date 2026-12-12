package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyOpeningHitPlan.row;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;
import static java.nio.file.StandardOpenOption.CREATE_NEW;
import static java.nio.file.StandardOpenOption.WRITE;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import org.l2jmobius.gameserver.data.xml.HitConditionBonusData.Side;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;

/** Stock opening dice indexed by the exact frozen recipe. These projections carry no native evidence credit. */
public final class AcademyOpeningWork
{
	static final String SCHEMA = "ACADEMY_OPENING_PROJECTION/1";
	static final String INPUTS = "opening-inputs.tsv";
	static final String MEMBERS = "opening-members.tsv.gz";
	static final String PROFILES = "opening-profiles.tsv";
	static final String CONTRASTS = "opening-contrasts.tsv";
	static final String SOURCES = "opening-sources.tsv";
	static final Set<String> FILES = Set.of(MEMBERS, PROFILES, CONTRASTS, SOURCES);
	private static final String REQUIRED = "NATIVE_FIT_QUAL_BLIND";
	private static final String PREPARED = "PRE_SPAWN";
	private static final String UNRESOLVED = "UNRESOLVED_PREPARATION";
	private static final String MEMBER_COLUMNS = "driver\tfixture\tsource\tstatus\tnpc\tweapon\tequipment\tprofile\tqualification";
	private static final String PROFILE_COLUMNS = "profile\tdayDifference\tnightDifference\tcriticalRolls\tdayHitRolls\tnightHitRolls\tmembers";
	private static final String CONTRAST_COLUMNS = "source\tnpc\tweapon\tprofile\tmembers\trepresentative\tindependentContrast\tqualification";
	private static final String SOURCE_COLUMNS = "source\texportSchema\tsummarySha256\tinputTrainerSha256\tdriverTableSha256\tmapped\tprojected";
	private static final int TEXT_LIMIT = 2 * 1024 * 1024;

	private enum Source
	{
		HIT("ACADEMY_OPENING_HIT_WORK/2", "opening-hit-drivers.tsv.gz", "frozenInputs"),
		HENNA("ACADEMY_OPENING_HENNA_WORK/1", "opening-dye-drivers.tsv.gz", "mappedDyeRecipes"),
		AUGMENT("ACADEMY_OPENING_AUGMENT_WORK/1", "opening-augment-drivers.tsv.gz", "mappedRecipes");

		final String schema, file, mapped;

		Source(String schema, String file, String mapped)
		{
			this.schema = schema;
			this.file = file;
			this.mapped = mapped;
		}
	}

	enum Height { LOWER, LEVEL, HIGHER }
	record Odds(int hitRolls, int criticalGivenHitRolls) { }
	record Statistics(int eligible, int projected, int refused, int unresolved, int profiles, int hitDifferenceKeys,
		int representatives, int contrasts)
	{
		Map<String, String> fields()
		{
			final var fields = new TreeMap<String, String>();
			fields.put("openingProjection", SCHEMA);
			fields.put("openingEligibleDrivers", Integer.toString(eligible));
			fields.put("openingProjectedDrivers", Integer.toString(projected));
			fields.put("openingRefusedDrivers", Integer.toString(refused));
			fields.put("openingUnresolvedDrivers", Integer.toString(unresolved));
			fields.put("openingNumericProfiles", Integer.toString(profiles));
			fields.put("openingHitDifferenceKeys", Integer.toString(hitDifferenceKeys));
			fields.put("openingRepresentativeChecks", Integer.toString(representatives));
			fields.put("openingIndependentContrastChecks", Integer.toString(contrasts));
			fields.put("openingNativeGateCredit", "0");
			return fields;
		}

		void write(BufferedWriter out) throws IOException
		{
			for (var e : fields().entrySet()) { row(out, e.getKey(), e.getValue()); }
		}
	}
	private record Input(Source kind, String summary, String trainer, String table, int mapped, int projected) { }
	private record Snapshot(String fixture, Source source, String status, int npc, String item, Profile profile) { }
	private record Profile(int day, int night, List<Integer> critical)
	{
		String id() { return digest(SCHEMA + "\n" + day + "\t" + night + "\t" + encode(critical)); }
	}
	private record Member(String driver, String fixture, String kind, String status, int npc, String weapon, String item, String profile)
	{
		boolean prepared() { return PREPARED.equals(status); }
		String family() { return String.join("\t", kind, Integer.toString(npc), weapon, profile); }
	}
	private record Numeric(Profile profile, List<Integer> day, List<Integer> night, int members)
	{
		Odds evaluate(boolean dark, Height height, Side side)
		{
			final int direction = side.ordinal();
			return new Odds((dark ? night : day).get(height.ordinal() * Side.values().length + direction),
				profile.critical().get((dark ? 3 : 0) + direction));
		}
	}
	static final class Loaded
	{
		private final Map<String, Member> members;
		private final Map<String, Numeric> profiles;
		private final Statistics statistics;

		Loaded(Map<String, Member> members, Map<String, Numeric> profiles, Statistics statistics)
		{
			this.members = Map.copyOf(members);
			this.profiles = Map.copyOf(profiles);
			this.statistics = statistics;
		}

		Statistics statistics() { return statistics; }

		/** Archived relations contain paperdoll and target, but no launch light, height or facing. */
		boolean matchesArchivedBasicContext(String driver, String relation)
		{
			final var row = members.get(driver);
			if (row == null || !row.prepared()) { return false; }
			final var c = relation.split("@", -1);
			if (c.length != 5 || !c[0].equals("K") || !c[1].equals("0:0") || !c[4].startsWith("NPC:" + row.npc() + ":"))
			{ return false; }
			final var gear = c[3].split(":", -1);
			return gear.length == 7 && row.item().equals(gear[6]);
		}

		/** Lookup on the sealed opening state only. The caller still owes native admission and dynamic-state checks. */
		Optional<Odds> evaluate(String driver, String fixture, String equipment, boolean night, Height height, Side side)
		{
			final var row = members.get(driver);
			if (row == null || !row.prepared() || !row.fixture().equals(fixture) || !row.item().equals(equipment))
			{ return Optional.empty(); }
			return Optional.of(profiles.get(row.profile()).evaluate(night, height, side));
		}
	}
	private static final class Stratum
	{
		final TreeMap<String, Member> distinctEquipment = new TreeMap<>();
		int count;

		void add(Member member)
		{
			count++;
			distinctEquipment.merge(member.item(), member, (a, b) -> a.driver().compareTo(b.driver()) <= 0 ? a : b);
		}

		Member representative() { return distinctEquipment.firstEntry().getValue(); }
		String contrast() { return distinctEquipment.size() > 1 ? distinctEquipment.lastEntry().getValue().driver() : "-"; }
	}

	private final String index;
	private final Map<String, Snapshot> unbound = new HashMap<>();
	private final Map<Source, Input> inputs = new EnumMap<>(Source.class);
	private final List<Member> members = new ArrayList<>();
	private final Map<String, Profile> profiles = new TreeMap<>();
	private final Map<String, Integer> profileCounts = new HashMap<>();
	private final Map<String, Stratum> strata = new TreeMap<>();
	private final Map<Integer, int[]> hitTables = new HashMap<>();

	private AcademyOpeningWork(String index) { this.index = index; }

	static AcademyOpeningWork readInputs(Path owner, String manifestSha, String engine, String stock, String index) throws IOException
	{
		final var result = new AcademyOpeningWork(index);
		final String manifest = pinnedText(owner.resolve(INPUTS), manifestSha, 4096);
		final var lines = CombatTrainingCourseLedger.checked(manifest).lines().toList();
		require(lines.size() == 1 + Source.values().length && lines.getFirst().equals("ACADEMY_OPENING_PROJECTION_INPUTS/1"), "input schema");
		for (String line : lines.subList(1, lines.size()))
		{
			final var fields = line.split("\t", -1);
			require(fields.length == 4 && fields[1].matches("[a-z0-9-]{1,40}") && fields[2].matches("[a-z0-9-]{1,40}"), "input address");
			final Source kind = source(fields[0]);
			final Path inputOwner = AcademyFactorizedPlan.ownedRun(owner.getParent().resolve(fields[1]));
			require(!inputOwner.equals(owner) && !result.inputs.containsKey(kind), "duplicate input");
			result.readSource(inputOwner, inputOwner.resolve(fields[2]), kind, fields[3], engine, stock);
		}
		require(result.inputs.size() == Source.values().length, "all input families");
		return result;
	}

	private void readSource(Path owner, Path dir, Source kind, String summarySha, String engine, String stock) throws IOException
	{
		final var summary = pinnedText(dir.resolve("summary.tsv"), summarySha, 64 * 1024).lines().toList();
		require(!summary.isEmpty() && kind.schema.equals(summary.getFirst()), "source schema");
		final Map<String, String> fields = new HashMap<>();
		final Map<String, String> files = new HashMap<>();
		for (String line : summary.subList(1, summary.size()))
		{
			final var v = line.split("\t", -1);
			if (v.length == 2) { require(fields.putIfAbsent(v[0], v[1]) == null, "source field"); }
			if (v.length == 3 && v[0].equals("fileSha256")) { require(hash(v[2]) && files.putIfAbsent(v[1], v[2]) == null, "source file"); }
		}
		require(engine.equals(fields.get("engine")) && stock.equals(fields.get("stock")) && index.equals(fields.get("index"))
			&& "0".equals(fields.get("verifiedClosures")) && "0".equals(fields.get("provenNativeJobsSaved"))
			&& Integer.toString(AcademyProgram070.DRIVER_COUNT).equals(fields.get("denominator")), "source pins, denominator and grade");
		final String trainer = fields.get("trainer");
		verify(owner.resolve("PhantomCombatTrainer.jar"), trainer);
		final Path table = verify(dir.resolve(kind.file), files.get(kind.file));
		final int projected = count(fields.get("frozenInputs"));
		int mapped = 0, prepared = 0;
		try (var in = compressedIn(table))
		{
			final var columns = columns(in.readLine());
			require(columns.keySet().containsAll(Set.of("driver", "fixture", "status", "npc", "equipment", "dayAccuracy", "dayEvasion",
				"nightAccuracy", "nightEvasion", "criticalProfile", "nativeQualification")), "source columns");
			for (String line; (line = in.readLine()) != null;)
			{
				final var v = line.split("\t", -1);
				require(v.length == columns.size() && ++mapped <= AcademyProgram070.DRIVER_COUNT, "source rows");
				final String driver = v[columns.get("driver")], fixture = v[columns.get("fixture")];
				final String status = v[columns.get("status")], item = v[columns.get("equipment")];
				final String critical = v[columns.get("criticalProfile")];
				final var objective = AcademyObjectivePlan.decode(driver);
				require(AcademyOpeningHitPlan.candidate(objective) && fixture.equals(objective.fixturePin()) && hash(fixture)
					&& status.matches("[A-Z][A-Z0-9_]{0,71}") && "REQUIRED".equals(v[columns.get("nativeQualification")]), "source member");
				final Profile profile;
				if (PREPARED.equals(status))
				{
					require(hash(item), "source equipment");
					profile = new Profile(difference(v, columns, "day"), difference(v, columns, "night"), rolls(critical, 6));
					prepared++;
				}
				else
				{
					require(item.equals("-") && critical.equals("-") && !UNRESOLVED.equals(status), "source nonprojection");
					profile = null;
				}
				final var snapshot = new Snapshot(fixture, kind, status, count(v[columns.get("npc")]), item, profile);
				require(snapshot.npc() > 0 && unbound.putIfAbsent(driver, snapshot) == null, "duplicate or invalid model source member");
			}
		}
		require(prepared == projected && (kind == Source.HIT || mapped == count(fields.get(kind.mapped))), "source counts");
		inputs.put(kind, new Input(kind, summarySha, trainer, files.get(kind.file), mapped, projected));
	}

	private static int difference(String[] values, Map<String, Integer> columns, String phase) throws IOException
	{
		return integer(values[columns.get(phase + "Accuracy")]) - integer(values[columns.get(phase + "Evasion")]);
	}

	void bind(Objective objective, AcademyCampaign.Recipe recipe) throws IOException
	{
		if (!AcademyOpeningHitPlan.candidate(objective)) { return; }
		final var known = unbound.remove(objective.id());
		final String weapon = objective.weaponFamily() == null ? "-" : objective.weaponFamily().name();
		if (known == null)
		{
			members.add(new Member(objective.id(), objective.fixturePin(), "-", UNRESOLVED, 0, weapon, "-", "-"));
			return;
		}
		require(recipe != null && objective.matchesFixture(recipe) && known.fixture().equals(objective.fixturePin())
			&& recipe.setup().npcs().getFirst().id() == known.npc() && sourceScope(known.source(), recipe), "catalogue projection binding");
		final String profile;
		if (known.profile() == null) { profile = "-"; }
		else
		{
			profile = known.profile().id();
			profiles.putIfAbsent(profile, known.profile());
			profileCounts.merge(profile, 1, Integer::sum);
		}
		final var member = new Member(objective.id(), known.fixture(), known.source().name(), known.status(), known.npc(), weapon, known.item(), profile);
		members.add(member);
		if (member.prepared()) { strata.computeIfAbsent(member.family(), key -> new Stratum()).add(member); }
	}

	private static boolean sourceScope(Source kind, AcademyCampaign.Recipe recipe)
	{
		return switch (kind)
		{
			case HIT -> org.l2jmobius.gameserver.phantoms.player.AcademyActors.detachedBasicFixture(recipe);
			case HENNA -> org.l2jmobius.gameserver.phantoms.player.AcademyActors.detachedDyeFixture(recipe);
			case AUGMENT -> org.l2jmobius.gameserver.phantoms.player.AcademyActors.detachedAugmentFixture(recipe);
		};
	}

	Statistics write(Path output, String acceptedIndex) throws IOException
	{
		require(index.equals(acceptedIndex) && unbound.isEmpty(), "complete catalogue binding");
		try (var out = Files.newBufferedWriter(output.resolve(SOURCES), CREATE_NEW, WRITE))
		{
			row(out, SCHEMA, index);
			row(out, SOURCE_COLUMNS);
			for (var input : inputs.values())
			{ row(out, input.kind(), input.kind().schema, input.summary(), input.trainer(), input.table(), input.mapped(), input.projected()); }
		}
		try (var out = compressedOut(output.resolve(MEMBERS)))
		{
			row(out, MEMBER_COLUMNS);
			for (var m : members)
			{ row(out, m.driver(), m.fixture(), m.kind(), m.status(), m.npc(), m.weapon(), m.item(), m.profile(), REQUIRED); }
		}
		try (var out = Files.newBufferedWriter(output.resolve(PROFILES), CREATE_NEW, WRITE))
		{
			row(out, PROFILE_COLUMNS);
			for (var entry : profiles.entrySet())
			{
				final var p = entry.getValue();
				row(out, entry.getKey(), p.day(), p.night(), encode(p.critical()), encode(hit(p.day(), false)),
					encode(hit(p.night(), true)), profileCounts.get(entry.getKey()));
			}
		}
		try (var out = Files.newBufferedWriter(output.resolve(CONTRASTS), CREATE_NEW, WRITE))
		{
			row(out, CONTRAST_COLUMNS);
			for (var e : strata.entrySet())
			{ row(out, e.getKey(), e.getValue().count, e.getValue().representative().driver(), e.getValue().contrast(), REQUIRED); }
		}
		final int projected = profileCounts.values().stream().mapToInt(Integer::intValue).sum();
		final int mapped = inputs.values().stream().mapToInt(Input::mapped).sum();
		require(projected == inputs.values().stream().mapToInt(Input::projected).sum(), "joined projection count");
		return new Statistics(members.size(), projected, mapped - projected, members.size() - mapped, profiles.size(),
			hitTables.size(), strata.size(), (int) strata.values().stream().filter(s -> !s.contrast().equals("-")).count());
	}

	private List<Integer> hit(int diff, boolean night)
	{
		final int[] thresholds = hitTables.computeIfAbsent(diff, AcademyOpeningHitPlan::thresholds);
		return Arrays.stream(thresholds, night ? 9 : 0, night ? 18 : 9).map(value -> value + 1).boxed().toList();
	}

	/** Called after the parent reader verifies the envelope and file checksums. */
	static Loaded openSealed(Path directory, String index) throws IOException
	{
		final var profiles = readProfiles(directory.resolve(PROFILES));
		final Map<String, Member> members = new HashMap<>();
		final var profileCounts = new HashMap<String, Integer>();
		final var mappedBySource = new EnumMap<Source, Integer>(Source.class);
		final var projectedBySource = new EnumMap<Source, Integer>(Source.class);
		final var strata = new TreeMap<String, Stratum>();
		int unresolved = 0, projected = 0;
		try (var in = compressedIn(AcademyCampaign.plain(directory.resolve(MEMBERS))))
		{
			require(MEMBER_COLUMNS.equals(in.readLine()), "sealed members columns");
			for (String line; (line = in.readLine()) != null;)
			{
				final var c = line.split("\t", -1);
				require(c.length == 9 && REQUIRED.equals(c[8]) && c[3].matches("[A-Z][A-Z0-9_]{0,71}")
					&& hash(c[1]) && members.size() < AcademyProgram070.DRIVER_COUNT, "sealed member format");
				final var row = new Member(c[0], c[1], c[2], c[3], count(c[4]), c[5], c[6], c[7]);
				require(members.putIfAbsent(row.driver(), row) == null, "sealed duplicate member");
				if (UNRESOLVED.equals(row.status()))
				{
					require(row.kind().equals("-") && row.npc() == 0, "unresolved provenance");
					unresolved++;
				}
				else
				{
					require(row.npc() > 0, "mapped NPC");
					mappedBySource.merge(source(row.kind()), 1, Integer::sum);
				}
				if (row.prepared())
				{
					require(hash(row.item()) && profiles.containsKey(row.profile()), "prepared profile reference");
					profileCounts.merge(row.profile(), 1, Integer::sum);
					projectedBySource.merge(source(row.kind()), 1, Integer::sum);
					projected++;
					strata.computeIfAbsent(row.family(), key -> new Stratum()).add(row);
				}
				else { require(row.item().equals("-") && row.profile().equals("-"), "nonprojection profile"); }
			}
		}
		require(profiles.keySet().equals(profileCounts.keySet()), "orphan profile");
		final var differences = new HashSet<Integer>();
		for (var entry : profiles.entrySet())
		{
			final var numeric = entry.getValue();
			require(numeric.members() == profileCounts.get(entry.getKey()), "profile multiplicity");
			differences.add(numeric.profile().day());
			differences.add(numeric.profile().night());
		}
		verifySourceRows(directory.resolve(SOURCES), index, mappedBySource, projectedBySource);
		verifyCatalogue(directory.resolve("drivers.tsv.gz"), members);
		verifyContrasts(directory.resolve(CONTRASTS), strata);
		return new Loaded(members, profiles, new Statistics(members.size(), projected, members.size() - projected - unresolved,
			unresolved, profiles.size(), differences.size(), strata.size(),
			(int) strata.values().stream().filter(s -> !s.contrast().equals("-")).count()));
	}

	private static Map<String, Numeric> readProfiles(Path path) throws IOException
	{
		final var result = new HashMap<String, Numeric>();
		final var distinctHit = new HashMap<String, List<Integer>>();
		final var data = read(AcademyCampaign.plain(path), TEXT_LIMIT).lines().toList();
		require(!data.isEmpty() && PROFILE_COLUMNS.equals(data.getFirst()), "sealed profile columns");
		for (String line : data.subList(1, data.size()))
		{
			final var c = line.split("\t", -1);
			require(c.length == 7, "sealed profile format");
			final var profile = new Profile(integer(c[1]), integer(c[2]), rolls(c[3], 6));
			final var numeric = new Numeric(profile, rolls(c[4], 9), rolls(c[5], 9), count(c[6]));
			require(c[0].equals(profile.id()) && numeric.members() > 0 && result.putIfAbsent(c[0], numeric) == null,
				"sealed numeric profile identity");
			require(numeric.day().equals(distinctHit.computeIfAbsent("DAY:" + profile.day(), key -> numeric.day()))
				&& numeric.night().equals(distinctHit.computeIfAbsent("NIGHT:" + profile.night(), key -> numeric.night())),
				"inconsistent stock hit function for the same difference");
		}
		return result;
	}

	private static void verifySourceRows(Path path, String index, Map<Source, Integer> mapped, Map<Source, Integer> projected) throws IOException
	{
		final var rows = read(AcademyCampaign.plain(path), 4096).lines().toList();
		require(rows.size() == Source.values().length + 2 && rows.getFirst().equals(SCHEMA + "\t" + index)
			&& rows.get(1).equals(SOURCE_COLUMNS), "sealed source header");
		final var distinct = new HashSet<Source>();
		for (String line : rows.subList(2, rows.size()))
		{
			final var c = line.split("\t", -1);
			require(c.length == 7, "sealed source width");
			final var source = source(c[0]);
			require(distinct.add(source) && source.schema.equals(c[1]) && hash(c[2]) && hash(c[3]) && hash(c[4])
				&& count(c[5]) == mapped.getOrDefault(source, 0) && count(c[6]) == projected.getOrDefault(source, 0), "sealed source provenance");
		}
	}

	private static void verifyCatalogue(Path path, Map<String, Member> members) throws IOException
	{
		final var joined = new HashSet<String>();
		int total = 0;
		try (var in = compressedIn(AcademyCampaign.plain(path)))
		{
			final String header = in.readLine();
			require(header != null && header.startsWith("driver\tfixture\t"), "catalogue binding columns");
			for (String line; (line = in.readLine()) != null;)
			{
				final var c = line.split("\t", 3);
				require(c.length == 3 && ++total <= AcademyProgram070.DRIVER_COUNT, "catalogue binding format");
				final var objective = AcademyObjectivePlan.decode(c[0]);
				final var member = members.get(c[0]);
				require(AcademyOpeningHitPlan.candidate(objective) == (member != null), "catalogue binding coverage");
				if (member != null)
				{
					final String weapon = objective.weaponFamily() == null ? "-" : objective.weaponFamily().name();
					require(joined.add(member.driver()) && c[1].equals(member.fixture()) && c[1].equals(objective.fixturePin())
						&& member.weapon().equals(weapon), "catalogue fixture or weapon binding");
				}
			}
		}
		require(total == AcademyProgram070.DRIVER_COUNT && joined.equals(members.keySet()), "catalogue binding totals");
	}

	private static void verifyContrasts(Path path, Map<String, Stratum> strata) throws IOException
	{
		final var rows = read(AcademyCampaign.plain(path), TEXT_LIMIT).lines().toList();
		require(rows.size() == strata.size() + 1 && rows.getFirst().equals(CONTRAST_COLUMNS), "contrast table");
		int i = 1;
		for (var entry : strata.entrySet())
		{
			final var value = entry.getValue();
			require(rows.get(i++).equals(entry.getKey() + "\t" + value.count + "\t" + value.representative().driver()
				+ "\t" + value.contrast() + "\t" + REQUIRED), "contrast membership and qualification");
		}
	}

	/** Exercise the guarded numeric lookup against the same sealed plan admitted by the historical reader. */
	public static void main(String[] args) throws Exception
	{
		require(Boolean.getBoolean("phantom.academy.standalone") && args.length == 6 && args[1].matches("[a-z0-9-]{1,32}"),
			"<owned run> <plan name> <plan SHA> <stock SHA> <index SHA> <projected driver>");
		final Path root = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final Path path = root.resolve(args[1]);
		final String summary = pinnedText(path.resolve("summary.tsv"), args[2], 64 * 1024);
		final var plan = AcademyReleaseModelPlan.inspect(path, summary, args[2], args[3], args[4]);
		plan.verifyBinaries(root.resolve("GameServer.jar"), root.resolve("PhantomCombatTrainer.jar"));
		final var loaded = openSealed(path, args[4]);
		final var row = loaded.members.get(args[5]);
		require(row != null && row.prepared(), "benchmark projection");
		require(loaded.evaluate(row.driver(), digest("wrong fixture"), row.item(), false, Height.LEVEL, Side.FRONT).isEmpty()
			&& loaded.evaluate(row.driver(), row.fixture(), digest("wrong gear"), false, Height.LEVEL, Side.FRONT).isEmpty(),
			"lookup must refuse stale fixture and equipment");
		final var unresolved = loaded.members.values().stream().filter(m -> UNRESOLVED.equals(m.status())).findFirst().orElseThrow();
		require(loaded.evaluate(unresolved.driver(), unresolved.fixture(), unresolved.item(), false, Height.LEVEL, Side.FRONT).isEmpty(),
			"lookup must refuse an unprepared recipe");
		final var altered = new HashMap<>(loaded.members);
		altered.put(row.driver(), new Member(row.driver(), digest("foreign fixture"), row.kind(), row.status(),
			row.npc(), row.weapon(), row.item(), row.profile()));
		try
		{
			verifyCatalogue(path.resolve("drivers.tsv.gz"), altered);
			throw new AssertionError("foreign fixture in opening projection accepted");
		}
		catch (IOException expected)
		{ require(expected.getMessage().endsWith("catalogue fixture or weapon binding"), "exact fixture negative check"); }
		final String forged = summary.replace("openingNativeGateCredit\t0\n", "openingNativeGateCredit\t1\n");
		require(!forged.equals(summary), "native grade mutation fixture");
		try
		{
			AcademyReleaseModelPlan.inspect(path, forged, digest(forged), args[3], args[4]);
			throw new AssertionError("model-derived native evidence credit admitted");
		}
		catch (IOException expected)
		{ require(expected.getMessage().equals("ACADEMY_MODEL_OPENING_COUNTS openingNativeGateCredit"), "exact native credit negative check"); }
		final long start = System.nanoTime();
		long sum = 0;
		for (int i = 0; i < 16384; i++)
		{
			final var value = loaded.evaluate(row.driver(), row.fixture(), row.item(), (i & 1) != 0, Height.LEVEL, Side.FRONT).orElseThrow();
			sum += value.hitRolls() + value.criticalGivenHitRolls();
		}
		require(sum > 0, "numeric lookup benchmark result");
		System.out.printf("ACADEMY_OPENING_PROJECTION_LOOKUP projected=%d profiles=%d iterations=16384 wallNs=%d checksum=%d fallbacks=3 rejectedClaims=2%n",
			loaded.statistics().projected(), loaded.statistics().profiles(), System.nanoTime() - start, sum);
	}

	private static String encode(List<Integer> values)
	{ return values.stream().map(Object::toString).collect(Collectors.joining(",")); }

	private static Source source(String value) throws IOException
	{
		try { return Source.valueOf(value); }
		catch (IllegalArgumentException failure) { throw new IOException("ACADEMY_OPENING_PROJECTION_SOURCE", failure); }
	}

	private static List<Integer> rolls(String value, int size) throws IOException
	{
		final var columns = value.split(",", -1);
		require(columns.length == size, "roll vector width");
		final List<Integer> result = new ArrayList<>(size);
		for (String cell : columns)
		{
			final int rolls = count(cell);
			require(rolls <= 1000, "roll vector range");
			result.add(rolls);
		}
		return List.copyOf(result);
	}

	private static Map<String, Integer> columns(String header) throws IOException
	{
		require(header != null, "missing columns");
		final var result = new HashMap<String, Integer>();
		final var fields = header.split("\t", -1);
		for (int i = 0; i < fields.length; i++) { require(result.putIfAbsent(fields[i], i) == null, "repeated column"); }
		return result;
	}

	private static int count(String value) throws IOException
	{
		final int parsed = integer(value);
		require(parsed >= 0, "negative count");
		return parsed;
	}

	private static int integer(String value) throws IOException
	{
		require(value != null && value.matches("-?(0|[1-9][0-9]{0,6})"), "integer encoding");
		return Integer.parseInt(value);
	}

	private static boolean hash(String value) { return value != null && value.matches("[a-f0-9]{64}"); }

	private static void require(boolean value, String name) throws IOException
	{
		if (!value) { throw new IOException("ACADEMY_OPENING_PROJECTION: " + name); }
	}

	private static Path verify(Path name, String pin) throws IOException
	{
		require(hash(pin), "file pin");
		final Path file = AcademyCampaign.plain(name);
		require(Files.isRegularFile(file) && pin.equals(PhantomSimCompatibility052.fileFingerprint(file)), "file SHA " + name.getFileName());
		return file;
	}

	private static String pinnedText(Path name, String pin, int limit) throws IOException
	{
		final String text = read(AcademyCampaign.plain(name), limit);
		require(hash(pin) && pin.equals(digest(text)), "text SHA " + name.getFileName());
		return text;
	}

	private static BufferedReader compressedIn(Path name) throws IOException
	{ return new BufferedReader(new InputStreamReader(new GZIPInputStream(Files.newInputStream(name)), StandardCharsets.UTF_8)); }

	private static BufferedWriter compressedOut(Path name) throws IOException
	{ return new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(name, CREATE_NEW, WRITE)), StandardCharsets.UTF_8)); }
}
