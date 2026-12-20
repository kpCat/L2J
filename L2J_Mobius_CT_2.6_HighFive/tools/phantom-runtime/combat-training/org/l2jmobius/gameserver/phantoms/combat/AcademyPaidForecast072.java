package org.l2jmobius.gameserver.phantoms.combat;

import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.stats.Formulas;

/** One forecast per landed impact. No tactical BASIC factors, RNG rolls or observed critical flags. */
final class AcademyPaidForecast072
{
	static final String KEY = "PAID_SS/1\t2369\tPVE/READY/W:SWORD:NONE:SS:FRONT:NPC:T0";
	static final String INDEX = "88943f77b6cb4a82c1f8ef639cf34fa8cdf6215ca21b40aafcb794d92534957a";
	static final String MANIFEST = "b752f35ec453f468ed5a5d91b8ec1965ac34d1c5976eeb45f1bd55cea1e49e38";
	static final String TERMINAL = "e88f7ffb8aced04b3072f931c305fd80274922b812de56c20a8dcca76105cc3d";
	static final String ENGINE = "d36f48b6edaa558a4f7eeb5fd41961a8150bdefdf76f2797b75de633fc7738d8";
	static final String HEADER = KEY + "\n" + INDEX + "\n" + MANIFEST + "\n" + TERMINAL + "\n" + ENGINE + "\n";

	static double stock(Player actor, Monster target)
	{
		var weapon = actor.getActiveWeaponItem();
		if (weapon == null || weapon.getId() != 2369
			|| PlayerNativeEvidence.directShotMode(PlayerNativeEvidence.directShotFlags(actor.getActiveWeaponInstance()), false) != DirectShot.SS
			|| !KEY.equals("PAID_SS/1\t2369\t" + AcademyTactics.context(actor, target, false, null))) { return 0; }
		double normal = PhantomOrdinaryActionForecast.damage(actor, target, weapon, null, DirectShot.SS, false);
		double critical = PhantomOrdinaryActionForecast.damage(actor, target, weapon, null, DirectShot.SS, true);
		double chance = Math.clamp(Formulas.physicalCriticalRate(actor, target) / 1000d, 0, 1);
		double value = normal + chance * (critical - normal);
		return normal > 0 && critical > 0 && Double.isFinite(value) ? value : 0;
	}

	static double factor(String frozen)
	{
		if (!frozen.startsWith(HEADER)) { throw new IllegalArgumentException("Paid SS scope"); }
		double value = Double.parseDouble(frozen.substring(HEADER.length()).strip());
		if (!(value >= .9 && value <= 1.1) || !frozen.equals(HEADER + value + "\n"))
		{ throw new IllegalArgumentException("Paid SS factor"); }
		return value;
	}

	private AcademyPaidForecast072() { }
}
