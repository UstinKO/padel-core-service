package com.padle.core.application.conduct.playoff;

import com.padle.core.engines.playoff.TeamWaiting;
import com.padle.core.engines.playoff.QualificationSchedule;
import com.padle.core.application.conduct.playoff.PlayoffConduct.QualificationPreview;

import com.padle.core.application.conduct.americano.AmericanoPlayerStatus;
import com.padle.core.application.conduct.americano.PlayoffStage;
import com.padle.core.application.conduct.americano.TournamentPhase;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads.Match;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads.Team;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads;
import com.padle.core.application.registration.RegistrationPairPositions;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.registration.TournamentRegistrations.View;
import com.padle.core.application.registration.TournamentRegistrations;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.conduct.ConductCommandFailure;
import lombok.RequiredArgsConstructor;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@RequiredArgsConstructor
public final class TeamQualificationScheduling {
    private final TeamPlayoffReads reads;
    private final TournamentRegistrations registrations;

    public record Snapshot(List<Team> teams, List<QualificationSchedule.Team> inputs,
                    List<QualificationSchedule.Meeting> meetings, Map<Long, TeamWaiting.Waiting> waiting) {}

    public Snapshot snapshot(long tournamentId, Long excludedMatch) {
        var roster = reads.activeTeams(tournamentId);
        var allTeams = reads.teams(tournamentId);
        var all = reads.matches(tournamentId).stream()
                .filter(m -> !Objects.equals(excludedMatch, m.getId())).toList();
        var qualification = all.stream().filter(m -> m.getPhase() == TournamentPhase.QUALIFICATION)
                .filter(m -> m.isCompleted() || m.isActive()).toList();
        var now = LocalDateTime.now();
        var waiting = allTeams.stream().collect(Collectors.toMap(Team::getId,
                t -> waiting(t, all, now)));
        var inputs = roster.stream().map(t -> {
            var played = qualification.stream().filter(m -> contains(m, t.getId())).toList();
            var first = played.stream().findFirst();
            Boolean won = first.isEmpty() || !first.orElseThrow().isCompleted() ? null
                    : first.orElseThrow().getTeam1Id().equals(t.getId()) == first.orElseThrow().isTeam1Winner();
            boolean ready = Boolean.TRUE.equals(t.getAttended()) && played.size() < 2
                    && all.stream().filter(m -> contains(m, t.getId())).noneMatch(Match::isActive);
            return new QualificationSchedule.Team(t.getId(), t.getTeamNumber(), ready, won,
                    Objects.requireNonNullElse(waiting.get(t.getId()).currentSeconds(), 0L));
        }).toList();
        var fixtures = qualification.stream().filter(m -> m.getTeam1Id() != null && m.getTeam2Id() != null)
                .map(m -> new QualificationSchedule.Meeting(m.getTeam1Id(), m.getTeam2Id())).toList();
        var fullInputs = new ArrayList<>(inputs);
        var represented = allTeams.stream()
                .flatMap(t -> Stream.of(t.getPlayer1(), t.getPlayer2())).filter(Objects::nonNull)
                .map(player -> player.getId()).collect(Collectors.toSet());
        var rows = registrations.orderedRoster(tournamentId);
        var positions = RegistrationPairPositions.computeDisplayedPositions(rows.stream().map(View::pairPosition).toList());
        var groups = new HashSet<Long>();
        rows.stream().filter(r -> Boolean.TRUE.equals(r.isActive()) && r.status() == RegistrationStatus.CONFIRMED)
                .filter(r -> r.partner() != null || (r.partnerFirstName() != null && !r.partnerFirstName().isBlank()))
                .filter(r -> !represented.contains(r.pairPosition().groupId()))
                .filter(r -> groups.add(r.pairPosition().groupId()))
                .forEach(r -> fullInputs.add(new QualificationSchedule.Team(-r.id(),
                        positions.get(r.pairPosition().groupId()), false, null, 0)));
        return new Snapshot(allTeams, List.copyOf(fullInputs), fixtures, waiting);
    }

    public boolean hasSuggestions(long tournamentId) {
        var state = snapshot(tournamentId, null);
        return !QualificationSchedule.suggest(state.inputs(), state.meetings()).isEmpty();
    }

    public boolean hasPendingRoster(long tournamentId) {
        return snapshot(tournamentId, null).inputs().stream().anyMatch(team -> team.id() < 0);
    }

    public QualificationPreview preview(long tournamentId, long first, long second, Long excludedMatch) {
        var state = snapshot(tournamentId, excludedMatch);
        var result = QualificationSchedule.check(state.inputs(), state.meetings(),
                new QualificationSchedule.Meeting(first, second));
        var numbers = state.inputs().stream().filter(t -> result.stranded().contains(t.id()))
                .map(t -> (long) t.number()).sorted().toList();
        return new QualificationPreview(result.safe(), result.repeat(), numbers,
                result.safe() ? "safe" : result.repeat() ? "repeat" : "remainder");
    }

    public void validate(long tournamentId, long first, long second, Long excludedMatch, boolean override, String reason) {
        var result = preview(tournamentId, first, second, excludedMatch);
        if (override && (reason == null || reason.isBlank() || reason.length() > 500)) {
            throw ConductCommandFailure.rejected("team_playoff.schedule.override_reason");
        }
        if (!result.safe() && !override) {
            throw ConductCommandFailure.rejected("team_playoff.schedule." + result.reason());
        }
    }

    public static TeamWaiting.Waiting waiting(Team team, List<Match> all, LocalDateTime now) {
        long teamId = team.getId();
        var intervals = all.stream().filter(m -> contains(m, teamId)).map(m -> {
            boolean lost = (m.isCompleted() || m.getCompletedAt() != null) && m.getPlayoffStage() != null && m.getTeam1Games() != null && m.getTeam2Games() != null
                    && (m.getTeam1Id().equals(teamId) != m.isTeam1Winner());
            boolean terminal = lost || m.getPlayoffStage() == PlayoffStage.FINAL;
            return new TeamWaiting.Interval(m.getId(), m.getStartedAt(), m.getCompletedAt(), terminal,
                    m.getPlayoffStage() == null ? "QUALIFICATION" : m.getPlayoffStage().name(),
                    m.isCompleted() || m.getCompletedAt() != null);
        }).toList();
        var scheduled = team.getPlannedStart();
        var ended = team.getFinishedAt();
        boolean closed = team.getTournamentStatus() == TournamentStatus.FINALIZADO
                || team.getTournamentStatus() == TournamentStatus.CANCELADO;
        boolean eligible = team.getStatus() == AmericanoPlayerStatus.ACTIVE && !closed;
        if (!eligible && ended == null) ended = team.getWaitingStoppedAt();
        return TeamWaiting.calculate(new TeamWaiting.Context(team.getReadyAt(), scheduled, ended,
                Boolean.TRUE.equals(team.getAttended()), eligible), intervals, now);
    }

    private static boolean contains(Match match, long teamId) {
        return Objects.equals(match.getTeam1Id(), teamId) || Objects.equals(match.getTeam2Id(), teamId);
    }
}
