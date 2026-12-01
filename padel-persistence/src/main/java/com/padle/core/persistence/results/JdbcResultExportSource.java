package com.padle.core.persistence.results;

import com.padle.core.application.results.ResultExportSource;
import com.padle.core.persistence.conduct.americano.AmericanoRoundRepository;
import java.sql.Array;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class JdbcResultExportSource implements ResultExportSource {

    private final JdbcClient jdbc;
    private final AmericanoRoundRepository rounds;

    @Override
    public Optional<Inputs> find(long tournamentId, boolean contacts) {
        return jdbc.sql("""
                SELECT t.id,t.nombre,t.fecha_inicio,t.hora_inicio,t.time_zone,t.estado,t.is_active,
                       t.categoria_nivel,t.tipo,t.modalidad,t.americano_final_order,
                       o.organization_name,c.nombre AS club
                FROM tournaments_db t LEFT JOIN owners_db o ON o.id=t.owner_id
                LEFT JOIN club_db c ON c.id=t.club_id WHERE t.id=:id
                """)
                .param("id", tournamentId)
                .query((rs, row) -> new Event(rs.getLong("id"), rs.getString("nombre"),
                        rs.getObject("fecha_inicio", LocalDate.class), rs.getObject("hora_inicio", LocalTime.class),
                        rs.getString("time_zone"), rs.getString("organization_name"), rs.getString("club"),
                        rs.getString("categoria_nivel"), rs.getString("tipo"), rs.getString("modalidad"),
                        rs.getString("estado"), rs.getBoolean("is_active"), rs.getString("americano_final_order")))
                .optional().map(event -> readInputs(event, contacts));
    }

    private Inputs readInputs(Event event, boolean contacts) {
        var king = jdbc.sql("""
                SELECT id, is_finished FROM tournament_king_of_court_db
                WHERE tournament_id = :id ORDER BY is_active DESC, id DESC LIMIT 1
                """)
                .param("id", event.id())
                .query((rs, row) -> new KingRun(rs.getLong("id"), rs.getBoolean("is_finished"))).optional();
        var teams = jdbc.sql("""
                SELECT id, team_number, player1_id, player2_id, player2_name,
                       CASE WHEN :contacts THEN player2_phone END AS guest_phone
                FROM americano_teams_db WHERE tournament_id = :id ORDER BY id
                """)
                .param("contacts", contacts).param("id", event.id())
                .query((rs, row) -> new Team(rs.getLong("id"), rs.getObject("team_number", Integer.class),
                        rs.getObject("player1_id", Long.class), rs.getObject("player2_id", Long.class),
                        rs.getString("player2_name"), rs.getString("guest_phone"))).list();
        var matches = matches(event, king.orElse(null));
        var ranked = king.map(run -> jdbc.sql("SELECT player_id FROM king_of_court_player_stats_db WHERE tournament_king_id = :id")
                .param("id", run.id()).query(Long.class).list()).orElse(List.of());
        var registered = jdbc.sql("""
                SELECT player_id FROM tournament_registrations_db WHERE tournament_id = :id
                UNION SELECT player_id FROM americano_players_db WHERE tournament_id = :id
                """)
                .param("id", event.id()).query(Long.class).list();
        var played = matches.stream().flatMap(match -> Stream.concat(match.first().stream(), match.second().stream()));
        var paired = teams.stream().flatMap(team -> Stream.of(team.first(), team.second())).filter(Objects::nonNull);
        var ids = Stream.of(registered.stream(), played, paired, ranked.stream()).flatMap(s -> s).distinct().toList();
        return new Inputs(event, king.orElse(null), teams, matches, profiles(event.id(), contacts, ids),
                !teams.isEmpty() && rounds.existsByTournamentIdAndPhaseIsNull(event.id()));
    }

    private List<Profile> profiles(long tournamentId, boolean contacts, List<Long> ids) {
        if (ids.isEmpty()) return List.of();
        return jdbc.sql("""
                SELECT p.id, p.nombre, p.apellido, CASE WHEN :contacts THEN p.telefono END AS phone,
                       coalesce(r.status, 'NO_REGISTRATION') AS status, r.is_active AS registration_active
                FROM player_padel_db p LEFT JOIN LATERAL
                    (SELECT status, is_active FROM tournament_registrations_db
                     WHERE player_id = p.id AND tournament_id = :id ORDER BY is_active DESC, id DESC LIMIT 1) r ON true
                WHERE p.id IN (:ids) ORDER BY p.id
                """)
                .param("contacts", contacts).param("id", tournamentId).param("ids", ids)
                .query((rs, row) -> new Profile(rs.getLong("id"), rs.getString("nombre"), rs.getString("apellido"),
                        rs.getString("phone"), rs.getString("status"), rs.getObject("registration_active", Boolean.class)))
                .list();
    }

    private List<Match> matches(Event event, KingRun king) {
        if ("KING_OF_COURT".equals(event.format())) {
            return king == null ? List.of() : jdbc.sql(KING).param(king.id()).query(MATCH).list();
        }
        var matches = jdbc.sql(AMERICANO).param(event.id()).query(MATCH).list();
        return matches.isEmpty() ? jdbc.sql(LEGACY).param(event.id()).query(MATCH).list() : matches;
    }

    private static List<Long> ids(Array array) throws SQLException {
        if (array == null) return List.of();
        return Arrays.stream((Object[]) array.getArray()).filter(Objects::nonNull)
                .map(number -> ((Number) number).longValue()).toList();
    }

    private static final RowMapper<Match> MATCH = (rs, row) -> new Match(
            rs.getString("source"), rs.getLong("id"), rs.getObject("result_id", Long.class),
            rs.getObject("round_number", Integer.class), rs.getString("stage"), rs.getString("court"),
            rs.getObject("team1", Long.class), ids(rs.getArray("first_players")), rs.getString("first_fallback"),
            rs.getObject("team2", Long.class), ids(rs.getArray("second_players")), rs.getString("second_fallback"),
            rs.getObject("score1", Integer.class), rs.getObject("score2", Integer.class), rs.getString("unit"),
            rs.getString("sets"), ids(rs.getArray("winner")), rs.getString("status"), rs.getString("technical"));

    private static final String AMERICANO = """
            SELECT 'AMERICANO' AS source,m.id,NULL::bigint AS result_id,r.round_number,
              coalesce(m.playoff_stage,CASE WHEN m.placement_start IS NOT NULL THEN 'PLACEMENT_'||m.placement_start END,r.phase,'ROUND_ROBIN') AS stage,
              m.court_number::text AS court,m.team1_id AS team1,m.team2_id AS team2,
              ARRAY[coalesce(m.team1_player1_id,t1.player1_id),coalesce(m.team1_player2_id,t1.player2_id)] AS first_players,
              ARRAY[coalesce(m.team2_player1_id,t2.player1_id),coalesce(m.team2_player2_id,t2.player2_id)] AS second_players,
              CASE WHEN t1.player2_id IS NULL THEN t1.player2_name END AS first_fallback,
              CASE WHEN t2.player2_id IS NULL THEN t2.player2_name END AS second_fallback,
              coalesce(m.team1_games,m.team1_score) AS score1,coalesce(m.team2_games,m.team2_score) AS score2,
              CASE WHEN m.team1_games IS NOT NULL OR r.scoring_mode='SETS' THEN 'GAMES' ELSE 'POINTS' END AS unit,
              NULL::text AS sets,m.status,
              CASE WHEN m.status='COMPLETED' AND coalesce(m.team1_games,m.team1_score)>coalesce(m.team2_games,m.team2_score)
                THEN ARRAY[coalesce(m.team1_player1_id,t1.player1_id),coalesce(m.team1_player2_id,t1.player2_id)]
                WHEN m.status='COMPLETED' AND coalesce(m.team2_games,m.team2_score)>coalesce(m.team1_games,m.team1_score)
                THEN ARRAY[coalesce(m.team2_player1_id,t2.player1_id),coalesce(m.team2_player2_id,t2.player2_id)] END AS winner,
              CASE WHEN upper(btrim(m.note)) IN ('BYE','WALKOVER','NO_SHOW','NO SHOW','FORFEIT','TECHNICAL') THEN upper(btrim(m.note)) END AS technical
            FROM americano_matches_db m JOIN americano_rounds_db r ON r.id=m.round_id
            LEFT JOIN americano_teams_db t1 ON t1.id=m.team1_id LEFT JOIN americano_teams_db t2 ON t2.id=m.team2_id
            WHERE m.tournament_id=? ORDER BY r.round_number,m.match_number,m.id
            """;

    private static final String KING = """
            SELECT 'KING_OF_COURT' AS source,c.id,m.id AS result_id,r.round_number,'ROUND' AS stage,c.court_number::text AS court,
              NULL::bigint AS team1,NULL::bigint AS team2,
              CASE WHEN m.id IS NOT NULL THEN ARRAY[m.winner1_id,m.winner2_id] ELSE ARRAY[t1.player1_id,t1.player2_id] END AS first_players,
              CASE WHEN m.id IS NOT NULL THEN ARRAY[m.loser1_id,m.loser2_id] ELSE ARRAY[t2.player1_id,t2.player2_id] END AS second_players,
              NULL::text AS first_fallback,NULL::text AS second_fallback,m.winners_score AS score1,m.losers_score AS score2,
              'POINTS' AS unit,NULL::text AS sets,ARRAY[m.winner1_id,m.winner2_id] AS winner,
              CASE WHEN m.id IS NOT NULL THEN 'COMPLETED' ELSE 'IN_PROGRESS' END AS status,NULL::text AS technical
            FROM king_of_court_court_db c JOIN king_of_court_round_db r ON r.id=c.round_id
            LEFT JOIN king_of_court_match_result_db m ON m.court_id=c.id
            LEFT JOIN court_teams_db t1 ON t1.court_id=c.id AND t1.team_number=1
            LEFT JOIN court_teams_db t2 ON t2.court_id=c.id AND t2.team_number=2
            WHERE r.tournament_king_id=? ORDER BY r.round_number,c.court_number,c.id
            """;

    private static final String LEGACY = """
            SELECT 'BRACKET' AS source,id,NULL::bigint AS result_id,ronda AS round_number,'ROUND' AS stage,cancha AS court,
              NULL::bigint AS team1,NULL::bigint AS team2,ARRAY[player1_id,player3_id] AS first_players,
              ARRAY[player2_id,player4_id] AS second_players,equipo1_nombre AS first_fallback,equipo2_nombre AS second_fallback,
              puntos_equipo1 AS score1,puntos_equipo2 AS score2,
              CASE WHEN puntos_equipo1 IS NOT NULL OR puntos_equipo2 IS NOT NULL THEN 'POINTS' ELSE 'SETS' END AS unit,
              concat_ws(', ',CASE WHEN set1_equipo1 IS NOT NULL AND set1_equipo2 IS NOT NULL THEN set1_equipo1||':'||set1_equipo2 END,
                CASE WHEN set2_equipo1 IS NOT NULL AND set2_equipo2 IS NOT NULL THEN set2_equipo1||':'||set2_equipo2 END,
                CASE WHEN set3_equipo1 IS NOT NULL AND set3_equipo2 IS NOT NULL THEN set3_equipo1||':'||set3_equipo2 END,
                CASE WHEN super_set_equipo1 IS NOT NULL AND super_set_equipo2 IS NOT NULL THEN 'super '||super_set_equipo1||':'||super_set_equipo2 END) AS sets,
              CASE WHEN estado IN ('FINALIZADO','WALKOVER') THEN ARRAY[ganador_id] END AS winner,estado AS status,
              CASE WHEN estado='WALKOVER' THEN 'WALKOVER' END AS technical
            FROM matches_db WHERE tournament_id=? AND is_active=true ORDER BY ronda,partido_numero,id
            """;
}
