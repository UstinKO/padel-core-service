package com.padle.core.application.telegram;

public interface PlayerTelegramPolling {
    void poll();

    interface UpdateHandler {
        void handle(PlayerTelegramApi.Update update);
    }

    interface Incidents {
        void open(String reason, long consecutiveFailures);
        void recover(long consecutiveFailures);
    }
}
