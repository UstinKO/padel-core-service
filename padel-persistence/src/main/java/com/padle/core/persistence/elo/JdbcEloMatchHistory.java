package com.padle.core.persistence.elo;

import com.padle.core.application.elo.EloMatchHistory;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Repository
@RequiredArgsConstructor
public class JdbcEloMatchHistory implements EloMatchHistory {
    private static final String SCORED_MATCHES = """
            SELECT t.id AS event_id, t.nombre AS event_title, t.fecha_inicio, t.categoria_nivel, 'king' AS format,
                   k.id AS game_tournament, k.is_finished AS finished, NULL AS final_order,
                   m.id AS match_id, r.round_number AS batch, false AS final_match,
                   m.winners_score AS left_score, m.losers_score AS right_score,
                   m.winner1_id AS a, m.winner2_id AS b, m.loser1_id AS c, m.loser2_id AS d,
                   NULL::bigint AS qualification_id, false AS round_robin
              FROM king_of_court_match_result_db m
              JOIN king_of_court_court_db c ON c.id=m.court_id
              JOIN king_of_court_round_db r ON r.id=c.round_id
              JOIN tournament_king_of_court_db k ON k.id=r.tournament_king_id
              JOIN tournaments_db t ON t.id=k.tournament_id
             WHERE (t.fecha_inicio > :cutoff OR t.id IN (:managedIds))
               AND t.is_active AND t.estado <> 'CANCELADO' AND r.is_completed
             UNION ALL
            SELECT t.id, t.nombre, t.fecha_inicio, t.categoria_nivel,
                   CASE WHEN t.modalidad='DOBLES' THEN 'pair' ELSE 'americano' END,
                   t.id, t.estado='FINALIZADO', t.americano_final_order, m.id,
                   CASE WHEN t.modalidad='DOBLES' AND (r.phase IS NULL OR m.round_robin_request_id IS NOT NULL)
                       THEN r.round_number
                       WHEN t.tipo='AMERICANO_TEAMS' THEN
                       CASE m.playoff_stage WHEN 'ROUND_OF_16' THEN 3 WHEN 'QUARTER_FINAL' THEN 4
                           WHEN 'SEMI_FINAL' THEN 5 WHEN 'FINAL' THEN 6
                           ELSE LEAST(r.round_number, 2) END
                       ELSE r.round_number END,
                   COALESCE((t.tipo='AMERICANO_TEAMS' AND m.playoff_stage='FINAL')
                       OR (m.round_robin_request_id IS NOT NULL AND m.placement_start=1),false),
                   CASE WHEN t.tipo='AMERICANO_TEAMS' AND r.phase IS NOT NULL AND m.round_robin_request_id IS NULL
                       THEN m.team1_games ELSE m.team1_score END,
                   CASE WHEN t.tipo='AMERICANO_TEAMS' AND r.phase IS NOT NULL AND m.round_robin_request_id IS NULL
                       THEN m.team2_games ELSE m.team2_score END,
                   m.team1_player1_id,m.team1_player2_id,m.team2_player1_id,m.team2_player2_id,
                   CASE WHEN t.tipo='AMERICANO_TEAMS' AND r.phase='QUALIFICATION' AND m.playoff_stage IS NULL
                       THEN m.id END,
                   COALESCE(t.modalidad='DOBLES' AND (r.phase IS NULL OR m.round_robin_request_id IS NOT NULL),false)
              FROM americano_matches_db m
              JOIN americano_rounds_db r ON r.id=m.round_id
              JOIN tournaments_db t ON t.id=m.tournament_id
             WHERE (t.fecha_inicio > :cutoff OR t.id IN (:managedIds))
               AND t.is_active AND t.estado <> 'CANCELADO' AND m.status='COMPLETED'
               AND ((t.tipo='AMERICANO' AND t.modalidad='INDIVIDUAL' AND r.status='COMPLETED')
                    OR (t.tipo='AMERICANO_TEAMS' AND t.modalidad='DOBLES' AND r.phase IS NOT NULL
                        AND m.round_robin_request_id IS NULL AND m.team1_games IS NOT NULL AND m.team2_games IS NOT NULL)
                    OR (t.tipo IN ('AMERICANO','AMERICANO_TEAMS') AND t.modalidad='DOBLES'
                        AND (r.phase IS NULL OR (m.round_robin_request_id IS NOT NULL AND m.placement_start IS NOT NULL))
                        AND m.team1_score IS NOT NULL AND m.team2_score IS NOT NULL))
             ORDER BY fecha_inicio,event_id,batch,match_id
            """;

    private final JdbcClient jdbc;

    @Override
    public List<Match> scoredMatches(LocalDate cutoff, Set<Long> managedIds) {
        return jdbc.sql(SCORED_MATCHES).param("cutoff", cutoff)
                .param("managedIds", managedIds.isEmpty() ? Set.of(-1L) : managedIds)
                .query((row, index) -> match(row)).list().stream().flatMap(Optional::stream).toList();
    }

    @Override
    public Map<Long, String> playerNames(Set<Long> playerIds) {
        if (playerIds.isEmpty()) {
            return Map.of();
        }
        return jdbc.sql("""
                SELECT id,concat_ws(' ',nombre,apellido) AS display_name FROM player_padel_db WHERE id IN (:ids)
                """).param("ids", playerIds).query((row, index) -> Map.entry(row.getLong(1), row.getString(2)))
                .list().stream().collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    @Override
    public Set<Long> testTournamentIds() {
        return Set.copyOf(jdbc.sql("SELECT id FROM tournaments_db WHERE is_test_tournament = true")
                .query(Long.class).list());
    }

    @Override
    public Set<Long> mixedPairTournamentIds() {
        return Set.copyOf(jdbc.sql("""
                SELECT id FROM tournaments_db WHERE genero_formato = 'MIXTO' AND modalidad = 'DOBLES'
                """).query(Long.class).list());
    }

    @Override
    public List<String> importedEvents() {
        return jdbc.sql("SELECT event_json FROM elo_imported_events ORDER BY event_key").query(String.class).list();
    }

    @Override
    public void lockImports() {
        jdbc.sql("LOCK TABLE elo_imported_events IN SHARE ROW EXCLUSIVE MODE").update();
    }

    @Override
    public void saveImportedEvent(String key, String json, String actor) {
        jdbc.sql("INSERT INTO elo_imported_events(event_key,event_json,imported_by) VALUES (:key,:json,:actor)")
                .param("key", key).param("json", json).param("actor", actor).update();
    }

    private static Optional<Match> match(ResultSet row) throws SQLException {
        var ids = Stream.of(row.getObject("a", Long.class), row.getObject("b", Long.class),
                        row.getObject("c", Long.class), row.getObject("d", Long.class))
                .filter(Objects::nonNull).distinct().toList();
        var left = row.getObject("left_score", Integer.class);
        var right = row.getObject("right_score", Integer.class);
        if (ids.size() != 4 || left == null || right == null) {
            return Optional.empty();
        }
        return Optional.of(new Match(row.getLong("event_id"), row.getString("event_title"),
                row.getObject("fecha_inicio", LocalDate.class), row.getString("categoria_nivel"),
                row.getString("format"), row.getLong("game_tournament"), row.getBoolean("finished"),
                row.getString("final_order"), row.getObject("qualification_id", Long.class), row.getBoolean("round_robin"),
                row.getLong("match_id"), row.getInt("batch"), ids, left, right, row.getBoolean("final_match")));
    }
}
