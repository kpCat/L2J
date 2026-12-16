package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.require;

import java.io.IOException;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import org.l2jmobius.gameserver.phantoms.combat.AcademyKnowledge.Product;

/** A bounded FIT hypothesis class for choosing between the same two native policies. */
final class AcademyStockRoleRouter072
{
	static final String SCHEMA = "ACADEMY_STOCK_ROLE_ROUTER/1";
	static final String FIELD = "stockRoleRouter";
	static final String READ_ONLY = "stockRoleRouterReadOnly";
	static final int SAMPLE = AcademyAdaptivePlanner.eligibleJobsPerStage(Product.GROUP) / 2;
	static final int FIT_WINS = AcademyAdaptivePlanner.stockPolicyFitWitnesses(Rule.values().length);

	record Frame(boolean outnumbered, boolean higherOpposingLevel)
	{
		static Frame of(AcademyScenarioSpec spec)
		{
			final int allies = spec.left().size();
			final int opponents = spec.right().size() + spec.npcs().size();
			if (allies == 0 || opponents == 0) { throw new IllegalArgumentException("ACADEMY_STOCK_ROLE_FRAME"); }
			final long allyLevels = spec.left().stream().mapToLong(AcademyScenarioSpec.Actor::level).sum();
			final long opposingLevels = spec.right().stream().mapToLong(AcademyScenarioSpec.Actor::level).sum()
				+ spec.npcs().stream().mapToLong(AcademyScenarioSpec.Npc::level).sum();
			return new Frame(allies < opponents, opposingLevels * allies > allyLevels * opponents);
		}
	}

	record Pair(Frame frame, double nativeDelta) { }

	enum Rule
	{
		STOCK, CHALLENGER, CHALLENGER_WHEN_OUTNUMBERED, STOCK_WHEN_OUTNUMBERED,
		CHALLENGER_WHEN_OPPOSING_LEVEL_HIGHER, STOCK_WHEN_OPPOSING_LEVEL_HIGHER;

		boolean challenger(Frame frame)
		{
			return switch (this)
			{
				case STOCK -> false;
				case CHALLENGER -> true;
				case CHALLENGER_WHEN_OUTNUMBERED -> frame.outnumbered();
				case STOCK_WHEN_OUTNUMBERED -> !frame.outnumbered();
				case CHALLENGER_WHEN_OPPOSING_LEVEL_HIGHER -> frame.higherOpposingLevel();
				case STOCK_WHEN_OPPOSING_LEVEL_HIGHER -> !frame.higherOpposingLevel();
			};
		}

		boolean conditional() { return this != STOCK && this != CHALLENGER; }
		double orient(Pair pair) { return challenger(pair.frame()) ? pair.nativeDelta() : -pair.nativeDelta(); }

		boolean covers(Set<Frame> frames)
		{
			return !conditional() || frames.stream().map(this::challenger).distinct().count() == 2;
		}
	}

	static List<Rule> supported(List<Set<Frame>> phases)
	{
		return Arrays.stream(Rule.values()).filter(rule -> phases.stream().allMatch(rule::covers)).toList();
	}

	static boolean declared(List<String> rows) throws IOException
	{
		final var metadata = fieldRows(rows, FIELD);
		if (metadata.isEmpty()) { return false; }
		require(metadata.equals(List.of(FIELD + "\t" + SCHEMA)), "exact stock role router plan contract");
		return true;
	}

	static Optional<Rule> frozen(List<String> proof) throws IOException
	{
		final var metadata = fieldRows(proof, FIELD);
		require(metadata.size() == 1 && fieldRows(proof, READ_ONLY).isEmpty(), "one issued stock role router");
		final var accepted = Stream.concat(Arrays.stream(Rule.values()).map(Enum::name), Stream.of("EQUIVALENT"))
			.filter(name -> metadata.getFirst().equals(FIELD + "\t" + SCHEMA + "\t" + name)).findFirst();
		require(accepted.isPresent(), "exact frozen stock role decision");
		return accepted.filter(name -> !name.equals("EQUIVALENT")).map(Rule::valueOf);
	}

	private static List<String> fieldRows(List<String> rows, String field)
	{
		return rows.stream().filter(row -> row.equals(field) || row.startsWith(field + "\t")).toList();
	}

	static Optional<Rule> fit(List<Rule> rules, List<Pair> pairs)
	{
		if (pairs.size() != SAMPLE) { return Optional.empty(); }
		return rules.stream().filter(rule -> wins(rule, pairs) >= FIT_WINS && bothChoicesWitnessed(rule, pairs))
			.sorted(Comparator.comparingLong((Rule rule) -> wins(rule, pairs)).reversed().thenComparing(Enum::ordinal)).findFirst();
	}

	static boolean reachable(List<Rule> rules, List<Pair> pairs)
	{
		return rules.stream().anyMatch(rule -> wins(rule, pairs) + SAMPLE - pairs.size() >= FIT_WINS
			&& (pairs.size() < SAMPLE || bothChoicesWitnessed(rule, pairs)));
	}

	static long maximumPossible(List<Rule> rules, List<Pair> pairs)
	{
		return rules.stream().mapToLong(rule -> wins(rule, pairs)).max().orElseThrow() + SAMPLE - pairs.size();
	}

	static boolean bothChoicesWitnessed(Rule rule, List<Pair> pairs)
	{
		return !rule.conditional() || rule.covers(pairs.stream().filter(pair -> AcademyAdaptivePlanner.stockPolicyWin(rule.orient(pair)))
			.map(Pair::frame).collect(java.util.stream.Collectors.toSet()));
	}

	private static long wins(Rule rule, List<Pair> pairs)
	{
		return pairs.stream().mapToDouble(rule::orient).filter(AcademyAdaptivePlanner::stockPolicyWin).count();
	}

	private AcademyStockRoleRouter072() { }
}
