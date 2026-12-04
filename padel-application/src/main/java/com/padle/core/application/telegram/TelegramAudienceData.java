package com.padle.core.application.telegram;

import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.tournament.TournamentStatus;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

public interface TelegramAudienceData {
    record Player(long id, String name, Nivel category, Locale locale, boolean active, boolean guest) {}
    record Event(boolean active, boolean test, TournamentStatus status) {}
    record Registration(long id, Player player, Optional<Player> partner, boolean active, boolean cancelled,
                        boolean confirmed, boolean waitlist, boolean pairableSolo, boolean needsReplacement,
                        RegistrationStatus status, Modalidad modalidad) {}
    List<Player> players();
    Optional<Player> player(long playerId);
    List<Registration> registrations(long tournamentId);
    boolean hasCurrentRegistration(long tournamentId, long playerId);
    Optional<Event> event(long tournamentId);
    Optional<String> tournamentName(long tournamentId);
}
