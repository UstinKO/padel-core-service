package com.padle.core.padelcoreservice.preview;

import com.padle.core.application.elo.EloMatchHistory;
import com.padle.core.padelcoreservice.rating.EloPilotProperties;
import com.padle.core.padelcoreservice.rating.EloPilotSnapshot;
import com.padle.core.padelcoreservice.service.KingOfCourtService;
import com.padle.core.padelcoreservice.service.americano.AmericanoService;
import com.padle.core.padelcoreservice.service.americano.TeamPlayoffService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Чтение результатов без тестовых фикстур, записей рейтинга и таблиц исправлений preview. */
@Service
@Profile("!preview")
@ConditionalOnProperty(name = {"app.rating.pilot.enabled", "app.rating.pilot.auto-refresh"}, havingValue = "true")
public class PilotEloRefresh {
    private final EloRefreshSource source;
    private final PreviewEloLiveEvents live;
    private final EloPilotSnapshot initial;
    private final PreviewEloReplay replay;
    private final boolean formatWeighted;
    private final boolean excludeMixedPairs;
    private final EloMatchHistory storage;
    private final ObjectMapper mapper;
    private final byte[] historicalInput;
    private final byte[] initialSnapshot;

    public PilotEloRefresh(ObjectMapper mapper, EloPilotProperties properties, Path historyPath, EloMatchHistory storage,
                           KingOfCourtService king, AmericanoService americano, TeamPlayoffService playoff)
            throws IOException {
        this(mapper, properties, historyPath, storage, king, americano, playoff, false, false);
    }

    public PilotEloRefresh(ObjectMapper mapper, EloPilotProperties properties, Path historyPath, EloMatchHistory storage,
                           KingOfCourtService king, AmericanoService americano, TeamPlayoffService playoff,
                           boolean formatWeighted) throws IOException {
        this(mapper, properties, historyPath, storage, king, americano, playoff, formatWeighted, false);
    }

    @Autowired
    public PilotEloRefresh(ObjectMapper mapper, EloPilotProperties properties,
                           @Value("${app.rating.pilot.history}") Path historyPath, EloMatchHistory storage,
                           KingOfCourtService king, AmericanoService americano, TeamPlayoffService playoff,
                           @Value("${app.rating.pilot.format-weighted:false}") boolean formatWeighted,
                           @Value("${app.rating.pilot.exclude-mixed-pairs:true}") boolean excludeMixedPairs)
            throws IOException {
        this.mapper = mapper;
        historicalInput = Files.readAllBytes(historyPath);
        initialSnapshot = Files.readAllBytes(properties.snapshot());
        source = mapper.readValue(historicalInput, EloRefreshSource.class);
        initial = mapper.readValue(initialSnapshot, EloPilotSnapshot.class);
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
        live = new PreviewEloLiveEvents(storage, king, americano, playoff);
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
            var imported = storage.importedEvents();
            if (!imported.isEmpty()) {
                zip.putNextEntry(new ZipEntry("imported-events.json"));
                zip.write(mapper.writeValueAsBytes(imported.stream().map(mapper::readTree).toList()));
                zip.closeEntry();
            }
        }
        return buffer.toByteArray();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PreviewEloRanking.Snapshot calculate() {
        return calculateHistory(currentHistory());
    }

    private PreviewEloRanking.Snapshot calculateHistory(PreviewEloReplay.History history) {
        var asOf = history.events().stream().map(PreviewEloReplay.Event::day).max(LocalDate::compareTo)
                .filter(day -> day.isAfter(initial.snapshot().asOf())).orElse(initial.snapshot().asOf());
        return replay.replay(asOf, history.names(), history.events());
    }

    private PreviewEloReplay.History currentHistory() {
        var testIds = storage.testTournamentIds();
        var excluded = new HashSet<>(source.excludedEvents());
        testIds.forEach(id -> excluded.add("S-" + id));
        var history = excludeTestTournaments(correctJuneQuarterfinal(source.merge(
                live.load(source.liveAfter(), source.managedIds(), excluded))), testIds);
        if (excludeMixedPairs) history = excludeMixedPairs(history, storage.mixedPairTournamentIds());
        for (String json : storage.importedEvents()) {
            history = appendImported(history, mapper.readValue(json, PreviewEloReplay.Event.class));
        }
        return history;
    }

    private PreviewEloReplay.History appendImported(PreviewEloReplay.History history, PreviewEloReplay.Event event) {
        var ids = event.games().stream().flatMap(game -> game.ids().stream()).collect(java.util.stream.Collectors.toSet());
        var names = new HashMap<>(history.names());
        storage.playerNames(ids).forEach(names::putIfAbsent);
        var events = new ArrayList<>(history.events());
        events.add(event);
        return new PreviewEloReplay.History(names, events, history.aliases());
    }

    public record ImportResult(boolean applied, int matches, PreviewEloRanking.Snapshot before,
                               PreviewEloRanking.Snapshot after) { }

    @Transactional
    public ImportResult importHistoricalEvent(byte[] data, boolean apply, String actor) {
        if (data.length == 0 || data.length > 1_000_000) throw new IllegalArgumentException("Invalid file size");
        var eventNode = mapper.readTree(data).required("event");
        if (!eventNode.isObject()) {
            throw new IllegalArgumentException("Некорректный архивный турнир");
        }
        var event = mapper.treeToValue(eventNode, PreviewEloReplay.Event.class);
        if (event.key() == null || !event.key().matches("[A-Za-z0-9][A-Za-z0-9:_-]{0,159}")
                || event.key().startsWith("S-") || event.day() == null || event.day().isAfter(source.liveAfter())
                || event.level() < 3 || event.level() > 10 || event.format() == null || !Set.of("king", "americano", "pair").contains(event.format())
                || event.title() == null || event.title().isBlank() || event.title().length() > 200
                || event.games().isEmpty() || event.games().size() > 1000
                || (event.resultsUrl() != null && !event.resultsUrl().startsWith("https://"))) {
            throw new IllegalArgumentException("Invalid historical tournament");
        }
        if (apply) storage.lockImports();
        var history = currentHistory();
        var canonical = new PreviewEloReplay.History(history.names(), List.of(event), history.aliases()).events().get(0);
        var ids = canonical.games().stream().flatMap(g -> g.ids().stream()).collect(java.util.stream.Collectors.toSet());
        if (!storage.playerNames(ids).keySet().containsAll(ids) || !ids.containsAll(canonical.champions())
                || !ids.containsAll(canonical.runnersUp())) throw new IllegalArgumentException("Unknown player ID");
        var keys = new HashSet<String>();
        var fingerprints = new HashSet<String>();
        for (var old : history.events()) {
            if (old.key().equals(canonical.key())) throw new IllegalArgumentException("Tournament already exists");
            for (var game : old.games()) {
                keys.add(game.key());
                if (old.day().equals(canonical.day())) fingerprints.add(fingerprint(game));
            }
        }
        for (var game : canonical.games()) {
            if (game.key() == null || game.key().isBlank() || game.key().length() > 200
                    || !keys.add(game.key()) || !fingerprints.add(fingerprint(game)) || (game.left() == 0 && game.right() == 0)) {
                throw new IllegalArgumentException("Duplicate or invalid match");
            }
        }
        var before = calculateHistory(history);
        var after = calculateHistory(appendImported(history, canonical));
        if (apply) storage.saveImportedEvent(canonical.key(), mapper.writeValueAsString(canonical), actor);
        return new ImportResult(apply, canonical.games().size(), before, after);
    }

    private static String fingerprint(PreviewEloReplay.Game game) {
        var a = game.ids().subList(0, 2).stream().sorted().toList() + ":" + game.left();
        var b = game.ids().subList(2, 4).stream().sorted().toList() + ":" + game.right();
        return a.compareTo(b) <= 0 ? a + "/" + b : b + "/" + a;
    }

    static PreviewEloReplay.History excludeMixedPairs(PreviewEloReplay.History history, Set<Long> mixedPairIds) {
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

    static Map<Long, List<UnratedTournament>> mixedPairHistory(PreviewEloReplay.History history, Set<Long> mixedIds) {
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

    static PreviewEloReplay.History excludeTestTournaments(PreviewEloReplay.History history, Set<Long> testIds) {
        var keys = testIds.stream().map(id -> "S-" + id).collect(java.util.stream.Collectors.toSet());
        return new PreviewEloReplay.History(history.names(), history.events().stream()
                .filter(event -> !keys.contains(event.key())).toList(), history.aliases());
    }

    static PreviewEloReplay.History correctJuneQuarterfinal(PreviewEloReplay.History history) {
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
