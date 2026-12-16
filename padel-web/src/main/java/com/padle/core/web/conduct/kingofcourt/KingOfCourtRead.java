package com.padle.core.web.conduct.kingofcourt;

import java.util.List;

public interface KingOfCourtRead {
    KingOfCourtStateDTO getTournamentState(Long kingId);

    List<PlayerStatsDTO> getRanking(Long kingId);

    List<MatchHistoryDTO> getPlayerHistory(Long kingId, Long playerId);

    DebugInfo debugCheckPlayers(Long kingId);

    record DebugInfo(
            KingOfCourtStateDTO state,
            List<PlayerStatsDTO> playerStats,
            List<List<Number>> rawPlayerStats,
            String message
    ) {}
}
