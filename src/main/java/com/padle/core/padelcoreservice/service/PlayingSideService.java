package com.padle.core.padelcoreservice.service;

import com.padle.core.padelcoreservice.dto.PlayingSideDtos;
import com.padle.core.padelcoreservice.util.SecurityUtils;
import com.padle.core.padelcoreservice.exception.AccountException;
import com.padle.core.padelcoreservice.mapper.PlayingSideMapper;
import com.padle.core.application.identity.PlayerSidePreferences;
import com.padle.core.application.identity.PlayerSidePreferences.State;
import com.padle.core.application.tournament.Nivel;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Duration;
import java.time.Instant;

@Service
@RequiredArgsConstructor
@Transactional
public class PlayingSideService {
    private static final Duration PROMPT_DELAY = Duration.ofHours(24);

    private final PlayerSidePreferences players;
    private final PlayingSideMapper mapper;

    public PlayingSideDtos.State visit(Authentication authentication) {
        long id = playerId(authentication);
        var player = locked(id);
        Instant now = Instant.now();
        boolean ask = player.playingSide() == null && (player.promptAfter() == null
                || !player.promptAfter().isAfter(now));
        if (ask) players.save(id, new State(null, player.nivelJugador(), now.plus(PROMPT_DELAY)));
        return mapper.state(player, ask);
    }

    public PlayingSideDtos.State answer(Authentication authentication, PlayingSideDtos.Answer answer) {
        long id = playerId(authentication);
        var player = locked(id);
        if (answer.playingSide() == null || (answer.nivelJugador() != null && !Nivel.isPlayerLevel(answer.nivelJugador()))) {
            throw new AccountException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_FIELD", "playingSide");
        }
        var level = answer.nivelJugador() == null ? player.nivelJugador() : answer.nivelJugador();
        var state = new State(answer.playingSide(), level, null);
        players.save(id, state);
        return mapper.state(state, false);
    }

    public void defer(Authentication authentication) {
        long id = playerId(authentication);
        var player = locked(id);
        if (player.playingSide() == null) {
            players.save(id, new State(null, player.nivelJugador(), Instant.now().plus(PROMPT_DELAY)));
        }
    }

    private long playerId(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new AccountException(HttpStatus.UNAUTHORIZED, "SESSION_REQUIRED");
        }
        return SecurityUtils.playerPrincipal(authentication.getPrincipal())
                .orElseThrow(() -> new AccountException(HttpStatus.FORBIDDEN, "PLAYER_REQUIRED")).getId();
    }

    private State locked(long playerId) {
        return players.lockActive(playerId)
                .orElseThrow(() -> new AccountException(HttpStatus.UNAUTHORIZED, "SESSION_REQUIRED"));
    }
}
