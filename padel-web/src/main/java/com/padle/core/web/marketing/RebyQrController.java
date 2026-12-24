package com.padle.core.web.marketing;

import com.padle.core.application.marketing.QrStats;
import com.padle.core.application.marketing.QrSummary;
import com.padle.core.application.marketing.RebyQrActions;
import com.padle.core.padelcoreservice.exception.InvalidQrPeriodException;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.time.LocalDate;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class RebyQrController {
    private static final Map<String, String> TARGETS = Map.of(
            "site", "https://1-padel.com/?utm_source=reby&utm_medium=qr&utm_campaign=offline_tournaments",
            "telegram", "https://t.me/padelarg");
    private final RebyQrActions stats;

    public RebyQrController(RebyQrActions stats) {
        this.stats = stats;
    }

    @GetMapping("/qr/reby/site")
    public ResponseEntity<Void> site(HttpServletRequest request) {
        return redirect("site", request);
    }

    @GetMapping("/qr/reby/telegram")
    public ResponseEntity<Void> telegram(HttpServletRequest request) {
        return redirect("telegram", request);
    }

    private ResponseEntity<Void> redirect(String destination, HttpServletRequest request) {
        if (QrRequestPolicy.shouldCount(request.getMethod(), request.getHeader("User-Agent"),
                request.getHeader("Purpose"), request.getHeader("Sec-Purpose"))) {
            stats.recordClick(destination);
        }
        return ResponseEntity.status(HttpStatus.FOUND).cacheControl(CacheControl.noStore())
                .location(URI.create(TARGETS.get(destination))).build();
    }

    @GetMapping("/api/admin/marketing/qr-stats")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<QrStats> report(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        try {
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(stats.stats(from, to));
        } catch (RebyQrActions.InvalidPeriod failure) {
            throw new InvalidQrPeriodException();
        }
    }
    @GetMapping("/api/admin/marketing/qr-summary")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<QrSummary> summary(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "all") String source) {
        try {
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(stats.summary(from, to, source));
        } catch (RebyQrActions.InvalidPeriod failure) {
            throw new InvalidQrPeriodException();
        }
    }
}
