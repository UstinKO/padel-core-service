package com.padle.core.application.receipts;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.TournamentStatus;

public final class ReceiptData {
    private ReceiptData() {}
    public enum State { PENDING, ACCEPTED, REJECTED }
    public record Receipt(UUID id, long registrationId, long registrationVersion, long playerId,
                          String playerName, String eventName, String contentType, State state,
                          OffsetDateTime createdAt, OffsetDateTime reviewedAt, String rejectionReason,
                          Long paymentId, boolean currentCycle) {}
    public record Target(long registrationId, long version) {}
    public record Upload(UUID id, long playerId, long chatId, String fileId, UUID receiptId, boolean expired,
                         Optional<Target> target) {
        public Upload(UUID id, long playerId, long chatId, String fileId, UUID receiptId, boolean expired) {
            this(id, playerId, chatId, fileId, receiptId, expired, Optional.empty());
        }
    }
    public record File(String contentType, byte[] content) {}
    public record RegistrationRef(long id, long version, long playerId, long tournamentId) {}
    public record Player(long id, Locale locale, boolean active, boolean guest) {}
    public record Registration(long id, long version, long playerId, long tournamentId, String eventName,
                               LocalDateTime start, boolean playerActive, boolean guest, boolean active,
                               RegistrationStatus status, boolean tournamentActive, TournamentStatus tournamentStatus,
                               String timeZone, Integer durationMinutes, String duration) {}
}
