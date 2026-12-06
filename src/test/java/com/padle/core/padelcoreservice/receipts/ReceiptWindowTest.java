package com.padle.core.padelcoreservice.receipts;

import com.padle.core.persistence.tournament.Tournament;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThat;

class ReceiptWindowTest {
    private Tournament event() {
        return Tournament.builder().fechaInicio(LocalDate.of(2026, 12, 6)).horaInicio(LocalTime.of(13, 0))
                .timeZone("America/Argentina/Buenos_Aires").build();
    }

    @Test void receiptRemainsAvailableBeforeDuringAndForTwoHoursAfterEventWithInclusiveBoundary() {
        var event = event();
        event.setDurationMinutes(120);
        var end = Instant.parse("2026-12-06T20:00:00Z");
        assertThat(ReceiptWindow.deadline(event)).contains(end);
        for (var now : new Instant[]{Instant.parse("2026-12-05T00:00:00Z"), Instant.parse("2026-12-06T17:00:00Z"),
                Instant.parse("2026-12-06T19:59:59Z"), end}) {
            assertThat(ReceiptWindow.isOpen(event, now)).isTrue();
        }
        assertThat(ReceiptWindow.isOpen(event, end.plusNanos(1))).isFalse();
    }

    @ParameterizedTest
    @CsvSource({"3-5 horas,2026-12-06T23:00:00Z", "1.5 horas,2026-12-06T19:30:00Z",
            "90 мин,2026-12-06T19:30:00Z", "unknown,2026-12-06T22:00:00Z", "'',2026-12-06T22:00:00Z"})
    void durationUsesSharedParserAndFourHourFallback(String duration, Instant expected) {
        var event = event();
        event.setDuracion(duration);
        assertThat(ReceiptWindow.deadline(event)).contains(expected);
    }

    @Test void explicitMinutesOverrideTextAndMissingDurationUsesFourHoursPlusTwo() {
        var event = event();
        assertThat(ReceiptWindow.deadline(event)).contains(Instant.parse("2026-12-06T22:00:00Z"));
        event.setDurationMinutes(60);
        event.setDuracion("3-5 horas");
        assertThat(ReceiptWindow.deadline(event)).contains(Instant.parse("2026-12-06T19:00:00Z"));
    }

    @Test void eventZoneMidnightAndDaylightSavingUseActualElapsedHours() {
        var event = event();
        event.setHoraInicio(LocalTime.of(23, 30));
        event.setDurationMinutes(120);
        assertThat(ReceiptWindow.deadline(event)).contains(Instant.parse("2026-12-07T06:30:00Z"));
        event.setFechaInicio(LocalDate.of(2026, 3, 8));
        event.setHoraInicio(LocalTime.of(1, 30));
        event.setTimeZone("America/New_York");
        event.setDurationMinutes(180);
        assertThat(ReceiptWindow.deadline(event)).contains(Instant.parse("2026-03-08T11:30:00Z"));
    }

    @Test void invalidOrAmbiguousStartCannotInventAnUploadDeadline() {
        var event = event();
        event.setTimeZone("bad-zone");
        assertThat(ReceiptWindow.deadline(event)).isEmpty();
        event.setTimeZone("America/New_York");
        event.setFechaInicio(LocalDate.of(2026, 11, 1));
        event.setHoraInicio(LocalTime.of(1, 30));
        assertThat(ReceiptWindow.deadline(event)).isEmpty();
        event.setFechaInicio(null);
        assertThat(ReceiptWindow.isOpen(event, Instant.now())).isFalse();
    }
}
