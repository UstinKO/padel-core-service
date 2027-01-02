package com.padle.core.application.conduct.americano;

import com.padle.core.application.conduct.americano.AmericanoConduct.PlayerState;
import com.padle.core.application.conduct.points.ScoreSheet;
import java.util.*;

public final class AmericanoStandings {
    private AmericanoStandings() {}

    /**
     * Сортировка.
     * Режим "по очкам":  очки → победы → разница → меньше поражений
     * Режим "по победам": победы → очки → разница → меньше поражений
     */
    public static List<PlayerState> sort(List<PlayerState> players, String sortBy, boolean descending, ScoreSheet sheet) {
        Comparator<PlayerState> score = Comparator.comparingLong(
                p -> sheet.total(p.getPlayer().id(), p.getTotalScore()));

        Comparator<PlayerState> cmp;
        if ("wins".equals(sortBy)) {
            cmp = Comparator
                    .comparingInt(PlayerState::getMatchesWon)
                    .thenComparing(score)
                    .thenComparingInt(PlayerState::getPointDifference)
                    .thenComparingInt(ap -> -ap.getMatchesLost());
        } else {
            // default: "score"
            cmp = score
                    .thenComparingInt(PlayerState::getMatchesWon)
                    .thenComparingInt(PlayerState::getPointDifference)
                    .thenComparingInt(ap -> -ap.getMatchesLost());
        }

        if (descending) cmp = cmp.reversed();
        return players.stream().sorted(cmp).toList();
    }
}
