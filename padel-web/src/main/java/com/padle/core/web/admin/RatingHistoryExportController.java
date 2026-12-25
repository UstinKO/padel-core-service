package com.padle.core.web.admin;

import com.padle.core.application.admin.RatingHistoryExport;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.Optional;

@RestController
public class RatingHistoryExportController {
    private final Optional<RatingHistoryExport> refresh;

    public RatingHistoryExportController(Optional<RatingHistoryExport> refresh) {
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

    @PostMapping(value = "/admin/import/rating-history", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<RatingHistoryExport.ImportResult> upload(@RequestParam MultipartFile file,
            @RequestParam(defaultValue = "false") boolean apply, Authentication authentication) throws IOException {
        if (refresh.isEmpty()) {
            return ResponseEntity.status(503).cacheControl(CacheControl.noStore()).build();
        }
        if (file.getSize() > 1_000_000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        try {
            return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                    .body(refresh.orElseThrow().importHistoricalEvent(file.getBytes(), apply, authentication.getName()));
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Некорректный или повторный архивный турнир");
        }
    }
}
