package com.padle.core.padelcoreservice.service;

import com.padle.core.application.identity.PlayingPreferences;
import com.padle.core.padelcoreservice.exception.AccountException;
import com.padle.core.padelcoreservice.mapper.PlayingSideMapper;
import com.padle.core.padelcoreservice.util.SecurityUtils;
import com.padle.core.web.player.PlayingSideDtos;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class PlayingSideService {
    private final PlayingPreferences preferences;
    private final PlayingSideMapper mapper;

    public PlayingSideDtos.State visit(Authentication authentication) {
        try {
            var visit = preferences.visit(playerId(authentication));
            return mapper.state(visit.player(), visit.ask());
        } catch (PlayingPreferences.MissingProfile failure) {
            throw sessionRequired();
        }
    }

    public PlayingSideDtos.State answer(Authentication authentication, PlayingSideDtos.Answer answer) {
        try {
            return mapper.state(preferences.answer(playerId(authentication), answer.playingSide(), answer.nivelJugador()), false);
        } catch (PlayingPreferences.MissingProfile failure) {
            throw sessionRequired();
        } catch (PlayingPreferences.InvalidAnswer failure) {
            throw new AccountException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_FIELD", "playingSide");
        }
    }

    public void defer(Authentication authentication) {
        try {
            preferences.defer(playerId(authentication));
        } catch (PlayingPreferences.MissingProfile failure) {
            throw sessionRequired();
        }
    }

    private static AccountException sessionRequired() {
        return new AccountException(HttpStatus.UNAUTHORIZED, "SESSION_REQUIRED");
    }

    private long playerId(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            throw sessionRequired();
        }
        return SecurityUtils.playerPrincipal(authentication.getPrincipal())
                .orElseThrow(() -> new AccountException(HttpStatus.FORBIDDEN, "PLAYER_REQUIRED")).getId();
    }

}
