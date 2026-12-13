package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;

import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.holders.creature.EffectList.AbnormalSlot;
import org.l2jmobius.gameserver.model.conditions.ConditionGameTime;
import org.l2jmobius.gameserver.model.events.EventDispatcher;
import org.l2jmobius.gameserver.model.events.EventType;
import org.l2jmobius.gameserver.model.item.enums.ShotType;
import org.l2jmobius.gameserver.model.options.OptionSkillType;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.model.stats.Stat;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Result;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCastComponentFamily072.BuffOverlay;

/** Stock inputs for the first attachment of an ordinary positive calculator program. */
final class AcademyStatusCastProgram072
{
	static final String VERSION = "ACADEMY_POSITIVE_STATUS_PROGRAM/1";
	private static final List<ShotType> SPIRIT = List.of(ShotType.SPIRITSHOTS, ShotType.BLESSED_SPIRITSHOTS);

	record Footprint(boolean caster, boolean selectedAlly, int otherAllies)
	{
		int size() { return (caster ? 1 : 0) + (selectedAlly ? 1 : 0) + otherAllies; }
		String route() { return (caster ? "CASTER" : "NO_CASTER") + (selectedAlly ? "_SELECTED" : "") + (otherAllies > 0 ? "_OTHERS" : ""); }
	}

	record Window(int seconds, int masteredSeconds) { }
	record Forecast(Footprint footprint, Set<Integer> requested, Map<Integer, Set<Window>> durationBySeat,
		Set<Stat> affected, String pin) { }

	static boolean supports(Skill skill)
	{
		return AcademyCastComponentFamily072.numericBuff(skill) && skill.getAbnormalTime() > 0
			&& skill.getFlyRadius() == 0 && skill.getFlyType() == null
			&& skill.getChargeConsumeCount() == 0 && skill.getMaxSoulConsumeCount() == 0 && skill.getHpConsume() == 0
			&& skill.getItemConsumeId() == 0 && skill.getItemConsumeCount() == 0
			&& switch (skill.getTargetType())
			{
				case SELF, ONE, PARTY, PARTY_MEMBER, PARTY_NOTME, PARTY_OTHER -> true;
				default -> false;
			};
	}

	static Forecast capture(List<Player> team, AcademyOrdinaryGeometry.MeleeContact frame, Skill skill, int horizon) throws Exception
	{
		final var caster = team.getFirst();
		final var weapon = caster.getActiveWeaponItem();
		final var events = EventDispatcher.getInstance();
		if (caster.isTransformed() || caster.hasSummon() || weapon != null && weapon.hasTriggeredSkills()
			|| caster.getTriggerSkills().values().stream().anyMatch(option -> option.getSkillType() == OptionSkillType.MAGIC)
			|| events.hasListener(EventType.ON_CREATURE_SKILL_USE, caster)) { return null; }
		for (int i = 0; i < team.size(); i++)
		{
			final var position = frame.positions().get(i);
			team.get(i).setXYZ(position);
			team.get(i).setHeading(position.getHeading());
		}
		final var selected = AcademyScenario066.target(skill) == AcademyScenario066.Target.ALLY && team.size() > 1 ? team.get(1) : caster;
		final var schedules = new TreeSet<Integer>();
		final var affected = new TreeSet<Stat>();
		final var duration = new TreeMap<Integer, Set<Window>>();
		final var snapshots = new ArrayList<String>();
		List<Player> footprint = null;
		for (boolean night : List.of(false, true))
		{
			final var recipients = ConditionGameTime.withStockCaptureNight(night,
				() -> phase(team, caster, selected, skill, horizon, schedules, affected, duration, snapshots));
			if (recipients.isEmpty() || footprint != null && !footprint.equals(recipients)) { return null; }
			footprint = recipients;
		}
		if (duration.values().stream().distinct().count() != 1) { return null; }
		final boolean owner = footprint.contains(caster), ally = selected != caster && footprint.contains(selected);
		final var roles = new Footprint(owner, ally, footprint.size() - (owner ? 1 : 0) - (ally ? 1 : 0));
		final String pin = PhantomCombatScenarioGenerator.digest(VERSION + "\n" + roles + "\n" + schedules + "\n" + snapshots);
		return new Forecast(roles, Set.copyOf(schedules), Map.copyOf(duration), Set.copyOf(affected), pin);
	}

	private static List<Player> phase(List<Player> team, Player caster, Player selected, Skill skill, int horizon,
		Set<Integer> schedules, Set<Stat> affected, Map<Integer, Set<Window>> windows, List<String> snapshots) throws IOException
	{
		if (!caster.checkDoCastConditions(skill) || skill.blockedByStockEquipment(caster) || !skill.checkCondition(caster, selected, false, false)
			|| !skill.checkCondition(caster, selected, true, false)
			|| selected != caster && (!GeoEngine.getInstance().canSeeTarget(caster, selected)
				|| skill.getCastRange() > 0 && caster.calculateDistance3D(selected) > skill.getCastRange())) { return List.of(); }
		final var targets = skill.getTargetList(caster, false, selected);
		if (targets.isEmpty() || !targets.stream().allMatch(team::contains) || Set.copyOf(targets).size() != targets.size()) { return List.of(); }
		final var effect = skill.getEffects(EffectScope.GENERAL).getFirst();
		final var recipients = targets.stream().map(Player.class::cast).toList();
		final var overlays = new ArrayList<BuffOverlay>();
		final var before = new ArrayList<String>();
		for (var recipient : recipients)
		{
			if (recipient.isAlikeDead() || recipient.isInvulAgainst(skill.getId(), skill.getLevel())
				|| recipient.getEffectList().inspectAbnormalSlot(skill) != AbnormalSlot.FREE) { return List.of(); }
			final var duration = Formulas.trainingEffectDuration(caster, recipient, skill);
			if (duration.ordinarySeconds() <= horizon || duration.masteredSeconds() < duration.ordinarySeconds()) { return List.of(); }
			windows.computeIfAbsent(team.indexOf(recipient), unused -> new java.util.LinkedHashSet<>())
				.add(new Window(duration.ordinarySeconds(), duration.masteredSeconds()));
			final var functions = effect.getStatFuncs(caster, recipient, skill);
			if (functions.size() != effect.getFuncTemplates().size()) { return List.of(); }
			overlays.add(new BuffOverlay(recipient, functions));
			functions.forEach(function -> affected.add(function.getStat()));
		}
		for (var recipient : recipients) { before.add(snapshot(recipient, affected)); }
		final var after = AcademyCastComponentFamily072.readBuffOverlays(caster, overlays,
			() -> recipients.stream().map(recipient -> snapshot(recipient, affected)).toList());
		if (after.isEmpty()) { return List.of(); }
		snapshots.add(windows.toString() + "\n" + before + "\n" + after.get());
		return schedule(caster, skill, schedules, horizon) ? recipients : List.of();
	}

	private static String snapshot(Player recipient, Set<Stat> stats)
	{
		final var values = new StringBuilder();
		for (var stat : stats)
		{
			values.append(stat).append('=').append(Double.toHexString(recipient.calcStat(stat, 0, null, null)))
				.append(',').append(Double.toHexString(recipient.calcStat(stat, 1, null, null))).append(';');
		}
		return values.toString();
	}

	private static boolean schedule(Player caster, Skill skill, Set<Integer> schedules, int horizon)
	{
		final var previous = SPIRIT.stream().map(caster::isChargedShot).toList();
		final var states = new ArrayList<ShotType>();
		states.add(null);
		if (skill.useSpiritShot() && caster.getActiveWeaponItem() != null && (!caster.getAutoSoulShot().isEmpty() || previous.contains(true)))
		{ states.addAll(SPIRIT); }
		try
		{
			for (var state : states)
			{
				for (var shot : SPIRIT) { caster.setChargedShot(shot, shot == state); }
				final var delay = AcademyCastTiming072.forecastProjectedRank(caster, skill);
				if (delay.isEmpty() || delay.get().requestedMillis() >= TimeUnit.SECONDS.toMillis(horizon)) { return false; }
				schedules.add(delay.get().requestedMillis());
			}
			return true;
		}
		finally
		{
			for (int i = 0; i < SPIRIT.size(); i++) { caster.setChargedShot(SPIRIT.get(i), previous.get(i)); }
		}
	}

	/** Compare only attachment, timing and the stock duration support of this first cast. */
	static String compare(Forecast forecast, Result nativeResult)
	{
		final var metrics = nativeResult.metrics();
		final Double delay = metrics.get(AcademyCastTiming072.PROGRAMMED);
		if (delay == null || delay != Math.rint(delay) || !forecast.requested().contains(delay.intValue()))
		{ return "NATIVE_STATUS_SCHEDULE_OUTSIDE_STOCK"; }
		final double owner = metrics.getOrDefault("primitiveOwnerId", -1d), primary = metrics.getOrDefault("primitiveTargetId", -1d);
		if (owner <= 0 || primary <= 0) { return "NATIVE_STATUS_SOURCE_MISSING"; }
		final var attached = new HashMap<Integer, Integer>();
		final var durations = new HashMap<Integer, Integer>();
		for (var atom : nativeResult.atoms())
		{
			if (atom.sourceId() != owner || atom.ownerId() != owner || atom.ordinal() != 0 || !atom.scope().equals("GENERAL")
				|| !atom.handler().equals("Buff") || !atom.phase().equals("ATTACH")) { continue; }
			if (atom.operation().equals("STATUS") && atom.before() == 0 && atom.after() == 1) { attached.merge(atom.targetId(), 1, Integer::sum); }
			if (atom.operation().equals("DURATION_SECONDS") && atom.before() == 0 && atom.after() == Math.rint(atom.after()))
			{ durations.put(atom.targetId(), (int) atom.after()); }
		}
		final boolean self = attached.containsKey((int) owner), ally = primary != owner && attached.containsKey((int) primary);
		final var observed = new Footprint(self, ally, attached.size() - (self ? 1 : 0) - (ally ? 1 : 0));
		if (!observed.equals(forecast.footprint()) || attached.values().stream().anyMatch(count -> count != 1))
		{ return "NATIVE_STATUS_FOOTPRINT_CHANGED"; }
		if (!durations.keySet().equals(attached.keySet())) { return "NATIVE_STATUS_DURATION_MISSING"; }
		final var allowed = forecast.durationBySeat().values().stream().flatMap(Set::stream).toList();
		for (int duration : durations.values())
		{
			if (allowed.stream().noneMatch(window -> duration == window.seconds() || duration == window.masteredSeconds()))
			{ return "NATIVE_STATUS_DURATION_OUTSIDE_STOCK"; }
		}
		return "MATCHED";
	}

	private AcademyStatusCastProgram072() { }
}
