package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.SplittableRandom;
import java.util.TreeMap;

import org.l2jmobius.gameserver.config.ServerConfig;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.InitialEquipmentData;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.actor.templates.NpcTemplate;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatContextCatalog.Interval;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatContextCatalog.Profession;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionModel.SkillRef;

/** Offline stock proposals. Readiness and actual acquisition belong to the execution lane. */
public final class PhantomCombatScenarioGenerator
{
	public enum Mode { SOLO_PVE, PARTY_PVE, PVP, PK, RAID, EPIC, RIFT, SSQ }
	public enum Support { SCALAR_REQUIRES_CAPTURE, PROPOSAL_ONLY, UNKNOWN_TARGET, UNKNOWN_ROUTE, LINKED_REQUIRES_CAPTURE }
	public enum Role { PHYSICAL, MAGIC, HEALER, SUPPORT }
	public enum Ability { DIRECT, SELF_OR_ALLY_BUFF, PARTY_BUFF, DEBUFF, NATIVE_CONDITIONS, UNKNOWN }
	public enum Effects { UNBUFFED, SELF_BUFF, PARTY_PARTIAL, PARTY_FULL, DEBUFF, UNKNOWN }

	public record Shape(int allies, int opponents)
	{
		public Shape
		{
			if (allies < 1 || allies > 9 || opponents < 1 || opponents > 9)
			{ throw new IllegalArgumentException("Roster sides must each contain 1..9 members"); }
		}
	}

	public record Candidate(SkillRef rank, Ability ability, String target, String abnormal)
	{
	}

	/** Weapon -1 means unverified. Zero requests stock fists. A positive ID proposes a stock no-grade weapon. */
	public record Actor(int classId, int level, int band, Role role, int weapon, List<Candidate> candidates)
	{
		public Actor { candidates = List.copyOf(candidates); }
	}

	public record EffectProposal(int donor, SkillRef rank, List<Integer> recipients)
	{
		public EffectProposal { recipients = List.copyOf(recipients); }
	}

	public record Plan(String id, String catalog, long seed, long ordinal, Mode mode, Shape shape, int npc,
		List<Actor> allies, List<Actor> opponents, Effects effects, List<EffectProposal> proposals, Support support)
	{
		public Plan
		{
			allies = List.copyOf(allies);
			opponents = List.copyOf(opponents);
			proposals = List.copyOf(proposals);
		}
	}

	private record Band(Profession profession, Interval interval) { }

	private final PhantomCombatContextCatalog _catalog;
	private final String _fingerprint;
	private final Path _datapack;
	private String _gradedFingerprint;
	private final List<Band> _bands;
	private final java.util.Map<Integer, List<Integer>> _weapons;
	private final java.util.Map<String, NavigableMap<Integer, List<Integer>>> _targets;

	public PhantomCombatScenarioGenerator(PhantomCombatContextCatalog catalog) throws IOException
	{
		_catalog = Objects.requireNonNull(catalog);
		_datapack = ServerConfig.DATAPACK_ROOT.toPath().toRealPath();
		_fingerprint = stockFingerprint(_datapack, catalog.fingerprint());
		final var professions = catalog.professions().values().stream().sorted(Comparator.comparingInt(Profession::id)).toList();
		final var bands = new ArrayList<Band>();
		final int maximum = professions.stream().mapToInt(profession -> profession.intervals().size()).max().orElseThrow();
		for (int index = 0; index < maximum; index++)
		{
			for (Profession profession : professions)
			{
				if (index < profession.intervals().size()) { bands.add(new Band(profession, profession.intervals().get(index))); }
			}
		}
		_bands = List.copyOf(bands);
		final var weapons = new TreeMap<Integer, List<Integer>>();
		for (Profession profession : professions)
		{
			final var root = PlayerClass.getPlayerClass(profession.id()).getRootClass();
			final var starter = InitialEquipmentData.getInstance().getClassEquipment(root);
			weapons.put(profession.id(), starter == null ? List.of()
				: starter.stream().map(item -> item.getId()).filter(PhantomCombatScenarioGenerator::simpleWeapon).distinct().sorted().toList());
		}
		_weapons = java.util.Map.copyOf(weapons);
		_targets = java.util.Map.of("Monster", stockTargets("Monster"), "RaidBoss", stockTargets("RaidBoss"),
			"GrandBoss", stockTargets("GrandBoss"));
	}

	public int bandCount() { return _bands.size(); }
	public String fingerprint() { return _fingerprint; }

	synchronized String gradedFingerprint()
	{
		if (_gradedFingerprint == null)
		{
			try
			{
				final var digest = MessageDigest.getInstance("SHA-256");
				digest.update(("graded-stock/041/1/" + _fingerprint + "\n").getBytes(StandardCharsets.UTF_8));
				for (String relative : List.of("data/stats/hitConditionBonus.xml", "data/ElementalAttributeData.xml",
					"config/Player.ini", "config/NPC.ini", "config/Custom/ClassBalance.ini"))
				{ PhantomCombatContextCatalog.hashFile(_datapack, _datapack.resolve(relative), digest); }
				_gradedFingerprint = HexFormat.of().formatHex(digest.digest());
			}
			catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
			catch (IOException e) { throw new java.io.UncheckedIOException("Cannot pin graded stock inputs", e); }
		}
		return _gradedFingerprint;
	}

	String linkedFingerprint(String summonPetHash)
	{
		try
		{
			final var digest = MessageDigest.getInstance("SHA-256");
			digest.update(("linked-stock/042/1/" + gradedFingerprint() + "/" + summonPetHash + "\n").getBytes(StandardCharsets.UTF_8));
			for (String relative : List.of("config/Rates.ini", "config/Custom/ServitorShare.ini", "data/scripts/handlers/items/PetFood.java",
				"data/scripts/handlers/skill/effects/Summon.java", "data/scripts/handlers/skill/effects/SummonPet.java"))
			{ PhantomCombatContextCatalog.hashFile(_datapack, _datapack.resolve(relative), digest); }
			return HexFormat.of().formatHex(digest.digest());
		}
		catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
		catch (IOException e) { throw new java.io.UncheckedIOException("Cannot pin linked stock inputs", e); }
	}

	public Actor actorAt(long seed, long ordinal)
	{
		if (ordinal < 0) { throw new IllegalArgumentException("Negative proposal cursor"); }
		final int offset = new SplittableRandom(seed).nextInt(_bands.size());
		final var band = _bands.get((Math.floorMod(ordinal, _bands.size()) + offset) % _bands.size());
		final var interval = band.interval();
		final var random = new SplittableRandom(seed ^ ordinal);
		final int level = random.nextInt(interval.first(), interval.last() + 1);
		final var weapons = _weapons.get(band.profession().id());
		final int weapon = weapons.isEmpty() ? PhantomCombatKnowledge.UNKNOWN : random.nextInt(3) == 0 ? 0 : weapons.get(random.nextInt(weapons.size()));
		return actor(band.profession().id(), level, weapon);
	}

	public Actor actor(int classId, int level, int weapon)
	{
		if (weapon > 0 && !simpleWeapon(weapon))
		{ throw new IllegalArgumentException("Weapon requires unverified proficiency or effects"); }
		return actorWithEquipment(classId, level, weapon);
	}

	/** Stock candidates at this band; the actual loadout and book still require capture. */
	public Actor gradedActor(int classId, int level, PhantomCombatStockLoadout.Variant variant)
	{
		if (variant.grade().getLevel() > PhantomCombatStockLoadout.expertiseAt(PlayerClass.getPlayerClass(classId), level))
		{ throw new IllegalArgumentException("Weapon exceeds stock Expertise at this level"); }
		return actorWithEquipment(classId, level, variant.itemId());
	}

	/** Graded proposals for the same deterministic class/level bands as the original generator. */
	public List<PhantomCombatStockLoadout.Variant> gradedWeapons(long seed, long ordinal)
	{
		final Actor actor = actorAt(seed, ordinal);
		final int rank = PhantomCombatStockLoadout.expertiseAt(PlayerClass.getPlayerClass(actor.classId()), actor.level());
		final var groups = new TreeMap<Integer, List<PhantomCombatStockLoadout.Variant>>();
		for (var variant : PhantomCombatStockLoadout.variants(rank))
		{
			if (variant.mayModelAfterEquipCheck())
			{
				final int key = variant.grade().getLevel() * WeaponType.values().length + variant.family().ordinal();
				groups.computeIfAbsent(key, _ -> new ArrayList<>()).add(variant);
			}
		}
		final var proposed = new ArrayList<PhantomCombatStockLoadout.Variant>();
		for (var family : groups.values())
		{
			// Price bands only diversify the proposal. Capture determines actual damage and legality.
			family.sort(Comparator.comparingInt((PhantomCombatStockLoadout.Variant v) -> v.weapon().getReferencePrice())
				.thenComparingInt(PhantomCombatStockLoadout.Variant::itemId));
			final int last = family.size() - 1;
			proposed.add(family.getFirst());
			if (last >= 2) { proposed.add(family.get(last / 2)); }
			if (last >= 1) { proposed.add(family.getLast()); }
		}
		return List.copyOf(proposed);
	}

	private Actor actorWithEquipment(int classId, int level, int weapon)
	{
		if (SkillData.getInstance().catalogReloaded()) { throw new IllegalStateException("Stock skill generation changed"); }
		final int band = _catalog.band(classId, level);
		if (band == PhantomCombatKnowledge.UNKNOWN || weapon < PhantomCombatKnowledge.UNKNOWN)
		{ throw new IllegalArgumentException("Unknown stock class, level or loadout"); }
		final var profession = _catalog.professions().get(classId);
		final var latest = new TreeMap<Integer, SkillRef>();
		for (var entry : profession.unlocks().entrySet())
		{
			final var rank = entry.getKey();
			if (entry.getValue() <= level)
			{
				latest.merge(rank.skillId(), rank, (first, second) -> first.skillLevel() >= second.skillLevel() ? first : second);
			}
		}
		final var candidates = new ArrayList<Candidate>();
		int heals = 0, buffs = 0, offense = 0;
		for (SkillRef rank : latest.values())
		{
			final var skill = _catalog.definition(rank);
			if (!skill.isActive() || skill.isPassive() || skill.isToggle() || skill.isTransformation()) { continue; }
			final var composition = PhantomSkillInventory.composition(skill);
			final var ability = ability(skill, composition);
			candidates.add(new Candidate(rank, ability, composition.target(), composition.abnormal()));
			if (composition.components().stream().anyMatch(component -> component.kind() == PhantomTacticalCombat.Kind.HEAL)) { heals++; }
			if (ability == Ability.SELF_OR_ALLY_BUFF || ability == Ability.PARTY_BUFF) { buffs++; }
			if (ability == Ability.DIRECT) { offense++; }
		}
		final Role role = heals > 1 && heals >= offense ? Role.HEALER : buffs > offense && buffs > 1 ? Role.SUPPORT
			: PlayerClass.getPlayerClass(classId).isMage() ? Role.MAGIC : Role.PHYSICAL;
		return new Actor(classId, level, band, role, weapon, candidates);
	}

	private static boolean simpleWeapon(int itemId)
	{
		return ItemData.getInstance().getTemplate(itemId) instanceof Weapon stock
			&& stock.getCrystalType().getLevel() == 0 && !stock.hasSkills() && !stock.useWeaponSkillsOnly();
	}

	private static NavigableMap<Integer, List<Integer>> stockTargets(String type)
	{
		final var byLevel = new TreeMap<Integer, List<Integer>>();
		final var templates = NpcData.getInstance().getTemplates(target -> legalTarget(target, type));
		for (NpcTemplate target : templates.stream().sorted(Comparator.comparingInt(NpcTemplate::getId)).toList())
		{ byLevel.computeIfAbsent((int) target.getLevel(), _ -> new ArrayList<>()).add(target.getId()); }
		return byLevel;
	}

	private static boolean legalTarget(NpcTemplate target, String type)
	{
		return target != null && target.isType(type) && target.isTargetable() && !target.isUndying() && !target.isQuestMonster();
	}

	private static Ability ability(org.l2jmobius.gameserver.model.skill.Skill skill, PhantomSkillInventory.Composition composition)
	{
		if (composition.conditional() || skill.hasItemCastPreconditions() || composition.hp() != 0
			|| composition.items() != 0 || composition.charges() != 0 || composition.souls() != 0) { return Ability.NATIVE_CONDITIONS; }
		if (PhantomNativeCombatCapability.mechanics(skill) != null) { return Ability.DIRECT; }
		if (skill.isDebuff() && composition.target().equals("ONE")) { return Ability.DEBUFF; }
		if (!composition.hostile() && skill.isContinuous() && composition.duration() > 0
			&& !"NONE".equals(composition.abnormal()) && !composition.components().isEmpty()
			&& composition.components().stream().allMatch(component -> !component.conditional()
				&& !component.modifiers().isEmpty() && component.modifiers().stream().noneMatch(PhantomSkillInventory.Modifier::conditional)))
		{
			return switch (composition.target())
			{
				case "ONE", "SELF" -> Ability.SELF_OR_ALLY_BUFF;
				case "PARTY" -> Ability.PARTY_BUFF;
				default -> Ability.UNKNOWN;
			};
		}
		return Ability.UNKNOWN;
	}

	public boolean legalRank(Actor actor, SkillRef rank)
	{
		final var profession = _catalog.professions().get(actor.classId());
		return profession != null && _catalog.band(actor.classId(), actor.level()) == actor.band()
			&& profession.theoreticallyLearnable(actor.level(), rank);
	}

	public Plan plan(long seed, long ordinal, Mode mode, Shape shape, int npc)
	{
		return plan(seed, ordinal, mode, shape, npc, actorAt(seed, ordinal));
	}

	/** Chooses one stock target near the lead actor's level. Region-specific routes retain unknown placement. */
	public Plan plan(long seed, long ordinal, Mode mode, Shape shape)
	{
		final Actor actor = actorAt(seed, ordinal);
		int npc = 0;
		if (mode != Mode.PVP && mode != Mode.PK)
		{
			final var choices = _targets.get(targetType(mode));
			final var floor = choices.floorEntry(actor.level());
			final var selected = floor == null ? choices.firstEntry() : floor;
			if (selected != null)
			{ npc = selected.getValue().get(new SplittableRandom(seed ^ ~ordinal).nextInt(selected.getValue().size())); }
		}
		return plan(seed, ordinal, mode, shape, npc, actor);
	}

	Plan plan(long seed, long ordinal, Mode mode, Shape shape, int npc, Actor actor)
	{
		if (ordinal < 0 || npc < 0 || mode == Mode.SOLO_PVE && !shape.equals(new Shape(1, 1))
			|| (mode == Mode.PVP || mode == Mode.PK) && npc != 0)
		{ throw new IllegalArgumentException("Mode/target/roster mismatch"); }
		final var random = new SplittableRandom(seed ^ ordinal);
		final var allies = new ArrayList<Actor>(shape.allies());
		allies.add(actor);
		for (int i = 1; i < shape.allies(); i++) { allies.add(actorAt(random.nextLong(), ordinal)); }
		final var opponents = new ArrayList<Actor>(shape.opponents());
		if (mode == Mode.PVP || mode == Mode.PK)
		{
			for (int i = 0; i < shape.opponents(); i++) { opponents.add(actorAt(random.nextLong(), ordinal)); }
		}
		final var profile = Effects.values()[Math.floorMod(ordinal, Effects.values().length - 1)];
		final var proposals = effects(allies, profile, random);
		final var effects = profile == Effects.UNBUFFED || !proposals.isEmpty() ? profile : Effects.UNKNOWN;
		return describe(seed, ordinal, mode, shape, npc, allies, opponents, effects, proposals);
	}

	Plan capturedSolo(long seed, long ordinal, Actor actor, int npc, SkillRef buff)
	{
		final var proposals = buff == null ? List.<EffectProposal>of() : List.of(new EffectProposal(0, buff, List.of(0)));
		return describe(seed, ordinal, Mode.SOLO_PVE, new Shape(1, 1), npc, List.of(actor), List.of(),
			buff == null ? Effects.UNBUFFED : Effects.SELF_BUFF, proposals);
	}

	private Plan describe(long seed, long ordinal, Mode mode, Shape shape, int npc, List<Actor> allies, List<Actor> opponents,
		Effects effects, List<EffectProposal> proposals)
	{
		final var target = npc == 0 ? null : NpcData.getInstance().getTemplate(npc);
		final Support support;
		if (mode == Mode.PVP || mode == Mode.PK) { support = Support.PROPOSAL_ONLY; }
		else if (!legalTarget(target, targetType(mode))) { support = Support.UNKNOWN_TARGET; }
		else
		{
			support = switch (mode)
			{
				case SOLO_PVE -> Support.SCALAR_REQUIRES_CAPTURE;
				case RIFT, SSQ -> Support.UNKNOWN_ROUTE;
				default -> Support.PROPOSAL_ONLY;
			};
		}
		final String id = digest("combat-scenario/038/1/" + fingerprint() + "/" + seed + "/" + ordinal + "/" + mode
			+ "/" + shape + "/" + npc + "/" + allies + "/" + opponents + "/" + effects + "/" + proposals);
		return new Plan(id, fingerprint(), seed, ordinal, mode, shape, npc, allies, opponents, effects, proposals, support);
	}

	private static String targetType(Mode mode)
	{
		return switch (mode)
		{
			case RAID -> "RaidBoss";
			case EPIC -> "GrandBoss";
			default -> "Monster";
		};
	}

	private static List<EffectProposal> effects(List<Actor> allies, Effects profile, SplittableRandom random)
	{
		final var result = new ArrayList<EffectProposal>();
		final boolean party = profile == Effects.PARTY_FULL || profile == Effects.PARTY_PARTIAL;
		if (profile == Effects.UNBUFFED || party && allies.size() < 2) { return List.of(); }
		final var slots = new java.util.HashSet<String>();
		for (int donor = 0; donor < (party ? allies.size() : 1); donor++)
		{
			final var candidates = allies.get(donor).candidates().stream().filter(candidate -> switch (profile)
			{
				case SELF_BUFF -> candidate.ability() == Ability.SELF_OR_ALLY_BUFF;
				case PARTY_PARTIAL -> candidate.ability() == Ability.SELF_OR_ALLY_BUFF && candidate.target().equals("ONE");
				case PARTY_FULL -> candidate.ability() == Ability.PARTY_BUFF;
				case DEBUFF -> candidate.ability() == Ability.DEBUFF;
				default -> false;
			}).filter(candidate -> !slots.contains(candidate.abnormal())).toList();
			if (candidates.isEmpty()) { continue; }
			final var candidate = candidates.get(random.nextInt(candidates.size()));
			slots.add(candidate.abnormal());
			final var recipients = switch (profile)
			{
				case PARTY_PARTIAL -> List.of((donor + 1) % allies.size());
				case PARTY_FULL -> java.util.stream.IntStream.range(0, allies.size()).boxed().toList();
				case DEBUFF -> List.<Integer>of(); // The proposal targets the opposing side.
				default -> List.of(donor);
			};
			result.add(new EffectProposal(donor, candidate.rank(), recipients));
		}
		return List.copyOf(result);
	}

	static String digest(String value)
	{
		try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
		catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
	}

	private static String stockFingerprint(Path root, String skills) throws IOException
	{
		try
		{
			final var digest = MessageDigest.getInstance("SHA-256");
			digest.update(("combat-scenario-stock/1/" + skills + "\n").getBytes(StandardCharsets.UTF_8));
			PhantomCombatContextCatalog.hashFile(root, root.resolve("data/stats/players/initialEquipment.xml"), digest);
			for (String relative : List.of("data/stats/items", "data/stats/npcs"))
			{
				try (var paths = Files.walk(root.resolve(relative)))
				{
					for (Path path : paths.filter(file -> file.toString().endsWith(".xml")).sorted().toList())
					{ PhantomCombatContextCatalog.hashFile(root, path, digest); }
				}
			}
			return HexFormat.of().formatHex(digest.digest());
		}
		catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
	}
}
