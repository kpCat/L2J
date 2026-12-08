package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;

import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.PlayerTemplateData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.skill.AbnormalType;
import org.l2jmobius.gameserver.model.skill.CommonSkill;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Actor;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Status;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** Packs compatible casts from the exact ordinary books of a private party. */
final class AcademySupportProfiles068
{
	private static final int MINIMUM_RETAINED_MS = 5000;
	private static final int PARTY_SPAN = 150;
	private static final int MAX_STATUS_STEPS = 64;
	private final AcademySkillCurriculum curriculum;
	private final IdentityHashMap<Skill, Boolean> eligibleRanks = new IdentityHashMap<>();

	private record Cast(int source, Skill skill) { }

	record Profile(List<Status> full, int buffs, int dances)
	{
		List<Status> partial() { return full.size() > 1 ? full.subList(0, full.size() / 2) : List.of(); }
	}

	AcademySupportProfiles068(AcademySkillCurriculum curriculum) { this.curriculum = curriculum; }

	Profile compile(int[] classes, List<Actor> actors, int recipient)
	{
		return compile(classes, actors, recipient, List.of());
	}

	Profile compile(int[] classes, List<Actor> actors, int recipient, List<Status> reserved)
	{
		final var candidates = new ArrayList<Cast>();
		final var mana = new int[classes.length];
		final var reagents = new ArrayList<java.util.Map<Integer, Integer>>();
		int buffLimit = PlayerConfig.BUFFS_MAX_AMOUNT;
		for (int source = 0; source < classes.length; source++)
		{
			final var actor = actors.get(source);
			final var book = curriculum.ordinaryBook(classes[source], actor.level());
			final float baseMp = PlayerTemplateData.getInstance().getTemplate(classes[source]).getBaseMpMax(actor.level());
			// Leave headroom for native cost modifiers and for combat after the preparation.
			final double mpShare = switch (actor.loadout()) { case "partial" -> 0.55; case "depleted" -> 0.12; default -> 1; };
			mana[source] = (int) (baseMp * mpShare * 0.8);
			final var reserve = actor.gear() == null && !actor.loadout().equals("depleted")
				? AcademyActors.stockReagents(book) : new java.util.TreeMap<Integer, Integer>();
			if (actor.gear() != null) { actor.gear().supplies().forEach(supply -> reserve.put(supply.id(), supply.count())); }
			reagents.add(reserve);
			final var weapon = actor.gear() == null ? AcademyActors.weaponFamily(PlayerClass.getPlayerClass(classes[source]))
				: actor.gear().pieces().stream().map(piece -> ItemData.getInstance().getTemplate(piece.id())).filter(Weapon.class::isInstance)
					.map(template -> ((Weapon) template).getItemType()).findFirst().orElse(WeaponType.NONE);
			if (source == recipient)
			{
				buffLimit += book.stream().filter(skill -> skill.getId() == CommonSkill.DIVINE_INSPIRATION.getId())
					.mapToInt(Skill::getLevel).findFirst().orElse(0);
			}
			for (var skill : book)
			{
				if (eligibleRanks.computeIfAbsent(skill, AcademySupportProfiles068::eligible) && canReach(skill, source == recipient)
					&& (!skill.hasCastPreconditions() || skill.matchesScalarLevelRange(actor.level())
						|| curriculum.requiredWeaponFamilies(skill).contains(weapon)))
				{ candidates.add(new Cast(source, skill)); }
			}
		}
		candidates.sort(Comparator.<Cast>comparingInt(cast -> cast.skill().getAbnormalTime()).reversed()
			.thenComparing(Comparator.<Cast>comparingInt(cast -> cast.skill().getAbnormalLevel()).reversed())
			.thenComparingInt(cast -> manaCost(cast.skill(), 0)).thenComparingInt(cast -> cast.skill().getId())
			.thenComparingInt(Cast::source));
		final var slots = EnumSet.noneOf(AbnormalType.class);
		final var ids = new HashSet<Integer>();
		final var steps = new ArrayList<Status>();
		int buffs = 0, dances = 0;
		long reservedMillis = 0;
		for (var step : reserved)
		{
			final var skill = SkillData.getInstance().getExactSkill(step.id(), step.rank());
			if (skill == null || !ids.add(skill.getId()) || !skill.getAbnormalType().isNone() && !slots.add(skill.getAbnormalType()))
			{ throw new IllegalArgumentException("ACADEMY_MIXED_SUPPORT_SLOTS"); }
			if (skill.isDance()) { dances++; }
			else if (!skill.isHealingPotionSkill() && !skill.isTriggeredSkill() && !skill.is7Signs()) { buffs++; }
			reservedMillis += castMillis(skill);
			if (step.sourceLink() == null)
			{
				mana[step.source()] -= manaCost(skill, dances);
				if (step.itemId() == 0 && skill.getItemConsumeId() > 0)
				{ reagents.get(step.source()).merge(skill.getItemConsumeId(), -skill.getItemConsumeCount(), Integer::sum); }
			}
		}
		long elapsedMs = 0, firstExpiryMs = Long.MAX_VALUE;
		for (var cast : candidates)
		{
			final var skill = cast.skill();
			final var slot = skill.getAbnormalType();
			final int source = cast.source();
			final int mp = manaCost(skill, dances);
			final var reserve = reagents.get(source);
			final int item = skill.getItemConsumeId();
			final int cost = skill.getItemConsumeCount();
			final long finishMs = elapsedMs + castMillis(skill);
			if (ids.contains(skill.getId()) || !slot.isNone() && slots.contains(slot) || mana[source] < mp
				|| item > 0 && reserve.getOrDefault(item, 0) < cost || finishMs + reservedMillis + MINIMUM_RETAINED_MS >= firstExpiryMs
				|| (skill.isDance() ? dances >= PlayerConfig.DANCES_MAX_AMOUNT : buffs >= buffLimit)) { continue; }
			// The acquired rank may have changed the exact paperdoll of its owner during preparation.
			if (skill.hasCastPreconditions() && !skill.matchesScalarLevelRange(actors.get(source).level())
				&& reserved.stream().anyMatch(step -> step.acquire() && step.source() == source)) { continue; }
			if (skill.isDance()) { dances++; }
			else { buffs++; }
			mana[source] -= mp;
			if (item > 0) { reserve.put(item, reserve.getOrDefault(item, 0) - cost); }
			ids.add(skill.getId());
			if (!slot.isNone()) { slots.add(slot); }
			elapsedMs = finishMs;
			firstExpiryMs = Math.min(firstExpiryMs, finishMs + 1000L * skill.getAbnormalTime());
			steps.add(new Status(source, recipient, skill.getId(), skill.getLevel(), true));
			if (steps.size() + reserved.size() == MAX_STATUS_STEPS) { break; }
		}
		steps.addAll(reserved);
		return new Profile(List.copyOf(steps), buffs, dances);
	}

	private static boolean eligible(Skill skill)
	{
		return 1000L * skill.getAbnormalTime() > MINIMUM_RETAINED_MS && !skill.isDebuff() && !skill.hasNegativeEffect() && !skill.isDamage()
			&& !skill.isPvPOnly() && !skill.is7Signs() && !skill.isHealingPotionSkill() && !skill.isTriggeredSkill() && !skill.isAbnormalInstant()
			&& !skill.isTransformation() && !skill.isSuicideAttack() && !skill.hasItemCastPreconditions()
			&& skill.getHpConsume() == 0 && skill.getChargeConsumeCount() == 0 && skill.getMaxSoulConsumeCount() == 0
			&& AcademyScenario066.nativeStatus(skill);
	}

	private static boolean canReach(Skill skill, boolean self)
	{
		return switch (skill.getTargetType())
		{
			case SELF -> self;
			case ONE, PARTY_MEMBER, TARGET_PARTY -> true;
			case PARTY_NOTME, PARTY_OTHER -> !self;
			case PARTY -> self || skill.getAffectRange() >= PARTY_SPAN || skill.getAffectRange() <= 0;
			case AURA_FRIENDLY, AREA_FRIENDLY -> skill.getAffectRange() >= PARTY_SPAN;
			default -> false;
		};
	}

	private static int manaCost(Skill skill, int dances)
	{
		final int mp = skill.getMpConsume();
		return mp + skill.getMpInitialConsume()
			+ (PlayerConfig.DANCE_CONSUME_ADDITIONAL_MP && skill.isDance() ? dances * Math.ceilDiv(mp, 2) : 0);
	}

	private static long castMillis(Skill skill)
	{
		return Math.max(800L, (long) skill.getHitTime() + skill.getCoolTime()) + 250;
	}
}
