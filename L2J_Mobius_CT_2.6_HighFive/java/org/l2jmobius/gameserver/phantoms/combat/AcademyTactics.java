/* Copyright (c) 2013 L2jMobius */
package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalCombat.Action;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalCombat.Effect;

/** An optional immutable projection input. The stock planner retains action admission and dispatch. */
public final class AcademyTactics
{
	private static final System.Logger LOGGER = System.getLogger(AcademyTactics.class.getName());
	private static volatile AcademyKnowledge live;

	static void start(Path datapack)
	{
		start(datapack, datapack.toAbsolutePath().normalize().resolveSibling("learned").resolve("combat-academy"));
	}

	static void start(Path datapack, Path stage)
	{
		live = null;
		if (!Boolean.getBoolean("phantom.academy.consume")) { return; }
		try
		{
			final var generation = System.getProperty("phantom.academy.generation", "");
			if (!generation.matches("[0-9a-f]{64}\\.academy")) { throw new IOException("Invalid Academy generation name"); }
			live = AcademyKnowledge.load(stage.resolve(generation), AcademyKnowledge.stockPin(datapack));
		}
		catch (IOException | RuntimeException refused)
		{
			LOGGER.log(System.Logger.Level.WARNING, "Academy generation refused. Stock tactics active.", refused);
		}
	}

	static void stop() { live = null; }
	static AcademyKnowledge live() { return live; }
	public static boolean loaded(AcademyKnowledge model) { return model != null && model == live; }

	public static int formId(Player actor)
	{
		final var form = actor.getTransformation();
		return form == null ? 0 : form.getId();
	}

	/** Mirrors the native skill request's rank lookup and transformed skill-bar restriction. */
	public static Skill trainingSkill(Player actor, int id)
	{
		final var form = actor.getTransformation();
		final Skill known = actor.getKnownSkill(id);
		if (form == null) { return known; }
		final Skill granted = actor.getTransformSkill(id);
		if (granted == null && !form.canUseWeaponStats()) { return null; }
		return known != null ? known : granted;
	}

	public static List<Skill> trainingSkills(Player actor)
	{
		final var form = actor.getTransformation();
		if (form == null) { return List.copyOf(actor.getAllSkills()); }
		final var available = new java.util.TreeMap<Integer, Skill>();
		final java.util.function.IntConsumer include = id ->
		{
			final Skill skill = trainingSkill(actor, id);
			if (skill != null) { available.put(id, skill); }
		};
		actor.getAllSkills().forEach(skill -> include.accept(skill.getId()));
		final var template = form.getTemplate(actor);
		if (template != null)
		{
			template.getSkills().forEach(holder -> include.accept(holder.getSkillId()));
			template.getAdditionalSkills().forEach(holder -> include.accept(holder.getSkillId()));
		}
		return List.copyOf(available.values());
	}

	static double projectedHealing(Player actor, Creature patient, Skill skill, boolean pvp, double offeredHp, AcademyKnowledge knowledge)
	{
		return knowledge == null ? offeredHp : offeredHp * knowledge.factor("HEAL", context(actor, patient, pvp, skill));
	}

	public record Projection(String mechanic, String context, double opportunity, double factor, boolean consulted) { }

	static Map<Integer, Projection> project(Player actor, Creature target, boolean pvp, List<Action> actions, AcademyKnowledge knowledge)
	{
		final Map<Integer, Projection> result = new HashMap<>();
		for (int i = 0; i < actions.size(); i++)
		{
			final Action action = actions.get(i);
			if (action.id() < 0 || !action.ready() || !action.projectable() || action.effects().size() != 1) { continue; }
			final Effect effect = action.effects().getFirst();
			final String mechanic = switch (effect.kind())
			{
				case PHYSICAL -> action.id() == 0 ? "BASIC" : "P_DAMAGE";
				case MAGIC -> "M_DAMAGE";
				default -> null;
			};
			if (mechanic == null || effect.amount() <= 0) { continue; }
			final Skill skill = action.id() == 0 ? null : trainingSkill(actor, action.id());
			if (action.id() > 0 && skill == null) { continue; }
			final String context = context(actor, target, pvp, skill);
			final double factor = knowledge == null ? 1 : knowledge.factor(mechanic, context);
			// Receipts calibrate the amount conditional on a landed impact. The stock planner retains hit probability.
			result.put(action.id(), new Projection(mechanic, context, effect.amount(), factor, knowledge != null && knowledge.contains(mechanic, context)));
			if (factor == 1) { continue; }
			final var effects = List.of(new Effect(effect.kind(), effect.amount() * factor, effect.seconds(), effect.likelihood(), effect.resourceLimit()));
			actions.set(i, new Action(action.id(), action.reuseGroup(), action.ready(), action.projectable(), action.seconds(), action.reuse(),
				action.mp(), action.hp(), action.itemPrice(), action.charges(), action.souls(), action.redundant(), effects,
				action.availableAfter(), action.maximumRange(), action.walkDestinationRange()));
		}
		return result;
	}

	public static String context(Player actor, Creature target, boolean pvp, Skill skill)
	{
		final var template = actor.getActiveWeaponItem();
		final String weapon = template == null ? "UNARMED" : template.getItemType().name() + ":" + template.getCrystalType().name();
		final String capability = skill == null ? "W:" + weapon
			: "S:" + skill.getId() + ":" + skill.getLevel() + ":" + (template == null ? "UNARMED" : template.getCrystalType().name())
				+ ":" + Math.getExponent(Math.max(1, skill.isMagic() ? actor.getMAtk(actor, null) : actor.getPAtk(target)));
		final int shots = PlayerNativeEvidence.directShotFlags(actor.getActiveWeaponInstance());
		final String automatic = actor.getAutoSoulShot().stream().sorted().limit(4).map(String::valueOf)
			.collect(java.util.stream.Collectors.joining("_"));
		final int form = formId(actor);
		return (pvp ? "PVP" : "PVE") + (actor.isInParty() ? "/TEAM/" : "/SOLO/")
			+ (actor.calculateDistance3D(target) <= 160 ? "NEAR/" : "FAR/") + capability + ":" + shots + ":A" + automatic
			+ (form == 0 ? "" : ":T" + form);
	}

	private AcademyTactics() { }
}
