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
package org.l2jmobius.gameserver.phantoms;

import java.io.File;
import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.LongFunction;
import java.util.function.LongPredicate;

import org.l2jmobius.gameserver.Shutdown;
import org.l2jmobius.gameserver.config.NpcConfig;
import org.l2jmobius.gameserver.config.ServerConfig;
import org.l2jmobius.gameserver.config.custom.PhantomPlayersConfig;
import org.l2jmobius.gameserver.localplay.LocalPlayM1Observation;
import org.l2jmobius.gameserver.model.Location;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.WorldObject;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.chat.ChatObservationService;
import org.l2jmobius.gameserver.phantoms.activity.PhantomActivityMaterializationPort;
import org.l2jmobius.gameserver.phantoms.activity.PhantomActivityOverloadLevel;
import org.l2jmobius.gameserver.phantoms.activity.PhantomActivityState;
import org.l2jmobius.gameserver.phantoms.activity.PhantomActivityWorkSink;
import org.l2jmobius.gameserver.phantoms.activity.PhantomActivityWorkSinkBridge;
import org.l2jmobius.gameserver.phantoms.activity.PhantomCompositeSchedulerControlPort;
import org.l2jmobius.gameserver.phantoms.activity.PhantomMaterializationServiceActivityPort;
import org.l2jmobius.gameserver.phantoms.activity.PhantomPhysicalDemand;
import org.l2jmobius.gameserver.phantoms.activity.PhantomReconcileFirstActivityPort;
import org.l2jmobius.gameserver.phantoms.acquisition.PhantomAcquisitionCatalog;
import org.l2jmobius.gameserver.phantoms.acquisition.PhantomAcquisitionDecision;
import org.l2jmobius.gameserver.phantoms.acquisition.PhantomAcquisitionService;
import org.l2jmobius.gameserver.phantoms.acquisition.PhantomAcquisitionSourcePlanner;
import org.l2jmobius.gameserver.phantoms.acquisition.PhantomAcquisitionStore;
import org.l2jmobius.gameserver.phantoms.acquisition.manor.PhantomAcquisitionManorAuthority;
import org.l2jmobius.gameserver.phantoms.acquisition.quest.PhantomAcquisitionQuestCatalog;
import org.l2jmobius.gameserver.phantoms.background.L2jPhantomBackgroundAuthority;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundCompetitionRegistry;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundDecision;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundGoalSpec;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundService;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState;
import org.l2jmobius.gameserver.phantoms.background.PhantomHistoricalBackgroundPlanner;
import org.l2jmobius.gameserver.phantoms.background.PhantomHistoricalBackgroundService;
import org.l2jmobius.gameserver.phantoms.background.PhantomLegacyHeadlessRecovery;
import org.l2jmobius.gameserver.phantoms.background.PhantomVisibleAutoPlay;
import org.l2jmobius.gameserver.phantoms.background.PhantomVisibleFarmTravel;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundTransaction;
import org.l2jmobius.gameserver.phantoms.background.PhantomNormalGatekeeperTravel;
import org.l2jmobius.gameserver.phantoms.background.PhantomOrdinaryDeathRecovery;
import org.l2jmobius.gameserver.phantoms.combat.L2jCombatBackend;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatCapabilityResolver;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatPolicy;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatService;
import org.l2jmobius.gameserver.phantoms.learning.LearningPolicy;
import org.l2jmobius.gameserver.phantoms.learning.TacticalPolicyV3;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatStepHandlers;
import org.l2jmobius.gameserver.phantoms.commerce.L2jCommerceBackend;
import org.l2jmobius.gameserver.phantoms.commerce.L2jPhantomSupplyJourney;
import org.l2jmobius.gameserver.phantoms.commerce.PhantomAutonomousSupplyPolicy;
import org.l2jmobius.gameserver.phantoms.commerce.PhantomCommerceCatalogLoader;
import org.l2jmobius.gameserver.phantoms.commerce.PhantomCommerceDecision;
import org.l2jmobius.gameserver.phantoms.commerce.PhantomCommerceReceiptStore;
import org.l2jmobius.gameserver.phantoms.commerce.PhantomCommerceService;
import org.l2jmobius.gameserver.phantoms.commerce.PhantomSupplyIntentStore;
import org.l2jmobius.gameserver.phantoms.clan.L2jPhantomClanBackend;
import org.l2jmobius.gameserver.phantoms.clan.PhantomClanDirectiveCatalog;
import org.l2jmobius.gameserver.phantoms.clan.PhantomClanDirectiveService;
import org.l2jmobius.gameserver.phantoms.clan.PhantomClanSocialLifecycleObserver;
import org.l2jmobius.gameserver.phantoms.clan.PhantomClanDecision;
import org.l2jmobius.gameserver.phantoms.clan.PhantomClanService;
import org.l2jmobius.gameserver.phantoms.clan.PhantomClanStore;
import org.l2jmobius.gameserver.phantoms.conversation.L2jPhantomConversationContextPort;
import org.l2jmobius.gameserver.phantoms.conversation.L2jPhantomConversationExecutionPort;
import org.l2jmobius.gameserver.phantoms.conversation.PhantomConversationCatalog;
import org.l2jmobius.gameserver.phantoms.conversation.PhantomConversationExecutionCatalog;
import org.l2jmobius.gameserver.phantoms.conversation.PhantomConversationExecutionService;
import org.l2jmobius.gameserver.phantoms.conversation.PhantomConversationExecutionStore;
import org.l2jmobius.gameserver.phantoms.conversation.PhantomConversationGoalRuntimePort;
import org.l2jmobius.gameserver.phantoms.conversation.PhantomPvpConversationBridge;
import org.l2jmobius.gameserver.phantoms.conversation.PhantomConversationPlanSink;
import org.l2jmobius.gameserver.phantoms.conversation.PartySpeechDialogue;
import org.l2jmobius.gameserver.phantoms.conversation.PartySpeechFacts;
import org.l2jmobius.gameserver.phantoms.conversation.PartySpeechPack;
import org.l2jmobius.gameserver.phantoms.conversation.PhantomConversationService;
import org.l2jmobius.gameserver.phantoms.conversation.PhantomConversationStore;
import org.l2jmobius.gameserver.phantoms.conversation.humanized.PhantomHumanizedCatalog;
import org.l2jmobius.gameserver.phantoms.conversation.humanized.PhantomHumanizedConversationService;
import org.l2jmobius.gameserver.phantoms.conversation.humanized.PhantomHumanizedV4Catalog;
import org.l2jmobius.gameserver.phantoms.conversation.humanized.PhantomPersonalConversationStore;
import org.l2jmobius.gameserver.phantoms.decision.PhantomCandidateRegistry;
import org.l2jmobius.gameserver.phantoms.decision.PhantomDecisionEngine;
import org.l2jmobius.gameserver.phantoms.decision.PhantomGoalStateStore;
import org.l2jmobius.gameserver.phantoms.decision.PhantomGoal;
import org.l2jmobius.gameserver.phantoms.decision.PhantomDomainRef;
import org.l2jmobius.gameserver.phantoms.decision.PhantomGoalStatus;
import org.l2jmobius.gameserver.phantoms.decision.PhantomStepHandlerRegistry;
import org.l2jmobius.gameserver.phantoms.economy.PhantomEconomyBackgroundTransaction;
import org.l2jmobius.gameserver.phantoms.economy.PhantomEconomyConflictPort;
import org.l2jmobius.gameserver.phantoms.economy.PhantomEconomyDecision;
import org.l2jmobius.gameserver.phantoms.economy.PhantomEconomyMaterializationLifecycle;
import org.l2jmobius.gameserver.phantoms.economy.PhantomEconomyOfferService;
import org.l2jmobius.gameserver.phantoms.economy.PhantomEconomyPolicy;
import org.l2jmobius.gameserver.phantoms.economy.PhantomEconomyReservationService;
import org.l2jmobius.gameserver.phantoms.economy.PhantomEconomyService;
import org.l2jmobius.gameserver.phantoms.economy.PhantomMultipartyEconomyDecision;
import org.l2jmobius.gameserver.phantoms.economy.PhantomMultipartyEconomyService;
import org.l2jmobius.gameserver.phantoms.economy.PhantomStoreService;
import org.l2jmobius.gameserver.phantoms.economy.PhantomAutonomousMarketProducer;
import org.l2jmobius.gameserver.phantoms.economy.PhantomPrivateMarketPricingAuthority;
import org.l2jmobius.gameserver.phantoms.economy.PhantomRateAwareLootFairValue;
import org.l2jmobius.gameserver.config.custom.PhantomMarketConfig;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.phantoms.farming.PhantomFarmingConflictPort;
import org.l2jmobius.gameserver.phantoms.farming.PhantomFarmingDecision;
import org.l2jmobius.gameserver.phantoms.farming.PhantomFarmingPolicy;
import org.l2jmobius.gameserver.phantoms.farming.PhantomFarmingService;
import org.l2jmobius.gameserver.phantoms.farming.PhantomFarmingStore;
import org.l2jmobius.gameserver.phantoms.knowledge.L2jGameKnowledgeBackend;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomCuratedKnowledgeParser;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeBuilder;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgePolicy;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeService;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomStaticManorParser;
import org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationService;
import org.l2jmobius.gameserver.phantoms.navigation.PhantomPvpRetreatCoordinator;
import org.l2jmobius.gameserver.phantoms.party.L2jPhantomPartyBackend;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyCoordinator;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyDecision;
import org.l2jmobius.gameserver.phantoms.party.PhantomAutonomousFarmParty;
import org.l2jmobius.gameserver.phantoms.party.PhantomLogicalPartyCoordinator;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyRoleCatalog;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyRoleMatcher;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyRouteCoordinator;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyStore;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyTactics;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartySupportPolicy;
import org.l2jmobius.gameserver.phantoms.party.PhantomRealPartyInvitationPolicy;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberRef;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyFollowPolicy;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyParticipationPort;
import org.l2jmobius.gameserver.phantoms.player.PhantomIdentityLeaseRegistry;
import org.l2jmobius.gameserver.phantoms.player.PhantomIdentityLeaseRegistry.OwnerKind;
import org.l2jmobius.gameserver.phantoms.player.PhantomMaterializationLifecycleBridge;
import org.l2jmobius.gameserver.phantoms.player.PhantomMaterializationLifecyclePort;
import org.l2jmobius.gameserver.phantoms.player.PhantomMaterializationService;
import org.l2jmobius.gameserver.phantoms.player.PhantomMaterializationService.ServiceState;
import org.l2jmobius.gameserver.phantoms.player.PhantomMaterializationService.ShutdownResult;
import org.l2jmobius.gameserver.phantoms.raid.L2jPhantomRaidAttemptRuntime;
import org.l2jmobius.gameserver.phantoms.raid.L2jPhantomRaidAuthority;
import org.l2jmobius.gameserver.phantoms.raid.PhantomAutonomousRaid;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidAssemblyService;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidAttemptService;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidDecision;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidEncounterCatalog;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidReadinessService;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidRecruitmentService;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidScriptRegistry;
import org.l2jmobius.gameserver.phantoms.rift.L2jPhantomRiftBackend;
import org.l2jmobius.gameserver.phantoms.rift.L2jPhantomRiftPartyPort;
import org.l2jmobius.gameserver.phantoms.rift.PhantomRiftCatalog;
import org.l2jmobius.gameserver.phantoms.rift.PhantomRiftDecision;
import org.l2jmobius.gameserver.phantoms.rift.PhantomRiftPolicy;
import org.l2jmobius.gameserver.phantoms.rift.PhantomRiftReadinessService;
import org.l2jmobius.gameserver.phantoms.rift.PhantomRiftService;
import org.l2jmobius.gameserver.phantoms.rift.PhantomRiftStore;
import org.l2jmobius.gameserver.phantoms.pvp.PhantomPvpContext;
import org.l2jmobius.gameserver.phantoms.pvp.PhantomPvpPolicy;
import org.l2jmobius.gameserver.phantoms.pvp.PhantomPvpService;
import org.l2jmobius.gameserver.phantoms.pvp.PhantomPvpService.FarmYield;
import org.l2jmobius.gameserver.phantoms.pvp.PhantomPvpStore;

import org.l2jmobius.gameserver.phantoms.population.PhantomPopulationCatalog;
import org.l2jmobius.gameserver.phantoms.population.PhantomPopulationDecision;
import org.l2jmobius.gameserver.phantoms.population.PhantomPopulationEcologyCatalog;
import org.l2jmobius.gameserver.phantoms.population.PhantomPopulationEcologyService;
import org.l2jmobius.gameserver.phantoms.population.PhantomPresenceRegistry;
import org.l2jmobius.gameserver.phantoms.population.PhantomPopulationEcologyState.Preset;
import org.l2jmobius.gameserver.phantoms.population.PhantomPopulationEcologyStore;
import org.l2jmobius.gameserver.phantoms.population.PhantomPopulationEcologyState;
import org.l2jmobius.gameserver.phantoms.population.PhantomPopulationManager;
import org.l2jmobius.gameserver.phantoms.population.PhantomPopulationManager.AdmissionProfileSnapshot;
import org.l2jmobius.gameserver.phantoms.population.PhantomPopulationStore;
import org.l2jmobius.gameserver.phantoms.profile.PhantomProfileRepository;
import org.l2jmobius.gameserver.phantoms.progression.L2jPhantomLearningJourney;
import org.l2jmobius.gameserver.phantoms.progression.L2jProgressionBackend;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionPolicy;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionService;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionStepHandlers;
import org.l2jmobius.gameserver.phantoms.questinstance.L2jPhantomQuestInstanceBackend;
import org.l2jmobius.gameserver.phantoms.questinstance.PhantomQuestInstanceCatalog;
import org.l2jmobius.gameserver.phantoms.questinstance.PhantomQuestInstanceDecision;
import org.l2jmobius.gameserver.phantoms.questinstance.PhantomQuestInstanceService;
import org.l2jmobius.gameserver.phantoms.semantic.understanding.PhantomSemanticGrounding;
import org.l2jmobius.gameserver.phantoms.semantic.understanding.PhantomSemanticUnderstandingService;
import org.l2jmobius.gameserver.phantoms.social.L2jPhantomSocialAffiliationContextResolver;
import org.l2jmobius.gameserver.phantoms.social.PhantomPvpSocialBridge;
import org.l2jmobius.gameserver.phantoms.social.PhantomSocialAffiliationContextPort;
import org.l2jmobius.gameserver.phantoms.social.PhantomSocialCatalog;
import org.l2jmobius.gameserver.phantoms.social.PhantomSocialService;
import org.l2jmobius.gameserver.phantoms.social.PhantomSocialStore;
import org.l2jmobius.gameserver.phantoms.siege.L2jPhantomSiegeAuthority;
import org.l2jmobius.gameserver.phantoms.siege.PhantomSiegeCatalog;
import org.l2jmobius.gameserver.phantoms.siege.PhantomSiegeDecision;
import org.l2jmobius.gameserver.phantoms.siege.PhantomSiegeMovementCoordinator;
import org.l2jmobius.gameserver.phantoms.siege.PhantomSiegeService;
import org.l2jmobius.gameserver.phantoms.topology.L2jTopologyValidationBackend;
import org.l2jmobius.gameserver.phantoms.topology.PhantomSchedulerRelevanceSignalPort;
import org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyLoader;
import org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyPolicy;
import org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyService;
import org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyPositionPublisher;
import org.l2jmobius.gameserver.phantoms.topology.PhantomHumanLocalityControl;
import org.l2jmobius.gameserver.phantoms.activity.PhantomMaterializationRetentionPolicy;
import org.l2jmobius.gameserver.phantoms.activity.PhantomOffscreenObserverAdmission;
import org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyPoint;

/**
 * Lifecycle owner for the disabled-by-default Phantom World subsystem.
 */
public final class PhantomSystem
{
	public static final int TRACE_CAPACITY = 64;
	public static final int TRACE_SAMPLE_EVERY = 16;
	public static final long SOCIAL_PERSONALITY_SEED = 18001801L;

	private static volatile PhantomSystem _configuredInstance;
	private static OperatorMode _operatorMode = OperatorMode.AUTO;
	private static PhantomDecisionReplay.Bundle _operatorReplayBundle;
	private static PhantomPopulationResetService _populationResetService;

	private final PhantomPlayersConfig.Settings _settings;
	private java.util.function.Consumer<PlanningInspection> _planningInspection = _ -> { };
	private java.util.function.BiPredicate<Player, org.l2jmobius.gameserver.model.actor.Creature> _testFarmTargetScope = (actor, target) -> true;
	private TestLearning131 _testLearning131;
	record TestLearning131(LearningPolicy damage, TacticalPolicyV3 support, PhantomVisibleAutoPlay.SoloOffense soloOffense,
		java.util.Set<Long> admittedProfiles, String pvpManifestSha, Map<Long, LearningPolicy> pvpPolicies)
	{
		TestLearning131
		{
			admittedProfiles = java.util.Set.copyOf(admittedProfiles);
			pvpPolicies = Map.copyOf(pvpPolicies);
			if (admittedProfiles.isEmpty() || admittedProfiles.size() > 18 || admittedProfiles.stream().anyMatch(profile -> profile <= 0))
			{
				throw new IllegalArgumentException("TASK131 requires an exact nonempty TEST roster");
			}
			if (pvpPolicies.isEmpty() != (pvpManifestSha == null) || !admittedProfiles.containsAll(pvpPolicies.keySet()))
			{
				throw new IllegalArgumentException("TASK131 PvP policy must belong to the admitted TEST roster and manifest");
			}
		}
	}

	private boolean testRosterAllows(long profileId)
	{
		return _testLearning131 == null || _testLearning131.admittedProfiles().contains(profileId);
	}
	private StartupPartyRecovery _startupPartyRecovery;
	public record StartupPartyRecovery(java.util.Set<Long> profiles, java.util.concurrent.CompletableFuture<Void> completion)
	{
		public StartupPartyRecovery
		{
			profiles = java.util.Set.copyOf(profiles);
			if (profiles.size() < 2 || profiles.size() > 16 || profiles.stream().anyMatch(id -> id <= 0)) { throw new IllegalArgumentException("Invalid bounded Party recovery scope."); }
			Objects.requireNonNull(completion);
		}
	}
	/** The same planner is retained for ordinary execution after the commissioning inspection. */
	public record PlanningInspection(PhantomHistoricalBackgroundPlanner planner, org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyQuery topology,
		PhantomPlayersConfig.Settings settings, PhantomHistoricalBackgroundService authorityRecovery,
		java.util.function.BiFunction<Long, Integer, java.util.List<PhantomPopulationStore.ManagedSnapshot>> managedPartyPage,
		java.util.function.BiFunction<java.util.function.Predicate<org.l2jmobius.gameserver.phantoms.party.PhantomLogicalPartyCoordinator.Discovery>,
			java.util.function.Consumer<org.l2jmobius.gameserver.phantoms.party.PhantomPartyPersistencePort.StoredLogicalGroup>,
			org.l2jmobius.gameserver.phantoms.party.PhantomLogicalPartyCoordinator.Discovery> partyOffer, java.util.Set<Long> recoveredProfiles) { }
	private final PhantomMetrics _metrics;
	private PhantomScheduler _scheduler;
	private final PhantomDiagnosticTrace _trace;
	private final PhantomSelectedDecisionTrace _selectedDecisionTrace;
	private final boolean _productionMaterialization;
	private final PhantomMaterializationLifecyclePort _loadObserverForTesting;
	private final java.util.function.Consumer<PhantomPopulationEcologyService.MetadataObservation> _metadataObserverForTesting;
	private boolean _shutdownFailureForTesting;
	private PhantomMaterializationService _materializationService;
	private PhantomMaterializationServiceActivityPort _materializationActivity;
	private PhantomReconcileFirstActivityPort _reconcileMaterializationActivity;
	private PhantomDecisionEngine _decisionEngine;
	private PhantomNavigationService _navigationService;
	private PhantomTopologyService _topologyService;
	private PhantomHumanLocalityControl _humanLocality;
	private PhantomMaterializationRetentionPolicy _materializationRetention;
	private org.l2jmobius.gameserver.phantoms.party.PhantomLogicalPartyCoordinator _logicalParties;
	private final java.util.concurrent.ConcurrentMap<Long, org.l2jmobius.gameserver.phantoms.activity.PhantomPhysicalDemand> _logicalWakeDemands = new java.util.concurrent.ConcurrentHashMap<>();
	private long _physicalPreparationCursor;
	private long _ambientSignalSequence;
	private long _logicalPreparationCursor;
	private PhantomOffscreenObserverAdmission _offscreenObservers;
	private long _nextRetentionRefreshNanos;
	private PhantomGameKnowledgeService _gameKnowledgeService;
	private PhantomSemanticUnderstandingService _semanticUnderstandingService;
	private PhantomProgressionService _progressionService;
	private L2jPhantomLearningJourney _learningJourney;
	private L2jPhantomSupplyJourney _supplyJourney;
	private PhantomCombatService _combatService;
	private PhantomCommerceService _commerceService;
	private PhantomCommerceReceiptStore _commerceReceiptStore;
	private org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionAdmission _executionAdmission;
	private org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionHandoffStore _executionHandoffs;
	private org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionControlPort _executionControl;
	private org.l2jmobius.gameserver.phantoms.decision.PhantomDecisionEngine.DecisionAdmission _executionDecisions;
	private PhantomProfileRepository _executionProfiles;
	private PhantomGoalStateStore _executionGoals;
	private L2jPhantomPartyBackend _executionPartyBackend;
	private PhantomAutonomousRaid _autonomousRaid;
	private PhantomEconomicAuditView _economicAuditView;
	private PhantomEconomyReservationService _economyReservations;
	private PhantomEconomyService _economyService;
	private PhantomEconomyOfferService _economyOffers;
	private PhantomMultipartyEconomyService _multipartyEconomyService;
	private PhantomStoreService _phantomStoreService;
	private PhantomAutonomousMarketProducer _autonomousMarketProducer;
	private org.l2jmobius.gameserver.phantoms.economy.PhantomOfflineMerchantService _offlineMerchantService;
	private volatile MarketPricingGeneration _marketPricingGeneration;
	private PhantomBackgroundService _backgroundService;
	private final java.util.Map<Long, PhantomPopulationEcologyService.DemandFact> _backgroundMaterializationDemands = new java.util.LinkedHashMap<>();
	private PhantomVisibleAutoPlay _visibleAutoPlay;
	private PhantomVisibleFarmTravel _visibleFarmTravel;
	private org.l2jmobius.gameserver.phantoms.clan.PhantomClanVisit _clanVisit;
	private volatile org.l2jmobius.gameserver.phantoms.navigation.PhantomPhysicalGeoScout _physicalGeoScouts;
	private PhantomHistoricalBackgroundService _historicalBackgroundService;
	private PhantomAcquisitionService _acquisitionService;
	private PhantomFarmingService _farmingService;
	private PhantomPopulationManager _populationManager;
	private PhantomPopulationEcologyService _populationEcology;
	private PhantomPartyCoordinator _partyCoordinator;
	private PhantomClanService _clanService;
	private PhantomClanSocialLifecycleObserver _clanSocialLifecycleObserver;
	private PhantomOrdinaryDeathRecovery _ordinaryDeathRecovery;
	private PhantomClanDirectiveService _clanDirectiveService;
	private PhantomRaidReadinessService _raidReadinessService;
	private PhantomRaidRecruitmentService _raidRecruitmentService;
	private PhantomRaidAssemblyService _raidAssemblyService;
	private PhantomRaidAttemptService _raidAttemptService;
	private PhantomSiegeService _siegeService;
	private PhantomQuestInstanceService _questInstanceService;
	private PhantomSocialService _socialService;
	private PhantomConversationService _conversationService;
	private PhantomHumanizedV4Catalog _humanizedV4Catalog;
	private PhantomHumanizedConversationService _humanizedConversationService;
	private PhantomConversationExecutionService _conversationExecutionService;
	private PhantomPvpService _pvpService;
	private volatile State _state = State.NEW;
	private boolean _shutdownInProgress;
	private volatile StopProgress _stopProgress;
	private boolean _stopControlQueued;

	public enum StopOutcome { PENDING, COMPLETE, FAILED }
	public enum StopPhase { CLOSE_PRODUCERS, WAIT_ACCEPTED_CONTROL, DRAIN_PLAYERS, FINISH_DEPENDENCIES, DONE }
	public record StopProgress(StopPhase phase, StopOutcome outcome, String blocker, long deadlineNanos) { }

	public StopProgress shutdownProgress() { return _stopProgress; }

	public PhantomSystem(PhantomPlayersConfig.Settings settings)
	{
		this(settings, false);
	}

	private PhantomSystem(PhantomPlayersConfig.Settings settings, boolean productionMaterialization)
	{
		this(settings, productionMaterialization, null);
	}

	private PhantomSystem(PhantomPlayersConfig.Settings settings, boolean productionMaterialization, PhantomMaterializationLifecyclePort loadObserverForTesting)
	{
		this(settings, productionMaterialization, loadObserverForTesting, null);
	}

	private PhantomSystem(PhantomPlayersConfig.Settings settings, boolean productionMaterialization, PhantomMaterializationLifecyclePort loadObserverForTesting, java.util.function.Consumer<PhantomPopulationEcologyService.MetadataObservation> metadataObserverForTesting)
	{
		_settings = Objects.requireNonNull(settings);
		_productionMaterialization = productionMaterialization;
		_loadObserverForTesting = loadObserverForTesting;
		_metadataObserverForTesting = metadataObserverForTesting;
		_metrics = new PhantomMetrics();
		_selectedDecisionTrace = new PhantomSelectedDecisionTrace(settings.diagnosticsEnabled(), TRACE_CAPACITY);
		if (settings.enabled())
		{
			_trace = new PhantomDiagnosticTrace(settings.diagnosticsEnabled(), TRACE_CAPACITY, TRACE_SAMPLE_EVERY, _metrics);
		}
		else
		{
			_scheduler = null;
			_trace = null;
		}
	}

	public synchronized boolean start()
	{
		if (_shutdownInProgress || (_state != State.NEW))
		{
			return false;
		}

		if (!_settings.enabled())
		{
			_state = State.DISABLED;
			return false;
		}

		try
		{
			PhantomProfileRepository profileRepository = null;
			PhantomGoalStateStore goalStateStore = null;
			PhantomCombatPolicy combatPolicy;
			PhantomActivityWorkSinkBridge workSinkBridge = null;
			PhantomMaterializationLifecycleBridge lifecycleBridge = null;
			PhantomMaterializationLifecycleBridge pvpLifecycleBridge = null;
			PhantomSocialCatalog socialCatalog = null;
			if (_productionMaterialization)
			{
				profileRepository = PhantomProfileRepository.open();
				_executionProfiles = profileRepository;
				_executionAdmission = new org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionAdmission(_settings.maxScheduledPhantomProfiles());
				_executionHandoffs = new org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionHandoffStore(profileRepository);
				final File socialCatalogFile = new File(ServerConfig.DATAPACK_ROOT, "data/phantoms/social/high-five-social-v1.xml");
				socialCatalog = PhantomSocialCatalog.load(socialCatalogFile.toPath());
				_socialService = new PhantomSocialService(socialCatalog, new PhantomSocialStore(profileRepository, socialCatalog), SOCIAL_PERSONALITY_SEED, _settings.socialCacheProfiles(), () -> System.currentTimeMillis() / 60000L);
				if (!_socialService.start())
				{
					throw new IllegalStateException("Phantom social service could not enter the running state.");
				}
				goalStateStore = new PhantomGoalStateStore(profileRepository);
				_executionGoals = goalStateStore;
				lifecycleBridge = new PhantomMaterializationLifecycleBridge(true);
				_materializationService = new PhantomMaterializationService(profileRepository, PhantomIdentityLeaseRegistry.getInstance(), _metrics, _trace, _settings.maxMaterializedPhantoms(), _settings.materializationBurstSlots(), lifecycleBridge);
				_materializationService.requireOffensiveShots();
				_materializationService.installExecutionAdmission(_executionAdmission);
				if (!_materializationService.start())
				{
					throw new IllegalStateException("Phantom materialization service could not enter the running state.");
				}
				workSinkBridge = new PhantomActivityWorkSinkBridge();
				_materializationActivity = new PhantomMaterializationServiceActivityPort(_materializationService, _settings.diagnosticsEnabled());
				_reconcileMaterializationActivity = new PhantomReconcileFirstActivityPort(_materializationActivity);
				_scheduler = createScheduler(_reconcileMaterializationActivity, workSinkBridge);
				combatPolicy = PhantomCombatPolicy.productionDefaults(_settings.maxScheduledPhantomProfiles());
			}
			else
			{
				_scheduler = createScheduler(PhantomActivityMaterializationPort.noop());
				combatPolicy = PhantomCombatPolicy.productionDefaults(_settings.maxScheduledPhantomProfiles());
				_combatService = new PhantomCombatService(PhantomCombatBackend.inert(), new PhantomCombatCapabilityResolver(_ -> java.util.List.of()), combatPolicy);
				_combatService.start();
			}
			_navigationService = new PhantomNavigationService(_metrics);
			if (!_navigationService.start())
			{
				throw new IllegalStateException("Phantom navigation service could not enter the running state.");
			}
			if (_productionMaterialization)
			{
				final PhantomTopologyPolicy topologyPolicy = PhantomTopologyPolicy.productionDefaults().withMaximumRegisteredProfiles(_settings.maxScheduledPhantomProfiles());
				final L2jTopologyValidationBackend topologyBackend = new L2jTopologyValidationBackend();
				final File topologyDirectory = new File(ServerConfig.DATAPACK_ROOT, "data/phantoms/topology");
				_topologyService = new PhantomTopologyService(new PhantomTopologyLoader(topologyDirectory.toPath(), topologyBackend, topologyPolicy), topologyBackend, topologyPolicy, new PhantomSchedulerRelevanceSignalPort(_scheduler));
			}
			else
			{
				_topologyService = PhantomTopologyService.inertForTesting(new PhantomSchedulerRelevanceSignalPort(_scheduler), _settings.maxScheduledPhantomProfiles());
			}
			if (!_topologyService.start())
			{
				throw new IllegalStateException("Phantom topology service could not enter the running state.");
			}
			if (_productionMaterialization)
			{
				_navigationService.startRouteLearning(ServerConfig.DATAPACK_ROOT.toPath(), _topologyService.query());
				final PhantomGameKnowledgePolicy knowledgePolicy = PhantomGameKnowledgePolicy.productionDefaults();
				final L2jGameKnowledgeBackend knowledgeBackend = new L2jGameKnowledgeBackend();
				final File knowledgeDirectory = new File(ServerConfig.DATAPACK_ROOT, "data/phantoms/knowledge");
				final File seedsFile = new File(ServerConfig.DATAPACK_ROOT, "data/Seeds.xml");
				_gameKnowledgeService = new PhantomGameKnowledgeService(new PhantomGameKnowledgeBuilder(knowledgeBackend, new PhantomStaticManorParser(seedsFile.toPath(), knowledgePolicy), new PhantomCuratedKnowledgeParser(knowledgeDirectory.toPath(), knowledgeBackend, knowledgePolicy), _topologyService.query(), knowledgePolicy));
			}
			else
			{
				_gameKnowledgeService = PhantomGameKnowledgeService.inertForTesting(_topologyService.query().snapshot().canonicalHash());
			}
			if (!_gameKnowledgeService.start())
			{
				throw new IllegalStateException("Phantom Game Knowledge service could not enter the running state.");
			}
			if (_productionMaterialization)
			{
				final PhantomProfileRepository productionProfiles = Objects.requireNonNull(profileRepository);
				final PhantomGoalStateStore productionGoals = Objects.requireNonNull(goalStateStore);
				final PhantomAcquisitionStore acquisitionStore = new PhantomAcquisitionStore(productionProfiles, productionGoals);
				final PhantomMaterializationLifecycleBridge productionLifecycle = Objects.requireNonNull(lifecycleBridge);
				final PhantomActivityWorkSinkBridge productionWorkSink = Objects.requireNonNull(workSinkBridge);
				_progressionService = new PhantomProgressionService(new L2jProgressionBackend(_materializationService, ServerConfig.DATAPACK_ROOT.toPath(), _gameKnowledgeService::query), PhantomProgressionPolicy.productionDefaults());
				_progressionService.start();
				final L2jCombatBackend combatBackend = new L2jCombatBackend(_materializationService, _gameKnowledgeService::query, () -> _progressionService.findCatalog().orElse(null));
				_combatService = new PhantomCombatService(combatBackend, PhantomCombatCapabilityResolver.fromProgression(() -> _progressionService.findCatalog().orElse(null)), combatPolicy);
				_combatService.installLearning(_testLearning131 == null ? LearningPolicy.configured(ServerConfig.DATAPACK_ROOT.toPath()) : _testLearning131.damage());
				if (_testLearning131 != null && !_testLearning131.pvpPolicies().isEmpty())
				{
					_combatService.installPvpLearning131(_testLearning131.pvpManifestSha(), _testLearning131.pvpPolicies());
				}
				_combatService.start();
				if (_testLearning131 == null)
				{
					org.l2jmobius.gameserver.phantoms.combat.PhantomCombatExperience.start(ServerConfig.DATAPACK_ROOT.toPath());
				}
				final File economyPolicyFile = new File(ServerConfig.DATAPACK_ROOT, "data/phantoms/economy/high-five-economy-v1.xml");
				final PhantomEconomyPolicy economyPolicy = PhantomEconomyPolicy.load(economyPolicyFile.toPath());
				_economyReservations = new PhantomEconomyReservationService(economyPolicy);
				if (!_economyReservations.start())
				{
					throw new IllegalStateException("Phantom economy reservation service could not enter the running state.");
				}
				PhantomEconomyConflictPort.install(_economyReservations);
				_economyOffers = new PhantomEconomyOfferService();
				final var commerceGoals = new PhantomSupplyIntentStore(productionProfiles, productionGoals);
				_economyService = new PhantomEconomyService(economyPolicy, _economyReservations, new PhantomEconomyBackgroundTransaction(_economyReservations, economyPolicy), _materializationService, acquisitionStore, commerceGoals, productionProfiles);
				_multipartyEconomyService = new PhantomMultipartyEconomyService(economyPolicy, _economyReservations, _economyOffers, _materializationService, commerceGoals, productionProfiles);
				_multipartyEconomyService.reconcileStartup(System.currentTimeMillis());
				_phantomStoreService = new PhantomStoreService(productionProfiles, _materializationService, this::marketPricingAuthority);
				PhantomMarketConfig.autonomousPolicy().ifPresent(policy -> _autonomousMarketProducer = new PhantomAutonomousMarketProducer(_materializationService, _scheduler, _phantomStoreService, productionGoals, acquisitionStore, _economyReservations, () -> _decisionEngine, policy));
				if (_autonomousMarketProducer != null)
				{
					_phantomStoreService.installRecoveryFence(_autonomousMarketProducer::hasRecovery);
					_autonomousMarketProducer.installRecoveryAdmission(point -> World.getInstance().getPlayers().stream().filter(PhantomSystem::humanObserver)
						.noneMatch(human -> org.l2jmobius.gameserver.phantoms.topology.PhantomNativeLocalityEnvelope.prewarm(new PhantomTopologyPoint(human.getX(), human.getY(), human.getZ(), human.getInstanceId()), point)),
						profileId -> _populationManager != null && _populationManager.admissionProfile(profileId).isPresent());
				}
				final PhantomCommerceCatalogLoader.LoadResult commerceCatalog = new PhantomCommerceCatalogLoader(ServerConfig.DATAPACK_ROOT.toPath()).load();
				_commerceReceiptStore = new PhantomCommerceReceiptStore(productionProfiles);
				_commerceService = new PhantomCommerceService(commerceCatalog, _commerceReceiptStore, commerceGoals, new L2jCommerceBackend(_materializationService, commerceCatalog.catalog(), Clock.systemDefaultZone()));
				_commerceService.useReceiptObserver(row -> _executionAdmission.blocker(row.receipt().profileId(), org.l2jmobius.gameserver.phantoms.commerce.PhantomCommerceReceipt.COMPONENT_TYPE,
					row.rowVersion(), !row.receipt().state().terminal() || row.receipt().state() == org.l2jmobius.gameserver.phantoms.commerce.PhantomCommerceReceipt.State.INCONSISTENT));
				_economicAuditView = new PhantomEconomicAuditView(_economyReservations, _commerceReceiptStore);
				if (!_commerceService.start())
				{
					throw new IllegalStateException("Phantom commerce service could not enter the running state.");
				}
				final var merchantPolicy = org.l2jmobius.gameserver.phantoms.economy.PhantomMerchantPolicy.load(new File(ServerConfig.DATAPACK_ROOT, org.l2jmobius.gameserver.phantoms.economy.PhantomMerchantPolicy.FILE).toPath());
				if (merchantPolicy != null)
				{
					final var arrivals = _topologyService.query().snapshot().anchorsByNode().values().stream().flatMap(java.util.List::stream)
						.filter(anchor -> anchor.role() == org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyAnchorRole.GATEKEEPER)
						.map(anchor -> new org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPoint(anchor.point().x(), anchor.point().y(), anchor.point().z(), anchor.point().instanceId())).toList();
					_offlineMerchantService = new org.l2jmobius.gameserver.phantoms.economy.PhantomOfflineMerchantService(productionProfiles, merchantPolicy, this::marketPricingAuthority, arrivals);
					_offlineMerchantService.start();
				}
				org.l2jmobius.gameserver.phantoms.commerce.PhantomLootDispositionPolicy.getInstance().installMarketValuation(itemId ->
				{
					final var quote = marketPricingAuthority().quoteItem(itemId);
					return new org.l2jmobius.gameserver.phantoms.commerce.PhantomLootDispositionPolicy.MarketEvidence(quote.priced(), quote.priced() ? quote.fair() : 0, _offlineMerchantService != null && _offlineMerchantService.hasBuyDemand(itemId));
				});
				final PhantomPartyParticipationPort.Bridge partyParticipation = PhantomPartyParticipationPort.bridge();
				final PhantomNormalGatekeeperTravel travel = PhantomNormalGatekeeperTravel.load(new File(ServerConfig.DATAPACK_ROOT, "data/phantoms/travel/high-five-normal-gk.xml").toPath(), _topologyService.query());
				final L2jPhantomBackgroundAuthority backgroundAuthority = new L2jPhantomBackgroundAuthority(_gameKnowledgeService::query, _topologyService::query, _progressionService::catalog, _commerceService::catalog, travel);
				final var backgroundPlanner = new PhantomHistoricalBackgroundPlanner(_gameKnowledgeService.query(), _topologyService.query(), backgroundAuthority);
				_backgroundService = new PhantomBackgroundService(
					productionProfiles,
					productionGoals,
					PhantomIdentityLeaseRegistry.getInstance(),
					new PhantomBackgroundTransaction(),
					backgroundAuthority,
					new PhantomBackgroundCompetitionRegistry(),
					new PhantomSchedulerRelevanceSignalPort(_scheduler),
					() -> _materializationService,
					partyParticipation);
				_backgroundService.bindRecoveryExecution(_executionAdmission);
				if (!_backgroundService.start())
				{
					throw new IllegalStateException("Phantom background service could not enter the running state.");
				}
				try
				{
					PhantomLegacyHeadlessRecovery.apply(new File(ServerConfig.DATAPACK_ROOT, PhantomLegacyHeadlessRecovery.RELATIVE_PATH).toPath(), _backgroundService);
					PhantomLegacyHeadlessRecovery.applyMaterialized(new File(ServerConfig.DATAPACK_ROOT, PhantomLegacyHeadlessRecovery.MATERIALIZED_RELATIVE_PATH).toPath(), _backgroundService);
				}
				catch (java.io.IOException failure)
				{
					throw new IllegalStateException("M1 legacy recovery witness file could not be read.", failure);
				}
				final PhantomTopologyPositionPublisher positionPublisher = new PhantomTopologyPositionPublisher(_topologyService, _backgroundService::acquisitionSnapshot);
				_backgroundService.installCommittedPositionPublisher(positionPublisher::committed);
				_humanLocality = new PhantomHumanLocalityControl(_topologyService, new PhantomSchedulerRelevanceSignalPort(_scheduler), PhantomSystem::onlineHumanPoints, System::currentTimeMillis, profileId -> localityPreparationCandidate(_populationManager, profileId), this::liveMaterializedPoints);
				_historicalBackgroundService = new PhantomHistoricalBackgroundService(productionProfiles, productionGoals, backgroundPlanner, _backgroundService, _materializationService);
				_visibleAutoPlay = new PhantomVisibleAutoPlay(_materializationService, () -> _decisionEngine, profileId -> ((_partyCoordinator == null) || !_partyCoordinator.blocksBackground(profileId)) && ((_phantomStoreService == null) || !_phantomStoreService.blocksDecision(profileId)),
					this::permitsNewOrdinaryFarmActions, profileId -> !pvpHoldsOrdinaryFarm(profileId) && (_materializationRetention != null) && _materializationRetention.permitsNewActions(profileId), System::nanoTime,
					_testFarmTargetScope, _testLearning131 == null ? null : _testLearning131.soloOffense());
				_visibleFarmTravel = new PhantomVisibleFarmTravel(_materializationService, _backgroundService, backgroundAuthority.travelQuery(_topologyService.query()), _navigationService, profileId -> !pvpHoldsOrdinaryFarm(profileId) && ((_partyCoordinator == null) || !_partyCoordinator.blocksBackground(profileId)) && ((_phantomStoreService == null) || !_phantomStoreService.blocksDecision(profileId)), new PhantomSchedulerRelevanceSignalPort(_scheduler), org.l2jmobius.gameserver.phantoms.background.PhantomVisibleFarmFailureBinding.bind(_historicalBackgroundService), System::nanoTime);
				pvpLifecycleBridge = new PhantomMaterializationLifecycleBridge();
				final var supplyLifecycleBridge = new PhantomMaterializationLifecycleBridge();
				final var productionComposition = PhantomMaterializationLifecyclePort.chain(_visibleFarmTravel, PhantomMaterializationLifecyclePort.chain(_visibleAutoPlay, PhantomMaterializationLifecyclePort.chain(positionPublisher, PhantomMaterializationLifecyclePort.chain(_historicalBackgroundService, PhantomMaterializationLifecyclePort.chain(PhantomMaterializationLifecyclePort.chain(new PhantomEconomyMaterializationLifecycle(_economyReservations, _economyOffers, Clock.systemUTC()), _backgroundService), pvpLifecycleBridge)))));
				final var ordinaryLifeComposition = PhantomMaterializationLifecyclePort.chain(supplyLifecycleBridge, productionComposition);
				final var productionLifeComposition = _autonomousMarketProducer == null ? ordinaryLifeComposition : PhantomMaterializationLifecyclePort.chain(ordinaryLifeComposition, _autonomousMarketProducer);
				final var completeProductionLife = _loadObserverForTesting == null ? productionLifeComposition : PhantomMaterializationLifecyclePort.chain(_loadObserverForTesting, productionLifeComposition);
				final File acquisitionCatalogFile = new File(ServerConfig.DATAPACK_ROOT, "data/phantoms/acquisition/high-five-acquisition-v1.xml");
				final PhantomAcquisitionCatalog acquisitionCatalog = PhantomAcquisitionCatalog.load(acquisitionCatalogFile.toPath());
				final File questCollectionCatalogFile = new File(ServerConfig.DATAPACK_ROOT, "data/phantoms/acquisition/high-five-quest-collection-v1.xml");
				final PhantomAcquisitionQuestCatalog questCollectionCatalog = PhantomAcquisitionQuestCatalog.load(questCollectionCatalogFile.toPath(), new File(ServerConfig.DATAPACK_ROOT, "data/scripts").toPath());
				final PhantomAcquisitionManorAuthority manorAuthority = new PhantomAcquisitionManorAuthority(_gameKnowledgeService.query(), _topologyService.query(), new File(ServerConfig.DATAPACK_ROOT, "data/mapregion").toPath());
				if (!_backgroundService.installAcquisitionAuthorities(manorAuthority, questCollectionCatalog, acquisitionCatalog.limits()))
				{
					throw new IllegalStateException("Phantom background acquisition authorities could not be installed.");
				}
				_acquisitionService = new PhantomAcquisitionService(acquisitionCatalog, acquisitionStore, productionGoals, new PhantomAcquisitionSourcePlanner(acquisitionCatalog, _gameKnowledgeService.query(), _topologyService.query(), _progressionService.catalog(), manorAuthority, questCollectionCatalog), _gameKnowledgeService.query(), _topologyService.query(), _progressionService.catalog(), _combatService, _backgroundService, _navigationService, manorAuthority, questCollectionCatalog);
				if (!_acquisitionService.start())
				{
					throw new IllegalStateException("Phantom acquisition service could not enter the running state.");
				}
				final PhantomCommerceDecision commerceDecision = new PhantomCommerceDecision(_commerceService);
				final PhantomBackgroundDecision backgroundDecision = PhantomBackgroundDecision.bindVisibleLife(_backgroundService, _visibleFarmTravel, _visibleAutoPlay, _historicalBackgroundService, () -> _decisionEngine);
				_ordinaryDeathRecovery = new PhantomOrdinaryDeathRecovery(_materializationService, productionGoals, _backgroundService);
				_ordinaryDeathRecovery.useExecutionScope(() -> _executionAdmission.enterOwner(id -> _executionControl == null ? null : _executionControl.owner(id)));
				if (!_ordinaryDeathRecovery.install())
				{
					throw new IllegalStateException("Ordinary Phantom death recovery could not be installed.");
				}
				final PhantomAcquisitionDecision acquisitionDecision = new PhantomAcquisitionDecision(_acquisitionService);
				final PhantomEconomyDecision economyDecision = new PhantomEconomyDecision(_economyService);
				final PhantomMultipartyEconomyDecision multipartyEconomyDecision = new PhantomMultipartyEconomyDecision(_multipartyEconomyService);
				final File populationCatalogFile = new File(ServerConfig.DATAPACK_ROOT, "data/phantoms/population/high-five-population-v3.xml");
				final File populationPredecessorFile = new File(ServerConfig.DATAPACK_ROOT, "data/phantoms/population/high-five-population-v1.xml");
				final PhantomPopulationCatalog populationCatalog = PhantomPopulationCatalog.load(populationCatalogFile.toPath(), _settings.populationTimeZone());
				final PhantomPopulationCatalog populationPredecessor = PhantomPopulationCatalog.load(populationPredecessorFile.toPath(), _settings.populationTimeZone());
				final PhantomPopulationCatalog populationV2Predecessor = PhantomPopulationCatalog.load(new File(ServerConfig.DATAPACK_ROOT, "data/phantoms/population/high-five-population-v2.xml").toPath(), _settings.populationTimeZone());
				final var populationStore = new PhantomPopulationStore(productionProfiles, populationCatalog, populationPredecessor, populationV2Predecessor, _settings.populationTimeZone());
				_populationManager = new PhantomPopulationManager(
					populationStore,
					populationCatalog,
					productionGoals,
					_scheduler,
					_materializationService::ownsProfile,
					Clock.systemUTC(),
					_settings.populationTimeZone(),
					_settings.populationTarget(),
					_settings.populationActiveTarget(),
					_settings.maxScheduledPhantomProfiles(),
					_settings.physicalMaterializationCeiling(),
					_settings.populationCreationInFlight(),
					_settings.populationBoundariesPerPulse());
				if (_autonomousMarketProducer != null)
				{
					final int marketWindowSeconds = PhantomMarketConfig.autonomousPolicy().orElseThrow().lifetimeSeconds();
					_autonomousMarketProducer.installTradingWindow((profileId, now) -> _populationManager.admissionProfile(profileId).map(profile ->
						profile.populationState() == org.l2jmobius.gameserver.phantoms.population.PhantomPopulationState.State.READY
							&& (profile.desiredState() == PhantomActivityState.SLEEPING || profile.calendarOnline()
								&& profile.nextBoundary().isAfter(java.time.Instant.ofEpochMilli(now))
								&& !profile.nextBoundary().isAfter(java.time.Instant.ofEpochMilli(now).plusSeconds(marketWindowSeconds)))).orElse(false));
				}
				_populationManager.installTopologyMembership(profileId ->
				{
					positionPublisher.ready(profileId);
					resumeRecoveredBackgroundGoal(profileId, productionGoals);
				}, positionPublisher::retired);
				_backgroundService.installPresencePolicy(_populationManager.presence()::permitsOrdinaryFarm);
				final File partyRoleCatalogFile = new File(ServerConfig.DATAPACK_ROOT, "data/phantoms/party/high-five-party-roles-v1.xml");
				final PhantomPartyRoleCatalog partyRoleCatalog = PhantomPartyRoleCatalog.load(partyRoleCatalogFile.toPath());
				final File semanticPackFile = new File(ServerConfig.DATAPACK_ROOT, "data/phantoms/semantic/high-five-ru-semantic-v3.xml");
				final File semanticCorpusFile = new File(ServerConfig.DATAPACK_ROOT, "data/phantoms/semantic/high-five-ru-corpus-v3.tsv");
				_semanticUnderstandingService = PhantomSemanticUnderstandingService.production(semanticPackFile.toPath(), semanticCorpusFile.toPath(), PhantomSemanticGrounding.production(_gameKnowledgeService.query(), _topologyService.query(), partyRoleCatalog));
				if (!_semanticUnderstandingService.start())
				{
					throw new IllegalStateException("Phantom semantic understanding service could not enter the running state.");
				}
				final L2jPhantomPartyBackend partyBackend = new L2jPhantomPartyBackend(productionProfiles, _materializationService, _progressionService);
				partyBackend.installFarmSourcePolicy((source, target) -> backgroundPlanner.partyNativeTarget(source, target.getId(),
					new org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyPoint(target.getX(), target.getY(), target.getZ(), target.getInstanceId())));
				if (_settings.partySeeking().enabled())
				{
					partyBackend.installScheduledFarmDiscovery((after, limit) -> populationStore.loadManagedAfter(after, limit).stream().map(entry -> entry.profile().profileId()).toList(),
						profileId -> _populationManager.admissionProfile(profileId).map(profile -> profile.admitted()).orElse(false));
				}
				final PhantomPartySupportPolicy partySupportPolicy = PhantomPartySupportPolicy.load(new File(ServerConfig.DATAPACK_ROOT, "data/phantoms/party/high-five-party-support-v1.xml").toPath());
				final L2jPhantomRaidAuthority raidAuthority = new L2jPhantomRaidAuthority();
				final PhantomRaidEncounterCatalog raidCatalog = PhantomRaidEncounterCatalog.fromLoadedData();
				final PhantomRaidScriptRegistry raidScripts = PhantomRaidScriptRegistry.getInstance();
				_raidReadinessService = new PhantomRaidReadinessService(_gameKnowledgeService.query(), partyBackend, raidAuthority, raidCatalog, raidScripts);
				_raidRecruitmentService = new PhantomRaidRecruitmentService(_raidReadinessService, partyBackend);
				final PhantomPartyRouteCoordinator raidRoutes = new PhantomPartyRouteCoordinator(_navigationService, _combatService);
				_raidAssemblyService = new PhantomRaidAssemblyService(productionGoals, _raidReadinessService, _raidRecruitmentService, partyBackend, raidAuthority, _topologyService::query, raidRoutes, System::currentTimeMillis, System::nanoTime);
				final PhantomPartyTactics raidTactics = new PhantomPartyTactics(_combatService, partyBackend, partySupportPolicy);
				final L2jPhantomRaidAttemptRuntime raidRuntime = new L2jPhantomRaidAttemptRuntime(_combatService, raidTactics, raidRoutes, () -> _topologyService.query().snapshot().canonicalHash(), System::nanoTime, partyBackend);
				_raidAttemptService = new PhantomRaidAttemptService(productionGoals, _raidAssemblyService, _raidReadinessService, partyBackend, raidAuthority, raidCatalog, raidScripts, raidRuntime, System::currentTimeMillis, System::nanoTime, () -> NpcConfig.RAID_DISABLE_CURSE);
				final PhantomRaidDecision raidDecision = new PhantomRaidDecision(_raidAssemblyService, _raidAttemptService);
				final PhantomSocialAffiliationContextPort socialAffiliations = new L2jPhantomSocialAffiliationContextResolver(_materializationService);
				_partyCoordinator = new PhantomPartyCoordinator(
					new PhantomPartyStore(productionProfiles),
					productionGoals,
					partyBackend,
					partyRoleCatalog,
					new PhantomPartyRouteCoordinator(_navigationService, _combatService, PhantomPartyFollowPolicy.load(new File(ServerConfig.DATAPACK_ROOT, "data/phantoms/party/high-five-party-follow-v1.xml").toPath())),
					new PhantomPartyTactics(_combatService, partyBackend, partySupportPolicy, _testLearning131 == null ? TacticalPolicyV3.OFF : _testLearning131.support()),
					() -> _topologyService.query().snapshot().canonicalHash(),
					System::nanoTime,
					_settings.partyOperationsPerPulse(),
					_socialService,
					() -> System.currentTimeMillis() / 60000L,
					socialAffiliations);
				_partyCoordinator.installHumanFollowPreference(_settings.partySeeking().preferHumanFollow());
				final java.util.function.Function<String, java.util.Optional<org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPoint>> farmRouteAnchor = id ->
					_topologyService.query().findAnchor(id).flatMap(anchor -> L2jPhantomBackgroundAuthority.canonicalCommittedAnchorPosition(anchor, 0))
						.map(point -> new org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPoint(point.x(), point.y(), point.z(), point.instanceId()));
				_partyCoordinator.installAutonomousFarmTravel(travel, farmRouteAnchor);
				_visibleAutoPlay.bindAssemblyWait(_partyCoordinator::assemblyDeadline);
				if (!_partyCoordinator.start())
				{
					throw new IllegalStateException("Phantom party coordinator could not enter the running state.");
				}
				partyParticipation.install(_partyCoordinator);
				_logicalParties = new org.l2jmobius.gameserver.phantoms.party.PhantomLogicalPartyCoordinator(new PhantomPartyStore(productionProfiles));
				_logicalParties.bindOpeningProof(offer ->
				{
					final var group = offer.proposal().orElseThrow();
					final var codec = new org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundStateCodec();
					final var roster = offer.guards().stream().filter(row -> row.componentType().equals(PhantomBackgroundState.COMPONENT_TYPE))
						.map(row -> codec.decode(row.payload())).toList();
					return roster.size() == group.members().size() && partyBackend.permitsObservedFarmOpening(group.objective(), roster);
				});
				_partyCoordinator.installLogicalFarmAdmission(id -> executionPartyOwner(id) != null && _executionAdmission.permits(id, executionPartyOwner(id))
					&& _logicalParties.knownGroupFor(id).map(row -> row.group().phase() != org.l2jmobius.gameserver.phantoms.party.PhantomLogicalParty.Phase.DRAINING).orElse(false));
				partyBackend.installScheduledMaterialization(id -> _reconcileMaterializationActivity.materialize(id).outcome() == org.l2jmobius.gameserver.phantoms.activity.PhantomActivityMaterializationPort.Outcome.SUCCESS);
				_partyCoordinator.installManagedInvitationPolicy(PhantomRealPartyInvitationPolicy.POLICY_KEY,
					new PhantomRealPartyInvitationPolicy(PhantomRealPartyInvitationPolicy.loadSettings(new File(ServerConfig.DATAPACK_ROOT, "data/phantoms/party/high-five-real-party-invitation-v1.xml").toPath()), _socialService, () -> System.currentTimeMillis() / 60000L));
				_populationManager.presence().installExternalBusySource("party", _partyCoordinator::blocksBackground);
				_populationManager.presence().installExternalBusySource("store", _phantomStoreService::blocksDecision);
				_populationManager.presence().installExternalBusySource("action", profileId -> _materializationService.find(profileId).map(materialization -> materialization.admittedActionCount() > 0).orElse(false));
				final var ecologyStore = new PhantomPopulationEcologyStore(productionProfiles);
				if (_settings.ecologyEnabled())
				{
					final File ecologyCatalogFile = new File(ServerConfig.DATAPACK_ROOT, "data/phantoms/population/high-five-ecology-v1.xml");
					final PhantomPopulationEcologyCatalog ecologyCatalog = PhantomPopulationEcologyCatalog.load(ecologyCatalogFile.toPath(), populationCatalog, Objects.requireNonNull(socialCatalog));
					_populationEcology = new PhantomPopulationEcologyService(
						ecologyCatalog,
						populationCatalog,
						ecologyStore,
						_historicalBackgroundService,
						_materializationService::hasPhysicalLifetime,
						profileId -> ecologySafetyBlock(profileId, productionGoals),
						Clock.systemUTC(),
						_settings.populationTimeZone(),
						Preset.valueOf(_settings.ecologyPreset()),
						_settings.ecologyWorldAgeDays(),
						_settings.ecologyArchiveLimit());
					_populationEcology.enablePeriodicDueMode();
					if (_startupPartyRecovery != null) { _populationEcology.holdStartupHistory(); }
					_populationEcology.installMetadataBudget(Math.min(256, _settings.schedulerProfilesPerPulse()));
					if (_metadataObserverForTesting != null) { _populationEcology.installMetadataObserver(_metadataObserverForTesting); }
					_populationEcology.installDemandPump(_settings.schedulerPulseMillis(), () -> System.nanoTime() / 1_000_000L, (wake, delay) ->
					{
						final var future = org.l2jmobius.commons.threads.ThreadPool.schedule(wake, delay);
						if (future == null) { throw new java.util.concurrent.RejectedExecutionException("ecology.wake_rejected"); }
						return () -> future.cancel(false);
					});
					_populationManager.installEcology(_populationEcology);
					_socialService.installPersonalityInitializer(_populationEcology::initialPersonalityTraits);
				}
				final PhantomPopulationEcologyService periodicEcology = _populationEcology;
				if (periodicEcology != null)
				{
					periodicEcology.installMaterializationDemand(profileId -> hasAcceptedNativeJourney(profileId) || backgroundSupplyAssessment(profileId) || currentPhysicalDemand(profileId) != null || currentBackgroundMaterializationDemand(profileId) || _populationManager.presence().isOnline(profileId) && _humanLocality.isCurrentLocal(profileId));
				}
				_humanLocality.installPreparationDemand((facts, slots) ->
				{
					_populationManager.updateMaterializationDemand(facts);
					final var page = _populationManager.readyProfileIdsAfter(_physicalPreparationCursor, 16);
					_physicalPreparationCursor = page.isEmpty() ? 0 : page.getLast();
					publishAmbientTargets(page);
					if (periodicEcology != null) { periodicEcology.updateMaterializationDemand(withCurrentMaterializationDemands(facts.stream().filter(fact -> localityPreparationCandidate(_populationManager, fact.profileId())).toList(), page), slots); }
				}, () ->
				{
					final var capacity = _materializationService.snapshot();
					final long soft = capacity.materializations().stream().filter(entry -> entry.worldPresent() && (_materializationRetention != null) && _materializationRetention.observe(entry.profileId()).reclaimable()).count();
					return Math.min(8, capacity.availablePermits() + Math.toIntExact(soft));
				});
				_reconcileMaterializationActivity.installPopulationReadiness(_populationManager.presence(), _humanLocality, periodicEcology,
					profileId -> testRosterAllows(profileId) && hasAcceptedNativeJourney(profileId),
					profileId -> testRosterAllows(profileId) && _populationManager.admissionProfile(profileId).map(profile -> profile.admitted()).orElse(false),
					profileId -> testRosterAllows(profileId) && currentBackgroundMaterializationDemand(profileId), this::backgroundSupplyAssessment);
				_reconcileMaterializationActivity.installPhysicalDemand(this::currentPhysicalDemand);
				_materializationRetention = new PhantomMaterializationRetentionPolicy(this::retentionFacts, System::nanoTime, 60_000);
				_offscreenObservers = new PhantomOffscreenObserverAdmission(_materializationRetention, System::nanoTime);
				_materializationService.installSoftCleanupAdmission(this::softCleanupHumanAbsent);
				_backgroundService.installNativeContextDemand(this::nativeContextDemand);
				_backgroundService.installRecoveryReadmission(this::allowsRecoveryReadmission);
				_populationManager.installRetirementProtection(profileId -> physicalScoutReserved(profileId) || _materializationRetention.observe(profileId).hard() || partyRetainsNativeLifetime(profileId) || ((_partyCoordinator != null) && (_partyCoordinator.committed(profileId) || _partyCoordinator.blocksBackground(profileId))) || ((_phantomStoreService != null) && _phantomStoreService.blocksDecision(profileId)) || ((_economyReservations != null) && _economyReservations.findActive(profileId).isPresent()));
				_reconcileMaterializationActivity.installRetention(profileId -> (_scheduler.snapshot().state() == PhantomScheduler.SchedulerState.RUNNING)
					&& (_phantomStoreService.blocksDecision(profileId) || _materializationRetention.observe(profileId).retained()));
				final java.util.function.LongPredicate historicalReclaimEligible = id -> testRosterAllows(id) && !physicalScoutReserved(id) && !logicalDraining(id)
					&& _populationManager.find(id).filter(entry -> entry.state().state() == org.l2jmobius.gameserver.phantoms.population.PhantomPopulationState.State.READY).isPresent();
				final java.util.function.LongPredicate historicalReclaimDemand = id -> id > 0 && historicalReclaimEligible.test(id) && _materializationService.hasHistoricalCapacityDemand(id);
				_reconcileMaterializationActivity.installSoftReclamationEpochs(requestingProfileId ->
				{
					final boolean historical = historicalReclaimDemand.test(requestingProfileId);
					if (!historical && !_humanLocality.isLocal(requestingProfileId) && !hasAcceptedNativeJourney(requestingProfileId)
						&& !_reconcileMaterializationActivity.farmCapacityWait(requestingProfileId))
					{
						return org.l2jmobius.gameserver.phantoms.activity.PhantomActivityMaterializationPort.SoftReclaimSelection.none();
					}
					final var snapshot = _materializationService.snapshot();
					if (!historical && snapshot.availablePermits() != 0) { return org.l2jmobius.gameserver.phantoms.activity.PhantomActivityMaterializationPort.SoftReclaimSelection.none(); }
					final long selected = _materializationRetention.oldestSoft(snapshot.materializations().stream()
						.filter(entry -> entry.worldPresent() && entry.profileId() < PhantomMaterializationService.dedicatedScoutKey(1)
							&& (!historical || !physicalScoutReserved(entry.profileId()) && _scheduler.softReclamationReady(entry.profileId()))
							&& safeSoftReclamation(entry.profileId(), productionGoals)).map(entry -> entry.profileId()).toList());
					return snapshot.materializations().stream().filter(entry -> entry.profileId() == selected).findFirst()
						.map(entry -> new org.l2jmobius.gameserver.phantoms.activity.PhantomActivityMaterializationPort.SoftReclaimSelection(entry.profileId(), entry.materializedAtNanos()))
						.orElseGet(org.l2jmobius.gameserver.phantoms.activity.PhantomActivityMaterializationPort.SoftReclaimSelection::none);
				}, profileId -> profileId < PhantomMaterializationService.dedicatedScoutKey(1) && !physicalScoutReserved(profileId) && safeSoftReclamation(profileId, productionGoals),
					requestingProfileId -> _humanLocality.isCurrentLocal(requestingProfileId) || hasAcceptedNativeJourney(requestingProfileId), historicalReclaimDemand);
				_backgroundService.installPeriodicFarm(profileId ->
				{
					if (periodicEcology == null)
					{
						return PhantomBackgroundService.OperationResult.retry("ecology.disabled");
					}
					final var due = periodicEcology.requestBackgroundDue(profileId);
					if (!due.complete())
					{
						return PhantomBackgroundService.OperationResult.retry(due.reason());
					}
					return due.advancedIntervals() > 0 ? new PhantomBackgroundService.OperationResult(PhantomBackgroundService.OperationStatus.SUCCESS, due.reason(), 0, due.advancedIntervals() * 60_000L, false) : PhantomBackgroundService.OperationResult.idempotent(due.reason());
				});
				final PhantomPvpPolicy pvpPolicy = PhantomPvpPolicy.load(new File(ServerConfig.DATAPACK_ROOT, "data/phantoms/pvp/pvp-policy-v1.xml").toPath());
				final var clanBackend = new L2jPhantomClanBackend(productionProfiles, _materializationService, _socialService, pvpPolicy, socialAffiliations, (profileId, player) ->
				{
					if (_supplyJourney == null || _learningJourney == null || _economyReservations == null || _economyReservations.findActive(profileId).isPresent()) { return true; }
					final var root = productionGoals.load(profileId).map(stored -> stored.goal()).orElse(null);
					return _supplyJourney.blocksDiscretionarySpending(profileId, root, player) || root != null && _learningJourney.ownsAutomaticIntent(profileId, root);
				});
				_clanService = new PhantomClanService(productionGoals, new PhantomClanStore(productionProfiles), clanBackend, System::currentTimeMillis);
				if (!_clanService.start())
				{
					throw new IllegalStateException("Phantom clan organization service could not enter the running state.");
				}
				_clanSocialLifecycleObserver = new PhantomClanSocialLifecycleObserver(productionProfiles, _socialService);
				if (!_clanSocialLifecycleObserver.install())
				{
					throw new IllegalStateException("Phantom clan social lifecycle observer could not be installed.");
				}
				final PhantomClanDecision clanDecision = new PhantomClanDecision(_clanService);
				final PhantomSiegeCatalog siegeCatalog = PhantomSiegeCatalog.load(new File(ServerConfig.DATAPACK_ROOT, "data/phantoms/siege/high-five-siege-v1.xml").toPath());
				siegeCatalog.validateTopologyAnchors(anchorId -> _topologyService.query().findAnchor(anchorId).isPresent());
				_siegeService = new PhantomSiegeService(productionGoals, new L2jPhantomSiegeAuthority(productionProfiles, _materializationService, () -> _progressionService.findCatalog().orElse(null)), siegeCatalog, new PhantomSiegeMovementCoordinator(_navigationService, _topologyService, _combatService), _combatService, new PhantomSchedulerRelevanceSignalPort(_scheduler));
				final PhantomSiegeDecision siegeDecision = new PhantomSiegeDecision(_siegeService);
				final PhantomQuestInstanceCatalog questInstanceCatalog = PhantomQuestInstanceCatalog.load(new File(ServerConfig.DATAPACK_ROOT, "data/phantoms/quests/high-five-supported-content-v1.xml").toPath(), ServerConfig.DATAPACK_ROOT.toPath());
				_questInstanceService = new PhantomQuestInstanceService(productionGoals, questInstanceCatalog, questCollectionCatalog, new L2jPhantomQuestInstanceBackend(_materializationService, questInstanceCatalog, _gameKnowledgeService::query), _combatService, _navigationService, _progressionService, new PhantomSchedulerRelevanceSignalPort(_scheduler));
				final PhantomQuestInstanceDecision questInstanceDecision = new PhantomQuestInstanceDecision(_questInstanceService);
				_learningJourney = new L2jPhantomLearningJourney(productionGoals, _materializationService, _progressionService, _navigationService, _gameKnowledgeService::query, profileId -> ((_partyCoordinator == null) || !_partyCoordinator.blocksBackground(profileId)) && ((_phantomStoreService == null) || !_phantomStoreService.blocksDecision(profileId)));
				final java.util.function.BiPredicate<Long, Long> yieldFarm = (profileId, deadline) -> _visibleAutoPlay.yieldAfterCurrentTarget(profileId, deadline) && _visibleFarmTravel.yieldForPreparation(profileId);
				_learningJourney.enableAutonomous(productionProfiles, yieldFarm, _visibleAutoPlay::releasePreparationYield, org.l2jmobius.gameserver.phantoms.progression.PhantomAutonomousLearningPolicy.load(new File(ServerConfig.DATAPACK_ROOT, "data/phantoms/life/high-five-autonomous-learning-v1.xml").toPath()));
				_learningJourney.useCraftRecipeRewards(org.l2jmobius.gameserver.phantoms.progression.PhantomOrdinaryCraftRecipes.load(new File(ServerConfig.DATAPACK_ROOT, org.l2jmobius.gameserver.phantoms.progression.PhantomOrdinaryCraftRecipes.FILE).toPath(), productionProfiles, _materializationService, marketPricingAuthority()));
				_learningJourney.useRelevanceSignals(new PhantomSchedulerRelevanceSignalPort(_scheduler));
				final var autonomousSupplyPolicy = PhantomAutonomousSupplyPolicy.load(new File(ServerConfig.DATAPACK_ROOT, "data/phantoms/life/high-five-autonomous-supply-v1.xml").toPath());
				_supplyJourney = new L2jPhantomSupplyJourney(commerceGoals, productionGoals, _materializationService, _commerceService, _commerceReceiptStore, _navigationService, _gameKnowledgeService::query, travel, profileId -> ((_partyCoordinator == null) || !_partyCoordinator.blocksBackground(profileId)) && ((_phantomStoreService == null) || !_phantomStoreService.blocksDecision(profileId)), yieldFarm,
					(id, root) -> _learningJourney.ownsAutomaticIntent(id, root) || _clanVisit != null && _clanVisit.blocksNewMovement(id),
					autonomousSupplyPolicy);
				_supplyJourney.useNativeResume(productionProfiles, new PhantomSchedulerRelevanceSignalPort(_scheduler));
				_backgroundService.installCommittedFarmObserver((goal, state) ->
				{
					final long id = state.identity().profileId();
					if (backgroundSupplyEligible(id) && _decisionEngine != null && _decisionEngine.currentGoal(id).filter(goal::equals).isPresent())
					{
						_supplyJourney.observeCommittedFarm(goal, state);
					}
				});
				_supplyJourney.useOfflineSupply(_multipartyEconomyService, this::marketPricingAuthority, () -> _offlineMerchantService == null ? java.util.List.of() : _offlineMerchantService.buyOwners());
				_supplyJourney.useEquipment(_progressionService, _questInstanceService::ownsAutonomousIntent);
				_historicalBackgroundService.bindEquipmentMaterialNeed((id, player) -> _supplyJourney.equipmentMaterialNeed(id, player, System.currentTimeMillis()));
				_historicalBackgroundService.bindClanDropNeed((id, player) ->
				{
					final int itemId = _clanService.developmentDropNeed(id, player);
					return itemId > 0 && !clanBackend.mandatoryPreparationPending(id, player) ? itemId : 0;
				});
				_supplyJourney.useGearUpgrades(_economyService);
				_supplyJourney.useInventoryMaintenance(profileId -> (_economyReservations == null) || _economyReservations.findActive(profileId).isEmpty());
				_supplyJourney.useThreatRetreat(_combatService);
				if (_autonomousMarketProducer != null)
				{
					_autonomousMarketProducer.installTravel(_navigationService, travel, _backgroundService, yieldFarm, (profileId, root) ->
					{
						final var entry = _materializationService.find(profileId).orElse(null);
						final var player = entry == null ? null : World.getInstance().getPlayer(entry.characterObjectId());
						return player != null && (org.l2jmobius.gameserver.phantoms.acquisition.PhantomAcquisitionGoalSpec.GOAL_TYPE.equals(root.goalType()) ? org.l2jmobius.gameserver.phantoms.navigation.PhantomNativeTravelActions.ordinary(player) : _historicalBackgroundService.canStartNativeJourney(root, player)) && !_supplyJourney.ownsAutomaticIntent(profileId, root)
						&& !_learningJourney.ownsAutomaticIntent(profileId, root) && !_questInstanceService.ownsAutonomousIntent(profileId, root)
						&& (_clanVisit == null || !_clanVisit.blocksNewMovement(profileId));
					});
				}
				_questInstanceService.enableAutonomous(productionProfiles, _materializationService, yieldFarm,
					profileId -> ((_partyCoordinator == null) || !_partyCoordinator.blocksBackground(profileId)) && ((_phantomStoreService == null) || !_phantomStoreService.blocksDecision(profileId)),
					profileId -> _populationManager.careerArchetype(profileId).orElse(null),
					org.l2jmobius.gameserver.phantoms.questinstance.PhantomAutonomousCareerPolicy.load(new File(ServerConfig.DATAPACK_ROOT, "data/phantoms/life/high-five-autonomous-career-v1.xml").toPath()));
				_questInstanceService.enableAutomaticProfessions(org.l2jmobius.gameserver.phantoms.progression.PhantomAutomaticProfessionPolicy.load(new File(ServerConfig.DATAPACK_ROOT, "data/phantoms/life/high-five-automatic-professions-v1.xml").toPath()));
				_learningJourney.requireField(_historicalBackgroundService::canStartNativeJourney);
				_learningJourney.useExecutionOwnership(this::soloExecution);
				_supplyJourney.useExecutionOwnership(this::soloExecution);
				_questInstanceService.useExecutionOwnership(this::soloExecution);
				_supplyJourney.requireField(_historicalBackgroundService::canStartNativeJourney);
				_supplyJourney.deferOptionalWhen((id, root) -> _logicalParties != null && _logicalParties.knownGroupFor(id)
					.map(row -> row.group().defersOptionalSupply(id, root.goalId(), root.revision(), System.currentTimeMillis())).orElse(false)
					|| partyNativeLifetimePermission(id, root, false) && !partyNativeLifetimePermission(id, root, true));
				_questInstanceService.requireField(_historicalBackgroundService::canStartNativeJourney);
				_questInstanceService.deferAutonomousWhen((profileId, root) -> _supplyJourney.ownsAutomaticIntent(profileId, root) || _learningJourney.ownsAutomaticIntent(profileId, root)
					|| _clanVisit != null && _clanVisit.blocksNewMovement(profileId));
				_questInstanceService.useFieldReturn((context, intent) -> _learningJourney.returnCareerToField(context.profileId(), context.goal(), intent, context.cancellationToken(), context.logicalNowNanos()), _learningJourney::suspendCareerReturn);
				_learningJourney.deferAutomaticWhen((profileId, root) -> _supplyJourney.needsRequiredPreparationOrOwns(profileId, root) || _questInstanceService.ownsAutonomousIntent(profileId, root)
					|| _clanVisit != null && _clanVisit.blocksNewMovement(profileId));
				_clanVisit = new org.l2jmobius.gameserver.phantoms.clan.PhantomClanVisit(_clanService, _materializationService, _navigationService, travel, _gameKnowledgeService.query(),
					yieldFarm, _visibleAutoPlay::releasePreparationYield,
					id -> soloExecution(id) && autonomousClanOrdinary(id) && !_partyCoordinator.blocksBackground(id) && !_phantomStoreService.blocksDecision(id) && !pvpHoldsOrdinaryFarm(id),
					(id, root) -> _decisionEngine != null && _decisionEngine.currentGoal(id).filter(root::equals).isPresent(),
					(id, root) -> _supplyJourney.ownsAutomaticIntent(id, root) || _learningJourney.ownsAutomaticIntent(id, root) || _questInstanceService.ownsAutonomousIntent(id, root)
						|| _autonomousMarketProducer != null && _autonomousMarketProducer.ownsRestJourney(id, root),
					_historicalBackgroundService::canStartNativeJourney);
				_clanService.bindAutonomousVisits(_clanVisit::offer);
				clanBackend.bindPersonalSupply(autonomousSupplyPolicy.minimumAdenaReserve(),
					(id, player) -> _supplyJourney.equipmentMaterialNeed(id, player, System.currentTimeMillis()));
				clanBackend.bindDevelopmentPurchaseReserve((id, player) ->
					soloExecution(id) && autonomousClanOrdinary(id) && !_partyCoordinator.blocksBackground(id) && !_phantomStoreService.blocksDecision(id)
						&& !_clanVisit.blocksNewMovement(id) && !pvpHoldsOrdinaryFarm(id) ? autonomousSupplyPolicy.minimumAdenaReserve() : -1);
				supplyLifecycleBridge.install(org.l2jmobius.gameserver.phantoms.player.PhantomMaterializationLifecyclePort.chain(_clanVisit,
					org.l2jmobius.gameserver.phantoms.player.PhantomMaterializationLifecyclePort.chain(_supplyJourney,
						org.l2jmobius.gameserver.phantoms.player.PhantomMaterializationLifecyclePort.chain(_learningJourney, _questInstanceService))));
				if (!_questInstanceService.start()) { throw new IllegalStateException("Phantom quest and instance service could not enter the running state."); }
				if (!_learningJourney.start()) { throw new IllegalStateException("Phantom learning journey could not enter the running state."); }
				if (!_supplyJourney.start()) { throw new IllegalStateException("Phantom supply journey could not enter the running state."); }
				// A fresh native supply proposal must reach Decision before the accepted-owner contract can exist.
				_historicalBackgroundService.bindSupportRendezvous(_partyCoordinator::supportRendezvousPreparation, _partyCoordinator::supportRendezvousTravel);
				_historicalBackgroundService.bindPartyNativeLifetime(this::partyRetainsNativeLifetime, this::partyPermitsCommittedNativeDecision,
					(id, root) -> _partyCoordinator.retainsFarmJourney(id, root)
						|| partyNativeLifetimePermission(id, root, false) && !partyNativeLifetimePermission(id, root, true), _partyCoordinator::rendezvousTravelDecision);
				_historicalBackgroundService.bindVisibleIntent((profileId, root) -> _questInstanceService.permitsAutonomousVisibleDecision(profileId, root) || _learningJourney.permitsAutomaticVisibleDecision(profileId, root) || _supplyJourney.ownsAutomaticIntent(profileId, root) || _supplyJourney.needsOrOwns(profileId, root) || _partyCoordinator.supportRendezvousTravel(profileId, root) || _clanVisit.offers(profileId, root));
				_historicalBackgroundService.bindAcceptedIntent((profileId, root) -> _questInstanceService.ownsAutonomousIntent(profileId, root) || _learningJourney.protectsAutomaticRoot(profileId, root) || _supplyJourney.ownsAutomaticIntent(profileId, root) || _autonomousMarketProducer != null && _autonomousMarketProducer.ownsRestJourney(profileId, root) || _clanVisit.owns(profileId, root));
				final PhantomFarmingPolicy farmingPolicy = PhantomFarmingPolicy.load(new File(ServerConfig.DATAPACK_ROOT, "data/phantoms/farming/high-five-farming-conflict-v1.xml").toPath());
				_farmingService = new PhantomFarmingService(farmingPolicy, new PhantomFarmingStore(productionProfiles), _acquisitionService, _topologyService, _partyCoordinator, _socialService, _settings.maxScheduledPhantomProfiles());
				if (!_farmingService.start())
				{
					throw new IllegalStateException("Phantom farming conflict service could not enter the running state.");
				}
				PhantomFarmingConflictPort.install(_farmingService);
				final PhantomFarmingDecision farmingDecision = new PhantomFarmingDecision(_farmingService);
				final L2jPhantomRiftBackend riftBackend = new L2jPhantomRiftBackend(partyBackend, productionProfiles, _materializationService, _progressionService, commerceCatalog.catalog(), _socialService);
				final PhantomRiftCatalog riftCatalog = PhantomRiftCatalog.load(new File(ServerConfig.DATAPACK_ROOT, "data/DimensionalRift.xml").toPath(), riftBackend);
				final PhantomRiftPolicy riftPolicy = PhantomRiftPolicy.load(new File(ServerConfig.DATAPACK_ROOT, "data/phantoms/rift/high-five-rift-policy-v1.xml").toPath(), riftCatalog, partyRoleCatalog);
				final PhantomPartyRoleMatcher riftRoles = new PhantomPartyRoleMatcher(partyRoleCatalog);
				final PhantomRiftReadinessService riftReadiness = new PhantomRiftReadinessService(riftBackend, riftCatalog, riftPolicy, riftRoles);
				final PhantomRiftService riftService = new PhantomRiftService(riftBackend, riftCatalog, riftPolicy, riftReadiness, new PhantomRiftStore(productionProfiles), new L2jPhantomRiftPartyPort(_partyCoordinator), System::currentTimeMillis);
				_partyCoordinator.installManagedInvitationPolicy(PhantomRiftService.GOAL_TYPE, riftService::evaluateManagedInvitation);
				final PhantomRiftDecision riftDecision = new PhantomRiftDecision(riftService);

				final File conversationCatalogFile = new File(ServerConfig.DATAPACK_ROOT, "data/phantoms/conversation/high-five-ru-conversation-v3.xml");
				final File conversationCorpusFile = new File(ServerConfig.DATAPACK_ROOT, "data/phantoms/conversation/high-five-ru-conversation-corpus-v1.tsv");
				final PhantomConversationCatalog conversationCatalog = PhantomConversationCatalog.load(conversationCatalogFile.toPath(), conversationCorpusFile.toPath());
				final File conversationExecutionCatalogFile = new File(ServerConfig.DATAPACK_ROOT, "data/phantoms/conversation/high-five-ru-conversation-execution-v4.xml");
				final PhantomConversationExecutionCatalog conversationExecutionCatalog = PhantomConversationExecutionCatalog.load(conversationExecutionCatalogFile.toPath());
				final PhantomConversationExecutionStore conversationExecutionStore = new PhantomConversationExecutionStore(productionProfiles, conversationExecutionCatalog);
				final PhantomConversationPlanSink.Bridge conversationExecutionSignal = PhantomConversationPlanSink.bridge();
				final PhantomConversationGoalRuntimePort.Bridge conversationGoalRuntime = PhantomConversationGoalRuntimePort.bridge();
				final PhantomHumanizedCatalog humanizedCatalog = PhantomHumanizedCatalog.loadV3(new File(ServerConfig.DATAPACK_ROOT, "data/phantoms").toPath(), _settings.conversation().customPackEnabled());
				if (_settings.conversation().semanticV4Enabled())
				{
					try { _humanizedV4Catalog = PhantomHumanizedV4Catalog.load(new File(ServerConfig.DATAPACK_ROOT, "data/phantoms/semantic/humanized/v4").toPath()); }
					catch (IllegalArgumentException invalidPack) { java.util.logging.Logger.getLogger(PhantomSystem.class.getName()).warning("Phantom Semantic v4 rejected; using the validated v3 catalog."); }
				}
				final PhantomHumanizedConversationService.Settings humanizedSettings = new PhantomHumanizedConversationService.Settings(
					_settings.conversation().humanizedEnabled(),
					PhantomHumanizedCatalog.Register.valueOf(_settings.conversation().register().name()),
					PhantomHumanizedCatalog.ProfanityMode.valueOf(_settings.conversation().profanity().name()),
					PhantomHumanizedCatalog.Variation.valueOf(_settings.conversation().variation().name()),
					_settings.conversation().matureEnabled());
				final PhantomHumanizedConversationService humanizedConversation = new PhantomHumanizedConversationService(humanizedCatalog, PhantomPersonalConversationStore.production(productionProfiles), _socialService, humanizedSettings, _humanizedV4Catalog);
				_humanizedConversationService = humanizedConversation;
				final File clanDirectiveCatalogFile = new File(ServerConfig.DATAPACK_ROOT, "data/phantoms/clan/high-five-clan-directives-v1.xml");
				final PhantomClanDirectiveCatalog clanDirectiveCatalog = PhantomClanDirectiveCatalog.load(clanDirectiveCatalogFile.toPath());
				_clanDirectiveService = new PhantomClanDirectiveService(clanDirectiveCatalog, _materializationService, _socialService, new PhantomSchedulerRelevanceSignalPort(_scheduler));
				if (!_clanDirectiveService.start())
				{
					throw new IllegalStateException("Phantom clan directive service could not enter the running state.");
				}
				_conversationService = new PhantomConversationService(conversationCatalog, new PhantomConversationStore(productionProfiles, conversationExecutionStore), new L2jPhantomConversationContextPort(_materializationService, _topologyService.query()), _semanticUnderstandingService, _socialService, conversationExecutionSignal, PhantomIdentityLeaseRegistry.getInstance(), ChatObservationService.getInstance(), _clanDirectiveService, humanizedConversation);
				_conversationExecutionService = new PhantomConversationExecutionService(conversationExecutionCatalog, conversationExecutionStore, productionGoals, new L2jPhantomConversationExecutionPort(conversationExecutionCatalog, _gameKnowledgeService, _topologyService.query(), _partyCoordinator, _materializationService, ChatObservationService.getInstance(), riftService, _farmingService, _combatService, _socialService, partySupportPolicy), conversationGoalRuntime);
				PartySpeechPack.open(_settings.conversation().partySpeechEnabled(), new File(ServerConfig.DATAPACK_ROOT, "data/phantoms/conversation/speech/party.pws").toPath()).ifPresent(pack ->
				{
					_conversationService.installPartySpeech(new PartySpeechDialogue(pack, new PhantomPartyRoleMatcher(partyRoleCatalog), PartySpeechFacts.live(_materializationService, partyBackend)));
					_conversationExecutionService.installSpeechOwner(_conversationService);
				});
				conversationExecutionSignal.install(_conversationExecutionService);
				if (!_conversationExecutionService.start())
				{
					throw new IllegalStateException("Phantom conversation execution service could not enter the running state.");
				}
				if (!_conversationService.start())
				{
					throw new IllegalStateException("Phantom conversation service could not enter the running state.");
				}
				if (_humanizedV4Catalog != null)
				{
					humanizedConversation.initiatives(new PhantomHumanizedConversationService.InitiativePort()
					{
						@Override
						public java.util.Optional<PhantomHumanizedConversationService.InitiativeContext> context(org.l2jmobius.gameserver.phantoms.social.PhantomSocialModel.SocialEvent event)
						{
							final var acquired = _materializationService.tryAcquireAction(event.ownerProfileId());
							if (acquired.isEmpty()) { return java.util.Optional.empty(); }
							try (var lease = acquired.get())
							{
								final var player = lease.player();
								final String name = player.getAppearance().getVisibleName();
								final var activeClass = player.getPlayerClass();
								final var identity = new PhantomHumanizedCatalog.RuntimeIdentity(event.ownerProfileId(), player.getObjectId(), player.getName(), name, player.getAppearance().isFemale() ? PhantomHumanizedCatalog.Gender.FEMALE : PhantomHumanizedCatalog.Gender.MALE, activeClass.getId(), activeClass.name());
								return java.util.Optional.of(new PhantomHumanizedConversationService.InitiativeContext(name, identity, System.currentTimeMillis() / 60000L));
							}
						}

						@Override
						public boolean submit(org.l2jmobius.gameserver.phantoms.social.PhantomSocialModel.SocialEvent event, PhantomHumanizedConversationService.Decision decision)
						{
							final String planId = org.l2jmobius.gameserver.phantoms.conversation.PhantomConversationModel.sha256("v4.initiative|" + event.ownerProfileId() + '|' + event.eventId());
							final var counterpart = new org.l2jmobius.gameserver.phantoms.decision.PhantomDomainRef(event.subject().kind() == org.l2jmobius.gameserver.phantoms.social.PhantomSocialModel.SubjectKind.PHANTOM_PROFILE ? "profile" : "character.object", Long.toString(event.subject().id()));
							final var entry = new org.l2jmobius.gameserver.phantoms.conversation.PhantomConversationExecutionModel.ExecutionEntry(planId, event.evidenceHash(), org.l2jmobius.gameserver.network.enums.ChatType.WHISPER, counterpart, "social.reply", PhantomHumanizedConversationService.executionStyle(decision.relationshipBand()), decision.text(), null, null, java.util.List.of(), event.happenedEpochMinute(), event.happenedEpochMinute() + 2, org.l2jmobius.gameserver.phantoms.conversation.PhantomConversationExecutionModel.OutboundState.PREPARED, org.l2jmobius.gameserver.phantoms.conversation.PhantomConversationExecutionModel.ActionState.NONE, 0, 0, "execution.prepared", 0, 0, -1);
							final var submitted = _conversationExecutionService.submitOutbound(event.ownerProfileId(), entry);
							return (submitted.status() == PhantomConversationExecutionService.OutboundSubmissionStatus.ACCEPTED) || (submitted.status() == PhantomConversationExecutionService.OutboundSubmissionStatus.IDEMPOTENT);
						}
					});
				}
				final PhantomPvpSocialBridge pvpSocial = new PhantomPvpSocialBridge(_socialService, socialAffiliations, humanizedConversation::onSocialEvent);
				_pvpService = new PhantomPvpService(
					pvpPolicy,
					new PhantomPvpStore(productionProfiles),
					new PhantomPvpContext(pvpPolicy, _combatService, _partyCoordinator, _farmingService, pvpSocial, _materializationService),
					_combatService,
					new PhantomPvpConversationBridge(_conversationExecutionService),
					pvpSocial,
					new PhantomPvpRetreatCoordinator(_navigationService, _topologyService, _combatService),
					org.l2jmobius.gameserver.phantoms.pvp.PhantomKarmaRecoveryPolicy.load(new File(ServerConfig.DATAPACK_ROOT, "data/phantoms/pvp/high-five-karma-recovery-v1.xml").toPath()),
					new org.l2jmobius.gameserver.phantoms.pvp.L2jPhantomKarmaRecoveryContext(_materializationService), this::preparePvpFarmYield);
				if (!_pvpService.start())
				{
					throw new IllegalStateException("Phantom PvP service could not enter the running state.");
				}
				Objects.requireNonNull(pvpLifecycleBridge).install(_pvpService);
				final PhantomPopulationDecision populationDecision = new PhantomPopulationDecision(_populationManager);
				final PhantomPartyDecision partyDecision = new PhantomPartyDecision(_partyCoordinator);
				final PhantomCandidateRegistry candidateRegistry = new PhantomCandidateRegistry();
				final var ordinaryPreference = new org.l2jmobius.gameserver.phantoms.population.PhantomOrdinaryActivityPreference(
					id -> _populationEcology == null ? null : _populationEcology.find(id).orElse(null), socialCatalog, _clanService::developmentFarmPreference);
				_autonomousRaid = new PhantomAutonomousRaid(productionGoals, partyBackend, _raidReadinessService, _raidRecruitmentService,
					id -> autonomousClanOrdinary(id) && !_partyCoordinator.humanExecution(id)
						&& (_partyCoordinator.pendingInvitation(id).isEmpty() || autonomousInvitation(id))
						&& !_phantomStoreService.blocksDecision(id) && !pvpHoldsOrdinaryFarm(id)
						&& _historicalBackgroundService.status(id).filter(history -> history.state().status()
							== org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundCatchupState.Status.COMPLETE).isPresent(),
					this::soloExecution, ordinaryPreference::party, PhantomSystem::observesRaidOpportunity,
					System::currentTimeMillis, () -> NpcConfig.RAID_DISABLE_CURSE, (id, goal) ->
					{
						_raidAttemptService.cancel(id, goal.goalId(), goal.revision(), "raid.expedition.root_closed");
						_raidAssemblyService.cancel(id, goal.goalId(), goal.revision(), "raid.expedition.root_closed");
					}, after -> partyBackend.observedFarmMembers(after, 16), _raidAttemptService::settleClosed, _combatService::hasClaim,
					id -> _raidAttemptService.view(id).filter(attempt -> attempt.status() == PhantomRaidAttemptService.AttemptStatus.LOOT).isPresent());
				raidDecision.installAutonomous(_autonomousRaid);
				_autonomousRaid.installGroupContent((leader, roster) ->
				{
					final var kamaloka = _questInstanceService.discoverKamalokaGroup(leader, roster);
					return kamaloka != null ? kamaloka : org.l2jmobius.gameserver.phantoms.rift.PhantomRiftExpedition.discover(
						riftService, partyBackend, _materializationService, raidRoutes, _combatService,
						() -> _topologyService.query().snapshot().canonicalHash(), leader, roster);
				}, raidTactics);
				productionGoals.installPublicationValidation((id, goal) -> !PhantomAutonomousRaid.isAutonomous(goal) || _autonomousRaid.permitsPublication(id, goal));
				_raidAssemblyService.installAutonomous(_autonomousRaid);
				_raidAttemptService.installAutonomous(_autonomousRaid);
				_partyCoordinator.installRaidHandoff(_autonomousRaid::holds);
				partyBackend.installFarmAccessPolicy(backgroundPlanner::permitsPartyFarmActor);
				farmingDecision.registerCandidates(candidateRegistry);
				acquisitionDecision.registerCandidates(candidateRegistry);
				economyDecision.registerCandidates(candidateRegistry);
				multipartyEconomyDecision.registerCandidates(candidateRegistry);
				commerceDecision.registerCandidates(candidateRegistry);
				backgroundDecision.registerCandidates(candidateRegistry, ordinaryPreference);
				populationDecision.registerCandidates(candidateRegistry);
				partyDecision.registerCandidates(candidateRegistry);
				clanDecision.registerCandidates(candidateRegistry);
				_clanVisit.registerCandidates(candidateRegistry);
				riftDecision.registerCandidates(candidateRegistry);
				raidDecision.registerCandidates(candidateRegistry);
				siegeDecision.registerCandidates(candidateRegistry);
				questInstanceDecision.registerCandidates(candidateRegistry);
				_learningJourney.registerCandidates(candidateRegistry);
				_supplyJourney.registerCandidates(candidateRegistry, ordinaryPreference);
				candidateRegistry.seal();
				final PhantomStepHandlerRegistry handlerRegistry = new PhantomStepHandlerRegistry();
				new PhantomProgressionStepHandlers(_progressionService).register(handlerRegistry);
				new PhantomCombatStepHandlers(_combatService, combatPolicy).register(handlerRegistry);
				farmingDecision.registerHandlers(handlerRegistry);
				acquisitionDecision.registerHandlers(handlerRegistry);
				economyDecision.registerHandlers(handlerRegistry);
				multipartyEconomyDecision.registerHandlers(handlerRegistry);
				commerceDecision.registerHandlers(handlerRegistry);
				backgroundDecision.registerHandlers(handlerRegistry);
				populationDecision.registerHandlers(handlerRegistry);
				partyDecision.registerHandlers(handlerRegistry);
				clanDecision.registerHandlers(handlerRegistry);
				_clanVisit.registerHandlers(handlerRegistry);
				riftDecision.registerHandlers(handlerRegistry);
				raidDecision.registerHandlers(handlerRegistry);
				siegeDecision.registerHandlers(handlerRegistry);
				questInstanceDecision.registerHandlers(handlerRegistry);
				_learningJourney.registerHandlers(handlerRegistry);
				_supplyJourney.registerHandlers(handlerRegistry);
				handlerRegistry.seal();
				_decisionEngine = new PhantomDecisionEngine(productionGoals, candidateRegistry, handlerRegistry, _metrics, _settings.maxScheduledPhantomProfiles(), _settings.diagnosticsEnabled() ? _selectedDecisionTrace : null, new org.l2jmobius.gameserver.phantoms.decision.PhantomDecisionEngine.DecisionAdmission()
				{
					@Override public boolean permits(long id) { return _executionDecisions != null && _executionDecisions.permits(id); }
					@Override public boolean permitsCandidate(long id, String key) { return _executionDecisions != null && _executionDecisions.permitsCandidate(id, key); }
					@Override public org.l2jmobius.gameserver.phantoms.decision.PhantomDecisionEngine.AdmissionLease tryAcquire(long id) { return _executionDecisions == null ? null : _executionDecisions.tryAcquire(id); }
				});
				_executionPartyBackend = partyBackend;
				_decisionEngine.installExecutionHandoff(_executionHandoffs, _executionAdmission, java.util.Map.of("execution.solo", executionOwner(false), "execution.party", executionOwner(true)));
				_executionControl = new org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionControlPort(_decisionEngine, _executionHandoffs, _executionAdmission, _settings.maxScheduledPhantomProfiles(),
					this::desiredExecutionOwner, this::executionRecoveryDemand, id -> productionGoals.load(id).map(stored -> stored.goal()).orElse(null),
					(id, owner) -> !physicalScoutReserved(id) && !awaitingLogicalPartyStore(id) && (owner.equals(org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionHandoff.solo(id)) || !logicalDraining(id)) && _historicalBackgroundService.permitsDecision(id) && ((_phantomStoreService == null) || !_phantomStoreService.blocksDecision(id))
						&& (owner.equals(org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionHandoff.solo(id)) || owner.equals(executionPartyOwner(id))),
					(id, key) -> soloExecution(id) || PhantomBackgroundGoalSpec.CANDIDATE_KEY.equals(key), System::currentTimeMillis,
					(id, failure) -> System.getLogger(PhantomSystem.class.getName()).log(System.Logger.Level.WARNING, "execution.handoff profile=" + id + " reason=" + failure.getClass().getSimpleName() + ":" + failure.getMessage()));
				_executionControl.installTransitionTrace((id, previous, requested, reason) ->
				{
					final var group = _logicalParties.knownGroupFor(id).map(row -> row.group()).orElse(null);
					if (group != null)
					{
						final long epoch = _materializationService.find(id).map(entry -> entry.materializedAtNanos()).orElse(0L);
						tracePartyOwner("PARTY_EXECUTION_REQUEST", id, group, epoch, previous.toString(), requested.toString(), reason);
					}
				});
				_partyCoordinator.installFarmJourneyExecutionOwner(_executionControl::owner);
				_materializationService.installDematerializationTrace((entry, reason) ->
				{
					final long id = entry.profileId();
					final var group = _logicalParties.knownGroupFor(id).map(row -> row.group()).orElse(null);
					if (group != null)
					{
						tracePartyOwner("PARTY_DEMATERIALIZE_REQUEST", id, group, entry.materializedAtNanos(),
							String.valueOf(_executionControl.owner(id)), "NATIVE_STORE", reason);
					}
				});
				_executionDecisions = _executionControl.decisionAdmission();
				_executionControl.installGoalPublications(productionGoals);
				_historicalBackgroundService.bindInitialPlanningExecution(_executionAdmission, _executionControl::owner);
				_historicalBackgroundService.bindAuthorityRefreshBoundary((id, work) ->
				{
					final var owner = _executionControl.ensure(id);
					final var prepared = owner == null ? null : _executionAdmission.prepareAuthority(id, work);
					return prepared == null ? PhantomHistoricalBackgroundService.Result.rejected(PhantomHistoricalBackgroundService.ResultStatusCode.RETRY, "catchup.authority.execution_busy", _historicalBackgroundService.status(id).orElse(null)) : prepared;
				});
				productionLifecycle.install(_executionControl.materializationLifecycle(completeProductionLife, id ->
				{
					final var prepared = _historicalBackgroundService.prepareCurrentAuthority(id);
					return prepared.successful() ? "" : prepared.reason();
				}));
				_decisionEngine.start();
				conversationGoalRuntime.install(PhantomConversationGoalRuntimePort.decisionEngine(_decisionEngine));
				_populationManager.installDecisionEngine(_decisionEngine, id ->
				{
					_executionControl.watchBootstrap(id);
					return _executionControl.owner(id) != null;
				});
				final var controlPorts = new java.util.ArrayList<org.l2jmobius.gameserver.phantoms.activity.PhantomSchedulerControlPort>(java.util.List.of(_executionControl,
					executionControl(_populationManager, org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionHandoff::solo), executionControl(_partyCoordinator, this::partyExecutionScope),
					executionControl(_conversationService, org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionHandoff::solo), executionControl(_conversationExecutionService, org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionHandoff::solo),
					executionControl(_pvpService, this::partyExecutionScope)));
				final var autonomousFarm = new PhantomAutonomousFarmParty(_partyCoordinator, partyBackend, productionGoals, partyRoleCatalog, System::nanoTime, _supplyJourney::blocksAutonomousParty, _visibleFarmTravel::observeArrival,
						_settings.partySeeking(), new PhantomAutonomousFarmParty.RendezvousPreparation()
						{
							@Override
							public PhantomAutonomousFarmParty.SourcePreview preview(MemberRef actor, long epoch, PhantomGoal root)
							{ return _historicalBackgroundService.previewVisibleRendezvous(actor, epoch, root, _decisionEngine); }
							@Override
							public boolean prepare(long id, PhantomGoal root, PhantomDomainRef source, long expiry, java.util.function.BooleanSupplier current)
							{ return _historicalBackgroundService.prepareVisibleRendezvous(id, _decisionEngine, root, source, expiry, current); }
							@Override
							public boolean unusable(MemberRef actor, long epoch, PhantomGoal root)
							{
								final var failure = _visibleFarmTravel.lastFailure(actor.profileId());
								return failure != null && (failure.disposition() == PhantomVisibleFarmTravel.Disposition.ROUTE_UNUSABLE || failure.disposition() == PhantomVisibleFarmTravel.Disposition.INDETERMINATE_ROUTE)
									&& failure.goalId() == root.goalId() && failure.revision() == root.revision()
									&& failure.objectId() == actor.characterObjectId() && failure.epoch() == epoch;
								}
							@Override
							public java.util.Optional<org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPoint> nativePartyDestination(PhantomGoal root)
							{
								return nativePartyDestination(root.selectedAnchor());
							}
							@Override
							public boolean requiresArrivalBeforeFormation(PhantomDomainRef source)
							{ return backgroundPlanner.conditionalPartySource(source); }
							@Override
							public boolean retainsArrivalAccess(MemberRef actor, PhantomDomainRef source)
							{
								final var player = World.getInstance().getPlayer(actor.characterObjectId());
								return player != null && backgroundPlanner.permitsPartyFarmActor(source, player);
							}
							@Override
							public java.util.Optional<org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPoint> nativePartyDestination(PhantomDomainRef anchor)
							{
								return anchor == null ? java.util.Optional.empty() : farmRouteAnchor.apply(anchor.key());
							}
							@Override
							public boolean yieldForNativeParty(MemberRef actor, long epoch, PhantomGoal root, java.util.function.BooleanSupplier current)
							{
								final long id = actor.profileId();
								final var owner = executionPartyOwner(id);
								return current.getAsBoolean() && owner != null && _executionAdmission.permits(id, owner)
									&& productionGoals.publication(id).filter(publication -> publication.state().status()
										== org.l2jmobius.gameserver.phantoms.decision.PhantomGoalPublication.Status.PENDING).isEmpty()
									&& !_backgroundService.hasVisibleOwnedStorePending(id, root)
									&& _visibleFarmTravel.stopForRecovery(actor.profileId(), root, actor.characterObjectId(), epoch) && current.getAsBoolean();
							}
						}, System::currentTimeMillis);
				autonomousFarm.installExecutionOwnership((id, group) ->
				{
					final var owner = _executionControl.owner(id);
					return owner == null || owner.equals(new PhantomDomainRef("execution.party", group.groupId() + "." + group.generation()));
				});
				autonomousFarm.installRaidHandoff(_autonomousRaid::holds);
				autonomousFarm.installTerminalHandoff(_executionControl::wake);
				autonomousFarm.installSoloRecovery(id ->
				{
					final var row = _executionHandoffs.load(id).orElse(null);
					return row != null && row.state().owner().equals(org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionHandoff.solo(id))
						&& row.state().phase() == org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionHandoff.Phase.ACTIVE && !row.state().dependencies().isEmpty()
						&& _executionAdmission.current(id, row.component().rowVersion(), row.state());
				});
				autonomousFarm.installActivityRevision(new org.l2jmobius.gameserver.phantoms.party.PhantomLogicalPartyCoordinator.ActivityRevision()
				{
					@Override public org.l2jmobius.gameserver.phantoms.party.PhantomLogicalPartyCoordinator.ActivityPlan plan(org.l2jmobius.gameserver.phantoms.party.PhantomLogicalParty group, long now)
					{
						for (var member : group.members())
						{
							final var execution = _executionHandoffs.load(member.profileId()).orElseThrow().state();
							if (!execution.owner().equals(org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionHandoff.solo(member.profileId()))
								|| execution.phase() != org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionHandoff.Phase.ACTIVE || execution.dependencies().isEmpty())
							{ _executionControl.wake(member.profileId()); throw new java.util.ConcurrentModificationException("Activity waits for old owner release."); }
						}
						return _historicalBackgroundService.planLogicalActivity(group, now, partyBackend::permitsObservedFarmOpening);
					}
					@Override public void publish(org.l2jmobius.gameserver.phantoms.party.PhantomLogicalParty.ActivityRoot plan)
					{
						final var current = productionGoals.load(plan.profileId()).orElse(null);
						if (current != null && current.goal().equals(plan.goal())) { return; }
						try { productionGoals.requestPublication(plan.profileId(), plan.beforeGoalVersion(), plan.goal(), java.util.List.of(plan.history())); }
						catch (java.util.ConcurrentModificationException recoveryPending) { _executionControl.wake(plan.profileId()); }
					}
				});
				final java.util.function.BiFunction<Long, Integer, java.util.List<PhantomPopulationStore.ManagedSnapshot>> managedPartyPage = populationStore::loadManagedAfter;
				final java.util.function.BiFunction<java.util.List<PhantomPopulationStore.ManagedSnapshot>, Boolean, PhantomAutonomousFarmParty.LogicalPage> logicalPage = (page, beforeRegistration) ->
				{
					final var candidates = new java.util.ArrayList<org.l2jmobius.gameserver.phantoms.party.PhantomLogicalPartyCoordinator.Candidate>();
					for (var entry : page)
					{
						final long id = entry.profile().profileId();
						final var population = entry.state();
						if (population.state() != org.l2jmobius.gameserver.phantoms.population.PhantomPopulationState.State.READY) { continue; }
						final var guards = new java.util.ArrayList<org.l2jmobius.gameserver.phantoms.profile.PhantomProfileComponent>();
						guards.add(entry.component());
						if (beforeRegistration && _settings.ecologyEnabled())
						{
							final var ecology = ecologyStore.load(id).orElse(null);
							if (ecology != null && ecology.state().disposition() != PhantomPopulationEcologyState.Disposition.MANAGED) { continue; }
							if (ecology != null)
							{
								final var row = productionProfiles.findComponent(id, PhantomPopulationEcologyState.COMPONENT_TYPE).filter(value -> value.rowVersion() == ecology.rowVersion());
								if (row.isEmpty()) { continue; }
								guards.add(row.get());
							}
						}
						final java.util.function.BooleanSupplier eligible = () ->
						{
							if (populationCatalog.evaluate(population.scheduleTemplate(), java.time.Instant.now(), _settings.populationTimeZone(), population.schedulePhaseMinutes()).state() == PhantomActivityState.SLEEPING)
							{ return false; }
							final var presence = _populationManager.presence();
							return beforeRegistration ? _materializationService.find(id).isEmpty() && "none".equals(presence.busyReasonBeforeRegistration(id))
								: _populationManager.admissionProfile(id).filter(fact -> fact.calendarOnline() && fact.populationState() == org.l2jmobius.gameserver.phantoms.population.PhantomPopulationState.State.READY).isPresent()
									&& "none".equals(presence.busyReason(id));
						};
						final var candidate = _historicalBackgroundService.previewLogicalRendezvous(id, _decisionEngine, eligible, guards, ordinaryPreference.party(id));
						if (candidate != null) { candidates.add(candidate); }
					}
					return new PhantomAutonomousFarmParty.LogicalPage(candidates, page.isEmpty() ? 0 : page.getLast().profile().profileId());
				};
				autonomousFarm.installLogicalParty(_logicalParties, (after, limit) -> logicalPage.apply(managedPartyPage.apply(after, limit), false), this::requestLogicalWake, group -> !logicalGroupMayDrain(group));
				autonomousFarm.installExpeditionFormation(_autonomousRaid::permitsPartyFormation);
				_autonomousRaid.installEarlyParty((roster, now) ->
				{
					final var candidates = new java.util.ArrayList<PhantomLogicalPartyCoordinator.Candidate>(roster.size());
					for (var expected : roster)
					{
						final long id = expected.actor().profileId();
						if (!autonomousClanOrdinary(id)) { return java.util.Optional.empty(); }
						final var entry = populationStore.reload(id);
						final var ecology = productionProfiles.findComponent(id, PhantomPopulationEcologyState.COMPONENT_TYPE).orElse(null);
						if (entry.state().state() != org.l2jmobius.gameserver.phantoms.population.PhantomPopulationState.State.READY || ecology == null)
						{ return java.util.Optional.empty(); }
						final var candidate = _historicalBackgroundService.previewExpeditionRendezvous(expected, _decisionEngine,
							() -> autonomousClanOrdinary(id) && _populationManager.presence().permitsOrdinaryFarm(id),
							java.util.List.of(entry.component(), ecology), ordinaryPreference.party(id));
						if (candidate == null) { return java.util.Optional.empty(); }
						candidates.add(candidate);
					}
					final var reserved = autonomousFarm.reserveExpeditionParty(candidates, now);
					reserved.ifPresent(group -> group.members().forEach(member -> _executionControl.wake(member.profileId())));
					return reserved;
				}, autonomousFarm::confirmedExpeditionParty);
				_autonomousRaid.installReturn(_raidAttemptService::expeditionSettled, group ->
				{
					autonomousFarm.requestExpeditionDrain(group);
					return _logicalParties.groupFor(group.leaderProfileId()).map(row -> row.group())
						.filter(current -> current.groupId().equals(group.groupId()) && current.generation() == group.generation()).isEmpty();
				});
				_historicalBackgroundService.bindLogicalGroups(id -> _logicalParties.knownGroupFor(id).map(row -> row.group()), id -> _logicalParties.groupFor(id));
				_historicalBackgroundService.bindLogicalNativeDemand(id -> currentPhysicalDemand(id) != null);
				_historicalBackgroundService.bindNativeStatsAdmission((id, position) ->
				{
					final var profile = _populationManager.admissionProfile(id).orElse(null);
					if (profile == null || profile.populationState() != org.l2jmobius.gameserver.phantoms.population.PhantomPopulationState.State.READY
						|| physicalScoutReserved(id) || !soloExecution(id) || _humanLocality.hasPhysicalDemand(id) || hasAcceptedNativeJourney(id)
						|| _phantomStoreService != null && _phantomStoreService.blocksDecision(id) || _partyCoordinator != null && _partyCoordinator.blocksBackground(id)
						|| backgroundSupplyAssessment(id) || partyRetainsNativeLifetime(id) || pvpHoldsOrdinaryFarm(id)) { return false; }
					final var point = new PhantomTopologyPoint(position.x(), position.y(), position.z(), position.instanceId());
					return offscreenObserverAdmission(id, point, point, position.instanceId()).code() == PhantomOffscreenObserverAdmission.Code.ALLOW;
				});
				_visibleFarmTravel.bindGroupTravelSafety((id, root) -> _logicalParties.knownGroupFor(id)
					.map(row -> row.group().assemblyPending(id, root.goalId(), root.revision(), System.currentTimeMillis())).orElse(false));
				controlPorts.add(executionControl(new PhantomCompositeSchedulerControlPort(java.util.List.of(_questInstanceService, _learningJourney, _supplyJourney, _clanVisit)), org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionHandoff::solo));
				controlPorts.add(executionControl(autonomousFarm, this::expeditionPartyCompletionOwner));
				controlPorts.add(executionControl(_autonomousRaid, _executionControl::owner));
				if (_humanizedV4Catalog != null) { controlPorts.add(executionControl(humanizedConversation, org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionHandoff::solo)); }
				if (_autonomousMarketProducer != null)
				{
					controlPorts.add(executionControl(_autonomousMarketProducer, org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionHandoff::solo));
				}
				if (_offlineMerchantService != null) { controlPorts.add(executionControl(_offlineMerchantService, org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionHandoff::solo)); }
				_physicalGeoScouts = _navigationService.installPhysicalScout(policy ->
				{
					if (policy.mode() == org.l2jmobius.gameserver.phantoms.navigation.PhantomPhysicalGeoScout.Mode.DEDICATED
						&& policy.schedule() == org.l2jmobius.gameserver.phantoms.navigation.PhantomPhysicalGeoScout.Schedule.ALWAYS)
					{
						_materializationService.installDedicatedReservation(policy.count(), physicalTarget());
					}
					return new org.l2jmobius.gameserver.phantoms.navigation.PhantomPhysicalGeoScout(
						policy, _scheduler, _materializationService, _executionAdmission, _navigationService, _populationManager,
						id -> physicalScoutEligible(id, productionGoals, true), id -> physicalScoutEligible(id, productionGoals, false),
						this::physicalScoutSpareSlots, periodicEcology, this::physicalTarget);
				});
				if (_physicalGeoScouts != null)
				{
					if (!_physicalGeoScouts.dedicated())
					{
						_materializationService.installPopulationAdmission(_populationManager::tryBeginPhysicalAdmission);
						_reconcileMaterializationActivity.installScoutAdmission(id -> physicalScoutEligible(id, productionGoals, true));
					}
					controlPorts.add(_physicalGeoScouts);
				}
				if (!_scheduler.installControlPort(executionControlChain(controlPorts)))
				{
					throw new IllegalStateException("Population control port could not be installed before scheduler start.");
				}
				if (!_scheduler.installLocalControlPort(() ->
				{
					_humanLocality.onPulse();
					final long now = System.nanoTime();
					if (now >= _nextRetentionRefreshNanos)
					{
						_nextRetentionRefreshNanos = now + 1_000_000_000L;
						_materializationRetention.refresh(_materializationService.list().stream().filter(entry -> entry.worldPresent()).map(entry -> entry.profileId()).toList());
						final long waiter = _materializationService.historicalCapacityWaiter(historicalReclaimEligible);
						_materializationService.reportHistoricalCapacity(waiter, waiter > 0 && _scheduler.requestSoftReclamation(waiter));
						for (var entry : _materializationService.list())
						{
							if (entry.worldPresent() && logicalDraining(entry.profileId()) && safeSoftReclamation(entry.profileId(), productionGoals))
							{ _scheduler.requestIdleRetirement(entry.profileId(), entry.materializedAtNanos()); }
						}
						if (_settings.materializationBurstSlots() > 0)
						{
							int admitted = 0;
							for (var entry : _materializationService.list())
							{
								if (entry.worldPresent() && !_materializationRetention.observe(entry.profileId()).retained() && safeSoftReclamation(entry.profileId(), productionGoals)
									&& _scheduler.requestIdleRetirement(entry.profileId(), entry.materializedAtNanos()) && ++admitted >= 8) { break; }
							}
						}
					}
				}))
				{
					throw new IllegalStateException("Human-local control port could not be installed before scheduler start.");
				}
				productionWorkSink.install(item ->
				{
					if (!testRosterAllows(item.profileId()) || physicalScoutReserved(item.profileId())
						|| _populationManager.find(item.profileId()).filter(entry -> entry.state().state() == org.l2jmobius.gameserver.phantoms.population.PhantomPopulationState.State.INCONSISTENT).isPresent()) { return; }
					_executionControl.watch(item.profileId());
					// Party-to-Solo execution transfer does not mean the former native member was stored.
					if (awaitingLogicalPartyStore(item.profileId())) { return; }
					if (!_historicalBackgroundService.prepareCurrentAuthority(item.profileId()).successful()) { return; }
					try (var execution = _executionControl.acquire(item.profileId()))
					{
						if (execution == null) { return; }
						try (var context = execution.enterScope())
						{
							_autonomousRaid.consider(item.profileId());
							final var raidRoot = _decisionEngine.currentGoal(item.profileId()).orElse(null);
							if (PhantomAutonomousRaid.isAutonomous(raidRoot))
							{
								if (!_autonomousRaid.holds(item.profileId()) || raidRoot.status() != PhantomGoalStatus.ACTIVE)
								{
									if (_autonomousRaid.ordinaryReturnReady(item.profileId(), raidRoot) && !_combatService.hasClaim(item.profileId()))
									{
										_historicalBackgroundService.requestOrdinaryAfterRaid(item.profileId(), raidRoot);
									}
									return;
								}
								try (var raidScope = _executionAdmission.enterOwner(id -> _autonomousRaid.holds(id) && soloExecution(id) ? _executionControl.owner(id) : null))
								{
									_decisionEngine.accept(item);
								}
								return;
							}
							if (_autonomousRaid.holds(item.profileId())) { return; }
							if (item.effectiveState().requiresMaterialization() && autonomousClanOrdinary(item.profileId()))
							{
								final var actor = _materializationService.find(item.profileId()).orElse(null);
								if (actor != null && actor.worldPresent() && actor.actionAdmissionOpen())
								{
									try (var clanScope = _executionAdmission.enterOwner(id -> _executionControl.permits(id) ? _executionControl.owner(id) : null))
									{
										_clanService.advanceAutonomous(item.profileId(), actor.characterObjectId(), () -> autonomousClanPeers(item.profileId(), false),
											() -> autonomousClanPeers(item.profileId(), true), ordinaryPreference.party(item.profileId()));
									}
								}
							}
							final var warm = (item.effectiveState() == PhantomActivityState.WARM) ? _materializationService.find(item.profileId()).orElse(null) : null;
							if (requiresVisiblePreparation(item.effectiveState(), warm)
								&& !_historicalBackgroundService.prepareVisibleDecision(item.profileId(), _decisionEngine)) { return; }
							if ((item.effectiveState() == PhantomActivityState.BACKGROUND) && (_populationEcology != null) && _populationManager.presence().permitsOrdinaryFarm(item.profileId()))
							{
								if (!_populationEcology.requestBackgroundReadiness(item.profileId()).complete()) { return; }
							}
							_decisionEngine.accept(item);
						}
					}
				});
				final java.util.function.Consumer<java.util.Set<Long>> inspectParty = recovered ->
				{
					requireStartupInspectionOpen();
					final var inspected = new java.util.concurrent.atomic.AtomicReference<org.l2jmobius.gameserver.phantoms.party.PhantomLogicalPartyCoordinator.Discovery>();
					final var onCommitted = new java.util.concurrent.atomic.AtomicReference<java.util.function.Consumer<org.l2jmobius.gameserver.phantoms.party.PhantomPartyPersistencePort.StoredLogicalGroup>>();
					final Thread inspectionThread = Thread.currentThread();
					final var inspectionOpen = new java.util.concurrent.atomic.AtomicBoolean(true);
					try
					{
						_planningInspection.accept(new PlanningInspection(backgroundPlanner, _topologyService.query(), _settings, _historicalBackgroundService, managedPartyPage, (proof, committed) ->
						{
							if (Thread.currentThread() != inspectionThread || !inspectionOpen.get() || !onCommitted.compareAndSet(null, Objects.requireNonNull(committed)))
							{ throw new IllegalStateException("Startup Party proof may be requested only once during inspection."); }
							requireStartupInspectionOpen();
							final var page = managedPartyPage.apply(0L, 16);
							final var eligible = recovered.isEmpty() ? page : page.stream().filter(entry -> recovered.contains(entry.profile().profileId())).toList();
							final var offer = autonomousFarm.previewLogicalParty(logicalPage.apply(eligible, true), System.currentTimeMillis(), Objects.requireNonNull(proof));
							inspected.set(offer);
							return offer;
						}, recovered));
					}
					finally { inspectionOpen.set(false); }
					if (onCommitted.get() != null)
					{
						requireStartupInspectionOpen();
						final var offer = Objects.requireNonNull(inspected.get());
						if (offer.proposal().isEmpty()) { throw new IllegalStateException(offer.status() + " nextDue=" + offer.nextDueMillis()); }
						final var agreed = autonomousFarm.commitLogicalParty(offer).orElseThrow(() ->
							new IllegalStateException("REPLAN_DISCOVERY_CHANGED nextDue=" + (System.currentTimeMillis() + 1000)));
						onCommitted.get().accept(agreed);
					}
				};
				if (_startupPartyRecovery == null) { inspectParty.accept(java.util.Set.of()); }
				else if (!_scheduler.installStartupRecovery(() -> recoverStartupParty(autonomousFarm, managedPartyPage.apply(0L, 16), populationCatalog, inspectParty)))
				{
					throw new IllegalStateException("Startup Party recovery could not be installed.");
				}
			}
			if (_autonomousMarketProducer != null) { _autonomousMarketProducer.prepareRecoveryOwners(); }
			if (!_scheduler.start())
			{
				throw new IllegalStateException("Phantom scheduler could not enter the running state.");
			}
			if ((_populationManager != null) && !_populationManager.start())
			{
				throw new IllegalStateException("Phantom population manager could not enter the running state.");
			}
		}
		catch (RuntimeException e)
		{
			beginLifeJourneysStop();
			if (_questInstanceService != null)
			{
				_questInstanceService.beginStop();
			}
			if (_siegeService != null)
			{
				_siegeService.beginStop();
			}
			if (_raidAttemptService != null)
			{
				_raidAttemptService.beginStop();
			}
			if (_raidAssemblyService != null)
			{
				_raidAssemblyService.beginStop();
			}
			if (_pvpService != null)
			{
				_pvpService.beginStop();
			}
			if (_farmingService != null)
			{
				_farmingService.beginStop();
				PhantomFarmingConflictPort.uninstall(_farmingService);
			}
			if (_conversationService != null)
			{
				_conversationService.beginStop();
				if (!_conversationService.finishStop())
				{
					_metrics.recordShutdownFailure();
					_state = State.FAILED;
					throw e;
				}
			}
			closeHumanizedV4Content();
			if (_clanDirectiveService != null)
			{
				_clanDirectiveService.close();
			}
			if (_conversationExecutionService != null)
			{
				_conversationExecutionService.beginStop();
			}
			if (_clanSocialLifecycleObserver != null)
			{
				_clanSocialLifecycleObserver.close();
			}
			if (_ordinaryDeathRecovery != null)
			{
				_ordinaryDeathRecovery.close();
			}
			if (_clanService != null)
			{
				_clanService.beginStop();
				_clanService.finishStop();
			}
			if (_partyCoordinator != null)
			{
				_partyCoordinator.beginStop();
			}
			if (_populationManager != null)
			{
				_populationManager.beginStop();
			}
			if (_scheduler != null)
			{
				_scheduler.beginStop();
			}
			if (_decisionEngine != null)
			{
				_decisionEngine.beginStop();
			}
			if (_acquisitionService != null)
			{
				_acquisitionService.beginStop();
			}
			if (_combatService != null)
			{
				_combatService.beginStop();
			}
			if (_progressionService != null)
			{
				_progressionService.beginStop();
			}
			if (_commerceService != null)
			{
				_commerceService.beginStop();
			}
			if (_backgroundService != null)
			{
				_backgroundService.beginStop();
				clearBackgroundNativeContextDemands();
			}
			if (_semanticUnderstandingService != null)
			{
				_semanticUnderstandingService.beginStop();
			}
			if (_navigationService != null)
			{
				_navigationService.beginStop();
			}
			final boolean pvpStopped = (_pvpService == null) || _pvpService.finishStop();
			final boolean conversationStopped = pvpStopped && ((_conversationService == null) || _conversationService.finishStop());
			final boolean conversationExecutionStopped = conversationStopped && ((_conversationExecutionService == null) || _conversationExecutionService.finishStop());
			final boolean farmingStopped = conversationExecutionStopped && ((_farmingService == null) || _farmingService.finishStop());
			if (farmingStopped && (_farmingService != null))
			{
				PhantomFarmingConflictPort.uninstall(_farmingService);
			}
			final boolean partyStopped = farmingStopped && ((_partyCoordinator == null) || _partyCoordinator.finishStop());
			boolean socialStopped = _socialService == null;
			if (partyStopped && (_socialService != null))
			{
				_socialService.beginStop();
				socialStopped = _socialService.finishStop();
			}
			final boolean acquisitionStopped = partyStopped && socialStopped && ((_acquisitionService == null) || _acquisitionService.finishStop());
			final boolean questInstanceStopped = acquisitionStopped && lifeJourneysStopped() && ((_questInstanceService == null) || _questInstanceService.finishStop());
			final boolean siegeStopped = questInstanceStopped && ((_siegeService == null) || _siegeService.finishStop());
			final boolean combatStopped = siegeStopped && ((_combatService == null) || _combatService.finishStop());
			final boolean commerceStopped = (_commerceService == null) || _commerceService.finishStop();
			final boolean populationStopped = (_populationManager == null) || _populationManager.finishStop();
			boolean materializationStopped = _materializationService == null;
			if (combatStopped && commerceStopped && populationStopped && backgroundReadyForMaterializationShutdown() && (_materializationService != null))
			{
				materializationStopped = _materializationService.shutdown().state() == ServiceState.STOPPED;
			}
			final boolean backgroundStopped = populationStopped && ((_backgroundService == null) || (materializationStopped && _backgroundService.finishStop()));
			final boolean progressionStopped = backgroundStopped && ((_progressionService == null) || _progressionService.finishStop());
			if (backgroundStopped && (_gameKnowledgeService != null))
			{
				_gameKnowledgeService.beginStop();
			}
			if (backgroundStopped && progressionStopped && (_scheduler != null))
			{
				_scheduler.finishStop();
			}
			closeHumanizedV4Content();
			final boolean semanticStopped = (_semanticUnderstandingService == null) || _semanticUnderstandingService.finishStop();
			if (backgroundStopped && semanticStopped && (_gameKnowledgeService != null))
			{
				_gameKnowledgeService.finishStop();
			}
			if (backgroundStopped && semanticStopped && (_topologyService != null))
			{
				// POST_STORE and lifetime release still publish into topology during the native drain.
				_topologyService.beginStop();
				_topologyService.finishStop();
			}
			if (backgroundStopped && (_decisionEngine != null))
			{
				_decisionEngine.finishStop();
			}
			if (backgroundStopped && (_navigationService != null))
			{
				_navigationService.finishStop();
			}
			org.l2jmobius.gameserver.phantoms.combat.PhantomCombatExperience.stop();
			_state = backgroundStopped && progressionStopped && semanticStopped ? State.STOPPED : State.FAILED;
			throw e;
		}
		_metrics.recordLifecycleStart();
		_state = State.RUNNING;
		return true;
	}

	static boolean requiresVisiblePreparation(PhantomActivityState state, PhantomMaterializationService.MaterializationSnapshot retained)
	{
		return state.requiresMaterialization() || ((state == PhantomActivityState.WARM) && (retained != null)
			&& (retained.state() == org.l2jmobius.gameserver.phantoms.player.PhantomMaterializedPlayer.State.ACTIVE)
			&& retained.worldPresent() && retained.actionAdmissionOpen()
			&& (retained.cleanupPhase() == org.l2jmobius.gameserver.phantoms.player.PhantomMaterializedPlayer.CleanupPhase.NONE));
	}

	public boolean shutdown()
	{
		synchronized (this)
		{
			if (_shutdownInProgress)
			{
				return false;
			}
			_shutdownInProgress = true;
		}
		try
		{
			return shutdownClaimed();
		}
		finally
		{
			synchronized (this)
			{
				_shutdownInProgress = false;
			}
		}
	}

	private void closeHumanizedV4Content()
	{
		final boolean initiativesDrained = (_humanizedConversationService == null) || _humanizedConversationService.stopInitiatives();
		if ((_humanizedV4Catalog != null) && initiativesDrained && ((_conversationService == null) || (_conversationService.snapshot().state() == PhantomConversationService.ServiceState.STOPPED)) && ((_scheduler == null) || (_scheduler.snapshot().state() == PhantomScheduler.SchedulerState.STOPPED)))
		{
			_humanizedV4Catalog.close();
			_humanizedV4Catalog = null;
		}
	}

	private boolean shutdownClaimed()
	{
		if (_offlineMerchantService != null && !_offlineMerchantService.beginStop()) { _metrics.recordShutdownFailure(); return false; }
		if ((_stopProgress == null) && (_state != State.RUNNING)) { return shutdownLegacyFailureCleanup(); }
		final boolean dedicatedScoutDrain = _physicalGeoScouts != null && _physicalGeoScouts.dedicated();
		final boolean resumeLegacyScoutDrain = dedicatedScoutDrain && !_shutdownFailureForTesting && _state == State.FAILED
			&& _stopProgress != null && _stopProgress.outcome() == StopOutcome.FAILED && _stopProgress.phase() == StopPhase.CLOSE_PRODUCERS
			&& "deadline:physical_scout_walk".equals(_stopProgress.blocker());
		if (_stopProgress == null || resumeLegacyScoutDrain)
		{
			// Dedicated owners cancel their exact WALK and STORE one at a time before the ordinary STOP phases.
			final long budget = dedicatedScoutDrain ? 60_000_000_000L : 10_000_000_000L;
			final String blocker = dedicatedScoutDrain ? "dedicated_scout_store" : "closing";
			_stopProgress = new StopProgress(StopPhase.CLOSE_PRODUCERS, StopOutcome.PENDING, blocker, System.nanoTime() + budget);
			_state = State.STOPPING;
			if (resumeLegacyScoutDrain)
			{
				java.util.logging.Logger.getLogger(PhantomSystem.class.getName()).info("Phantom World: Resuming legacy dedicated scout STORE drain.");
			}
		}
		if (_stopProgress.outcome() == StopOutcome.FAILED)
		{
			final var phase = _stopProgress.phase();
			final String blocker = _stopProgress.blocker();
			final boolean acceptedWaitExpired = phase == StopPhase.WAIT_ACCEPTED_CONTROL && blocker.startsWith("deadline:")
				|| phase == StopPhase.CLOSE_PRODUCERS && (blocker.equals("deadline:raid_attempts") || blocker.equals("deadline:dungeon_expedition"));
			final boolean recoveryFailed = phase == StopPhase.DRAIN_PLAYERS && (blocker.startsWith("background.recovery:") || blocker.startsWith("ordinary_death:"));
			final boolean materializationDrainFailed = phase == StopPhase.DRAIN_PLAYERS
				&& (blocker.startsWith("deadline:materialization") || blocker.startsWith("materialization:"));
			if (recoveryFailed && !stopRecoveryFailure().isEmpty()) { return false; }
			if (acceptedWaitExpired || recoveryFailed)
			{
				// Only a new STOP request reaches FAILED. Resume the same phase with the producer fence closed.
				_stopProgress = new StopProgress(phase, StopOutcome.PENDING, "resuming", System.nanoTime() + 10_000_000_000L);
				_state = State.STOPPING;
			}
			else
			{
				if (!_shutdownFailureForTesting && !unsafeStopWait(this) && backgroundReadyForMaterializationShutdown()
					&& ((_materializationService == null) || _materializationService.failedCleanupReady()))
				{
					if (shutdownLegacyFailureCleanup() && materializationDrainFailed)
					{
						_stopProgress = new StopProgress(StopPhase.DONE, StopOutcome.COMPLETE, "", _stopProgress.deadlineNanos());
						return true;
					}
				}
				return false;
			}
		}
		if (_stopProgress.outcome() == StopOutcome.COMPLETE) { return false; }
		if (System.nanoTime() >= _stopProgress.deadlineNanos()) { return failStop("deadline:" + _stopProgress.blocker()); }
		try
		{
			if (_stopProgress.phase() == StopPhase.CLOSE_PRODUCERS)
			{
				if (_humanizedConversationService != null) { _humanizedConversationService.stopInitiatives(); }
				// Admission closes once; accepted writers retain their executors and dependencies.
				if (_historicalBackgroundService != null) { _historicalBackgroundService.revokeForegroundDecisions(); }
				if (_autonomousMarketProducer != null) { _autonomousMarketProducer.beginStop(); }
				if (_physicalGeoScouts != null && !_physicalGeoScouts.beginStop())
				{
					return pendingStop(StopPhase.CLOSE_PRODUCERS, dedicatedScoutDrain ? "dedicated_scout_store" : "physical_scout_walk");
				}
				if (dedicatedScoutDrain)
				{
					// Start the original shutdown budget only after the dedicated owners have released.
					_stopProgress = new StopProgress(StopPhase.CLOSE_PRODUCERS, StopOutcome.PENDING, "closing", System.nanoTime() + 10_000_000_000L);
				}
				if (_populationEcology != null) { _populationEcology.beginStop(); }
				if (_scheduler != null) { _scheduler.beginStop(); }
				if (_decisionEngine != null) { _decisionEngine.beginStop(); }
				if (_ordinaryDeathRecovery != null) { _ordinaryDeathRecovery.close(); }
				if (_clanSocialLifecycleObserver != null) { _clanSocialLifecycleObserver.close(); }
				if (_clanDirectiveService != null) { _clanDirectiveService.close(); }
				if (_autonomousRaid != null) { _autonomousRaid.beginStop(); }
				if (_raidAttemptService != null) { _raidAttemptService.beginStop(); }
				if (_raidAssemblyService != null) { _raidAssemblyService.beginStop(); }
				if (_raidAttemptService != null && !_raidAttemptService.finishStop()) { return pendingStop(StopPhase.CLOSE_PRODUCERS, "raid_attempts"); }
				if (_autonomousRaid != null && !_autonomousRaid.finishStop()) { return pendingStop(StopPhase.CLOSE_PRODUCERS, "dungeon_expedition"); }
				if (_pvpService != null) { _pvpService.beginStop(); }
				if (_farmingService != null) { _farmingService.beginStop(); PhantomFarmingConflictPort.uninstall(_farmingService); }
				if (_conversationService != null) { _conversationService.beginStop(); }
				if (_conversationExecutionService != null) { _conversationExecutionService.beginStop(); }
				if (_clanService != null) { _clanService.beginStop(); }
				if (_partyCoordinator != null) { _partyCoordinator.beginStop(); }
				if (_populationManager != null) { _populationManager.beginStop(); }
				if (_acquisitionService != null) { _acquisitionService.beginStop(); }
				if (_questInstanceService != null) { _questInstanceService.beginStop(); }
				beginLifeJourneysStop();
				if (_siegeService != null) { _siegeService.beginStop(); }
				if (_combatService != null) { _combatService.beginStop(); }
				if (_progressionService != null) { _progressionService.beginStop(); }
				if (_commerceService != null) { _commerceService.beginStop(); }
				if (_backgroundService != null) { _backgroundService.beginStop(); clearBackgroundNativeContextDemands(); }
				if (_semanticUnderstandingService != null) { _semanticUnderstandingService.beginStop(); }
				if (_navigationService != null) { _navigationService.beginStop(); }
				if (_economyReservations != null) { _economyReservations.shutdown(System.currentTimeMillis()); }
				if (_shutdownFailureForTesting) { return failStop("injected_shutdown_failure"); }
				if ((_multipartyEconomyService != null) && !_multipartyEconomyService.shutdown(System.currentTimeMillis()).successful()) { return failStop("multiparty_economy.shutdown"); }
				if ((_phantomStoreService != null) && !_phantomStoreService.shutdown().successful()) { return failStop("phantom_store.shutdown"); }
				pendingStop(StopPhase.WAIT_ACCEPTED_CONTROL, "accepted_control");
			}
			if (_stopProgress.phase() == StopPhase.WAIT_ACCEPTED_CONTROL)
			{
				if ((_populationEcology != null) && !_populationEcology.finishStop()) { return pendingStop(StopPhase.WAIT_ACCEPTED_CONTROL, "population_ecology"); }
				if ((_pvpService != null) && !_pvpService.finishStop()) { return pendingStop(StopPhase.WAIT_ACCEPTED_CONTROL, "pvp:" + _pvpService.snapshot()); }
				if ((_conversationService != null) && !_conversationService.finishStop()) { return pendingStop(StopPhase.WAIT_ACCEPTED_CONTROL, "conversation:" + _conversationService.snapshot()); }
				if ((_conversationExecutionService != null) && !_conversationExecutionService.finishStop()) { return pendingStop(StopPhase.WAIT_ACCEPTED_CONTROL, "conversation_execution"); }
				if ((_farmingService != null) && !_farmingService.finishStop()) { return pendingStop(StopPhase.WAIT_ACCEPTED_CONTROL, "farming"); }
				if ((_clanService != null) && !_clanService.finishStop()) { return pendingStop(StopPhase.WAIT_ACCEPTED_CONTROL, "clan"); }
				if ((_partyCoordinator != null) && !_partyCoordinator.finishStop()) { return pendingStop(StopPhase.WAIT_ACCEPTED_CONTROL, "party:" + _partyCoordinator.snapshot()); }
				if (_socialService != null)
				{
					_socialService.beginStop();
					if (!_socialService.finishStop()) { return pendingStop(StopPhase.WAIT_ACCEPTED_CONTROL, "social:" + _socialService.snapshot()); }
				}
				if ((_acquisitionService != null) && !_acquisitionService.finishStop()) { return pendingStop(StopPhase.WAIT_ACCEPTED_CONTROL, "acquisition"); }
				if ((_questInstanceService != null) && !_questInstanceService.finishStop()) { return pendingStop(StopPhase.WAIT_ACCEPTED_CONTROL, "quest_instance"); }
				if (!lifeJourneysStopped()) { return pendingStop(StopPhase.WAIT_ACCEPTED_CONTROL, "learning_journey"); }
				if ((_siegeService != null) && !_siegeService.finishStop()) { return pendingStop(StopPhase.WAIT_ACCEPTED_CONTROL, "siege"); }
				if ((_combatService != null) && !_combatService.finishStop()) { return pendingStop(StopPhase.WAIT_ACCEPTED_CONTROL, "combat:" + _combatService.snapshot()); }
				if ((_commerceService != null) && !_commerceService.finishStop()) { return pendingStop(StopPhase.WAIT_ACCEPTED_CONTROL, "commerce"); }
				if ((_populationManager != null) && !_populationManager.finishStop()) { return pendingStop(StopPhase.WAIT_ACCEPTED_CONTROL, "population:" + _populationManager.snapshot()); }
				if ((_ordinaryDeathRecovery != null) && !_ordinaryDeathRecovery.drained()) { return pendingStop(StopPhase.WAIT_ACCEPTED_CONTROL, "ordinary_death:" + _ordinaryDeathRecovery.snapshot()); }
				if (_backgroundService != null)
				{
					if (_backgroundService.snapshot().state() == PhantomBackgroundService.ServiceState.FAILED) { return failStop("background.failed:" + _backgroundService.snapshot()); }
					final var background = _backgroundService.materializationQuiescence();
					if (!background.ready()) { return pendingStop(StopPhase.WAIT_ACCEPTED_CONTROL, "background:" + background); }
				}
				if (dedicatedScoutDrain)
				{
					// Accepted effects have drained. The remaining native owners STORE serially.
					_stopProgress = new StopProgress(StopPhase.DRAIN_PLAYERS, StopOutcome.PENDING, "materialization", System.nanoTime() + 90_000_000_000L);
				}
				else { pendingStop(StopPhase.DRAIN_PLAYERS, "materialization"); }
			}
			if (_stopProgress.phase() == StopPhase.DRAIN_PLAYERS)
			{
				if (_materializationService != null)
				{
					final var result = _materializationService.requestShutdown(_stopProgress.deadlineNanos());
					if (result.state() == ServiceState.FAILED) { return failStop("materialization:" + _materializationService.cleanupBlockers()); }
					if (result.state() != ServiceState.STOPPED) { return pendingStop(StopPhase.DRAIN_PLAYERS, "materialization:" + _materializationService.cleanupBlockers()); }
				}
				// Preserve unresolved effects after draining accepted writers and independent native owners.
				final String recoveryFailure = stopRecoveryFailure();
				if (!recoveryFailure.isEmpty()) { return failStop(recoveryFailure); }
				pendingStop(StopPhase.FINISH_DEPENDENCIES, "dependencies");
			}
			if (_stopProgress.phase() == StopPhase.FINISH_DEPENDENCIES)
			{
				if ((_backgroundService != null) && !_backgroundService.finishStop()) { return pendingStop(StopPhase.FINISH_DEPENDENCIES, "background:" + _backgroundService.snapshot()); }
				if (_topologyService != null) { _topologyService.beginStop(); }
				if ((_progressionService != null) && !_progressionService.finishStop()) { return pendingStop(StopPhase.FINISH_DEPENDENCIES, "progression:" + _progressionService.snapshot()); }
				if (_gameKnowledgeService != null) { _gameKnowledgeService.beginStop(); }
				if ((_scheduler != null) && (_scheduler.snapshot().state() != PhantomScheduler.SchedulerState.STOPPED) && !_scheduler.finishStop()) { return pendingStop(StopPhase.FINISH_DEPENDENCIES, "scheduler:" + _scheduler.snapshot()); }
				closeHumanizedV4Content();
				if ((_semanticUnderstandingService != null) && !_semanticUnderstandingService.finishStop()) { return pendingStop(StopPhase.FINISH_DEPENDENCIES, "semantic_understanding"); }
				if ((_gameKnowledgeService != null) && !_gameKnowledgeService.finishStop()) { return pendingStop(StopPhase.FINISH_DEPENDENCIES, "game_knowledge"); }
				if ((_topologyService != null) && !_topologyService.finishStop()) { return pendingStop(StopPhase.FINISH_DEPENDENCIES, "topology:" + _topologyService.snapshot()); }
				if ((_decisionEngine != null) && (_decisionEngine.snapshot().state() != PhantomDecisionEngine.State.STOPPED) && !_decisionEngine.finishStop()) { return pendingStop(StopPhase.FINISH_DEPENDENCIES, "decision:" + _decisionEngine.snapshot()); }
				if ((_navigationService != null) && (_navigationService.snapshot().state() != PhantomNavigationService.ServiceState.STOPPED) && !_navigationService.finishStop()) { return pendingStop(StopPhase.FINISH_DEPENDENCIES, "navigation:" + _navigationService.snapshot()); }
				org.l2jmobius.gameserver.phantoms.combat.PhantomCombatExperience.stop();
				_metrics.recordLifecycleStop(); PhantomEconomyConflictPort.uninstall(_economyReservations);
				_stopProgress = new StopProgress(StopPhase.DONE, StopOutcome.COMPLETE, "", _stopProgress.deadlineNanos());
				_state = State.STOPPED;
				return true;
			}
			return false;
		}
		catch (RuntimeException failure) { return failStop(failure.getClass().getName() + ":" + failure.getMessage()); }
	}

	private String stopRecoveryFailure()
	{
		final String backgroundFailure = _backgroundService == null ? "" : _backgroundService.firstRecoveryFailure();
		return backgroundFailure.isEmpty() ? "" : "background.recovery:" + backgroundFailure;
	}

	private boolean pendingStop(StopPhase phase, String blocker)
	{
		_stopProgress = new StopProgress(phase, StopOutcome.PENDING, blocker, _stopProgress.deadlineNanos());
		return false;
	}

	private boolean failStop(String reason)
	{
		if ((_stopProgress.phase() == StopPhase.DRAIN_PLAYERS) && (_materializationService != null)) { _materializationService.retainFailedShutdown(); }
		_stopProgress = new StopProgress(_stopProgress.phase(), StopOutcome.FAILED, reason, _stopProgress.deadlineNanos());
		java.util.logging.Logger.getLogger(PhantomSystem.class.getName()).warning("Phantom World stop failed: " + reason);
		_metrics.recordShutdownFailure(); _state = State.FAILED;
		return false;
	}

	private boolean shutdownLegacyFailureCleanup()
	{
		if (_historicalBackgroundService != null) { _historicalBackgroundService.revokeForegroundDecisions(); }
		if (_autonomousMarketProducer != null)
		{
			_autonomousMarketProducer.beginStop();
		}
		if (_shutdownFailureForTesting && (_state == State.RUNNING))
		{
			_scheduler.beginStop();
			_metrics.recordShutdownFailure();
			_state = State.FAILED;
			return false;
		}

		if (_state == State.STOPPED)
		{
			return false;
		}
		if (_autonomousRaid != null)
		{
			_autonomousRaid.beginStop();
			if (!_autonomousRaid.finishGroupStop()) { return false; }
		}
		if (_populationEcology != null)
		{
			_populationEcology.beginStop();
			if (!_populationEcology.finishStop())
			{
				_metrics.recordShutdownFailure();
				return false;
			}
		}

		if (_state == State.RUNNING)
		{
			if (_raidAttemptService != null)
			{
				_raidAttemptService.beginStop();
			}
			if (_raidAssemblyService != null)
			{
				_raidAssemblyService.beginStop();
			}
			if (_multipartyEconomyService != null)
			{
				if (!_multipartyEconomyService.shutdown(System.currentTimeMillis()).successful())
				{
					_metrics.recordShutdownFailure();
					_state = State.FAILED;
					return false;
				}
			}
			if (_phantomStoreService != null)
			{
				if (!_phantomStoreService.shutdown().successful())
				{
					_metrics.recordShutdownFailure();
					_state = State.FAILED;
					return false;
				}
			}
			if (_economyReservations != null)
			{
				_economyReservations.shutdown(System.currentTimeMillis());
			}
			if (_pvpService != null)
			{
				_pvpService.beginStop();
				if (!_pvpService.finishStop())
				{
					_metrics.recordShutdownFailure();
					_state = State.FAILED;
					return false;
				}
			}
			if (_farmingService != null)
			{
				_farmingService.beginStop();
				PhantomFarmingConflictPort.uninstall(_farmingService);
			}
			if (_conversationService != null)
			{
				_conversationService.beginStop();
				if (!_conversationService.finishStop())
				{
					_metrics.recordShutdownFailure();
					_state = State.FAILED;
					return false;
				}
			}
			closeHumanizedV4Content();
			if (_clanDirectiveService != null)
			{
				_clanDirectiveService.close();
			}
			if (_conversationExecutionService != null)
			{
				_conversationExecutionService.beginStop();
				if (!_conversationExecutionService.finishStop())
				{
					_metrics.recordShutdownFailure();
					_state = State.FAILED;
					return false;
				}
			}
			if (_farmingService != null)
			{
				if (!_farmingService.finishStop())
				{
					_metrics.recordShutdownFailure();
					_state = State.FAILED;
					return false;
				}
			}
			if (_clanSocialLifecycleObserver != null)
			{
				_clanSocialLifecycleObserver.close();
			}
			if (_ordinaryDeathRecovery != null)
			{
				_ordinaryDeathRecovery.close();
			}
			if (_clanService != null)
			{
				_clanService.beginStop();
				_clanService.finishStop();
			}
			if (_partyCoordinator != null)
			{
				_partyCoordinator.beginStop();
			}
			if (_populationManager != null)
			{
				_populationManager.beginStop();
			}
			_scheduler.beginStop();
			if (_decisionEngine != null)
			{
				_decisionEngine.beginStop();
			}
			if (_acquisitionService != null)
			{
				_acquisitionService.beginStop();
			}
			beginLifeJourneysStop();
			if (_questInstanceService != null)
			{
				_questInstanceService.beginStop();
			}
			if (_siegeService != null)
			{
				_siegeService.beginStop();
			}
			if (_combatService != null)
			{
				_combatService.beginStop();
			}
			if (_progressionService != null)
			{
				_progressionService.beginStop();
			}
			if (_commerceService != null)
			{
				_commerceService.beginStop();
			}
			if (_backgroundService != null)
			{
				_backgroundService.beginStop();
				clearBackgroundNativeContextDemands();
			}
			if (_semanticUnderstandingService != null)
			{
				_semanticUnderstandingService.beginStop();
			}
			if (_navigationService != null)
			{
				_navigationService.beginStop();
			}
			if ((_partyCoordinator != null) && !_partyCoordinator.finishStop())
			{
				_metrics.recordShutdownFailure();
				_state = State.FAILED;
				return false;
			}
			if (_socialService != null)
			{
				_socialService.beginStop();
				if (!_socialService.finishStop())
				{
					_metrics.recordShutdownFailure();
					_state = State.FAILED;
					return false;
				}
			}
			if ((_acquisitionService != null) && !_acquisitionService.finishStop())
			{
				_metrics.recordShutdownFailure();
				_state = State.FAILED;
				return false;
			}
			if (((_questInstanceService != null) && !_questInstanceService.finishStop()) || !lifeJourneysStopped())
			{
				_metrics.recordShutdownFailure();
				_state = State.FAILED;
				return false;
			}
			if ((_siegeService != null) && !_siegeService.finishStop())
			{
				_metrics.recordShutdownFailure();
				_state = State.FAILED;
				return false;
			}
			if ((_combatService != null) && !_combatService.finishStop())
			{
				_metrics.recordShutdownFailure();
				_state = State.FAILED;
				return false;
			}
			if ((_commerceService != null) && !_commerceService.finishStop())
			{
				_metrics.recordShutdownFailure();
				_state = State.FAILED;
				return false;
			}
			if ((_populationManager != null) && !_populationManager.finishStop())
			{
				_metrics.recordShutdownFailure();
				_state = State.FAILED;
				return false;
			}
			if (!backgroundReadyForMaterializationShutdown())
			{
				_metrics.recordShutdownFailure();
				_state = State.FAILED;
				return false;
			}
			if (_materializationService != null)
			{
				final ShutdownResult result = _materializationService.shutdown();
				if (result.state() != ServiceState.STOPPED)
				{
					_state = State.FAILED;
					return false;
				}
			}
			if ((_backgroundService != null) && !_backgroundService.finishStop())
			{
				_metrics.recordShutdownFailure();
				_state = State.FAILED;
				return false;
			}
			if (_topologyService != null)
			{
				// Stop the reconstructible index only after every native store and POST_STORE user.
				_topologyService.beginStop();
			}
			if ((_progressionService != null) && !_progressionService.finishStop())
			{
				_metrics.recordShutdownFailure();
				_state = State.FAILED;
				return false;
			}
			if (_gameKnowledgeService != null)
			{
				_gameKnowledgeService.beginStop();
			}
			if (!_scheduler.finishStop())
			{
				_state = State.FAILED;
				return false;
			}
			closeHumanizedV4Content();
			if ((_semanticUnderstandingService != null) && !_semanticUnderstandingService.finishStop())
			{
				_metrics.recordShutdownFailure();
				_state = State.FAILED;
				return false;
			}
			if ((_gameKnowledgeService != null) && !_gameKnowledgeService.finishStop())
			{
				_metrics.recordShutdownFailure();
				_state = State.FAILED;
				return false;
			}
			if ((_topologyService != null) && !_topologyService.finishStop())
			{
				_metrics.recordShutdownFailure();
				_state = State.FAILED;
				return false;
			}
			if ((_decisionEngine != null) && !_decisionEngine.finishStop())
			{
				_state = State.FAILED;
				return false;
			}
			if ((_navigationService != null) && !_navigationService.finishStop())
			{
				_metrics.recordShutdownFailure();
				_state = State.FAILED;
				return false;
			}
			_metrics.recordLifecycleStop();
			PhantomEconomyConflictPort.uninstall(_economyReservations);
			_state = State.STOPPED;
			return true;
		}
		if (_state == State.FAILED)
		{
			beginLifeJourneysStop();
			if (_questInstanceService != null)
			{
				_questInstanceService.beginStop();
			}
			if (_siegeService != null)
			{
				_siegeService.beginStop();
			}
			if (_raidAttemptService != null)
			{
				_raidAttemptService.beginStop();
			}
			if (_raidAssemblyService != null)
			{
				_raidAssemblyService.beginStop();
			}
			if (_multipartyEconomyService != null)
			{
				if (!_multipartyEconomyService.shutdown(System.currentTimeMillis()).successful())
				{
					_metrics.recordShutdownFailure();
					return false;
				}
			}
			if (_phantomStoreService != null)
			{
				if (!_phantomStoreService.shutdown().successful())
				{
					_metrics.recordShutdownFailure();
					return false;
				}
			}
			if (_economyReservations != null)
			{
				_economyReservations.shutdown(System.currentTimeMillis());
			}
			if ((_pvpService != null) && (_pvpService.snapshot().state() != PhantomPvpService.State.STOPPED))
			{
				_pvpService.beginStop();
				if (!_pvpService.finishStop())
				{
					_metrics.recordShutdownFailure();
					return false;
				}
			}
			if (_farmingService != null)
			{
				PhantomFarmingConflictPort.uninstall(_farmingService);
			}
			if ((_conversationService != null) && (_conversationService.snapshot().state() != PhantomConversationService.ServiceState.STOPPED))
			{
				_conversationService.beginStop();
				if (!_conversationService.finishStop())
				{
					_metrics.recordShutdownFailure();
					return false;
				}
			}
			closeHumanizedV4Content();
			if (_clanDirectiveService != null)
			{
				_clanDirectiveService.close();
			}
			if ((_conversationExecutionService != null) && (_conversationExecutionService.snapshot().state() != PhantomConversationExecutionService.State.STOPPED))
			{
				_conversationExecutionService.beginStop();
				if (!_conversationExecutionService.finishStop())
				{
					_metrics.recordShutdownFailure();
					return false;
				}
			}
			if ((_farmingService != null) && (_farmingService.snapshot().state() != PhantomFarmingService.State.STOPPED))
			{
				_farmingService.beginStop();
				if (!_farmingService.finishStop())
				{
					_metrics.recordShutdownFailure();
					return false;
				}
			}
			if (_clanSocialLifecycleObserver != null)
			{
				_clanSocialLifecycleObserver.close();
			}
			if (_ordinaryDeathRecovery != null)
			{
				_ordinaryDeathRecovery.close();
			}
			if (_clanService != null)
			{
				_clanService.beginStop();
				_clanService.finishStop();
			}
			if ((_partyCoordinator != null) && (_partyCoordinator.snapshot().state() != PhantomPartyCoordinator.State.STOPPED))
			{
				_partyCoordinator.beginStop();
				if (!_partyCoordinator.finishStop())
				{
					_metrics.recordShutdownFailure();
					return false;
				}
			}
			if ((_socialService != null) && (_socialService.snapshot().state() != PhantomSocialService.ServiceState.STOPPED))
			{
				_socialService.beginStop();
				if (!_socialService.finishStop())
				{
					_metrics.recordShutdownFailure();
					return false;
				}
			}
			if ((_populationManager != null) && (_populationManager.snapshot().state() != PhantomPopulationManager.LifecycleState.STOPPED))
			{
				_populationManager.beginStop();
				if (!_populationManager.finishStop())
				{
					_metrics.recordShutdownFailure();
					return false;
				}
			}
			_scheduler.beginStop();
			if (_decisionEngine != null)
			{
				_decisionEngine.beginStop();
			}
			if ((_acquisitionService != null) && (_acquisitionService.snapshot().state() == PhantomAcquisitionService.ServiceState.RUNNING))
			{
				_acquisitionService.beginStop();
			}
			if ((_acquisitionService != null) && (_acquisitionService.snapshot().state() != PhantomAcquisitionService.ServiceState.STOPPED) && !_acquisitionService.finishStop())
			{
				_metrics.recordShutdownFailure();
				return false;
			}
			if (((_questInstanceService != null) && (_questInstanceService.snapshot().state() != PhantomQuestInstanceService.State.STOPPED) && !_questInstanceService.finishStop()) || !lifeJourneysStopped())
			{
				_metrics.recordShutdownFailure();
				return false;
			}
			if ((_siegeService != null) && !_siegeService.finishStop())
			{
				_metrics.recordShutdownFailure();
				return false;
			}
			if (_combatService != null)
			{
				_combatService.beginStop();
				_combatService.retryFailedCleanup();
			}
			if ((_combatService != null) && (_combatService.snapshot().state() != PhantomCombatService.ServiceState.STOPPED) && !_combatService.finishStop())
			{
				_metrics.recordShutdownFailure();
				return false;
			}
			if (_commerceService != null)
			{
				_commerceService.beginStop();
			}
			if ((_commerceService != null) && (_commerceService.snapshot().state() != PhantomCommerceService.StateSnapshot.STOPPED) && !_commerceService.finishStop())
			{
				_metrics.recordShutdownFailure();
				return false;
			}
			if ((_backgroundService != null) && (_backgroundService.snapshot().state() == PhantomBackgroundService.ServiceState.RUNNING))
			{
				_backgroundService.beginStop();
				clearBackgroundNativeContextDemands();
			}
			if (!backgroundReadyForMaterializationShutdown())
			{
				_metrics.recordShutdownFailure();
				return false;
			}
			if (_materializationService != null)
			{
				final ShutdownResult result = _materializationService.shutdown();
				if (result.state() != ServiceState.STOPPED)
				{
					return false;
				}
			}
			if ((_backgroundService != null) && (_backgroundService.snapshot().state() != PhantomBackgroundService.ServiceState.STOPPED) && !_backgroundService.finishStop())
			{
				_metrics.recordShutdownFailure();
				return false;
			}
			if (_progressionService != null)
			{
				_progressionService.beginStop();
			}
			if ((_progressionService != null) && (_progressionService.snapshot().state() != PhantomProgressionService.State.STOPPED) && !_progressionService.finishStop())
			{
				_metrics.recordShutdownFailure();
				return false;
			}
			if ((_scheduler.snapshot().state() != PhantomScheduler.SchedulerState.STOPPED) && !_scheduler.finishStop())
			{
				return false;
			}
			closeHumanizedV4Content();
			if ((_semanticUnderstandingService != null) && (_semanticUnderstandingService.snapshot().state() != PhantomSemanticUnderstandingService.State.STOPPED))
			{
				_semanticUnderstandingService.beginStop();
				if (!_semanticUnderstandingService.finishStop())
				{
					_metrics.recordShutdownFailure();
					return false;
				}
			}
			if (_gameKnowledgeService != null)
			{
				_gameKnowledgeService.beginStop();
			}
			if (_topologyService != null)
			{
				_topologyService.beginStop();
			}
			if (_navigationService != null)
			{
				_navigationService.beginStop();
			}
			if ((_gameKnowledgeService != null) && (_gameKnowledgeService.snapshot().state() != PhantomGameKnowledgeService.State.STOPPED) && !_gameKnowledgeService.finishStop())
			{
				_metrics.recordShutdownFailure();
				return false;
			}
			if ((_topologyService != null) && (_topologyService.snapshot().state() != PhantomTopologyService.State.STOPPED) && !_topologyService.finishStop())
			{
				_metrics.recordShutdownFailure();
				return false;
			}
			if ((_decisionEngine != null) && (_decisionEngine.snapshot().state() != PhantomDecisionEngine.State.STOPPED) && !_decisionEngine.finishStop())
			{
				return false;
			}
			if ((_navigationService != null) && (_navigationService.snapshot().state() != PhantomNavigationService.ServiceState.STOPPED) && !_navigationService.finishStop())
			{
				_metrics.recordShutdownFailure();
				return false;
			}
			_metrics.recordLifecycleStop();
			PhantomEconomyConflictPort.uninstall(_economyReservations);
			_state = State.STOPPED;
			return true;
		}

		_state = State.STOPPED;
		return false;
	}

	private boolean backgroundReadyForMaterializationShutdown()
	{
		return ((_ordinaryDeathRecovery == null) || _ordinaryDeathRecovery.drained()) && ((_backgroundService == null) || permitsMaterializationShutdown(_backgroundService.materializationQuiescence()));
	}

	public static boolean permitsMaterializationShutdown(PhantomBackgroundService.QuiescenceSnapshot snapshot)
	{
		return (snapshot != null) && snapshot.ready();
	}

	public synchronized Snapshot snapshot()
	{
		final long selectedProfileId = _selectedDecisionTrace.selectedProfileId();
		final boolean selectedAttached = (selectedProfileId > 0) && (_decisionEngine != null) && _decisionEngine.find(selectedProfileId).isPresent();
		return new Snapshot(_state, _settings, _scheduler != null ? _scheduler.snapshot() : PhantomScheduler.SchedulerSnapshot.inactive(), _decisionEngine != null ? _decisionEngine.snapshot() : PhantomDecisionEngine.EngineSnapshot.inactive(), _navigationService != null ? _navigationService.snapshot() : PhantomNavigationService.ServiceSnapshot.inactive(), _topologyService != null ? _topologyService.snapshot() : PhantomTopologyService.ServiceSnapshot.inactive(), _gameKnowledgeService != null ? _gameKnowledgeService.snapshot() : PhantomGameKnowledgeService.ServiceSnapshot.inactive(), _semanticUnderstandingService != null ? _semanticUnderstandingService.snapshot() : PhantomSemanticUnderstandingService.Snapshot.inactive(), _progressionService != null ? _progressionService.snapshot() : PhantomProgressionService.ServiceSnapshot.inactive(), _combatService != null ? _combatService.snapshot() : PhantomCombatService.ServiceSnapshot.inactive(), _backgroundService != null ? _backgroundService.snapshot() : null, _populationManager != null ? _populationManager.snapshot() : PhantomPopulationManager.Snapshot.inactive(), _socialService != null ? _socialService.snapshot() : PhantomSocialService.Snapshot.inactive(), _conversationService != null ? _conversationService.snapshot() : PhantomConversationService.Snapshot.inactive(), _conversationExecutionService != null ? _conversationExecutionService.snapshot() : PhantomConversationExecutionService.Snapshot.inactive(), ChatObservationService.getInstance().snapshot(), _metrics.snapshot(), _trace != null ? _trace.snapshot() : PhantomDiagnosticTrace.Snapshot.disabled(), _selectedDecisionTrace.snapshot(selectedAttached));
	}

	public synchronized PhantomPartyCoordinator.Snapshot partySnapshot()
	{
		return _partyCoordinator == null ? PhantomPartyCoordinator.Snapshot.inactive() : _partyCoordinator.snapshot();
	}

	public synchronized PhantomRaidReadinessService raidReadiness()
	{
		return _raidReadinessService;
	}

	public synchronized PhantomRaidRecruitmentService raidRecruitment()
	{
		return _raidRecruitmentService;
	}

	public synchronized PhantomSiegeService siegeService()
	{
		return _siegeService;
	}

	public synchronized PhantomQuestInstanceService questInstanceService()
	{
		return _questInstanceService;
	}

	private void beginLifeJourneysStop()
	{
		if (_clanVisit != null) { _clanVisit.beginStop(); }
		if (_learningJourney != null) { _learningJourney.beginStop(); }
		if (_supplyJourney != null) { _supplyJourney.beginStop(); }
	}

	private boolean lifeJourneysStopped()
	{
		final boolean learning = (_learningJourney == null) || _learningJourney.finishStop();
		final boolean supply = (_supplyJourney == null) || _supplyJourney.finishStop();
		final boolean clanVisit = _clanVisit == null || _clanVisit.finishStop();
		return learning && supply && clanVisit;
	}

	public synchronized PhantomRaidAssemblyService raidAssembly()
	{
		return _raidAssemblyService;
	}

	public synchronized PhantomRaidAttemptService raidAttempt()
	{
		return _raidAttemptService;
	}

	public synchronized PhantomAcquisitionService.Snapshot acquisitionSnapshot()
	{
		return _acquisitionService == null ? null : _acquisitionService.snapshot();
	}

	public synchronized PhantomFarmingService.Snapshot farmingSnapshot()
	{
		return _farmingService == null ? null : _farmingService.snapshot();
	}

	public static synchronized boolean startConfigured()
	{
		if ((_operatorMode == OperatorMode.DRAINED) || (_operatorMode == OperatorMode.DISABLED))
		{
			return false;
		}
		return startConfiguredInternal();
	}

	private static boolean startConfiguredInternal()
	{ return startConfiguredInternal(_ -> { }); }
	private static boolean startConfiguredInternal(java.util.function.Consumer<PlanningInspection> inspection)
	{ return startConfiguredInternal(inspection, null); }
	private static boolean startConfiguredInternal(java.util.function.Consumer<PlanningInspection> inspection, StartupPartyRecovery recovery)
	{
		if (Shutdown.hasShutdownStarted() || !PhantomPlayersConfig.isEnabled() || (_configuredInstance != null))
		{
			return false;
		}

		final var candidate = new PhantomSystem(PhantomPlayersConfig.settings(), true);
		candidate._planningInspection = Objects.requireNonNull(inspection);
		candidate._startupPartyRecovery = recovery;
		return startConfiguredCandidate(candidate);
	}

	static synchronized boolean startConfiguredForTesting(PhantomPlayersConfig.Settings settings)
	{
		if (_configuredInstance != null)
		{
			return false;
		}
		return startConfiguredCandidate(new PhantomSystem(Objects.requireNonNull(settings), true));
	}

	static synchronized boolean startConfiguredForTesting(PhantomPlayersConfig.Settings settings, PhantomMaterializationLifecyclePort loadObserver)
	{
		if (_configuredInstance != null) { return false; }
		return startConfiguredCandidate(new PhantomSystem(Objects.requireNonNull(settings), true, Objects.requireNonNull(loadObserver)));
	}

	static synchronized boolean startConfiguredForTesting(PhantomPlayersConfig.Settings settings, PhantomMaterializationLifecyclePort loadObserver, java.util.function.Consumer<PhantomPopulationEcologyService.MetadataObservation> metadataObserver)
	{
		if (_configuredInstance != null) { return false; }
		return startConfiguredCandidate(new PhantomSystem(Objects.requireNonNull(settings), true, Objects.requireNonNull(loadObserver), Objects.requireNonNull(metadataObserver)));
	}

	static synchronized boolean startConfiguredForTesting(PhantomPlayersConfig.Settings settings, java.util.function.Consumer<PlanningInspection> inspection,
		PhantomMaterializationLifecyclePort loadObserver, java.util.function.BiPredicate<Player, org.l2jmobius.gameserver.model.actor.Creature> targetScope)
	{
		return startConfiguredForTesting(settings, inspection, loadObserver, targetScope, null);
	}

	static synchronized boolean startConfiguredForTesting(PhantomPlayersConfig.Settings settings, java.util.function.Consumer<PlanningInspection> inspection,
		PhantomMaterializationLifecyclePort loadObserver, java.util.function.BiPredicate<Player, org.l2jmobius.gameserver.model.actor.Creature> targetScope, TestLearning131 learning)
	{
		if (_configuredInstance != null) { return false; }
		if (learning != null && (!Boolean.getBoolean("phantom.learning.train") || PhantomPlayersConfig.isEnabled() || !"OFF".equals(PhantomPlayersConfig.learningSettings().mode())))
		{
			throw new IllegalStateException("TASK131 TEST learning requires the disk master and ordinary learning OFF");
		}
		final var candidate = new PhantomSystem(Objects.requireNonNull(settings), true, Objects.requireNonNull(loadObserver));
		candidate._planningInspection = Objects.requireNonNull(inspection);
		candidate._testFarmTargetScope = Objects.requireNonNull(targetScope);
		candidate._testLearning131 = learning;
		return startConfiguredCandidate(candidate);
	}

	private static boolean startConfiguredCandidate(PhantomSystem candidate)
	{
		try
		{
			if (!candidate.start())
			{
				throw new IllegalStateException("Configured Phantom World skeleton did not start.");
			}
			_configuredInstance = candidate;
			return true;
		}
		catch (RuntimeException e)
		{
			candidate.shutdown();
			throw e;
		}
	}

	public static synchronized OperatorControlResult operatorEnable()
	{ return operatorEnable(_ -> { }); }
	public static synchronized OperatorControlResult operatorEnable(java.util.function.Consumer<PlanningInspection> inspection)
	{ return operatorEnable(inspection, null); }
	public static synchronized OperatorControlResult operatorEnable(java.util.function.Consumer<PlanningInspection> inspection, StartupPartyRecovery recovery)
	{
		if (Shutdown.hasShutdownStarted())
		{
			return operatorControlResult(OperatorControlCode.OWNER_BUSY);
		}
		if (_configuredInstance != null)
		{
			final State actualState = _configuredInstance.snapshot().state();
			if (actualState == State.RUNNING)
			{
				_operatorMode = OperatorMode.ENABLED;
				return operatorControlResult(OperatorControlCode.ALREADY_RUNNING);
			}
			if (actualState == State.STOPPED)
			{
				_configuredInstance = null;
			}
			else
			{
				return operatorControlResult(OperatorControlCode.OWNER_BUSY);
			}
		}

		_operatorMode = OperatorMode.ENABLED;
		if (!PhantomPlayersConfig.isEnabled())
		{
			return operatorControlResult(OperatorControlCode.CONFIG_DISABLED);
		}
		try
		{
			return operatorControlResult(startConfiguredInternal(inspection, recovery) ? OperatorControlCode.STARTED : OperatorControlCode.OWNER_BUSY);
		}
		catch (RuntimeException e)
		{
			System.getLogger(PhantomSystem.class.getName()).log(System.Logger.Level.ERROR, "Phantom World operator startup failed.", e);
			return operatorControlResult(OperatorControlCode.START_FAILED);
		}
	}

	public static OperatorControlResult operatorDrain()
	{
		return requestOperatorStop(OperatorMode.DRAINED, OperatorControlCode.DRAINED, OperatorControlCode.ALREADY_DRAINED);
	}

	public static OperatorControlResult operatorDisable()
	{
		return requestOperatorStop(OperatorMode.DISABLED, OperatorControlCode.DISABLED, OperatorControlCode.ALREADY_DISABLED);
	}

	public static synchronized PhantomPopulationResetService.ResetPreview operatorResetPreview()
	{
		return populationResetService().preview();
	}

	public static PhantomPopulationResetService.ResetResult operatorResetConfirm(String token, boolean reseed)
	{
		final PhantomPopulationResetService service;
		synchronized (PhantomSystem.class)
		{
			service = populationResetService();
		}
		return service.confirm(token, reseed);
	}

	public static synchronized boolean operatorResetCancel()
	{
		return (_populationResetService != null) && _populationResetService.cancel();
	}

	private static PhantomPopulationResetService populationResetService()
	{
		if (_populationResetService == null)
		{
			_populationResetService = new PhantomPopulationResetService(new PhantomPopulationResetService.Lifecycle()
			{
				@Override
				public OperatorControlResult drain()
				{
					return operatorDrain();
				}

				@Override
				public OperatorControlResult reseed()
				{
					return operatorEnable();
				}
			});
		}
		return _populationResetService;
	}

	private static OperatorControlResult requestOperatorStop(OperatorMode requestedMode, OperatorControlCode stoppedCode, OperatorControlCode alreadyCode)
	{
		final PhantomSystem configured;
		synchronized (PhantomSystem.class)
		{
			final boolean alreadyRequested = _operatorMode == requestedMode;
			_operatorMode = requestedMode;
			configured = _configuredInstance;
			if (configured == null)
			{
				return operatorControlResult(alreadyRequested ? alreadyCode : stoppedCode);
			}
		}

		shutdownConfiguredInstance(configured);
		synchronized (PhantomSystem.class)
		{
			return operatorControlResult(_configuredInstance == null ? stoppedCode : OperatorControlCode.SHUTDOWN_FAILED);
		}
	}

	public static boolean shutdownIfStarted()
	{
		final PhantomSystem configured;
		synchronized (PhantomSystem.class) { configured = _configuredInstance; }
		if (configured == null) { return false; }
		if (unsafeStopWait(configured))
		{
			configured.enqueueStopControl();
			return false;
		}
		while (true)
		{
			if (shutdownConfiguredInstance(configured)) { return true; }
			final StopProgress progress = configured._stopProgress;
			if ((progress != null) && (progress.outcome() == StopOutcome.COMPLETE)) { return true; }
			if ((progress == null) || (progress.outcome() != StopOutcome.PENDING)) { return false; }
			try { Thread.sleep(10); }
			catch (InterruptedException failure) { Thread.currentThread().interrupt(); return false; }
		}
	}

	private static boolean unsafeStopWait(PhantomSystem configured)
	{
		return Thread.holdsLock(PhantomSystem.class) || Thread.holdsLock(configured)
			|| (org.l2jmobius.gameserver.model.actor.PlayerNativeWork.inheritedPlayer() != null)
			|| Thread.currentThread().getName().startsWith("L2jMobius ");
	}

	private void enqueueStopControl()
	{
		synchronized (this) { if (_stopControlQueued) { return; } _stopControlQueued = true; }
		final var future = org.l2jmobius.commons.threads.ThreadPool.schedule(() ->
		{
			try { shutdownConfiguredInstance(this); }
			finally
			{
				synchronized (this) { _stopControlQueued = false; }
				final var progress = _stopProgress;
				if ((progress != null) && (progress.outcome() == StopOutcome.PENDING)) { enqueueStopControl(); }
			}
		}, 10);
		if (future == null) { synchronized (this) { _stopControlQueued = false; } }
	}

	private static boolean shutdownConfiguredInstance(PhantomSystem configured)
	{
		synchronized (PhantomSystem.class)
		{
			if (_configuredInstance != configured)
			{
				return false;
			}
		}
		final boolean stopped = configured.shutdown();
		synchronized (PhantomSystem.class)
		{
			if ((_configuredInstance == configured) && (configured._state == State.STOPPED))
			{
				_configuredInstance = null;
			}
		}
		return stopped;
	}

	private static OperatorControlResult operatorControlResult(OperatorControlCode code)
	{
		final OperatorStatus status = operatorStatus();
		return new OperatorControlResult(code, status.operatorMode(), status.desiredRuntimeEnabled(), status.runtimeConfigured(), status.runtimeState());
	}

	public static synchronized boolean hasConfiguredInstance()
	{
		return _configuredInstance != null;
	}

	public static synchronized OperatorStatus operatorStatus()
	{
		final PhantomPlayersConfig.Settings settings = PhantomPlayersConfig.settings();
		final PhantomSystem configured = _configuredInstance;
		if (configured == null)
		{
			return OperatorStatus.notRunning(settings.enabled(), settings.diagnosticsEnabled(), _operatorMode);
		}
		final Snapshot snapshot = configured.snapshot();
		final PhantomMetrics.Snapshot metrics = snapshot.metrics();
		final PhantomPopulationEcologyService.Snapshot ecology = configured._populationManager == null ? PhantomPopulationEcologyService.Snapshot.disabled() : configured._populationManager.ecologySnapshot();
		final PhantomPopulationManager.AdmissionSnapshot admission = configured._populationManager == null ? PhantomPopulationManager.AdmissionSnapshot.inactive() : configured._populationManager.admissionSnapshot();
		final PhantomPresenceRegistry.Snapshot presence = configured._populationManager == null ? new PhantomPresenceRegistry.Snapshot(0, 0, 0) : configured._populationManager.presence().snapshot();
		final var registry = configured._topologyService == null ? new org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyProfileRegistry.RegistrySnapshot(0, 0, 0, 0, 0) : configured._topologyService.registrySnapshot();
		final String periodicOwner = configured._populationEcology == null ? "DISABLED_BY_CONFIG" : "ECOLOGY";
		final int localSignaled = configured._humanLocality == null ? 0 : configured._humanLocality.localCount();
		final long worldMaterialized = configured._materializationService == null ? 0 : configured._materializationService.snapshot().materializations().stream().filter(entry -> (entry.state() == org.l2jmobius.gameserver.phantoms.player.PhantomMaterializedPlayer.State.ACTIVE) && entry.worldPresent()).count();
		final java.util.Map<String, Integer> levelHistogram;
		try
		{
			levelHistogram = ecology.enabled() ? configured._populationManager.currentLevelHistogram() : java.util.Map.of();
		}
		catch (RuntimeException exception)
		{
			return OperatorStatus.readFailure(settings.enabled(), settings.diagnosticsEnabled(), _operatorMode, snapshot, metrics, ecology, admission, worldMaterialized, presence, registry, periodicOwner, localSignaled);
		}
		return new OperatorStatus(
			settings.enabled(),
			settings.diagnosticsEnabled(),
			_operatorMode,
			desiredRuntimeEnabled(settings.enabled(), _operatorMode),
			true,
			snapshot.state(),
			snapshot.scheduler().state(),
			snapshot.decision().state(),
			metrics.activeCurrent(),
			metrics.activePeak(),
			metrics.activity().stateCounts(),
			snapshot.scheduler().overloadLevel(),
			snapshot.scheduler().peakOverloadLevel(),
			snapshot.scheduler().ready(),
			snapshot.scheduler().due(),
			snapshot.scheduler().capacity(),
			metrics.queueAccepted(),
			metrics.queueRejected(),
			metrics.shutdownFailures(),
			ecology,
			levelHistogram,
			snapshot.selectedTrace(),
			admission,
			worldMaterialized,
			presence,
			registry,
			periodicOwner,
			localSignaled);
	}

	/** Bounded read-only population census, including creation failures and pulse work. */
	public static synchronized PhantomPopulationManager.Snapshot operatorPopulationSnapshot()
	{
		return (_configuredInstance == null) || (_configuredInstance._populationManager == null)
			? PhantomPopulationManager.Snapshot.inactive() : _configuredInstance._populationManager.snapshot();
	}

	/** Snapshot the materialization registry without evaluating retention or advancing the native evidence clock. */
	public static synchronized java.util.Optional<PhantomMaterializationService.MaterializationSnapshot> operatorMaterialization(long profileId)
	{
		final PhantomSystem configured = _configuredInstance;
		return configured == null || configured._materializationService == null ? java.util.Optional.empty() : configured._materializationService.find(profileId);
	}

	public static synchronized java.util.Optional<OperatorAdmissionProfile> operatorAdmissionProfile(long profileId)
	{
		final PhantomSystem configured = _configuredInstance;
		if ((profileId <= 0) || (configured == null) || (configured._populationManager == null))
		{
			return java.util.Optional.empty();
		}
		return configured._populationManager.admissionProfile(profileId).map(admission -> new OperatorAdmissionProfile(admission,
			configured._scheduler == null ? null : configured._scheduler.find(profileId).orElse(null),
			configured._materializationService == null ? null : configured._materializationService.find(profileId).orElse(null),
			configured._materializationActivity == null ? null : configured._materializationActivity.diagnosticFailures().get(profileId),
			configured._populationManager.presence().busyReason(profileId),
			configured._populationEcology == null ? null : configured._populationEcology.dueSnapshot(profileId),
			(configured._humanLocality != null) && configured._humanLocality.isLocal(profileId),
			(configured._humanLocality != null) && configured._humanLocality.isNativeVisible(profileId),
			configured._materializationRetention == null ? java.util.Set.of() : configured._materializationRetention.observe(profileId).reasons()));
	}

	/** Read-only topology and locality state for one operator-selected ordinary profile. */
	public static synchronized java.util.Optional<OperatorLocalityTarget> operatorLocalityTarget(long profileId)
	{
		final PhantomSystem configured = _configuredInstance;
		if ((profileId <= 0) || (configured == null) || (configured._state != State.RUNNING) || (configured._topologyService == null))
		{
			return java.util.Optional.empty();
		}
		return configured._topologyService.findProfile(profileId)
			.filter(profile -> profile.point() != null)
			.map(profile -> new OperatorLocalityTarget(profile.profileId(), profile.point(), profile.nodeId(), profile.topologyGeneration()));
	}

	/** Observation setup only: durable READY and calendar participation do not grant native admission. */
	public static synchronized java.util.Optional<OperatorLocalityTarget> operatorSetupLocalityTarget(long profileId)
	{
		final PhantomSystem configured = _configuredInstance;
		if ((profileId <= 0) || (configured == null) || (configured._state != State.RUNNING) || (configured._populationManager == null) || (configured._backgroundService == null)) { return java.util.Optional.empty(); }
		final var admission = configured._populationManager.admissionProfile(profileId).orElse(null);
		if ((admission == null) || (admission.populationState() != org.l2jmobius.gameserver.phantoms.population.PhantomPopulationState.State.READY) || !admission.calendarOnline()) { return java.util.Optional.empty(); }
		final var durable = configured._backgroundService.acquisitionSnapshot(profileId).orElse(null);
		if ((durable == null) || (durable.state() != org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.State.READY) || (durable.identity().profileId() != profileId)) { return java.util.Optional.empty(); }
		final int objectId = durable.identity().characterObjectId();
		if ((org.l2jmobius.gameserver.model.World.getInstance().findObject(objectId) != null) || (PhantomIdentityLeaseRegistry.getInstance().getOwnerKind(objectId) != null) || org.l2jmobius.gameserver.taskmanagers.PlayerAutoSaveTaskManager.getInstance().containsObjectId(objectId)) { return java.util.Optional.empty(); }
		return operatorLocalityTarget(profileId).filter(target -> target.committedPosition().instanceId() == 0);
	}

	/** Addressable M1 read: a live Player wins over the durable anchor only with a stable lifecycle epoch. */
	public static synchronized java.util.Optional<OperatorM1TargetSnapshot> operatorM1TargetSnapshot(long profileId)
	{
		return operatorM1TargetSnapshot(profileId, null);
	}

	/** Capture client eligibility with the same verified Player and lifecycle epoch as its live position. */
	public static synchronized java.util.Optional<OperatorM1TargetSnapshot> operatorM1TargetSnapshot(long profileId, Player human)
	{
		final PhantomSystem configured = _configuredInstance;
		if ((profileId <= 0) || (configured == null) || (configured._state != State.RUNNING) || (configured._topologyService == null) || (configured._materializationService == null) || (configured._populationManager == null))
		{
			return java.util.Optional.empty();
		}
		return configured._topologyService.findProfile(profileId).filter(profile -> profile.point() != null).map(profile -> m1TargetSnapshot(configured, profile.profileId(), profile.point(), profile.topologyGeneration(), human));
	}

	/** One bounded INITIAL scan; later M1 phases use operatorM1TargetSnapshot for one selected id. */
	public static synchronized java.util.List<OperatorM1TargetSnapshot> operatorM1CandidateSnapshots(PhantomTopologyPoint human, long maxDistanceSquared2D)
	{
		return operatorM1CandidateSnapshots(human, maxDistanceSquared2D, java.util.Set.of());
	}

	/** Selector exclusion does not alter the naturally scheduled observation cohort. */
	public static synchronized java.util.List<OperatorM1TargetSnapshot> operatorM1CandidateSnapshots(PhantomTopologyPoint human, long maxDistanceSquared2D, java.util.Set<Long> excludedProfileIds)
	{
		Objects.requireNonNull(human);
		Objects.requireNonNull(excludedProfileIds);
		if ((excludedProfileIds.size() > 1) || excludedProfileIds.stream().anyMatch(id -> (id == null) || (id <= 0))) { throw new IllegalArgumentException("M1_SELECTOR_EXCLUSION_INVALID"); }
		final PhantomSystem configured = _configuredInstance;
		if ((configured == null) || (configured._state != State.RUNNING) || (configured._topologyService == null) || (configured._materializationService == null) || (configured._populationManager == null) || (maxDistanceSquared2D < 0))
		{
			return java.util.List.of();
		}
		final java.util.List<OperatorM1TargetSnapshot> candidates = new java.util.ArrayList<>();
		for (var profile : configured._topologyService.listProfiles())
		{
			if (excludedProfileIds.contains(profile.profileId()) || (profile.point() == null) || configured._populationManager.admissionProfile(profile.profileId()).filter(admission -> admission.populationState() == org.l2jmobius.gameserver.phantoms.population.PhantomPopulationState.State.READY).isEmpty())
			{
				continue;
			}
			final OperatorM1TargetSnapshot candidate = m1TargetSnapshot(configured, profile.profileId(), profile.point(), profile.topologyGeneration(), null);
			if ((candidate.observedPosition() != null) && (candidate.observedPosition().instanceId() == human.instanceId()) && (human.distanceSquared2D(candidate.observedPosition()) <= maxDistanceSquared2D))
			{
				candidates.add(candidate);
			}
		}
		candidates.sort(java.util.Comparator.comparingLong((OperatorM1TargetSnapshot candidate) -> human.distanceSquared2D(candidate.observedPosition())).thenComparingLong(OperatorM1TargetSnapshot::profileId));
		return java.util.List.copyOf(candidates.subList(0, Math.min(128, candidates.size())));
	}

	/** Freeze calendar-online READY neighbours even when their technical materialization has failed. */
	public static synchronized java.util.List<Long> operatorM1NaturalCohortProfileIds(PhantomTopologyPoint human)
	{
		Objects.requireNonNull(human);
		final PhantomSystem configured = _configuredInstance;
		if ((configured == null) || (configured._state != State.RUNNING) || (configured._topologyService == null) || (configured._materializationService == null) || (configured._populationManager == null)) { return java.util.List.of(); }
		final java.util.List<Long> cohort = new java.util.ArrayList<>();
		for (var profile : configured._topologyService.listProfiles())
		{
			if ((profile.point() == null) || configured._populationManager.admissionProfile(profile.profileId()).filter(admission -> (admission.populationState() == org.l2jmobius.gameserver.phantoms.population.PhantomPopulationState.State.READY) && admission.calendarOnline()).isEmpty()) { continue; }
			final var candidate = m1TargetSnapshot(configured, profile.profileId(), profile.point(), profile.topologyGeneration(), null);
			final var point = candidate.observedPosition() == null ? profile.point() : candidate.observedPosition();
			if (org.l2jmobius.gameserver.phantoms.topology.PhantomNativeLocalityEnvelope.couldKnow(human, point)) { cohort.add(profile.profileId()); }
		}
		cohort.sort(Long::compare);
		return java.util.List.copyOf(cohort);
	}

	private static Map<String, String> nativeEvidence(Player player, long epoch)
	{
		final var owner = player.getNativeWorkOwner();
		if ((owner == null) || !owner.isCurrent() || (owner.player() != player) || (owner.epoch() != epoch) || (owner.evidence() == null) || !owner.evidence().matches(player.getObjectId(), epoch)) { return Map.of(); }
		return owner.evidence().snapshot().scalarMap();
	}

	private static OperatorM1TargetSnapshot m1TargetSnapshot(PhantomSystem configured, long profileId, PhantomTopologyPoint committed, long committedSequence, Player human)
	{
		final var first = configured._materializationService.find(profileId).orElse(null);
		final int objectId = first == null ? 0 : first.characterObjectId();
		final WorldObject worldObject = objectId <= 0 ? null : World.getInstance().findObject(objectId);
		final Player player = worldObject instanceof Player live ? live : null;
		final boolean verified = (first != null) && (first.state() == org.l2jmobius.gameserver.phantoms.player.PhantomMaterializedPlayer.State.ACTIVE) && first.worldPresent() && first.identityLeaseRetained() && first.outboundAttached() && (player != null) && (player.getClient() == null) && player.isOnline() && (World.getInstance().getPlayer(objectId) == player) && (PhantomIdentityLeaseRegistry.getInstance().getOwnerKind(objectId) == PhantomIdentityLeaseRegistry.OwnerKind.PHANTOM);
		final Location location = verified ? player.getLocation().clone() : null;
		final var second = configured._materializationService.find(profileId).orElse(null);
		final boolean stable = verified && (second != null) && (second.state() == first.state()) && (second.characterObjectId() == objectId) && (second.materializedAtNanos() == first.materializedAtNanos()) && second.worldPresent() && (World.getInstance().findObject(objectId) == player);
		final boolean safelyStored = first == null ? configured._populationManager.presence().state(profileId) == PhantomPresenceRegistry.Presence.AVAILABLE : (first.state() == org.l2jmobius.gameserver.phantoms.player.PhantomMaterializedPlayer.State.STORED) && !first.worldPresent() && !first.identityLeaseRetained() && (worldObject == null) && (PhantomIdentityLeaseRegistry.getInstance().getOwnerKind(objectId) == null);
		final var state = first == null ? safelyStored ? org.l2jmobius.gameserver.phantoms.player.PhantomMaterializedPlayer.State.STORED : null : first.state();
		final PhantomTopologyPoint livePoint = stable ? new PhantomTopologyPoint(location.getX(), location.getY(), location.getZ(), location.getInstanceId()) : null;
		final var choice = LocalPlayM1Observation.select(committed, state, stable, livePoint, safelyStored);
		final WorldObject nativeTarget = stable ? player.getTarget() : null;
		return new OperatorM1TargetSnapshot(profileId, objectId, first == null ? 0 : first.materializedAtNanos(), System.nanoTime(), committed, committedSequence, choice.observed(), choice.source(), stable, first != null && first.worldPresent(), first == null ? (safelyStored ? "STORED" : "UNAVAILABLE") : first.state().name(), stable && player.isOnline(), stable && (human != null) && player.isVisibleFor(human), stable && player.isMoving(), stable && player.isAttackingNow(), stable && player.isCastingNow(), stable && player.isAutoPlaying(), nativeTarget == null ? 0 : nativeTarget.getObjectId(), (nativeTarget instanceof org.l2jmobius.gameserver.model.actor.Attackable attackable) && attackable.isMonster() && !attackable.isDead(), stable ? nativeEvidence(player, first.materializedAtNanos()) : Map.of());
	}

	public static synchronized boolean operatorHumanLocality(long profileId)
	{
		final PhantomSystem configured = _configuredInstance;
		return (profileId > 0) && (configured != null) && (configured._state == State.RUNNING) && (configured._humanLocality != null) && configured._humanLocality.isLocal(profileId);
	}

	/** Disjoint census from the actual native owners and World; schedule admission is never a physical count. */
	/** Disjoint projection of the existing owners' current World identities; never permit accounting. */
	public static Map<String, Long> coordinationWorldCounts(java.util.Set<Integer> world, java.util.Set<Integer> managed, java.util.Set<Integer> merchants, java.util.Set<Integer> humans)
	{
		Objects.requireNonNull(world); Objects.requireNonNull(managed); Objects.requireNonNull(merchants); Objects.requireNonNull(humans);
		long physical = 0, offline = 0, human = 0, other = 0;
		for (int id : world)
		{
			if (managed.contains(id)) { physical++; }
			else if (merchants.contains(id)) { offline++; }
			else if (humans.contains(id)) { human++; }
			else { other++; }
		}
		return Map.of("materializedManaged",physical,"nativeOfflineMerchants",offline,"humanOnline",human,"worldOther",other,"worldTotal",(long)world.size());
	}
	public static Map<String, Object> operatorCoordinationCensus()
	{
		final PhantomSystem configured;
		synchronized (PhantomSystem.class) { configured = _configuredInstance; }
		if (configured == null || configured._materializationService == null || configured._populationManager == null) { return Map.of(); }
		final var world = java.util.List.copyOf(World.getInstance().getPlayers());
		final var lifecycle = configured._materializationService.snapshot();
		final var ordinary = lifecycle.materializations().stream().filter(entry -> entry.worldPresent() && !configured.physicalScoutReserved(entry.profileId())).toList();
		final var ordinaryIds = ordinary.stream().map(entry -> entry.characterObjectId()).collect(java.util.stream.Collectors.toSet());
		final var managed = lifecycle.materializations().stream().filter(entry -> entry.worldPresent()).map(entry -> entry.characterObjectId()).collect(java.util.stream.Collectors.toSet());
		final long scoutsWorld = world.stream().filter(player -> (player.isDedicatedGeoScout() && configured._materializationService.ownsCharacterObjectId(player.getObjectId()))
			|| (managed.contains(player.getObjectId()) && !ordinaryIds.contains(player.getObjectId()))).count();
		world.stream().filter(Player::isDedicatedGeoScout).map(Player::getObjectId).filter(configured._materializationService::ownsCharacterObjectId).forEach(managed::add);
		final var merchants = configured._offlineMerchantService == null ? java.util.Set.<Integer>of() : java.util.Set.copyOf(configured._offlineMerchantService.characterIds());
		final var managedWorld = world.stream().filter(player -> managed.contains(player.getObjectId())).toList();
		final var humans = world.stream().filter(player -> !managed.contains(player.getObjectId()) && !merchants.contains(player.getObjectId()) && humanObserver(player)).toList();
		final var worldCounts = coordinationWorldCounts(world.stream().map(Player::getObjectId).collect(java.util.stream.Collectors.toSet()),managed,merchants,humans.stream().map(Player::getObjectId).collect(java.util.stream.Collectors.toSet()));
		final var admitted = configured._populationManager.admissionSnapshot();
		final var groups = configured._logicalParties == null ? java.util.List.<org.l2jmobius.gameserver.phantoms.party.PhantomPartyPersistencePort.StoredLogicalGroup>of() : configured._logicalParties.knownGroups();
		final var worldIds = managedWorld.stream().map(Player::getObjectId).collect(java.util.stream.Collectors.toSet());
		final var physicalProfiles = lifecycle.materializations().stream().filter(entry -> entry.worldPresent() && worldIds.contains(entry.characterObjectId())).map(entry -> entry.profileId()).collect(java.util.stream.Collectors.toSet());
		final var pending = configured._scheduler.list().stream().filter(slot -> slot.requestedState() == org.l2jmobius.gameserver.phantoms.activity.PhantomActivityState.ACTIVE && !physicalProfiles.contains(slot.profileId())).toList();
		final Map<String, Long> denied = pending.stream().collect(java.util.stream.Collectors.groupingBy(slot -> slot.lastTransitionReason().isBlank() ? "WAIT_UNKNOWN" : slot.lastTransitionReason(), java.util.TreeMap::new, java.util.stream.Collectors.counting()));
		final Map<String, Object> result = new java.util.LinkedHashMap<>();
		final int ordinaryWorld = (int) world.stream().filter(player -> ordinaryIds.contains(player.getObjectId())).count();
		result.put("durableManaged", configured._populationManager.snapshot().managed()); result.put("calendarActive", admitted.desiredActive()); result.put("scheduledEligible", admitted.eligibleActive()); result.put("presenceAdmitted", admitted.admittedActive());
		result.put("logicalPartyCount", groups.size()); result.put("logicalPartyMembers", groups.stream().mapToInt(row -> row.group().members().size()).sum());
		result.put("logicalInventoryComplete", configured._logicalParties != null && configured._logicalParties.inventoryComplete());
		result.put("materializedManaged", worldCounts.get("materializedManaged").intValue()); result.put("physicalTarget", configured.physicalTarget()); result.put("physicalCap", lifecycle.physicalCeiling());
		result.put("ordinaryWorld", ordinaryWorld); result.put("scoutWorld", scoutsWorld);
		result.put("ordinaryActionAdmission", ordinary.stream().filter(entry -> entry.actionAdmissionOpen() && worldIds.contains(entry.characterObjectId())).count());
		result.put("occupiedPhysicalSlots", lifecycle.occupiedSlots()); result.put("retainedPhysicalSlots", Math.max(0, lifecycle.occupiedSlots() - managedWorld.size()));
		result.put("physicalTargetDeficit", Math.max(0, configured.physicalTarget() - ordinaryWorld));
		result.put("physicalTargetReason", ordinaryWorld >= configured.physicalTarget() ? "TARGET_MET"
			: lifecycle.occupiedSlots() >= lifecycle.physicalCeiling() ? "WAIT_PHYSICAL_CAPACITY"
			: configured._populationManager.snapshot().managed() < configured.physicalTarget() ? "INSUFFICIENT_DURABLE_MANAGED"
			: admitted.eligibleActive() < configured.physicalTarget() ? "WAIT_CALENDAR_OR_READINESS"
			: admitted.admittedActive() < configured.physicalTarget() ? "WAIT_PRESENCE_QUOTA" : "WAIT_RECONCILE");
		result.put("materializationPending", pending.size()); result.put("materializationDeniedByReason", Map.copyOf(denied));
		result.put("nativeOfflineMerchants", worldCounts.get("nativeOfflineMerchants")); result.put("humanOnline", worldCounts.get("humanOnline").intValue()); result.put("worldTotal", worldCounts.get("worldTotal").intValue());
		result.put("worldOther", worldCounts.get("worldOther"));
		result.put("nativePartyCount", managedWorld.stream().map(Player::getParty).filter(Objects::nonNull).distinct().count());
		result.put("backgroundGroupCount", groups.stream().filter(row -> row.group().phase() == org.l2jmobius.gameserver.phantoms.party.PhantomLogicalParty.Phase.BACKGROUND).count());
		return Map.copyOf(result);
	}

	public static synchronized Map<String, String> operatorReadinessProgress(long profileId)
	{
		final PhantomSystem configured = _configuredInstance;
		if ((configured == null) || (configured._populationEcology == null)) { return Map.of(); }
		final var progress = configured._populationEcology.progressSnapshot(profileId);
		final Map<String, String> result = new java.util.LinkedHashMap<>();
		result.put("ordinaryQueued", Integer.toString(progress.ordinaryQueued()));
		result.put("urgentQueued", Integer.toString(progress.urgentQueued()));
		result.put("workerState", progress.workerState());
		result.put("activeProfile", Long.toString(progress.activeProfile()));
		result.put("currentStage", progress.currentStage());
		result.put("enqueueAgeMillis", Long.toString(progress.enqueueAgeMillis()));
		result.put("lastProgressAgeMillis", Long.toString(progress.lastProgressAgeMillis()));
		result.put("nextWakeMillis", Long.toString(progress.nextWakeMillis()));
		result.put("nextRetryMillis", Long.toString(progress.nextRetryMillis()));
		result.put("historicalStatus", progress.historicalStatus());
		result.put("historicalRequestId", progress.requestId());
		result.put("innerCursorMinute", Long.toString(progress.innerCursorMinute()));
		result.put("innerTargetMinute", Long.toString(progress.targetMinute()));
		result.put("innerRevision", Long.toString(progress.innerRevision()));
		final var preparation = configured._populationEcology.preparationSnapshot();
		result.put("physicalCount", Integer.toString(preparation.physicalCount()));
		result.put("admittedPreparationCount", Integer.toString(preparation.admittedPreparationCount()));
		result.put("waitingPreparationCount", Integer.toString(preparation.waitingPreparationCount()));
		result.put("focusId", Long.toString(preparation.focusId()));
		result.put("focusAgeMillis", Long.toString(preparation.focusAgeMillis()));
		result.put("oldestWaitMillis", Long.toString(preparation.oldestWaitMillis()));
		result.put("runnableOrdinary", Integer.toString(preparation.runnableOrdinary()));
		result.put("reservedPaused", Integer.toString(preparation.reservedPaused()));
		result.put("committedIntervals", Integer.toString(preparation.committedIntervals()));
		result.put("elapsedBatchMillis", Long.toString(preparation.elapsedBatchMillis()));
		final var resize = configured._populationManager.resizeSnapshot();
		result.put("participants", Integer.toString(resize.participants()));
		result.put("retiredReserve", Integer.toString(resize.retiredReserve()));
		result.put("resizePending", Integer.toString(resize.pendingRetirements()));
		result.put("resizePhase", resize.phase());
		if (configured._humanLocality != null)
		{
			result.put("signalDelivery", String.valueOf(configured._humanLocality.deliverySnapshot().get(profileId)));
			result.put("localityOverflow", Boolean.toString(configured._humanLocality.physicalSnapshot().overflow()));
		}
		return Map.copyOf(result);
	}

	/** Bounded observer-only life facts from the same native and durable owners, without advancing them. */
	public static synchronized Map<String, String> operatorLifeProgress(long profileId)
	{
		final PhantomSystem configured = _configuredInstance;
		if (configured == null || configured._state != State.RUNNING) { return Map.of(); }
		final Map<String, String> result = new java.util.LinkedHashMap<>();
		if (configured._partyCoordinator != null)
		{
			result.put("party.rendezvous", configured._partyCoordinator.rendezvousProgress(profileId));
			result.put("party.claim", configured._partyCoordinator.claim(profileId).toString());
			result.put("party.route.reason", configured._partyCoordinator.autonomousFarmRouteReason(profileId));
		}
		if (configured._visibleFarmTravel != null)
		{
			result.put("farm.travel.reason", configured._visibleFarmTravel.reason(profileId));
			final var failure = configured._visibleFarmTravel.lastFailure(profileId);
			if (failure != null) { result.put("farm.travel.proof", failure.proof().diagnostic()); }
		}
		operatorM1TargetSnapshot(profileId).ifPresent(snapshot -> result.put("native", snapshot.toString()));
		if (configured._visibleAutoPlay != null) { result.put("native.autoplay", configured._visibleAutoPlay.snapshotContinuation(profileId).scalarMap().toString()); }
		final var commerce = configured._commerceReceiptStore == null ? null : configured._commerceReceiptStore.find(profileId).map(PhantomCommerceReceiptStore.VersionedReceipt::receipt).orElse(null);
		if (commerce != null) { result.put("commerce", commerce.toString()); }
		if (configured._materializationService != null)
		{
			final var entry = configured._materializationService.find(profileId).orElse(null);
			final var player = entry == null ? null : World.getInstance().getPlayer(entry.characterObjectId());
			if (player != null && player.getNativeWorkOwner() instanceof org.l2jmobius.gameserver.phantoms.player.PhantomNativeWorkScope scope
				&& scope.isCurrent() && scope.epoch() == entry.materializedAtNanos())
			{
				final var fields = scope.diagnosticScalars();
				final var bounded = new java.util.LinkedHashMap<String, String>();
				for (String key : java.util.List.of("nativeOwnerOutstanding", "nativeOwnerPendingTimers", "nativeOwnerWork", "nativeOwnerState", "nativeOwnerFailure", "nativeOwnerCheckpoint", "nativeCheckpointStage", "nativeCheckpointOutcome", "nativeCheckpointReason", "nativeCheckpointFirstClass", "nativeCheckpointFirstMessage"))
				{
					final String value = fields.getOrDefault(key, ""); bounded.put(key, value.substring(0, Math.min(256, value.length())));
				}
				result.put("native.owner", bounded.toString());
				result.put("native.vitals", "NONATOMIC;hp=" + player.getCurrentHp() + '/' + player.getMaxHp() + ";mp=" + player.getCurrentMp() + '/' + player.getMaxMp() + ";dead=" + player.isDead() + ";sitting=" + player.isSitting() + ";combat=" + player.isInCombat() + ";admission=" + entry.actionAdmissionOpen() + ";transaction=" + player.isProcessingTransaction());
				result.put("native.economy", "EXP=" + player.getExp() + ";SP=" + player.getSp() + ";adena=" + player.getAdena() + ";receiptItem=" + (commerce == null ? 0 : commerce.request().itemId()) + ";receiptStock=" + (commerce == null ? 0 : player.getInventory().getInventoryItemCount(commerce.request().itemId(), -1)));
				result.put("native.inventory", "NONATOMIC_BOUNDED32=" + player.getInventory().getItems().stream().sorted(java.util.Comparator.comparingInt(org.l2jmobius.gameserver.model.item.instance.Item::getObjectId)).limit(32).map(item -> item.getObjectId() + ":" + item.getId() + ':' + item.getCount() + ':' + item.getItemLocation() + ':' + item.isEquipped()).toList());
				result.put("native.warehouse", "NONATOMIC_BOUNDED32=" + player.getWarehouse().getItems().stream().sorted(java.util.Comparator.comparingInt(org.l2jmobius.gameserver.model.item.instance.Item::getObjectId)).limit(32).map(item -> item.getObjectId() + ":" + item.getId() + ':' + item.getCount() + ':' + item.getItemLocation()).toList());
				result.put("native.skills", "spoil=" + player.getSkillLevel(254) + ";sweep=" + player.getSkillLevel(42) + ";crystallize=" + player.getSkillLevel(248));
			}
		}
		if (configured._ordinaryDeathRecovery != null)
		{
			result.put("recovery", configured._ordinaryDeathRecovery.observation(profileId).toString());
			result.put("recovery.owner", configured._ordinaryDeathRecovery.snapshot().toString());
		}
		if (configured._decisionEngine != null) { result.put("decision", configured._decisionEngine.find(profileId).toString()); }
		if (configured._historicalBackgroundService != null)
		{
			result.put("historical.permitsDecision", Boolean.toString(configured._historicalBackgroundService.permitsDecision(profileId)));
			result.put("historical.visibleRecovery", configured._historicalBackgroundService.visibleRecoveryReason(profileId));
			result.put("historical.visiblePreparation", configured._historicalBackgroundService.visiblePreparationStage(profileId));
		}
		if (configured._learningJourney != null) { result.put("learning", configured._learningJourney.automaticIntent(profileId).toString()); }
		if (configured._supplyJourney != null) { result.put("supply", configured._supplyJourney.automaticIntent(profileId).toString()); result.put("supply.reason", configured._supplyJourney.reason(profileId)); }
		if (configured._questInstanceService != null)
		{
			result.put("career", configured._questInstanceService.autonomousIntent(profileId).toString());
			result.put("career.native", configured._questInstanceService.autonomousObservation(profileId).toString());
			result.put("career.travel", configured._questInstanceService.autonomousTravelEvidence(profileId));
		}
		return Map.copyOf(result);
	}

	/** Passive work and preparation facts for the operator's already selected farm profiles. */
	public static synchronized String operatorFarmWork(long profileId)
	{
		final var configured = _configuredInstance;
		if (configured == null || configured._state != State.RUNNING || configured._populationManager == null) { return "unavailable"; }
		final var admission = configured._populationManager.admissionProfile(profileId).orElse(null);
		if (admission == null) { return "unknown_profile"; }
		final var activity = configured._scheduler.find(profileId).orElse(null);
		final var decision = configured._decisionEngine.find(profileId).orElse(null);
		final var ecology = configured._populationEcology == null ? null : configured._populationEcology.dueSnapshot(profileId);
		return "calendar:" + admission.desiredState() + ",admission:" + admission.reason()
			+ ",readiness:" + (ecology == null ? "disabled" : ecology.reason())
			+ (activity == null ? "" : ",state:" + activity.effectiveState() + ",requested:" + activity.requestedState() + ",transition:" + activity.lastTransitionReason())
			+ (decision == null ? "" : ",goal:" + decision.goalType() + "." + decision.goalRevision() + ",candidate:" + decision.selectedCandidateKey() + ",result:" + decision.lastResult() + ",decisionReason:" + decision.reasonKey())
			+ ",preparation:" + configured._historicalBackgroundService.visiblePreparationStage(profileId)
			+ ",recovery:" + configured._historicalBackgroundService.visibleRecoveryReason(profileId)
			+ ",travel:" + configured._visibleFarmTravel.reason(profileId)
			+ ",supply:" + configured._supplyJourney.reason(profileId);
	}

	public static synchronized List<Long> operatorNativeOrdinaryProfiles()
	{
		final var configured = _configuredInstance;
		if (configured == null || configured._state != State.RUNNING || configured._materializationService == null) { return List.of(); }
		return configured._materializationService.list().stream().filter(lifetime -> lifetime.worldPresent() && lifetime.actionAdmissionOpen()
			&& !configured.physicalScoutReserved(lifetime.profileId())).map(lifetime -> lifetime.profileId()).sorted().limit(4).toList();
	}

	/** Read-only test of the production prewarm gates for a consented human point. */
	public static synchronized boolean operatorCanPrewarmAt(long profileId, PhantomTopologyPoint human)
	{
		final PhantomSystem configured = _configuredInstance;
		return (profileId > 0) && (configured != null) && (configured._state == State.RUNNING) && (configured._humanLocality != null) && configured._humanLocality.canPrewarmAt(profileId, human);
	}

	/** Bounded read-only census of naturally visible ordinary Players for the same Pilot lease. */
	public static synchronized Map<String, String> operatorVisibleLifeCensus(Player human)
	{
		return operatorVisibleLifeCensus(human, 0);
	}

	/** Small pages preserve the existing 64 KiB Pilot result contract. */
	public static synchronized Map<String, String> operatorVisibleLifeCensus(Player human, long afterProfileId)
	{
		final PhantomSystem configured = _configuredInstance;
		final Map<String, String> result = new java.util.LinkedHashMap<>();
		if ((configured == null) || (configured._state != State.RUNNING) || (configured._backgroundService == null) || (configured._materializationService == null))
		{
			return Map.of("censusCount", "0");
		}
		int count = 0;
		int eligible = 0;
		long nextProfileId = 0;
		long lastIncludedProfileId = afterProfileId;
		final var backgroundStatus = configured._backgroundService.snapshot().state();
		result.put("censusBackgroundService", backgroundStatus.name());
		for (var entry : configured._materializationService.snapshot().materializations().stream().filter(value -> value.worldPresent()).sorted(java.util.Comparator.comparingLong(value -> value.profileId())).toList())
		{
			if (entry.profileId() <= afterProfileId) { continue; }
			final var object = World.getInstance().findObject(entry.characterObjectId());
			if (!(object instanceof Player player) || !player.isOnline() || !player.isVisibleFor(human) || (player.getInstanceId() != human.getInstanceId()) || !World.getInstance().getRegion(human).isSurroundingRegion(World.getInstance().getRegion(player)))
			{
				continue;
			}
			PhantomGoal goal;
			try
			{
				goal = configured._backgroundService.ordinaryGoal(entry.profileId()).orElse(null);
			}
			catch (RuntimeException exception)
			{
				goal = null;
			}
			final var spec = goal == null ? null : org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundGoalSpec.parse(goal.status() == PhantomGoalStatus.ACTIVE ? goal : goal.withStatus(PhantomGoalStatus.ACTIVE));
			final var runtime = configured._decisionEngine.find(entry.profileId()).orElse(null);
			final String prefix = "census" + (++count) + ".";
			result.put(prefix + "profileId", Long.toString(entry.profileId()));
			result.put(prefix + "objectId", Integer.toString(player.getObjectId()));
			result.put(prefix + "materializedAtNanos", Long.toString(entry.materializedAtNanos()));
			result.put(prefix + "materializationState", entry.state().name());
			result.put(prefix + "actionAdmissionOpen", Boolean.toString(entry.actionAdmissionOpen()));
			result.put(prefix + "admittedActionCount", Integer.toString(entry.admittedActionCount()));
			result.put(prefix + "cleanupPhase", entry.cleanupPhase().name());
			result.put(prefix + "cleanupFailurePhase", entry.cleanupFailurePhase().name());
			result.put(prefix + "cleanupFailureClass", entry.cleanupFailureClass());
			result.put(prefix + "cleanupFailureMessage", entry.cleanupFailureMessage());
			result.put(prefix + "cleanupFailureSequence", Long.toString(entry.cleanupFailureSequence()));
			result.put(prefix + "cleanupFailureAdmittedActionCount", Integer.toString(entry.cleanupFailureAdmittedActionCount()));
			final var firstIncident = entry.firstCleanupIncident();
			result.put(prefix + "cleanupIncidentId", firstIncident == null ? "" : firstIncident.id(entry.profileId()));
			result.put(prefix + "cleanupFirstPhase", firstIncident == null ? "NONE" : firstIncident.phase().name());
			result.put(prefix + "cleanupFirstClass", firstIncident == null ? "" : firstIncident.exceptionClass());
			result.put(prefix + "cleanupFirstMessage", firstIncident == null ? "" : firstIncident.message());
			result.put(prefix + "cleanupFirstUtc", firstIncident == null ? "" : firstIncident.utc());
			result.put(prefix + "playerRetained", Boolean.toString(entry.playerRetained()));
			result.put(prefix + "identityLeaseRetained", Boolean.toString(entry.identityLeaseRetained()));
			result.put(prefix + "outboundAttached", Boolean.toString(entry.outboundAttached()));
			result.put(prefix + "worldPresent", Boolean.toString(entry.worldPresent()));
			result.put(prefix + "pendingOwnedStore", Boolean.toString(player.hasPendingOwnedStore()));
			result.put(prefix + "goalId", goal == null ? "0" : Long.toString(goal.goalId()));
			result.put(prefix + "goalRevision", goal == null ? "0" : Long.toString(goal.revision()));
			result.put(prefix + "runtimeGoalRevision", runtime == null ? "0" : Long.toString(runtime.goalRevision()));
			result.put(prefix + "currentActionGuard", backgroundStatus != PhantomBackgroundService.ServiceState.RUNNING ? "BACKGROUND_SERVICE_" + backgroundStatus : !entry.actionAdmissionOpen() ? "ACTION_ADMISSION_CLOSED" : !player.hasHeadlessOutboundSession() ? "OUTBOUND_MISSING" : player.isDead() ? "DEAD" : player.hasPendingOwnedStore() ? "OWNED_STORE_PENDING" : goal == null ? "GOAL_ABSENT" : goal.status() != PhantomGoalStatus.ACTIVE ? "GOAL_NOT_ACTIVE" : runtime == null ? "DECISION_ABSENT" : ((runtime.goalId() != goal.goalId()) || (runtime.goalRevision() != goal.revision()) || (runtime.goalStatus() != PhantomGoalStatus.ACTIVE)) ? "DECISION_GOAL_MISMATCH" : "COMMON_GUARDS_CLEAR");
			result.put(prefix + "hp", Double.toString(player.getCurrentHp()));
			result.put(prefix + "inventoryTotalCount", Long.toString(player.getInventory().getItems().stream().mapToLong(item -> item.getCount()).sum()));
			result.put(prefix + "inventoryAdena", Long.toString(player.getAdena()));
			result.put(prefix + "inventorySlots", Integer.toString(player.getInventory().getItems().size()));
			result.put(prefix + "maxHp", Double.toString(player.getMaxHp()));
			result.put(prefix + "nativeAttackBy", player.getAttackByList().stream().map(value -> Integer.toString(value.getObjectId())).sorted().limit(8).collect(java.util.stream.Collectors.joining(",")));
			result.put(prefix + "level", Integer.toString(player.getLevel()));
			result.put(prefix + "npcId", spec == null ? "0" : Integer.toString(spec.npcId()));
			result.put(prefix + "anchor", spec == null ? "" : spec.anchorId());
			result.put(prefix + "goalStatus", goal == null ? "NONE" : goal.status().name());
			result.put(prefix + "runtimeReason", runtime == null ? "runtime.absent" : runtime.reasonKey());
			result.put(prefix + "travelReason", configured._visibleFarmTravel == null ? "" : configured._visibleFarmTravel.reason(entry.profileId()));
			final var travelFailure = configured._visibleFarmTravel == null ? null : configured._visibleFarmTravel.lastFailure(entry.profileId());
			result.put(prefix + "travelFailureReason", travelFailure == null ? "" : travelFailure.reason());
			result.put(prefix + "travelFailureSequence", travelFailure == null ? "0" : Long.toString(travelFailure.sequence()));
			result.put(prefix + "travelFailureGoalId", travelFailure == null ? "0" : Long.toString(travelFailure.goalId()));
			result.put(prefix + "travelFailureRevision", travelFailure == null ? "0" : Long.toString(travelFailure.revision()));
			result.put(prefix + "travelFailureObjectId", travelFailure == null ? "0" : Integer.toString(travelFailure.objectId()));
			result.put(prefix + "travelFailureEpoch", travelFailure == null ? "0" : Long.toString(travelFailure.epoch()));
			result.put(prefix + "travelFailureSegmentWitness", travelFailure == null ? "" : travelFailure.segmentWitness());
			result.put(prefix + "visibleRecoveryReason", configured._historicalBackgroundService == null ? "" : configured._historicalBackgroundService.visibleRecoveryReason(entry.profileId()));
			result.put(prefix + "dead", Boolean.toString(player.isDead()));
			result.put(prefix + "moving", Boolean.toString(player.isMoving()));
			result.put(prefix + "attacking", Boolean.toString(player.isAttackingNow()));
			result.put(prefix + "casting", Boolean.toString(player.isCastingNow()));
			result.put(prefix + "autoPlay", Boolean.toString(player.isAutoPlaying()));
			if (configured._visibleAutoPlay != null) { configured._visibleAutoPlay.snapshotContinuation(entry.profileId()).scalarMap().forEach((name, value) -> result.put(prefix + name, value)); }
			result.put(prefix + "exp", Long.toString(player.getExp()));
			result.put(prefix + "sp", Long.toString(player.getSp()));
			result.put(prefix + "mp", Double.toString(player.getCurrentMp()));
			result.put(prefix + "maxMp", Double.toString(player.getMaxMp()));
			if (player.getNativeWorkOwner() instanceof org.l2jmobius.gameserver.phantoms.player.PhantomNativeWorkScope scope) { scope.diagnosticScalars().forEach((name, value) -> result.put(prefix + name, value)); }
			result.put(prefix + "runtimeInFlight", runtime == null ? "unknown" : Boolean.toString(runtime.inFlight()));
			result.put(prefix + "decisionSequence", runtime == null ? "0" : Long.toString(runtime.decisionSequence()));
			result.put(prefix + "lastCastSkillId", Integer.toString(player.getLastSkillCast() == null ? 0 : player.getLastSkillCast().getId()));
			result.put(prefix + "targetNpcId", Integer.toString(player.getTarget() instanceof org.l2jmobius.gameserver.model.actor.Npc npc ? npc.getId() : 0));
			result.put(prefix + "targetSpawnGeneration", Long.toString(player.getTarget() instanceof org.l2jmobius.gameserver.model.actor.Attackable attackable ? attackable.getNativeEvidenceTarget().spawnGeneration() : 0));
			result.put(prefix + "party", Boolean.toString(player.isInParty()));
			result.put(prefix + "store", Boolean.toString(player.isInStoreMode()));
			result.put(prefix + "intention", player.getAI().getIntention().name());
			result.put(prefix + "x", Integer.toString(player.getX()));
			result.put(prefix + "y", Integer.toString(player.getY()));
			result.put(prefix + "z", Integer.toString(player.getZ()));
			result.put(prefix + "targetObjectId", Integer.toString(player.getTarget() == null ? 0 : player.getTarget().getObjectId()));
			result.put(prefix + "targetMonsterAlive", Boolean.toString((player.getTarget() instanceof org.l2jmobius.gameserver.model.actor.Attackable attackable) && attackable.isMonster() && !attackable.isDead()));
			nativeEvidence(player, entry.materializedAtNanos()).forEach((name, value) -> result.put(prefix + name, value));
			final boolean ordinaryEligible = (goal != null) && (goal.status() == PhantomGoalStatus.ACTIVE) && !player.isDead() && !player.isInParty() && !player.isInStoreMode();
			if (ordinaryEligible) { eligible++; }
			result.put(prefix + "eligible", Boolean.toString(ordinaryEligible));
			final int[] targets = new int[10];
			World.getInstance().forEachVisibleObjectInRange(player, org.l2jmobius.gameserver.model.actor.Npc.class, org.l2jmobius.gameserver.config.custom.AutoPlayConfig.AUTO_PLAY_LONG_RANGE, npc ->
			{
				if ((spec == null) || (npc.getId() != spec.npcId())) { return; }
				targets[2]++;
				if (npc.isAlikeDead()) { targets[3]++; return; }
				if (npc.isInvul()) { targets[4]++; return; }
				if (!npc.isTargetable() || !npc.isShowName()) { targets[5]++; return; }
				if (!npc.isMonster() || npc.isRaid() || !npc.isAutoAttackable(player) || (npc.getInstanceId() != player.getInstanceId()) || (Math.abs((long) player.getZ() - npc.getZ()) >= 800)) { targets[6]++; return; }
				if (player.getAutoPlaySettings().isRespectfulHunting() && (npc.getTarget() != null) && (npc.getTarget() != player) && !(player.hasSummon() && (player.getSummon().getObjectId() == npc.getTarget().getObjectId()))) { targets[9]++; return; }
				if (!org.l2jmobius.gameserver.geoengine.GeoEngine.getInstance().canSeeTarget(player, npc)) { targets[7]++; return; }
				if (!org.l2jmobius.gameserver.geoengine.GeoEngine.getInstance().canMoveToTarget(player.getX(), player.getY(), player.getZ(), npc.getX(), npc.getY(), npc.getZ(), player.getInstanceId())) { targets[8]++; return; }
				{
					targets[1]++;
					if (Math.hypot((long) npc.getX() - player.getX(), (long) npc.getY() - player.getY()) <= org.l2jmobius.gameserver.config.custom.AutoPlayConfig.AUTO_PLAY_SHORT_RANGE)
					{
						targets[0]++;
					}
				}
			});
			result.put(prefix + "shortTargets", Integer.toString(targets[0]));
			result.put(prefix + "longTargets", Integer.toString(targets[1]));
			result.put(prefix + "targetRejections", "exact=" + targets[2] + ",dead=" + targets[3] + ",invulnerable=" + targets[4] + ",untargetable=" + targets[5] + ",notAttackable=" + targets[6] + ",noLos=" + targets[7] + ",noForwardPath=" + targets[8] + ",respectful=" + targets[9]);
			final var pvp = configured._combatService == null ? null : configured._combatService.observePvp(entry.profileId(), java.util.List.of(human.getObjectId()), 8, 4).orElse(null);
			final var observedHuman = pvp == null ? null : pvp.targets().stream().filter(value -> value.target().objectId() == human.getObjectId()).findFirst().orElse(null);
			result.put(prefix + "pvpHumanContext", observedHuman == null ? "UNAVAILABLE" : "actualAttacker=" + observedHuman.actualAttacker() + ",canonicalAllowed=" + observedHuman.canonicalContextAllowed() + ",invulnerable=" + observedHuman.target().invulnerable() + ",peace=" + observedHuman.target().peaceRestricted() + ",autoAttackable=" + observedHuman.target().autoAttackable() + ",reachable=" + observedHuman.target().reachable());
			result.put(prefix + "idleReason", player.isDead() ? "DEATH_RECOVERY" : player.isInParty() || player.isInStoreMode() ? "NATIVE_OWNER" : !ordinaryEligible ? "NO_ACTIVE_FARM" : player.isMoving() ? "NATIVE_MOVEMENT" : player.isAttackingNow() || player.isCastingNow() ? "NATIVE_ACTION" : targets[1] == 0 && player.isAutoPlaying() ? "TARGET_DEFICIT" : "ACTIVE_IDLE");
			if (censusPageBudgetExceeded(result))
			{
				result.keySet().removeIf(name -> name.startsWith(prefix));
				count--;
				if (ordinaryEligible) { eligible--; }
				nextProfileId = lastIncludedProfileId;
				break;
			}
			lastIncludedProfileId = entry.profileId();
			if (count >= Math.min(24, configured._settings.physicalMaterializationCeiling()))
			{
				nextProfileId = entry.profileId();
				break;
			}
		}
		result.put("censusCount", Integer.toString(count));
		result.put("censusEligible", Integer.toString(eligible));
		result.put("censusNextProfileId", Long.toString(nextProfileId));
		final var diagnostics = configured._materializationService.snapshot();
		result.put("cleanupIncidentEvictions", Long.toString(diagnostics.cleanupIncidentEvictions()));
		result.put("cleanupEvidenceIncomplete", Boolean.toString(diagnostics.cleanupEvidenceIncomplete()));
		result.put("capacityTarget", Integer.toString(diagnostics.maximumMaterialized()));
		result.put("capacityPhysicalCeiling", Integer.toString(diagnostics.physicalCeiling()));
		result.put("capacityOccupied", Integer.toString(diagnostics.occupiedSlots()));
		result.put("capacityReserved", Integer.toString(diagnostics.reservedEntries()));
		result.put("capacityRetained", Integer.toString(diagnostics.retainedEntries()));
		result.put("capacityExcess", Integer.toString(diagnostics.excessSlots()));
		result.put("cleanupOldestMillis", Long.toString(diagnostics.oldestCleanupMillis()));
		final var waiting = configured._scheduler.capacityWaitSnapshot();
		result.put("capacityWaiting", Integer.toString(waiting.waiting()));
		result.put("capacityOldestWaitMillis", Long.toString(waiting.oldestWaitMillis()));
		result.put("capacityBlockers", waiting.blockers().toString());
		return Map.copyOf(result);
	}

	/** Reserve 16 KiB for the existing Pilot envelope, with page metadata and XML escaping counted. */
	private static boolean censusPageBudgetExceeded(Map<String, String> fields)
	{
		int bytes = 256;
		for (var field : fields.entrySet())
		{
			bytes += field.getKey().getBytes(java.nio.charset.StandardCharsets.UTF_8).length + 4;
			final String value = field.getValue();
			bytes += value.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
			for (int index = 0; index < value.length(); index++)
			{
				bytes += switch (value.charAt(index))
				{
					case '&' -> 4;
					case '"', '\'' -> 5;
					case '<', '>' -> 3;
					default -> 0;
				};
			}
			if (bytes > 48 * 1024) { return true; }
		}
		return false;
	}

	/** Read-only naturally materialized target already visible to the Pilot actor. */
	public static synchronized java.util.Optional<OperatorLocalityTarget> operatorNearestVisibleMaterializedTarget(Player human)
	{
		Objects.requireNonNull(human, "Human actor must not be null.");
		final PhantomSystem configured = _configuredInstance;
		if ((configured == null) || (configured._state != State.RUNNING) || (configured._populationManager == null) || (configured._topologyService == null) || (configured._materializationService == null))
		{
			return java.util.Optional.empty();
		}
		final java.util.Set<Integer> visible = new java.util.HashSet<>();
		World.getInstance().forEachVisibleObject(human, Player.class, target ->
		{
			if (target.isOnline() && target.isVisibleFor(human))
			{
				visible.add(target.getObjectId());
			}
		});
		if (visible.isEmpty())
		{
			return java.util.Optional.empty();
		}
		final PhantomTopologyPoint point = new PhantomTopologyPoint(human.getX(), human.getY(), human.getZ(), human.getInstanceId());
		return configured._materializationService.snapshot().materializations().stream()
			.filter(entry -> entry.worldPresent() && (entry.state() == org.l2jmobius.gameserver.phantoms.player.PhantomMaterializedPlayer.State.ACTIVE) && visible.contains(entry.characterObjectId()))
			.map(entry -> configured._topologyService.findProfile(entry.profileId()))
			.flatMap(java.util.Optional::stream)
			.filter(profile -> profile.resolved() && (profile.point() != null) && (profile.point().instanceId() == point.instanceId()))
			.min(java.util.Comparator.comparingLong((org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyProfileRegistry.ProfileTopologySnapshot profile) -> point.distanceSquared2D(profile.point())).thenComparingLong(org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyProfileRegistry.ProfileTopologySnapshot::profileId))
			.map(profile -> new OperatorLocalityTarget(profile.profileId(), profile.point(), profile.nodeId(), profile.topologyGeneration()));
	}

	/** Read-only canonical target for the one-shot LocalPlay human relocation proof. */
	public static synchronized java.util.Optional<OperatorLocalityTarget> operatorNearestLocalityTarget(PhantomTopologyPoint human)
	{
		Objects.requireNonNull(human, "Human point must not be null.");
		final PhantomSystem configured = _configuredInstance;
		if ((configured == null) || (configured._state != State.RUNNING) || (configured._populationManager == null) || (configured._topologyService == null))
		{
			return java.util.Optional.empty();
		}
		return PhantomLocalProofSelector.nearest(human, configured._topologyService.listProfiles(), configured._populationManager::admissionProfile, profileId -> configured._populationManager.presence().state(profileId) == PhantomPresenceRegistry.Presence.AVAILABLE)
			.map(profile -> new OperatorLocalityTarget(profile.profileId(), profile.point(), profile.nodeId(), profile.topologyGeneration()));
	}

	/** Read-only READY target selection for a bounded human-locality envelope proof. */
	public static synchronized java.util.Optional<OperatorLocalityTarget> operatorNearestReadyLocalityTarget(PhantomTopologyPoint human, long maxDistanceSquared2D)
	{
		return operatorNearestReadyLocalityTarget(human, maxDistanceSquared2D, 0);
	}

	public static synchronized java.util.Optional<OperatorLocalityTarget> operatorNearestReadyLocalityTarget(PhantomTopologyPoint human, long maxDistanceSquared2D, long afterProfileId)
	{
		Objects.requireNonNull(human, "Human point must not be null.");
		final PhantomSystem configured = _configuredInstance;
		if ((configured == null) || (configured._state != State.RUNNING) || (configured._populationManager == null) || (configured._topologyService == null))
		{
			return java.util.Optional.empty();
		}
		return PhantomLocalProofSelector.nearestReadyWithin(human, configured._topologyService.listProfiles(), configured._populationManager::admissionProfile, profileId -> configured._populationManager.presence().state(profileId) == PhantomPresenceRegistry.Presence.AVAILABLE, maxDistanceSquared2D, afterProfileId)
			.map(profile -> new OperatorLocalityTarget(profile.profileId(), profile.point(), profile.nodeId(), profile.topologyGeneration()));
	}

	/** Calendar-based preparation count; technical readiness is deliberately not a selection filter. */
	public static synchronized int operatorNaturalCohortSize(PhantomTopologyPoint human, java.time.Instant until)
	{
		final PhantomSystem configured = _configuredInstance;
		if ((configured == null) || (configured._populationManager == null) || (configured._topologyService == null)) { return 0; }
		return (int) configured._topologyService.listProfiles().stream()
			.filter(profile -> (profile.point() != null) && org.l2jmobius.gameserver.phantoms.topology.PhantomNativeLocalityEnvelope.couldKnow(human, profile.point()))
			.filter(profile -> configured._populationManager.admissionProfile(profile.profileId()).filter(state -> (state.populationState() == org.l2jmobius.gameserver.phantoms.population.PhantomPopulationState.State.READY) && state.calendarOnline() && state.nextBoundary().isAfter(until)).isPresent())
			.filter(profile -> configured._populationManager.presence().state(profile.profileId()) == PhantomPresenceRegistry.Presence.AVAILABLE)
			.limit(configured._settings.physicalMaterializationCeiling()).count();
	}

	public static synchronized OperatorEconomicAudit operatorEconomicAudit(long profileId)
	{
		if (profileId <= 0)
		{
			return new OperatorEconomicAudit(EconomicAuditCode.INVALID, profileId, null);
		}
		final PhantomSystem configured = _configuredInstance;
		if (configured == null)
		{
			return new OperatorEconomicAudit(EconomicAuditCode.RUNTIME_NOT_CONFIGURED, profileId, null);
		}
		if ((configured._state != State.RUNNING) || (configured._economicAuditView == null))
		{
			return new OperatorEconomicAudit(EconomicAuditCode.ECONOMY_UNAVAILABLE, profileId, null);
		}
		try
		{
			final PhantomEconomicAuditView.Snapshot snapshot = configured._economicAuditView.read(profileId);
			return new OperatorEconomicAudit(snapshot.empty() ? EconomicAuditCode.EMPTY : EconomicAuditCode.AVAILABLE, profileId, snapshot);
		}
		catch (RuntimeException exception)
		{
			return new OperatorEconomicAudit(EconomicAuditCode.READ_FAILED, profileId, null);
		}
	}

	public static synchronized OperatorReplayResult operatorReplayCapture()
	{
		final PhantomSystem configured = _configuredInstance;
		if ((configured == null) || (configured._state != State.RUNNING))
		{
			return OperatorReplayResult.empty(OperatorReplayCode.RUNTIME_NOT_CONFIGURED);
		}
		final PhantomSelectedDecisionTrace.CaptureResult capture = configured._selectedDecisionTrace.captureReplay();
		if (capture.status() != PhantomSelectedDecisionTrace.CaptureStatus.CAPTURED)
		{
			return OperatorReplayResult.empty(switch (capture.status())
			{
				case TRACE_DISABLED -> OperatorReplayCode.TRACE_DISABLED;
				case NO_SELECTION -> OperatorReplayCode.NO_SELECTION;
				case NO_HISTORY -> OperatorReplayCode.NO_HISTORY;
				case CAPTURED -> throw new IllegalStateException("Captured replay bundle is missing.");
			});
		}
		try
		{
			final PhantomDecisionReplay.Bundle candidate = capture.bundle();
			final String digest = PhantomDecisionReplay.digest(candidate);
			_operatorReplayBundle = candidate;
			return new OperatorReplayResult(OperatorReplayCode.CAPTURED, candidate.profileId(), candidate.frames().size(), digest, null);
		}
		catch (RuntimeException exception)
		{
			return OperatorReplayResult.empty(OperatorReplayCode.CAPTURE_FAILED);
		}
	}

	public static synchronized OperatorReplayResult operatorReplayRun()
	{
		final PhantomDecisionReplay.Bundle frozen = _operatorReplayBundle;
		if (frozen == null)
		{
			return OperatorReplayResult.empty(OperatorReplayCode.NO_CAPTURE);
		}
		final PhantomDecisionReplay.ReplayResult replay = PhantomDecisionReplay.replay(frozen);
		return new OperatorReplayResult(replay.status() == PhantomDecisionReplay.ReplayStatus.PASS ? OperatorReplayCode.REPLAY_PASS : OperatorReplayCode.REPLAY_FAIL, replay.profileId(), replay.frameCount(), replay.digest(), replay);
	}

	public static synchronized OperatorReplayResult operatorReplayClear()
	{
		if (_operatorReplayBundle == null)
		{
			return OperatorReplayResult.empty(OperatorReplayCode.NO_CAPTURE);
		}
		_operatorReplayBundle = null;
		return OperatorReplayResult.empty(OperatorReplayCode.CLEARED);
	}

	public static synchronized PhantomSelectedDecisionTrace.SelectionStatus selectOperatorTrace(long profileId)
	{
		final PhantomSystem configured = _configuredInstance;
		if (configured == null)
		{
			return PhantomPlayersConfig.settings().diagnosticsEnabled() ? PhantomSelectedDecisionTrace.SelectionStatus.NOT_ATTACHED : PhantomSelectedDecisionTrace.SelectionStatus.DISABLED;
		}
		if (!configured._selectedDecisionTrace.snapshot().enabled())
		{
			return PhantomSelectedDecisionTrace.SelectionStatus.DISABLED;
		}
		final PhantomDecisionEngine engine = configured._decisionEngine;
		return engine == null ? PhantomSelectedDecisionTrace.SelectionStatus.NOT_ATTACHED : configured._selectedDecisionTrace.select(profileId, engine.find(profileId).orElse(null));
	}

	public static synchronized PhantomSelectedDecisionTrace.Snapshot clearOperatorTrace()
	{
		if (_configuredInstance == null)
		{
			return PhantomSelectedDecisionTrace.Snapshot.disabled();
		}
		_configuredInstance._selectedDecisionTrace.clear();
		return _configuredInstance._selectedDecisionTrace.snapshot();
	}

	public static synchronized boolean isMaterializationManaged(Player player)
	{
		if ((player == null) || !player.hasHeadlessOutboundSession())
		{
			return false;
		}
		final var kind = PhantomIdentityLeaseRegistry.getInstance().getOwnerKind(player.getObjectId());
		if (kind != OwnerKind.PHANTOM && !(kind == OwnerKind.DEDICATED_SCOUT && player.isDedicatedGeoScout()))
		{
			return false;
		}
		final PhantomMaterializationService service = configuredMaterializationService();
		return (service != null) && service.ownsCharacterObjectId(player.getObjectId());
	}

	/** Freeze dedicated merchants before the stock offline bulk-save step starts. */
	public static synchronized boolean beginOfflineMerchantStop()
	{
		return _configuredInstance == null || _configuredInstance._offlineMerchantService == null || _configuredInstance._offlineMerchantService.beginStop();
	}
	public static synchronized org.l2jmobius.gameserver.phantoms.economy.PhantomOfflineMerchantService.Snapshot offlineMerchantSnapshot()
	{
		return _configuredInstance == null || _configuredInstance._offlineMerchantService == null ? null : _configuredInstance._offlineMerchantService.snapshot();
	}
	private PhantomPrivateMarketPricingAuthority marketPricingAuthority()
	{
		final var knowledge = _gameKnowledgeService.query().snapshot();
		final String hash = knowledge.hashes().combinedHash();
		var generation = _marketPricingGeneration;
		if (generation == null || !generation.knowledgeHash().equals(hash))
		{
			generation = new MarketPricingGeneration(hash, new PhantomPrivateMarketPricingAuthority(knowledge, _commerceService.catalog(), PhantomRateAwareLootFairValue.Rates.capture(), PhantomMarketConfig.policy().orElseThrow(), () -> World.getInstance().getVisibleObjects()));
			_marketPricingGeneration = generation;
		}
		return generation.authority();
	}
	private record MarketPricingGeneration(String knowledgeHash, PhantomPrivateMarketPricingAuthority authority) { }

	public static synchronized ConfiguredShutdownSnapshot configuredShutdownSnapshot()
	{
		final PhantomSystem configured = _configuredInstance;
		if (configured == null)
		{
			return ConfiguredShutdownSnapshot.notConfigured();
		}
		ServiceState materializationServiceState = null;
		int retainedMaterializationEntries = 0;
		if (configured._materializationService != null)
		{
			final PhantomMaterializationService.ShutdownSnapshot materializationSnapshot = configured._materializationService.shutdownSnapshot();
			materializationServiceState = materializationSnapshot.state();
			retainedMaterializationEntries = materializationSnapshot.retainedEntries();
		}
		PhantomNavigationService.ServiceState navigationState = null;
		int navigationActiveRequests = 0;
		int navigationQueuedRequests = 0;
		int navigationWorkers = 0;
		if (configured._navigationService != null)
		{
			final PhantomNavigationService.ServiceSnapshot navigationSnapshot = configured._navigationService.snapshot();
			navigationState = navigationSnapshot.state();
			navigationActiveRequests = navigationSnapshot.activeRequests();
			navigationQueuedRequests = navigationSnapshot.queuedRequests();
			navigationWorkers = navigationSnapshot.currentWorkers();
		}
		PhantomTopologyService.State topologyState = null;
		int topologyRegisteredProfiles = 0;
		int topologyEventsInFlight = 0;
		long topologyGeneration = 0;
		if (configured._topologyService != null)
		{
			final PhantomTopologyService.ServiceSnapshot topologySnapshot = configured._topologyService.snapshot();
			topologyState = topologySnapshot.state();
			topologyRegisteredProfiles = topologySnapshot.registeredProfiles();
			topologyEventsInFlight = topologySnapshot.eventsInFlight();
			topologyGeneration = topologySnapshot.generation();
		}
		final PhantomGameKnowledgeService.State knowledgeState = configured._gameKnowledgeService == null ? null : configured._gameKnowledgeService.snapshot().state();
		PhantomCombatService.ServiceState combatState = null;
		int combatActiveSessions = 0;
		int combatTerminalSessions = 0;
		int combatQueuedSessions = 0;
		int combatWorkers = 0;
		int combatActorLeases = 0;
		if (configured._combatService != null)
		{
			final PhantomCombatService.ServiceSnapshot combatSnapshot = configured._combatService.snapshot();
			combatState = combatSnapshot.state();
			combatActiveSessions = combatSnapshot.activeSessions();
			combatTerminalSessions = combatSnapshot.terminalSessions();
			combatQueuedSessions = combatSnapshot.queuedSessions();
			combatWorkers = combatSnapshot.currentWorkers();
			combatActorLeases = combatSnapshot.actorLeases();
		}
		PhantomProgressionService.State progressionState = null;
		String progressionCatalogHash = "none";
		int progressionOperations = 0;
		int progressionActorLeases = 0;
		if (configured._progressionService != null)
		{
			final PhantomProgressionService.ServiceSnapshot progressionSnapshot = configured._progressionService.snapshot();
			progressionState = progressionSnapshot.state();
			progressionCatalogHash = progressionSnapshot.combinedHash();
			progressionOperations = progressionSnapshot.currentOperations();
			progressionActorLeases = progressionSnapshot.currentActorLeases();
		}
		final PhantomPopulationManager.Snapshot populationSnapshot = configured._populationManager == null ? PhantomPopulationManager.Snapshot.inactive() : configured._populationManager.snapshot();
		final PhantomSocialService.Snapshot socialSnapshot = configured._socialService == null ? PhantomSocialService.Snapshot.inactive() : configured._socialService.snapshot();
		final PhantomConversationService.Snapshot conversationSnapshot = configured._conversationService == null ? PhantomConversationService.Snapshot.inactive() : configured._conversationService.snapshot();
		final ChatObservationService.Snapshot chatSnapshot = ChatObservationService.getInstance().snapshot();
		return new ConfiguredShutdownSnapshot(true, configured._state, materializationServiceState, retainedMaterializationEntries, navigationState, navigationActiveRequests, navigationQueuedRequests, navigationWorkers, topologyState, topologyRegisteredProfiles, topologyEventsInFlight, topologyGeneration, knowledgeState, progressionState, progressionCatalogHash, progressionOperations, progressionActorLeases, combatState, combatActiveSessions, combatTerminalSessions, combatQueuedSessions, combatWorkers, combatActorLeases, populationSnapshot, socialSnapshot.state(), socialSnapshot.catalogHash(), socialSnapshot.cacheEntries(), socialSnapshot.operationClaims(), socialSnapshot.writeClaims(), conversationSnapshot.state(), conversationSnapshot.ingressSize(), conversationSnapshot.openBatches(), conversationSnapshot.operationClaims(), conversationSnapshot.persistenceClaims(), chatSnapshot.observerRegistered());
	}

	static synchronized PhantomMaterializationService configuredMaterializationService()
	{
		return _configuredInstance == null ? null : _configuredInstance._materializationService;
	}

	static synchronized PhantomScheduler configuredScheduler()
	{
		return _configuredInstance == null ? null : _configuredInstance._scheduler;
	}

	static synchronized PhantomSelectedDecisionTrace configuredSelectedTraceForTesting()
	{
		return _configuredInstance == null ? null : _configuredInstance._selectedDecisionTrace;
	}

	static synchronized void configureEconomicAuditForTesting(PhantomEconomicAuditView view, State state)
	{
		if (_configuredInstance != null)
		{
			throw new IllegalStateException("A configured PhantomSystem instance already exists.");
		}
		final PhantomSystem configured = new PhantomSystem(new PhantomPlayersConfig.Settings(true, false, 1), false);
		configured._economicAuditView = view;
		configured._state = Objects.requireNonNull(state);
		_configuredInstance = configured;
	}

	static synchronized void resetEconomicAuditForTesting()
	{
		_configuredInstance = null;
		_operatorMode = OperatorMode.AUTO;
	}

	static synchronized void configureOperatorRuntimeForTesting(boolean failShutdown)
	{
		configureOperatorRuntimeForTesting(failShutdown, false);
	}

	static synchronized void configureOperatorReplayForTesting()
	{
		configureOperatorRuntimeForTesting(false, true);
	}

	private static void configureOperatorRuntimeForTesting(boolean failShutdown, boolean diagnosticsEnabled)
	{
		if (_configuredInstance != null)
		{
			throw new IllegalStateException("A configured PhantomSystem instance already exists.");
		}
		_operatorMode = OperatorMode.AUTO;
		final PhantomSystem configured = new PhantomSystem(new PhantomPlayersConfig.Settings(true, diagnosticsEnabled, 1), false);
		configured._scheduler = new PhantomScheduler(
			1,
			configured._settings.schedulerPulseMillis(),
			configured._settings.schedulerProfilesPerPulse(),
			org.l2jmobius.gameserver.phantoms.activity.PhantomSchedulerPolicy.productionDefaults(configured._settings.schedulerPulseMillis()),
			System::nanoTime,
			(pulse, period) -> null,
			false,
			configured._metrics,
			configured._trace,
			PhantomActivityMaterializationPort.noop(),
			PhantomActivityWorkSink.noop());
		if (!configured._scheduler.start())
		{
			throw new IllegalStateException("The operator test Phantom scheduler could not start.");
		}
		configured._shutdownFailureForTesting = failShutdown;
		configured._metrics.recordLifecycleStart();
		configured._state = State.RUNNING;
		_configuredInstance = configured;
	}

	static synchronized void releaseOperatorShutdownFailureForTesting()
	{
		if (_configuredInstance != null)
		{
			_configuredInstance._shutdownFailureForTesting = false;
		}
	}

	static synchronized void injectConfiguredShutdownFailureForTesting()
	{
		if ((_configuredInstance == null) || (_configuredInstance._state != State.RUNNING))
		{
			throw new IllegalStateException("A running configured PhantomSystem instance is required.");
		}
		_configuredInstance._shutdownFailureForTesting = true;
	}

	static synchronized void resetOperatorModeForTesting()
	{
		if (_configuredInstance != null)
		{
			throw new IllegalStateException("Cannot reset operator mode while a configured instance exists.");
		}
		_operatorMode = OperatorMode.AUTO;
		_populationResetService = null;
	}

	static synchronized void configureForTesting(PhantomMaterializationService materializationService)
	{
		Objects.requireNonNull(materializationService, "materializationService");
		if (_configuredInstance != null)
		{
			throw new IllegalStateException("A configured PhantomSystem instance already exists.");
		}
		final PhantomMaterializationService.ServiceSnapshot serviceSnapshot = materializationService.snapshot();
		if (serviceSnapshot.state() != ServiceState.RUNNING)
		{
			throw new IllegalArgumentException("The test materialization service must be running.");
		}

		final PhantomPlayersConfig.Settings settings = new PhantomPlayersConfig.Settings(true, false, serviceSnapshot.maximumMaterialized(), serviceSnapshot.physicalCeiling() - serviceSnapshot.maximumMaterialized());
		final PhantomSystem configured = new PhantomSystem(settings, false);
		configured._scheduler = configured.createScheduler(PhantomActivityMaterializationPort.noop());
		configured.startNavigationForTesting();
		configured.startTopologyForTesting();
		configured.startKnowledgeForTesting();
		configured.startCombatForTesting();
		if (!configured._scheduler.start())
		{
			throw new IllegalStateException("The test Phantom scheduler could not start.");
		}
		configured._materializationService = materializationService;
		configured._metrics.recordLifecycleStart();
		configured._state = State.RUNNING;
		_configuredInstance = configured;
	}

	static synchronized void configureForTesting(PhantomMaterializationService materializationService, PhantomScheduler scheduler)
	{
		configureForTesting(materializationService, scheduler, null);
	}

	static synchronized void configureForTesting(PhantomMaterializationService materializationService, PhantomScheduler scheduler, PhantomNavigationService navigationService)
	{
		Objects.requireNonNull(materializationService, "materializationService");
		Objects.requireNonNull(scheduler, "scheduler");
		if (_configuredInstance != null)
		{
			throw new IllegalStateException("A configured PhantomSystem instance already exists.");
		}
		final PhantomMaterializationService.ServiceSnapshot serviceSnapshot = materializationService.snapshot();
		if (serviceSnapshot.state() != ServiceState.RUNNING)
		{
			throw new IllegalArgumentException("The test materialization service must be running.");
		}
		if (scheduler.snapshot().state() != PhantomScheduler.SchedulerState.RUNNING)
		{
			throw new IllegalArgumentException("The test Phantom scheduler must be running.");
		}

		final PhantomPlayersConfig.Settings settings = new PhantomPlayersConfig.Settings(true, false, serviceSnapshot.maximumMaterialized(), serviceSnapshot.physicalCeiling() - serviceSnapshot.maximumMaterialized());
		final PhantomSystem configured = new PhantomSystem(settings, false);
		configured._scheduler = scheduler;
		if (navigationService == null)
		{
			configured.startNavigationForTesting();
		}
		else
		{
			if (navigationService.snapshot().state() != PhantomNavigationService.ServiceState.RUNNING)
			{
				throw new IllegalArgumentException("The test Phantom navigation service must be running.");
			}
			configured._navigationService = navigationService;
		}
		configured.startTopologyForTesting();
		configured.startKnowledgeForTesting();
		configured.startCombatForTesting();
		configured._materializationService = materializationService;
		configured._metrics.recordLifecycleStart();
		configured._state = State.RUNNING;
		_configuredInstance = configured;
	}

	public enum OperatorMode
	{
		AUTO,
		ENABLED,
		DRAINED,
		DISABLED
	}

	public enum OperatorControlCode
	{
		STARTED,
		ALREADY_RUNNING,
		CONFIG_DISABLED,
		OWNER_BUSY,
		START_FAILED,
		DRAINED,
		ALREADY_DRAINED,
		DISABLED,
		ALREADY_DISABLED,
		SHUTDOWN_FAILED
	}

	public enum State
	{
		NEW,
		DISABLED,
		RUNNING,
		STOPPING,
		FAILED,
		STOPPED
	}

	private PhantomScheduler createScheduler(PhantomActivityMaterializationPort materializationPort)
	{
		return createScheduler(materializationPort, PhantomActivityWorkSink.noop());
	}

	static boolean localityPreparationCandidate(PhantomPopulationManager population, long profileId)
	{
		// Native context can complete ecology readiness. Physical preparation must not require its own result.
		return (population != null) && population.admissionProfile(profileId).map(profile ->
			profile.populationState() == org.l2jmobius.gameserver.phantoms.population.PhantomPopulationState.State.READY && profile.calendarOnline()).orElse(false);
	}

	private boolean soloExecution(long id)
	{ return _executionAdmission != null && (_historicalBackgroundService == null || !_historicalBackgroundService.activityPending(id)) && _executionAdmission.permits(id, org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionHandoff.solo(id)); }
	private boolean pvpHoldsOrdinaryFarm(long id)
	{
		return _pvpService != null && _pvpService.holdsOrdinaryFarm(id);
	}

	private boolean permitsNewOrdinaryFarmActions(long profileId)
	{
		return !pvpHoldsOrdinaryFarm(profileId) && (_clanVisit == null || !_clanVisit.blocksNewMovement(profileId)) && permitsOrdinaryFarmContext(profileId);
	}

	private boolean permitsOrdinaryFarmContext(long profileId)
	{
		return permitsNewOrdinaryFarmActions(profileId, false, _materializationRetention,
			id -> _populationManager.admissionProfile(id).orElse(null), this::currentPhysicalDemand,
			_historicalBackgroundService::hasCurrentForegroundHandoff);
	}

	static boolean permitsNewOrdinaryFarmActions(long profileId, boolean pvpHeld, PhantomMaterializationRetentionPolicy retention,
		LongFunction<AdmissionProfileSnapshot> populationAdmission, LongFunction<PhantomPhysicalDemand> physicalDemand, LongPredicate foregroundHandoff)
	{
		if (pvpHeld || retention == null) { return false; }
		if (retention.permitsNewActions(profileId)) { return true; }

		// Ambient population admission can sustain native Solo farm without a human observer.
		final var demand = physicalDemand.apply(profileId);
		final var admission = populationAdmission.apply(profileId);
		if (admission == null || !admission.calendarOnline() || admission.populationState() != org.l2jmobius.gameserver.phantoms.population.PhantomPopulationState.State.READY) { return false; }
		if (demand != null && demand.kind() == PhantomPhysicalDemand.Kind.AMBIENT_TARGET && demand.sourceProfileId() == profileId
			&& demand.ordinaryAdmission(true, admission.admitted(), System.currentTimeMillis())) { return true; }

		// The historical claim cannot finish until its already admitted native owner earns a farm cycle.
		return foregroundHandoff.test(profileId);
	}

	private FarmYield preparePvpFarmYield(org.l2jmobius.gameserver.phantoms.pvp.PhantomPvpModel.Encounter encounter, Runnable holdFarm)
	{
		final long id = encounter.profileId();
		final boolean voluntary = encounter.source() == org.l2jmobius.gameserver.phantoms.pvp.PhantomPvpModel.Source.CLAN_WAR
			|| encounter.source() == org.l2jmobius.gameserver.phantoms.pvp.PhantomPvpModel.Source.CLAN_AID;
		if (_partyCoordinator.blocksBackground(id)) { return voluntary ? FarmYield.UNAVAILABLE : FarmYield.READY; }
		final boolean actualAttack = encounter.source() == org.l2jmobius.gameserver.phantoms.pvp.PhantomPvpModel.Source.ACTUAL_ATTACK;
		if (!soloExecution(id) || _phantomStoreService.blocksDecision(id) || hasAcceptedNativeJourney(id, actualAttack)) { return FarmYield.UNAVAILABLE; }
		if (voluntary && !PhantomAutonomousFarmParty.ordinaryIntent(id, _decisionEngine.currentGoal(id).orElse(null))) { return FarmYield.UNAVAILABLE; }
		if (!(actualAttack ? permitsOrdinaryFarmContext(id) : _materializationRetention.permitsNewActions(id))) { return FarmYield.UNAVAILABLE; }
		try (var observation = _materializationService.tryAcquireObservation(id).orElse(null))
		{
			if (observation == null || observation.player().isAlikeDead() || observation.player().isInStoreMode() || observation.player().hasPendingOwnedStore()) { return FarmYield.UNAVAILABLE; }
		}
		holdFarm.run();
		final boolean clanYielded = !actualAttack || _clanVisit == null || _clanVisit.prepareExecutionYield(id, System.currentTimeMillis()).ready();
		final boolean travelYielded = _visibleFarmTravel.yieldForPreparation(id);
		final boolean farmYielded = _visibleAutoPlay.prepareExecutionYield(id, 0);
		return clanYielded && travelYielded && farmYielded ? FarmYield.READY : FarmYield.DRAINING;
	}

	private PhantomDomainRef executionPartyOwner(long id)
	{
		final var group = _logicalParties == null ? null : _logicalParties.knownGroupFor(id).map(row -> row.group()).orElse(null);
		return group == null ? null : new PhantomDomainRef("execution.party", group.groupId() + "." + group.generation());
	}

	private PhantomDomainRef expeditionPartyCompletionOwner(long id)
	{
		final var group = _logicalParties.knownGroupFor(id).map(row -> row.group()).orElse(null);
		if (PhantomLogicalPartyCoordinator.expeditionGroup(group) && !_autonomousRaid.usesExpeditionParty(group))
		{
			return _executionControl.owner(id);
		}
		return executionPartyOwner(id);
	}
	private boolean autonomousInvitation(long id)
	{
		final var invitation = _partyCoordinator.pendingInvitation(id).orElse(null);
		final var group = _logicalParties.knownGroupFor(id).map(row -> row.group()).orElse(null);
		return invitation != null && group != null && group.members().stream().anyMatch(member -> _partyCoordinator.autonomousExecution(member.profileId())
			&& _materializationService.find(member.profileId()).map(actor -> actor.worldPresent() && actor.characterObjectId() == invitation.requesterObjectId()).orElse(false));
	}
	private PhantomDomainRef partyExecutionScope(long id)
	{
		if (_autonomousRaid != null && _autonomousRaid.holds(id) && soloExecution(id))
		{ return org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionHandoff.solo(id); }
		if (_partyCoordinator.humanExecution(id) || _partyCoordinator.pendingInvitation(id).isPresent() && !autonomousInvitation(id))
		{ return org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionHandoff.solo(id); }
		return _partyCoordinator.autonomousExecution(id) || autonomousInvitation(id) ? executionPartyOwner(id) : org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionHandoff.solo(id);
	}
	private static void tracePartyOwner(String event, long id, org.l2jmobius.gameserver.phantoms.party.PhantomLogicalParty group,
		long epoch, String previous, String next, String reason)
	{
		System.getLogger(PhantomSystem.class.getName()).log(System.Logger.Level.INFO, event + " profileId=" + id
			+ " groupId=" + group.groupId() + " generation=" + group.generation() + " epoch=" + epoch
			+ " from=" + previous + " to=" + next + " reason=" + reason);
	}

	private PhantomDomainRef desiredExecutionOwner(long id)
	{
		final var root = _executionGoals.load(id).map(stored -> stored.goal()).orElse(null);
		if (_partyCoordinator.humanExecution(id)
			|| _partyCoordinator.pendingInvitation(id).isPresent() && !autonomousInvitation(id))
		{ return org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionHandoff.solo(id); }
		final var group = _logicalParties.knownGroupFor(id).map(row -> row.group()).orElse(null);
		if (!executionGroupBinding(group, id, root) || group.requiresSoloExecution(System.currentTimeMillis())
			|| PhantomLogicalPartyCoordinator.expeditionGroup(group) && (_autonomousRaid == null || !_autonomousRaid.usesExpeditionParty(group)))
		{ return org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionHandoff.solo(id); }
		return executionPartyOwner(id);
	}
	static boolean executionGroupBinding(org.l2jmobius.gameserver.phantoms.party.PhantomLogicalParty group, long id, PhantomGoal root)
	{
		return group != null && group.active() && PhantomAutonomousFarmParty.ordinaryIntent(id, root)
			&& group.members().stream().anyMatch(member -> member.profileId() == id && member.goalId() == root.goalId() && root.revision() >= member.goalRevision());
	}

	private boolean recoverStartupParty(PhantomAutonomousFarmParty owner, java.util.List<PhantomPopulationStore.ManagedSnapshot> page,
		PhantomPopulationCatalog catalog, java.util.function.Consumer<java.util.Set<Long>> inspect)
	{
		final var request = _startupPartyRecovery;
		if (request.completion().isDone() || _populationManager.snapshot().state() != PhantomPopulationManager.LifecycleState.RUNNING) { return false; }
		try
		{
			if (_populationEcology == null) { throw new IllegalStateException("Startup Party recovery requires its Ecology owner."); }
			final var managed = page.stream().filter(entry -> request.profiles().contains(entry.profile().profileId())).toList();
			if (managed.size() != request.profiles().size()) { throw new IllegalStateException("Startup recovery scope is outside the bounded managed page."); }
			final long now = System.currentTimeMillis();
			final var groups = request.profiles().stream().sorted().map(_logicalParties::groupFor).flatMap(java.util.Optional::stream).distinct().toList();
			if (groups.stream().flatMap(row -> row.group().members().stream()).anyMatch(member -> !request.profiles().contains(member.profileId())))
			{ throw new IllegalStateException("Startup recovery cannot partially operate on a durable Party."); }
			request.profiles().stream().sorted().forEach(_executionControl::watch);
			_executionControl.onPulse();
			_populationEcology.onPopulationPulse();
			final var ready = new java.util.LinkedHashSet<Long>();
			for (var entry : managed)
			{
				final long id = entry.profile().profileId();
				final var population = entry.state();
				final var root = _executionGoals.load(id).map(row -> row.goal()).orElse(null);
				final var background = _backgroundService.acquisitionSnapshot(id).orElse(null);
				final var scheduled = catalog.evaluate(population.scheduleTemplate(), java.time.Instant.ofEpochMilli(now), _settings.populationTimeZone(), population.schedulePhaseMinutes()).state();
				if (background == null || !PhantomAutonomousFarmParty.ordinaryIntent(id, root)
					|| population.state() != org.l2jmobius.gameserver.phantoms.population.PhantomPopulationState.State.READY
					|| !_settings.partySeeking().seeks(id, background.progress().level())
					|| scheduled == PhantomActivityState.SLEEPING)
				{ continue; }
				if (_materializationService.find(id).isPresent())
				{
					final var outcome = _backgroundService.recoveryControlOutcome(id).orElse(null);
					if (outcome != null && !outcome.successful()) { throw new IllegalStateException("stock_respawn:" + id + ":" + outcome.reason()); }
					continue;
				}
				final var history = _historicalBackgroundService.status(id).orElse(null);
				if (history == null || !_populationEcology.requestBackgroundRecovery(id, history.state().targetEpochMinute()).complete()
					|| _executionGoals.publication(id).filter(row -> row.state().status() == org.l2jmobius.gameserver.phantoms.decision.PhantomGoalPublication.Status.PENDING).isPresent())
				{ continue; }
				if (!_historicalBackgroundService.prepareColdStartupAuthority(id).successful()
					|| !_historicalBackgroundService.permitsNormalOperation(id))
				{ continue; }
				final var grant = _executionHandoffs.load(id).orElse(null);
				if (grant != null && grant.state().phase() == org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionHandoff.Phase.ACTIVE
					&& grant.state().owner().equals(desiredExecutionOwner(id)) && _executionAdmission.current(id, grant.component().rowVersion(), grant.state()))
				{
					if (background.state() == PhantomBackgroundState.State.DEAD && scheduled.requiresMaterialization())
					{
						// Startup permits only the existing stock town recovery here. Its STORE must finish before source proof.
						try (var execution = _executionAdmission.tryAcquire(id, grant.state().owner()))
						{
							if (execution == null) { continue; }
							try (var scope = execution.enterScope())
							{
								final var recovery = _backgroundService.requestRecovery(id, root, scheduled, () -> request.completion().isDone()
									|| !_executionAdmission.current(id, grant.component().rowVersion(), grant.state()));
								if (recovery.status() == PhantomBackgroundService.OperationStatus.INCONSISTENT)
								{ throw new IllegalStateException("stock_respawn:" + id + ":" + recovery.reason()); }
							}
						}
					}
					else if (background.state() == PhantomBackgroundState.State.READY)
					{ ready.add(id); }
				}
			}
			// Refresh canonical authority for every saved member before asking the Party owner to plan.
			for (var row : groups) { owner.recoverColdLogicalParty(row, now); }
			// Read back exact claims after the owner's expiry turn. An existing viable group takes priority over formation.
			final var current = request.profiles().stream().sorted().map(_logicalParties::groupFor).flatMap(java.util.Optional::stream).distinct().toList();
			if (current.stream().anyMatch(row -> row.group().requiresSoloExecution(now))) { return false; }
			if (current.isEmpty() ? ready.size() < 2 : current.stream().noneMatch(row -> row.group().members().stream().allMatch(member -> ready.contains(member.profileId()))))
			{ return false; }
			inspect.accept(java.util.Set.copyOf(ready));
			if (!request.completion().complete(null)) { return false; }
			_populationEcology.releaseStartupHistory();
			return true;
		}
		catch (RuntimeException failure)
		{
			request.completion().completeExceptionally(failure);
			return false;
		}
	}

	private void requireStartupInspectionOpen()
	{
		if (_startupPartyRecovery != null && _startupPartyRecovery.completion().isDone())
		{ throw new IllegalStateException("Startup Party recovery closed before agreement."); }
	}

	private PhantomDomainRef executionRecoveryDemand(long id)
	{
		final var stored = _commerceReceiptStore.find(id).orElse(null); final var receipt = stored == null ? null : stored.receipt();
		final boolean receiptPending = receipt != null && (!receipt.state().terminal() || receipt.state() == org.l2jmobius.gameserver.phantoms.commerce.PhantomCommerceReceipt.State.INCONSISTENT);
		if (stored != null) { _executionAdmission.blocker(id, org.l2jmobius.gameserver.phantoms.commerce.PhantomCommerceReceipt.COMPONENT_TYPE, stored.rowVersion(), receiptPending); }
		final var solo = org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionHandoff.solo(id);
		if (receiptPending) { return solo; }
		// An expired paused supply child cannot request a Player, but still fences historical authority.
		// The existing SOLO recovery checkpoint retires it under the native absence and receipt guards.
		return _executionControl != null && solo.equals(_executionControl.owner(id)) && !_partyCoordinator.blocksBackground(id)
			&& _materializationService.find(id).isEmpty() && _populationManager.admissionProfile(id)
				.filter(fact -> fact.calendarOnline() && fact.desiredState() == PhantomActivityState.ACTIVE).isPresent()
			&& _supplyJourney.expiredOrdinaryIntent(id, System.currentTimeMillis()) ? solo : null;
	}
	static org.l2jmobius.gameserver.phantoms.activity.PhantomSchedulerControlPort executionControlChain(java.util.List<org.l2jmobius.gameserver.phantoms.activity.PhantomSchedulerControlPort> ports)
	{
		if (ports.size() <= 8) { return new PhantomCompositeSchedulerControlPort(ports); }
		// Preserve the existing leaf order and eight-stage bound, including optional owners.
		return new PhantomCompositeSchedulerControlPort(java.util.List.of(
			new PhantomCompositeSchedulerControlPort(ports.subList(0, 8)),
			new PhantomCompositeSchedulerControlPort(ports.subList(8, ports.size()))));
	}

	private org.l2jmobius.gameserver.phantoms.activity.PhantomSchedulerControlPort executionControl(org.l2jmobius.gameserver.phantoms.activity.PhantomSchedulerControlPort port, java.util.function.LongFunction<PhantomDomainRef> owner)
	{ return () -> { try (var scope = _executionAdmission.enterOwner(owner)) { port.onPulse(); } }; }
	private org.l2jmobius.gameserver.phantoms.decision.PhantomDecisionEngine.ExecutionOwner executionOwner(boolean party)
	{
		return new org.l2jmobius.gameserver.phantoms.decision.PhantomDecisionEngine.ExecutionOwner()
		{
			@Override public org.l2jmobius.gameserver.phantoms.decision.PhantomDecisionEngine.ExecutionReadiness prepareYield(org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionHandoffStore.Stored row, long now)
			{ return prepareExecutionOwner(row, party, false, now); }
			@Override public org.l2jmobius.gameserver.phantoms.decision.PhantomDecisionEngine.ExecutionReadiness prepareRecovery(org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionHandoffStore.Stored row, long now)
			{ return prepareExecutionOwner(row, party, true, now); }
			@Override public boolean checkpointBoundary(org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionHandoffStore.Stored row, Runnable callback)
			{ return executionNativeBoundary(row, callback); }
			@Override public org.l2jmobius.gameserver.phantoms.decision.PhantomDecisionEngine.ExecutionCheckpoint checkpoint(org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionHandoffStore.Stored row, boolean recovery, long now)
			{ return executionCheckpoint(row, party, recovery, now); }
			@Override public void checkpointCommitted(org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionHandoffStore.Stored row)
			{
				if (!party) { _supplyJourney.executionCheckpointCommitted(row.profileId()); _learningJourney.executionCheckpointCommitted(row.profileId()); _questInstanceService.executionCheckpointCommitted(row.profileId()); }
			}
			@Override public org.l2jmobius.gameserver.phantoms.decision.PhantomDecisionEngine.ExecutionAuthority authority(org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionHandoffStore.Stored row, long now)
			{
				if (!party)
				{
					return row.state().requestId().startsWith("goal.") ? _executionGoals.publicationAuthority(row, now)
						: new org.l2jmobius.gameserver.phantoms.decision.PhantomDecisionEngine.ExecutionAuthority(executionReady("execution.solo", now), java.util.List.of());
				}
				final var group = _logicalParties.groupFor(row.profileId()).orElse(null);
				final var root = _executionGoals.load(row.profileId()).orElse(null);
				if (group == null || root == null || !executionGroupBinding(group.group(), row.profileId(), root.goal())
					|| !new PhantomDomainRef("execution.party", group.group().groupId() + "." + group.group().generation()).equals(row.state().recipient())
					|| !row.state().recipient().equals(desiredExecutionOwner(row.profileId())))
				{ return new org.l2jmobius.gameserver.phantoms.decision.PhantomDecisionEngine.ExecutionAuthority(executionWait("execution.party_reservation_changed", now), java.util.List.of()); }
				final var aggregate = _executionProfiles.findComponent(group.group().leaderProfileId(), org.l2jmobius.gameserver.phantoms.party.PhantomLogicalParty.COMPONENT_TYPE).orElseThrow();
				final var claim = _executionProfiles.findComponent(row.profileId(), org.l2jmobius.gameserver.phantoms.party.PhantomLogicalParty.CLAIM_COMPONENT_TYPE).orElseThrow();
				final var rootGuard = _executionProfiles.findComponent(row.profileId(), PhantomGoalStateStore.COMPONENT_TYPE).orElseThrow();
				if (aggregate.rowVersion() != group.rowVersion() || rootGuard.rowVersion() != root.rowVersion()) { throw new java.util.ConcurrentModificationException("Logical execution authority changed."); }
				return new org.l2jmobius.gameserver.phantoms.decision.PhantomDecisionEngine.ExecutionAuthority(executionReady("execution.party_reserved", now), java.util.List.of(aggregate, claim, rootGuard));
			}
		};
	}
	private org.l2jmobius.gameserver.phantoms.decision.PhantomDecisionEngine.ExecutionReadiness prepareExecutionOwner(org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionHandoffStore.Stored row, boolean party, boolean recovery, long now)
	{
		final long id = row.profileId(); final var entry = _materializationService.find(id).orElse(null);
		final var player = entry == null || !entry.worldPresent() ? null : World.getInstance().getPlayer(entry.characterObjectId());
		final var root = _executionGoals.load(id).map(stored -> stored.goal()).orElse(null);
		if (player != null && player.hasPendingOwnedStore())
		{
			_backgroundService.resumeVisibleOwnedStore(id, player, root);
			if (player.hasPendingOwnedStore()) { return executionWait("execution.pending_native_store", now); }
		}
		try (var scope = _executionAdmission.enterCompletionOwner(_ -> row.state().owner()))
		{
			if (recovery) { _visibleAutoPlay.stop(id); }
			else
			{
				// A new root for the same SOLO owner only needs the in-flight native work to settle.
				final boolean sameSoloPublication = !party && row.state().owner().equals(row.state().recipient()) && row.state().requestId().startsWith("goal.");
				if (!_visibleAutoPlay.prepareExecutionYield(id, sameSoloPublication ? 0 : row.state().deadline())) { return executionWait("execution.owned_target", now); }
			}
			if (!_visibleFarmTravel.yieldForPreparation(id)) { return executionWait("execution.owned_travel", now); }
			if (party)
			{
				final boolean expedition = _autonomousRaid != null && _autonomousRaid.holds(id) && row.state().requestId().startsWith("goal.");
				return _partyCoordinator.prepareExecutionYield(id, !recovery && !expedition, !recovery && !expedition && now >= row.state().deadline() - 1000)
					? executionReady("execution.party_prepared", now) : executionWait("execution.party_earned", now);
			}
			final var supply = _supplyJourney.prepareExecutionYield(id, now); if (!supply.ready()) { return supply; }
			final var clanVisit = _clanVisit.prepareExecutionYield(id, now); if (!clanVisit.ready()) { return clanVisit; }
			final var learning = _learningJourney.prepareExecutionYield(id, now); if (!learning.ready()) { return learning; }
			final var career = _questInstanceService.prepareExecutionYield(id, now); if (!career.ready()) { return career; }
			if (_phantomStoreService.suspendForExecution(id) != PhantomStoreService.Result.CLOSED) { return executionWait("execution.native_listing", now); }
			if (_economyReservations.findActive(id).isPresent()) { return executionWait("execution.accepted_economy_operation", now); }
			return executionReady("execution.source_prepared", now);
		}
	}
	private static org.l2jmobius.gameserver.phantoms.decision.PhantomDecisionEngine.ExecutionReadiness executionReady(String reason, long now)
	{ return new org.l2jmobius.gameserver.phantoms.decision.PhantomDecisionEngine.ExecutionReadiness(true, reason, now); }
	private static org.l2jmobius.gameserver.phantoms.decision.PhantomDecisionEngine.ExecutionReadiness executionWait(String reason, long now)
	{ return new org.l2jmobius.gameserver.phantoms.decision.PhantomDecisionEngine.ExecutionReadiness(false, reason, Math.addExact(now, 1000)); }
	private boolean executionNativeBoundary(org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionHandoffStore.Stored row, Runnable callback)
	{
		final long id = row.profileId(); final var actor = _executionPartyBackend.currentMember(id).orElse(null);
		if (actor == null)
		{
			if (_executionProfiles.find(id).orElseThrow().characterObjectId() != null) { return false; }
			callback.run(); return true;
		}
		final var entry = _materializationService.find(id).orElse(null);
		if (entry == null || !entry.worldPresent()) { return _executionPartyBackend.withUnmaterializedNativeAbsence(actor, () -> { callback.run(); return true; }); }
		final var player = World.getInstance().getPlayer(actor.characterObjectId());
		if (player == null || !player.hasHeadlessOutboundSession() || entry.cleanupPhase() != org.l2jmobius.gameserver.phantoms.player.PhantomMaterializedPlayer.CleanupPhase.NONE
			|| !(player.getNativeWorkOwner() instanceof org.l2jmobius.gameserver.phantoms.player.PhantomNativeWorkScope nativeOwner)
			|| !nativeOwner.isCurrent() || nativeOwner.epoch() != entry.materializedAtNanos() || !nativeOwner.nativeObservationHealthy()) { return false; }
		if (player.hasPendingOwnedStore())
		{
			final var root = _executionGoals.load(id).map(stored -> stored.goal()).orElse(null);
			_backgroundService.resumeVisibleOwnedStore(id, player, root);
			if (player.hasPendingOwnedStore()) { return false; }
		}
		if (!nativeOwner.open() || nativeOwner.outstanding() != 0) { return false; }
		return nativeOwner.checkpoint(() ->
		{
			if (!nativeOwner.isCurrent() || _materializationService.find(id).filter(current -> current.worldPresent() && current.materializedAtNanos() == entry.materializedAtNanos()).isEmpty()) { return false; }
			if (row.state().phase() != org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionHandoff.Phase.CHECKPOINTED) { player.storeMe(); }
			if (player.hasPendingOwnedStore()) { return false; }
			callback.run(); return true;
		});
	}
	private org.l2jmobius.gameserver.phantoms.decision.PhantomDecisionEngine.ExecutionCheckpoint executionCheckpoint(org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionHandoffStore.Stored row, boolean party, boolean recovery, long now)
	{
		final var types = new java.util.LinkedHashSet<String>(); row.state().dependencies().forEach(dependency -> types.add(dependency.componentType()));
		types.addAll(java.util.List.of(PhantomGoalStateStore.COMPONENT_TYPE, PhantomSupplyIntentStore.COMPONENT, PhantomSupplyIntentStore.ROUTE_COMPONENT,
			org.l2jmobius.gameserver.phantoms.commerce.PhantomCommerceReceipt.COMPONENT_TYPE, "learning.intent", "career.intent", org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.COMPONENT_TYPE,
			org.l2jmobius.gameserver.phantoms.background.PhantomNativeContext.COMPONENT_TYPE, org.l2jmobius.gameserver.phantoms.background.PhantomOwnedStoreIntent.COMPONENT_TYPE,
			org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundCatchupState.COMPONENT_TYPE, org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.COMPONENT_TYPE,
			org.l2jmobius.gameserver.phantoms.party.PhantomLogicalParty.CLAIM_COMPONENT_TYPE, org.l2jmobius.gameserver.phantoms.economy.PhantomStorePlan.COMPONENT_TYPE, PhantomStoreService.JOURNEY_COMPONENT));
		final var changes = new java.util.ArrayList<PhantomProfileRepository.ComponentMutation>();
		final var guards = new java.util.LinkedHashSet<org.l2jmobius.gameserver.phantoms.profile.PhantomProfileComponent>();
		if (!party)
		{
			for (var plan : java.util.List.of(_supplyJourney.executionCheckpoint(row.profileId(), recovery, now), _learningJourney.executionCheckpoint(row.profileId(), recovery, now), _questInstanceService.executionCheckpoint(row.profileId(), recovery, now)))
			{ changes.addAll(plan.changes()); types.addAll(plan.dependencyTypes()); guards.addAll(plan.authority()); }
		}
		for (String type : types) { _executionProfiles.findComponent(row.profileId(), type).ifPresent(guards::add); }
		return _executionGoals.withPublicationCheckpoint(row.profileId(), new org.l2jmobius.gameserver.phantoms.decision.PhantomDecisionEngine.ExecutionCheckpoint(changes, java.util.List.copyOf(types), java.util.List.copyOf(guards)));
	}
	private boolean logicalDraining(long profileId)
	{
		return _logicalParties != null && _logicalParties.knownGroupFor(profileId).map(row -> row.group().requiresSoloExecution(System.currentTimeMillis())).orElse(false);
	}

	private boolean awaitingLogicalPartyStore(long id)
	{
		final var group = _logicalParties == null ? null : _logicalParties.knownGroupFor(id).map(row -> row.group()).orElse(null);
		if (group == null || group.phase() != org.l2jmobius.gameserver.phantoms.party.PhantomLogicalParty.Phase.DRAINING
			|| !_materializationService.find(id).map(entry -> entry.worldPresent()).orElse(false)
			|| _materializationRetention.recentHumanObservation(id) != PhantomMaterializationRetentionPolicy.HumanObservation.CLEAR) { return false; }
		final var root = _executionGoals.load(id).map(row -> row.goal()).orElse(null);
		return _partyCoordinator.awaitsFarmStore(id, group, root, System.currentTimeMillis());
	}
	private int physicalTarget() { return Math.min(_settings.populationActiveTarget(), _settings.maxMaterializedPhantoms()); }

	private boolean physicalScoutReserved(long profileId)
	{
		return _physicalGeoScouts != null && _populationManager.scoutReservation(profileId) != 0;
	}

	private boolean autonomousClanOrdinary(long id)
	{
		return _populationEcology != null && testRosterAllows(id) && !physicalScoutReserved(id)
			&& _populationManager.admissionProfile(id).filter(profile -> profile.calendarOnline()
				&& profile.populationState() == org.l2jmobius.gameserver.phantoms.population.PhantomPopulationState.State.READY).isPresent()
			&& _populationEcology.find(id).filter(state -> state.disposition() == org.l2jmobius.gameserver.phantoms.population.PhantomPopulationEcologyState.Disposition.MANAGED).isPresent();
	}

	private static boolean observesRaidOpportunity(MemberRef actor, PhantomRaidEncounterCatalog.EncounterKnowledge encounter)
	{
		final Player player = World.getInstance().getPlayer(actor.characterObjectId());
		if (player == null || player.isAlikeDead() || player.getInstanceId() != 0) { return false; }
		final var profile = encounter.profile();
		final int observedNpc = profile.entryGated() ? profile.entryNpcId() : profile.npcId();
		final var geo = org.l2jmobius.gameserver.geoengine.GeoEngine.getInstance();
		return !World.getInstance().getVisibleObjectsInRange(player, org.l2jmobius.gameserver.model.actor.Npc.class, 2500,
			npc -> npc.getId() == observedNpc && npc.isSpawned() && !npc.isAlikeDead()
				&& npc.isTargetable() && geo.canSeeTarget(player, npc)).isEmpty();
	}

	private java.util.List<Long> autonomousClanPeers(long profileId, boolean leaders)
	{
		final var entries = _materializationService.list();
		if (entries.isEmpty()) { return java.util.List.of(); }
		final int start = Math.floorMod(profileId + System.currentTimeMillis() / 60_000, entries.size());
		return java.util.stream.IntStream.range(0, Math.min(32, entries.size())).mapToObj(offset -> entries.get((start + offset) % entries.size()))
			.filter(entry -> entry.profileId() != profileId && entry.worldPresent() && entry.actionAdmissionOpen())
			.filter(entry -> !leaders || World.getInstance().findObject(entry.characterObjectId()) instanceof Player player
				&& player.getClan() != null && player.isClanLeader())
			.map(entry -> entry.profileId()).filter(this::autonomousClanOrdinary).filter(_executionControl::permits).toList();
	}

	private int ordinaryOccupiedPhysicalSlots()
	{
		final var scouts = _physicalGeoScouts;
		return Math.max(0, _materializationService.occupiedPhysicalSlots() - (scouts == null ? 0 : scouts.occupied()));
	}

	private int physicalScoutSpareSlots()
	{
		return Math.max(0, _settings.maxMaterializedPhantoms() - Math.max(physicalTarget(), ordinaryOccupiedPhysicalSlots()));
	}

	private boolean physicalScoutEligible(long id, PhantomGoalStateStore goals, boolean requireCompletedHistory)
	{
		final var population = _populationManager.admissionProfile(id).orElse(null);
		if (population == null || !population.calendarOnline()
			|| population.populationState() != org.l2jmobius.gameserver.phantoms.population.PhantomPopulationState.State.READY
			|| !testRosterAllows(id) || !soloExecution(id) || _humanLocality.hasPhysicalDemand(id) || _humanLocality.isLocal(id) || _partyCoordinator.blocksBackground(id)
			|| _logicalParties.groupFor(id).isPresent() || pvpHoldsOrdinaryFarm(id) || hasAcceptedNativeJourney(id)
			|| currentBackgroundMaterializationDemand(id)
			|| _phantomStoreService.blocksDecision(id) || _phantomStoreService.retainedPlan(id).isPresent()
			|| _economyReservations.findActive(id).isPresent() || executionRecoveryDemand(id) != null) { return false; }
		if (requireCompletedHistory && !_historicalBackgroundService.permitsNormalOperation(id)) { return false; }
		final var runtime = _decisionEngine.find(id).orElse(null);
		if (runtime != null && (runtime.inFlight() || runtime.persistenceInFlight())) { return false; }
		if (goals.publication(id).filter(row -> row.state().status() == org.l2jmobius.gameserver.phantoms.decision.PhantomGoalPublication.Status.PENDING).isPresent()) { return false; }
		final var root = goals.load(id).map(row -> row.goal()).orElse(null);
		if (root != null && root.status() == org.l2jmobius.gameserver.phantoms.decision.PhantomGoalStatus.ACTIVE
			&& !PhantomBackgroundGoalSpec.canonicalHistoricalIdle(id, root)) { return false; }
		// While the ordinary historical worker prepares an actor, its in-flight background state is its own fence.
		if (!requireCompletedHistory) { return true; }
		final var background = _backgroundService.acquisitionSnapshot(id).orElse(null);
		if (background == null) { return true; }
		return root != null && PhantomGoalStateStore.nativeRootType(root)
			&& (background.state() == PhantomBackgroundState.State.READY || background.state() == PhantomBackgroundState.State.MATERIALIZED);
	}

	private org.l2jmobius.gameserver.phantoms.activity.PhantomPhysicalDemand currentPhysicalDemand(long profileId)
	{
		return currentPhysicalDemand(profileId, this::ordinaryOccupiedPhysicalSlots);
	}

	private org.l2jmobius.gameserver.phantoms.activity.PhantomPhysicalDemand currentPhysicalDemand(long profileId, java.util.function.IntSupplier occupiedSlots)
	{
		if (_populationManager == null || _materializationService == null) { return null; }
		final var admission = _populationManager.admissionProfile(profileId).orElse(null);
		if (admission == null || !admission.calendarOnline()
			|| admission.populationState() != org.l2jmobius.gameserver.phantoms.population.PhantomPopulationState.State.READY) { return null; }
		final long now = System.currentTimeMillis();
		final var scouts = _physicalGeoScouts;
		if (scouts != null && physicalScoutReserved(profileId))
		{
			return scouts.demand(profileId, now);
		}
		final var group = _logicalParties == null ? null : _logicalParties.knownGroupFor(profileId).map(row -> row.group()).orElse(null);
		if (group != null && (group.activityReplanRequired() || group.phase() == org.l2jmobius.gameserver.phantoms.party.PhantomLogicalParty.Phase.DRAINING
			|| group.phase() == org.l2jmobius.gameserver.phantoms.party.PhantomLogicalParty.Phase.NATIVE_ACTIVE
			|| group.phase() == org.l2jmobius.gameserver.phantoms.party.PhantomLogicalParty.Phase.BACKGROUND && group.nextDueMillis() > now)) { return null; }
		final var wake = _logicalWakeDemands.get(profileId);
		if (wake != null)
		{
			final var source = _materializationService.find(wake.sourceProfileId()).orElse(null);
			if (wake.current(now) && group != null && group.contains(wake.sourceProfileId()) && wake.owner().equals(group.groupId() + "." + group.generation())
				&& source != null && source.worldPresent() && source.materializedAtNanos() == wake.sourceEpoch()) { return wake; }
			_logicalWakeDemands.remove(profileId, wake);
		}
		// Ambient preparation competes for the ordinary ACTIVE target. Other calendar states
		// can still use their explicit human, accepted journey or historical context demand.
		if (admission.desiredState() != PhantomActivityState.ACTIVE) { return null; }
		final int occupied = occupiedSlots.getAsInt(), target = physicalTarget();
		return org.l2jmobius.gameserver.phantoms.activity.PhantomPhysicalDemand.ambientTarget(profileId,occupied,target,
			occupied >= target && _materializationService.find(profileId).map(entry -> entry.worldPresent()).orElse(false),now);
	}

	/** Discovery wakes execution recovery, while the current quota renews its native demand. */
	private void publishAmbientTargets(List<Long> page)
	{
		final int target = physicalTarget();
		if (target == 0) { return; }
		for (long id : page)
		{
			if (!testRosterAllows(id) || physicalScoutReserved(id)) { continue; }
			final var admission = _populationManager.admissionProfile(id).orElse(null);
			if (admission == null || !admission.calendarOnline() || admission.desiredState() != PhantomActivityState.ACTIVE) { continue; }
			// Ecology-fenced profiles can be SLEEPING in the scheduler. Let their owner reconcile
			// accepted work before requiring a work tick or granting physical admission.
			_executionControl.watch(id);
		}
		final int occupied = ordinaryOccupiedPhysicalSlots();
		final java.util.function.IntSupplier pulseOccupancy = () -> occupied;
		int remaining = target - occupied;
		final long sequence = ++_ambientSignalSequence;
		for (long id : _populationManager.admittedActiveProfileIds())
		{
			if (!testRosterAllows(id) || physicalScoutReserved(id)) { continue; }
			final var admission = _populationManager.admissionProfile(id).orElse(null);
			if (admission == null || !admission.calendarOnline() || !admission.admitted()) { continue; }
			final var lifetime = _materializationService.find(id).orElse(null);
			if (lifetime == null ? remaining <= 0 : !lifetime.worldPresent() || !lifetime.actionAdmissionOpen()) { continue; }
			final var demand = currentPhysicalDemand(id, pulseOccupancy);
			final var signal = demand == null ? null : demand.ambientSignal(admission.calendarOnline(), admission.admitted(), sequence, System.currentTimeMillis());
			if (signal != null)
			{
				final var status = _scheduler.submitSignal(id, signal).status();
				if (lifetime == null && (status == PhantomScheduler.SignalStatus.ACCEPTED || status == PhantomScheduler.SignalStatus.COALESCED)) { remaining--; }
			}
		}
	}

	private void requestLogicalWake(org.l2jmobius.gameserver.phantoms.party.PhantomLogicalParty group, long sourceProfileId)
	{
		final var source = _materializationService.find(sourceProfileId).orElse(null);
		if (source == null || !source.worldPresent() || !source.actionAdmissionOpen() || !group.contains(sourceProfileId)) { return; }
		final long now = System.currentTimeMillis();
		_logicalWakeDemands.entrySet().removeIf(entry -> !entry.getValue().current(now));
		int requested = 0;
		for (var member : group.members())
		{
			final long id = member.profileId();
			if (id == sourceProfileId || _materializationService.find(id).map(entry -> entry.worldPresent()).orElse(false)
				|| !_populationManager.admissionProfile(id).map(fact -> fact.calendarOnline()).orElse(false)) { continue; }
			if (_logicalWakeDemands.size() >= 512 && !_logicalWakeDemands.containsKey(id)) { break; }
			_logicalWakeDemands.put(id, new org.l2jmobius.gameserver.phantoms.activity.PhantomPhysicalDemand(
				org.l2jmobius.gameserver.phantoms.activity.PhantomPhysicalDemand.Kind.LOGICAL_PARTY_WAKE, sourceProfileId, source.materializedAtNanos(), group.groupId() + "." + group.generation(), now, now + 30_000));
			_scheduler.submitSignal(id, new org.l2jmobius.gameserver.phantoms.activity.PhantomRelevanceSignal("party.logical_wake", now,
				org.l2jmobius.gameserver.phantoms.activity.PhantomActivityState.ACTIVE, 30_000));
			if (++requested >= 2) { break; }
		}
	}
	private boolean logicalGroupMayDrain(org.l2jmobius.gameserver.phantoms.party.PhantomLogicalParty group)
	{
		if (_materializationRetention == null) { return false; }
		for (var member : group.members())
		{
			final long id = member.profileId(); final var entry = _materializationService.find(id).orElse(null);
			if (entry == null || !entry.worldPresent()) { continue; }
			if (System.nanoTime() - entry.materializedAtNanos() < 60_000_000_000L
				|| _materializationRetention.recentHumanObservation(id) != PhantomMaterializationRetentionPolicy.HumanObservation.CLEAR
				|| hasAcceptedNativeJourney(id) || !entry.actionAdmissionOpen()
				|| _partyCoordinator != null && (_partyCoordinator.observeRouteActivity(id).nonTerminal()
					|| _partyCoordinator.retainsAutonomousFarmTravel(id) || _partyCoordinator.hasOwnedFarmEncounter(id))) { return false; }
			final var object = World.getInstance().findObject(entry.characterObjectId());
			if (!(object instanceof Player player) || player.isInStoreMode() || player.hasPendingOwnedStore()
				|| player.getParty() != null && player.getParty().getMembers().stream().anyMatch(PhantomSystem::humanObserver)
				|| !(player.getNativeWorkOwner() instanceof org.l2jmobius.gameserver.phantoms.player.PhantomNativeWorkScope scope) || scope.temporaryCheckpoint()
				|| _phantomStoreService != null && _phantomStoreService.blocksDecision(id)) { return false; }
		}
		return true;
	}

	private boolean allowsRecoveryReadmission(long profileId, PhantomGoal goal)
	{
		if (_state != State.RUNNING) { return false; }
		final var group = _logicalParties == null ? null : _logicalParties.groupFor(profileId).map(row -> row.group()).orElse(null);
		if (group == null || !group.awaitingActivityReplan(profileId, goal.goalId(), goal.revision(), System.currentTimeMillis())
			|| _executionGoals.load(profileId).filter(row -> goal.equals(row.goal())).isEmpty()) { return true; }
		return _humanLocality.hasPhysicalDemand(profileId)
			|| (_partyCoordinator != null && _partyCoordinator.humanExecution(profileId))
			|| hasAcceptedNativeJourney(profileId);
	}

	private boolean nativeContextDemand(long profileId)
	{
		if ((_materializationRetention == null) || (_humanLocality == null)) { return true; }
		if (hasAcceptedNativeJourney(profileId) || backgroundSupplyAssessment(profileId)) { return true; }
		if (currentPhysicalDemand(profileId) != null) { return true; }
		final var entry = _materializationService.find(profileId).orElse(null);
		if ((entry != null) && (entry.firstCleanupIncident() != null)) { return true; }
		if ((entry != null) && entry.worldPresent())
		{
			final var object = World.getInstance().findObject(entry.characterObjectId());
			if ((entry.state() != org.l2jmobius.gameserver.phantoms.player.PhantomMaterializedPlayer.State.ACTIVE) || !(object instanceof Player player)) { return true; }
			if (player.isDead() || player.hasPendingOwnedStore() || !(player.getNativeWorkOwner() instanceof org.l2jmobius.gameserver.phantoms.player.PhantomNativeWorkScope scope)
				|| !scope.open() || scope.temporaryCheckpoint() || (scope.firstNativeIncident() != null) || (scope.outstanding() != 0)) { return true; }
			return _materializationRetention.observe(profileId).retained();
		}
		if ((entry != null) && (entry.state() != org.l2jmobius.gameserver.phantoms.player.PhantomMaterializedPlayer.State.STORED)) { return true; }
		return !_backgroundService.nativeContextRetiring(profileId) || _humanLocality.hasPhysicalDemand(profileId)
			|| partyRetainsNativeLifetime(profileId)
			|| ((_partyCoordinator != null) && (_partyCoordinator.committed(profileId) || _partyCoordinator.blocksBackground(profileId)))
			|| ((_phantomStoreService != null) && _phantomStoreService.blocksDecision(profileId))
			|| ((_economyReservations != null) && _economyReservations.findActive(profileId).isPresent());
	}

	private java.util.List<org.l2jmobius.gameserver.phantoms.activity.PhantomNativeJourneyDemand> nativeJourneys()
	{
		final var owners = new java.util.ArrayList<org.l2jmobius.gameserver.phantoms.activity.PhantomNativeJourneyDemand>(2);
		if (_learningJourney != null) { owners.add(_learningJourney); }
		if (_questInstanceService != null) { owners.add(_questInstanceService); }
		if (_supplyJourney != null) { owners.add(_supplyJourney); }
		if (_clanVisit != null) { owners.add(_clanVisit); }
		if (_autonomousMarketProducer != null) { owners.add(_autonomousMarketProducer); }
		if (_executionControl != null) { owners.add(_executionControl); }
		return owners;
	}

	private boolean hasAcceptedNativeJourney(long profileId)
	{
		return hasAcceptedNativeJourney(profileId, false);
	}

	private boolean hasAcceptedNativeJourney(long profileId, boolean canInterruptClanVisit)
	{
		final var root = _decisionEngine == null ? null : _decisionEngine.find(profileId).orElse(null);
		final long marketRootId = root == null ? 0 : root.goalId();
		final long marketRootRevision = marketRootId == 0 ? 0 : root.goalRevision();
		if (_autonomousMarketProducer != null && _autonomousMarketProducer.requiresNativeContext(profileId, marketRootId, marketRootRevision)) { return true; }
		if (root != null && root.goalStatus() != org.l2jmobius.gameserver.phantoms.decision.PhantomGoalStatus.ACTIVE) { return false; }
		return nativeJourneys().stream().filter(owner -> !canInterruptClanVisit || owner != _clanVisit)
			.anyMatch(owner -> owner.requiresNativeContext(profileId, root == null ? 0 : root.goalId(), root == null ? 0 : root.goalRevision()));
	}

	private boolean partyRetainsNativeLifetime(long profileId)
	{
		// Capture the immutable decision root before taking any actor snapshot monitor.
		final var root = _decisionEngine == null ? null : _decisionEngine.currentGoal(profileId).orElse(null);
		return root != null && partyRetainsNativeLifetime(profileId, root);
	}

	private boolean partyRetainsNativeLifetime(long profileId, org.l2jmobius.gameserver.phantoms.decision.PhantomGoal root)
	{
		final var logical = _logicalParties == null ? null : _logicalParties.knownGroupFor(profileId).map(row -> row.group()).orElse(null);
		if (root != null && logical != null && PhantomAutonomousFarmParty.ordinaryIntent(profileId, root)
			&& logical.assemblyPending(profileId, root.goalId(), root.revision(), System.currentTimeMillis()))
		{
			final var entry = _materializationService == null ? null : _materializationService.find(profileId).orElse(null);
			if (entry != null && entry.worldPresent() && entry.materializedAtNanos() > 0 && entry.actionAdmissionOpen()) { return true; }
		}
		// Only the physical Party owner below can grant committed native decision permission.
		return partyNativeLifetimePermission(profileId, root, false);
	}

	private boolean partyPermitsCommittedNativeDecision(long profileId, org.l2jmobius.gameserver.phantoms.decision.PhantomGoal root)
	{
		return partyNativeLifetimePermission(profileId, root, true);
	}

	private boolean partyNativeLifetimePermission(long profileId, org.l2jmobius.gameserver.phantoms.decision.PhantomGoal root, boolean committedDecision)
	{
		final var entry = _materializationService == null ? null : _materializationService.find(profileId).orElse(null);
		return _partyCoordinator != null && entry != null && entry.worldPresent()
			&& (committedDecision ? _partyCoordinator.permitsCommittedNativeDecision(profileId, root, entry.characterObjectId(), entry.materializedAtNanos())
				: _partyCoordinator.retainsNativeLifetime(profileId, root, entry.characterObjectId(), entry.materializedAtNanos()));
	}

	private boolean currentBackgroundMaterializationDemand(long profileId)
	{
		return _populationManager != null && _backgroundService != null
			&& PhantomBackgroundService.nativeContextMaterializationDemand(_populationManager.presence().isOnline(profileId), _backgroundService.currentNativeContextRequest(profileId));
	}

	private boolean backgroundSupplyAssessment(long profileId)
	{
		if (_supplyJourney == null || _decisionEngine == null) { return false; }
		final var root = _decisionEngine.find(profileId).orElse(null);
		return root != null && root.goalStatus() == org.l2jmobius.gameserver.phantoms.decision.PhantomGoalStatus.ACTIVE
			&& _supplyJourney.requiresFarmAssessment(profileId, root.goalId(), root.goalRevision()) && backgroundSupplyEligible(profileId);
	}

	private boolean backgroundSupplyEligible(long profileId)
	{
		return testRosterAllows(profileId) && !physicalScoutReserved(profileId) && !logicalDraining(profileId)
			&& localityPreparationCandidate(_populationManager, profileId) && soloExecution(profileId)
			&& _partyCoordinator != null && !_partyCoordinator.blocksBackground(profileId)
			&& _phantomStoreService != null && !_phantomStoreService.blocksDecision(profileId);
	}

	private java.util.List<PhantomPopulationEcologyService.DemandFact> withCurrentMaterializationDemands(java.util.List<PhantomPopulationEcologyService.DemandFact> local, List<Long> populationPage)
	{
		final var wakePage = _logicalWakeDemands.keySet().stream().filter(id -> id > _logicalPreparationCursor).sorted().limit(16).toList();
		_logicalPreparationCursor = wakePage.isEmpty() ? 0 : wakePage.getLast();
		final var candidates = new java.util.LinkedHashSet<Long>(wakePage);
		if (_backgroundService != null)
		{
			candidates.addAll(_backgroundService.currentNativeContextRequestProfiles(16));
		}
		final var scouts = _physicalGeoScouts;
		if (scouts != null) { candidates.addAll(scouts.reservedProfiles()); }
		candidates.addAll(populationPage);
		synchronized (_backgroundMaterializationDemands)
		{
			return PhantomPopulationEcologyService.mergePreparationDemands(withAcceptedNativeJourneys(local), _backgroundMaterializationDemands, candidates,
				id -> currentBackgroundMaterializationDemand(id) || currentPhysicalDemand(id) != null, _populationEcology::ownsPreparation, System.nanoTime());
		}
	}

	private void clearBackgroundNativeContextDemands()
	{
		synchronized (_backgroundMaterializationDemands)
		{
			_backgroundMaterializationDemands.clear(); _physicalPreparationCursor = 0; _logicalPreparationCursor = 0;
		}
	}

	private java.util.List<org.l2jmobius.gameserver.phantoms.population.PhantomPopulationEcologyService.DemandFact> withAcceptedNativeJourneys(java.util.List<org.l2jmobius.gameserver.phantoms.population.PhantomPopulationEcologyService.DemandFact> local)
	{
		final var facts = new java.util.LinkedHashMap<Long, org.l2jmobius.gameserver.phantoms.population.PhantomPopulationEcologyService.DemandFact>();
		local.forEach(fact -> facts.put(fact.profileId(), fact));
		if (_supplyJourney != null)
		{
			for (long id : _supplyJourney.farmAssessmentProfiles())
			{
				if (backgroundSupplyAssessment(id)) { facts.putIfAbsent(id, new PhantomPopulationEcologyService.DemandFact(id, 0, false, Long.MAX_VALUE, System.nanoTime())); }
			}
		}
		for (var owner : nativeJourneys())
		{
			for (long id : owner.acceptedProfiles())
			{
				if (hasAcceptedNativeJourney(id))
				{
					facts.putIfAbsent(id, new org.l2jmobius.gameserver.phantoms.population.PhantomPopulationEcologyService.DemandFact(id, 0, false, Long.MAX_VALUE, System.nanoTime()));
				}
			}
		}
		return java.util.List.copyOf(facts.values());
	}

	/** Durable owner reads belong only to cap-pressure selection/execution, never the native action hot path. */
	private boolean safeSoftReclamation(long profileId, PhantomGoalStateStore goals)
	{
		try
		{
			if (_clanVisit != null && _clanVisit.blocksNewMovement(profileId)) { return false; }
			final var hold = _materializationRetention.observe(profileId);
			if (!hold.reclaimable() || _materializationRetention.recentHumanObservation(profileId) != PhantomMaterializationRetentionPolicy.HumanObservation.CLEAR) { return false; }
			final var runtime = _decisionEngine == null ? null : _decisionEngine.find(profileId).orElse(null);
			if ((runtime != null) && (runtime.inFlight() || runtime.persistenceInFlight())) { return false; }
			final var stored = goals.load(profileId).orElse(null);
			final var root = stored == null ? null : stored.goal();
			if ((runtime != null) && (root == null ? runtime.goalId() != 0 : runtime.goalId() != root.goalId() || runtime.goalRevision() != root.revision() || runtime.goalStatus() != root.status())) { return false; }
			if ((root != null) && (root.status() == org.l2jmobius.gameserver.phantoms.decision.PhantomGoalStatus.ACTIVE)
				&& ((_learningJourney != null && _learningJourney.protectsAutomaticRoot(profileId, root))
					|| (_supplyJourney != null && _supplyJourney.ownsAutomaticIntent(profileId, root))
					|| (_questInstanceService != null && _questInstanceService.ownsAutonomousIntent(profileId, root)))) { return false; }
			return (_economyReservations == null) || _economyReservations.findActive(profileId).isEmpty();
		}
		catch (RuntimeException unavailable)
		{
			// An unavailable or ambiguous durable owner is a capacity wait, never eviction authority.
			return false;
		}
	}

	private PhantomMaterializationRetentionPolicy.Facts retentionFacts(long profileId)
	{
		final var snapshot = _materializationService.find(profileId).orElse(null);
		final var object = snapshot == null ? null : World.getInstance().findObject(snapshot.characterObjectId());
		if ((snapshot == null) || !snapshot.worldPresent() || !(object instanceof Player player))
		{
			return new PhantomMaterializationRetentionPolicy.Facts(false, false, false, false, false);
		}
		final var region = World.getInstance().getRegion(player);
		final boolean visible = World.getInstance().getPlayers().stream().anyMatch(human -> humanObserver(human) && (human.getInstanceId() == player.getInstanceId()) && (World.getInstance().getRegion(human) != null) && World.getInstance().getRegion(human).isSurroundingRegion(region));
		final var nativeFacts = PhantomMaterializationRetentionPolicy.Facts.nativeFacts(player, _humanLocality.isLocal(profileId), visible, snapshot.admittedActionCount());
		final var scouts = _physicalGeoScouts;
		final boolean releasingScoutCorpse = scouts != null && scouts.releasingCorpse(profileId, player.getObjectId(), snapshot.materializedAtNanos());
		final boolean protectedOwner = snapshot.state() != org.l2jmobius.gameserver.phantoms.player.PhantomMaterializedPlayer.State.ACTIVE
			|| !snapshot.actionAdmissionOpen() || snapshot.firstCleanupIncident() != null || !player.hasHeadlessOutboundSession() || !player.isOnline() || player.isDead() && !releasingScoutCorpse
			|| player.hasPendingOwnedStore() || player.isInStoreMode()
			|| !(player.getNativeWorkOwner() instanceof org.l2jmobius.gameserver.phantoms.player.PhantomNativeWorkScope scope)
			|| scope.epoch() != snapshot.materializedAtNanos() || !scope.open() || scope.temporaryCheckpoint() || scope.firstNativeIncident() != null || scope.outstanding() != 0
			|| partyRetainsNativeLifetime(profileId)
			|| ((_partyCoordinator != null) && (_partyCoordinator.committed(profileId) || _partyCoordinator.blocksBackground(profileId)))
			|| ((_phantomStoreService != null) && _phantomStoreService.blocksDecision(profileId))
			|| hasAcceptedNativeJourney(profileId)
			|| backgroundSupplyAssessment(profileId)
			|| currentPhysicalDemand(profileId) != null
			|| ((_combatService != null) && _combatService.find(profileId).isPresent());
		return new PhantomMaterializationRetentionPolicy.Facts(true, nativeFacts.humanLocal(), nativeFacts.nativeVisible(), nativeFacts.realParty(), nativeFacts.activeAction() || protectedOwner);
	}

	/** Called under this actor's admission monitor: never enumerate other materialization monitors. */
	private boolean softCleanupHumanAbsent(long profileId)
	{
		// Called under this actor's monitor: inspect only its own finite reservation/epoch.
		if (_partyCoordinator != null && _partyCoordinator.assemblyDeadline(profileId) > System.currentTimeMillis()) { return false; }
		final var observation = _humanLocality.physicalSnapshot();
		if (observation.overflow() || (System.currentTimeMillis() - observation.timestampMillis() < 0) || (System.currentTimeMillis() - observation.timestampMillis() >= 10_000)
			|| _materializationRetention.recentHumanObservation(profileId) != PhantomMaterializationRetentionPolicy.HumanObservation.CLEAR) { return false; }
		final var entry = _materializationService.find(profileId).orElse(null);
		final var player = entry == null ? null : World.getInstance().getPlayer(entry.characterObjectId());
		if (player == null) { return false; }
		final var point = new PhantomTopologyPoint(player.getX(), player.getY(), player.getZ(), player.getInstanceId());
		final var humans = onlineHumanPoints();
		return humans.size() <= 256 && humans.stream().noneMatch(human -> org.l2jmobius.gameserver.phantoms.topology.PhantomNativeLocalityEnvelope.prewarm(human, point));
	}

	private Map<Long, PhantomTopologyPoint> liveMaterializedPoints()
	{
		if (_materializationService == null)
		{
			return Map.of();
		}
		final Map<Long, PhantomTopologyPoint> points = new HashMap<>();
		for (var snapshot : _materializationService.snapshot().materializations())
		{
			if ((snapshot.state() != org.l2jmobius.gameserver.phantoms.player.PhantomMaterializedPlayer.State.ACTIVE) || !snapshot.worldPresent())
			{
				continue;
			}
			final Player player = World.getInstance().getPlayer(snapshot.characterObjectId());
			if ((player != null) && player.isOnline() && player.hasHeadlessOutboundSession())
			{
				points.put(snapshot.profileId(), new PhantomTopologyPoint(player.getX(), player.getY(), player.getZ(), player.getInstanceId()));
			}
		}
		return Map.copyOf(points);
	}

	private PhantomScheduler createScheduler(PhantomActivityMaterializationPort materializationPort, PhantomActivityWorkSink workSink)
	{
		return new PhantomScheduler(
			_settings.maxScheduledPhantomProfiles(),
			_settings.schedulerPulseMillis(),
			_settings.schedulerProfilesPerPulse(),
			_metrics,
			_trace,
			materializationPort,
			workSink);
	}

	private void startNavigationForTesting()
	{
		_navigationService = new PhantomNavigationService(_metrics);
		if (!_navigationService.start())
		{
			throw new IllegalStateException("The test Phantom navigation service could not start.");
		}
	}

	private void startTopologyForTesting()
	{
		_topologyService = PhantomTopologyService.inertForTesting(new PhantomSchedulerRelevanceSignalPort(_scheduler), _settings.maxScheduledPhantomProfiles());
		if (!_topologyService.start())
		{
			throw new IllegalStateException("The test Phantom topology service could not start.");
		}
	}

	private void startKnowledgeForTesting()
	{
		_gameKnowledgeService = PhantomGameKnowledgeService.inertForTesting(_topologyService.query().snapshot().canonicalHash());
		if (!_gameKnowledgeService.start())
		{
			throw new IllegalStateException("The test Phantom Game Knowledge service could not start.");
		}
	}

	private void startCombatForTesting()
	{
		_combatService = new PhantomCombatService(PhantomCombatBackend.inert(), new PhantomCombatCapabilityResolver(_ -> java.util.List.of()), PhantomCombatPolicy.productionDefaults(_settings.maxScheduledPhantomProfiles()));
		_combatService.start();
	}

	public record Snapshot(State state, PhantomPlayersConfig.Settings settings, PhantomScheduler.SchedulerSnapshot scheduler, PhantomDecisionEngine.EngineSnapshot decision, PhantomNavigationService.ServiceSnapshot navigation, PhantomTopologyService.ServiceSnapshot topology, PhantomGameKnowledgeService.ServiceSnapshot gameKnowledge, PhantomSemanticUnderstandingService.Snapshot semanticUnderstanding, PhantomProgressionService.ServiceSnapshot progression, PhantomCombatService.ServiceSnapshot combat, PhantomBackgroundService.Snapshot background, PhantomPopulationManager.Snapshot population, PhantomSocialService.Snapshot social, PhantomConversationService.Snapshot conversation, PhantomConversationExecutionService.Snapshot conversationExecution, ChatObservationService.Snapshot chatObservation, PhantomMetrics.Snapshot metrics, PhantomDiagnosticTrace.Snapshot trace, PhantomSelectedDecisionTrace.Snapshot selectedTrace)
	{
	}

	public record OperatorControlResult(OperatorControlCode code, OperatorMode desiredMode, boolean desiredRuntimeEnabled, boolean runtimeConfigured, State runtimeState)
	{
	}

	public enum OperatorReplayCode
	{
		CAPTURED,
		REPLAY_PASS,
		REPLAY_FAIL,
		CLEARED,
		NO_CAPTURE,
		RUNTIME_NOT_CONFIGURED,
		TRACE_DISABLED,
		NO_SELECTION,
		NO_HISTORY,
		CAPTURE_FAILED
	}

	public record OperatorReplayResult(OperatorReplayCode code, long profileId, int frameCount, String digest, PhantomDecisionReplay.ReplayResult replay)
	{
		public OperatorReplayResult
		{
			Objects.requireNonNull(code);
		}

		private static OperatorReplayResult empty(OperatorReplayCode code)
		{
			return new OperatorReplayResult(code, 0, 0, null, null);
		}
	}

	public enum EconomicAuditCode
	{
		AVAILABLE,
		EMPTY,
		INVALID,
		RUNTIME_NOT_CONFIGURED,
		ECONOMY_UNAVAILABLE,
		READ_FAILED
	}

	public record OperatorEconomicAudit(EconomicAuditCode code, long profileId, PhantomEconomicAuditView.Snapshot snapshot)
	{
		public OperatorEconomicAudit
		{
			Objects.requireNonNull(code);
			final boolean available = (code == EconomicAuditCode.AVAILABLE) || (code == EconomicAuditCode.EMPTY);
			if (available != (snapshot != null))
			{
				throw new IllegalArgumentException("Economic audit status and snapshot do not match.");
			}
		}
	}

	public record OperatorAdmissionProfile(PhantomPopulationManager.AdmissionProfileSnapshot admission, org.l2jmobius.gameserver.phantoms.activity.PhantomActivitySnapshot scheduler, PhantomMaterializationService.MaterializationSnapshot materialization, PhantomMaterializationService.ResultStatus lastMaterializationFailure, String busyReason, PhantomPopulationEcologyService.DueSnapshot readiness, boolean humanLocality, boolean nativeVisible, java.util.Set<PhantomMaterializationRetentionPolicy.Reason> retentionPins)
	{
	}

	public record OperatorLocalityTarget(long profileId, PhantomTopologyPoint committedPosition, String topologyNodeId, long topologyGeneration)
	{
	}

	/** Read-only call-time guard for a future canonical offscreen transition; never called by the common pulse. */
	public static PhantomOffscreenObserverAdmission.Verdict offscreenObserverAdmission(long profileId, PhantomTopologyPoint source, PhantomTopologyPoint destination, int instanceId)
	{
		// This callback also executes under canonical row locks. Never acquire the
		// class monitor: operator/startup paths may own it while accessing JDBC.
		final PhantomSystem configured = _configuredInstance;
		if ((configured == null) || (configured._state != State.RUNNING) || (configured._offscreenObservers == null) || (configured._topologyService == null))
		{
			return new PhantomOffscreenObserverAdmission.Verdict(PhantomOffscreenObserverAdmission.Code.UNKNOWN_RUNTIME, profileId, source, destination, instanceId, System.nanoTime(), 0);
		}
		try
		{
			final var profile = configured._topologyService.findProfile(profileId).orElse(null);
			if ((profile == null) || !Objects.equals(source, profile.point()))
			{
				return new PhantomOffscreenObserverAdmission.Verdict(PhantomOffscreenObserverAdmission.Code.UNKNOWN_PROFILE, profileId, source, destination, instanceId, System.nanoTime(), 0);
			}
			final var result = configured._offscreenObservers.evaluate(profileId, source, destination, instanceId,
				() -> () -> World.getInstance().getPlayers().stream().filter(PhantomSystem::humanObserver)
					.map(player -> new PhantomTopologyPoint(player.getX(), player.getY(), player.getZ(), player.getInstanceId())).iterator(),
				() -> org.l2jmobius.gameserver.localplay.LocalPlayPilotService.getInstance().autonomousObservationPoint());
			return configured._state == State.RUNNING ? result : new PhantomOffscreenObserverAdmission.Verdict(PhantomOffscreenObserverAdmission.Code.UNKNOWN_RUNTIME, profileId, source, destination, instanceId, System.nanoTime(), result.inspectedHumans());
		}
		catch (RuntimeException unavailable)
		{
			return new PhantomOffscreenObserverAdmission.Verdict(PhantomOffscreenObserverAdmission.Code.UNKNOWN_HUMAN_CENSUS, profileId, source, destination, instanceId, System.nanoTime(), 0);
		}
	}

	/** The production locality supplier; bounded and independent of transport/identity kind. */
	public static java.util.List<PhantomTopologyPoint> onlineHumanPoints()
	{
		final var humans = World.getInstance().getPlayers().stream().filter(PhantomSystem::humanObserver).limit(257).map(player -> new PhantomTopologyPoint(player.getX(), player.getY(), player.getZ(), player.getInstanceId())).toList();
		if (!humans.isEmpty()) { return humans; }
		final var autonomous = org.l2jmobius.gameserver.localplay.LocalPlayPilotService.getInstance().autonomousObservationPoint();
		return autonomous == null ? humans : java.util.List.of(autonomous);
	}

	/** Native offline owners remain online for trades, but cannot observe the world. */
	private static boolean humanObserver(Player player)
	{
		if (!player.isOnline() || player.hasHeadlessOutboundSession()) { return false; }
		final var client = player.getClient();
		final boolean connected = client != null && !client.isDetached() && client.getPlayer() == player;
		return PhantomOffscreenObserverAdmission.humanObserver(true, false, connected,
			!connected && PhantomIdentityLeaseRegistry.getInstance().getOwnerKind(player.getObjectId()) == OwnerKind.LOCALPLAY_TEST_HUMAN);
	}

	public record OperatorM1TargetSnapshot(long profileId, int objectId, long materializedAtNanos, long sampledAtNanos, PhantomTopologyPoint committedPosition, long committedSequence, PhantomTopologyPoint observedPosition, LocalPlayM1Observation.PositionSource positionSource, boolean worldPresent, boolean snapshotWorldPresent, String materializationState, boolean online, boolean visibleForHuman, boolean moving, boolean attacking, boolean casting, boolean autoPlay, int targetObjectId, boolean targetMonsterAlive, Map<String, String> nativeEvidence)
	{
	}

	public record OperatorStatus(boolean configuredEnabled, boolean diagnosticsEnabled, OperatorMode operatorMode, boolean desiredRuntimeEnabled, boolean runtimeConfigured, State runtimeState, PhantomScheduler.SchedulerState schedulerState, PhantomDecisionEngine.State decisionState, long activeCurrent, long activePeak, java.util.List<Long> activityStateCounts, PhantomActivityOverloadLevel overloadLevel, PhantomActivityOverloadLevel peakOverloadLevel, int queueReady, int queueDue, int queueCapacity, long queueAccepted, long queueRejected, long shutdownFailures, PhantomPopulationEcologyService.Snapshot ecology, java.util.Map<String, Integer> levelHistogram, PhantomSelectedDecisionTrace.Snapshot selectedTrace, PhantomPopulationManager.AdmissionSnapshot admission, long worldMaterialized, PhantomPresenceRegistry.Snapshot presence, org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyProfileRegistry.RegistrySnapshot registry, String periodicOwner, int localSignaled)
	{
		public OperatorStatus
		{
			activityStateCounts = java.util.List.copyOf(activityStateCounts);
			levelHistogram = java.util.Map.copyOf(levelHistogram);
		}

		private static OperatorStatus notRunning(boolean configuredEnabled, boolean diagnosticsEnabled, OperatorMode operatorMode)
		{
			return new OperatorStatus(configuredEnabled, diagnosticsEnabled, operatorMode, PhantomSystem.desiredRuntimeEnabled(configuredEnabled, operatorMode), false, null, PhantomScheduler.SchedulerState.STOPPED, PhantomDecisionEngine.State.STOPPED, 0, 0, java.util.List.of(0L, 0L, 0L, 0L, 0L), PhantomActivityOverloadLevel.NORMAL, PhantomActivityOverloadLevel.NORMAL, 0, 0, 0, 0, 0, 0, PhantomPopulationEcologyService.Snapshot.disabled(), java.util.Map.of(), PhantomSelectedDecisionTrace.Snapshot.disabled(), PhantomPopulationManager.AdmissionSnapshot.inactive(), 0, new PhantomPresenceRegistry.Snapshot(0, 0, 0), new org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyProfileRegistry.RegistrySnapshot(0, 0, 0, 0, 0), "DISABLED_BY_CONFIG", 0);
		}

		private static OperatorStatus readFailure(boolean configuredEnabled, boolean diagnosticsEnabled, OperatorMode operatorMode, Snapshot snapshot, PhantomMetrics.Snapshot metrics, PhantomPopulationEcologyService.Snapshot ecology, PhantomPopulationManager.AdmissionSnapshot admission, long worldMaterialized, PhantomPresenceRegistry.Snapshot presence, org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyProfileRegistry.RegistrySnapshot registry, String periodicOwner, int localSignaled)
		{
			return new OperatorStatus(configuredEnabled, diagnosticsEnabled, operatorMode, PhantomSystem.desiredRuntimeEnabled(configuredEnabled, operatorMode), true, snapshot.state(), snapshot.scheduler().state(), snapshot.decision().state(), metrics.activeCurrent(), metrics.activePeak(), metrics.activity().stateCounts(), snapshot.scheduler().overloadLevel(), snapshot.scheduler().peakOverloadLevel(), snapshot.scheduler().ready(), snapshot.scheduler().due(), snapshot.scheduler().capacity(), metrics.queueAccepted(), metrics.queueRejected(), metrics.shutdownFailures(), ecology, java.util.Map.of("UNAVAILABLE", Math.max(0, ecology.managed())), snapshot.selectedTrace(), admission, worldMaterialized, presence, registry, periodicOwner, localSignaled);
		}
	}

	private static boolean desiredRuntimeEnabled(boolean configuredEnabled, OperatorMode operatorMode)
	{
		return configuredEnabled && ((operatorMode == OperatorMode.AUTO) || (operatorMode == OperatorMode.ENABLED));
	}

	private void resumeRecoveredBackgroundGoal(long profileId, PhantomGoalStateStore goals)
	{
		final var runtime = _decisionEngine.find(profileId).orElse(null);
		if ((runtime == null) || (runtime.goalStatus() != org.l2jmobius.gameserver.phantoms.decision.PhantomGoalStatus.FAILED) || !PhantomBackgroundGoalSpec.GOAL_TYPE.equals(runtime.goalType()))
		{
			return;
		}
		final var background = _backgroundService.acquisitionSnapshot(profileId).orElse(null);
		if ((background == null) || ((background.state() != org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.State.READY) && ((background.state() != org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.State.MATERIALIZED) || (background.vitals().currentHp() <= 0))))
		{
			return;
		}
		final var stored = goals.load(profileId).orElse(null);
		if ((stored == null) || (stored.goal().status() != org.l2jmobius.gameserver.phantoms.decision.PhantomGoalStatus.FAILED) || (stored.goal().goalId() != runtime.goalId()) || (stored.goal().revision() != runtime.goalRevision()))
		{
			return;
		}
		final PhantomGoal resumed = stored.goal().withStatus(org.l2jmobius.gameserver.phantoms.decision.PhantomGoalStatus.ACTIVE);
		try
		{
			PhantomBackgroundGoalSpec.parse(resumed);
		}
		catch (IllegalArgumentException exception)
		{
			return;
		}
		_decisionEngine.setGoal(profileId, resumed);
	}

	private String ecologySafetyBlock(long profileId, PhantomGoalStateStore goals)
	{
		if ((_partyCoordinator != null) && (_partyCoordinator.committed(profileId) || _partyCoordinator.blocksBackground(profileId)))
		{
			return "party";
		}
		if ((_economyReservations != null) && _economyReservations.findActive(profileId).isPresent())
		{
			return "economy";
		}
		final String goalType = goals.load(profileId)
			.filter(stored -> stored.goal().status() == org.l2jmobius.gameserver.phantoms.decision.PhantomGoalStatus.ACTIVE)
			.map(stored -> stored.goal().goalType())
			.orElse("");
		if (goalType.startsWith("party.") || goalType.startsWith("raid.") || goalType.startsWith("clan.") || goalType.startsWith("economy.") || goalType.startsWith("rift.") || goalType.startsWith("pvp."))
		{
			return "critical_goal";
		}
		return "";
	}

	public record ConfiguredShutdownSnapshot(boolean configured, State systemState, ServiceState materializationServiceState, int retainedMaterializationEntries, PhantomNavigationService.ServiceState navigationState, int navigationActiveRequests, int navigationQueuedRequests, int navigationWorkers, PhantomTopologyService.State topologyState, int topologyRegisteredProfiles, int topologyEventsInFlight, long topologyGeneration, PhantomGameKnowledgeService.State knowledgeState, PhantomProgressionService.State progressionState, String progressionCatalogHash, int progressionOperations, int progressionActorLeases, PhantomCombatService.ServiceState combatState, int combatActiveSessions, int combatTerminalSessions, int combatQueuedSessions, int combatWorkers, int combatActorLeases, PhantomPopulationManager.Snapshot population, PhantomSocialService.ServiceState socialState, String socialCatalogHash, int socialCacheEntries, int socialOperations, int socialWrites, PhantomConversationService.ServiceState conversationState, int conversationIngress, int conversationBatches, int conversationOperations, int conversationPersistence, boolean chatObserverRegistered)
	{
		public ConfiguredShutdownSnapshot(boolean configured, State systemState, ServiceState materializationServiceState, int retainedMaterializationEntries, PhantomNavigationService.ServiceState navigationState, int navigationActiveRequests, int navigationQueuedRequests, int navigationWorkers, PhantomTopologyService.State topologyState, int topologyRegisteredProfiles, int topologyEventsInFlight, long topologyGeneration, PhantomGameKnowledgeService.State knowledgeState, PhantomCombatService.ServiceState combatState, int combatActiveSessions, int combatTerminalSessions, int combatQueuedSessions, int combatWorkers, int combatActorLeases)
		{
			this(configured, systemState, materializationServiceState, retainedMaterializationEntries, navigationState, navigationActiveRequests, navigationQueuedRequests, navigationWorkers, topologyState, topologyRegisteredProfiles, topologyEventsInFlight, topologyGeneration, knowledgeState, null, "none", 0, 0, combatState, combatActiveSessions, combatTerminalSessions, combatQueuedSessions, combatWorkers, combatActorLeases, PhantomPopulationManager.Snapshot.inactive(), PhantomSocialService.ServiceState.STOPPED, "none", 0, 0, 0, PhantomConversationService.ServiceState.STOPPED, 0, 0, 0, 0, false);
		}

		private static ConfiguredShutdownSnapshot notConfigured()
		{
			return new ConfiguredShutdownSnapshot(false, null, null, 0, null, 0, 0, 0, null, 0, 0, 0, null, null, "none", 0, 0, null, 0, 0, 0, 0, 0, PhantomPopulationManager.Snapshot.inactive(), PhantomSocialService.ServiceState.STOPPED, "none", 0, 0, 0, PhantomConversationService.ServiceState.STOPPED, 0, 0, 0, 0, false);
		}
	}
}
