package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Instant;
import java.util.EnumMap;
import java.util.StringJoiner;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.config.ServerConfig;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot;
import org.l2jmobius.gameserver.model.actor.instance.Monster;

/** One immutable 053 generation per verified boot, loaded by the existing off-tick checkpoint. */
final class PhantomPaidSimAdvisor
{
	static final String PROPERTY = "phantom.combat.sim053";
	static final String RESERVE_PROPERTY = "phantom.combat.sim055";
	static final String COURSE_PROPERTY = "phantom.combat.sim056";
	static final String DIRECT_PROPERTY = "phantom.combat.sim057";

	enum Event
	{
		ORDINARY, UNAVAILABLE, RISK, BUDGET, EXPLORATION, INELIGIBLE_OPENING, OWNER_EVIDENCE,
		BAND_MISS, PREFIX_MISS, PREFIX_MATCH, PROJECTION_REFUSED, POLICY_MISMATCH, STOCK_CHOICE_ABSENT,
		EXACT_QUERY, CONTEXT_MISS, CONFLICT, QUALIFIED, SAME_CHOICE, UTILITY_GAP, LEGALITY,
		PROPOSED, SELECTED, SUBMITTED, GENERATION_CHANGED, CONTEXT_CHANGED, APPLIED, PAID_APPLIED, RECEIPT_MISMATCH,
		CHARGE_USED, PREPAID_USED, NEXT_CHARGE_PAID
	}

	record Pin(boolean advises, String sha)
	{
		static Pin parse(String setting)
		{
			if (!setting.matches("(SHADOW|ADVISE):[a-f0-9]{64}")) { return null; }
			return new Pin(setting.startsWith("ADVISE:"), setting.substring(7));
		}
	}

	record Generation(PhantomShotSimIndex index, PhantomCombatScenarioGenerator generator) { }
	private record Receipt(int ordinal, String witness, DirectShot shot, int item, long before, long impact, long after) { }

	private final Pin _pin;
	private final String _coursePin;
	private final PhantomReserveCourse056.Follow _follow;
	private final PhantomNativeCombatAdvisor.MatchedCounters _courseDemand;
	private final Path _game;
	private final PhantomCombatContextCatalog _catalog;
	private final boolean _reserveModel;
	private final boolean _direct;
	private final EnumMap<Event, LongAdder> _events = new EnumMap<>(Event.class);
	private final EnumMap<PhantomPaidCombatProjection.Refusal, LongAdder> _projectionRefusals = new EnumMap<>(PhantomPaidCombatProjection.Refusal.class);
	private volatile Generation _generation;
	private volatile String _state;
	private volatile Receipt _lastReceipt;
	private volatile String _courseIndex;
	private boolean _attempted;

	PhantomPaidSimAdvisor(Path game, PhantomCombatContextCatalog catalog, String setting)
	{
		this(game, catalog, setting, false);
	}

	PhantomPaidSimAdvisor(Path game, PhantomCombatContextCatalog catalog, String setting, boolean reserveModel)
	{
		this(game, catalog, setting, reserveModel, false);
	}

	PhantomPaidSimAdvisor(Path game, PhantomCombatContextCatalog catalog, String setting, boolean reserveModel, boolean course)
	{
		this(game, catalog, setting, reserveModel, course, false);
	}

	PhantomPaidSimAdvisor(Path game, PhantomCombatContextCatalog catalog, String setting, boolean reserveModel, boolean course, boolean direct)
	{
		_game = game;
		_catalog = catalog;
		_reserveModel = reserveModel;
		_direct = direct;
		_coursePin = course && setting.matches("FOLLOW:[a-f0-9]{64}") ? setting.substring(7) : null;
		_follow = _coursePin == null || game == null ? null : new PhantomReserveCourse056.Follow(
			game.resolveSibling("learned").toAbsolutePath().normalize()
				.resolve(direct ? "combat-training-057" : PhantomReserveCourse056.DIRECTORY), _coursePin, direct);
		_courseDemand = _follow == null ? null : new PhantomNativeCombatAdvisor.MatchedCounters();
		_pin = course ? null : Pin.parse(setting);
		_state = "OFF".equals(setting) ? "OFF" : !enabled() ? "INVALID_PIN_OR_ROOT"
			: course ? "WAITING_FOR_APPROVED_COURSE" : "WAITING_CHECKPOINT";
		for (Event event : Event.values()) { _events.put(event, new LongAdder()); }
		for (var refusal : PhantomPaidCombatProjection.Refusal.values()) { _projectionRefusals.put(refusal, new LongAdder()); }
	}

	boolean enabled() { return (_pin != null || _coursePin != null) && _game != null; }
	boolean advises() { return _coursePin != null || _pin != null && _pin.advises(); }
	boolean reserveModel() { return _reserveModel; }
	boolean direct() { return _direct; }

	void refresh() { refresh(null); }

	void refresh(Generation legacy)
	{
		if (!enabled() || _attempted || !PhantomSimCompatibility052.current()) { return; }
		if (_coursePin != null)
		{
			refreshCourse(legacy);
			return;
		}
		_attempted = true;
		try
		{
			final Path indexPath = _game.resolveSibling("learned").resolve(_reserveModel ? "combat-training-055" : "combat-training-054").resolve(_pin.sha() + ".shot-sim");
			final var index = PhantomShotSimIndex.open(indexPath, _pin.sha(), _reserveModel);
			final var source = index.header();
			final Instant now = Instant.now();
			if (now.isBefore(source.started()) || now.isBefore(source.published()))
			{
				_state = "FUTURE_SOURCE";
				return;
			}
			if (_reserveModel) { verifySupplement(indexPath.getParent(), index, legacy); }
			else
			{
				PhantomSimCompatibility052.attest053(_game, ServerConfig.DATAPACK_ROOT.toPath(), Path.of("."),
					_pin.sha(), source.terminalProof(), source.sourcePublicationSha(), source.launch());
			}
			install(index);
		}
		catch (IOException | RuntimeException refused)
		{
			final String code = refused.getMessage();
			_state = code != null && code.matches("[A-Z0-9_]{1,64}") ? code : "VERIFICATION_REFUSED";
		}
	}

	private void refreshCourse(Generation reserve)
	{
		if (reserve == null || !PhantomReserveCourse056.RESERVE_PROOF.equals(reserve.index().header().terminalProof())
			|| !PhantomReserveCourse056.LEGACY_PUBLICATION.equals(reserve.index().header().sourcePublicationSha())) { return; }
		final Path learned = _game.resolveSibling("learned").toAbsolutePath().normalize();
		try
		{
			final var published = _follow.poll(plan ->
			{
				if (_direct) { PhantomReserveCourse056.verifyDirectSource(learned.getParent(), plan); }
				else { checkCourseArtifact(learned.getParent(), plan); }
			});
			if (published == null) { return; }
			_attempted = true;
			lastGood(learned.resolve(_direct ? "combat-training-057-follow" : "combat-training-056-follow"), published.plan().sha(), published.declaration());
			_courseIndex = published.declaration().stripTrailing().split("\t")[10];
			install(published.index());
		}
		catch (IOException | RuntimeException refused)
		{
			_attempted = true;
			final String code = refused.getMessage();
			_state = code != null && code.matches("[A-Z0-9_]{1,64}") ? code : "VERIFICATION_REFUSED";
		}
	}

	private static void checkCourseArtifact(Path dist, PhantomReserveCourse056.Plan plan) throws IOException
	{
		PhantomReserveCompatibility057.check(dist, plan);
	}

	private void install(PhantomShotSimIndex index) throws IOException
	{
		PhantomPaidCombatProjection.warmStock();
		final var generator = new PhantomCombatScenarioGenerator(_catalog);
		generator.gradedFingerprint();
		final var generation = new Generation(index, generator);
		PhantomSimCompatibility052.dispatch(() ->
		{
			_generation = generation;
			_state = "VERIFIED";
			return true;
		}, false);
	}

	private static void lastGood(Path directory, String plan, String declaration) throws IOException
	{
		if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS) || !directory.equals(directory.toRealPath()))
		{ throw new IOException("RESERVE_COURSE_LAST_GOOD_DIRECTORY"); }
		final String exact = plan + "\t" + PhantomCombatScenarioGenerator.digest(declaration) + "\n";
		final Path accepted = directory.resolve(plan + ".tsv");
		if (Files.notExists(accepted, LinkOption.NOFOLLOW_LINKS))
		{
			final Path temporary = Files.createTempFile(directory, "last-good-", ".writing");
			try
			{
				try (var out = java.nio.channels.FileChannel.open(temporary, java.nio.file.StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS))
				{
					final var bytes = StandardCharsets.UTF_8.encode(exact);
					while (bytes.hasRemaining()) { out.write(bytes); }
					out.force(true);
				}
				try { Files.createLink(accepted, temporary); }
				catch (java.nio.file.FileAlreadyExistsException concurrent) { /* Verify the immutable winner below. */ }
			}
			finally { Files.deleteIfExists(temporary); }
		}
		if (!exact.equals(PhantomReserveCourse056.read(accepted, 1024))) { throw new IOException("RESERVE_COURSE_LAST_GOOD_PIN"); }
	}

	private static void verifySupplement(Path root, PhantomShotSimIndex index, Generation legacy) throws IOException
	{
		final var source = index.header();
		if (legacy == null || !source.sourcePublicationSha().equals(legacy.index().header().sourcePublicationSha())
			|| !source.launch().equals(legacy.index().header().launch()))
		{ throw new IOException("RESERVE_SIM_LEGACY_PROOF_REQUIRED"); }
		final Path proof = root.resolve(source.terminalProof() + ".reserve-proof").toAbsolutePath().normalize();
		if (!Files.isRegularFile(proof, LinkOption.NOFOLLOW_LINKS) || !proof.equals(proof.toRealPath()))
		{ throw new IOException("RESERVE_SIM_PROOF_PATH"); }
		final int maxBytes = 1024 * 1024;
		try (var in = Files.newInputStream(proof, LinkOption.NOFOLLOW_LINKS))
		{
			final byte[] bytes = in.readNBytes(maxBytes + 1);
			if (bytes.length > maxBytes
				|| !source.terminalProof().equals(java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes))))
			{ throw new IOException("RESERVE_SIM_PROOF_DIGEST"); }
			index.verifyReserveProof(new String(bytes, StandardCharsets.UTF_8));
		}
		catch (java.security.NoSuchAlgorithmException unavailable) { throw new IOException("RESERVE_SIM_PROOF_DIGEST", unavailable); }
	}

	Generation current()
	{
		return PhantomSimCompatibility052.current() ? _generation : null;
	}

	boolean dispatch(Generation expected, BooleanSupplier use, boolean skipped)
	{
		return PhantomSimCompatibility052.dispatch(() ->
		{
			if (expected == null || expected != current())
			{
				record(Event.GENERATION_CHANGED);
				return skipped;
			}
			return use.getAsBoolean();
		}, skipped);
	}

	void record(Event event) { _events.get(event).increment(); }

	void sampleCourseDemand(Player player, Monster target, double hp, double maxHp, double mp, double maxMp, Event reason)
	{
		if (_courseDemand == null || !_courseDemand.sampleDemand()) { return; }
		final var weapon = player.getActiveWeaponItem();
		_courseDemand.recordDemand(new PhantomNativeCombatAdvisor.MatchedCounters.Demand(player.getActiveClass(), player.getLevel(),
			weapon == null ? 0 : weapon.getId(), target.getId(), PhantomSimTactics.ResourceBands.of(hp, maxHp, mp, maxMp), null, reason.name(), null));
	}

	void projectionRefused(PhantomPaidCombatProjection.Refusal refusal)
	{
		_projectionRefusals.get(refusal).increment();
		record(Event.PROJECTION_REFUSED);
	}

	void applied(PhantomShotSimIndex.Row source, DirectShot shot)
	{
		_lastReceipt = new Receipt(source.ordinal(), source.witness(), shot, 0, 0, 0, 0);
		record(Event.APPLIED);
		if (shot != DirectShot.NONE) { record(Event.PAID_APPLIED); }
	}

	void appliedReserve(PhantomShotSimIndex.Row source, DirectShot shot, int item, PhantomReserveShots055.Channel initial,
		PhantomReserveShots055.Channel impact, PhantomReserveShots055.Channel after)
	{
		final long beforeCount = initial == null ? 0 : initial.count();
		final long impactCount = impact == null ? 0 : impact.count();
		final long afterCount = after == null ? 0 : after.count();
		_lastReceipt = new Receipt(source.ordinal(), source.witness(), shot, item, beforeCount, impactCount, afterCount);
		record(Event.APPLIED);
		if (shot != DirectShot.NONE)
		{
			record(Event.CHARGE_USED);
			record(impactCount < beforeCount ? Event.PAID_APPLIED : Event.PREPAID_USED);
		}
		if (afterCount < impactCount) { record(Event.NEXT_CHARGE_PAID); }
	}

	static boolean conflicts(int prior, int preferred) { return prior >= 0 && prior != preferred; }

	String status()
	{
		final var generation = current();
		final var receipt = _lastReceipt;
		final String state = _generation != null && generation == null ? "RELOAD_REQUIRES_VERIFIED_BOOT" : _state;
		final var counts = new StringJoiner(",", "{", "}");
		_events.forEach((event, count) -> counts.add("\"" + event.name() + "\":" + count.sum()));
		final var refusals = new StringJoiner(",", "{", "}");
		_projectionRefusals.forEach((reason, count) -> refusals.add("\"" + reason.name() + "\":" + count.sum()));
		return "{\"mode\":\"" + (_coursePin != null ? "FOLLOW" : _pin == null ? "OFF" : advises() ? "ADVISE" : "SHADOW") + "\",\"state\":\"" + state
			+ "\",\"index\":" + quoted(_pin == null ? generation == null ? null : _courseIndex : _pin.sha())
			+ (_coursePin == null ? "" : ",\"approvedPlan\":" + quoted(_coursePin))
			+ (_courseDemand == null ? "" : ",\"demand\":" + _courseDemand.demandJson())
			+ ",\"terminalProof\":" + quoted(generation == null ? null : generation.index().header().terminalProof())
			+ ",\"rows\":" + (generation == null ? 0 : generation.index().rowCount())
			+ ",\"projectionRefusals\":" + refusals
			+ ",\"lastReceiptProof\":" + quoted(receipt == null ? null : receipt.witness())
			+ ",\"lastReceiptOrdinal\":" + (receipt == null ? "null" : receipt.ordinal())
			+ ",\"lastReceiptShot\":" + quoted(receipt == null ? null : receipt.shot().name())
			+ (_reserveModel && receipt != null ? ",\"lastReceiptStock\":{\"item\":" + receipt.item() + ",\"before\":" + receipt.before()
				+ ",\"impact\":" + receipt.impact() + ",\"after\":" + receipt.after() + "}" : "")
			+ ",\"events\":" + counts + "}";
	}

	private static String quoted(String safe) { return safe == null ? "null" : "\"" + safe + "\""; }
}
