"""Проверяет владельцев веб-маршрутов и их моделей в готовом Boot JAR."""

import argparse
import io
from pathlib import Path
import zipfile


PACKAGE = 'com/padle/core/web/'
LEGACY = 'com/padle/core/padelcoreservice/'
TEMPLATES = {
    'templates/clubs/list.html',
    'templates/clubs/view.html',
    'templates/community/asado.html',
    'templates/community/awards.html',
    'templates/community/awards-admin.html',
    'templates/legal/terminos.html',
    'templates/legal/privacidad.html',
    'templates/legal/cookies.html',
    'templates/tournaments/team-playoff/tv.html',
    'templates/admin/telegram-messages.html',
    'templates/waitlist-confirmation.html',
    'templates/reserve-cancel-confirm.html',
    'templates/accept-pair.html',
    'templates/participation-response.html',
}
ROUTES = {PACKAGE + path + '.class' for path in (
    'clubs/ClubViewController', 'clubs/PublicClubController',
    'community/AsadoPageController',
    'community/AwardPageController',
    'community/AsadoController', 'community/AsadoAdminController',
    'community/AwardController', 'community/AwardAdminController', 'community/AwardExceptionHandler',
    'legal/LegalController',
    'consent/CookieController',
    'mobile/MobileAppViewController',
    'marketing/MarketingRedirectController', 'marketing/RebyQrController',
    'discovery/PublicDiscoveryController', 'calendar/PublicCalendarController', 'event/PublicEventController',
    'discovery/PublicTournamentController', 'calendar/TournamentCalendarController',
    'calendar/AdminCalendarController', 'calendar/AdminCalendarExceptionHandler',
    'player/IndividualRegistrationController',
    'registration/WaitlistController', 'registration/ReserveActionController',
    'registration/PartnerRegistrationController',
    'player/OrganizerParticipationController', 'player/PairReplacementNoticeController',
    'player/PairTermsController', 'player/ParticipantPreferencesController', 'player/PlayingSideController',
    'player/PlayerParticipationController',
    'player/ParticipationLinkController',
    'calendar/PersonalCalendarController', 'player/PlayerEventOverviewController', 'player/PlayerEventsController',
    'player/PlayerProfileController', 'player/PlayerProfileViewController', 'player/PlayerDashboardViewController',
    'player/PasswordResetController',
    'live/PublicLiveController', 'live/PublicLiveChannelInterceptor', 'live/PublicLiveTopic',
    'live/TelevisionController', 'live/TelevisionViewController',
    'registration/CanchaSiteBookingController', 'registration/CanchaSiteBookingExceptionHandler',
    'testtournament/TestTournamentPlayersController', 'testtournament/TestTournamentRosterController',
    'testtournament/TestManualRegistrationController',
    'testtournament/RegistrationCancellationController',
    'admin/PaymentReceiptController',
    'admin/AdditionalPointsController', 'admin/FinishedResultsController',
    'admin/FinishedResultsPageController', 'admin/TournamentConductHistoryController',
    'admin/TournamentAuditExportController',
    'admin/ResultExportController',
    'admin/DataExportController',
    'admin/AdminMetricsController',
    'telegram/TelegramCampaignController', 'telegram/TelegramMessagePreviewController',
    'telegram/TelegramMessagesPageController',
    'conduct/kingofcourt/KingOfCourtCommandController',
    'conduct/kingofcourt/KingOfCourtApiController',
)}
MODELS = {PACKAGE + path + '.class' for path in (
    'discovery/PublicCatalogPage', 'discovery/PublicHomeResponse', 'discovery/PublicTournamentDto',
    'marketing/QrRequestPolicy', 'marketing/QrStats', 'marketing/QrStats$Day',
    'marketing/QrSummary', 'marketing/RebyQrActions',
    'consent/MarketingConsentRevocation',
    'community/AsadoPageAccess', 'community/AsadoPageAccess$Participant', 'community/AsadoPageAccess$Event',
    'community/CommunityAccess', 'community/AsadoMapper', 'community/AsadoMapperImpl',
    'community/AsadoDtos', 'community/AsadoDtos$Save', 'community/AsadoDtos$Cancel',
    'community/AsadoDtos$Payment', 'community/AsadoDtos$Signup', 'community/AsadoDtos$Overview',
    'community/AsadoDtos$Register', 'community/AwardController$Choice', 'community/AwardController$Suggestion',
    'community/AwardController$Receipt', 'community/AwardAdminController$Admission',
    'calendar/PublicCalendarFeed', 'calendar/PublicCalendarFilter', 'calendar/OrganizerOrganization',
    'calendar/AdminCalendarMonth', 'calendar/AdminCalendarMonth$Event', 'calendar/AdminCalendarMonth$Venue',
    'calendar/AdminCalendarRead', 'calendar/AdminCalendarRead$Filters',
    'discovery/PublicTournamentController$ApiError', 'discovery/TournamentSchedule',
    'calendar/TournamentCalendarController$CalendarError', 'calendar/TournamentCalendarController$CalendarLinks',
    'calendar/TournamentCalendar', 'calendar/CalendarEvent', 'calendar/CalendarEventWriter',
    'calendar/PersonalCalendarResponse', 'player/PlayerProfileResponse', 'player/PlayerDashboardReader$Dashboard',
    'player/PlayerEventsController$Withdrawal', 'player/PlayerEventsController$ContactVisibility',
    'player/PasswordResetController$Request', 'player/PasswordResetController$Confirm',
    'player/PasswordResetController$Response', 'player/PasswordResetActions',
    'player/PlayerParticipationController$Answer', 'player/PlayerParticipationController$ReplacementSearch',
    'player/OrganizerParticipationReader', 'player/OrganizerParticipationReader$Status',
    'player/PairTermsActions', 'player/PairTermsActions$Offer', 'player/PairTermsActions$Cancellation',
    'player/PairTermsActions$BookingTerms', 'player/PairTermsActions$Candidate',
    'player/PairTermsController$Confirmation', 'player/PairTermsController$Replacement',
    'player/PairTermsController$PartnerReplacement', 'player/ParticipantPreferencesAccess',
    'player/ParticipationPlayerAccess', 'player/PlayingSideDtos', 'player/PlayingSideDtos$Participant',
    'player/PlayingSideDtos$Answer', 'player/PlayingSideDtos$State',
    'player/ParticipationLinkActions', 'player/ParticipationLinkActions$Rejected',
    'registration/ReserveActions', 'registration/ReserveActions$Preview', 'registration/ReserveActions$Rejected',
    'registration/PartnerRegistrationLinks',
    'event/PublicEventResponse', 'spa/PublicPageMetadata', 'discovery/PublicDiscoveryException',
    'live/PublicLiveDtos', 'live/PublicLiveSnapshot', 'live/PublicLiveException',
    'live/Television', 'live/TelevisionSnapshot', 'live/TelevisionMapper', 'live/TelevisionMapperImpl',
    'live/PlayoffOpponentSources', 'live/PlayoffOpponentSources$Waiting',
    'testtournament/TestRegistrationFeedback', 'testtournament/TestTournamentStatsResponse',
    'testtournament/RegistrationCancellationController$CancellationResponse',
    'testtournament/TestRegistrationCancellation', 'testtournament/TestRegistrationCancellation$Rejected',
    'admin/PaymentReceiptController$AcceptRequest', 'admin/PaymentReceiptController$RejectRequest',
    'admin/PaymentReceiptActions',
    'registration/CanchaSiteBookingActions', 'registration/CanchaSiteBookingActions$RegistrationChanged',
    'registration/CanchaSiteBooking', 'registration/CanchaSiteBookingException', 'registration/CanchaSiteBookingException$Code',
    'registration/CanchaSiteBooking$View', 'registration/CanchaSiteBooking$Selection', 'registration/CanchaSiteBooking$Confirmation',
    'registration/CanchaSiteBooking$Review', 'registration/CanchaSiteBooking$SavedPrice', 'registration/CanchaSiteBooking$Confirmed',
    'admin/EmailMetricsRead', 'admin/EmailMetricsRead$Snapshot',
    'admin/AdditionalPointsActions$Editor', 'admin/AdditionalPointsActions$Change',
    'admin/FinishedResultsActions$Editor', 'admin/FinishedResultsActions$CorrectionRequest',
    'admin/FinishedResultsController$Saved', 'admin/FinishedResultsController$Problem',
    'admin/ConductHistoryActions$Page', 'admin/ConductHistoryActions$Preview',
    'telegram/CampaignModels', 'telegram/CampaignModels$Texts', 'telegram/CampaignModels$Prepare',
    'telegram/CampaignModels$Confirm', 'telegram/CampaignModels$Action', 'telegram/CampaignModels$Prepared',
    'telegram/CampaignModels$Recipient', 'telegram/CampaignModels$View',
    'telegram/CampaignModels$Translated', 'telegram/CampaignModels$LanguageCount',
    'telegram/TelegramMessageAdministration', 'telegram/TelegramMessagesPageController$TemplateAvailable',
    'telegram/TelegramAudienceModels', 'telegram/TelegramAudienceModels$Group',
    'telegram/TelegramAudienceModels$Availability', 'telegram/TelegramAudienceModels$Candidate',
    'telegram/TelegramAudienceModels$Audience', 'telegram/TelegramAudienceModels$Selection',
    'telegram/TelegramAudienceModels$Preview',
    'conduct/kingofcourt/KingOfCourtCommandController$Initialize',
    'conduct/kingofcourt/KingOfCourtMatchResultRequest',
    'conduct/kingofcourt/KingOfCourtInitializationDTO',
    'conduct/kingofcourt/KingOfCourtRead', 'conduct/kingofcourt/KingOfCourtRead$DebugInfo',
    'conduct/kingofcourt/KingOfCourtStateDTO', 'conduct/kingofcourt/CourtDTO',
    'conduct/kingofcourt/PlayerInfoDTO', 'conduct/kingofcourt/TeamDTO', 'conduct/kingofcourt/CourtResultDTO',
    'conduct/kingofcourt/PlayerStatsDTO', 'conduct/kingofcourt/MatchHistoryDTO',
)}
LEGACY_CLASSES = {LEGACY + path + '.class' for path in (
    'controller/view/ClubViewController', 'controller/api/PublicDiscoveryController',
    'controller/view/LegalController',
    'controller/AsadoPageController',
    'controller/AwardPageController',
    'controller/api/AsadoController', 'controller/api/AsadoAdminController',
    'controller/api/AwardController', 'controller/api/AwardAdminController', 'controller/api/AwardExceptionHandler',
    'dto/AsadoDtos', 'mapper/AsadoMapper', 'mapper/AsadoMapperImpl',
    'controller/api/CookieController',
    'controller/view/MobileAppViewController',
    'controller/view/MarketingRedirectController', 'controller/view/RebyQrController',
    'service/marketing/QrRequestPolicy', 'service/marketing/QrStats', 'service/marketing/QrSummary',
    'controller/api/PublicCalendarController', 'dto/PublicCatalogPage', 'dto/PublicHomeResponse',
    'controller/api/PublicTournamentController', 'controller/api/TournamentCalendarController',
    'service/calendar/CalendarEvent', 'service/calendar/CalendarEventWriter',
    'controller/api/AdminCalendarController', 'controller/api/AdminCalendarExceptionHandler', 'dto/calendar/AdminCalendarMonth',
    'controller/api/PlayerEventsController', 'dto/PlayerEvents',
    'controller/api/ParticipationController', 'dto/ParticipationDtos$Review', 'dto/ParticipationDtos$RequestSummary',
    'controller/ParticipationLinkController',
    'controller/player/PasswordResetController', 'dto/PasswordResetRequest',
    'controller/WaitlistController', 'controller/ReserveActionController', 'dto/ReserveCancelPreviewDto',
    'controller/PartnerRegistrationController',
    'controller/api/OrganizerParticipationController', 'controller/api/PairReplacementNoticeController',
    'controller/api/PairTermsController', 'controller/api/ParticipantPreferencesController',
    'controller/api/PlayingSideController', 'dto/PlayingSideDtos',
    'controller/api/PersonalCalendarController', 'dto/calendar/PersonalCalendarResponse',
    'dto/PublicTournamentDto', 'dto/calendar/PublicCalendarFeed', 'dto/calendar/PublicCalendarFilter',
    'dto/calendar/OrganizerOrganization', 'controller/api/PublicEventController', 'dto/PublicEventResponse',
    'controller/test/TestTournamentPlayersController', 'controller/test/TestTournamentRosterController',
    'controller/test/TestManualRegistrationController', 'controller/test/TestTournamentStatsResponse',
    'controller/test/RegistrationCancellationController',
    'exception/PublicDiscoveryException', 'controller/api/PublicLiveController',
    'security/PublicLiveChannelInterceptor', 'dto/live/PublicLiveSnapshot', 'dto/live/PublicLiveDtos',
    'controller/api/TelevisionController', 'controller/view/americano/TelevisionViewController',
    'dto/live/TelevisionSnapshot', 'dto/americano/PlayoffOpponentSources',
    'mapper/TelevisionMapper', 'mapper/TelevisionMapperImpl',
    'exception/PublicLiveException', 'dto/KingOfCourtInitializationDTO', 'dto/MatchResultRequest',
    'controller/api/PaymentReceiptController', 'receipts/ReceiptModels',
    'controller/api/CanchaSiteBookingController', 'controller/api/CanchaSiteBookingExceptionHandler',
    'dto/CanchaSiteBooking', 'exception/CanchaSiteBookingException',
    'controller/admin/AdditionalPointsController', 'controller/admin/FinishedResultsController',
    'controller/admin/FinishedResultsPageController', 'controller/admin/TournamentConductHistoryController',
    'controller/admin/TournamentAuditExportController',
    'results/ResultExportController', 'results/ResultReport$Preview',
    'controller/api/KingOfCourtApiController',
    'dto/KingOfCourtStateDTO', 'dto/CourtDTO', 'dto/PlayerInfoDTO', 'dto/TeamDTO', 'dto/CourtResultDTO',
    'dto/PlayerStatsDTO', 'dto/MatchHistoryDTO',
    'controller/AdminMetricsController',
    'controller/test/DataExportController',
    'controller/admin/TelegramMessagesPageController', 'controller/api/TelegramCampaignController',
    'controller/api/TelegramMessagePreviewController', 'telegram/CampaignModels', 'telegram/TelegramAudienceModels',
)}

def check(jar):
    with zipfile.ZipFile(jar) as boot:
        libraries = boot.namelist()
        web = [name for name in libraries if name.startswith('BOOT-INF/lib/padel-web-') and name.endswith('.jar')]
        if len(web) != 1:
            raise ValueError('Требуется ровно одна библиотека padel-web')
        bootstrap = 'BOOT-INF/classes/'
        moved = TEMPLATES | ROUTES | MODELS | LEGACY_CLASSES
        legacy_types = {path.removesuffix('.class') for path in moved if path.endswith('.class')}
        bootstrap_entries = [path.removeprefix(bootstrap) for path in libraries if path.startswith(bootstrap)]
        broker_config = LEGACY + 'config/WebSocketConfig.class'
        if bootstrap_entries.count(broker_config) != 1:
            raise ValueError('Конфигурация общего STOMP-брокера должна находиться в bootstrap')
        if any(path in moved or path.split('$', 1)[0] in legacy_types for path in bootstrap_entries):
            raise ValueError('В bootstrap осталась копия контроллера, модели или шаблона')
        with zipfile.ZipFile(io.BytesIO(boot.read(web[0]))) as module:
            files = module.namelist()
            if broker_config in files:
                raise ValueError('В padel-web находится копия конфигурации общего STOMP-брокера')
            if any(files.count(path) != 1 for path in TEMPLATES | ROUTES | MODELS):
                raise ValueError('В padel-web требуется по одному экземпляру контроллеров, моделей и шаблонов')
            if any(module.read(path)[6:8] != b'\x00\x3d' for path in ROUTES | MODELS):
                raise ValueError('Контроллеры и модели должны быть скомпилированы для Java 17')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--jar', type=Path,
                        default=Path('padel-bootstrap/target/padel-core-service-0.0.1-SNAPSHOT.jar'))
    check(parser.parse_args().jar)
    print('web-artifact: один модуль, контроллеры и модели Java 17, шаблоны клубов и TV')
