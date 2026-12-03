package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.telegram.PlayerTelegramDeliveryStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {"telegram.enabled=false", "telegram.players.enabled=false"})
class PlayerTelegramDeliveryStoreIntegrationTest {
    @Autowired PlayerTelegramDeliveryStore store;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate transactions;
    private final String key = "test-delivery:" + UUID.randomUUID();
    private final UUID lease = UUID.randomUUID();

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM player_telegram_deliveries WHERE dedupe_key=?", key);
        store.release(lease);
    }

    @Test
    void repeatedDeliveryReturnsTheRecordedResult() {
        assertThat(store.claim(key, null, null, 123)).isTrue();
        assertThat(store.claim(key, null, null, 123)).isFalse();
        assertThat(store.deliveryResult(key)).contains(new PlayerTelegramDeliveryStore.Outcome("IN_FLIGHT", null));
        store.finish(key, new PlayerTelegramDeliveryStore.Outcome("SENT", 42L));
        assertThat(store.deliveryResult(key)).contains(new PlayerTelegramDeliveryStore.Outcome("SENT", 42L));
        assertThat(store.claim(key, null, null, 123)).isFalse();
    }

    @Test
    void deliveryClaimHasAnIndependentTransaction() {
        assertThatThrownBy(() -> transactions.executeWithoutResult(status -> {
            assertThat(store.claim(key, null, null, 123)).isTrue();
            throw new IllegalStateException("rollback");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(store.deliveryResult(key)).contains(new PlayerTelegramDeliveryStore.Outcome("IN_FLIGHT", null));
        assertThat(store.claim(key, null, null, 123)).isFalse();
    }

    @Test
    void onlyUnexpiredOwnerCanAdvanceOrReleaseLease() {
        assertThat(store.acquirePoll(lease)).isTrue();
        var stranger = UUID.randomUUID();
        assertThat(store.acquirePoll(stranger)).isFalse();
        var initial = store.offset();
        assertThat(store.advance(stranger, initial + 2)).isFalse();
        store.release(stranger);
        assertThat(store.advance(lease, initial)).isTrue();
        assertThat(store.advance(lease, Math.max(0, initial - 1))).isTrue();
        assertThat(store.offset()).isEqualTo(initial);
        jdbc.update("UPDATE player_telegram_poll SET lease_until=CURRENT_TIMESTAMP - INTERVAL '1 second' WHERE lease_id=?", lease);
        assertThat(store.advance(lease, initial + 1)).isFalse();
        assertThat(store.offset()).isEqualTo(initial);
        assertThat(store.acquirePoll(stranger)).isTrue();
        try {
            store.release(lease);
            assertThat(store.advance(stranger, initial)).isTrue();
        } finally {
            store.release(stranger);
        }
    }
}
