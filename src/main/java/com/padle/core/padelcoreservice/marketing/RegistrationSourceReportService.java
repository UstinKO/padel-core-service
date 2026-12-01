package com.padle.core.padelcoreservice.marketing;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import com.padle.core.application.marketing.SourceReportReader;
import org.springframework.stereotype.Service;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class RegistrationSourceReportService {
    private static final ZoneId ZONE = ZoneId.of("America/Argentina/Buenos_Aires");
    private final SourceReportReader reader;
    private final MessageSource messages;
    private final SourceReportMapper mapper;

    public record Filter(LocalDate from, LocalDate to, String model, String source, String placement,
                         String medium, String campaign, String content, String term,
                         Long tournamentId, Long clubId, int page, int pageSize) { }

    public RegistrationSourceReport report(Filter filter) {
        LocalDate today = LocalDate.now(ZONE);
        LocalDate from = Optional.ofNullable(filter.from()).orElse(today.withDayOfMonth(1));
        LocalDate to = Optional.ofNullable(filter.to()).orElse(today.withDayOfMonth(today.lengthOfMonth()));
        validate(filter, from, to);
        var result = reader.read(new SourceReportReader.Query(
                from.atStartOfDay(ZONE).toInstant(), to.plusDays(1).atStartOfDay(ZONE).toInstant(),
                ZoneId.systemDefault().getId(), filter.model(), Optional.ofNullable(filter.tournamentId()).orElse(0L),
                Optional.ofNullable(filter.clubId()).orElse(0L),
                messages.getMessage("admin.tournaments.form.field.type.cancha_abierta", null, LocaleContextHolder.getLocale()),
                messages.getMessage("admin.tournaments.form.field.type.padel_clinic", null, LocaleContextHolder.getLocale()),
                filter.pageSize(), (long) filter.page() * filter.pageSize(), filter.source(), filter.placement(),
                filter.medium(), filter.campaign(), filter.content(), filter.term()));
        return new RegistrationSourceReport(from, to, Instant.now(), filter.model(), filter.page(),
                filter.pageSize(), result.groups(), mapper.counts(result.totals()), result.measured(), result.measuredFirst(),
                result.measuredPairs(), result.rows().stream().map(mapper::row).toList());
    }

    private void validate(Filter filter, LocalDate from, LocalDate to) {
        if (Optional.ofNullable(filter.tournamentId()).filter(id -> id < 1).isPresent()
                || Optional.ofNullable(filter.clubId()).filter(id -> id < 1).isPresent()
                || to.isBefore(from) || ChronoUnit.DAYS.between(from, to) >= 366
                || filter.page() < 0 || filter.page() > 100000 || filter.pageSize() < 1 || filter.pageSize() > 100
                || !Set.of("first_known", "last_non_direct").contains(filter.model())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "invalid_attribution_filter");
        }
        List<String> values = List.of(filter.source(), filter.placement(), filter.medium(), filter.campaign(), filter.content(), filter.term());
        values.forEach(value -> {
            if (!value.isEmpty() && !value.matches("[A-Za-z0-9_-]{1,100}")) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "invalid_attribution_filter");
            }
        });
    }

}
