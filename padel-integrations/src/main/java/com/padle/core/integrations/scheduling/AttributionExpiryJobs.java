package com.padle.core.integrations.scheduling;

import org.springframework.scheduling.annotation.Scheduled;

public class AttributionExpiryJobs {
    private final Runnable expireMetaVisitors;
    private final Runnable expireAttributionVisitors;

    public AttributionExpiryJobs(Runnable expireMetaVisitors,
            Runnable expireAttributionVisitors) {
        this.expireMetaVisitors = expireMetaVisitors;
        this.expireAttributionVisitors = expireAttributionVisitors;
    }

    @Scheduled(fixedDelay = 86400000, initialDelay = 60000)
    public void expireMetaVisitors() {
        this.expireMetaVisitors.run();
    }

    @Scheduled(fixedDelay = 86400000, initialDelay = 120000)
    public void expireAttributionVisitors() {
        this.expireAttributionVisitors.run();
    }
}
