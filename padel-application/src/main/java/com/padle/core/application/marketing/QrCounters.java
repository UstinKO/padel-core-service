package com.padle.core.application.marketing;

import java.time.LocalDate;
import java.util.List;

public interface QrCounters {
    record Day(LocalDate date, long site, long telegram) {}

    void increment(LocalDate date, String source, String destination);

    List<Day> findDays(LocalDate from, LocalDate to, String source);
}
