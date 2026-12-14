package com.padle.core.padelcoreservice.service;

import com.padle.core.application.registration.ParticipationRequestStore;
import com.padle.core.application.registration.ParticipationRequestStore.Request;
import com.padle.core.application.registration.ParticipationRequestStore.Trigger;
import com.padle.core.application.registration.ParticipationStatus;
import com.padle.core.application.registration.PlayerEventRegistrations;
import com.padle.core.application.registration.PlayerEventRegistrations.ReviewRegistration;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.registration.PlayerParticipation.Review;
import com.padle.core.padelcoreservice.exception.AccountException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PlayerParticipationReviews {

    private final ParticipationRequestStore requests;
    private final PlayerEventRegistrations registrations;

    public List<Review> current(long actorId) {
        return requests.findCurrentForActor(actorId).stream()
                .map(request -> new ReviewContext(request, registration(request)))
                .filter(context -> canActFor(context.request(), context.registration(), actorId))
                .map(context -> review(context.request(), context.registration(), actorId, false)).toList();
    }

    public Review review(Request request, long actorId, boolean fromEmail) {
        return review(request, registration(request), actorId, fromEmail);
    }

    private ReviewRegistration registration(Request request) {
        return registrations.findForReview(request.registrationId())
                .orElseThrow(() -> new AccountException(HttpStatus.NOT_FOUND, "PARTICIPATION_REQUEST_NOT_FOUND"));
    }

    private Review review(Request requested, ReviewRegistration row, long actorId, boolean fromEmail) {
        var tournament = row.tournament();
        boolean outdated = !requested.sameCycle(row.cancellationVersion(), row.status() == RegistrationStatus.CANCELLED);
        var current = outdated ? requests.findCurrent(row.id()).filter(request -> canActFor(request, row, actorId))
                : Optional.of(requested);
        boolean expired = fromEmail && !requested.expiresAt().isAfter(OffsetDateTime.now());
        var status = current.map(Request::status).orElse(ParticipationStatus.NOT_REQUIRED);
        boolean open = !outdated && !expired && Boolean.TRUE.equals(row.isActive())
                && row.status() == RegistrationStatus.CONFIRMED;
        boolean pairCancellation = PairTermsService.isCancellable(tournament.modalidad(),
                tournament.fechaInicio(), tournament.horaInicio(), tournament.isActive(), tournament.estado());
        boolean canRespond = open && (pairCancellation || tournament.modalidad() == Modalidad.INDIVIDUAL && upcoming(row))
                && status == ParticipationStatus.PENDING;
        boolean canDecline = open && pairCancellation
                && (status == ParticipationStatus.PENDING || status == ParticipationStatus.CONFIRMED)
                && (requested.trigger() == Trigger.RESERVE
                    || row.acceptedTerms() || LocalDateTime.now().isBefore(tournament.effectiveDeadlineCancelacion()));
        return new Review(requested.id(), tournament.id(), tournament.nombre(), row.playerName(), status,
                row.playerId() != actorId, canRespond, canDecline, expired, outdated);
    }

    private static boolean canActFor(Request request, ReviewRegistration row, long actorId) {
        return request.canActFor(row.playerId(), row.guestAccount(), actorId);
    }

    private static boolean upcoming(ReviewRegistration row) {
        var tournament = row.tournament();
        return Boolean.TRUE.equals(tournament.isActive()) && !Boolean.TRUE.equals(row.testTournament())
                && switch (tournament.estado()) {
                    case REGISTRO_ABIERTO, PUBLICADO, CERRADO -> tournament.fechaInicio().atTime(tournament.horaInicio())
                            .atZone(ZoneId.of(tournament.timeZone())).toInstant().isAfter(Instant.now());
                    default -> false;
                };
    }

    private record ReviewContext(Request request, ReviewRegistration registration) {}
}
