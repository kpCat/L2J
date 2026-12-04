package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.SplittableRandom;

import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.data.xml.PetDataTable;
import org.l2jmobius.gameserver.model.actor.templates.NpcTemplate;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.holders.SkillHolder;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.Actor;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.Effects;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.Mode;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.Plan;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.Shape;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.Support;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionCatalog;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionModel.ActorKind;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionModel.PageRequest;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionModel.PetFact;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionModel.SkillRef;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionModel.SummonActorFact;

/** Stock proposals by owner slot. Acquisition, inventory and current native conditions must be proved at capture. */
public final class PhantomCombatLinkedScenarios
{
	public enum Role { NONE, SERVITOR, COMBAT_PET, SUPPORT_PET, SPECIAL, MOUNT }

	public record Proposal(Role role, SummonActorFact summon, PetFact pet, int level)
	{
		public SkillRef rank() { return summon == null ? null : new SkillRef(summon.skillId(), summon.skillLevel()); }
		public int npc() { return pet != null ? pet.npcId() : summon == null ? 0 : summon.actorIdentity(); }
		public boolean combat() { return role == Role.SERVITOR || role == Role.COMBAT_PET; }
		public boolean fromControlItem() { return pet != null && pet.controlItemId() > 0; }

		/** Native servitor commands are configured in NPC parameters, separately from innate template passives. */
		public List<Skill> commandSkills()
		{
			return role != Role.SERVITOR ? List.of() : PhantomCombatLinkedScenarios.commandSkills(NpcData.getInstance().getTemplate(npc()));
		}

		String identity()
		{
			return role + "/" + npc() + "/" + rank() + "/" + level + "/" + (pet == null ? 0 : pet.controlItemId());
		}
	}

	public record Member(Actor owner, Proposal linked, Effects linkedEffects) { }
	public record LinkedPlan(String id, String catalog, Plan ownerPlan, List<Member> allies, List<Member> opponents, Support support)
	{
		public LinkedPlan
		{
			allies = List.copyOf(allies);
			opponents = List.copyOf(opponents);
		}
	}

	private static final Proposal NONE = new Proposal(Role.NONE, null, null, 0);
	private final PhantomCombatScenarioGenerator _generator;
	private final PhantomProgressionCatalog _stock;
	private final String _fingerprint;
	private final List<PetFact> _pets;
	private final List<SummonActorFact> _special;

	public PhantomCombatLinkedScenarios(PhantomCombatScenarioGenerator generator, PhantomProgressionCatalog stock)
	{
		_generator = Objects.requireNonNull(generator);
		_stock = Objects.requireNonNull(stock);
		_fingerprint = generator.linkedFingerprint(stock.hashes().summonPetHash());
		final var pets = new ArrayList<PetFact>();
		for (var page = stock.pets(PageRequest.first(256));; page = stock.pets(new PageRequest(page.nextCursor(), 256)))
		{
			pets.addAll(page.values());
			if (!page.hasMore()) { break; }
		}
		_pets = List.copyOf(pets);
		final var special = new ArrayList<SummonActorFact>();
		for (var page = stock.summons(PageRequest.first(256));; page = stock.summons(new PageRequest(page.nextCursor(), 256)))
		{
			page.values().stream().filter(fact -> switch (fact.actorKind())
			{
				case SERVITOR, PET, BABY_PET -> false;
				default -> true;
			}).forEach(special::add);
			if (!page.hasMore()) { break; }
		}
		_special = List.copyOf(special);
	}

	public String fingerprint() { return _fingerprint; }

	public static List<Skill> commandSkills(NpcTemplate template)
	{
		return template.getParameters().getSet().values().stream().filter(SkillHolder.class::isInstance)
			.map(SkillHolder.class::cast).map(SkillHolder::getSkill).filter(Objects::nonNull)
			.filter(skill -> !skill.isPassive() && !skill.isToggle()).distinct()
			.sorted(java.util.Comparator.comparingInt(Skill::getId).thenComparingInt(Skill::getLevel)).toList();
	}
	public List<SummonActorFact> specialSummons() { return _special; }
	PhantomCombatScenarioGenerator generator() { return _generator; }

	public List<Proposal> options(Actor owner)
	{
		final var result = new ArrayList<Proposal>();
		result.add(NONE);
		for (var candidate : owner.candidates())
		{
			final var rank = candidate.rank();
			if (!_generator.legalRank(owner, rank)) { continue; }
			for (var fact : _stock.summons(rank))
			{
				if (!fact.ownerClassIds().contains(owner.classId())) { continue; }
				final var template = fact.actorKind() == ActorKind.CUBIC ? null : NpcData.getInstance().getTemplate(fact.actorIdentity());
				final int level = template == null ? 0 : (int) template.getLevel();
				final var role = fact.actorKind() == ActorKind.SERVITOR && fact.attackSupported() && level > 0 ? Role.SERVITOR : Role.SPECIAL;
				result.add(new Proposal(role, fact, null, level));
			}
		}
		for (var pet : _pets)
		{
			final var nativeData = PetDataTable.getInstance().getPetData(pet.npcId());
			final var template = NpcData.getInstance().getTemplate(pet.npcId());
			if (nativeData == null || template == null) { continue; }
			final int level = pet.synchronizedLevel() ? Math.min(pet.maximumLevel(), owner.level()) : Math.max(pet.minimumLevel(), template.getLevel());
			if (level < pet.minimumLevel() || nativeData.getPetLevelData(level) == null) { continue; }
			if (pet.controlItemId() <= 0)
			{
				result.add(new Proposal(Role.SPECIAL, null, pet, level));
				continue;
			}
			if (nativeData.getItemId() != pet.controlItemId() || ItemData.getInstance().getTemplate(pet.controlItemId()) == null
				|| pet.foodItemIds().isEmpty() || !nativeData.getFood().equals(pet.foodItemIds())) { continue; }
			for (var fact : _stock.summonsByNpc(pet.npcId()))
			{
				if (fact.controlItemId() != pet.controlItemId()) { continue; }
				final var role = fact.actorKind() == ActorKind.BABY_PET ? Role.SUPPORT_PET :
					PhantomNativePetRolePolicy.combatPet(pet.npcId()) ? Role.COMBAT_PET : Role.SPECIAL;
				result.add(new Proposal(role, fact, pet, level));
				if (pet.mountable()) { result.add(new Proposal(Role.MOUNT, fact, pet, level)); }
			}
		}
		return List.copyOf(result);
	}

	public LinkedPlan plan(long seed, long ordinal, Mode mode, Shape shape)
	{
		final var owners = _generator.plan(seed, ordinal, mode, shape);
		final var random = new SplittableRandom(seed ^ ordinal);
		final var allies = members(owners.allies(), random);
		final var opponents = members(owners.opponents(), random);
		var support = owners.support();
		if (support == Support.SCALAR_REQUIRES_CAPTURE)
		{
			final var selected = allies.getFirst().linked();
			if (selected.combat()) { support = Support.LINKED_REQUIRES_CAPTURE; }
			else if (selected.role() != Role.NONE) { support = Support.PROPOSAL_ONLY; }
		}
		final String id = PhantomCombatScenarioGenerator.digest("combat-scenario/042/1/" + _fingerprint + "/" + owners.id()
			+ "/" + allies.stream().map(member -> member.linked().identity() + "/" + member.linkedEffects()).toList()
			+ "/" + opponents.stream().map(member -> member.linked().identity() + "/" + member.linkedEffects()).toList());
		return new LinkedPlan(id, _fingerprint, owners, allies, opponents, support);
	}

	private List<Member> members(List<Actor> owners, SplittableRandom random)
	{
		final var members = new ArrayList<Member>(owners.size());
		for (Actor owner : owners)
		{
			final var options = options(owner);
			final var selected = options.get(random.nextInt(options.size()));
			members.add(new Member(owner, selected, selected.role() == Role.NONE ? Effects.UNKNOWN : Effects.UNBUFFED));
		}
		return members;
	}
}
