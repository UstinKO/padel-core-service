package com.padle.core.padelcoreservice.service;

import com.padle.core.application.registration.PlayerParticipation;
import com.padle.core.application.registration.PlayerParticipation.RequestSummary;
import com.padle.core.application.registration.PlayerParticipation.Review;
import com.padle.core.application.registration.TournamentParticipation;
import com.padle.core.padelcoreservice.dto.ParticipationDtos.Decision;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.web.player.OrganizerParticipationReader.Status;
import com.padle.core.web.player.ParticipationFailures;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/** Связывает доступ организатора и действующий контракт решений с прикладной транзакцией. */
@Service
@RequiredArgsConstructor
public class TournamentParticipationService {
    private final TournamentParticipation participation;
    private final TournamentAccessService access;

    public List<RequestSummary> list(long actorId) {
        return ParticipationFailures.inWeb(() -> participation.list(actorId));
    }

    @Transactional(readOnly = true)
    public List<Status> organizerStatus(long tournamentId, Owner owner) {
        access.assertCanManageTournament(owner, tournamentId);
        return ParticipationFailures.inWeb(() -> participation.organizerStatus(tournamentId)).stream()
                .map(item -> new Status(item.registrationId(), item.playerId(), item.playerName(),
                        item.participationStatus(), item.replacementNeeded())).toList();
    }

    public Review review(UUID id, long actorId, boolean fromEmail) {
        return ParticipationFailures.inWeb(() -> participation.review(id, actorId, fromEmail));
    }

    public Review answer(UUID id, long actorId, Decision decision, boolean fromEmail) {
        var command = decision == Decision.CONFIRM ? PlayerParticipation.Decision.CONFIRM : PlayerParticipation.Decision.DECLINE;
        return ParticipationFailures.inWeb(() -> participation.answer(id, actorId, command, fromEmail));
    }

    public Review confirmTelegram(UUID id, long actorId, long expectedStart) {
        return ParticipationFailures.inWeb(() -> participation.confirmTelegram(id, actorId, expectedStart));
    }

    public void declineTelegram(UUID id, long actorId, long expectedStart) {
        ParticipationFailures.inWeb(() -> participation.declineTelegram(id, actorId, expectedStart));
    }

    public void setReplacementSearch(long tournamentId, long actorId, boolean enabled) {
        ParticipationFailures.inWeb(() -> participation.setReplacementSearch(tournamentId, actorId, enabled));
    }

    static Instant startsAt(LocalDate date, LocalTime time, String zone) {
        return TournamentParticipation.startsAt(date, time, zone);
    }
}
