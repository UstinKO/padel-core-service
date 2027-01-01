package com.padle.core.persistence.vouchers;

import com.padle.core.application.vouchers.VoucherStore;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Types;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.padle.core.application.vouchers.VoucherAwards.*;

@Repository
@RequiredArgsConstructor
public class JdbcVoucherStore implements VoucherStore {
    private final JdbcClient jdbc;
    private final Codec codec;

    @Override
    public String language(long player) {
        return jdbc.sql("SELECT preferred_locale FROM player_padel_db WHERE id = ?").param(player)
                .query(String.class).optional().filter(lang -> lang.matches("en|ru|es")).orElse("es");
    }

    @Override
    public List<Entry> list(long tournament) {
        return jdbc.sql("""
                SELECT document, revoked, used, revision FROM prize_vouchers
                WHERE tournament_id = ? ORDER BY revoked, document->'line'->'winner'->>'place', slot
                """).param(tournament).query((rs, row) -> new Entry(codec.read(rs.getString(1)),
                rs.getBoolean(2), rs.getBoolean(3), rs.getInt(4))).list();
    }

    @Override
    public List<Audit> history(long tournament) {
        return jdbc.sql("""
                SELECT h.code, h.actor_id, h.action, h.effective_on, h.reason, h.recorded_at
                FROM prize_voucher_history h JOIN prize_vouchers v ON v.code = h.code
                WHERE v.tournament_id = ? ORDER BY h.id DESC
                """).param(tournament).query((rs, row) -> new Audit(rs.getObject(1, UUID.class), rs.getLong(2),
                Action.valueOf(rs.getString(3)), rs.getObject(4, LocalDate.class), rs.getString(5),
                rs.getObject(6, OffsetDateTime.class).toString())).list();
    }

    @Override
    public Optional<byte[]> png(long tournament, UUID code) {
        return jdbc.sql("SELECT png FROM prize_vouchers WHERE tournament_id = ? AND code = ? AND NOT revoked")
                .param(tournament).param(code).query((rs, row) -> rs.getBytes(1)).optional();
    }

    @Override
    public void insert(Document document, byte[] png, Optional<LocalDate> reminder) {
        var insert = jdbc.sql("""
                INSERT INTO prize_vouchers(code, tournament_id, request_id, slot, document, png, reminder_on)
                VALUES (:code, :tournament, :request, :slot, CAST(:doc AS jsonb), :png, :reminder)
                """).param("code", document.code()).param("tournament", document.snapshot().podium().tournament())
                .param("request", document.request()).param("slot", document.line().winner().slot())
                .param("doc", codec.write(document)).param("png", png);
        reminder.ifPresentOrElse(value -> insert.param("reminder", value), () -> insert.param("reminder", null, Types.DATE));
        insert.update();
    }

    @Override
    public void record(UUID code, long actor, Change change) {
        int updated = jdbc.sql("""
                UPDATE prize_vouchers SET revision = revision + 1, revoked = :revoked, used = :used
                WHERE code = :code AND revision = :revision AND NOT revoked
                """).param("revoked", change.action() == Action.VOID).param("used", change.action() == Action.USED)
                .param("code", code).param("revision", change.revision()).update();
        if (updated != 1) throw new Rejected(Failure.STALE);
        jdbc.sql("""
                INSERT INTO prize_voucher_history(code, actor_id, action, effective_on, reason)
                VALUES (?, ?, ?, ?, ?)
                """).param(code).param(actor).param(change.action().name()).param(change.date()).param(change.reason()).update();
    }
}
