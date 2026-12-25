package com.padle.core.web.admin;

import com.padle.core.application.admin.MarketingCsv;

import com.padle.core.padelcoreservice.model.Owner;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class MarketingReportController {
    private final AdminTournamentAccess access;
    private final MarketingCsv report;

    @GetMapping("/admin/marketing/export.csv")
    public ResponseEntity<String> export(@RequestParam long tournamentId, @AuthenticationPrincipal Owner owner) {
        access.assertCanManageTournament(owner, tournamentId);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_TYPE, "text/csv; charset=UTF-8")
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=marketing.csv")
                .body(report.export(tournamentId));
    }
}
