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
import com.padle.core.padelcoreservice.dto.americano.AmericanoTeamDto;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.conduct.americano.AmericanoTeam;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.persistence.tournament.TournamentRegistrationRepository;
import com.padle.core.application.registration.TournamentRegistrations;
import com.padle.core.persistence.tournament.TournamentRepository;
import com.padle.core.persistence.conduct.americano.AmericanoMatchRepository;
import com.padle.core.persistence.conduct.americano.AmericanoRoundRepository;
import com.padle.core.persistence.conduct.americano.AmericanoTeamRepository;
import com.padle.core.application.conduct.playoff.SoloRosterTeams;
import com.padle.core.padelcoreservice.service.WebSocketService;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;
import com.padle.core.padelcoreservice.mapper.TeamPlayingSideMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Уровень игроков команды (player1Nivel/player2Nivel) должен попадать
 * в AmericanoTeamDto — модель, которую Team Americano / Team Playoff передают
 * в публичный шаблон списка участников (TeamPlayoffService.toDto).
 */
class TeamPlayoffServiceNivelTest {

    private final TeamPlayoffReadMapper readMapper = Mappers.getMapper(TeamPlayoffReadMapper.class);
    private final JpaTeamPlayoffReads reads = new JpaTeamPlayoffReads(mock(AmericanoTeamRepository.class), mock(AmericanoRoundRepository.class),
            mock(AmericanoMatchRepository.class), readMapper);
    private final TeamPlayoffReadService readService = new TeamPlayoffReadService(reads,
            Mappers.getMapper(TeamPlayingSideMapper.class), Mappers.getMapper(TeamPlayoffRoundMapper.class), null);
    private final JpaTeamPlayoffWrites writes = new JpaTeamPlayoffWrites(
            mock(TournamentRepository.class), mock(PlayerRepository.class), mock(TournamentRegistrationRepository.class), mock(AmericanoTeamRepository.class),
            mock(AmericanoRoundRepository.class), mock(AmericanoMatchRepository.class),
            Mappers.getMapper(TeamPlayoffWriteMapper.class), readMapper);
    private final TeamPlayoffService service = PlayoffServiceFixture.create(
            readService, writes, new TeamPlayoffMatchCommands(writes), mock(TeamPlayoffParticipants.class), mock(TournamentRegistrations.class),
            mock(WebSocketService.class), mock(PlayoffMatchingEngine.class), mock(SoloRosterTeams.class),
            mock(TeamQualificationScheduling.class), mock(TeamPlayoffQuarterFinals.class), reads);

    @Test
    void toDto_ambosJugadoresConNivel_mapeaPlayer1YPlayer2Nivel() {
        PlayerPadel player1 = PlayerPadel.builder().id(1L).nombre("Juan").apellido("Perez")
                .nivelJugador(Nivel.C6).build();
        PlayerPadel player2 = PlayerPadel.builder().id(2L).nombre("Ana").apellido("Gomez")
                .nivelJugador(Nivel.D7).build();
        AmericanoTeam team = AmericanoTeam.builder()
                .id(1L)
                .tournament(Tournament.builder().id(100L).build())
                .teamNumber(1)
                .player1(player1)
                .player2(player2)
                .build();

        AmericanoTeamDto dto = service.toDto(team);

        assertThat(dto.getPlayer1Nivel()).isEqualTo(Nivel.C6);
        assertThat(dto.getPlayer2Nivel()).isEqualTo(Nivel.D7);
    }

    @Test
    void toDto_jugadorConNivelSinEspecificar_player1NivelEsNull() {
        // PlayerPadel.nivelJugador es NOT NULL en BD — "sin especificar" es SIN_ESPECIFICAR.
        PlayerPadel player1 = PlayerPadel.builder().id(1L).nombre("Juan").apellido("Perez")
                .nivelJugador(Nivel.SIN_ESPECIFICAR).build();
        PlayerPadel player2 = PlayerPadel.builder().id(2L).nombre("Ana").apellido("Gomez")
                .nivelJugador(Nivel.D7).build();
        AmericanoTeam team = AmericanoTeam.builder()
                .id(1L)
                .tournament(Tournament.builder().id(100L).build())
                .teamNumber(1)
                .player1(player1)
                .player2(player2)
                .build();

        AmericanoTeamDto dto = service.toDto(team);

        assertThat(dto.getPlayer1Nivel()).isNull();
        assertThat(dto.getPlayer2Nivel()).isEqualTo(Nivel.D7);
    }

    @Test
    void toDto_jugadorGuestSinPerfil_player2NivelEsNull() {
        PlayerPadel player1 = PlayerPadel.builder().id(1L).nombre("Juan").apellido("Perez")
                .nivelJugador(Nivel.C6).build();
        AmericanoTeam team = AmericanoTeam.builder()
                .id(1L)
                .tournament(Tournament.builder().id(100L).build())
                .teamNumber(1)
                .player1(player1)
                .player2(null)
                .player2Name("Invitado")
                .build();

        AmericanoTeamDto dto = service.toDto(team);

        assertThat(dto.getPlayer1Nivel()).isEqualTo(Nivel.C6);
        assertThat(dto.getPlayer2Nivel()).isNull();
    }
}
