package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.telegram.PlayerTelegramAccess;
import com.padle.core.application.telegram.PlayerTelegramApi;
import com.padle.core.application.telegram.PlayerTelegramApi.Result;
import com.padle.core.application.telegram.PlayerTelegramConnections;
import com.padle.core.application.telegram.PlayerTelegramDeliveryStore;
import com.padle.core.integrations.telegram.StoredPlayerTelegramDelivery;
import com.padle.core.padelcoreservice.config.PlayerTelegramProperties;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.*;

class PlayerTelegramDeliveryTest {
    private PlayerTelegramAccess access() {
        return new PlayerTelegramAccess(new PlayerTelegramProperties(
                true, "OnePadelTestBot", false, 24, 3, null, null, false, "fixture-token", false, null, null));
    }
    @Test void uncertainDeliveryIsRecordedAndDoesNotAutomaticallyRetry() {
        var store = mock(PlayerTelegramDeliveryStore.class);
        var connections = mock(PlayerTelegramConnections.class);
        var api = mock(PlayerTelegramApi.class);
        var service = new StoredPlayerTelegramDelivery(store, connections, api, access());
        when(api.available()).thenReturn(true);
        when(store.claim("cycle", 1L, 2L, 123L)).thenReturn(true, false);
        var outcome = new Result("UNKNOWN", null);
        when(api.send(123L, "Fixture", List.of())).thenReturn(outcome);
        service.sendOnce("cycle", 1L, 2L, 123L, "Fixture", List.of());
        service.sendOnce("cycle", 1L, 2L, 123L, "Fixture", List.of());
        verify(api, times(1)).send(123L, "Fixture", List.of());
        verify(store).finish("cycle", new PlayerTelegramDeliveryStore.Outcome("UNKNOWN", null));
    }
    @Test void blockedBotStopsFutureMessagesForTheConnection() {
        var store = mock(PlayerTelegramDeliveryStore.class);
        var connections = mock(PlayerTelegramConnections.class);
        var api = mock(PlayerTelegramApi.class);
        when(api.available()).thenReturn(true);
        when(store.claim("cycle", 1L, 2L, 123L)).thenReturn(true);
        when(api.send(anyLong(), anyString(), anyList())).thenReturn(new Result("BLOCKED", null));
        when(connections.byUser(123L)).thenReturn(Optional.of(new PlayerTelegramConnections.Connection(42, 123, 123, true)));
        new StoredPlayerTelegramDelivery(store, connections, api, access()).sendOnce("cycle", 1L, 2L, 123L, "Fixture", List.of());
        verify(connections).disconnect(42);
    }
}
