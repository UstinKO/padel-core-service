package com.padle.core.padelcoreservice.mapper.americano;

import com.padle.core.padelcoreservice.dto.americano.AmericanoPlayerRankingDto;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.application.conduct.americano.AmericanoConduct.PlayerState;
import com.padle.core.application.tournament.Nivel;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;

import static com.padle.core.padelcoreservice.support.PlayerFixtures.profile;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Уровень игрока должен попадать в AmericanoPlayerRankingDto — модель,
 * которую AmericanoViewController (getRankingWithDetails) передаёт в публичный
 * шаблон списка участников Americano.
 */
class AmericanoMapperNivelTest {

    private final AmericanoMapper mapper = Mappers.getMapper(AmericanoMapper.class);

    @Test
    void toRankingDto_jugadorConNivel_mapeaPlayerNivel() {
        PlayerPadel player = PlayerPadel.builder().id(1L).nombre("Juan").apellido("Perez")
                .nivelJugador(Nivel.C7).build();
        PlayerState americanoPlayer = PlayerState.builder()
                .id(5L)
                .tournamentId(100L)
                .player(profile(player))
                .initialPosition(1)
                .build();

        AmericanoPlayerRankingDto dto = mapper.toRankingDto(americanoPlayer);

        assertThat(dto.getPlayerNivel()).isEqualTo(Nivel.C7);
    }

    @Test
    void toRankingDto_jugadorSinNivel_playerNivelEsNull() {
        // PlayerPadel.nivelJugador es NOT NULL en BD — "sin especificar" es SIN_ESPECIFICAR.
        PlayerPadel player = PlayerPadel.builder().id(1L).nombre("Juan").apellido("Perez")
                .nivelJugador(Nivel.SIN_ESPECIFICAR).build();
        PlayerState americanoPlayer = PlayerState.builder()
                .id(5L)
                .tournamentId(100L)
                .player(profile(player))
                .initialPosition(1)
                .build();

        AmericanoPlayerRankingDto dto = mapper.toRankingDto(americanoPlayer);

        assertThat(dto.getPlayerNivel()).isNull();
    }
}
