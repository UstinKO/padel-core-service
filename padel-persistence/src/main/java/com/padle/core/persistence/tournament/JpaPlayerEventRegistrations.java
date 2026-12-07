package com.padle.core.persistence.tournament;

import com.padle.core.application.registration.PlayerEventRegistrations;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class JpaPlayerEventRegistrations implements PlayerEventRegistrations {

    private final TournamentRegistrationRepository registrations;
    private final TournamentRepository tournaments;
    private final PaymentRepository payments;
    private final PlayerEventRegistrationMapper mapper;

    @Override
    public List<Registration> forPlayer(long playerId) {
        return registrations.findForPlayerEvents(playerId).stream().map(mapper::registration).toList();
    }

    @Override
    public List<ActivePayment> activePayments(Collection<Long> registrationIds) {
        return payments.findActiveForRegistrations(registrationIds).stream().map(mapper::activePayment).toList();
    }

    @Override
    public Optional<ReviewRegistration> findForReview(long registrationId) {
        return registrations.findById(registrationId).map(mapper::reviewRegistration);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Registration> lockOwned(long playerId, long registrationId) {
        return registrations.findOwnedEventId(registrationId, playerId)
                .flatMap(tournaments::lockById)
                .flatMap(event -> registrations.findByTournamentIdAndPlayerId(event.getId(), playerId))
                .filter(row -> row.getId().equals(registrationId))
                .map(mapper::registration);
    }

    @Override
    public boolean hasActivePairPartner(long tournamentId, long registrationId) {
        var registration = registrations.getReferenceById(registrationId);
        return Boolean.TRUE.equals(registration.getIsDoubleRegistration())
                && registrations.findByTournamentId(tournamentId).stream()
                        .anyMatch(row -> row.isActivePartnerOf(registration));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void updateContactVisibility(long registrationId, boolean shareContacts) {
        registrations.getReferenceById(registrationId).setShareContacts(shareContacts);
    }
}
