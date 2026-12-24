package com.padle.core.integrations.telegram;

import com.padle.core.application.telegram.PlayerTelegramBookingJourney;
import com.padle.core.application.telegram.PlayerTelegramBookingJourney.Observation;
import com.padle.core.application.telegram.PlayerTelegramBookingJourney.Reason;
import com.padle.core.application.telegram.PlayerTelegramBookingJourney.Step;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;

public class PlayerTelegramBookingTracking {
    private static final Logger log = LoggerFactory.getLogger(PlayerTelegramBookingTracking.class);
    private final PlayerTelegramBookingJourney journey;

    public PlayerTelegramBookingTracking(PlayerTelegramBookingJourney journey) {
        this.journey = journey;
    }

    public void observe(String actionKey, long playerId, Step step, Reason reason) {
        try {
            journey.observe(new Observation(hash(actionKey), playerId, step, reason));
        } catch (DataAccessException exception) {
            // Сбой независимого наблюдения не препятствует работе прежнего меню.
            log.warn("Не удалось сохранить шаг записи через Telegram: {}", exception.getClass().getSimpleName());
        }
    }

    private String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("Недоступен SHA-256", exception);
        }
    }
}
