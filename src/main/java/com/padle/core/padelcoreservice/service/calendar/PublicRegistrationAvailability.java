package com.padle.core.padelcoreservice.service.calendar;

import com.padle.core.application.tournament.PublicTournamentCatalog.Event;
import com.padle.core.padelcoreservice.dto.calendar.PublicCalendarFeed.Availability;
import java.time.Instant;
import java.util.Objects;

public final class PublicRegistrationAvailability {
    private PublicRegistrationAvailability() {}

    public static Availability of(Event event, Instant now) {
        var start = event.fechaInicio().atTime(event.horaInicio())
                .atZone(EventSchedule.zone(event.timeZone())).toInstant();
        if (!event.registrationOpen() || !start.isAfter(now)) {
            return Availability.CLOSED;
        }
        int capacity = Objects.requireNonNullElse(event.cupoMax(), 0);
        int occupied = Objects.requireNonNullElse(event.details().inscritosActuales(), 0);
        if (capacity <= 0) {
            return Availability.AVAILABLE;
        }
        if (occupied >= capacity) {
            return Availability.WAITLIST;
        }
        return (long) occupied * 10 >= (long) capacity * 7 ? Availability.LIMITED : Availability.AVAILABLE;
    }
}
