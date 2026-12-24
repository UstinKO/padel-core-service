package com.padle.core.application.marketing;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record RegistrationSourceReport(LocalDate from, LocalDate to, Instant asOf, String model,
                                       int page, int pageSize, long totalGroups, SourceReportReader.Counts totals,
                                       long measuredParticipants, long measuredFirstRegistrations, long measuredPairs, List<SourceReportReader.Row> rows) {
}
