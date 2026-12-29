package com.padle.core.padelcoreservice.preview;

import com.padle.core.application.elo.EloStandings;
import com.padle.core.application.elo.PreviewEloReplay;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class PreviewEloReplayTest {
    private static final LocalDate FIRST_DAY = LocalDate.of(2026, 10, 17);
    private static final Map<Long, String> NAMES = Map.of(1L, "One", 2L, "Two", 3L, "Three", 4L, "Four",
            5L, "Five", 6L, "Six", 7L, "Seven", 8L, "Eight");
    private final PreviewEloReplay replay = new PreviewEloReplay();

    @Test
    void appliesFormatWeightAndStartingOffsetOnlyWhenExplicitlyEnabled() {
        var match = game("test", 1, List.of(1L, 2L, 3L, 4L), 6, 4, false);
        var pair = new PreviewEloReplay.Event("S-1", FIRST_DAY, "C8", List.of(match),
                Set.of(), Set.of(), "Pair", "pair", null);
        var individual = new PreviewEloReplay.Event("S-1", FIRST_DAY, "C8", List.of(match),
                Set.of(), Set.of(), "King", "king", null);
        var weighted = new PreviewEloReplay(40, true);
        assertThat(row(weighted.replay(FIRST_DAY, NAMES, List.of(pair)), 1).elo().doubleValue()).isCloseTo(1518, within(0.001));
        assertThat(row(weighted.replay(FIRST_DAY, NAMES, List.of(pair)), 3).elo().doubleValue()).isCloseTo(1482, within(0.001));
        assertThat(row(weighted.replay(FIRST_DAY, NAMES, List.of(individual)), 1).elo().doubleValue()).isCloseTo(1472, within(0.001));
        assertThat(row(new PreviewEloReplay(40).replay(FIRST_DAY, NAMES, List.of(pair)), 1).elo().doubleValue()).isCloseTo(1512, within(0.001));
    }

    @Test
    void weightedReplayRecalculatesAfterANewMatchAndAnOlderScoreCorrection() {
        var first = game("historical", 1, List.of(1L, 2L, 3L, 4L), 6, 4, false);
        var later = game("later", 1, List.of(1L, 5L, 6L, 7L), 6, 4, false);
        var e1 = new PreviewEloReplay.Event("S-1", FIRST_DAY, "C8", List.of(first), Set.of(), Set.of(), "Pair", "pair", null);
        var e2 = new PreviewEloReplay.Event("S-2", FIRST_DAY.plusDays(1), "C8", List.of(later), Set.of(), Set.of(), "King", "king", null);
        var weighted = new PreviewEloReplay(40, true);
        var old = weighted.replay(FIRST_DAY, NAMES, List.of(e1));
        var withNew = weighted.replay(FIRST_DAY, NAMES, List.of(e1, e2));
        assertThat(row(withNew, 1).elo()).isGreaterThan(row(old, 1).elo());
        var corrected = new PreviewEloReplay.Event("S-1", FIRST_DAY, "C8", List.of(first.withScore(4, 6)),
                Set.of(), Set.of(), "Pair", "pair", null);
        var afterCorrection = weighted.replay(FIRST_DAY, NAMES, List.of(corrected, e2));
        assertThat(row(afterCorrection, 1).elo()).isLessThan(row(withNew, 1).elo());
        assertThat(row(afterCorrection, 5).elo()).isNotEqualTo(row(withNew, 5).elo());
        assertThat(weighted.replay(FIRST_DAY, NAMES, List.of(e1, e2))).isEqualTo(withNew);
    }

    @Test
    void mergesConfirmedIdentityBeforeReplayingAndDoesNotCountItTwice() {
        var first = event("S-1", 0, "C7", winningRun("first", 5));
        var second = new PreviewEloReplay.Event("S-2", FIRST_DAY.plusDays(1), "C5",
                List.of(game("alias", 1, List.of(8L, 2L, 3L, 4L), 4, 6, false)),
                Set.of(3L), Set.of(8L), "Second", "pair", "/torneo/2");
        var history = new PreviewEloReplay.History(NAMES, List.of(first, second), Map.of(8L, 1L));
        var merged = replay.replay(FIRST_DAY, history.names(), history.events());
        assertThat(merged.rows()).noneMatch(player -> player.id() == 8L);
        assertThat(row(merged, 1).achievements()).isEqualTo(new EloStandings.Achievements(2, 6, 1, 1));
        assertThat(row(merged, 1).tournamentHistory()).hasSize(2);
        assertThat(history.events().get(1).runnersUp()).containsExactly(1L);
        assertThat(history.events().get(1).title()).isEqualTo("Second");
        assertThat(history.events().get(1).resultsUrl()).isEqualTo("/torneo/2");
        var manuallyUnified = new PreviewEloReplay.Event("S-2", FIRST_DAY.plusDays(1), "C5",
                List.of(game("alias", 1, List.of(1L, 2L, 3L, 4L), 4, 6, false)),
                Set.of(3L), Set.of(1L), "Second", "pair", "/torneo/2");
        assertThat(merged).isEqualTo(replay.replay(FIRST_DAY, history.names(), List.of(first, manuallyUnified)));
        assertThat(new PreviewEloReplay.History(history.names(), history.events(), history.aliases()))
                .isEqualTo(history);
    }

    @Test
    void rejectsAmbiguousIdentityMappingsAndSelfMatches() {
        var games = List.of(event("S-1", 0, "C7", winningRun("conflict", 5)));
        for (var aliases : List.of(Map.of(1L, 1L), Map.of(1L, 8L, 8L, 1L),
                Map.of(1L, 8L, 8L, 7L), Map.of(8L, 99L), Map.of(2L, 1L))) {
            assertThatThrownBy(() -> new PreviewEloReplay.History(NAMES, games, aliases))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void carriesTournamentMetadataWithoutChangingRatingOrCategory() {
        var plain = event("S-1", 0, "C7", winningRun("metadata", 5));
        var titled = new PreviewEloReplay.Event(plain.key(), plain.day(), plain.category(), plain.games(),
                plain.champions(), plain.runnersUp(), "C7 Individual", "king", "/torneo/1/king-of-court");
        var before = replay.replay(FIRST_DAY, NAMES, List.of(plain));
        var after = replay.replay(FIRST_DAY, NAMES, List.of(titled));
        for (var player : after.rows()) {
            var previous = row(before, player.id());
            assertThat(player).usingRecursiveComparison().ignoringFields("tournamentHistory").isEqualTo(previous);
            var history = player.tournamentHistory().get(0);
            assertThat(history).usingRecursiveComparison().ignoringFields("title", "format", "resultsUrl")
                    .isEqualTo(previous.tournamentHistory().get(0));
            assertThat(history.title()).isEqualTo("C7 Individual");
            assertThat(history.format()).isEqualTo("king");
            assertThat(history.resultsUrl()).isEqualTo("/torneo/1/king-of-court");
        }
    }

    @ParameterizedTest
    @CsvSource({"5,3,true", "5,2,false", "4,3,false", "6,3,true"})
    void confirmsPairRunnerUpWithFiveMatchesAndAtLeastHalfWon(int matches, int wins, boolean confirmed) {
        var games = new ArrayList<PreviewEloReplay.Game>();
        for (int batch = 1; batch <= matches; batch++) {
            boolean won = batch <= wins;
            games.add(game("pair:" + batch, batch, List.of(1L, 2L, 3L, 4L),
                    won ? 6 : 4, won ? 4 : 6, batch == matches));
        }
        var tournament = new PreviewEloReplay.Event("S-1", FIRST_DAY, "C8", games,
                Set.of(), Set.of(), "Pair", "pair", null);
        var row = row(replay.replay(FIRST_DAY, NAMES, List.of(tournament)), 1);
        assertThat(row.achievements().secondPlaces()).isEqualTo(1);
        assertThat(row.tournamentHistory().get(0).wins()).isEqualTo(wins);
        assertThat(row.confirmed()).isEqualTo(confirmed);
    }

    @Test
    void replaysLaterOpponentsAndReopensCategoryWhenACorrectedFinalNoLongerConfirmsIt() {
        var games = new ArrayList<PreviewEloReplay.Game>();
        for (int batch = 1; batch <= 5; batch++) {
            boolean won = batch <= 2 || batch == 5;
            games.add(game("historic-" + batch, batch, List.of(1L, 2L, 3L, 4L),
                    won ? 6 : 4, won ? 4 : 6, batch == 5));
        }
        var later = event("S-2", 1, "C6", List.of(game("later", 1, List.of(1L, 5L, 6L, 7L), 11, 10, false)));
        var original = replay.replay(FIRST_DAY, NAMES, List.of(event("S-1", 0, "C5", games), later));
        assertThat(row(original, 1).category()).isEqualTo("C5");
        assertThat(row(original, 1).confirmed()).isTrue();
        assertThat(row(original, 1).overallPlace()).isNotNull();

        games.set(4, games.get(4).withScore(4, 6));
        var corrected = replay.replay(FIRST_DAY, NAMES, List.of(event("S-1", 0, "C5", games), later));
        assertThat(row(corrected, 1).confirmed()).isFalse();
        assertThat(row(corrected, 1).overallPlace()).isNull();
        assertThat(row(corrected, 1).category()).isEqualTo("C5");
        assertThat(row(corrected, 1).elo()).isLessThan(row(original, 1).elo());
        assertThat(row(corrected, 5).elo()).isGreaterThan(row(original, 5).elo());
        assertThat(row(corrected, 1).progress()).isEqualTo(new EloStandings.Progress(1, 5, 2, 1, 1, 1));
    }

    @Test
    void usesTheSameStartingEloForGamesInOneRoundAndKeepsAPreviousConfirmationAfterLosses() {
        var ids = List.of(1L, 2L, 3L, 4L);
        var first = event("S-9", 0, "C8", List.of(
                game("a", 1, ids, 11, 10, false), game("b", 1, ids, 11, 10, false),
                game("c", 1, ids, 11, 10, false), game("d", 1, ids, 11, 10, false)));
        var initial = replay.replay(FIRST_DAY, NAMES, List.of(first));
        assertThat(row(initial, 1).elo().doubleValue()).isCloseTo(1548, within(1e-9));
        assertThat(row(initial, 1).confirmed()).isFalse();
        var second = event("S-10", 1, "C8", List.of(
                game("e", 1, ids, 10, 11, false), game("f", 2, ids, 10, 11, false)));
        var third = event("S-11", 2, "C8", List.of(
                game("g", 1, ids, 10, 11, false), game("h", 2, ids, 10, 11, false),
                game("i", 3, ids, 10, 11, false), game("j", 4, ids, 10, 11, false)));
        var confirmed = replay.replay(FIRST_DAY, NAMES, List.of(third, second, first));
        assertThat(row(confirmed, 1).confirmed()).isTrue();
        assertThat(row(confirmed, 1).categoryPlace()).isGreaterThan(1);
        assertThat(row(confirmed, 1).overallPlace()).isNotNull();
    }

    @Test
    void requiresTwoTargetEventsForALargeJumpEvenAfterWinningOrPlayingSixMatchesInAFinal() {
        var initial = event("S-1", 0, "C8", winningRun("base", 5));
        var opponents = event("S-2", 0, "C8", winningRun("opponents", 5).stream()
                .map(game -> game.withScore(4, 6)).toList());
        var distant = event("S-3", 1, "C5", winningRun("distant", 6).stream()
                .map(game -> game.batch() <= 3 ? game.withScore(4, 6) : game).toList());
        var afterFirst = replay.replay(FIRST_DAY, NAMES, List.of(initial, opponents, distant));
        assertThat(row(afterFirst, 1).category()).isEqualTo("C8");
        assertThat(row(afterFirst, 3).category()).isEqualTo("C8");
        var progress = new EloStandings.CategoryProgress("C5",
                new EloStandings.Progress(1, 6, 3, 1, 1, 1), false);
        var next = new EloStandings.CategoryProgress("C7",
                new EloStandings.Progress(0, 0, 0, 2, 6, 3), true);
        assertThat(row(afterFirst, 1).strongerCategories()).containsExactly(next, progress);
        var seeded = new PreviewEloReplay(40).replay(FIRST_DAY, NAMES, List.of(initial, opponents, distant));
        assertThat(row(seeded, 1).strongerCategories()).containsExactly(next, progress);
        assertThat(row(afterFirst, 1).elo()).isNotEqualTo(row(
                replay.replay(FIRST_DAY, NAMES, List.of(initial, opponents)), 1).elo());

        var adjacent = event("S-4", 2, "C7", winningRun("adjacent", 5));
        var afterAdjacent = replay.replay(FIRST_DAY, NAMES, List.of(initial, opponents, distant, adjacent));
        assertThat(row(afterAdjacent, 1).category()).isEqualTo("C7");

        var secondC5 = event("S-5", 3, "C5", List.of(
                game("second-c5", 1, List.of(1L, 2L, 3L, 4L), 6, 4, false)));
        var afterSecond = replay.replay(FIRST_DAY, NAMES, List.of(initial, opponents, distant, secondC5));
        assertThat(row(afterSecond, 1).category()).isEqualTo("C5");
        assertThat(row(afterSecond, 1).confirmed()).isTrue();
        assertThat(row(afterSecond, 1).strongerCategories()).extracting(EloStandings.CategoryProgress::category)
                .containsExactly("C4");
    }

    private List<PreviewEloReplay.Game> winningRun(String prefix, int matches) {
        var games = new ArrayList<PreviewEloReplay.Game>();
        for (int batch = 1; batch <= matches; batch++) {
            games.add(game(prefix + batch, batch, List.of(1L, 2L, 3L, 4L), 6, 4, batch == matches));
        }
        return games;
    }

    private PreviewEloReplay.Event event(String key, int daysLater, String category, List<PreviewEloReplay.Game> games) {
        return new PreviewEloReplay.Event(key, FIRST_DAY.plusDays(daysLater), category, games, Set.of());
    }

    private PreviewEloReplay.Game game(String key, int batch, List<Long> ids, int left, int right, boolean finalMatch) {
        return new PreviewEloReplay.Game(key, batch, ids, left, right, finalMatch);
    }

    private EloStandings.Row row(EloStandings.Snapshot snapshot, long id) {
        return snapshot.rows().stream().filter(player -> player.id() == id).findFirst().orElseThrow();
    }
}
