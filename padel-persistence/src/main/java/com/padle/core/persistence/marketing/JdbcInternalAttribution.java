package com.padle.core.persistence.marketing;

import com.padle.core.application.marketing.InternalAttribution;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class JdbcInternalAttribution implements InternalAttribution {
    private final JdbcTemplate jdbc;

    @Override
    public boolean isActiveFor(UUID visitorId, long playerId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM marketing_attribution_visitors_db
                WHERE id = ? AND consent AND expires_at >= CURRENT_TIMESTAMP
                AND (bound_player_id IS NULL OR bound_player_id = ?))
                """, Boolean.class, visitorId, playerId));
    }

    @Override
    public void register(UUID visitorId) {
        jdbc.update("INSERT INTO marketing_attribution_visitors_db(id) VALUES (?) ON CONFLICT DO NOTHING", visitorId);
    }

    @Override
    public void recordTouch(UUID visitorId, String touch) {
        jdbc.update("""
                UPDATE marketing_attribution_visitors_db
                SET expires_at = CASE WHEN first_touch IS NULL THEN CURRENT_TIMESTAMP + INTERVAL '180 days' ELSE expires_at END,
                    captured_at = CASE WHEN first_touch IS NULL THEN CURRENT_TIMESTAMP ELSE captured_at END,
                    first_touch = COALESCE(first_touch, ?), last_touch = ?
                WHERE id = ? AND consent AND expires_at >= CURRENT_TIMESTAMP
                """, touch, touch, visitorId);
    }

    @Override
    public void bind(UUID visitorId, long playerId) {
        jdbc.update("""
                UPDATE marketing_attribution_visitors_db SET bound_player_id = ?
                WHERE id = ? AND consent AND expires_at >= CURRENT_TIMESTAMP
                AND (bound_player_id IS NULL OR bound_player_id = ?)
                """, playerId, visitorId, playerId);
        jdbc.update("""
                INSERT INTO marketing_acquisition_db(player_id, visitor_id, first_touch)
                SELECT ?, id, first_touch FROM marketing_attribution_visitors_db
                WHERE id = ? AND bound_player_id = ? AND consent AND first_touch IS NOT NULL
                AND expires_at >= CURRENT_TIMESTAMP
                ON CONFLICT DO NOTHING
                """, playerId, visitorId, playerId);
    }

    @Override
    public long remainingSeconds(UUID visitorId) {
        Long seconds = jdbc.queryForObject("""
                SELECT GREATEST(0, FLOOR(EXTRACT(EPOCH FROM expires_at - CURRENT_TIMESTAMP)))::bigint
                FROM marketing_attribution_visitors_db WHERE id = ?
                """, Long.class, visitorId);
        return seconds == null ? 0 : seconds;
    }

    @Override
    public void revokeVisitor(UUID visitorId) {
        jdbc.update("""
                UPDATE marketing_attribution_visitors_db SET consent = false, first_touch = NULL, last_touch = NULL
                WHERE id = ? OR bound_player_id IN
                (SELECT bound_player_id FROM marketing_attribution_visitors_db WHERE id = ?)
                """, visitorId, visitorId);
        jdbc.update("""
                UPDATE marketing_acquisition_db SET first_touch = NULL WHERE visitor_id = ? OR player_id IN
                (SELECT bound_player_id FROM marketing_attribution_visitors_db WHERE id = ?)
                """, visitorId, visitorId);
        jdbc.update("""
                UPDATE marketing_registrations_db SET acquisition_touch = NULL, registration_touch = NULL
                WHERE attribution_visitor_id IN
                (SELECT id FROM marketing_attribution_visitors_db WHERE NOT consent)
                OR acquisition_player_id IN
                (SELECT player_id FROM marketing_acquisition_db WHERE first_touch IS NULL)
                """);
    }

    @Override
    public void revokePlayer(long playerId) {
        jdbc.update("UPDATE marketing_acquisition_db SET first_touch = NULL WHERE player_id = ?", playerId);
        jdbc.update("""
                UPDATE marketing_attribution_visitors_db SET consent = false, first_touch = NULL, last_touch = NULL
                WHERE bound_player_id = ?
                """, playerId);
        jdbc.update("""
                UPDATE marketing_registrations_db SET acquisition_touch = NULL, registration_touch = NULL
                WHERE acquisition_player_id = ? OR attribution_visitor_id IN
                (SELECT id FROM marketing_attribution_visitors_db WHERE bound_player_id = ?)
                """, playerId, playerId);
    }

    @Override
    public void expire() {
        jdbc.update("""
                UPDATE marketing_attribution_visitors_db SET first_touch = NULL, last_touch = NULL
                WHERE expires_at < CURRENT_TIMESTAMP
                """);
        jdbc.update("UPDATE marketing_acquisition_db SET first_touch = NULL WHERE expires_at < CURRENT_TIMESTAMP");
        jdbc.update("""
                UPDATE marketing_registrations_db SET acquisition_touch = NULL, registration_touch = NULL
                WHERE attribution_expires_at < CURRENT_TIMESTAMP
                """);
        jdbc.update("""
                UPDATE marketing_registrations_db SET acquisition_touch = NULL WHERE acquisition_player_id IN
                (SELECT player_id FROM marketing_acquisition_db WHERE first_touch IS NULL)
                """);
    }
}
