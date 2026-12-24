package com.padle.core.application.conduct.playoff;

import com.padle.core.application.registration.ManualPaymentCommands;
import com.padle.core.application.conduct.americano.SoloRosterTeamStore;
import com.padle.core.application.conduct.americano.SoloRosterTeamStore.Match;
import com.padle.core.application.conduct.americano.SoloRosterTeamStore.Pair;
import com.padle.core.application.conduct.americano.SoloRosterTeamStore.State;
import com.padle.core.application.conduct.americano.SoloRosterTeamStore.Team;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.TeamState;
import com.padle.core.application.conduct.bracket.BracketMatchLookup;
import com.padle.core.application.registration.PairRegistration;
import com.padle.core.application.registration.PairRegistrations;
import com.padle.core.application.registration.PaymentStatus;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.registration.SoloRosterPayments;
import com.padle.core.application.registration.SoloRosterPayments.Payment;
import com.padle.core.application.registration.SoloRosterException;
import lombok.RequiredArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@RequiredArgsConstructor
public class SoloRosterTeams {
    private final SoloRosterTeamStore store;
    private final PairRegistrations registrations;
    private final SoloRosterPayments payments;
    private final BracketMatchLookup brackets;

    public void guard(long tournamentId, List<Long> playerIds) {
        if (store.hasLockedRound(tournamentId)) {
            throw new SoloRosterException("solo.error.stage");
        }
        var bracketMatches = brackets.findParticipantsByTournamentId(tournamentId);
        var affectedMatches = bracketMatches.stream().filter(match -> match.includesAny(playerIds))
                .map(match -> "#" + match.id()).toList();
        if (!affectedMatches.isEmpty()) throw new SoloRosterException("solo.error.matches", String.join(", ", affectedMatches));
        if (!bracketMatches.isEmpty()) throw new SoloRosterException("solo.error.stage");

        var teamIds = involved(tournamentId, playerIds).stream().map(Team::id).toList();
        var blocked = store.matches(tournamentId).stream()
                .filter(match -> teamIds.contains(match.team1Id()) || teamIds.contains(match.team2Id())
                        || match.playerIds().stream().anyMatch(playerIds::contains))
                .map(match -> "#" + match.id()).toList();
        if (!blocked.isEmpty()) throw new SoloRosterException("solo.error.matches", String.join(", ", blocked));
    }

    public boolean imported(long tournamentId) {
        return !store.teams(tournamentId).isEmpty();
    }

    public void remove(long tournamentId, List<Long> playerIds) {
        store.deleteTeams(involved(tournamentId, playerIds).stream().map(Team::id).toList());
    }

    public void pair(PairRegistration main, PairRegistration partner, boolean imported) {
        long tournamentId = main.getTournament().id();
        var mainId = main.getPlayer().id();
        var partnerId = partner.getPlayer().id();
        var existing = involved(tournamentId, List.of(mainId, partnerId));
        if (!main.isConfirmed()) {
            store.deleteTeams(existing.stream().map(Team::id).toList());
            return;
        }

        int next = store.nextTeamNumber(tournamentId);
        var retained = existing.stream().filter(team -> team.player1Id().equals(mainId)).findFirst()
                .or(() -> existing.stream().findFirst());
        Long retainedId = retained.isPresent() ? retained.orElseThrow().id() : null;
        store.deleteTeams(existing.stream().map(Team::id)
                .filter(id -> !id.equals(retainedId)).toList());
        if (!imported && retained.isEmpty()) return;

        boolean attended = Boolean.TRUE.equals(main.getAttended()) && Boolean.TRUE.equals(partner.getAttended());
        var pairReadyAt = main.pairReadyAt(partner).filter(time -> attended);
        var matches = store.matches(tournamentId);
        var readyAt = retained.isEmpty() ? pairReadyAt.filter(time -> !started(matches, retainedId))
                : readyAt(retained.orElseThrow(), attended, pairReadyAt, matches);
        boolean paid = paid(main, payments.forRegistration(main.getId()))
                && paid(partner, payments.forRegistration(partner.getId()));
        store.savePair(new Pair(retainedId, tournamentId, mainId, partnerId, next,
                new State(paid, attended, readyAt.isEmpty() ? null : readyAt.orElseThrow())));
    }

    public void refresh(long tournamentId) {
        refresh(tournamentId, Set.of(), true);
    }

    public void refresh(long tournamentId, Set<Long> presenceChanges) {
        refresh(tournamentId, presenceChanges, false);
    }

    public void refreshImported(long tournamentId, Set<Long> importedTeams) {
        if (!importedTeams.isEmpty()) {
            var selected = store.teams(tournamentId).stream().filter(team -> importedTeams.contains(team.id())).toList();
            refresh(tournamentId, selected, Set.of(), true);
        }
    }

    public void recordAttendance(TeamState team, boolean attended) {
        var rows = registrations.roster(team.getTournament().getId()).stream()
                .filter(row -> Boolean.TRUE.equals(row.getIsActive()))
                .collect(Collectors.toMap(row -> row.getPlayer().id(), Function.identity()));
        var statuses = Set.of(RegistrationStatus.CONFIRMED, RegistrationStatus.PARTNER_INVITED,
                RegistrationStatus.PAIR_REGISTERED);
        var first = rows.get(team.getPlayer1().getId());
        if (first == null || !Boolean.TRUE.equals(first.getIsDoubleRegistration()) || !statuses.contains(first.getStatus())) {
            return;
        }
        if (team.getPlayer2() == null) {
            if (team.getPlayer2Name() != null && first.getPartner() == null
                    && first.getPartnerFirstName() != null && !first.getPartnerFirstName().isBlank()) {
                registrations.setPlayerAttendance(first.getId(), attended, Boolean.TRUE.equals(first.getParticipationConfirmed()));
                registrations.setGuestAttendance(first.getId(), attended);
            }
            return;
        }
        var second = rows.get(team.getPlayer2().getId());
        if (second != null && Boolean.TRUE.equals(second.getIsDoubleRegistration()) && statuses.contains(second.getStatus())
                && Objects.equals(first.getPairBookingId(), second.getPairBookingId())
                && first.getPartner() != null && first.getPartner().id().equals(second.getPlayer().id())) {
            registrations.setPlayerAttendance(first.getId(), attended, Boolean.TRUE.equals(first.getParticipationConfirmed()));
            registrations.setPlayerAttendance(second.getId(), attended, Boolean.TRUE.equals(second.getParticipationConfirmed()));
        }
    }

    private void refresh(long tournamentId, Set<Long> presenceChanges, boolean allPresence) {
        refresh(tournamentId, store.teams(tournamentId), presenceChanges, allPresence);
    }

    private void refresh(long tournamentId, List<Team> selectedTeams, Set<Long> presenceChanges, boolean allPresence) {
        var rows = registrations.roster(tournamentId).stream().filter(row -> Boolean.TRUE.equals(row.getIsActive()))
                .collect(Collectors.toMap(row -> row.getPlayer().id(), Function.identity()));
        var money = payments.forTournament(tournamentId).stream()
                .collect(Collectors.groupingBy(Payment::registrationId));
        var matches = selectedTeams.isEmpty() || (!allPresence && presenceChanges.isEmpty())
                ? List.<Match>of() : store.matches(tournamentId);
        for (var team : selectedTeams) {
            var first = Optional.ofNullable(rows.get(team.player1Id()));
            var second = Optional.ofNullable(team.player2Id()).map(rows::get);
            boolean updatePresence = allPresence || Stream.of(first, second).flatMap(Optional::stream)
                    .anyMatch(row -> presenceChanges.contains(row.getId()));

            boolean paid = false;
            boolean attended = false;
            var pairReadyAt = Optional.<LocalDateTime>empty();
            if (first.isPresent() && team.player2Id() == null && team.player2Name() != null
                    && !team.player2Name().isBlank()) {
                var row = first.orElseThrow();
                var rowPayments = money.getOrDefault(row.getId(), List.of());
                paid = paid(row, rowPayments) && guestPaid(row, rowPayments);
                attended = Boolean.TRUE.equals(row.getAttended()) && Boolean.TRUE.equals(row.getPartnerAttended());
                pairReadyAt = row.pairReadyAtWithGuest();
            } else if (first.isPresent() && second.isPresent()) {
                var a = first.orElseThrow();
                var b = second.orElseThrow();
                boolean samePair = Boolean.TRUE.equals(a.getIsDoubleRegistration()) && Boolean.TRUE.equals(b.getIsDoubleRegistration())
                        && Objects.equals(a.getPairBookingId(), b.getPairBookingId())
                        && a.getPartner() != null && a.getPartner().id().equals(b.getPlayer().id());
                paid = samePair && paid(a, money.getOrDefault(a.getId(), List.of()))
                        && paid(b, money.getOrDefault(b.getId(), List.of()));
                attended = samePair && Boolean.TRUE.equals(a.getAttended()) && Boolean.TRUE.equals(b.getAttended());
                pairReadyAt = a.pairReadyAt(b);
            }
            if (updatePresence) {
                var readyAt = readyAt(team, attended, pairReadyAt, matches);
                store.updateState(team.id(), new State(paid, attended, readyAt.isEmpty() ? null : readyAt.orElseThrow()));
            } else {
                store.updateState(team.id(), new State(paid, team.attended(), team.readyAt()));
            }
        }
    }

    private Optional<LocalDateTime> readyAt(Team team, boolean attended, Optional<LocalDateTime> pairReadyAt, List<Match> matches) {
        if (started(matches, team.id())) return Optional.ofNullable(team.readyAt());
        if (!attended) return Optional.empty();
        return !Boolean.TRUE.equals(team.attended()) && team.readyAt() == null ? pairReadyAt : Optional.ofNullable(team.readyAt());
    }

    private boolean started(List<Match> matches, Long teamId) {
        return matches.stream().anyMatch(match -> match.started()
                && (Objects.equals(match.team1Id(), teamId) || Objects.equals(match.team2Id(), teamId)));
    }

    private boolean guestPaid(PairRegistration row, List<Payment> source) {
        return source.stream().filter(payment -> Boolean.TRUE.equals(payment.active()))
                .filter(payment -> Objects.equals(payment.pairBookingId(), row.getPairBookingId()))
                .filter(payment -> ManualPaymentCommands.isPartnerPayment(payment.notes()))
                .anyMatch(payment -> payment.status() == PaymentStatus.PAID);
    }

    private boolean paid(PairRegistration row, List<Payment> source) {
        return source.stream().filter(payment -> Boolean.TRUE.equals(payment.active()))
                .filter(payment -> ManualPaymentCommands.isOwnPayment(payment.pairBookingId(), payment.notes(), row.getPairBookingId()))
                .anyMatch(payment -> payment.status() == PaymentStatus.PAID);
    }

    private List<Team> involved(long tournamentId, List<Long> playerIds) {
        return store.teams(tournamentId).stream().filter(team -> playerIds.contains(team.player1Id())
                || (team.player2Id() != null && playerIds.contains(team.player2Id()))).toList();
    }
}
