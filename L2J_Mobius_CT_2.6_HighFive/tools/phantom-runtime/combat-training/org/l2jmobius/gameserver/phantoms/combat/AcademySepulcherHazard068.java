package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.managers.ZoneManager;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace.Atom;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.effects.EffectType;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.model.stats.Stat;
import org.l2jmobius.gameserver.model.zone.type.EffectZone;
import org.l2jmobius.gameserver.model.zone.type.FourSepulcherHazards;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.util.LocationUtil;

/** Starts at legal wave four and resolves its selected hazard through native combat. */
final class AcademySepulcherHazard068
{
	static final int SECONDS = 18;
	static final int PAIRED_SECONDS = 24;
	static final String HEALING_RESPONSE = "SEPULCHER_HEALING_RESPONSE";
	static final int ASTROLOGER = 18185;
	static final int KNIGHT = 18187;
	private static final int CONQUEROR_X = 188400, CONQUEROR_Y = -85550, CONQUEROR_Z = -7219;

	private AcademySepulcherHazard068() { }

	static FourSepulcherHazards source(AcademyScenarioSpec setup)
	{
		if (setup == null || setup.left().size() < FourSepulcherHazards.MIN_PARTY || !setup.encounter().equals("ordinary")
			|| setup.npcCast() == null || setup.npcs().isEmpty()) { return null; }
		final var npcs = setup.npcs();
		final var hazard = FourSepulcherHazards.forCharm(npcs.getFirst().id());
		if (hazard == null || !new AcademyScenarioSpec.NpcCast(0, 0, hazard.skill(), hazard.rank()).equals(setup.npcCast())
			&& (hazard != FourSepulcherHazards.HEALING || !healingResponse(setup))
			|| npcs.size() != 1 && !paired(setup) && (npcs.size() != 3 || npcs.get(1).id() != ASTROLOGER || npcs.get(2).id() != KNIGHT))
		{ return null; }
		return hazard;
	}

	private static boolean healingResponse(AcademyScenarioSpec setup)
	{
		final var hazard = FourSepulcherHazards.HEALING;
		return new AcademyScenarioSpec.NpcCast(0, -1, hazard.skill(), hazard.rank()).equals(setup.npcCast());
	}

	private static boolean paired(AcademyScenarioSpec setup)
	{
		final var npcs = setup.npcs();
		return npcs.size() == 3 && npcs.getFirst().id() == FourSepulcherHazards.POISON.charm()
			&& npcs.get(1).id() == FourSepulcherHazards.HEALING.charm() && npcs.get(2).id() == KNIGHT;
	}

	static boolean suppliesPair()
	{
		final var poison = stock(FourSepulcherHazards.POISON, "conquerors");
		final var healing = stock(FourSepulcherHazards.HEALING, "conquerors");
		return poison != null && healing != null && poison.isInsideZone(CONQUEROR_X, CONQUEROR_Y, CONQUEROR_Z)
			&& healing.isInsideZone(CONQUEROR_X, CONQUEROR_Y, CONQUEROR_Z);
	}

	static String room(FourSepulcherHazards hazard, int parties, int opponents)
	{
		return FourSepulcherHazards.ROOMS.get((hazard.ordinal() + parties + opponents) % FourSepulcherHazards.ROOMS.size());
	}

	static EffectZone stock(FourSepulcherHazards hazard, String room)
	{
		final var zone = ZoneManager.getInstance().getZoneByName(hazard.zoneName(room), EffectZone.class);
		return hazard.supplies(zone) ? zone : null;
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill rank, FourSepulcherHazards hazard,
		AcademyKnowledge knowledge, BooleanSupplier cancelled) throws InterruptedException
	{
		if (paired(recipe.setup())) { return measurePair(scene, recipe, rank, knowledge, cancelled); }
		final var allies = scene.left();
		final var enemies = scene.monsters();
		final var owner = allies.getFirst();
		final var charm = enemies.getFirst();
		final var stock = stock(hazard, room(hazard, allies.size(), enemies.size()));
		final String context = AcademyTactics.charmZoneComponentKey(owner, charm, rank, stock);
		if (context.isEmpty() || !scene.contains(charm) || recipe.durationSeconds() < SECONDS)
		{ throw new AcademyActors.Unsupported("EXACT_SEPULCHER_HAZARD_SOURCE"); }
		final var intended = enemies.size() == 1 ? List.of(owner) : allies;
		final var zone = stock.academyCharmCopy(owner, charm, rank, AcademyZoneEfficacy068.footprint(intended));
		final var roster = new HashSet<Creature>(allies);
		roster.addAll(enemies);
		final var opening = new AcademyCampaign.Opening(context, AcademyNativeEpisode.initialDigest(allies, enemies, recipe.setup()),
			rank.getId(), -1, false, false);
		final var effect = hazard == FourSepulcherHazards.POISON ? AcademyFixedZone068.Effect.HP_TICK : AcademyFixedZone068.Effect.STAT;
		final long start = System.nanoTime(), deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		final long observationDeadline = start + TimeUnit.SECONDS.toNanos(7);
		final var metrics = AcademyNpcScenario068.identity(owner, owner, owner);
		final var healer = healingResponse(recipe.setup()) ? allies.get(1) : null;
		final var actions = new ArrayList<AcademyCampaign.Action>();
		final Skill healingRank;
		if (healer != null)
		{
			for (var ally : allies)
			{
				PlayerNativeWork.run(ally, "ACADEMY_SEPULCHER_WOUNDED", () -> ally.setCurrentHp(ally.getMaxHp() * .38));
			}
			healingRank = healingRank(healer, owner, knowledge);
			metrics.put("nativeSepulcherHealingBefore", (double) healingUtility(healer, owner, healingRank, knowledge));
		}
		else { healingRank = null; }
		try
		{
			final List<Atom> atoms;
			try (var trace = AcademyEffectTrace.open(owner.getNativeWorkOwner(), owner, owner, rank, roster, AcademyActions::arenaPath))
			{
				synchronized (zone)
				{
					for (var ally : allies)
					{ PlayerNativeWork.run(ally, "ACADEMY_SEPULCHER_ENTER", () -> zone.revalidateInZone(ally)); }
					if (allies.stream().anyMatch(ally -> zone.academyRecipient(ally, rank) != intended.contains(ally)))
					{ throw new AcademyActors.Unsupported("EXACT_SEPULCHER_HAZARD_RECIPIENTS"); }
					if (effect == AcademyFixedZone068.Effect.HP_TICK)
					{ AcademyFixedZone068.observeDamageForecast(metrics, owner, zone, rank, knowledge); }
				}
				while ((!AcademyFixedZone068.observed(trace, effect)
					|| healer != null && intended.stream().noneMatch(ally -> zone.hasActiveDamagePulse(ally, rank)))
					&& System.nanoTime() < observationDeadline)
				{ AcademyNpcScenario068.pause(cancelled); }
				if (!AcademyFixedZone068.observed(trace, effect))
				{ throw new AcademyActors.Unsupported("EXACT_SEPULCHER_HAZARD_NOT_OBSERVED"); }
				atoms = trace.atoms();
			}
			if (healer != null)
			{
				observeHealing(healer, owner, allies, zone, rank, healingRank, atoms, metrics, knowledge, deadline, cancelled);
				final var contact = AcademyRaidReinforcement068.hitThatDamages(owner, charm,
					Math.min(deadline, System.nanoTime() + TimeUnit.SECONDS.toNanos(4)), cancelled);
				metrics.put("nativeSepulcherHealingCharmContact", contact == null ? 0d : contact.hp());
				return new AcademyCampaign.Result("MEASURED", actions,
					(int) allies.stream().filter(ally -> !ally.isAlikeDead()).count(),
					(int) enemies.stream().filter(enemy -> !enemy.isAlikeDead()).count(),
					TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), metrics, opening, atoms, Map.of());
			}
			final var hit = AcademyRaidReinforcement068.hitThatDamages(owner, charm,
				Math.min(deadline, System.nanoTime() + TimeUnit.SECONDS.toNanos(4)), cancelled);
			if (!FourSepulcherHazards.stops(charm, stock))
			{
				AcademyRaidReinforcement068.respond(allies, List.of(charm), actions, Set.of(), start,
					deadline - TimeUnit.SECONDS.toNanos(4), knowledge, cancelled);
			}
			if (!FourSepulcherHazards.stops(charm, stock) || zone.academyRecipient(owner, rank) || zone.isEnabled())
			{ throw new AcademyActors.Unsupported("EXACT_SEPULCHER_CHARM_NOT_DESTROYED"); }
			metrics.put("nativeSepulcherWave", (double) FourSepulcherHazards.WAVE);
			metrics.put("nativeSepulcherZone", (double) stock.getId());
			metrics.put("nativeSepulcherExposed", (double) intended.size());
			metrics.put("nativeSepulcherCharmDamage", (hit == null ? 0 : hit.hp()) + actions.stream()
				.filter(action -> action.targetId() == charm.getObjectId()).mapToDouble(AcademyCampaign.Action::hp).sum());
			metrics.put("nativeSepulcherCharmDestroyed", (double) charm.getId());
			AcademyRaidReinforcement068.respond(allies, enemies.subList(1, enemies.size()), actions, Set.of(),
				start, deadline, knowledge, cancelled);
			return new AcademyCampaign.Result("MEASURED", actions, (int) allies.stream().filter(ally -> !ally.isAlikeDead()).count(),
				(int) enemies.stream().filter(enemy -> !enemy.isAlikeDead()).count(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start),
				metrics, opening, atoms, Map.of());
		}
		finally
		{
			synchronized (zone)
			{
				for (var ally : allies)
				{ PlayerNativeWork.run(ally, "ACADEMY_SEPULCHER_EXIT", () -> zone.removeCharacter(ally)); }
				if (healer != null) { zone.setEnabled(false); }
			}
		}
	}

	private static Skill healingRank(Player healer, Player patient, AcademyKnowledge knowledge)
	{
		return AcademyTactics.trainingSkills(healer).stream()
			.filter(skill -> skill.getTargetType() == TargetType.ONE && !skill.isStatic()
				&& skill.getItemConsumeCount() == 0 && !healer.isSkillDisabled(skill) && healer.checkDoCastConditions(skill)
				&& skill.checkCondition(healer, patient, false, false)
				&& skill.hasEffects(EffectScope.GENERAL) && skill.getEffects(EffectScope.GENERAL).stream()
					.filter(effect -> effect.isInstant() && effect.getEffectType() == EffectType.HEAL)
					.map(effect -> effect.getName()).toList().equals(List.of("Heal")))
			.max(java.util.Comparator.comparingInt(skill -> healingUtility(healer, patient, skill, knowledge)))
			.orElseThrow(() -> new AcademyActors.Unsupported("EXACT_SEPULCHER_HEAL_RANK"));
	}

	private static int healingUtility(Player healer, Player patient, Skill rank, AcademyKnowledge knowledge)
	{
		return PhantomSupportEffectAuthority.partyHealUtility(0, healer, patient, rank, false, knowledge).orElse(0);
	}

	private static void observeHealing(Player healer, Player owner, List<Player> allies, EffectZone zone, Skill rank, Skill healingRank, List<Atom> atoms,
		Map<String, Double> metrics, AcademyKnowledge knowledge, long deadline,
		BooleanSupplier cancelled) throws InterruptedException
	{
		final var affected = allies.stream().filter(ally -> zone.hasActiveDamagePulse(ally, rank)).findFirst().orElse(null);
		final var observed = affected == null ? owner : affected;
		final int utility = healingUtility(healer, observed, healingRank, knowledge);
		metrics.put("nativeSepulcherHealingPresence", zone.academyRecipient(observed, rank) ? 1d : 0d);
		metrics.put("nativeSepulcherHealingApplied", affected == null ? 0d : 1d);
		metrics.put("nativeSepulcherHealingResists", (double) atoms.stream()
			.filter(atom -> atom.phase().equals("TRIAL") && atom.operation().equals("RESIST") && atom.after() == 1).count());
		metrics.put("nativeSepulcherHealingPulses", (double) atoms.stream().filter(atom -> atom.operation().equals("ZONE_PULSE")).count());
		metrics.put("nativeSepulcherHealingUnderExposure", (double) utility);
		metrics.put("nativeSepulcherHealingRecipientScale", observed.calcStat(Stat.HEAL_EFFECT, 1));
		metrics.put("nativeSepulcherHealingRank", (double) healingRank.getId());
		final var recipient = allies.stream().filter(ally -> ally != healer && ally != affected && !zone.hasActiveDamagePulse(ally, rank))
			.filter(ally -> GeoEngine.getInstance().canSeeTarget(healer, ally)
				&& LocationUtil.checkIfInRange(healer.getMagicalAttackRange(healingRank), healer, ally, true)
				&& healingRank.checkCondition(healer, ally, false, false)
				&& healingUtility(healer, ally, healingRank, knowledge) > 0).findFirst().orElse(null);
		if (recipient == null) { return; }
		try (var trace = AcademyEffectTrace.open(healer.getNativeWorkOwner(), healer, recipient, healingRank,
			Set.of(healer, recipient), AcademyActions::arenaPath))
		{
			final boolean[] issued = { false };
			PlayerNativeWork.run(healer, List.of(recipient), "ACADEMY_SEPULCHER_ALTERNATE_HEAL", () ->
			{
				healer.setTarget(recipient);
				issued[0] = healer.useMagic(healingRank, false, false);
			});
			metrics.put("nativeSepulcherHealingAlternateStarted", issued[0] ? 1d : 0d);
			final long until = Math.min(deadline, System.nanoTime() + TimeUnit.SECONDS.toNanos(4));
			while (issued[0] && !trace.primaryCastFinished() && System.nanoTime() < until)
			{
				AcademyNpcScenario068.pause(cancelled);
			}
			metrics.put("nativeSepulcherHealingAlternateHp", trace.atoms().stream()
				.filter(atom -> atom.targetId() == recipient.getObjectId() && atom.operation().equals("HP") && atom.after() > atom.before())
				.mapToDouble(atom -> atom.after() - atom.before()).sum());
		}
	}

	private static AcademyCampaign.Result measurePair(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill poisonRank,
		AcademyKnowledge knowledge, BooleanSupplier cancelled) throws InterruptedException
	{
		final var allies = scene.left();
		final var enemies = scene.monsters();
		final var owner = allies.getFirst();
		final var poisonCharm = enemies.getFirst();
		final var healingCharm = enemies.get(1);
		final var poisonStock = stock(FourSepulcherHazards.POISON, "conquerors");
		final var healingStock = stock(FourSepulcherHazards.HEALING, "conquerors");
		final var healingRank = SkillData.getInstance().getExactSkill(FourSepulcherHazards.HEALING.skill(), FourSepulcherHazards.HEALING.rank());
		final String poisonContext = AcademyTactics.charmZoneComponentKey(owner, poisonCharm, poisonRank, poisonStock);
		if (!suppliesPair() || recipe.durationSeconds() < PAIRED_SECONDS || poisonContext.isEmpty()
			|| AcademyTactics.charmZoneComponentKey(owner, healingCharm, healingRank, healingStock).isEmpty())
		{ throw new AcademyActors.Unsupported("EXACT_SEPULCHER_PAIRED_SOURCES"); }
		final var footprint = AcademyZoneEfficacy068.footprint(allies);
		final var poison = poisonStock.academyCharmCopy(owner, poisonCharm, poisonRank, footprint);
		final var healing = healingStock.academyCharmCopy(owner, healingCharm, healingRank, footprint);
		final var roster = new HashSet<Creature>(allies);
		roster.addAll(enemies);
		final var metrics = AcademyNpcScenario068.identity(owner, owner, owner);
		final var actions = new ArrayList<AcademyCampaign.Action>();
		final long start = System.nanoTime(), deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		final var opening = new AcademyCampaign.Opening(poisonContext, AcademyNativeEpisode.initialDigest(allies, enemies, recipe.setup()),
			poisonRank.getId(), -1, false, false);
		try
		{
			final List<Atom> atoms;
			try (var trace = AcademyEffectTrace.open(owner.getNativeWorkOwner(), owner, owner, poisonRank, roster, AcademyActions::arenaPath))
			{
				synchronized (poison)
				{
					enterPairZone(poison, poisonRank, allies);
					AcademyFixedZone068.observeDamageForecast(metrics, owner, poison, poisonRank, knowledge);
				}
				final long until = start + TimeUnit.SECONDS.toNanos(7);
				while (!AcademyFixedZone068.observed(trace, AcademyFixedZone068.Effect.HP_TICK) && System.nanoTime() < until)
				{ AcademyNpcScenario068.pause(cancelled); }
				if (!AcademyFixedZone068.observed(trace, AcademyFixedZone068.Effect.HP_TICK))
				{ throw new AcademyActors.Unsupported("EXACT_SEPULCHER_PAIRED_POISON_TRIAL"); }
				atoms = trace.atoms();
			}
			try (var trace = AcademyEffectTrace.open(owner.getNativeWorkOwner(), owner, owner, healingRank, roster, AcademyActions::arenaPath))
			{
				// Both charms are enabled from wave entry. Register healing under its trace so the native
				// zero-delay first pulse is observed while the party is still inside the poison zone.
				synchronized (healing)
				{
					enterPairZone(healing, healingRank, allies);
					PhantomTacticalDecision.supportZoneDangerMillis(owner, List.of(), List.of(poison, healing), knowledge,
						System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(100))
						.ifPresent(value -> metrics.put("nativeSepulcherPairDangerMs", (double) value));
				}
				final long until = Math.min(deadline, System.nanoTime() + TimeUnit.SECONDS.toNanos(6));
				while (!owner.isAffectedBySkill(healingRank.getId()) && !AcademyFixedZone068.observed(trace, AcademyFixedZone068.Effect.STAT)
					&& System.nanoTime() < until) { AcademyNpcScenario068.pause(cancelled); }
				final boolean active = owner.isAffectedBySkill(healingRank.getId());
				if (!active && !AcademyFixedZone068.observed(trace, AcademyFixedZone068.Effect.STAT))
				{ throw new AcademyActors.Unsupported("EXACT_SEPULCHER_PAIRED_HEALING_TRIAL"); }
				metrics.put("nativeSepulcherHealingActive", active ? 1d : 0d);
				metrics.put("nativeSepulcherHealingTrial", active ? 1d : trace.atoms().stream()
					.filter(atom -> atom.operation().equals("ZONE_PULSE")).count());
				metrics.put("nativeSepulcherHealingScale", owner.calcStat(Stat.HEAL_EFFECT, 1));
			}
			// Keep one party member in the shared footprint while the attackers advance on the charm.
			final var witness = allies.get(1);
			final var attackers = allies.stream().filter(ally -> ally != witness).toList();
			final long combatDeadline = deadline - TimeUnit.SECONDS.toNanos(3);
			final var striker = attackers.stream().max(java.util.Comparator.comparingDouble(
				player -> player.getPAtk(poisonCharm))).orElseThrow();
			metrics.put("nativeSepulcherCharmHpBeforeAttack", poisonCharm.getCurrentHp());
			metrics.put("nativeSepulcherCharmAttackDistance", striker.calculateDistance3D(poisonCharm));
			final var hit = AcademyRaidReinforcement068.hitThatDamages(striker, poisonCharm,
				Math.min(combatDeadline, System.nanoTime() + TimeUnit.SECONDS.toNanos(2)), cancelled);
			if (!poisonCharm.isDead())
			{
				AcademyRaidReinforcement068.respond(attackers, List.of(poisonCharm), actions, Set.of(), start, combatDeadline, knowledge, cancelled);
			}
			final boolean destroyed = FourSepulcherHazards.stops(poisonCharm, poisonStock);
			final boolean poisonContinues = poison.academyRecipient(witness, poisonRank) || poison.isEnabled();
			final boolean healingContinues = healing.isEnabled() && healing.academyRecipient(witness, healingRank) && !healingCharm.isAlikeDead();
			if (destroyed && (poisonContinues || !healingContinues))
			{ throw new AcademyActors.Unsupported("EXACT_SEPULCHER_HEALING_CHARM_NOT_INDEPENDENT"); }
			metrics.put("nativeSepulcherCharmHpAfterAttack", poisonCharm.getCurrentHp());
			metrics.put("nativeSepulcherIndependentStop", destroyed ? 1d : 0d);
			metrics.put("nativeSepulcherHealingContinues", healingContinues ? 1d : 0d);
			metrics.put("nativeSepulcherResidualPoison", owner.isAffectedBySkill(poisonRank.getId()) ? 1d : 0d);
			metrics.put("nativeSepulcherPairCharmDamage", (hit == null ? 0 : hit.hp()) + actions.stream()
				.filter(action -> action.targetId() == poisonCharm.getObjectId()).mapToDouble(AcademyCampaign.Action::hp).sum());
			metrics.put("nativeSepulcherPairPoisonHp", atoms.stream().filter(AcademyFixedZone068::damage)
				.mapToDouble(atom -> atom.before() - atom.after()).sum());
			AcademyRaidReinforcement068.respond(allies, List.of(enemies.getLast()), actions, Set.of(), start, deadline, knowledge, cancelled);
			return new AcademyCampaign.Result("MEASURED", actions, (int) allies.stream().filter(ally -> !ally.isAlikeDead()).count(),
				(int) enemies.stream().filter(enemy -> !enemy.isAlikeDead()).count(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), metrics,
				opening, atoms, Map.of());
		}
		finally
		{
			for (var zone : List.of(healing, poison))
			{
				synchronized (zone)
				{
					for (var ally : allies)
					{ PlayerNativeWork.run(ally, "ACADEMY_SEPULCHER_PAIR_EXIT", () -> zone.removeCharacter(ally)); }
				}
			}
		}
	}

	private static void enterPairZone(EffectZone zone, Skill rank, List<Player> players) throws InterruptedException
	{
		synchronized (zone)
		{
			for (var player : players)
			{
				PlayerNativeWork.run(player, "ACADEMY_SEPULCHER_PAIR_ENTER", () -> zone.revalidateInZone(player));
				if (!zone.academyRecipient(player, rank)) { throw new AcademyActors.Unsupported("EXACT_SEPULCHER_PAIRED_RECIPIENTS"); }
			}
		}
	}
}
