package com.padle.core.persistence.vouchers;

import com.padle.core.application.vouchers.VoucherLog;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class JdbcVoucherLog implements VoucherLog {
    private final JdbcClient jdbc;

    @Override
    public boolean permitted(long player, String email) {
        return jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM prize_email_permissions
                  WHERE player_id=? AND email=? AND granted_at<=CURRENT_TIMESTAMP AND revoked_at IS NULL)
                """).param(player).param(email).query(Boolean.class).single();
    }

    @Override
    public List<Due> due(OffsetDateTime now) {
        return jdbc.sql("""
                SELECT v.tournament_id,v.code FROM prize_vouchers v
                LEFT JOIN LATERAL (
                  SELECT state,retry_at FROM prize_delivery_attempts a
                  WHERE a.code=v.code AND a.purpose='REMINDER' ORDER BY id DESC LIMIT 1
                ) last ON true
                WHERE NOT v.revoked AND NOT v.used AND v.reminder_on IS NOT NULL
                  AND v.reminder_on <= CAST(:now AS date)+1
                  AND CAST(CAST(:now AS timestamptz) AT TIME ZONE (v.document#>>'{snapshot,podium,zone}') AS date)
                      BETWEEN v.reminder_on AND CAST(v.document#>>'{snapshot,expires}' AS date)
                  AND (last.state IS NULL OR (last.state IN ('FAILED','FALLBACK') AND last.retry_at<=:now))
                ORDER BY v.reminder_on,v.code LIMIT 50
                """).param("now", now).query((rs, i) -> new Due(rs.getLong(1), rs.getObject(2, UUID.class))).list();
    }

    @Override
    public List<Attempt> list(long tournament) {
        return jdbc.sql("""
                SELECT a.* FROM prize_delivery_attempts a JOIN prize_vouchers v ON a.code=v.code
                WHERE v.tournament_id=? ORDER BY a.id DESC
                """).param(tournament).query((rs, i) -> new Attempt(rs.getObject("code", UUID.class),
                Purpose.valueOf(rs.getString("purpose")), Channel.valueOf(rs.getString("channel")),
                State.valueOf(rs.getString("state")), rs.getObject("request_id", UUID.class),
                rs.getObject("actor_id", Long.class), rs.getObject("started_at", OffsetDateTime.class),
                rs.getObject("retry_at", OffsetDateTime.class))).list();
    }

    @Override
    public void start(UUID code, Purpose purpose, Channel channel, UUID request, Long actor) {
        jdbc.sql("""
                INSERT INTO prize_delivery_attempts(code,purpose,channel,request_id,actor_id,state)
                VALUES (:code,:purpose,:channel,:request,:actor,'UNKNOWN')
                """).param("code", code).param("purpose", purpose.name()).param("channel", channel.name())
                .param("request", request).param("actor", actor, Types.BIGINT).update();
    }

    @Override
    public void finish(UUID request, State state, Long messageId, OffsetDateTime retryAt) {
        int updated = jdbc.sql("""
                UPDATE prize_delivery_attempts SET state=:state, message_id=:message,
                  finished_at=clock_timestamp(),retry_at=:retry WHERE request_id=:request AND state='UNKNOWN'
                """).param("state", state.name()).param("request", request).param("message", messageId, Types.BIGINT)
                .param("retry", retryAt, Types.TIMESTAMP_WITH_TIMEZONE).update();
        if (updated != 1) throw new IllegalStateException("Missing voucher attempt");
    }
}
