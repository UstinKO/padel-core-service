package com.padle.core.application.identity;

import com.padle.core.application.identity.PlayerSidePreferences;
import com.padle.core.application.identity.PlayerSidePreferences.State;
import com.padle.core.application.tournament.Nivel;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;
import java.time.Duration;
import java.time.Instant;

@RequiredArgsConstructor
@Transactional
public class PlayingPreferences {
    public record Visit(State player, boolean ask) {}

    public static final class MissingProfile extends RuntimeException {}
    public static final class InvalidAnswer extends RuntimeException {}

    private static final Duration PROMPT_DELAY = Duration.ofHours(24);

    private final PlayerSidePreferences players;

    public Visit visit(long id) {
        var player = locked(id);
        Instant now = Instant.now();
        boolean ask = player.playingSide() == null && (player.promptAfter() == null
                || !player.promptAfter().isAfter(now));
        if (ask) players.save(id, new State(null, player.nivelJugador(), now.plus(PROMPT_DELAY)));
        return new Visit(player, ask);
    }

    public State answer(long id, PlayingSide side, Nivel selectedLevel) {
        var player = locked(id);
        if (side == null || (selectedLevel != null && !Nivel.isPlayerLevel(selectedLevel))) {
            throw new InvalidAnswer();
        }
        var level = selectedLevel == null ? player.nivelJugador() : selectedLevel;
        var state = new State(side, level, null);
        players.save(id, state);
        return state;
    }

    public void defer(long id) {
        var player = locked(id);
        if (player.playingSide() == null) {
            players.save(id, new State(null, player.nivelJugador(), Instant.now().plus(PROMPT_DELAY)));
        }
    }

    private State locked(long playerId) {
        return players.lockActive(playerId)
                .orElseThrow(MissingProfile::new);
    }
}
