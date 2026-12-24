package com.padle.core.padelcoreservice.config;

import com.padle.core.application.clubs.InternalClubReadPort;
import com.padle.core.application.notification.IndividualTournamentReminderScheduler;
import com.padle.core.application.notification.PairTournamentReminderScheduler;
import com.padle.core.application.notification.ReminderMail;
import com.padle.core.application.notification.SoloRegistrationSchedulerService;
import com.padle.core.application.registration.SoloRegistrationReminders;
import com.padle.core.integrations.scheduling.AttributionExpiryJobs;
import com.padle.core.integrations.scheduling.TelegramReminderJobs;
import com.padle.core.integrations.scheduling.TournamentReminderJobs;
import com.padle.core.integrations.telegram.TelegramReminderScheduler;
import com.padle.core.padelcoreservice.marketing.InternalAttributionService;
import com.padle.core.padelcoreservice.marketing.MarketingContextService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

@Configuration(proxyBeanMethods = false)
@Import({IndividualTournamentReminderScheduler.class, PairTournamentReminderScheduler.class, TournamentReminderJobs.class})
class BackgroundJobsConfiguration {
    @Bean
    SoloRegistrationSchedulerService soloRegistrationSchedulerService(SoloRegistrationReminders reminders,
            ReminderMail mail, InternalClubReadPort clubs, @Value("${app.base-url:http://localhost:8080}") String baseUrl) {
        return new SoloRegistrationSchedulerService(reminders, mail, clubs, baseUrl);
    }

    @Bean
    TelegramReminderJobs telegramReminderJobs(TelegramReminderScheduler reminders) {
        return new TelegramReminderJobs(reminders::sendTomorrowReminders, reminders::flushErrorAlerts,
                reminders::sendDailyAttackSummary);
    }

    @Bean
    AttributionExpiryJobs attributionExpiryJobs(MarketingContextService meta, InternalAttributionService attribution) {
        return new AttributionExpiryJobs(meta::expire, attribution::expire);
    }
}
