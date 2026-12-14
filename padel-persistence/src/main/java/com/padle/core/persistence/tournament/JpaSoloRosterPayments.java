package com.padle.core.persistence.tournament;

import com.padle.core.application.registration.SoloRosterPayments;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
class JpaSoloRosterPayments implements SoloRosterPayments {
    private final PaymentRepository payments;
    private final SoloRosterPaymentMapper mapper;

    @Override
    public List<Payment> forRegistration(long registrationId) {
        return payments.findByRegistrationId(registrationId).stream().map(mapper::snapshot).toList();
    }

    @Override
    public List<Payment> forTournament(long tournamentId) {
        return payments.findByTournamentId(tournamentId).stream().map(mapper::snapshot).toList();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void setBooking(List<Long> paymentIds, UUID booking) {
        paymentIds.forEach(id -> payments.getReferenceById(id).setPairBookingId(booking));
    }
}
