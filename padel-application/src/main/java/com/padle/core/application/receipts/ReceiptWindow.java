package com.padle.core.application.receipts;

import com.padle.core.application.tournament.EventTiming;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;

public final class ReceiptWindow {
    private static final Duration DEFAULT_DURATION = Duration.ofHours(4);
    private static final Duration AFTER_EVENT = Duration.ofHours(2);

    private ReceiptWindow() {}

    public static Optional<Instant> deadline(LocalDateTime local, String zone, Integer minutes, String description) {
        if (local == null) {
            return Optional.empty();
        }
        try {
            var start = EventTiming.start(local.toLocalDate(), local.toLocalTime(), zone);
            var duration = EventTiming.duration(minutes, description).orElse(DEFAULT_DURATION);
            return Optional.of(start.toInstant().plus(duration).plus(AFTER_EVENT));
        } catch (DateTimeException | IllegalArgumentException | ArithmeticException exception) {
            return Optional.empty();
        }
    }

    public static boolean isOpen(LocalDateTime local, String zone, Integer minutes, String description, Instant now) {
        return deadline(local, zone, minutes, description).filter(end -> !now.isAfter(end)).isPresent();
    }
}
