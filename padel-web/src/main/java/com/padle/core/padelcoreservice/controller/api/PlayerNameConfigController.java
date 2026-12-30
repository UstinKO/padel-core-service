package com.padle.core.padelcoreservice.controller.api;

import com.padle.core.application.identity.PlayerNamePolicy;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class PlayerNameConfigController {
    private final PlayerNamePolicy names;

    @GetMapping("/api/public/player-name-policy")
    public ResponseEntity<Policy> policy() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Policy(names.enabled()));
    }

    public record Policy(boolean latinNamesEnabled) {}
}
