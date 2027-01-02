package com.padle.core.application.marketing;

import java.time.LocalDate;

public interface RebyQrActions {
    class InvalidPeriod extends RuntimeException { }

    void recordClick(String destination);

    QrStats stats(LocalDate from, LocalDate to);

    QrSummary summary(LocalDate from, LocalDate to, String source);
}
