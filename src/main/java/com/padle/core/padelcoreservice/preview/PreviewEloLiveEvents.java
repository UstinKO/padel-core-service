package com.padle.core.padelcoreservice.preview;

import com.padle.core.application.elo.EloMatchHistory;
import com.padle.core.application.tournament.AmericanoFinalOrder;
import com.padle.core.padelcoreservice.service.KingOfCourtService;
import com.padle.core.padelcoreservice.service.americano.AmericanoService;
import com.padle.core.padelcoreservice.service.americano.TeamPlayoffService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Component
@Profile("preview")
@ConditionalOnProperty("app.preview.elo-history")
@RequiredArgsConstructor
class PreviewEloLiveEvents {
    private final EloMatchHistory storage;
    private final KingOfCourtService king;
    private final AmericanoService americano;
    private final TeamPlayoffService playoff;

    private record ScoredMatch(EloMatchHistory.Match match, PreviewEloReplay.Game game) {
        private ScoredMatch(EloMatchHistory.Match match) {
            this(match, new PreviewEloReplay.Game(match.format() + ":" + match.matchId(), match.batch(),
                    match.playerIds(), match.left(), match.right(), match.verifiedFinal()));
        }
    }

    record LiveHistory(List<PreviewEloReplay.Event> events, Map<Long, String> names) { }

    LiveHistory load(LocalDate cutoff) {
        return load(cutoff, Set.of(), Set.of());
    }

    LiveHistory load(LocalDate cutoff, Set<Long> managedIds, Set<String> excludedEvents) {
        var scoredMatches = storage.scoredMatches(cutoff, managedIds).stream().map(ScoredMatch::new).toList();
        var groups = scoredMatches.stream().filter(item -> !excludedEvents.contains("S-" + item.match().eventId()))
                .collect(Collectors.groupingBy(item -> item.match().eventId()));
        var events = groups.values().stream().map(tournament -> {
            var first = tournament.get(0).match();
            var podium = individualPodium(first);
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
                ? playoff.computeQualMatchOrdinals(eventId) : Map.of();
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

    private List<Long> individualPodium(EloMatchHistory.Match first) {
        if (!first.finished()) {
            return List.of();
        }
        return switch (first.format()) {
            case "king" -> king.getRanking(first.formatId()).stream().limit(2)
                    .map(player -> player.getPlayerId()).toList();
            case "americano" -> {
                var order = first.finalOrder() == null ? AmericanoFinalOrder.SCORE_DESC
                        : AmericanoFinalOrder.valueOf(first.finalOrder());
                yield americano.getRanking(first.eventId(), order.sortBy(), order.ascending() ? "ASC" : "DESC")
                        .stream().limit(2).map(player -> player.getPlayerId()).toList();
            }
            default -> List.of();
        };
    }
}
