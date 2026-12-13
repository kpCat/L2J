package org.l2jmobius.gameserver.phantoms.player;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.data.xml.EnchantSkillGroupsData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.itemcontainer.Inventory;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.holders.EnchantSkillLearn;
import org.l2jmobius.gameserver.network.clientpackets.RequestExEnchantSkill;

/** Normal enchant law and an explicitly conditioned, private combat-entry state. */
public final class AcademyPreparedEnchant072
{
	public static final String SCHEMA = "ACADEMY_NORMAL_ENCHANT_PATH/1";

	public record Step(int previous, int rank, int winningRolls, int sp, int adena, int book)
	{
		public double chance() { return winningRolls / 100d; }
	}

	public record NativeStep(int resultingRank, long paidSp, long paidAdena, long paidBooks) { }

	public record Forecast(String rejection, int initialRank, int failureRank, List<Step> steps)
	{
		public Forecast { steps = List.copyOf(steps); }
		public boolean available() { return rejection.isEmpty(); }
		public double success()
		{
			if (!available()) { throw new IllegalStateException(rejection); }
			double chance = 1;
			for (var step : steps) { chance *= step.chance(); }
			return chance;
		}
	}

	/** Attempts use the normal packet and stop at first failure. This reads the law, without invoking the packet. */
	public static Forecast forecast(Player owner, Skill requested)
	{
		if (requested == null || requested.getLevel() < 100 || requested.getLevel() % 100 == 0 || requested.isGMSkill())
		{ return refused("EXACT_ENCHANT_RANK"); }
		final int rank = requested.getLevel(), id = requested.getId();
		if (requested != SkillData.getInstance().getExactSkill(id, rank)) { return refused("EXACT_ENCHANT_RANK"); }
		final var path = EnchantSkillGroupsData.getInstance().getSkillEnchantmentBySkillId(id);
		final int route = EnchantSkillLearn.getEnchantRoute(rank);
		final int before = owner.getSkillLevel(id);
		if (path == null || !path.getAllRoutes().contains(route)) { return refused("ENCHANT_ROUTE"); }
		if (owner.getKnownSkill(id) == requested) { return new Forecast("", before, path.getBaseLevel(), List.of()); }
		if (owner.getLevel() < 76 || owner.getPlayerClass().level() < 3 || owner.isTransformed() || owner.isMounted()
			|| owner.isInCombat() || owner.isAlikeDead() || !owner.isAllowedToEnchantSkills() || owner.isSellingBuffs())
		{ return refused("ENCHANT_ACTOR_STATE"); }
		if (before < 1 || owner.getKnownSkill(id) != SkillData.getInstance().getExactSkill(id, before)
			|| before != path.getBaseLevel() && (EnchantSkillLearn.getEnchantRoute(before) != route || before >= rank))
		{ return refused("ENCHANT_PRIOR_RANK"); }
		final var steps = new ArrayList<Step>();
		for (int current = rank; current != before;)
		{
			final int previous = path.getMinSkillLevel(current);
			final var step = path.getEnchantSkillHolder(current);
			if (previous < before || previous >= current || step == null
				|| SkillData.getInstance().getExactSkill(id, current) == null)
			{ return refused("ENCHANT_RANK_CHAIN"); }
			// RequestExEnchantSkill succeeds on Rnd.get(100) <= stock rate, including roll zero.
			final int winners = Math.clamp(1 + step.getRate(owner), 0, 100);
			final int multiplier = EnchantSkillGroupsData.NORMAL_ENCHANT_COST_MULTIPLIER;
			final int book = PlayerConfig.ES_SP_BOOK_NEEDED && previous == path.getBaseLevel()
				? EnchantSkillGroupsData.NORMAL_ENCHANT_BOOK : 0;
			steps.add(new Step(previous, current, winners, Math.multiplyExact(step.getSpCost(), multiplier),
				Math.multiplyExact(step.getAdenaCost(), multiplier), book));
			current = previous;
		}
		Collections.reverse(steps);
		return new Forecast("", before, path.getBaseLevel(), steps);
	}

	/** Materialize a lawful pre-existing rank for a counterfactual combat check. No acquisition payment or roll occurred. */
	public static Forecast condition(Player owner, Skill requested)
	{
		requirePrivateOwner(owner);
		final var result = new Forecast[1];
		PlayerNativeWork.run(owner, "ACADEMY_CONDITIONED_ENCHANT_ENTRY", () ->
		{
			result[0] = forecast(owner, requested);
			if (!result[0].available() || result[0].success() == 0 || result[0].steps().isEmpty()) { return; }
			owner.addSkill(requested, false);
			if (owner.getKnownSkill(requested.getId()) != requested)
			{ throw new IllegalStateException("CONDITIONED_ENCHANT_ENTRY_NOT_MATERIALIZED"); }
		});
		if (result[0] == null) { throw new IllegalStateException("CONDITIONED_ENCHANT_ENTRY_NOT_EXECUTED"); }
		return result[0];
	}

	/** Observe one real normal packet transition, with the exact reachable input rank already present. */
	public static NativeStep observeOne(Player owner, Skill requested, Step expected)
	{
		requirePrivateOwner(owner);
		final NativeStep[] result = new NativeStep[1];
		PlayerNativeWork.run(owner, "ACADEMY_ENCHANT_KERNEL", () ->
		{
			if (!forecast(owner, requested).steps().equals(List.of(expected)))
			{ throw new IllegalStateException("ACADEMY_ENCHANT_STEP_INPUT"); }
			owner.setSp(Math.max(owner.getSp(), expected.sp()));
			if (expected.adena() > 0) { AcademyActors.add(owner, Inventory.ADENA_ID, expected.adena()); }
			if (expected.book() > 0) { AcademyActors.add(owner, expected.book(), 1); }
			final long sp = owner.getSp(), adena = owner.getAdena(), books = books(owner, expected.book());
			RequestExEnchantSkill.attemptOwnedAcademy(owner, requested);
			result[0] = new NativeStep(owner.getSkillLevel(requested.getId()), sp - owner.getSp(), adena - owner.getAdena(),
				books - books(owner, expected.book()));
		});
		if (result[0] == null) { throw new IllegalStateException("ACADEMY_ENCHANT_STEP_NOT_EXECUTED"); }
		return result[0];
	}

	private static long books(Player owner, int item)
	{
		return item == 0 ? 0 : owner.getInventory().getInventoryItemCount(item, -1);
	}

	private static void requirePrivateOwner(Player owner)
	{
		if (!DatabaseFactory.isDisabledForProcess() || !Boolean.getBoolean("phantom.academy.standalone")
			|| !AcademyActors.current(owner) || owner.getNativeWorkOwner() == null || !owner.getNativeWorkOwner().isCurrent()
			|| !owner.hasHeadlessOutboundSession())
		{ throw new IllegalStateException("CONDITIONED_ENCHANT_PRIVATE_OWNER_REQUIRED"); }
	}

	private static Forecast refused(String reason) { return new Forecast(reason, 0, 0, List.of()); }

	private AcademyPreparedEnchant072() { }
}
