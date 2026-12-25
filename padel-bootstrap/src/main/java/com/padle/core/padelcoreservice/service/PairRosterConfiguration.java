package com.padle.core.padelcoreservice.service;

import com.padle.core.application.clubs.InternalClubReadPort;
import com.padle.core.application.registration.PairBookingTerms;
import com.padle.core.application.registration.PairMembershipCommand;
import com.padle.core.application.registration.PairRegistration;
import com.padle.core.application.registration.PairRegistrationCommand;
import com.padle.core.application.registration.PairRegistrations;
import com.padle.core.application.registration.PairRosterChanges;
import com.padle.core.application.registration.ParticipationReserveRequests;
import com.padle.core.application.registration.ParticipationRequestStore.Trigger;
import com.padle.core.application.registration.RegistrationCancellations;
import com.padle.core.application.registration.TournamentRegistrations;
import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.integrations.email.PairRosterMail;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.util.AfterCommit;
import com.padle.core.web.registration.IndividualRegistrations;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.i18n.LocaleContextHolder;

@Configuration(proxyBeanMethods = false)
class PairRosterConfiguration {
    @Bean
    PairRosterMail pairRosterMail(EmailService email, InternalClubReadPort clubs, @Value("${app.base-url:http://localhost:8080}") String baseUrl) {
        return new PairRosterMail(email, clubs, (row, event, kind) -> {
            var snapshot = row.view();
            GuestPartnerNotice.forward(email, snapshot.player(), snapshot.partner(), snapshot.pairBookedBy(),
                    snapshot.mainPlayerId(), event, kind);
        }, AfterCommit::run, baseUrl);
    }

    @Bean
    PairRosterChanges pairRosterChanges(RegistrationCancellations cancellations, PairRegistrations pairs,
            PairBookingTerms terms, TournamentRegistrations registrations, TournamentCardStore cards,
            PairMembershipCommand membership, PairRegistrationCommand commands, PairRosterMail mail,
            ParticipationReserveRequests requests, IndividualRegistrations individual, MessageSource messages) {
        return new PairRosterChanges(cancellations, pairs, terms, registrations, cards, membership, commands,
                new PairRosterChanges.Effects() {
                    @Override public void cancelled(PairRegistration row, TournamentCard event, String reason, PairBookingTerms.Cancellation quote) {
                        mail.cancelled(row, event, reason, quote);
                    }
                    @Override public void promoted(PairRegistration row, TournamentCard event) {
                        mail.promoted(row, event);
                    }
                    @Override public void movedToReserve(PairRegistration row, TournamentCard event) {
                        mail.movedToReserve(row, event);
                    }
                    @Override public void promoteIndividual(TournamentCard event) { individual.promote(event); }
                    @Override public boolean openReserveRequest(long registrationId) {
                        requests.open(registrationId, Trigger.RESERVE);
                        return requests.sendsResponseEmail();
                    }
                    @Override public void closeRequest(long registrationId) { requests.close(registrationId); }
                    @Override public String message(String key) {
                        return messages.getMessage(key, null, LocaleContextHolder.getLocale());
                    }
                    @Override public RuntimeException reserveError(String key) { return new InvalidStateException(message(key)); }
                    @Override public RuntimeException notFound(String message) { return new ResourceNotFoundException(message); }
                });
    }
}
