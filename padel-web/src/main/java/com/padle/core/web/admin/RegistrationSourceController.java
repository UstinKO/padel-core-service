package com.padle.core.web.admin;

import com.padle.core.application.marketing.RegistrationSourceReport;
import com.padle.core.application.marketing.RegistrationSourceReports;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequiredArgsConstructor
public class RegistrationSourceController {
    private final RegistrationSourceReports reports;

    @GetMapping("/api/admin/marketing/registration-sources")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<RegistrationSourceReport> report(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "last_non_direct") String model,
            @RequestParam(defaultValue = "") String source, @RequestParam(defaultValue = "") String placement,
            @RequestParam(defaultValue = "") String medium, @RequestParam(defaultValue = "") String campaign,
            @RequestParam(defaultValue = "") String content, @RequestParam(defaultValue = "") String term,
            @RequestParam(required = false) Long tournamentId, @RequestParam(required = false) Long clubId,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int pageSize) {
        try {
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(reports.report(
                    new RegistrationSourceReports.Filter(from, to, model, source, placement, medium,
                            campaign, content, term, tournamentId, clubId, page, pageSize)));
        } catch (RegistrationSourceReports.InvalidFilter failure) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, failure.getMessage(), failure);
        }
    }
}
