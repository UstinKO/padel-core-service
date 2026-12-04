package com.padle.core.persistence.testtournament;

import com.padle.core.application.testtournament.TestTournamentRosterReader;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class JdbcTestTournamentRosterReader implements TestTournamentRosterReader {
    private final JdbcClient jdbc;

    @Override
    public List<Player> activePlayers(long tournamentId) {
        return read("""
                SELECT p.id, p.nombre, p.apellido, p.email, p.telefono, tr.position, tr.status,
                       tr.waitlist_position, tr.registration_date, tr.is_double_registration
                FROM tournament_registrations_db tr
                JOIN player_padel_db p ON tr.player_id = p.id
                WHERE tr.tournament_id = :tournamentId AND tr.is_active = true
                ORDER BY CASE WHEN tr.status = 'WAITLIST' THEN 1 ELSE 0 END, tr.position, tr.waitlist_position
                """, tournamentId, (row, index) -> {
            String name = row.getString("nombre") + Optional.ofNullable(row.getString("apellido"))
                    .map(lastName -> " " + lastName).orElse("");
            return new Player(row.getLong("id"), name, row.getString("email"), row.getString("telefono"),
                    row.getObject("position", Integer.class), row.getString("status"),
                    row.getObject("waitlist_position", Integer.class), row.getTimestamp("registration_date").toInstant(),
                    row.getBoolean("is_double_registration"));
        });
    }

    @Override
    public List<Registration> registrationsForDiagnostics(long tournamentId) {
        return read("""
                SELECT tr.id, tr.player_id, p.nombre, p.apellido, tr.status, tr.position,
                       tr.waitlist_position, tr.registration_date
                FROM tournament_registrations_db tr
                JOIN player_padel_db p ON tr.player_id = p.id
                WHERE tr.tournament_id = :tournamentId
                """, tournamentId, (row, index) -> new Registration(row.getLong("id"), row.getLong("player_id"),
                row.getString("nombre") + " " + row.getString("apellido"), row.getString("status"),
                row.getObject("position", Integer.class), row.getObject("waitlist_position", Integer.class),
                row.getTimestamp("registration_date").toInstant()));
    }

    private <T> List<T> read(String sql, long tournamentId, RowMapper<T> mapper) {
        try {
            return jdbc.sql(sql).param("tournamentId", tournamentId).query(mapper).list();
        } catch (DataAccessException failure) {
            throw new ReadFailure(Objects.requireNonNullElse(failure.getCause(), failure));
        }
    }
}
