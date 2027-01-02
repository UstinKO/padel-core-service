package com.padle.core.application.elo;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public interface EloStandings {
    record Progress(int tournaments, int matches, int wins, int moreTournaments,
                           int moreMatches, int moreWins) { }

    record CategoryProgress(String category, Progress progress, boolean eligibleFromOneEvent) { }

    record Achievements(int tournaments, int matches, int titles, int secondPlaces) implements AdminPlayerRanking.Achievements { }

    record TournamentElo(LocalDate day, String category, double elo, double change, int matches, int wins,
                                String title, String format, String resultsUrl) implements AdminPlayerRanking.TournamentResult { }

    record Row(long id, String name, String category, boolean confirmed, BigDecimal elo,
                      int categoryPlace, int categorySize, Integer overallPlace, Progress progress,
                      List<CategoryProgress> strongerCategories, Achievements achievements,
                      List<TournamentElo> tournamentHistory) implements AdminPlayerRanking.RankingRow {
        public Row {
            strongerCategories = strongerCategories == null ? List.of() : List.copyOf(strongerCategories);
            tournamentHistory = tournamentHistory == null ? List.of() : List.copyOf(tournamentHistory);
        }
    }

    record Snapshot(LocalDate asOf, List<Row> rows) { }
}
