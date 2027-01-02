package com.padle.core.application.elo;

import com.padle.core.application.elo.PreviewEloCorrections.Score;
import com.padle.core.application.preview.CorrectHistoricalScore;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

public class PreviewEloCalculation implements CorrectHistoricalScore, PreviewEloResults {
    private final PreviewEloReplay.History history;
    private final Map<String, PreviewEloReplay.Game> historicalGames;
    private final PreviewEloCorrections storage;
    private final EloLiveEvents liveEvents;
    private final PreviewEloReplay replay;
    private final boolean includeTestResults;
    private final int startStep;

    public PreviewEloCalculation(PreviewEloReplay.History history, PreviewEloCorrections storage,
            EloLiveEvents liveEvents, int startStep, boolean includeTestResults) {
        this.history = history;
        this.storage = storage;
        this.liveEvents = liveEvents;
        this.startStep = startStep;
        this.includeTestResults = includeTestResults;
        this.replay = new PreviewEloReplay(startStep);
        historicalGames = history.events().stream().flatMap(event -> event.games().stream())
                .collect(Collectors.toUnmodifiableMap(PreviewEloReplay.Game::key, Function.identity()));
        if (historicalGames.isEmpty()) {
            throw new IllegalArgumentException("История Elo не содержит матчей");
        }
        storage.initialize();
    }

    public int startStep() {
        return startStep;
    }

    public Map<Long, Long> aliases() {
        return history.aliases();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public EloStandings.Snapshot calculate(LocalDate cutoff) {
        if (!includeTestResults) {
            return replay.replay(cutoff, history.names(), history.events());
        }
        var corrections = storage.scores();
        var live = liveEvents.load(cutoff);
        var events = Stream.concat(history.events().stream().map(event -> corrected(event, corrections)),
                live.events().stream()).toList();
        var names = new HashMap<>(live.names());
        names.putAll(history.names());
        var combined = new PreviewEloReplay.History(names, events, history.aliases());
        return replay.replay(cutoff, combined.names(), combined.events());
    }

    private PreviewEloReplay.Event corrected(PreviewEloReplay.Event event, Map<String, Score> corrections) {
        var games = event.games().stream().map(game -> {
            var score = corrections.get(game.key());
            return score == null ? game : game.withScore(score.left(), score.right());
        }).toList();
        return new PreviewEloReplay.Event(event.key(), event.day(), event.category(), games, event.champions(),
                event.runnersUp(), event.title(), event.format(), event.resultsUrl());
    }

    @Transactional
    public void correctScore(String matchKey, int left, int right, String reason) {
        var game = historicalGames.get(matchKey);
        if (game == null) {
            throw new UnknownMatch();
        }
        try {
            game.withScore(left, right);
        } catch (IllegalArgumentException invalid) {
            throw new InvalidScore();
        }
        storage.save(matchKey, left, right, reason);
    }
}
