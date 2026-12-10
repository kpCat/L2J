package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.data.xml.TransformData;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.managers.ZoneManager;
import org.l2jmobius.gameserver.model.Location;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.transform.Transform;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.zone.ZoneId;
import org.l2jmobius.gameserver.model.zone.type.LandingZone;
import org.l2jmobius.gameserver.phantoms.player.AcademyAcquisition066;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** Stock landing pad, exact flight forms and a representative open-air encounter in Gracia. */
public final class AcademyGraciaCombat068
{
	private static final String LANDING = "14_24_seed_of_infinity_1";
	private static final int LANDING_X = -212835;
	private static final int LANDING_Y = 209816;
	private static final int LANDING_Z_HINT = 4400;
	private static final int FLIGHT_X = -188430;
	private static final int FLIGHT_Y = 210252;
	private static final int FLIGHT_Z = 2400;
	static final int SECONDS = 55;
	static final int FIRST_ZOMBIE = 22608;
	static final int SECOND_ZOMBIE = 22609;
	static final String CONTROL = "gracia:owl:control";
	static final int SKY_CLUTCH = 887;

	private AcademyGraciaCombat068() { }

	public enum Form
	{
		FALCON("gracia:falcon", 8, 841, 2790, 13553),
		OWL("gracia:owl", 9, 842, 2791, 13554),
		KAMAEL("gracia:kamael", 260, 840, 2789, 13552);

		final String encounter;
		final int id;
		final int entry;
		final int acquisition;
		final int book;

		Form(String encounter, int id, int entry, int acquisition, int book)
		{
			this.encounter = encounter;
			this.id = id;
			this.entry = entry;
			this.acquisition = acquisition;
			this.book = book;
		}

		Skill entry()
		{
			return SkillData.getInstance().getExactSkill(entry, 1);
		}

		Transform transform()
		{
			final var form = TransformData.getInstance().getTransform(id);
			return form != null && form.isFlying() ? form : null;
		}

		boolean supplies(Skill rank)
		{
			final Skill entryRank = entry();
			return rank != null && entryRank != null && transform() != null && (rank == entryRank
				|| List.of(false, true).stream().anyMatch(female -> AcademyAcquisition066.formBar(entryRank, female, true).stream()
					.anyMatch(grant -> grant.skill() == rank)));
		}
	}

	public static Form form(String encounter)
	{
		final var match = AcademyGraciaPvp068.match(encounter);
		if (match != null) { return match.left(); }
		return switch (encounter)
		{
			case "gracia:falcon" -> Form.FALCON;
			case "gracia:owl", CONTROL -> Form.OWL;
			case "gracia:kamael" -> Form.KAMAEL;
			default -> null;
		};
	}

	public static boolean pvp(String encounter) { return AcademyGraciaPvp068.match(encounter) != null; }

	public static boolean roster(List<AcademyScenarioSpec.Actor> left, List<AcademyScenarioSpec.Npc> npcs)
	{
		return !left.isEmpty() && left.stream().allMatch(actor -> actor.level() >= 75) && !npcs.isEmpty() && npcs.size() <= 2
			&& npcs.stream().allMatch(npc -> npc.id() == FIRST_ZOMBIE && npc.level() == 75 || npc.id() == SECOND_ZOMBIE && npc.level() == 76);
	}

	static boolean roster(String encounter, List<AcademyScenarioSpec.Actor> left, List<AcademyScenarioSpec.Actor> right,
		List<AcademyScenarioSpec.Npc> npcs)
	{
		if (!pvp(encounter)) { return right.isEmpty() && roster(left, npcs); }
		final var match = AcademyGraciaPvp068.match(encounter);
		return npcs.isEmpty() && lawfulSide(left, match.left()) && lawfulSide(right, match.right());
	}

	private static boolean lawfulSide(List<AcademyScenarioSpec.Actor> side, Form lead)
	{
		return !side.isEmpty() && side.stream().allMatch(actor -> actor.level() >= 75)
			&& (lead != Form.KAMAEL || side.getFirst().level() >= 76);
	}

	public static List<Location> formation(int allies, int opponents)
	{
		return formation(allies, 0, opponents);
	}

	public static List<Location> formation(int allies, int rivals, int monsters)
	{
		final var zone = ZoneManager.getInstance().getZoneByName(LANDING, LandingZone.class);
		final var geo = GeoEngine.getInstance();
		if (zone == null || !geo.hasGeo(LANDING_X, LANDING_Y) || !geo.hasGeo(FLIGHT_X, FLIGHT_Y))
		{ throw new AcademyActors.Unsupported("EXACT_GRACIA_STOCK_GEO"); }
		final var positions = new ArrayList<Location>(allies + rivals + monsters);
		for (int index = 0; index < allies + rivals; index++)
		{
			final int slot = index < allies ? index : index - allies;
			final int x = LANDING_X + (slot % 3 - 1) * 50;
			final int y = LANDING_Y + (slot / 3 - 1) * 50;
			final int z = geo.getHeight(x, y, LANDING_Z_HINT);
			if (!geo.hasGeo(x, y) || !zone.isInsideZone(x, y, z)) { throw new AcademyActors.Unsupported("EXACT_GRACIA_LANDING_PAD"); }
			positions.add(new Location(x, y, z));
		}
		for (int slot = 0; slot < monsters; slot++)
		{
			positions.add(new Location(FLIGHT_X + slot * 104, FLIGHT_Y, FLIGHT_Z));
		}
		return List.copyOf(positions);
	}

	static Location pvpPosition(int slot, boolean right)
	{
		final int x = FLIGHT_X + (right ? 1 : -1) * (90 + (slot / 3) * 45);
		final int y = FLIGHT_Y + (slot % 3) * 45;
		return new Location(x, y, FLIGHT_Z + (right ? 0 : 32) + (slot / 3) * 18);
	}

	static Location flightEntry(int slot, Skill rank)
	{
		final int offset = Math.clamp(rank.getCastRange() / 2, 38, 240);
		return new Location(FLIGHT_X - offset, FLIGHT_Y - slot * 44, Math.min(World.GRACIA_MAX_Z, FLIGHT_Z + 32));
	}

	private record Launch(int soulsBefore, int soulsAfter) { }

	static Launch takeOff(Player actor, Form form, BooleanSupplier cancelled) throws InterruptedException
	{
		final var rank = form.entry();
		final var transform = form.transform();
		if (!AcademyEffectTrace.privateOwner(actor) || rank == null || transform == null
			|| actor.isTransformed() || actor.isFlying() || !actor.isInsideZone(ZoneId.LANDING) || actor.getX() > World.GRACIA_MAX_X)
		{ throw new AcademyActors.Unsupported("EXACT_GRACIA_LAUNCH_STATE"); }
		if (!AcademyAcquisition066.prepare(actor, rank).isEmpty() || actor.getKnownSkill(rank.getId()) != rank)
		{ throw new AcademyActors.Unsupported("EXACT_GRACIA_FLIGHT_BOOK"); }
		if (form == Form.KAMAEL && (rank.getMaxSoulConsumeCount() != 20
			|| !AcademyScenario066.prepareResource(actor, rank, rank.getMaxSoulConsumeCount(), SECONDS, cancelled)))
		{ throw new AcademyActors.Unsupported("EXACT_GRACIA_SOUL_REQUIREMENT"); }
		final int soulsBefore = actor.getChargedSouls();
		final boolean[] issued = { false };
		PlayerNativeWork.run(actor, "ACADEMY_GRACIA_TAKE_OFF", () ->
		{
			actor.setTarget(actor);
			issued[0] = actor.useMagic(rank, false, false);
		});
		if (!issued[0]) { throw new AcademyActors.Unsupported("EXACT_GRACIA_FORM_CAST"); }
		final long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(actor.calculateSkillCastTime(rank) + 2000L);
		while ((!actor.isFlying() || actor.isCastingNow()) && System.nanoTime() < deadline)
		{ AcademyNpcScenario068.pause(cancelled); }
		if (!actor.isFlying() || actor.getTransformation() != transform || actor.isCastingNow()
			|| actor.getEffectList().getBuffInfoBySkillId(rank.getId()) == null)
		{ throw new AcademyActors.Unsupported("EXACT_GRACIA_FORM_NOT_APPLIED"); }
		final int soulsAfter = actor.getChargedSouls();
		if (form == Form.KAMAEL && soulsBefore - soulsAfter != 20)
		{ throw new AcademyActors.Unsupported("EXACT_GRACIA_SOUL_DEBIT"); }
		return new Launch(soulsBefore, soulsAfter);
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Form form, Skill rank,
		AcademyKnowledge knowledge, BooleanSupplier cancelled) throws InterruptedException
	{
		final var match = AcademyGraciaPvp068.match(recipe.setup().encounter());
		if (match != null) { return AcademyGraciaPvp068.measure(scene, recipe, match, rank, knowledge, cancelled); }
		if (!form.supplies(rank) || scene.monsters().stream().anyMatch(monster -> !monster.isFlying()))
		{ throw new AcademyActors.Unsupported("EXACT_GRACIA_AIRBORNE_ROSTER"); }
		final var actor = scene.left().getFirst();
		final String initial = AcademyNativeEpisode.initialDigest(scene.left(), scene.monsters(), recipe.setup());
		final long started = System.nanoTime();
		final var launch = takeOff(actor, form, cancelled);
		for (int slot = 1; slot < scene.left().size(); slot++)
		{
			final var ally = scene.left().get(slot);
			takeOff(ally, (slot % 2 == 1) == (form == Form.OWL) ? Form.FALCON : Form.OWL, cancelled);
		}
		final var enemy = scene.monsters().getFirst();
		final boolean observeControl = CONTROL.equals(recipe.setup().encounter());
		if (observeControl)
		{
			if (rank.getId() != SKY_CLUTCH || !AcademyQuietField068.supplies(enemy.getTemplate(), AcademyQuietField068.airMarker()))
			{ throw new AcademyActors.Unsupported("EXACT_GRACIA_CONTROL_SOURCE"); }
			PlayerNativeWork.run(enemy, List.of(actor), "ACADEMY_GRACIA_CONTROL_HOLD", () ->
			{
				enemy.disableCoreAI(true);
				enemy.getAI().setIntention(Intention.IDLE);
				enemy.stopMove(null);
			});
		}
		if (rank == form.entry())
		{
			final var metrics = AcademyNpcScenario068.identity(enemy, actor, actor);
			metrics.put("nativeFlightForm", (double) form.id);
			metrics.put("nativeFlightSoulDebit", (double) (launch.soulsBefore() - launch.soulsAfter()));
			final var atom = new AcademyEffectTrace.Atom(actor.getObjectId(), actor.getNativeWorkOwner().epoch(), actor.getObjectId(),
				actor.getObjectId(), actor.getInstanceId(), rank.getId(), rank.getLevel(), -1, "INTRINSIC", "Transformation",
				"OBSERVE", "FORM_" + form.id, 0, 1);
			return new AcademyCampaign.Result("MEASURED", List.of(), scene.left().size(), scene.monsters().size(),
				TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started), metrics,
				new AcademyCampaign.Opening("", initial, rank.getId(), -1, false, false), List.of(atom), java.util.Map.of());
		}
		for (int slot = 0; slot < scene.left().size(); slot++)
		{
			final var ally = scene.left().get(slot);
			position(scene, ally, flightEntry(slot, rank));
		}
		awaitRank(actor, rank, cancelled);
		if (observeControl)
		{
			final Location start = new Location(actor);
			moveNear(actor, enemy, cancelled);
			final double travel = actor.calculateDistance3D(start);
			if (travel < 150)
			{ throw new AcademyActors.Unsupported("EXACT_GRACIA_MANEUVER"); }
			return AcademyQuietField068.measureAir(scene, recipe, enemy, rank, travel, knowledge, cancelled);
		}
		return AcademyScenario066.measure(scene, recipe, rank, AcademyScenario066.target(rank), knowledge, cancelled);
	}

	static void position(AcademyActors scene, Player actor, Location destination)
	{
		PlayerNativeWork.run(actor, "ACADEMY_GRACIA_AIR_FIXTURE", () ->
		{
			actor.teleToLocation(destination, scene.instanceId(), 0);
			if (actor.isTeleporting()) { actor.onTeleported(); }
		});
		if (!actor.isFlying() || actor.getInstanceId() != scene.instanceId() || actor.isInsideZone(ZoneId.LANDING)
			|| actor.isInsideZone(ZoneId.PEACE) || actor.getZ() <= World.GRACIA_MIN_Z || actor.getZ() > World.GRACIA_MAX_Z)
		{ throw new AcademyActors.Unsupported("EXACT_GRACIA_FLIGHT_POSITION"); }
	}

	static void awaitRank(Player actor, Skill rank, BooleanSupplier cancelled) throws InterruptedException
	{
		final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
		while (actor.isFlying() && actor.getTransformSkill(rank.getId()) != rank && System.nanoTime() < deadline)
		{ AcademyNpcScenario068.pause(cancelled); }
		if (!actor.isFlying() || actor.getTransformSkill(rank.getId()) != rank || AcademyTactics.trainingSkill(actor, rank.getId()) != rank)
		{ throw new AcademyActors.Unsupported("EXACT_GRACIA_FORM_RANK"); }
	}

	static void moveNear(Player actor, org.l2jmobius.gameserver.model.actor.Creature enemy, BooleanSupplier cancelled) throws InterruptedException
	{
		final var approach = new Location(enemy.getX() - 2, enemy.getY(), enemy.getZ());
		PlayerNativeWork.run(actor, "ACADEMY_GRACIA_MANEUVER", () -> actor.getAI().setIntention(Intention.MOVE_TO, approach));
		final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(4);
		while (actor.calculateDistance3D(approach) > 1 && System.nanoTime() < deadline)
		{ AcademyNpcScenario068.pause(cancelled); }
		if (actor.calculateDistance3D(approach) > 1 || !actor.isFlying())
		{ throw new AcademyActors.Unsupported("EXACT_GRACIA_MANEUVER"); }
	}
}
