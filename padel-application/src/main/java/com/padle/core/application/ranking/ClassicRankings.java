package com.padle.core.application.ranking;

import java.util.List;
import java.util.Optional;

/** Хранение классического рейтинга игроков. */
public interface ClassicRankings {
    List<Standing> fullWithPositions();
    List<Standing> top(int limit);
    Optional<Standing> findByPlayerId(long playerId);
    Standing create(long playerId, RankingStatistics initial);
    void update(long rankingId, RankingStatistics statistics);
    long participatedTournaments(long playerId);

    record Standing(long id, String playerNombre, String playerApellido, String playerNombreCompleto,
                    String playerEmail, RankingStatistics statistics, Integer posicionAnterior,
                    Integer posicionActual) {
        public String getTendencia() {
            if (posicionActual == null || posicionAnterior == null) return "NUEVO";
            int movement = Integer.compare(posicionActual, posicionAnterior);
            return switch (movement) {
                case -1 -> "ASCENDENTE";
                case 1 -> "DESCENDENTE";
                default -> "ESTABLE";
            };
        }
    }
}
