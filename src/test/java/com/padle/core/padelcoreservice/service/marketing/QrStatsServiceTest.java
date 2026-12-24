package com.padle.core.padelcoreservice.service.marketing;

import com.padle.core.application.marketing.QrCounters;
import com.padle.core.application.marketing.QrStatsService;
import com.padle.core.application.marketing.RebyQrActions;
import com.padle.core.web.marketing.QrRequestPolicy;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class QrStatsServiceTest {
    private final QrCounters repository = mock(QrCounters.class);
    private final QrStatsService service = new QrStatsService(repository);

    @Test
    void databaseFailureDoesNotBlockRedirect() {
        doThrow(new QrCounters.WriteFailure(new DataAccessResourceFailureException("offline")))
                .when(repository).increment(any(), eq("reby"), eq("site"));
        assertThatCode(() -> service.recordClick("site")).doesNotThrowAnyException();
    }

    @Test
    void usesBuenosAiresDateAndDefaultMonth() {
        LocalDate today = LocalDate.now(ZoneId.of("America/Argentina/Buenos_Aires"));
        service.recordClick("telegram");
        verify(repository).increment(today, "reby", "telegram");
        when(repository.findDays(any(), any(), eq("reby"))).thenReturn(List.of());
        var result = service.stats(null, null);
        assertThat(result.from()).isEqualTo(today.withDayOfMonth(1));
        assertThat(result.to()).isEqualTo(today.withDayOfMonth(today.lengthOfMonth()));
        assertThat(result.site()).isZero();
        assertThat(result.telegram()).isZero();
    }

    @Test
    void dayChangesAtMidnightBuenosAiresInsteadOfUtc() {
        assertThat(QrStatsService.businessDate(Instant.parse("2026-11-01T02:59:59Z")))
                .isEqualTo(LocalDate.of(2026, 10, 31));
        assertThat(QrStatsService.businessDate(Instant.parse("2026-11-01T03:00:00Z")))
                .isEqualTo(LocalDate.of(2026, 11, 1));
    }

    @Test
    void aggregatesIndependentDestinations() {
        LocalDate start = LocalDate.of(2026, 11, 1);
        when(repository.findDays(start, start.plusDays(1), "reby")).thenReturn(List.of(
                new QrCounters.Day(start, 3, 0), new QrCounters.Day(start.plusDays(1), 2, 7)));
        var result = service.stats(start, start.plusDays(1));
        assertThat(result.site()).isEqualTo(5);
        assertThat(result.telegram()).isEqualTo(7);
    }

    @Test
    void invalidPeriodNeverQueriesDatabase() {
        LocalDate start = LocalDate.of(2026, 11, 1);
        assertThatThrownBy(() -> service.stats(start, start.minusDays(1)))
                .isInstanceOf(RebyQrActions.InvalidPeriod.class);
        assertThatThrownBy(() -> service.stats(start, start.plusDays(366)))
                .isInstanceOf(RebyQrActions.InvalidPeriod.class);
        verifyNoInteractions(repository);
    }

    @Test
    void unavailableReportIsNotReportedAsZero() {
        when(repository.findDays(any(), any(), eq("reby"))).thenThrow(new DataAccessResourceFailureException("offline"));
        assertThatThrownBy(() -> service.stats(null, null)).isInstanceOf(DataAccessResourceFailureException.class);
    }

    @Test
    void filtersHeadCrawlerAndPrefetchButCountsTelegramInAppBrowser() {
        assertThat(QrRequestPolicy.shouldCount("GET", "Mozilla/5.0 Telegram-Android/11", null, null)).isTrue();
        assertThat(QrRequestPolicy.shouldCount("HEAD", "Mozilla/5.0", null, null)).isFalse();
        assertThat(QrRequestPolicy.shouldCount("GET", "TelegramBot", null, null)).isFalse();
        assertThat(QrRequestPolicy.shouldCount("GET", "facebookexternalhit/1.1", null, null)).isFalse();
        assertThat(QrRequestPolicy.shouldCount("GET", null, "prefetch", null)).isFalse();
        assertThat(QrRequestPolicy.shouldCount("GET", null, null, "prefetch;prerender")).isFalse();
        assertThat(QrRequestPolicy.shouldCount("GET", null, null, null)).isTrue();
    }

    @Test
    void landingFailureDoesNotBlockAndInvalidSourceNeverWrites() {
        doThrow(new QrCounters.WriteFailure(new DataAccessResourceFailureException("offline"))).when(repository)
                .increment(any(), eq("black_padel"), eq("site"));
        assertThatCode(() -> service.recordLanding("black_padel")).doesNotThrowAnyException();
        assertThatThrownBy(() -> service.recordLanding("unknown")).isInstanceOf(RebyQrActions.InvalidPeriod.class);
        verify(repository, times(1)).increment(any(), eq("black_padel"), eq("site"));
    }

    @Test
    void summaryDoesNotMaskDatabaseFailure() {
        when(repository.findDays(any(), any(), eq("black_padel")))
                .thenThrow(new DataAccessResourceFailureException("offline"));
        assertThatThrownBy(() -> service.summary(null, null, "black_padel"))
                .isInstanceOf(DataAccessResourceFailureException.class);
    }
}
