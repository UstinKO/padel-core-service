package com.padle.core.application.elo;

import com.padle.core.application.admin.RatingHistoryExport;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

public class EloPilotResults implements RatingHistoryExport {
    private final EloRefreshSource source;
    private final LiveResults live;
    private final EloPilotSnapshot initial;
    private final PreviewEloReplay replay;
    private final boolean formatWeighted;
    private final boolean excludeMixedPairs;
    private final EloMatchHistory storage;
    private final byte[] historicalInput;
    private final byte[] initialSnapshot;

    public interface LiveResults {
        EloRefreshSource.LiveHistory load(LocalDate cutoff, Set<Long> managedIds, Set<String> excludedEvents);
    }

    public EloPilotResults(EloRefreshSource source, EloPilotSnapshot initial, byte[] historicalInput,
            byte[] initialSnapshot, LiveResults live, EloMatchHistory storage, boolean formatWeighted, boolean excludeMixedPairs) {
        this.source = source;
        this.initial = initial;
        this.historicalInput = historicalInput.clone();
        this.initialSnapshot = initialSnapshot.clone();
        var originalReplay = new PreviewEloReplay(initial.startStep(), initial.formatWeighted());
        var baseline = originalReplay.replay(initial.snapshot().asOf(), source.history().names(), source.history().events());
        boolean matches = baseline.equals(initial.snapshot()) || PreviewEloReplay
                .forLegacySnapshot(initial.startStep(), initial.formatWeighted())
                .replay(initial.snapshot().asOf(), source.history().names(), source.history().events())
                .equals(initial.snapshot());
        if (!matches || !source.history().aliases().equals(initial.aliases())
                || source.liveAfter().isAfter(initial.snapshot().asOf())) {
            throw new IllegalArgumentException("История не воспроизводит проверенный срез пилота Elo");
        }
        this.formatWeighted = formatWeighted || initial.formatWeighted();
        this.excludeMixedPairs = excludeMixedPairs;
        this.storage = storage;
        replay = new PreviewEloReplay(initial.startStep(), this.formatWeighted);
        this.live = live;
    }

    public boolean isFormatWeighted() {
        return formatWeighted;
    }

    /** Только использованные при запуске исходники; не содержит путь к файлам или конфигурацию. */
    public byte[] exportHistoricalInputs() throws IOException {
        var buffer = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(buffer)) {
            zip.putNextEntry(new ZipEntry("rating-source.json"));
            zip.write(historicalInput);
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("pilot-snapshot.json"));
            zip.write(initialSnapshot);
            zip.closeEntry();
        }
        return buffer.toByteArray();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public EloStandings.Snapshot calculate() {
        var testIds = storage.testTournamentIds();
        var excluded = new HashSet<>(source.excludedEvents());
        testIds.forEach(id -> excluded.add("S-" + id));
        var history = excludeTestTournaments(correctJuneQuarterfinal(source.merge(
                live.load(source.liveAfter(), source.managedIds(), excluded))), testIds);
        if (excludeMixedPairs) {
            var mixedPairIds = storage.mixedPairTournamentIds();
            history = excludeMixedPairs(history, mixedPairIds);
        }
        var asOf = history.events().stream().map(PreviewEloReplay.Event::day).max(LocalDate::compareTo)
                .filter(day -> day.isAfter(initial.snapshot().asOf())).orElse(initial.snapshot().asOf());
        return replay.replay(asOf, history.names(), history.events());
    }

    public static PreviewEloReplay.History excludeMixedPairs(PreviewEloReplay.History history, Set<Long> mixedPairIds) {
        var keys = mixedPairIds.stream().map(id -> "S-" + id).collect(java.util.stream.Collectors.toSet());
        return new PreviewEloReplay.History(history.names(), history.events().stream()
                .filter(event -> !keys.contains(event.key()) || !"pair".equals(event.format()))
                .toList(), history.aliases());
    }

    public record UnratedTournament(LocalDate day, String title, String category, String resultsUrl) { }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Map<Long, List<UnratedTournament>> mixedPairHistory() {
        if (!excludeMixedPairs) return Map.of();
        var testIds = storage.testTournamentIds();
        var mixedIds = storage.mixedPairTournamentIds();
        var excluded = new HashSet<>(source.excludedEvents());
        testIds.forEach(id -> excluded.add("S-" + id));
        var history = excludeTestTournaments(correctJuneQuarterfinal(source.merge(
                live.load(source.liveAfter(), source.managedIds(), excluded))), testIds);
        return mixedPairHistory(history, mixedIds);
    }

    public static Map<Long, List<UnratedTournament>> mixedPairHistory(PreviewEloReplay.History history, Set<Long> mixedIds) {
        var result = new HashMap<Long, List<UnratedTournament>>();
        var mixedKeys = mixedIds.stream().map(id -> "S-" + id).collect(java.util.stream.Collectors.toSet());
        history.events().stream().filter(event -> "pair".equals(event.format()) && mixedKeys.contains(event.key()))
                .sorted(Comparator.comparing(PreviewEloReplay.Event::day).reversed()
                        .thenComparing(PreviewEloReplay.Event::key))
                .forEach(event -> {
                    var item = new UnratedTournament(event.day(), event.title(), event.category(), event.resultsUrl());
                    event.games().stream().flatMap(game -> game.ids().stream()).distinct()
                            .forEach(id -> result.computeIfAbsent(id, ignored -> new ArrayList<>()).add(item));
                });
        history.aliases().forEach((alias, canonical) -> {
            if (result.containsKey(canonical)) result.put(alias, result.get(canonical));
        });
        result.replaceAll((id, tournaments) -> List.copyOf(tournaments));
        return Map.copyOf(result);
    }

    public static PreviewEloReplay.History excludeTestTournaments(PreviewEloReplay.History history, Set<Long> testIds) {
        var keys = testIds.stream().map(id -> "S-" + id).collect(java.util.stream.Collectors.toSet());
        return new PreviewEloReplay.History(history.names(), history.events().stream()
                .filter(event -> !keys.contains(event.key())).toList(), history.aliases());
    }

    public static PreviewEloReplay.History correctJuneQuarterfinal(PreviewEloReplay.History history) {
        var events = history.events().stream().map(event -> {
            if (!event.key().equals("B-1297006686")) return event;
            var games = event.games().stream().map(game -> {
                if (!game.key().equals("B-1297006686:N4:N5")) return game;
                if (!game.ids().equals(List.of(166L, 461L, 225L, 221L))) {
                    throw new IllegalStateException("Unexpected lineup in corrected June quarterfinal");
                }
                return new PreviewEloReplay.Game(game.key(), game.batch(), List.of(166L, 407L, 225L, 221L),
                        game.left(), game.right(), game.verifiedFinal());
            }).toList();
            return new PreviewEloReplay.Event(event.key(), event.day(), event.category(), games,
                    event.champions(), event.runnersUp(), event.title(), event.format(), event.resultsUrl());
        }).toList();
        return new PreviewEloReplay.History(history.names(), events, history.aliases());
    }

}
