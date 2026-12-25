package com.padle.core.application.league;

import java.util.ArrayList;
import java.util.List;

public final class LeagueScore {
    private LeagueScore() {}

    public static List<Integer> apply(List<Integer> opening, int scoreA, int scoreB) {
        int high = Math.max(scoreA, scoreB);
        if (scoreA == scoreB || high < 3) {
            return List.copyOf(opening);
        }

        int half = opening.size() / 2;
        long teamA = opening.subList(0, half).stream().mapToLong(Integer::longValue).sum();
        long teamB = opening.subList(half, opening.size()).stream().mapToLong(Integer::longValue).sum();
        double expectedA = 1.0 / (1.0 + Math.pow(10.0, (teamB - teamA) / 400.0));
        double actualA = 0.5 + Math.max(-2, Math.min(2, (long) scoreA - scoreB)) * 0.25;
        double delta = (high >= 6 ? 30 : 20) * (actualA - expectedA);

        List<Integer> closing = new ArrayList<>(opening.size());
        for (int index = 0; index < opening.size(); index++) {
            double value = opening.get(index) + (index < half ? delta : -delta);
            double lower = Math.floor(value);
            closing.add(Math.toIntExact((long) lower + (value - lower >= 0.5 ? 1 : 0)));
        }
        return List.copyOf(closing);
    }
}
