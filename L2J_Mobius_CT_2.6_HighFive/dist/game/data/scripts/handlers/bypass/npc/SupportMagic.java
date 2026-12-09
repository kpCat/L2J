/*
 * Copyright (c) 2013 L2jMobius
 * 
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 * 
 * The above copyright notice and this permission notice shall be
 * included in all copies or substantial portions of the Software.
 * 
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY,
 * WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR
 * IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */
package handlers.bypass.npc;

import org.l2jmobius.gameserver.handler.IBypassHandler;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Npc;
import org.l2jmobius.gameserver.model.actor.NpcSupportMagic;
import org.l2jmobius.gameserver.model.actor.Player;

public class SupportMagic implements IBypassHandler
{
	private static final String[] COMMANDS =
	{
		"supportmagicservitor",
		"supportmagic"
	};
	
	
	@Override
	public boolean onCommand(String command, Player player, Creature target)
	{
		if (!target.isNpc() || player.isCursedWeaponEquipped())
		{
			return false;
		}
		
		if (command.equalsIgnoreCase(COMMANDS[0]))
		{
			makeSupportMagic(player, target.asNpc(), true);
		}
		else if (command.equalsIgnoreCase(COMMANDS[1]))
		{
			makeSupportMagic(player, target.asNpc(), false);
		}
		
		return true;
	}
	
	private void makeSupportMagic(Player player, Npc npc, boolean isSummon)
	{
		final var plan = NpcSupportMagic.plan(NpcSupportMagic.Route.BYPASS, player, isSummon);
		switch (plan.admission())
		{
			case NO_SERVITOR -> npc.showChatWindow(player, "data/html/default/SupportMagicNoSummon.htm");
			case TOO_HIGH -> npc.showChatWindow(player, "data/html/default/SupportMagicHighLevel.htm");
			case TOO_LOW -> npc.showChatWindow(player, "data/html/default/SupportMagicLowLevel.htm");
			case THIRD_PROFESSION -> player.sendMessage("Only adventurers who have not completed their 3rd class transfer may receive these buffs.");
			case ALLOWED -> NpcSupportMagic.dispatch(npc, player, isSummon, plan);
			case CURSED -> { }
		}
	}
	
	@Override
	public String[] getCommandList()
	{
		return COMMANDS;
	}
}
