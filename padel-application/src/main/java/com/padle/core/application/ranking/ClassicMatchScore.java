package com.padle.core.application.ranking;

/** Три обычных сета, участвующих в расчёте классического рейтинга. */
public record ClassicMatchScore(Integer ronda, Integer set1Equipo1, Integer set1Equipo2,
                                Integer set2Equipo1, Integer set2Equipo2, Integer set3Equipo1, Integer set3Equipo2) {
    int winnerPoints() {
        int base = switch (ronda) {
            case 1 -> 50;
            case 2 -> 75;
            case 3 -> 100;
            case 4 -> 150;
            default -> 40;
        };
        return base + 10 * (played(set1Equipo1, set1Equipo2) + played(set2Equipo1, set2Equipo2)
                + played(set3Equipo1, set3Equipo2));
    }

    int setsWon(boolean firstSide) {
        return countSets(firstSide, 1);
    }

    int setsLost(boolean firstSide) {
        return countSets(firstSide, -1);
    }

    private int countSets(boolean firstSide, int outcome) {
        return result(set1Equipo1, set1Equipo2, firstSide, outcome)
                + result(set2Equipo1, set2Equipo2, firstSide, outcome)
                + result(set3Equipo1, set3Equipo2, firstSide, outcome);
    }

    private static int result(Integer first, Integer second, boolean firstSide, int outcome) {
        Integer own = firstSide ? first : second;
        Integer opponent = firstSide ? second : first;
        return own != null && Integer.compare(own, opponent) == outcome ? 1 : 0;
    }

    private static int played(Integer first, Integer second) {
        return first != null && second != null ? 1 : 0;
    }
}
