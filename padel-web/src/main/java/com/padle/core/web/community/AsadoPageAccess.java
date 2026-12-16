package com.padle.core.web.community;

import org.springframework.security.core.Authentication;

import java.time.LocalDate;

public interface AsadoPageAccess {
    Participant participant(Authentication authentication);

    Event admin(Authentication authentication);

    record Participant(String playerName, String telegram, Event event) {}

    record Event(Long id, LocalDate fechaInicio, String clubNombre) {}
}
