#!/usr/bin/env python3
"""Проверяет единственного владельца application-классов в исполняемом jar."""
import argparse
import io
import zipfile

from java_classfile import type_references


PREFIX = 'com/padle/core/application/'
REQUIRED = {PREFIX + 'clubs/' + name + '.class'
            for name in ['PublicClub', 'PublicClubQuery', 'ClubReadPort', 'ClubDetails', 'InternalClubReadPort',
                         'ClubProfile', 'ClubProfile$Fields', 'ClubAdminReadPort', 'ClubAdminWritePort',
                         'ClubTournamentUsage']}
REQUIRED.update(PREFIX + 'identity/' + name + '.class' for name in (
    'LegacyPlayerProfileEditor', 'PlayerAccountRules', 'PlayerContactService', 'PlayerProfileChanges',
    'PlayerAdministration', 'AvailablePlayerPhone'))
REQUIRED.add(PREFIX + 'registration/TournamentLevelPolicy.class')
REQUIRED.update(PREFIX + 'registration/IndividualRegistrationCommand' + suffix + '.class'
                for suffix in ('', '$Enrollment'))
REQUIRED.update(PREFIX + 'registration/PairRegistrationCommand' + suffix + '.class'
                for suffix in ('', '$Enrollment', '$Members'))
REQUIRED.update(PREFIX + 'registration/' + name + '.class'
                for name in ('PairMembershipCommand', 'PlayerCancellationPolicy', 'PlayerCancellationPolicy$RosterUpdate'))
REQUIRED.update(PREFIX + 'registration/PlayerEventOverview' + suffix + '.class'
                for suffix in ('', '$Action', '$Mode', '$ParticipationAction', '$Event', '$Entry', '$Participation'))
REQUIRED.update(PREFIX + 'registration/PlayerParticipation' + suffix + '.class'
                for suffix in ('', '$Decision', '$RequestSummary', '$Review'))
REQUIRED.update(PREFIX + 'preview/' + name + '.class' for name in (
    'PreviewDatabaseVerifier', 'PreviewFixtureState', 'PreviewFixtureStorage', 'PreviewFixtureStorage$Player',
    'PlayoffPilotResults'))
REQUIRED.update(PREFIX + 'elo/' + name + '.class' for name in (
    'EloMatchHistory', 'EloMatchHistory$Match', 'PreviewEloCorrections', 'PreviewEloCorrections$Score',
    'EloPilotFeedback', 'EloPilotFeedback$Entry', 'EloPilotFeedback$Source', 'EloPilotFeedback$Topic',
    'EloPilotFeedback$MailStatus'))
REQUIRED.update(PREFIX + 'testtournament/' + name + '.class' for name in (
    'ManualTournamentRegistration', 'TestTournamentPlayers', 'TestTournamentRoster',
    'TestTournamentRoster$Stats', 'TestTournamentRosterReader'))
REQUIRED.update(PREFIX + 'notification/' + name + '.class'
                for name in ('EmailDelivery', 'EmailDelivery$Failure'))
REQUIRED.update(PREFIX + 'telegram/' + name + '.class' for name in (
    'PlayerTelegramLinks', 'PlayerTelegramOnboarding', 'PlayerTelegramOnboardingStore', 'PlayerTelegramOrganizerContact'))
REQUIRED.update(PREFIX + 'receipts/' + name + '.class' for name in (
    'ReceiptFiles', 'ReceiptStore', 'ReceiptRegistrations', 'ReceiptIntake', 'ReceiptReviewNotifications'))
REQUIRED.add(PREFIX + 'telegram/TelegramPipelineControl.class')
REQUIRED.update(PREFIX + 'telegram/' + name + '.class' for name in (
    'TelegramCampaignStore', 'TelegramCampaignStore$TextVersions', 'TelegramCampaignStore$Header',
    'TelegramCampaignStore$NewCampaign', 'TelegramCampaignStore$Creation', 'TelegramCampaignStore$Link',
    'TelegramCampaignStore$NewRecipient', 'TelegramCampaignStore$Dispatch', 'TelegramCampaignStore$StoredRecipient',
    'TelegramAudienceData', 'TelegramAudienceData$Event', 'TelegramAudienceData$Player'))
REQUIRED.update(PREFIX + 'results/' + name + '.class' for name in (
    'ResultExportService', 'ResultReport', 'ResultReportBuilder',
    'AdminXlsxExportSource', 'AdminXlsxExportSource$Dataset', 'AdminXlsxExportSource$SheetRows',
    'AdminXlsxExportSource$CellValue', 'AdminXlsxExportSource$EmptyValue', 'AdminXlsxExportSource$NumberValue',
    'AdminXlsxExportSource$BooleanValue', 'AdminXlsxExportSource$TextValue', 'AdminXlsxExportSource$DateValue',
    'AdminXlsxExportSource$ReadFailure',
    'ResultExportAudit', 'ResultExportAudit$Entry', 'ResultExportFormat', 'ResultExportSource',
    'ResultExportSource$Inputs', 'ResultExportSource$Event', 'ResultExportSource$KingRun',
    'ResultExportSource$Team', 'ResultExportSource$Profile', 'ResultExportSource$Match', 'TournamentAuditExport'))
REQUIRED.update(PREFIX + 'publication/TournamentSocialPackages' + suffix + '.class'
                for suffix in ('', '$Format', '$Slot', '$Metadata', '$Content', '$Card'))
REQUIRED.update(PREFIX + 'publication/' + name + '.class'
                for name in ('TournamentSocialDraftSource', 'TournamentSocialDraftSource$PlayoffFinal'))
REQUIRED.update(PREFIX + 'marketing/' + name + '.class' for name in (
    'QrCounters', 'QrCounters$Day', 'InternalAttribution', 'MetaAttribution', 'MarketingPaymentsReader', 'MarketingPaymentsReader$Row',
    'SourceReportReader', 'SourceReportReader$Query', 'SourceReportReader$Result',
    'SourceReportReader$Counts', 'SourceReportReader$Row'))
REQUIRED.update(PREFIX + 'receipts/' + name + '.class' for name in (
    'ReceiptStorage', 'ReceiptData', 'ReceiptData$State', 'ReceiptData$Receipt', 'ReceiptData$Upload',
    'ReceiptData$File', 'ReceiptData$RegistrationRef', 'ReceiptData$Player', 'ReceiptData$Registration'))
REQUIRED.update(PREFIX + 'receipts/' + name + '.class' for name in (
    'ReceiptReview', 'ReceiptReview$Outcome', 'ReceiptReview$RegistrationCycle', 'ReceiptReview$Unavailable', 'ReceiptWindow'))
REQUIRED.update(PREFIX + 'registration/ManualPaymentCommands' + suffix + '.class' for suffix in (
    '', '$Update', '$Confirmation', '$MissingPaymentData', '$ReceiptPaymentConflict'))
REQUIRED.add(PREFIX + 'tournament/EventTiming.class')
READ_PREFIX = PREFIX + 'roundrobin/'
REQUIRED.update(PREFIX + 'identity/' + name + '.class' for name in [
    'PlayerDirectory', 'PlayerDirectory$Page', 'PlayerSidePreferences', 'PlayerSidePreferences$State',
    'PlayerSidePreferences$Participant',
    'PasswordResetTokens', 'PasswordResetTokens$Token', 'OwnerAccount', 'OwnerAccount$Role',
    'OwnerAccounts', 'OwnerAccounts$Login', 'OwnerAccounts$Profile', 'PlayerIdentity',
    'PlayerProfiles', 'PlayerProfiles$Profile', 'PlayerProfiles$Login', 'PlayerProfiles$ProfileUpdate',
    'PlayerProfiles$PasswordChange', 'PlayerContacts$ContactUpdate',
    'PlayerProfiles$NewPlayer', 'PlayerDuplicateAuditSource', 'PlayerDuplicateAuditSource$Snapshot',
    'ProfileMergePlayers', 'ProfileMergePreparation', 'ProfileMergePreparation$Plan',
    'PlayerContacts', 'PlayingSide', 'GuestProfileClaims', 'GuestProfileClaims$Claim',
    'GuestProfileHistory', 'GuestProfileHistory$Counts',
])
REQUIRED.update(PREFIX + 'tournament/' + name + '.class' for name in (
    'Nivel', 'GenderFormat', 'PublicCatalogFilter', 'DeclaredEventLevel', 'PublicTournamentCatalog',
    'PublicTournamentCatalog$Event', 'PublicTournamentCatalog$Page', 'PublicTournamentCatalog$Participation',
    'TournamentListDetails', 'TournamentListDetails$Key', 'TournamentListDetails$Details',
    'TournamentAccessLookup', 'TournamentAccessContext', 'TournamentCard', 'TournamentCard$Fields',
    'TournamentCard$Contact', 'TournamentCardStore', 'PlayerTournamentReads',
    'PlayerTournamentReads$Registration', 'PlayerTournamentReads$TournamentSnapshot',
    'TournamentEmailReminders', 'TournamentEmailReminders$Candidate', 'TournamentEmailReminders$Recipient'))
REQUIRED.update(PREFIX + 'conduct/bracket/' + name + '.class' for name in (
    'ClassicBracketQueries', 'BracketMatchLookup', 'BracketMatchLookup$Participants', 'MatchType', 'MatchStatus', 'ClassicMatchData',
    'ClassicMatches', 'ClassicMatches$NewMatch', 'ClassicMatches$Score', 'ClassicMatches$Result',
    'ClassicBracketCommands', 'ClassicBracketCommands$Round'))
REQUIRED.update(PREFIX + 'conduct/history/' + name + '.class' for name in (
    'ConductHistoryCommands', 'ConductAction', 'ConductSubject', 'ConductResultTarget', 'ConductSnapshots', 'ConductSnapshots$Target',
    'ConductSnapshots$RegistrationDifference', 'ConductVersions', 'ConductVersions$Version',
    'ConductVersions$StoredVersion', 'ConductVersions$NewVersion', 'ConductVersions$PointsAuditEntry'))
REQUIRED.update(PREFIX + 'conduct/kingofcourt/' + name + '.class' for name in (
    'KingOfCourtCommands', 'KingOfCourtCommands$InvalidState', 'KingOfCourtCommands$NotFound',
    'KingOfCourtNotifications'))
REQUIRED.update(PREFIX + path + '.class' for path in (
    'conduct/points/AdditionalPointCommands', 'conduct/results/FinishedTournamentResults',
    'conduct/americano/AmericanoEnrollment', 'conduct/americano/AmericanoStandings',
    'registration/SoloRosterCommands', 'registration/SoloRosterPlayers', 'registration/RegistrationCancellations',
    'tournament/TournamentEditing', 'registration/PlayerPayments', 'registration/PairRosterChanges', 'registration/CanchaBookingEditor', 'registration/CanchaSiteBookings',
    'registration/CanchaSettingsException', 'registration/CanchaRegistrationCharges', 'registration/IndividualEnrollment',
    'registration/PairTournamentRegistration', 'roundrobin/RoundRobinScheduling', 'conduct/americano/AmericanoScheduling', 'registration/TournamentRegistrationException', 'conduct/americano/AmericanoFormatType',
    'conduct/history/ConductChange', 'conduct/history/ConductRevision', 'conduct/americano/RoundRobinConduct',
    'conduct/playoff/PlayoffConduct', 'conduct/playoff/PlayoffMatchOperations', 'conduct/playoff/PlayoffPairCommands',
    'conduct/playoff/PlayoffPairs', 'conduct/playoff/PlayoffCourtCommands', 'conduct/playoff/PlayoffCourtCommands$Change',
))
REQUIRED.update(PREFIX + 'conduct/kingofcourt/KingOfCourtConduct' + suffix + '.class' for suffix in (
    '', '$Event', '$Player', '$Roster', '$Run', '$Round', '$Court', '$Team', '$Result', '$Stats', '$RawStats'))
REQUIRED.update(PREFIX + 'conduct/live/PublicLiveData' + suffix + '.class' for suffix in (
    '', '$Event', '$KingScoreboard', '$KingRound', '$KingCourt', '$KingPlayer', '$KingTeam', '$KingResult', '$MatchLinks'))
REQUIRED.update(PREFIX + 'conduct/points/' + name + '.class' for name in (
    'AdditionalPoints', 'AdditionalPoints$Scope', 'AdditionalPoints$TournamentState', 'AdditionalPoints$Player',
    'AdditionalPoints$Entry', 'ScoreSheet', 'PointsTotal', 'PointsTotal$Stage'))
REQUIRED.update(PREFIX + 'ranking/' + name + '.class' for name in (
    'ClassicRankings', 'ClassicRankings$Standing', 'ClassicMatchScore', 'RankingService', 'RankingStatistics'))
REQUIRED.update(PREFIX + 'registration/' + name + '.class' for name in (
    'PlayerEventRegistrations', 'PlayerEventRegistrations$Event', 'PlayerEventRegistrations$Registration',
    'PlayerEventRegistrations$ReviewRegistration', 'PlayerEventRegistrations$ActivePayment',
    'TournamentRegistrations', 'TournamentRegistrations$View', 'TournamentRegistrations$Placement',
    'PairRegistrations', 'PairRegistration', 'PairRegistration$Terms', 'CancellationHistory$Candidate',
    'RegistrationPairPositions', 'RegistrationPairPositions$Entry',
    'RegistrationSource', 'ParticipationRequestStore', 'ParticipationRequestStore$Request',
    'ParticipationRequestStore$Trigger', 'ParticipationStatus', 'PairProposalResponses', 'PairProposalResponses$Response',
    'SoloRegistrationReminders', 'SoloRegistrationReminders$Candidate', 'SoloRegistrationReminders$PartnerData',
    'SoloRegistrationReminders$FinalReminder', 'PartnerActionTokens',
    'PairReplacementNotices', 'PairReplacementNotices$Notice', 'PairReplacementNotices$NewNotice',
    'SoloRosterOperations', 'SoloRosterOperations$Action', 'SoloRosterOperations$Saved',
    'SoloRosterOperations$NewOperation', 'SoloRosterOperations$History',
    'SoloRosterPayments', 'SoloRosterPayments$Payment',
    'Payments', 'Payments$Entry', 'Payments$Details', 'Payments$Details$DetailsBuilder',
    'PairSettlements', 'PairSettlements$Settlement', 'PairSettlements$Cancellation'))
REQUIRED.update(PREFIX + 'conduct/americano/' + name + '.class' for name in (
    'AmericanoPlayerStatus', 'AmericanoRoundStatus', 'PlayoffStage', 'RoundRobinScoringMode', 'TournamentPhase',
    'AmericanoRoundCommands',
    'SoloRosterTeamStore', 'SoloRosterTeamStore$Team', 'SoloRosterTeamStore$Match',
    'SoloRosterTeamStore$Pair', 'SoloRosterTeamStore$State'))
REQUIRED.update(PREFIX + 'conduct/americano/AmericanoConduct' + suffix + '.class' for suffix in (
    '', '$PlayerState', '$PlayerState$PlayerStateBuilder', '$RoundState', '$RoundState$RoundStateBuilder',
    '$MatchState', '$MatchState$MatchStateBuilder', '$PlayerName'))
REQUIRED.update(PREFIX + 'conduct/results/' + name + '.class' for name in (
    'FinishedResults', 'FinishedResults$Change', 'FinishedResults$Editor', 'FinishedResults$Format',
    'FinishedResults$Match', 'FinishedResults$Team', 'FinishedResultsReads', 'FinishedResultsReads$AmericanoRows',
    'FinishedResultsQuery', 'FinishedResultsCommand'))
REQUIRED.update(PREFIX + 'conduct/playoff/' + name + '.class' for name in (
    'PlayoffTournamentCommands', 'PlayoffStageTransitions', 'PlayoffRoster', 'PlayoffPhaseQueries', 'PlayoffEvents', 'PlayoffTeamInput',
    'TeamQualificationScheduling', 'TeamPlayoffQuarterFinals', 'SoloRosterTeams',
    'TeamPlayoffWrites', 'TeamPlayoffParticipants', 'TeamPlayoffState',
    'TeamPlayoffMatchCommands', 'TeamPlayoffMatchCommands$PlayoffScoreChange',
    'TeamPlayoffState$EventState', 'TeamPlayoffState$Participant', 'TeamPlayoffState$RegistrationState',
    'TeamPlayoffState$TeamState', 'TeamPlayoffState$RoundState', 'TeamPlayoffState$MatchState',
    'TeamPlayoffState$TeamDraft', 'TeamPlayoffState$RoundDraft', 'TeamPlayoffState$MatchDraft',
    'TeamPlayoffState$PairMember'))
REQUIRED.update(PREFIX + 'conduct/playoff/TeamPlayoffReads' + suffix + '.class' for suffix in (
    '', '$Round', '$Team', '$Player', '$Match', '$TeamSlot'))
REQUIRED.update(READ_PREFIX + name + '.class' for name in [
    'RoundRobinStorage', 'RoundRobinStorage$Team', 'RoundRobinStorage$Round', 'RoundRobinStorage$Match',
    'RoundRobinReadPort', 'RoundRobinRankingQuery', 'RoundRobinRankingComposer', 'RoundRobinNotFound',
    'RoundRobinReadSet', 'RoundRobinReadSet$Event', 'RoundRobinReadSet$Team', 'RoundRobinReadSet$Player',
    'RoundRobinReadSet$Statistics', 'RoundRobinReadSet$Round', 'RoundRobinReadSet$Match',
    'RoundRobinReadSet$ScoringMode', 'RoundRobinReadSet$Phase', 'RoundRobinReadSet$Status',
    'RoundRobinReadSet$TeamStatus', 'RoundRobinReadSet$Side', 'RoundRobinRanking',
    'RoundRobinRanking$RankedTeam', 'RoundRobinRanking$AdditionalMatch', 'RoundRobinRanking$FinalStanding'])
REQUIRED.update(READ_PREFIX + name + '.class' for name in [
    'RoundRobinPosition', 'RoundRobinPositionInput', 'RoundRobinPositionInput$PositionTeam',
    'RoundRobinPositionInput$PositionMatch', 'RoundRobinPositionPort', 'RoundRobinPositionCommand',
    'RoundRobinStandingsCalculation'])
REQUIRED.update(READ_PREFIX + name + '.class' for name in [
    'RoundRobinFinishCommand', 'RoundRobinFinishPort', 'RoundRobinFinishEvent',
    'RoundRobinFinishCancelled', 'RoundRobinFinishIncomplete',
    'RoundRobinScoring', 'RoundRobinMatchCommands', 'RoundRobinMatchCommands$Placement'])
ENGINE_PREFIX = 'com/padle/core/padelcoreservice/service/americano/'
REQUIRED.update(PREFIX + path + '.class' for path in (
    'elo/EloStandings', 'elo/PreviewEloReplay', 'elo/EloRefreshSource', 'elo/EloPilotSnapshot', 'elo/EloPilotResults',
    'elo/EloPilotFeedbackService', 'notification/IndividualTournamentReminderScheduler',
    'notification/PairTournamentReminderScheduler', 'notification/SoloRegistrationSchedulerService',
    'marketing/QrStatsService', 'marketing/QrStats', 'marketing/QrStats$Day', 'marketing/QrSummary',
    'marketing/RebyQrActions', 'marketing/AttributionVisits', 'elo/EloLiveEvents', 'elo/PreviewEloCalculation',
    'preview/PreviewFixtureOperations', 'preview/PlayoffFixtureOperations', 'preview/PlayoffFixtureScenarios',
    'marketing/RegistrationSourceReportService', 'marketing/MarketingReportService', 'telegram/TelegramCampaignDispatch',
    'telegram/TelegramBooking', 'telegram/PlayerTelegramTariffs', 'telegram/PlayerTelegramPaymentInstructions',
    'telegram/PlayerTelegramEventPayments', 'telegram/TelegramText', 'telegram/TelegramLocale', 'telegram/TelegramMenuSession',
    'telegram/TelegramMenuActions', 'telegram/TelegramNotifications', 'telegram/TelegramOrganizerSummary',
    'telegram/TelegramParticipationSummary', 'telegram/PlayerTelegramScheduler', 'telegram/PlayerTelegramAccess',
    'telegram/PlayerTelegramBotActions', 'telegram/CampaignAudienceGuard', 'telegram/CampaignTextSnapshots',
    'telegram/TelegramCampaignService', 'telegram/TelegramCampaignTranslationService', 'telegram/TelegramMessagePreviewService',
    'telegram/TelegramConfirmationComposer', 'telegram/TelegramParticipationCoordinator'))

ALLOWED_ENGINES = {ENGINE_PREFIX + name for name in [
    'RoundRobinSetStandingsEngine', 'RoundRobinSetStandingsEngine$Team',
    'RoundRobinSetStandingsEngine$Match', 'RoundRobinSetStandingsEngine$Ranked',
    'RoundRobinPointsStandingsEngine', 'RoundRobinPointsStandingsEngine$Team',
    'RoundRobinPointsStandingsEngine$Ranked', 'RoundRobinFinalOrderEngine',
    'RoundRobinFinalOrderEngine$Standing', 'RoundRobinFinalOrderEngine$Match', 'RoundRobinFinalOrderEngine$Ranked',
    'AmericanoScheduleEngine', 'AmericanoScheduleEngine$MatchSlot',
    'AmericanoScheduleValidator', 'AmericanoScheduleValidator$ScheduleReport']}
ALLOWED_ENGINES.update('com/padle/core/padelcoreservice/service/' + name for name in (
    'KingOfCourtPairingEngine', 'KingOfCourtPairingEngine$PartnershipKey',
    'KingOfCourtPairingEngine$PartnershipStats', 'KingOfCourtPairingEngine$PlayedCourt'))
COMPATIBLE_TYPES = {'com/padle/core/padelcoreservice/annotation/' + name for name in
                    ('Counted', 'Timed', 'TrackErrors', 'MetricTag')}
COMPATIBLE_TYPES.add('com/padle/core/padelcoreservice/util/TournamentLevelText')
REQUIRED.update(name + '.class' for name in COMPATIBLE_TYPES)
LOCAL_TYPES = ALLOWED_ENGINES | COMPATIBLE_TYPES
FORBIDDEN = [b'com/padle/core/padelcoreservice/', b'com/padle/core/persistence/',
             b'com/padle/core/integrations/', b'org/springframework/data/',
             b'org/springframework/jdbc/', b'org/springframework/web/', b'org/springframework/security/', b'jakarta/persistence/',
             b'tools/jackson/', b'com/fasterxml/jackson/', b'java/sql/', b'javax/sql/', b'jakarta/servlet/', b'org/apache/poi/']


def check_archive(path):
    with zipfile.ZipFile(path) as app:
        libraries = [name for name in app.namelist()
                     if name.startswith('BOOT-INF/lib/padel-application-') and name.endswith('.jar')]
        if len(libraries) != 1:
            raise ValueError('Требуется ровно одна библиотека padel-application')
        if any(name.startswith('BOOT-INF/classes/' + PREFIX) or
               name.removeprefix('BOOT-INF/classes/').removesuffix('.class') in COMPATIBLE_TYPES
               for name in app.namelist()):
            raise ValueError('Дубликат application-классов в bootstrap')
        with zipfile.ZipFile(io.BytesIO(app.read(libraries[0]))) as library:
            missing = REQUIRED - set(library.namelist())
            if missing:
                raise ValueError('В библиотеке отсутствуют сценарий, порт или read-модель: ' + ', '.join(sorted(missing)))
            if any(name.startswith('BOOT-INF/') for name in library.namelist()):
                raise ValueError('Application library не должна быть исполняемым jar')
            for name in library.namelist():
                if name.endswith('.class'):
                    code = library.read(name)
                    if code[:4] != b'\xca\xfe\xba\xbe' or int.from_bytes(code[6:8], 'big') != 61:
                        raise ValueError('Application bytecode должен соответствовать Java 17')
                    references = type_references(code)
                    forbidden = sorted(reference for reference in references if reference not in LOCAL_TYPES
                                       and any(reference.startswith(prefix.decode()) for prefix in FORBIDDEN))
                    if forbidden:
                        raise ValueError(f'Application зависит от запрещённого слоя: {name} -> {forbidden[0]}')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--jar', default='padel-bootstrap/target/padel-core-service-0.0.1-SNAPSHOT.jar')
    check_archive(parser.parse_args().jar)
    print('application-artifact: одна библиотека, Java 17, без копии в bootstrap и запрещённых слоёв')
