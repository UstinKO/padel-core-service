package com.padle.core.padelcoreservice.config;

import com.padle.core.application.telegram.LegacyTelegramTransport;
import com.padle.core.application.telegram.PlayerTelegramApi;
import com.padle.core.application.telegram.PlayerTelegramConnections;
import com.padle.core.application.telegram.PlayerTelegramDelivery;
import com.padle.core.application.telegram.PlayerTelegramDeliveryStore;
import com.padle.core.application.telegram.PlayerTelegramFileDownload;
import com.padle.core.application.telegram.PlayerTelegramPolling;
import com.padle.core.application.telegram.TelegramCampaignStore;
import com.padle.core.integrations.telegram.HttpLegacyTelegramTransport;
import com.padle.core.integrations.telegram.HttpPlayerTelegramApi;
import com.padle.core.integrations.telegram.HttpPlayerTelegramFiles;
import com.padle.core.integrations.telegram.PlayerTelegramPollJob;
import com.padle.core.integrations.telegram.StoredPlayerTelegramDelivery;
import com.padle.core.integrations.telegram.TelegramCampaignWorker;
import com.padle.core.integrations.telegram.TelegramIntegrationConfiguration;
import com.padle.core.integrations.telegram.TelegramScheduledJobs;
import com.padle.core.padelcoreservice.service.TelegramBotPoller;
import com.padle.core.padelcoreservice.telegram.CampaignAudienceGuard;
import com.padle.core.padelcoreservice.telegram.PlayerTelegramScheduler;
import com.padle.core.padelcoreservice.telegram.TelegramCampaignDispatch;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.web.client.RestTemplate;

@Configuration(proxyBeanMethods = false)
@Import(TelegramIntegrationConfiguration.class)
class PlayerTelegramConfiguration {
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
    TelegramCampaignWorker telegramCampaignWorker(CampaignAudienceGuard guard, TelegramCampaignStore store,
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
