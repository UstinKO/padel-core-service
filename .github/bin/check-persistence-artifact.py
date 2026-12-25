#!/usr/bin/env python3
"""Проверяет сборку монолита и владельца ресурсов хранения в исполняемом JAR."""
import argparse
from collections import Counter
from email.parser import BytesParser
import io
from pathlib import Path
import re
from xml.etree import ElementTree
import zipfile

from storage_bytecode import WIRING, check_bridges, load_bridges


CHANGELOG = 'db/changelog/'
AUDIT_QUERY = 'sql/tournament-audit-export.sql'
LIB = 'BOOT-INF/lib/'
CLASSES = 'BOOT-INF/classes/'
MANIFEST = 'META-INF/MANIFEST.MF'
POM = Path(__file__).resolve().parents[2] / 'pom.xml'
BOOTSTRAP = 'padel-bootstrap'
APPLICATION_MODULES = frozenset({
    'padel-api-contract', 'padel-tournament-engines', 'padel-application',
    'padel-persistence', 'padel-web', 'padel-integrations',
})
PERSISTENCE = 'com/padle/core/persistence/'
CLUB_CLASSES = {
    PERSISTENCE + 'clubs/' + name + '.class'
    for name in ('Club', 'ClubRepository', 'JpaClubReadAdapter', 'JpaClubAdminAdapter',
                 'ClubMapper', 'ClubMapperImpl', 'ClubReadModelMapper', 'ClubReadModelMapperImpl')
}
IDENTITY_CLASSES = {
    PERSISTENCE + 'identity/' + name + '.class'
    for name in ('PasswordResetToken', 'PasswordResetTokenRepository', 'JpaPasswordResetTokens',
                 'PasswordResetTokenMapper', 'PasswordResetTokenMapperImpl',
                 'OwnerEntity', 'OwnerRepository', 'JpaOwnerAccounts', 'OwnerAccountMapper', 'OwnerAccountMapperImpl',
                 'PlayerPadel', 'PlayerRepository', 'JpaPlayerProfiles', 'PlayerProfileMapper', 'PlayerProfileMapperImpl',
                 'JdbcGuestProfileClaims', 'JdbcGuestProfileHistory', 'JdbcProfileMergePreparation',
                 'JpaProfileMergePlayers', 'JpaPlayerDuplicateAuditSource')
}
TOURNAMENT_ENTITIES = {
    PERSISTENCE + 'tournament/' + name + '.class' for name in ('Tournament', 'TournamentRegistration', 'Payment')
}
TOURNAMENT_CLASSES = TOURNAMENT_ENTITIES | {
    PERSISTENCE + 'tournament/' + name + '.class'
    for name in ('TournamentRepository', 'TournamentRegistrationRepository', 'PaymentRepository',
                 'PublicCatalogSpecification', 'JpaPublicTournamentCatalog', 'JpaTournamentListDetails',
                 'CatalogEventMapper', 'CatalogEventMapperImpl', 'MarketingEntityListener', 'MarketingJournal', 'JdbcMarketingEvents',
                 'JdbcRegistrationCancellationHistory', 'JdbcRegistrationAttributionSnapshots', 'JdbcPairSettlements',
                 'JpaTournamentAccessLookup', 'JpaTournamentCardStore',
                 'TournamentStorageMapper', 'TournamentStorageMapperImpl', 'JpaTournamentEmailReminders',
                 'TournamentEmailReminderMapper', 'TournamentEmailReminderMapperImpl')
}
KING_OF_COURT_MODELS = ('TournamentKingOfCourt', 'KingOfCourtRound', 'KingOfCourtCourt',
                        'CourtTeam', 'KingOfCourtMatchResult', 'KingOfCourtPlayerStats')
KING_OF_COURT_REPOSITORIES = tuple(name + 'Repository' for name in KING_OF_COURT_MODELS if name != 'CourtTeam')
KING_OF_COURT = PERSISTENCE + 'conduct/kingofcourt/'
KING_OF_COURT_ENTITIES = {KING_OF_COURT + name + '.class' for name in KING_OF_COURT_MODELS}
KING_OF_COURT_CLASSES = KING_OF_COURT_ENTITIES | {
    KING_OF_COURT + name + '.class'
    for name in (*KING_OF_COURT_REPOSITORIES, 'JpaKingOfCourtInstances',
                 'KingOfCourtInstanceMapper', 'KingOfCourtInstanceMapperImpl', 'JpaKingOfCourtConduct',
                 'KingOfCourtConductMapper', 'KingOfCourtConductMapperImpl')
}
AMERICANO = PERSISTENCE + 'conduct/americano/'
AMERICANO_MODELS = ('AmericanoMatch', 'AmericanoPlayer', 'AmericanoRound', 'AmericanoTeam')
AMERICANO_ENTITIES = {AMERICANO + name + '.class' for name in AMERICANO_MODELS}
ROUND_ROBIN_OPERATIONS = ('Read', 'Position', 'Finish')
ROUND_ROBIN_MAPPERS = ('RoundRobinReadModelMapper', 'RoundRobinPositionMapper', 'RoundRobinFinishMapper')
AMERICANO_CLASSES = AMERICANO_ENTITIES | {
    AMERICANO + name + 'Repository.class' for name in AMERICANO_MODELS
} | {AMERICANO + 'JpaRoundRobin' + op + 'Adapter.class' for op in ROUND_ROBIN_OPERATIONS} | {
    AMERICANO + name + suffix + '.class' for name in ROUND_ROBIN_MAPPERS for suffix in ('', 'Impl')
} | {AMERICANO + name + '.class' for name in (
    'JpaAmericanoConduct', 'AmericanoConductMapper', 'AmericanoConductMapperImpl',
    'JpaRoundRobinStorage', 'RoundRobinStorageMapper', 'RoundRobinStorageMapperImpl',
    'JpaTeamPlayoffReads', 'TeamPlayoffReadMapper', 'TeamPlayoffReadMapperImpl',
    'JpaTeamPlayoffWrites', 'TeamPlayoffWriteMapper', 'TeamPlayoffWriteMapperImpl'
)}
BRACKET_MATCH = PERSISTENCE + 'conduct/bracket/Match.class'
BRACKET_CLASSES = {PERSISTENCE + 'conduct/bracket/' + name + '.class' for name in (
    'Match', 'MatchRepository', 'JpaClassicMatches', 'ClassicMatchStorageMapper', 'ClassicMatchStorageMapperImpl')}
PARTICIPATION = PERSISTENCE + 'registration/'
PAIR_PROPOSAL_ADAPTER = PARTICIPATION + 'JdbcPairProposalResponses'
PAIR_NOTICE_ADAPTER = PARTICIPATION + 'JdbcPairReplacementNotices'
SOLO_ROSTER_ADAPTER = PARTICIPATION + 'JdbcSoloRosterOperations'
PARTICIPATION_CLASSES = {PARTICIPATION + name + '.class' for name in (
    'JpaSoloRegistrationReminders', 'SoloReminderMapper', 'SoloReminderMapperImpl',
    'ParticipationRequest', 'ParticipationRequestRepository', 'JpaParticipationRequests',
    'ParticipationRequestMapper', 'ParticipationRequestMapperImpl')}
RANKING = PERSISTENCE + 'ranking/'
RANKING_CLASSES = {RANKING + name + '.class' for name in (
    'Ranking', 'RankingRepository', 'JpaClassicRankings', 'RankingStorageMapper', 'RankingStorageMapperImpl')}
HISTORY_CLASSES = {PERSISTENCE + 'conduct/history/' + name + '.class'
                   for name in ('JdbcConductSnapshots', 'JdbcConductSnapshots$SnapshotTable', 'JdbcConductVersions')}
FINISHED_RESULTS_CLASSES = {PERSISTENCE + 'conduct/results/' + name + '.class'
                            for name in ('JpaFinishedResultsReads', 'FinishedResultsReadMapper', 'FinishedResultsReadMapperImpl')}
PUBLIC_LIVE_CLASSES = {PERSISTENCE + 'conduct/live/' + name + '.class'
                       for name in ('JpaPublicLiveData', 'PublicLiveDataMapper', 'PublicLiveDataMapperImpl')}
RECEIPT_ADAPTER = PERSISTENCE + 'receipts/JdbcReceiptStorage'
SOCIAL_PACKAGE_ADAPTER = PERSISTENCE + 'publication/JdbcTournamentSocialPackages'
TELEGRAM_CAMPAIGN_ADAPTER = PERSISTENCE + 'telegram/JdbcTelegramCampaignStore'
PREVIEW_ADAPTERS = {PERSISTENCE + 'preview/' + name + '.class' for name in (
    'JdbcPreviewDatabaseVerifier', 'JdbcPreviewFixtureState', 'JdbcPreviewFixtureStorage', 'JpaPlayoffPilotResults')}
ELO_ADAPTERS = {PERSISTENCE + 'elo/' + name + '.class' for name in (
    'JdbcEloMatchHistory', 'JdbcPreviewEloCorrections', 'JdbcEloPilotFeedback')}
TEST_TOOL_ADAPTERS = {PERSISTENCE + 'testtournament/' + name + '.class' for name in (
    'JdbcManualTournamentRegistration', 'JdbcTestTournamentPlayers', 'JdbcTestTournamentRoster',
    'JdbcTestTournamentRosterReader', 'TestRegistrationWrites')}
REQUIRED = (HISTORY_CLASSES | CLUB_CLASSES | IDENTITY_CLASSES | TOURNAMENT_CLASSES | KING_OF_COURT_CLASSES
            | AMERICANO_CLASSES | BRACKET_CLASSES | RANKING_CLASSES | PARTICIPATION_CLASSES | PREVIEW_ADAPTERS | ELO_ADAPTERS
            | TEST_TOOL_ADAPTERS | PUBLIC_LIVE_CLASSES | FINISHED_RESULTS_CLASSES
            | {RECEIPT_ADAPTER + '.class',
               PERSISTENCE + 'marketing/JdbcQrCounters.class', PERSISTENCE + 'marketing/JdbcMarketingPaymentsReader.class', PERSISTENCE + 'marketing/JdbcSourceReportReader.class', PERSISTENCE + 'marketing/JdbcInternalAttribution.class', PERSISTENCE + 'marketing/JdbcMetaAttribution.class',
               PERSISTENCE + 'publication/JdbcTournamentSocialDraftSource.class', SOCIAL_PACKAGE_ADAPTER + '.class', PAIR_NOTICE_ADAPTER + '.class',
               SOLO_ROSTER_ADAPTER + '.class', PAIR_PROPOSAL_ADAPTER + '.class',
               PERSISTENCE + 'telegram/JdbcTelegramPipelineControl.class', TELEGRAM_CAMPAIGN_ADAPTER + '.class',
               PERSISTENCE + 'telegram/JdbcPlayerTelegramConnections.class', PERSISTENCE + 'telegram/JdbcPlayerTelegramRequests.class',
               PERSISTENCE + 'telegram/JdbcPlayerTelegramDeliveryStore.class', PERSISTENCE + 'telegram/JpaTelegramEvents.class',
               PERSISTENCE + 'telegram/JpaLegacyTelegramPlayers.class', PERSISTENCE + 'telegram/JpaLegacyTelegramReminders.class',
               PERSISTENCE + 'telegram/JpaTelegramAudienceData.class', PERSISTENCE + 'telegram/JpaTelegramParticipationData.class', PERSISTENCE + 'conduct/points/JdbcAdditionalPoints.class',
               PERSISTENCE + 'results/JdbcTournamentAuditExport.class', PERSISTENCE + 'results/JdbcResultExportAudit.class',
               PERSISTENCE + 'results/JdbcResultExportSource.class', PERSISTENCE + 'results/JdbcAdminXlsxExportSource.class',
               PERSISTENCE + 'PersistenceConfiguration.class',
               PERSISTENCE + 'session/JdbcWebSessionConfiguration.class'})
REQUIRED.update(PERSISTENCE + path + '.class' for path in (
    'identity/JpaPlayerDirectory', 'identity/JpaPlayerSidePreferences',
    'tournament/JpaPlayerTournamentReads', 'tournament/PlayerTournamentSnapshotMapperImpl',
    'tournament/JpaPlayerEventRegistrations', 'tournament/PlayerEventRegistrationMapperImpl',
    'tournament/JpaTournamentRegistrations', 'tournament/RegistrationSnapshotMapper', 'tournament/RegistrationSnapshotMapperImpl',
    'tournament/JpaPairRegistrations', 'tournament/PairRegistrationMapper', 'tournament/PairRegistrationMapperImpl',
    'tournament/JpaSoloRosterPayments', 'tournament/SoloRosterPaymentMapper', 'tournament/SoloRosterPaymentMapperImpl',
    'tournament/JpaPayments', 'tournament/PaymentStorageMapper', 'tournament/PaymentStorageMapperImpl',
    'conduct/americano/JpaSoloRosterTeamStore', 'conduct/americano/SoloRosterTeamMapper',
    'conduct/americano/SoloRosterTeamMapperImpl'))
LEGACY = 'com/padle/core/padelcoreservice/'
TOURNAMENT_ACCESS_PORT = b'com/padle/core/application/tournament/TournamentAccessLookup'
BOOT_CLIENT = CLASSES + LEGACY
WEB_CLIENT = 'padel-web/' + LEGACY
INTEGRATION_CLIENT = 'padel-integrations/' + LEGACY
APPLICATION_CLIENT = 'padel-application/com/padle/core/application/'
TOURNAMENT_CARD_PORT = b'com/padle/core/application/tournament/TournamentCardStore'
TOURNAMENT_CARD_CLIENTS = {BOOT_CLIENT + 'config/AnalyticsTrafficConfig'} | {WEB_CLIENT + name for name in (
    'mapper/TournamentMapper', 'mapper/TournamentMapperImpl',
)}
REGISTRATION_PORT = b'com/padle/core/application/registration/TournamentRegistrations'
PAIR_REGISTRATION_PORT = b'com/padle/core/application/registration/PairRegistrations'
REGISTRATION_CLIENT_CONTRACTS = {
    WEB_CLIENT + 'service/TournamentAccessService': (TOURNAMENT_ACCESS_PORT,),
    WEB_CLIENT + 'service/TournamentService': (
        REGISTRATION_PORT, TOURNAMENT_CARD_PORT, b'forPlayer', b'com/padle/core/application/registration/PairRosterChanges'),
    WEB_CLIENT + 'service/cancellation/RegistrationCancellationService': (b'com/padle/core/application/registration/RegistrationCancellations',),
    APPLICATION_CLIENT + 'registration/PairTournamentRegistration': (PAIR_REGISTRATION_PORT,),
    APPLICATION_CLIENT + 'registration/PairRosterChanges': (
        PAIR_REGISTRATION_PORT, REGISTRATION_PORT, b'com/padle/core/application/registration/RegistrationCancellations'),
    APPLICATION_CLIENT + 'registration/CanchaSiteBookings': (
        REGISTRATION_PORT, TOURNAMENT_CARD_PORT, b'com/padle/core/application/registration/CanchaBookingStore',
        b'com/padle/core/application/registration/IndividualEnrollment'),
    APPLICATION_CLIENT + 'registration/CanchaBookingEditor': (
        TOURNAMENT_CARD_PORT, b'com/padle/core/application/registration/CanchaBookingStore'),
}
SOLO_ROSTER_PORTS = {
    WEB_CLIENT + 'service/SoloRosterService': (b'com/padle/core/application/registration/SoloRosterCommands',),
    APPLICATION_CLIENT + 'registration/SoloRosterCommands': (
        PAIR_REGISTRATION_PORT, TOURNAMENT_CARD_PORT, b'com/padle/core/application/registration/SoloRosterPayments'),
    APPLICATION_CLIENT + 'registration/SoloRosterPlayers': (
        b'com/padle/core/application/identity/PlayerProfiles', b'com/padle/core/application/identity/PlayerDirectory',
        b'com/padle/core/application/identity/PlayerContacts'),
    APPLICATION_CLIENT + 'conduct/playoff/SoloRosterTeams': (
        PAIR_REGISTRATION_PORT, b'com/padle/core/application/conduct/americano/SoloRosterTeamStore',
        b'com/padle/core/application/registration/SoloRosterPayments'),
}
PAYMENTS_PORT = b'com/padle/core/application/registration/Payments'
PAIR_SETTLEMENTS_PORT = b'com/padle/core/application/registration/PairSettlements'
PAYMENT_CLIENT_PORTS = {
    WEB_CLIENT + 'service/PaymentService': (PAYMENTS_PORT, PAIR_REGISTRATION_PORT, TOURNAMENT_CARD_PORT),
    BOOT_CLIENT + 'service/PairTermsService': (
        PAYMENTS_PORT, PAIR_REGISTRATION_PORT, TOURNAMENT_CARD_PORT, PAIR_SETTLEMENTS_PORT),
    APPLICATION_CLIENT + 'registration/PairSettlementService': (PAIR_REGISTRATION_PORT, PAIR_SETTLEMENTS_PORT),
    WEB_CLIENT + 'mapper/PaymentMapper': (PAYMENTS_PORT + b'$Entry',),
    WEB_CLIENT + 'mapper/PaymentMapperImpl': (PAYMENTS_PORT + b'$Entry',),
}
EMAIL_REMINDERS_PORT = b'com/padle/core/application/tournament/TournamentEmailReminders'
EMAIL_CLIENT_CONTRACTS = {
    BOOT_CLIENT + 'service/TournamentNotificationService': (REGISTRATION_PORT + b'$View',),
    INTEGRATION_CLIENT + 'service/EmailService': (b'com/padle/core/application/notification/EmailDelivery',),
}
PUBLIC_LIVE_PORT = b'com/padle/core/application/conduct/live/PublicLiveData'
HISTORY_PORT = b'com/padle/core/application/conduct/history/'
CLASSIC_MATCHES_PORT = b'com/padle/core/application/conduct/bracket/ClassicMatches'
CLASSIC_MATCH_DATA = b'com/padle/core/application/conduct/bracket/ClassicMatchData'
KING_CONDUCT_PORT = b'com/padle/core/application/conduct/kingofcourt/KingOfCourtConduct'
AMERICANO_CONDUCT_PORT = b'com/padle/core/application/conduct/americano/AmericanoConduct'
ROUND_ROBIN_STORAGE = b'com/padle/core/application/roundrobin/RoundRobinStorage'
TEAM_PLAYOFF_READS = b'com/padle/core/application/conduct/playoff/TeamPlayoffReads'
TEAM_PLAYOFF_WRITES = b'com/padle/core/application/conduct/playoff/TeamPlayoffWrites'
TEAM_PLAYOFF_STATE = b'com/padle/core/application/conduct/playoff/TeamPlayoffState'
CONDUCT_CLIENT_CONTRACTS = {
    WEB_CLIENT + 'service/conduct/FinishedResultsService': (b'com/padle/core/application/conduct/results/FinishedTournamentResults',),
    APPLICATION_CLIENT + 'conduct/results/FinishedTournamentResults': (
        b'com/padle/core/application/conduct/results/FinishedResultsQuery',
        b'com/padle/core/application/conduct/results/FinishedResultsCommand',
        b'com/padle/core/application/tournament/TournamentCardStore'),
    WEB_CLIENT + 'service/americano/TeamPlayoffService': (b'com/padle/core/application/conduct/playoff/PlayoffTournamentCommands',),
    APPLICATION_CLIENT + 'conduct/playoff/PlayoffTournamentCommands': (TEAM_PLAYOFF_WRITES, TEAM_PLAYOFF_READS),
    APPLICATION_CLIENT + 'conduct/playoff/PlayoffRoster': (TEAM_PLAYOFF_WRITES, REGISTRATION_PORT),
    WEB_CLIENT + 'service/americano/TeamPlayoffCourts': (b'com/padle/core/application/conduct/playoff/PlayoffCourtCommands',),
    APPLICATION_CLIENT + 'conduct/playoff/TeamPlayoffQuarterFinals': (TEAM_PLAYOFF_WRITES,),
    WEB_CLIENT + 'service/americano/PlayoffPairExchange': (b'com/padle/core/application/conduct/playoff/PlayoffPairCommands',),
    WEB_CLIENT + 'service/americano/TeamPlayoffReadService': (TEAM_PLAYOFF_READS,),
    WEB_CLIENT + 'service/americano/TeamPlayoffOpponentSources': (
        TEAM_PLAYOFF_READS, TEAM_PLAYOFF_READS + b'$OpponentFacts'),
    WEB_CLIENT + 'mapper/PlayoffOpponentMapper': (
        TEAM_PLAYOFF_READS + b'$OpponentMatch', TEAM_PLAYOFF_READS + b'$OpponentTeam'),
    APPLICATION_CLIENT + 'conduct/playoff/TeamQualificationScheduling': (TEAM_PLAYOFF_READS, REGISTRATION_PORT),
    WEB_CLIENT + 'mapper/TeamPlayoffRoundMapper': (TEAM_PLAYOFF_READS + b'$Round',),
    WEB_CLIENT + 'mapper/TeamPlayingSideMapper': (TEAM_PLAYOFF_READS + b'$Team',),
    WEB_CLIENT + 'service/americano/TeamAmericanoService': (
        ROUND_ROBIN_STORAGE, b'com/padle/core/application/roundrobin/RoundRobinScheduling',
        b'com/padle/core/application/tournament/TournamentCardStore'),
    WEB_CLIENT + 'service/americano/RoundRobinAdditionalMatches': (ROUND_ROBIN_STORAGE,),
    WEB_CLIENT + 'service/americano/RoundRobinRules': (ROUND_ROBIN_STORAGE + b'$Match',),
    WEB_CLIENT + 'service/americano/RoundRobinStandings': (ROUND_ROBIN_STORAGE + b'$Team',),
    WEB_CLIENT + 'mapper/americano/RoundRobinFinalOrderMapper': (ROUND_ROBIN_STORAGE + b'$Match',),
    WEB_CLIENT + 'mapper/americano/RoundRobinPointsStandingsMapper': (ROUND_ROBIN_STORAGE + b'$Team',),
    WEB_CLIENT + 'mapper/americano/RoundRobinSetStandingsMapper': (ROUND_ROBIN_STORAGE + b'$Team',),
    WEB_CLIENT + 'service/americano/AmericanoService': (AMERICANO_CONDUCT_PORT, b'com/padle/core/application/conduct/americano/AmericanoEnrollment'),
    APPLICATION_CLIENT + 'conduct/americano/AmericanoEnrollment': (
        AMERICANO_CONDUCT_PORT, REGISTRATION_PORT,
        b'com/padle/core/application/tournament/TournamentCardStore',
        b'com/padle/core/application/identity/PlayerProfiles'),
    WEB_CLIENT + 'mapper/americano/AmericanoMapper': (
        AMERICANO_CONDUCT_PORT + b'$PlayerState', AMERICANO_CONDUCT_PORT + b'$RoundState',
        AMERICANO_CONDUCT_PORT + b'$MatchState'),
    WEB_CLIENT + 'mapper/americano/AmericanoMapperImpl': (
        AMERICANO_CONDUCT_PORT + b'$PlayerName',),
    WEB_CLIENT + 'service/KingOfCourtService': (KING_CONDUCT_PORT + b'$Run',),
    WEB_CLIENT + 'service/KingOfCourtStateReader': (KING_CONDUCT_PORT,),
    BOOT_CLIENT + 'service/KingOfCourtWebSocketNotifications': (KING_CONDUCT_PORT + b'$Result',),
    BOOT_CLIENT + 'config/KingOfCourtConfiguration': (KING_CONDUCT_PORT,),
    WEB_CLIENT + 'mapper/KingOfCourtMapper': (KING_CONDUCT_PORT + b'$Run', KING_CONDUCT_PORT + b'$Court'),
    WEB_CLIENT + 'mapper/KingOfCourtMapperImpl': (KING_CONDUCT_PORT + b'$Player',),
    BOOT_CLIENT + 'controller/api/KingOfCourtReadWebAdapter': (KING_CONDUCT_PORT + b'$RawStats',),
    WEB_CLIENT + 'service/PublicLiveAccess': (PUBLIC_LIVE_PORT,),
    BOOT_CLIENT + 'service/PublicLiveNotifications': (PUBLIC_LIVE_PORT,),
    WEB_CLIENT + 'service/PublicEventStateService': (PUBLIC_LIVE_PORT,),
    WEB_CLIENT + 'service/PublicLiveService': (PUBLIC_LIVE_PORT,),
    WEB_CLIENT + 'mapper/PublicLiveMapper': (PUBLIC_LIVE_PORT + b'$MatchLinks', PUBLIC_LIVE_PORT + b'$KingCourt'),
    WEB_CLIENT + 'mapper/PublicLiveMapperImpl': (PUBLIC_LIVE_PORT + b'$KingPlayer',),
    WEB_CLIENT + 'service/conduct/TournamentConductHistory': (HISTORY_PORT + b'ConductHistoryCommands',),
    APPLICATION_CLIENT + 'conduct/history/ConductHistoryCommands': (
        HISTORY_PORT + b'ConductResultTarget', HISTORY_PORT + b'ConductSnapshots', HISTORY_PORT + b'ConductVersions'),
    WEB_CLIENT + 'service/BracketService': (b'com/padle/core/application/conduct/bracket/ClassicBracketQueries', CLASSIC_MATCH_DATA),
    APPLICATION_CLIENT + 'conduct/bracket/ClassicBracketQueries': (CLASSIC_MATCHES_PORT, CLASSIC_MATCH_DATA),
    WEB_CLIENT + 'service/MatchService': (CLASSIC_MATCHES_PORT, CLASSIC_MATCH_DATA),
    WEB_CLIENT + 'mapper/MatchMapper': (CLASSIC_MATCH_DATA,),
    WEB_CLIENT + 'mapper/MatchMapperImpl': (CLASSIC_MATCH_DATA,),
}
REGISTRATION_SCENARIOS = {BOOT_CLIENT + name for name in (
    'service/DoubleTournamentRegistrationService', 'service/GuestPartnerNotice',
    'service/IndividualRegistrationService', 'service/ParticipationRequests',
)} | {WEB_CLIENT + name for name in (
    'service/ParticipantPreferences', 'service/TournamentParticipationService',
    'mapper/TournamentRegistrationMapper', 'mapper/TournamentRegistrationMapperImpl',
    'service/SoloRosterService', 'service/cancellation/RegistrationCancellationService',
)} | {APPLICATION_CLIENT + name for name in (
    'conduct/playoff/SoloRosterTeams', 'registration/CanchaBookingEditor',
    'registration/CanchaSiteBookings', 'registration/IndividualEnrollment',
    'registration/PairRosterChanges', 'registration/PairTournamentRegistration',
    'registration/RegistrationCancellations', 'registration/SoloRosterCommands',
    'registration/SoloRosterPlayers',
)}
LEGACY_STORAGE = {
    LEGACY + name
    for name in ('model/Club', 'repository/ClubRepository', 'mapper/ClubMapper',
                 'mapper/ClubMapperImpl', 'mapper/ClubReadModelMapper', 'mapper/ClubReadModelMapperImpl',
                 'adapter/clubs/LegacyClubReadAdapter', 'adapter/clubs/LegacyClubAdminAdapter',
                 'model/PasswordResetToken', 'repository/PasswordResetTokenRepository', 'repository/OwnerRepository',
                 'repository/PlayerRepository', 'repository/GuestProfileClaimRepository',
                 'repository/GuestProfileHistoryRepository', 'model/Tournament', 'model/TournamentRegistration',
                 'repository/PublicCatalogSpecification', 'model/Payment', 'repository/TournamentRepository', 'repository/TournamentRegistrationRepository',
                 'repository/PaymentRepository', 'repository/CancellationHistoryRepository', 'service/PairReplacementNoticeService',
                 'marketing/MarketingEntityListener', 'marketing/MarketingJournal', 'repository/marketing/QrStatsRepository')
} | {LEGACY + 'model/' + name for name in KING_OF_COURT_MODELS} | {
    LEGACY + 'repository/' + name for name in KING_OF_COURT_REPOSITORIES
}
LEGACY_STORAGE.update(LEGACY + name for name in (
    'service/conduct/ConductSnapshotStore', 'service/conduct/AdditionalPointsStore', 'dto/AdditionalPointsDto'))
LEGACY_STORAGE.update(LEGACY + name for name in (
    'model/TelegramPipelineState', 'repository/TelegramPipelineStateRepository', 'service/TelegramPipelineService',
    'repository/PairProposalResponseRepository', 'repository/SoloRosterOperations', 'results/ResultExportAudit', 'results/ResultSource',
    'service/TournamentAuditExportService',
    'model/ParticipationRequest', 'repository/ParticipationRequestRepository', 'model/enums/ParticipationStatus',
    'model/Ranking', 'repository/RankingRepository', 'service/RankingService',
    'model/Match', 'repository/MatchRepository', 'model/enums/MatchStatus', 'model/enums/MatchType',
    'telegram/TelegramCampaignStore', 'rating/feedback/EloPilotFeedbackRepository'))
LEGACY_STORAGE.update(LEGACY + 'model/americano/' + name for name in AMERICANO_MODELS)
LEGACY_STORAGE.update(LEGACY + 'repository/americano/' + name + 'Repository' for name in AMERICANO_MODELS)
LEGACY_STORAGE.update(LEGACY + 'adapter/roundrobin/LegacyRoundRobin' + op + 'Adapter' for op in ROUND_ROBIN_OPERATIONS)
LEGACY_STORAGE.update(LEGACY + 'mapper/americano/' + name + suffix for name in ROUND_ROBIN_MAPPERS for suffix in ('', 'Impl'))
STORAGE_CLIENTS = {BOOT_CLIENT + name for name in (
    'mapper/TelegramAudienceMapper', 'mapper/TelegramAudienceMapperImpl', 'preview/PilotEloRefresh',
    'preview/PlayoffPilotData', 'preview/PlayoffPilotFixtureService', 'preview/PreviewConfiguration',
    'preview/PreviewEloHistory', 'preview/PreviewEloLiveEvents', 'preview/PreviewFixtureService',
    'receipts/PaymentReceiptWebAdapter', 'receipts/ReceiptReviewService', 'results/ResultSnapshot',
    'service/TelegramMessagePreviewService', 'service/TelegramParticipationCoordinator',
    'telegram/CampaignAudienceGuard', 'telegram/TelegramCampaignService',
)} | {WEB_CLIENT + name for name in (
    'service/PublicDiscoveryService', 'service/TournamentAccessService',
    'service/TournamentSocialDraftService', 'service/TournamentSocialPackageService',
    'service/calendar/PublicCalendarService', 'service/conduct/AdditionalPointsService',
    'service/conduct/ConductAdminWebAdapter',
)}
TEST_TOOL_WEB_CLIENTS = tuple('com/padle/core/web/testtournament/' + name for name in (
    'TestRegistrationCancellationWebAdapter', 'TestRegistrationMessages', 'TestTournamentController', 'TestTournamentPlayersController', 'TestTournamentRosterController',
    'TestManualRegistrationController', 'TestTournamentStatsResponse', 'RegistrationCancellationController'))
TEST_TOOL_SQL = (b'tournament_registrations_db', b'tournaments_db', b'player_padel_db',
                 b'admin_registration_requests_db')
BOOTSTRAP_APPLICATION = CLASSES + WIRING[0] + '.class'
SESSION_WEB = CLASSES + LEGACY + 'config/PersistentWebSessionConfiguration.class'
SESSION_JDBC = PERSISTENCE + 'session/JdbcWebSessionConfiguration.class'
BRIDGES = Path(__file__).with_name('persistence-bridges.txt')
DATABASE_TYPES = (PERSISTENCE.encode(), b'org/springframework/jdbc/', b'org/springframework/data/',
                  b'jakarta/persistence/', b'javax/sql/', b'java/sql/')
IDENTITY_CLIENTS = {BOOT_CLIENT + name for name in (
    'security/oauth2/CustomOAuth2UserService', 'security/oauth2/OAuth2UserManagementService',
    'service/PlayerPhoneGuard',
)} | {WEB_CLIENT + name for name in (
    'mapper/PlayerSummaryMapper', 'mapper/PlayerSummaryMapperImpl', 'service/AccountService',
    'service/GuestProfileClaimService', 'service/PasswordResetService',
    'service/PlayerDuplicatesAuditService', 'service/PlayerRegistrationService',
)}
PLAYER_READ_CLIENTS = {WEB_CLIENT + name for name in (
    'service/ParticipantPreferences', 'mapper/PlayerEventsMapper', 'mapper/PlayerEventsMapperImpl',
    'mapper/PlayerTournamentViewMapper', 'mapper/PlayerTournamentViewMapperImpl',
    'mapper/PlayingSideMapper', 'mapper/PlayingSideMapperImpl', 'service/PlayerDirectoryService',
    'service/PlayerEventsService', 'service/PlayerTournamentViews', 'service/PlayingSideService',
)} | {APPLICATION_CLIENT + 'registration/ParticipationReviews'}
IDENTITY_STORAGE = (b'player_padel_db', b'password_reset_tokens', b'guest_profile_claims', b'/repository/')
ADMIN_XLSX_WEB_CONTROLLER = 'com/padle/core/web/admin/DataExportController.class'
ADMIN_XLSX_SERVICE = 'com/padle/core/integrations/results/AdminXlsxExportService'
OWNER_PRINCIPAL = LEGACY + 'model/Owner.class'
PLAYER_SESSION_FORMAT = CLASSES + LEGACY + 'model/PlayerPadel.class'
FORBIDDEN = (
    LEGACY.encode(), b'com/padle/core/contract/', b'com/padle/core/web/',
    b'com/padle/core/integrations/', b'org/springframework/web/', b'org/springframework/security/'
)


def changelog_names(archive, prefix=''):
    return [name for name in archive.namelist()
            if name.startswith(prefix + CHANGELOG) and not name.endswith('/')]


def contains_storage(names, prefix=''):
    for name in names:
        if not name.startswith(prefix) or not name.endswith('.class'):
            continue
        path = name.removeprefix(prefix)
        if path.startswith(PERSISTENCE) or path.removesuffix('.class').split('$')[0] in LEGACY_STORAGE:
            return True
    return False


def check_library(library, source):
    names = library.namelist()
    if len(names) != len(set(names)) or any(name.startswith('BOOT-INF/') for name in names):
        raise ValueError('Persistence должна быть обычной библиотекой без повторов записей')
    if AUDIT_QUERY not in names:
        raise ValueError('В persistence отсутствует SQL выгрузки турниров для сверки')
    if not REQUIRED.issubset(names):
        raise ValueError('В persistence отсутствуют перенесённые JPA-типы или конфигурация')
    entities = (AMERICANO_ENTITIES | KING_OF_COURT_ENTITIES | TOURNAMENT_ENTITIES
                | {BRACKET_MATCH, RANKING + 'Ranking.class', PARTICIPATION + 'ParticipationRequest.class',
                   PERSISTENCE + 'identity/PlayerPadel.class'})
    for entity in entities:
        if b'Ljakarta/persistence/Entity;' not in library.read(entity):
            raise ValueError('Ожидалась JPA-сущность в persistence: ' + entity)
    for name in names:
        if name.endswith('.class'):
            code = library.read(name)
            if not name.startswith(PERSISTENCE) or code[:4] != b'\xca\xfe\xba\xbe' or int.from_bytes(code[6:8], 'big') != 61:
                raise ValueError('Persistence-класс должен принадлежать модулю и иметь bytecode Java 17: ' + name)
            if any(marker in code for marker in FORBIDDEN):
                raise ValueError('Persistence ссылается на запрещённый слой: ' + name)

    session = library.read(SESSION_JDBC)
    if not all(marker in session for marker in (b'EnableJdbcHttpSession', b'springSessionTransactionOperations',
                                                  b'PlatformTransactionManager', b'setPropagationBehavior')):
        raise ValueError('Persistence должна подключать JDBC-сессии с собственной транзакцией')
    if b'CookieSerializer' in session or b'org/springframework/session/web/' in session:
        raise ValueError('Cookie и HTTP-слой сессий принадлежат bootstrap')
    configuration = library.read(WIRING[1] + '.class')
    if not all(marker in configuration for marker in (b'AutoConfigurationPackage', b'ComponentScan')):
        raise ValueError('PersistenceConfiguration должна регистрировать сканирование и пакет JPA')

    resources = source.parent.parent
    expected_sql = {path.relative_to(resources).as_posix(): path.read_bytes()
                    for path in resources.rglob('*.sql') if path.is_file()}
    packaged_sql = {name: library.read(name) for name in names if name.endswith('.sql')}
    if packaged_sql != expected_sql:
        raise ValueError('SQL в persistence должен совпадать с исходниками побайтно')

    packaged = {name[len(CHANGELOG):]: library.read(name) for name in changelog_names(library)}
    expected = {path.relative_to(source).as_posix(): path.read_bytes()
                for path in source.rglob('*') if path.is_file()}
    if 'changelog-master.yaml' not in expected or packaged != expected:
        raise ValueError('Дерево Liquibase в persistence должно совпадать с исходниками побайтно')
    return len(packaged)


def manifest(archive):
    # Продолжение строки манифеста JAR помечено одним начальным пробелом.
    raw = re.sub(rb'\r?\n ', b'', archive.read(MANIFEST))
    return BytesParser().parsebytes(raw)


def register_project_classes(entries, owner, owners):
    for path in entries:
        if not path.startswith('com/padle/core/') or not path.endswith('.class'):
            continue
        if path in owners:
            raise ValueError(f'Класс {path} встречается в {owners[path]} и {owner}')
        owners[path] = owner


def check_monolith_assembly(app):
    pom_namespace = {'pom': 'http://maven.apache.org/POM/4.0.0'}
    modules = [module.text for module in ElementTree.parse(POM).findall('pom:modules/pom:module', pom_namespace)]
    if Counter(modules) != Counter(APPLICATION_MODULES | {BOOTSTRAP}):
        raise ValueError('Maven reactor должен содержать семь согласованных модулей')

    entries = app.namelist()
    if entries.count(MANIFEST) != 1 or entries.count(BOOTSTRAP_APPLICATION) != 1:
        raise ValueError('Требуется по одному манифесту и классу запуска в bootstrap')
    boot = manifest(app)
    expected_start = WIRING[0].replace('/', '.')
    if (boot.get_all('Main-Class') != ['org.springframework.boot.loader.launch.JarLauncher']
            or boot.get_all('Start-Class') != [expected_start] or boot.get('Implementation-Title') != BOOTSTRAP):
        raise ValueError('Манифест Boot JAR должен запускать PadelCoreServiceApplication через JarLauncher')
    version = boot.get('Implementation-Version')
    if not version:
        raise ValueError('В манифесте Boot JAR отсутствует версия приложения')
    expected = {f'{LIB}{name}-{version}.jar': name for name in APPLICATION_MODULES}
    actual = [name for name in entries if name.startswith(LIB + 'padel-') and name.endswith('.jar')]
    if Counter(actual) != Counter(expected.keys()):
        raise ValueError('Boot JAR должен содержать ровно по одной библиотеке шести внутренних модулей')

    owners = {}
    register_project_classes((path[len(CLASSES):] for path in entries if path.startswith(CLASSES)), BOOTSTRAP, owners)
    for entry, name in sorted(expected.items()):
        with zipfile.ZipFile(io.BytesIO(app.read(entry))) as library:
            library_entries = library.namelist()
            register_project_classes(library_entries, name, owners)
            identity = f'META-INF/maven/com.padle.core/{name}/pom.properties'
            if library_entries.count(MANIFEST) != 1 or library_entries.count(identity) != 1:
                raise ValueError('Библиотека не соответствует модулю Maven: ' + entry)
            metadata = manifest(library)
            if (metadata.get('Main-Class') or metadata.get('Start-Class')
                    or any(path.startswith('BOOT-INF/') for path in library_entries)
                    or WIRING[0] + '.class' in library_entries):
                raise ValueError('Библиотека не должна содержать вторую точку запуска: ' + entry)


def check_test_tool_clients(archive, clients):
    names = archive.namelist()
    for facade in clients:
        if facade + '.class' not in names:
            raise ValueError('В модуле отсутствует HTTP-адаптер тестовых турниров: ' + facade)
    for name in names:
        if name.endswith('.class') and name.removesuffix('.class').split('$', 1)[0] in clients:
            code = archive.read(name)
            if any(marker in code for marker in DATABASE_TYPES + TEST_TOOL_SQL):
                raise ValueError('Тестовый инструмент обращается к БД в обход порта: ' + name)


def check_storage_clients(app, libraries):
    client_types = (TOURNAMENT_CARD_CLIENTS | REGISTRATION_SCENARIOS | IDENTITY_CLIENTS | PLAYER_READ_CLIENTS
                    | STORAGE_CLIENTS | SOLO_ROSTER_PORTS.keys() | CONDUCT_CLIENT_CONTRACTS.keys()
                    | PAYMENT_CLIENT_PORTS.keys() | EMAIL_CLIENT_CONTRACTS.keys() | REGISTRATION_CLIENT_CONTRACTS.keys())
    # Ключ включает библиотеку-владельца или BOOT-INF/classes для bootstrap.
    missing = set(client_types)
    contracts = {}
    for group in (SOLO_ROSTER_PORTS, CONDUCT_CLIENT_CONTRACTS, PAYMENT_CLIENT_PORTS, EMAIL_CLIENT_CONTRACTS,
                  REGISTRATION_CLIENT_CONTRACTS):
        for name, ports in group.items():
            contracts.setdefault(name, set()).update(ports)

    def inspect(archive, prefix):
        for entry in archive.infolist():
            if not entry.filename.endswith('.class'):
                continue
            name = prefix + entry.filename
            enclosing_class = name[:-6].split('$', 1)[0]
            if enclosing_class not in client_types:
                continue
            code = archive.read(entry)
            if name == enclosing_class + '.class':
                missing.discard(enclosing_class)
                absent = sorted(port.decode() for port in contracts.get(enclosing_class, ()) if port not in code)
                if absent:
                    raise ValueError(f'Клиент не использует ожидаемый прикладной контракт: {name} -> {absent[0]}')
            if enclosing_class in STORAGE_CLIENTS and any(marker in code for marker in DATABASE_TYPES):
                raise ValueError('Клиент хранилища обращается к БД в обход порта: ' + name)
            if enclosing_class in IDENTITY_CLIENTS and any(
                    marker in code for marker in DATABASE_TYPES + IDENTITY_STORAGE + (b'SELECT ',)):
                raise ValueError('Клиент identity обращается к БД в обход порта: ' + name)
            if enclosing_class in PLAYER_READ_CLIENTS and any(
                    marker in code for marker in DATABASE_TYPES + IDENTITY_STORAGE + (b'SELECT ',)):
                raise ValueError('Клиент кабинета обращается к БД в обход порта: ' + name)
            if enclosing_class in TOURNAMENT_CARD_CLIENTS and any(
                    marker in code for marker in DATABASE_TYPES + (b'tournaments_db', b'SELECT ')):
                raise ValueError('Клиент карточки турнира обращается к БД в обход порта: ' + name)
            if enclosing_class in REGISTRATION_SCENARIOS and any(
                    marker in code for marker in DATABASE_TYPES + TEST_TOOL_SQL + (b'SELECT ',)):
                raise ValueError('Сценарий регистрации обращается к БД в обход порта: ' + name)
            if enclosing_class in PAYMENT_CLIENT_PORTS and any(
                    marker in code for marker in DATABASE_TYPES + TEST_TOOL_SQL + (
                        b'org/hibernate/', b'payments_db', b'pair_cancellations_db', b'marketing_events_db',
                        b'SELECT ',)):
                raise ValueError('Клиент оплаты обращается к БД в обход порта: ' + name)
            if enclosing_class in EMAIL_CLIENT_CONTRACTS and any(
                    marker in code for marker in DATABASE_TYPES + TEST_TOOL_SQL + (
                        b'org/hibernate/', b'SELECT ', b'/service/LegacyGuestPartnerNotice')):
                raise ValueError('Клиент почтовых уведомлений обращается к БД в обход порта: ' + name)
            if enclosing_class in CONDUCT_CLIENT_CONTRACTS and (
                    any(marker in code for marker in DATABASE_TYPES + (
                        b'org/hibernate/', b'matches_db', b'americano_rounds_db', b'americano_players_db'))
                    or any(marker in code.upper() for marker in (b'SELECT ', b'INSERT INTO ', b'UPDATE ', b'DELETE FROM '))):
                raise ValueError('Клиент проведения обращается к БД в обход порта: ' + name)

    inspect(app, '')
    for module in ('padel-web', 'padel-application', 'padel-integrations'):
        path = next(name for name in libraries if name.startswith(LIB + module + '-'))
        with zipfile.ZipFile(io.BytesIO(app.read(path))) as library:
            inspect(library, module + '/')
    if missing:
        raise ValueError('Отсутствуют клиенты в модулях-владельцах: ' + ', '.join(sorted(missing)))


def check_archive(path, source):
    with zipfile.ZipFile(path) as app:
        check_monolith_assembly(app)
        names = app.namelist()
        libraries = [name for name in names if name.startswith(LIB) and name.endswith('.jar')]
        persistence = [name for name in libraries if name.startswith(LIB + 'padel-persistence-')]
        web = next(name for name in libraries if name.startswith(LIB + 'padel-web-'))
        with zipfile.ZipFile(io.BytesIO(app.read(web))) as library:
            check_test_tool_clients(library, TEST_TOOL_WEB_CLIENTS)
            if (CLASSES + OWNER_PRINCIPAL in names or OWNER_PRINCIPAL not in library.namelist()
                    or b'Ljakarta/persistence/Entity;' in library.read(OWNER_PRINCIPAL)):
                raise ValueError('У совместимого principal Owner должен быть один владелец в padel-web')
            card_markers = DATABASE_TYPES + (b'tournaments_db', b'SELECT ')
            web_clients = {
                'com/padle/core/web/admin/AdminController': card_markers,
                **{LEGACY + 'marketing/' + name: DATABASE_TYPES for name in
                   ('MarketingContextService', 'InternalAttributionService', 'AttributionRegistrationJournal')},
                **{'com/padle/core/web/' + name: DATABASE_TYPES for name in (
                    'admin/TournamentSocialDraftController', 'admin/TournamentSocialPackageController',
                    'admin/AdminTelegramPipelineController', 'telegram/TelegramPipelineStatusController',
                    'rating/RankingController', 'rating/RankingMapper', 'rating/RankingMapperImpl',
                    'rating/EloPilotFeedbackController')},
                LEGACY + 'service/contact/OrganizerContacts': card_markers,
                'com/padle/core/web/admin/GuestProfileClaimController': DATABASE_TYPES + IDENTITY_STORAGE + (b'SELECT ',),
            }
            web_clients[LEGACY + 'service/TournamentService'] = card_markers + (
                b'/conduct/americano/AmericanoMatchRepository', b'/conduct/kingofcourt/TournamentKingOfCourtRepository',
                b'findTopByOrderByCreatedAtDesc', b'findTop5ByOwnerIdOrderByCreatedAtDesc', b'jakarta/persistence/criteria/',
                b'org/springframework/data/jpa/domain/Specification', b'countStatusesByTournamentIds',
                b'countConfirmedPairsByTournamentIds', b'countWaitlistPairsByTournamentIds')
            web_clients[LEGACY + 'controller/view/TournamentViewController'] = card_markers
            for name in (
                    'controller/AuthController',
                    'controller/PlayerPadelController',
                    'controller/api/AccountController',
                    'controller/api/PlayerContactController',
                    'controller/player/PerfilController',
                    'controller/player/PlayerDashboardController',
                    'dto/PlayerPage',
                    'mapper/PlayerMapper',
                    'mapper/PlayerMapperImpl',
                    'mapper/PlayerPrincipalMapper',
                    'mapper/PlayerPrincipalMapperImpl',
                    'security/PlayerUserService',
            ):
                web_clients[LEGACY + name] = DATABASE_TYPES + IDENTITY_STORAGE + (b'SELECT ',)
            for client, markers in web_clients.items():
                if client + '.class' not in library.namelist():
                    raise ValueError('В padel-web отсутствует клиент прикладного порта: ' + client)
                for entry in library.namelist():
                    if entry.removesuffix('.class').split('$', 1)[0] == client and any(
                            marker in library.read(entry) for marker in markers):
                        raise ValueError('Административный клиент обращается к БД в обход порта: ' + entry)
            conduct_controllers = {
                'kingofcourt/KingOfCourtViewController': (KING_CONDUCT_PORT,),
                'americano/TeamAmericanoViewController': (ROUND_ROBIN_STORAGE,),
                'playoff/TeamPlayoffViewController': (TEAM_PLAYOFF_READS + b'$Match', TEAM_PLAYOFF_STATE + b'$MatchState'),
            }
            for controller, contracts in conduct_controllers.items():
                path = 'com/padle/core/web/conduct/' + controller + '.class'
                code = library.read(path)
                if any(port not in code for port in contracts) or any(marker in code for marker in DATABASE_TYPES):
                    raise ValueError('Игровой пульт должен использовать прикладные контракты: ' + controller)
            if KING_CONDUCT_PORT not in library.read('com/padle/core/web/admin/AdminKingOfCourtController.class'):
                raise ValueError('Пульт King of Court должен использовать прикладной порт проведения')
            if ADMIN_XLSX_WEB_CONTROLLER not in library.namelist():
                raise ValueError('В padel-web отсутствует контроллер административной выгрузки XLSX')
            xlsx_code = library.read(ADMIN_XLSX_WEB_CONTROLLER)
            if any(marker in xlsx_code for marker in DATABASE_TYPES + (b'SELECT ', b'/repository/')):
                raise ValueError('Контроллер административной выгрузки обращается к БД в обход порта')
        liquibase = [name for name in libraries if name.startswith(LIB + 'liquibase-core-')]
        jdbc_sessions = [name for name in libraries if name.startswith(LIB + 'spring-session-jdbc-')]
        if len(persistence) != 1 or len(liquibase) != 1 or len(jdbc_sessions) != 1:
            raise ValueError('Требуется по одной библиотеке padel-persistence, liquibase-core и spring-session-jdbc')
        if BOOTSTRAP_APPLICATION not in names or WIRING[1].encode() not in app.read(BOOTSTRAP_APPLICATION):
            raise ValueError('Точка запуска должна иметь явный импорт PersistenceConfiguration')
        if SESSION_WEB not in names or b'AdminSessionCookieSerializer' not in app.read(SESSION_WEB):
            raise ValueError('Настройка cookie сессии должна находиться в bootstrap')
        if any(name.endswith('.sql') for name in names):
            raise ValueError('SQL-ресурс помещён в bootstrap вне библиотеки хранения')
        bridges = check_bridges(app, load_bridges(BRIDGES))
        if AUDIT_QUERY in names or CLASSES + AUDIT_QUERY in names:
            raise ValueError('SQL выгрузки турниров для сверки продублирован в bootstrap')
        if changelog_names(app, CLASSES) or changelog_names(app):
            raise ValueError('Liquibase должен упаковываться только внутри persistence')
        if contains_storage(names, CLASSES):
            raise ValueError('В bootstrap осталась копия перенесённого класса хранения')
        integrations = next(entry for entry in libraries if entry.startswith(LIB + 'padel-integrations-'))
        with zipfile.ZipFile(io.BytesIO(app.read(integrations))) as library:
            path = ADMIN_XLSX_SERVICE + '.class'
            if path not in library.namelist() or b'com/padle/core/application/results/AdminXlsxExportSource' not in library.read(path):
                raise ValueError('Интеграции должны формировать XLSX через AdminXlsxExportSource')
            for name in library.namelist():
                if name.endswith('.class') and name[:-6].split('$', 1)[0] == ADMIN_XLSX_SERVICE:
                    if any(marker in library.read(name) for marker in DATABASE_TYPES + (b'SELECT ', b'/repository/')):
                        raise ValueError('Сервис административной выгрузки обращается к БД в обход порта: ' + name)
        check_storage_clients(app, libraries)
        application = next(entry for entry in libraries if entry.startswith(LIB + 'padel-application-'))
        with zipfile.ZipFile(io.BytesIO(app.read(application))) as library:
            for scenario in ('IndividualTournamentReminderScheduler', 'PairTournamentReminderScheduler'):
                entry = 'com/padle/core/application/notification/' + scenario + '.class'
                if entry not in library.namelist() or EMAIL_REMINDERS_PORT not in library.read(entry):
                    raise ValueError('Прикладное напоминание должно использовать TournamentEmailReminders: ' + scenario)
        participation_types = tuple(path.removesuffix('.class').encode() for path in PARTICIPATION_CLASSES)
        for name in names:
            if name.startswith(CLASSES) and name.endswith('.class'):
                code = app.read(name)
                enclosing_class = name.removesuffix('.class').split('$', 1)[0]
                if b'Ljakarta/persistence/Entity;' in code:
                    raise ValueError('JPA-сущность в bootstrap: ' + name)
                if any(marker in code for marker in (b'payment_receipts', b'telegram_receipt_uploads', RECEIPT_ADAPTER.encode())):
                    raise ValueError('Bootstrap обращается к хранению чеков в обход порта: ' + name)
                if name in (CLASSES + LEGACY + 'telegram/PlayerTelegramStore.class',
                            CLASSES + LEGACY + 'telegram/PlayerTelegramOnboardingStore.class') and any(
                        marker in code for marker in (b'player_telegram_connections', b'player_telegram_tokens',
                                                      b'player_telegram_onboarding', b'player_contact_preferences')):
                    raise ValueError('Хранение привязки Telegram осталось в bootstrap: ' + name)
                if any(marker in code for marker in (b'telegram_campaigns', b'telegram_campaign_recipients',
                                                      b'telegram_campaign_actions', TELEGRAM_CAMPAIGN_ADAPTER.encode())):
                    raise ValueError('Bootstrap обращается к хранению кампаний в обход порта: ' + name)
                if b'tournament_social_packages' in code or SOCIAL_PACKAGE_ADAPTER.encode() in code:
                    raise ValueError('Bootstrap обращается к комплекту публикации в обход порта: ' + name)
                if b'tournament_result_exports' in code or (PERSISTENCE + 'results/JdbcResultExportAudit').encode() in code:
                    raise ValueError('Bootstrap обращается к журналу выгрузок в обход порта: ' + name)
                if any(marker in code for marker in (b'ui_preview.elo_score_corrections', b'elo_pilot_feedback_db')):
                    raise ValueError('SQL истории Elo или обратной связи остался в bootstrap: ' + name)
                if b'pair_replacement_notices_db' in code or PAIR_NOTICE_ADAPTER.encode() in code:
                    raise ValueError('Bootstrap обращается к уведомлениям о замене партнёра в обход порта: ' + name)
                if b'solo_roster_operations_db' in code or SOLO_ROSTER_ADAPTER.encode() in code:
                    raise ValueError('Bootstrap обращается к журналу одиночных заявок в обход порта: ' + name)
                if b'pair_proposal_responses_db' in code or PAIR_PROPOSAL_ADAPTER.encode() in code:
                    raise ValueError('Bootstrap обращается к истории предложений пары в обход порта: ' + name)
                if any(marker in code for marker in participation_types):
                    raise ValueError('Bootstrap обращается к хранению запросов участия в обход порта: ' + name)
        if PLAYER_SESSION_FORMAT not in names or b'jakarta/persistence/' in app.read(PLAYER_SESSION_FORMAT):
            raise ValueError('PlayerPadel в bootstrap должен содержать только формат старой сессии')
        for nested in libraries:
            with zipfile.ZipFile(io.BytesIO(app.read(nested))) as archive:
                if nested == persistence[0]:
                    count = check_library(archive, source)
                elif AUDIT_QUERY in archive.namelist():
                    raise ValueError('SQL выгрузки турниров для сверки продублирован: ' + nested)
                elif nested.startswith(LIB + 'padel-') and any(name.endswith('.sql') for name in archive.namelist()):
                    raise ValueError('SQL-ресурс помещён во внутренний модуль вне persistence: ' + nested)
                elif changelog_names(archive) or contains_storage(archive.namelist()):
                    raise ValueError('Ресурс Liquibase или перенесённый JPA продублирован: ' + nested)
        return count, bridges


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--jar', type=Path, default=Path('padel-bootstrap/target/padel-core-service-0.0.1-SNAPSHOT.jar'))
    parser.add_argument('--changelog', type=Path, default=Path('padel-persistence/src/main/resources/db/changelog'))
    args = parser.parse_args()
    files, bridges = check_archive(args.jar, args.changelog)
    print(f'persistence-artifact: семь модулей, один запуск и Liquibase. {files} ресурсов совпадают, '
          f'{bridges} переходных зависимостей учтены')
