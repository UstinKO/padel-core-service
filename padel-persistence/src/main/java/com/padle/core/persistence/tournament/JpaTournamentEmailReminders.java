package com.padle.core.persistence.tournament;

import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.TournamentEmailReminders;
import com.padle.core.application.tournament.TournamentType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

@Repository
@RequiredArgsConstructor
public class JpaTournamentEmailReminders implements TournamentEmailReminders {
    private static final Set<TournamentType> INDIVIDUAL_TYPES =
            EnumSet.of(TournamentType.AMERICANO, TournamentType.KING_OF_COURT, TournamentType.CANCHA_ABIERTA);

    private final TournamentRepository tournaments;
    private final TournamentRegistrationRepository registrations;
    private final TournamentEmailReminderMapper mapper;

    @Override
    public List<Candidate> individualCandidates(LocalDateTime startInclusive, LocalDateTime endExclusive) {
        return candidates(startInclusive, endExclusive,
                event -> INDIVIDUAL_TYPES.contains(event.getTipo()) && event.getStartReminderSentAt() == null);
    }

    @Override
    public List<Candidate> pairCandidates(LocalDateTime startInclusive, LocalDateTime endExclusive) {
        return candidates(startInclusive, endExclusive,
                event -> event.getModalidad() == Modalidad.DOBLES && event.getPairReminderSentAt() == null);
    }

    private List<Candidate> candidates(LocalDateTime startInclusive, LocalDateTime endExclusive,
                                       Predicate<Tournament> pending) {
        var dates = Stream.of(startInclusive.toLocalDate(), endExclusive.toLocalDate()).distinct().toList();
        return tournaments.findByFechaInicioInAndActive(dates).stream()
                .filter(pending)
                .filter(event -> {
                    var start = event.getFechaHoraInicioCompleta();
                    return !start.isBefore(startInclusive) && start.isBefore(endExclusive);
                })
                .map(mapper::candidate)
                .toList();
    }

    @Override
    public List<Recipient> confirmedRecipients(long tournamentId) {
        return registrations.findByTournamentIdAndStatus(tournamentId, RegistrationStatus.CONFIRMED)
                .stream().map(mapper::recipient).toList();
    }

    @Override
    public void markIndividualSent(long tournamentId, LocalDateTime sentAt) {
        tournaments.getReferenceById(tournamentId).setStartReminderSentAt(sentAt);
    }

    @Override
    public void markPairSent(long tournamentId, LocalDateTime sentAt) {
        tournaments.getReferenceById(tournamentId).setPairReminderSentAt(sentAt);
    }
}
