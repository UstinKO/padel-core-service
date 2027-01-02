package com.padle.core.padelcoreservice.service;

import com.padle.core.application.notification.EmailDelivery;
import com.padle.core.application.notification.ReminderMail;
import com.padle.core.application.registration.PairReplacementNotices;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.integrations.telegram.TelegramReminderScheduler;
import com.padle.core.padelcoreservice.annotation.MetricTag;
import com.padle.core.padelcoreservice.annotation.Timed;
import com.padle.core.padelcoreservice.annotation.TrackErrors;
import com.padle.core.integrations.email.EmailDeliveryMetrics;
import com.padle.core.application.registration.PairBookingTerms;
import com.padle.core.application.notification.GuestReminder;
import com.padle.core.padelcoreservice.util.TournamentLevelText;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

@Service
public class EmailService implements ReminderMail {

    private static final Logger log = LoggerFactory.getLogger(EmailService.class);
    private final EmailDelivery delivery;
    private final EmailDeliveryMetrics emailMetricsService;
    private final MessageSource messageSource;

    public EmailService(EmailDelivery delivery, EmailDeliveryMetrics emailMetricsService, MessageSource messageSource) {
        this.delivery = delivery;
        this.emailMetricsService = emailMetricsService;
        this.messageSource = messageSource;
    }

    private String baseUrl;

    @Value("${app.base-url}")
    void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl.replaceFirst("/+$", "");
    }

    @Value("${app.email.daily-limit:300}")
    private int dailyEmailLimit;  // ← ДОБАВЛЕНО

    /**
     * Отправка письма для подтверждения email
     */
    @Timed(
            name = "email.send.time",
            description = "Time taken to send email",
            tags = {"service=email", "type=confirmation"}
    )
    @TrackErrors(
            name = "email.send.errors",
            tags = {"service=email", "type=confirmation"}
    )
    @Async
    public void sendConfirmationEmail(
            @MetricTag("recipient") String to,
            @MetricTag("playerName") String nombre,
            String codigo,
            Locale locale) {

        // Регистрируем попытку
        emailMetricsService.recordEmailAttempt("CONFIRMATION");

        // Проверка лимита
        if (emailMetricsService.isDailyLimitReached(dailyEmailLimit)) {
            log.warn("Daily email limit of {} reached, rejecting confirmation email to: {}", dailyEmailLimit, to);
            emailMetricsService.recordEmailRejected("CONFIRMATION", "DAILY_LIMIT");
            return;
        }

        try {
            log.info("📧 Отправка письма подтверждения на: {}", to);

            var context = new HashMap<String, Object>();
            context.put("nombre", nombre);
            context.put("confirmUrl",
                    String.format("%s/players/confirmar-email?codigo=%s", baseUrl, codigo));
            context.put("year", java.time.Year.now().getValue());

            String htmlContent = delivery.render("email/confirmacion", locale, context);

            delivery.sendHtml(to, messageSource.getMessage("email.confirmacion.subject", null, locale), htmlContent);

            emailMetricsService.recordEmailSent("CONFIRMATION");  // ← ДОБАВЛЕНО
            log.info("✅ Письмо подтверждения успешно отправлено на: {}", to);

        } catch (Exception e) {
            emailMetricsService.recordEmailError("CONFIRMATION", errorType(e));  // ← ДОБАВЛЕНО
            log.error("❌ Ошибка отправки письма на {}: {}", to, e.getMessage(), e);
            throw new RuntimeException("Error al enviar email de confirmación", e);
        }
    }

    /**
     * Отправка приглашения новому партнеру (незарегистрированному)
     */
    @Timed(
            name = "email.send.time",
            tags = {"service=email", "type=new_partner_invitation"}
    )
    @TrackErrors(
            name = "email.send.errors",
            tags = {"service=email", "type=new_partner_invitation"}
    )
    @Async
    public void sendNewPartnerInvitationEmail(
            @MetricTag("recipient") String to,
            @MetricTag("partnerName") String partnerName,
            @MetricTag("mainPlayerName") String mainPlayerName,
            String tournamentName,
            String tournamentDate,
            String tournamentTime,
            String clubName,
            String completionUrl,
            int expiryHours,
            Locale locale) {
        tournamentName = TournamentLevelText.eventName(tournamentName, messageSource, locale);

        emailMetricsService.recordEmailAttempt("NEW_PARTNER_INVITATION");

        if (emailMetricsService.isDailyLimitReached(dailyEmailLimit)) {
            log.warn("Daily email limit reached, rejecting new partner invitation to: {}", to);
            emailMetricsService.recordEmailRejected("NEW_PARTNER_INVITATION", "DAILY_LIMIT");
            return;
        }

        try {
            log.info("📧 Enviando invitación a nuevo compañero a: {}", to);

            var context = new HashMap<String, Object>();
            context.put("partnerName", partnerName);
            context.put("mainPlayerName", mainPlayerName);
            context.put("tournamentName", tournamentName);
            context.put("tournamentDate", tournamentDate);
            context.put("tournamentTime", tournamentTime);
            context.put("clubName", clubName);
            context.put("completionUrl", completionUrl);
            context.put("expiryHours", expiryHours);
            context.put("year", java.time.Year.now().getValue());

            String htmlContent = delivery.render("email/new-partner-invitation", locale, context);

            delivery.sendHtml(to, messageSource.getMessage("email.partner_invitation.subject", new Object[]{tournamentName}, locale), htmlContent);

            emailMetricsService.recordEmailSent("NEW_PARTNER_INVITATION");
            log.info("✅ Invitación a nuevo compañero enviada a: {}", to);

        } catch (Exception e) {
            emailMetricsService.recordEmailError("NEW_PARTNER_INVITATION", errorType(e));
            log.error("❌ Error enviando invitación a nuevo compañero a {}: {}", to, e.getMessage(), e);
        }
    }

    /**
     * Отправка приветственного письма
     */
    @Timed(name = "email.send.time", tags = {"service=email", "type=welcome"})
    @TrackErrors(name = "email.send.errors", tags = {"service=email", "type=welcome"})
    @Async
    public void sendWelcomeEmail(@MetricTag("recipient") String to, @MetricTag("playerName") String nombre, Locale locale) {
        emailMetricsService.recordEmailAttempt("WELCOME");

        if (emailMetricsService.isDailyLimitReached(dailyEmailLimit)) {
            log.warn("Daily email limit reached, rejecting welcome email to: {}", to);
            emailMetricsService.recordEmailRejected("WELCOME", "DAILY_LIMIT");
            return;
        }

        try {
            log.info("📧 Отправка приветственного письма на: {}", to);

            var context = new HashMap<String, Object>();
            context.put("nombre", nombre);
            context.put("dashboardUrl", baseUrl + "/players/dashboard");
            context.put("year", java.time.Year.now().getValue());

            String htmlContent = delivery.render("email/bienvenida", locale, context);

            delivery.sendHtml(to, messageSource.getMessage("email.bienvenida.subject", null, locale), htmlContent);

            emailMetricsService.recordEmailSent("WELCOME");
            log.info("✅ Приветственное письмо успешно отправлено на: {}", to);

        } catch (Exception e) {
            emailMetricsService.recordEmailError("WELCOME", errorType(e));
            log.error("❌ Ошибка отправки приветствия на {}: {}", to, e.getMessage(), e);
        }
    }

    /**
     * Уведомление об автоматическом переводе из листа ожидания в основной состав
     */
    @Timed(name = "email.send.time", tags = {"service=email", "type=waitlist_auto_confirm"})
    @TrackErrors(name = "email.send.errors", tags = {"service=email", "type=waitlist_auto_confirm"})
    @Async
    public void sendWaitlistAutoConfirmEmail(
            @MetricTag("recipient") String to,
            @MetricTag("playerName") String playerName,
            String tournamentName,
            String tournamentDate,
            String tournamentTime,
            String clubName,
            String tournamentUrl,
            Locale locale) {
        tournamentName = TournamentLevelText.eventName(tournamentName, messageSource, locale);

        emailMetricsService.recordEmailAttempt("WAITLIST_AUTO_CONFIRM");

        if (emailMetricsService.isDailyLimitReached(dailyEmailLimit)) {
            log.warn("Daily email limit reached, rejecting waitlist auto-confirm to: {}", to);
            emailMetricsService.recordEmailRejected("WAITLIST_AUTO_CONFIRM", "DAILY_LIMIT");
            return;
        }

        try {
            log.info("📧 Отправка уведомления об авто-подтверждении из листа ожидания на: {}", to);

            var context = new HashMap<String, Object>();
            context.put("playerName", playerName);
            context.put("tournamentName", tournamentName);
            context.put("tournamentDate", tournamentDate);
            context.put("tournamentTime", tournamentTime);
            context.put("clubName", clubName);
            context.put("tournamentUrl", tournamentUrl);
            context.put("year", java.time.Year.now().getValue());

            String htmlContent = delivery.render("email/waitlist-auto-confirm", locale, context);

            delivery.sendHtml(to, messageSource.getMessage("email.vacancy.subject", new Object[]{tournamentName}, locale), htmlContent);

            emailMetricsService.recordEmailSent("WAITLIST_AUTO_CONFIRM");
            log.info("✅ Уведомление об авто-подтверждении отправлено на: {}", to);

        } catch (Exception e) {
            emailMetricsService.recordEmailError("WAITLIST_AUTO_CONFIRM", errorType(e));
            log.error("❌ Ошибка отправки уведомления об авто-подтверждении на {}: {}", to, e.getMessage(), e);
        }
    }

    @Async
    public void sendParticipationRequestEmail(String to, String participant, String tournamentName,
                                              java.util.UUID requestId, boolean delegated, Locale locale) {
        tournamentName = TournamentLevelText.eventName(tournamentName, messageSource, locale);
        try {
            var context = new HashMap<String, Object>();
            context.put("participant", participant);
            context.put("tournamentName", tournamentName);
            context.put("delegated", delegated);
            context.put("responseUrl", baseUrl + "/participacion/" + requestId);
            String html = delivery.render("email/participation-request", locale, context);
            delivery.sendHtml(to, messageSource.getMessage("participation.email.subject",
                    new Object[]{tournamentName}, locale), html);
        } catch (Exception e) {
            log.warn("Не удалось отправить запрос участия: type={}", errorType(e));
        }
    }

    /**
     * Отправка письма о том, что мест больше нет
     */
    @Timed(name = "email.send.time", tags = {"service=email", "type=no_spots_left"})
    @TrackErrors(name = "email.send.errors", tags = {"service=email", "type=no_spots_left"})
    @Async
    public void sendNoSpotsLeftEmail(
            @MetricTag("recipient") String to,
            @MetricTag("playerName") String playerName,
            String tournamentName,
            Long tournamentId,
            Locale locale) {
        tournamentName = TournamentLevelText.eventName(tournamentName, messageSource, locale);

        emailMetricsService.recordEmailAttempt("NO_SPOTS_LEFT");

        if (emailMetricsService.isDailyLimitReached(dailyEmailLimit)) {
            log.warn("Daily email limit reached, rejecting no spots left email to: {}", to);
            emailMetricsService.recordEmailRejected("NO_SPOTS_LEFT", "DAILY_LIMIT");
            return;
        }

        try {
            log.info("📧 Отправка письма о занятых местах на: {}", to);

            var context = new HashMap<String, Object>();
            context.put("playerName", playerName);
            context.put("tournamentName", tournamentName);
            context.put("waitlistUrl", baseUrl + "/torneo/" + tournamentId);
            context.put("year", java.time.Year.now().getValue());

            String htmlContent = delivery.render("email/no-spots-left", locale, context);

            delivery.sendHtml(to, messageSource.getMessage("email.no_spots.subject", new Object[]{tournamentName}, locale), htmlContent);

            emailMetricsService.recordEmailSent("NO_SPOTS_LEFT");
            log.info("✅ Письмо о занятых местах отправлено на: {}", to);

        } catch (Exception e) {
            emailMetricsService.recordEmailError("NO_SPOTS_LEFT", errorType(e));
            log.error("❌ Ошибка отправки письма на {}: {}", to, e.getMessage(), e);
        }
    }

    /**
     * Отправка подтверждения регистрации
     */
    @Timed(name = "email.send.time", tags = {"service=email", "type=registration_confirmation"})
    @TrackErrors(name = "email.send.errors", tags = {"service=email", "type=registration_confirmation"})
    @Async
    public void sendRegistrationConfirmationEmail(
            @MetricTag("recipient") String to,
            @MetricTag("playerName") String playerName,
            String tournamentName,
            String tournamentDate,
            String tournamentTime,
            String clubName,
            String cancellationDeadline,
            Locale locale) {
        tournamentName = TournamentLevelText.eventName(tournamentName, messageSource, locale);

        emailMetricsService.recordEmailAttempt("REGISTRATION_CONFIRMATION");

        if (emailMetricsService.isDailyLimitReached(dailyEmailLimit)) {
            log.warn("Daily email limit reached, rejecting registration confirmation to: {}", to);
            emailMetricsService.recordEmailRejected("REGISTRATION_CONFIRMATION", "DAILY_LIMIT");
            return;
        }

        try {
            log.info("📧 Отправка подтверждения регистрации на: {}", to);

            var context = new HashMap<String, Object>();
            context.put("playerName", playerName);
            context.put("tournamentName", tournamentName);
            context.put("tournamentDate", tournamentDate);
            context.put("tournamentTime", tournamentTime);
            context.put("clubName", clubName);
            context.put("cancellationDeadline", cancellationDeadline);
            context.put("year", java.time.Year.now().getValue());

            String htmlContent = delivery.render("email/tournament-confirmation", locale, context);

            delivery.sendHtml(to, messageSource.getMessage("email.tournament_confirm.subject", new Object[]{tournamentName}, locale), htmlContent);

            emailMetricsService.recordEmailSent("REGISTRATION_CONFIRMATION");
            log.info("✅ Подтверждение регистрации отправлено на: {}", to);

        } catch (Exception e) {
            emailMetricsService.recordEmailError("REGISTRATION_CONFIRMATION", errorType(e));
            log.error("❌ Ошибка отправки подтверждения на {}: {}", to, e.getMessage(), e);
        }
    }

    /**
     * Отправка письма для сброса пароля
     */
    @Timed(name = "email.send.time", tags = {"service=email", "type=password_reset"})
    @TrackErrors(name = "email.send.errors", tags = {"service=email", "type=password_reset"})
    @Async
    public void sendPasswordResetEmail(
            @MetricTag("recipient") String to,
            @MetricTag("playerName") String nombre,
            String resetUrl,
            Locale locale) {

        emailMetricsService.recordEmailAttempt("PASSWORD_RESET");

        if (emailMetricsService.isDailyLimitReached(dailyEmailLimit)) {
            log.warn("Daily email limit reached, rejecting password reset email to: {}", to);
            emailMetricsService.recordEmailRejected("PASSWORD_RESET", "DAILY_LIMIT");
            return;
        }

        try {
            log.info("📧 Enviando email de recuperación de contraseña a: {}", to);

            var context = new HashMap<String, Object>();
            context.put("nombre", nombre);
            context.put("resetUrl", resetUrl);
            context.put("year", java.time.Year.now().getValue());

            String htmlContent = delivery.render("email/recuperar-password", locale, context);

            delivery.sendHtml(to, messageSource.getMessage("email.password_reset.subject", null, locale), htmlContent);

            emailMetricsService.recordEmailSent("PASSWORD_RESET");
            log.info("✅ Email de recuperación enviado a: {}", to);

        } catch (Exception e) {
            emailMetricsService.recordEmailError("PASSWORD_RESET", errorType(e));
            log.error("❌ Error enviando email de recuperación a {}: {}", to, e.getMessage());
        }
    }

    /**
     * Отправка уведомления о добавлении в лист ожидания
     */
    @Timed(name = "email.send.time", tags = {"service=email", "type=waitlist_notification"})
    @TrackErrors(name = "email.send.errors", tags = {"service=email", "type=waitlist_notification"})
    @Async
    public void sendWaitlistNotificationEmail(
            @MetricTag("recipient") String to,
            @MetricTag("playerName") String playerName,
            String tournamentName,
            String tournamentDate,
            String tournamentTime,
            String clubName,
            int waitlistPosition,
            Locale locale) {
        tournamentName = TournamentLevelText.eventName(tournamentName, messageSource, locale);

        emailMetricsService.recordEmailAttempt("WAITLIST_NOTIFICATION");

        if (emailMetricsService.isDailyLimitReached(dailyEmailLimit)) {
            log.warn("Daily email limit reached, rejecting waitlist notification to: {}", to);
            emailMetricsService.recordEmailRejected("WAITLIST_NOTIFICATION", "DAILY_LIMIT");
            return;
        }

        try {
            log.info("📧 Отправка уведомления о добавлении в лист ожидания на: {}", to);

            var context = new HashMap<String, Object>();
            context.put("playerName", playerName);
            context.put("tournamentName", tournamentName);
            context.put("tournamentDate", tournamentDate);
            context.put("tournamentTime", tournamentTime);
            context.put("clubName", clubName);
            context.put("waitlistPosition", waitlistPosition);
            context.put("year", java.time.Year.now().getValue());

            String htmlContent = delivery.render("email/waitlist-notification", locale, context);

            delivery.sendHtml(to, messageSource.getMessage("email.waitlist.subject", new Object[]{tournamentName}, locale), htmlContent);

            emailMetricsService.recordEmailSent("WAITLIST_NOTIFICATION");
            log.info("✅ Уведомление о листе ожидания отправлено на: {}", to);

        } catch (Exception e) {
            emailMetricsService.recordEmailError("WAITLIST_NOTIFICATION", errorType(e));
            log.error("❌ Ошибка отправки уведомления на {}: {}", to, e.getMessage(), e);
        }
    }

    /**
     * Отправка подтверждения регистрации на турнир
     */
    @Timed(name = "email.send.time", tags = {"service=email", "type=tournament_confirmation"})
    @TrackErrors(name = "email.send.errors", tags = {"service=email", "type=tournament_confirmation"})
    @Async
    public void sendTournamentConfirmationEmail(
            @MetricTag("recipient") String to,
            @MetricTag("playerName") String playerName,
            String tournamentName,
            String tournamentDate,
            String tournamentTime,
            String clubName,
            String cancellationDeadline,
            TournamentType tournamentType,
            Locale locale) {
        tournamentName = TournamentLevelText.eventName(tournamentName, messageSource, locale);

        emailMetricsService.recordEmailAttempt("TOURNAMENT_CONFIRMATION");

        if (emailMetricsService.isDailyLimitReached(dailyEmailLimit)) {
            log.warn("Daily email limit reached, rejecting tournament confirmation to: {}", to);
            emailMetricsService.recordEmailRejected("TOURNAMENT_CONFIRMATION", "DAILY_LIMIT");
            return;
        }

        try {
            log.info("📧 Enviando confirmación de inscripción a torneo a: {}", to);

            var context = new HashMap<String, Object>();
            context.put("playerName", playerName);
            context.put("tournamentName", tournamentName);
            context.put("tournamentDate", tournamentDate);
            context.put("tournamentTime", tournamentTime);
            context.put("clubName", clubName);
            context.put("cancellationDeadline", cancellationDeadline);
            context.put("teamAmericano", tournamentType == TournamentType.AMERICANO_TEAMS);
            context.put("year", java.time.Year.now().getValue());

            String htmlContent = delivery.render("email/tournament-confirmation", locale, context);

            delivery.sendHtml(to, messageSource.getMessage("email.tournament_confirm.subject", new Object[]{tournamentName}, locale), htmlContent);

            emailMetricsService.recordEmailSent("TOURNAMENT_CONFIRMATION");
            log.info("✅ Confirmación de torneo enviada a: {}", to);

        } catch (Exception e) {
            emailMetricsService.recordEmailError("TOURNAMENT_CONFIRMATION", errorType(e));
            log.error("❌ Error enviando confirmación de torneo a {}: {}", to, e.getMessage(), e);
        }
    }

    @Async
    public void sendPairTermsEmail(String to, String playerName, String clubName, PairBookingTerms.Offer offer,
                                   boolean waitlist, Locale locale) {
        var context = new HashMap<String, Object>();
        context.put("playerName", playerName);
        context.put("tournamentName", TournamentLevelText.eventName(offer.eventName(), messageSource, locale));
        context.put("tournamentDate", offer.startsAt().format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")));
        context.put("tournamentTime", offer.startsAt().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")));
        context.put("clubName", clubName);
        context.put("pairTerms", offer);
        context.put("pairWaitlist", waitlist);
        context.put("year", java.time.Year.now().getValue());
        sendPairPolicyEmail(to, "PAIR_TERMS", "email.pair_terms.subject", offer.eventName(), "email/pair-terms", locale, context);
    }

    @Async
    public void sendPairCancellationEmail(String to, String playerName, String tournamentName,
                                          String tournamentDate, String tournamentTime, String clubName,
                                          PairBookingTerms.Cancellation quote, Locale locale) {
        tournamentName = TournamentLevelText.eventName(tournamentName, messageSource, locale);
        var context = new HashMap<String, Object>();
        context.put("playerName", playerName);
        context.put("tournamentName", tournamentName);
        context.put("tournamentDate", tournamentDate);
        context.put("tournamentTime", tournamentTime);
        context.put("clubName", clubName);
        context.put("pairCancellation", quote);
        context.put("year", java.time.Year.now().getValue());
        sendPairPolicyEmail(to, "PAIR_CANCELLATION", "email.registration_cancelled.subject", tournamentName,
                "email/registration-cancelled", locale, context);
    }

    @Async
    public void sendRosterUpdate(String to, String name, String event, String partner, boolean main, Locale locale) {
        String key = partner.isBlank() ? "email.roster.single" : "email.roster.pair";
        var context = Map.<String, Object>of("eventName", TournamentLevelText.eventName(event, messageSource, locale),
                "partnerName", name, "notice", messageSource.getMessage(key, new Object[]{partner}, locale)
                        + " " + messageSource.getMessage(main ? "solo.ui.main" : "solo.ui.reserve", null, locale));
        sendPairPolicyEmail(to, "PAIR_ROSTER", "email.roster.subject", event, "email/guest-partner-notice", locale, context);
    }

    @Async
    public void sendPartnerReplacedEmail(String to, PairReplacementNotices.Notice notice, Locale locale) {
        var context = new HashMap<String, Object>();
        context.put("notice", notice);
        context.put("tournamentName", TournamentLevelText.eventName(notice.tournamentName(), messageSource, locale));
        sendPairPolicyEmail(to, "PAIR_PARTNER_REPLACED", "email.partner_replaced.subject", notice.tournamentName(),
                "email/partner-replaced", locale, context);
    }

    @Async
    public void sendGuestPartnerNotice(String to, String partnerName, String eventName,
                                       GuestReminder.Kind kind, Locale locale) {
        eventName = TournamentLevelText.eventName(eventName, messageSource, locale);
        var context = new HashMap<String, Object>();
        context.put("eventName", eventName);
        context.put("partnerName", partnerName);
        context.put("notice", messageSource.getMessage("email.guest_partner." + kind.name(), null, locale));
        sendPairPolicyEmail(to, "GUEST_PARTNER_NOTICE", "email.guest_partner.subject", eventName,
                "email/guest-partner-notice", locale, context);
    }

    private void sendPairPolicyEmail(String to, String type, String subjectKey, String tournamentName,
                                     String template, Locale locale, Map<String, Object> context) {
        Locale effectiveLocale = locale != null ? locale : Locale.getDefault();
        tournamentName = TournamentLevelText.eventName(tournamentName, messageSource, effectiveLocale);
        emailMetricsService.recordEmailAttempt(type);
        if (emailMetricsService.isDailyLimitReached(dailyEmailLimit)) {
            emailMetricsService.recordEmailRejected(type, "DAILY_LIMIT");
            return;
        }
        try {
            delivery.sendHtml(to, messageSource.getMessage(subjectKey, new Object[]{tournamentName}, effectiveLocale),
                    delivery.render(template, effectiveLocale, context));
            emailMetricsService.recordEmailSent(type);
        } catch (Exception e) {
            emailMetricsService.recordEmailError(type, errorType(e));
            log.error("Не удалось отправить письмо об условиях пары", e);
        }
    }

    @Timed(name = "email.send.time", tags = {"service=email", "type=admin_solo_registration"})
    @TrackErrors(name = "email.send.errors", tags = {"service=email", "type=admin_solo_registration"})
    @Async
    public void sendAdminSoloRegistrationNotification(
            String adminEmail,
            String playerName,
            String playerEmail,
            String playerPhone,
            String playerTelegram,
            String tournamentName,
            String tournamentDate,
            String clubName,
            String soloType,
            String adminTournamentUrl) {
        tournamentName = TournamentLevelText.eventName(tournamentName, messageSource, Locale.getDefault());

        emailMetricsService.recordEmailAttempt("ADMIN_SOLO_REGISTRATION");
        if (emailMetricsService.isDailyLimitReached(dailyEmailLimit)) {
            log.warn("Daily email limit reached, skipping admin solo registration notification");
            emailMetricsService.recordEmailRejected("ADMIN_SOLO_REGISTRATION", "DAILY_LIMIT");
            return;
        }
        try {
            var locale = Locale.getDefault();
            var context = new HashMap<String, Object>();
            context.put("playerName", playerName);
            context.put("playerEmail", playerEmail);
            context.put("playerPhone", playerPhone);
            context.put("playerTelegram", playerTelegram);
            context.put("tournamentName", tournamentName);
            context.put("tournamentDate", tournamentDate);
            context.put("clubName", clubName);
            context.put("soloType", soloType);
            context.put("adminTournamentUrl", adminTournamentUrl);
            context.put("year", java.time.Year.now().getValue());

            String html = delivery.render("email/admin-solo-registration", locale, context);
            String subject = "⚠️ Nueva inscripción sin pareja — " + tournamentName;
            delivery.sendHtml(adminEmail, subject, html);

            emailMetricsService.recordEmailSent("ADMIN_SOLO_REGISTRATION");
            log.info("✅ Admin solo registration notification sent for tournament: {}", tournamentName);
        } catch (Exception e) {
            emailMetricsService.recordEmailError("ADMIN_SOLO_REGISTRATION", errorType(e));
            log.error("❌ Error sending admin solo registration notification: {}", e.getMessage(), e);
        }
    }

    @Timed(name = "email.send.time", tags = {"service=email", "type=looking_for_partner_notification"})
    @TrackErrors(name = "email.send.errors", tags = {"service=email", "type=looking_for_partner_notification"})
    @Async
    public void sendLookingForPartnerNotification(
            @MetricTag("recipient") String to,
            @MetricTag("playerName") String playerName,
            String tournamentName,
            String tournamentDate,
            String tournamentUrl,
            Locale locale) {
        tournamentName = TournamentLevelText.eventName(tournamentName, messageSource, locale);

        emailMetricsService.recordEmailAttempt("LOOKING_FOR_PARTNER_NOTIFICATION");
        if (emailMetricsService.isDailyLimitReached(dailyEmailLimit)) {
            log.warn("Daily email limit reached, skipping looking-for-partner notification to: {}", to);
            emailMetricsService.recordEmailRejected("LOOKING_FOR_PARTNER_NOTIFICATION", "DAILY_LIMIT");
            return;
        }
        try {
            var context = new HashMap<String, Object>();
            context.put("playerName", playerName);
            context.put("tournamentName", tournamentName);
            context.put("tournamentDate", tournamentDate);
            context.put("tournamentUrl", tournamentUrl);
            context.put("year", java.time.Year.now().getValue());

            String html = delivery.render("email/looking-for-partner-notification", locale, context);
            String subject = messageSource.getMessage("email.looking_partner.subject", new Object[]{tournamentName}, locale);
            delivery.sendHtml(to, subject, html);

            emailMetricsService.recordEmailSent("LOOKING_FOR_PARTNER_NOTIFICATION");
            log.info("✅ Looking-for-partner notification sent to: {}", to);
        } catch (Exception e) {
            emailMetricsService.recordEmailError("LOOKING_FOR_PARTNER_NOTIFICATION", errorType(e));
            log.error("❌ Error sending looking-for-partner notification to {}: {}", to, e.getMessage(), e);
        }
    }

    @Timed(name = "email.send.time", tags = {"service=email", "type=partner_data_reminder"})
    @TrackErrors(name = "email.send.errors", tags = {"service=email", "type=partner_data_reminder"})
    @Async
    public void sendPartnerDataReminder(
            @MetricTag("recipient") String to,
            @MetricTag("playerName") String playerName,
            String tournamentName,
            String tournamentDate,
            String clubName,
            String deadline,
            String tournamentUrl,
            Locale locale) {
        tournamentName = TournamentLevelText.eventName(tournamentName, messageSource, locale);

        emailMetricsService.recordEmailAttempt("PARTNER_DATA_REMINDER");
        if (emailMetricsService.isDailyLimitReached(dailyEmailLimit)) {
            log.warn("Daily email limit reached, skipping partner data reminder to: {}", to);
            emailMetricsService.recordEmailRejected("PARTNER_DATA_REMINDER", "DAILY_LIMIT");
            return;
        }
        try {
            var context = new HashMap<String, Object>();
            context.put("playerName", playerName);
            context.put("tournamentName", tournamentName);
            context.put("tournamentDate", tournamentDate);
            context.put("clubName", clubName);
            context.put("deadline", deadline);
            context.put("tournamentUrl", tournamentUrl);
            context.put("year", java.time.Year.now().getValue());

            String html = delivery.render("email/partner-data-reminder", locale, context);
            String subject = messageSource.getMessage("email.partner_reminder.subject", new Object[]{tournamentName}, locale);
            delivery.sendHtml(to, subject, html);

            emailMetricsService.recordEmailSent("PARTNER_DATA_REMINDER");
            log.info("✅ Partner data reminder sent to: {}", to);
        } catch (Exception e) {
            emailMetricsService.recordEmailError("PARTNER_DATA_REMINDER", errorType(e));
            log.error("❌ Error sending partner data reminder to {}: {}", to, e.getMessage(), e);
        }
    }

    // Заявка SOLO_ADD_LATER переведена в резерв по точному дедлайну (старт - 24ч)
    @Timed(name = "email.send.time", tags = {"service=email", "type=partner_reserve"})
    @TrackErrors(name = "email.send.errors", tags = {"service=email", "type=partner_reserve"})
    @Async
    public void sendPartnerReserveEmail(
            @MetricTag("recipient") String to,
            @MetricTag("playerName") String playerName,
            String tournamentName,
            String tournamentDate,
            String timeStr,
            String clubName,
            String tournamentUrl,
            Locale locale) {
        tournamentName = TournamentLevelText.eventName(tournamentName, messageSource, locale);

        emailMetricsService.recordEmailAttempt("PARTNER_RESERVE");
        if (emailMetricsService.isDailyLimitReached(dailyEmailLimit)) {
            log.warn("Daily email limit reached, skipping partner reserve email to: {}", to);
            emailMetricsService.recordEmailRejected("PARTNER_RESERVE", "DAILY_LIMIT");
            return;
        }
        try {
            var context = new HashMap<String, Object>();
            context.put("playerName", playerName);
            context.put("tournamentName", tournamentName);
            context.put("tournamentDate", tournamentDate);
            context.put("timeStr", timeStr);
            context.put("clubName", clubName);
            context.put("tournamentUrl", tournamentUrl);
            context.put("year", String.valueOf(java.time.Year.now().getValue()));

            String html = delivery.render("email/partner-deadline-reserve", locale, context);
            String subject = messageSource.getMessage("email.partner_reserve.subject", null, locale);
            delivery.sendHtml(to, subject, html);

            emailMetricsService.recordEmailSent("PARTNER_RESERVE");
            log.info("✅ Partner reserve email sent to: {}", to);
        } catch (Exception e) {
            emailMetricsService.recordEmailError("PARTNER_RESERVE", errorType(e));
            log.error("❌ Error sending partner reserve email to {}: {}", to, e.getMessage(), e);
        }
    }

    // Подтверждение отмены регистрации — независимо от инициатора (игрок/админ/система)
    @Timed(name = "email.send.time", tags = {"service=email", "type=registration_cancelled"})
    @TrackErrors(name = "email.send.errors", tags = {"service=email", "type=registration_cancelled"})
    @Async
    public void sendRegistrationCancelledEmail(
            @MetricTag("recipient") String to,
            @MetricTag("playerName") String playerName,
            String tournamentName,
            String tournamentDate,
            String tournamentTime,
            String clubName,
            String cancellationReason,
            Locale locale) {
        tournamentName = TournamentLevelText.eventName(tournamentName, messageSource, locale);

        emailMetricsService.recordEmailAttempt("REGISTRATION_CANCELLED");
        if (emailMetricsService.isDailyLimitReached(dailyEmailLimit)) {
            log.warn("Daily email limit reached, skipping registration cancelled email to: {}", to);
            emailMetricsService.recordEmailRejected("REGISTRATION_CANCELLED", "DAILY_LIMIT");
            return;
        }
        try {
            var context = new HashMap<String, Object>();
            context.put("playerName", playerName);
            context.put("tournamentName", tournamentName);
            context.put("tournamentDate", tournamentDate);
            context.put("tournamentTime", tournamentTime);
            context.put("clubName", clubName);
            context.put("cancellationReason", cancellationReason);
            context.put("year", java.time.Year.now().getValue());

            String html = delivery.render("email/registration-cancelled", locale, context);
            String subject = messageSource.getMessage("email.registration_cancelled.subject", new Object[]{tournamentName}, locale);
            delivery.sendHtml(to, subject, html);

            emailMetricsService.recordEmailSent("REGISTRATION_CANCELLED");
            log.info("✅ Registration cancelled email sent to: {}", to);
        } catch (Exception e) {
            emailMetricsService.recordEmailError("REGISTRATION_CANCELLED", errorType(e));
            log.error("❌ Error sending registration cancelled email to {}: {}", to, e.getMessage(), e);
        }
    }

    // Перевод из основного состава в резерв (не отмена) — отдельное письмо от
    // sendWaitlistNotificationEmail, которое используется при первичной постановке в очередь
    @Timed(name = "email.send.time", tags = {"service=email", "type=moved_to_reserve"})
    @TrackErrors(name = "email.send.errors", tags = {"service=email", "type=moved_to_reserve"})
    @Async
    public void sendMovedToReserveEmail(
            @MetricTag("recipient") String to,
            @MetricTag("playerName") String playerName,
            String tournamentName,
            String tournamentDate,
            String tournamentTime,
            String clubName,
            Locale locale) {
        tournamentName = TournamentLevelText.eventName(tournamentName, messageSource, locale);

        emailMetricsService.recordEmailAttempt("MOVED_TO_RESERVE");
        if (emailMetricsService.isDailyLimitReached(dailyEmailLimit)) {
            log.warn("Daily email limit reached, skipping moved-to-reserve email to: {}", to);
            emailMetricsService.recordEmailRejected("MOVED_TO_RESERVE", "DAILY_LIMIT");
            return;
        }
        try {
            var context = new HashMap<String, Object>();
            context.put("playerName", playerName);
            context.put("tournamentName", tournamentName);
            context.put("tournamentDate", tournamentDate);
            context.put("tournamentTime", tournamentTime);
            context.put("clubName", clubName);
            context.put("year", java.time.Year.now().getValue());

            String html = delivery.render("email/registration-moved-to-reserve", locale, context);
            String subject = messageSource.getMessage("email.moved_to_reserve.subject", new Object[]{tournamentName}, locale);
            delivery.sendHtml(to, subject, html);

            emailMetricsService.recordEmailSent("MOVED_TO_RESERVE");
            log.info("✅ Moved-to-reserve email sent to: {}", to);
        } catch (Exception e) {
            emailMetricsService.recordEmailError("MOVED_TO_RESERVE", errorType(e));
            log.error("❌ Error sending moved-to-reserve email to {}: {}", to, e.getMessage(), e);
        }
    }

    // Повторное напоминание за 3ч до старта, партнёр всё ещё не добавлен
    @Timed(name = "email.send.time", tags = {"service=email", "type=partner_final_reminder"})
    @TrackErrors(name = "email.send.errors", tags = {"service=email", "type=partner_final_reminder"})
    @Async
    public void sendPartnerFinalReminderEmail(
            @MetricTag("recipient") String to,
            @MetricTag("playerName") String playerName,
            String tournamentName,
            String timeStr,
            String clubName,
            String tournamentUrl,
            String confirmUrl,
            String declineUrl,
            Locale locale) {
        tournamentName = TournamentLevelText.eventName(tournamentName, messageSource, locale);

        emailMetricsService.recordEmailAttempt("PARTNER_FINAL_REMINDER");
        if (emailMetricsService.isDailyLimitReached(dailyEmailLimit)) {
            log.warn("Daily email limit reached, skipping partner final reminder to: {}", to);
            emailMetricsService.recordEmailRejected("PARTNER_FINAL_REMINDER", "DAILY_LIMIT");
            return;
        }
        try {
            var context = new HashMap<String, Object>();
            context.put("playerName", playerName);
            context.put("tournamentName", tournamentName);
            context.put("timeStr", timeStr);
            context.put("clubName", clubName);
            context.put("tournamentUrl", tournamentUrl);
            context.put("confirmUrl", confirmUrl);
            context.put("declineUrl", declineUrl);
            context.put("year", String.valueOf(java.time.Year.now().getValue()));

            String html = delivery.render("email/partner-final-reminder", locale, context);
            String subject = messageSource.getMessage("email.partner_final_reminder.subject", null, locale);
            delivery.sendHtml(to, subject, html);

            emailMetricsService.recordEmailSent("PARTNER_FINAL_REMINDER");
            log.info("✅ Partner final reminder sent to: {}", to);
        } catch (Exception e) {
            emailMetricsService.recordEmailError("PARTNER_FINAL_REMINDER", errorType(e));
            log.error("❌ Error sending partner final reminder to {}: {}", to, e.getMessage(), e);
        }
    }

    @Async
    public void sendPairProposalEmail(
            String to,
            String targetPlayerName,
            String proposerName,
            String tournamentName,
            String tournamentDate,
            String acceptUrl,
            Locale locale) {
        tournamentName = TournamentLevelText.eventName(tournamentName, messageSource, locale);

        emailMetricsService.recordEmailAttempt("PAIR_PROPOSAL");
        if (emailMetricsService.isDailyLimitReached(dailyEmailLimit)) {
            log.warn("Daily email limit reached, skipping pair proposal to: {}", to);
            emailMetricsService.recordEmailRejected("PAIR_PROPOSAL", "DAILY_LIMIT");
            return;
        }
        try {
            var context = new HashMap<String, Object>();
            context.put("targetPlayerName", targetPlayerName);
            context.put("proposerName", proposerName);
            context.put("tournamentName", tournamentName);
            context.put("tournamentDate", tournamentDate);
            context.put("acceptUrl", acceptUrl);

            String html = delivery.render("email/pair-proposal", locale, context);
            String subject = messageSource.getMessage("email.pair_proposal.subject", new Object[]{proposerName, tournamentName}, locale);
            delivery.sendHtml(to, subject, html);

            emailMetricsService.recordEmailSent("PAIR_PROPOSAL");
            log.info("✅ Pair proposal email sent to: {}", to);
        } catch (Exception e) {
            emailMetricsService.recordEmailError("PAIR_PROPOSAL", errorType(e));
            log.error("❌ Error sending pair proposal email to {}: {}", to, e.getMessage(), e);
        }
    }

    /**
     * Email-напоминание за 5ч до начала парного турнира.
     * Текст письма (приветствие, адрес, время, предупреждение об опоздании) по требованию
     * заказчика фиксирован на испанском, как и у Telegram-напоминаний в TelegramReminderScheduler —
     * по предпочитаемому языку игрока локализуется только кнопка-ссылка на турнир.
     */
    @Timed(name = "email.send.time", tags = {"service=email", "type=pair_tournament_reminder"})
    @TrackErrors(name = "email.send.errors", tags = {"service=email", "type=pair_tournament_reminder"})
    @Async
    public void sendPairTournamentReminderEmail(
            @MetricTag("recipient") String to,
            @MetricTag("playerName") String playerName,
            String clubName,
            String direccion,
            String hora,
            Long tournamentId,
            boolean teamAmericano,
            Locale locale) {

        emailMetricsService.recordEmailAttempt("PAIR_TOURNAMENT_REMINDER");
        if (emailMetricsService.isDailyLimitReached(dailyEmailLimit)) {
            log.warn("Daily email limit reached, skipping pair tournament reminder to: {}", to);
            emailMetricsService.recordEmailRejected("PAIR_TOURNAMENT_REMINDER", "DAILY_LIMIT");
            return;
        }
        try {
            var context = new HashMap<String, Object>();
            context.put("playerName", playerName);
            context.put("clubName", clubName);
            context.put("direccion", direccion);
            context.put("hora", hora);
            context.put("teamAmericano", teamAmericano);
            context.put("eventUrl", baseUrl + "/torneo/" + tournamentId);
            context.put("year", java.time.Year.now().getValue());

            String html = delivery.render("email/pair-tournament-reminder", locale, context);
            String subject = "🎾 Recordatorio: tu torneo de pádel es hoy a las " + hora + " hs";
            delivery.sendHtml(to, subject, html);

            emailMetricsService.recordEmailSent("PAIR_TOURNAMENT_REMINDER");
            log.info("✅ Pair tournament reminder sent to: {}", to);
        } catch (Exception e) {
            emailMetricsService.recordEmailError("PAIR_TOURNAMENT_REMINDER", errorType(e));
            log.error("❌ Error sending pair tournament reminder to {}: {}", to, e.getMessage(), e);
        }
    }

    /**
     * Email-напоминание за 5ч до начала индивидуального турнира (AMERICANO, KING_OF_COURT).
     * Текст письма (приветствие, адрес, время, штраф за опоздание) по требованию заказчика
     * фиксирован на испанском — по предпочитаемому языку игрока
     * локализуется только кнопка-ссылка на турнир.
     */
    @Timed(name = "email.send.time", tags = {"service=email", "type=individual_tournament_reminder"})
    @TrackErrors(name = "email.send.errors", tags = {"service=email", "type=individual_tournament_reminder"})
    @Async
    public void sendIndividualTournamentReminderEmail(
            @MetricTag("recipient") String to,
            @MetricTag("playerName") String playerName,
            String clubName,
            String direccion,
            String hora,
            Long tournamentId,
            Locale locale) {

        emailMetricsService.recordEmailAttempt("INDIVIDUAL_TOURNAMENT_REMINDER");
        if (emailMetricsService.isDailyLimitReached(dailyEmailLimit)) {
            log.warn("Daily email limit reached, skipping individual tournament reminder to: {}", to);
            emailMetricsService.recordEmailRejected("INDIVIDUAL_TOURNAMENT_REMINDER", "DAILY_LIMIT");
            return;
        }
        try {
            var context = new HashMap<String, Object>();
            context.put("playerName", playerName);
            context.put("clubName", clubName);
            context.put("direccion", direccion);
            context.put("hora", hora);
            context.put("eventUrl", baseUrl + "/torneo/" + tournamentId);
            context.put("year", java.time.Year.now().getValue());

            String html = delivery.render("email/individual-tournament-reminder", locale, context);
            String subject = "🎾 Recordatorio: tu torneo de pádel es hoy a las " + hora + " hs";
            delivery.sendHtml(to, subject, html);

            emailMetricsService.recordEmailSent("INDIVIDUAL_TOURNAMENT_REMINDER");
            log.info("✅ Individual tournament reminder sent to: {}", to);
        } catch (Exception e) {
            emailMetricsService.recordEmailError("INDIVIDUAL_TOURNAMENT_REMINDER", errorType(e));
            log.error("❌ Error sending individual tournament reminder to {}: {}", to, e.getMessage(), e);
        }
    }

    /**
     * Email-напоминание за 5ч до начала Cancha Abierta — без упоминания штрафа за опоздание
     * (в отличие от sendIndividualTournamentReminderEmail): Cancha Abierta не считается
     * индивидуальным турниром, несмотря на индивидуальную регистрацию.
     */
    @Timed(name = "email.send.time", tags = {"service=email", "type=cancha_abierta_reminder"})
    @TrackErrors(name = "email.send.errors", tags = {"service=email", "type=cancha_abierta_reminder"})
    @Async
    public void sendCanchaAbiertaReminderEmail(
            @MetricTag("recipient") String to,
            @MetricTag("playerName") String playerName,
            String clubName,
            String direccion,
            String hora,
            Long tournamentId,
            Locale locale) {

        emailMetricsService.recordEmailAttempt("CANCHA_ABIERTA_REMINDER");
        if (emailMetricsService.isDailyLimitReached(dailyEmailLimit)) {
            log.warn("Daily email limit reached, skipping Cancha Abierta reminder to: {}", to);
            emailMetricsService.recordEmailRejected("CANCHA_ABIERTA_REMINDER", "DAILY_LIMIT");
            return;
        }
        try {
            var context = new HashMap<String, Object>();
            context.put("playerName", playerName);
            context.put("clubName", clubName);
            context.put("direccion", direccion);
            context.put("hora", hora);
            context.put("eventUrl", baseUrl + "/torneo/" + tournamentId);
            context.put("year", java.time.Year.now().getValue());

            String html = delivery.render("email/cancha-abierta-reminder", locale, context);
            String subject = "🎾 Recordatorio: Cancha Abierta hoy a las " + hora + " hs";
            delivery.sendHtml(to, subject, html);

            emailMetricsService.recordEmailSent("CANCHA_ABIERTA_REMINDER");
            log.info("✅ Cancha Abierta reminder sent to: {}", to);
        } catch (Exception e) {
            emailMetricsService.recordEmailError("CANCHA_ABIERTA_REMINDER", errorType(e));
            log.error("❌ Error sending Cancha Abierta reminder to {}: {}", to, e.getMessage(), e);
        }
    }

    private static String errorType(Exception exception) {
        return exception instanceof EmailDelivery.Failure failure
                ? failure.getCause().getClass().getSimpleName()
                : exception.getClass().getSimpleName();
    }
}
