package com.padle.core.web.admin;

import com.padle.core.web.admin.EmailMetricsRead.Snapshot;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin")
public class AdminMetricsController {
    private final EmailMetricsRead emailMetrics;

    public AdminMetricsController(EmailMetricsRead emailMetrics) {
        this.emailMetrics = emailMetrics;
    }

    @GetMapping("/email-stats")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ORGANIZER')")
    public ResponseEntity<Snapshot> getEmailStats() {
        return emailMetrics.statistics();
    }

    @GetMapping("/email-daily-count")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ORGANIZER')")
    public ResponseEntity<Snapshot> getDailyEmailCount() {
        return emailMetrics.dailyCount();
    }
}
