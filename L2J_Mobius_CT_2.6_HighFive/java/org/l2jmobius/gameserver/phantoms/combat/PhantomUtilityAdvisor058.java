package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Predicate;

import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityCourse058.Generation;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityCourse058.Opening;
import org.l2jmobius.gameserver.phantoms.combat.PhantomUtilityCourse058.Prefix;

/** 058 FOLLOW loads and verifies on the checkpoint, with an immutable bounded index in the combat path. */
final class PhantomUtilityAdvisor058
{
	enum Event
	{
		CALLER, CALLER_SCOPE, UNAVAILABLE, PREFIX_MISS, PREFIX_MATCH, SCENE, DEADLINE, PROJECTION_REFUSED,
		EXACT_QUERY, CONTEXT_MISS, EXACT_058, EXACT_059, COMPATIBLE_059, EXACT_060, COMPATIBLE_060, POLICY, GENERATION_CHANGED,
		SAME_CHOICE, PROPOSED, SELECTED, SUBMITTED, NATIVE_EFFECT, NATIVE_060
	}

	record Advice(PhantomUtilityAdvisor058 owner, Generation generation, String key, Opening opening,
		PhantomUtilityRollout058.Action facts, String mechanical, PhantomUtilityRollout058.Fixture fixture,
		PhantomOpeningAdvice060.Verified verified060, Predicate<Skill> admitted060)
	{
		Advice(PhantomUtilityAdvisor058 owner, Generation generation, String key, Opening opening,
			PhantomUtilityRollout058.Action facts, String mechanical, PhantomUtilityRollout058.Fixture fixture)
		{
			this(owner, generation, key, opening, facts, mechanical, fixture, null, null);
		}
		boolean current() { return verified060 == null ? owner.current(generation, key, mechanical) : owner.openingCurrent(generation); }
		boolean current(Player player, Monster npc, long deadline)
		{
			if (!current()) { return false; }
			if (verified060 != null)
			{
				return !org.l2jmobius.gameserver.config.custom.AutoPlayConfig.DISABLED_AUTO_SKILLS.contains(opening.id())
					&& verified060.current(player, npc, admitted060, player.getAutoUseSettings().getAutoActions().contains(2), deadline) && current();
			}
			final var projected = owner.projection(player, npc, deadline, mechanical == null ? null : fixture -> true);
			return projected != null && (mechanical == null ? key.equals(projected.fixture().key())
				: mechanical.equals(projected.mechanicalKey())) && current();
		}
	}

	private final String _approved;
	private final Path _dist;
	private final PhantomCombatContextCatalog _catalog;
	private final PhantomCombatFollow059 _observed;
	private final PhantomCombatFollow060 _opening;
	private final PhantomOpeningAdvice060 _openingAdvice = new PhantomOpeningAdvice060();
	private final Map<Event, LongAdder> _events = new EnumMap<>(Event.class);
	private volatile PhantomCombatScenarioGenerator _generator;
	private final LongAdder _hits = new LongAdder();
	private final LongAdder _submitted = new LongAdder();
	private volatile Generation _generation;
	private volatile String _state;
	private volatile Map<String, String> _compatible = Map.of();
	private boolean _attempted;

	PhantomUtilityAdvisor058(Path game, PhantomCombatContextCatalog catalog, String setting)
	{
		_approved = setting.matches("FOLLOW:[a-f0-9]{64}") ? setting.substring(7) : null;
		_dist = game == null ? null : game.toAbsolutePath().normalize().getParent();
		_catalog = catalog;
		final String successor = System.getProperty(PhantomCombatCampaign059.PROPERTY, "OFF");
		_observed = successor.equals("OFF") || _dist == null ? null : new PhantomCombatFollow059(_dist, successor);
		final String opening = System.getProperty("phantom.combat.sim060", "OFF");
		_opening = opening.equals("OFF") || _dist == null ? null : new PhantomCombatFollow060(_dist, opening);
		for (Event event : Event.values()) { _events.put(event, new LongAdder()); }
		_state = setting.equals("OFF") ? "OFF" : _approved == null || _catalog == null || _dist == null
			? "INVALID_PIN_OR_ROOT" : "WAITING_FOR_APPROVED_COURSE";
	}

	void refresh()
	{
		if (_attempted || _approved == null || _catalog == null || _dist == null || !PhantomSimCompatibility052.current()) { return; }
		final var root = _dist.resolve("learned").resolve(PhantomUtilityCourse058.DIRECTORY);
		if (Files.notExists(root.resolve("publication.tsv"), LinkOption.NOFOLLOW_LINKS)) { return; }
		_attempted = true;
		try
		{
			final var plan = PhantomUtilityCourse058.readPlan(root, _approved);
			final var generator = new PhantomCombatScenarioGenerator(_catalog);
			PhantomReserveCourse056.require(plan.stock().equals(generator.gradedFingerprint())
				&& plan.coverage().equals(PhantomSimCompatibility052.fileFingerprint(root.resolve("coverage.tsv"))), "UTILITY_STOCK_AND_COVERAGE");
			final var generation = PhantomUtilityCourse058.verify(root, plan);
			PhantomUtilityCourse058.attest(_dist, plan, PhantomUtilityCourse058.readLaunch(root, plan), generation);
			PhantomPaidSimAdvisor.lastGood(root.resolveSibling(PhantomUtilityCourse058.DIRECTORY + "-follow"), _approved, generation.declaration());
			PhantomPaidCombatProjection.warmStock();
			PhantomSimCompatibility052.dispatch(() ->
			{
				_generator = generator;
				_generation = generation;
				_state = "VERIFIED";
				return true;
			}, false);
		}
		catch (IOException | RuntimeException refused)
		{
			final var message = refused.getMessage();
			_state = message != null && message.matches("[A-Z0-9_]{1,72}") ? message : "VERIFICATION_REFUSED";
		}
	}

	Generation current() { return PhantomSimCompatibility052.current() ? _generation : null; }

	private boolean current(Generation expected, String key, String mechanical)
	{
		return expected == current() ? mechanical == null || key.equals(_compatible.get(mechanical))
			: expected == observed();
	}

	void installCompatibility(Generation expected, Map<String, String> mechanicalToOriginalExact)
	{
		if (expected == null || expected != current() || mechanicalToOriginalExact.size() > expected.rows().size()
			|| !expected.rows().keySet().containsAll(mechanicalToOriginalExact.values()))
		{
			throw new IllegalArgumentException("CAMPAIGN_059_GENERATION");
		}
		_compatible = Map.copyOf(mechanicalToOriginalExact);
	}

	void refresh059(boolean oldSourcesReady)
	{
		if (_observed != null) { _observed.refresh(this, _generator, current(), _approved, oldSourcesReady); }
		if (_opening != null) { _opening.refresh(_generator, oldSourcesReady && current() != null, observed()); }
		final var opening = _opening == null ? null : _opening.current();
		if (opening != null) { _openingAdvice.prepare(_generator, opening, _opening.pendingAliases(opening)); }
	}

	void observeOpening(Player player, Monster npc, PhantomTacticalDecision.OrdinaryBoundary boundary, boolean normalAttack,
		Predicate<Skill> admitted)
	{
		final var observer = _opening == null ? null : _opening.observer();
		if (observer != null) { observer.observe(player, npc, boundary, normalAttack, admitted); }
		if (boundary == PhantomTacticalDecision.OrdinaryBoundary.ATTACK_READY) { return; }
		final var generation = _opening == null ? null : _opening.current();
		if (generation != null) { _openingAdvice.offer(player, npc, generation, admitted, normalAttack); }
	}

	private boolean openingCurrent(Generation generation) { return _opening != null && generation == _opening.current(); }

	Advice openingAdvice(Player player, Monster npc, Predicate<Skill> admitted, boolean normalAttack, long deadline)
	{
		final var generation = _opening == null ? null : _opening.current();
		if (generation == null) { return null; }
		final var result = _openingAdvice.ready(player, npc, generation);
		if (result == null || result.opening() == null || !result.current(player, npc, admitted, normalAttack, deadline)
			|| !openingCurrent(generation)) { return null; }
		final var fixture = result.context().fixture();
		for (var action : fixture.actions())
		{
			final var opening = result.opening();
			if (action.id() == opening.id() && action.rank() == opening.rank() && action.kind() == opening.kind())
			{
				event(result.compatible() ? Event.COMPATIBLE_060 : Event.EXACT_060);
				return new Advice(this, generation, result.key(), opening, action, null, fixture, result, admitted);
			}
		}
		return null;
	}

	void observeOrdinary(Player player, Monster npc, boolean normalAttack, Predicate<Skill> admitted)
	{
		if (_observed == null) { return; }
		String refusal = null;
		if (player.isInParty() || player.getInstanceId() != 0 || npc.getInstanceId() != 0 || player.getSummon() != null)
		{ refusal = "CALLER_SCOPE"; }
		else
		{
			final var attackers = npc.getAttackByList();
			if (attackers.size() > 1 || !attackers.isEmpty() && !attackers.contains(player)) { refusal = "OTHER_ATTACKER"; }
		}
		_observed.observe(_generator, player, npc, "ORDINARY", refusal, normalAttack, admitted);
	}

	private Generation observed() { return _observed == null ? null : _observed.current(); }

	boolean mayConsider(Player player, Monster npc)
	{
		event(Event.CALLER);
		final var generation = current();
		final var weapon = player.getActiveWeaponItem();
		if (generation == null || weapon == null) { event(Event.UNAVAILABLE); return false; }
		final var prefix = new Prefix(player.getActiveClass(), player.getLevel(), weapon.getId(), npc.getId());
		final var observed = observed();
		final var opening = _opening == null ? null : _opening.current();
		final boolean eligible = generation.prefixes().contains(prefix) || observed != null && observed.prefixes().contains(prefix)
			|| opening != null && opening.prefixes().contains(prefix);
		event(eligible ? Event.PREFIX_MATCH : Event.PREFIX_MISS);
		return eligible;
	}

	Advice advice(Player player, Monster npc, long deadline)
	{
		final var generation = current();
		final var successor = observed();
		final var weapon = player.getActiveWeaponItem();
		if (generation == null || weapon == null) { return null; }
		final var prefix = new Prefix(player.getActiveClass(), player.getLevel(), weapon.getId(), npc.getId());
		final boolean historical = generation.prefixes().contains(prefix);
		if (!historical && (successor == null || !successor.prefixes().contains(prefix))) { return null; }
		final var compatible = _compatible;
		final Predicate<PhantomUtilityRollout058.Fixture> needMechanical = historical && !compatible.isEmpty() ? fixture ->
		{
			final String key = fixture.key();
			return !generation.rows().containsKey(key) && (successor == null || !successor.rows().containsKey(key));
		} : null;
		final var projected = projection(player, npc, deadline, needMechanical);
		if (projected == null) { return null; }
		final var fixture = projected.fixture();
		final String exactKey = fixture.key();
		event(Event.EXACT_QUERY);
		Generation source = generation;
		String key = exactKey;
		String mechanical = null;
		Opening opening = generation.rows().get(exactKey);
		if (opening == null && successor != null)
		{
			opening = successor.rows().get(exactKey);
			if (opening != null) { source = successor; }
		}
		if (opening == null && projected.mechanicalKey() != null && compatible.containsKey(projected.mechanicalKey()))
		{
			mechanical = projected.mechanicalKey();
			key = compatible.get(mechanical);
			opening = generation.rows().get(key);
		}
		if (opening == null) { event(Event.CONTEXT_MISS); return null; }
		if (System.nanoTime() - deadline >= 0) { event(Event.DEADLINE); return null; }
		if (!current(source, key, mechanical)) { event(Event.GENERATION_CHANGED); return null; }
		for (var action : fixture.actions())
		{
			if (opening.id() == action.id() && opening.rank() == action.rank() && opening.kind() == action.kind())
			{
				if (source == generation && mechanical == null) { _hits.increment(); }
				event(mechanical != null ? Event.COMPATIBLE_059 : source == generation ? Event.EXACT_058 : Event.EXACT_059);
				return new Advice(this, source, key, opening, action, mechanical, fixture);
			}
		}
		event(Event.POLICY);
		return null;
	}

	private PhantomMechanicalContext059.Capture projection(Player player, Monster npc, long deadline,
		Predicate<PhantomUtilityRollout058.Fixture> needMechanical)
	{
		if (System.nanoTime() - deadline >= 0) { event(Event.DEADLINE); return null; }
		try
		{
			return needMechanical != null ? PhantomUtilityProjection058.capture059(_generator, player, npc, deadline, needMechanical)
				: new PhantomMechanicalContext059.Capture(PhantomUtilityProjection058.capture(_generator, player, npc, deadline), null, 0);
		}
		catch (IllegalArgumentException | ArithmeticException unavailable)
		{
			event(System.nanoTime() - deadline >= 0 ? Event.DEADLINE : Event.PROJECTION_REFUSED);
			return null;
		}
	}

	boolean is059(Advice advice) { return advice.verified060() == null && (advice.generation() != current() || advice.mechanical() != null); }

	void event(Event event) { _events.get(event).increment(); }

	void submitted(Advice advice)
	{
		if (!is059(advice) && advice.verified060() == null) { _submitted.increment(); }
		event(Event.SUBMITTED);
	}

	String status059() { return _observed == null ? "{\"state\":\"OFF\"}" : _observed.status(); }
	String status060() { return _opening == null ? "{\"state\":\"OFF\"}" : _opening.status(); }

	String status()
	{
		final var generation = current();
		return "{\"state\":\"" + (generation == null && _generation != null ? "MODEL_RELOAD" : _state)
			+ "\",\"approvedPlan\":" + quote(_approved) + ",\"rows\":" + (generation == null ? 0 : generation.rows().size())
			+ ",\"index\":" + quote(generation == null ? null : generation.index())
			+ ",\"terminal\":" + quote(generation == null ? null : generation.terminal())
			+ ",\"exact\":" + _hits.sum() + ",\"submitted\":" + _submitted.sum()
			+ ",\"funnel\":{" + _events.entrySet().stream().map(entry -> quote(entry.getKey().name()) + ":" + entry.getValue().sum())
				.collect(Collectors.joining(",")) + "}}";
	}

	private static String quote(String value) { return value == null ? "null" : '"' + value + '"'; }
}
