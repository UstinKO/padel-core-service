package com.padle.core.web.testtournament;

public interface TelegramTestActions {
    boolean isEnabled();
    String getChatId();
    Integer getThreadId();
    void sendMessage(String text);
    void sendTomorrowReminders();
    void flushErrorAlerts();
    void sendReminderByTournamentId(Long tournamentId);
    void testAttackSummary();
}
