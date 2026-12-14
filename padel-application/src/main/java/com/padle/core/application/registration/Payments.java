package com.padle.core.application.registration;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Платежи, их привязка к циклу регистрации и запись в текущей транзакции. */
public interface Payments {
    Optional<Entry> find(long id);

    Optional<Long> idForTransaction(String transactionId);

    List<Entry> forRegistration(long registrationId);

    List<Entry> forTournament(long tournamentId);

    List<Entry> forPlayer(long playerId);

    List<Entry> forBooking(UUID bookingId);

    BigDecimal totalPaid(long tournamentId);

    Entry create(long registrationId, UUID bookingId, Long createdBy, Details details);

    Entry update(long id, Details details);

    record Entry(Long id, Long registrationId, Long tournamentId, String playerName, String tournamentName,
                 UUID pairBookingId, Boolean active, LocalDateTime createdAt, Details details) {}

    @Builder(toBuilder = true)
    record Details(BigDecimal amount, String currency, PaymentStatus status, PaymentMethod paymentMethod,
                   LocalDateTime paymentDate, String transactionId, String paymentProvider, String notes) {}
}
