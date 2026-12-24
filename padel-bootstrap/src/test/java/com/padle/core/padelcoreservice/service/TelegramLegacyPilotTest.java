package com.padle.core.padelcoreservice.service;

import com.padle.core.application.clubs.InternalClubReadPort;
import com.padle.core.application.telegram.LegacyTelegramPlayers;
import com.padle.core.application.telegram.LegacyTelegramReminders;
import com.padle.core.application.telegram.PlayerTelegramAccess;
import com.padle.core.application.telegram.PlayerTelegramPolling;
import com.padle.core.integrations.telegram.HttpLegacyTelegramTransport;
import com.padle.core.integrations.telegram.TelegramBotPoller;
import com.padle.core.integrations.telegram.TelegramReminderScheduler;
import com.padle.core.integrations.telegram.TelegramService;
import com.padle.core.padelcoreservice.config.PlayerTelegramProperties;
import com.padle.core.padelcoreservice.config.TelegramProperties;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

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
        new TelegramReminderScheduler(telegram, access, reminders, mock(InternalClubReadPort.class), () -> 0, "http://localhost")
                .sendReminderByTournamentId(10L);
        verify(telegram).sendDm(eq(999L), anyString(), anyList());
        verify(telegram, never()).sendDm(eq(123L), anyString(), anyList());
    }

    @Test void alertsUseTheBoundedClientAndKeepTheirThreadAndInlineKeyboard() {
        var config = new TelegramProperties();
        config.setEnabled(true);
        config.setBotToken("fixture-alert");
        config.setChatId("-501");
        config.setThreadId(91);
        var alertClient = new RestTemplate();
        var server = MockRestServiceServer.bindTo(alertClient).build();
        var pollClient = mock(RestTemplate.class);
        server.expect(requestTo("https://api.telegram.org/botfixture-alert/sendMessage"))
                .andExpect(jsonPath("$.chat_id").value("-501"))
                .andExpect(jsonPath("$.message_thread_id").value(91))
                .andExpect(jsonPath("$.text").value("<b>Fixture</b>"))
                .andExpect(jsonPath("$.parse_mode").value("HTML"))
                .andExpect(jsonPath("$.reply_markup.inline_keyboard[0][0].url").value("https://padel.example/test"))
                .andRespond(withSuccess("{\"ok\":true}", MediaType.APPLICATION_JSON));
        var transport = new HttpLegacyTelegramTransport(pollClient, alertClient);
        var telegram = new TelegramService(config, transport);
        telegram.sendMessageWithButtons("<b>Fixture</b>",
                List.of(List.of(new TelegramService.UrlButton("Open", "https://padel.example/test"))));
        server.verify();
        verifyNoInteractions(pollClient);
    }

    @Test void oldPollingContinuesAlongsideNewBotForNonPilotProfiles() {
        var oldConfig = new TelegramProperties();
        oldConfig.setEnabled(true);
        oldConfig.setBotToken("technical-fixture-token");
        var players = mock(LegacyTelegramPlayers.class);
        var newPoller = mock(PlayerTelegramPolling.class);
        var http = new RestTemplate();
        var server = MockRestServiceServer.bindTo(http).build();
        var player = new LegacyTelegramPlayers.Player(99L, "Fixture", "fixture@example.test");
        when(players.findByUsername("fixture")).thenReturn(Optional.of(player));
        server.expect(requestTo("https://api.telegram.org/bottechnical-fixture-token/getUpdates?offset=0"))
                .andRespond(withSuccess("""
                        {"ok":true,"result":[{"update_id":1,"message":{"text":"/start",
                         "from":{"username":"fixture"},"chat":{"id":999}}}]}
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://api.telegram.org/bottechnical-fixture-token/sendMessage"))
                .andExpect(jsonPath("$.chat_id").value(999))
                .andExpect(jsonPath("$.parse_mode").value("HTML"))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        var transport = new HttpLegacyTelegramTransport(http, new RestTemplate());
        new TelegramBotPoller(oldConfig, config.enabled(), newPoller, access, players, transport).pollUpdates();
        server.verify();
        verify(newPoller).poll();
        verify(players).updateChat(99L, 999L);
    }
}
