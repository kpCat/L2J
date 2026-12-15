package org.l2jmobius.gameserver.phantoms.combat;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.l2jmobius.gameserver.model.actor.NpcSupportMagic.Route;
import org.l2jmobius.gameserver.model.actor.LizardmenKillSupport.Preset;
import org.l2jmobius.gameserver.model.actor.SeedInfinityWorms;
import org.l2jmobius.gameserver.model.actor.instance.RaidPairPosition;
import org.l2jmobius.gameserver.model.actor.instance.TamedBeast;
import org.l2jmobius.gameserver.model.item.type.WeaponType;

/** Exact private setup for a recipe. Empty setup is represented by the legacy recipe itself. */
public record AcademyScenarioSpec(List<Actor> left, List<Actor> right, List<Npc> npcs, String encounter, List<Status> statuses, NpcCast npcCast,
	ReagentCast reagentCast, TrapCast trapCast, CubicMode cubicMode, SupportGrant supportGrant, PetMeal petMeal, PetCall petCall, Revival revival)
{
	public record Actor(int level, String loadout, Gear gear, BeastShots beastShots, int initialHpPermille)
	{
		public Actor(int level, String loadout) { this(level, loadout, null); }
		public Actor(int level, String loadout, Gear gear) { this(level, loadout, gear, null); }
		public Actor(int level, String loadout, Gear gear, BeastShots beastShots) { this(level, loadout, gear, beastShots, 0); }

		public Actor
		{
			if (level < 1 || level > 85 || !loadout.matches("[a-z0-9_-]{1,48}") || initialHpPermille < 0 || initialHpPermille >= 1000)
			{ throw new IllegalArgumentException("ACADEMY_ACTOR_SPEC"); }
		}

		String encode()
		{
			if (initialHpPermille != 0)
			{
				return level + ":" + loadout + ":" + (gear == null ? "" : gear.encode()) + ":"
					+ (beastShots == null ? "" : beastShots.encode()) + ":" + initialHpPermille;
			}
			return level + ":" + loadout + (gear == null && beastShots == null ? "" : ":" + (gear == null ? "" : gear.encode()))
				+ (beastShots == null ? "" : ":" + beastShots.encode());
		}
	}

	/** The stone identifies the stock route and element. Power is the resulting weapon or armor value. */
	public record Attribute(int stone, int power)
	{
		public Attribute { if (stone <= 0 || power <= 0) { throw new IllegalArgumentException("ACADEMY_ATTRIBUTE_SPEC"); } }
	}

	public record Augment(int stone, int first, int second)
	{
		public Augment
		{
			if (stone <= 0 || first < 1 || first > 65535 || second < 1 || second > Short.MAX_VALUE)
			{ throw new IllegalArgumentException("ACADEMY_AUGMENT_SPEC"); }
		}

		public int packed() { return (second << 16) | first; }
	}

	public record Piece(int id, int enchant, List<Attribute> attributes, Augment augment, int mana)
	{
		public Piece(int id, int enchant) { this(id, enchant, List.of()); }
		public Piece(int id, int enchant, List<Attribute> attributes) { this(id, enchant, attributes, null); }
		public Piece(int id, int enchant, List<Attribute> attributes, Augment augment) { this(id, enchant, attributes, augment, -1); }

		public Piece
		{
			attributes = List.copyOf(attributes);
			if (id <= 0 || enchant < 0 || attributes.size() > 3 || mana < -1 || mana == 0)
			{ throw new IllegalArgumentException("ACADEMY_PIECE_SPEC"); }
		}

		String encode()
		{
			return id + "." + enchant + attributes.stream().map(attribute -> "." + attribute.stone() + "." + attribute.power())
				.collect(Collectors.joining()) + (augment == null ? "" : "~" + augment.stone + "." + augment.first + "." + augment.second)
				+ (mana < 0 ? "" : "!" + mana);
		}

		static Piece decode(String encoded)
		{
			final var state = encoded.split("!", -1);
			if (state.length > 2 || state.length == 2 && !state[1].matches("[1-9][0-9]{0,8}"))
			{ throw new IllegalArgumentException("ACADEMY_TALISMAN_MANA_FIELDS"); }
			final var groups = state[0].split("~", -1);
			if (groups.length > 2) { throw new IllegalArgumentException("ACADEMY_AUGMENT_FIELDS"); }
			final var parts = groups[0].split("\\.", -1);
			if (parts.length < 2 || parts.length > 8 || parts.length % 2 != 0)
			{ throw new IllegalArgumentException("ACADEMY_GEAR_PIECE_FIELDS"); }
			final var attributes = new java.util.ArrayList<Attribute>();
			for (int i = 2; i < parts.length; i += 2)
			{ attributes.add(new Attribute(Integer.parseInt(parts[i]), Integer.parseInt(parts[i + 1]))); }
			final Augment augment;
			if (groups.length == 2)
			{
				final var choice = groups[1].split("\\.", -1);
				if (choice.length != 3) { throw new IllegalArgumentException("ACADEMY_AUGMENT_FIELDS"); }
				augment = new Augment(Integer.parseInt(choice[0]), Integer.parseInt(choice[1]), Integer.parseInt(choice[2]));
			}
			else { augment = null; }
			return new Piece(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), attributes, augment,
				state.length == 2 ? Integer.parseInt(state[1]) : -1);
		}
	}

	public record Supply(int id, int count)
	{
		public Supply { if (id <= 0 || count < 1 || count > 4096) { throw new IllegalArgumentException("ACADEMY_SUPPLY_SPEC"); } }
	}

	public enum Shot { NONE, SS, SPS, BSS }

	/** Ordered paperdoll, finite stock and an independent automatic shot mode. Empty pieces means unarmed. */
	public record Gear(List<Piece> pieces, List<Supply> supplies, Shot shot, int shots, List<Integer> dyes, int shotId)
	{
		public Gear(List<Piece> pieces, List<Supply> supplies, Shot shot, int shots) { this(pieces, supplies, shot, shots, List.of()); }
		public Gear(List<Piece> pieces, List<Supply> supplies, Shot shot, int shots, List<Integer> dyes)
		{ this(pieces, supplies, shot, shots, dyes, 0); }

		public Gear
		{
			pieces = List.copyOf(pieces);
			supplies = List.copyOf(supplies);
			dyes = List.copyOf(dyes);
			if (pieces.size() > 25 || supplies.size() > 64 || supplies.stream().map(Supply::id).distinct().count() != supplies.size()
				|| shots < 0 || shots > 4096 || shotId < 0 || shot == null || shot == Shot.NONE && (shots != 0 || shotId != 0)
				|| shotId != 0 && supplies.stream().anyMatch(supply -> supply.id() == shotId)
				|| dyes.size() > 3 || dyes.stream().anyMatch(id -> id <= 0))
			{ throw new IllegalArgumentException("ACADEMY_GEAR_SPEC"); }
		}

		String encode()
		{
			return pieces.stream().map(Piece::encode).collect(Collectors.joining("-")) + "_"
				+ supplies.stream().map(s -> s.id() + "." + s.count()).collect(Collectors.joining("-")) + "_" + shot + "_" + shots
				+ "_" + dyes.stream().map(Object::toString).collect(Collectors.joining("-")) + (shotId == 0 ? "" : "_" + shotId);
		}

		static Gear decode(String encoded)
		{
			final var fields = encoded.split("_", -1);
			if (fields.length != 5 && (fields.length != 6 || !fields[5].matches("[1-9][0-9]*")))
			{ throw new IllegalArgumentException("ACADEMY_GEAR_FIELDS"); }
			return new Gear(fields[0].isEmpty() ? List.of() : Arrays.stream(fields[0].split("-", -1)).map(Piece::decode).toList(),
				pairs(fields[1]).stream().map(pair -> new Supply(pair[0], pair[1])).toList(),
				Shot.valueOf(fields[2]), Integer.parseInt(fields[3]), fields[4].isEmpty() ? List.of()
					: Arrays.stream(fields[4].split("-", -1)).map(Integer::valueOf).toList(), fields.length == 6 ? Integer.parseInt(fields[5]) : 0);
		}
	}

	/** An exact control item and pet level, or an exact skill ID and summoning rank. */
	public record Link(boolean pet, int id, int rank)
	{
		public Link
		{
			if (id <= 0 || rank <= 0) { throw new IllegalArgumentException("ACADEMY_LINK_SPEC"); }
		}

		private String encode() { return (pet ? "p" : "s") + id + "." + rank; }

		private static Link decode(String link)
		{
			if (!link.matches("[ps][1-9][0-9]{0,8}\\.[1-9][0-9]{0,8}"))
			{ throw new IllegalArgumentException("ACADEMY_LINK_SPEC"); }
			final int split = link.indexOf('.');
			return new Link(link.charAt(0) == 'p', Integer.parseInt(link.substring(1, split)), Integer.parseInt(link.substring(split + 1)));
		}
	}

	public record BeastShots(Link source, Shot mode, int item, int count, boolean automatic)
	{
		public BeastShots
		{
			if (source == null || mode == null || count < 0 || count > 10000
				|| (mode == Shot.NONE ? item != 0 || count != 0 || automatic : item <= 0))
			{ throw new IllegalArgumentException("ACADEMY_BEAST_SHOT_SPEC"); }
		}

		private String encode() { return source.encode() + "_" + mode + "_" + item + "_" + count + "_" + (automatic ? "auto" : "manual"); }

		private static BeastShots decode(String text)
		{
			final var fields = text.split("_", -1);
			if (fields.length != 5 || !List.of("auto", "manual").contains(fields[4]))
			{ throw new IllegalArgumentException("ACADEMY_BEAST_SHOT_FIELDS"); }
			return new BeastShots(Link.decode(fields[0]), Shot.valueOf(fields[1]), Integer.parseInt(fields[2]), Integer.parseInt(fields[3]),
				fields[4].equals("auto"));
		}
	}

	/** A link selects the companion of the indexed player. Plain indices keep their original meaning. */
	public record Status(int source, int recipient, int id, int rank, boolean retain, boolean acquire, int itemId,
		Link sourceLink, Link recipientLink, int agathionId)
	{
		public Status(int source, int recipient, int id, int rank) { this(source, recipient, id, rank, false); }
		public Status(int source, int recipient, int id, int rank, boolean retain)
		{ this(source, recipient, id, rank, retain, false, 0); }
		public Status(int source, int recipient, int id, int rank, boolean retain, boolean acquire, int itemId)
		{ this(source, recipient, id, rank, retain, acquire, itemId, null, null); }
		public Status(int source, int recipient, int id, int rank, boolean retain, boolean acquire, int itemId, Link sourceLink, Link recipientLink)
		{ this(source, recipient, id, rank, retain, acquire, itemId, sourceLink, recipientLink, 0); }

		static Status agathion(int actor, int skillId, int rank, int agathionId)
		{ return new Status(actor, actor, skillId, rank, true, false, 0, null, null, agathionId); }

		public Status
		{
			if (source < 0 || recipient < 0 || id <= 0 || rank <= 0 || itemId < 0 || acquire && itemId != 0
				|| sourceLink != null && (acquire || itemId > 0) || agathionId < 0
				|| agathionId > 0 && (source != recipient || sourceLink != null || recipientLink != null || acquire || itemId > 0))
			{ throw new IllegalArgumentException("ACADEMY_STATUS_SPEC"); }
		}

		String encode()
		{
			return endpoint(source, sourceLink) + ":" + endpoint(recipient, recipientLink) + ":" + id + ":" + rank + (retain ? ":hold" : "")
				+ (agathionId > 0 ? ":agathion" + agathionId : acquire ? ":acquire" : itemId > 0 ? ":item" + itemId : "");
		}

		private static String endpoint(int slot, Link link) { return slot + (link == null ? "" : "~" + link.encode()); }
		private static Link link(String[] endpoint) { return endpoint.length == 1 ? null : Link.decode(endpoint[1]); }

		static Status decode(String encoded)
		{
			final var fields = encoded.split(":", -1);
			if (fields.length < 4 || fields.length > 6) { throw new IllegalArgumentException("ACADEMY_STATUS_FIELDS"); }
			final boolean retain = fields.length > 4 && fields[4].equals("hold");
			final int next = retain ? 5 : 4;
			final String provider = fields.length > next ? fields[next] : "";
			if (fields.length > next + 1 || fields.length > next && !(provider.equals("acquire") || provider.matches("(?:item|agathion)[1-9][0-9]{0,8}")))
			{ throw new IllegalArgumentException("ACADEMY_STATUS_PROVIDER"); }
			final var source = fields[0].split("~", -1);
			final var recipient = fields[1].split("~", -1);
			if (source.length > 2 || recipient.length > 2) { throw new IllegalArgumentException("ACADEMY_STATUS_ENDPOINT"); }
			return new Status(Integer.parseInt(source[0]), Integer.parseInt(recipient[0]), Integer.parseInt(fields[2]), Integer.parseInt(fields[3]),
				retain, provider.equals("acquire"), provider.startsWith("item") ? Integer.parseInt(provider.substring(4)) : 0,
				link(source), link(recipient), provider.startsWith("agathion") ? Integer.parseInt(provider.substring(8)) : 0);
		}
	}

	public enum Pull { DAMAGE, TEMPTATION }

	public record Plasma(int signal, int previous, int bonusRank)
	{
		public Plasma
		{
			if (signal < 1 || signal > 3 || previous < 0 || previous > 2 || bonusRank < 0 || bonusRank > 2
				|| (bonusRank > 0) != (previous == 2)) { throw new IllegalArgumentException("ACADEMY_MAGUEN_PLASMA"); }
		}
	}

	public record Npc(int id, int level, int hpPermille, boolean raidFocus, Pull pull, int herbItem, Plasma plasma)
	{
		public Npc(int id, int level) { this(id, level, 1000); }
		public Npc(int id, int level, int hpPermille) { this(id, level, hpPermille, false); }
		public Npc(int id, int level, int hpPermille, boolean raidFocus) { this(id, level, hpPermille, raidFocus, null); }
		public Npc(int id, int level, int hpPermille, boolean raidFocus, Pull pull) { this(id, level, hpPermille, raidFocus, pull, 0); }
		public Npc(int id, int level, int hpPermille, boolean raidFocus, Pull pull, int herbItem)
		{ this(id, level, hpPermille, raidFocus, pull, herbItem, null); }

		public Npc
		{
			if (id <= 0 || level <= 0 || hpPermille < 1 || hpPermille > 1000 || pull != null && (hpPermille != 1000 || raidFocus)
				|| herbItem < 0 || herbItem > 0 && (raidFocus || pull != null)
				|| plasma != null && (raidFocus || pull != null || herbItem != 0))
			{ throw new IllegalArgumentException("ACADEMY_NPC_SPEC"); }
		}

		String encode()
		{
			return id + ":" + level + (hpPermille == 1000 ? "" : ":" + hpPermille)
				+ (raidFocus ? ":focus" : pull != null ? ":pull-" + pull.name() : herbItem != 0 ? ":herb-" + herbItem
					: plasma != null ? ":plasma-" + plasma.signal() + plasma.previous() + plasma.bonusRank() : "");
		}

		static Npc decode(String encoded)
		{
			final var values = encoded.split(":", -1);
			final String last = values[values.length - 1];
			final boolean focus = last.equals("focus");
			final var pull = last.startsWith("pull-") ? Pull.valueOf(last.substring("pull-".length())) : null;
			final boolean herb = last.startsWith("herb-");
			final boolean hasPlasma = last.startsWith("plasma-");
			if (hasPlasma && !last.matches("plasma-[1-3][0-2][0-2]")) { throw new IllegalArgumentException("ACADEMY_MAGUEN_PLASMA"); }
			final var plasma = hasPlasma ? new Plasma(last.charAt(7) - '0', last.charAt(8) - '0', last.charAt(9) - '0') : null;
			final int item = herb ? Integer.parseInt(last.substring("herb-".length())) : 0;
			if (herb && item <= 0) { throw new IllegalArgumentException("ACADEMY_HERB_ITEM"); }
			final int fields = values.length - (focus || pull != null || herb || hasPlasma ? 1 : 0);
			if (fields < 2 || fields > 3) { throw new IllegalArgumentException("ACADEMY_NPC_FIELDS"); }
			return new Npc(Integer.parseInt(values[0]), Integer.parseInt(values[1]), fields == 3 ? Integer.parseInt(values[2]) : 1000, focus, pull, item, plasma);
		}
	}

	public static final int MIN_RAID_PARTY = 6;

	/** NPC roster slot, allied recipient slot or -1 for self, and the exact stock rank. */
	public record NpcCast(int source, int recipient, int id, int rank, WeaponType reflectWeapon, boolean absorbProbe,
		boolean reinforcementDefense, boolean raidRecovery, boolean fieldSupport, Preset killReward, WormState wormState, int allyRecipient,
		BeastTraining beastTraining)
	{
		public NpcCast
		{
			if (source < 0 || recipient < -1 || id <= 0 || rank <= 0 || reflectWeapon != null && (recipient != 0
				|| reflectWeapon != WeaponType.SWORD && reflectWeapon != WeaponType.BOW && reflectWeapon != WeaponType.CROSSBOW)
				|| absorbProbe && reflectWeapon != null || reinforcementDefense && (source != 0 || recipient <= 0 || reflectWeapon != null || absorbProbe)
				|| raidRecovery && (recipient < 0 || reflectWeapon != null || absorbProbe || reinforcementDefense)
				|| fieldSupport && (source != 0 || recipient != 0 || reflectWeapon != null || absorbProbe || reinforcementDefense || raidRecovery)
				|| killReward != null && !fieldSupport
				|| allyRecipient < -1 || allyRecipient >= 0 && (allyRecipient == source || recipient != 0 || reflectWeapon != null
					|| absorbProbe || reinforcementDefense || raidRecovery || fieldSupport || wormState != null)
				|| beastTraining != null && (source != 0 || recipient != 0 || rank != 1 || reflectWeapon != null || absorbProbe
					|| reinforcementDefense || raidRecovery || fieldSupport || wormState != null || allyRecipient >= 0)
				|| wormState != null && (recipient < 0 || reflectWeapon != null || absorbProbe || reinforcementDefense || raidRecovery
					|| fieldSupport || !SeedInfinityWorms.ranks(id).contains(rank) || SeedInfinityWorms.direct(id) != (wormState.hpPermille() > 0)))
			{ throw new IllegalArgumentException("ACADEMY_NPC_CAST_SPEC"); }
		}

		public NpcCast(int source, int recipient, int id, int rank) { this(source, recipient, id, rank, null, false); }
		public NpcCast(int source, int recipient, int id, int rank, WeaponType reflectWeapon)
		{ this(source, recipient, id, rank, reflectWeapon, false); }
		public NpcCast(int source, int recipient, int id, int rank, WeaponType reflectWeapon, boolean absorbProbe)
		{ this(source, recipient, id, rank, reflectWeapon, absorbProbe, false); }
		public NpcCast(int source, int recipient, int id, int rank, WeaponType reflectWeapon, boolean absorbProbe, boolean reinforcementDefense)
		{ this(source, recipient, id, rank, reflectWeapon, absorbProbe, reinforcementDefense, false); }
		public NpcCast(int source, int recipient, int id, int rank, WeaponType reflectWeapon, boolean absorbProbe, boolean reinforcementDefense, boolean raidRecovery)
		{ this(source, recipient, id, rank, reflectWeapon, absorbProbe, reinforcementDefense, raidRecovery, false); }
		public NpcCast(int source, int recipient, int id, int rank, WeaponType reflectWeapon, boolean absorbProbe, boolean reinforcementDefense,
			boolean raidRecovery, boolean fieldSupport)
		{ this(source, recipient, id, rank, reflectWeapon, absorbProbe, reinforcementDefense, raidRecovery, fieldSupport, null); }

		public NpcCast(int source, int recipient, int id, int rank, WeaponType reflectWeapon, boolean absorbProbe, boolean reinforcementDefense,
			boolean raidRecovery, boolean fieldSupport, Preset killReward)
		{ this(source, recipient, id, rank, reflectWeapon, absorbProbe, reinforcementDefense, raidRecovery, fieldSupport, killReward, null); }

		public NpcCast(int source, int recipient, int id, int rank, WeaponType reflectWeapon, boolean absorbProbe, boolean reinforcementDefense,
			boolean raidRecovery, boolean fieldSupport, Preset killReward, WormState wormState)
		{ this(source, recipient, id, rank, reflectWeapon, absorbProbe, reinforcementDefense, raidRecovery, fieldSupport, killReward, wormState, -1); }

		public NpcCast(int source, int recipient, int id, int rank, WeaponType reflectWeapon, boolean absorbProbe, boolean reinforcementDefense,
			boolean raidRecovery, boolean fieldSupport, Preset killReward, WormState wormState, int allyRecipient)
		{ this(source, recipient, id, rank, reflectWeapon, absorbProbe, reinforcementDefense, raidRecovery, fieldSupport, killReward, wormState, allyRecipient, null); }

		static NpcCast healAlly(int source, int target, int id, int rank)
		{ return new NpcCast(source, 0, id, rank, null, false, false, false, false, null, null, target); }

		static NpcCast fieldSupport(int id, int rank)
		{ return new NpcCast(0, 0, id, rank, null, false, false, false, true); }

		static NpcCast killReward(int id, int rank, Preset reward)
		{ return new NpcCast(0, 0, id, rank, null, false, false, false, true, java.util.Objects.requireNonNull(reward)); }

		static NpcCast selectingWorm(int id, int rank, WormState state)
		{ return new NpcCast(0, 0, id, rank, null, false, false, false, false, null, java.util.Objects.requireNonNull(state)); }

		static NpcCast beastTraining(int id, BeastTraining training)
		{ return new NpcCast(0, 0, id, 1, null, false, false, false, false, null, null, -1, java.util.Objects.requireNonNull(training)); }

		String encode()
		{
			return source + ":" + recipient + ":" + id + ":" + rank
				+ (beastTraining != null ? ":" + beastTraining.encode() : allyRecipient >= 0 ? ":NPC_HEAL_" + allyRecipient
					: wormState != null ? ":WORM_" + wormState.abnormalLevel() + "_" + wormState.hpPermille()
					: killReward != null ? ":KILL_REWARD_" + killReward.name()
					: fieldSupport ? ":FIELD_SUPPORT" : raidRecovery ? ":RAID_RECOVERY" : reinforcementDefense ? ":REINFORCEMENT_DEFENSE"
					: absorbProbe ? ":ABSORB" : reflectWeapon == null ? "" : ":" + reflectWeapon.name());
		}

		static NpcCast decode(String encoded)
		{
			final var parts = encoded.split(":", -1);
			if (parts.length != 4 && parts.length != 5) { throw new IllegalArgumentException("ACADEMY_NPC_CAST_FIELDS"); }
			final boolean absorb = parts.length == 5 && parts[4].equals("ABSORB");
			final boolean defense = parts.length == 5 && parts[4].equals("REINFORCEMENT_DEFENSE");
			final boolean recovery = parts.length == 5 && parts[4].equals("RAID_RECOVERY");
			final String prefix = "KILL_REWARD_";
			final var reward = parts.length == 5 && parts[4].startsWith(prefix) ? Preset.valueOf(parts[4].substring(prefix.length())) : null;
			final boolean field = reward != null || parts.length == 5 && parts[4].equals("FIELD_SUPPORT");
			final var worm = parts.length == 5 && parts[4].startsWith("WORM_") ? WormState.decode(parts[4]) : null;
			final var training = parts.length == 5 && parts[4].startsWith("BEAST_") ? BeastTraining.decode(parts[4]) : null;
			final int ally = parts.length == 5 && parts[4].matches("NPC_HEAL_[0-8]") ? parts[4].charAt(parts[4].length() - 1) - '0' : -1;
			return new NpcCast(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2]), Integer.parseInt(parts[3]),
				parts.length == 5 && !absorb && !defense && !recovery && !field && worm == null && ally < 0 && training == null
					? WeaponType.valueOf(parts[4]) : null,
				absorb, defense, recovery, field, reward, worm, ally, training);
		}
	}

	/** An existing trained variant from the native Beast Farm outcomes. */
	public record BeastTraining(int foodId, TamedBeast.TrainingProfile profile)
	{
		public BeastTraining
		{
			java.util.Objects.requireNonNull(profile);
			if (foodId != TamedBeast.GOLDEN_SPICE && foodId != TamedBeast.CRYSTAL_SPICE)
			{ throw new IllegalArgumentException("ACADEMY_BEAST_TRAINING_FOOD"); }
		}

		String encode() { return "BEAST_" + foodId + "_" + profile.name(); }

		static BeastTraining decode(String value)
		{
			final var fields = value.split("_", -1);
			if (fields.length != 3) { throw new IllegalArgumentException("ACADEMY_BEAST_TRAINING_FIELDS"); }
			return new BeastTraining(Integer.parseInt(fields[1]), TamedBeast.TrainingProfile.valueOf(fields[2]));
		}
	}

	/** The abnormal state to prepare natively and an optional starting wound. */
	public record WormState(int abnormalLevel, int hpPermille)
	{
		public WormState
		{
			if (abnormalLevel != 0 && abnormalLevel != 8 && abnormalLevel != 9 && abnormalLevel != 10
				|| hpPermille < 0 || hpPermille > 1000) { throw new IllegalArgumentException("ACADEMY_WORM_STATE"); }
		}

		static WormState decode(String encoded)
		{
			final var fields = encoded.split("_", -1);
			if (fields.length != 3) { throw new IllegalArgumentException("ACADEMY_WORM_STATE_FIELDS"); }
			return new WormState(Integer.parseInt(fields[1]), Integer.parseInt(fields[2]));
		}
	}

	/** The focal player produces this exact stock rank's reagent before the measured action. */
	public record ReagentCast(int id, int rank)
	{
		public ReagentCast
		{
			if (id <= 0 || rank <= 0) { throw new IllegalArgumentException("ACADEMY_REAGENT_CAST_SPEC"); }
		}

		String encode() { return id + ":" + rank; }

		static ReagentCast decode(String value)
		{
			final var parts = value.split(":", -1);
			if (parts.length != 2) { throw new IllegalArgumentException("ACADEMY_REAGENT_CAST_FIELDS"); }
			return new ReagentCast(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]));
		}
	}

	/** Exact hostile trap placement by an ordinary right-side player. */
	public record TrapCast(int owner, int id, int rank)
	{
		public TrapCast
		{
			if (owner < 0 || id <= 0 || rank <= 0) { throw new IllegalArgumentException("ACADEMY_TRAP_CAST_SPEC"); }
		}

		String encode() { return owner + ":" + id + ":" + rank; }

		static TrapCast decode(String value)
		{
			final var fields = value.split(":", -1);
			if (fields.length != 3) { throw new IllegalArgumentException("ACADEMY_TRAP_CAST_FIELDS"); }
			return new TrapCast(Integer.parseInt(fields[0]), Integer.parseInt(fields[1]), Integer.parseInt(fields[2]));
		}
	}

	public enum CubicMode { ATTACK, HEAL, CURE }

	/** Stock guide route, addressed to the focal player or its exact servitor. */
	public record SupportGrant(Route route, Link servitor)
	{
		public SupportGrant
		{
			if (route == null || servitor != null && servitor.pet()) { throw new IllegalArgumentException("ACADEMY_NPC_SUPPORT_SPEC"); }
		}

		String encode() { return route.name() + (servitor == null ? "" : ":" + servitor.encode()); }

		static SupportGrant decode(String value)
		{
			final var parts = value.split(":", -1);
			if (parts.length > 2) { throw new IllegalArgumentException("ACADEMY_NPC_SUPPORT_FIELDS"); }
			return new SupportGrant(Route.valueOf(parts[0]), parts.length == 2 ? Link.decode(parts[1]) : null);
		}
	}

	/** A stock pet receives an exact food item or starts the battle at the requested feed without a meal. */
	public record PetMeal(Link pet, int item, int initialFed)
	{
		public PetMeal
		{
			if (pet == null || !pet.pet() || item < 0 || initialFed < 0)
			{ throw new IllegalArgumentException("ACADEMY_PET_MEAL_SPEC"); }
		}

		String encode() { return pet.encode() + ":" + item + ":" + initialFed; }

		static PetMeal decode(String value)
		{
			final var parts = value.split(":", -1);
			if (parts.length != 3) { throw new IllegalArgumentException("ACADEMY_PET_MEAL_FIELDS"); }
			return new PetMeal(Link.decode(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2]));
		}
	}

	public record PetCall(Link pet, int clanHall)
	{
		public PetCall
		{
			if (pet == null || !pet.pet() || clanHall < 0) { throw new IllegalArgumentException("ACADEMY_PET_CALL_SPEC"); }
		}

		String encode() { return pet.encode() + (clanHall == 0 ? "" : ":" + clanHall); }

		static PetCall decode(String value)
		{
			final var parts = value.split(":", -1);
			if (parts.length > 2 || parts.length == 2 && !parts[1].matches("[1-9][0-9]*"))
			{ throw new IllegalArgumentException("ACADEMY_PET_CALL_FIELDS"); }
			return new PetCall(Link.decode(parts[0]), parts.length == 2 ? Integer.parseInt(parts[1]) : 0);
		}
	}

	/** Exact allied player corpse slots, or the exact pet of one allied owner. */
	public record Revival(List<Integer> corpses, int petOwner, Link pet, int delayedTarget)
	{
		public Revival(List<Integer> corpses, int petOwner, Link pet)
		{ this(corpses, petOwner, pet, -1); }

		public Revival
		{
			corpses = List.copyOf(corpses);
			if (delayedTarget < -1 || delayedTarget > 8 || (delayedTarget >= 0 ? pet != null || petOwner != -1 || !corpses.isEmpty()
				: pet == null ? petOwner != -1 || corpses.isEmpty() || corpses.stream().anyMatch(slot -> slot < 1 || slot > 8)
				|| !corpses.equals(corpses.stream().distinct().sorted().toList())
				: !pet.pet() || petOwner < 0 || petOwner > 8 || !corpses.isEmpty()))
			{ throw new IllegalArgumentException("ACADEMY_REVIVAL_SPEC"); }
		}

		public static Revival onDeath(int target) { return new Revival(List.of(), -1, null, target); }
		public boolean delayed() { return delayedTarget >= 0; }

		String encode()
		{
			if (delayed()) { return "D" + delayedTarget; }
			return pet == null ? "C" + corpses.stream().map(String::valueOf).collect(Collectors.joining("."))
				: "P" + petOwner + "~" + pet.encode();
		}

		static Revival decode(String value)
		{
			if (value.matches("D[0-8]")) { return onDeath(value.charAt(1) - '0'); }
			if (value.matches("C[1-8](?:\\.[1-8])*"))
			{ return new Revival(Arrays.stream(value.substring(1).split("\\.")).map(Integer::valueOf).toList(), -1, null); }
			if (value.matches("P[0-8]~.+"))
			{ return new Revival(List.of(), value.charAt(1) - '0', Link.decode(value.substring(3))); }
			throw new IllegalArgumentException("ACADEMY_REVIVAL_FIELDS");
		}
	}

	public AcademyScenarioSpec(List<Actor> left, List<Actor> right, List<Npc> npcs)
	{ this(left, right, npcs, "ordinary", List.of()); }

	public AcademyScenarioSpec(List<Actor> left, List<Actor> right, List<Npc> npcs, String encounter, List<Status> statuses)
	{ this(left, right, npcs, encounter, statuses, null); }

	public AcademyScenarioSpec(List<Actor> left, List<Actor> right, List<Npc> npcs, String encounter, List<Status> statuses, NpcCast npcCast)
	{ this(left, right, npcs, encounter, statuses, npcCast, null); }

	public AcademyScenarioSpec(List<Actor> left, List<Actor> right, List<Npc> npcs, String encounter, List<Status> statuses, NpcCast npcCast,
		ReagentCast reagentCast)
	{ this(left, right, npcs, encounter, statuses, npcCast, reagentCast, null); }

	public AcademyScenarioSpec(List<Actor> left, List<Actor> right, List<Npc> npcs, String encounter, List<Status> statuses, NpcCast npcCast,
		ReagentCast reagentCast, TrapCast trapCast)
	{ this(left, right, npcs, encounter, statuses, npcCast, reagentCast, trapCast, null); }

	public AcademyScenarioSpec(List<Actor> left, List<Actor> right, List<Npc> npcs, String encounter, List<Status> statuses, NpcCast npcCast,
		ReagentCast reagentCast, TrapCast trapCast, CubicMode cubicMode)
	{ this(left, right, npcs, encounter, statuses, npcCast, reagentCast, trapCast, cubicMode, null); }

	public AcademyScenarioSpec(List<Actor> left, List<Actor> right, List<Npc> npcs, String encounter, List<Status> statuses, NpcCast npcCast,
		ReagentCast reagentCast, TrapCast trapCast, CubicMode cubicMode, SupportGrant supportGrant)
	{ this(left, right, npcs, encounter, statuses, npcCast, reagentCast, trapCast, cubicMode, supportGrant, null); }

	public AcademyScenarioSpec(List<Actor> left, List<Actor> right, List<Npc> npcs, String encounter, List<Status> statuses, NpcCast npcCast,
		ReagentCast reagentCast, TrapCast trapCast, CubicMode cubicMode, SupportGrant supportGrant, PetMeal petMeal)
	{ this(left, right, npcs, encounter, statuses, npcCast, reagentCast, trapCast, cubicMode, supportGrant, petMeal, null); }

	public AcademyScenarioSpec(List<Actor> left, List<Actor> right, List<Npc> npcs, String encounter, List<Status> statuses, NpcCast npcCast,
		ReagentCast reagentCast, TrapCast trapCast, CubicMode cubicMode, SupportGrant supportGrant, PetMeal petMeal, PetCall petCall)
	{ this(left, right, npcs, encounter, statuses, npcCast, reagentCast, trapCast, cubicMode, supportGrant, petMeal, petCall, null); }

	public AcademyScenarioSpec
	{
		left = List.copyOf(left);
		right = List.copyOf(right);
		npcs = List.copyOf(npcs);
		statuses = List.copyOf(statuses);
		final int players = left.size() + right.size();
		final int actors = players + npcs.size();
		final int seedTemplate = AcademySeedInfinity068.template(encounter);
		final int pailakaTemplate = AcademyPailakaSupport068.template(encounter);
		final boolean beastFeed = AcademyBeastFeeding068.isEncounter(encounter);
		final boolean chest = AcademyChestUnlock068.isEncounter(encounter);
		final boolean door = AcademyDoorUnlock068.isEncounter(encounter);
		final var paganGate = AcademyPaganKeys068.gate(encounter);
		final int effectZone = AcademyZoneEfficacy068.zone(encounter);
		final var hazard = AcademyFixedZone068.source(encounter);
		final int silenosSpear = AcademyPailakaSilenos068.spear(encounter);
		final boolean pailakaDragon = AcademyPailakaDragon068.template(encounter) > 0;
		final boolean pailakaKeg = AcademyPailakaPowderKeg068.template(encounter) > 0;
		final var chamber = AcademyChamberTreasure068.stage(encounter);
		final boolean swampZone = AcademySwampNpcZone068.isEncounter(encounter);
		final var flight = AcademyGraciaCombat068.form(encounter);
		final boolean mount = encounter.equals(AcademyGroundMount068.ENCOUNTER);
		if (left.isEmpty() || left.size() > 9 || right.size() + npcs.size() < 1 || right.size() + npcs.size() > 9
			|| !right.isEmpty() && !npcs.isEmpty()
			|| seedTemplate == 0 && pailakaTemplate == 0 && effectZone == 0 && hazard == null && !beastFeed && silenosSpear == 0 && !swampZone && !chest
				&& !door && paganGate == null && !pailakaDragon && !pailakaKeg && chamber == null && flight == null && !mount
				&& !List.of("ordinary", "blue", "red", "raid:stock").contains(encounter)
			|| flight != null && (npcCast != null || !AcademyGraciaCombat068.roster(encounter, left, right, npcs))
			|| AcademyGraciaCombat068.CONTROL.equals(encounter) && npcs.size() != 1
			|| mount && (npcCast != null || petCall == null || npcs.size() != 1
				|| !AcademyGroundMount068.control(petCall.pet().id()))
			|| effectZone > 0 && (!AcademyZoneEfficacy068.admitsRoster(effectZone, left, npcs) || npcCast != null)
			|| hazard != null && (npcs.isEmpty() || npcCast != null || left.size() == 1 && !AcademyFixedZone068.fullExposure(hazard, encounter))
			|| AcademyZoneOverlap068.ENCOUNTER.equals(encounter) && !AcademyZoneOverlap068.roster(npcs)
			|| swampZone && (npcCast != null || !AcademySwampNpcZone068.admits(encounter, npcs))
			|| silenosSpear > 0 && (npcCast != null || !AcademyPailakaSilenos068.admits(left, npcs))
			|| pailakaDragon && (npcCast != null || !AcademyPailakaDragon068.roster(encounter, left, npcs))
			|| pailakaKeg && (npcCast != null || !AcademyPailakaPowderKeg068.roster(left, npcs))
			|| chamber != null && (npcCast != null || !AcademyChamberTreasure068.roster(chamber, left, npcs))
			|| beastFeed && (npcCast != null || !AcademyBeastFeeding068.admits(encounter, left.size(), npcs))
			|| chest && (npcCast != null || !AcademyChestUnlock068.roster(npcs))
			|| door && (npcCast != null || !AcademyDoorUnlock068.roster(npcs))
			|| paganGate != null && (npcCast != null || !AcademyPaganKeys068.roster(paganGate, npcs) || !paganGate.permitsPlayers(left))
			|| seedTemplate > 0 && !AcademySeedInfinity068.roster(seedTemplate, left, npcs)
			|| pailakaTemplate > 0 && (!AcademyPailakaSupport068.roster(left, npcs) || npcCast == null
				|| !npcCast.fieldSupport() || npcCast.killReward() != null || !AcademyPailakaSupport068.rank(npcCast.id(), npcCast.rank()))
			|| encounter.equals("raid:stock") && left.size() < MIN_RAID_PARTY
			|| npcs.isEmpty() && !encounter.equals("ordinary") && !AcademyGraciaCombat068.pvp(encounter) || statuses.size() > 64
			|| statuses.stream().anyMatch(status -> status.source() >= actors || status.recipient() >= actors
				|| status.agathionId() > 0 && status.source() >= players))
		{ throw new IllegalArgumentException("ACADEMY_EXACT_ROSTER"); }
		if (left.stream().skip(1).anyMatch(actor -> actor.initialHpPermille() != 0)
			|| right.stream().anyMatch(actor -> actor.initialHpPermille() != 0))
		{ throw new IllegalArgumentException("ACADEMY_INITIAL_HP_LEAD"); }
		if (npcCast != null && (npcCast.source() >= npcs.size() || npcCast.recipient() >= left.size() || npcCast.allyRecipient() >= npcs.size()
			|| (npcCast.reinforcementDefense() || npcCast.raidRecovery()) && !encounter.equals("raid:stock")
			|| npcCast.wormState() != null && seedTemplate == 0
			|| npcCast.beastTraining() != null && (!encounter.equals("ordinary") || TamedBeast.trainedTemplate(npcs.getFirst().id()) == 0)
			|| npcCast.fieldSupport() && pailakaTemplate == 0 && !encounter.equals("ordinary")))
		{ throw new IllegalArgumentException("ACADEMY_EXACT_NPC_CAST_ROSTER"); }
		final long raidFocusCount = npcs.stream().filter(Npc::raidFocus).count();
		if (raidFocusCount > 1 || raidFocusCount == 1 && (!encounter.equals("raid:stock") || npcCast != null
			|| reagentCast != null || trapCast != null || cubicMode != null || supportGrant != null || petMeal != null || petCall != null || revival != null))
		{ throw new IllegalArgumentException("ACADEMY_EXACT_RAID_FOCUS"); }
		if (npcs.stream().anyMatch(npc -> npc.pull() != null) && (npcs.size() < 2 || npcs.getFirst().pull() == null
			|| npcs.stream().skip(1).anyMatch(npc -> npc.pull() != null) || !encounter.equals("ordinary")
			|| npcCast != null || reagentCast != null || trapCast != null || cubicMode != null || supportGrant != null
			|| petMeal != null || petCall != null || revival != null))
		{ throw new IllegalArgumentException("ACADEMY_EXACT_FIELD_PULL_ROSTER"); }
		if (npcs.stream().anyMatch(npc -> npc.herbItem() != 0) && (npcs.size() < 2 || npcs.getFirst().herbItem() == 0
			|| npcs.stream().skip(1).anyMatch(npc -> npc.herbItem() != 0 || npc.pull() != null)
			|| !encounter.equals("ordinary") || npcCast != null || reagentCast != null || trapCast != null
			|| cubicMode != null || supportGrant != null || petMeal != null || petCall != null || revival != null))
		{ throw new IllegalArgumentException("ACADEMY_EXACT_GROUND_HERB_ROSTER"); }
		if (npcs.stream().anyMatch(npc -> npc.plasma() != null) && (npcs.size() < 2 || left.size() < 2 || npcs.getFirst().plasma() == null
			|| npcs.stream().skip(1).anyMatch(npc -> npc.plasma() != null || npc.herbItem() != 0 || npc.pull() != null)
			|| !encounter.equals("ordinary") || npcCast != null || reagentCast != null || trapCast != null || cubicMode != null
			|| supportGrant != null || petMeal != null || petCall != null || revival != null))
		{ throw new IllegalArgumentException("ACADEMY_EXACT_MAGUEN_ROSTER"); }
		if (npcCast != null && reagentCast != null) { throw new IllegalArgumentException("ACADEMY_REAGENT_NPC_CAST_CONFLICT"); }
		if (trapCast != null && (trapCast.owner() >= right.size() || npcCast != null || reagentCast != null))
		{ throw new IllegalArgumentException("ACADEMY_EXACT_TRAP_CAST_ROSTER"); }
		if (cubicMode != null && (npcCast != null || reagentCast != null || trapCast != null))
		{ throw new IllegalArgumentException("ACADEMY_EXACT_CUBIC_CAST_CONFLICT"); }
		if (supportGrant != null && (npcCast != null || reagentCast != null || trapCast != null || cubicMode != null))
		{ throw new IllegalArgumentException("ACADEMY_NPC_SUPPORT_CONFLICT"); }
		if (petMeal != null && (npcCast != null || reagentCast != null || trapCast != null || cubicMode != null || supportGrant != null))
		{ throw new IllegalArgumentException("ACADEMY_PET_MEAL_CONFLICT"); }
		if (revival != null && (!revival.corpses().isEmpty() && revival.corpses().getLast() >= left.size()
			|| revival.petOwner() >= left.size() || revival.delayedTarget() >= left.size()
			|| npcCast != null || reagentCast != null || trapCast != null || cubicMode != null || supportGrant != null || petMeal != null || petCall != null))
		{ throw new IllegalArgumentException("ACADEMY_REVIVAL_ROSTER"); }
		final var linked = links(statuses, left, right, supportGrant, petMeal, revival);
		if (petCall != null && (linked.containsKey(0) || npcCast != null || reagentCast != null || trapCast != null
			|| cubicMode != null || supportGrant != null || petMeal != null))
		{ throw new IllegalArgumentException("ACADEMY_PET_CALL_CONFLICT"); }
	}

	public Map<Integer, Link> linkedActors() { return links(statuses, left, right, supportGrant, petMeal, revival); }
	public boolean groundMount() { return encounter.equals(AcademyGroundMount068.ENCOUNTER); }

	public Pull fieldPull() { return npcs.isEmpty() ? null : npcs.getFirst().pull(); }
	public int groundHerb() { return npcs.isEmpty() ? 0 : npcs.getFirst().herbItem(); }
	public Plasma maguenPlasma() { return npcs.isEmpty() ? null : npcs.getFirst().plasma(); }

	public boolean pairedRaid()
	{
		return encounter.equals("raid:stock") && npcs.size() == 2
			&& RaidPairPosition.pair(npcs.getFirst().id(), npcs.getLast().id());
	}

	public boolean pairedRaidRecovery()
	{
		return pairedRaid() && npcs.getFirst().hpPermille() == AcademyRaidPairRecovery068.LOW_HP
			&& (npcs.getLast().hpPermille() == AcademyRaidPairRecovery068.LOW_HP
				|| npcs.getLast().hpPermille() == AcademyRaidPairRecovery068.SURVIVOR_HP)
			&& npcCast == null && raidFocusSlot() < 0;
	}

	public int raidFocusSlot()
	{
		for (int slot = 0; slot < npcs.size(); slot++) { if (npcs.get(slot).raidFocus()) { return slot; } }
		return -1;
	}

	private static Map<Integer, Link> links(List<Status> statuses, List<Actor> left, List<Actor> right, SupportGrant grant, PetMeal meal, Revival revival)
	{
		final int players = left.size() + right.size();
		final Map<Integer, Link> links = new LinkedHashMap<>();
		for (int slot = 0; slot < players; slot++)
		{
			final var actor = slot < left.size() ? left.get(slot) : right.get(slot - left.size());
			if (actor.beastShots() != null) { addLink(links, players, slot, actor.beastShots().source()); }
		}
		for (var status : statuses)
		{
			addLink(links, players, status.source(), status.sourceLink());
			addLink(links, players, status.recipient(), status.recipientLink());
		}
		if (grant != null) { addLink(links, players, 0, grant.servitor()); }
		if (meal != null) { addLink(links, players, 0, meal.pet()); }
		if (revival != null && revival.pet() != null) { addLink(links, players, revival.petOwner(), revival.pet()); }
		return links;
	}

	private static void addLink(Map<Integer, Link> links, int players, int slot, Link link)
	{
		if (link == null) { return; }
		final var previous = links.putIfAbsent(slot, link);
		if (slot >= players || previous != null && !previous.equals(link))
		{ throw new IllegalArgumentException("ACADEMY_STATUS_LINK_OWNER"); }
	}

	String encode()
	{
		return left.stream().map(Actor::encode).collect(Collectors.joining(",")) + ";"
			+ right.stream().map(Actor::encode).collect(Collectors.joining(",")) + ";"
			+ npcs.stream().map(Npc::encode).collect(Collectors.joining(",")) + ";" + encounter + ";"
			+ statuses.stream().map(Status::encode).collect(Collectors.joining(","))
			+ (revival != null ? ";;;;;;;;" + revival.encode() : petCall != null ? ";;;;;;;" + petCall.encode() : petMeal != null ? ";;;;;;" + petMeal.encode()
				: supportGrant != null ? ";;;;;" + supportGrant.encode() : cubicMode != null ? ";;;;" + cubicMode.name()
				: trapCast != null ? ";;;" + trapCast.encode() : reagentCast != null ? ";;" + reagentCast.encode()
				: npcCast == null ? "" : ";" + npcCast.encode());
	}

	static AcademyScenarioSpec decode(String value)
	{
		final String[] fields = value.split(";", -1);
		if (fields.length < 5 || fields.length > 13 || fields.length >= 7 && !fields[5].isEmpty()
			|| fields.length >= 8 && !fields[6].isEmpty() || fields.length >= 9 && !fields[7].isEmpty()
			|| fields.length >= 10 && !fields[8].isEmpty() || fields.length >= 11 && !fields[9].isEmpty()
			|| fields.length >= 12 && !fields[10].isEmpty() || fields.length == 13 && !fields[11].isEmpty())
		{ throw new IllegalArgumentException("ACADEMY_EXACT_RECIPE_FIELDS"); }
		final List<Npc> npcs = fields[2].isEmpty() ? List.of() : Arrays.stream(fields[2].split(",", -1)).map(Npc::decode).toList();
		final List<Status> statuses = fields[4].isEmpty() ? List.of()
			: Arrays.stream(fields[4].split(",", -1)).map(Status::decode).toList();
		return new AcademyScenarioSpec(actors(fields[0]), actors(fields[1]), npcs, fields[3], statuses,
			fields.length == 6 ? NpcCast.decode(fields[5]) : null,
			fields.length == 7 ? ReagentCast.decode(fields[6]) : null,
			fields.length == 8 ? TrapCast.decode(fields[7]) : null,
			fields.length == 9 ? CubicMode.valueOf(fields[8]) : null,
			fields.length == 10 ? SupportGrant.decode(fields[9]) : null,
			fields.length == 11 ? PetMeal.decode(fields[10]) : null,
			fields.length == 12 ? PetCall.decode(fields[11]) : null,
			fields.length == 13 ? Revival.decode(fields[12]) : null);
	}

	private static List<Actor> actors(String field)
	{
		if (field.isEmpty()) { return List.of(); }
		return Arrays.stream(field.split(",", -1)).map(actor ->
		{
			final String[] values = actor.split(":", -1);
			if (values.length < 2 || values.length > 5 || values.length == 4 && values[3].isEmpty()
				|| values.length == 5 && !values[4].matches("[1-9][0-9]{0,2}"))
			{ throw new IllegalArgumentException("ACADEMY_ACTOR_FIELDS"); }
			return new Actor(Integer.parseInt(values[0]), values[1], values.length >= 3 && !values[2].isEmpty() ? Gear.decode(values[2]) : null,
				values.length >= 4 && !values[3].isEmpty() ? BeastShots.decode(values[3]) : null,
				values.length == 5 ? Integer.parseInt(values[4]) : 0);
		}).toList();
	}

	private static List<int[]> pairs(String field)
	{
		if (field.isEmpty()) { return List.of(); }
		return Arrays.stream(field.split("-", -1)).map(entry ->
		{
			final var pair = entry.split("\\.", -1);
			if (pair.length != 2) { throw new IllegalArgumentException("ACADEMY_GEAR_PAIR"); }
			return new int[] { Integer.parseInt(pair[0]), Integer.parseInt(pair[1]) };
		}).toList();
	}
}
