package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.identity.AccountOperationRejected;
import com.padle.core.application.telegram.PlayerTelegramAccess;
import com.padle.core.application.telegram.PlayerTelegramApi;
import com.padle.core.application.telegram.PlayerTelegramApi.Result;
import com.padle.core.application.telegram.PlayerTelegramConnections;
import com.padle.core.application.telegram.PlayerTelegramConnections.Preference;
import com.padle.core.application.telegram.PlayerTelegramDeliveryStore;
import com.padle.core.application.telegram.PlayerTelegramLinks;
import com.padle.core.application.telegram.TelegramPlayer;
import com.padle.core.integrations.telegram.StoredPlayerTelegramDelivery;
import com.padle.core.padelcoreservice.config.PlayerTelegramProperties;
import com.padle.core.padelcoreservice.telegram.TelegramModels.*;
import com.padle.core.persistence.telegram.JdbcPlayerTelegramConnections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class PlayerTelegramPilotTest {
    static PlayerTelegramProperties properties(Long playerId, Long eventId) {
        return new PlayerTelegramProperties(true, "OnePadelTestBot", true, 24, 3,
                1L, 123L, false, "fixture-token", true, playerId, eventId);
    }

    @Test void enabledIntegrationWithoutPilotIdsStillDeniesEveryone() {
        var bound = new Binder(new MapConfigurationPropertySource(Map.of("telegram.players.enabled", "true")))
                .bind("telegram.players", PlayerTelegramProperties.class).orElseThrow(IllegalStateException::new);
        var access = new PlayerTelegramAccess(bound);
        assertThat(access.pilot()).isTrue();
        assertThat(access.allowsPlayer(42L)).isFalse();
        assertThat(access.allowsEvent(10L)).isFalse();
        assertThat(access.allowsPlayer(null)).isFalse();
        assertThat(access.allowsEvent(null)).isFalse();
    }

    @Test void anotherAccountCannotIssueALinkOrChangePreferencesEvenWithASavedConnection() {
        var api = mock(PlayerTelegramApi.class);
        var store = mock(PlayerTelegramConnections.class);
        var config = properties(42L, 10L);
        var links = new PlayerTelegramLinks(config, api, store, new PlayerTelegramAccess(config));
        when(api.available()).thenReturn(true);
        var outsider = new TelegramPlayer(99L, "Outsider Player", true, false, Locale.ENGLISH);
        when(store.preference(99L)).thenReturn(Preference.UNSPECIFIED);
        var status = links.status(outsider);
        assertThat(status.available()).isFalse();
        assertThat(status.connected()).isFalse();
        assertThat(status.eligible()).isFalse();
        assertThatThrownBy(() -> links.issue(outsider, Locale.ENGLISH)).isInstanceOf(AccountOperationRejected.class);
        assertThatThrownBy(() -> links.preference(outsider, Preference.WHATSAPP)).isInstanceOf(AccountOperationRejected.class);
        verify(store, never()).token(anyLong(), anyString(), any(), anyString());
        verify(store, never()).preference(anyLong(), any(Preference.class));
        verify(store, never()).connection(anyLong());
    }

    @Test void anUnexpiredOldTokenCannotBindAnotherAccountAfterPilotIsEnabled() {
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString(), eq(Long.class), eq("old-token"))).thenReturn(List.of(99L));
        var store = new JdbcPlayerTelegramConnections(jdbc);
        var access = new PlayerTelegramAccess(properties(42L, 10L));
        assertThat(store.bind("old-token", 123L, 123L, access::allowsPlayer)).isEmpty();
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test void outboundGuardRejectsOtherChatsUnknownChatsAndOtherEventsBeforeClaimingDelivery() {
        var store = mock(PlayerTelegramDeliveryStore.class);
        var connections = mock(PlayerTelegramConnections.class);
        var api = mock(PlayerTelegramApi.class);
        when(api.available()).thenReturn(true);
        when(connections.byUser(999L)).thenReturn(Optional.of(new PlayerTelegramConnections.Connection(99L, 999L, 999L, true)));
        when(connections.byUser(123L)).thenReturn(Optional.of(new PlayerTelegramConnections.Connection(42L, 123L, 123L, true)));
        var delivery = new StoredPlayerTelegramDelivery(store, connections, api, new PlayerTelegramAccess(properties(42L, 10L)));
        delivery.sendOnce("other-player", 10L, 20L, 999L, "Fixture", List.of());
        delivery.sendOnce("unknown-chat", null, null, 789L, "Fixture", List.of());
        delivery.sendOnce("other-event", 11L, 21L, 123L, "Fixture", List.of());
        verify(store, never()).claim(anyString(), any(), any(), anyLong());
        verify(api, never()).send(anyLong(), anyString(), anyList());
    }

    @Test void onlyTheLinkedPilotReceivesNotificationsAndOrganizerSummaries() {
        var store = mock(PlayerTelegramDeliveryStore.class);
        var connections = mock(PlayerTelegramConnections.class);
        var api = mock(PlayerTelegramApi.class);
        when(api.available()).thenReturn(true);
        when(connections.byUser(123L)).thenReturn(Optional.of(new PlayerTelegramConnections.Connection(42L, 123L, 123L, true)));
        when(store.claim(eq("summary"), isNull(), isNull(), eq(123L))).thenReturn(true);
        when(api.send(123L, "Fixture summary", List.of())).thenReturn(new Result("SENT", 17L));
        new StoredPlayerTelegramDelivery(store, connections, api, new PlayerTelegramAccess(properties(42L, 10L)))
                .sendOnce("summary", null, null, 123L, "Fixture summary", List.of());
        verify(api).send(123L, "Fixture summary", List.of());
        verify(store).finish("summary", new PlayerTelegramDeliveryStore.Outcome("SENT", 17L));
    }
}
