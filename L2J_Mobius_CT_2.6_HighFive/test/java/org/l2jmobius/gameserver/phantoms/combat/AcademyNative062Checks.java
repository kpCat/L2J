package org.l2jmobius.gameserver.phantoms.combat;

import java.nio.file.Path;
import java.util.List;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** Short, native lifecycle checks in a disposable Academy worker. */
public final class AcademyNative062Checks
{
	public static void main(String[] args) throws Exception
	{
		final Path game = Path.of(args[0]).toRealPath();
		if (args.length == 1)
		{
			try
			{
				AcademyActors.bootstrap(game, game.resolve("data/geodata"));
			}
			catch (IllegalStateException | IllegalArgumentException expected)
			{
				if (DatabaseFactory.isInitialized()) { throw new AssertionError("Unexpected DB pool", expected); }
				System.out.println("ACADEMY_STANDALONE_REFUSED " + expected.getMessage());
				return;
			}
			throw new AssertionError("Unmarked worker accepted");
		}
		final Path geo = Path.of(args[1]).toRealPath();
		try
		{
			if (args.length == 2 || args[2].equals("suite"))
			{
				try
				{
					AcademyActors.bootstrap(game, geo.getParent().getParent());
					throw new AssertionError("Foreign geodata root accepted");
				}
				catch (IllegalStateException expected)
				{ if (!"FRESH_OWNED_GAME_REQUIRED".equals(expected.getMessage())) { throw expected; } }
				AcademyActors.bootstrap(game, geo);
				checkOffline();
				final var catalog = PhantomCombatContextCatalog.load(game);
				final var professions = AcademyActors.professions();
				if (!catalog.professions().keySet().equals(java.util.Set.copyOf(professions)))
				{ throw new AssertionError("Stock profession catalogue differs from Academy"); }
				final long pairs = professions.stream().mapToLong(id -> java.util.stream.IntStream.rangeClosed(1, 85)
					.filter(level -> catalog.band(id, level) != PhantomCombatKnowledge.UNKNOWN).count()).sum();
				System.out.printf("ACADEMY_CATALOG professions=%d legalClassLevels=%d%n", professions.size(), pairs);
				checkArenas();
				if (args.length > 2)
				{
					for (String mode : List.of("pve", "duel", "asymmetric", "party", "pve-group")) { checkBattle(mode); }
				}
			}
			else if (args[2].equals("advanced"))
			{
				AcademyActors.bootstrap(game, geo);
				final int before = World.getInstance().getVisibleObjectsCount();
				System.setProperty("phantom.academy.encounter", "red");
				try (var episode = AcademyActors.open("coliseum", new int[] { 5 }, new int[0], 55, 2, 64, "form"))
				{
					if (episode.left().getFirst().getTransformation() == null || episode.monsters().size() != 2 ||
						episode.monsters().stream().anyMatch(m -> m.getChampionType() != org.l2jmobius.gameserver.model.actor.enums.npc.ChampionType.RED))
					{ throw new AssertionError("Missing stock transformation or champion group"); }
					System.out.println("ACADEMY_ADVANCED form=" + episode.left().getFirst().getTransformation().getId() + " nativeRedChampions=2");
				}
				final var formed = AcademyNativeEpisode.runBootstrapped(new AcademyCampaign.Recipe("coliseum",
					new int[] { 5 }, new int[0], 55, 2, 64, "form", 20, false), false, AcademyKnowledge.empty());
				final var offense = formed.actions().stream().filter(action -> action.context().contains(":T312")
					&& List.of("BASIC", "P_DAMAGE", "M_DAMAGE").contains(action.mechanic())
					&& (action.effective() > 0 || action.reason().equals("native-attack-evaded"))).findFirst();
				if (offense.isEmpty()) { throw new AssertionError("No settled offensive action in Vanguard: " + formed.metrics()); }
				System.out.println("ACADEMY_FORM_OFFENSE " + offense.get());
				System.setProperty("phantom.academy.encounter", "raid:missing");
				try (var refused = AcademyActors.open("coliseum", new int[] { 5 }, new int[0], 55, 1, 64, "ordinary"))
				{ throw new AssertionError("Unregistered raid admitted"); }
				catch (AcademyActors.Unsupported expected)
				{
					if (!expected.getMessage().startsWith("NO_APPROVED_DB_FREE_RAID_PROVIDER:") || expected.getSuppressed().length > 0) { throw expected; }
					System.out.println("ACADEMY_RAID_REFUSED " + expected.getMessage());
				}
				if (World.getInstance().getVisibleObjectsCount() != before) { throw new AssertionError("Advanced arena cleanup"); }
			}
			else
			{
				AcademyActors.bootstrap(game, geo);
				checkBattle(args[2]);
			}
		}
		finally { ThreadPool.shutdown(); }
	}

	private static void checkOffline()
	{
		if (!DatabaseFactory.isDisabledForProcess() || DatabaseFactory.isInitialized()) { throw new AssertionError("Database boundary missing"); }
		for (Runnable attempt : List.<Runnable>of(DatabaseFactory::init, () -> DatabaseFactory.initFromConfig("absent-academy.ini")))
		{
			try { attempt.run(); throw new AssertionError("Database initialization accepted"); }
			catch (IllegalStateException expected)
			{ if (!"Database disabled for this process".equals(expected.getMessage())) { throw expected; } }
		}
		System.out.println("ACADEMY_DB_INITIALIZATION_REFUSED routes=2");
	}

	private static void checkBattle(String mode) throws Exception
	{
		final boolean pve = mode.equals("pve") || mode.equals("pve-group");
		final int[] left = switch (mode)
		{
			case "pve", "duel" -> new int[] { 0 };
			case "party" -> new int[] { 88, 90, 92, 93, 94, 95, 96, 97, 98 };
			case "asymmetric" -> new int[] { 40, 16, 14 };
			case "pve-group" -> new int[] { 5, 16, 14 };
			default -> throw new IllegalArgumentException("Unknown native check " + mode);
		};
		final int[] right = pve ? new int[0] : mode.equals("asymmetric") ? new int[] { 5, 12 } : left;
		final int level = mode.equals("party") ? 85 : left.length == 3 ? 56 : 8;
		final var recipe = new AcademyCampaign.Recipe(mode.equals("duel") ? "giran" : "coliseum",
			left, right, level, mode.equals("pve-group") ? 5 : pve ? 1 : 0, 64, "ordinary", 12, false);
		final var result = AcademyNativeEpisode.runBootstrapped(recipe, false, AcademyKnowledge.empty());
		System.out.printf("ACADEMY_NATIVE mode=%s result=%s left=%d right=%d elapsed=%d stats=%s mechanics=%s%n",
			mode, result.outcome(), result.leftSurvivors(), result.rightSurvivors(), result.elapsedMillis(), result.metrics(),
			result.actions().stream().map(AcademyCampaign.Action::mechanic).distinct().toList());
		if (result.outcome().startsWith("UNSUPPORTED_") || result.metrics().getOrDefault("leftDispatches", 0d) < 1
			|| result.actions().stream().noneMatch(a -> a.effective() > 0 && !a.mechanic().equals("MOVE"))
			|| (!pve && result.metrics().getOrDefault("rightSettlements", 0d) < 1))
		{ throw new AssertionError("Missing native action witnesses for " + mode); }
	}

	private static void checkArenas() throws Exception
	{
		final var world = World.getInstance();
		final int before = world.getVisibleObjectsCount();
		final int[] team = { 88, 90, 92, 93, 94, 95, 96, 97, 98 };
		try (var ignored = AcademyActors.open("prison", new int[] { 0 }, new int[] { 0 }, 1, 0, 62, "budget"))
		{
			throw new AssertionError("Stock prison restrictions were bypassed");
		}
		catch (AcademyActors.Unsupported expected)
		{
			if (!"PRISON_PEACE_ZONE".equals(expected.getMessage()) || expected.getSuppressed().length > 0
				|| world.getVisibleObjectsCount() != before) { throw new AssertionError("Unclean arena refusal", expected); }
			System.out.println("ACADEMY_PRISON_REFUSED " + expected.getMessage());
		}
		for (var arena : List.of("coliseum", "giran"))
		{
			try (var episode = AcademyActors.open(arena, team, team, 85, 0, 62, "ordinary"))
			{
				if (episode.left().size() != 9 || episode.right().size() != 9 || !episode.monsters().isEmpty()
					|| episode.left().getFirst().getParty() == episode.right().getFirst().getParty())
				{ throw new AssertionError("Invalid independent native sides"); }
				for (var side : List.of(episode.left(), episode.right()))
				{
					for (var player : side)
					{
						if (player.getLevel() != 85 || player.getParty() == null || player.getParty().getMemberCount() != 9
							|| world.findObject(player.getObjectId()) != player || player.getActiveWeaponInstance() == null
							|| player.getAllSkills().isEmpty())
						{ throw new AssertionError("Incomplete native actor " + player.getObjectId()); }
					}
				}
			}
			if (world.getVisibleObjectsCount() != before || DatabaseFactory.isInitialized())
			{ throw new AssertionError("Arena left entities or database state behind"); }
			System.out.println("ACADEMY_ARENA_CLOSED arena=" + arena + " players=18 level=85");
		}
	}
}
