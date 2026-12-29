package com.padle.core.padelcoreservice.config;

import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.receipts.ReceiptIntake;
import com.padle.core.application.receipts.ReceiptRegistrations;
import com.padle.core.application.receipts.ReceiptStorage;
import com.padle.core.application.receipts.ReceiptReviewNotifications;
import com.padle.core.padelcoreservice.util.AfterCommit;
import com.padle.core.application.receipts.ReceiptStore;
import com.padle.core.application.telegram.PlayerTelegramAccess;
import com.padle.core.application.telegram.LeagueTelegramLinks;
import com.padle.core.application.telegram.PlayerTelegramApi;
import com.padle.core.application.telegram.PlayerTelegramConnections;
import com.padle.core.application.telegram.PlayerTelegramDelivery;
import com.padle.core.application.telegram.PlayerTelegramDeliveryStore;
import com.padle.core.application.telegram.PlayerTelegramLinks;
import com.padle.core.application.telegram.PlayerTelegramOnboarding;
import com.padle.core.application.telegram.PlayerTelegramOnboardingStore;
import com.padle.core.application.telegram.PlayerTelegramOrganizerContact;
import com.padle.core.application.telegram.TelegramText;
import com.padle.core.application.telegram.TelegramNotifications;
import com.padle.core.integrations.telegram.PlayerTelegramConfirmation;
import com.padle.core.integrations.telegram.PlayerTelegramFiles;
import com.padle.core.integrations.telegram.PlayerTelegramReceipts;
import com.padle.core.integrations.telegram.TelegramReceiptButtons;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

@Configuration(proxyBeanMethods = false)
@Import({PlayerTelegramLinks.class, PlayerTelegramOnboardingStore.class, PlayerTelegramFiles.class,
        ReceiptRegistrations.class, ReceiptStore.class, ReceiptIntake.class})
class PersonalTelegramConfiguration {
    @Bean
    PlayerTelegramOnboarding playerTelegramOnboarding(PlayerTelegramLinks links, PlayerTelegramConnections connections,
            PlayerTelegramOnboardingStore requests, PlayerTelegramDeliveryStore deliveries, PlayerTelegramDelivery delivery,
            TelegramText messages, PlayerProfiles players, PlayerTelegramAccess access, LeagueTelegramLinks leagueEntry,
            @Value("${telegram.players.onboarding-enabled:false}") boolean enabled, @Value("${app.base-url}") String baseUrl) {
        return new PlayerTelegramOnboarding(links, connections, requests, deliveries, delivery, messages, players,
                access, leagueEntry, enabled, baseUrl);
    }

    @Bean
    PlayerTelegramOrganizerContact playerTelegramOrganizerContact(PlayerTelegramProperties properties,
            PlayerTelegramConnections connections, PlayerProfiles profiles) {
        return new PlayerTelegramOrganizerContact(properties::organizerChatId, connections, profiles);
    }

    @Bean
    PlayerTelegramConfirmation playerTelegramConfirmation(PlayerTelegramDelivery delivery, PlayerTelegramApi api,
            TelegramText messages, TelegramReceiptButtons receipts, TelegramNotifications notifications,
            @Value("${app.base-url:http://localhost:8080}") String baseUrl) {
        return new PlayerTelegramConfirmation(delivery, api, messages, receipts, baseUrl, notifications);
    }

    @Bean
    ReceiptReviewNotifications receiptReviewNotifications(ReceiptStorage storage, PlayerTelegramConnections connections,
            PlayerTelegramDelivery delivery, TelegramText messages) {
        return new ReceiptReviewNotifications(storage, connections, delivery, messages, AfterCommit::run);
    }

    @Bean
    PlayerTelegramReceipts playerTelegramReceipts(ReceiptRegistrations registrations, ReceiptStore receipts,
            ReceiptIntake intake, PlayerTelegramConnections connections, ReceiptStorage storage, PlayerTelegramFiles files,
            PlayerTelegramApi api, PlayerTelegramDelivery delivery, TelegramText messages, PlayerTelegramMenuProperties menu,
            PlayerTelegramAccess access, PlayerTelegramOrganizerContact organizerContact) {
        return new PlayerTelegramReceipts(registrations, receipts, intake, connections, storage, files, api, delivery,
                messages, menu::allows, access, organizerContact);
    }
}
