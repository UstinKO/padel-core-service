package com.padle.core.persistence.telegram;

import com.padle.core.application.telegram.PlayerTelegramBookingStatistics;
import com.padle.core.application.telegram.PlayerTelegramBookingJourney;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
@RequiredArgsConstructor
public class JdbcPlayerTelegramBookingStatistics implements PlayerTelegramBookingStatistics {
    private static final ZoneId ZONE = ZoneId.of("America/Argentina/Buenos_Aires");
    private final JdbcTemplate jdbc;
    private final PlayerTelegramBookingJourney journey;

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void created(Created entry) {
        int inserted = jdbc.update("""
                INSERT INTO player_telegram_booking_facts
                  (registration_id, cancellation_version, player_id, placement)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (registration_id, cancellation_version) DO NOTHING
                """, entry.registrationId(), entry.cancellationVersion(), entry.playerId(), entry.status().name());
        if (inserted == 1) {
            journey.booked(entry);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Statistics statistics(Instant asOf) {
        var today = asOf.atZone(ZONE).toLocalDate();
        var rows = jdbc.query("""
                SELECT periods.name, count(f.registration_id) AS registrations,
                  count(DISTINCT f.player_id) AS players,
                  count(*) FILTER (WHERE f.placement='CONFIRMED') AS main_draw,
                  count(*) FILTER (WHERE f.placement='WAITLIST') AS waitlist
                FROM (VALUES ('today', ?::timestamptz), ('last7Days', ?::timestamptz),
                  ('last30Days', ?::timestamptz), ('allTime', NULL::timestamptz)) AS periods(name, since)
                LEFT JOIN player_telegram_booking_facts f ON f.created_at <= ?
                  AND (periods.since IS NULL OR f.created_at >= periods.since)
                GROUP BY periods.name
                """, (row, index) -> Map.entry(row.getString("name"), new Counts(
                    row.getLong("registrations"), row.getLong("players"), row.getLong("main_draw"), row.getLong("waitlist"))),
                Timestamp.from(today.atStartOfDay(ZONE).toInstant()),
                Timestamp.from(today.minusDays(6).atStartOfDay(ZONE).toInstant()),
                Timestamp.from(today.minusDays(29).atStartOfDay(ZONE).toInstant()), Timestamp.from(asOf));
        var counts = rows.stream().collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        return new Statistics(asOf, ZONE.getId(), counts.get("today"), counts.get("last7Days"),
                counts.get("last30Days"), counts.get("allTime"));
    }
}
