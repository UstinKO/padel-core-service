package com.padle.core.padelcoreservice.service.americano;

import com.padle.core.application.conduct.playoff.TeamPlayoffQuarterFinals;
import com.padle.core.application.conduct.playoff.TeamQualificationScheduling;
import com.padle.core.engines.playoff.PlayoffMatchingEngine;
import com.padle.core.application.conduct.playoff.TeamPlayoffMatchCommands;
import com.padle.core.application.conduct.playoff.TeamPlayoffParticipants;
import com.padle.core.persistence.conduct.americano.JpaTeamPlayoffWrites;
import com.padle.core.persistence.conduct.americano.TeamPlayoffWriteMapper;
import com.padle.core.padelcoreservice.mapper.TeamPlayoffRoundMapper;
import com.padle.core.persistence.conduct.americano.JpaTeamPlayoffReads;
import com.padle.core.persistence.conduct.americano.TeamPlayoffReadMapper;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.conduct.americano.AmericanoMatch;
import com.padle.core.persistence.conduct.americano.AmericanoRound;
import com.padle.core.persistence.conduct.americano.AmericanoTeam;
import com.padle.core.application.conduct.americano.AmericanoPlayerStatus;
import com.padle.core.application.conduct.americano.AmericanoRoundStatus;
import com.padle.core.application.conduct.americano.TournamentPhase;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.persistence.tournament.TournamentRegistrationRepository;
import com.padle.core.application.registration.TournamentRegistrations;
import com.padle.core.persistence.tournament.TournamentRepository;
import com.padle.core.persistence.conduct.americano.AmericanoMatchRepository;
import com.padle.core.persistence.conduct.americano.AmericanoRoundRepository;
import com.padle.core.persistence.conduct.americano.AmericanoTeamRepository;
import com.padle.core.application.conduct.playoff.SoloRosterTeams;
import com.padle.core.padelcoreservice.service.WebSocketService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;
import com.padle.core.padelcoreservice.mapper.TeamPlayingSideMapper;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Отметка команды Team Playoff как «не пришла» — не должна трогать команды с уже
 * созданными матчами квалификации и должна немедленно исключаться из подсчёта активных команд,
 * который {@code canInitPlayoff}/{@code initPlayoff} используют для размера сетки.
 */
class TeamPlayoffServiceNoShowTest {

    private final AmericanoTeamRepository teamRepository = mock(AmericanoTeamRepository.class);
    private final AmericanoMatchRepository matchRepository = mock(AmericanoMatchRepository.class);
    private final AmericanoRoundRepository roundRepository = mock(AmericanoRoundRepository.class);
    private final TournamentRepository tournamentRepository = mock(TournamentRepository.class);

    private final TeamPlayoffReadMapper readMapper = Mappers.getMapper(TeamPlayoffReadMapper.class);
    private final JpaTeamPlayoffReads reads = new JpaTeamPlayoffReads(teamRepository, roundRepository,
            matchRepository, readMapper);
    private final TeamPlayoffReadService readService = new TeamPlayoffReadService(reads,
            Mappers.getMapper(TeamPlayingSideMapper.class), Mappers.getMapper(TeamPlayoffRoundMapper.class), null);
    private final JpaTeamPlayoffWrites writes = new JpaTeamPlayoffWrites(
            tournamentRepository, mock(PlayerRepository.class), mock(TournamentRegistrationRepository.class), teamRepository, roundRepository, matchRepository,
            Mappers.getMapper(TeamPlayoffWriteMapper.class), readMapper);
    private final TeamPlayoffService service = PlayoffServiceFixture.create(
            readService, writes, new TeamPlayoffMatchCommands(writes), mock(TeamPlayoffParticipants.class), mock(TournamentRegistrations.class),
            mock(WebSocketService.class), mock(PlayoffMatchingEngine.class), mock(SoloRosterTeams.class),
            mock(TeamQualificationScheduling.class), mock(TeamPlayoffQuarterFinals.class), reads);

    private Tournament tournament;
    private AmericanoTeam team;

    @BeforeEach
    void setUp() {
        tournament = Tournament.builder().id(100L).build();
        team = AmericanoTeam.builder()
                .id(1L)
                .tournament(tournament)
                .teamNumber(1)
                .status(AmericanoPlayerStatus.ACTIVE)
                .build();
        when(teamRepository.findById(1L)).thenReturn(Optional.of(team));
        when(teamRepository.save(any(AmericanoTeam.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void markNoShow_equipoSinPartidos_pasaAEstadoNoShow() {
        when(matchRepository.findByTournamentIdAndPhase(100L, TournamentPhase.QUALIFICATION))
                .thenReturn(List.of());
        when(teamRepository.findByTournamentIdAndStatus(100L, AmericanoPlayerStatus.ACTIVE))
                .thenReturn(List.of());

        var result = service.markNoShow(1L);

        assertThat(result.getStatus()).isEqualTo(AmericanoPlayerStatus.NO_SHOW);
        verify(teamRepository).save(team);
    }

    @Test
    void markNoShow_equipoConPartidoDeCalificacion_lanzaExcepcionYNoCambiaEstado() {
        AmericanoMatch existingMatch = AmericanoMatch.builder().id(10L).team1Id(1L).team2Id(2L).build();
        when(matchRepository.findByTournamentIdAndPhase(100L, TournamentPhase.QUALIFICATION))
                .thenReturn(List.of(existingMatch));

        assertThatThrownBy(() -> service.markNoShow(1L))
                .isInstanceOf(InvalidStateException.class);

        assertThat(team.getStatus()).isEqualTo(AmericanoPlayerStatus.ACTIVE);
    }

    @Test
    void markNoShow_equipoYaNoActivo_lanzaExcepcion() {
        team.setStatus(AmericanoPlayerStatus.DROPPED_OUT);

        assertThatThrownBy(() -> service.markNoShow(1L))
                .isInstanceOf(InvalidStateException.class);
    }

    @Test
    void cancelNoShow_equipoMarcadoComoNoShow_vuelveAActivo() {
        team.setStatus(AmericanoPlayerStatus.NO_SHOW);

        var result = service.cancelNoShow(1L);

        assertThat(result.getStatus()).isEqualTo(AmericanoPlayerStatus.ACTIVE);
    }

    @Test
    void cancelNoShow_equipoNoMarcado_lanzaExcepcion() {
        team.setStatus(AmericanoPlayerStatus.ACTIVE);

        assertThatThrownBy(() -> service.cancelNoShow(1L))
                .isInstanceOf(InvalidStateException.class);
    }

    @Test
    void canInitPlayoff_countsOnlyActiveTeamsAfterQualification() {
        AmericanoTeam active = teamWithStatus(1L, AmericanoPlayerStatus.ACTIVE, 2);
        AmericanoTeam second = teamWithStatus(2L, AmericanoPlayerStatus.ACTIVE, 2);
        AmericanoTeam noShow = teamWithStatus(3L, AmericanoPlayerStatus.NO_SHOW, 0);
        AmericanoRound qualifier = mock(AmericanoRound.class);
        when(qualifier.getStatus()).thenReturn(AmericanoRoundStatus.COMPLETED);
        when(roundRepository.findByTournamentIdAndPhase(100L, TournamentPhase.PLAYOFF)).thenReturn(List.of());
        when(roundRepository.findByTournamentIdAndPhase(100L, TournamentPhase.QUALIFICATION))
                .thenReturn(List.of(qualifier));
        when(teamRepository.findPlayoffRankingByTournamentId(100L)).thenReturn(List.of(active, noShow));
        assertThat(service.canInitPlayoff(100L)).isFalse();

        when(teamRepository.findPlayoffRankingByTournamentId(100L)).thenReturn(List.of(active, second, noShow));
        assertThat(service.canInitPlayoff(100L)).isTrue();
    }

    private AmericanoTeam teamWithStatus(Long id, AmericanoPlayerStatus status, int matchesPlayed) {
        return AmericanoTeam.builder()
                .id(id)
                .tournament(tournament)
                .teamNumber(id.intValue())
                .status(status)
                .matchesPlayed(matchesPlayed)
                .build();
    }
}
