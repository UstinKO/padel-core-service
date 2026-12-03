package com.padle.core.application.telegram;

import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.Nivel;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

public interface TelegramAudienceData {
    record Player(long id, String name, Nivel category, Locale locale, boolean active, boolean guest) {}
    record Registration(long id, Player player, Optional<Player> partner, boolean active, boolean cancelled,
                        boolean confirmed, boolean waitlist, boolean pairableSolo, boolean needsReplacement,
                        RegistrationStatus status, Modalidad modalidad) {}
    List<Player> players();
    List<Registration> registrations(long tournamentId);
    Optional<String> tournamentName(long tournamentId);
}
