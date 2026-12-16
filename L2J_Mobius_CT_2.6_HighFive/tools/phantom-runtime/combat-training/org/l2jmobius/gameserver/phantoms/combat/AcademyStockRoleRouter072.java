package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.AcademyDiscoveryPlan072.require;

import java.io.IOException;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import org.l2jmobius.gameserver.phantoms.combat.AcademyKnowledge.Product;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** A bounded FIT hypothesis class for choosing between the same two native policies. */
final class AcademyStockRoleRouter072
{
	static final String SCHEMA = "ACADEMY_STOCK_ROLE_ROUTER/1";
	static final String CAPABILITY_SCHEMA = "ACADEMY_STOCK_ROLE_ROUTER/2";
	static final String FIELD = "stockRoleRouter";
	static final String READ_ONLY = "stockRoleRouterReadOnly";
	static final int SAMPLE = AcademyAdaptivePlanner.eligibleJobsPerStage(Product.GROUP) / 2;
	enum Profile
	{
		NONE(""), ROSTER(SCHEMA), CAPABILITIES(CAPABILITY_SCHEMA);

		final String schema;

		Profile(String schema) { this.schema = schema; }

		boolean allows(Rule rule) { return this == CAPABILITIES || rule.capability == null; }
		int fitWins()
		{
			final int hypotheses = (int) Arrays.stream(Rule.values()).filter(this::allows).count();
			return AcademyAdaptivePlanner.stockPolicyFitWitnesses(hypotheses);
		}
	}

	enum Capability { INTERRUPT, AGGRO, MAINTENANCE }

	record Frame(boolean outnumbered, boolean higherOpposingLevel, Optional<Set<Capability>> redundantRoles)
	{
		Frame(boolean outnumbered, boolean higherOpposingLevel) { this(outnumbered, higherOpposingLevel, Optional.empty()); }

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

	/** Base acquisition books are pinned stock inputs. Equipment, target, timers and learned extra ranks remain dispatch conditions. */
	static final class Books
	{
		private record Seat(int profession, int level) { }

		private final Map<Seat, Optional<Set<Capability>>> bySeat = new HashMap<>();

		Frame frame(AcademyCampaign.Recipe recipe) throws IOException
		{
			final var base = Frame.of(recipe.setup());
			final var counts = new EnumMap<Capability, Integer>(Capability.class);
			final var classes = recipe.leftClasses();
			for (int seat = 0; seat < classes.length; seat++)
			{
				final var rank = new Seat(classes[seat], recipe.setup().left().get(seat).level());
				final var capabilities = read(rank);
				if (capabilities.isEmpty()) { return base; }
				for (Capability capability : capabilities.orElseThrow()) { counts.merge(capability, 1, Integer::sum); }
			}
			final var redundant = EnumSet.noneOf(Capability.class);
			counts.forEach((capability, owners) -> { if (owners >= 2) { redundant.add(capability); } });
			return new Frame(base.outnumbered(), base.higherOpposingLevel(), Optional.of(Set.copyOf(redundant)));
		}

		private Optional<Set<Capability>> read(Seat seat) throws IOException
		{
			final var cached = bySeat.get(seat);
			if (cached != null) { return cached; }
			Optional<Set<Capability>> features;
			try
			{
				features = Optional.of(AcademyActors.readAcquisitionBook(seat.profession(), seat.level(), actor ->
				{
					final var capabilities = EnumSet.noneOf(Capability.class);
					for (var skill : AcademyTactics.trainingSkills(actor))
					{
						if (!AcademyActions.roleActionSkill(skill)) { continue; }
						if (AcademyActions.roleInterruptSkill(skill)) { capabilities.add(Capability.INTERRUPT); }
						if (PhantomCombatSkillSafety.supportsNpcAggro(skill, false)) { capabilities.add(Capability.AGGRO); }
						if (AcademyActions.roleMaintenanceSkill(skill)) { capabilities.add(Capability.MAINTENANCE); }
					}
					return Set.copyOf(capabilities);
				}));
			}
			catch (AcademyActors.Unsupported rejected)
			{
				features = Optional.empty();
			}
			catch (Exception failure)
			{
				throw new IOException("cannot read stock role acquisition book " + seat, failure);
			}
			bySeat.put(seat, features);
			return features;
		}

		int size() { return bySeat.size(); }
	}

	record Pair(Frame frame, double nativeDelta) { }

	enum Rule
	{
		STOCK, CHALLENGER, CHALLENGER_WHEN_OUTNUMBERED, STOCK_WHEN_OUTNUMBERED,
		CHALLENGER_WHEN_OPPOSING_LEVEL_HIGHER, STOCK_WHEN_OPPOSING_LEVEL_HIGHER,
		CHALLENGER_WHEN_MULTIPLE_INTERRUPTERS(Capability.INTERRUPT, true), STOCK_WHEN_MULTIPLE_INTERRUPTERS(Capability.INTERRUPT, false),
		CHALLENGER_WHEN_MULTIPLE_AGGRO_OWNERS(Capability.AGGRO, true), STOCK_WHEN_MULTIPLE_AGGRO_OWNERS(Capability.AGGRO, false),
		CHALLENGER_WHEN_MULTIPLE_MAINTENANCE_OWNERS(Capability.MAINTENANCE, true), STOCK_WHEN_MULTIPLE_MAINTENANCE_OWNERS(Capability.MAINTENANCE, false);

		private final Capability capability;
		private final boolean positive;

		Rule() { this(null, false); }
		Rule(Capability capability, boolean positive) { this.capability = capability; this.positive = positive; }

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
				default -> frame.redundantRoles().orElseThrow().contains(capability) == positive;
			};
		}

		boolean conditional() { return this != STOCK && this != CHALLENGER; }
		double orient(Pair pair) { return challenger(pair.frame()) ? pair.nativeDelta() : -pair.nativeDelta(); }

		boolean covers(Set<Frame> frames)
		{
			if (capability != null && frames.stream().anyMatch(frame -> frame.redundantRoles().isEmpty())) { return false; }
			return !conditional() || frames.stream().map(this::challenger).distinct().count() == 2;
		}
	}

	static List<Rule> supported(Profile profile, List<Set<Frame>> phases)
	{
		return Arrays.stream(Rule.values()).filter(profile::allows).filter(rule -> phases.stream().allMatch(rule::covers)).toList();
	}

	static Profile declared(List<String> rows) throws IOException
	{
		final var metadata = fieldRows(rows, FIELD);
		if (metadata.isEmpty()) { return Profile.NONE; }
		for (Profile profile : List.of(Profile.ROSTER, Profile.CAPABILITIES))
		{
			if (metadata.equals(List.of(FIELD + "\t" + profile.schema))) { return profile; }
		}
		throw new IOException("exact stock role router plan contract");
	}

	static Optional<Rule> frozen(Profile profile, List<String> proof) throws IOException
	{
		final var metadata = fieldRows(proof, FIELD);
		require(metadata.size() == 1 && fieldRows(proof, READ_ONLY).isEmpty(), "one issued stock role router");
		final var accepted = Stream.concat(Arrays.stream(Rule.values()).filter(profile::allows).map(Enum::name), Stream.of("EQUIVALENT"))
			.filter(name -> metadata.getFirst().equals(FIELD + "\t" + profile.schema + "\t" + name)).findFirst();
		require(accepted.isPresent(), "exact frozen stock role decision");
		return accepted.filter(name -> !name.equals("EQUIVALENT")).map(Rule::valueOf);
	}

	private static List<String> fieldRows(List<String> rows, String field)
	{
		return rows.stream().filter(row -> row.equals(field) || row.startsWith(field + "\t")).toList();
	}

	static Optional<Rule> fit(Profile profile, List<Rule> rules, List<Pair> pairs)
	{
		if (pairs.size() != SAMPLE) { return Optional.empty(); }
		return rules.stream().filter(rule -> wins(rule, pairs) >= profile.fitWins() && bothChoicesWitnessed(rule, pairs))
			.sorted(Comparator.comparingLong((Rule rule) -> wins(rule, pairs)).reversed().thenComparing(Enum::ordinal)).findFirst();
	}

	static boolean reachable(Profile profile, List<Rule> rules, List<Pair> pairs)
	{
		return rules.stream().anyMatch(rule -> wins(rule, pairs) + SAMPLE - pairs.size() >= profile.fitWins()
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
