package com.padle.core.padelcoreservice.receipts;

import com.padle.core.padelcoreservice.service.calendar.EventSchedule;
import com.padle.core.persistence.tournament.Tournament;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

public final class ReceiptWindow {
    private static final Duration DEFAULT_DURATION = Duration.ofHours(4);
    private static final Duration AFTER_EVENT = Duration.ofHours(2);

    private ReceiptWindow() {}

    public static Optional<Instant> deadline(Tournament event) {
        if (event.getFechaInicio() == null || event.getHoraInicio() == null) return Optional.empty();
        try {
            var start = EventSchedule.start(event.getFechaInicio(), event.getHoraInicio(), event.getTimeZone());
            var duration = EventSchedule.duration(event.getDurationMinutes(), event.getDuracion()).orElse(DEFAULT_DURATION);
            return Optional.of(start.toInstant().plus(duration).plus(AFTER_EVENT));
        } catch (DateTimeException | IllegalArgumentException | ArithmeticException exception) {
            return Optional.empty();
        }
    }

    public static boolean isOpen(Tournament event, Instant now) {
        return deadline(event).filter(end -> !now.isAfter(end)).isPresent();
    }
}
