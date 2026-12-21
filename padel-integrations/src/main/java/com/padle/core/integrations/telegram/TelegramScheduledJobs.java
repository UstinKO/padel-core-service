package com.padle.core.integrations.telegram;

import org.springframework.scheduling.annotation.Scheduled;

public class TelegramScheduledJobs {
    private final Runnable polling;
    private final Runnable reminders;
    private final Runnable summary;

    public TelegramScheduledJobs(Runnable polling, Runnable reminders, Runnable summary) {
        this.polling = polling;
        this.reminders = reminders;
        this.summary = summary;
    }

    @Scheduled(fixedDelay = 5_000)
    public void poll() {
        polling.run();
    }

    @Scheduled(fixedDelay = 60_000)
    public void prepareReminders() {
        reminders.run();
    }

    @Scheduled(cron = "${telegram.players.summary-cron:0 0 10 * * *}", zone = "America/Argentina/Buenos_Aires")
    public void sendSummary() {
        summary.run();
    }
}
