package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.conditions.ConditionGameTime;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.phantoms.combat.CombatTraining053Plan.Actor;
import org.l2jmobius.gameserver.phantoms.combat.CombatTraining053Plan.Captured;
import org.l2jmobius.gameserver.phantoms.combat.CombatTraining053Plan.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.CombatTraining053Plan.Slot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScalarTraining.Move;
import org.l2jmobius.gameserver.phantoms.combat.PhantomShotAwareCombatTraining.Fixture;
import org.l2jmobius.gameserver.phantoms.combat.PhantomShotAwareCombatTraining.Mode;
import org.l2jmobius.gameserver.phantoms.combat.PhantomShotAwareCombatTraining.Reserve;
import org.l2jmobius.gameserver.phantoms.combat.PhantomShotSimIndex.Bands;
import org.l2jmobius.gameserver.phantoms.combat.PhantomShotSimIndex.Key;
import org.l2jmobius.gameserver.phantoms.combat.PhantomShotSimIndex.Row;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Verify the sealed source and write only a derived immutable index in 054-owned scratch. */
public final class CombatTraining054Export
{
	private static final String TASK = "PHANTOM-SHOT-AWARE-SIM-RUNTIME-HANDOFF-054";
	private static final int FAMILY_FIELD = 11;
	private static final int AMMO_ITEM_FIELD = 14;
	private static final int AMMO_COUNT_FIELD = 15;
	private static final int MAX_HP_FIELD = 16;
	private static final int MAX_MP_FIELD = 17;
	private record CaptureIdentity(Actor actor, Recipe recipe) { }
	private record Recapture(Fixture fixture, String portable) { }

	private CombatTraining054Export() { }

	public static void main(String[] args)
	{
		int exit = 1;
		try
		{
			if (args.length != 2) { throw new IOException("054 export requires the exact dist root and an owned scratch run root"); }
			final Path dist = plain(Path.of(args[0]));
			final Path scratch = plain(Path.of(args[1]));
			checkScratch(scratch, dist);
			final var verified = CombatTraining053Course.verifyForExport(dist);
			final var rows = rows(verified);
			final Path destination = PhantomShotSimIndex.publish(scratch, verified.header(), rows, verified.availableIndexBytes());
			final String sha = destination.getFileName().toString().substring(0, 64);
			final var index = PhantomShotSimIndex.open(destination, sha);
			if (index.rowCount() != rows.size() || !index.header().equals(verified.header())) { throw new IOException("SHOT_SIM_INDEX_COLD_READBACK"); }
			System.out.printf("COLD_054 index=%s sha=%s bytes=%d rows=%d%n", destination, sha, Files.size(destination), index.rowCount());
			exit = 0;
		}
		catch (Exception | LinkageError | AssertionError error) { error.printStackTrace(System.err); }
		finally
		{
			ThreadPool.shutdown();
			System.exit(exit);
		}
	}

	private static Path plain(Path path) throws IOException
	{
		final Path value = path.toAbsolutePath().normalize();
		if (!value.equals(value.toRealPath()) || !Files.isDirectory(value, LinkOption.NOFOLLOW_LINKS)) { throw new IOException("054 export path scope"); }
		return value;
	}

	private static void checkScratch(Path scratch, Path dist) throws IOException
	{
		final Path marker = scratch.resolve(".codex-owned.json");
		if (scratch.getParent() == null || scratch.getParent().getFileName() == null || !scratch.getParent().getFileName().toString().equals(TASK)
			|| scratch.startsWith(dist) || dist.startsWith(scratch) || !Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS))
		{ throw new IOException("054 export requires its own scratch run"); }
		final String contents = PhantomCombatTrainingCampaign.read(marker, 4096);
		if (!singleProperty(contents, "project", "PhantomWorld") || !singleProperty(contents, "task", TASK)
			|| !singleProperty(contents, "run", scratch.getFileName().toString()) || !singleProperty(contents, "absolute_root", scratch.toString()))
		{ throw new IOException("054 export scratch owner mismatch"); }
	}

	private static boolean singleProperty(String contents, String name, String value)
	{
		final String encoded = value.replace("\\", "\\\\").replace("\"", "\\\"");
		final var field = Pattern.compile("(?m)^\\s*\"" + name + "\"\\s*:\\s*\"(.*)\"\\s*,?\\s*$").matcher(contents);
		return field.find() && encoded.equals(field.group(1)) && !field.find();
	}

	private static List<Row> rows(CombatTraining053Course.VerifiedExport source) throws Exception
	{
		final var generator = new PhantomCombatScenarioGenerator(PhantomCombatContextCatalog.load(source.stock()));
		final var result = new ArrayList<Row>();
		final Map<String, CaptureIdentity> captures = new HashMap<>();
		final var closed = source.ledger().closed();
		final Map<String, Integer> counts = new TreeMap<>();
		for (int ordinal = 0; ordinal < closed.size(); ordinal++)
		{
			final String frame = closed.get(ordinal);
			final var slot = source.plan().slots().get(ordinal);
			final var lines = frame.lines().toList();
			final String[] fields = lines.getFirst().split("\t", -1);
			if (fields[0].equals("ALIAS"))
			{
				verifyAlias(slot, fields[5], captures);
				counts.merge("ALIAS", 1, Integer::sum);
				continue;
			}
			if (fields[0].equals("REFUSED")) { continue; }
			final var recipe = new Recipe(Integer.parseInt(fields[7]), Integer.parseInt(fields[8]));
			if (!slot.recipes().contains(recipe) || captures.putIfAbsent(fields[5], new CaptureIdentity(slot.actor(), recipe)) != null)
			{ throw new IOException("SHOT_SIM_EXPORT_RECIPE_OR_DUPLICATE"); }
			final var cells = lines.subList(1, lines.size()).stream().map(line -> line.split("\t", -1)).toList();
			verifyCellOrder(cells, fields, true);
			final long preferred = cells.stream().filter(cell -> cell[5].equals("PREFERRED")).count();
			if (preferred == 0) { continue; }
			counts.merge("PREFERRED", Math.toIntExact(preferred), Integer::sum);
			if (!supportedFamily(fields[FAMILY_FIELD]) || Integer.parseInt(fields[AMMO_ITEM_FIELD]) != 0
				|| Long.parseLong(fields[AMMO_COUNT_FIELD]) != 0)
			{
				counts.merge("UNSUPPORTED_EQUIPMENT", Math.toIntExact(preferred), Integer::sum);
				continue;
			}
			final Recapture recaptured;
			try { recaptured = recapture(generator, slot.actor(), recipe); }
			catch (IllegalArgumentException unsupported)
			{
				counts.merge("RECAPTURE_REFUSED", Math.toIntExact(preferred), Integer::sum);
				continue;
			}
			final Fixture fixture = recaptured.fixture();
			final var moves = new TreeMap<>(fixture.actions()).values().stream().map(PhantomShotAwareCombatTraining.Action::move).toList();
			if (!matches(ordinal, slot, recipe, fields, cells, fixture, moves))
			{ throw new IOException("SHOT_SIM_EXPORT_RECAPTURE_MISMATCH ordinal=" + ordinal); }
			if (recaptured.portable() == null)
			{
				counts.merge("NONPORTABLE_BOOK", Math.toIntExact(preferred), Integer::sum);
				continue;
			}
			final String frameHash = digest(frame);
			final var actions = moves.stream().map(Move::skill).toList();
			for (int cellIndex = 0; cellIndex < cells.size(); cellIndex++)
			{
				final var cell = cells.get(cellIndex);
				if (!cell[5].equals("PREFERRED")) { continue; }
				final var physical = Mode.valueOf(cell[2]);
				final var magic = Mode.valueOf(cell[3]);
				final int paid = Integer.parseInt(cell[8]);
				if (paid == 0 && (physical != Mode.NONE || magic != Mode.NONE))
				{
					counts.merge("NO_PAID_WITNESS", 1, Integer::sum);
					continue;
				}
				final int pref = Integer.parseInt(cell[6]);
				final var key = key(slot.actor(), recipe, fixture, recaptured.portable(), physical, magic,
					new Bands(cell[4].charAt(0) - '0', cell[4].charAt(2) - '0'));
				result.add(new Row(key, actions, actions.get(pref), ordinal, cellIndex, Integer.parseInt(cell[7]), paid,
					frameHash, digest(lines.get(cellIndex + 1) + "\n")));
				counts.merge(paid > 0 ? "PORTABLE_PAID" : "PORTABLE_NONE", 1, Integer::sum);
			}
		}
		if (source.ledger().active() != null)
		{
			final var active = source.ledger().active().lines().toList();
			final var fields = active.getFirst().split("\t", -1);
			if (fields[0].equals("ALIAS")) { verifyAlias(source.plan().slots().get(closed.size()), fields[5], captures); }
			if (fields[0].equals("CAPTURED"))
			{
				final var recipe = new Recipe(Integer.parseInt(fields[7]), Integer.parseInt(fields[8]));
				if (!source.plan().slots().get(closed.size()).recipes().contains(recipe) || captures.containsKey(fields[5]))
				{ throw new IOException("SHOT_SIM_EXPORT_FRONTIER_IDENTITY"); }
				verifyCellOrder(active.subList(1, active.size()).stream().map(line -> line.split("\t", -1)).toList(), fields, false);
			}
		}
		System.out.printf("PORTABILITY_054 slots=%d closed=%d rows=%d counts=%s %n", source.header().slots(), source.header().closed(), result.size(), counts);
		return List.copyOf(result);
	}

	private static void verifyAlias(Slot slot, String fingerprint, Map<String, CaptureIdentity> captures) throws IOException
	{
		final var earlier = captures.get(fingerprint);
		if (earlier == null || !slot.actor().equals(earlier.actor()) || !slot.recipes().contains(earlier.recipe()))
		{ throw new IOException("SHOT_SIM_EXPORT_FOREIGN_ALIAS"); }
	}

	private static boolean supportedFamily(String family)
	{
		final var type = org.l2jmobius.gameserver.model.item.type.WeaponType.valueOf(family);
		return !type.isRanged();
	}

	private static Recapture recapture(PhantomCombatScenarioGenerator generator, Actor actor, Recipe recipe) throws Exception
	{
		final var item = ItemData.getInstance().getTemplate(recipe.weapon());
		final int expertise = PhantomCombatStockLoadout.expertiseAt(PlayerClass.getPlayerClass(actor.classId()), actor.level());
		final var weapon = PhantomCombatStockLoadout.describe(item instanceof Weapon model ? model : null, expertise);
		return ConditionGameTime.withStockCaptureNight(false, () -> StockCombatTrainingCapture.audit053(actor.classId(), actor.level(), weapon,
			recipe.npc(), (player, target) ->
			{
				final var fixture = PhantomShotAwareCombatTraining.capture(generator, player, target);
				return new Recapture(fixture, PhantomPaidCombatProjection.portableFingerprint(fixture.fingerprint(), player));
			}));
	}

	private static boolean matches(int ordinal, Slot slot, Recipe recipe, String[] fields, List<String[]> cells, Fixture fixture, List<Move> moves)
	{
		final String sourceKey = ordinal + "\t" + slot.phase() + "\t" + slot.actor().classId() + "\t" + slot.actor().level();
		final var reconstructed = CombatTraining053Course.header(sourceKey, new Captured(recipe, fixture, List.of()), cells.size(), moves).split("\t", -1);
		// The final diagnostic field lists prior recipe refusals and is not part of the mechanical context.
		if (!java.util.Arrays.equals(fields, 0, 23, reconstructed, 0, 23)) { return false; }
		int index = 0;
		for (var profile : fixture.profiles())
		{
			for (int hp = fixture.scalar().hp() > 2 ? 0 : 1; hp <= 1; hp++)
			{
				for (int mp = 0; mp <= (fixture.scalar().mp() > 0 ? 1 : 0); mp++)
				{
					if (index >= cells.size()) { return false; }
					final var cell = cells.get(index++);
					if (!cell[2].equals(profile.physical().name()) || !cell[3].equals(profile.magic().name()) || !cell[4].equals(hp + "/" + mp))
					{ return false; }
				}
			}
		}
		return index == cells.size();
	}

	private static void verifyCellOrder(List<String[]> cells, String[] fields, boolean complete) throws IOException
	{
		final double maximumHp = Double.parseDouble(fields[MAX_HP_FIELD]), maximumMp = Double.parseDouble(fields[MAX_MP_FIELD]);
		if (!(maximumHp > 0) || !(maximumMp >= 0) || !Double.isFinite(maximumHp) || !Double.isFinite(maximumMp))
		{ throw new IOException("SHOT_SIM_EXPORT_RESOURCE_BOUND"); }
		final int firstHp = maximumHp > 2 ? 0 : 1, lastMp = maximumMp > 0 ? 1 : 0;
		final int perProfile = (2 - firstHp) * (lastMp + 1);
		int priorProfile = -1;
		for (int index = 0; index < cells.size(); index++)
		{
			final var cell = cells.get(index);
			final var physical = Mode.valueOf(cell[2]);
			final var magic = Mode.valueOf(cell[3]);
			final int profile = physical.ordinal() * Mode.values().length + magic.ordinal();
			final int offset = index % perProfile;
			final int hp = firstHp + offset / (lastMp + 1), mp = offset % (lastMp + 1);
			if (!cell[4].equals(hp + "/" + mp) || (offset == 0 ? profile <= priorProfile : profile != priorProfile)
				|| index == 0 && profile != 0) { throw new IOException("SHOT_SIM_EXPORT_CELL_ORDER"); }
			priorProfile = profile;
		}
		if (complete && cells.size() % perProfile != 0) { throw new IOException("SHOT_SIM_EXPORT_CELL_CUTOFF"); }
	}

	private static Key key(Actor actor, Recipe recipe, Fixture fixture, String mechanics, Mode physical, Mode magic, Bands bands)
	{
		final Reserve ss = fixture.stock().get(physical), sps = fixture.stock().get(magic);
		return new Key(actor.classId(), actor.level(), recipe.weapon(), recipe.npc(), mechanics,
			DirectShot.valueOf(physical.name()), DirectShot.valueOf(magic.name()), ss == null ? 0 : ss.item(), ss == null ? 0 : ss.price(),
			ss == null ? 0 : ss.count(), sps == null ? 0 : sps.item(), sps == null ? 0 : sps.price(), sps == null ? 0 : sps.count(), bands);
	}
}
