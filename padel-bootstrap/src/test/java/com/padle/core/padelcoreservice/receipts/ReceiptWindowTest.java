package com.padle.core.padelcoreservice.receipts;

import com.padle.core.application.receipts.ReceiptWindow;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Instant;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class ReceiptWindowTest {
    private static final LocalDateTime START = LocalDateTime.of(2026, 12, 6, 13, 0);
    private static final String ZONE = "America/Argentina/Buenos_Aires";

    @Test void receiptRemainsAvailableBeforeDuringAndForTwoHoursAfterEventWithInclusiveBoundary() {
        var end = Instant.parse("2026-12-06T20:00:00Z");
        assertThat(ReceiptWindow.deadline(START, ZONE, 120, null)).contains(end);
        for (var now : new Instant[]{Instant.parse("2026-12-05T00:00:00Z"), Instant.parse("2026-12-06T17:00:00Z"),
                Instant.parse("2026-12-06T19:59:59Z"), end}) {
            assertThat(ReceiptWindow.isOpen(START, ZONE, 120, null, now)).isTrue();
        }
        assertThat(ReceiptWindow.isOpen(START, ZONE, 120, null, end.plusNanos(1))).isFalse();
    }

    @ParameterizedTest
    @CsvSource({"3-5 horas,2026-12-06T23:00:00Z", "1.5 horas,2026-12-06T19:30:00Z",
            "90 мин,2026-12-06T19:30:00Z", "unknown,2026-12-06T22:00:00Z", "'',2026-12-06T22:00:00Z"})
    void durationUsesSharedParserAndFourHourFallback(String duration, Instant expected) {
        assertThat(ReceiptWindow.deadline(START, ZONE, null, duration)).contains(expected);
    }

    @Test void explicitMinutesOverrideTextAndMissingDurationUsesFourHoursPlusTwo() {
        assertThat(ReceiptWindow.deadline(START, ZONE, null, null)).contains(Instant.parse("2026-12-06T22:00:00Z"));
        assertThat(ReceiptWindow.deadline(START, ZONE, 60, "3-5 horas")).contains(Instant.parse("2026-12-06T19:00:00Z"));
    }

    @Test void eventZoneMidnightAndDaylightSavingUseActualElapsedHours() {
        var evening = LocalDateTime.of(2026, 12, 6, 23, 30);
        assertThat(ReceiptWindow.deadline(evening, ZONE, 120, null)).contains(Instant.parse("2026-12-07T06:30:00Z"));
        var daylightSaving = LocalDateTime.of(2026, 3, 8, 1, 30);
        assertThat(ReceiptWindow.deadline(daylightSaving, "America/New_York", 180, null))
                .contains(Instant.parse("2026-03-08T11:30:00Z"));
    }

    @Test void invalidOrAmbiguousStartCannotInventAnUploadDeadline() {
        assertThat(ReceiptWindow.deadline(START, "bad-zone", null, null)).isEmpty();
        var ambiguous = LocalDateTime.of(2026, 11, 1, 1, 30);
        assertThat(ReceiptWindow.deadline(ambiguous, "America/New_York", null, null)).isEmpty();
        assertThat(ReceiptWindow.isOpen(null, ZONE, null, null, Instant.now())).isFalse();
    }
}
