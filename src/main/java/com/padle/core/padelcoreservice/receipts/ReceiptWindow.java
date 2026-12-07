package com.padle.core.padelcoreservice.receipts;

import com.padle.core.padelcoreservice.service.calendar.EventSchedule;
import com.padle.core.persistence.tournament.Tournament;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;

public final class ReceiptWindow {
    private static final Duration DEFAULT_DURATION = Duration.ofHours(4);
    private static final Duration AFTER_EVENT = Duration.ofHours(2);

    private ReceiptWindow() {}

    public static Optional<Instant> deadline(Tournament event) {
        if (event.getFechaInicio() == null || event.getHoraInicio() == null) return Optional.empty();
        return deadline(event.getFechaInicio().atTime(event.getHoraInicio()), event.getTimeZone(),
                event.getDurationMinutes(), event.getDuracion());
    }

    static Optional<Instant> deadline(LocalDateTime local, String zone, Integer minutes, String description) {
        try {
            var start = EventSchedule.start(local.toLocalDate(), local.toLocalTime(), zone);
            var duration = EventSchedule.duration(minutes, description).orElse(DEFAULT_DURATION);
            return Optional.of(start.toInstant().plus(duration).plus(AFTER_EVENT));
        } catch (DateTimeException | IllegalArgumentException | ArithmeticException exception) {
            return Optional.empty();
        }
    }

    public static boolean isOpen(Tournament event, Instant now) {
        return deadline(event).filter(end -> !now.isAfter(end)).isPresent();
    }
}
