#!/usr/bin/env python3
"""Проверяет единственного владельца application-классов в исполняемом jar."""
import argparse
import io
import re
import struct
import zipfile


PREFIX = 'com/padle/core/application/'
REQUIRED = {PREFIX + 'clubs/' + name + '.class'
            for name in ['PublicClub', 'PublicClubQuery', 'ClubReadPort', 'ClubDetails', 'InternalClubReadPort',
                         'ClubProfile', 'ClubProfile$Fields', 'ClubAdminReadPort', 'ClubAdminWritePort',
                         'ClubTournamentUsage']}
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
REQUIRED.add(PREFIX + 'telegram/TelegramPipelineControl.class')
REQUIRED.update(PREFIX + 'telegram/' + name + '.class' for name in (
    'TelegramCampaignStore', 'TelegramCampaignStore$TextVersions', 'TelegramCampaignStore$Header',
    'TelegramCampaignStore$NewCampaign', 'TelegramCampaignStore$Creation', 'TelegramCampaignStore$Link',
    'TelegramCampaignStore$NewRecipient', 'TelegramCampaignStore$Dispatch', 'TelegramCampaignStore$StoredRecipient',
    'TelegramAudienceData', 'TelegramAudienceData$Event', 'TelegramAudienceData$Player'))
REQUIRED.update(PREFIX + 'results/' + name + '.class' for name in (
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
READ_PREFIX = PREFIX + 'roundrobin/'
REQUIRED.update(PREFIX + 'identity/' + name + '.class' for name in [
    'PlayerDirectory', 'PlayerDirectory$Page', 'PlayerSidePreferences', 'PlayerSidePreferences$State',
    'PlayerSidePreferences$Participant',
    'PasswordResetTokens', 'PasswordResetTokens$Token', 'OwnerAccount', 'OwnerAccount$Role',
    'OwnerAccounts', 'OwnerAccounts$Login', 'OwnerAccounts$Profile', 'PlayerIdentity',
    'PlayerProfiles', 'PlayerProfiles$Profile', 'PlayerProfiles$Login', 'PlayerProfiles$ProfileUpdate',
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
    'BracketMatchLookup', 'BracketMatchLookup$Participants', 'MatchType', 'MatchStatus', 'ClassicMatchData',
    'ClassicMatches', 'ClassicMatches$NewMatch', 'ClassicMatches$Score', 'ClassicMatches$Result'))
REQUIRED.update(PREFIX + 'conduct/history/' + name + '.class' for name in (
    'ConductAction', 'ConductSubject', 'ConductResultTarget', 'ConductSnapshots', 'ConductSnapshots$Target',
    'ConductSnapshots$RegistrationDifference', 'ConductVersions', 'ConductVersions$Version',
    'ConductVersions$StoredVersion', 'ConductVersions$NewVersion', 'ConductVersions$PointsAuditEntry'))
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
    'SoloRosterTeamStore', 'SoloRosterTeamStore$Team', 'SoloRosterTeamStore$Match',
    'SoloRosterTeamStore$Pair', 'SoloRosterTeamStore$State'))
REQUIRED.update(PREFIX + 'conduct/americano/AmericanoConduct' + suffix + '.class' for suffix in (
    '', '$PlayerState', '$PlayerState$PlayerStateBuilder', '$RoundState', '$RoundState$RoundStateBuilder',
    '$MatchState', '$MatchState$MatchStateBuilder', '$PlayerName'))
REQUIRED.update(PREFIX + 'conduct/playoff/' + name + '.class' for name in (
    'TeamPlayoffWrites', 'TeamPlayoffParticipants', 'TeamPlayoffState',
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
    'RoundRobinFinishCancelled', 'RoundRobinFinishIncomplete'])
ENGINE_PREFIX = 'com/padle/core/padelcoreservice/service/americano/'
ALLOWED_ENGINES = {ENGINE_PREFIX + name for name in [
    'RoundRobinSetStandingsEngine', 'RoundRobinSetStandingsEngine$Team',
    'RoundRobinSetStandingsEngine$Match', 'RoundRobinSetStandingsEngine$Ranked',
    'RoundRobinPointsStandingsEngine', 'RoundRobinPointsStandingsEngine$Team',
    'RoundRobinPointsStandingsEngine$Ranked', 'RoundRobinFinalOrderEngine',
    'RoundRobinFinalOrderEngine$Standing', 'RoundRobinFinalOrderEngine$Match', 'RoundRobinFinalOrderEngine$Ranked']}
FORBIDDEN = [b'com/padle/core/padelcoreservice/', b'com/padle/core/persistence/', b'org/springframework/data/',
             b'org/springframework/jdbc/', b'org/springframework/web/', b'org/springframework/security/', b'jakarta/persistence/',
             b'tools/jackson/', b'com/fasterxml/jackson/', b'java/sql/', b'javax/sql/', b'jakarta/servlet/', b'org/apache/poi/']


def type_references(code):
    """Читает имена Class и типы descriptor/signature целиком, включая generics/arrays."""
    try:
        count = struct.unpack_from('>H', code, 8)[0]
        index, offset = 1, 10
        strings, classes = {}, []
        while index < count:
            tag = code[offset]
            offset += 1
            if tag == 1:
                length = struct.unpack_from('>H', code, offset)[0]
                offset += 2
                if offset + length > len(code):
                    raise ValueError('Обрезанный constant pool')
                strings[index] = code[offset:offset + length].decode('utf-8', errors='replace')
                offset += length
            elif tag == 7:
                classes.append(struct.unpack_from('>H', code, offset)[0])
                offset += 2
            elif tag in (3, 4, 9, 10, 11, 12, 17, 18):
                offset += 4
            elif tag in (5, 6):
                offset += 8
                index += 1
            elif tag in (8, 16, 19, 20):
                offset += 2
            elif tag == 15:
                offset += 3
            else:
                raise ValueError('Неизвестный constant pool tag')
            if offset > len(code):
                raise ValueError('Обрезанный constant pool')
            index += 1
        references = {strings[entry] for entry in classes}
        for value in strings.values():
            references.update(re.findall(r'L([A-Za-z_$][\w$]*(?:/[A-Za-z_$][\w$]*)+)', value))
        return references
    except (IndexError, KeyError, struct.error) as failure:
        raise ValueError('Некорректный constant pool') from failure


def check_archive(path):
    with zipfile.ZipFile(path) as app:
        libraries = [name for name in app.namelist()
                     if name.startswith('BOOT-INF/lib/padel-application-') and name.endswith('.jar')]
        if len(libraries) != 1:
            raise ValueError('Требуется ровно одна библиотека padel-application')
        if any(name.startswith('BOOT-INF/classes/' + PREFIX) for name in app.namelist()):
            raise ValueError('Дубликат application-классов в bootstrap')
        with zipfile.ZipFile(io.BytesIO(app.read(libraries[0]))) as library:
            if not REQUIRED.issubset(library.namelist()):
                raise ValueError('В библиотеке отсутствуют сценарий, порт или read-модель')
            if any(name.startswith('BOOT-INF/') for name in library.namelist()):
                raise ValueError('Application library не должна быть исполняемым jar')
            for name in library.namelist():
                if name.endswith('.class'):
                    code = library.read(name)
                    if code[:4] != b'\xca\xfe\xba\xbe' or int.from_bytes(code[6:8], 'big') != 61:
                        raise ValueError('Application bytecode должен соответствовать Java 17')
                    references = type_references(code)
                    if any(any(reference.startswith(prefix.decode()) for prefix in FORBIDDEN)
                           and reference not in ALLOWED_ENGINES for reference in references):
                        raise ValueError('Application зависит от запрещённого слоя')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--jar', default='padel-bootstrap/target/padel-core-service-0.0.1-SNAPSHOT.jar')
    check_archive(parser.parse_args().jar)
    print('application-artifact: одна библиотека, Java 17, без копии в bootstrap и запрещённых слоёв')
