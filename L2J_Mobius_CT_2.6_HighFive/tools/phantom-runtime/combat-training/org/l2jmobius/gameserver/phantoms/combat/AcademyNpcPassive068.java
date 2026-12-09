package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.AcademyImpact;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.item.holders.Elementals;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.model.stats.Stat;
import org.l2jmobius.gameserver.model.stats.TraitType;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** Isolates one already installed NPC rank with the normal effect lifecycle. */
final class AcademyNpcPassive068
{
	private static final Set<Stat> OBSERVED = EnumSet.of(Stat.POWER_ATTACK, Stat.MAGIC_ATTACK, Stat.POWER_DEFENCE, Stat.MAGIC_DEFENCE,
		Stat.POWER_ATTACK_SPEED, Stat.MAGIC_ATTACK_SPEED, Stat.MAX_HP, Stat.MAX_MP, Stat.REGENERATE_HP_RATE, Stat.REGENERATE_MP_RATE,
		Stat.EVASION_RATE, Stat.ACCURACY_COMBAT, Stat.CRITICAL_RATE, Stat.MCRITICAL_RATE, Stat.MOVE_SPEED,
		Stat.CRITICAL_DAMAGE, Stat.DEBUFF_IMMUNITY, Stat.MAGIC_SUCCESS_RES, Stat.HEAL_EFFECT, Stat.SHIELD_RATE,
		Stat.FIRE_RES, Stat.WATER_RES, Stat.WIND_RES, Stat.EARTH_RES, Stat.HOLY_RES, Stat.DARK_RES,
		Stat.FIRE_POWER, Stat.WATER_POWER, Stat.WIND_POWER, Stat.EARTH_POWER, Stat.HOLY_POWER, Stat.DARK_POWER);

	private AcademyNpcPassive068() { }

	static Set<TraitType> traits(Skill rank)
	{
		final var traits = EnumSet.noneOf(TraitType.class);
		for (var effect : rank.getEffects(EffectScope.PASSIVE)) { traits.addAll(effect.defenceTraits()); }
		return traits;
	}

	static boolean supported(Skill rank)
	{
		if (!rank.isPassive() || rank.isGMSkill() || rank.isPvPOnly() || !rank.hasEffects(EffectScope.PASSIVE)
			|| rank.getEffects(EffectScope.PASSIVE).stream()
			.anyMatch(effect -> !Set.of("Buff", "DefenceTrait").contains(effect.getName()))) { return false; }
		return !traits(rank).isEmpty() || stats(rank).stream().anyMatch(OBSERVED::contains);
	}

	private static Set<Stat> stats(Skill rank)
	{
		final var stats = EnumSet.noneOf(Stat.class);
		rank.getStatFunctionTemplates().forEach(func -> stats.add(func.getStat()));
		for (var effect : rank.getEffects(EffectScope.PASSIVE))
		{
			if (effect.getFuncTemplates() != null) { effect.getFuncTemplates().forEach(func -> stats.add(func.getStat())); }
		}
		return stats;
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Monster npc, Player observer,
		Skill rank, BooleanSupplier cancelled) throws InterruptedException
	{
		final String key = AcademyTactics.opponentComponentKey(observer, npc, npc, rank);
		if (key.isEmpty() || !scene.contains(npc) || !scene.contains(observer) || observer.isAlikeDead()
			|| npc.getEffectList().getPassives().stream().noneMatch(info -> info.getSkill() == rank && info.isInUse()))
		{ throw new AcademyActors.Unsupported("EXACT_NPC_PASSIVE_CONTEXT"); }
		final var opening = new AcademyCampaign.Opening(key, AcademyNativeEpisode.initialDigest(scene.left(), scene.monsters(), recipe.setup()),
			rank.getId(), -1, false, false);
		final var observedStats = stats(rank);
		observedStats.retainAll(OBSERVED);
		final var traits = traits(rank);
		final var atoms = new ArrayList<AcademyEffectTrace.Atom>();
		final var metrics = AcademyNpcScenario068.identity(npc, observer, npc);
		final long start = System.nanoTime(), deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		PlayerNativeWork.run(npc, List.of(observer), "ACADEMY_NPC_PASSIVE_PAIR", () ->
		{
			if (npc.removeSkill(rank, true) != rank) { throw new IllegalStateException("ACADEMY_NPC_PASSIVE_REMOVE"); }
			final Map<String, Double> before;
			try { before = snapshot(npc, observer, observedStats, traits); }
			finally { npc.addSkill(rank); }
			if (npc.getKnownSkill(rank.getId()) != rank || npc.getEffectList().getPassives().stream().noneMatch(info ->
				info.getSkill() == rank && info.isInUse())) { throw new IllegalStateException("ACADEMY_NPC_PASSIVE_RESTORE"); }
			snapshot(npc, observer, observedStats, traits).forEach((name, value) ->
			{
				final var bindings = AcademyMechanics.bindings(rank).stream().filter(binding -> binding.statDependencies().contains(name)
					|| name.startsWith("TRAIT_") && binding.handler().equals("DefenceTrait")).toList();
				final var binding = bindings.size() == 1 ? bindings.getFirst() : null;
				atoms.add(new AcademyEffectTrace.Atom(observer.getObjectId(), observer.getNativeWorkOwner().epoch(), npc.getObjectId(), npc.getObjectId(),
					npc.getInstanceId(), rank.getId(), rank.getLevel(), binding == null ? -1 : binding.ordinal(),
					binding == null || binding.scope() == null ? "INTRINSIC" : binding.scope().name(),
					binding == null ? "NpcPassive" : binding.handler(), "PAIRED", name, before.get(name), value));
			});
		});
		if (atoms.isEmpty()) { throw new AcademyActors.Unsupported("EXACT_NPC_PASSIVE_NO_STAT"); }
		strike(observer, npc, deadline, cancelled, metrics);
		return new AcademyCampaign.Result("MEASURED", List.of(), (int) scene.left().stream().filter(actor -> !actor.isDead()).count(),
			(int) scene.monsters().stream().filter(actor -> !actor.isDead()).count(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start),
			metrics, opening, atoms, Map.of());
	}

	private static Map<String, Double> snapshot(Monster npc, Player observer, Set<Stat> stats, Set<TraitType> traits)
	{
		final var values = new TreeMap<String, Double>();
		for (var stat : stats) { values.put(stat.name(), nativeStat(npc, observer, stat)); }
		for (var trait : traits)
		{
			values.put("TRAIT_" + trait.name(), (double) npc.getStat().getDefenceTrait(trait));
			values.put("TRAIT_IMMUNE_" + trait.name(), npc.getStat().getTraitsInvul()[trait.ordinal()] > 0 ? 1d : 0d);
		}
		values.put("PROBE_NORMAL_DAMAGE", PhantomTacticalDecision.npcNormalDamage(observer, npc, observer.getPAtk(npc), Math.max(1, npc.getPDef(observer))));
		return values;
	}

	private static double nativeStat(Monster npc, Player observer, Stat stat)
	{
		return switch (stat)
		{
			case POWER_ATTACK -> npc.getPAtk(observer);
			case MAGIC_ATTACK -> npc.getMAtk(observer, null);
			case POWER_DEFENCE -> npc.getPDef(observer);
			case MAGIC_DEFENCE -> npc.getMDef(observer, null);
			case POWER_ATTACK_SPEED -> npc.getPAtkSpd();
			case MAGIC_ATTACK_SPEED -> npc.getMAtkSpd();
			case MAX_HP -> npc.getMaxHp();
			case MAX_MP -> npc.getMaxMp();
			case REGENERATE_HP_RATE -> Formulas.calcHpRegen(npc, false);
			case REGENERATE_MP_RATE -> Formulas.calcMpRegen(npc, false);
			case EVASION_RATE -> npc.getEvasionRate(observer);
			case ACCURACY_COMBAT -> npc.getAccuracy();
			case CRITICAL_RATE -> npc.getCriticalHit(observer, null);
			case MCRITICAL_RATE -> npc.getMCriticalHit(observer, null);
			case MOVE_SPEED -> npc.getRunSpeed();
			case CRITICAL_DAMAGE -> npc.calcStat(stat, 1, observer, null);
			case DEBUFF_IMMUNITY, SHIELD_RATE -> npc.calcStat(stat, 0, observer, null);
			case MAGIC_SUCCESS_RES, HEAL_EFFECT -> npc.calcStat(stat, 1, null, null);
			case FIRE_RES, WATER_RES, WIND_RES, EARTH_RES, HOLY_RES, DARK_RES -> npc.getDefenseElementValue(element(stat));
			case FIRE_POWER, WATER_POWER, WIND_POWER, EARTH_POWER, HOLY_POWER, DARK_POWER -> npc.getAttackElementValue(element(stat));
			default -> throw new IllegalArgumentException("ACADEMY_NPC_PASSIVE_STAT");
		};
	}

	private static byte element(Stat stat)
	{
		return switch (stat)
		{
			case FIRE_RES, FIRE_POWER -> Elementals.FIRE;
			case WATER_RES, WATER_POWER -> Elementals.WATER;
			case WIND_RES, WIND_POWER -> Elementals.WIND;
			case EARTH_RES, EARTH_POWER -> Elementals.EARTH;
			case HOLY_RES, HOLY_POWER -> Elementals.HOLY;
			case DARK_RES, DARK_POWER -> Elementals.DARK;
			default -> throw new IllegalArgumentException("ACADEMY_NPC_PASSIVE_ELEMENT");
		};
	}

	private static void strike(Player actor, Monster npc, long deadline, BooleanSupplier cancelled, Map<String, Double> metrics)
		throws InterruptedException
	{
		final double reach = actor.getPhysicalAttackRange() + actor.getCollisionRadius() + npc.getCollisionRadius();
		if (actor.calculateDistance3D(npc) > reach || !npc.isAutoAttackable(actor)) { return; }
		try (var attack = AcademyImpact.open(actor.getNativeWorkOwner(), actor, npc, null))
		{
			PlayerNativeWork.run(actor, List.of(npc), "ACADEMY_NPC_PASSIVE_STRIKE", () ->
			{
				actor.setTarget(npc);
				actor.doAttack(npc);
			});
			while (attack.settlement() == null && actor.isAttackingNow() && System.nanoTime() < deadline)
			{
				if (cancelled.getAsBoolean()) { throw new InterruptedException("Academy NPC passive strike cancelled"); }
				Thread.sleep(20);
			}
			final var receipt = attack.settlement();
			if (receipt != null)
			{
				metrics.put("nativeNpcPassiveStrikeObserved", 1d);
				metrics.put("nativeNpcPassiveStrikeHp", receipt.hp());
			}
		}
	}
}
