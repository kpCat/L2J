/* Copyright (c) 2013 L2jMobius */
package org.l2jmobius.gameserver.phantoms.questinstance;

import java.nio.file.Path;

import org.l2jmobius.gameserver.phantoms.questinstance.PhantomQuestInstanceService.Status;

public final class PhantomKamalokaReuse026Checks
{
	public static void main(String[] args) throws ClassNotFoundException
	{
		check(PhantomQuestInstanceService.kamalokaReuseStatus(false, 200, 100) == Status.FAIL, "An existing lockout is not a completed encounter.");
		check(PhantomQuestInstanceService.kamalokaReuseStatus(true, 200, 100) == Status.COMPLETE, "The exact native completion and its reuse must be observed together.");
		check(PhantomQuestInstanceService.kamalokaReuseStatus(true, 100, 100) == Status.RETRY, "Native completion without its reuse receipt is still pending.");
		final Path datapack = Path.of(args[0]);
		final var catalog = PhantomQuestInstanceCatalog.load(datapack.resolve("data/phantoms/quests/high-five-supported-content-v1.xml"), datapack);
		final var content = catalog.content("instance.kamaloka-57").orElseThrow();
		final var entry = content.step("enter").orElseThrow();
		check(content.instanceTemplateId() == 57 && entry.npcIds().equals(java.util.List.of(30332)) && "0".equals(entry.event()),
			"The source-verified native admission binding for Kamaloka57 has changed.");
		final var script = Class.forName("instances.Kamaloka.Kamaloka", false, PhantomKamalokaReuse026Checks.class.getClassLoader());
		check(org.l2jmobius.gameserver.qol.PersonalInstanceAdmissionService.ManagedKamaloka.class.isAssignableFrom(script),
			"The audited native script must own managed Kamaloka57 admission.");
		System.out.println("PhantomKamalokaReuse026Checks 5/5");
	}

	private static void check(boolean condition, String message)
	{
		if (!condition)
		{
			throw new AssertionError(message);
		}
	}
}
