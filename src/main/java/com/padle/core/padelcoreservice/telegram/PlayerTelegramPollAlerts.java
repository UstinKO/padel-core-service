package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.telegram.PlayerTelegramPolling;
import com.padle.core.padelcoreservice.logging.AlertSeverity;
import com.padle.core.padelcoreservice.logging.StructuredAlert;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class PlayerTelegramPollAlerts implements PlayerTelegramPolling.Incidents {
    private static final Logger log = LoggerFactory.getLogger(PlayerTelegramPollAlerts.class);

    @Override
    public void open(String reason, long consecutiveFailures) {
        StructuredAlert.of(AlertSeverity.APPLICATION_ERROR, "Сбой опроса игрового бота", "PLAYER_TELEGRAM_POLL_FAILED")
                .field("Причина", reason).field("Неудачных попыток подряд", consecutiveFailures).warn(log);
    }

    @Override
    public void recover(long consecutiveFailures) {
        StructuredAlert.of(AlertSeverity.RECOVERY, "Опрос игрового бота восстановлен", "PLAYER_TELEGRAM_POLL_RECOVERED")
                .field("Неудачных попыток подряд", consecutiveFailures).warn(log);
    }
}
