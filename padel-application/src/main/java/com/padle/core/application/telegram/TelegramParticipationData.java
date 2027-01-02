package com.padle.core.application.telegram;

import com.padle.core.application.tournament.TournamentStatus;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

public interface TelegramParticipationData {
    record Event(long id, String name, Long clubId, LocalDateTime start, String timeZone,
                 boolean active, boolean test, TournamentStatus status, boolean individualClinic, boolean pairEvent) {
        public Instant startsAt() { return start.atZone(ZoneId.of(timeZone)).toInstant(); }
        public boolean upcoming() {
            return active && !test && switch (status) {
                case REGISTRO_ABIERTO, PUBLICADO, CERRADO -> startsAt().isAfter(Instant.now());
                default -> false;
            };
        }
    }
    record Player(long id, String name, Locale locale, boolean active, boolean guest) {}
    record Registration(long id, long version, Player player, Long bookedBy, boolean active, boolean confirmed, Event event) {}

    Optional<Event> event(long id);
    Optional<Event> lockEvent(long id);
    Optional<Player> player(long id);
    Optional<Registration> registration(long id);
    List<Registration> registrations(long tournamentId);
}
