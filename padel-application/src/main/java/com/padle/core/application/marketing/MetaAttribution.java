package com.padle.core.application.marketing;

import java.util.UUID;

public interface MetaAttribution {
    boolean isActive(UUID visitorId);

    // Блокировка строки действует до завершения транзакции захвата.
    boolean registerAndLock(UUID visitorId);

    String recordVisit(UUID visitorId, String touch, String fbc, String fbp);

    void revoke(UUID visitorId);

    void expire();
}
