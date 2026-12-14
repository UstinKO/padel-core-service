package com.padle.core.web.player;

import com.padle.core.application.registration.PlayerEventOverview;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@PreAuthorize("hasRole('PLAYER')")
public class PlayerEventOverviewController {
    private final PlayerEventOverviewReader overview;

    public PlayerEventOverviewController(PlayerEventOverviewReader overview) {
        this.overview = overview;
    }

    @GetMapping("/api/players/me/events")
    public ResponseEntity<PlayerEventOverview> overview(Authentication authentication) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(overview.forCurrentPlayer(authentication));
    }
}
