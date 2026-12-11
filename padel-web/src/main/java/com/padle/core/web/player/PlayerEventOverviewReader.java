package com.padle.core.web.player;

import com.padle.core.application.registration.PlayerEventOverview;
import org.springframework.security.core.Authentication;

public interface PlayerEventOverviewReader {
    PlayerEventOverview forCurrentPlayer(Authentication authentication);
}
