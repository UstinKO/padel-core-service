package com.padle.core.application.elo;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface AdminPlayerRanking {
    Optional<? extends RankingRow> playerRow(long playerId);

    interface RankingRow {
        String category();
        BigDecimal elo();
        Achievements achievements();
        List<? extends TournamentResult> tournamentHistory();
    }

    interface Achievements {
        int tournaments();
        int titles();
    }

    interface TournamentResult {
        LocalDate day();
        String category();
        double elo();
        double change();
        int matches();
        int wins();
        String title();
        String format();
        String resultsUrl();
    }
}
