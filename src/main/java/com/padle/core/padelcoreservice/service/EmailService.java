package com.padle.core.padelcoreservice.service;

import com.padle.core.application.registration.PairReplacementNotices;
import com.padle.core.padelcoreservice.util.TournamentLevelText;

import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.padelcoreservice.annotation.MetricTag;
import com.padle.core.padelcoreservice.annotation.Timed;
import com.padle.core.padelcoreservice.annotation.TrackErrors;
import com.padle.core.padelcoreservice.metrics.EmailMetricsService;
import com.padle.core.application.tournament.TournamentType;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.thymeleaf.context.Context;
import java.util.Locale;
import org.springframework.context.MessageSource;
import org.thymeleaf.spring6.SpringTemplateEngine;

@Slf4j
@Service
@RequiredArgsConstructor
public class EmailService {

    private final JavaMailSender mailSender;
    private final SpringTemplateEngine templateEngine;
    private final EmailMetricsService emailMetricsService;  // ← ДОБАВЛЕНО
    private final MessageSource messageSource;

    @Value("${app.email.from:noreply@padelcore.com}")
    private String fromEmail;

    private String baseUrl;

    @Value("${app.email.support-address:soporte@1-padel.com}")
    private String supportAddress;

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

            Context context = createEmailContext(locale);
            context.setVariable("nombre", nombre);
            context.setVariable("confirmUrl",
                    String.format("%s/players/confirmar-email?codigo=%s", baseUrl, codigo));
            context.setVariable("year", java.time.Year.now().getValue());

            String htmlContent = templateEngine.process("email/confirmacion", context);

            sendHtmlEmail(to, messageSource.getMessage("email.confirmacion.subject", null, locale), htmlContent);

            emailMetricsService.recordEmailSent("CONFIRMATION");  // ← ДОБАВЛЕНО
            log.info("✅ Письмо подтверждения успешно отправлено на: {}", to);

        } catch (Exception e) {
            emailMetricsService.recordEmailError("CONFIRMATION", e.getClass().getSimpleName());  // ← ДОБАВЛЕНО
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

            Context context = createEmailContext(locale);
            context.setVariable("partnerName", partnerName);
            context.setVariable("mainPlayerName", mainPlayerName);
            context.setVariable("tournamentName", tournamentName);
            context.setVariable("tournamentDate", tournamentDate);
            context.setVariable("tournamentTime", tournamentTime);
            context.setVariable("clubName", clubName);
            context.setVariable("completionUrl", completionUrl);
            context.setVariable("expiryHours", expiryHours);
            context.setVariable("year", java.time.Year.now().getValue());

            String htmlContent = templateEngine.process("email/new-partner-invitation", context);

            sendHtmlEmail(to, messageSource.getMessage("email.partner_invitation.subject", new Object[]{tournamentName}, locale), htmlContent);

            emailMetricsService.recordEmailSent("NEW_PARTNER_INVITATION");
            log.info("✅ Invitación a nuevo compañero enviada a: {}", to);

        } catch (Exception e) {
            emailMetricsService.recordEmailError("NEW_PARTNER_INVITATION", e.getClass().getSimpleName());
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

            Context context = createEmailContext(locale);
            context.setVariable("nombre", nombre);
            context.setVariable("dashboardUrl", baseUrl + "/players/dashboard");
            context.setVariable("year", java.time.Year.now().getValue());

            String htmlContent = templateEngine.process("email/bienvenida", context);

            sendHtmlEmail(to, messageSource.getMessage("email.bienvenida.subject", null, locale), htmlContent);

            emailMetricsService.recordEmailSent("WELCOME");
            log.info("✅ Приветственное письмо успешно отправлено на: {}", to);

        } catch (Exception e) {
            emailMetricsService.recordEmailError("WELCOME", e.getClass().getSimpleName());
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

            Context context = createEmailContext(locale);
            context.setVariable("playerName", playerName);
            context.setVariable("tournamentName", tournamentName);
            context.setVariable("tournamentDate", tournamentDate);
            context.setVariable("tournamentTime", tournamentTime);
            context.setVariable("clubName", clubName);
            context.setVariable("tournamentUrl", tournamentUrl);
            context.setVariable("year", java.time.Year.now().getValue());

            String htmlContent = templateEngine.process("email/waitlist-auto-confirm", context);

            sendHtmlEmail(to, messageSource.getMessage("email.vacancy.subject", new Object[]{tournamentName}, locale), htmlContent);

            emailMetricsService.recordEmailSent("WAITLIST_AUTO_CONFIRM");
            log.info("✅ Уведомление об авто-подтверждении отправлено на: {}", to);

        } catch (Exception e) {
            emailMetricsService.recordEmailError("WAITLIST_AUTO_CONFIRM", e.getClass().getSimpleName());
            log.error("❌ Ошибка отправки уведомления об авто-подтверждении на {}: {}", to, e.getMessage(), e);
        }
    }

    @Async
    public void sendParticipationRequestEmail(String to, String participant, String tournamentName,
                                              java.util.UUID requestId, boolean delegated, Locale locale) {
        tournamentName = TournamentLevelText.eventName(tournamentName, messageSource, locale);
        try {
            Context context = createEmailContext(locale);
            context.setVariable("participant", participant);
            context.setVariable("tournamentName", tournamentName);
            context.setVariable("delegated", delegated);
            context.setVariable("responseUrl", baseUrl + "/participacion/" + requestId);
            String html = templateEngine.process("email/participation-request", context);
            sendHtmlEmail(to, messageSource.getMessage("participation.email.subject",
                    new Object[]{tournamentName}, locale), html);
        } catch (Exception e) {
            log.warn("Не удалось отправить запрос участия: type={}", e.getClass().getSimpleName());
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

            Context context = createEmailContext(locale);
            context.setVariable("playerName", playerName);
            context.setVariable("tournamentName", tournamentName);
            context.setVariable("waitlistUrl", baseUrl + "/torneo/" + tournamentId);
            context.setVariable("year", java.time.Year.now().getValue());

            String htmlContent = templateEngine.process("email/no-spots-left", context);

            sendHtmlEmail(to, messageSource.getMessage("email.no_spots.subject", new Object[]{tournamentName}, locale), htmlContent);

            emailMetricsService.recordEmailSent("NO_SPOTS_LEFT");
            log.info("✅ Письмо о занятых местах отправлено на: {}", to);

        } catch (Exception e) {
            emailMetricsService.recordEmailError("NO_SPOTS_LEFT", e.getClass().getSimpleName());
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

            Context context = createEmailContext(locale);
            context.setVariable("playerName", playerName);
            context.setVariable("tournamentName", tournamentName);
            context.setVariable("tournamentDate", tournamentDate);
            context.setVariable("tournamentTime", tournamentTime);
            context.setVariable("clubName", clubName);
            context.setVariable("cancellationDeadline", cancellationDeadline);
            context.setVariable("year", java.time.Year.now().getValue());

            String htmlContent = templateEngine.process("email/tournament-confirmation", context);

            sendHtmlEmail(to, messageSource.getMessage("email.tournament_confirm.subject", new Object[]{tournamentName}, locale), htmlContent);

            emailMetricsService.recordEmailSent("REGISTRATION_CONFIRMATION");
            log.info("✅ Подтверждение регистрации отправлено на: {}", to);

        } catch (Exception e) {
            emailMetricsService.recordEmailError("REGISTRATION_CONFIRMATION", e.getClass().getSimpleName());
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

            Context context = createEmailContext(locale);
            context.setVariable("nombre", nombre);
            context.setVariable("resetUrl", resetUrl);
            context.setVariable("year", java.time.Year.now().getValue());

            String htmlContent = templateEngine.process("email/recuperar-password", context);

            sendHtmlEmail(to, messageSource.getMessage("email.password_reset.subject", null, locale), htmlContent);

            emailMetricsService.recordEmailSent("PASSWORD_RESET");
            log.info("✅ Email de recuperación enviado a: {}", to);

        } catch (Exception e) {
            emailMetricsService.recordEmailError("PASSWORD_RESET", e.getClass().getSimpleName());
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

            Context context = createEmailContext(locale);
            context.setVariable("playerName", playerName);
            context.setVariable("tournamentName", tournamentName);
            context.setVariable("tournamentDate", tournamentDate);
            context.setVariable("tournamentTime", tournamentTime);
            context.setVariable("clubName", clubName);
            context.setVariable("waitlistPosition", waitlistPosition);
            context.setVariable("year", java.time.Year.now().getValue());

            String htmlContent = templateEngine.process("email/waitlist-notification", context);

            sendHtmlEmail(to, messageSource.getMessage("email.waitlist.subject", new Object[]{tournamentName}, locale), htmlContent);

            emailMetricsService.recordEmailSent("WAITLIST_NOTIFICATION");
            log.info("✅ Уведомление о листе ожидания отправлено на: {}", to);

        } catch (Exception e) {
            emailMetricsService.recordEmailError("WAITLIST_NOTIFICATION", e.getClass().getSimpleName());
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

            Context context = createEmailContext(locale);
            context.setVariable("playerName", playerName);
            context.setVariable("tournamentName", tournamentName);
            context.setVariable("tournamentDate", tournamentDate);
            context.setVariable("tournamentTime", tournamentTime);
            context.setVariable("clubName", clubName);
            context.setVariable("cancellationDeadline", cancellationDeadline);
            context.setVariable("teamAmericano", tournamentType == TournamentType.AMERICANO_TEAMS);
            context.setVariable("year", java.time.Year.now().getValue());

            String htmlContent = templateEngine.process("email/tournament-confirmation", context);

            sendHtmlEmail(to, messageSource.getMessage("email.tournament_confirm.subject", new Object[]{tournamentName}, locale), htmlContent);

            emailMetricsService.recordEmailSent("TOURNAMENT_CONFIRMATION");
            log.info("✅ Confirmación de torneo enviada a: {}", to);

        } catch (Exception e) {
            emailMetricsService.recordEmailError("TOURNAMENT_CONFIRMATION", e.getClass().getSimpleName());
            log.error("❌ Error enviando confirmación de torneo a {}: {}", to, e.getMessage(), e);
        }
    }

    @Async
    public void sendPairTermsEmail(String to, String playerName, String clubName, PairTermsService.Offer offer,
                                   boolean waitlist, Locale locale) {
        Context context = createEmailContext(locale);
        context.setVariable("playerName", playerName);
        context.setVariable("tournamentName", TournamentLevelText.eventName(offer.eventName(), messageSource, locale));
        context.setVariable("tournamentDate", offer.startsAt().format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")));
        context.setVariable("tournamentTime", offer.startsAt().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")));
        context.setVariable("clubName", clubName);
        context.setVariable("pairTerms", offer);
        context.setVariable("pairWaitlist", waitlist);
        context.setVariable("year", java.time.Year.now().getValue());
        sendPairPolicyEmail(to, "PAIR_TERMS", "email.pair_terms.subject", offer.eventName(), "email/pair-terms", context);
    }

    @Async
    public void sendPairCancellationEmail(String to, String playerName, String tournamentName,
                                          String tournamentDate, String tournamentTime, String clubName,
                                          PairTermsService.Cancellation quote, Locale locale) {
        tournamentName = TournamentLevelText.eventName(tournamentName, messageSource, locale);
        Context context = createEmailContext(locale);
        context.setVariable("playerName", playerName);
        context.setVariable("tournamentName", tournamentName);
        context.setVariable("tournamentDate", tournamentDate);
        context.setVariable("tournamentTime", tournamentTime);
        context.setVariable("clubName", clubName);
        context.setVariable("pairCancellation", quote);
        context.setVariable("year", java.time.Year.now().getValue());
        sendPairPolicyEmail(to, "PAIR_CANCELLATION", "email.registration_cancelled.subject", tournamentName,
                "email/registration-cancelled", context);
    }

    @Async
    public void sendPartnerReplacedEmail(String to, PairReplacementNotices.Notice notice, Locale locale) {
        Context context = createEmailContext(locale);
        context.setVariable("notice", notice);
        context.setVariable("tournamentName", TournamentLevelText.eventName(notice.tournamentName(), messageSource, locale));
        sendPairPolicyEmail(to, "PAIR_PARTNER_REPLACED", "email.partner_replaced.subject", notice.tournamentName(),
                "email/partner-replaced", context);
    }

    @Async
    public void sendGuestPartnerNotice(String to, String partnerName, String eventName,
                                       GuestPartnerNotice.Kind kind, Locale locale) {
        eventName = TournamentLevelText.eventName(eventName, messageSource, locale);
        Context context = createEmailContext(locale);
        context.setVariable("eventName", eventName);
        context.setVariable("partnerName", partnerName);
        context.setVariable("notice", messageSource.getMessage("email.guest_partner." + kind.name(), null, locale));
        sendPairPolicyEmail(to, "GUEST_PARTNER_NOTICE", "email.guest_partner.subject", eventName,
                "email/guest-partner-notice", context);
    }

    private void sendPairPolicyEmail(String to, String type, String subjectKey, String tournamentName,
                                     String template, Context context) {
        tournamentName = TournamentLevelText.eventName(tournamentName, messageSource, context.getLocale());
        emailMetricsService.recordEmailAttempt(type);
        if (emailMetricsService.isDailyLimitReached(dailyEmailLimit)) {
            emailMetricsService.recordEmailRejected(type, "DAILY_LIMIT");
            return;
        }
        try {
            sendHtmlEmail(to, messageSource.getMessage(subjectKey, new Object[]{tournamentName}, context.getLocale()),
                    templateEngine.process(template, context));
            emailMetricsService.recordEmailSent(type);
        } catch (Exception e) {
            emailMetricsService.recordEmailError(type, e.getClass().getSimpleName());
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
            Context context = createEmailContext(Locale.getDefault());
            context.setVariable("playerName", playerName);
            context.setVariable("playerEmail", playerEmail);
            context.setVariable("playerPhone", playerPhone);
            context.setVariable("playerTelegram", playerTelegram);
            context.setVariable("tournamentName", tournamentName);
            context.setVariable("tournamentDate", tournamentDate);
            context.setVariable("clubName", clubName);
            context.setVariable("soloType", soloType);
            context.setVariable("adminTournamentUrl", adminTournamentUrl);
            context.setVariable("year", java.time.Year.now().getValue());

            String html = templateEngine.process("email/admin-solo-registration", context);
            String subject = "⚠️ Nueva inscripción sin pareja — " + tournamentName;
            sendHtmlEmail(adminEmail, subject, html);

            emailMetricsService.recordEmailSent("ADMIN_SOLO_REGISTRATION");
            log.info("✅ Admin solo registration notification sent for tournament: {}", tournamentName);
        } catch (Exception e) {
            emailMetricsService.recordEmailError("ADMIN_SOLO_REGISTRATION", e.getClass().getSimpleName());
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
            Context context = createEmailContext(locale);
            context.setVariable("playerName", playerName);
            context.setVariable("tournamentName", tournamentName);
            context.setVariable("tournamentDate", tournamentDate);
            context.setVariable("tournamentUrl", tournamentUrl);
            context.setVariable("year", java.time.Year.now().getValue());

            String html = templateEngine.process("email/looking-for-partner-notification", context);
            String subject = messageSource.getMessage("email.looking_partner.subject", new Object[]{tournamentName}, locale);
            sendHtmlEmail(to, subject, html);

            emailMetricsService.recordEmailSent("LOOKING_FOR_PARTNER_NOTIFICATION");
            log.info("✅ Looking-for-partner notification sent to: {}", to);
        } catch (Exception e) {
            emailMetricsService.recordEmailError("LOOKING_FOR_PARTNER_NOTIFICATION", e.getClass().getSimpleName());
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
            Context context = createEmailContext(locale);
            context.setVariable("playerName", playerName);
            context.setVariable("tournamentName", tournamentName);
            context.setVariable("tournamentDate", tournamentDate);
            context.setVariable("clubName", clubName);
            context.setVariable("deadline", deadline);
            context.setVariable("tournamentUrl", tournamentUrl);
            context.setVariable("year", java.time.Year.now().getValue());

            String html = templateEngine.process("email/partner-data-reminder", context);
            String subject = messageSource.getMessage("email.partner_reminder.subject", new Object[]{tournamentName}, locale);
            sendHtmlEmail(to, subject, html);

            emailMetricsService.recordEmailSent("PARTNER_DATA_REMINDER");
            log.info("✅ Partner data reminder sent to: {}", to);
        } catch (Exception e) {
            emailMetricsService.recordEmailError("PARTNER_DATA_REMINDER", e.getClass().getSimpleName());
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
            Context context = createEmailContext(locale);
            context.setVariable("playerName", playerName);
            context.setVariable("tournamentName", tournamentName);
            context.setVariable("tournamentDate", tournamentDate);
            context.setVariable("timeStr", timeStr);
            context.setVariable("clubName", clubName);
            context.setVariable("tournamentUrl", tournamentUrl);
            context.setVariable("year", String.valueOf(java.time.Year.now().getValue()));

            String html = templateEngine.process("email/partner-deadline-reserve", context);
            String subject = messageSource.getMessage("email.partner_reserve.subject", null, locale);
            sendHtmlEmail(to, subject, html);

            emailMetricsService.recordEmailSent("PARTNER_RESERVE");
            log.info("✅ Partner reserve email sent to: {}", to);
        } catch (Exception e) {
            emailMetricsService.recordEmailError("PARTNER_RESERVE", e.getClass().getSimpleName());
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
            Context context = createEmailContext(locale);
            context.setVariable("playerName", playerName);
            context.setVariable("tournamentName", tournamentName);
            context.setVariable("tournamentDate", tournamentDate);
            context.setVariable("tournamentTime", tournamentTime);
            context.setVariable("clubName", clubName);
            context.setVariable("cancellationReason", cancellationReason);
            context.setVariable("year", java.time.Year.now().getValue());

            String html = templateEngine.process("email/registration-cancelled", context);
            String subject = messageSource.getMessage("email.registration_cancelled.subject", new Object[]{tournamentName}, locale);
            sendHtmlEmail(to, subject, html);

            emailMetricsService.recordEmailSent("REGISTRATION_CANCELLED");
            log.info("✅ Registration cancelled email sent to: {}", to);
        } catch (Exception e) {
            emailMetricsService.recordEmailError("REGISTRATION_CANCELLED", e.getClass().getSimpleName());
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
            Context context = createEmailContext(locale);
            context.setVariable("playerName", playerName);
            context.setVariable("tournamentName", tournamentName);
            context.setVariable("tournamentDate", tournamentDate);
            context.setVariable("tournamentTime", tournamentTime);
            context.setVariable("clubName", clubName);
            context.setVariable("year", java.time.Year.now().getValue());

            String html = templateEngine.process("email/registration-moved-to-reserve", context);
            String subject = messageSource.getMessage("email.moved_to_reserve.subject", new Object[]{tournamentName}, locale);
            sendHtmlEmail(to, subject, html);

            emailMetricsService.recordEmailSent("MOVED_TO_RESERVE");
            log.info("✅ Moved-to-reserve email sent to: {}", to);
        } catch (Exception e) {
            emailMetricsService.recordEmailError("MOVED_TO_RESERVE", e.getClass().getSimpleName());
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
            Context context = createEmailContext(locale);
            context.setVariable("playerName", playerName);
            context.setVariable("tournamentName", tournamentName);
            context.setVariable("timeStr", timeStr);
            context.setVariable("clubName", clubName);
            context.setVariable("tournamentUrl", tournamentUrl);
            context.setVariable("confirmUrl", confirmUrl);
            context.setVariable("declineUrl", declineUrl);
            context.setVariable("year", String.valueOf(java.time.Year.now().getValue()));

            String html = templateEngine.process("email/partner-final-reminder", context);
            String subject = messageSource.getMessage("email.partner_final_reminder.subject", null, locale);
            sendHtmlEmail(to, subject, html);

            emailMetricsService.recordEmailSent("PARTNER_FINAL_REMINDER");
            log.info("✅ Partner final reminder sent to: {}", to);
        } catch (Exception e) {
            emailMetricsService.recordEmailError("PARTNER_FINAL_REMINDER", e.getClass().getSimpleName());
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
            Context context = createEmailContext(locale);
            context.setVariable("targetPlayerName", targetPlayerName);
            context.setVariable("proposerName", proposerName);
            context.setVariable("tournamentName", tournamentName);
            context.setVariable("tournamentDate", tournamentDate);
            context.setVariable("acceptUrl", acceptUrl);

            String html = templateEngine.process("email/pair-proposal", context);
            String subject = messageSource.getMessage("email.pair_proposal.subject", new Object[]{proposerName, tournamentName}, locale);
            sendHtmlEmail(to, subject, html);

            emailMetricsService.recordEmailSent("PAIR_PROPOSAL");
            log.info("✅ Pair proposal email sent to: {}", to);
        } catch (Exception e) {
            emailMetricsService.recordEmailError("PAIR_PROPOSAL", e.getClass().getSimpleName());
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
            Context context = createEmailContext(locale);
            context.setVariable("playerName", playerName);
            context.setVariable("clubName", clubName);
            context.setVariable("direccion", direccion);
            context.setVariable("hora", hora);
            context.setVariable("teamAmericano", teamAmericano);
            context.setVariable("eventUrl", baseUrl + "/torneo/" + tournamentId);
            context.setVariable("year", java.time.Year.now().getValue());

            String html = templateEngine.process("email/pair-tournament-reminder", context);
            String subject = "🎾 Recordatorio: tu torneo de pádel es hoy a las " + hora + " hs";
            sendHtmlEmail(to, subject, html);

            emailMetricsService.recordEmailSent("PAIR_TOURNAMENT_REMINDER");
            log.info("✅ Pair tournament reminder sent to: {}", to);
        } catch (Exception e) {
            emailMetricsService.recordEmailError("PAIR_TOURNAMENT_REMINDER", e.getClass().getSimpleName());
            log.error("❌ Error sending pair tournament reminder to {}: {}", to, e.getMessage(), e);
        }
    }

    /**
     * Email-напоминание за 5ч до начала индивидуального турнира (AMERICANO, KING_OF_COURT).
     * Текст письма (приветствие, адрес, время, штраф за опоздание) по требованию заказчика
     * фиксирован на испанском — по предпочитаемому языку игрока (`PlayerPadel.getLocale()`)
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
            Context context = createEmailContext(locale);
            context.setVariable("playerName", playerName);
            context.setVariable("clubName", clubName);
            context.setVariable("direccion", direccion);
            context.setVariable("hora", hora);
            context.setVariable("eventUrl", baseUrl + "/torneo/" + tournamentId);
            context.setVariable("year", java.time.Year.now().getValue());

            String html = templateEngine.process("email/individual-tournament-reminder", context);
            String subject = "🎾 Recordatorio: tu torneo de pádel es hoy a las " + hora + " hs";
            sendHtmlEmail(to, subject, html);

            emailMetricsService.recordEmailSent("INDIVIDUAL_TOURNAMENT_REMINDER");
            log.info("✅ Individual tournament reminder sent to: {}", to);
        } catch (Exception e) {
            emailMetricsService.recordEmailError("INDIVIDUAL_TOURNAMENT_REMINDER", e.getClass().getSimpleName());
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
            Context context = createEmailContext(locale);
            context.setVariable("playerName", playerName);
            context.setVariable("clubName", clubName);
            context.setVariable("direccion", direccion);
            context.setVariable("hora", hora);
            context.setVariable("eventUrl", baseUrl + "/torneo/" + tournamentId);
            context.setVariable("year", java.time.Year.now().getValue());

            String html = templateEngine.process("email/cancha-abierta-reminder", context);
            String subject = "🎾 Recordatorio: Cancha Abierta hoy a las " + hora + " hs";
            sendHtmlEmail(to, subject, html);

            emailMetricsService.recordEmailSent("CANCHA_ABIERTA_REMINDER");
            log.info("✅ Cancha Abierta reminder sent to: {}", to);
        } catch (Exception e) {
            emailMetricsService.recordEmailError("CANCHA_ABIERTA_REMINDER", e.getClass().getSimpleName());
            log.error("❌ Error sending Cancha Abierta reminder to {}: {}", to, e.getMessage(), e);
        }
    }

    private Context createEmailContext(Locale locale) {
        Context context = new Context(locale);
        context.setVariable("baseUrl", baseUrl);
        context.setVariable("terminosUrl", baseUrl + "/terminos");
        context.setVariable("privacidadUrl", baseUrl + "/privacidad");
        context.setVariable("contactoUrl", "mailto:" + supportAddress);
        return context;
    }

    /**
     * Универсальный метод для отправки HTML писем (БЕЗ ИЗМЕНЕНИЙ)
     */
    private void sendHtmlEmail(String to, String subject, String htmlContent) throws MessagingException {
        if (to == null || to.isBlank() || PlayerPadel.isGuestEmail(to)) {
            return;
        }
        MimeMessage message = mailSender.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");

        helper.setFrom(fromEmail);
        helper.setTo(to);
        helper.setSubject(subject);
        helper.setText(htmlContent, true);

        mailSender.send(message);
        log.debug("HTML email sent to: {}", to);
    }
}
