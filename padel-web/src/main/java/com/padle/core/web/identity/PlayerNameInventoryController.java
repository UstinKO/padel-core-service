package com.padle.core.web.identity;

import com.padle.core.application.identity.PlayerNameInventory;
import com.padle.core.application.identity.PlayerNameInventoryReport;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

@RestController
@RequiredArgsConstructor
public class PlayerNameInventoryController {
    private final PlayerNameInventory inventory;

    @GetMapping(value = "/api/admin/players/name-inventory", produces = "application/json")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<PlayerNameInventoryReport.Report> report() {
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=player-name-inventory.json")
                .header("X-Robots-Tag", "noindex, noarchive")
                .body(PlayerNameInventoryReport.prepare(inventory.read(), Instant.now()));
    }
}
