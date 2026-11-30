package com.padle.core.persistence.ranking;

import com.padle.core.application.ranking.ClassicRankings;
import com.padle.core.application.ranking.RankingStatistics;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.persistence.tournament.TournamentRegistrationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class JpaClassicRankings implements ClassicRankings {
    private final RankingRepository rankings;
    private final PlayerRepository players;
    private final TournamentRegistrationRepository registrations;
    private final RankingStorageMapper mapper;

    @Override
    public List<Standing> fullWithPositions() {
        List<Ranking> rows = rankings.findAllOrderByPuntosDesc();
        for (int i = 0; i < rows.size(); i++) {
            Ranking row = rows.get(i);
            int position = i + 1;
            row.setPosicionAnterior(row.getPosicionActual() == null ? position : row.getPosicionActual());
            row.setPosicionActual(position);
        }
        rankings.saveAll(rows);
        return rows.stream().map(mapper::standing).toList();
    }

    @Override
    public List<Standing> top(int limit) {
        return rankings.findTopRanking(limit).stream().map(mapper::standing).toList();
    }

    @Override
    public Optional<Standing> findByPlayerId(long playerId) {
        return rankings.findByPlayerId(playerId).map(mapper::standing);
    }

    @Override
    public Standing create(long playerId, RankingStatistics initial) {
        var player = players.findById(playerId)
                .orElseThrow(() -> new RuntimeException("Player not found with id: " + playerId));
        var ranking = Ranking.builder().player(player).rachasActual(0).rachasMaxima(0).build();
        mapper.apply(initial, ranking);
        return mapper.standing(rankings.save(ranking));
    }

    @Override
    public void update(long rankingId, RankingStatistics statistics) {
        var ranking = rankings.getReferenceById(rankingId);
        mapper.apply(statistics, ranking);
        rankings.save(ranking);
    }

    @Override
    public long participatedTournaments(long playerId) {
        return registrations.countByPlayerIdAndStatus(playerId, RegistrationStatus.PARTICIPATED);
    }
}
