package com.padle.core.persistence.registration;

import com.padle.core.application.registration.PartnerActionTokens;
import com.padle.core.application.registration.SoloRegistrationReminders;
import com.padle.core.persistence.tournament.TournamentRegistration;
import com.padle.core.persistence.tournament.TournamentRegistrationRepository;
import com.padle.core.persistence.tournament.TournamentRepository;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class JpaSoloRegistrationReminders implements SoloRegistrationReminders {
    private final TournamentRegistrationRepository registrations;
    private final TournamentRepository tournaments;
    private final EntityManager entities;
    private final SoloReminderMapper mapper;

    @Override
    public List<Candidate> partnerDataCandidates(LocalDate tournamentDay) {
        return registrations.findSoloAddLaterForReminder(tournamentDay, tournamentDay.plusDays(1))
                .stream().map(mapper::candidate).toList();
    }

    @Override
    public List<Candidate> finalCandidates(LocalDateTime now) {
        var until = now.plusHours(3);
        return registrations.findReserveWithoutPartnerPendingFinalReminder(now.toLocalDate(), until.toLocalDate())
                .stream().filter(row -> {
                    var start = row.getTournament().getFechaHoraInicioCompleta();
                    return !start.isBefore(now) && !start.isAfter(until);
                }).map(mapper::candidate).toList();
    }

    @Override
    public Optional<PartnerData> lockForPartnerData(Candidate candidate) {
        return lockPending(candidate).filter(row -> !Boolean.TRUE.equals(row.getSoloReminderSent()))
                .map(mapper::partnerData);
    }

    @Override
    public Optional<FinalReminder> lockForFinal(Candidate candidate) {
        return lockPending(candidate).filter(row -> !Boolean.TRUE.equals(row.getFinalReminderSent()))
                .map(row -> {
                    if (row.getPartnerActionToken() == null) {
                        row.setPartnerActionToken(PartnerActionTokens.generate());
                    }
                    return mapper.finalReminder(row);
                });
    }

    private Optional<TournamentRegistration> lockPending(Candidate candidate) {
        tournaments.lockById(candidate.tournamentId()).orElseThrow();
        var row = entities.getReference(TournamentRegistration.class, candidate.registrationId());
        entities.refresh(row);
        return Optional.of(row).filter(TournamentRegistration::isPairableSolo);
    }

    @Override
    public void markPartnerDataSent(long registrationId) {
        entities.getReference(TournamentRegistration.class, registrationId).setSoloReminderSent(true);
    }

    @Override
    public void markFinalSent(long registrationId) {
        entities.getReference(TournamentRegistration.class, registrationId).setFinalReminderSent(true);
    }
}
