package com.padle.core.engines.roundrobin;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

public final class RoundRobinSchedule {
    private RoundRobinSchedule() {}

    public record Pair(int first, int second) {}

    /** Распределяет все встречи по кортам без повторного выхода команды в одном раунде. */
    public static List<List<Pair>> rounds(int teamCount, int courts) {
        if (teamCount < 2 || courts < 1) throw new IllegalArgumentException("Invalid round robin configuration");
        List<List<Pair>> rounds = new ArrayList<>();
        List<Pair> remaining = circleMethodPairs(teamCount);

        while (!remaining.isEmpty()) {
            List<Pair> roundMatches = new ArrayList<>();
            Set<Integer> busyTeams = new HashSet<>();

            Iterator<Pair> it = remaining.iterator();
            while (it.hasNext() && roundMatches.size() < courts) {
                Pair pair = it.next();
                int a = pair.first(), b = pair.second();
                if (!busyTeams.contains(a) && !busyTeams.contains(b)) {
                    roundMatches.add(pair);
                    busyTeams.add(a);
                    busyTeams.add(b);
                    it.remove();
                }
            }

            rounds.add(roundMatches);
        }

        return rounds;
    }

    private static List<Pair> circleMethodPairs(int teamCount) {
        List<Pair> result = new ArrayList<>();

        // Для чётного teamCount: teamCount-1 туров
        // Для нечётного teamCount: добавляем "фантомную" команду (bye)
        int n = (teamCount % 2 == 0) ? teamCount : teamCount + 1;
        int[] circle = new int[n];
        for (int i = 0; i < n; i++) circle[i] = i;

        int tours = n - 1;
        for (int tour = 0; tour < tours; tour++) {
            // В каждом туре формируем n/2 пар
            for (int i = 0; i < n / 2; i++) {
                int a = circle[i];
                int b = circle[n - 1 - i];
                // Пропускаем пары с фантомной командой (bye)
                if (a < teamCount && b < teamCount) {
                    result.add(new Pair(a, b));
                }
            }
            // Вращаем: фиксируем circle[0], вращаем остальные
            int last = circle[n - 1];
            System.arraycopy(circle, 1, circle, 2, n - 2);
            circle[1] = last;
        }

        return result;
    }
}
