package com.padle.core.padelcoreservice.service.americano;

import com.padle.core.application.roundrobin.RoundRobinScheduling;
import com.padle.core.application.roundrobin.RoundRobinMatchCommands;
import com.padle.core.application.roundrobin.RoundRobinFinishCommand;
import com.padle.core.application.roundrobin.RoundRobinNotFound;
import com.padle.core.application.roundrobin.RoundRobinPositionCommand;
import com.padle.core.application.roundrobin.RoundRobinRankingQuery;
import com.padle.core.persistence.conduct.americano.JpaRoundRobinFinishAdapter;
import com.padle.core.persistence.conduct.americano.JpaRoundRobinPositionAdapter;
import com.padle.core.application.roundrobin.RoundRobinStorage;
import com.padle.core.padelcoreservice.dto.americano.TeamAmericanoRankingDto;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.mapper.americano.RoundRobinRankingMapper;
import com.padle.core.persistence.conduct.americano.RoundRobinFinishMapper;
import com.padle.core.persistence.conduct.americano.RoundRobinPositionMapper;
import jakarta.persistence.EntityManager;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.conduct.americano.AmericanoMatch;
import com.padle.core.persistence.conduct.americano.AmericanoRound;
import com.padle.core.persistence.conduct.americano.AmericanoTeam;
import com.padle.core.application.conduct.americano.RoundRobinScoringMode;
import com.padle.core.application.conduct.americano.AmericanoRoundStatus;
import com.padle.core.application.conduct.americano.TournamentPhase;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.registration.TournamentRegistrations;
import com.padle.core.persistence.tournament.TournamentRepository;
import com.padle.core.persistence.conduct.americano.AmericanoMatchRepository;
import com.padle.core.persistence.conduct.americano.AmericanoRoundRepository;
import com.padle.core.persistence.conduct.americano.AmericanoTeamRepository;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Answers;
import org.mapstruct.factory.Mappers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.mock;

@ExtendWith(MockitoExtension.class)
class RoundRobinWriteOrderTest {
    private static final Long ID = 42L;
    @Mock RoundRobinRankingQuery query;
    @Mock RoundRobinStorage storage;
    @Mock RoundRobinRankingMapper mapper;
    @Mock TournamentRepository tournaments;
    @Mock TournamentRegistrations registrations;
    @Mock AmericanoTeamRepository teams;
    @Mock AmericanoRoundRepository rounds;
    @Mock AmericanoMatchRepository matches;
    private final Map<Long, AmericanoTeam> managed = new HashMap<>();
    private Tournament managedEvent;
    private TeamAmericanoService service;

    @BeforeEach
    void connectTheRealCommandAndAdapter() {
        var entities = mock(EntityManager.class, invocation -> {
            if (invocation.getMethod().getName().equals("getReference")) {
                if (invocation.getArgument(0) == Tournament.class) {
                    assertThat(managedEvent).isNotNull();
                    assertThat(managedEvent.getId()).isEqualTo((Long) invocation.getArgument(1));
                    return managedEvent;
                }
                var team = managed.get(invocation.getArgument(1));
                assertThat(team).isNotNull();
                return team;
            }
            return Answers.RETURNS_DEFAULTS.answer(invocation);
        });
        var adapter = new JpaRoundRobinPositionAdapter(rounds, teams, matches,
                Mappers.getMapper(RoundRobinPositionMapper.class), entities);
        var positions = new RoundRobinPositionCommand(adapter);
        var finish = new JpaRoundRobinFinishAdapter(tournaments, rounds, teams,
                Mappers.getMapper(RoundRobinFinishMapper.class), entities);
        var finishCommand = new RoundRobinFinishCommand(finish, positions, query);
        service = new TeamAmericanoService(null, query, positions, finishCommand, mapper,
                null, new RoundRobinScheduling(null, registrations, storage, query), storage, new RoundRobinMatchCommands(storage, positions));
    }

    @Test
    void emptyPositionsDoNotRequireAnEventOrInitialization() {
        service.updateTeamPositions(ID);
        var calls = inOrder(rounds, teams, matches);
        calls.verify(rounds).findByTournamentIdOrderByRoundNumberAsc(ID);
        calls.verify(teams).findByTournamentId(ID);
        calls.verify(matches).findByTournamentIdOrderByRoundIdAscMatchNumberAsc(ID);
        calls.verify(teams).saveAll(List.of());
        calls.verifyNoMoreInteractions();
        verifyNoInteractions(tournaments, registrations, query, storage, mapper);
    }

    @Test
    void nullModeUsesPointsAndAppliesPositionsToTheOriginalUnsortedTeams() {
        var low = team(1, 1);
        var high = team(2, 2);
        high.setTotalScore(20);
        when(rounds.findByTournamentIdOrderByRoundNumberAsc(ID)).thenReturn(List.of(new AmericanoRound()));
        when(teams.findByTournamentId(ID)).thenReturn(List.of(low, high));
        service.updateTeamPositions(ID);
        assertThat(low.getCurrentPosition()).isEqualTo(2);
        assertThat(high.getCurrentPosition()).isEqualTo(1);
        verify(teams).saveAll(List.of(high, low));
        assertThat(low.getMatchesWon()).isZero();
        assertThat(high.getTotalScore()).isEqualTo(20);
    }

    @Test
    void setsKeepsSharedPositionsAndSaveOrderWithoutReplacingEntities() {
        var first = team(1, 1);
        var second = team(2, 2);
        var third = team(3, 3);
        first.setMatchesWon(1);
        second.setMatchesWon(1);
        var round = new AmericanoRound();
        round.setScoringMode(RoundRobinScoringMode.SETS);
        when(rounds.findByTournamentIdOrderByRoundNumberAsc(ID)).thenReturn(List.of(round));
        when(teams.findByTournamentId(ID)).thenReturn(List.of(third, second, first));
        service.updateTeamPositions(ID);
        assertThat(List.of(first, second, third)).extracting(AmericanoTeam::getCurrentPosition)
                .containsExactly(1, 1, 3);
        verify(teams).saveAll(List.of(first, second, third));
    }

    @Test
    void cancellationStopsBeforeReadingCounters() {
        when(tournaments.findById(ID)).thenReturn(Optional.of(event(TournamentStatus.CANCELADO)));
        assertThatThrownBy(() -> service.finishTournament(ID)).isInstanceOf(InvalidStateException.class)
                .hasMessage("round_robin.error.finished");
        verifyNoInteractions(rounds, teams, matches, query, mapper);
    }

    @Test
    void setsUsesCircleMeetingsButIgnoresPlacementWhenSavingPlaces() {
        var first = team(1, 1);
        var second = team(2, 2);
        var third = team(3, 3);
        first.setMatchesWon(2);
        second.setMatchesWon(2);
        var circle = new AmericanoRound();
        circle.setScoringMode(RoundRobinScoringMode.SETS);
        var placement = new AmericanoRound();
        placement.setPhase(TournamentPhase.PLACEMENT);
        var meeting = AmericanoMatch.builder().round(circle).team1Id(2L).team2Id(1L)
                .team1Score(6).team2Score(4).status(AmericanoRoundStatus.COMPLETED).build();
        var extra = AmericanoMatch.builder().round(placement).team1Id(1L).team2Id(2L)
                .team1Score(6).team2Score(0).status(AmericanoRoundStatus.COMPLETED).build();
        when(rounds.findByTournamentIdOrderByRoundNumberAsc(ID)).thenReturn(List.of(circle, placement));
        when(teams.findByTournamentId(ID)).thenReturn(List.of(third, first, second));
        when(matches.findByTournamentIdOrderByRoundIdAscMatchNumberAsc(ID)).thenReturn(List.of(extra, meeting));
        service.updateTeamPositions(ID);
        verify(teams).saveAll(List.of(second, first, third));
        assertThat(List.of(first, second, third)).extracting(AmericanoTeam::getCurrentPosition)
                .containsExactly(2, 1, 3);
    }

    @Test
    void absentCircleShortCircuitsTeamsButCountersAreReadFirst() {
        when(tournaments.findById(ID)).thenReturn(Optional.of(event(TournamentStatus.CERRADO)));
        when(rounds.findMaxRoundNumber(ID)).thenReturn(Optional.of(5));
        when(rounds.countCompletedRounds(ID)).thenReturn(2);
        assertThatThrownBy(() -> service.finishTournament(ID)).isInstanceOf(InvalidStateException.class)
                .hasMessage("No se puede finalizar. Quedan 3 rondas sin completar.");
        var calls = inOrder(tournaments, rounds);
        calls.verify(tournaments).findById(ID);
        calls.verify(rounds).findMaxRoundNumber(ID);
        calls.verify(rounds).countCompletedRounds(ID);
        calls.verify(rounds).existsByTournamentIdAndPhaseIsNull(ID);
        calls.verifyNoMoreInteractions();
        verifyNoInteractions(teams, matches, query);
    }

    @Test
    void pendingCounterStillChecksInitializationBeforeRejecting() {
        when(tournaments.findById(ID)).thenReturn(Optional.of(event(TournamentStatus.CERRADO)));
        when(rounds.findMaxRoundNumber(ID)).thenReturn(Optional.of(5));
        when(rounds.countCompletedRounds(ID)).thenReturn(2);
        when(rounds.existsByTournamentIdAndPhaseIsNull(ID)).thenReturn(true);
        when(teams.findByTournamentId(ID)).thenReturn(List.of(team(1, 1)));
        assertThatThrownBy(() -> service.finishTournament(ID)).isInstanceOf(InvalidStateException.class)
                .hasMessageContaining("Quedan 3");
        verify(teams).findByTournamentId(ID);
        verifyNoMoreInteractions(teams);
        verifyNoInteractions(matches, query);
    }

    @Test
    void finishWritesPositionsThenStateAndOnlyThenComposesTheResponse() {
        var event = event(TournamentStatus.FINALIZADO);
        var team = team(1, 1);
        var response = TeamAmericanoRankingDto.builder().tournamentId(ID).build();
        when(tournaments.findById(ID)).thenReturn(Optional.of(event));
        when(rounds.findMaxRoundNumber(ID)).thenReturn(Optional.of(1));
        when(rounds.countCompletedRounds(ID)).thenReturn(1);
        when(rounds.existsByTournamentIdAndPhaseIsNull(ID)).thenReturn(true);
        when(teams.findByTournamentId(ID)).thenReturn(List.of(team));
        when(mapper.toDto(any())).thenReturn(response);
        assertThat(service.finishTournament(ID)).isSameAs(response);
        assertThat(team.getCurrentPosition()).isEqualTo(1);
        var calls = inOrder(tournaments, rounds, teams, matches, query, mapper);
        calls.verify(tournaments).findById(ID);
        calls.verify(rounds).findMaxRoundNumber(ID);
        calls.verify(rounds).countCompletedRounds(ID);
        calls.verify(rounds).existsByTournamentIdAndPhaseIsNull(ID);
        calls.verify(teams).findByTournamentId(ID);
        calls.verify(rounds).findByTournamentIdOrderByRoundNumberAsc(ID);
        calls.verify(teams).findByTournamentId(ID);
        calls.verify(matches).findByTournamentIdOrderByRoundIdAscMatchNumberAsc(ID);
        calls.verify(teams).saveAll(List.of(team));
        calls.verify(tournaments).save(event);
        calls.verify(query).ranking(ID);
        calls.verify(mapper).toDto(any());
        calls.verifyNoMoreInteractions();
    }

    @Test
    void missingEventInTheCommandRetainsTheFacadeErrorAndDoesNotReadRounds() {
        assertThatThrownBy(() -> service.finishTournament(ID)).isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Tournament not found: 42");
        verify(tournaments).findById(ID);
        verifyNoMoreInteractions(tournaments);
        verifyNoInteractions(rounds, teams, matches, query, mapper);
    }

    @Test
    void missingMaximumFallsBackToZeroWithoutClampingTheRemainingCount() {
        when(tournaments.findById(ID)).thenReturn(Optional.of(event(TournamentStatus.CERRADO)));
        when(rounds.countCompletedRounds(ID)).thenReturn(2);
        assertThatThrownBy(() -> service.finishTournament(ID)).isInstanceOf(InvalidStateException.class)
                .hasMessage("No se puede finalizar. Quedan -2 rondas sin completar.");
        verifyNoInteractions(teams, matches, query, mapper);
    }

    @Test
    void missingRankingAfterTheStateChangeRetainsTheFacadeError() {
        var event = event(TournamentStatus.CERRADO);
        when(tournaments.findById(ID)).thenReturn(Optional.of(event));
        when(rounds.existsByTournamentIdAndPhaseIsNull(ID)).thenReturn(true);
        when(teams.findByTournamentId(ID)).thenReturn(List.of(team(1, 1)));
        when(query.ranking(ID)).thenThrow(new RoundRobinNotFound(ID));
        assertThatThrownBy(() -> service.finishTournament(ID)).isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Tournament not found: 42");
        assertThat(event.getEstado()).isEqualTo(TournamentStatus.FINALIZADO);
        verify(tournaments).save(event);
        verifyNoInteractions(mapper);
    }

    private AmericanoTeam team(long id, int number) {
        var team = AmericanoTeam.builder().id(id).teamNumber(number).currentPosition(9).build();
        managed.put(id, team);
        return team;
    }

    private Tournament event(TournamentStatus state) {
        managedEvent = Tournament.builder().id(ID).estado(state).build();
        return managedEvent;
    }
}
