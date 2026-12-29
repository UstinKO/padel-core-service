package com.padle.core.application.registration;

import com.padle.core.application.conduct.americano.AmericanoPlayerStatus;
import com.padle.core.application.conduct.americano.SoloRosterTeamStore;
import com.padle.core.application.conduct.playoff.SoloRosterTeams;
import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.application.registration.CancellationHistory.ActorKind;
import com.padle.core.application.registration.CancellationHistory.Channel;
import com.padle.core.application.registration.CancellationHistory.Reason;
import com.padle.core.application.registration.CancellationHistory.Scope;
import com.padle.core.application.registration.ParticipationRequestStore.Trigger;
import com.padle.core.application.registration.SoloRoster.Command;
import com.padle.core.application.registration.SoloRoster.Impact;
import com.padle.core.application.registration.SoloRoster.Result;
import com.padle.core.application.registration.SoloRoster.SplitTerms;
import com.padle.core.application.registration.SoloRosterOperations.Action;
import com.padle.core.application.tournament.TournamentCard;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;

/** Команды полной пары. Запись вызывается после проверки версии под блокировкой турнира. */
@RequiredArgsConstructor
public class ManagedPairs {
    private final PairRegistrations registrations;
    private final PairBookingTerms terms;
    private final PairSettlements settlements;
    private final PairRegistrationCommand pairs;
    private final PairMembershipCommand membership;
    private final PairRosterChanges changes;
    private final PairTournamentRegistration.Notices notifications;
    private final RegistrationCancellations cancellations;
    private final ParticipationReserveRequests requests;
    private final SoloRosterTeams teams;
    private final SoloRosterTeamStore conduct;
    private final SoloRosterPlayers players;
    private final RosterParticipants participants;
    private final SoloRosterCommands.Notices notices;

    record Change(PairRegistration source, PairRegistration partner, Optional<Profile> newcomer,
                  Optional<PairRegistration> single, Impact impact) {}

    static boolean eligible(PairRegistration row) {
        return Boolean.TRUE.equals(row.getIsActive()) && Boolean.TRUE.equals(row.getIsDoubleRegistration())
                && row.getPartner() != null && (row.isConfirmed() || row.isInWaitlist());
    }

    static boolean matches(PairRegistration first, PairRegistration second) {
        return eligible(first) && eligible(second) && first.getStatus() == second.getStatus()
                && !first.getId().equals(second.getId())
                && first.getPartner().id().equals(second.getPlayer().id())
                && second.getPartner().id().equals(first.getPlayer().id())
                && Objects.equals(first.getPairBookingId(), second.getPairBookingId());
    }

    Change prepare(TournamentCard event, Command command, List<PairRegistration> rows) {
        var first = member(rows, command.registrationId());
        var second = member(rows, command.partnerRegistrationId());
        var action = command.action();
        if (!matches(first, second) || terms.memberCount(first.getId()) != 2) throw stale();
        if (command.kind() != null || (command.player() != null) != (action == Action.REPLACE)) {
            throw new SoloRosterException("solo.error.invalid");
        }
        boolean started = !terms.isCancellable(event);
        if (started && action != Action.REPLACE) throw new SoloRosterException("pair.roster.started");
        if (first.hasAcceptedPairTerms() != second.hasAcceptedPairTerms()
                || !Objects.equals(first.getPairBookedBy(), second.getPairBookedBy())
                || !Objects.equals(first.getTerms(), second.getTerms())
                || settlements.forTournament(event.id()).stream()
                    .anyMatch(s -> s.bookingId().equals(first.getPairBookingId()))) {
            throw new SoloRosterException("pair.roster.review");
        }
        var candidate = Optional.ofNullable(command.player()).map(players::resolve);
        candidate.ifPresent(player -> {
            if (!player.activo()) throw new SoloRosterException("solo.error.player");
            if (first.getPlayer().id().equals(player.id()) || second.getPlayer().id().equals(player.id())) {
                throw new SoloRosterException("solo.error.self");
            }
        });
        var single = candidate.map(Profile::id).flatMap(id -> rows.stream()
                .filter(row -> Boolean.TRUE.equals(row.getIsActive()) && id.equals(row.getPlayer().id())).findFirst());
        single.ifPresent(row -> {
            if (!row.isRosterSingle()) throw new SoloRosterException("solo.error.paired", row.getPlayer().getNombreCompleto());
            if (row.hasAcceptedPairTerms() || row.isConfirmed() && (first.isInWaitlist() || started)) {
                throw new SoloRosterException("pair.roster.conflict");
            }
        });
        candidate.map(Profile::id).ifPresent(id -> participants.checkIncoming(first, id, rows));
        guard(event.id(), first, second, candidate);
        boolean releases = action.cancelsPair() && first.isConfirmed() || single.filter(PairRegistration::isConfirmed).isPresent();
        var impact = new Impact(first.isConfirmed() ? first.getPosition() : first.getWaitlistPosition(),
                first.queueTime(), releases, single.isPresent(), started,
                action.cancelsPair() ? terms.cancellationFor(first.getId()) : null,
                action == Action.SPLIT ? splitTerms(event, first, second) : null);
        return new Change(first, second, candidate, single, impact);
    }

    private SplitTerms splitTerms(TournamentCard event, PairRegistration kept, PairRegistration other) {
        var snapshot = kept.getTerms();
        if (!kept.hasAcceptedPairTerms()) {
            if (snapshot != null && (snapshot.acceptedAt() != null || snapshot.acceptedBy() != null)) {
                throw new SoloRosterException("pair.roster.review");
            }
            return null;
        }
        if (snapshot.freeUntil() == null || snapshot.pricePerPlayer() == null || snapshot.currency() == null
                || snapshot.lateFraction() == null || terms.hasUnassignedPayments(List.of(kept, other))) {
            throw new SoloRosterException("pair.roster.review");
        }
        var offer = terms.acceptedOffer(event, snapshot);
        var total = terms.amountPaid(kept.getPairBookingId(), offer.currency());
        var personal = participants.ownPaid(other);
        if (personal.compareTo(total) > 0) throw new SoloRosterException("pair.roster.review");
        return new SplitTerms(offer.freeUntil(), offer.currency(), offer.lateObligation(), total.subtract(personal), personal);
    }

    private void guard(long id, PairRegistration first, PairRegistration second, Optional<Profile> newcomer) {
        var current = List.of(first.getPlayer().id(), second.getPlayer().id());
        var involved = Stream.concat(current.stream(), newcomer.map(Profile::id).stream()).toList();
        teams.guard(id, involved);
        var linked = conduct.teams(id).stream().filter(team -> involved.contains(team.player1Id())
                || team.player2Id() != null && involved.contains(team.player2Id())).toList();
        if (linked.size() > 1 || linked.stream().anyMatch(team -> !first.isConfirmed()
                || !current.contains(team.player1Id()) || team.player2Id() == null || !current.contains(team.player2Id())
                || team.status() != AmericanoPlayerStatus.ACTIVE || !Objects.equals(team.matchesPlayed(), 0)
                || !Objects.equals(team.totalScore(), 0))) {
            throw new SoloRosterException("pair.roster.team");
        }
    }

    private PairRegistration member(List<PairRegistration> rows, Long id) {
        return rows.stream().filter(row -> row.getId().equals(id)).findFirst().orElseThrow(ManagedPairs::stale);
    }

    private static SoloRosterException stale() {
        return new SoloRosterException("solo.error.stale");
    }

    Result apply(TournamentCard event, Command command, Change change, long owner) {
        var source = change.source();
        var other = change.partner();
        if (command.action() == Action.REPLACE) return replace(event, command, change, owner);

        teams.remove(event.id(), List.of(source.getPlayer().id(), other.getPlayer().id()));
        if (command.action() == Action.SPLIT) {
            split(event, source, other);
        } else {
            requests.close(source.getId());
            if (command.action().cancelsPair()) requests.close(other.getId());
            changes.cancelByManager(event, List.of(source, other), context(command.action(), owner),
                    change.impact().settlement());
            if (!command.action().cancelsPair()) {
                notices.updated(registrations.find(other.getId()).orElseThrow(), event);
            }
        }
        return new Result(command.requestId(), source.getId(), other.getId(),
                command.action() == Action.SPLIT ? source.getStatus().name() : "CANCELLED", false);
    }

    private CancellationContext context(Action action, long owner) {
        var reason = switch (action) {
            case REPORTED_EXIT -> Reason.PARTICIPANT_WITHDRAWAL;
            case REPORTED_PAIR -> Reason.PAIR_WITHDRAWAL;
            case REPLACE -> Reason.PARTICIPANT_REPLACED;
            default -> Reason.ORGANIZER_REMOVAL;
        };
        return new CancellationContext(ActorKind.OWNER, owner, action.cancelsPair() ? Scope.PAIR : Scope.PARTICIPANT,
                reason, Channel.ORGANIZER, "");
    }

    private Result replace(TournamentCard event, Command command, Change change, long owner) {
        var old = change.source();
        var remaining = change.partner();
        var candidate = change.newcomer().orElseThrow();
        var player = players.materialize(candidate);
        if (candidate.id() == null && registrations.forPlayer(event.id(), player.id()).isPresent()) throw stale();
        requests.close(old.getId());
        cancellations.cancelIndividual(old.view(), context(Action.REPLACE, owner), null);
        var replacement = change.single().map(single -> attach(remaining, single))
                .orElseGet(() -> membership.replaceMember(old, remaining, player));
        registrations.flushChanges();
        if (change.impact().releasesPlace()) {
            pairs.reorderPairPositions(event.id());
            changes.processWaitlist(event.id());
        }
        teams.pair(remaining, replacement, teams.imported(event.id()));
        notices.removed(old, event);
        notices.updated(remaining, event);
        // Делегировать ответ гостя можно только оформителю, который остаётся в составе.
        boolean request = replacement.isConfirmed() && !change.impact().afterStart()
                && (!player.isGuestAccount() || remaining.getPlayer().id().equals(remaining.getPairBookedBy()));
        if (request) requests.open(replacement.getId(), Trigger.REPLACEMENT);
        if (replacement.hasAcceptedPairTerms()) {
            notifications.sendPairTermsNotice(player, terms.acceptedOffer(event, replacement.getTerms()),
                    event.fields().clubId(), replacement.getStatus());
        } else if (!request || !requests.sendsResponseEmail()) {
            notices.updated(replacement, event);
        }
        return new Result(command.requestId(), remaining.getId(), replacement.getId(), replacement.getStatus().name(), false);
    }

    private PairRegistration attach(PairRegistration remaining, PairRegistration single) {
        var booking = Optional.ofNullable(remaining.getPairBookingId()).orElseGet(UUID::randomUUID);
        requests.close(single.getId());
        participants.retag(single, booking);
        participants.retag(remaining, booking);
        pairs.linkPair(remaining, single, booking);
        single.setQueuedAt(remaining.queueTime());
        single.setStatus(remaining.getStatus());
        single.setPosition(remaining.getPosition());
        single.setWaitlistPosition(remaining.getWaitlistPosition());
        single.setPairBookedBy(remaining.getPairBookedBy());
        single.setTerms(remaining.getTerms());
        registrations.savePair(remaining, single);
        return single;
    }

    private void split(TournamentCard event, PairRegistration kept, PairRegistration other) {
        // Исходные booking, оформитель и снимок остаются за местом независимо от выбранного игрока.
        membership.retainAfterWithdrawal(kept.getId());
        requests.close(other.getId());
        other.setPartnerDetails(null);
        other.setMainPlayerId(null);
        other.setIsDoubleRegistration(false);
        other.setStatus(RegistrationStatus.WAITLIST);
        other.setQueuedAt(LocalDateTime.now());
        other.setPosition(null);
        other.setWaitlistPosition(null);
        other.setReplacementSearch(false);
        other.setPairBookedBy(null);
        other.setTerms(null);
        var booking = UUID.randomUUID();
        participants.retag(other, booking);
        other.setPairBookingId(booking);
        registrations.save(other);
        notices.updated(registrations.find(kept.getId()).orElseThrow(), event);
        notices.updated(other, event);
    }
}
