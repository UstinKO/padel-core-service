package com.padle.core.padelcoreservice.config;

import com.padle.core.application.clubs.InternalClubReadPort;
import com.padle.core.application.league.LeagueOperations;
import com.padle.core.application.telegram.LeagueTelegramLinks;
import com.padle.core.application.receipts.ReceiptStorage;
import com.padle.core.application.registration.ParticipationRequestStore;
import com.padle.core.application.telegram.CampaignTranslation;
import com.padle.core.application.telegram.LegacyTelegramPlayers;
import com.padle.core.application.telegram.LegacyTelegramReminders;
import com.padle.core.application.telegram.LegacyTelegramTransport;
import com.padle.core.application.telegram.PlayerTelegramAccess;
import com.padle.core.application.telegram.PlayerTelegramApi;
import com.padle.core.application.telegram.PlayerTelegramBotActions;
import com.padle.core.application.telegram.PlayerTelegramConnections;
import com.padle.core.application.telegram.PlayerTelegramDelivery;
import com.padle.core.application.telegram.PlayerTelegramDeliveryStore;
import com.padle.core.application.telegram.PlayerTelegramFileDownload;
import com.padle.core.application.telegram.PlayerTelegramPolling;
import com.padle.core.application.telegram.PlayerTelegramScheduler;
import com.padle.core.application.telegram.TelegramCampaignDispatch;
import com.padle.core.application.telegram.TelegramCampaignStore;
import com.padle.core.application.telegram.TelegramOrganizerSummary;
import com.padle.core.application.telegram.TelegramText;
import com.padle.core.integrations.telegram.HttpCampaignTranslation;
import com.padle.core.integrations.telegram.HttpLegacyTelegramTransport;
import com.padle.core.integrations.telegram.HttpPlayerTelegramApi;
import com.padle.core.integrations.telegram.HttpPlayerTelegramFiles;
import com.padle.core.integrations.telegram.PlayerTelegramPollAlerts;
import com.padle.core.integrations.telegram.PlayerTelegramPollJob;
import com.padle.core.integrations.telegram.StoredPlayerTelegramDelivery;
import com.padle.core.integrations.telegram.TelegramBotPoller;
import com.padle.core.integrations.telegram.TelegramCampaignWorker;
import com.padle.core.integrations.telegram.TelegramIntegrationConfiguration;
import com.padle.core.integrations.telegram.TelegramReminderScheduler;
import com.padle.core.integrations.telegram.TelegramScheduledJobs;
import com.padle.core.integrations.telegram.TelegramService;
import com.padle.core.padelcoreservice.security.RateLimitFilter;
import com.padle.core.padelcoreservice.service.TournamentParticipationService;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.ObjectMapper;

@Configuration(proxyBeanMethods = false)
@Import({TelegramIntegrationConfiguration.class, PlayerTelegramPollAlerts.class})
class PlayerTelegramConfiguration {
    @Bean
    PlayerTelegramBotActions playerTelegramBotActions(PlayerTelegramApi api, PlayerTelegramConnections connections,
            PlayerTelegramBotActions.Links links, ReceiptStorage players, TelegramText messages, PlayerTelegramDelivery delivery,
            TournamentParticipationService participation, TelegramOrganizerSummary summary, PlayerTelegramAccess access,
            ParticipationRequestStore requests, PlayerTelegramBotActions.Confirmation confirmation,
            PlayerTelegramBotActions.Receipts receipts, PlayerTelegramBotActions.Onboarding onboarding,
            PlayerTelegramBotActions.Menu menu, LeagueTelegramLinks leagueEntry, LeagueOperations leagueOperations) {
        return new PlayerTelegramBotActions(api, connections, links, players, messages, delivery,
                participation::confirmTelegram, summary::forBot, access, requests, confirmation, receipts,
                onboarding, menu, leagueEntry, leagueOperations);
    }

    @Bean
    TelegramService telegramService(TelegramProperties settings, LegacyTelegramTransport transport) {
        return new TelegramService(settings, transport);
    }

    @Bean
    TelegramBotPoller telegramBotPoller(TelegramProperties settings, PlayerTelegramProperties player,
            PlayerTelegramPolling polling, PlayerTelegramDelivery.Access access, LegacyTelegramPlayers players,
            LegacyTelegramTransport transport) {
        return new TelegramBotPoller(settings, player.enabled(), polling, access, players, transport);
    }

    @Bean
    TelegramReminderScheduler telegramReminderScheduler(TelegramService telegram, PlayerTelegramDelivery.Access access,
            LegacyTelegramReminders reminders, InternalClubReadPort clubs, @Value("${app.base-url:http://localhost:8080}") String baseUrl) {
        return new TelegramReminderScheduler(telegram, access, reminders, clubs, () -> RateLimitFilter.BLOCKED_TODAY.getAndSet(0), baseUrl);
    }

    @Bean
    CampaignTranslation campaignTranslation(TelegramTranslationProperties properties,
            @Qualifier("telegramTranslationRestTemplate") RestTemplate http, ObjectMapper json) {
        return new HttpCampaignTranslation(properties.enabled(), properties.apiKey(), properties.model(), http, json);
    }

    @Bean
    LegacyTelegramTransport legacyTelegramTransport(@Qualifier("restTemplate") RestTemplate pollHttp,
                                                     @Qualifier("telegramRestTemplate") RestTemplate alertHttp) {
        return new HttpLegacyTelegramTransport(pollHttp, alertHttp);
    }

    @Bean
    TelegramScheduledJobs telegramScheduledJobs(TelegramBotPoller polling, PlayerTelegramScheduler notifications) {
        return new TelegramScheduledJobs(polling::pollUpdates, notifications::tick, notifications::daily);
    }

    @Bean
    TelegramCampaignWorker telegramCampaignWorker(TelegramCampaignDispatch.Audience guard, TelegramCampaignStore store,
                                                   TelegramCampaignDispatch dispatch) {
        return new TelegramCampaignWorker(guard::enabled, store, dispatch::send);
    }

    @Bean
    PlayerTelegramApi playerTelegramApi(PlayerTelegramProperties properties,
                                        @Qualifier("telegramRestTemplate") RestTemplate restTemplate,
            @Value("${telegram.players.api-base-url:https://api.telegram.org}") String baseUrl) {
        return new HttpPlayerTelegramApi(properties.enabled(), properties.botToken(), restTemplate, baseUrl);
    }

    @Bean
    PlayerTelegramFileDownload telegramFileDownloads(PlayerTelegramProperties properties,
                                               @Qualifier("telegramRestTemplate") RestTemplate restTemplate) {
        return new HttpPlayerTelegramFiles(properties.botToken(), restTemplate);
    }

    @Bean
    PlayerTelegramDelivery playerTelegramDelivery(PlayerTelegramDeliveryStore store, PlayerTelegramConnections connections,
                                                   PlayerTelegramApi api, PlayerTelegramDelivery.Access access) {
        return new StoredPlayerTelegramDelivery(store, connections, api, access);
    }

    @Bean
    PlayerTelegramPolling playerTelegramPolling(PlayerTelegramApi api, PlayerTelegramDeliveryStore store,
                                                PlayerTelegramPolling.UpdateHandler handler,
                                                PlayerTelegramPolling.Incidents incidents) {
        return new PlayerTelegramPollJob(api, store, handler, incidents);
    }
}
