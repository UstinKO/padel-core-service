package com.padle.core.application.registration;

import com.padle.core.application.registration.CancellationHistory.ActorKind;
import com.padle.core.application.registration.CancellationHistory.Channel;
import com.padle.core.application.registration.CancellationHistory.Entry;
import com.padle.core.application.registration.CancellationHistory.Reason;
import com.padle.core.application.registration.CancellationHistory.Scope;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RegistrationCancellationHistory {
    void insert(Event event);

    void member(UUID eventId, Member member);

    List<Entry> forPlayer(long playerId, Collection<Long> tournamentIds);

    List<Entry> forManager(long tournamentId);

    void recordTelegramWithdrawal(long registrationId, long cancelledVersion, long playerId);

    List<TelegramDecline> telegramDeclines(long tournamentId, boolean includeLegacyClinicReplies);

    record TelegramDecline(long playerId, String name, OffsetDateTime respondedAt) {}

    List<RosterEntry> rosterHistory(long tournamentId);

    record RosterEntry(Long registrationId, Long playerId, Long partnerId, UUID bookingId,
                       LocalDateTime at, String actor, Long actorId, String reason) {}

    void saveReceipt(UUID eventId, ReceiptKey key, String body);

    Optional<String> receipt(ReceiptKey key);

    record Event(UUID id, long tournamentId, LocalDateTime cancelledAt, ActorKind actor, Long actorId,
                 Scope scope, Reason reason, Channel channel, String organizerComment) {
    }

    record Member(long registrationId, long version, long playerId, RegistrationStatus previousStatus,
                  LocalDateTime registrationDate, UUID pairBookingId, Long partnerId) {
    }

    record ReceiptKey(long registrationId, long version, long actorId, String digest) {
    }
}
