package com.padle.core.persistence.telegram;

import com.padle.core.application.telegram.PlayerTelegramBookingJourney;
import com.padle.core.application.telegram.PlayerTelegramBookingStatistics.Created;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
@RequiredArgsConstructor
public class JdbcPlayerTelegramBookingJourney implements PlayerTelegramBookingJourney {
    private static final ZoneId ZONE = ZoneId.of("America/Argentina/Buenos_Aires");
    private final JdbcTemplate jdbc;

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void observe(Observation observation) {
        insert("cb:" + observation.callbackHash(), observation.playerId(), observation.step(), observation.reason());
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void booked(Created entry) {
        insert("registration:" + entry.registrationId() + ":" + entry.cancellationVersion(),
                entry.playerId(), Step.BOOKED, Reason.NONE);
    }

    private void insert(String key, long playerId, Step step, Reason reason) {
        jdbc.update("""
                INSERT INTO player_telegram_booking_steps (action_key, player_id, step, reason)
                VALUES (?, ?, ?, ?) ON CONFLICT (action_key, step) DO NOTHING
                """, key, playerId, step.name(), reason.name());
    }

    private record Row(String period, String step, String reason, long players) {}

    @Override
    @Transactional(readOnly = true)
    public Statistics journey(Instant asOf) {
        var today = asOf.atZone(ZONE).toLocalDate();
        var rows = jdbc.query("""
                SELECT periods.name, s.step, s.reason, count(DISTINCT s.player_id) AS players
                FROM (VALUES ('today', ?::timestamptz), ('last7Days', ?::timestamptz),
                  ('last30Days', ?::timestamptz), ('allTime', NULL::timestamptz)) AS periods(name, since)
                LEFT JOIN player_telegram_booking_steps s ON s.created_at <= ?
                  AND (periods.since IS NULL OR s.created_at >= periods.since)
                GROUP BY periods.name, s.step, s.reason
                """, (row, index) -> new Row(row.getString("name"), row.getString("step"),
                    row.getString("reason"), row.getLong("players")),
                Timestamp.from(today.atStartOfDay(ZONE).toInstant()),
                Timestamp.from(today.minusDays(6).atStartOfDay(ZONE).toInstant()),
                Timestamp.from(today.minusDays(29).atStartOfDay(ZONE).toInstant()), Timestamp.from(asOf));
        return new Statistics(asOf, ZONE.getId(), counts(rows, "today"), counts(rows, "last7Days"),
                counts(rows, "last30Days"), counts(rows, "allTime"));
    }

    private Counts counts(List<Row> rows, String period) {
        var slice = rows.stream().filter(row -> row.period().equals(period)).toList();
        var outcomes = Arrays.stream(Reason.values()).filter(reason -> reason != Reason.NONE)
                .map(reason -> new ReasonCount(reason, slice.stream()
                        .filter(row -> Step.OUTCOME.name().equals(row.step()) && reason.name().equals(row.reason()))
                        .mapToLong(Row::players).sum())).toList();
        return new Counts(players(slice, Step.CATALOG), players(slice, Step.EVENT), players(slice, Step.ATTEMPT),
                players(slice, Step.BOOKED), outcomes);
    }

    private long players(List<Row> rows, Step step) {
        return rows.stream().filter(row -> step.name().equals(row.step())).mapToLong(Row::players).sum();
    }
}
