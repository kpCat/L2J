package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.model.Location;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.AcademyImpact;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.instance.Chest;
import org.l2jmobius.gameserver.model.actor.templates.NpcTemplate;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.AcademyEquipment066;

/** The stock cast on a live field chest, including resource refusal and retaliation. */
public final class AcademyChestUnlock068
{
	public static final String ENCOUNTER = "treasure-chest";
	static final int KEY = 1661;
	// Enabled field spawns, with levels spanning both native unlock thresholds.
	private static final List<Integer> FIELD_CHESTS = List.of(18265, 18266, 18267, 18268, 18269, 18270,
		18272, 18273, 18274, 18275, 18276, 18277, 18278, 18279, 18280, 18281, 18282, 18283, 18284, 18285, 18286);
	private static final String RETALIATION = "CHEST_RETALIATION_HP";

	private AcademyChestUnlock068() { }

	public static boolean isEncounter(String encounter) { return ENCOUNTER.equals(encounter); }
	static boolean supports(int id, int rank) { return rank > 0 && (id == 27 && rank <= 14 || id == 3155 && rank <= 10); }
	public static boolean supports(Skill skill)
	{
		return skill != null && supports(skill.getId(), skill.getLevel()) && skill.getTargetType() == TargetType.UNLOCKABLE
			&& skill.getItemConsumeId() == KEY && skill.getItemConsumeCount() > 0
			&& AcademyMechanics.bindings(skill).stream().anyMatch(binding -> binding.handler().equals("OpenChest"));
	}

	static List<NpcTemplate> fieldChests()
	{
		return FIELD_CHESTS.stream().map(NpcData.getInstance()::getTemplate)
			.filter(npc -> npc != null && npc.isType("Chest")).toList();
	}

	public static boolean roster(List<AcademyScenarioSpec.Npc> npcs)
	{
		if (npcs.size() != 1) { return false; }
		final var npc = npcs.getFirst();
		return npc.hpPermille() == 1000 && FIELD_CHESTS.contains(npc.id()) && fieldChests().stream()
			.anyMatch(template -> template.getId() == npc.id() && template.getLevel() == npc.level());
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill rank,
		AcademyKnowledge knowledge, BooleanSupplier cancelled) throws InterruptedException
	{
		final Player actor = scene.left().getFirst();
		if (scene.instanceId() <= 0 || !AcademyEffectTrace.privateOwner(actor) || !supports(rank)
			|| !(scene.monsters().getFirst() instanceof Chest chest) || actor.getKnownSkill(rank.getId()) != rank)
		{ throw new AcademyActors.Unsupported("EXACT_CHEST_UNLOCK"); }
		final var grant = AcademyEquipment066.optionGrant(recipe.setup().left().getFirst().gear(), rank);
		if (rank.getId() == 3155)
		{
			if (grant == null || grant.item(actor) == null) { throw new AcademyActors.Unsupported("EXACT_CHEST_EQUIPMENT"); }
			AcademyEquipment066.awaitItemSkill(actor, grant.item(actor), rank, cancelled);
		}
		final String context = AcademyTactics.componentKey(actor, chest, rank);
		if (context.isEmpty()) { throw new AcademyActors.Unsupported("EXACT_CHEST_CONTEXT"); }
		final boolean opens = Chest.canOpenAtLevels(actor.getLevel(), chest.getLevel());
		final long keys = actor.getInventory().getInventoryItemCount(KEY, -1);
		final boolean funded = keys >= rank.getItemConsumeCount();
		final var metrics = AcademyNpcScenario068.identity(actor, actor, chest);
		metrics.put("nativeChestKeys", (double) keys);
		metrics.put("nativeChestOption", grant == null ? 0d : (double) grant.optionId());
		metrics.put("nativeChestLevelAllows", opens ? 1d : 0d);
		final var forecast = !funded || opens || knowledge == null ? null : knowledge.components(context).stream()
			.filter(row -> row.feature().endsWith(":" + RETALIATION + ":OWNER") && row.change() < 0).findFirst().orElse(null);
		final var opening = new AcademyCampaign.Opening(context, AcademyNativeEpisode.initialDigest(scene.left(), scene.monsters(), recipe.setup()),
			rank.getId(), -1, false, forecast != null);
		final long start = System.nanoTime();
		final long deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		final long baseWindow = TimeUnit.SECONDS.toNanos(3);
		final double survivable = actor.getCurrentHp() + actor.getCurrentCp();
		metrics.put("nativeChestSurvivableHp", survivable);
		final boolean lethal = forecast != null && -forecast.change() >= survivable;
		if (forecast != null) { metrics.put(AcademyAdaptivePlanner.consultedComponent(forecast.feature(), forecast.change()), 1d); }
		final int ordinal = AcademyMechanics.bindings(rank).stream().filter(binding -> binding.handler().equals("OpenChest"))
			.findFirst().orElseThrow().ordinal();
		final var atoms = new ArrayList<AcademyEffectTrace.Atom>();
		if (lethal)
		{
			retreat(actor, chest, deadline, cancelled, metrics);
			metrics.put("nativeChestKeysAfter", (double) actor.getInventory().getInventoryItemCount(KEY, -1));
			metrics.put("nativeChestOpened", chest.isDead() ? 1d : 0d);
			metrics.put("nativeChestHate", (double) chest.getHating(actor));
			metrics.put("nativeChestRetaliation", 0d);
			metrics.put("nativeChestDeclinedLethalCast", 1d);
			atoms.add(atom(actor, actor, rank, ordinal, "ADMISSION", "CHEST_LETHAL_CAST_DECLINED", 0, 1));
			return new AcademyCampaign.Result("MEASURED", List.of(), (int) scene.left().stream().filter(player -> !player.isAlikeDead()).count(),
				chest.isAlikeDead() ? 0 : 1, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), metrics, opening, atoms, Map.of());
		}
		final boolean[] issued = { false };
		final double initialHp = chest.getCurrentHp();
		AcademyImpact.Settlement retaliation = null;
		try (var trace = AcademyEffectTrace.open(actor.getNativeWorkOwner(), actor, chest, rank,
			Set.of(actor, chest), AcademyActions::arenaPath);
			var pressure = AcademyImpact.openOpponentBasic(actor.getNativeWorkOwner(), chest))
		{
			PlayerNativeWork.run(actor, List.of(chest), "ACADEMY_CHEST_UNLOCK", () ->
			{
				actor.setTarget(chest);
				issued[0] = actor.useMagic(rank, false, false);
			});
			final long castDeadline = funded ? deadline : Math.min(deadline, start + baseWindow);
			while (issued[0] && !trace.primaryCastFinished() && System.nanoTime() < castDeadline)
			{ AcademyNpcScenario068.pause(cancelled); }
			final long after = actor.getInventory().getInventoryItemCount(KEY, -1);
			metrics.put("nativeChestKeysAfter", (double) after);
			if (!funded && (trace.primaryCastFinished() || after != keys || chest.isDead() || chest.getHating(actor) > 0)
				|| funded && (!trace.primaryCastFinished() || keys - after != rank.getItemConsumeCount()
					|| opens != chest.isDead() || !opens && chest.getHating(actor) <= 0))
			{ throw new AcademyActors.Unsupported("EXACT_CHEST_RECEIPT"); }
			atoms.addAll(trace.atoms());
			if (!funded)
			{
				atoms.add(atom(actor, actor, rank, ordinal, "ADMISSION", "CHEST_KEYS_MISSING", 0, 1));
			}
			else
			{
				if (opens) { atoms.add(atom(actor, chest, rank, ordinal, "INSTANT", "CHEST_OPEN_HP", initialHp, chest.getCurrentHp())); }
				else
				{
					atoms.add(atom(actor, chest, rank, ordinal, "INSTANT", "CHEST_HATE", 0, chest.getHating(actor)));
					final long until = Math.min(deadline, System.nanoTime() + baseWindow);
					while (pressure.settlement() == null && !actor.isAlikeDead() && System.nanoTime() < until)
					{ AcademyNpcScenario068.pause(cancelled); }
					retaliation = pressure.settlement();
				}
			}
		}
		if (retaliation != null && retaliation.hp() + retaliation.cp() > 0)
		{ atoms.add(atom(actor, actor, rank, ordinal, "INSTANT", RETALIATION, retaliation.hp() + retaliation.cp(), 0)); }
		metrics.put("nativeChestOpened", chest.isDead() ? 1d : 0d);
		metrics.put("nativeChestHate", (double) chest.getHating(actor));
		metrics.put("nativeChestRetaliation", retaliation == null ? 0d : retaliation.hp() + retaliation.cp());
		return new AcademyCampaign.Result("MEASURED", List.of(), (int) scene.left().stream().filter(player -> !player.isAlikeDead()).count(),
			chest.isAlikeDead() ? 0 : 1, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), metrics, opening, atoms, Map.of());
	}

	private static void retreat(Player actor, Chest chest, long deadline, BooleanSupplier cancelled, Map<String, Double> metrics)
		throws InterruptedException
	{
		final double distance = actor.calculateDistance2D(chest);
		if (!(distance > 0)) { return; }
		final double reach = chest.getPhysicalAttackRange() + chest.getCollisionRadius() + actor.getCollisionRadius();
		final double scale = (reach + 64) / distance;
		final var destination = new Location(chest.getX() + (int) Math.round((actor.getX() - chest.getX()) * scale),
			chest.getY() + (int) Math.round((actor.getY() - chest.getY()) * scale), actor.getZ());
		if (!AcademyActions.arenaPath(actor, destination)) { return; }
		PlayerNativeWork.run(actor, List.of(chest), "ACADEMY_CHEST_RETREAT", () ->
		{
			actor.setRunning();
			actor.getAI().setIntention(Intention.MOVE_TO, destination);
		});
		while (!actor.isAlikeDead() && actor.calculateDistance2D(chest) <= reach && System.nanoTime() < deadline)
		{ AcademyNpcScenario068.pause(cancelled); }
		metrics.put("nativeChestRetreated", actor.calculateDistance2D(chest) > reach ? 1d : 0d);
	}

	private static AcademyEffectTrace.Atom atom(Player actor, org.l2jmobius.gameserver.model.actor.Creature recipient,
		Skill rank, int ordinal, String phase, String operation, double before, double after)
	{
		return new AcademyEffectTrace.Atom(actor.getObjectId(), actor.getNativeWorkOwner().epoch(), actor.getObjectId(), recipient.getObjectId(),
			actor.getInstanceId(), rank.getId(), rank.getLevel(), ordinal, "GENERAL", "OpenChest", phase, operation, before, after);
	}
}
