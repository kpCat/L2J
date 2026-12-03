package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

import org.l2jmobius.gameserver.config.ServerConfig;
import org.l2jmobius.gameserver.data.xml.ExperienceData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.effects.AbstractEffect;
import org.l2jmobius.gameserver.model.item.Armor;
import org.l2jmobius.gameserver.model.itemcontainer.Inventory;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Acquisition;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Context;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Effects;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Group;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionModel.SkillRef;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionService;

/** Build at startup or in an offline process after loading the stock definitions. */
public final class PhantomCombatContextCatalog
{
	public record Interval(int first, int last) { }
	public record Profession(int id, List<Interval> intervals, Map<SkillRef, Integer> unlocks)
	{
		public Profession
		{
			intervals = List.copyOf(intervals);
			unlocks = Map.copyOf(unlocks);
		}

		public boolean theoreticallyLearnable(int level, SkillRef rank)
		{
			return level >= intervals.getFirst().first() && level <= intervals.getLast().last()
				&& level >= unlocks.getOrDefault(rank, Integer.MAX_VALUE);
		}

		/** Call after checking the actor's learned slot. This does not establish how the skill was acquired. */
		public Acquisition originOfKnownRank(int level, SkillRef rank)
		{
			return theoreticallyLearnable(level, rank) ? Acquisition.CLASS_TREE : Acquisition.OTHER_NATIVE;
		}
	}

	private final Map<Integer, Profession> _professions;
	private final Map<SkillRef, Skill> _definitions;
	private final String _fingerprint;
	private final int _missingDefinitions;

	private PhantomCombatContextCatalog(Map<Integer, Profession> professions, Map<SkillRef, Skill> definitions,
		String fingerprint, int missingDefinitions)
	{
		_professions = Map.copyOf(professions);
		_definitions = Map.copyOf(definitions);
		_fingerprint = fingerprint;
		_missingDefinitions = missingDefinitions;
	}

	public static PhantomCombatContextCatalog load(Path datapack) throws IOException
	{
		final Path root = datapack.toRealPath();
		if (ServerConfig.DATAPACK_ROOT == null || !root.equals(ServerConfig.DATAPACK_ROOT.toPath().toRealPath()))
		{ throw new IOException("Catalogue requires the active stock data root"); }
		final var professions = new TreeMap<Integer, Profession>();
		final var definitions = new HashMap<SkillRef, Skill>();
		final var missing = new java.util.HashSet<SkillRef>();
		// ExperienceData stores an exclusive bound, as used by PlayerStat when admitting progression.
		final int maximum = ExperienceData.getInstance().getMaxLevel() - 1;
		final var tiers = java.util.Arrays.stream(PlayerClass.values()).map(PlayerClass::level).distinct()
			.map(PhantomProgressionService::minimumProfessionLevel).toList();
		for (int id : PhantomSkillInventory.classIds())
		{
			final int minimum = PhantomProgressionService.minimumProfessionLevel(PlayerClass.getPlayerClass(id).level());
			if (minimum > maximum) { continue; }
			final var boundaries = new TreeSet<Integer>();
			boundaries.add(minimum);
			boundaries.add(maximum + 1);
			tiers.stream().filter(level -> level > minimum && level <= maximum).forEach(boundaries::add);
			final var unlocks = new HashMap<SkillRef, Integer>();
			for (var entry : PhantomSkillInventory.theoretical(id))
			{
				final var rank = entry.skill();
				if (entry.minimumCharacterLevel() > maximum) { continue; }
				final var definition = SkillData.getInstance().getSkill(rank.skillId(), rank.skillLevel());
				if (definition == null || definition.getLevel() != rank.skillLevel() || definition.getId() != rank.skillId())
				{
					missing.add(rank);
					continue;
				}
				definitions.put(rank, definition);
				final int unlock = Math.max(minimum, entry.minimumCharacterLevel());
				unlocks.merge(rank, unlock, Math::min);
				boundaries.add(unlock);
			}
			final var intervals = new ArrayList<Interval>();
			int start = minimum;
			for (int end : boundaries.tailSet(minimum, false))
			{
				for (; start < end; start += 5) { intervals.add(new Interval(start, Math.min(start + 4, end - 1))); }
				start = end;
			}
			professions.put(id, new Profession(id, intervals, unlocks));
		}
		if (professions.isEmpty() || definitions.isEmpty()) { throw new IOException("Stock combat catalogue is empty"); }
		return new PhantomCombatContextCatalog(professions, definitions, fingerprint(root, professions), missing.size());
	}

	public Map<Integer, Profession> professions() { return _professions; }
	public int resolvedRanks() { return _definitions.size(); }
	public int missingDefinitions() { return _missingDefinitions; }
	public String fingerprint() { return _fingerprint; }
	Skill definition(SkillRef rank) { return _definitions.get(rank); }

	public int band(int classId, int level)
	{
		final var profession = _professions.get(classId);
		if (profession != null)
		{
			for (Interval interval : profession.intervals())
			{
				if (interval.first() <= level && level <= interval.last()) { return interval.first(); }
			}
		}
		return PhantomCombatKnowledge.UNKNOWN;
	}

	/** Compare native definition identity and the learned slot, including acquired non-class-tree ranks. */
	Context capture(Player own, Skill skill, PhantomCombatExperience.Context stock)
	{
		final var rank = new SkillRef(skill.getId(), skill.getLevel());
		final int level = own.getLevel();
		final int levelBand = band(stock.clazz(), level);
		if (levelBand == PhantomCombatKnowledge.UNKNOWN || own.getActiveClass() != stock.clazz() || SkillData.getInstance().catalogReloaded()
			|| own.getKnownSkill(skill.getId()) != skill
			|| SkillData.getInstance().getSkill(rank.skillId(), rank.skillLevel()) != skill) { return null; }
		final var party = own.getParty();
		final Group group = party == null ? null : new Group(Math.clamp(party.getMemberCount(), 1, 9), 0, 0, 0,
			stock.route() == PhantomTacticalDecision.RAID_DAMAGE_ROUTE || stock.route() == PhantomTacticalDecision.EPIC_DAMAGE_ROUTE, 0, 0);
		final var weapon = own.getActiveWeaponItem();
		final var chest = own.getInventory().getPaperdollItem(Inventory.PAPERDOLL_CHEST);
		final int weaponType = weapon == null ? 0 : weapon.getItemType().ordinal() + 1;
		final int armorType = chest != null && chest.getTemplate() instanceof Armor armor ? armor.getItemType().ordinal() + 1 : 0;
		final int armorGrade = chest == null ? 0 : chest.getTemplate().getCrystalType().getLevel();
		final int equipment = weaponType | (armorType << 8) | (armorGrade << 16);
		return new Context(stock.route(), stock.clazz(), levelBand, stock.gear(), stock.targetArchetype(), stock.targetGear(),
			stock.ownResources(), stock.situation(), captureEffects(own, skill), group, 0, level, equipment,
			_professions.get(stock.clazz()).originOfKnownRank(level, rank));
	}

	static Effects captureEffects(Player own, Skill action)
	{
		int self = 0, party = 0, other = 0, debuffs = 0;
		long control = 0;
		final var ownParty = own.getParty();
		for (var info : own.getEffectList().getEffects())
		{
			if (!info.isInUse()) { continue; }
			final var skill = info.getSkill();
			final var source = info.getEffector();
			if (skill.isDebuff()) { debuffs++; }
			else if (source == own) { self++; }
			else if (ownParty != null && source instanceof Player player && player.getParty() == ownParty) { party++; }
			else { other++; }
			control = controlIdentity(control, skill, info.getEffects());
		}
		final var stat = own.getStat();
		return Effects.observed(self, party, other, debuffs, control, stat.getPAtk(null), stat.getMAtk(null, action),
			stat.getPDef(null), stat.getMDef(null, null), stat.getMoveSpeed(), stat.getPAtkSpd(), stat.getMAtkSpd(),
			stat.getMpConsume(action) + stat.getMpInitialConsume(action));
	}

	static long controlIdentity(long current, Skill skill, Iterable<AbstractEffect> activeEffects)
	{
		for (AbstractEffect effect : activeEffects)
		{
			if (switch (effect.getEffectType())
			{
				case FEAR, MUTE, PARALYZE, ROOT, SLEEP, STUN -> true;
				default -> false;
			})
			{
				final long identity = PhantomCombatKnowledge.pair(skill.getId(), skill.getLevel());
				return current == 0 || current == identity ? identity : Effects.MULTIPLE_CONTROLS;
			}
		}
		return current;
	}

	private static String fingerprint(Path datapack, Map<Integer, Profession> professions) throws IOException
	{
		try
		{
			final var digest = MessageDigest.getInstance("SHA-256");
			digest.update(("combat-context/" + PhantomCombatKnowledge.SCHEMA + "\n").getBytes(StandardCharsets.UTF_8));
			for (Profession profession : professions.values())
			{
				digest.update((profession.id() + ":" + profession.intervals() + "\n").getBytes(StandardCharsets.UTF_8));
				profession.unlocks().entrySet().stream().sorted(Map.Entry.comparingByKey(
					java.util.Comparator.comparingInt(SkillRef::skillId).thenComparingInt(SkillRef::skillLevel)))
					.forEach(entry -> digest.update((entry.getKey() + "=" + entry.getValue() + "\n").getBytes(StandardCharsets.UTF_8)));
			}
			hashFile(datapack, datapack.resolve("data/stats/players/experience.xml"), digest);
			hashFile(datapack, datapack.resolve("data/EnchantSkillGroups.xml"), digest);
			hashFile(datapack, datapack.resolve("data/stats/statBonus.xml"), digest);
			for (String relative : List.of("data/stats/players/skillTrees", "data/stats/skills"))
			{
				try (var paths = Files.walk(datapack.resolve(relative)))
				{
					for (Path file : paths.filter(path -> path.toString().endsWith(".xml")).sorted().toList())
					{
						hashFile(datapack, file, digest);
					}
				}
			}
			return HexFormat.of().formatHex(digest.digest());
		}
		catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
	}

	static void hashFile(Path root, Path file, MessageDigest digest) throws IOException
	{
		digest.update(root.relativize(file).toString().replace('\\', '/').getBytes(StandardCharsets.UTF_8));
		digest.update((byte) 0);
		try (var stream = new java.security.DigestInputStream(Files.newInputStream(file), digest))
		{
			stream.transferTo(java.io.OutputStream.nullOutputStream());
		}
		digest.update((byte) 0);
	}
}
