package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.effects.AbstractEffect;
import org.l2jmobius.gameserver.model.effects.EffectType;
import org.l2jmobius.gameserver.model.item.holders.Elementals;
import org.l2jmobius.gameserver.model.itemcontainer.Inventory;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.stats.functions.FuncTemplate;

/** Ordered definition graph shared by catalogue, scenario selection and exact native receipts. */
public final class AcademyMechanics
{
	public static final String VERSION = "academy-stock-capabilities/066/1";
	private static final ThreadLocal<EquipmentSnapshot> EQUIPMENT = ThreadLocal.withInitial(EquipmentSnapshot::new);

	public enum Execution { CAST, TOGGLE, ACQUIRED_PASSIVE, LINKED_LIFECYCLE, PRIVATE_SCENE_REQUIRED, EXCLUDED }
	public enum Observation
	{
		HP_CP, MP, CP, DRAIN_POOLS, STATUS, DEATH, HATE, POSITION, EQUIPMENT_STATS, LINKED_ACTOR,
		CHARGES, SOULS, INVENTORY, FORM_BAR, CHILD_ACTION, TARGET, CAST_STATE, NONE
	}
	public enum Mechanism
	{
		PHYSICAL_DAMAGE(Observation.HP_CP), MAGICAL_DAMAGE(Observation.HP_CP), LETHAL_DAMAGE(Observation.HP_CP),
		FIXED_DAMAGE(Observation.HP_CP), PERIODIC_DAMAGE(Observation.HP_CP), DRAIN(Observation.DRAIN_POOLS),
		ATTACK_ABSORB(Observation.DRAIN_POOLS),
		MP_DAMAGE(Observation.MP), MP_PERIODIC_DAMAGE(Observation.MP), CP_DAMAGE(Observation.CP),
		HEAL(Observation.HP_CP), PERIODIC_HEAL(Observation.HP_CP), HP_BALANCE(Observation.HP_CP),
		CP_HEAL(Observation.CP), CP_PERIODIC_HEAL(Observation.CP), MP_HEAL(Observation.MP), MP_PERIODIC_HEAL(Observation.MP),
		BUFF(Observation.STATUS), DEBUFF(Observation.STATUS), CONTROL(Observation.STATUS), PROTECTION(Observation.STATUS),
		DISPEL(Observation.STATUS), STEAL(Observation.STATUS), REVIVE(Observation.DEATH), THREAT(Observation.HATE),
		INTERRUPT(Observation.CAST_STATE), RETARGET(Observation.TARGET), MOVEMENT(Observation.POSITION),
		STAT(Observation.EQUIPMENT_STATS), REFLECT(Observation.CHILD_ACTION), TRANSFER_DAMAGE(Observation.DRAIN_POOLS),
		CHARGE(Observation.CHARGES), SOUL(Observation.SOULS), REAGENT_GRANT(Observation.INVENTORY), TRANSFORM(Observation.FORM_BAR),
		SUMMON(Observation.LINKED_ACTOR), PET(Observation.LINKED_ACTOR), PET_FEED(Observation.LINKED_ACTOR), CUBIC(Observation.LINKED_ACTOR),
		TRAP(Observation.LINKED_ACTOR), AGATHION_STATE(Observation.LINKED_ACTOR), PROC(Observation.CHILD_ACTION), TRIGGER_CAST(Observation.CHILD_ACTION),
		TOGGLE_UPKEEP(Observation.MP), CHANNEL_UPKEEP(Observation.MP), CORPSE(Observation.DEATH), NON_COMBAT(Observation.NONE),
		EXTERNAL_WORLD(Observation.NONE), NO_MEASURED_HANDLER(Observation.NONE);

		private final Observation observation;
		Mechanism(Observation observation) { this.observation = observation; }
		public Observation observation() { return observation; }
	}

	public record Binding(int ordinal, EffectScope scope, String handler, EffectType type, Mechanism mechanism,
		Execution execution, List<String> statDependencies)
	{
		public Binding { statDependencies = List.copyOf(statDependencies); }
		public Observation observation() { return mechanism.observation(); }
		public boolean researchable() { return execution != Execution.EXCLUDED; }
		public boolean absorbsFromAttack() { return attackAbsorb(statDependencies); }
	}

	private AcademyMechanics() { }

	/** Only own/legally shared equipment. Fixed arrays per caller thread; rehash on native state change. */
	public static String equipmentFingerprint(Player actor) { return EQUIPMENT.get().read(actor); }

	private static final class EquipmentSnapshot
	{
		private static final int ELEMENTS = Elementals.DARK + 1;
		private static final int SLOT_FIELDS = 3 + ELEMENTS;
		private final int[] current = new int[Inventory.PAPERDOLL_TOTALSLOTS * SLOT_FIELDS + 3];
		private final int[] previous = new int[current.length];
		private final MessageDigest digest;
		private String fingerprint;

		EquipmentSnapshot()
		{
			try { digest = MessageDigest.getInstance("SHA-256"); }
			catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
		}

		String read(Player actor)
		{
			Arrays.fill(current, 0);
			for (int slot = 0; slot < Inventory.PAPERDOLL_TOTALSLOTS; slot++)
			{
				final var item = actor.getInventory().getPaperdollItem(slot);
				if (item == null) { continue; }
				final int offset = slot * SLOT_FIELDS;
				current[offset] = item.getId();
				current[offset + 1] = item.getEnchantLevel();
				final var augmentation = item.getAugmentation();
				current[offset + 2] = augmentation == null ? 0 : augmentation.getAugmentationId();
				final var attributes = item.getElementals();
				if (attributes != null)
				{
					for (var attribute : attributes)
					{
						final int element = attribute.getElement();
						if (element >= 0 && element < ELEMENTS) { current[offset + 3 + element] = attribute.getValue(); }
					}
				}
			}
			for (int slot = 1; slot <= 3; slot++)
			{
				final var dye = actor.getHenna(slot);
				current[current.length - 4 + slot] = dye == null ? 0 : dye.getDyeId();
			}
			if (fingerprint == null || !Arrays.equals(previous, current))
			{
				for (int value : current)
				{
					digest.update((byte) (value >>> 24)); digest.update((byte) (value >>> 16));
					digest.update((byte) (value >>> 8)); digest.update((byte) value);
				}
				fingerprint = HexFormat.of().formatHex(digest.digest());
				System.arraycopy(current, 0, previous, 0, current.length);
			}
			return fingerprint;
		}
	}

	/** Binds a native callback to the same component ordinal as the exported graph. */
	public static int ordinalOf(Skill skill, EffectScope actualScope, AbstractEffect actualEffect)
	{
		int ordinal = 0;
		for (EffectScope scope : EffectScope.values())
		{
			final var effects = skill.getEffects(scope);
			if (effects == null) { continue; }
			for (AbstractEffect effect : effects)
			{
				if (scope == actualScope && effect == actualEffect) { return ordinal; }
				ordinal++;
			}
		}
		return -1;
	}

	public static List<Binding> bindings(Skill skill)
	{
		final var result = new ArrayList<Binding>();
		int ordinal = 0;
		for (EffectScope scope : EffectScope.values())
		{
			final var effects = skill.getEffects(scope);
			if (effects == null) { continue; }
			for (AbstractEffect effect : effects)
			{
				final var stats = stats(effect.getFuncTemplates());
				final var mechanism = classify(skill, effect, stats);
				result.add(new Binding(ordinal++, scope, effect.getClass().getSimpleName(), effect.getEffectType(), mechanism,
					execution(skill, scope, mechanism), stats));
			}
		}
		final var stats = stats(skill.getStatFunctionTemplates());
		if (!stats.isEmpty()) { intrinsic(result, skill, "SkillStatFunctions", statMechanism(stats), stats); }
		if (skill.getFlyType() != null) { intrinsic(result, skill, "SkillFly", Mechanism.MOVEMENT, List.of()); }
		if (skill.isActive() && skill.getFeed() > 0) { intrinsic(result, skill, "PetFood", Mechanism.PET_FEED, List.of()); }
		if (skill.isToggle()) { intrinsic(result, skill, "Toggle", Mechanism.TOGGLE_UPKEEP, List.of()); }
		if (skill.isActive() && skill.getEffectPoint() != 0 && (!result.isEmpty() || skill.hasNegativeEffect()))
		{ intrinsic(result, skill, "EffectPoint", Mechanism.THREAT, List.of()); }
		if (skill.isChanneling() && skill.getChannelingSkillId() > 0)
		{
			if (skill.getChannelingSkillId() != skill.getId()) { intrinsic(result, skill, "ChannelSkill", Mechanism.TRIGGER_CAST, List.of()); }
			if (skill.getMpPerChanneling() > 0) { intrinsic(result, skill, "ChannelUpkeep", Mechanism.CHANNEL_UPKEEP, List.of()); }
		}
		if (legacyAbnormalState(skill))
		{ intrinsic(result, skill, "AbnormalState", skill.isDebuff() ? Mechanism.DEBUFF : Mechanism.BUFF, List.of()); }
		if (result.isEmpty())
		{
			if (bareAbnormalSlot(skill))
			{
				result.add(new Binding(-1, null, "AbnormalState", EffectType.NONE,
					skill.isDebuff() ? Mechanism.DEBUFF : Mechanism.BUFF, Execution.PRIVATE_SCENE_REQUIRED, List.of()));
				return List.copyOf(result);
			}
			final var mechanism = switch (skill.getId())
			{
				// Dwarven/Common Craft access is read directly by Player's recipe capacity accessors.
				case 172, 248, 1320 -> Mechanism.NON_COMBAT;
				// Player.getExpertiseLevel and CreatureStat.getMaxBuffCount read these acquired ranks directly.
				case 239, 1405 -> Mechanism.STAT;
				default -> Mechanism.NO_MEASURED_HANDLER;
			};
			intrinsic(result, skill, "Intrinsic", mechanism, List.of());
		}
		return List.copyOf(result);
	}

	/** Observe native slot admission separately from the effects, stat functions and targeting of a skill. */
	public static boolean nativeAbnormalState(Skill skill)
	{
		return legacyAbnormalState(skill) || bareAbnormalSlot(skill);
	}

	public static boolean bareAbnormalSlot(Skill skill)
	{
		return skill != null && skill.isActive() && !skill.isGMSkill() && skill.isContinuous() && !skill.isSelfContinuous() && !skill.isToggle()
			&& skill.getAbnormalTime() > 0 && !skill.getAbnormalType().isNone() && !legacyAbnormalState(skill)
			&& (skill.getEffectPoint() == 0 || !skill.hasNegativeEffect())
			&& stats(skill.getStatFunctionTemplates()).isEmpty() && Arrays.stream(EffectScope.values()).noneMatch(skill::hasEffects);
	}

	private static boolean legacyAbnormalState(Skill skill)
	{
		return skill.isContinuous() && skill.getAbnormalTime() > 0 && switch (skill.getId())
		{
			case 537 -> skill.getAbnormalType() == org.l2jmobius.gameserver.model.skill.AbnormalType.SPOIL_BOMB && skill.hasEffects(EffectScope.END);
			case 5760 -> skill.getAbnormalType() == org.l2jmobius.gameserver.model.skill.AbnormalType.SEED_OF_CRITICAL;
			case 5397 -> skill.getAbnormalType() == org.l2jmobius.gameserver.model.skill.AbnormalType.MAGICAL_STANCE;
			default -> false;
		};
	}

	private static void intrinsic(List<Binding> bindings, Skill skill, String handler, Mechanism kind, List<String> stats)
	{
		bindings.add(new Binding(-1, null, handler, EffectType.NONE, kind, execution(skill, null, kind), stats));
	}

	private static List<String> stats(List<FuncTemplate> functions)
	{
		return functions == null ? List.of() : functions.stream().map(f -> f.getStat().name()).distinct().sorted().toList();
	}

	private static Mechanism statMechanism(List<String> stats)
	{
		if (stats.stream().anyMatch(s -> s.startsWith("REFLECT_"))) { return Mechanism.REFLECT; }
		if (stats.contains("TRANSFER_DAMAGE_PERCENT") || stats.contains("TRANSFER_DAMAGE_TO_PLAYER")) { return Mechanism.TRANSFER_DAMAGE; }
		if (attackAbsorb(stats)) { return Mechanism.ATTACK_ABSORB; }
		return Mechanism.STAT;
	}

	private static boolean attackAbsorb(List<String> stats)
	{
		return stats.contains("ABSORB_DAMAGE_PERCENT") || stats.contains("ABSORB_MANA_DAMAGE_PERCENT");
	}

	private static Execution execution(Skill skill, EffectScope scope, Mechanism mechanism)
	{
		if (mechanism.observation() == Observation.NONE) { return Execution.EXCLUDED; }
		if (skill.isPassive() || scope == EffectScope.PASSIVE) { return Execution.ACQUIRED_PASSIVE; }
		if (scope == EffectScope.CHANNELING && skill.channelingEffectsOnlyOnTick()) { return Execution.PRIVATE_SCENE_REQUIRED; }
		return switch (mechanism)
		{
			case SUMMON, PET, CUBIC, TRAP -> Execution.LINKED_LIFECYCLE;
			case PROC, TRIGGER_CAST, CHANNEL_UPKEEP, MOVEMENT, CORPSE, REVIVE, PET_FEED -> Execution.PRIVATE_SCENE_REQUIRED;
			default -> skill.isToggle() ? Execution.TOGGLE : Execution.CAST;
		};
	}

	/** Eligibility for ordinary private cast dispatch. Special lifecycles need their own scoped setup and cleanup. */
	public static boolean safeForPrivateDispatch(Skill skill)
	{
		return !skill.isPassive() && bindings(skill).stream().allMatch(b -> b.execution() == Execution.CAST || b.execution() == Execution.TOGGLE);
	}

	/** Immediate native resurrection of a selected corpse, distinct from a buff consumed on a later death. */
	public static boolean directResurrection(Skill skill)
	{
		if (skill == null || !skill.isActive() || skill.isGMSkill() || !skill.hasEffectType(EffectType.RESURRECTION)) { return false; }
		return switch (skill.getTargetType())
		{
			case PC_BODY, CORPSE_CLAN -> bindings(skill).stream().allMatch(b -> b.handler().equals("Resurrection") || b.handler().equals("EffectPoint"));
			default -> false;
		};
	}

	public static boolean delayedResurrection(Skill skill)
	{
		if (skill == null || !skill.isActive() || !skill.isContinuous() || skill.isGMSkill() || skill.hasNegativeEffect()
			|| !skill.hasEffectType(EffectType.RESURRECTION_SPECIAL) || skill.getAbnormalTime() <= 0) { return false; }
		return switch (skill.getTargetType())
		{
			case SELF, ONE -> bindings(skill).stream().allMatch(b -> b.handler().equals("ResurrectionSpecial") || b.handler().equals("EffectPoint"));
			default -> false;
		};
	}

	/** Stock Restoration routes for the two finite reagents consumed by Arbalester attacks. */
	public static AbstractEffect.RestoredItem reagentGrant(Skill skill)
	{
		if (skill == null || !skill.isActive() || skill.isGMSkill() || skill.hasNegativeEffect()
			|| skill.getTargetType() != org.l2jmobius.gameserver.model.skill.targets.TargetType.SELF) { return null; }
		final var effects = skill.getEffects(EffectScope.GENERAL);
		if (effects == null || effects.size() != 1) { return null; }
		final var grant = effects.getFirst().getRestoredItem();
		return grant != null && (grant.id() == 10112 || grant.id() == 10113) && grant.count() == 1 ? grant : null;
	}

	private static Mechanism classify(Skill skill, AbstractEffect effect, List<String> stats)
	{
		// Several stock handlers report NONE or a broad BUFF/MAGICAL_ATTACK. Match their actual write before the enum.
		return switch (effect.getClass().getSimpleName())
		{
			case "MagicalDamageMp" -> Mechanism.MP_DAMAGE;
			case "ManaDamOverTime", "MpConsumePerLevel" -> Mechanism.MP_PERIODIC_DAMAGE;
			case "CpDamPercent" -> Mechanism.CP_DAMAGE;
			case "StaticDamage" -> Mechanism.FIXED_DAMAGE;
			case "Lethal" -> Mechanism.LETHAL_DAMAGE;
			case "HealOverTime" -> Mechanism.PERIODIC_HEAL;
			case "HpByLevel" -> Mechanism.HEAL;
			case "CpHealOverTime" -> Mechanism.CP_PERIODIC_HEAL;
			case "CpHeal", "CpHealPercent" -> Mechanism.CP_HEAL;
			case "ManaHealOverTime" -> Mechanism.MP_PERIODIC_HEAL;
			case "ManaHeal" -> Mechanism.MP_HEAL;
			case "TransferDamage" -> Mechanism.TRANSFER_DAMAGE;
			case "FocusEnergy", "FocusMaxEnergy" -> Mechanism.CHARGE;
			case "FocusSouls", "SoulEating" -> Mechanism.SOUL;
			case "Restoration" -> reagentGrant(skill) != null ? Mechanism.REAGENT_GRANT : Mechanism.NON_COMBAT;
			case "Transformation" -> Mechanism.TRANSFORM;
			case "SummonCubic" -> Mechanism.CUBIC;
			case "SummonTrap", "TrapDetect", "TrapRemove", "DetectHiddenObjects" -> Mechanism.TRAP;
			case "Summon", "Unsummon" -> Mechanism.SUMMON;
			case "TriggerSkillByAvoid", "TriggerSkillByDamageDealt", "TriggerSkillByDamageReceived", "TriggerSkillBySkill" -> Mechanism.PROC;
			case "ApplySkillEffects", "CallSkill" -> Mechanism.TRIGGER_CAST;
			case "Blink", "EnemyCharge", "ThrowUp" -> Mechanism.MOVEMENT;
			case "GetAgro", "AddHate", "DeleteHate", "DeleteHateOfMe", "RandomizeHate", "TransferHate", "Distrust", "Passive" -> Mechanism.THREAT;
			case "Betray", "TargetCancel", "TargetMe", "TargetMeProbability" -> Mechanism.RETARGET;
			case "SkillTurning", "PhysicalDamageMute" -> Mechanism.INTERRUPT;
			case "BlockAction", "Confuse", "Bluff", "Disarm", "ImmobileBuff", "ImmobilePetBuff", "Petrification", "PhysicalMute", "RunAway" -> Mechanism.CONTROL;
			case "BlockAbnormalSlot", "BlockResurrection", "Invincible", "ProtectionBlessing", "ResistSkill" -> Mechanism.PROTECTION;
			case "MaxHp", "MaxCp", "AttackTrait", "DefenceTrait", "CrystalGradeModify", "CubicMastery", "EnableCloak",
				"EnlargeAbnormalSlot", "Grow", "PolearmSingleTarget", "ServitorShare", "SpiritSharing", "TalismanSlot" -> Mechanism.STAT;
			case "Hide", "SilentMove", "ChameleonRest" -> Mechanism.BUFF;
			case "Detection", "DispelAll" -> Mechanism.DISPEL;
			case "ConsumeBody" -> Mechanism.CORPSE;
			// Spoil Bomb installs a timed combat effect alongside the ordinary spoil ownership mark.
			case "Spoil" -> skill.getId() == 537 && skill.hasEffects(EffectScope.END) ? Mechanism.DEBUFF : Mechanism.NON_COMBAT;
			case "Relax", "FakeDeath" -> Mechanism.TOGGLE_UPKEEP;
			case "SummonAgathion", "UnsummonAgathion" -> Mechanism.AGATHION_STATE;
			case "TrainBeast" -> Mechanism.PET;
			case "Escape", "Teleport", "CallParty", "CallPc", "ClanGate", "SetSkill",
				"Flag", "HeadquarterCreate", "OutpostCreate", "OutpostDestroy", "OpenDoor", "Ride", "TakeCastle", "TakeFort",
				"TakeFortStart", "TakeTerritoryFlag", "FlipBlock", "BlockParty" -> Mechanism.EXTERNAL_WORLD;
			case "Harvesting", "Fishing", "ChangeFishingMastery", "Pumping", "Reeling", "Sow", "Sweeper",
				"ConvertItem", "OpenChest", "OpenCommonRecipeBook", "OpenDwarfRecipeBook", "RestorationRandom",
				"ChangeFace", "ChangeHairColor", "ChangeHairStyle", "GiveRecommendation", "GiveSp", "Lucky", "Recovery",
				"VitalityPointUp", "BlockChat" -> Mechanism.NON_COMBAT;
			default -> byType(effect.getEffectType(), stats);
		};
	}

	private static Mechanism byType(EffectType type, List<String> stats)
	{
		return switch (type)
		{
			case PHYSICAL_ATTACK, PHYSICAL_ATTACK_HP_LINK -> Mechanism.PHYSICAL_DAMAGE;
			case MAGICAL_ATTACK, DEATH_LINK -> Mechanism.MAGICAL_DAMAGE;
			case HP_DRAIN -> Mechanism.DRAIN;
			case DMG_OVER_TIME, DMG_OVER_TIME_PERCENT -> Mechanism.PERIODIC_DAMAGE;
			case HEAL -> Mechanism.HEAL;
			case REBALANCE_HP -> Mechanism.HP_BALANCE;
			case CPHEAL -> Mechanism.CP_HEAL;
			case MANAHEAL_BY_LEVEL, MANAHEAL_PERCENT -> Mechanism.MP_HEAL;
			case DISPEL, DISPEL_BY_SLOT -> Mechanism.DISPEL;
			case STEAL_ABNORMAL -> Mechanism.STEAL;
			case RESURRECTION, RESURRECTION_SPECIAL -> Mechanism.REVIVE;
			case AGGRESSION, HATE -> Mechanism.THREAT;
			case FEAR, MUTE, PARALYZE, ROOT, SLEEP, STUN -> Mechanism.CONTROL;
			case DEBUFF -> Mechanism.DEBUFF;
			case BUFF -> stats.isEmpty() || statMechanism(stats) == Mechanism.STAT ? Mechanism.BUFF : statMechanism(stats);
			case NOBLESSE_BLESSING -> Mechanism.PROTECTION;
			case SUMMON, SUMMON_NPC -> Mechanism.SUMMON;
			case SUMMON_PET -> Mechanism.PET;
			case TELEPORT_TO_TARGET -> Mechanism.MOVEMENT;
			case TELEPORT -> Mechanism.EXTERNAL_WORLD;
			case FAKE_DEATH, RELAXING -> Mechanism.TOGGLE_UPKEEP;
			case FISHING, FISHING_START, CHARM_OF_LUCK, CHAT_BLOCK, NEVITS_HOURGLASS, REFUEL_AIRSHIP -> Mechanism.NON_COMBAT;
			case NONE -> stats.isEmpty() ? Mechanism.NO_MEASURED_HANDLER : statMechanism(stats);
		};
	}
}
