package com.padle.core.padelcoreservice.service;

import com.padle.core.application.conduct.americano.AmericanoPlayerStatus;
import com.padle.core.application.conduct.americano.TournamentPhase;
import com.padle.core.application.registration.RegistrationSource;
import com.padle.core.persistence.conduct.americano.AmericanoMatchRepository;
import com.padle.core.persistence.conduct.americano.AmericanoRoundRepository;
import com.padle.core.persistence.conduct.americano.AmericanoTeamRepository;

import com.padle.core.padelcoreservice.exception.SoloRosterException;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.tournament.Payment;
import com.padle.core.persistence.tournament.TournamentRegistration;
import com.padle.core.persistence.conduct.americano.AmericanoTeam;
import com.padle.core.padelcoreservice.model.enums.*;
import com.padle.core.application.registration.PaymentStatus;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.persistence.tournament.PaymentRepository;
import com.padle.core.application.conduct.bracket.BracketMatchLookup;
import com.padle.core.persistence.tournament.TournamentRegistrationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import java.util.*;
import java.util.stream.Stream;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
public class SoloRosterTeams {
    private final AmericanoTeamRepository teams;
    private final AmericanoMatchRepository matches;
    private final AmericanoRoundRepository rounds;
    private final TournamentRegistrationRepository registrations;
    private final PaymentRepository payments;
    private final BracketMatchLookup brackets;

    public void guard(Tournament tournament, List<Long> playerIds) {
        long id = tournament.getId();
        if (rounds.existsByTournamentIdAndPhaseIsNull(id)
                || rounds.existsByTournamentIdAndPhase(id, TournamentPhase.PLAYOFF)) {
            throw new SoloRosterException("solo.error.stage");
        }
        var bracketMatches = brackets.findParticipantsByTournamentId(id);
        var affectedMatches = bracketMatches.stream().filter(match -> match.includesAny(playerIds))
                .map(match -> "#" + match.id()).toList();
        if (!affectedMatches.isEmpty()) throw new SoloRosterException("solo.error.matches", String.join(", ", affectedMatches));
        if (!bracketMatches.isEmpty()) throw new SoloRosterException("solo.error.stage");
        var teamIds = involved(id, playerIds).stream().map(AmericanoTeam::getId).toList();
        var blocked = matches.findByTournamentIdOrderByRoundIdAscMatchNumberAsc(id).stream()
                .filter(match -> teamIds.contains(match.getTeam1Id()) || teamIds.contains(match.getTeam2Id())
                        || Stream.of(match.getTeam1Player1(), match.getTeam1Player2(), match.getTeam2Player1(), match.getTeam2Player2())
                        .filter(Objects::nonNull).anyMatch(player -> playerIds.contains(player.getId())))
                .map(match -> "#" + match.getId()).toList();
        if (!blocked.isEmpty()) throw new SoloRosterException("solo.error.matches", String.join(", ", blocked));
    }

    public boolean imported(long id) { return !teams.findByTournamentId(id).isEmpty(); }

    public void remove(long id, List<Long> players) {
        teams.deleteAll(involved(id, players));
        teams.flush();
    }

    public void pair(TournamentRegistration main, TournamentRegistration partner, boolean imported) {
        long id = main.getTournament().getId();
        var existing = involved(id, List.of(main.getPlayer().getId(), partner.getPlayer().getId()));
        if (main.getStatus() != RegistrationStatus.CONFIRMED) {
            teams.deleteAll(existing);
            return;
        }
        int next = teams.findMaxTeamNumber(id).orElse(0) + 1;
        Optional<AmericanoTeam> retained = existing.stream()
                .filter(team -> team.getPlayer1().getId().equals(main.getPlayer().getId())).findFirst()
                .or(() -> existing.stream().findFirst());
        var extras = existing.stream().filter(team -> retained.map(t -> !t.getId().equals(team.getId())).orElse(true)).toList();
        teams.deleteAll(extras);
        teams.flush();
        if (!imported && retained.isEmpty()) return;
        var team = retained.orElseGet(() -> AmericanoTeam.builder().tournament(main.getTournament())
                .teamNumber(next).currentPosition(0).registrationSource(RegistrationSource.WEBSITE).build());
        team.setPlayer1(main.getPlayer());
        team.setPlayer2(partner.getPlayer());
        team.setPlayer2Name(null);
        team.setPlayer2Phone(null);
        team.setStatus(AmericanoPlayerStatus.ACTIVE);
        syncAttendance(team, Boolean.TRUE.equals(main.getAttended()) && Boolean.TRUE.equals(partner.getAttended()), main.pairReadyAt(partner));
        team.setHasPaid(paid(main) && paid(partner));
        teams.save(team);
    }

    public void refresh(long tournamentId) {
        refresh(tournamentId, Set.of(), true);
    }

    public void refresh(long tournamentId, Set<Long> presenceChanges) {
        refresh(tournamentId, presenceChanges, false);
    }

    public void refreshImported(long tournamentId, List<AmericanoTeam> importedTeams) {
        if (!importedTeams.isEmpty()) refresh(tournamentId, importedTeams, Set.of(), true);
    }

    public void recordAttendance(AmericanoTeam team, boolean attended) {
        var rows = registrations.findByTournamentId(team.getTournament().getId()).stream()
                .filter(row -> Boolean.TRUE.equals(row.getIsActive()))
                .collect(Collectors.toMap(row -> row.getPlayer().getId(), row -> row));
        var mainStatuses = Set.of(RegistrationStatus.CONFIRMED, RegistrationStatus.PARTNER_INVITED,
                RegistrationStatus.PAIR_REGISTERED);
        Optional.ofNullable(rows.get(team.getPlayer1().getId()))
                .filter(first -> Boolean.TRUE.equals(first.getIsDoubleRegistration()) && mainStatuses.contains(first.getStatus()))
                .ifPresent(first -> {
            if (team.getPlayer2() == null && team.getPlayer2Name() != null && first.getPartner() == null
                    && first.getPartnerFirstName() != null && !first.getPartnerFirstName().isBlank()) {
                first.setAttended(attended);
                first.setPartnerAttended(attended);
            } else if (team.getPlayer2() != null) {
                Optional.ofNullable(rows.get(team.getPlayer2().getId()))
                        .filter(second -> Boolean.TRUE.equals(second.getIsDoubleRegistration())
                                && mainStatuses.contains(second.getStatus()))
                        .filter(second -> Objects.equals(first.getPairBookingId(), second.getPairBookingId()))
                        .filter(second -> first.getPartner() != null
                                && first.getPartner().getId().equals(second.getPlayer().getId()))
                        .ifPresent(second -> {
                            first.setAttended(attended);
                            second.setAttended(attended);
                        });
            }
        });
    }

    private void refresh(long tournamentId, Set<Long> presenceChanges, boolean allPresence) {
        refresh(tournamentId, teams.findByTournamentId(tournamentId), presenceChanges, allPresence);
    }

    private void refresh(long tournamentId, List<AmericanoTeam> selectedTeams,
                         Set<Long> presenceChanges, boolean allPresence) {
        var rows = registrations.findByTournamentId(tournamentId).stream().filter(row -> Boolean.TRUE.equals(row.getIsActive()))
                .collect(Collectors.toMap(row -> row.getPlayer().getId(), row -> row));
        var money = payments.findByTournamentId(tournamentId).stream()
                .collect(Collectors.groupingBy(payment -> payment.getRegistration().getId()));
        for (var team : selectedTeams) {
            var first = Optional.ofNullable(rows.get(team.getPlayer1().getId()));
            var second = team.getPlayer2() == null ? Optional.<TournamentRegistration>empty()
                    : Optional.ofNullable(rows.get(team.getPlayer2().getId()));
            boolean updatePresence = allPresence || Stream.of(first, second).flatMap(Optional::stream)
                    .anyMatch(row -> presenceChanges.contains(row.getId()));
            if (first.isPresent() && team.getPlayer2() == null && team.getPlayer2Name() != null
                    && !team.getPlayer2Name().isBlank()) {
                var row = first.orElseThrow();
                if (updatePresence) syncAttendance(team, Boolean.TRUE.equals(row.getAttended()) && Boolean.TRUE.equals(row.getPartnerAttended()), row.pairReadyAt(null));
                team.setHasPaid(paid(row, money.getOrDefault(row.getId(), List.of()))
                        && guestPaid(row, money.getOrDefault(row.getId(), List.of())));
                continue;
            }
            if (first.isEmpty() || second.isEmpty()) {
                if (updatePresence) syncAttendance(team, false, null);
                team.setHasPaid(false);
                continue;
            }
            var a = first.orElseThrow();
            var b = second.orElseThrow();
            boolean samePair = Boolean.TRUE.equals(a.getIsDoubleRegistration()) && Boolean.TRUE.equals(b.getIsDoubleRegistration())
                    && Objects.equals(a.getPairBookingId(), b.getPairBookingId())
                    && a.getPartner() != null && a.getPartner().getId().equals(b.getPlayer().getId());
            if (updatePresence) syncAttendance(team, samePair && Boolean.TRUE.equals(a.getAttended()) && Boolean.TRUE.equals(b.getAttended()), a.pairReadyAt(b));
            team.setHasPaid(samePair && paid(a, money.getOrDefault(a.getId(), List.of()))
                    && paid(b, money.getOrDefault(b.getId(), List.of())));
        }
    }

    private void syncAttendance(AmericanoTeam team, boolean attended, java.time.LocalDateTime readyAt) {
        boolean started = matches.findByTournamentIdOrderByRoundIdAscMatchNumberAsc(team.getTournament().getId()).stream()
                .anyMatch(match -> (match.getStartedAt() != null || match.getCompletedAt() != null || match.isCompleted()) && (Objects.equals(match.getTeam1Id(), team.getId())
                        || Objects.equals(match.getTeam2Id(), team.getId())));
        if (!Boolean.TRUE.equals(team.getAttended()) && attended && !started && team.getReadyAt() == null) team.setReadyAt(readyAt);
        if (!attended && !started) team.setReadyAt(null);
        team.setAttended(attended);
    }

    private boolean guestPaid(TournamentRegistration row, List<Payment> source) {
        return source.stream().filter(payment -> Boolean.TRUE.equals(payment.getIsActive()))
                .filter(payment -> Objects.equals(payment.getPairBookingId(), row.getPairBookingId()))
                .filter(payment -> payment.getNotes() != null && payment.getNotes().startsWith("PARTNER_PAYMENT"))
                .anyMatch(payment -> payment.getStatus() == PaymentStatus.PAID);
    }

    private boolean paid(TournamentRegistration row) { return paid(row, payments.findByRegistrationId(row.getId())); }

    private boolean paid(TournamentRegistration row, List<Payment> source) {
        return source.stream().filter(payment -> Boolean.TRUE.equals(payment.getIsActive()))
                .filter(payment -> PaymentService.isOwnPayment(payment, row))
                .anyMatch(payment -> payment.getStatus() == PaymentStatus.PAID);
    }

    private List<AmericanoTeam> involved(long event, List<Long> ids) {
        return teams.findByTournamentId(event).stream().filter(team -> ids.contains(team.getPlayer1().getId())
                || (team.getPlayer2() != null && ids.contains(team.getPlayer2().getId()))).toList();
    }
}
