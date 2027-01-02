package com.padle.core.application.registration;

import com.padle.core.application.registration.CancellationHistory.Candidate;
import com.padle.core.application.registration.CancellationHistory.Reason;
import com.padle.core.application.registration.CancellationHistory.Result;
import com.padle.core.application.registration.CancellationHistory.Scope;
import com.padle.core.application.registration.TournamentRegistrations.View;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.application.tournament.TournamentCardStore;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public final class PairRosterChanges {
    public interface Effects {
        void cancelled(PairRegistration row, TournamentCard event, String reason, PairBookingTerms.Cancellation quote);
        void promoted(PairRegistration row, TournamentCard event);
        void movedToReserve(PairRegistration row, TournamentCard event);
        void promoteIndividual(TournamentCard event);
        boolean openReserveRequest(long registrationId);
        void closeRequest(long registrationId);
        String message(String key);
        RuntimeException reserveError(String key);
        RuntimeException notFound(String message);
    }

    private final RegistrationCancellations cancellations;
    private final PairRegistrations pairs;
    private final PairBookingTerms pairTerms;
    private final TournamentRegistrations registrations;
    private final TournamentCardStore cards;
    private final PairMembershipCommand membership;
    private final PairRegistrationCommand pairRegistrationCommand;
    private final Effects effects;

    public void cancelParticipant(TournamentCard event, long playerId, String reason, Long expectedVersion) {
        TournamentCard tournament = event;
        PairRegistration registration = pairs.forPlayer(event.id(), playerId)
                .orElseThrow(() -> effects.notFound("Registration not found"));

        requireCancellationVersion(registration,expectedVersion);
        if (!Boolean.TRUE.equals(registration.getIsActive())) {
            return;
        }

        Optional<PairRegistration> remainingPartner = findActivePairPartner(event.id(), registration);
        if (registration.hasAcceptedPairTerms()) {
            if (remainingPartner.isEmpty() || !pairTerms.isCancellable(event)) {
                throw new TournamentRegistrationException("PAIR_CANCELLATION_CONFIRMATION_REQUIRED");
            }
        } else if (!PlayerCancellationPolicy.beforeDeadline(event, LocalDateTime.now())) {
            throw new TournamentRegistrationException("Cannot cancel registration after deadline");
        }

        withdrawParticipant(tournament, registration, remainingPartner,
                CancellationContext.participant(playerId, Scope.PARTICIPANT, Reason.PARTICIPANT_WITHDRAWAL), reason);
    }

    public void decline(View registration, long actorId) {
        var row = pairs.find(registration.id()).orElseThrow();
        TournamentCard tournament = row.getTournament();
        var remaining = findActivePairPartner(tournament.id(), row);
        if (remaining.isEmpty() && row.hasAcceptedPairTerms()) {
            var quote = pairTerms.cancellationFor(row.getId());
            pairTerms.saveCancellation(row.getId(), actorId, quote);
            cancelPairMembers(tournament, List.of(row), null, quote,
                    CancellationContext.participant(actorId, Scope.PAIR, Reason.PAIR_WITHDRAWAL));
            return;
        }
        withdrawParticipant(tournament, row, remaining,
                CancellationContext.participant(actorId, Scope.PARTICIPANT, Reason.PARTICIPANT_WITHDRAWAL), null);
    }

    void cancelByManager(TournamentCard event, List<PairRegistration> members, CancellationContext context,
                         PairBookingTerms.Cancellation quote) {
        if (context.scope() == Scope.PARTICIPANT) {
            withdrawParticipant(event, members.get(0), Optional.of(members.get(1)), context, null);
            return;
        }
        if (!quote.legacy()) pairTerms.saveCancellation(members.get(0).getId(), context.actorId(), quote);
        cancelPairMembers(event, members, null, quote.legacy() ? null : quote, context);
    }

    private void withdrawParticipant(TournamentCard tournament, PairRegistration registration,
                                     Optional<PairRegistration> remainingPartner, CancellationContext context, String reason) {
        Long tournamentId = tournament.id();
        RegistrationStatus oldStatus = registration.getStatus();

        // Отменяем регистрацию
        cancellations.cancel(List.of(Candidate.from(registration.view())), context, reason);
        remainingPartner.ifPresent(partner -> membership.retainAfterWithdrawal(partner.getId()));

        effects.cancelled(registration, tournament, reason, null);

        switch (PlayerCancellationPolicy.afterWithdrawal(tournament.fields().modalidad(), oldStatus, remainingPartner.isPresent())) {
            case PAIR_QUEUE -> {
                pairRegistrationCommand.reorderPairPositions(tournamentId);
                processWaitlist(tournamentId);
            }
            case INDIVIDUAL_QUEUE -> {
                processWaitlist(tournamentId);
                registrations.reorderMain(tournamentId);
            }
            case NONE -> { }
        }
    }

    private void requireCancellationVersion(PairRegistration row, Long expectedVersion) {
        if (PlayerCancellationPolicy.versionChanged(row.getIsActive(), row.getCancellationVersion(), expectedVersion)) {
            throw new TournamentRegistrationException(effects.message("registration.cancellation.changed"));
        }
    }

    Optional<PairRegistration> findActivePairPartner(Long tournamentId, PairRegistration registration) {
        if (!Boolean.TRUE.equals(registration.getIsDoubleRegistration())) {
            return Optional.empty();
        }
        return pairs.roster(tournamentId).stream()
                .filter(row -> row.isActivePartnerOf(registration))
                .findFirst();
    }

    private List<PairRegistration> pairMembers(long registrationId) {
        return pairTerms.memberIds(registrationId).stream().map(id -> pairs.find(id).orElseThrow()).toList();
    }

    private Result cancelPairMembers(TournamentCard tournament, List<PairRegistration> registrations,
                                   String reason, PairBookingTerms.Cancellation quote, CancellationContext context) {
        Long tournamentId = tournament.id();
        if (registrations.isEmpty()) return new Result(false,null,null);
        boolean heldPlaceCancelled = registrations.stream()
                .map(PairRegistration::getStatus).anyMatch(PlayerCancellationPolicy::heldPlace);
        var result = cancellations.cancel(
                registrations.stream().map(registration -> Candidate.from(registration.view())).toList(), context, reason);
        registrations.forEach(reg -> {
            effects.cancelled(reg, tournament, reason, quote);
        });
        pairRegistrationCommand.reorderPairPositions(tournamentId);
        if (heldPlaceCancelled || context.initiator() != CancellationHistory.ActorKind.OWNER
                && tournament.fields().modalidad() == Modalidad.DOBLES) {
            processWaitlist(tournamentId);
        }
        return result;
    }

    private List<PairRegistration> requirePairForMove(Long tournamentId, PairRegistration row,
                                                            RegistrationStatus status) {
        if (!Boolean.TRUE.equals(row.getIsActive()) || row.getStatus() != status || row.getPartner() == null) {
            throw effects.reserveError("registration.reserve.pair_required");
        }
        return findActivePairPartner(tournamentId, row)
                .filter(other -> other.getStatus() == status && other.getPartner() != null
                        && other.getPartner().id().equals(row.getPlayer().id())
                        && other.getPlayer().id().equals(row.getPartner().id()))
                .map(other -> List.of(row, other))
                .orElseThrow(() -> effects.reserveError("registration.reserve.pair_required"));
    }

    public void cancelPair(TournamentCard tournament, Long playerId, String reason, Long expectedVersion) {
        var found = pairs.forPlayer(tournament.id(),playerId);
        if(found.isEmpty()) return;
        var row = found.orElseThrow();
        requireCancellationVersion(row,expectedVersion);
        if(!Boolean.TRUE.equals(row.getIsActive())) return;
        if (row.hasAcceptedPairTerms()) {
            throw new TournamentRegistrationException("PAIR_CANCELLATION_CONFIRMATION_REQUIRED");
        }
        cancelPairMembers(tournament, pairMembers(row.getId()), reason, null,
                CancellationContext.participant(playerId,Scope.PAIR,Reason.PAIR_WITHDRAWAL));
    }

    public PairBookingTerms.Cancellation confirm(Long tournamentId, Long playerId, String token) {
        pairTerms.lock(tournamentId);
        TournamentCard tournament = cards.find(tournamentId).orElseThrow();
        var row = pairs.forPlayer(tournamentId,playerId)
                .orElseThrow(() -> effects.notFound("Registration not found"));
        var replay = cancellations.replay(Candidate.from(row.view()), playerId, token);
        if(replay.isPresent()) return replay.orElseThrow();
        if(!Boolean.TRUE.equals(row.getIsActive())) throw new TournamentRegistrationException("PAIR_TERMS_CHANGED");
        var quote = pairTerms.cancellationFor(row.getId());
        pairTerms.requireToken(quote.token(), token);
        if (!quote.legacy()) pairTerms.saveCancellation(row.getId(), playerId, quote);
        var result = cancelPairMembers(tournament, pairMembers(row.getId()), null, quote.legacy() ? null : quote,
                CancellationContext.participant(playerId,Scope.PAIR,Reason.PAIR_WITHDRAWAL));
        cancellations.saveReceipt(result.eventId(), row.getId(), pairs.find(row.getId()).orElseThrow().getCancellationVersion(), playerId, token, quote);
        return quote;
    }

    public void deactivate(TournamentCard event, View row) {
        var registration = pairs.find(row.id()).orElseThrow();
        var remaining = findActivePairPartner(event.id(), registration);
        boolean heldPlace = Set.of(RegistrationStatus.CONFIRMED, RegistrationStatus.PAIR_REGISTERED).contains(row.status());
        cancellations.cancel(List.of(Candidate.from(registration.view())), CancellationContext.deactivation(), null);
        remaining.ifPresent(partner -> membership.retainAfterWithdrawal(partner.getId()));
        if (heldPlace && remaining.isEmpty() || (event.fields().modalidad() == Modalidad.DOBLES && row.status() == RegistrationStatus.WAITLIST)) {
            processWaitlist(event.id());
        }
    }

    public void removeByOrganizer(TournamentCard event, long playerId, Function<Scope, CancellationContext> context) {
        TournamentCard tournament = event;
        PairRegistration playerReg = pairs.forPlayer(event.id(), playerId)
                .orElseThrow(() -> effects.notFound("Registration not found"));
        if (!Boolean.TRUE.equals(playerReg.getIsActive())) {
            return;
        }
        if (Boolean.TRUE.equals(playerReg.getIsDoubleRegistration())) {
            cancelPairMembers(tournament, pairMembers(playerReg.getId()), "Eliminado por el organizador", null,
                    context.apply(Scope.PAIR));
            return;
        }
        RegistrationStatus oldStatus = playerReg.getStatus();
        cancellations.cancel(List.of(Candidate.from(playerReg.view())),
                context.apply(Scope.PARTICIPANT), "Eliminado por el organizador");
        effects.cancelled(playerReg, tournament, "Eliminado por el organizador", null);
        if (oldStatus == RegistrationStatus.CONFIRMED) {
            processWaitlist(event.id());
        }
        registrations.reorderMain(event.id());
    }

    public void moveToWaitlist(TournamentCard event, View row) {
        Long tournamentId = event.id();
        TournamentCard tournament = event;
        PairRegistration registration = pairs.find(row.id()).orElseThrow();
        var pair = requirePairForMove(tournamentId, registration, RegistrationStatus.CONFIRMED);
        var memberIds = pair.stream().map(PairRegistration::getId).toList();
        memberIds.forEach(effects::closeRequest);
        pairRegistrationCommand.returnToWaitlist(tournamentId, memberIds);
        pairs.flushChanges();
        pairRegistrationCommand.reorderPairPositions(tournamentId);
        processDoublesWaitlist(tournament, Set.copyOf(memberIds));
        pair.forEach(member -> effects.movedToReserve(member, tournament));
    }

    public void moveToMain(TournamentCard event, View row) {
        Long tournamentId = event.id();
        TournamentCard tournament = event;
        PairRegistration registration = pairs.find(row.id()).orElseThrow();
        var pair = requirePairForMove(tournamentId, registration, RegistrationStatus.WAITLIST);
        var memberIds = pair.stream().map(PairRegistration::getId).toList();
        if (!pairRegistrationCommand.admitFromWaitlist(event, memberIds)) {
            throw effects.reserveError("registration.reserve.full");
        }
        pair.forEach(member -> effects.promoted(member, tournament));
        processDoublesWaitlist(tournament, Set.of());
    }

    public void processWaitlist(long tournamentId) {
        var event = cards.lock(tournamentId).orElseThrow(() -> effects.notFound("Tournament not found"));
        if (event.fields().modalidad() == Modalidad.DOBLES) {
            processDoublesWaitlist(event, Set.of());
        } else {
            effects.promoteIndividual(event);
        }
    }

    public void processDoublesWaitlist(TournamentCard tournament, Set<Long> deferred) {
        pairRegistrationCommand.processWaitlist(tournament, deferred, row -> {
            if (!effects.openReserveRequest(row.getId())) {
                effects.promoted(row, tournament);
            }
        });
    }
}
