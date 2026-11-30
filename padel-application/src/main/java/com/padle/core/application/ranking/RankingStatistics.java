package com.padle.core.application.ranking;

import java.util.List;

public record RankingStatistics(int puntos, int torneosJugados, int torneosGanados, int partidosGanados,
                                int partidosPerdidos, int setsGanados, int setsPerdidos, String nivelActual) {
    public static RankingStatistics initial() {
        return new RankingStatistics(1000, 0, 0, 0, 0, 0, 0, "C9");
    }

    public record Result(ClassicMatchScore score, boolean victory) {}

    public static RankingStatistics replay(List<Result> results) {
        var statistics = initial();
        for (var result : results) {
            statistics = statistics.afterMatch(result.score(), result.victory());
        }
        return statistics;
    }

    public double getWinRate() {
        int total = partidosGanados + partidosPerdidos;
        return total == 0 ? 0.0 : (double) partidosGanados / total * 100;
    }

    RankingStatistics recalculate(int participations) {
        // В классическом рейтинге победы в турнирах при пересчёте пока считаются нулевыми.
        int points = 1000 + 50 * participations;
        return new RankingStatistics(points, participations, 0, partidosGanados, partidosPerdidos,
                setsGanados, setsPerdidos, level(points));
    }

    RankingStatistics afterMatch(ClassicMatchScore score, boolean victory) {
        int points = puntos + (victory ? score.winnerPoints() : 25);
        return new RankingStatistics(points, torneosJugados + 1, torneosGanados,
                partidosGanados + (victory ? 1 : 0), partidosPerdidos + (victory ? 0 : 1),
                setsGanados + score.setsWon(victory), setsPerdidos + score.setsLost(victory), level(points));
    }

    private static String level(int points) {
        if (points >= 2500) return "C5";
        if (points >= 2000) return "C6";
        if (points >= 1600) return "C7";
        if (points >= 1300) return "C8";
        return "C9";
    }
}
