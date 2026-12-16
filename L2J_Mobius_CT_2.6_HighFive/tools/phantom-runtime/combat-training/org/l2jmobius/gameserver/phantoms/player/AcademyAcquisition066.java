package org.l2jmobius.gameserver.phantoms.player;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.data.xml.EnchantSkillGroupsData;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.data.xml.SkillTreeData;
import org.l2jmobius.gameserver.data.xml.TransformData;
import org.l2jmobius.gameserver.managers.IdManager;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.enums.creature.Race;
import org.l2jmobius.gameserver.model.actor.transform.Transform;
import org.l2jmobius.gameserver.model.actor.instance.Folk;
import org.l2jmobius.gameserver.model.actor.instance.Trainer;
import org.l2jmobius.gameserver.model.item.Armor;
import org.l2jmobius.gameserver.model.item.EtcItem;
import org.l2jmobius.gameserver.model.item.ItemTemplate;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.model.item.type.ActionType;
import org.l2jmobius.gameserver.model.item.type.ArmorType;
import org.l2jmobius.gameserver.model.itemcontainer.Inventory;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.enums.AcquireSkillType;
import org.l2jmobius.gameserver.model.skill.holders.SkillHolder;
import org.l2jmobius.gameserver.model.skill.holders.SkillLearn;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.model.spawns.Spawn;
import org.l2jmobius.gameserver.network.clientpackets.RequestAcquireSkill;
import org.l2jmobius.gameserver.network.clientpackets.RequestExEnchantSkill;
import org.l2jmobius.gameserver.phantoms.combat.AcademyMechanics;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionModel.SkillRef;

/** Materializes the preconditions of a private scenario through the game's actual item/learning/refinery owners. */
public final class AcademyAcquisition066
{
	private AcademyAcquisition066() { }

	/** A training reference cannot fall back to the highest available level. */
	public static Skill exactRank(SkillHolder ref)
	{
		if (ref == null || ref.getSkillId() <= 0 || ref.getSkillLevel() <= 0) { return null; }
		final Skill skill = SkillData.getInstance().getExactSkill(ref.getSkillId(), ref.getSkillLevel());
		return skill != null && skill.getId() == ref.getSkillId() && skill.getLevel() == ref.getSkillLevel() ? skill : null;
	}

	private static class Equipment
	{
		static final Map<SkillRef, List<ItemTemplate>> GRANTS = read();
		private static Map<SkillRef, List<ItemTemplate>> read()
		{
			final var grants = new HashMap<SkillRef, List<ItemTemplate>>();
			for (var item : ItemData.getInstance().getAllItems())
			{
				if (item == null || !item.isEquipable() || !item.hasSkills() || item.isHeroItem() || item.isForNpc() || item.isQuestItem()
					|| item.isPvpItem() || item.isPetItem() || item.getTime() != -1 || item.getDuration() > 0 || item.getReferencePrice() <= 0) { continue; }
				for (var holder : item.getSkills())
				{
					if (holder.getSkillId() <= 0 || holder.getSkillLevel() <= 0
						|| holder.getSkillLevel() < 100 && holder.getSkillLevel() > SkillData.getInstance().getMaxLevel(holder.getSkillId())) { continue; }
					final var ref = new SkillRef(holder.getSkillId(), holder.getSkillLevel());
					grants.computeIfAbsent(ref, _ -> new ArrayList<>()).add(item);
				}
			}
			grants.replaceAll((_, values) -> values.stream().sorted(Comparator.comparingInt((ItemTemplate i) -> i.getCrystalType().getLevel())
				.thenComparingInt(ItemTemplate::getId)).toList());
			return Map.copyOf(grants);
		}
	}

	public static Map<SkillRef, List<ItemTemplate>> equipmentGrants() { return Equipment.GRANTS; }

	private record Scroll(EtcItem item, Skill cast, List<Skill> grants) { }

	private static class ForgottenScrolls
	{
		static final Map<SkillRef, List<Scroll>> GRANTS = read();

		private static Map<SkillRef, List<Scroll>> read()
		{
			final var grants = new HashMap<SkillRef, List<Scroll>>();
			for (var item : ItemData.getInstance().getAllEtcItems())
			{
				if (item.getDefaultAction() != ActionType.SKILL_REDUCE || item.isForNpc() || item.isQuestItem()
					|| item.isHeroItem() || item.isPetItem() || item.getTime() != -1 || item.getDuration() > 0
					|| !"ItemSkills".equals(item.getHandlerName()) || !item.hasSkills() || item.getSkills().length != 1) { continue; }
				final var cast = exactRank(item.getSkills()[0]);
				if (cast == null || !cast.isActive() || cast.isToggle() || cast.isContinuous() || cast.isGMSkill()
					|| cast.isSuicideAttack() || cast.isTransformation() || cast.getTargetType() != TargetType.SELF
					|| cast.getItemConsumeId() != item.getId() || cast.getItemConsumeCount() != 1) { continue; }
				final var effects = cast.getEffects(EffectScope.GENERAL);
				if (effects == null || effects.isEmpty() || java.util.Arrays.stream(EffectScope.values())
					.anyMatch(scope -> scope != EffectScope.GENERAL && cast.hasEffects(scope))) { continue; }
				if (effects.stream().anyMatch(effect -> !effect.isInstant() || !"SetSkill".equals(effect.getName())
					|| effect.getReferencedSkills().size() != 1)) { continue; }
				final var ranks = effects.stream().map(effect -> effect.getReferencedSkills().getFirst())
					.map(ref -> SkillData.getInstance().getExactSkill(ref.getSkillId(), ref.getSkillLevel())).toList();
				if (ranks.stream().anyMatch(rank -> rank == null || rank.isGMSkill())
					|| ranks.stream().map(Skill::getId).distinct().count() != ranks.size()) { continue; }
				final var scroll = new Scroll(item, cast, ranks);
				for (var rank : ranks)
				{ grants.computeIfAbsent(new SkillRef(rank.getId(), rank.getLevel()), _ -> new ArrayList<>()).add(scroll); }
			}
			grants.replaceAll((_, values) -> values.stream().sorted(Comparator.<Scroll>comparingInt(s -> s.grants().size())
				.thenComparingInt(s -> s.item().getId())).toList());
			return Map.copyOf(grants);
		}
	}

	public static boolean hasForgottenScroll(Skill skill)
	{
		return hasForgottenScroll(skill, false);
	}

	public static boolean hasForgottenScroll(Skill skill, boolean includeMultipleGrants)
	{
		return ForgottenScrolls.GRANTS.getOrDefault(new SkillRef(skill.getId(), skill.getLevel()), List.of()).stream()
			.anyMatch(scroll -> includeMultipleGrants || scroll.grants().size() == 1);
	}

	private static boolean lawfulScroll(Player actor, Scroll scroll)
	{
		if (scroll.grants().size() == 1) { return true; }
		final var book = SkillTreeData.getInstance().getCompleteClassSkillTree(actor.getPlayerClass());
		return scroll.grants().stream().allMatch(rank ->
		{
			final var learn = book.get(SkillData.getSkillHashCode(rank.getId(), rank.getLevel()));
			return learn != null && learn.isLearnedByFS() && actor.getLevel() >= learn.getGetLevel()
				&& actor.getSkillLevel(rank.getId()) <= rank.getLevel()
				&& learn.getPreReqSkills().stream().allMatch(s -> actor.getSkillLevel(s.getSkillId()) >= s.getSkillLevel());
		});
	}

	private static String useScroll(Player actor, Skill requested, List<Scroll> choices) throws InterruptedException
	{
		final var cast = new Skill[1];
		final var grants = new ArrayList<Skill>();
		final var itemId = new int[1];
		final var before = new long[1];
		final boolean[] accepted = { false };
		PlayerNativeWork.run(actor, "ACADEMY_SCROLL_ACQUISITION", () ->
		{
			final var scroll = choices.stream().filter(s -> lawfulScroll(actor, s) && s.item().checkCondition(actor, actor, false)
				&& s.cast().checkCondition(actor, actor, false, false) && !actor.isSkillDisabled(s.cast())).findFirst().orElse(null);
			if (scroll == null) { return; }
			cast[0] = scroll.cast();
			grants.addAll(scroll.grants());
			itemId[0] = scroll.item().getId();
			final var inventory = actor.getInventory();
			var item = inventory.getItemByItemId(itemId[0]);
			if (item == null) { item = AcademyActors.add(actor, itemId[0], 1); }
			before[0] = inventory.getInventoryItemCount(itemId[0], -1);
			actor.setTarget(actor);
			accepted[0] = AcademyConsumables066.use(actor, item);
		});
		if (cast[0] == null) { return "NATIVE_SCROLL_CONDITION"; }
		if (!accepted[0]) { return "NATIVE_SCROLL_USE_REFUSED"; }
		final long deadline = System.nanoTime() + (actor.calculateSkillCastTime(cast[0]) + 3000L) * 1_000_000L;
		while (System.nanoTime() < deadline && (actor.getKnownSkill(requested.getId()) != requested || actor.isCastingNow()))
		{ Thread.sleep(20); }
		if (actor.getKnownSkill(requested.getId()) != requested) { return "NATIVE_SCROLL_RANK_ABSENT"; }
		if (actor.isCastingNow()) { return "NATIVE_SCROLL_CAST_UNFINISHED"; }
		if (grants.stream().anyMatch(rank -> actor.getKnownSkill(rank.getId()) != rank)) { return "NATIVE_SCROLL_COMPANION_RANK_ABSENT"; }
		if (before[0] - actor.getInventory().getInventoryItemCount(itemId[0], -1) != 1)
		{ throw new IllegalStateException("NATIVE_SCROLL_PAYMENT_MISMATCH"); }
		return "";
	}

	public record BarSkill(Skill skill, int first, int last) { }

	/** Resolve a stock form that can enter a private encounter through a single native state transition. */
	public static Transform groundCombatForm(Skill entry)
	{
		if (entry == null || !entry.isContinuous() || entry.getAbnormalTime() <= 0 || entry.getTargetType() != TargetType.SELF
			|| entry.isGMSkill() || entry.isToggle() || entry.isSuicideAttack() || !entry.isTransformation()
			|| !AcademyMechanics.safeForPrivateDispatch(entry)) { return null; }
		final var ids = new ArrayList<Integer>();
		for (var scope : EffectScope.values())
		{
			final var effects = entry.getEffects(scope);
			if (effects == null) { continue; }
			for (var effect : effects)
			{
				if (effect.getName().equals("Transformation")) { ids.add(effect.getLinkedDefinitionId()); }
			}
		}
		if (ids.size() != 1) { return null; }
		final var form = TransformData.getInstance().getTransform(ids.getFirst());
		return form != null && (form.isCombat() || form.isStance()) ? form : null;
	}

	/** The same highest eligible rank per id used by Player.sendSkillList for the transformation bar. */
	public static List<BarSkill> formBar(Skill entry, boolean female)
	{
		return formBar(entry, female, false);
	}

	public static List<BarSkill> formBar(Skill entry, boolean female, boolean flying)
	{
		if (!entry.isActive() || entry.isToggle() || entry.getTargetType() != TargetType.SELF || entry.isGMSkill()) { return List.of(); }
		for (var scope : EffectScope.values())
		{
			final var effects = entry.getEffects(scope);
			if (effects == null) { continue; }
			for (var effect : effects)
			{
				if (!effect.getName().equals("Transformation")) { continue; }
				final var form = TransformData.getInstance().getTransform(effect.getLinkedDefinitionId());
				final var template = form == null ? null : form.getTemplate(female);
				if (template == null || form.isFlying() != flying || form.isCursed() || form.isRiding()) { continue; }
				final var first = new HashMap<Skill, Integer>();
				for (var holder : template.getSkills())
				{ if (holder.getSkill() != null) { first.merge(holder.getSkill(), 1, Math::min); } }
				for (var holder : template.getAdditionalSkills())
				{ if (holder.getSkill() != null) { first.merge(holder.getSkill(), holder.getMinLevel(), Math::min); } }
				final var result = new ArrayList<BarSkill>();
				for (var grant : first.entrySet())
				{
					final var skill = grant.getKey();
					final int last = first.entrySet().stream().filter(e -> e.getKey().getId() == skill.getId() && e.getKey().getLevel() > skill.getLevel())
						.mapToInt(e -> e.getValue() - 1).min().orElse(Integer.MAX_VALUE);
					if (grant.getValue() <= last) { result.add(new BarSkill(skill, grant.getValue(), last)); }
				}
				return result.stream().sorted(Comparator.comparingInt((BarSkill b) -> b.skill().getId()).thenComparingInt(b -> b.skill().getLevel())).toList();
			}
		}
		return List.of();
	}

	/** Empty result means exact skill verified in the native book; a failed random roll ends the attempt. */
	public static String prepare(Player actor, Skill requested) throws InterruptedException
	{
		if (!DatabaseFactory.isDisabledForProcess() || !AcademyActors.current(actor) || actor.getNativeWorkOwner() == null)
		{ throw new IllegalStateException("ACQUISITION_REQUIRES_ADMITTED_PRIVATE_ACTOR"); }
		if (actor.getKnownSkill(requested.getId()) == requested) { return ""; }
		final String[] result = { "NATIVE_ACQUISITION_NOT_ISSUED" };
		PlayerNativeWork.run(actor, "ACADEMY_ACQUISITION", () -> result[0] = acquire(actor, requested));
		if (result[0].equals("NO_MATERIALIZED_ACQUISITION_SOURCE"))
		{
			final var learn = SkillTreeData.getInstance().getCompleteClassSkillTree(actor.getPlayerClass())
				.get(SkillData.getSkillHashCode(requested.getId(), requested.getLevel()));
			final var scrolls = ForgottenScrolls.GRANTS.get(new SkillRef(requested.getId(), requested.getLevel()));
			if (scrolls != null && learn != null && learn.isLearnedByFS()
				&& learn.getPreReqSkills().stream().allMatch(s -> actor.getSkillLevel(s.getSkillId()) >= s.getSkillLevel()))
			{ return useScroll(actor, requested, scrolls); }
			final var entry = actor.getAllSkills().stream().filter(s -> !actor.isSkillDisabled(s) && formBar(s, actor.getAppearance().isFemale()).stream()
				.anyMatch(b -> b.skill() == requested && actor.getLevel() >= b.first() && actor.getLevel() <= b.last()))
				.filter(s -> s.checkCondition(actor, actor, false) && s.checkCondition(actor, actor, true))
				.min(Comparator.comparingInt(Skill::getId)).orElse(null);
			if (entry != null)
			{
				final boolean[] issued = { false };
				PlayerNativeWork.run(actor, "ACADEMY_FORM_ACQUISITION", () -> { actor.setTarget(actor); issued[0] = actor.useMagic(entry, false, true); });
				if (!issued[0]) { return "FORM_ENTRY_CAST_REFUSED"; }
				final long deadline = System.nanoTime() + (actor.calculateSkillCastTime(entry) + 3000L) * 1_000_000L;
				while (System.nanoTime() < deadline && actor.getTransformSkill(requested.getId()) != requested) { Thread.sleep(20); }
				return actor.getTransformation() != null && actor.getTransformSkill(requested.getId()) == requested ? "" : "NATIVE_FORM_BAR_RANK_ABSENT";
			}
		}
		return result[0];
	}

	private static String acquire(Player actor, Skill skill)
	{
		if (actor.isTransformed() || actor.isMounted() || actor.isInCombat() || actor.isAlikeDead()) { return "ACQUISITION_ACTOR_STATE"; }
		if (skill.isGMSkill()) { return "GM_SKILL_EXCLUDED"; }
		if (skill.getLevel() >= 100) { return enchant(actor, skill); }
		final var trees = SkillTreeData.getInstance();
		for (var learn : trees.getAvailableTransferSkills(actor))
		{
			if (learn.getSkillId() == skill.getId() && learn.getSkillLevel() == skill.getLevel())
			{ return teach(actor, skill, learn, AcquireSkillType.TRANSFER); }
		}
		for (var learn : trees.getAvailableTransformSkills(actor))
		{
			if (learn.getSkillId() == skill.getId() && learn.getSkillLevel() == skill.getLevel())
			{ return teach(actor, skill, learn, AcquireSkillType.TRANSFORM); }
		}
		for (var item : equipmentGrants().getOrDefault(new SkillRef(skill.getId(), skill.getLevel()), List.of()))
		{
			if (!AcademyActors.equipmentAllowed(actor, item) || item instanceof Weapon w && w.isForceEquip()
				|| actor.getRace() == Race.KAMAEL && item instanceof Armor a && (a.getItemType() == ArmorType.HEAVY
				|| a.getItemType() == ArmorType.MAGIC || a.getItemType() == ArmorType.SHIELD)) { continue; }
			final var equipped = AcademyActors.add(actor, item.getId(), 1);
			actor.getInventory().equipItem(equipped);
			actor.refreshExpertisePenalty();
			if (equipped.isEquipped() && actor.getKnownSkill(skill.getId()) == skill) { return ""; }
			return "EQUIPPED_SKILL_NOT_ACQUIRED";
		}
		return "NO_MATERIALIZED_ACQUISITION_SOURCE";
	}

	private static String enchant(Player actor, Skill requested)
	{
		final var data = EnchantSkillGroupsData.getInstance().getSkillEnchantmentBySkillId(requested.getId());
		if (data == null || !data.getAllRoutes().contains(requested.getLevel() / 100) || actor.getLevel() < 76
			|| actor.getPlayerClass().level() < 3 || !actor.isAllowedToEnchantSkills() || actor.isSellingBuffs()) { return "NATIVE_ENCHANT_INELIGIBLE"; }
		final int before = actor.getSkillLevel(requested.getId());
		final int route = requested.getLevel() / 100;
		if (before != data.getBaseLevel() && (before / 100 != route || before >= requested.getLevel())) { return "ENCHANT_PRIOR_RANK_ABSENT"; }
		final int first = before == data.getBaseLevel() ? route * 100 + 1 : before + 1;
		for (int rank = first; rank <= requested.getLevel(); rank++)
		{
			final var entry = data.getEnchantSkillHolder(rank);
			if (entry == null || data.getMinSkillLevel(rank) != actor.getSkillLevel(requested.getId())) { return "ENCHANT_RANK_CHAIN_MISMATCH"; }
			final Skill next = SkillData.getInstance().getSkill(requested.getId(), rank);
			if (next == null || next.getLevel() != rank) { return "ENCHANT_DEFINITION_MISSING"; }
			final int multiplier = EnchantSkillGroupsData.NORMAL_ENCHANT_COST_MULTIPLIER;
			final int fee = Math.multiplyExact(entry.getAdenaCost(), multiplier);
			final int sp = Math.multiplyExact(entry.getSpCost(), multiplier);
			actor.setSp(Math.max(actor.getSp(), sp));
			if (fee > 0) { AcademyActors.add(actor, Inventory.ADENA_ID, fee); }
			if (PlayerConfig.ES_SP_BOOK_NEEDED && rank % 100 == 1) { AcademyActors.add(actor, EnchantSkillGroupsData.NORMAL_ENCHANT_BOOK, 1); }
			final long spBefore = actor.getSp(), adenaBefore = actor.getAdena();
			RequestExEnchantSkill.attemptOwnedAcademy(actor, next);
			if (spBefore - actor.getSp() != sp || adenaBefore - actor.getAdena() != fee) { return "NATIVE_ENCHANT_COST_REFUSED"; }
			if (actor.getKnownSkill(requested.getId()) != next) { return "NATIVE_ENCHANT_ROLL_FAILED"; }
		}
		return actor.getKnownSkill(requested.getId()) == requested ? "" : "ENCHANT_EXACT_RANK_MISMATCH";
	}

	private static String teach(Player actor, Skill skill, SkillLearn learn, AcquireSkillType type)
	{
		if (actor.getLevel() < learn.getGetLevel() || learn.getPreReqSkills().stream().anyMatch(s -> actor.getSkillLevel(s.getSkillId()) < s.getSkillLevel()))
		{ return "TEACHER_PREREQUISITE_MISSING"; }
		final int npcId;
		if (type == AcquireSkillType.TRANSFER)
		{
			// Stock HealerTrainer script members teaching each native third-class healer (SkillLearn.xml).
			npcId = switch (actor.getPlayerClass())
			{
				case CARDINAL -> 30022;
				case EVA_SAINT -> 30068;
				case SHILLIEN_SAINT -> 30144;
				default -> 0;
			};
		}
		else
		{
			if (!RequestAcquireSkill.canTransform(actor)) { return "TRANSFORMATION_QUEST_REQUIRED"; }
			npcId = 32323; // Avant-Garde.
		}
		final var template = npcId == 0 ? null : NpcData.getInstance().getTemplate(npcId);
		if (template == null) { return "TEACHER_TEMPLATE_MISSING"; }
		final Folk teacher = type == AcquireSkillType.TRANSFER ? new Trainer(template) : new Folk(template);
		try
		{
			final var spawn = new Spawn(template);
			spawn.stopRespawn();
			spawn.setXYZ(actor.getLocation());
			spawn.setInstanceId(actor.getInstanceId());
			teacher.setSpawn(spawn);
			teacher.setInstanceId(actor.getInstanceId());
			teacher.spawnMe(actor.getX(), actor.getY(), actor.getZ());
			if (!teacher.canInteract(actor)) { return "PRIVATE_TEACHER_INTERACTION_REFUSED"; }
			final int sp = learn.getCalculatedLevelUpSp(actor.getPlayerClass(), actor.getLearningClass());
			actor.setSp(Math.max(actor.getSp(), sp));
			final long spBefore = actor.getSp();
			final var remaining = new HashMap<Integer, Long>();
			for (var item : learn.getRequiredItems())
			{
				remaining.putIfAbsent(item.getId(), actor.getInventory().getInventoryItemCount(item.getId(), -1));
				AcademyActors.add(actor, item.getId(), Math.toIntExact(item.getCount()));
			}
			final boolean acquired = RequestAcquireSkill.acquireOwnedAcademy(actor, teacher, skill, type);
			if (!acquired) { return "NATIVE_TRAINER_REFUSED"; }
			if (spBefore - actor.getSp() != sp || remaining.entrySet().stream().anyMatch(entry ->
				actor.getInventory().getInventoryItemCount(entry.getKey(), -1) != entry.getValue()))
			{ throw new IllegalStateException("NATIVE_TRAINER_PAYMENT_MISMATCH"); }
			return "";
		}
		catch (RuntimeException failure) { throw failure; }
		catch (Exception failure) { throw new IllegalStateException("PRIVATE_TEACHER_SETUP", failure); }
		finally
		{
			teacher.setSpawn(null);
			if (teacher.isSpawned()) { teacher.setInstanceId(0); teacher.deleteMe(); }
			IdManager.getInstance().releaseId(teacher.getObjectId());
			if (World.getInstance().findObject(teacher.getObjectId()) != null) { throw new IllegalStateException("PRIVATE_TEACHER_REMAINS"); }
		}
	}
}
