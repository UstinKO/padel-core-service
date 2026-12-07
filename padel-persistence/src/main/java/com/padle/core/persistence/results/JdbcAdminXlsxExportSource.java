package com.padle.core.persistence.results;

import com.padle.core.application.results.AdminXlsxExportSource;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapperResultSetExtractor;
import org.springframework.jdbc.support.JdbcUtils;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class JdbcAdminXlsxExportSource implements AdminXlsxExportSource {

    private final JdbcTemplate jdbcTemplate;

    @Override
    public SheetRows read(Dataset dataset) {
        try {
            return jdbcTemplate.query(sql(dataset), JdbcAdminXlsxExportSource::readRows);
        } catch (DataAccessException failure) {
            throw new ReadFailure(failure.getMessage(), failure);
        }
    }

    private static SheetRows readRows(ResultSet resultSet) throws SQLException {
        var metadata = resultSet.getMetaData();
        int columnCount = metadata.getColumnCount();
        List<String> columns = new ArrayList<>(columnCount);
        for (int column = 1; column <= columnCount; column++) {
            columns.add(JdbcUtils.lookupColumnName(metadata, column));
        }
        var extractor = new RowMapperResultSetExtractor<>((row, rowNumber) -> readValues(row, columnCount));
        return new SheetRows(columns, extractor.extractData(resultSet));
    }

    private static List<CellValue> readValues(ResultSet resultSet, int columnCount) throws SQLException {
        List<CellValue> values = new ArrayList<>(columnCount);
        for (int column = 1; column <= columnCount; column++) {
            var value = Optional.ofNullable(JdbcUtils.getResultSetValue(resultSet, column));
            values.add(value.map(JdbcAdminXlsxExportSource::toCellValue).orElse(EmptyValue.INSTANCE));
        }
        return List.copyOf(values);
    }

    private static CellValue toCellValue(Object value) {
        if (value instanceof Timestamp || value instanceof LocalDateTime) {
            String timestamp = value.toString().replace('T', ' ');
            return new DateValue(timestamp.substring(0, Math.min(timestamp.length(), 19)));
        }
        if (value instanceof Date || value instanceof LocalDate) {
            return new DateValue(value.toString());
        }
        if (value instanceof Number number) {
            return new NumberValue(number.doubleValue());
        }
        if (value instanceof Boolean flag) {
            return new BooleanValue(flag);
        }
        return new TextValue(value.toString());
    }

    private static String sql(Dataset dataset) {
        String query = switch (dataset) {
            case CLUBS -> """
                    SELECT id, nombre, direccion, zona_ciudad, telefono_contacto, email_contacto,
                    mapa_url, website_url, descripcion, logo_url, is_active, created_at, updated_at
                    FROM club_db ORDER BY id
                    """;
            case ADMINISTRATORS -> """
                    SELECT id, email, first_name, last_name, phone, role, is_active,
                    last_login_at, created_at, updated_at
                    FROM owners_db ORDER BY id
                    """;
            case PLAYERS -> """
                    SELECT id, nombre, apellido, email, telefono, telegram_username,
                    email_confirmado, fecha_confirmacion_email, activo, oauth2_user, provider,
                    fecha_registro, fecha_actualizacion
                    FROM player_padel_db ORDER BY id
                    """;
            case TOURNAMENTS -> """
                    SELECT t.id, c.nombre AS club_nombre, t.nombre, t.fecha_inicio, t.hora_inicio,
                    t.duracion, t.genero_formato, t.categoria_nivel, t.tipo, t.modalidad,
                    t.cupo_max, t.precio, t.moneda, t.estado, t.deadline_cancelacion,
                    t.contacto_organizador, t.faq_url, t.is_active,
                    t.created_at, t.updated_at, t.owner_id
                    FROM tournaments_db t
                    LEFT JOIN club_db c ON t.club_id = c.id
                    ORDER BY t.id
                    """;
            case REGISTRATIONS -> """
                    SELECT r.id, t.nombre AS torneo,
                    CONCAT(p.nombre, ' ', p.apellido) AS jugador, p.email AS email_jugador,
                    r.status, r.position, r.waitlist_position,
                    CONCAT(COALESCE(par.nombre,''), ' ', COALESCE(par.apellido,'')) AS pareja,
                    r.is_double_registration, r.registration_date, r.cancellation_date,
                    r.cancellation_reason, r.attended, r.is_active
                    FROM tournament_registrations_db r
                    JOIN tournaments_db t ON r.tournament_id = t.id
                    JOIN player_padel_db p ON r.player_id = p.id
                    LEFT JOIN player_padel_db par ON r.partner_id = par.id
                    ORDER BY r.id
                    """;
            case PAYMENTS -> """
                    SELECT pay.id, t.nombre AS torneo,
                    CONCAT(p.nombre, ' ', p.apellido) AS jugador,
                    pay.amount, pay.currency, pay.status, pay.payment_method,
                    pay.payment_date, pay.transaction_id, pay.payment_provider, pay.notes,
                    pay.is_active, pay.created_at
                    FROM payments_db pay
                    JOIN tournament_registrations_db r ON pay.registration_id = r.id
                    JOIN tournaments_db t ON r.tournament_id = t.id
                    JOIN player_padel_db p ON r.player_id = p.id
                    ORDER BY pay.id
                    """;
            case RANKING -> """
                    SELECT r.id, CONCAT(p.nombre, ' ', p.apellido) AS jugador, p.email,
                    r.puntos, r.torneos_jugados, r.torneos_ganados,
                    r.partidos_ganados, r.partidos_perdidos, r.sets_ganados, r.sets_perdidos,
                    r.nivel_actual, r.posicion_actual, r.posicion_anterior, r.mejor_posicion,
                    r.rachas_actual, r.rachas_maxima, r.last_calculated_at
                    FROM ranking_db r
                    JOIN player_padel_db p ON r.player_id = p.id
                    ORDER BY r.posicion_actual
                    """;
            case PASSWORD_RESET_TOKENS -> """
                    SELECT t.id, CONCAT(p.nombre, ' ', p.apellido) AS jugador, p.email,
                    t.token, t.expiry_date, t.used, t.created_at
                    FROM password_reset_tokens_db t
                    JOIN player_padel_db p ON t.player_id = p.id
                    ORDER BY t.id
                    """;
            case KING_OF_COURT_TOURNAMENTS -> """
                    SELECT k.id, t.nombre AS torneo, c.nombre AS club,
                    k.max_courts, k.calibration_rounds, k.current_round,
                    k.is_active, k.is_finished, k.started_at, k.finished_at,
                    k.youtube_link, k.created_at
                    FROM tournament_king_of_court_db k
                    JOIN tournaments_db t ON k.tournament_id = t.id
                    LEFT JOIN club_db c ON t.club_id = c.id
                    ORDER BY k.id
                    """;
            case KING_OF_COURT_ROUNDS -> """
                    SELECT r.id, t.nombre AS torneo, r.round_number, r.is_completed,
                    r.created_at, r.completed_at
                    FROM king_of_court_round_db r
                    JOIN tournament_king_of_court_db k ON r.tournament_king_id = k.id
                    JOIN tournaments_db t ON k.tournament_id = t.id
                    ORDER BY r.id
                    """;
            case KING_OF_COURT_COURTS -> """
                    SELECT c.id, t.nombre AS torneo, r.round_number, c.court_number
                    FROM king_of_court_court_db c
                    JOIN king_of_court_round_db r ON c.round_id = r.id
                    JOIN tournament_king_of_court_db k ON r.tournament_king_id = k.id
                    JOIN tournaments_db t ON k.tournament_id = t.id
                    ORDER BY c.id
                    """;
            case KING_OF_COURT_COURT_PLAYERS -> """
                    SELECT cp.court_id, t.nombre AS torneo, r.round_number, c.court_number,
                    CONCAT(p.nombre, ' ', p.apellido) AS jugador
                    FROM court_players_db cp
                    JOIN king_of_court_court_db c ON cp.court_id = c.id
                    JOIN king_of_court_round_db r ON c.round_id = r.id
                    JOIN tournament_king_of_court_db k ON r.tournament_king_id = k.id
                    JOIN tournaments_db t ON k.tournament_id = t.id
                    JOIN player_padel_db p ON cp.player_id = p.id
                    ORDER BY cp.court_id, cp.player_id
                    """;
            case KING_OF_COURT_COURT_TEAMS -> """
                    SELECT ct.id, ct.court_id, ct.team_number,
                    CONCAT(p1.nombre, ' ', p1.apellido) AS jugador1,
                    CONCAT(COALESCE(p2.nombre,''), ' ', COALESCE(p2.apellido,'')) AS jugador2
                    FROM court_teams_db ct
                    LEFT JOIN player_padel_db p1 ON ct.player1_id = p1.id
                    LEFT JOIN player_padel_db p2 ON ct.player2_id = p2.id
                    ORDER BY ct.id
                    """;
            case KING_OF_COURT_RESULTS -> """
                    SELECT mr.id, mr.court_id,
                    CONCAT(w1.nombre, ' ', w1.apellido) AS ganador1,
                    CONCAT(COALESCE(w2.nombre,''), ' ', COALESCE(w2.apellido,'')) AS ganador2,
                    CONCAT(l1.nombre, ' ', l1.apellido) AS perdedor1,
                    CONCAT(COALESCE(l2.nombre,''), ' ', COALESCE(l2.apellido,'')) AS perdedor2,
                    mr.winners_score, mr.losers_score, mr.created_at
                    FROM king_of_court_match_result_db mr
                    JOIN player_padel_db w1 ON mr.winner1_id = w1.id
                    LEFT JOIN player_padel_db w2 ON mr.winner2_id = w2.id
                    JOIN player_padel_db l1 ON mr.loser1_id = l1.id
                    LEFT JOIN player_padel_db l2 ON mr.loser2_id = l2.id
                    ORDER BY mr.id
                    """;
            case KING_OF_COURT_STATS -> """
                    SELECT s.id, t.nombre AS torneo, CONCAT(p.nombre, ' ', p.apellido) AS jugador,
                    s.total_points, s.bonus_points, s.games_played, s.wins, s.losses
                    FROM king_of_court_player_stats_db s
                    JOIN tournament_king_of_court_db k ON s.tournament_king_id = k.id
                    JOIN tournaments_db t ON k.tournament_id = t.id
                    JOIN player_padel_db p ON s.player_id = p.id
                    ORDER BY s.total_points DESC
                    """;
            case AMERICANO_ROUNDS -> """
                    SELECT r.id, t.nombre AS torneo, r.round_number, r.status,
                    r.points_per_match, r.is_doubles, r.courts, r.note,
                    r.started_at, r.completed_at
                    FROM americano_rounds_db r
                    JOIN tournaments_db t ON r.tournament_id = t.id
                    ORDER BY r.id
                    """;
            case AMERICANO_PLAYERS -> """
                    SELECT ap.id, t.nombre AS torneo,
                    CONCAT(p.nombre, ' ', p.apellido) AS jugador,
                    ap.initial_position, ap.current_position, ap.status,
                    ap.total_score, ap.matches_played, ap.matches_won, ap.matches_lost, ap.matches_drawn,
                    ap.points_scored, ap.points_conceded, ap.bye_count, ap.last_bye_round,
                    ap.unique_partners, ap.unique_opponents,
                    ap.dropped_out_at, ap.dropped_out_reason
                    FROM americano_players_db ap
                    JOIN tournaments_db t ON ap.tournament_id = t.id
                    JOIN player_padel_db p ON ap.player_id = p.id
                    ORDER BY ap.total_score DESC
                    """;
            case AMERICANO_MATCHES -> """
                    SELECT m.id, t.nombre AS torneo, r.round_number, m.match_number,
                    CONCAT(t1p1.nombre, ' ', t1p1.apellido) AS team1_j1,
                    CONCAT(COALESCE(t1p2.nombre,''), ' ', COALESCE(t1p2.apellido,'')) AS team1_j2,
                    CONCAT(t2p1.nombre, ' ', t2p1.apellido) AS team2_j1,
                    CONCAT(COALESCE(t2p2.nombre,''), ' ', COALESCE(t2p2.apellido,'')) AS team2_j2,
                    m.team1_score, m.team2_score, m.is_doubles, m.status,
                    m.court_number, m.started_at, m.completed_at, m.note
                    FROM americano_matches_db m
                    JOIN americano_rounds_db r ON m.round_id = r.id
                    JOIN tournaments_db t ON m.tournament_id = t.id
                    LEFT JOIN player_padel_db t1p1 ON m.team1_player1_id = t1p1.id
                    LEFT JOIN player_padel_db t1p2 ON m.team1_player2_id = t1p2.id
                    LEFT JOIN player_padel_db t2p1 ON m.team2_player1_id = t2p1.id
                    LEFT JOIN player_padel_db t2p2 ON m.team2_player2_id = t2p2.id
                    ORDER BY m.id
                    """;
            case AMERICANO_TEAMS -> """
                    SELECT at.id, t.nombre AS torneo, at.team_number,
                    CONCAT(p1.nombre, ' ', p1.apellido) AS jugador1,
                    CASE WHEN at.player2_id IS NOT NULL
                      THEN CONCAT(p2.nombre, ' ', p2.apellido)
                      ELSE at.player2_name END AS jugador2,
                    at.player2_phone, at.current_position, at.status,
                    at.total_score, at.matches_played, at.matches_won, at.matches_lost, at.matches_drawn,
                    at.points_scored, at.points_conceded
                    FROM americano_teams_db at
                    JOIN tournaments_db t ON at.tournament_id = t.id
                    JOIN player_padel_db p1 ON at.player1_id = p1.id
                    LEFT JOIN player_padel_db p2 ON at.player2_id = p2.id
                    ORDER BY at.team_number
                    """;
        };
        // Текст запроса входит в сообщение JDBC, которое попадает на лист ошибки.
        return query.strip().replace('\n', ' ');
    }
}
