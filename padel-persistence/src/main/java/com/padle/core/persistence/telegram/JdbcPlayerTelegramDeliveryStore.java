package com.padle.core.persistence.telegram;

import com.padle.core.application.telegram.PlayerTelegramDeliveryStore;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class JdbcPlayerTelegramDeliveryStore implements PlayerTelegramDeliveryStore {
    private final JdbcTemplate jdbc;

    public Optional<Outcome> deliveryResult(String key) {
        return jdbc.query("SELECT state,message_id FROM player_telegram_deliveries WHERE dedupe_key=?",
                (r,n) -> new Outcome(r.getString(1),r.getObject(2,Long.class)),key).stream().findFirst();
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean claim(String key, Long tournamentId, Long registrationId, long chatId) {
        return jdbc.update("""
                INSERT INTO player_telegram_deliveries(id, dedupe_key, tournament_id, registration_id, chat_id, state)
                VALUES (?, ?, ?, ?, ?, 'IN_FLIGHT') ON CONFLICT (dedupe_key) DO NOTHING
                """, UUID.randomUUID(), key, tournamentId, registrationId, chatId) == 1;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void finish(String key, Outcome result) {
        jdbc.update("""
                UPDATE player_telegram_deliveries SET state = ?, message_id = ?, updated_at = CURRENT_TIMESTAMP
                WHERE dedupe_key = ?
                """, result.state(), result.messageId(), key);
    }

    public List<Delivery> deliveries(long tournamentId) {
        return jdbc.query("""
                SELECT id, dedupe_key, registration_id,
                  CASE WHEN state = 'IN_FLIGHT' AND updated_at < CURRENT_TIMESTAMP - INTERVAL '2 minutes'
                    THEN 'UNKNOWN' ELSE state END AS state
                FROM player_telegram_deliveries WHERE tournament_id = ? ORDER BY created_at DESC
                """, (r, n) -> new Delivery(r.getObject("id", UUID.class), r.getString("dedupe_key"), r.getLong("registration_id"),
                        r.getString("state")), tournamentId);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean acquirePoll(UUID lease) {
        return jdbc.update("""
                UPDATE player_telegram_poll SET lease_id = ?, lease_until = CURRENT_TIMESTAMP + INTERVAL '90 seconds'
                WHERE id = 1 AND (lease_until IS NULL OR lease_until < CURRENT_TIMESTAMP)
                """, lease) == 1;
    }

    public long offset() {
        return jdbc.queryForObject("SELECT next_offset FROM player_telegram_poll WHERE id = 1", Long.class);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean advance(UUID lease, long offset) {
        return jdbc.update("""
                UPDATE player_telegram_poll SET next_offset = GREATEST(next_offset, ?),
                    lease_until = CURRENT_TIMESTAMP + INTERVAL '90 seconds'
                WHERE id = 1 AND lease_id = ? AND lease_until > CURRENT_TIMESTAMP
                """, offset, lease) == 1;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void release(UUID lease) {
        jdbc.update("UPDATE player_telegram_poll SET lease_until = NULL, lease_id = NULL WHERE id = 1 AND lease_id = ?", lease);
    }
}
