package com.padle.core.padelcoreservice.service.calendar;

import com.padle.core.application.tournament.EventTiming;
import com.padle.core.padelcoreservice.dto.TournamentDto;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Optional;

public final class EventSchedule {
    public static final String DEFAULT_ZONE = EventTiming.DEFAULT_ZONE;

    private EventSchedule() {}

    public static ZoneId zone(String value) {
        return EventTiming.zone(value);
    }

    public static Optional<Duration> duration(TournamentDto event) {
        return duration(event.getDurationMinutes(), event.getDuracion());
    }

    public static Optional<Duration> duration(Integer minutes, String description) {
        return EventTiming.duration(minutes, description);
    }

    public static Optional<Integer> suggestedDurationMinutes(String description) {
        return EventTiming.suggestedDurationMinutes(description);
    }

    public static ZonedDateTime start(TournamentDto event) {
        return start(event.getFechaInicio(), event.getHoraInicio(), event.getTimeZone());
    }

    public static ZonedDateTime start(LocalDate date, LocalTime time, String timeZone) {
        return EventTiming.start(date, time, timeZone);
    }
}
