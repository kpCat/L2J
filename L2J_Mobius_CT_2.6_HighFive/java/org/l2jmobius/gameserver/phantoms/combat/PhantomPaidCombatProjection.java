package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.config.custom.ClassBalanceConfig;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.handler.ItemHandler;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.item.EtcItem;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.item.type.ActionType;
import org.l2jmobius.gameserver.model.item.type.CrystalType;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.model.stats.Stat;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScalarTraining.BasicProfile;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScalarTraining.Fixture;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScalarTraining.Move;
import org.l2jmobius.gameserver.phantoms.player.PhantomNativeWorkScope;

/** Shared 053 mechanical facts and the live, finite-reserve admission for those facts. */
final class PhantomPaidCombatProjection
{
	static final String MODEL = "solo-scalar-paid/053/1";
	private static final int INITIAL_USES = 4;
	private static final int MAX_INVENTORY = 256;
	private static final int MAX_BOOK = 256;

	enum Refusal { DEADLINE, SCENE, BAND, MECHANICS, ACTION_POLICY, SHOT_AUTO, SHOT_PRECHARGED, SHOT_OWNER, SHOT_STOCK, SHOT_RESERVE, CHANGED }
	record Capture(Refusal refusal, Context context) { }
	record Position(int x, int y, int z, int heading) { }
	record Channel(DirectShot mode, Item item, int cost, long count)
	{
		int id() { return item == null ? 0 : item.getId(); }
	}
	record Context(PhantomShotSimIndex.Key key, List<PhantomCombatKnowledge.Skill> actions, Item weapon,
		Channel physical, Channel magic, Set<Integer> magicActions, double hp, double mp, Position actorPosition, Position targetPosition,
		PhantomReserveShots055.Regime reserve)
	{
		Channel channel(int actionId) { return magicActions.contains(actionId) ? magic : physical; }
	}
	record Reserve(int item, int price, int count, boolean charged) { }
	record Damage(int normal, int critical, int partial, int failed, long cast) { }
	record PaidAction(Move move, boolean basic, boolean magic, DirectShot charge, double crit, double avoid, int magicSuccess,
		boolean partial, int reuse, Map<DirectShot, Damage> damage)
	{
		PaidAction { damage = Map.copyOf(damage); }
	}
	record Mechanics(Map<Integer, PaidAction> actions, Map<DirectShot, Reserve> stock, Map<DirectShot, String> gaps,
		Map<String, String> actionGaps, String fingerprint)
	{
		Mechanics
		{
			actions = Map.copyOf(actions);
			stock = Map.copyOf(stock);
			gaps = Map.copyOf(gaps);
			actionGaps = Map.copyOf(actionGaps);
		}
	}

	private record ShotKey(DirectShot mode, CrystalType grade) { }
	private static final Channel NONE = new Channel(DirectShot.NONE, null, 0, 0);

	private PhantomPaidCombatProjection() { }

	static Capture captureLive(PhantomCombatScenarioGenerator generator, Player player, Monster target, long deadline)
	{
		return captureLive(generator, player, target, deadline, false);
	}

	static Capture captureLive(PhantomCombatScenarioGenerator generator, Player player, Monster target, long deadline, boolean reserveModel)
	{
		if (expired(deadline)) { return refused(Refusal.DEADLINE); }
		final var owner = player.getNativeWorkOwner();
		final var held = player.getActiveWeaponInstance();
		final var weapon = player.getActiveWeaponItem();
		if (owner == null || !owner.isCurrent() || owner.sealed() || owner.player() != player || held == null || weapon == null
			|| held.getTemplate() != weapon || weapon.isRange() || player.isInParty() || player.hasSummon() || !player.getCubics().isEmpty()
			|| player.isInOlympiadMode() || player.isGM() || player.isFakePlayer() || player.isTransformed()
			|| target.isRaid() || target.isChampion() || target.isQuestMonster() || target.isMinion() || target.isRaidMinion()
			|| target.hasMinions() || target.getLeader() != null || !target.isMortal() || !target.isTargetable() || target.isInvul()
			|| activeEffects(player, target))
		{ return refused(Refusal.SCENE); }
		if (!reserveModel && !player.getAutoSoulShot().isEmpty()) { return refused(Refusal.SHOT_AUTO); }
		if (!reserveModel && PlayerNativeEvidence.directShotFlags(held) != 0) { return refused(Refusal.SHOT_PRECHARGED); }
		if (!ready(player, target, 0, reserveModel)) { return refused(Refusal.SCENE); }
		final boolean prepares = owner.requiresOffensiveShots();
		if ((prepares || reserveModel) && (!(owner instanceof PhantomNativeWorkScope) || !owner.nativeObservationHealthy()
			|| player.getInventory().getSize() > MAX_INVENTORY))
		{ return refused(Refusal.SHOT_OWNER); }

		final double hp = player.getCurrentHp(), mp = player.getCurrentMp();
		final var bands = PhantomShotSimIndex.bands(hp, player.getMaxHp(), mp, player.getMaxMp());
		if (bands == null) { return refused(Refusal.BAND); }
		final var actorPosition = new Position(player.getX(), player.getY(), player.getZ(), player.getHeading());
		final var targetPosition = new Position(target.getX(), target.getY(), target.getZ(), target.getHeading());
		final Fixture scalar;
		final Mechanics facts;
		try
		{
			scalar = PhantomCombatScalarTraining.projectGraded(generator, player, target, deadline, reserveModel);
			facts = mechanical(player, target, scalar, deadline, reserveModel);
		}
		catch (IllegalArgumentException | ArithmeticException unsupported)
		{
			return refused(expired(deadline) ? Refusal.DEADLINE : Refusal.MECHANICS);
		}
		if (facts.actions().size() < 2 || facts.actions().size() > 64) { return refused(Refusal.ACTION_POLICY); }
		final var ordered = new TreeMap<>(facts.actions()).values();
		for (var action : ordered)
		{
			if (expired(deadline)) { return refused(Refusal.DEADLINE); }
			if (action.move().id() > 0 && (action.charge() == DirectShot.NONE || !ready(player, target, action.move().id(), reserveModel)))
			{ return refused(Refusal.ACTION_POLICY); }
		}
		final String mechanics = portableFingerprint(facts.fingerprint(), player, deadline);
		if (mechanics == null) { return refused(expired(deadline) ? Refusal.DEADLINE : Refusal.ACTION_POLICY); }

		final Channel physical;
		final Channel magic;
		final PhantomReserveShots055.Regime reserve;
		if (reserveModel)
		{
			if (!PhantomReserveShots055.supported(scalar.basic().family())) { return refused(Refusal.MECHANICS); }
			reserve = PhantomReserveShots055.capture(player, held, weapon, owner, facts);
			if (reserve == null) { return refused(Refusal.SHOT_STOCK); }
			physical = NONE;
			magic = NONE;
		}
		else if (prepares)
		{
			reserve = null;
			final var physicalStock = reserve(player, weapon, facts, false);
			if (physicalStock.refusal() != null) { return refused(physicalStock.refusal()); }
			final var magicStock = reserve(player, weapon, facts, true);
			if (magicStock.refusal() != null) { return refused(magicStock.refusal()); }
			physical = physicalStock.channel();
			magic = magicStock.channel();
		}
		else
		{
			reserve = null;
			// With no native prep, active auto, or charge, inactive inventory cannot change the opening.
			physical = NONE;
			magic = NONE;
		}
		if (expired(deadline)) { return refused(Refusal.DEADLINE); }
		if (player.getActiveWeaponInstance() != held || player.getNativeWorkOwner() != owner || !owner.isCurrent() || owner.sealed()
			|| player.getTarget() != target || prepares != owner.requiresOffensiveShots() || player.getCurrentHp() != hp || player.getCurrentMp() != mp
			|| (reserve == null ? !player.getAutoSoulShot().isEmpty() || PlayerNativeEvidence.directShotFlags(held) != 0
				: !reserve.equals(PhantomReserveShots055.capture(player, held, weapon, owner, facts)))
			|| !unchanged(actorPosition, player) || !unchanged(targetPosition, target) || activeEffects(player, target)
			|| target.getCurrentHp() != target.getMaxHp() || target.getCurrentMp() != target.getMaxMp()
			|| !currentStock(player, physical) || !currentStock(player, magic))
		{ return refused(Refusal.CHANGED); }

		final var key = reserve != null ? reserve.key(scalar.actor().classId(), scalar.actor().level(), weapon.getId(), target.getId(), mechanics, bands)
			: new PhantomShotSimIndex.Key(scalar.actor().classId(), scalar.actor().level(), weapon.getId(), target.getId(),
			mechanics, physical.mode(), magic.mode(), physical.id(), physical.cost(), physical.count(), magic.id(), magic.cost(), magic.count(), bands);
		final var actions = ordered.stream().map(action -> action.move().skill()).toList();
		final var magicActions = ordered.stream().filter(PaidAction::magic).map(action -> action.move().id()).collect(Collectors.toUnmodifiableSet());
		return new Capture(null, new Context(key, actions, held, physical, magic, magicActions, hp, mp, actorPosition, targetPosition, reserve));
	}

	static boolean ready(Player player, Monster target, int skillId)
	{
		return ready(player, target, skillId, false);
	}

	static boolean ready(Player player, Monster target, int skillId, boolean reserveModel)
	{
		if (!PhantomCombatMatchedProjection.ready(player, target, skillId, reserveModel)) { return false; }
		if (skillId == 0) { return true; }
		final var skill = player.getKnownSkill(skillId);
		if (skill == null || !skill.matchesScalarWeaponConditions(player.getActiveWeaponItem()) || skill.isMagic() == skill.isPhysical()
			|| skill.isMagic() != skill.useSpiritShot() || skill.isPhysical() != skill.useSoulShot()
			|| !skill.checkCondition(player, target, false, false) || !skill.checkCondition(player, target, true, false))
		{ return false; }
		final int reuse = skill.getReuseDelay();
		final double reuseRate = skill.isStaticReuse() || skill.isStatic() ? 1
			: player.calcStat(skill.isMagic() ? Stat.MAGIC_REUSE_RATE : Stat.P_REUSE, 1, null, null);
		final int effectiveReuse = (int) ((int) (reuse * reuseRate) * ClassBalanceConfig.SKILL_REUSE_MULTIPLIERS[player.getPlayerClass().getId()]);
		final double initialMp = player.getStat().getMpInitialConsume(skill);
		final double castMp = player.getStat().getMpConsume(skill);
		return reuse == effectiveReuse && castMp + initialMp == Math.max(castMp + initialMp, skill.getMpInitialConsume() + skill.getMpConsume());
	}

	/** The 049 policy remains uncharged when native preparation cannot charge any of its actions. */
	static boolean legacyUncharged(Player player, List<PhantomCombatKnowledge.Skill> actions)
	{
		final var owner = player.getNativeWorkOwner();
		if (owner == null) { return false; }
		if (!owner.requiresOffensiveShots()) { return true; }
		final var weapon = player.getActiveWeaponItem();
		final var held = player.getActiveWeaponInstance();
		return owner instanceof PhantomNativeWorkScope && owner.isCurrent() && !owner.sealed() && owner.nativeObservationHealthy()
			&& weapon != null && held != null && held.getTemplate() == weapon && player.getInventory().getSize() <= MAX_INVENTORY
			&& player.getAutoSoulShot().isEmpty() && PlayerNativeEvidence.directShotFlags(held) == 0
			&& PhantomNativeShotControl.select(player, weapon, false) == null
			&& (!hasMagic(player, actions) || PhantomNativeShotControl.select(player, weapon, true) == null)
			&& player.getNativeWorkOwner() == owner && player.getActiveWeaponInstance() == held
			&& player.getAutoSoulShot().isEmpty() && PlayerNativeEvidence.directShotFlags(held) == 0;
	}

	private static boolean hasMagic(Player player, List<PhantomCombatKnowledge.Skill> actions)
	{
		for (var action : actions)
		{
			if (action.id() == 0) { continue; }
			final var skill = player.getKnownSkill(action.id());
			if (skill == null || skill.isMagic()) { return true; }
		}
		return false;
	}

	private record Stock(Channel channel, Refusal refusal) { }

	private static Stock reserve(Player player, Weapon weapon, Mechanics facts, boolean magic)
	{
		final var action = magic ? ActionType.SPIRITSHOT : ActionType.SOULSHOT;
		final int cost = magic ? weapon.getSpiritShotCount() : weapon.getSoulShotCount();
		final Item selected = PhantomNativeShotControl.select(player, weapon, magic);
		for (var item : player.getInventory().getItems())
		{
			if (item == selected || item.getCount() <= 0 || item.getTemplate().getDefaultAction() != action) { continue; }
			if (item.getTemplate().getCrystalTypePlus() != weapon.getCrystalTypePlus() || selected != null
				|| cost <= 0 || item.getCount() >= cost)
			{ return new Stock(null, Refusal.SHOT_STOCK); }
			return new Stock(null, Refusal.SHOT_RESERVE);
		}
		if (selected == null) { return new Stock(NONE, null); }

		final var shot = selected.getEtcItem();
		final var handler = ItemHandler.getInstance().getHandler(shot);
		final long count = selected.getCount();
		if (handler == null || shot != ItemData.getInstance().getTemplate(selected.getId()) || !shot.isStackable()
			|| selected.getOwnerId() != player.getObjectId() || player.getInventory().getItemByItemId(selected.getId()) != selected
			|| !player.getInventory().canManipulateWithItemId(selected.getId())
			|| shot.getCrystalTypePlus() != weapon.getCrystalTypePlus())
		{ return new Stock(null, Refusal.SHOT_STOCK); }
		final var mode = switch (handler.getClass().getName())
		{
			case "handlers.items.SoulShots" -> DirectShot.SS;
			case "handlers.items.SpiritShot" -> DirectShot.SPS;
			case "handlers.items.BlessedSpiritShot" -> DirectShot.BSS;
			default -> DirectShot.NONE;
		};
		final var source = facts.stock().get(mode);
		if (source == null || source.item() != selected.getId() || source.price() != cost
			|| magic != isMagic(mode) || magic && (mode == DirectShot.BSS) != shot.isBlessed()
			|| facts.actions().values().stream().noneMatch(model -> model.damage().containsKey(mode)))
		{ return new Stock(null, Refusal.SHOT_STOCK); }
		if (source.count() != count) { return new Stock(null, Refusal.SHOT_RESERVE); }
		return new Stock(new Channel(mode, selected, cost, count), null);
	}

	private static boolean currentStock(Player player, Channel channel)
	{
		return channel.item() == null || player.getInventory().getItemByItemId(channel.id()) == channel.item()
			&& channel.item().getCount() == channel.count();
	}

	private static boolean activeEffects(Player player, Monster target)
	{
		return player.getEffectList().getEffects().stream().anyMatch(info -> info.isInUse())
			|| target.getEffectList().getEffects().stream().anyMatch(info -> info.isInUse());
	}

	private static boolean unchanged(Position position, org.l2jmobius.gameserver.model.actor.Creature actor)
	{
		return position.x() == actor.getX() && position.y() == actor.getY() && position.z() == actor.getZ() && position.heading() == actor.getHeading();
	}

	private static boolean expired(long deadline) { return deadline != 0 && System.nanoTime() - deadline >= 0; }
	private static Capture refused(Refusal refusal) { return new Capture(refusal, null); }

	static String portableFingerprint(String historicalFingerprint, Player player)
	{
		return portableFingerprint(historicalFingerprint, player, 0);
	}

	private static String portableFingerprint(String historicalFingerprint, Player player, long deadline)
	{
		final var book = player.getSkills();
		if (book.size() > MAX_BOOK) { return null; }
		final var ranks = new TreeMap<Integer, Integer>();
		for (var entry : book.entrySet())
		{
			final var skill = entry.getValue();
			if (expired(deadline) || skill == null || entry.getKey() != skill.getId()
				|| skill != SkillData.getInstance().getSkill(skill.getId(), skill.getLevel()))
			{ return null; }
			ranks.put(skill.getId(), skill.getLevel());
		}
		if (ranks.size() != book.size()) { return null; }
		return digest("combat-sim-shot-portability/054/1\n" + historicalFingerprint + "\n" + ranks + "\n"
			+ Double.toHexString(player.calcStat(Stat.RANDOM_DAMAGE, 0, null, null)));
	}

	private static final class StockItems
	{
		private static final Map<ShotKey, EtcItem> SHOTS = load();

		private static Map<ShotKey, EtcItem> load()
		{
			final var shots = new java.util.HashMap<ShotKey, EtcItem>();
			for (var template : ItemData.getInstance().getAllItems())
			{
				if (!(template instanceof EtcItem item) || !item.isStackable() || item.getSkills() == null || item.getSkills().length == 0) { continue; }
				for (var mode : List.of(DirectShot.SS, DirectShot.SPS, DirectShot.BSS))
				{
					final ActionType expected = isMagic(mode) ? ActionType.SPIRITSHOT : ActionType.SOULSHOT;
					if (item.getDefaultAction() == expected && handlerName(mode).equals(item.getHandlerName()))
					{ shots.merge(new ShotKey(mode, item.getCrystalTypePlus()), item, (a, b) -> a.getId() <= b.getId() ? a : b); }
				}
			}
			return Map.copyOf(shots);
		}
	}

	/** Called off tick by the publication owner, before the live path can use its generation. */
	static void warmStock()
	{
		if (StockItems.SHOTS.isEmpty()) { throw new IllegalStateException("PAID_SIM_STOCK_CATALOG_EMPTY"); }
	}

	private static boolean isMagic(DirectShot mode) { return mode == DirectShot.SPS || mode == DirectShot.BSS; }

	private static String handlerName(DirectShot mode)
	{
		return switch (mode)
		{
			case SS -> "SoulShots";
			case SPS -> "SpiritShot";
			case BSS -> "BlessedSpiritShot";
			case NONE -> "";
		};
	}

	static Mechanics mechanical(Player player, Monster target, Fixture scalar, long deadline)
	{
		return mechanical(player, target, scalar, deadline, false);
	}

	static Mechanics mechanical(Player player, Monster target, Fixture scalar, long deadline, boolean neutralShots)
	{
		final var weapon = player.getActiveWeaponItem();
		final var stock = new EnumMap<DirectShot, Reserve>(DirectShot.class);
		final var gaps = new EnumMap<DirectShot, String>(DirectShot.class);
		for (var mode : List.of(DirectShot.SS, DirectShot.SPS, DirectShot.BSS))
		{
			final int price = isMagic(mode) ? weapon.getSpiritShotCount() : weapon.getSoulShotCount();
			final String reason;
			if (scalar.basic().family() == WeaponType.BOW) { reason = "CHARGED_RANGED_UNVERIFIED"; }
			else if (price <= 0) { reason = "NATIVE_NO_CHARGE_COST"; }
			else if (mode == DirectShot.SS && weapon.getReducedSoulShot() > 0 && weapon.getReducedSoulShotChance() > 0)
			{ reason = "RANDOM_SS_COST_UNSUPPORTED"; }
			else
			{
				final var item = StockItems.SHOTS.get(new ShotKey(mode, weapon.getCrystalTypePlus()));
				if (item != null)
				{
					stock.put(mode, new Reserve(item.getId(), price, Math.multiplyExact(price, INITIAL_USES), false));
					continue;
				}
				reason = "NO_STOCK_ITEM_WITH_EXACT_HANDLER_GRADE";
			}
			gaps.put(mode, reason);
		}
		final var actions = new TreeMap<Integer, PaidAction>();
		final var actionGaps = new TreeMap<String, String>();
		final int skillCount = scalar.skills().size();
		for (int index = -1; index < skillCount; index++)
		{
			if (expired(deadline)) { throw new IllegalArgumentException("PAID_SIM_PROJECTION_DEADLINE"); }
			final Move move = scalar.move(index);
			final Skill skill = index < 0 ? null : player.getKnownSkill(move.id());
			if (index >= 0 && skill == null) { throw new IllegalArgumentException("PAID_SIM_PROJECTION_BOOK_CHANGED"); }
			if (skill != null && (skill.isSuicideAttack() || skill.isMagic() != skill.useSpiritShot() || skill.isPhysical() != skill.useSoulShot()))
			{
				actionGaps.put(move.id() + "/" + move.skill().rank(), "UNSUPPORTED_SHOT_ACTIVATION_OR_SELF_COST");
				continue;
			}
			actions.put(move.id(), action(player, target, move, scalar.basic(), skill, stock, neutralShots));
		}
		for (var mode : stock.keySet())
		{
			if (actions.values().stream().noneMatch(action -> action.damage().containsKey(mode)))
			{ gaps.put(mode, "NO_SUPPORTED_ACTION_FOR_STOCK_CHARGE"); }
		}
		final var actionProof = new StringBuilder();
		actions.forEach((id, action) -> actionProof.append(id).append('/').append(action.crit()).append('/').append(action.avoid())
			.append('/').append(action.magicSuccess()).append('/').append(action.partial()).append('/').append(action.reuse())
			.append('/').append(new TreeMap<>(action.damage())).append('\n'));
		// Keep the original field order and record spellings. Actual 053 recapture checks these sealed bytes.
		return new Mechanics(actions, stock, gaps, actionGaps,
			digest((neutralShots ? PhantomReserveShots055.MODEL : MODEL) + "\n" + (neutralShots ? scalar.reserveFingerprint() : scalar.fingerprint())
				+ "\n" + stock + "\n" + gaps + "\n" + actionGaps + "\n" + actionProof));
	}

	private static PaidAction action(Player player, Monster target, Move move, BasicProfile basic, Skill skill, Map<DirectShot, Reserve> stock, boolean neutralShots)
	{
		final boolean ordinary = skill == null;
		final boolean magic = !ordinary && skill.isMagic();
		final DirectShot charge = ordinary || skill.useSoulShot() ? DirectShot.SS : skill.useSpiritShot() && magic ? DirectShot.SPS : DirectShot.NONE;
		final double crit = ordinary ? basic.criticalRate() : magic ? player.getMCriticalHit(target, skill)
			: skill.getBaseCritRate() > 0 ? Formulas.physicalCriticalRate(player, target, skill) : 0;
		final double avoid = ordinary || magic || skill.isDebuff() ? 0 : target.calcStat(Stat.P_SKILL_EVASION, 0, null, skill);
		final int success = magic && PlayerConfig.ALT_GAME_MAGICFAILURES ? Formulas.magicSuccessRate(player, target, skill) : 100;
		final var states = new EnumMap<DirectShot, Damage>(DirectShot.class);
		states.put(DirectShot.NONE, damage(player, target, move, basic, skill, DirectShot.NONE, neutralShots));
		if (charge == DirectShot.SS && stock.containsKey(DirectShot.SS)) { states.put(DirectShot.SS, damage(player, target, move, basic, skill, DirectShot.SS, neutralShots)); }
		if (charge == DirectShot.SPS)
		{
			for (var mode : List.of(DirectShot.SPS, DirectShot.BSS))
			{
				if (stock.containsKey(mode)) { states.put(mode, damage(player, target, move, basic, skill, mode, neutralShots)); }
			}
		}
		return new PaidAction(move, ordinary, magic, charge, crit, avoid, success, target.getLevel() - player.getLevel() <= 9,
			ordinary ? 0 : skill.getReuseDelay(), states);
	}

	private static Damage damage(Player player, Monster target, Move move, BasicProfile basic, Skill skill, DirectShot mode, boolean neutralShots)
	{
		if (skill == null && mode == DirectShot.NONE)
		{ return new Damage((int) basic.damage(), (int) basic.criticalDamage(), 0, 0, move.cycle().castMillis()); }
		if (skill == null || !skill.isMagic())
		{
			return new Damage((int) Formulas.calcTrainingPhysicalDamage(player, target, skill, false, mode == DirectShot.SS),
				(int) Formulas.calcTrainingPhysicalDamage(player, target, skill, true, mode == DirectShot.SS), 0, 0,
				skill == null ? move.cycle().castMillis() : player.calculateSkillCastTime(skill));
		}
		final boolean sps = mode == DirectShot.SPS, bss = mode == DirectShot.BSS;
		final int base = Math.addExact(skill.getHitTime(), skill.getCoolTime());
		final int unbounded = skill.isStatic() ? base : Formulas.calcAtkSpd(player, skill, base);
		final int charged = (int) (0.6 * unbounded);
		final int cast;
		if (neutralShots)
		{
			final int raw = mode == DirectShot.NONE ? unbounded : charged;
			cast = base > 550 ? Math.max(550, raw) : !skill.isStatic() && base >= 500 ? Math.max(500, raw) : raw;
		}
		else { cast = mode == DirectShot.NONE ? player.calculateSkillCastTime(skill) : base > 550 ? Math.max(550, charged) : charged; }
		return new Damage((int) Formulas.calcTrainingMagicDamage(player, target, skill, sps, bss, false, 0),
			(int) Formulas.calcTrainingMagicDamage(player, target, skill, sps, bss, true, 0),
			(int) Formulas.calcTrainingMagicDamage(player, target, skill, sps, bss, false, 1),
			(int) Formulas.calcTrainingMagicDamage(player, target, skill, sps, bss, false, 2),
			cast);
	}
}
