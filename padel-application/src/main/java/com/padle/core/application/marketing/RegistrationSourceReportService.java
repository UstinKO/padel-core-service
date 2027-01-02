package com.padle.core.application.marketing;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class RegistrationSourceReportService implements RegistrationSourceReports {
    private static final ZoneId ZONE = ZoneId.of("America/Argentina/Buenos_Aires");
    private final SourceReportReader reader;
    private final Labels labels;

    public RegistrationSourceReport report(Filter filter) {
        LocalDate today = LocalDate.now(ZONE);
        LocalDate from = Optional.ofNullable(filter.from()).orElse(today.withDayOfMonth(1));
        LocalDate to = Optional.ofNullable(filter.to()).orElse(today.withDayOfMonth(today.lengthOfMonth()));
        validate(filter, from, to);
        var result = reader.read(new SourceReportReader.Query(
                from.atStartOfDay(ZONE).toInstant(), to.plusDays(1).atStartOfDay(ZONE).toInstant(),
                ZoneId.systemDefault().getId(), filter.model(), Optional.ofNullable(filter.tournamentId()).orElse(0L),
                Optional.ofNullable(filter.clubId()).orElse(0L),
                labels.openCourt(),
                labels.clinic(),
                filter.pageSize(), (long) filter.page() * filter.pageSize(), filter.source(), filter.placement(),
                filter.medium(), filter.campaign(), filter.content(), filter.term()));
        return new RegistrationSourceReport(from, to, Instant.now(), filter.model(), filter.page(),
                filter.pageSize(), result.groups(), result.totals(), result.measured(), result.measuredFirst(),
                result.measuredPairs(), result.rows());
    }

    private void validate(Filter filter, LocalDate from, LocalDate to) {
        if (Optional.ofNullable(filter.tournamentId()).filter(id -> id < 1).isPresent()
                || Optional.ofNullable(filter.clubId()).filter(id -> id < 1).isPresent()
                || to.isBefore(from) || ChronoUnit.DAYS.between(from, to) >= 366
                || filter.page() < 0 || filter.page() > 100000 || filter.pageSize() < 1 || filter.pageSize() > 100
                || !Set.of("first_known", "last_non_direct").contains(filter.model())) {
            throw new InvalidFilter();
        }
        List<String> values = List.of(filter.source(), filter.placement(), filter.medium(), filter.campaign(), filter.content(), filter.term());
        values.forEach(value -> {
            if (!value.isEmpty() && !value.matches("[A-Za-z0-9_-]{1,100}")) {
                throw new InvalidFilter();
            }
        });
    }

}
