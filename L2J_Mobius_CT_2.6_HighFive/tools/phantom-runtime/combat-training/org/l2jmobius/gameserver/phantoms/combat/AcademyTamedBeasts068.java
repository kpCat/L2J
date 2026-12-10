package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.instance.TamedBeast;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.AcademyEquipment066;

/** Observe commands and the exact abilities of a legally pre-trained Beast Farm companion. */
final class AcademyTamedBeasts068
{
	static final int RELEASE = 8362;
	static final int ACCOMPANY = 8363;
	static final int ABILITY = 8364;
	static final int RELEASE_NEARBY = 8378;
	static final List<Integer> COMMANDS = List.of(RELEASE, ACCOMPANY, ABILITY, RELEASE_NEARBY);
	static final int SECONDS = 14;

	private AcademyTamedBeasts068() { }

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill rank, BooleanSupplier cancelled)
		throws InterruptedException
	{
		final var cast = recipe.setup().npcCast();
		final var training = cast.beastTraining();
		final var owner = scene.left().getFirst();
		final var wild = scene.monsters().getFirst();
		final int template = TamedBeast.trainedTemplate(wild.getId());
		if (rank == null || cast.id() != rank.getId() || cast.rank() != rank.getLevel() || template == 0
			|| !scene.contains(wild) || !scene.contains(owner) || owner.getTrainedBeasts() != null && !owner.getTrainedBeasts().isEmpty())
		{ throw new AcademyActors.Unsupported("EXACT_BEAST_TRAINING_ROSTER"); }
		final var abilities = training.profile().abilities();
		final boolean child = !COMMANDS.contains(rank.getId());
		if (child && !abilities.contains(rank)) { throw new AcademyActors.Unsupported("EXACT_BEAST_ABILITIES"); }
		final var command = SkillData.getInstance().getExactSkill(child ? ABILITY : rank.getId(), 1);
		if (owner.getKnownSkill(command.getId()) != command || AcademyEquipment066.itemGrant(recipe.setup().left().getFirst().gear(), command) == null)
		{ throw new AcademyActors.Unsupported("EXACT_BEAST_TRAINING_WHIP"); }

		final var beasts = new ArrayList<TamedBeast>();
		try
		{
			PlayerNativeWork.run(owner, "ACADEMY_BEAST_TRAINING_PREPARE", () ->
			{
				beasts.add(TamedBeast.spawnTrained(template, owner, training.foodId(), owner.getX() + 36, owner.getY(), owner.getZ(), training.profile()));
				if (command.getId() == RELEASE_NEARBY)
				{
					beasts.add(TamedBeast.spawnTrained(template, owner, training.foodId(), owner.getX() - 36, owner.getY(), owner.getZ(), training.profile()));
				}
			});
			final var beast = beasts.getFirst();
			if (!beast.acceptsTrainingFrom(owner) || !owner.getTrainedBeasts().containsAll(beasts))
			{ throw new AcademyActors.Unsupported("EXACT_BEAST_TRAINING_OWNERSHIP"); }
			final Creature target = command.getId() == RELEASE ? beast : owner;
			final Creature source = child ? beast : owner;
			final String key = child ? AcademyTactics.opponentComponentKey(owner, beast, owner, rank)
				: AcademyTactics.componentKey(owner, target, rank);
			if (key.isEmpty()) { throw new AcademyActors.Unsupported("EXACT_BEAST_TRAINING_CONTEXT"); }
			final var roster = new HashSet<Creature>(scene.left());
			roster.addAll(scene.monsters());
			roster.addAll(beasts);
			final var opening = new AcademyCampaign.Opening(key, AcademyNativeEpisode.initialDigest(scene.left(), scene.monsters(), recipe.setup()),
				rank.getId(), -1, false, false);
			final long start = System.nanoTime();
			final long deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
			try (var trace = child ? AcademyEffectTrace.openOpponent(owner.getNativeWorkOwner(), beast, owner, rank, roster, AcademyActions::arenaPath)
				: AcademyEffectTrace.open(owner.getNativeWorkOwner(), owner, target, rank, roster, AcademyActions::arenaPath))
			{
				PlayerNativeWork.run(owner, beasts, "ACADEMY_BEAST_COMMAND", () ->
				{
					if (command.getId() == ACCOMPANY) { beast.getAI().stopFollow(); }
					owner.setTarget(target);
					if (!command.checkCondition(owner, target, false, false) || !owner.useMagic(command, false, false))
					{ throw new AcademyActors.Unsupported("EXACT_BEAST_TRAINING_CAST"); }
				});
				while (System.nanoTime() < deadline && !complete(command, child, beast, beasts, abilities, trace))
				{ AcademyNpcScenario068.pause(cancelled); }
				if (!complete(command, child, beast, beasts, abilities, trace))
				{ throw new AcademyActors.Unsupported("EXACT_BEAST_TRAINING_SETTLEMENT"); }
				final var metrics = AcademyNpcScenario068.identity(source, owner, target);
				metrics.put("nativeTrainedTemplate", (double) template);
				metrics.put("nativeTrainedBeasts", (double) beasts.size());
				metrics.put("nativeTrainedStatuses", (double) activeAbilities(beast, abilities));
				return new AcademyCampaign.Result("MEASURED", List.of(), scene.left().size(), scene.monsters().size(),
					TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), metrics, opening, trace.atoms(), Map.of());
			}
		}
		finally
		{
			PlayerNativeWork.run(owner, beasts, "ACADEMY_BEAST_TRAINING_CLEANUP", () ->
				beasts.stream().filter(TamedBeast::isSpawned).forEach(TamedBeast::deleteMe));
		}
	}

	private static boolean complete(Skill command, boolean child, TamedBeast beast, List<TamedBeast> beasts, List<Skill> abilities,
		AcademyEffectTrace trace)
	{
		final var atoms = trace.atoms();
		if (child) { return trace.primaryCastFinished() && atoms.stream().anyMatch(atom -> atom.operation().equals("STATUS")); }
		return switch (command.getId())
		{
			case RELEASE, RELEASE_NEARBY -> beasts.stream().noneMatch(TamedBeast::isSpawned)
				&& atoms.stream().anyMatch(atom -> atom.operation().startsWith("BEAST_RELEASE"));
			case ACCOMPANY -> beast.getAI().getFollowTarget() == beast.getOwner()
				&& atoms.stream().anyMatch(atom -> atom.operation().equals("BEAST_ACCOMPANY"));
			case ABILITY -> activeAbilities(beast, abilities) == abilities.size()
				&& atoms.stream().anyMatch(atom -> atom.operation().equals("BEAST_ABILITY"));
			default -> false;
		};
	}

	private static long activeAbilities(TamedBeast beast, List<Skill> abilities)
	{
		final var owner = beast.getOwner();
		return owner == null ? 0 : abilities.stream().filter(rank -> AcademyScenario066.statusActive(
			owner.getEffectList().getBuffInfoBySkillId(rank.getId()), beast, rank.getId(), rank.getLevel())).count();
	}
}
