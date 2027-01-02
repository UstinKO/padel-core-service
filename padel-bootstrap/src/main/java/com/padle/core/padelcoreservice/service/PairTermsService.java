package com.padle.core.padelcoreservice.service;

import com.padle.core.application.registration.PairBookingTerms;
import com.padle.core.application.registration.PairRegistrations;
import com.padle.core.application.registration.PairSettlements;
import com.padle.core.application.registration.Payments;
import com.padle.core.application.tournament.TournamentCardStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** Связывает условия парной записи с почтовой доставкой и ответами действующих клиентов. */
@Service
public class PairTermsService extends PairBookingTerms {
    public PairTermsService(TournamentCardStore tournaments, PairRegistrations registrations, Payments payments,
                            PairSettlements ledger, TournamentNotificationService notifications,
                            @Value("${app.pair-terms.enabled:false}") boolean enabled) {
        super(tournaments, registrations, payments, ledger, notifications::sendPairTermsNotice, new Failures() {
            @Override
            public RuntimeException notFound() {
                return new ResponseStatusException(HttpStatus.NOT_FOUND);
            }

            @Override
            public RuntimeException conflict(String code) {
                return new ResponseStatusException(HttpStatus.CONFLICT, code);
            }
        }, enabled);
    }
}
