package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.model.Location;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.PailakaPowderKeg;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** A real stock-position sample of the powder keg and pack in solo Devil's Legacy. */
public final class AcademyPailakaPowderKeg068
{
	static final String ENCOUNTER = "pailaka-powder-keg";
	static final int SECONDS = 12;
	static final int GRUDGE = 18625;
	static final int LEVEL = 61;
	private static final int[] KEG = { 79456, -208816, -3752 };
	private static final int[][] SPAWNS = { KEG, { 79332, -208776, -3752 }, { 79258, -208662, -3752 }, { 79406, -208035, -3752 } };
	private static final String HP = "-1:INTRINSIC:PailakaPowderKeg:INSTANT:HP:SECONDARY_ENEMY";

	private AcademyPailakaPowderKeg068() { }

	public static int template(String encounter) { return ENCOUNTER.equals(encounter) ? PailakaPowderKeg.TEMPLATE : 0; }

	static boolean roster(List<AcademyScenarioSpec.Actor> left, List<AcademyScenarioSpec.Npc> npcs)
	{
		return left.size() == 1 && left.getFirst().level() >= LEVEL && left.getFirst().level() <= 67 && npcs.size() == SPAWNS.length
			&& npcs.getFirst().id() == PailakaPowderKeg.KEG && npcs.stream().skip(1).allMatch(npc -> npc.id() == GRUDGE)
			&& npcs.stream().allMatch(npc -> npc.level() == LEVEL && npc.hpPermille() == 1000);
	}

	public static List<Location> formation(int instance) throws AcademyActors.Unsupported
	{
		final var geo = GeoEngine.getInstance();
		final var points = new ArrayList<Location>();
		final var source = new Location(KEG[0], KEG[1], geo.getHeight(KEG[0], KEG[1], KEG[2]));
		for (var offset : new int[][] { { 32, 0 }, { 0, 32 }, { -32, 0 }, { 0, -32 } })
		{
			final int x = KEG[0] + offset[0], y = KEG[1] + offset[1];
			final int z = geo.getHeight(x, y, KEG[2]);
			if (geo.hasGeo(x, y) && Math.abs(z - source.getZ()) <= 16
				&& geo.canMoveToTarget(x, y, z, source.getX(), source.getY(), source.getZ(), instance)
				&& geo.canSeeTarget(x, y, z, source.getX(), source.getY(), source.getZ(), instance))
			{
				points.add(new Location(x, y, z));
				break;
			}
		}
		if (points.isEmpty()) { throw new AcademyActors.Unsupported("EXACT_PAILAKA_KEG_APPROACH"); }
		for (var position : SPAWNS)
		{
			final int z = geo.getHeight(position[0], position[1], position[2]);
			if (!geo.hasGeo(position[0], position[1]) || Math.abs(z - position[2]) > 64)
			{ throw new AcademyActors.Unsupported("EXACT_PAILAKA_KEG_STOCK_POSITION"); }
			points.add(new Location(position[0], position[1], z));
		}
		return points;
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill rank,
		AcademyKnowledge knowledge, BooleanSupplier cancelled) throws InterruptedException
	{
		final var actor = scene.left().getFirst();
		final var keg = scene.monsters().getFirst();
		if (!AcademyEffectTrace.privateOwner(actor) || !PailakaPowderKeg.supplies(actor, keg, rank)
			|| !roster(recipe.setup().left(), recipe.setup().npcs()) || !keg.isScriptValue(0))
		{ throw new AcademyActors.Unsupported("EXACT_PAILAKA_KEG_INSTANCE"); }
		final String context = AcademyTactics.opponentComponentKey(actor, keg, keg, rank);
		if (context.isEmpty()) { throw new AcademyActors.Unsupported("EXACT_PAILAKA_KEG_CONTEXT"); }
		final long start = System.nanoTime(), deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		final var roster = scene.monsters().subList(1, scene.monsters().size());
		final var nearby = roster.stream().filter(enemy -> !enemy.isAlikeDead() && enemy.calculateDistance3D(keg) <= PailakaPowderKeg.RANGE).toList();
		if (nearby.size() < 2 || nearby.size() >= roster.size())
		{ throw new AcademyActors.Unsupported("EXACT_PAILAKA_KEG_RANGE_SAMPLE"); }
		final String area = AcademyKnowledge.areaContext(context, scene.left().size(), scene.monsters().size());
		final var estimate = knowledge == null || !knowledge.products() ? null : knowledge.components(area).stream()
			.filter(row -> row.feature().equals(area + "!" + HP) && row.change() < 0).findFirst().orElse(null);
		final double forecast = estimate == null ? nearby.size() * (PailakaPowderKeg.MIN_DAMAGE + PailakaPowderKeg.MAX_DAMAGE) / 2d
			: Math.clamp(-estimate.change(), nearby.size() * PailakaPowderKeg.MIN_DAMAGE, nearby.size() * PailakaPowderKeg.MAX_DAMAGE);
		final var nearest = nearby.getFirst();
		final double direct = PhantomTacticalDecision.npcNormalDamage(actor, nearest, actor.getPAtk(nearest), Math.max(1, nearest.getPDef(actor)));
		if (forecast <= direct) { throw new AcademyActors.Unsupported("EXACT_PAILAKA_KEG_NO_PACK_ADVANTAGE"); }
		final var opening = new AcademyCampaign.Opening(context, AcademyNativeEpisode.initialDigest(scene.left(), scene.monsters(), recipe.setup()),
			rank.getId(), -1, false, estimate != null);
		scene.monsters().forEach(monster -> monster.disableCoreAI(true));
		final var contact = AcademyRaidReinforcement068.hitThatDamages(actor, keg, Math.min(deadline, start + TimeUnit.SECONDS.toNanos(5)), cancelled);
		if (contact == null || keg.isDead()) { throw new AcademyActors.Unsupported("EXACT_PAILAKA_KEG_STRIKE"); }
		final var previous = roster.stream().map(enemy -> enemy.getCurrentHp()).toList();
		final long[] disposal = { 0 };
		PlayerNativeWork.run(keg, scene.left(), "ACADEMY_PAILAKA_KEG_BLAST", () ->
		{
			if (!PailakaPowderKeg.onAttack(keg, actor, contact.hp(),
				() -> disposal[0] = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(PailakaPowderKeg.DISPOSAL_MILLIS)))
			{ throw new IllegalStateException("ACADEMY_PAILAKA_KEG_NO_TRIGGER"); }
		});
		if (disposal[0] <= 0 || disposal[0] >= deadline)
		{ throw new AcademyActors.Unsupported("EXACT_PAILAKA_KEG_DISPOSAL_WINDOW"); }
		final var metrics = AcademyNpcScenario068.identity(keg, actor, keg);
		final var atoms = new ArrayList<AcademyEffectTrace.Atom>();
		final var recipients = new HashMap<Integer, AcademyCampaign.Recipient>();
		double inside = 0, outside = 0;
		int threat = 0;
		for (int index = 0; index < roster.size(); index++)
		{
			final var enemy = roster.get(index);
			final double hp = enemy.getCurrentHp(), delta = previous.get(index) - hp;
			if (!nearby.contains(enemy))
			{
				outside += Math.max(0, delta);
				continue;
			}
			if (delta <= 0) { continue; }
			inside += delta;
			if (enemy.getMostHated() == keg) { threat++; }
			recipients.put(enemy.getObjectId(), AcademyCampaign.Recipient.SECONDARY_ENEMY);
			atoms.add(new AcademyEffectTrace.Atom(actor.getObjectId(), actor.getNativeWorkOwner().epoch(), keg.getObjectId(),
				enemy.getObjectId(), keg.getInstanceId(), rank.getId(), rank.getLevel(), -1, "INTRINSIC", "PailakaPowderKeg",
				"INSTANT", "HP", previous.get(index), hp));
		}
		while (System.nanoTime() < disposal[0]) { AcademyNpcScenario068.pause(cancelled); }
		PlayerNativeWork.run(keg, scene.left(), "ACADEMY_PAILAKA_KEG_DISPOSAL", keg::deleteMe);
		if (keg.isSpawned() || atoms.isEmpty()) { throw new AcademyActors.Unsupported("EXACT_PAILAKA_KEG_DISPOSAL"); }
		metrics.put("nativePailakaKegContact", contact.hp());
		metrics.put("nativePailakaKegInsideHp", inside);
		metrics.put("nativePailakaKegOutsideHp", outside);
		metrics.put("nativePailakaKegForecast", forecast);
		metrics.put("nativePailakaKegThreat", (double) threat);
		metrics.put("nativePailakaKegRecipients", (double) recipients.size());
		if (estimate != null) { metrics.put(AcademyAdaptivePlanner.consultedComponent(estimate.feature(), estimate.change()), 1d); }
		return new AcademyCampaign.Result("MEASURED", List.of(), actor.isAlikeDead() ? 0 : 1,
			(int) roster.stream().filter(enemy -> !enemy.isAlikeDead()).count(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start),
			metrics, opening, atoms, recipients);
	}
}
