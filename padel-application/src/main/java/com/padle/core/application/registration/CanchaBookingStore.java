package com.padle.core.application.registration;

import com.padle.core.application.registration.CanchaBookingPricing.Action;
import com.padle.core.application.registration.CanchaBookingPricing.Channel;
import com.padle.core.application.registration.CanchaBookingPricing.Configuration;
import com.padle.core.application.registration.CanchaBookingPricing.Price;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Хранение цены и истории цикла в транзакции изменения состава. */
public interface CanchaBookingStore {
    Optional<Configuration> configuration(long eventId);
    Optional<Configuration> configuration(long eventId, long playerId, Channel channel);
    Optional<Configuration> settings(long eventId);
    void publishPilot(long eventId, long expectedRevision, long playerId, long actorId, Instant at);
    void configure(long eventId, long expectedRevision, Configuration configuration, long actorId, Instant at);
    void saveDraft(long eventId, long expectedRevision, Configuration configuration, long actorId, Instant at);
    Optional<Cycle> cycle(long registrationId, long version);
    void create(Cycle cycle, Action action, Instant at);
    void place(long registrationId, long version, RegistrationStatus status, Action action, Instant at);
    void fix(long registrationId, long version, Price price, Instant at);
    void cancel(long registrationId, long version, UUID cancellationEventId, Instant at);
    List<Cycle> cycles(long eventId);
    List<Cycle> activeCyclesForPlayer(long playerId);
    List<Entry> history(long eventId);

    record Cycle(long registrationId, long version, long eventId, long playerId, Instant registeredAt,
                 Instant startsAt, Channel channel, RegistrationStatus status, Price price,
                 Instant fixedAt, Instant cancelledAt) { }

    record Entry(long id, long registrationId, long version, Action action, Instant occurredAt, Instant startsAt,
                 RegistrationStatus status, Price price, UUID cancellationEventId) { }
}
