package com.padle.core.padelcoreservice.service;

import com.padle.core.application.registration.PlayerEventOverview;
import com.padle.core.web.player.PlayerEventActions;
import com.padle.core.web.player.PlayerEventOverviewReader;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class PlayerEventsAdapter implements PlayerEventOverviewReader, PlayerEventActions {
    private final AccountService accounts;
    private final PlayerEventsService events;

    @Override
    public PlayerEventOverview forCurrentPlayer(Authentication authentication) {
        return events.overview(accounts.player(authentication).id());
    }

    @Override
    public void withdraw(Authentication authentication, long registrationId, long version) {
        events.withdraw(accounts.player(authentication).id(), registrationId, version);
    }

    @Override
    public void changeContactVisibility(Authentication authentication, long registrationId, long version,
                                        boolean shareContacts) {
        events.changeContactVisibility(accounts.player(authentication).id(), registrationId, version, shareContacts);
    }
}
