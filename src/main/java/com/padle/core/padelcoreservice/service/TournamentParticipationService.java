package com.padle.core.padelcoreservice.service;

import com.padle.core.padelcoreservice.dto.ParticipationDtos.*;
import com.padle.core.padelcoreservice.exception.AccountException;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.application.registration.ParticipationRequestStore.Request;
import com.padle.core.application.registration.ParticipationRequestStore.Trigger;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.tournament.TournamentRegistration;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.registration.ParticipationStatus;
import com.padle.core.application.registration.ParticipationRequestStore;
import com.padle.core.persistence.tournament.TournamentRegistrationRepository;
import com.padle.core.persistence.tournament.TournamentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TournamentParticipationService {
    private final ParticipationRequestStore requests;
    private final TournamentRepository tournaments;
    private final TournamentRegistrationRepository registrations;
    private final TournamentService tournamentService;
    private final PairTermsService pairTerms;
    private final TournamentAccessService access;
    private final ParticipationRequests participationRequests;

    private record RequestContext(Request request, TournamentRegistration row) {
        boolean canActFor(long actorId) {
            var player = row.getPlayer();
            return request.canActFor(player.getId(), player.isGuestAccount(), actorId);
        }

        boolean sameCycle() {
            return request.sameCycle(row.getCancellationVersion(), row.isCancelled());
        }

        RequestSummary summary(long actorId) {
            var player = row.getPlayer();
            return new RequestSummary(request.id(), row.getId(), player.getId(), player.getNombreCompleto(),
                    request.status(), player.getId() != actorId);
        }
    }

    public List<RequestSummary> list(PlayerPadel actor) {
        return currentForActor(actor)
                .map(request -> request.summary(actor.getId()))
                .toList();
    }

    public List<Review> currentReviews(PlayerPadel actor) {
        return currentForActor(actor).map(request -> review(request, actor.getId(), false)).toList();
    }

    private Stream<RequestContext> currentForActor(PlayerPadel actor) {
        return requests.findCurrentForActor(actor.getId()).stream().map(this::context)
                .filter(entry -> entry.canActFor(actor.getId()));
    }

    public List<OrganizerStatus> organizerStatus(long tournamentId, Owner owner) {
        access.assertCanManageTournament(owner, tournamentId);
        var rows = registrations.findByTournamentId(tournamentId);
        var current = participationRequests.current(rows);
        return rows.stream().filter(row -> Boolean.TRUE.equals(row.getIsActive()) || current.containsKey(row.getId()))
                .map(row -> {
                    var request = current.get(row.getId());
                    return new OrganizerStatus(row.getId(), row.getPlayer().getId(), row.getPlayer().getNombreCompleto(),
                            request == null ? ParticipationStatus.NOT_REQUIRED : request.status(),
                            row.needsReplacementInMain());
                }).toList();
    }

    public Review review(UUID id, PlayerPadel actor, boolean fromEmail) {
        var requested = findForActor(id, actor.getId());
        return review(requested, actor.getId(), fromEmail);
    }

    @Transactional
    public Review answer(UUID id, PlayerPadel actor, Decision decision, boolean fromEmail) {
        return answer(id, actor.getId(), decision, fromEmail);
    }

    private Review answer(UUID id, long actorId, Decision decision, boolean fromEmail) {
        long tournamentId = requests.findTournamentId(id).orElseThrow(TournamentParticipationService::notFound);
        tournaments.lockById(tournamentId).orElseThrow(TournamentParticipationService::notFound);
        var entry = findForActor(id, actorId);
        var current = review(entry, actorId, fromEmail);
        var desired = decision == Decision.CONFIRM ? ParticipationStatus.CONFIRMED : ParticipationStatus.DECLINED;
        if (current.outdated() || current.status() == desired) return current;
        if (decision == Decision.CONFIRM ? !current.canRespond() : !current.canDecline()) {
            throw new AccountException(HttpStatus.CONFLICT, "PARTICIPATION_RESPONSE_UNAVAILABLE");
        }
        requests.respond(id, desired, actorId, OffsetDateTime.now());
        if (decision == Decision.DECLINE) {
            tournamentService.declineParticipation(entry.row(), actorId);
        }
        return review(findForActor(id, actorId), actorId, fromEmail);
    }

    @Transactional
    public Review confirmTelegram(UUID id, PlayerPadel actor, long expectedStart) {
        return confirmTelegram(id, actor.getId(), expectedStart);
    }

    @Transactional
    public Review confirmTelegram(UUID id, long actorId, long expectedStart) {
        long tournamentId = requests.findTournamentId(id).orElseThrow(TournamentParticipationService::notFound);
        var tournament = tournaments.lockById(tournamentId).orElseThrow(TournamentParticipationService::notFound);
        if (!upcoming(tournament)
                || startsAt(tournament).getEpochSecond() != expectedStart) {
            throw new AccountException(HttpStatus.CONFLICT, "PARTICIPATION_RESPONSE_UNAVAILABLE");
        }
        return answer(id, actorId, Decision.CONFIRM, false);
    }

    @Transactional
    public void declineTelegram(UUID id, PlayerPadel actor, long expectedStart) {
        long actorId = actor.getId();
        long tournamentId = requests.findTournamentId(id).orElseThrow(TournamentParticipationService::notFound);
        var tournament = tournaments.lockById(tournamentId).orElseThrow(TournamentParticipationService::notFound);
        var entry = findForActor(id, actorId);
        var current = review(entry, actorId, false);
        if (current.outdated() || !current.canDecline()
                || !upcoming(tournament)
                || startsAt(tournament).getEpochSecond() != expectedStart
                || entry.row().getPlayer().getId() != actorId
                || pairTerms.members(entry.row()).size() < 2) {
            throw new AccountException(HttpStatus.CONFLICT, "PARTICIPATION_RESPONSE_UNAVAILABLE");
        }
        answer(id, actorId, Decision.DECLINE, false);
    }

    @Transactional
    public void setReplacementSearch(long tournamentId, PlayerPadel actor, boolean enabled) {
        tournaments.lockById(tournamentId).orElseThrow(TournamentParticipationService::notFound);
        var row = registrations.findByTournamentIdAndPlayerId(tournamentId, actor.getId())
                .filter(TournamentRegistration::needsReplacementInMain)
                .filter(r -> pairTerms.isCancellable(r.getTournament()))
                .orElseThrow(TournamentParticipationService::notFound);
        row.setReplacementSearch(enabled);
    }

    private RequestContext context(Request request) {
        return new RequestContext(request, registrations.findById(request.registrationId())
                .orElseThrow(TournamentParticipationService::notFound));
    }

    private RequestContext findForActor(UUID id, long actorId) {
        return requests.findById(id).map(this::context)
                .filter(entry -> entry.canActFor(actorId))
                .orElseThrow(TournamentParticipationService::notFound);
    }

    private Review review(RequestContext entry, long actorId, boolean fromEmail) {
        var requested = entry.request();
        var row = entry.row();
        var tournament = row.getTournament();
        boolean outdated = !entry.sameCycle();
        var current = outdated ? requests.findCurrent(row.getId())
                .filter(request -> request.canActFor(row.getPlayer().getId(), row.getPlayer().isGuestAccount(), actorId))
                : Optional.of(requested);
        boolean expired = fromEmail && !requested.expiresAt().isAfter(OffsetDateTime.now());
        var status = current.map(Request::status).orElse(ParticipationStatus.NOT_REQUIRED);
        boolean open = !outdated && !expired && Boolean.TRUE.equals(row.getIsActive())
                && row.isConfirmed();
        boolean pairCancellation = pairTerms.isCancellable(tournament);
        boolean canConfirm = pairCancellation || tournament.getModalidad() == Modalidad.INDIVIDUAL
                && upcoming(tournament);
        boolean canRespond = open && canConfirm && status == ParticipationStatus.PENDING;
        boolean canDecline = open && pairCancellation
                && (status == ParticipationStatus.PENDING || status == ParticipationStatus.CONFIRMED)
                && (requested.trigger() == Trigger.RESERVE
                    || PairTermsService.accepted(row) || tournament.canCancelRegistration());
        return new Review(requested.id(), tournament.getId(), tournament.getNombre(),
                row.getPlayer().getNombreCompleto(), status, row.getPlayer().getId() != actorId,
                canRespond, canDecline, expired, outdated);
    }

    static Instant startsAt(Tournament tournament) {
        return tournament.getFechaHoraInicioCompleta().atZone(ZoneId.of(tournament.getTimeZone())).toInstant();
    }

    private static boolean upcoming(Tournament tournament) {
        return Boolean.TRUE.equals(tournament.getIsActive()) && !Boolean.TRUE.equals(tournament.getTestTournament())
                && switch (tournament.getEstado()) {
                    case REGISTRO_ABIERTO, PUBLICADO, CERRADO -> startsAt(tournament).isAfter(Instant.now());
                    default -> false;
                };
    }

    private static AccountException notFound() {
        return new AccountException(HttpStatus.NOT_FOUND, "PARTICIPATION_REQUEST_NOT_FOUND");
    }
}
