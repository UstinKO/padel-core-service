"""Проверяет владельцев веб-маршрутов и их моделей в готовом Boot JAR."""

import argparse
import io
from pathlib import Path
import zipfile


PACKAGE = 'com/padle/core/web/'
LEGACY = 'com/padle/core/padelcoreservice/'
RESOURCES = {
    'templates/clubs/list.html',
    'templates/clubs/view.html',
    'templates/community/asado.html',
    'templates/community/awards.html',
    'templates/community/awards-admin.html',
    'templates/legal/terminos.html',
    'templates/legal/privacidad.html',
    'templates/legal/cookies.html',
    'templates/tournaments/team-playoff/tv.html',
    'static/css/americano.css',
    'static/css/king-of-court.css',
    'static/css/playoff-bracket.css',
    'static/css/playoff-opponents.css',
    'static/css/round-robin.css',
    'static/css/team-playoff-player-search.css',
    'static/css/team-playoff-scheduling.css',
    'static/js/king-of-court-viewer.js',
    'static/js/king-of-court.js',
    'static/js/playoff-bracket.js',
    'static/js/playoff-opponents.js',
    'static/js/round-robin.js',
    'static/js/team-playoff-courts.js',
    'static/js/team-playoff-early.js',
    'static/js/team-playoff-exchange.js',
    'static/js/team-playoff-player-search.js',
    'static/js/team-playoff-realtime.js',
    'static/js/team-playoff-scheduling-messages.js',
    'static/js/team-playoff-scheduling.js',
    'templates/fragments/king-of-court-modals.html',
    'templates/fragments/playoff-opponents.html',
    'templates/fragments/round-robin-start.html',
    'templates/fragments/round-robin.html',
    'templates/fragments/team-playoff-conduct-link.html',
    'templates/fragments/team-playoff-participant.html',
    'i18n/playoff-exchange.properties',
    'i18n/playoff-exchange_en.properties',
    'i18n/playoff-exchange_es.properties',
    'i18n/playoff-exchange_ru.properties',
    'i18n/team-playoff-scheduling.properties',
    'i18n/team-playoff-scheduling_en.properties',
    'i18n/team-playoff-scheduling_es.properties',
    'i18n/team-playoff-scheduling_ru.properties',
    'static/css/individual-ranking.css',
    'static/js/individual-ranking.js',
    'templates/fragments/individual-ranking.html',
    'templates/king-of-court-view.html',
    'templates/tournaments/americano/ranking.html',
    'templates/tournaments/americano/view.html',
    'templates/tournaments/team-americano/view.html',
    'templates/tournaments/team-playoff/view.html',
    'static/css/admin-action-help.css',
    'static/css/admin-event-calendar.css',
    'static/css/admin-forms.css',
    'static/css/admin-publication-link.css',
    'static/css/admin-session.css',
    'static/css/admin-tournament-list.css',
    'static/css/admin_details_style_fix.css',
    'static/css/cancha-booking-settings.css',
    'static/css/club-accounts.css',
    'static/css/finished-results.css',
    'static/css/organizer-contact.css',
    'static/css/payment-attendance.css',
    'static/css/payment-management.css',
    'static/css/payment-receipts.css',
    'static/css/qr-report.css',
    'static/css/registration-sources.css',
    'static/css/results-export.css',
    'static/css/solo-roster.css',
    'static/css/telegram-booking-statistics.css',
    'static/css/telegram-connections.css',
    'static/css/telegram-messages.css',
    'static/css/tournament-social-draft.css',
    'static/js/admin-americano.js',
    'static/js/admin-calendar-return.js',
    'static/js/admin-event-calendar-dates.mjs',
    'static/js/admin-event-calendar.js',
    'static/js/admin-menu.js',
    'static/js/admin-publication-link.js',
    'static/js/admin-session.js',
    'static/js/admin-tournament-list.js',
    'static/js/cancha-booking-settings.js',
    'static/js/finished-results.js',
    'static/js/organizer-contact.js',
    'static/js/payment-attendance.js',
    'static/js/payment-management.js',
    'static/js/payment-receipts.js',
    'static/js/qr-report.js',
    'static/js/registration-sources.js',
    'static/js/results-export.js',
    'static/js/solo-roster.js',
    'static/js/telegram-booking-statistics.js',
    'static/js/telegram-connections.js',
    'static/js/telegram-messages.js',
    'static/js/tournament-social-draft.js',
    'templates/fragments/admin-footer.html',
    'templates/fragments/admin-header.html',
    'templates/fragments/cancha-booking-settings.html',
    'templates/fragments/conduct-history.html',
    'templates/fragments/payment-receipts.html',
    'templates/fragments/results-export.html',
    'templates/fragments/solo-roster.html',
    'templates/fragments/telegram-booking-statistics.html',
    'templates/fragments/telegram-connections.html',
    'templates/fragments/tournament-publication-link.html',
    'templates/fragments/tournament-social-draft.html',
    'templates/admin/telegram-messages.html',
    'static/css/admin.css',
    'static/js/admin.js',
    'templates/admin/americano/historical-participant.html',
    'templates/admin/americano/preview-double-rounds.html',
    'templates/admin/americano/preview-rounds.html',
    'templates/admin/americano/tournament-double.html',
    'templates/admin/americano/tournament-playoff.html',
    'templates/admin/americano/tournament.html',
    'templates/admin/club-accounts/details.html',
    'templates/admin/club-accounts/list.html',
    'templates/admin/clubs/details.html',
    'templates/admin/clubs/form.html',
    'templates/admin/clubs/list.html',
    'templates/admin/panel.html',
    'templates/admin/players/details.html',
    'templates/admin/players/list.html',
    'templates/admin/qr-report.html',
    'templates/admin/rating-feedback.html',
    'templates/admin/registration-sources.html',
    'templates/admin/telegram-pipeline.html',
    'templates/admin/tournaments/conduct-history.html',
    'templates/admin/tournaments/details.html',
    'templates/admin/tournaments/finished-results.html',
    'templates/admin/tournaments/form.html',
    'templates/admin/tournaments/king-of-court.html',
    'templates/admin/tournaments/list.html',
    'templates/admin/tournaments/matches.html',
    'templates/admin/tournaments/payments.html',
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
    'admin/AdminClubAccountController',
    'admin/AdminClubController',
    'admin/AdminController',
    'admin/AdminKingOfCourtController',
    'admin/AdminMatchController',
    'admin/AdminOrganizationController',
    'admin/AdminOrganizationExceptionHandler',
    'admin/AdminPlayerAuditController',
    'admin/AdminPlayerController',
    'admin/AdminQrReportController',
    'admin/AdminTelegramPipelineController',
    'admin/AdminTournamentCopyController',
    'admin/CanchaBookingSettingsController',
    'admin/GuestProfileClaimController',
    'admin/MarketingReportController',
    'admin/OrganizerContactController',
    'admin/OrganizerContactFormAdvice',
    'admin/PaymentManagementController',
    'admin/PlayoffOpponentController',
    'admin/RatingHistoryExportController',
    'admin/RegistrationSourceController',
    'admin/TournamentSocialDraftController',
    'admin/TournamentSocialPackageController',
    'admin/RatingFeedbackPage', 'admin/TelegramInvitationsController', 'admin/AdminTelegramController',
    'admin/PaymentReceiptController',
    'admin/AdditionalPointsController', 'admin/FinishedResultsController',
    'admin/FinishedResultsPageController', 'admin/TournamentConductHistoryController',
    'admin/TournamentAuditExportController',
    'admin/ResultExportController',
    'admin/DataExportController',
    'admin/AdminMetricsController',
    'telegram/TelegramCampaignController', 'telegram/TelegramMessagePreviewController',
    'telegram/TelegramMessagesPageController',
    'conduct/americano/AmericanoApiController',
    'conduct/americano/AmericanoViewController',
    'conduct/americano/RoundRobinActionsController',
    'conduct/americano/TeamAmericanoViewController',
    'conduct/kingofcourt/KingOfCourtViewController',
    'conduct/playoff/TeamPlayoffCourtController',
    'conduct/playoff/TeamPlayoffPairController',
    'conduct/playoff/TeamPlayoffViewController',
    'conduct/kingofcourt/KingOfCourtCommandController',
    'conduct/kingofcourt/KingOfCourtApiController',
)}
MODELS = {PACKAGE + path + '.class' for path in (
    'discovery/PublicCatalogPage', 'discovery/PublicHomeResponse', 'discovery/PublicTournamentDto',
    'marketing/QrRequestPolicy',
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
MODELS.update(LEGACY + path + '.class' for path in (
    'dto/americano/AmericanoConfigDto',
    'dto/americano/AmericanoDropoutDto',
    'dto/americano/AmericanoMatchDto',
    'dto/americano/AmericanoMatchResultDto',
    'dto/americano/AmericanoMatchSuggestionDto',
    'dto/americano/AmericanoPlayerDto',
    'dto/americano/AmericanoPlayerRankingDto',
    'dto/americano/AmericanoRankingDto',
    'dto/americano/AmericanoRoundDto',
    'dto/americano/RankingCriteria',
    'dto/americano/RoundRobinAdditionalMatchRequest',
    'dto/americano/TeamAmericanoConfigDto',
    'dto/americano/TeamPlayoffAddTeamRequest',
    'dto/americano/TeamPlayoffTeamRequest',
    'security/PlayerPrincipal',
    'util/SecurityUtils',
))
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
    'controller/admin/AdminClubAccountController',
    'controller/admin/AdminClubController',
    'controller/admin/AdminController',
    'controller/api/americano/AmericanoApiController',
    'controller/view/KingOfCourtViewController',
    'controller/view/americano/AmericanoViewController',
    'controller/view/americano/RoundRobinActionsController',
    'controller/view/americano/TeamAmericanoViewController',
    'controller/view/americano/TeamPlayoffCourtController',
    'controller/view/americano/TeamPlayoffPairController',
    'controller/view/americano/TeamPlayoffViewController',
    'controller/admin/AdminKingOfCourtController',
    'controller/admin/AdminMatchController',
    'controller/api/AdminOrganizationController',
    'controller/api/AdminOrganizationExceptionHandler',
    'controller/AdminPlayerAuditController',
    'controller/admin/AdminPlayerController',
    'controller/admin/AdminQrReportController',
    'controller/admin/AdminTelegramPipelineController',
    'controller/admin/AdminTournamentCopyController',
    'controller/api/CanchaBookingSettingsController',
    'controller/api/GuestProfileClaimController',
    'marketing/MarketingReportController',
    'controller/api/OrganizerContactController',
    'controller/admin/OrganizerContactFormAdvice',
    'controller/view/PaymentManagementController',
    'controller/api/PlayoffOpponentController',
    'controller/admin/RatingHistoryExportController',
    'marketing/RegistrationSourceController',
    'controller/admin/TournamentSocialDraftController',
    'controller/admin/TournamentSocialPackageController',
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

RESOURCES.update({
    'static/css/auth-entry.css',
    'static/css/dashboard-event-actions.css',
    'static/css/dashboard.css',
    'static/css/guest-profile-claim.css',
    'static/css/home-intro.css',
    'static/css/profile.css',
    'static/css/tournament-details.css',
    'static/js/dashboard-event-actions.js',
    'static/js/dashboard.js',
    'static/js/guest-profile-claim.js',
    'static/js/profile.js',
    'static/js/tournament-details.js',
    'static/js/web-signup.js',
    'templates/error/403.html',
    'templates/error/rate-limit.html',
    'templates/error/tournament-not-found.html',
    'templates/fragments/auth-entry.html',
    'templates/fragments/cancha-site-booking.html',
    'templates/fragments/guest-profile-claim.html',
    'templates/fragments/nivel-options.html',
    'templates/fragments/playing-side.html',
    'templates/index.html',
    'templates/login.html',
    'templates/players/dashboard.html',
    'templates/players/perfil.html',
    'templates/registro.html',
    'templates/torneos.html',
    'templates/tournament-details.html',
})
ROUTES.update(LEGACY + path + '.class' for path in (
    'controller/AuthController',
    'controller/ClubController',
    'controller/DoubleTournamentRegistrationController',
    'controller/OwnerController',
    'controller/PlayerPadelController',
    'controller/TournamentController',
    'controller/api/AccountController',
    'controller/api/PlayerContactController',
    'controller/api/PublicAccountConfigController',
    'controller/api/SpaSessionController',
    'controller/player/PerfilController',
    'controller/player/PlayerDashboardController',
    'controller/view/ConfirmacionEmailController',
    'controller/view/HomeController',
    'controller/view/TorneosController',
    'controller/view/TournamentViewController',
))
MODELS.update(LEGACY + path + '.class' for path in (
    'config/RecaptchaProperties',
    'dto/AccountDtos',
    'dto/AuthRequest',
    'dto/AuthResponse',
    'dto/PasswordResetConfirm',
    'dto/PlayerPage',
    'dto/RefreshTokenRequest',
    'dto/RegistroRequestDto',
    'mapper/AccountMapper',
    'mapper/OwnerMapper',
    'mapper/PlayerMapper',
    'mapper/PlayerPrincipalMapper',
    'mapper/SpaSessionMapper',
    'security/PlayerPrincipal',
    'security/PlayerSessionAuthentication',
    'security/oauth2/OAuth2PlayerPrincipal',
))

RESOURCES.update({
    'templates/test/tournaments.html', 'templates/telegram-connect.html', 'templates/telegram-join.html',
    'templates/ranking.html', 'templates/fragments/elo-feedback.html', 'templates/fragments/elo-preview.html',
    'templates/fragments/elo-unrated-mixed.html',
    'static/css/ranking.css', 'static/css/elo-preview.css', 'static/css/telegram-connect.css',
    'static/js/telegram-connect.js', 'static/js/telegram-join.js', 'static/js/elo-feedback.js',
    'static/js/elo-preview.js', 'static/js/elo-preview-evolution.js', 'static/js/ranking.js',
})
ROUTES.update(PACKAGE + path + '.class' for path in (
    'telegram/TelegramPipelineStatusController', 'telegram/TelegramConnectController', 'telegram/TelegramJoinController',
    'telegram/TelegramOnboardingController', 'telegram/PlayerTelegramController', 'testtournament/TestTournamentController',
    'testtournament/TelegramTestController', 'preview/PlayoffPilotController', 'preview/PreviewController',
    'preview/PreviewEloHistoryController', 'rating/EloPilotFeedbackController', 'rating/RankingController',
    'rating/PreviewEloRanking', 'rating/PilotEloRanking'))
MODELS.update(LEGACY + path + '.class' for path in (
    'service/CanchaBookingSettingsService',
    'mapper/CanchaBookingMapper', 'mapper/CanchaBookingMapperImpl', 'service/americano/ConductCommandErrors',
    'service/americano/PlayoffBracketProjection', 'service/americano/PlayoffPairExchange',
    'security/AccountResponses', 'service/TournamentSocialDraftService', 'service/TournamentSocialPackageService'))
ROUTES.update(LEGACY + 'controller/' + path + '.class' for path in (
    'GlobalExceptionHandler', 'api/AccountExceptionHandler', 'api/CanchaSettingsExceptionHandler',
    'api/KingOfCourtReadExceptionHandler', 'api/PublicDiscoveryExceptionHandler',
    'api/PublicLiveExceptionHandler', 'api/SpaApiExceptionHandler'))
MODELS.add(PACKAGE + 'registration/CanchaSiteBookingWebAdapter.class')
MODELS.add(PACKAGE + 'telegram/PersonalTelegramWebAdapter.class')
MODELS.update(LEGACY + 'results/ResultStandingsMapper' + suffix + '.class' for suffix in ('', 'Impl'))
LEGACY_CLASSES.add(LEGACY + 'telegram/TelegramCampaignTranslator.class')
ROUTES.add(LEGACY + 'marketing/MarketingController.class')


BOOT_METADATA = {'META-INF/spring-devtools.properties', 'META-INF/spring.factories'}
BOOTSTRAP_RESOURCES = {'application.yml', 'application-prod.yml', 'application-preview.yml',
                       'application-cloud.yml', 'application-dev.yml.example', 'logback-spring.xml',
                       'logback-preview.xml'} | BOOT_METADATA
RESOURCES.update('i18n/' + basename + language + '.properties'
                 for basename in ('messages', 'guest-claim', 'social-draft') for language in ('', '_es', '_ru', '_en'))


def generated_frontend(name):
    return name.startswith('static/web/') or name == 'static/js/television-tv.js'


def resource_owner(name):
    if name in BOOTSTRAP_RESOURCES or name.startswith('static/app/') or generated_frontend(name):
        return 'padel-bootstrap'
    if name.startswith('templates/email/'):
        return 'padel-integrations'
    if name.startswith(('static/', 'templates/', 'i18n/')):
        return 'padel-web'
    return None


def check_ui_resources(boot, root):
    sources = {}
    for module in ('padel-bootstrap', 'padel-web', 'padel-integrations'):
        directory = root / module / 'src/main/resources'
        for file in directory.rglob('*'):
            if not file.is_file():
                continue
            path = file.relative_to(directory).as_posix()
            owner = resource_owner(path)
            if owner:
                if module != owner:
                    raise ValueError(f'{path} находится в {module}, ожидается {owner}')
                sources[path] = file
    if not sources:
        raise ValueError('Не найдены исходные веб-ресурсы')

    found = set()

    def inspect(archive, module):
        for entry in archive.infolist():
            if entry.is_dir():
                continue
            path = entry.filename
            if module == 'padel-bootstrap':
                # Spring Boot оставляет регистрационные файлы META-INF в корне исполняемого JAR.
                if path.startswith('BOOT-INF/classes/'):
                    path = path.removeprefix('BOOT-INF/classes/')
                    if path in BOOT_METADATA:
                        raise ValueError('Некорректное размещение метаданных запуска: ' + path)
                elif path not in BOOT_METADATA:
                    if resource_owner(path):
                        raise ValueError('Ресурс вне classpath приложения: ' + path)
                    continue
            owner = resource_owner(path)
            if not owner:
                continue
            if owner != module or path in found:
                raise ValueError(f'Некорректный владелец или повтор ресурса {path} в {module}')
            found.add(path)
            if path in sources:
                if archive.read(entry) != sources[path].read_bytes():
                    raise ValueError('Ресурс отличается от исходника: ' + path)
            elif not generated_frontend(path):
                raise ValueError('В JAR остался ресурс без исходника: ' + path)

    inspect(boot, 'padel-bootstrap')
    for name in boot.namelist():
        if name.startswith('BOOT-INF/lib/padel-') and name.endswith('.jar'):
            module = name.removeprefix('BOOT-INF/lib/').split('-', 2)
            owner = '-'.join(module[:2])
            with zipfile.ZipFile(io.BytesIO(boot.read(name))) as library:
                inspect(library, owner)
    missing = sources.keys() - found
    if missing:
        raise ValueError('В JAR отсутствуют исходные ресурсы: ' + ', '.join(sorted(missing)))


def check(jar):
    with zipfile.ZipFile(jar) as boot:
        check_ui_resources(boot, Path(__file__).resolve().parents[2])
        libraries = boot.namelist()
        web = [name for name in libraries if name.startswith('BOOT-INF/lib/padel-web-') and name.endswith('.jar')]
        if len(web) != 1:
            raise ValueError('Требуется ровно одна библиотека padel-web')
        bootstrap = 'BOOT-INF/classes/'
        moved = RESOURCES | ROUTES | MODELS | LEGACY_CLASSES
        legacy_types = {path.removesuffix('.class') for path in moved if path.endswith('.class')}
        bootstrap_entries = [path.removeprefix(bootstrap) for path in libraries if path.startswith(bootstrap)]
        broker_config = LEGACY + 'config/WebSocketConfig.class'
        if any(libraries.count(entry if entry in BOOT_METADATA else bootstrap + entry) != 1
               for entry in BOOTSTRAP_RESOURCES):
            raise ValueError('Требуется по одной копии ресурсов запуска в bootstrap')
        if bootstrap_entries.count(broker_config) != 1:
            raise ValueError('Конфигурация общего STOMP-брокера должна находиться в bootstrap')
        if any(path in moved or path.split('$', 1)[0] in legacy_types for path in bootstrap_entries):
            raise ValueError('В bootstrap осталась копия контроллера, модели или шаблона')
        with zipfile.ZipFile(io.BytesIO(boot.read(web[0]))) as module:
            files = module.namelist()
            if broker_config in files:
                raise ValueError('В padel-web находится копия конфигурации общего STOMP-брокера')
            if any(files.count(path) != 1 for path in RESOURCES | ROUTES | MODELS):
                raise ValueError('В padel-web требуется по одному экземпляру контроллеров, моделей и шаблонов')
            if any(module.read(path)[6:8] != b'\x00\x3d' for path in ROUTES | MODELS):
                raise ValueError('Контроллеры и модели должны быть скомпилированы для Java 17')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--jar', type=Path,
                        default=Path('padel-bootstrap/target/padel-core-service-0.0.1-SNAPSHOT.jar'))
    check(parser.parse_args().jar)
    print('web-artifact: один модуль, контроллеры и модели Java 17, серверные шаблоны и статика')
