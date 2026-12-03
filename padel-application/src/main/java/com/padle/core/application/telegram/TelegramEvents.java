package com.padle.core.application.telegram;

import com.padle.core.application.tournament.TournamentStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collection;
import java.util.List;

public interface TelegramEvents {
    record Event(long id, LocalDateTime start, String timeZone, boolean active, boolean test,
                 TournamentStatus status) {
        public Instant startsAt() { return start.atZone(ZoneId.of(timeZone)).toInstant(); }
        public boolean upcoming() {
            return active && !test && switch (status) {
                case REGISTRO_ABIERTO, PUBLICADO, CERRADO -> startsAt().isAfter(Instant.now());
                default -> false;
            };
        }
    }

    List<Event> activeOn(Collection<LocalDate> dates);
}
