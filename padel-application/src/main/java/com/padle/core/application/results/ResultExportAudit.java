package com.padle.core.application.results;

public interface ResultExportAudit {

    record Entry(String actor, long tournamentId, ResultExportFormat format, boolean contacts,
                 int participantCount, int matchCount) {}

    void record(Entry entry);
}
