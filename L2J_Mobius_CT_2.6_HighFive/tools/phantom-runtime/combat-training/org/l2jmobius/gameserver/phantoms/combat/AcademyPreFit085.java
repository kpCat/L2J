package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.require;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

import org.l2jmobius.gameserver.phantoms.combat.AcademyKnowledge.ComponentEstimate;

/** Frozen hypotheses. The signed pass is selected before the first job and contains no recipient observations. */
final class AcademyPreFit085
{
	static final String INDEX = "318216597b7b18e75fce28823c4715aef0f68343c80ca4c423e0f9a425b5b96e";
	static final String PIN = "b0445eccee9448a67dd18cb8da0e1125054c4c3908409f16fe5fb3d2524acbbe";
	static final String JOINT_INDEX = "d09ebfb1e26425a47a0aac0bc19af2d6ce09553728e81c82407d87d925b685f3";
	static final String JOINT_PIN = "a7147cd4333110bc797d3a004b32be2bd2eeec1a667fa1b3642ce30dec913f80";

	static final String FIELD_INDEX = "5a3e21c2f56f01cc51b02696ec600cb63c4a0f0b7b1d1066be3b5597708fd7c9";
	static final String FIELD_PIN = "f18758d54ed51718d51cd09cef5732b4f4c40fcb8007a7ba25d00fbb08baf787";

	static boolean joint(String pin) { return JOINT_PIN.equals(pin) || FIELD_PIN.equals(pin); }
	static boolean known(String pin) { return PIN.equals(pin) || joint(pin); }

	static String boundary(String pin) throws IOException
	{
		require(known(pin), "known pre-FIT selection");
		return FIELD_PIN.equals(pin) ? FIELD_INDEX : JOINT_PIN.equals(pin) ? JOINT_INDEX : INDEX;
	}

	static String header(String index)
	{
		return "ACADEMY_PREFIT_072/1\t" + index + "\t" + AcademyCampaignWorker.SERVITOR_ENGINE
			+ "\tNO_COURSE_CREDIT_FOR_SCREENING\n";
	}
	record Proposal(String target, ComponentEstimate donor, String proof) { }

	static Map<String, Proposal> amounts(AcademyObjectivePlan.Objective objective, AcademyCampaign.Recipe recipe,
		AcademyKnowledge knowledge, AcademyFamilyTransfer071 families)
	{
		if (recipe.setup() == null || recipe.setup().npcs().size() != 1 || objective.first() <= 0 || !objective.single()
			|| !objective.fixturePin().equals(AcademyCampaignPlan.Job.fixturePin(recipe))) { return Map.of(); }
		final String prefix = "K@" + objective.first() + ":" + objective.firstRank() + "@" + recipe.leftClasses()[0] + ":" + recipe.level() + "@";
		final var proposals = new TreeMap<String, Proposal>();
		final var ambiguous = new java.util.HashSet<String>();
		knowledge.forEachComponent(row ->
		{
			if (!row.feature().startsWith(prefix) || !row.feature().contains("@NPC:")) { return; }
			final String target = row.feature().replaceFirst("@NPC:[0-9]+:", "@NPC:" + recipe.setup().npcs().getFirst().id() + ":");
			final String child = AcademyAdaptivePlanner.discoveredComponent(objective, target);
			if (!AcademyObjectivePlan.supported(child, true)) { return; }
			final var match = families.beforeFit(AcademyObjectivePlan.decode(child), recipe, target);
			if (match == null) { return; }
			final var proposal = new Proposal(target, match.donor(), match.rule());
			final var prior = proposals.putIfAbsent(child, proposal);
			if (prior != null && !prior.equals(proposal)) { ambiguous.add(child); }
		});
		ambiguous.forEach(proposals::remove);
		return Map.copyOf(proposals);
	}

	static boolean selected(String lane)
	{
		return selection(lane) != null;
	}

	static String selection(String lane)
	{
		if (lane == null || !lane.startsWith("ACADEMY_GROUP_PASS_SEGMENT/1\t")) { return null; }
		if (lane.endsWith("\t" + FIELD_PIN + "\n")) { return FIELD_PIN; }
		if (lane.endsWith("\t" + JOINT_PIN + "\n")) { return JOINT_PIN; }
		return lane.endsWith("\t" + PIN + "\n") ? PIN : null;
	}

	static boolean compatible(double day, double night, double estimate)
	{
		// Single first roll only. Require an invariant stock threshold and at most one donor observation of error.
		return day == night && day > 0 && day < 1 && estimate > 0 && estimate < 1 && Math.abs(day - estimate) <= 1d / 24;
	}

	static Map<String, Proposal> read(Path bank, AcademyKnowledge knowledge, String pin) throws IOException
	{
		final String header = header(boundary(pin));
		final String text = PhantomCombatTrainingCampaign.read(AcademyCampaign.plain(bank.resolve(pin + ".pass.tsv")), 32768);
		require(digest(text).equals(pin) && text.startsWith(header) && knowledge != null && knowledge.products(), "pinned pre-FIT pass");
		final var rows = new HashMap<String, ComponentEstimate>();
		knowledge.forEachComponent(row -> rows.put(digest(row.feature()), row));
		final var proposals = new TreeMap<String, Proposal>();
		for (String line : text.substring(header.length()).lines().toList())
		{
			final var f = line.split("\t", -1);
			final var objective = AcademyObjectivePlan.decode(f[2]);
			final var fields = f[3].split("\\|", -1);
			require(fields.length == 5 || fields.length == 9, "one or two frozen roll components");
			for (int i = 1; i < fields.length; i += 4)
			{
				final var donor = rows.get(fields[i + 1]);
				final String suffix = "!" + (i == 1 ? AcademyHitFamilyFit072.COMPONENT : AcademyHitFamilyFit072.CRITICAL);
				final String target = fields[0] + suffix;
				final double value = Double.parseDouble(fields[i + 2]);
				final double probability = Double.parseDouble(fields[i + 3]);
				// A newer segment may already contain the recipient or have retired a conflicting source.
				if (rows.containsKey(digest(target)) || donor == null || donor.change() != value) { continue; }
				require(usable(donor, target, probability) && fields[i].matches("[a-f0-9]{64}") && !fields[i].equals(objective.fixturePin()),
					"independent stock roll and verified source");
				final String child = AcademyAdaptivePlanner.discoveredComponent(objective, target);
				require(proposals.putIfAbsent(child, new Proposal(target, donor, digest(pin + "\n" + line + "\n" + target))) == null,
					"one hypothesis per component");
			}
		}
		return Map.copyOf(proposals);
	}

	static boolean usable(ComponentEstimate donor, String target, double probability)
	{
		if (donor.fittedBlocks() < 24 || donor.qualifiedBlocks() < 24 || !compatible(probability, probability, donor.change())
			|| !AcademyKnowledge.validComponent(target) || !target.startsWith("K@0:0@") || !donor.feature().startsWith("K@0:0@")) { return false; }
		final String atom = target.substring(target.indexOf('!'));
		if (!(atom.equals("!" + AcademyHitFamilyFit072.COMPONENT) || atom.equals("!" + AcademyHitFamilyFit072.CRITICAL))
			|| !donor.feature().endsWith(atom)) { return false; }
		final var a = donor.feature().split("@");
		final var b = target.split("@");
		return a.length == 5 && b.length == 5 && a[4].startsWith("NPC:") && b[4].startsWith("NPC:")
			&& !a[4].split(":")[1].equals(b[4].split(":")[1]);
	}

	private AcademyPreFit085() { }
}
