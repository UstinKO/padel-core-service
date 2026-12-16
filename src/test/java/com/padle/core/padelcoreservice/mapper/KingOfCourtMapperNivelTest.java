package com.padle.core.padelcoreservice.mapper;

import com.padle.core.web.conduct.kingofcourt.PlayerStatsDTO;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Stats;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Player;
import com.padle.core.application.tournament.Nivel;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Уровень игрока должен попадать в PlayerStatsDTO — модель, которую
 * King of Court передаёт в публичный шаблон списка участников (через ranking).
 */
class KingOfCourtMapperNivelTest {

    private final KingOfCourtMapper mapper = Mappers.getMapper(KingOfCourtMapper.class);

    @Test
    void toPlayerStatsDTO_jugadorConNivel_mapeaPlayerNivel() {
        Player player = new Player(1L, "Juan Perez", Nivel.D6, null);
        Stats stats = new Stats();
        stats.setPlayer(player);
        stats.setTotalPoints(10);

        PlayerStatsDTO dto = mapper.toPlayerStatsDTO(stats);

        assertThat(dto.getPlayerNivel()).isEqualTo(Nivel.D6);
    }

    @Test
    void toPlayerStatsDTO_jugadorSinNivel_playerNivelEsNull() {
        Player player = new Player(1L, "Juan Perez", Nivel.SIN_ESPECIFICAR, null);
        Stats stats = new Stats();
        stats.setPlayer(player);
        stats.setTotalPoints(10);

        PlayerStatsDTO dto = mapper.toPlayerStatsDTO(stats);

        assertThat(dto.getPlayerNivel()).isNull();
    }
}
