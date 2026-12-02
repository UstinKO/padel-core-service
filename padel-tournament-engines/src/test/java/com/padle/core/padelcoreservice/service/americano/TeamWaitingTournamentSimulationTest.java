package com.padle.core.padelcoreservice.service.americano;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.stream.IntStream;
import static org.assertj.core.api.Assertions.assertThat;

class TeamWaitingTournamentSimulationTest {
    private static final LocalDateTime BASE = LocalDateTime.of(2026, 11, 29, 14, 0);
    private record Game(long id, long first, long second, int start, int end, boolean firstWon) {
        boolean contains(long team) { return first == team || second == team; }
    }

    @ParameterizedTest
    @CsvSource({"8,4", "8,5", "9,4", "9,5", "10,4", "10,5", "11,4", "11,5", "12,4", "12,5",
            "13,4", "13,5", "14,4", "14,5", "15,4", "15,5", "16,4", "16,5"})
    void actualEnginesUseArrivalAndMatchJournalForEveryWait(int count, int courts) {
        for (int seed = 0; seed < 12; seed++) simulate(count, courts, seed);
    }

    private void simulate(int count, int courts, int seed) {
        var random = new Random(seed);
        var arrival = IntStream.rangeClosed(1, count).map(id -> seed % 3 == 0 ? -30 : random.nextInt(16)).toArray();
        if (count % 2 == 1 && seed % 4 == 0) arrival[count - 1] = 35;
        var games = new ArrayList<Game>();
        var meetings = new ArrayList<QualificationSchedule.Meeting>();
        for (int now = 0; now < 400; now++) {
            final int tick = now;
            var busy = new HashSet<Long>();
            games.stream().filter(g -> g.end() > tick).forEach(g -> { busy.add(g.first()); busy.add(g.second()); });
            var teams = IntStream.rangeClosed(1, count).mapToObj(id -> {
                var played = games.stream().filter(g -> g.contains(id)).toList();
                var intervals = played.stream().map(g -> new TeamWaiting.Interval(g.id(), BASE.plusMinutes(g.start()),
                        g.end() <= tick ? BASE.plusMinutes(g.end()) : null, false)).toList();
                var context = new TeamWaiting.Context(BASE.plusMinutes(arrival[id - 1]), BASE, null,
                        arrival[id - 1] <= tick, true);
                var wait = TeamWaiting.calculate(context, intervals, BASE.plusMinutes(tick));
                assertJournal(wait, played, arrival[id - 1], tick);
                Boolean won = played.isEmpty() || played.get(0).end() > tick ? null
                        : played.get(0).first() == id == played.get(0).firstWon();
                return new QualificationSchedule.Team(id, id, arrival[id - 1] <= tick && !busy.contains((long) id),
                        won, Objects.requireNonNullElse(wait.currentSeconds(), 0L));
            }).toList();
            int available = courts - (int) games.stream().filter(g -> g.end() > tick).count();
            for (var suggestion : QualificationSchedule.suggest(teams, meetings)) {
                if (available-- <= 0) break;
                var pair = new QualificationSchedule.Meeting(suggestion.first(), suggestion.second());
                assertThat(QualificationSchedule.check(teams, meetings, pair).safe()).isTrue();
                meetings.add(pair);
                int duration = seed % 2 == 0 ? 15 + random.nextInt(6) : 25 + random.nextInt(6);
                games.add(new Game(games.size() + 1, pair.first(), pair.second(), tick, tick + duration, seed % 2 == 0));
            }
            if (games.size() == count && games.stream().allMatch(g -> g.end() <= tick)) {
                assertThat(meetings.stream().map(p -> QualificationCompletion.Pair.of(p.first(), p.second())).distinct())
                        .hasSize(count);
                assertThat(IntStream.rangeClosed(1, count).allMatch(id -> games.stream().filter(g -> g.contains(id)).count() == 2))
                        .isTrue();
                return;
            }
        }
        throw new AssertionError("Квалификация не завершилась: " + count + "/" + courts + "/" + seed);
    }

    private void assertJournal(TeamWaiting.Waiting actual, List<Game> games, int arrival, int now) {
        if (arrival > now) {
            assertThat(actual.currentSeconds()).isNull();
            assertThat(actual.totalSeconds()).isZero();
            return;
        }
        var gaps = new ArrayList<Long>();
        gaps.add(60L * Math.max(0, (games.isEmpty() ? now : games.get(0).start()) - Math.max(0, arrival)));
        for (int i = 1; i < games.size(); i++) gaps.add(60L * (games.get(i).start() - games.get(i - 1).end()));
        boolean waiting = games.isEmpty() || games.get(games.size() - 1).end() <= now;
        if (!games.isEmpty() && waiting) gaps.add(60L * (now - games.get(games.size() - 1).end()));
        Long current = waiting ? gaps.get(gaps.size() - 1) : null;
        assertThat(actual.currentSeconds()).isEqualTo(current);
        assertThat(actual.totalSeconds()).isEqualTo(gaps.stream().mapToLong(Long::longValue).sum());
        assertThat(actual.maximumSeconds()).isEqualTo(gaps.stream().mapToLong(Long::longValue).max().orElseThrow());
    }
}
