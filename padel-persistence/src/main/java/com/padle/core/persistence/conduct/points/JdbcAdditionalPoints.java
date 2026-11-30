package com.padle.core.persistence.conduct.points;

import com.padle.core.application.conduct.points.AdditionalPoints;
import com.padle.core.application.conduct.points.ScoreSheet;
import com.padle.core.application.tournament.TournamentType;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class JdbcAdditionalPoints implements AdditionalPoints {
    private final JdbcClient jdbc;

    @Override
    public TournamentState state(long tournamentId) {
        return jdbc.sql("""
                SELECT t.tipo, t.modalidad, t.estado, k.id AS king_id, k.is_finished
                FROM tournaments_db t
                LEFT JOIN LATERAL (
                    SELECT id, is_finished FROM tournament_king_of_court_db
                    WHERE tournament_id = t.id ORDER BY is_active DESC, id DESC LIMIT 1
                ) k ON t.tipo = 'KING_OF_COURT'
                WHERE t.id = :id
                """).param("id", tournamentId).query((rs, row) -> new TournamentState(
                TournamentType.valueOf(rs.getString("tipo")), rs.getString("modalidad"), rs.getString("estado"),
                rs.getObject("king_id", Long.class), rs.getBoolean("is_finished"))).single();
    }

    @Override
    public List<Player> players(Scope scope) {
        String roster = scope.king()
                ? "king_of_court_player_stats_db WHERE tournament_king_id = :id"
                : "americano_players_db WHERE tournament_id = :id";
        return jdbc.sql("""
                SELECT p.id, concat_ws(' ', p.nombre, p.apellido) AS name
                FROM player_padel_db p JOIN (SELECT player_id FROM %s) roster ON roster.player_id = p.id
                ORDER BY name, p.id
                """.formatted(roster)).param("id", scope.id())
                .query((rs, row) -> new Player(rs.getLong("id"), rs.getString("name"))).list();
    }

    @Override
    public List<Integer> rounds(Scope scope) {
        if (scope.king()) {
            return jdbc.sql("""
                    SELECT round_number FROM king_of_court_round_db
                    WHERE tournament_king_id = :id ORDER BY round_number
                    """).param("id", scope.id()).query(Integer.class).list();
        }
        return jdbc.sql("""
                WITH rounds AS (
                    SELECT round_number, status FROM americano_rounds_db WHERE tournament_id = :id
                ), latest AS (
                    SELECT round_number, status FROM rounds
                    WHERE status IN ('IN_PROGRESS', 'COMPLETED') ORDER BY round_number DESC LIMIT 1
                )
                SELECT round_number FROM rounds
                WHERE round_number <= COALESCE(
                    (SELECT round_number + CASE WHEN status = 'COMPLETED' THEN 1 ELSE 0 END FROM latest), 0)
                   OR (round_number = 1 AND NOT EXISTS (SELECT 1 FROM latest))
                ORDER BY round_number
                """).param("id", scope.id()).query(Integer.class).list();
    }

    @Override
    public ScoreSheet sheet(Scope scope) {
        String filter = scope.king() ? "king_id = :id" : "tournament_id = :id AND king_id IS NULL";
        var stored = jdbc.sql("""
                SELECT id, player_id, round_number, delta, note, cancelled
                FROM tournament_additional_points WHERE %s
                ORDER BY round_number, id
                """.formatted(filter)).param("id", scope.id()).query((rs, row) -> new Entry(
                rs.getObject("id", UUID.class), rs.getLong("player_id"), rs.getInt("round_number"),
                rs.getInt("delta"), rs.getString("note"), rs.getBoolean("cancelled"))).list();
        return ScoreSheet.from(scope, stored, legacyPlayers(scope));
    }

    private List<Long> legacyPlayers(Scope scope) {
        if (!scope.king()) {
            return jdbc.sql("""
                    SELECT p.player_id FROM americano_players_db p
                    JOIN tournaments_db t ON t.id = p.tournament_id
                    WHERE p.tournament_id = :id AND t.tipo = 'AMERICANO' AND t.modalidad = 'INDIVIDUAL'
                      AND p.total_score::bigint - p.points_scored = :penalty
                    """).param("id", scope.id()).param("penalty", ScoreSheet.LEGACY_PENALTY).query(Long.class).list();
        }
        return jdbc.sql("""
                WITH match_points AS (
                    SELECT points.player_id, SUM(points.score) AS score
                    FROM king_of_court_round_db r
                    JOIN king_of_court_court_db c ON c.round_id = r.id
                    JOIN king_of_court_match_result_db m ON m.court_id = c.id
                    CROSS JOIN LATERAL (VALUES
                        (m.winner1_id, m.winners_score), (m.winner2_id, m.winners_score),
                        (m.loser1_id, m.losers_score), (m.loser2_id, m.losers_score)
                    ) points(player_id, score)
                    WHERE r.tournament_king_id = :id
                    GROUP BY points.player_id
                )
                SELECT s.player_id FROM king_of_court_player_stats_db s
                LEFT JOIN match_points m ON m.player_id = s.player_id
                WHERE s.tournament_king_id = :id
                  AND s.total_points::bigint - s.bonus_points - COALESCE(m.score, 0) = :penalty
                """).param("id", scope.id()).param("penalty", ScoreSheet.LEGACY_PENALTY).query(Long.class).list();
    }

    @Override
    public void save(long tournamentId, Long kingId, Entry entry) {
        jdbc.sql("""
                INSERT INTO tournament_additional_points
                    (id, tournament_id, king_id, player_id, round_number, delta, note, cancelled)
                VALUES (:id, :tournament, :king, :player, :round, :delta, :note, :cancelled)
                ON CONFLICT (id) DO UPDATE SET player_id = EXCLUDED.player_id,
                    round_number = EXCLUDED.round_number, delta = EXCLUDED.delta,
                    note = EXCLUDED.note, cancelled = EXCLUDED.cancelled
                WHERE tournament_additional_points.tournament_id = EXCLUDED.tournament_id
                  AND tournament_additional_points.king_id IS NOT DISTINCT FROM EXCLUDED.king_id
                """).param("id", entry.id()).param("tournament", tournamentId).param("king", kingId)
                .param("player", entry.playerId()).param("round", entry.roundNumber()).param("delta", entry.delta())
                .param("note", entry.note()).param("cancelled", entry.cancelled()).update();
    }
}
