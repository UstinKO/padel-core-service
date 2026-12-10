package com.padle.core.padelcoreservice.dto.calendar;

import com.padle.core.application.registration.RegistrationStatus;

import java.util.List;

public record PersonalCalendarResponse(Long playerId, List<Participation> registrations) {
    public PersonalCalendarResponse {
        registrations = List.copyOf(registrations);
    }

    public record Participation(Long eventId, RegistrationStatus status) {}
}
