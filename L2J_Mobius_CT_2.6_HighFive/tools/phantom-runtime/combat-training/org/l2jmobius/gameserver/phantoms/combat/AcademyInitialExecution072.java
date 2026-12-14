package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.digest;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.require;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Reuse the input inventory with the independently tested private servitor implementation. */
record AcademyInitialExecution072(String environment, String sourceEnvironment, String isolationProof)
{
	private static final String TESTED_ENGINE = "a8cfa4a6134a5cdd66878f37e5d32fc2ffc1f696c526964b82de39737208a7be";
	private static final String EXIT_PROOF = "dd78edde70035bdd56383a8a08425a99a138b106d9bc46c5221076ad81e2af52";
	private static final String SERVITOR = "org/l2jmobius/gameserver/model/actor/instance/Servitor.class";

	static AcademyInitialExecution072 bind(String source, Path game, Path originalJar, Path exitProof) throws IOException
	{
		final var environment = source.split("\t", -1);
		final String engine = AcademyKnowledge.enginePin();
		require(environment.length == 3 && environment[1].equals(AcademyKnowledge.stockPin(game, true)), "exact isolated stock definitions");
		if (originalJar == null)
		{
			require(engine.equals(environment[0]), "exact isolated stock definition reader");
			return new AcademyInitialExecution072(source, source, "");
		}
		final var jar = AcademyCampaign.plain(originalJar);
		final var proof = AcademyCampaign.plain(exitProof);
		require(engine.equals(TESTED_ENGINE) && !engine.equals(environment[0]) && digest(jar).equals(environment[0])
			&& Files.size(proof) <= 4096 && digest(proof).equals(EXIT_PROOF), "pinned private servitor isolation and original engine");
		final var exit = Files.readAllLines(proof);
		require(exit.contains("ACADEMY_PRIVATE_SERVITOR_EXIT death=true drained=true")
			&& exit.contains("ACADEMY_PRIVATE_SERVITOR_EXIT death=false drained=true"), "native death and unsummon both drained");
		verifyClassChange(jar, PhantomSimCompatibility052.strictLoadedJar(AcademyKnowledge.class));
		return new AcademyInitialExecution072(String.join("\t", engine, environment[1], environment[2]), source, EXIT_PROOF);
	}

	private static void verifyClassChange(Path source, Path candidate) throws IOException
	{
		try (var original = new ZipFile(source.toFile()); var patched = new ZipFile(candidate.toFile()))
		{
			final var names = original.stream().map(ZipEntry::getName).collect(Collectors.toSet());
			require(names.size() == original.size() && names.equals(patched.stream().map(ZipEntry::getName).collect(Collectors.toSet()))
				&& names.size() == patched.size() && names.contains(SERVITOR), "exact private engine archive membership");
			for (String name : names)
			{
				try (var before = original.getInputStream(original.getEntry(name)); var after = patched.getInputStream(patched.getEntry(name)))
				{
					final boolean changed = !Arrays.equals(before.readAllBytes(), after.readAllBytes());
					require(changed == name.equals(SERVITOR), "private engine difference at " + name);
				}
			}
		}
	}
}
