package com.padle.core.application.marketing;

import java.time.Instant;
import java.util.List;

public interface SourceReportReader {
    record Query(Instant from, Instant until, String legacyZone, String model, long tournament, long club,
                 String openCourtTitle, String clinicTitle, int limit, long offset, String source,
                 String placement, String medium, String campaign, String content, String term) { }
    record Result(Counts totals, long measured, long measuredFirst, long measuredPairs,
                  long groups, List<Row> rows) { }
    record Counts(long participants, long firstRegistrations, long pairs,
                         long confirmed, long waitlist, long pending, long cancelled,
                         long firstConfirmed, long firstWaitlist, long firstPending, long firstCancelled,
                         long pairConfirmed, long pairWaitlist, long pairPending, long pairCancelled) { }
    record Row(String source, String placement, String medium, String campaign,
                      String content, String term, long tournamentId, String tournament,
                      long clubId, Counts counts) { }

    Result read(Query query);
}
