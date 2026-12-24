package com.padle.core.application.elo;

import com.padle.core.application.elo.EloRefreshSource.LiveHistory;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

public class EloLiveEvents implements EloPilotResults.LiveResults {
    public interface Standings {
        List<Long> podium(EloMatchHistory.Match match);
        Map<Long, int[]> qualificationOrdinals(long eventId);
    }

    private final EloMatchHistory storage;
    private final Standings standings;

    public EloLiveEvents(EloMatchHistory storage, Standings standings) {
        this.storage = storage;
        this.standings = standings;
    }

    private record ScoredMatch(EloMatchHistory.Match match, PreviewEloReplay.Game game) {
        private ScoredMatch(EloMatchHistory.Match match) {
            this(match, new PreviewEloReplay.Game(match.format() + ":" + match.matchId(), match.batch(),
                    match.playerIds(), match.left(), match.right(), match.verifiedFinal()));
        }
    }

    public LiveHistory load(LocalDate cutoff) {
        return load(cutoff, Set.of(), Set.of());
    }

    public LiveHistory load(LocalDate cutoff, Set<Long> managedIds, Set<String> excludedEvents) {
        var scoredMatches = storage.scoredMatches(cutoff, managedIds).stream().map(ScoredMatch::new).toList();
        var groups = scoredMatches.stream().filter(item -> !excludedEvents.contains("S-" + item.match().eventId()))
                .collect(Collectors.groupingBy(item -> item.match().eventId()));
        var events = groups.values().stream().map(tournament -> {
            var first = tournament.get(0).match();
            var podium = first.finished() ? standings.podium(first) : List.<Long>of();
            return new PreviewEloReplay.Event("S-" + first.eventId(), first.day(), first.category(),
                    games(first.eventId(), tournament), Set.copyOf(podium.stream().limit(1).toList()),
                    Set.copyOf(podium.stream().skip(1).limit(1).toList()), first.title(), first.format(),
                    switch (first.format()) {
                        case "king" -> "/torneo/" + first.eventId() + "/king-of-court";
                        case "pair" -> (first.roundRobin() ? "/tournaments/team-americano/" : "/tournaments/team-playoff/") + first.eventId();
                        default -> "/tournaments/americano/" + first.eventId();
                    });
        }).toList();
        var ids = scoredMatches.stream().flatMap(item -> item.game().ids().stream()).collect(Collectors.toSet());
        return new LiveHistory(events, storage.playerNames(ids));
    }

    private List<PreviewEloReplay.Game> games(long eventId, List<ScoredMatch> tournament) {
        Map<Long, int[]> ordinals = tournament.stream().anyMatch(item -> item.match().qualificationId() != null)
                ? standings.qualificationOrdinals(eventId) : Map.of();
        return tournament.stream().map(item -> {
            var game = item.game();
            var qualificationId = item.match().qualificationId();
            var ordinal = qualificationId == null ? null : ordinals.get(qualificationId);
            if (ordinal == null) {
                return game;
            }
            int batch = Math.max(ordinal[0], ordinal[1]) >= 2 ? 2 : 1;
            return new PreviewEloReplay.Game(game.key(), batch, game.ids(), game.left(), game.right(), game.verifiedFinal());
        }).toList();
    }

}
