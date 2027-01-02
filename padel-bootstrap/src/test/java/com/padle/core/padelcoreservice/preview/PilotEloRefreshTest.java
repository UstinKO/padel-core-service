package com.padle.core.padelcoreservice.preview;

import com.padle.core.application.elo.EloMatchHistory;
import com.padle.core.application.elo.EloPilotSnapshot;
import com.padle.core.application.elo.EloRefreshSource;
import com.padle.core.application.elo.EloStandings;
import com.padle.core.application.elo.PreviewEloReplay;
import com.padle.core.padelcoreservice.rating.EloPilotProperties;
import com.padle.core.padelcoreservice.service.KingOfCourtService;
import com.padle.core.padelcoreservice.service.americano.AmericanoService;
import com.padle.core.padelcoreservice.service.americano.TeamPlayoffService;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class PilotEloRefreshTest {
    @TempDir Path directory;

    @Test
    void excludesMixedPairsFromEloAndCategoriesButKeepsIndividualMixedAndOtherPairs() {
        var day = LocalDate.of(2026, 11, 28);
        var names = Map.of(1L, "A", 2L, "B", 3L, "C", 4L, "D",
                5L, "E", 6L, "F", 7L, "G", 8L, "H");
        var base = new PreviewEloReplay.Game("individual", 1, List.of(1L, 2L, 3L, 4L), 11, 10, false);
        var mixed = new PreviewEloReplay.Game("mixed", 1, List.of(1L, 2L, 5L, 6L), 6, 3, false);
        var mixedOnly = new PreviewEloReplay.Game("mixed-only", 1, List.of(5L, 6L, 7L, 8L), 6, 3, false);
        var ordinary = new PreviewEloReplay.Game("ordinary", 1, List.of(1L, 3L, 2L, 4L), 6, 4, false);
        var events = List.of(
                new PreviewEloReplay.Event("S-45", day, "C9", List.of(base), Set.of(), Set.of(), "Individual", "king", null),
                new PreviewEloReplay.Event("S-196", day, "C7", List.of(mixed), Set.of(), Set.of(), "Mixed", "pair", null),
                new PreviewEloReplay.Event("S-197", day, "C7", List.of(mixedOnly), Set.of(), Set.of(), "Mixed", "pair", null),
                new PreviewEloReplay.Event("S-198", day, "C8", List.of(ordinary), Set.of(), Set.of(), "Pairs", "pair", null));
        var history = new PreviewEloReplay.History(names, events);
        var filtered = PilotEloRefresh.excludeMixedPairs(history, Set.of(196L, 197L, 45L));
        assertThat(filtered.events()).extracting(PreviewEloReplay.Event::key).containsExactly("S-45", "S-198");
        var replay = new PreviewEloReplay(40, true);
        var actual = replay.replay(day, filtered.names(), filtered.events());
        var expected = replay.replay(day, names, List.of(events.get(0), events.get(3)));
        assertThat(actual).isEqualTo(expected);
        assertThat(actual.rows()).extracting(EloStandings.Row::id).containsExactlyInAnyOrder(1L, 2L, 3L, 4L);
        assertThat(replay.replay(day, names, events).rows()).hasSize(8);
        assertThat(replay.replay(day, names, events).rows()).isNotEqualTo(actual.rows());
        var mixedHistory = PilotEloRefresh.mixedPairHistory(history, Set.of(196L, 197L, 45L));
        assertThat(mixedHistory.get(7L)).hasSize(1).extracting(PilotEloRefresh.UnratedTournament::title)
                .containsExactly("Mixed");
        assertThat(mixedHistory.get(1L)).hasSize(1);
        assertThat(mixedHistory).doesNotContainKey(3L);
        var correctedMixed = new PreviewEloReplay.Event("S-196", day, "C7",
                List.of(mixed.withScore(3, 6)), Set.of(), Set.of(), "Mixed", "pair", null);
        var correctedHistory = new PreviewEloReplay.History(names,
                List.of(events.get(0), correctedMixed, events.get(2), events.get(3)));
        var filteredAfterCorrection = PilotEloRefresh.excludeMixedPairs(correctedHistory, Set.of(196L, 197L));
        assertThat(replay.replay(day, filteredAfterCorrection.names(), filteredAfterCorrection.events()))
                .isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({"C5,C5,1632,1608", "C4,—,1512,1488"})
    void acceptsFrozenSnapshotBeforeTheC3ScaleWithoutChangingItsData(String eventLevel, String category,
                                                                   int winnerRating, int loserRating) throws Exception {
        var mapper = JsonMapper.builder().findAndAddModules().build();
        var day = LocalDate.of(2026, 11, 12);
        var game = new PreviewEloReplay.Game("pair:1", 1, List.of(1L, 2L, 3L, 4L), 6, 4, false);
        var event = new PreviewEloReplay.Event("S-1", day, eventLevel, List.of(game),
                Set.of(), Set.of(), "Legacy", "pair", null);
        var names = Map.of(1L, "A", 2L, "B", 3L, "C", 4L, "D");
        var history = new PreviewEloReplay.History(names, List.of(event));
        var historyPath = directory.resolve("legacy-history.json");
        var snapshotPath = directory.resolve("legacy-snapshot.json");
        Files.writeString(historyPath, mapper.writeValueAsString(new EloRefreshSource(history, day, Set.of(), Set.of())));
        var rows = List.of(1L, 2L, 3L, 4L).stream().map(id -> {
            boolean winner = id <= 2;
            int rating = winner ? winnerRating : loserRating;
            return new EloStandings.Row(id, names.get(id), category, false, BigDecimal.valueOf((double) rating),
                    winner ? 1 : 3, 4, winner ? 1 : 3,
                    eventLevel.equals("C5") ? new EloStandings.Progress(1, 1, winner ? 1 : 0, 1, 5, winner ? 2 : 3) : null, List.of(),
                    new EloStandings.Achievements(1, 1, 0, 0),
                    List.of(new EloStandings.TournamentElo(day, eventLevel, rating, winner ? 12 : -12,
                            1, winner ? 1 : 0, "Legacy", "pair", null)));
        }).toList();
        var frozen = new EloStandings.Snapshot(day, rows);
        Files.writeString(snapshotPath, mapper.writeValueAsString(new EloPilotSnapshot(frozen, 40, Map.of())));
        byte[] original = Files.readAllBytes(snapshotPath);
        var properties = new EloPilotProperties(true, Set.of(1L), snapshotPath);
        var storage = mock(EloMatchHistory.class);
        var king = mock(KingOfCourtService.class);
        var americano = mock(AmericanoService.class);
        var playoff = mock(TeamPlayoffService.class);
        var loadedHistory = Files.readAllBytes(historyPath);
        var loadedRefresh = new PilotEloRefresh(mapper, properties, historyPath, storage, king, americano, playoff);
        Files.writeString(historyPath, "changed after startup");
        Files.writeString(snapshotPath, "changed after startup");
        try (var zip = new ZipInputStream(new ByteArrayInputStream(loadedRefresh.exportHistoricalInputs()))) {
            assertThat(zip.getNextEntry().getName()).isEqualTo("rating-source.json");
            assertThat(zip.readAllBytes()).isEqualTo(loadedHistory);
            assertThat(zip.getNextEntry().getName()).isEqualTo("pilot-snapshot.json");
            assertThat(zip.readAllBytes()).isEqualTo(original);
            assertThat(zip.getNextEntry()).isNull();
        }
        Files.write(historyPath, loadedHistory);
        Files.write(snapshotPath, original);
        assertThat(Files.readAllBytes(snapshotPath)).isEqualTo(original);
        Files.writeString(snapshotPath, mapper.writeValueAsString(new EloPilotSnapshot(frozen, 40, Map.of(), true)));
        assertThatThrownBy(() -> new PilotEloRefresh(mapper, properties, historyPath, storage, king, americano, playoff))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("не воспроизводит");
        org.mockito.Mockito.verify(storage).importedEvents();
        org.mockito.Mockito.verifyNoMoreInteractions(storage);
        verifyNoInteractions(king, americano, playoff);
    }

    @Test
    void acceptsFrozenSixMatchFinalistSnapshotAndReplaysItWithTheFiveMatchRule() throws Exception {
        var mapper = JsonMapper.builder().findAndAddModules().build();
        var day = LocalDate.of(2026, 11, 12);
        var names = Map.of(1L, "A", 2L, "B", 3L, "C", 4L, "D");
        var games = IntStream.rangeClosed(1, 5).mapToObj(batch -> new PreviewEloReplay.Game(
                "pair:" + batch, batch, List.of(1L, 2L, 3L, 4L),
                batch <= 3 ? 6 : 4, batch <= 3 ? 4 : 6, batch == 5)).toList();
        var event = new PreviewEloReplay.Event("S-1", day, "C3", games,
                Set.of(), Set.of(), "Pairs", "pair", null);
        var history = new PreviewEloReplay.History(names, List.of(event));
        var source = new EloRefreshSource(history, day, Set.of(), Set.of());
        var latest = new PreviewEloReplay(40, true).replay(day, names, history.events());
        var frozenRows = latest.rows().stream().map(row -> row.id() > 2 ? row : new EloStandings.Row(
                row.id(), row.name(), row.category(), false, row.elo(), row.categoryPlace(), row.categorySize(),
                row.overallPlace(), new EloStandings.Progress(1, 5, 3, 1, 1, 0), row.strongerCategories(),
                row.achievements(), row.tournamentHistory())).toList();
        var frozen = new EloPilotSnapshot(new EloStandings.Snapshot(day, frozenRows), 40, Map.of(), true);
        var historyPath = directory.resolve("finalist-history.json");
        var snapshotPath = directory.resolve("finalist-snapshot.json");
        Files.writeString(historyPath, mapper.writeValueAsString(source));
        byte[] snapshotBytes = mapper.writeValueAsBytes(frozen);
        Files.write(snapshotPath, snapshotBytes);
        assertThat(latest.rows().stream().filter(row -> row.id() <= 2)).allMatch(EloStandings.Row::confirmed);
        assertThat(frozenRows).noneMatch(EloStandings.Row::confirmed);

        var refresh = new PilotEloRefresh(mapper, new EloPilotProperties(true, Set.of(1L), snapshotPath), historyPath,
                mock(EloMatchHistory.class), mock(KingOfCourtService.class), mock(AmericanoService.class),
                mock(TeamPlayoffService.class));
        assertThat(refresh.calculate()).isEqualTo(latest);
        try (var zip = new ZipInputStream(new ByteArrayInputStream(refresh.exportHistoricalInputs()))) {
            assertThat(zip.getNextEntry().getName()).isEqualTo("rating-source.json");
            assertThat(zip.getNextEntry().getName()).isEqualTo("pilot-snapshot.json");
            assertThat(zip.readAllBytes()).isEqualTo(snapshotBytes);
        }
    }

    @Test
    void markedTestTournamentDisappearsFromReplayedHistoryAndCanBeRestored() {
        var day = LocalDate.of(2026, 11, 14);
        var game = new PreviewEloReplay.Game("pair:1", 1, List.of(1L, 2L, 3L, 4L), 6, 4, false);
        var event = new PreviewEloReplay.Event("S-123", day, "C8", List.of(game), Set.of(), Set.of(), "Test", "pair", null);
        var history = new PreviewEloReplay.History(Map.of(1L, "A", 2L, "B", 3L, "C", 4L, "D"), List.of(event));
        var replay = new PreviewEloReplay(40, true);
        assertThat(replay.replay(day, history.names(), history.events()).rows()).hasSize(4);
        var excluded = PilotEloRefresh.excludeTestTournaments(history, Set.of(123L));
        assertThat(replay.replay(day, excluded.names(), excluded.events()).rows()).isEmpty();
        var restored = PilotEloRefresh.excludeTestTournaments(history, Set.of());
        assertThat(replay.replay(day, restored.names(), restored.events()).rows()).hasSize(4);
    }

    @Test
    void correctsQuarterfinalToConfirmedPlayerBeforeEloReplay() {
        var day = LocalDate.of(2026, 6, 14);
        var played = new PreviewEloReplay.Game("other", 1, List.of(166L, 407L, 225L, 221L), 6, 4, false);
        var disputed = new PreviewEloReplay.Game("B-1297006686:N4:N5", 4,
                List.of(166L, 461L, 225L, 221L), 2, 6, false);
        var event = new PreviewEloReplay.Event("B-1297006686", day, "D7", List.of(played, disputed),
                Set.of(), Set.of(), "Tournament", "pair", null);
        var history = new PreviewEloReplay.History(Map.of(166L, "Yulia", 407L, "Irina", 225L, "Tony", 221L, "Arina", 461L, "Alesia"), List.of(event));
        var corrected = PilotEloRefresh.correctJuneQuarterfinal(history);
        assertThat(corrected.events().get(0).games()).containsExactly(played,
                new PreviewEloReplay.Game("B-1297006686:N4:N5", 4, List.of(166L, 407L, 225L, 221L), 2, 6, false));
        assertThat(new PreviewEloReplay(40, true).replay(day, corrected.names(), corrected.events()).rows())
                .extracting(EloStandings.Row::id).doesNotContain(461L).contains(166L, 407L, 225L, 221L);
    }

    @ParameterizedTest
    @ValueSource(strings = {"C8", "C5", "C4", "C3"})
    void weightedRefreshRequiresMatchingWeightedSnapshotBeforeDatabaseRead(String level) throws Exception {
        var mapper = JsonMapper.builder().findAndAddModules().build();
        var day = LocalDate.of(2026, 11, 12);
        var game = new PreviewEloReplay.Game("pair:1", 1, List.of(1L, 2L, 3L, 4L), 6, 4, false);
        var event = new PreviewEloReplay.Event("S-1", day, level, List.of(game),
                Set.of(), Set.of(), "Pairs", "pair", null);
        var history = new PreviewEloReplay.History(Map.of(1L, "A", 2L, "B", 3L, "C", 4L, "D"), List.of(event));
        var source = new EloRefreshSource(history, day, Set.of(), Set.of());
        var historyPath = directory.resolve("weighted-history.json");
        var snapshotPath = directory.resolve("weighted-snapshot.json");
        Files.writeString(historyPath, mapper.writeValueAsString(source));
        var weighted = new PreviewEloReplay(40, true).replay(day, history.names(), history.events());
        Files.writeString(snapshotPath, mapper.writeValueAsString(new EloPilotSnapshot(weighted, 40, Map.of(), true)));
        var properties = new EloPilotProperties(true, Set.of(1L), snapshotPath);
        var storage = mock(EloMatchHistory.class);
        var king = mock(KingOfCourtService.class);
        var americano = mock(AmericanoService.class);
        var playoff = mock(TeamPlayoffService.class);
        assertThatCode(() -> new PilotEloRefresh(mapper, properties, historyPath, storage, king, americano, playoff))
                .doesNotThrowAnyException();
        Files.writeString(snapshotPath, mapper.writeValueAsString(new EloPilotSnapshot(weighted, 40, Map.of(), false)));
        assertThatThrownBy(() -> new PilotEloRefresh(mapper, properties, historyPath, storage, king, americano, playoff))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("не воспроизводит");
        verifyNoInteractions(storage, king, americano, playoff);
    }

    @Test
    void previewsAndPersistsHistoricalEventsAndRejectsReplayOfSameImport() throws Exception {
        var mapper = JsonMapper.builder().findAndAddModules().build();
        var day = LocalDate.of(2026, 11, 12);
        var names = Map.of(1L, "A", 2L, "B", 3L, "C", 4L, "D", 5L, "E");
        var base = new PreviewEloReplay.Event("S-1", day, "C8",
                List.of(new PreviewEloReplay.Game("americano:1", 1, List.of(1L, 2L, 3L, 4L), 9, 6, false)),
                Set.of(), Set.of(), "Base", "americano", null);
        var history = new PreviewEloReplay.History(names, List.of(base));
        var historyPath = directory.resolve("import-history.json");
        var snapshotPath = directory.resolve("import-snapshot.json");
        Files.writeString(historyPath, mapper.writeValueAsString(new EloRefreshSource(history, day, Set.of(), Set.of())));
        var initial = new PreviewEloReplay(40, true).replay(day, names, List.of(base));
        Files.writeString(snapshotPath, mapper.writeValueAsString(new EloPilotSnapshot(initial, 40, Map.of(), true)));
        var storage = mock(EloMatchHistory.class);
        var imported = new java.util.ArrayList<String>();
        org.mockito.Mockito.when(storage.importedEvents()).thenReturn(imported);
        org.mockito.Mockito.when(storage.playerNames(org.mockito.ArgumentMatchers.anySet())).thenReturn(names);
        org.mockito.Mockito.doAnswer(invocation -> { imported.add(invocation.getArgument(1)); return null; })
                .when(storage).saveImportedEvent(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString());
        var refresh = new PilotEloRefresh(mapper, new EloPilotProperties(true, Set.of(), snapshotPath), historyPath,
                storage, mock(KingOfCourtService.class), mock(AmericanoService.class), mock(TeamPlayoffService.class));
        var event = new PreviewEloReplay.Event("archive-1", day.minusDays(1), "C8",
                List.of(new PreviewEloReplay.Game("archive:1", 1, List.of(1L, 5L, 3L, 4L), 10, 5, false)),
                Set.of(), Set.of(), "Historical", "americano", null);
        var data = mapper.writeValueAsBytes(Map.of("event", event));
        var preview = refresh.importHistoricalEvent(data, false, "admin");
        assertThat(preview.applied()).isFalse();
        assertThat(preview.after().rows()).hasSize(5);
        assertThat(imported).isEmpty();
        assertThat(refresh.calculate()).isEqualTo(preview.before());
        var applied = refresh.importHistoricalEvent(data, true, "admin");
        assertThat(applied.after()).isEqualTo(preview.after());
        assertThat(imported).hasSize(1);
        assertThat(refresh.calculate()).isEqualTo(applied.after());
        assertThatThrownBy(() -> refresh.importHistoricalEvent(data, true, "admin"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("already exists");
    }

    @Test
    void requiresHistoryToReproduceSnapshotBeforeAnyDatabaseRead() throws Exception {
        var mapper = JsonMapper.builder().findAndAddModules().build();
        var day = LocalDate.of(2026, 11, 12);
        var game = new PreviewEloReplay.Game("americano:1", 1, List.of(1L, 2L, 3L, 4L), 6, 4, false);
        var history = new PreviewEloReplay.History(Map.of(1L, "A", 2L, "B", 3L, "C", 4L, "D"),
                List.of(new PreviewEloReplay.Event("S-1", day, "C7", List.of(game), Set.of())));
        var source = new EloRefreshSource(history, day, Set.of(), Set.of());
        var historyPath = directory.resolve("history.json");
        Files.writeString(historyPath, mapper.writeValueAsString(source));
        var snapshotPath = directory.resolve("snapshot.json");
        var snapshot = new PreviewEloReplay(40).replay(day, history.names(), history.events());
        Files.writeString(snapshotPath, mapper.writeValueAsString(new EloPilotSnapshot(snapshot, 40, Map.of())));
        var properties = new EloPilotProperties(true, Set.of(1L), snapshotPath);
        var storage = mock(EloMatchHistory.class);
        var king = mock(KingOfCourtService.class);
        var americano = mock(AmericanoService.class);
        var playoff = mock(TeamPlayoffService.class);
        assertThatCode(() -> new PilotEloRefresh(mapper, properties, historyPath, storage, king, americano, playoff))
                .doesNotThrowAnyException();
        assertThat(new PilotEloRefresh(mapper, properties, historyPath, storage, king, americano, playoff, true).isFormatWeighted()).isTrue();
        Files.writeString(snapshotPath, mapper.writeValueAsString(new EloPilotSnapshot(snapshot, 80, Map.of())));
        assertThatThrownBy(() -> new PilotEloRefresh(mapper, properties, historyPath, storage, king, americano, playoff))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("не воспроизводит");
        verifyNoInteractions(storage, king, americano, playoff);
    }
}
