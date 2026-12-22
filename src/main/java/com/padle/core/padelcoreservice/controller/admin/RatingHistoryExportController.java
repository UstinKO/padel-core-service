package com.padle.core.padelcoreservice.controller.admin;

import com.padle.core.padelcoreservice.preview.PilotEloRefresh;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.Optional;

@RestController
public class RatingHistoryExportController {
    private final Optional<PilotEloRefresh> refresh;

    public RatingHistoryExportController(Optional<PilotEloRefresh> refresh) {
        this.refresh = refresh;
    }

    @GetMapping("/admin/export/rating-history")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<byte[]> download() throws IOException {
        if (refresh.isEmpty()) {
            return ResponseEntity.status(503).cacheControl(CacheControl.noStore()).build();
        }
        var disposition = ContentDisposition.attachment().filename("1padel-rating-history.zip").build();
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("application/zip"))
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .body(refresh.orElseThrow().exportHistoricalInputs());
    }
}
