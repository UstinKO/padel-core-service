package com.padle.core.persistence.tournament;

import com.padle.core.application.registration.Payments;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
class JpaPayments implements Payments {
    private final PaymentRepository payments;
    private final TournamentRegistrationRepository registrations;
    private final PaymentStorageMapper mapper;

    @Override
    public Optional<Entry> find(long id) {
        return payments.findById(id).map(mapper::toEntry);
    }

    @Override
    public Optional<Long> idForTransaction(String transactionId) {
        return payments.findByTransactionId(transactionId).map(Payment::getId);
    }

    @Override
    public List<Entry> forRegistration(long registrationId) {
        return entries(payments.findByRegistrationId(registrationId));
    }

    @Override
    public List<Entry> forTournament(long tournamentId) {
        return entries(payments.findByTournamentId(tournamentId));
    }

    @Override
    public List<Entry> forPlayer(long playerId) {
        return entries(payments.findByPlayerId(playerId));
    }

    @Override
    public List<Entry> forBooking(UUID bookingId) {
        return entries(payments.findByPairBookingId(bookingId));
    }

    @Override
    public BigDecimal totalPaid(long tournamentId) {
        return payments.getTotalPaidByTournament(tournamentId);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Entry create(long registrationId, UUID bookingId, Long createdBy, Details details) {
        var payment = Payment.builder().registration(registrations.getReferenceById(registrationId))
                .pairBookingId(bookingId).createdBy(createdBy).build();
        return save(payment, details);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Entry update(long id, Details details) {
        return save(payments.getReferenceById(id), details);
    }

    private Entry save(Payment payment, Details details) {
        mapper.apply(details, payment);
        return mapper.toEntry(payments.save(payment));
    }

    private List<Entry> entries(List<Payment> rows) {
        return rows.stream().map(mapper::toEntry).toList();
    }
}
