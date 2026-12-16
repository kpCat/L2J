package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.header;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.reader;
import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.require;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.l2jmobius.gameserver.phantoms.combat.AcademyKnowledge.Product;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions.RolePolicy;

/** Select one intervention in FIT with a common native control in each matched block. */
final class AcademyStockRoleIntervention072
{
	static final String SCHEMA = "ACADEMY_STOCK_ROLE_INTERVENTION_FIT/1";
	static final String FIELD = "stockRoleInterventionFit";
	static final String ARM = "stockRoleIntervention";
	static final int SAMPLE = AcademyAdaptivePlanner.eligibleJobsPerStage(Product.GROUP) / 2;

	record Choice(RolePolicy role, int direction) { }
	record Budget(long main, long recovery) { }

	static boolean declared(List<String> rows) throws IOException
	{
		final var fields = rows.stream().filter(row -> row.equals(FIELD) || row.startsWith(FIELD + "\t")).toList();
		if (fields.isEmpty()) { return false; }
		require(fields.equals(List.of(FIELD + "\t" + SCHEMA)), "exact factored stock role agenda");
		return true;
	}

	static List<RolePolicy> portfolio(String context, boolean party)
	{
		final var roles = new ArrayList<RolePolicy>();
		// The unguarded raid has one fixed opposing actor. There is no second target in this domain.
		if (!context.equals("RAID_UNGUARDED")) { roles.add(RolePolicy.RETARGET); }
		if (party)
		{
			if (!context.equals("PVP")) { roles.add(RolePolicy.AGGRO_ADMISSION); }
			roles.add(RolePolicy.PARTY_MAINTENANCE);
		}
		return List.copyOf(roles);
	}

	static List<RolePolicy> portfolio(AcademyCampaign.Recipe recipe)
	{
		return portfolio(AcademyNativeEpisode.stockPolicyContext(recipe.setup()), recipe.leftClasses().length > 1);
	}

	static List<RolePolicy> issueOrder(List<RolePolicy> roles, long seed)
	{
		final var result = new ArrayList<>(roles);
		result.addFirst(RolePolicy.STOCK);
		Collections.rotate(result, Math.floorMod(seed, result.size()));
		return result;
	}

	static int fitWins(int alternatives) { return AcademyAdaptivePlanner.stockPolicyFitWitnesses(2 * alternatives); }

	static boolean reachable(Map<RolePolicy, List<Double>> margins, int remaining)
	{
		final int required = fitWins(margins.size());
		return margins.values().stream().anyMatch(sample -> wins(sample, 1) + remaining >= required)
			|| margins.values().stream().allMatch(sample -> wins(sample, -1) + remaining >= required)
			|| margins.values().stream().allMatch(sample -> AcademyAdaptivePlanner.preferenceReachable(0, sample));
	}

	static Optional<Choice> fit(Map<RolePolicy, List<Double>> margins)
	{
		if (margins.values().stream().anyMatch(sample -> sample.size() != SAMPLE)) { return Optional.empty(); }
		final int required = fitWins(margins.size());
		final var positive = margins.entrySet().stream().filter(entry -> wins(entry.getValue(), 1) >= required)
			.sorted(Comparator.<Map.Entry<RolePolicy, List<Double>>>comparingLong(entry -> wins(entry.getValue(), 1)).reversed()
				.thenComparing(Map.Entry::getKey)).findFirst();
		if (positive.isPresent()) { return positive.map(entry -> new Choice(entry.getKey(), 1)); }
		if (margins.values().stream().allMatch(sample -> wins(sample, -1) >= required))
		{
			// Test the most competitive challenger again, even when retaining the stock policy.
			return margins.entrySet().stream().min(Comparator.<Map.Entry<RolePolicy, List<Double>>>comparingLong(entry -> wins(entry.getValue(), -1))
				.thenComparing(Map.Entry::getKey)).map(entry -> new Choice(entry.getKey(), -1));
		}
		if (margins.values().stream().allMatch(sample -> AcademyAdaptivePlanner.preference(sample) == 0))
		{
			return margins.entrySet().stream().sorted(Comparator.comparing(Map.Entry::getKey))
				.max(Comparator.comparingDouble(entry -> entry.getValue().stream().mapToDouble(Math::abs).max().orElseThrow()))
				.map(entry -> new Choice(entry.getKey(), 0));
		}
		return Optional.empty();
	}

	private static long wins(List<Double> margins, int sign)
	{ return margins.stream().mapToDouble(value -> sign * value).filter(AcademyAdaptivePlanner::stockPolicyWin).count(); }

	static String tag(RolePolicy role) { return SCHEMA + "/" + role.name(); }

	static RolePolicy frozen(List<String> rows) throws IOException
	{
		final var fields = rows.stream().filter(row -> row.startsWith(ARM + "\t")).toList();
		require(fields.size() == 1, "one frozen stock role intervention");
		for (var role : List.of(RolePolicy.RETARGET, RolePolicy.AGGRO_ADMISSION, RolePolicy.PARTY_MAINTENANCE))
		{
			if (fields.getFirst().equals(ARM + "\t" + tag(role))) { return role; }
		}
		throw new IOException("exact frozen stock role intervention");
	}

	static Budget budget(Path units, Path recoveries) throws IOException
	{
		final var extras = new HashMap<String, Integer>();
		long main = 0, recovery = 0;
		try (var in = reader(units))
		{
			header(in, AcademyInitialCurriculum072.UNIT_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == AcademyInitialCurriculum072.UNIT_COLUMNS.length, "sealed intervention family shape");
				if (!f[6].equals("FIT") || !f[2].startsWith("STOCK_POLICY/")) { continue; }
				require(f[5].equals("2"), "stock FIT paired family reservation");
				final int extra = additionalArms(f[2]);
				require(extras.putIfAbsent(f[0], extra) == null, "one stock FIT budget per family");
				main += (long) extra * Integer.parseInt(f[8]);
			}
		}
		try (var in = reader(recoveries))
		{
			header(in, AcademyInitialCurriculum072.POLICY_RECOVERY_COLUMNS);
			for (String line; (line = in.readLine()) != null;)
			{
				final var f = line.split("\t", -1);
				require(f.length == AcademyInitialCurriculum072.POLICY_RECOVERY_COLUMNS.length, "sealed intervention recovery reservation");
				if (f[1].equals("FIT")) { recovery += extras.getOrDefault(f[0], 0); }
			}
		}
		return new Budget(main, recovery);
	}

	static int additionalArms(String contract) throws IOException
	{
		final var scope = contract.split("/");
		require(scope.length == 3 && scope[0].equals("STOCK_POLICY") && (scope[2].equals("PARTY") || scope[2].equals("SOLO")),
			"stock FIT family contract");
		final int extra = portfolio(scope[1], scope[2].equals("PARTY")).size() - 1;
		require(extra >= 0, "stock FIT needs a challenger");
		return extra;
	}

	private AcademyStockRoleIntervention072() { }
}
