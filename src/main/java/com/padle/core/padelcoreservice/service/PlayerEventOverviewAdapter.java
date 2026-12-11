package com.padle.core.padelcoreservice.service;

import com.padle.core.application.registration.PlayerEventOverview;
import com.padle.core.web.player.PlayerEventOverviewReader;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class PlayerEventOverviewAdapter implements PlayerEventOverviewReader {
    private final AccountService accounts;
    private final PlayerEventsService events;

    @Override
    public PlayerEventOverview forCurrentPlayer(Authentication authentication) {
        return events.overview(accounts.player(authentication).id());
    }
}
