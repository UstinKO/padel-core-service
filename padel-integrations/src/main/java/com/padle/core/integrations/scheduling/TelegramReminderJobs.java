package com.padle.core.integrations.scheduling;

import org.springframework.scheduling.annotation.Scheduled;

public class TelegramReminderJobs {
    private final Runnable sendTomorrowReminders;
    private final Runnable flushErrorAlerts;
    private final Runnable sendDailyAttackSummary;

    public TelegramReminderJobs(Runnable sendTomorrowReminders,
            Runnable flushErrorAlerts,
            Runnable sendDailyAttackSummary) {
        this.sendTomorrowReminders = sendTomorrowReminders;
        this.flushErrorAlerts = flushErrorAlerts;
        this.sendDailyAttackSummary = sendDailyAttackSummary;
    }

    @Scheduled(cron = "0 0/30 * * * *")
    public void sendTomorrowReminders() {
        this.sendTomorrowReminders.run();
    }

    @Scheduled(fixedDelay = 30_000)
    public void flushErrorAlerts() {
        this.flushErrorAlerts.run();
    }

    @Scheduled(cron = "0 55 2 * * *")
    public void sendDailyAttackSummary() {
        this.sendDailyAttackSummary.run();
    }
}
