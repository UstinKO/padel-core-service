package com.padle.core.integrations.email;

public interface EmailDeliveryMetrics {
    void recordEmailAttempt(String emailType);
    void recordEmailSent(String emailType);
    void recordEmailError(String emailType, String errorType);
    void recordEmailRejected(String emailType, String reason);
    boolean isDailyLimitReached(int limit);
}
