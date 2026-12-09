package com.padle.core.persistence.conduct.americano;

import com.padle.core.application.conduct.americano.AmericanoConduct.PlayerName;
import com.padle.core.application.conduct.americano.TournamentPhase;
import com.padle.core.application.roundrobin.RoundRobinReadSet;
import com.padle.core.application.roundrobin.RoundRobinStorage;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.persistence.tournament.TournamentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class JpaRoundRobinStorage implements RoundRobinStorage {
    private final TournamentRepository tournaments;
    private final PlayerRepository profiles;
    private final AmericanoTeamRepository teams;
    private final AmericanoRoundRepository rounds;
    private final AmericanoMatchRepository matches;
    private final JpaRoundRobinReadAdapter reading;
    private final RoundRobinStorageMapper mapper;

    @Override
    public List<Team> teams(long tournamentId) {
        return teams.findByTournamentId(tournamentId).stream().map(mapper::team).toList();
    }

    @Override
    public Optional<Team> team(long teamId) {
        return teams.findById(teamId).map(mapper::team);
    }

    @Override
    public Optional<Team> teamByFirstPlayer(long tournamentId, long playerId) {
        return teams.findByTournamentIdAndPlayer1Id(tournamentId, playerId).map(mapper::team);
    }

    @Override
    public Optional<Team> teamByPlayer(long tournamentId, long playerId) {
        return teamByFirstPlayer(tournamentId, playerId)
                .or(() -> teams.findByTournamentIdAndPlayer2Id(tournamentId, playerId).map(mapper::team));
    }

    @Override
    public List<Team> addTeams(long tournamentId, List<Team> input) {
        var event = tournaments.getReferenceById(tournamentId);
        return teams.saveAll(input.stream().map(t -> AmericanoTeam.builder().tournament(event)
                .player1(player(t.getPlayer1())).player2(player(t.getPlayer2()))
                .player2Name(t.getPlayer2Name()).player2Phone(t.getPlayer2Phone())
                .teamNumber(t.getTeamNumber()).currentPosition(t.getCurrentPosition()).status(t.getStatus())
                .build()).toList()).stream().map(mapper::team).toList();
    }

    @Override
    public void saveStatistics(Team team) {
        mapper.updateStatistics(team, teams.getReferenceById(team.getId()));
    }

    @Override
    public List<Round> rounds(long tournamentId) {
        return rounds.findByTournamentIdOrderByRoundNumberAsc(tournamentId).stream().map(mapper::round).toList();
    }

    @Override
    public Optional<Round> round(long roundId) {
        return rounds.findById(roundId).map(mapper::round);
    }

    @Override
    public Optional<Integer> maxRoundNumber(long tournamentId) {
        return rounds.findMaxRoundNumber(tournamentId);
    }

    @Override
    public boolean hasCircleRounds(long tournamentId) {
        return rounds.existsByTournamentIdAndPhaseIsNull(tournamentId);
    }

    @Override
    public long completedMatches(long roundId) {
        return matches.countCompletedMatchesInRound(roundId);
    }

    @Override
    public long totalMatches(long roundId) {
        return matches.countByRoundId(roundId);
    }

    @Override
    public Round addRound(Round round) {
        var row = AmericanoRound.builder().tournament(tournaments.getReferenceById(round.getTournamentId()))
                .roundNumber(round.getRoundNumber()).phase(round.getPhase()).scoringMode(round.getScoringMode())
                .pointsPerMatch(round.getPointsPerMatch()).courts(round.getCourts()).isDoubles(true)
                .note(round.getNote()).build();
        mapper.updateRound(round, row);
        round.setId(rounds.save(row).getId());
        return round;
    }

    @Override
    public void saveRound(Round round) {
        mapper.updateRound(round, rounds.getReferenceById(round.getId()));
    }

    @Override
    public Optional<Match> match(long matchId) {
        return matches.findById(matchId).map(mapper::match);
    }

    @Override
    public List<Match> matches(long tournamentId) {
        return matches.findByTournamentIdOrderByRoundIdAscMatchNumberAsc(tournamentId)
                .stream().map(mapper::match).toList();
    }

    @Override
    public List<Match> roundMatches(long roundId) {
        return matches.findByRoundId(roundId).stream().map(mapper::match).toList();
    }

    @Override
    public List<Match> additionalMatches(long tournamentId) {
        return matches.findByTournamentIdAndPhase(tournamentId, TournamentPhase.PLACEMENT)
                .stream().map(mapper::match).toList();
    }

    @Override
    public Match addMatch(Match match) {
        var round = rounds.getReferenceById(match.getRound().getId());
        var row = AmericanoMatch.builder().round(round)
                .tournament(tournaments.getReferenceById(match.getTournamentId()))
                .matchNumber(match.getMatchNumber()).team1Id(match.getTeam1Id()).team2Id(match.getTeam2Id())
                .team1Player1(player(match.getTeam1Player1())).team1Player2(player(match.getTeam1Player2()))
                .team2Player1(player(match.getTeam2Player1())).team2Player2(player(match.getTeam2Player2()))
                .isDoubles(true).courtNumber(match.getCourtNumber()).placementStart(match.getPlacementStart())
                .note(match.getNote()).roundRobinRequestId(match.getRoundRobinRequestId()).build();
        mapper.updateMatch(match, row);
        match.setId(matches.save(row).getId());
        round.getMatches().add(row);
        return match;
    }

    @Override
    public void saveResult(Match match) {
        mapper.updateMatch(match, matches.getReferenceById(match.getId()));
    }

    @Override
    public RoundRobinReadSet initializedRanking(long tournamentId, List<Team> inputTeams, List<Round> inputRounds) {
        var rows = inputTeams.stream().map(t -> teams.getReferenceById(t.getId())).toList();
        var schedule = inputRounds.stream().map(r -> rounds.getReferenceById(r.getId())).toList();
        return reading.fromLoaded(tournaments.getReferenceById(tournamentId), rows, schedule);
    }

    private PlayerPadel player(PlayerName profile) {
        return profile == null ? null : profiles.getReferenceById(profile.id());
    }
}
