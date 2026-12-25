package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.telegram.PlayerTelegramAccess;
import com.padle.core.application.telegram.PlayerTelegramApi;
import com.padle.core.application.telegram.PlayerTelegramConnections;
import com.padle.core.application.telegram.PlayerTelegramDeliveryStore;
import com.padle.core.application.tournament.GenderFormat;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.integrations.telegram.StoredPlayerTelegramDelivery;
import com.padle.core.persistence.clubs.Club;
import com.padle.core.persistence.clubs.ClubRepository;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.tournament.TournamentRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@SpringBootTest(properties = {"telegram.enabled=false", "telegram.players.enabled=false"})
class PlayerTelegramDeliveryStoreIntegrationTest {
    @Autowired PlayerTelegramDeliveryStore store;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate transactions;
    @Autowired PlayerTelegramConnections connections;
    @Autowired ClubRepository clubs;
    @Autowired TournamentRepository tournaments;
    private final String key = "test-delivery:" + UUID.randomUUID();
    private final UUID lease = UUID.randomUUID();
    private Fixture fixture;

    private record Fixture(long tournamentId, long clubId) {}

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM player_telegram_deliveries WHERE dedupe_key=?", key);
        store.release(lease);
        if (fixture != null) {
            tournaments.deleteById(fixture.tournamentId());
            clubs.deleteById(fixture.clubId());
        }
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
    void staleDeliveryIsShownAsUnknownWithoutChangingOrResendingIt() {
        fixture = transactions.execute(status -> {
            var club = clubs.saveAndFlush(Club.builder().nombre("Учебный клуб").isActive(true).build());
            var tournament = tournaments.saveAndFlush(Tournament.builder().nombre("Учебный турнир").clubId(club.getId())
                    .fechaInicio(LocalDate.now().plusDays(2)).horaInicio(LocalTime.NOON).tipo(TournamentType.AMERICANO_TEAMS)
                    .modalidad(Modalidad.DOBLES).generoFormato(GenderFormat.MASCULINO).categoriaNivel(Nivel.C8)
                    .cupoMax(8).precio(BigDecimal.ZERO).moneda("ARS").estado(TournamentStatus.REGISTRO_ABIERTO)
                    .contactoOrganizador("fixture@example.test").build());
            return new Fixture(tournament.getId(), club.getId());
        });
        assertThat(fixture).isNotNull();
        assertThat(store.claim(key, fixture.tournamentId(), null, 123)).isTrue();
        jdbc.update("UPDATE player_telegram_deliveries SET updated_at=CURRENT_TIMESTAMP - INTERVAL '3 minutes' WHERE dedupe_key=?", key);
        assertThat(store.deliveries(fixture.tournamentId())).filteredOn(row -> row.key().equals(key))
                .singleElement().extracting(PlayerTelegramDeliveryStore.Delivery::state).isEqualTo("UNKNOWN");
        assertThat(store.deliveryResult(key)).contains(new PlayerTelegramDeliveryStore.Outcome("IN_FLIGHT", null));
        assertThat(jdbc.queryForObject("SELECT state FROM player_telegram_deliveries WHERE dedupe_key=?", String.class, key))
                .isEqualTo("IN_FLIGHT");
        var api = mock(PlayerTelegramApi.class);
        var access = mock(PlayerTelegramAccess.class);
        when(api.available()).thenReturn(true);
        when(access.allowsEvent(fixture.tournamentId())).thenReturn(true);
        new StoredPlayerTelegramDelivery(store, connections, api, access).sendOnce(key, fixture.tournamentId(), null, 123, "Fixture", List.of());
        verify(api, never()).send(anyLong(), anyString(), anyList());
        assertThat(store.deliveryResult(key)).contains(new PlayerTelegramDeliveryStore.Outcome("IN_FLIGHT", null));
    }

    @Test
    void competingClaimsForOneKeyHaveOnlyOneWinner() throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        try {
            var first = pool.submit(() -> { ready.countDown(); start.await(); return store.claim(key, null, null, 123); });
            var second = pool.submit(() -> { ready.countDown(); start.await(); return store.claim(key, null, null, 123); });
            assertThat(ready.await(30, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            assertThat(List.of(first.get(30, TimeUnit.SECONDS), second.get(30, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true, false);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM player_telegram_deliveries WHERE dedupe_key=?", Long.class, key))
                    .isEqualTo(1L);
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    void competingDeliveryAdaptersSendOnceAndKeepTheResultForTheNextAttempt() throws Exception {
        var api = mock(PlayerTelegramApi.class);
        var access = mock(PlayerTelegramAccess.class);
        when(api.available()).thenReturn(true);
        when(api.send(123L, "Fixture", List.of())).thenReturn(new PlayerTelegramApi.Result("SENT", 42L));
        var first = new StoredPlayerTelegramDelivery(store, connections, api, access);
        var second = new StoredPlayerTelegramDelivery(store, connections, api, access);
        var barrier = new CyclicBarrier(2);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var concurrentAttempts = pool.invokeAll(List.of(deliveryAttempt(first, barrier),
                    deliveryAttempt(second, barrier)), 30, TimeUnit.SECONDS);
            for (var attempt : concurrentAttempts) {
                attempt.get();
            }
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
        }

        second.sendOnce(key, null, null, 123L, "Fixture", List.of());
        verify(api, times(1)).send(123L, "Fixture", List.of());
        assertThat(store.deliveryResult(key)).contains(new PlayerTelegramDeliveryStore.Outcome("SENT", 42L));
    }

    private Callable<Void> deliveryAttempt(StoredPlayerTelegramDelivery delivery, CyclicBarrier barrier) {
        return () -> {
            barrier.await(30, TimeUnit.SECONDS);
            delivery.sendOnce(key, null, null, 123L, "Fixture", List.of());
            return null;
        };
    }

    @Test
    void competingPollersHaveOnlyOneLeaseOwner() throws Exception {
        var otherLease = UUID.randomUUID();
        var pool = Executors.newFixedThreadPool(2);
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        try {
            var first = pool.submit(() -> { ready.countDown(); start.await(); return store.acquirePoll(lease); });
            var second = pool.submit(() -> { ready.countDown(); start.await(); return store.acquirePoll(otherLease); });
            assertThat(ready.await(30, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            assertThat(List.of(first.get(30, TimeUnit.SECONDS), second.get(30, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true, false);
            var owner = jdbc.queryForObject("SELECT lease_id FROM player_telegram_poll WHERE id=1", UUID.class);
            assertThat(owner).isIn(lease, otherLease);
            assertThat(store.advance(owner.equals(lease) ? otherLease : lease, store.offset())).isFalse();
        } finally {
            pool.shutdownNow();
            boolean stopped = pool.awaitTermination(30, TimeUnit.SECONDS);
            store.release(otherLease);
            assertThat(stopped).isTrue();
        }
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
