package com.padle.core.web.admin;

import com.padle.core.padelcoreservice.marketing.RegistrationSourceReport;
import java.time.LocalDate;

public interface RegistrationSourceReports {
    record Filter(LocalDate from, LocalDate to, String model, String source, String placement,
                         String medium, String campaign, String content, String term,
                         Long tournamentId, Long clubId, int page, int pageSize) { }

    RegistrationSourceReport report(Filter filter);
}
