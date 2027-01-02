package com.padle.core.padelcoreservice.service;

import com.padle.core.integrations.telegram.TelegramReminderScheduler;
import com.padle.core.integrations.telegram.TelegramService;
import com.padle.core.padelcoreservice.security.RateLimitFilter;
import com.padle.core.web.testtournament.TelegramTestActions;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class TelegramTestActionsAdapter implements TelegramTestActions {
    private final TelegramService transport;
    private final TelegramReminderScheduler reminders;

    public boolean isEnabled() { return transport.isEnabled(); }
    public String getChatId() { return transport.getChatId(); }
    public Integer getThreadId() { return transport.getThreadId(); }
    public void sendMessage(String text) { transport.sendMessage(text); }
    public void sendTomorrowReminders() { reminders.sendTomorrowReminders(); }
    public void flushErrorAlerts() { reminders.flushErrorAlerts(); }
    public void sendReminderByTournamentId(Long tournamentId) { reminders.sendReminderByTournamentId(tournamentId); }

    public void testAttackSummary() {
        RateLimitFilter.BLOCKED_TODAY.set(42);
        reminders.sendDailyAttackSummary();
    }
}
