package com.padle.core.padelcoreservice.controller.api;

import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.RawStats;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.service.KingOfCourtService;
import com.padle.core.padelcoreservice.service.conduct.TournamentConductHistory;
import com.padle.core.web.conduct.kingofcourt.KingOfCourtRead;
import com.padle.core.web.conduct.kingofcourt.KingOfCourtStateDTO;
import com.padle.core.web.conduct.kingofcourt.MatchHistoryDTO;
import com.padle.core.web.conduct.kingofcourt.PlayerStatsDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Component
@RequiredArgsConstructor
@Slf4j
class KingOfCourtReadWebAdapter implements KingOfCourtRead {
    private final KingOfCourtService kingOfCourt;
    private final TournamentConductHistory conductHistory;

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public KingOfCourtStateDTO getTournamentState(Long kingId) {
        KingOfCourtStateDTO state = kingOfCourt.getCurrentState(kingId);
        state.setConductVersion(conductHistory.revision(state.getTournamentId()));
        return state;
    }

    @Override
    public List<PlayerStatsDTO> getRanking(Long kingId) {
        return kingOfCourt.getRanking(kingId);
    }

    @Override
    public List<MatchHistoryDTO> getPlayerHistory(Long kingId, Long playerId) {
        return kingOfCourt.getPlayerMatchHistory(kingId, playerId);
    }

    @Override
    public DebugInfo debugCheckPlayers(Long kingId) {
        try {
            KingOfCourtStateDTO state = kingOfCourt.getCurrentState(kingId);
            List<PlayerStatsDTO> stats = kingOfCourt.getPlayerStats(kingId);

            List<List<Number>> rawStats = kingOfCourt.getRawPlayerStats(kingId).stream()
                    .map(this::rawStatsRow)
                    .toList();

            DebugInfo info = new DebugInfo(
                    state,
                    stats,
                    rawStats,
                    String.format("Players in ranking: %d, Players in stats: %d, Raw stats: %d",
                            state.getRanking() != null ? state.getRanking().size() : 0,
                            stats != null ? stats.size() : 0,
                            rawStats != null ? rawStats.size() : 0)
            );

            return info;
        } catch (InvalidStateException | ResourceNotFoundException | DataAccessException | TransactionException e) {
            log.error("Debug error", e);
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    private List<Number> rawStatsRow(RawStats stats) {
        return List.of(stats.id(), stats.kingId(), stats.playerId(), stats.totalPoints(), stats.bonusPoints(),
                stats.gamesPlayed(), stats.wins(), stats.losses());
    }
}
