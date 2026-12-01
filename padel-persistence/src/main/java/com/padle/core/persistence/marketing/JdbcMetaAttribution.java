package com.padle.core.persistence.marketing;

import com.padle.core.application.marketing.MetaAttribution;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class JdbcMetaAttribution implements MetaAttribution {
    private final JdbcTemplate jdbc;

    @Override
    public boolean isActive(UUID visitorId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM marketing_visitors_db
                WHERE id = ? AND consent AND updated_at > CURRENT_TIMESTAMP - INTERVAL '90 days')
                """, Boolean.class, visitorId));
    }

    @Override
    public boolean registerAndLock(UUID visitorId) {
        jdbc.update("INSERT INTO marketing_visitors_db(id, consent) VALUES (?, true) ON CONFLICT DO NOTHING", visitorId);
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT consent FROM marketing_visitors_db WHERE id = ? FOR UPDATE", Boolean.class, visitorId));
    }

    @Override
    public String recordVisit(UUID visitorId, String touch, String fbc, String fbp) {
        if (touch != null) {
            jdbc.update("""
                    UPDATE marketing_visitors_db SET first_touch = COALESCE(first_touch, ?), last_touch = ?,
                        updated_at = CURRENT_TIMESTAMP WHERE id = ?
                    """, touch, touch, visitorId);
        }
        if (fbc != null) {
            jdbc.update("UPDATE marketing_visitors_db SET fbc = ? WHERE id = ?", fbc, visitorId);
        }
        if (fbp != null) {
            jdbc.update("UPDATE marketing_visitors_db SET fbp = ? WHERE id = ?", fbp, visitorId);
            jdbc.update("""
                    UPDATE marketing_registrations_db SET fbp = ?
                    WHERE visitor_id = ? AND fbp IS NULL AND created_at > CURRENT_TIMESTAMP - INTERVAL '47 hours'
                    """, fbp, visitorId);
        }
        jdbc.update("UPDATE marketing_visitors_db SET updated_at = CURRENT_TIMESTAMP WHERE id = ?", visitorId);
        return jdbc.queryForObject("SELECT fbc FROM marketing_visitors_db WHERE id = ?", String.class, visitorId);
    }

    @Override
    public void revoke(UUID visitorId) {
        jdbc.update("""
                UPDATE marketing_visitors_db SET consent = false, first_touch = NULL, last_touch = NULL, fbc = NULL, fbp = NULL
                WHERE id = ?
                """, visitorId);
        jdbc.update("""
                UPDATE marketing_registrations_db SET first_touch = NULL, last_touch = NULL, fbc = NULL, fbp = NULL
                WHERE visitor_id = ?
                """, visitorId);
        jdbc.update("UPDATE marketing_events_db SET state = 'SUPPRESSED' WHERE visitor_id = ? AND state = 'PENDING'", visitorId);
    }

    @Override
    public void expire() {
        jdbc.update("""
                UPDATE marketing_visitors_db SET consent = false, first_touch = NULL, last_touch = NULL, fbc = NULL, fbp = NULL
                WHERE updated_at < CURRENT_TIMESTAMP - INTERVAL '90 days' AND consent
                """);
        jdbc.update("""
                UPDATE marketing_registrations_db SET first_touch = NULL, last_touch = NULL, fbc = NULL, fbp = NULL
                WHERE visitor_id IN (SELECT id FROM marketing_visitors_db WHERE NOT consent)
                """);
        jdbc.update("""
                UPDATE marketing_events_db SET state = 'SUPPRESSED' WHERE state = 'PENDING'
                    AND visitor_id IN (SELECT id FROM marketing_visitors_db WHERE NOT consent)
                """);
    }
}
