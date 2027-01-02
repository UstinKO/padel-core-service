package com.padle.core.application.registration;

import com.padle.core.application.registration.Payments.Details;
import com.padle.core.application.registration.Payments.Entry;
import com.padle.core.application.tournament.TournamentCardStore;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;

@RequiredArgsConstructor
public class PlayerPayments {
    public static final class Missing extends RuntimeException {
        public Missing(String message) { super(message); }
    }

    private final Payments payments;
    private final PairRegistrations registrations;
    private final TournamentCardStore tournaments;

    @Transactional
    public Entry createPayment(Long registrationId, BigDecimal amount,
                                    PaymentMethod method, Long createdBy) {
        var row = registrations.find(registrationId)
                .orElseThrow(() -> new Missing("Registration not found"));
        tournaments.lock(row.getTournament().id());
        var details = Details.builder().amount(amount).currency(defaultCurrency(row)).status(PaymentStatus.PENDING)
                .paymentMethod(method).build();
        var payment = payments.create(registrationId, row.getPairBookingId(), createdBy, details);
        return payment;
    }

    @Transactional
    public Entry confirmPayment(Long paymentId, String transactionId, String provider) {
        var payment = paymentForUpdate(paymentId);
        var details = payment.details().toBuilder().status(PaymentStatus.PAID).paymentDate(LocalDateTime.now())
                .transactionId(transactionId).paymentProvider(provider).build();
        return payments.update(paymentId, details);
    }

    @Transactional
    public Entry markAsFailed(Long paymentId, String errorMessage) {
        var payment = paymentForUpdate(paymentId);
        var details = payment.details().toBuilder().status(PaymentStatus.FAILED).notes(errorMessage).build();
        return payments.update(paymentId, details);
    }

    @Transactional
    public Entry refundPayment(Long paymentId, String reason, Long updatedBy) {
        var payment = paymentForUpdate(paymentId);
        if (payment.details().status() != PaymentStatus.PAID) {
            throw new IllegalStateException("Cannot refund non-paid payment");
        }
        String notes = Optional.ofNullable(payment.details().notes()).map(value -> value + "\n").orElse("")
                + "Refund: " + reason;
        var details = payment.details().toBuilder().status(PaymentStatus.REFUNDED).notes(notes).build();
        return payments.update(paymentId, details);
    }

    private Entry paymentForUpdate(long paymentId) {
        var payment = payments.find(paymentId).orElseThrow(() -> new Missing("Payment not found"));
        if (payment.pairBookingId() != null) {
            tournaments.lock(payment.tournamentId());
        }
        return payment;
    }

    @Transactional
    public Entry registerOfflinePayment(Long registrationId, BigDecimal amount,
                                             PaymentMethod method, String notes, Long createdBy) {

        Entry payment = createPayment(registrationId, amount, method, createdBy);

        // Сразу подтверждаем офлайн платеж
        return confirmPayment(payment.id(), "OFFLINE_" + System.currentTimeMillis(), "MANUAL");
    }


    public static String defaultCurrency(PairRegistration row) {
        return row.hasAcceptedPairTerms() ? row.getTerms().currency() : "ARS";
    }

}
