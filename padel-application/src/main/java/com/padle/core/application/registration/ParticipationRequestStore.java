package com.padle.core.application.registration;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Запросы участия для кабинета, регистрации и Telegram. */
public interface ParticipationRequestStore {
    Optional<Request> findById(UUID id);
    Optional<Long> findTournamentId(UUID id);
    Optional<Request> findCurrent(long registrationId);
    List<Request> findCurrent(Collection<Long> registrationIds);
    List<Request> findCurrentForActor(long actorId);
    List<Decline> organizerDeclines(long tournamentId);

    record Decline(long playerId, String name, OffsetDateTime respondedAt) {}

    /** Возвращает новый запрос только при открытии нового цикла. */
    Optional<UUID> open(long registrationId, Long delegateId, Trigger trigger, OffsetDateTime now);
    void close(long registrationId, OffsetDateTime now);
    void respond(UUID id, ParticipationStatus status, long actorId, OffsetDateTime now);

    enum Trigger { RESERVE, REPLACEMENT, ORGANIZER }

    record Request(UUID id, long registrationId, long registrationVersion, Long delegatePlayerId, Trigger trigger,
                   ParticipationStatus status, OffsetDateTime expiresAt, OffsetDateTime supersededAt) {
        public boolean sameCycle(long version, boolean cancelled) {
            return supersededAt == null && (registrationVersion == version
                    || status == ParticipationStatus.DECLINED && cancelled && registrationVersion + 1 == version);
        }

        public boolean canActFor(long participantId, boolean guest, long actorId) {
            return guest ? Objects.equals(delegatePlayerId, actorId) : participantId == actorId;
        }
    }
}
