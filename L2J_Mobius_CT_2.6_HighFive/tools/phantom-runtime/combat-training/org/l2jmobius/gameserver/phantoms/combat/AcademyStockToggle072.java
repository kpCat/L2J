package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.require;

import java.nio.file.Files;
import java.nio.file.Path;

import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;

/** Player.useMagic's toggle branch after its native preliminary checks. */
final class AcademyStockToggle072
{
	static final String SCHEMA = "ACADEMY_STOCK_TOGGLE_ENTRY/1";
	static final String CONDITIONAL_STATE = SCHEMA + "/AFTER_NATIVE_PLAYER_PREAMBLE";
	private static final String OPERATOR = "null/Toggle/NONE/TOGGLE_UPKEEP/TOGGLE";

	enum Entry { DISPATCH_IF_ADMITTED, REMOVE_EXISTING_EFFECTS }

	static boolean intrinsic(String operator) { return operator.equals(OPERATOR); }

	static boolean supports(Skill rank)
	{
		return rank != null && rank.isToggle() && rank.getTargetType() == TargetType.SELF && !rank.isGMSkill()
			&& !rank.isTriggeredSkill() && !rank.isSimultaneousCast()
			&& AcademyMechanisticModel.rank(rank.getId(), rank.getLevel()) == rank;
	}

	static Entry atNativeEntry(Player source, Skill rank)
	{
		if (!supports(rank) || source == null || AcademyTactics.trainingSkill(source, rank.getId()) != rank) { return null; }
		return source.isAffectedBySkill(rank.getId()) ? Entry.REMOVE_EXISTING_EFFECTS : Entry.DISPATCH_IF_ADMITTED;
	}

	static String authority(String environment)
	{
		return PhantomCombatScenarioGenerator.digest(SCHEMA + "\n" + environment + "\nPlayer.useMagic\nCreature.callSkillNative");
	}

	static String readParity(Path proof, String pin, String environment) throws Exception
	{
		require(Files.size(proof) <= 4096 && AcademyDiscoveryPlan072.digest(proof).equals(pin), "sealed stock toggle entry parity");
		final var rows = Files.readAllLines(proof);
		final String authority = authority(environment);
		require(rows.size() == 4 && rows.getFirst().equals(SCHEMA) && rows.get(1).equals(environment + "\t" + authority),
			"stock toggle entry parity belongs to this exact environment");
		final var first = rows.get(2).split("\t", -1);
		final var second = rows.get(3).split("\t", -1);
		require(matches(first) && matches(second) && !first[0].equals(second[0]) && !first[1].equals(second[1])
			&& !first[2].equals(second[2]), "independent stock ranks, actors and cast fixtures");
		return authority;
	}

	private static boolean matches(String[] row)
	{
		if (row.length != 7 || !row[0].matches("[A-Z_]+") || !row[1].matches("[1-9][0-9]{0,17}")
			|| !row[2].matches("[1-9][0-9]{0,8}:[1-9][0-9]{0,3}")) { return false; }
		final var rank = row[2].split(":");
		return supports(AcademyMechanisticModel.rank(Integer.parseInt(rank[0]), Integer.parseInt(rank[1])))
			&& row[3].equals(Entry.DISPATCH_IF_ADMITTED.name()) && row[4].equals("NATIVE_ATTACHMENT")
			&& row[5].equals(Entry.REMOVE_EXISTING_EFFECTS.name()) && row[6].equals("NATIVE_REMOVAL");
	}

	private AcademyStockToggle072() { }
}
