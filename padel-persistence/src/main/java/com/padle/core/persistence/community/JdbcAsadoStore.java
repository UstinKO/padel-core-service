package com.padle.core.persistence.community;

import com.padle.core.application.community.AsadoStore;
import com.padle.core.application.community.AsadoModels.*;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcAsadoStore implements AsadoStore {
    private static final String SELECT = """
            SELECT s.*, concat(p.nombre, ' ', p.apellido) AS player_name
            FROM community_asado_signup s JOIN player_padel_db p ON p.id = s.player_id
            """;
    private final JdbcTemplate jdbc;

    public JdbcAsadoStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override
    public void lockPlayer(long playerId) {
        jdbc.queryForObject("SELECT id FROM player_padel_db WHERE id = ? FOR UPDATE", Long.class, playerId);
    }

    @Override
    public Optional<Signup> find(long tournamentId, long playerId) {
        return jdbc.query(SELECT + " WHERE s.tournament_id = ? AND s.player_id = ?", this::map,
                tournamentId, playerId).stream().findFirst();
    }

    @Override
    public List<Signup> list(long tournamentId) {
        return jdbc.query(SELECT + " WHERE s.tournament_id = ? ORDER BY s.active DESC, lower(p.nombre), lower(p.apellido), s.player_id",
                this::map, tournamentId);
    }

    @Override
    public Signup save(Signup s, Action action, long actorId, boolean organizer) {
        jdbc.update("""
                INSERT INTO community_asado_signup
                (tournament_id, player_id, telegram, people, payment_method, unit_price, amount_paid, active, version, updated_at, standard_portions, standard_unit_price)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (tournament_id, player_id) DO UPDATE SET
                telegram = EXCLUDED.telegram, people = EXCLUDED.people, payment_method = EXCLUDED.payment_method,
                amount_paid = EXCLUDED.amount_paid, active = EXCLUDED.active, version = EXCLUDED.version,
                updated_at = EXCLUDED.updated_at, standard_portions = EXCLUDED.standard_portions,
                standard_unit_price = EXCLUDED.standard_unit_price
                """, s.tournamentId(), s.playerId(), s.telegram(), s.people(), s.paymentMethod().name(), s.unitPrice(),
                s.amountPaid(), s.active(), s.version(), java.sql.Timestamp.from(s.updatedAt()), s.standardPortions(), s.standardUnitPrice());
        jdbc.update("""
                INSERT INTO community_asado_change
                (tournament_id, player_id, version, action, actor_id, organizer, telegram, people,
                payment_method, unit_price, amount_paid, active, changed_at, standard_portions, standard_unit_price)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, s.tournamentId(), s.playerId(), s.version(), action.name(), actorId, organizer, s.telegram(),
                s.people(), s.paymentMethod().name(), s.unitPrice(), s.amountPaid(), s.active(),
                java.sql.Timestamp.from(s.updatedAt()), s.standardPortions(), s.standardUnitPrice());
        return find(s.tournamentId(), s.playerId()).orElseThrow();
    }

    private Signup map(ResultSet rs, int row) throws SQLException {
        return new Signup(rs.getLong("tournament_id"), rs.getLong("player_id"), rs.getString("player_name"),
                rs.getString("telegram"), rs.getInt("people"), PaymentMethod.valueOf(rs.getString("payment_method")),
                rs.getBigDecimal("unit_price"), rs.getBigDecimal("amount_paid"), rs.getBoolean("active"),
                rs.getLong("version"), rs.getTimestamp("updated_at").toInstant(),
                rs.getInt("standard_portions"), rs.getBigDecimal("standard_unit_price"));
    }
}
