package com.padle.core.padelcoreservice.preview;

import com.padle.core.application.elo.EloLiveEvents;
import com.padle.core.application.elo.EloMatchHistory;
import com.padle.core.application.tournament.AmericanoFinalOrder;
import com.padle.core.padelcoreservice.service.KingOfCourtService;
import com.padle.core.padelcoreservice.service.americano.AmericanoService;
import com.padle.core.padelcoreservice.service.americano.TeamPlayoffService;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("preview")
@ConditionalOnProperty("app.preview.elo-history")
@RequiredArgsConstructor
class PreviewEloLiveEvents implements EloLiveEvents.Standings {
    private final EloMatchHistory storage;
    private final KingOfCourtService king;
    private final AmericanoService americano;
    private final TeamPlayoffService playoff;

    EloLiveEvents results() {
        return new EloLiveEvents(storage, this);
    }

    @Override
    public Map<Long, int[]> qualificationOrdinals(long eventId) {
        return playoff.computeQualMatchOrdinals(eventId);
    }

    @Override
    public List<Long> podium(EloMatchHistory.Match first) {        return switch (first.format()) {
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
