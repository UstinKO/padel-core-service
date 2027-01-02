package com.padle.core.padelcoreservice.service;

import com.padle.core.padelcoreservice.dto.ParticipationDtos.Decision;
import com.padle.core.application.registration.RegistrationCancellationHistory;
import com.padle.core.application.registration.PlayerParticipation.RequestSummary;
import com.padle.core.application.registration.PlayerParticipation.Review;
import com.padle.core.padelcoreservice.exception.AccountException;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.application.registration.ParticipationRequestStore.Request;
import com.padle.core.application.registration.ParticipationStatus;
import com.padle.core.application.registration.ParticipationRequestStore;
import com.padle.core.application.registration.TournamentRegistrations;
import com.padle.core.application.registration.TournamentRegistrations.View;
import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.web.player.OrganizerParticipationReader.Status;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TournamentParticipationService {
    private final ParticipationRequestStore requests;
    private final TournamentCardStore tournaments;
    private final TournamentRegistrations registrations;
    private final TournamentService tournamentService;
    private final PairTermsService pairTerms;
    private final TournamentAccessService access;
    private final ParticipationRequests participationRequests;
    private final PlayerParticipationReviews reviews;
    private final RegistrationCancellationHistory cancellationHistory;

    private record RequestContext(Request request, View row) {
        boolean canActFor(long actorId) {
            var player = row.player();
            return request.canActFor(player.id(), player.isGuestAccount(), actorId);
        }

        RequestSummary summary(long actorId) {
            var player = row.player();
            return new RequestSummary(request.id(), row.id(), player.id(), player.getNombreCompleto(),
                    request.status(), player.id() != actorId);
        }
    }

    public List<RequestSummary> list(long actorId) {
        return currentForActor(actorId)
                .map(request -> request.summary(actorId))
                .toList();
    }

    private Stream<RequestContext> currentForActor(long actorId) {
        return requests.findCurrentForActor(actorId).stream().map(this::context)
                .filter(entry -> entry.canActFor(actorId));
    }

    public List<Status> organizerStatus(long tournamentId, Owner owner) {
        access.assertCanManageTournament(owner, tournamentId);
        var rows = registrations.roster(tournamentId);
        var current = participationRequests.current(rows.stream().map(View::id).toList());
        return rows.stream().filter(row -> Boolean.TRUE.equals(row.isActive()) || current.containsKey(row.id()))
                .map(row -> {
                    var request = current.get(row.id());
                    return new Status(row.id(), row.player().id(), row.player().getNombreCompleto(),
                            request == null ? ParticipationStatus.NOT_REQUIRED : request.status(),
                            row.needsReplacementInMain());
                }).toList();
    }

    public Review review(UUID id, long actorId, boolean fromEmail) {
        var requested = findForActor(id, actorId);
        return review(requested, actorId, fromEmail);
    }

    @Transactional
    public Review answer(UUID id, long actorId, Decision decision, boolean fromEmail) {
        return answer(findForActorAfterLock(id, actorId), actorId, decision, fromEmail);
    }

    private Review answer(LockedRequest locked, long actorId, Decision decision, boolean fromEmail) {
        var entry = locked.entry();
        var id = entry.request().id();
        var current = review(entry, actorId, fromEmail);
        var desired = decision == Decision.CONFIRM ? ParticipationStatus.CONFIRMED : ParticipationStatus.DECLINED;
        if (current.outdated() || current.status() == desired) return current;
        if (decision == Decision.CONFIRM ? !current.canRespond() : !current.canDecline()) {
            throw new AccountException(HttpStatus.CONFLICT, "PARTICIPATION_RESPONSE_UNAVAILABLE");
        }
        requests.respond(id, desired, actorId, OffsetDateTime.now());
        if (decision == Decision.CONFIRM) {
            registrations.confirmParticipation(entry.row().id());
        } else {
            tournamentService.declineParticipation(entry.row(), locked.tournament(), actorId);
        }
        return review(findForActor(id, actorId), actorId, fromEmail);
    }

    @Transactional
    public Review confirmTelegram(UUID id, long actorId, long expectedStart) {
        var tournament = lockRequestTournament(id);
        if (!upcomingAt(tournament, expectedStart)) {
            throw new AccountException(HttpStatus.CONFLICT, "PARTICIPATION_RESPONSE_UNAVAILABLE");
        }
        return answer(new LockedRequest(tournament, findForActor(id, actorId)), actorId, Decision.CONFIRM, false);
    }

    @Transactional
    public void declineTelegram(UUID id, long actorId, long expectedStart) {
        var locked = findForActorAfterLock(id, actorId);
        var entry = locked.entry();
        var current = review(entry, actorId, false);
        if (current.outdated() || !current.canDecline()
                || !upcomingAt(locked.tournament(), expectedStart)
                || entry.row().player().id() != actorId
                || pairTerms.memberCount(entry.row().id()) < 2) {
            throw new AccountException(HttpStatus.CONFLICT, "PARTICIPATION_RESPONSE_UNAVAILABLE");
        }
        answer(locked, actorId, Decision.DECLINE, false);
        cancellationHistory.recordTelegramWithdrawal(entry.row().id(), entry.request().registrationVersion() + 1, actorId);
    }

    @Transactional
    public void setReplacementSearch(long tournamentId, long actorId, boolean enabled) {
        var event = tournaments.lock(tournamentId).orElseThrow(TournamentParticipationService::notFound);
        var fields = event.fields();
        var row = registrations.forPlayer(tournamentId, actorId)
                .filter(View::needsReplacementInMain)
                .filter(entry -> PairTermsService.isCancellable(fields.modalidad(), fields.fechaInicio(),
                        fields.horaInicio(), event.isActive(), fields.estado()))
                .orElseThrow(TournamentParticipationService::notFound);
        registrations.setReplacementSearch(row.id(), enabled);
    }

    private LockedRequest findForActorAfterLock(UUID id, long actorId) {
        var event = lockRequestTournament(id);
        return new LockedRequest(event, findForActor(id, actorId));
    }

    private TournamentCard lockRequestTournament(UUID id) {
        long tournamentId = requests.findTournamentId(id).orElseThrow(TournamentParticipationService::notFound);
        return tournaments.lock(tournamentId).orElseThrow(TournamentParticipationService::notFound);
    }

    private record LockedRequest(TournamentCard tournament, RequestContext entry) {}

    private RequestContext context(Request request) {
        return new RequestContext(request, registrations.find(request.registrationId())
                .orElseThrow(TournamentParticipationService::notFound));
    }

    private RequestContext findForActor(UUID id, long actorId) {
        return requests.findById(id).map(this::context)
                .filter(entry -> entry.canActFor(actorId))
                .orElseThrow(TournamentParticipationService::notFound);
    }

    private Review review(RequestContext entry, long actorId, boolean fromEmail) {
        return reviews.review(entry.request(), actorId, fromEmail);
    }

    static Instant startsAt(LocalDate date, LocalTime time, String zone) {
        return date.atTime(time).atZone(ZoneId.of(zone)).toInstant();
    }

    private static boolean upcomingAt(TournamentCard tournament, long expectedStart) {
        var fields = tournament.fields();
        return Boolean.TRUE.equals(tournament.isActive()) && !Boolean.TRUE.equals(tournament.testTournament())
                && switch (fields.estado()) {
                    case REGISTRO_ABIERTO, PUBLICADO, CERRADO -> {
                        var start = startsAt(fields.fechaInicio(), fields.horaInicio(), fields.timeZone());
                        yield start.isAfter(Instant.now()) && start.getEpochSecond() == expectedStart;
                    }
                    default -> false;
                };
    }

    private static AccountException notFound() {
        return new AccountException(HttpStatus.NOT_FOUND, "PARTICIPATION_REQUEST_NOT_FOUND");
    }
}
