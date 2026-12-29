package com.padle.core.application.vouchers;

import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.IntStream;
import static com.padle.core.application.vouchers.VoucherAwards.*;
import static com.padle.core.application.vouchers.VoucherReminder.*;
import static com.padle.core.application.vouchers.VoucherReminder.Outcome.*;
import static org.assertj.core.api.Assertions.*;

class VoucherAwardsTest {
    private static final LocalDate DAY = LocalDate.of(2027, 1, 31);

    private Preview prepare(int count, Kind first, String value, Kind second, Basis basis) {
        var winners = IntStream.range(0, count).mapToObj(i -> new Winner("s" + i, 10L + i,
                i < count / 2 ? 1 : 2, "Alex", "es")).toList();
        var podium = new Podium(12, "C7", "C7", "Club", DAY, "UTC", 19, winners);
        return calculate(podium, new Draft(new Prize(first, basis, new BigDecimal(value), "Medalla"),
                new Prize(second, basis, new BigDecimal("150000"), ""), DAY.plusMonths(3),
                winners.stream().map(Winner::language).toList()), DAY);
    }

    @Test
    void finalAmountsRemainExact() {
        var result = prepare(4, Kind.VOUCHER, "250000", Kind.VOUCHER, Basis.TEAM);
        assertThat(result.total()).isEqualByComparingTo("400000");
        assertThat(result.lines()).extracting(Line::amount)
                .containsExactly(new BigDecimal("125000.00"), new BigDecimal("125000.00"),
                        new BigDecimal("75000.00"), new BigDecimal("75000.00"));
        assertThat(prepare(4, Kind.CASH, "250000", Kind.VOUCHER, Basis.TEAM).lines()).hasSize(2);
        assertThat(prepare(4, Kind.OTHER, "250000", Kind.NONE, Basis.TEAM).lines()).isEmpty();
        assertThat(prepare(4, Kind.VOUCHER, "100", Kind.NONE, Basis.PERSON).total()).isEqualByComparingTo("200");
        assertThat(prepare(2, Kind.VOUCHER, "100", Kind.NONE, Basis.TEAM).total()).isEqualByComparingTo("100");
    }

    @Test
    void explicitCentAndInvalidAmounts() {
        var result = prepare(4, Kind.VOUCHER, "100.01", Kind.NONE, Basis.TEAM);
        assertThat(result.lines()).extracting(Line::remainder).containsExactly(true, false);
        assertThat(result.lines()).extracting(Line::amount).containsExactly(new BigDecimal("50.01"), new BigDecimal("50.00"));
        for (String value : List.of("-1", "0", "0.01", "1.001")) {
            assertThatThrownBy(() -> prepare(4, Kind.VOUCHER, value, Kind.NONE, Basis.TEAM)).isInstanceOf(Rejected.class);
        }
    }

    @Test
    void calendarEndIsAbsolute() {
        assertThat(DAY.plusMonths(3)).isEqualTo("2027-04-30");
        assertThat(reminder(DAY, DAY.plusMonths(3))).contains(LocalDate.of(2027, 3, 30));
        assertThat(reminder(DAY, DAY.plusMonths(1))).isEmpty();
        assertThat(reminder(DAY, DAY.plusDays(5))).isEmpty();
    }

    @Test
    void neverDuplicatesOrAssumesUsage() {
        var preview = prepare(2, Kind.VOUCHER, "45", Kind.NONE, Basis.PERSON);
        var doc = new Document(null, null, preview, preview.lines().get(0), "", "v1");
        var entry = new Entry(doc, false, false, 1);
        var due = preview.expires().minusMonths(1);
        assertThat(next(entry, DAY, true, true, PENDING, PENDING)).isEqualTo(Next.SKIP);
        assertThat(next(entry, due, true, true, PENDING, PENDING)).isEqualTo(Next.TELEGRAM);
        assertThat(next(entry, due, false, true, PENDING, PENDING)).isEqualTo(Next.EMAIL);
        assertThat(next(entry, due, true, true, FAILED, PENDING)).isEqualTo(Next.EMAIL);
        assertThat(next(entry, due, true, true, UNKNOWN, PENDING)).isEqualTo(Next.RECONCILE);
        assertThat(next(entry, due, true, true, SENT, PENDING)).isEqualTo(Next.SKIP);
        assertThat(next(entry, due, false, false, PENDING, PENDING)).isEqualTo(Next.UNDELIVERABLE);
        assertThat(next(new Entry(doc, false, true, 2), due, true, true, PENDING, PENDING)).isEqualTo(Next.SKIP);
        assertThat(next(new Entry(doc, true, false, 2), due, true, true, PENDING, PENDING)).isEqualTo(Next.SKIP);
        assertThat(next(entry, preview.expires().plusDays(1), true, true, PENDING, PENDING)).isEqualTo(Next.SKIP);
    }
}
