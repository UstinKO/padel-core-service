package com.padle.core.persistence.conduct.americano;

import com.padle.core.application.conduct.americano.AmericanoPlayerStatus;
import com.padle.core.application.conduct.americano.PlayoffStage;
import com.padle.core.application.conduct.americano.TournamentPhase;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Repository
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class JpaTeamPlayoffReads implements TeamPlayoffReads {
    private final AmericanoTeamRepository teams;
    private final AmericanoRoundRepository rounds;
    private final AmericanoMatchRepository matches;
    private final TeamPlayoffReadMapper mapper;

    @Override
    public List<Round> rounds(long tournamentId, TournamentPhase phase) {
        return rounds.findByTournamentIdAndPhase(tournamentId, phase).stream().map(mapper::round).toList();
    }

    @Override
    public Optional<Match> match(long matchId) {
        return matches.findById(matchId).map(row -> matchViews(List.of(row)).get(0));
    }

    @Override
    public List<Match> matches(long tournamentId) {
        return matchViews(matches.findByTournamentIdOrderByRoundIdAscMatchNumberAsc(tournamentId));
    }

    @Override
    public List<Match> matches(long tournamentId, TournamentPhase phase) {
        return matchViews(matches.findByTournamentIdAndPhase(tournamentId, phase));
    }

    @Override
    public List<Match> stageMatches(long tournamentId, PlayoffStage stage) {
        return matchViews(matches.findByTournamentIdAndPlayoffStage(tournamentId, stage));
    }

    @Override
    public Optional<Team> team(long teamId) {
        return teams.findById(teamId).map(mapper::team);
    }

    @Override
    public List<Team> teams(long tournamentId) {
        return teams.findByTournamentId(tournamentId).stream().map(mapper::team).toList();
    }

    @Override
    public List<Team> activeTeams(long tournamentId) {
        return teams.findByTournamentIdAndStatus(tournamentId, AmericanoPlayerStatus.ACTIVE)
                .stream().map(mapper::team).toList();
    }

    @Override
    public List<Team> ranking(long tournamentId) {
        return teams.findPlayoffRankingByTournamentId(tournamentId).stream().map(mapper::team).toList();
    }

    @Override
    public Set<Long> conductIds(List<Long> tournamentIds) {
        return tournamentIds.isEmpty() ? Set.of() : Set.copyOf(rounds.findTeamPlayoffConductIds(tournamentIds));
    }

    @Override
    public OpponentFacts opponentFacts(long tournamentId) {
        var fixtures = matches.findByTournamentIdOrderByRoundIdAscMatchNumberAsc(tournamentId)
                .stream().map(mapper::opponentMatch).toList();
        var ranking = teams.findPlayoffRankingByTournamentId(tournamentId)
                .stream().map(mapper::opponentTeam).toList();
        return new OpponentFacts(fixtures, ranking);
    }

    private List<Match> matchViews(List<AmericanoMatch> rows) {
        var ids = rows.stream().flatMap(row -> Stream.of(row.getTeam1Id(), row.getTeam2Id()))
                .filter(Objects::nonNull).distinct().toList();
        var slots = teams.findAllById(ids).stream()
                .collect(Collectors.toMap(AmericanoTeam::getId, mapper::slot));
        return rows.stream().map(row -> mapper.match(row, slots.get(row.getTeam1Id()), slots.get(row.getTeam2Id())))
                .toList();
    }
}
