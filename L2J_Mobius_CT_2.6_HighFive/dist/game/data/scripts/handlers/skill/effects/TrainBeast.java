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
package handlers.skill.effects;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

import org.l2jmobius.gameserver.model.StatSet;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.instance.TamedBeast;
import org.l2jmobius.gameserver.model.conditions.Condition;
import org.l2jmobius.gameserver.model.effects.AbstractEffect;
import org.l2jmobius.gameserver.model.item.enums.BodyPart;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.skill.Skill;

/** Commands for Freya-era beasts acquired through the Beast Farm. */
public class TrainBeast extends AbstractEffect
{
	private enum Command { RELEASE, ACCOMPANY, ABILITY, RELEASE_NEARBY }

	private final Command _command;

	public TrainBeast(Condition attachCond, Condition applyCond, StatSet set, StatSet params)
	{
		super(attachCond, applyCond, set, params);
		_command = params.getEnum("command", Command.class);
	}

	@Override
	public boolean isInstant() { return true; }

	@Override
	public void onStart(Creature effector, Creature effected, Skill skill)
	{
		final Player owner = effector.asPlayer();
		if (owner == null || effector != owner || owner.getKnownSkill(skill.getId()) != skill) { return; }
		final Item whip = owner.getInventory().getPaperdollItemByBodyPart(BodyPart.L_BRACELET);
		if (whip == null || whip.getId() != TamedBeast.TRAINING_WHIP) { return; }
		final Collection<TamedBeast> trained = owner.getTrainedBeasts();
		if (trained == null) { return; }
		final List<TamedBeast> recipients;
		if (_command == Command.RELEASE)
		{
			if (!(effected instanceof TamedBeast)) { return; }
			final TamedBeast beast = (TamedBeast) effected;
			if (!trained.contains(beast) || !beast.acceptsTrainingFrom(owner)) { return; }
			recipients = Collections.singletonList(beast);
		}
		else
		{
			if (effected != owner || skill.getAffectRange() <= 0) { return; }
			recipients = trained.stream().filter(beast -> beast.acceptsTrainingFrom(owner)
				&& beast.isInsideRadius3D(owner, skill.getAffectRange())).collect(Collectors.toList());
		}
		if (recipients.isEmpty()) { return; }
		PlayerNativeWork.run(owner, recipients, "train-beast", () ->
		{
			final long changed = recipients.stream().filter(beast -> beast.acceptsTrainingFrom(owner))
				.filter(beast -> applyCommand(beast, owner)).count();
			if (changed > 0) { AcademyEffectTrace.write(owner, "BEAST_" + _command.name(), 0, changed); }
		});
	}

	private boolean applyCommand(TamedBeast beast, Player owner)
	{
		switch (_command)
		{
			case RELEASE:
			case RELEASE_NEARBY:
				return beast.deleteMe();
			case ACCOMPANY:
				return beast.accompanyTrainer(owner);
			case ABILITY:
				return beast.castBeastSkills(owner);
			default:
				throw new IllegalStateException("Unhandled Beast Farm command " + _command);
		}
	}
}
