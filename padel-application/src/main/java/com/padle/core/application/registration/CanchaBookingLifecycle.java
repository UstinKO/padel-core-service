package com.padle.core.application.registration;

import com.padle.core.application.registration.CanchaBookingPricing.Action;
import com.padle.core.application.registration.CanchaBookingPricing.Channel;
import com.padle.core.application.registration.CanchaBookingPricing.Price;
import com.padle.core.application.registration.CanchaBookingPricing.Problem;
import com.padle.core.application.registration.CanchaBookingPricing.Quote;
import com.padle.core.application.registration.CanchaBookingPricing.Rejected;
import com.padle.core.application.registration.CanchaBookingStore.Cycle;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/** Цена и журнал меняются только вместе с действующим сценарием состава. */
@Transactional(readOnly = true)
public class CanchaBookingLifecycle {
    private final CanchaBookingStore store;
    private final Clock clock;

    public CanchaBookingLifecycle(CanchaBookingStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    public record Event(long id, Instant startsAt, BigDecimal standardAmount, String currency, int durationMinutes) { }
    public record Registration(long id, long version, long playerId, RegistrationStatus status) { }
    public record Prepared(Price price, Instant registeredAt) { }

    public Quote review(Event event, String tariffCode, Channel channel) {
        return review(event, tariffCode, channel, 0);
    }

    public Quote review(Event event, String tariffCode, Channel channel, long playerId) {
        var now = clock.instant();
        return new Quote(event.id(), channel, price(event, tariffCode, channel, playerId, now, true), now);
    }

    public Prepared prepare(Event event, Quote accepted, Channel channel) {
        return prepare(event, accepted, channel, 0);
    }

    public Prepared prepare(Event event, Quote accepted, Channel channel, long playerId) {
        var now = clock.instant();
        boolean configured = store.configuration(event.id(), playerId, channel).isPresent();
        if ((configured || accepted != null) && !now.isBefore(event.startsAt())) {
            throw new Rejected(Problem.UNAVAILABLE);
        }
        if (accepted != null && (accepted.eventId() != event.id() || accepted.channel() != channel)) {
            throw new Rejected(Problem.PRICE_CHANGED);
        }
        if (accepted == null && configured) {
            throw new Rejected(Problem.SELECTION_REQUIRED);
        }
        String code = accepted == null ? CanchaBookingPricing.STANDARD : accepted.price().tariffCode();
        var current = price(event, code, channel, playerId, now, true);
        if (accepted != null) {
            accepted.requireCurrent(current, now);
        }
        return new Prepared(current, now);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void registered(Event event, Registration registration, Channel channel, Prepared prepared) {
        var fixedAt = registration.status() == RegistrationStatus.CONFIRMED ? prepared.registeredAt() : null;
        store.create(new Cycle(registration.id(), registration.version(), event.id(), registration.playerId(),
                prepared.registeredAt(), event.startsAt(), channel, registration.status(), prepared.price(), fixedAt, null),
                Action.REGISTERED, prepared.registeredAt());
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void promoted(Event event, Registration registration) {
        var now = clock.instant();
        var cycle = observed(event, registration, now);
        if (cycle.fixedAt() == null) {
            var current = price(event, cycle.price().tariffCode(), cycle.channel(), cycle.playerId(), now, false);
            store.fix(registration.id(), registration.version(), current, now);
        }
        store.place(registration.id(), registration.version(), RegistrationStatus.CONFIRMED, Action.PROMOTED, now);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void movedToReserve(Event event, Registration registration) {
        var now = clock.instant();
        observed(event, registration, now);
        store.place(registration.id(), registration.version(), RegistrationStatus.WAITLIST, Action.MOVED_TO_RESERVE, now);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void cancelled(long registrationId, long version, UUID cancellationEventId) {
        store.cancel(registrationId, version, cancellationEventId, clock.instant());
    }

    private Cycle observed(Event event, Registration registration, Instant now) {
        return store.cycle(registration.id(), registration.version()).orElseGet(() -> {
            var initial = CanchaBookingPricing.standard(event.standardAmount(), event.currency(), event.durationMinutes());
            var cycle = new Cycle(registration.id(), registration.version(), event.id(), registration.playerId(),
                    null, event.startsAt(), Channel.UNKNOWN, registration.status(), initial, null, null);
            store.create(cycle, Action.OBSERVED, now);
            return cycle;
        });
    }

    private Price price(Event event, String code, Channel channel, long playerId, Instant now, boolean newRegistration) {
        if (CanchaBookingPricing.STANDARD.equals(code) && !newRegistration) {
            return CanchaBookingPricing.standard(event.standardAmount(), event.currency(), event.durationMinutes());
        }
        return store.configuration(event.id(), playerId, channel)
                .map(configuration -> CanchaBookingPricing.calculate(configuration, code, channel, event.startsAt(), now, newRegistration))
                .orElseGet(() -> {
                    if (!CanchaBookingPricing.STANDARD.equals(code)) {
                        throw new Rejected(Problem.UNAVAILABLE);
                    }
                    return CanchaBookingPricing.standard(event.standardAmount(), event.currency(), event.durationMinutes());
                });
    }
}
