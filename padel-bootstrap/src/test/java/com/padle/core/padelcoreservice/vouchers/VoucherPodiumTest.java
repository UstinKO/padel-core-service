package com.padle.core.padelcoreservice.vouchers;

import com.padle.core.application.conduct.history.ConductVersions;
import com.padle.core.application.results.ResultExportSource;
import com.padle.core.application.results.ResultReport.Standing;
import com.padle.core.application.results.ResultReportBuilder.Rankings;
import com.padle.core.application.tournament.AmericanoFinalOrder;
import com.padle.core.application.vouchers.VoucherPodium;
import com.padle.core.application.vouchers.VoucherStore;
import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.LongStream;

import static com.padle.core.application.results.ResultExportSource.*;
import static com.padle.core.application.vouchers.VoucherAwards.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class VoucherPodiumTest {
    private final ResultExportSource source = mock(ResultExportSource.class);
    private final Rankings rankings = mock(Rankings.class);
    private final VoucherStore store = mock(VoucherStore.class);
    private final VoucherPodium podium = new VoucherPodium(source, rankings, mock(ConductVersions.class), store);

    private Inputs data(String format, String stage, String state, int score, boolean guest) {
        var event = new Event(1, "Open", LocalDate.of(2026, 12, 28), LocalTime.NOON, "UTC",
                "Host", "Club", "C7", format, "INDIVIDUAL", state, true, "WINS_DESC");
        var teams = List.of(new Team(11, 1, 1L, guest ? null : 2L, "Guest", null),
                new Team(12, 2, 3L, 4L, null, null));
        var match = new Match(format, 31, 33L, 1, stage, "1", 11L, guest ? List.of(1L) : List.of(1L, 2L),
                null, 12L, List.of(3L, 4L), null, 3, score, "GAMES", "", List.of(3L, 4L), "COMPLETED", null);
        var players = LongStream.rangeClosed(1, 4).mapToObj(i -> new Profile(i, "Álex", "Pérez",
                null, "PARTICIPATED", true)).toList();
        return new Inputs(event, new KingRun(9, true), teams, List.of(match), players, !"FINAL".equals(stage));
    }

    private Podium read(Inputs data) {
        when(source.find(1, false)).thenReturn(Optional.of(data));
        when(store.language(anyLong())).thenReturn("ru");
        return podium.read(1);
    }

    private Standing rank(int position) {
        return rank(position, 10L - position, 1);
    }

    private Standing rank(int position, long score, int difference) {
        return new Standing(position, 1, 1, 0, 0, score, 0L, 0L, score, "POINTS", difference);
    }

    @Test
    void rightChampionAndActualGuest() {
        var winners = read(data("AMERICANO_TEAMS", "FINAL", "FINALIZADO", 6, true)).winners();
        assertThat(winners).extracting(Winner::playerId).containsExactly(3L, 4L, 1L, null);
        assertThat(winners.get(3).slot()).isEqualTo("t11-2");
        assertThat(winners.get(3).name()).isEqualTo("Guest");
    }

    @Test
    void leftChampion() {
        var winners = read(data("AMERICANO_TEAMS", "FINAL", "FINALIZADO", 1, false)).winners();
        assertThat(winners).extracting(Winner::playerId).containsExactly(1L, 2L, 3L, 4L);
    }

    @Test
    void tableAndPlacementUseOfficialOrder() {
        when(rankings.circleTeams(1)).thenReturn(Map.of(11L, rank(2), 12L, rank(1)));
        for (var stage : List.of("ROUND_ROBIN", "PLACEMENT_1")) {
            var winners = read(data("AMERICANO_TEAMS", stage, "FINALIZADO", 6, false)).winners();
            assertThat(winners).extracting(Winner::playerId).containsExactly(3L, 4L, 1L, 2L);
        }
    }

    @Test
    void usesStoredIndividualOrder() {
        when(rankings.king(9)).thenReturn(Map.of(3L, rank(2), 2L, rank(1)));
        when(rankings.americanoInitialized(1)).thenReturn(true);
        when(rankings.americano(1, AmericanoFinalOrder.WINS_DESC)).thenReturn(Map.of(3L, rank(1), 2L, rank(2)));
        assertThat(read(data("KING_OF_COURT", "ROUND", "FINALIZADO", 6, false)).winners())
                .extracting(Winner::playerId).containsExactly(2L, 3L);
        assertThat(read(data("AMERICANO", "ROUND", "FINALIZADO", 6, false)).winners())
                .extracting(Winner::playerId).containsExactly(3L, 2L);
    }

    @Test
    void sequentialNumbersAloneDoNotResolveTies() {
        var king = data("KING_OF_COURT", "ROUND", "FINALIZADO", 6, false);
        when(rankings.king(9)).thenReturn(Map.of(1L, rank(1, 9, 1), 2L, rank(2, 9, 3)))
                .thenReturn(Map.of(1L, rank(1), 2L, rank(2), 3L, rank(3, 8, 0)));
        assertThatThrownBy(() -> read(king)).hasMessage("AMBIGUOUS");
        assertThatThrownBy(() -> read(king)).hasMessage("AMBIGUOUS");
        var individual = data("AMERICANO", "ROUND", "FINALIZADO", 6, false);
        when(rankings.americanoInitialized(1)).thenReturn(true);
        when(rankings.americano(1, AmericanoFinalOrder.WINS_DESC))
                .thenReturn(Map.of(1L, rank(1), 2L, rank(2, 9, 1)))
                .thenReturn(Map.of(1L, rank(1), 2L, rank(2, 9, 0)));
        assertThatThrownBy(() -> read(individual)).hasMessage("AMBIGUOUS");
        assertThat(read(individual).winners()).extracting(Winner::playerId).containsExactly(1L, 2L);
    }

    @Test
    void rejectsUnfinishedOrTied() {
        for (var status : List.of("CANCELADO", "BORRADOR", "EN_CURSO")) {
            assertThatThrownBy(() -> read(data("AMERICANO_TEAMS", "FINAL", status, 6, false))).isInstanceOf(Rejected.class);
        }
        assertThatThrownBy(() -> read(data("AMERICANO_TEAMS", "FINAL", "FINALIZADO", 3, false))).isInstanceOf(Rejected.class);
    }
}
