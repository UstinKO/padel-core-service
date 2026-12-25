package com.padle.core.engines.playoff;

import com.padle.core.engines.playoff.PlayoffMatchingEngine.Candidate;
import com.padle.core.engines.playoff.PlayoffMatchingEngine.Pairing;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/** Рассчитывает 1/8 по всем допустимым счетам ещё не сыгранных встреч. */
public final class EarlyPlayoffSeeding {
    public static final int WINNING_GAMES = 6;
    private static final int SCENARIO_LIMIT = 4096;
    public static final String OPEN_ROUND_NOTE = "EARLY_ROUND_OF_16";
    public static final String CLOSED_ROUND_NOTE = "CONFIRMED_ROUND_OF_16";

    public record Standing(Long id, int wins, int gamesWon, int gamesLost) {
        Standing withScore(int won, int lost) {
            return new Standing(id, wins + (won > lost ? 1 : 0), gamesWon + won, gamesLost + lost);
        }
    }

    public record Fixture(long id, long first, long second) {}

    public record Pair(long first, long second) {
        public static Pair of(long a, long b) {
            return new Pair(Math.min(a, b), Math.max(a, b));
        }

        public static Pair of(Pairing pairing) {
            return of(pairing.team1Id(), pairing.team2Id());
        }
    }

    private static final Comparator<Standing> RANKING = Comparator.comparingInt(Standing::wins).reversed()
            .thenComparing(Comparator.comparingInt((Standing s) -> s.gamesWon() - s.gamesLost()).reversed())
            .thenComparing(Comparator.comparingInt(Standing::gamesWon).reversed())
            .thenComparing(Standing::id);

    private final PlayoffMatchingEngine engine;

    public EarlyPlayoffSeeding(PlayoffMatchingEngine engine) {
        this.engine = engine;
    }

    public static boolean isEarlyRoundNote(String note) {
        return OPEN_ROUND_NOTE.equals(note) || CLOSED_ROUND_NOTE.equals(note);
    }

    public static boolean validScore(int first, int second) {
        return Math.max(first, second) == WINNING_GAMES && Math.min(first, second) >= 0
                && Math.min(first, second) < WINNING_GAMES;
    }

    public List<Pairing> roundOf16(List<Standing> standings, Map<Long, Set<Long>> opponents, Set<Pair> fixed) {
        return pairCandidates(candidates(standings), opponents, fixed);
    }

    private List<Pairing> pairCandidates(List<Candidate> candidates, Map<Long, Set<Long>> opponents, Set<Pair> fixed) {
        List<Pairing> seeded = engine.seedRoundOf16(candidates, opponents);
        if (fixed.isEmpty() || seeded.stream().map(Pair::of).collect(Collectors.toSet()).containsAll(fixed)) {
            return seeded;
        }
        Map<Long, Integer> seeds = new HashMap<>();
        candidates.forEach(candidate -> seeds.put(candidate.teamId(), candidate.seed()));
        Set<Long> assigned = new HashSet<>();
        List<Pairing> pairs = new ArrayList<>();
        fixed.forEach(pair -> {
            assigned.add(pair.first());
            assigned.add(pair.second());
            pairs.add(new Pairing(pair.first(), pair.second()));
        });
        List<Candidate> remaining = candidates.stream().filter(candidate -> !assigned.contains(candidate.teamId())).toList();
        List<Candidate> reseeded = IntStream.range(0, remaining.size())
                .mapToObj(index -> new Candidate(remaining.get(index).teamId(), index + 1, remaining.get(index).winStreak()))
                .toList();
        pairs.addAll(engine.seedRoundOf16(reseeded, opponents));
        pairs.sort(Comparator.comparingInt(pair -> Math.min(seeds.get(pair.team1Id()), seeds.get(pair.team2Id()))));
        return pairs;
    }

    public static List<Long> projectedByes(List<Standing> standings) {
        return standings.stream().sorted(RANKING).limit(PlayoffFormat.directToQuarterFinal(standings.size()))
                .map(Standing::id).toList();
    }

    private List<Candidate> candidates(List<Standing> standings) {
        List<Standing> ranked = standings.stream().sorted(RANKING)
                .skip(PlayoffFormat.directToQuarterFinal(standings.size())).toList();
        return IntStream.range(0, ranked.size())
                .mapToObj(i -> new Candidate(ranked.get(i).id(), i + 1, ranked.get(i).wins()))
                .toList();
    }

    public record Result(Set<Pair> stable, boolean exhaustive, boolean limited, boolean manualBye,
                  boolean manualRemainderUnsafe, List<Pair> consequences) {
        public static Result unavailable() {
            return new Result(Set.of(), false, false, false);
        }

        Result(Set<Pair> stable, boolean exhaustive, boolean limited, boolean manualBye) {
            this(stable, exhaustive, limited, manualBye, false, List.of());
        }
    }

    public Result evaluate(List<Standing> standings, List<Fixture> remaining, Map<Long, Set<Long>> opponents,
                    Set<Pair> eligible, Pair manual, Set<Pair> fixed) {
        if (eligible.isEmpty()) {
            return new Result(Set.of(), true, false, false);
        }
        Map<Long, Integer> position = new HashMap<>();
        for (int i = 0; i < standings.size(); i++) {
            position.put(standings.get(i).id(), i);
        }
        Search search = new Search(opponents, eligible, manual, fixed);
        boolean exhaustive = search.visit(new ArrayList<>(standings), position, remaining, 0);
        return new Result(search.limit ? Set.of() : search.stable, exhaustive, search.limit, search.manualBye,
                search.manualRemainderUnsafe, search.consequences);
    }

    private final class Search {
        private final Map<Long, Set<Long>> opponents;
        private final Set<Pair> stable;
        private final Pair manual;
        private final Set<Pair> fixed;
        private boolean manualBye;
        private boolean manualRemainderUnsafe;
        private List<Pair> consequences = List.of();
        private final Map<List<Candidate>, Set<Pair>> cache = new HashMap<>();
        private int scenarios;
        private boolean limit;

        private Search(Map<Long, Set<Long>> opponents, Set<Pair> eligible, Pair manual, Set<Pair> fixed) {
            this.opponents = opponents;
            this.stable = new LinkedHashSet<>(eligible);
            this.manual = manual;
            this.fixed = fixed;
        }

        private boolean visit(List<Standing> standings, Map<Long, Integer> position, List<Fixture> remaining, int index) {
            if (index == remaining.size()) {
                if (++scenarios > SCENARIO_LIMIT) {
                    limit = true;
                    return false;
                }
                List<Candidate> ranked = candidates(standings);
                if (manual != null && ranked.stream().filter(c -> c.teamId() == manual.first() || c.teamId() == manual.second()).count() < 2) {
                    manualBye = true;
                }
                var rankedIds = ranked.stream().map(Candidate::teamId).collect(Collectors.toSet());
                if (fixed.stream().anyMatch(p -> !rankedIds.contains(p.first()) || !rankedIds.contains(p.second()))) {
                    manualRemainderUnsafe = true;
                    consequences = List.copyOf(fixed);
                    stable.clear();
                    return false;
                }
                Set<Pair> pairs = cache.computeIfAbsent(ranked, candidates -> {
                    Set<Pair> result = new HashSet<>();
                    pairCandidates(candidates, opponents, fixed).forEach(pair -> result.add(Pair.of(pair)));
                    return result;
                });
                if (manual != null && !manualBye && !manualRemainderUnsafe) {
                    var locked = new HashSet<>(fixed);
                    locked.add(manual);
                    var forced = pairCandidates(ranked, opponents, locked);
                    consequences = forced.stream().map(Pair::of).filter(pair ->
                            opponents.getOrDefault(pair.first(), Set.of()).contains(pair.second())).toList();
                    manualRemainderUnsafe = !consequences.isEmpty();
                }
                var repeats = pairs.stream().filter(pair -> opponents.getOrDefault(pair.first(), Set.of()).contains(pair.second())).toList();
                if (!repeats.isEmpty()) {
                    manualRemainderUnsafe = true;
                    consequences = repeats;
                    stable.clear();
                }
                stable.retainAll(pairs);
                return !stable.isEmpty() || (manual != null && !manualBye);
            }

            Fixture fixture = remaining.get(index);
            int first = position.get(fixture.first());
            int second = position.get(fixture.second());
            Standing a = standings.get(first);
            Standing b = standings.get(second);
            try {
                for (int loserGames = 0; loserGames < WINNING_GAMES; loserGames++) {
                    standings.set(first, a.withScore(WINNING_GAMES, loserGames));
                    standings.set(second, b.withScore(loserGames, WINNING_GAMES));
                    if (!visit(standings, position, remaining, index + 1)) return false;
                    standings.set(first, a.withScore(loserGames, WINNING_GAMES));
                    standings.set(second, b.withScore(WINNING_GAMES, loserGames));
                    if (!visit(standings, position, remaining, index + 1)) return false;
                }
                return true;
            } finally {
                standings.set(first, a);
                standings.set(second, b);
            }
        }
    }
}
