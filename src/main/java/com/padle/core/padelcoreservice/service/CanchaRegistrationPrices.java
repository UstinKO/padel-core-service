package com.padle.core.padelcoreservice.service;

import com.padle.core.application.registration.CanchaBookingLifecycle;
import com.padle.core.application.registration.CanchaBookingLifecycle.Event;
import com.padle.core.application.registration.CanchaBookingLifecycle.Prepared;
import com.padle.core.application.registration.CanchaBookingLifecycle.Registration;
import com.padle.core.application.registration.CanchaBookingPricing.Channel;
import com.padle.core.application.registration.CanchaBookingPricing.Quote;
import com.padle.core.application.registration.CanchaBookingPricing.Rejected;
import com.padle.core.application.registration.TournamentRegistrations.View;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.padelcoreservice.exception.TournamentRegistrationException;
import com.padle.core.padelcoreservice.service.calendar.EventSchedule;
import lombok.RequiredArgsConstructor;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;

import java.util.Objects;
import java.util.Optional;

@Service
@RequiredArgsConstructor
class CanchaRegistrationPrices {
    private final CanchaBookingLifecycle pricing;
    private final MessageSource messages;

    Optional<Prepared> prepare(TournamentCard event, Quote quote, Channel channel) {
        if (!supported(event)) {
            if (quote != null) {
                throw new TournamentRegistrationException(text("registration.pricing.unavailable"));
            }
            return Optional.empty();
        }
        try {
            return Optional.of(pricing.prepare(event(event), quote, channel));
        } catch (Rejected rejected) {
            String key = switch (rejected.problem()) {
                case SELECTION_REQUIRED -> "registration.pricing.selectionRequired";
                case PRICE_CHANGED -> "registration.pricing.changed";
                case UNAVAILABLE -> "registration.pricing.unavailable";
            };
            throw new TournamentRegistrationException(text(key));
        }
    }

    void registered(TournamentCard event, View row, Channel channel, Optional<Prepared> prepared) {
        prepared.ifPresent(price -> pricing.registered(event(event), registration(event, row), channel, price));
    }

    void promoted(TournamentCard event, View row) {
        if (supported(event)) {
            pricing.promoted(event(event), registration(event, row));
        }
    }

    void movedToReserve(TournamentCard event, View row) {
        if (supported(event)) {
            pricing.movedToReserve(event(event), registration(event, row));
        }
    }

    private boolean supported(TournamentCard event) {
        return event.fields().tipo() == TournamentType.CANCHA_ABIERTA && event.fields().modalidad() != Modalidad.DOBLES;
    }

    static Event event(TournamentCard event) {
        var fields = event.fields();
        return new Event(event.id(), EventSchedule.start(fields.fechaInicio(), fields.horaInicio(), fields.timeZone()).toInstant(),
                fields.precio(), Objects.requireNonNullElse(fields.moneda(), "ARS"),
                Objects.requireNonNullElse(fields.durationMinutes(), 0));
    }

    private Registration registration(TournamentCard event, View row) {
        return new Registration(row.id(), row.cancellationVersion(), row.player().id(),
                row.registrationDate().atZone(EventSchedule.zone(event.fields().timeZone())).toInstant(), row.status());
    }

    private String text(String key) { return messages.getMessage(key, null, LocaleContextHolder.getLocale()); }
}
