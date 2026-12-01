package com.padle.core.application.marketing;

import java.util.UUID;

public interface InternalAttribution {
    boolean isActiveFor(UUID visitorId, long playerId);

    void register(UUID visitorId);

    void recordTouch(UUID visitorId, String touch);

    void bind(UUID visitorId, long playerId);

    long remainingSeconds(UUID visitorId);

    void revokeVisitor(UUID visitorId);

    void revokePlayer(long playerId);

    void expire();
}
