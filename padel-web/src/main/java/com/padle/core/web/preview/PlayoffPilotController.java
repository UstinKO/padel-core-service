package com.padle.core.web.preview;

import com.padle.core.application.preview.PlayoffPilotFixtures;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("preview")
@RequiredArgsConstructor
@RequestMapping("/api/internal/ui-preview/playoff-pilot")
@PreAuthorize("hasRole('SUPER_ADMIN')")
public class PlayoffPilotController {
    private final PlayoffPilotFixtures fixtures;

    @GetMapping
    public ResponseEntity<PlayoffPilotFixtures.Fixtures> status() {
        return fixtures.snapshot().map(this::response).orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping
    public ResponseEntity<PlayoffPilotFixtures.Fixtures> seed() {
        return response(fixtures.seed());
    }

    @PostMapping("/reset")
    public ResponseEntity<PlayoffPilotFixtures.Fixtures> reset() {
        return response(fixtures.reset());
    }

    private ResponseEntity<PlayoffPilotFixtures.Fixtures> response(PlayoffPilotFixtures.Fixtures state) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(state);
    }
}
