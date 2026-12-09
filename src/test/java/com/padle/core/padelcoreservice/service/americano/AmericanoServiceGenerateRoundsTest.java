package com.padle.core.padelcoreservice.service.americano;

import com.padle.core.padelcoreservice.dto.americano.AmericanoConfigDto;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.application.conduct.americano.AmericanoConduct;
import com.padle.core.application.conduct.americano.AmericanoConduct.PlayerState;
import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.padelcoreservice.model.enums.AmericanoFormatType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import static org.mockito.Mockito.mock;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

/**
 * Запрос {@code generationMode=FULL} на конфигурации, где полный цикл без bye математически
 * невозможен, должен завершаться понятной ошибкой до генерации — не падать внутри движка
 * и не сохранять некорректное расписание.
 */
@ExtendWith(MockitoExtension.class)
class AmericanoServiceGenerateRoundsTest {

    private static final long TOURNAMENT_ID = 1L;

    @Mock private TournamentCardStore tournaments;
    @Mock private AmericanoConduct conduct;

    @InjectMocks private AmericanoService americanoService;

    @Test
    void fullModeRequested_onConfigurationWithUnavoidableBye_throwsBeforeGenerating() {
        when(tournaments.find(TOURNAMENT_ID)).thenReturn(Optional.of(mock(TournamentCard.class)));

        // 7 игроков, 1 корт (playersPerRound=4) — bye неизбежен, Full невозможен.
        List<PlayerState> players = LongStream.rangeClosed(1, 7)
                .mapToObj(id -> PlayerState.builder().id(id).build())
                .toList();
        when(conduct.activePlayers(TOURNAMENT_ID))
                .thenReturn(players);

        AmericanoConfigDto config = AmericanoConfigDto.builder()
                .courts(1)
                .totalRounds(6)
                .generationMode(AmericanoFormatType.FULL)
                .build();

        assertThatThrownBy(() -> americanoService.generateRounds(TOURNAMENT_ID, config, AmericanoFormatType.FULL))
                .isInstanceOf(InvalidStateException.class)
                .hasMessageContaining("imposible");
    }
}
