package com.padle.core.application.marketing;

import java.time.LocalDate;

public interface RegistrationSourceReports {
    record Filter(LocalDate from, LocalDate to, String model, String source, String placement,
                         String medium, String campaign, String content, String term,
                         Long tournamentId, Long clubId, int page, int pageSize) { }

    interface Labels {
        String openCourt();
        String clinic();
    }

    class InvalidFilter extends RuntimeException {
        public InvalidFilter() { super("invalid_attribution_filter"); }
    }

    RegistrationSourceReport report(Filter filter);
}
