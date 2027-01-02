package com.padle.core.application.marketing;

import java.lang.System.Logger.Level;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class QrStatsService implements RebyQrActions {
    private static final System.Logger LOG = System.getLogger(QrStatsService.class.getName());
    private static final ZoneId ZONE = ZoneId.of("America/Argentina/Buenos_Aires");
    private final QrCounters repository;

    // Один атомарный SQL выполняется без внешней транзакции: ошибка счётчика
    // не должна откатывать или блокировать пользовательское перенаправление.
    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void recordClick(String destination) {
        try {
            repository.increment(businessDate(Instant.now()), "reby", destination);
        } catch (QrCounters.WriteFailure ex) {
            LOG.log(Level.ERROR, "Не удалось сохранить QR-переход Reby: " + destination, ex);
        }
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void recordLanding(String source) {
        if (!QrLandingPolicy.SOURCES.contains(source)) {
            throw new RebyQrActions.InvalidPeriod();
        }
        try {
            repository.increment(businessDate(Instant.now()), source, "site");
        } catch (QrCounters.WriteFailure ex) {
            LOG.log(Level.ERROR, "Не удалось сохранить QR-переход: " + source, ex);
        }
    }

    @Override
    public QrSummary summary(LocalDate from, LocalDate to, String source) {
        List<String> sources = "all".equals(source) ? QrLandingPolicy.REPORT_SOURCES : List.of(source);
        if (!QrLandingPolicy.REPORT_SOURCES.containsAll(sources)) {
            throw new RebyQrActions.InvalidPeriod();
        }
        var period = period(from, to);
        var reports = sources.stream().map(value -> {
            var days = toDays(repository.findDays(period.from(), period.to(), value));
            return aggregate(value, period, days);
        }).toList();
        return new QrSummary(period.from(), period.to(), reports);
    }

    private List<QrStats.Day> toDays(List<QrCounters.Day> days) {
        return days.stream().map(day -> new QrStats.Day(day.date(), day.site(), day.telegram())).toList();
    }

    private QrStats aggregate(String source, Period period, List<QrStats.Day> days) {
        return new QrStats(source, period.from(), period.to(),
                days.stream().mapToLong(QrStats.Day::site).sum(),
                days.stream().mapToLong(QrStats.Day::telegram).sum(), days);
    }

    private record Period(LocalDate from, LocalDate to) {}

    public static LocalDate businessDate(Instant instant) {
        return LocalDate.ofInstant(instant, ZONE);
    }

    @Override
    public QrStats stats(LocalDate from, LocalDate to) {
        var period = period(from, to);
        return aggregate("reby", period, toDays(repository.findDays(period.from(), period.to(), "reby")));
    }

    private Period period(LocalDate from, LocalDate to) {
        LocalDate today = businessDate(Instant.now());
        LocalDate start = Optional.ofNullable(from).orElse(today.withDayOfMonth(1));
        LocalDate end = Optional.ofNullable(to).orElse(today.withDayOfMonth(today.lengthOfMonth()));
        if (end.isBefore(start) || ChronoUnit.DAYS.between(start, end) >= 366) {
            throw new RebyQrActions.InvalidPeriod();
        }
        return new Period(start, end);
    }
}
