package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.telegram.PlayerTelegramBookingJourney;
import com.padle.core.application.telegram.PlayerTelegramBookingJourney.Observation;
import com.padle.core.application.telegram.PlayerTelegramBookingJourney.Reason;
import com.padle.core.application.telegram.PlayerTelegramBookingJourney.Step;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@Slf4j
public class PlayerTelegramBookingTracking {
    private final PlayerTelegramBookingJourney journey;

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
