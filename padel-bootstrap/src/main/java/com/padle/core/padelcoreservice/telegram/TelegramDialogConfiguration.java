package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.clubs.InternalClubReadPort;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.receipts.ReceiptData.Registration;
import com.padle.core.application.receipts.ReceiptRegistrations;
import com.padle.core.application.registration.PlayerEventOverview;
import com.padle.core.application.registration.PlayerParticipation.Review;
import com.padle.core.application.telegram.PlayerTelegramAccess;
import com.padle.core.application.telegram.LeagueTelegramLinks;
import com.padle.core.application.telegram.PlayerTelegramApi;
import com.padle.core.application.telegram.PlayerTelegramConnections;
import com.padle.core.application.telegram.PlayerTelegramDelivery;
import com.padle.core.application.telegram.PlayerTelegramDeliveryStore;
import com.padle.core.application.telegram.PlayerTelegramEventPayments;
import com.padle.core.application.telegram.PlayerTelegramOrganizerContact;
import com.padle.core.application.telegram.PlayerTelegramPaymentInstructions;
import com.padle.core.application.telegram.PlayerTelegramTariffs;
import com.padle.core.application.telegram.TelegramBooking;
import com.padle.core.application.telegram.TelegramMenuActions;
import com.padle.core.application.telegram.TelegramMenuSession;
import com.padle.core.application.telegram.TelegramNotifications;
import com.padle.core.application.telegram.TelegramOrganizerSummary;
import com.padle.core.application.telegram.TelegramParticipationData;
import com.padle.core.application.telegram.TelegramText;
import com.padle.core.integrations.telegram.PlayerTelegramBookingTracking;
import com.padle.core.integrations.telegram.PlayerTelegramBookings;
import com.padle.core.integrations.telegram.PlayerTelegramMenu;
import com.padle.core.integrations.telegram.TelegramReceiptButtons;
import com.padle.core.padelcoreservice.config.PlayerTelegramBookingProperties;
import com.padle.core.padelcoreservice.config.PlayerTelegramMenuProperties;
import com.padle.core.padelcoreservice.exception.AccountException;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.application.registration.TournamentRegistrationException;
import com.padle.core.padelcoreservice.service.DoubleTournamentRegistrationService;
import com.padle.core.padelcoreservice.service.PairTermsService;
import com.padle.core.padelcoreservice.service.PlayerEventsService;
import com.padle.core.padelcoreservice.service.TournamentParticipationService;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

@Configuration(proxyBeanMethods = false)
@Import({PlayerTelegramBookingTracking.class, TelegramOrganizerSummary.class})
class TelegramDialogConfiguration {
    @Bean
    static PlayerTelegramBookings playerTelegramBookings(TelegramBooking booking, PlayerTelegramTariffs tariffs,
            PlayerTelegramPaymentInstructions instructions, TelegramReceiptButtons receipts, PlayerTelegramBookingProperties properties,
            TelegramText text, PlayerTelegramDelivery delivery, PlayerTelegramApi api, PlayerTelegramBookingTracking tracking,
            @Value("${app.base-url:http://localhost:8080}") String baseUrl) {
        return new PlayerTelegramBookings(booking, tariffs, instructions, receipts, properties::allows, text, delivery,
                api, tracking, baseUrl, TelegramDialogConfiguration::commandFailure, TelegramDialogConfiguration::lookupFailure);
    }

    @Bean
    static PlayerTelegramMenu playerTelegramMenu(PlayerTelegramConnections connections, PlayerProfiles players, PlayerTelegramAccess access,
            PlayerEventsService events, TournamentParticipationService participation, PairTermsService terms,
            DoubleTournamentRegistrationService pairs, ReceiptRegistrations registrations, TelegramReceiptButtons receipts,
            TelegramText text, PlayerTelegramDelivery delivery, PlayerTelegramApi api, PlayerTelegramMenuProperties settings,
            PlayerTelegramOrganizerContact organizer, PlayerTelegramBookings bookings, PlayerTelegramTariffs tariffs,
            PlayerTelegramEventPayments payments, LeagueTelegramLinks leagueEntry, @Value("${app.base-url:http://localhost:8080}") String baseUrl) {
        var actions = new MenuActions(connections, events, participation, terms, pairs, registrations);
        return new PlayerTelegramMenu(actions, players, access, receipts, text, delivery, api, settings::enabled,
                settings::allows, organizer::url, bookings, tariffs, payments, baseUrl, TelegramDialogConfiguration::commandFailure, leagueEntry);
    }

    @Bean
    TelegramNotifications telegramNotifications(TelegramParticipationData data, InternalClubReadPort clubs,
            TelegramNotifications.Participation participation, PlayerTelegramConnections connections,
            PlayerTelegramDeliveryStore deliveries, TelegramText messages, PlayerTelegramDelivery delivery,
            PlayerTelegramAccess access, TelegramReceiptButtons receipts, PlayerTelegramMenuProperties menu,
            @Value("${app.base-url:http://localhost:8080}") String baseUrl) {
        return new TelegramNotifications(data, clubs, participation, connections, deliveries, messages,
                delivery, access, receipts::buttons, baseUrl, menu::allows);
    }

    private record MenuActions(PlayerTelegramConnections connections, PlayerEventsService events,
            TournamentParticipationService participation, PairTermsService terms, DoubleTournamentRegistrationService pairs,
            ReceiptRegistrations registrations) implements TelegramMenuActions {

        @Override
        public Optional<Long> linkedPlayer(long userId) {
            return connections.byUser(userId).filter(row -> row.enabled() && row.chatId() == userId)
                    .map(row -> row.playerId());
        }

        @Override
        public Optional<String> menuSession(long userId) {
            return connections.generation(userId).map(TelegramMenuSession::id);
        }

        @Override
        public List<Registration> receiptChoices(long playerId) {
            return registrations.choices(playerId);
        }

        @Override
        public PlayerEventOverview overview(long playerId) {
            return events.overview(playerId);
        }

        @Override
        public boolean hasActivePartner(long eventId, long playerId) {
            return terms.hasActivePartner(eventId, playerId);
        }

        @Override
        public boolean canReplaceCurrentPartner(long eventId, long playerId) {
            return pairs.canReplaceCurrentPartner(eventId, playerId);
        }

        @Override
        public Review confirm(UUID id, long playerId, long start) {
            return participation.confirmTelegram(id, playerId, start);
        }

        @Override
        public void decline(UUID id, long playerId, long start) {
            participation.declineTelegram(id, playerId, start);
        }

        @Override
        public void withdraw(long playerId, long id, long version, long start) {
            events.withdrawTelegram(playerId, id, version, start);
        }

        @Override
        public boolean declineClinic(long playerId, long id, long version, long start) {
            return events.declineClinicTelegram(playerId, id, version, start);
        }
    }

    private static boolean commandFailure(RuntimeException failure) {
        return lookupFailure(failure) || failure instanceof TournamentRegistrationException;
    }

    private static boolean lookupFailure(RuntimeException failure) {
        return failure instanceof AccountException || failure instanceof ResourceNotFoundException;
    }
}
