package com.padle.core.web.admin;

import org.springframework.http.ResponseEntity;

public interface EmailMetricsRead {
    ResponseEntity<Snapshot> statistics();

    ResponseEntity<Snapshot> dailyCount();

    record Snapshot(int dailyCount, int dailyLimit, int remainingQuota, double usagePercentage) {
    }
}
