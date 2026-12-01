package com.padle.core.application.marketing;

import java.time.Instant;

public interface SourceReportReader {
    record Query(Instant from, Instant until, String legacyZone, String model, long tournament, long club,
                 String openCourtTitle, String clinicTitle, int limit, long offset, String source,
                 String placement, String medium, String campaign, String content, String term) { }
    record Result(SourceReportData.Counts totals, long measured, long measuredFirst, long measuredPairs,
                  long groups, java.util.List<SourceReportData.Row> rows) { }
    Result read(Query query);
}
