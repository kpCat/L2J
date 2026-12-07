package org.l2jmobius.gameserver.phantoms.combat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.item.type.ActionType;
import org.l2jmobius.gameserver.model.item.type.EtcItemType;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Orchestrates one native encounter. The engine owns AI, movement, combat clocks and impacts. */
public final class AcademyNativeEpisode
{
	private record Fighter(Player actor, List<Player> allies, List<? extends Creature> opponents, boolean learner) { }
	private record Stock(long shots, long ammo, long potions, long materials)
	{
		static Stock snapshot(List<Player> team)
		{
			long shots = 0, ammo = 0, potions = 0, materials = 0;
			for (var actor : team)
			{
				for (var item : actor.getInventory().getItems())
				{
					if (item.getOwnerId() != actor.getObjectId() || !item.isEtcItem()) { continue; }
					final var type = item.getEtcItem().getItemType();
					final var action = item.getTemplate().getDefaultAction();
					if (action == ActionType.SOULSHOT || action == ActionType.SPIRITSHOT) { shots += item.getCount(); }
					else if (type == EtcItemType.ARROW || type == EtcItemType.BOLT) { ammo += item.getCount(); }
					else if (type == EtcItemType.POTION) { potions += item.getCount(); }
					else { materials += item.getCount(); }
				}
			}
			return new Stock(shots, ammo, potions, materials);
		}
	}

	private final List<Fighter> _fighters = new ArrayList<>();
	private final Map<Player, AcademyActions.Pending> _pending = new HashMap<>();
	private final List<AcademyCampaign.Action> _settled = new ArrayList<>();
	private final Map<String, Double> _metrics = new HashMap<>();

	private AcademyNativeEpisode(AcademyActors actors, boolean pvp)
	{
		final var left = actors.left();
		final var right = actors.right();
		// Interleave turns across the two parties. Rotate the first actor on the next decision boundary.
		for (int i = 0; i < Math.max(left.size(), right.size()); i++)
		{
			if (i < left.size()) { _fighters.add(new Fighter(left.get(i), left, pvp ? right : actors.monsters(), true)); }
			if (i < right.size()) { _fighters.add(new Fighter(right.get(i), right, left, false)); }
		}
	}

	public static AcademyCampaign.Result run(Path stock, AcademyCampaign.Recipe recipe, boolean baseline,
		AcademyKnowledge knowledge) throws Exception
	{
		final Path geo = Path.of(System.getProperty("phantom.academy.geo", stock.resolve("data/geodata").toString()));
		AcademyActors.bootstrap(stock, geo);
		return runBootstrapped(recipe, baseline, knowledge);
	}

	static AcademyCampaign.Result runBootstrapped(AcademyCampaign.Recipe recipe, boolean baseline, AcademyKnowledge knowledge)
		throws Exception
	{
		return runBootstrapped(recipe, baseline, knowledge, () -> false);
	}

	static AcademyCampaign.Result runBootstrapped(AcademyCampaign.Recipe recipe, boolean baseline, AcademyKnowledge knowledge, BooleanSupplier cancelled)
		throws Exception
	{
		if (cancelled.getAsBoolean()) { throw new InterruptedException("Academy episode cancelled before admission"); }
		final int initialObjects = World.getInstance().getVisibleObjectsCount();
		try (var actors = AcademyActors.open(recipe.arena(), recipe.leftClasses(), recipe.rightClasses(), recipe.level(),
			recipe.npcCount(), recipe.seed(), recipe.loadout()))
		{
			final boolean pvp = actors.monsters().isEmpty();
			final var episode = new AcademyNativeEpisode(actors, pvp);
			try
			{
				return episode.fight(actors, recipe, baseline, knowledge, pvp, cancelled);
			}
			finally
			{
				for (var handle : episode._pending.values()) { handle.close(); }
			}
		}
		catch (AcademyActors.Unsupported unsupported)
		{
			if (unsupported.getSuppressed().length > 0) { throw unsupported; }
			final String reason = unsupported.getMessage().split(":", 2)[0];
			return new AcademyCampaign.Result("UNSUPPORTED_" + reason, List.of(), 0, 0, 0);
		}
		finally
		{
			StockCombatTrainingCapture.requireDatabaseFree();
			if (World.getInstance().getVisibleObjectsCount() != initialObjects)
			{ throw new IllegalStateException("ACADEMY_WORLD_CLEANUP"); }
		}
	}

	private AcademyCampaign.Result fight(AcademyActors actors, AcademyCampaign.Recipe recipe, boolean baseline,
		AcademyKnowledge knowledge, boolean pvp, BooleanSupplier cancelled) throws InterruptedException
	{
		final List<? extends Creature> opponents = pvp ? actors.right() : actors.monsters();
		final var starting = Stock.snapshot(actors.left());
		final long started = System.nanoTime();
		final long duration = TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		final long idleLimit = Math.min(duration, TimeUnit.SECONDS.toNanos(18));
		long lastProgress = started;
		int turn = Math.floorMod(recipe.seed(), _fighters.size());
		String outcome;
		while (true)
		{
			if (Thread.interrupted() || cancelled.getAsBoolean()) { throw new InterruptedException("Academy episode interrupted"); }
			final long now = System.nanoTime();
			for (var fighter : _fighters)
			{
				if (settle(fighter, TimeUnit.NANOSECONDS.toMillis(now - started))) { lastProgress = now; }
			}
			final int left = alive(actors.left());
			final int right = alive(opponents);
			if (left == 0 || right == 0)
			{
				outcome = left == right ? "DRAW" : right == 0 ? "WIN" : "LOSS";
				final long drainUntil = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(250);
				while (!_pending.isEmpty() && System.nanoTime() < drainUntil && !cancelled.getAsBoolean())
				{
					for (var fighter : _fighters) { settle(fighter, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)); }
					if (!_pending.isEmpty()) { Thread.sleep(10); }
				}
				break;
			}
			if (_settled.size() >= AcademyCampaign.MAX_EPISODE_ACTIONS - _fighters.size())
			{ outcome = "EVENT_BUDGET"; break; }
			if (now - started >= duration) { outcome = "TIMEOUT"; break; }
			if (now - lastProgress >= idleLimit) { outcome = "NO_PROGRESS"; break; }
			for (int i = 0; i < _fighters.size(); i++)
			{
				final var f = _fighters.get((turn + i) % _fighters.size());
				if (f.actor().isDead() || _pending.containsKey(f.actor())) { continue; }
				final boolean candidate = f.learner() && !baseline;
				final var handle = AcademyActions.chooseAndDispatch(f.actor(), f.allies(), f.opponents(), pvp,
					candidate ? 1 : 0, candidate ? knowledge : AcademyKnowledge.empty());
				if (handle != null)
				{
					_pending.put(f.actor(), handle);
					add(f.learner() ? "leftDispatches" : "rightDispatches", 1);
				}
			}
			turn = (turn + 1) % _fighters.size();
			// Wake for receipts and new legal actions; never advance the native engine's clock.
			Thread.sleep(100);
		}
		add("unsettledAtEnd", _pending.size());
		add("unsettledMpAtEnd", _pending.values().stream().mapToDouble(AcademyActions.Pending::unsettledNativeMp).sum());
		final var ending = Stock.snapshot(actors.left());
		add("shotsConsumed", Math.max(0, starting.shots() - ending.shots()));
		add("ammoConsumed", Math.max(0, starting.ammo() - ending.ammo()));
		add("potionsConsumed", Math.max(0, starting.potions() - ending.potions()));
		add("materialsConsumed", Math.max(0, starting.materials() - ending.materials()));
		add("leftVitalityFraction", vitality(actors.left()));
		add("rightVitalityFraction", vitality(opponents));
		add("leftRemainingMp", actors.left().stream().mapToDouble(Player::getCurrentMp).sum());
		return new AcademyCampaign.Result(outcome, List.copyOf(_settled), alive(actors.left()), alive(opponents),
			TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started), Map.copyOf(_metrics));
	}

	private boolean settle(Fighter fighter, long elapsedMillis)
	{
		final var handle = _pending.get(fighter.actor());
		if (handle == null) { return false; }
		final var receipt = handle.poll();
		if (receipt == null) { return false; }
		_pending.remove(fighter.actor());
		handle.close();
		if (!receipt.verified())
		{
			add("unconfirmed", 1);
			add("unconfirmedNativeMp", handle.unsettledNativeMp());
			return false;
		}
		final String side = fighter.learner() ? "left" : "right";
		add(side + "Settlements", 1);
		add(side + "MpSpent", receipt.mpSpent());
		add("settled" + receipt.mechanic().replace("_", ""), 1);
		switch (receipt.reason())
		{
			case "native-hit-pool-write", "native-cast-pool-write" ->
			{
				add(side + "HpDamage", receipt.hp());
				add(side + "CpDamage", receipt.cp());
			}
			case "native-attack-evaded" -> add("confirmedMisses", 1);
			case "native-contact-without-pool-write", "native-cast-without-pool-write" -> add("withoutPoolWrite", 1);
			case "exact-native-heal-write", "native-party-heal-aggregate" -> add("effectiveHealing", receipt.amount());
			case "native-movement" -> add("distanceMoved", receipt.amount());
			default -> { }
		}
		if (receipt.academyApplied()) { add("appliedSettlements", 1); }
		_settled.add(AcademyCampaign.Action.from(receipt, elapsedMillis, fighter.learner()));
		return receipt.amount() > 0 || receipt.reason().equals("native-attack-evaded");
	}

	private void add(String name, double value) { _metrics.merge(name, value, Double::sum); }

	private static int alive(List<? extends Creature> actors)
	{
		return (int) actors.stream().filter(actor -> actor.isSpawned() && !actor.isDead()).count();
	}

	private static double vitality(List<? extends Creature> team)
	{
		return team.stream().mapToDouble(actor -> actor.isDead() ? 0 :
			Math.clamp((actor.getCurrentHp() + actor.getCurrentCp()) / Math.max(1, actor.getMaxHp() + actor.getMaxCp()), 0, 1))
			.average().orElse(0);
	}
}
