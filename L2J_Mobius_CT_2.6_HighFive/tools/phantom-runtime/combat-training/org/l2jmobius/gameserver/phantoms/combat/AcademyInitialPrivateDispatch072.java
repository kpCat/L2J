package org.l2jmobius.gameserver.phantoms.combat;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.handler.EffectHandler;
import org.l2jmobius.gameserver.handler.ITargetTypeHandler;
import org.l2jmobius.gameserver.handler.TargetHandler;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace.Atom;
import org.l2jmobius.gameserver.model.actor.PailakaPowderKeg;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Result;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.player.AcademyEquipment066;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;
import org.l2jmobius.gameserver.scripting.engine.ScriptExecutor;

/** Reuses the actual fixture predicates of isolated stock executors. */
final class AcademyInitialPrivateDispatch072
{
	static final String VERSION = "ACADEMY_PRIVATE_DISPATCH/1";
	static final String STOCK_GUARD = "ACADEMY_STOCK_TARGET_GUARD/1";
	static final String MATCHED = "NATIVE_PRIVATE_DISPATCH_WITNESSED";
	private static final String UNLOCKABLE = "handlers.skill.targets.Unlockable";

	enum Route
	{
		CHEST("OpenChest", "OpenDoor"),
		LOCKPICK("OpenDoor", "OpenChest"),
		INSTANCE_KEY("OpenDoor", "OpenChest"),
		EQUIPPED_ESCAPE("Escape", ""),
		NPC_TEMPLATE_ELEMENT("Intrinsic", ""),
		STOCK_EVENT("Intrinsic", ""),
		STOCK_SPOIL("Spoil", ""),
		STOCK_WEAPON_CONVERSION("ConvertItem", ""),
		STOCK_CORPSE_CLAIM("Sweeper", ""),
		STOCK_EMPTY_CORPSE_CLAIM("Sweeper", ""),
		STOCK_SPOIL_NO_MONSTER("", "Spoil"),
		CALL_FRIEND_REQUEST("CallPc", ""),
		EMPTY_PARTY_CALL("", "CallParty"),
		FIXED_PET_RECALL("Teleport", "");

		final String binding;
		final String inactiveBinding;

		Route(String binding, String inactiveBinding)
		{
			this.binding = binding;
			this.inactiveBinding = inactiveBinding;
		}

		boolean needsDispatchWitness() { return this != STOCK_SPOIL_NO_MONSTER && this != EMPTY_PARTY_CALL; }

		boolean witnesses(Atom atom)
		{
			return switch (this)
			{
				case CHEST -> atom.handler().equals(binding)
					&& Set.of("CHEST_OPEN_HP", "CHEST_HATE", "CHEST_KEYS_MISSING").contains(atom.operation());
				case LOCKPICK, INSTANCE_KEY -> atom.handler().equals(binding) && atom.operation().equals("DOOR_UNLOCK");
				case EQUIPPED_ESCAPE -> atom.handler().equals("Cast") && atom.operation().equals("ESCAPE_TIME_MS") && atom.after() > 0;
				case NPC_TEMPLATE_ELEMENT -> atom.handler().equals("NpcTemplateElement") && atom.operation().equals("ATTRIBUTE_FACTOR");
				case STOCK_EVENT -> atom.ordinal() == -1 && atom.scope().equals("INTRINSIC") && !atom.handler().equals("Cast");
				// A resisted trial still entered the stock handler. The quantitative gate reads its outcome separately.
				case STOCK_SPOIL -> atom.handler().equals(binding) && atom.scope().equals("GENERAL") && atom.before() == 0
					&& (atom.operation().equals("SPOIL_MARK") && atom.after() == 1 || atom.phase().equals("TRIAL")
						&& atom.operation().equals("INSTANT_RESIST") && (atom.after() == 0 || atom.after() == 1));
				case STOCK_WEAPON_CONVERSION -> AcademyInitialInventory072.Transaction.CONVERSION.witnesses(atom);
				case STOCK_CORPSE_CLAIM -> AcademyInitialInventory072.Transaction.SWEEP.witnesses(atom);
				case STOCK_EMPTY_CORPSE_CLAIM -> AcademyInitialInventory072.Transaction.EMPTY_SWEEP.witnesses(atom);
				case CALL_FRIEND_REQUEST -> atom.handler().equals(binding) && atom.phase().equals("TRIAL")
					&& atom.operation().equals("CALL_REQUEST") && atom.before() == 0 && (atom.after() == 0 || atom.after() == 1);
				case FIXED_PET_RECALL -> atom.handler().equals(binding) && atom.phase().equals("INSTANT")
					&& atom.operation().equals("FIXED_RECALL_ARRIVAL") && atom.before() == 0 && atom.after() == 1;
				case STOCK_SPOIL_NO_MONSTER, EMPTY_PARTY_CALL -> false;
			};
		}
	}

	record Boundary(Route route, String stockRefusal, String event)
	{
		Boundary(Route route, String stockRefusal) { this(route, stockRefusal, ""); }

		String family() { return route.name() + (event.isEmpty() ? "" : "/" + event); }

		String contract() { return VERSION + "/" + family(); }

		boolean witnesses(Atom atom)
		{
			if (!route.witnesses(atom)) { return false; }
			if (route == Route.STOCK_EVENT && event.equals("SUMMON_OWNER_THREAT"))
			{
				return atom.handler().equals("SearchingMaster") && atom.phase().equals("OBSERVE")
					&& atom.operation().equals("OWNER_PRESSURE") && atom.targetId() == atom.ownerId()
					&& atom.before() == 0 && atom.after() == 1;
			}
			return route != Route.NPC_TEMPLATE_ELEMENT || atom.ordinal() == -1 && atom.scope().equals("INTRINSIC")
				&& atom.phase().equals("PAIRED") && atom.before() > 0 && atom.after() > 0
				&& Double.isFinite(atom.before()) && Double.isFinite(atom.after());
		}
	}

	static boolean permitsEventReserve(String contract)
	{
		final String events = VERSION + "/" + Route.STOCK_EVENT + "/";
		return contract.equals(events + "FIELD_LURE") || contract.equals(events + "FIELD_AI_CAST");
	}

	static void loadStockTargetGuard(Path game) throws Exception
	{
		if (TargetHandler.getInstance().getHandler(TargetType.UNLOCKABLE) != null) { return; }
		StockCombatTrainingCapture.requireDatabaseFree();
		final var source = AcademyCampaign.plain(game.resolve("data/scripts/handlers/skill/targets/Unlockable.java"));
		final var failures = new ScriptExecutor().executeScripts(List.of(source));
		if (!failures.isEmpty()) { throw new IllegalStateException("ACADEMY_UNLOCKABLE_TARGET_COMPILATION", failures.values().iterator().next()); }
		final var loader = EffectHandler.getInstance().getHandler("Heal").getClassLoader();
		final var handler = loader.loadClass(UNLOCKABLE).asSubclass(ITargetTypeHandler.class).getConstructor().newInstance();
		TargetHandler.getInstance().registerHandler(handler);
	}

	static Boundary boundary(Objective objective, Recipe recipe, Skill skill)
	{
		final var setup = recipe.setup();
		if (skill == null || setup == null || !objective.component()
			|| !objective.selector().isEmpty() || !objective.matchesFixture(recipe)) { return null; }
		if (!objective.linkedSource().isEmpty())
		{
			return AcademyInitialRecall072.supports(objective, recipe, skill) ? new Boundary(Route.FIXED_PET_RECALL, "") : null;
		}
		final var gate = AcademyPaganKeys068.gate(setup.encounter());
		if (gate != null && gate.owns(skill, objective.itemId())) { return new Boundary(Route.INSTANCE_KEY, ""); }
		if (objective.itemId() != 0) { return null; }
		if (AcademyChestUnlock068.isEncounter(setup.encounter()) || AcademyDoorUnlock068.isEncounter(setup.encounter()))
		{
			if (skill.getId() == 3155 && AcademyEquipment066.optionGrant(setup.left().getFirst().gear(), skill) == null) { return null; }
			if (AcademyChestUnlock068.isEncounter(setup.encounter()) && AcademyChestUnlock068.supports(skill)) { return new Boundary(Route.CHEST, ""); }
			return AcademyDoorUnlock068.supports(skill) ? new Boundary(Route.LOCKPICK, "") : null;
		}
		if (AcademyEquippedEscape068.admits(setup, skill)) { return new Boundary(Route.EQUIPPED_ESCAPE, ""); }
		final var transaction = AcademyInitialInventory072.transaction(recipe, skill);
		if (transaction != null)
		{
			final var route = switch (transaction)
			{
				case CONVERSION -> Route.STOCK_WEAPON_CONVERSION;
				case SWEEP -> Route.STOCK_CORPSE_CLAIM;
				case EMPTY_SWEEP -> Route.STOCK_EMPTY_CORPSE_CLAIM;
			};
			return new Boundary(route, "");
		}
		final var cast = setup.npcCast();
		if (cast != null && cast.recipient() >= 0 && cast.id() == skill.getId() && cast.rank() == skill.getLevel()
			&& !cast.fieldSupport() && !cast.absorbProbe() && cast.reflectWeapon() == null && AcademyNpcElement068.annotation(skill))
		{
			final var source = NpcData.getInstance().getTemplate(setup.npcs().get(cast.source()).id());
			if (source != null && source.getSkills().get(skill.getId()) == skill && AcademyNpcElement068.strength(source, skill) > 0
				&& AcademyNpcElement068.gear(skill).equals(setup.left().get(cast.recipient()).gear()))
			{ return new Boundary(Route.NPC_TEMPLATE_ELEMENT, ""); }
		}
		final var bindings = AcademyMechanics.bindings(skill);
		if (bindings.stream().anyMatch(binding -> binding.handler().equals("Intrinsic") && !binding.researchable()))
		{
			final String event = stockEvent(recipe, skill);
			if (!event.isEmpty()) { return new Boundary(Route.STOCK_EVENT, "", event); }
			if (cast != null && setup.npcs().size() == 1 && AcademySummonThreat068.designated(recipe, skill))
			{
				final var template = NpcData.getInstance().getTemplate(setup.npcs().getFirst().id());
				// AttackableAI requires the exact passive in the native template as well as the live skill book.
				if (template != null && !template.getSkills().containsKey(skill.getId()))
				{ return new Boundary(null, STOCK_GUARD + "/NPC_TEMPLATE_WITHOUT_OWNER_REDIRECT"); }
			}
		}
		if (!AcademyInitialComposition072.ordinaryScene(setup)) { return null; }
		final var call = callRoute(recipe, skill);
		if (call != null) { return new Boundary(call, ""); }
		final var unlock = TargetHandler.getInstance().getHandler(TargetType.UNLOCKABLE);
		if (skill.getTargetType() == TargetType.UNLOCKABLE && unlock != null
			&& unlock.getClass().getName().equals(UNLOCKABLE)
			&& setup.npcs().stream().allMatch(npc ->
			{
				final var template = NpcData.getInstance().getTemplate(npc.id());
				return template != null && !template.isType("Chest");
			}))
		{ return new Boundary(null, STOCK_GUARD + "/UNLOCKABLE_WITHOUT_DOOR_OR_CHEST"); }
		if (objective.domain() == 'p' && skill.getTargetType() == TargetType.ONE && !setup.right().isEmpty())
		{
			if (bindings.stream().anyMatch(b -> b.handler().equals("Spoil"))
				&& bindings.stream().allMatch(b -> b.handler().equals("Spoil") || b.handler().equals("EffectPoint")))
			{ return new Boundary(null, STOCK_GUARD + "/SPOIL_WITHOUT_MONSTER_TARGET"); }
		}
		final var spoil = stockSpoilRoute(recipe, skill);
		return spoil == null ? null : new Boundary(spoil, "");
	}

	static Route callRoute(Recipe recipe, Skill skill)
	{
		final var setup = recipe.setup();
		if (skill == null || setup == null || !AcademyInitialComposition072.ordinaryScene(setup)
			|| !setup.right().isEmpty() || setup.npcs().size() != 1 || !skill.hasEffects(EffectScope.GENERAL)
			|| skill.getEffects(EffectScope.GENERAL).size() != 1) { return null; }
		final var effect = skill.getEffects(EffectScope.GENERAL).getFirst();
		if (setup.left().size() == 2 && skill.getTargetType() == TargetType.ONE && stockCall(effect, "CallPc"))
		{ return Route.CALL_FRIEND_REQUEST; }
		return setup.left().size() == 1 && skill.getTargetType() == TargetType.SELF && stockCall(effect, "CallParty")
			? Route.EMPTY_PARTY_CALL : null;
	}

	private static boolean stockCall(org.l2jmobius.gameserver.model.effects.AbstractEffect effect, String handler)
	{
		return effect.isInstant() && effect.getClass() == EffectHandler.getInstance().getHandler(handler)
			&& effect.getClass().getName().equals("handlers.skill.effects." + handler);
	}

	static Route stockSpoilRoute(Recipe recipe, Skill skill)
	{
		final var setup = recipe.setup();
		if (setup == null || !AcademyInitialRoll072.stockSpoil(skill) || !AcademyInitialComposition072.ordinaryScene(setup)) { return null; }
		if (!setup.right().isEmpty() && setup.npcs().isEmpty()) { return Route.STOCK_SPOIL_NO_MONSTER; }
		if (!setup.right().isEmpty() || setup.npcs().isEmpty()) { return null; }
		return setup.npcs().stream().allMatch(npc ->
		{
			final var template = NpcData.getInstance().getTemplate(npc.id());
			return template != null && template.isTargetable() && (template.isType("Monster")
				|| template.isType("RaidBoss") && setup.encounter().equals("raid:stock"));
		}) ? Route.STOCK_SPOIL : null;
	}

	private static String stockEvent(Recipe recipe, Skill skill)
	{
		final var setup = recipe.setup();
		final var cast = setup.npcCast();
		if (cast != null)
		{
			if (cast.id() != skill.getId() || cast.rank() != skill.getLevel() || cast.reflectWeapon() != null
				|| cast.absorbProbe() || cast.fieldSupport()) { return ""; }
			final var template = NpcData.getInstance().getTemplate(setup.npcs().get(cast.source()).id());
			if (template == null) { return ""; }
			if (AcademyQuietField068.exercise(setup) && AcademyQuietField068.supplies(template, skill)) { return "FIELD_AI_CAST"; }
			if (AcademySummonThreat068.designated(recipe, skill) && template.getSkills().get(skill.getId()) == skill)
			{ return "SUMMON_OWNER_THREAT"; }
			if (AcademyMushroom068.stockSource(recipe, skill, template)) { return "FIELD_LURE"; }
			if (template.isType("RaidBoss"))
			{
				if (AcademyRaidReinforcement068.periodicSource(recipe, skill, template)) { return "RAID_PERIODIC_WAVE"; }
				if (AcademyRaidReinforcement068.reinforcementSource(recipe, skill, template.getId())) { return "RAID_REINFORCEMENT"; }
			}
			return "";
		}
		if (AcademyGustavWindow068.admits(setup, skill)) { return "LOW_HP_SELF_CAST"; }
		if (AcademyPailakaDragon068.admits(setup, skill)) { return "DRAGON_OPENING"; }
		if (AcademyPailakaPowderKeg068.template(setup.encounter()) > 0 && skill == PailakaPowderKeg.rank()
			&& AcademyPailakaPowderKeg068.roster(setup.left(), setup.npcs())) { return "POWDER_KEG"; }
		if (setup.pairedRaidRecovery() && AcademyRaidPairRecovery068.rank(skill)) { return "RAID_PAIR_RECOVERY"; }
		final var chamber = AcademyChamberTreasure068.stage(setup.encounter());
		return chamber != null && skill == chamber.rank() && AcademyChamberTreasure068.roster(chamber, setup.left(), setup.npcs())
			? "TREASURE_PEER_EVENT" : "";
	}

	static String assess(Objective objective, Recipe recipe, String contract, Result result)
	{
		final var boundary = boundary(objective, recipe, AcademyMechanisticModel.rank(objective.first(), objective.firstRank()));
		if (boundary == null || boundary.route() == null || !boundary.contract().equals(contract)) { return "WRONG_PRIVATE_DISPATCH"; }
		if (!result.outcome().equals("MEASURED")) { return result.outcome(); }
		final var opening = result.opening();
		final var metrics = result.metrics();
		if (opening == null || opening.compared() || opening.skillId() != objective.first()
			|| !AcademyKnowledge.validComponentContext(opening.relation())) { return "PRIVATE_DISPATCH_UNATTRIBUTED"; }
		final double owner = metrics.getOrDefault("primitiveOwnerId", -1d), epoch = metrics.getOrDefault("primitiveOwnerEpoch", -1d);
		final double source = metrics.getOrDefault("primitiveSourceId", -1d), instance = metrics.getOrDefault("primitiveInstanceId", -1d);
		final double target = metrics.getOrDefault("primitiveTargetId", -1d);
		if (!(owner > 0 && source > 0 && epoch > 0 && instance > 0)) { return "PRIVATE_DISPATCH_UNATTRIBUTED"; }
		if (result.atoms().stream().anyMatch(atom -> atom.skillId() == objective.first() && atom.rank() == objective.firstRank()
			&& atom.ownerId() == owner && atom.sourceId() == source && atom.ownerEpoch() == epoch && atom.instanceId() == instance
			&& (boundary.route() != Route.STOCK_SPOIL && boundary.route() != Route.CALL_FRIEND_REQUEST || atom.targetId() == target)
			&& (boundary.route() != Route.STOCK_CORPSE_CLAIM && boundary.route() != Route.STOCK_EMPTY_CORPSE_CLAIM || atom.targetId() == target
				|| result.recipients().get(atom.targetId()) == AcademyCampaign.Recipient.SECONDARY_ENEMY)
			&& boundary.witnesses(atom))) { return MATCHED; }
		return "PRIVATE_DISPATCH_UNATTRIBUTED";
	}

	private AcademyInitialPrivateDispatch072() { }
}
