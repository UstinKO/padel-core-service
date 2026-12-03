package com.padle.core.padelcoreservice.service;

import com.padle.core.application.telegram.LegacyTelegramPlayers;
import com.padle.core.application.telegram.LegacyTelegramReminders;
import com.padle.core.application.clubs.InternalClubReadPort;
import com.padle.core.padelcoreservice.config.PlayerTelegramProperties;
import com.padle.core.padelcoreservice.config.TelegramProperties;
import com.padle.core.padelcoreservice.telegram.PlayerTelegramAccess;
import com.padle.core.padelcoreservice.telegram.PlayerTelegramPoller;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestTemplate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import static org.mockito.Mockito.*;

class TelegramLegacyPilotTest {
    private final PlayerTelegramProperties config = new PlayerTelegramProperties(true, "OnePadelTestBot", false,
            24, 3, null, null, false, "fixture-token", true, 42L, 10L);
    private final PlayerTelegramAccess access = new PlayerTelegramAccess(config);

    @Test void oldRemindersContinueForOthersAndSkipThePilotProfile() {
        var telegram = mock(TelegramService.class);
        var reminders = mock(LegacyTelegramReminders.class);
        var event = new LegacyTelegramReminders.Event(10L, 1L, "Fixture", null, LocalTime.NOON);
        when(reminders.event(10L)).thenReturn(Optional.of(event));
        when(reminders.recipients(10L)).thenReturn(List.of(
                new LegacyTelegramReminders.Recipient(42L, null, 123L),
                new LegacyTelegramReminders.Recipient(99L, null, 999L)));
        new TelegramReminderScheduler(telegram, access, reminders, mock(InternalClubReadPort.class))
                .sendReminderByTournamentId(10L);
        verify(telegram).sendDm(eq(999L), anyString(), anyList());
        verify(telegram, never()).sendDm(eq(123L), anyString(), anyList());
    }

    @Test void oldPollingContinuesAlongsideNewBotForNonPilotProfiles() {
        var oldConfig = new TelegramProperties();
        oldConfig.setEnabled(true);
        oldConfig.setBotToken("technical-fixture-token");
        var players = mock(LegacyTelegramPlayers.class);
        var newPoller = mock(PlayerTelegramPoller.class);
        var http = mock(RestTemplate.class);
        var player = new LegacyTelegramPlayers.Player(99L, "Fixture", "fixture@example.test");
        when(players.findByUsername("fixture")).thenReturn(Optional.of(player));
        when(http.getForObject(anyString(), eq(Map.class))).thenReturn(Map.of("ok", true, "result", List.of(
                Map.of("update_id", 1, "message", Map.of("text", "/start", "from", Map.of("username", "fixture"),
                        "chat", Map.of("id", 999L))))));
        new TelegramBotPoller(oldConfig, config, newPoller, access, players, http).pollUpdates();
        verify(newPoller).poll();
        verify(players).updateChat(99L, 999L);
    }
}
