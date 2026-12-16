package com.padle.core.padelcoreservice.metrics;

import com.padle.core.padelcoreservice.annotation.Counted;
import com.padle.core.padelcoreservice.annotation.Timed;
import com.padle.core.web.admin.EmailMetricsRead;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class AdminEmailMetricsAdapter implements EmailMetricsRead {
    private final EmailMetricsService emailMetrics;

    @Override
    @Timed(name = "admin.email.stats.time", description = "Time to get email stats")
    @Counted(name = "admin.email.stats.access", description = "Email stats access count")
    public ResponseEntity<Snapshot> statistics() {
        log.info("Fetching email statistics");
        return ResponseEntity.ok(emailMetrics.getEmailStats());
    }

    @Override
    @Timed(name = "admin.email.daily.count.time")
    public ResponseEntity<Snapshot> dailyCount() {
        return ResponseEntity.ok(new Snapshot(emailMetrics.getDailyEmailCount(), emailMetrics.getDailyLimit(),
                emailMetrics.getDailyLimit() - emailMetrics.getDailyEmailCount(), emailMetrics.getUsagePercentage()));
    }
}
