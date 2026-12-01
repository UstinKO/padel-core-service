package com.padle.core.application.ranking;

import com.padle.core.application.ranking.ClassicRankings.Standing;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Transactional(readOnly = true)
public class RankingService {
    private final ClassicRankings rankings;

    public RankingService(ClassicRankings rankings) {
        this.rankings = rankings;
    }

    public List<Standing> getRankingCompleto() {
        return rankings.fullWithPositions();
    }

    public List<Standing> getTopRanking(int limit) {
        return rankings.top(limit);
    }

    @Transactional
    public Standing inicializarRanking(long playerId) {
        return rankings.findByPlayerId(playerId).orElseGet(() -> rankings.create(playerId, RankingStatistics.initial()));
    }

    @Transactional
    public void actualizarRankingJugador(long playerId) {
        rankings.findByPlayerId(playerId).ifPresentOrElse(row -> {
            var statistics = row.statistics().recalculate((int) rankings.participatedTournaments(playerId));
            rankings.update(row.id(), statistics);
        }, () -> rankings.create(playerId, RankingStatistics.initial()));
    }

    @Transactional
    public void registrarVictoria(long playerId, ClassicMatchScore score) {
        recordResult(playerId, score, true);
    }

    @Transactional
    public void registrarDerrota(long playerId, ClassicMatchScore score) {
        recordResult(playerId, score, false);
    }

    private void recordResult(long playerId, ClassicMatchScore score, boolean victory) {
        Standing row = inicializarRanking(playerId);
        rankings.update(row.id(), row.statistics().afterMatch(score, victory));
    }
}
