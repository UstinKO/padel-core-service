package com.padle.core.persistence.marketing;

import com.padle.core.application.marketing.MarketingPaymentsReader;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.List;

@Repository
@RequiredArgsConstructor
public class JdbcMarketingPaymentsReader implements MarketingPaymentsReader {
    private final JdbcTemplate jdbc;
    @Override
    public List<Row> read(long tournamentId) {
        return jdbc.query("""
                SELECT r.id, p.id AS payment_id, (COALESCE(p.notes, '') LIKE 'PARTNER_PAYMENT%') AS partner_slot,
                    r.status AS registration_status, p.status AS payment_status, p.amount, p.currency,
                    (r.is_active AND r.status IN ('CONFIRMED', 'PARTICIPATED') AND p.is_active
                        AND mr.expected_amount > 0 AND mr.expected_currency = p.currency
                        AND (SELECT COALESCE(SUM(p2.amount), 0) FROM payments_db p2
                          WHERE p2.registration_id = r.id AND p2.status = 'PAID' AND p2.is_active
                            AND p2.currency = mr.expected_currency
                            AND (COALESCE(p2.notes, '') LIKE 'PARTNER_PAYMENT%') =
                                (COALESCE(p.notes, '') LIKE 'PARTNER_PAYMENT%')) >= mr.expected_amount) AS fully_paid,
                    mr.first_touch, mr.last_touch,
                    (SELECT COUNT(*) FROM marketing_events_db e WHERE e.payment_id = p.id AND e.channel = 'CAPI') AS purchase_events,
                    (SELECT COUNT(*) FROM marketing_events_db e WHERE e.payment_id = p.id AND e.state = 'DELIVERED' AND e.channel = 'CAPI') AS delivered_events
                FROM tournament_registrations_db r JOIN marketing_registrations_db mr ON mr.registration_id = r.id
                LEFT JOIN payments_db p ON p.registration_id = r.id
                WHERE r.tournament_id = ? ORDER BY r.id, p.id
                """, (rs, row) -> new Row(rs.getString("id"), rs.getString("payment_id"), rs.getString("partner_slot"),
                rs.getString("registration_status"), rs.getString("payment_status"), rs.getString("amount"),
                rs.getString("currency"), rs.getString("fully_paid"), rs.getString("first_touch"),
                rs.getString("last_touch"), rs.getString("purchase_events"), rs.getString("delivered_events")), tournamentId);
    }

}
