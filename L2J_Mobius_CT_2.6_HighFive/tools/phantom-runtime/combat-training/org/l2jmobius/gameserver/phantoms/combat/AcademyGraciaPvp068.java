package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.zone.ZoneId;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Phase;
import org.l2jmobius.gameserver.phantoms.player.AcademyAcquisition066;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** Two lawful sides share the private native PvP Instance only after taking their stock flight forms. */
final class AcademyGraciaPvp068
{
	static final String AXIS = "GRACIA_PVP_SHAPE";
	private static final String PREFIX = "gracia:pvp:";
	private static final List<PlayerClass> PARTY = List.of(PlayerClass.SAGITTARIUS, PlayerClass.PHOENIX_KNIGHT,
		PlayerClass.CARDINAL, PlayerClass.ARCHMAGE, PlayerClass.DOOMCRYER, PlayerClass.SPECTRAL_DANCER,
		PlayerClass.SWORD_MUSE, PlayerClass.TITAN, PlayerClass.FORTUNE_SEEKER);

	record Match(AcademyGraciaCombat068.Form left, AcademyGraciaCombat068.Form right)
	{
		String encounter() { return PREFIX + left.name().toLowerCase(Locale.ROOT) + ":" + right.name().toLowerCase(Locale.ROOT); }
	}

	private record Side(int[] classes, List<AcademyScenarioSpec.Actor> actors) { }

	private AcademyGraciaPvp068() { }

	static Match match(String encounter)
	{
		if (!encounter.startsWith(PREFIX)) { return null; }
		final var sides = encounter.substring(PREFIX.length()).split(":", -1);
		if (sides.length != 2) { return null; }
		final var left = AcademyGraciaCombat068.form("gracia:" + sides[0]);
		final var right = AcademyGraciaCombat068.form("gracia:" + sides[1]);
		return left == null || right == null ? null : new Match(left, right);
	}

	static List<Job> jobs(String arena, int index)
	{
		final var jobs = new ArrayList<Job>(81);
		final var forms = AcademyGraciaCombat068.Form.values();
		for (int leftSize = 1; leftSize <= 9; leftSize++)
		{
			for (int rightSize = 1; rightSize <= 9; rightSize++)
			{
				final var match = new Match(forms[(leftSize + rightSize) % forms.length], forms[(leftSize / 3 + rightSize) % forms.length]);
				final int level = 76 + (leftSize * 3 + rightSize) % 10;
				final var left = side(match.left(), leftSize, level, leftSize + rightSize);
				final var right = side(match.right(), rightSize, 76 + (leftSize + rightSize * 2) % 10, rightSize + 1);
				final int action = switch (match.left())
				{
					case FALCON -> 891;
					case OWL -> leftSize % 2 == 0 ? AcademyGraciaCombat068.SKY_CLUTCH : 892;
					case KAMAEL -> 1544;
				};
				final boolean female = PlayerClass.getPlayerClass(left.classes()[0]).equalsOrChildOf(PlayerClass.FEMALE_SOLDIER);
				final var rank = AcademyAcquisition066.formBar(match.left().entry(), female, true).stream()
					.filter(grant -> grant.skill().getId() == action && grant.first() <= level && level <= grant.last())
					.map(AcademyAcquisition066.BarSkill::skill).findFirst().orElseThrow();
				final var setup = new AcademyScenarioSpec(left.actors(), right.actors(), List.of(), match.encounter(), List.of());
				final long seed = 68100L + index;
				final var scene = new AcademyCampaign.Recipe(arena, left.classes(), right.classes(), level, 0, seed,
					"ordinary", AcademyGraciaCombat068.SECONDS, false, seed, setup);
				final int profession = left.classes()[0];
				final String objective = AcademyObjectivePlan.id("n-1", profession, level, level, rank.getId(), rank.getLevel(),
					rank.getId(), rank.getLevel(), 160, AcademyActors.weaponFamily(PlayerClass.getPlayerClass(profession)))
					+ "@p" + leftSize + rightSize;
				jobs.add(new Job(index++, 0, 0, false, scene, Phase.FIT, objective));
			}
		}
		return jobs;
	}

	private static Side side(AcademyGraciaCombat068.Form lead, int size, int level, int offset)
	{
		final var classes = new int[size];
		final var actors = new ArrayList<AcademyScenarioSpec.Actor>(size);
		for (int slot = 0; slot < size; slot++)
		{
			final var role = slot == 0 && lead == AcademyGraciaCombat068.Form.KAMAEL
				? offset % 2 == 0 ? PlayerClass.MALE_SOUL_HOUND : PlayerClass.FEMALE_SOUL_HOUND : PARTY.get((slot + offset) % PARTY.size());
			classes[slot] = role.getId();
			final int exact = slot == 0 ? level : 75 + (level + slot * 3 + offset) % 11;
			actors.add(new AcademyScenarioSpec.Actor(exact, slot % 2 == 0 ? "ordinary" : "budget"));
		}
		return new Side(classes, List.copyOf(actors));
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Match match, Skill rank,
		AcademyKnowledge knowledge, BooleanSupplier cancelled) throws InterruptedException
	{
		final var actor = scene.left().getFirst();
		final var opponent = scene.right().getFirst();
		if (!match.left().supplies(rank) || rank == match.left().entry() || !scene.monsters().isEmpty()
			|| !AcademyEffectTrace.privateOwner(actor) || !AcademyEffectTrace.privateOwner(opponent))
		{ throw new AcademyActors.Unsupported("EXACT_GRACIA_PVP_SOURCE"); }
		final long start = System.nanoTime();
		final var allies = scene.left();
		final var rivals = scene.right();
		launch(allies, match.left(), cancelled);
		launch(rivals, match.right(), cancelled);
		for (int slot = 0; slot < allies.size(); slot++)
		{ AcademyGraciaCombat068.position(scene, allies.get(slot), AcademyGraciaCombat068.pvpPosition(slot, false)); }
		for (int slot = 0; slot < rivals.size(); slot++)
		{ AcademyGraciaCombat068.position(scene, rivals.get(slot), AcademyGraciaCombat068.pvpPosition(slot, true)); }
		for (var ally : allies)
		{
			for (var rival : rivals)
			{
				if (!ally.isInsideZone(ZoneId.PVP) || !rival.isInsideZone(ZoneId.PVP)
					|| !ally.isAutoAttackable(rival) || !rival.isAutoAttackable(ally))
				{ throw new AcademyActors.Unsupported("EXACT_GRACIA_PVP_NATIVE_ADMISSION"); }
			}
		}
		AcademyGraciaCombat068.awaitRank(actor, rank, cancelled);
		final int before = pks(allies) + pks(rivals);
		final var result = AcademyScenario066.measure(scene, recipe, rank, AcademyScenario066.target(rank), knowledge, cancelled);
		if (before != pks(allies) + pks(rivals)) { throw new IllegalStateException("ACADEMY_GRACIA_PVP_PK_CHANGED"); }
		final var metrics = new HashMap<>(result.metrics());
		metrics.put("nativeAirPvpAllies", (double) allies.size());
		metrics.put("nativeAirPvpRivals", (double) rivals.size());
		metrics.put("nativeAirPvpOpponentForm", (double) match.right().id);
		return new AcademyCampaign.Result(result.outcome(), result.actions(), result.leftSurvivors(), result.rightSurvivors(),
			TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), metrics, result.opening(), result.atoms(), result.recipients());
	}

	private static void launch(List<Player> actors, AcademyGraciaCombat068.Form lead, BooleanSupplier cancelled) throws InterruptedException
	{
		for (int slot = 0; slot < actors.size(); slot++)
		{
			final var form = slot == 0 ? lead : slot % 2 == 0 ? AcademyGraciaCombat068.Form.FALCON : AcademyGraciaCombat068.Form.OWL;
			AcademyGraciaCombat068.takeOff(actors.get(slot), form, cancelled);
		}
	}

	private static int pks(List<Player> side) { return side.stream().mapToInt(Player::getPkKills).sum(); }
}
