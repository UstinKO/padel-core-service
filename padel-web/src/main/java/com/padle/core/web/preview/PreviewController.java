package com.padle.core.web.preview;

import com.padle.core.application.preview.PreviewFixtures;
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
@RequestMapping("/api/internal/ui-preview")
@PreAuthorize("hasRole('SUPER_ADMIN')")
public class PreviewController {
    private final PreviewFixtures fixtures;
    private final PreviewRevision properties;
    public record Status(String environment, String revision, PreviewFixtures.Fixtures fixtures) { }

    @GetMapping
    public ResponseEntity<Status> status() {
        return response(fixtures.snapshot());
    }

    @PostMapping("/reset")
    public ResponseEntity<Status> reset() {
        return response(fixtures.reset());
    }

    private ResponseEntity<Status> response(PreviewFixtures.Fixtures snapshot) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new Status("preview", properties.revision(), snapshot));
    }
}
