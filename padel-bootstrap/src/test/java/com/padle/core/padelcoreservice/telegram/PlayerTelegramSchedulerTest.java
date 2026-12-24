package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.clubs.InternalClubReadPort;
import com.padle.core.application.telegram.LegacyTelegramReminders;
import com.padle.core.application.telegram.PlayerTelegramAccess;
import com.padle.core.application.telegram.PlayerTelegramLinks;
import com.padle.core.application.telegram.PlayerTelegramScheduler;
import com.padle.core.application.telegram.TelegramEvents;
import com.padle.core.application.telegram.TelegramNotifications;
import com.padle.core.application.telegram.TelegramOrganizerSummary;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.integrations.telegram.TelegramReminderScheduler;
import com.padle.core.integrations.telegram.TelegramService;
import com.padle.core.padelcoreservice.config.PlayerTelegramProperties;
import com.padle.core.padelcoreservice.service.TelegramParticipationCoordinator;
import java.time.*;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.*;

class PlayerTelegramSchedulerTest {
    private final PlayerTelegramLinks links = mock(PlayerTelegramLinks.class);
    private final TelegramEvents events = mock(TelegramEvents.class);
    private final TelegramParticipationCoordinator participation = mock(TelegramParticipationCoordinator.class);
    private final TelegramNotifications notifications = mock(TelegramNotifications.class);
    private PlayerTelegramScheduler scheduler(boolean automatic) {
        return new PlayerTelegramScheduler(new PlayerTelegramProperties(true, "OnePadelTestBot", automatic, 24, 3,
                null, null, false, "fixture-token", false, null, null), links, events, participation, notifications, mock(TelegramOrganizerSummary.class),
                new PlayerTelegramAccess(new PlayerTelegramProperties(true, "OnePadelTestBot", automatic, 24, 3,
                        null, null, false, "fixture-token", false, null, null)));
    }
    private TelegramEvents.Event scheduledEvent(int hours, TournamentStatus status) {
        var start = Instant.now().plusSeconds(hours * 3600L).atZone(ZoneId.of("America/Argentina/Buenos_Aires"));
        return new TelegramEvents.Event(42L, start.toLocalDateTime(), start.getZone().getId(), true, false, status);
    }
    @Test void lateRegistrationGetsOneReminderInsteadOfTwoMessages() {
        when(links.available()).thenReturn(true);
        when(events.activeOn(any())).thenReturn(List.of(scheduledEvent(2, TournamentStatus.REGISTRO_ABIERTO)));
        when(participation.prepare(42L)).thenReturn(List.of(81L));
        scheduler(true).tick();
        verify(notifications).send(81L, true);
        verifyNoMoreInteractions(notifications);
    }
    @Test void cancelledEventsAreNotSentEvenIfReturnedByRepository() {
        when(links.available()).thenReturn(true);
        when(events.activeOn(any())).thenReturn(List.of(scheduledEvent(2, TournamentStatus.CANCELADO)));
        scheduler(true).tick();
        verifyNoInteractions(participation, notifications);
    }
    @Test void manualModeDoesNotStartAnAutomaticBroadcast() {
        when(links.available()).thenReturn(true);
        scheduler(false).tick();
        verifyNoInteractions(events, participation, notifications);
    }

    @Test void generalPlayerBotDoesNotFallBackToLegacyPersonalRemindersInManualMode() {
        var telegram = mock(TelegramService.class);
        var reminders = mock(LegacyTelegramReminders.class);
        var clubs = mock(InternalClubReadPort.class);
        var properties = new PlayerTelegramProperties(true, "OnePadelTestBot", false, 24, 3,
                null, null, false, "fixture-token", false, null, null);
        var event = new LegacyTelegramReminders.Event(42L, 10L, "Учебный турнир", LocalDate.now(), LocalTime.NOON);
        when(reminders.event(42L)).thenReturn(Optional.of(event));
        when(reminders.recipients(42L)).thenReturn(List.of(new LegacyTelegramReminders.Recipient(81L, null, 123L)));
        var legacy = new TelegramReminderScheduler(telegram, new PlayerTelegramAccess(properties), reminders, clubs, () -> 0, "http://localhost");
        legacy.sendReminderByTournamentId(42L);
        verify(telegram, never()).sendDm(anyLong(), anyString(), anyList());
    }
}
