package com.padle.core.application.registration;

import com.padle.core.application.tournament.GenderFormat;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PlayerEventRegistrations {

    List<Registration> forPlayer(long playerId);

    List<ActivePayment> activePayments(Collection<Long> registrationIds);

    Optional<ReviewRegistration> findForReview(long registrationId);

    Optional<Registration> lockOwned(long playerId, long registrationId);

    boolean hasActivePairPartner(long tournamentId, long registrationId);

    void updateContactVisibility(long registrationId, boolean shareContacts);

    record Event(Long id, Long clubId, String nombre, TournamentType tipo, TournamentStatus estado,
                 Modalidad modalidad, GenderFormat generoFormato, Nivel categoriaNivel, LocalDate fechaInicio,
                 LocalTime horaInicio, String timeZone, Boolean isActive, LocalDateTime effectiveDeadlineCancelacion) {}

    record Registration(Long id, Event tournament, Long cancellationVersion, RegistrationStatus status,
                        Boolean isActive, Boolean isDoubleRegistration, String partnerName, String partnerFirstName,
                        String partnerLastName, LocalDateTime queueTime, Integer waitlistPosition,
                        boolean replacementNeeded, boolean replacementSearch, Boolean shareContacts,
                        UUID pairBookingId, boolean acceptedTerms) {}

    record ReviewRegistration(Long id, Event tournament, Long cancellationVersion, RegistrationStatus status,
                              Boolean isActive, boolean acceptedTerms, Long playerId, String playerName,
                              boolean guestAccount, Boolean testTournament) {}

    record ActivePayment(Long registrationId, UUID pairBookingId, String notes, PaymentStatus status) {}
}
