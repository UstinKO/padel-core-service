package com.padle.core.padelcoreservice.config;

import com.padle.core.application.elo.EloPilotFeedback;
import com.padle.core.application.elo.EloPilotFeedbackService;
import com.padle.core.application.marketing.AttributionVisits;
import com.padle.core.application.marketing.InternalAttribution;
import com.padle.core.application.marketing.MarketingReportService;
import com.padle.core.application.marketing.MetaAttribution;
import com.padle.core.application.marketing.QrStatsService;
import com.padle.core.application.marketing.RegistrationSourceReportService;
import com.padle.core.application.marketing.RegistrationSourceReports;
import com.padle.core.application.notification.EmailDelivery;
import com.padle.core.application.telegram.PlayerTelegramAccess;
import com.padle.core.application.telegram.PlayerTelegramScheduler;
import com.padle.core.application.telegram.TelegramCampaignDispatch;
import com.padle.core.padelcoreservice.exception.TournamentRegistrationException;
import com.padle.core.padelcoreservice.service.TournamentService;
import com.padle.core.web.testtournament.TestRegistrationCancellation;
import com.padle.core.web.testtournament.TestRegistrationCancellationWebAdapter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.i18n.LocaleContextHolder;
import tools.jackson.databind.ObjectMapper;

@Configuration(proxyBeanMethods = false)
@Import({QrStatsService.class, PlayerTelegramScheduler.class, TelegramCampaignDispatch.class, MarketingReportService.class, RegistrationSourceReportService.class})
class BackgroundApplicationConfiguration {
    @Bean
    TestRegistrationCancellationWebAdapter.Removal testRegistrationRemoval(TournamentService tournaments) {
        return (event, player, owner, comment) -> {
            try {
                tournaments.adminRemovePlayerRegistration(event, player, owner, comment);
            } catch (TournamentRegistrationException failure) {
                throw new TestRegistrationCancellation.Rejected(failure.getMessage(), failure);
            }
        };
    }

    @Bean
    AttributionVisits attributionVisits(MetaAttribution meta, InternalAttribution internal, ObjectMapper json) {
        return new AttributionVisits(meta, internal, json::writeValueAsString);
    }

    @Bean
    PlayerTelegramAccess playerTelegramAccess(PlayerTelegramProperties properties) {
        return new PlayerTelegramAccess(properties);
    }

    @Bean
    RegistrationSourceReports.Labels sourceReportLabels(MessageSource messages) {
        return new RegistrationSourceReports.Labels() {
            public String openCourt() {
                return messages.getMessage("admin.tournaments.form.field.type.cancha_abierta", null, LocaleContextHolder.getLocale());
            }
            public String clinic() {
                return messages.getMessage("admin.tournaments.form.field.type.padel_clinic", null, LocaleContextHolder.getLocale());
            }
        };
    }

    @Bean
    EloPilotFeedbackService eloPilotFeedbackService(EloPilotFeedback feedback, EmailDelivery delivery,
            @Value("${app.rating.pilot.feedback-recipient:${app.admin-email}}") String recipient,
            @Value("${app.base-url}") String baseUrl) {
        return new EloPilotFeedbackService(feedback, delivery, recipient, baseUrl);
    }
}
