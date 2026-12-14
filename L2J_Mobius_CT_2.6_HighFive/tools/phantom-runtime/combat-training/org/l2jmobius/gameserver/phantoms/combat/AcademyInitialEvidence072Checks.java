package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.require;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.l2jmobius.gameserver.phantoms.combat.AcademyInitialCurriculum072.Stage;

/** Issue and replay boundary without stock bootstrap or native dispatch. */
public final class AcademyInitialEvidence072Checks
{
	public static void main(String[] args) throws Exception
	{
		require(args.length == 1, "<owned run>");
		final var run = AcademyFactorizedPlan.ownedRun(Path.of(args[0]));
		final var root = Files.createDirectory(run.resolve("initial-evidence-contract"));
		final String fixture = pin("fixture");
		final String first = pin("first plan");
		final String revised = pin("revised plan");
		final String engine = pin("engine");
		final String stock = pin("stock");
		final String geo = pin("geo");
		final String environment = String.join("\t", engine, stock, geo);
		final String trainer = pin("trainer");
		final String index = pin("index");
		final String scope = AcademyInitialEvidence072.fitScope(index, environment, trainer);
		require(!scope.equals(AcademyInitialEvidence072.fitScope(index, environment, pin("other trainer")))
			&& !scope.equals(AcademyInitialEvidence072.fitScope(index, environment + "changed", trainer)),
			"changed executor and inputs cannot reuse mechanical FIT evidence");
		require(AcademyInitialEvidence072.fitScope(List.of(), first).equals(first), "legacy FIT remains plan scoped");
		require(AcademyInitialEvidence072.fitScope(List.of("index\t" + index, "environment\t" + environment,
			"compiler\t" + trainer, "fitEvidenceScope\t" + scope), revised).equals(scope), "replan keeps the exact FIT evidence scope");

		AcademyInitialEvidence072.issue(root, fixture, Stage.FIT, first, scope);
		final var issued = AcademyInitialEvidence072.issued(root);
		AcademyInitialEvidence072.issue(root, fixture, Stage.FIT, revised, scope);
		try
		{
			AcademyInitialEvidence072.issue(root, fixture, Stage.BLIND, revised, revised);
			throw new AssertionError("issued FIT fixture crossed into BLIND");
		}
		catch (IOException refused)
		{
			require(refused.getMessage().contains("original independent phase"), "phase conflict is the cause of refusal");
		}
		require(issued.equals(AcademyInitialEvidence072.issued(root)) && issued.get(fixture).plan().equals(first),
			"the first claim remains intact across retries and refused phase changes");
		System.out.println("ACADEMY_INITIAL_EVIDENCE_OK");
	}

	private static String pin(String value) { return PhantomCombatScenarioGenerator.digest(value); }

	private AcademyInitialEvidence072Checks() { }
}
