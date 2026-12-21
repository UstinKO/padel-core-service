package com.padle.core.padelcoreservice.config;

import com.padle.core.application.receipts.ReceiptReview;
import com.padle.core.application.receipts.ReceiptStorage;
import com.padle.core.application.registration.ManualPaymentCommands;
import com.padle.core.application.registration.PairRegistrations;
import com.padle.core.application.registration.Payments;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.padelcoreservice.receipts.ReceiptRegistrations;
import com.padle.core.padelcoreservice.service.americano.TeamPlayoffService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class AdministrativePaymentsConfiguration {
    @Bean
    ManualPaymentCommands manualPaymentCommands(Payments payments, PairRegistrations registrations,
                                                TournamentCardStore tournaments, TeamPlayoffService teamPlayoff) {
        return new ManualPaymentCommands(payments, registrations, tournaments, teamPlayoff::syncPaymentStatusForTournament);
    }

    @Bean
    ReceiptReview receiptReview(ReceiptStorage storage, ReceiptRegistrations registrations, ManualPaymentCommands payments) {
        return new ReceiptReview(storage, registrations, payments);
    }
}
