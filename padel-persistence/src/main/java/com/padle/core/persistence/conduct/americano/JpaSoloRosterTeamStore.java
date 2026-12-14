package com.padle.core.persistence.conduct.americano;

import com.padle.core.application.conduct.americano.AmericanoPlayerStatus;
import com.padle.core.application.conduct.americano.SoloRosterTeamStore;
import com.padle.core.application.conduct.americano.TournamentPhase;
import com.padle.core.application.registration.RegistrationSource;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.persistence.tournament.TournamentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
class JpaSoloRosterTeamStore implements SoloRosterTeamStore {
    private final AmericanoTeamRepository teams;
    private final AmericanoRoundRepository rounds;
    private final AmericanoMatchRepository matches;
    private final TournamentRepository tournaments;
    private final PlayerRepository players;
    private final SoloRosterTeamMapper mapper;

    @Override
    public List<Team> teams(long tournamentId) {
        return teams.findByTournamentId(tournamentId).stream().map(mapper::snapshot).toList();
    }

    @Override
    public List<Match> matches(long tournamentId) {
        return matches.findByTournamentIdOrderByRoundIdAscMatchNumberAsc(tournamentId)
                .stream().map(mapper::snapshot).toList();
    }

    @Override
    public boolean hasLockedRound(long tournamentId) {
        return rounds.existsByTournamentIdAndPhaseIsNull(tournamentId)
                || rounds.existsByTournamentIdAndPhase(tournamentId, TournamentPhase.PLAYOFF);
    }

    @Override
    public int nextTeamNumber(long tournamentId) {
        return teams.findMaxTeamNumber(tournamentId).orElse(0) + 1;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void deleteTeams(List<Long> teamIds) {
        teams.deleteAllById(teamIds);
        teams.flush();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void savePair(Pair pair) {
        var team = Optional.ofNullable(pair.teamId()).map(teams::getReferenceById)
                .orElseGet(() -> AmericanoTeam.builder().tournament(tournaments.getReferenceById(pair.tournamentId()))
                        .teamNumber(pair.newTeamNumber()).currentPosition(0)
                        .registrationSource(RegistrationSource.WEBSITE).build());
        team.setPlayer1(players.getReferenceById(pair.player1Id()));
        team.setPlayer2(players.getReferenceById(pair.player2Id()));
        team.setPlayer2Name(null);
        team.setPlayer2Phone(null);
        team.setStatus(AmericanoPlayerStatus.ACTIVE);
        applyState(team, pair.state());
        teams.saveAndFlush(team);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void updateState(long teamId, State state) {
        applyState(teams.getReferenceById(teamId), state);
    }

    private void applyState(AmericanoTeam team, State state) {
        team.setHasPaid(state.paid());
        team.setAttended(state.attended());
        team.setReadyAt(state.readyAt());
    }
}
