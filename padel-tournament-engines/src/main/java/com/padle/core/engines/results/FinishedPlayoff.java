package com.padle.core.engines.results;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Проверяет фактически сыгранную сетку целиком, включая прямые проходы первого перехода. */
public final class FinishedPlayoff {
    private FinishedPlayoff() {}
    public record Match(long id, int stage, long first, long second, int firstScore, int secondScore) {
        long winner() { return firstScore > secondScore ? first : second; }
        long loser() { return firstScore > secondScore ? second : first; }
    }
    public record Places(long champion, long runnerUp) {}

    public static Places validate(List<Match> matches, Set<Long> eligible) {
        require(!matches.isEmpty());
        require(matches.stream().map(Match::id).distinct().count() == matches.size());
        require(matches.stream().allMatch(m -> m.first != m.second && eligible.contains(m.first) && eligible.contains(m.second)
                && m.stage >= 0 && m.stage <= 3 && validScore(m)));
        var stages = matches.stream().collect(Collectors.groupingBy(Match::stage));
        int firstStage = stages.keySet().stream().mapToInt(Integer::intValue).min().orElseThrow();
        Set<Long> played = new HashSet<>();
        Set<Long> previousWinners = Set.of();
        for (int stage = firstStage; stage <= 3; stage++) {
            var round = stages.getOrDefault(stage, List.of());
            require(!round.isEmpty());
            require(round.size() <= (1 << (3 - stage)));
            if (stage > firstStage) require(round.size() == (1 << (3 - stage)));
            var participants = round.stream().flatMap(m -> Stream.of(m.first, m.second)).collect(Collectors.toSet());
            require(participants.size() == round.size() * 2);
            require(participants.containsAll(previousWinners));
            var newcomers = new HashSet<>(participants);
            newcomers.removeAll(previousWinners);
            require(newcomers.stream().noneMatch(played::contains));
            if (stage > firstStage + 1) require(newcomers.isEmpty());
            played.addAll(participants);
            previousWinners = round.stream().map(Match::winner).collect(Collectors.toSet());
        }
        require(stages.get(3).size() == 1);
        var finalMatch = stages.get(3).get(0);
        return new Places(finalMatch.winner(), finalMatch.loser());
    }

    private static boolean validScore(Match match) {
        return match.firstScore >= 0 && match.secondScore >= 0
                && match.firstScore <= 7 && match.secondScore <= 7 && match.firstScore != match.secondScore;
    }
    private static void require(boolean condition) {
        if (!condition) throw new IllegalArgumentException("finished.results.invalid_bracket");
    }
}
