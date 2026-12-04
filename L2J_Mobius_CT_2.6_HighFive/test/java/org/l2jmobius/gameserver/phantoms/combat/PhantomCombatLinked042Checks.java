package org.l2jmobius.gameserver.phantoms.combat;

import java.nio.file.Path;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.config.ServerConfig;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Acquisition;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Context;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Effects;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Source;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Subject;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.Mode;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.Shape;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.Support;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeService;
import org.l2jmobius.gameserver.phantoms.progression.L2jProgressionBackend;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionCatalogBuilder;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionPolicy;
import org.l2jmobius.gameserver.scripting.ScriptEngine;

public final class PhantomCombatLinked042Checks
{
	public static void main(String[] args) throws Exception
	{
		subjects();
		final Path datapack = Path.of(".").toRealPath();
		ServerConfig.DATAPACK_ROOT = datapack.toFile();
		ServerConfig.SCRIPT_ROOT = datapack.resolve("data/scripts").toFile();
		PlayerConfig.load();
		ScriptEngine.getInstance().executeScript(ScriptEngine.EFFECT_MASTER_HANDLER_FILE);
		final var generator = new PhantomCombatScenarioGenerator(PhantomCombatContextCatalog.load(datapack));
		final var linked = stock(datapack, generator);
		final var classes = new HashSet<Integer>();
		final var ranks = new HashSet<>();
		final var roles = EnumSet.noneOf(PhantomCombatLinkedScenarios.Role.class);
		int withSummon = 0;
		boolean nonSummonerPet = false;
		for (int i = 0; i < generator.bandCount(); i++)
		{
			final var actor = generator.actorAt(42, i);
			final var proposals = linked.options(actor);
			check(proposals.getFirst().role() == PhantomCombatLinkedScenarios.Role.NONE, "missing owner-only option");
			final var classOptions = proposals.stream().filter(p -> p.summon() != null && p.pet() == null).toList();
			if (!classOptions.isEmpty()) { classes.add(actor.classId()); withSummon++; }
			for (var proposal : classOptions)
			{
				check(generator.legalRank(actor, proposal.rank()) && actor.candidates().stream().anyMatch(c -> c.rank().equals(proposal.rank())), "inadmissible learned rank");
				ranks.add(proposal.rank());
			}
			for (var proposal : proposals)
			{
				roles.add(proposal.role());
				if (classOptions.isEmpty() && proposal.role() == PhantomCombatLinkedScenarios.Role.COMBAT_PET) { nonSummonerPet = true; }
			}
		}
		check(classes.size() >= 2 && ranks.size() >= 2 && nonSummonerPet && roles.contains(PhantomCombatLinkedScenarios.Role.SUPPORT_PET), "incomplete lawful proposal coverage");
		final var shapes = new HashSet<String>();
		for (int a = 1; a <= 9; a++)
		{
			for (int b = 1; b <= 9; b++)
			{
				final var plan = linked.plan(42042, 1, Mode.PVP, new Shape(a, b));
				check(plan.equals(linked.plan(42042, 1, Mode.PVP, new Shape(a, b))) && shapes.add(plan.id())
					&& plan.allies().size() == a && plan.opponents().size() == b && plan.support() == Support.PROPOSAL_ONLY, "unstable or inflated roster");
				check(plan.allies().stream().noneMatch(Objects::isNull) && plan.opponents().stream().noneMatch(Objects::isNull), "missing owner slot");
			}
		}
		for (Mode mode : List.of(Mode.PARTY_PVE, Mode.RAID, Mode.EPIC, Mode.PK))
		{ check(linked.plan(42042, 3, mode, new Shape(2, 2)).support() == Support.PROPOSAL_ONLY, "unexecuted mode gained admission"); }
		for (int i = 0; i < 64; i++)
		{
			final var plan = linked.plan(42042, i, Mode.SOLO_PVE, new Shape(1, 1));
			final var option = plan.allies().getFirst().linked();
			final var expected = option.combat() ? Support.LINKED_REQUIRES_CAPTURE
				: option.role() == PhantomCombatLinkedScenarios.Role.NONE ? Support.SCALAR_REQUIRES_CAPTURE : Support.PROPOSAL_ONLY;
			check(plan.support() == expected, "solo proposal assigned wrong execution authority");
		}
		System.out.printf("LINKED042_CATALOG ownerBands=%d summonBands=%d summonClasses=%d ranks=%d roles=%s shapes=%d%n",
			generator.bandCount(), withSummon, classes.size(), ranks.size(), roles, shapes.size());
	}

	public static PhantomCombatLinkedScenarios stock(Path datapack, PhantomCombatScenarioGenerator generator)
	{
		// The progression loader reads exact stock facts. Topology and curated content capabilities are irrelevant here.
		final var knowledge = PhantomGameKnowledgeService.inertForTesting(generator.fingerprint());
		try
		{
			check(knowledge.start(), "stock Game Knowledge did not load");
			final var progressionPolicy = PhantomProgressionPolicy.productionDefaults();
			final var progression = new PhantomProgressionCatalogBuilder().build(
				new L2jProgressionBackend(null, datapack, knowledge::query).load(progressionPolicy), progressionPolicy);
			return new PhantomCombatLinkedScenarios(generator, progression);
		}
		finally
		{
			knowledge.beginStop();
			knowledge.finishStop();
		}
	}

	private static void subjects()
	{
		final var base = new Context(41, 1, 20, 1, 20001, -1, 1, 0, Effects.EMPTY, null, 0, 20, 0, Acquisition.CLASS_TREE);
		final var skill = new PhantomCombatKnowledge.Skill(42, 1, 42);
		check(Subject.of(base) == Subject.UNLINKED, "legacy context changed");
		final var roots = new HashSet<>();
		for (var subject : List.of(Subject.OWNER, Subject.SERVITOR, Subject.PET))
		{
			final var context = subject.in(base);
			check(Subject.of(context) == subject && context.effects().equals(base.effects()), "subject or effect identity lost");
			for (var source : List.of(Source.NATIVE, Source.SIMULATED))
			{ check(roots.add(PhantomCombatKnowledge.keys(source, 1, skill, context)[0]), "subject or source aliased"); }
		}
	}

	private static void check(boolean condition, String message)
	{
		if (!condition) { throw new AssertionError(message); }
	}
}
