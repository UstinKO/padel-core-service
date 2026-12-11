package com.padle.core.web.player;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class PlayerProfileController {
    private final PlayerProfileReader profiles;

    public PlayerProfileController(PlayerProfileReader profiles) {
        this.profiles = profiles;
    }

    @GetMapping("/api/players/me")
    public ResponseEntity<PlayerProfileResponse> profile(Authentication authentication) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(profiles.account(authentication));
    }
}
