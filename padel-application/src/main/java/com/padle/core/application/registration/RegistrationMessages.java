package com.padle.core.application.registration;

import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.tournament.TournamentType;

public interface RegistrationMessages {
    void requireLevel(TournamentType type, Nivel category, Nivel playerLevel);
    String message(String key);
}
