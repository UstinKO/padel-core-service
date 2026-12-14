package com.padle.core.application.registration;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** Оплаты, связанные с составом турнира. Изменения входят в транзакцию команды состава. */
public interface SoloRosterPayments {
    List<Payment> forRegistration(long registrationId);

    List<Payment> forTournament(long tournamentId);

    void setBooking(List<Long> paymentIds, UUID booking);

    record Payment(Long id, Long registrationId, BigDecimal amount, String currency, PaymentStatus status,
                   PaymentMethod method, String transactionId, String notes, Boolean active, UUID pairBookingId,
                   LocalDateTime updatedAt) {}
}
