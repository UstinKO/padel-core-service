package com.padle.core.web.marketing;

import java.time.LocalDate;

public interface RebyQrActions {
    void recordClick(String destination);

    QrStats stats(LocalDate from, LocalDate to);

    QrSummary summary(LocalDate from, LocalDate to, String source);
}
