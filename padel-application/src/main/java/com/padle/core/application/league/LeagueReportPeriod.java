package com.padle.core.application.league;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;

public record LeagueReportPeriod(Kind kind, LocalDate first, LocalDate after, YearMonth month) {
    public static final ZoneId CLUB_TIME = ZoneId.of("America/Argentina/Buenos_Aires");

    public enum Kind { WEEK, MONTH }

    public static LeagueReportPeriod week(LocalDate date) {
        var monday = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        return new LeagueReportPeriod(Kind.WEEK, monday, monday.plusWeeks(1), null);
    }

    public static LeagueReportPeriod month(YearMonth month) {
        return new LeagueReportPeriod(Kind.MONTH, firstWeek(month), firstWeek(month.plusMonths(1)), month);
    }

    private static LocalDate firstWeek(YearMonth month) {
        return month.atDay(1).with(TemporalAdjusters.nextOrSame(DayOfWeek.WEDNESDAY)).minusDays(2);
    }

    public Instant start() {
        return first.atStartOfDay(CLUB_TIME).toInstant();
    }

    public Instant end() {
        return after.atStartOfDay(CLUB_TIME).toInstant();
    }

    public Instant firstPublication() {
        return kind == Kind.WEEK ? after.minusDays(1).atTime(18,0).atZone(CLUB_TIME).toInstant() : end();
    }

    public String key() {
        return kind == Kind.WEEK ? "week:" + first : "month:" + month;
    }
}
