package com.padle.core.web.player;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Optional;

public interface PairTermsActions {
    Optional<Offer> offer(long tournamentId, long playerId);

    BookingTerms bookingTerms(long tournamentId, long playerId);

    BookingTerms accept(long tournamentId, long playerId, String token);

    Cancellation cancellation(long tournamentId, long playerId);

    Cancellation cancel(long tournamentId, long playerId, String token);

    void replaceSelf(long tournamentId, long playerId, Candidate candidate);

    void replacePartner(long tournamentId, long playerId, long currentPartnerId, Candidate candidate);

    record Offer(String token, int version, String eventName,
                 @JsonFormat(shape = JsonFormat.Shape.STRING) OffsetDateTime startsAt,
                 @JsonFormat(shape = JsonFormat.Shape.STRING) OffsetDateTime freeUntil,
                 BigDecimal pricePerPlayer, BigDecimal pairPrice, BigDecimal lateObligation,
                 String currency, String category, String regulationUrl) {}

    record Cancellation(String token, boolean legacy, boolean late, boolean canLeave, boolean canReplace,
                        @JsonFormat(shape = JsonFormat.Shape.STRING) OffsetDateTime freeUntil,
                        String currency, BigDecimal obligation, BigDecimal alreadyPaid, BigDecimal remainingDue,
                        BigDecimal refundable, String paymentInstructions, String organizerContact) {}

    record BookingTerms(Offer terms, boolean canAccept, boolean accepted) {}

    record Candidate(String nombre, String apellido, String telefono, Long existingUserId) {}
}
