package com.padle.core.application.identity;

import com.padle.core.application.tournament.Nivel;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface PlayerSidePreferences {

    List<Participant> roster(long tournamentId);

    Optional<State> lockActive(long playerId);

    void save(long playerId, State state);

    record Participant(Long playerId, Nivel level, PlayingSide playingSide) {}

    record State(PlayingSide playingSide, Nivel nivelJugador, Instant promptAfter) {}
}
