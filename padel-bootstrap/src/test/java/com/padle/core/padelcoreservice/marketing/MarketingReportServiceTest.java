package com.padle.core.padelcoreservice.marketing;

import com.padle.core.application.marketing.MarketingPaymentsReader;
import com.padle.core.application.marketing.MarketingReportService;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MarketingReportServiceTest {
    private static final String HEADER = "registration_id,payment_id,partner_slot,registration_status,payment_status,amount,currency,fully_paid_slot,first_touch,last_touch,purchase_events,delivered_events\n";

    @Test
    void preservesCsvEscapingNullsAndOrder() {
        MarketingPaymentsReader reader = id -> List.of(new MarketingPaymentsReader.Row("1", null, "t", "CONFIRMED",
                null, "12.00", "EUR", null, "a\"b", "", "0", "0"));
        assertThat(new MarketingReportService(reader).export(12)).isEqualTo(HEADER
                + "\"1\",,\"t\",\"CONFIRMED\",,\"12.00\",\"EUR\",,\"a\"\"b\",\"\",\"0\",\"0\"");
    }

    @Test
    void emptySelectionKeepsHeader() {
        assertThat(new MarketingReportService(id -> List.of()).export(12)).isEqualTo(HEADER);
    }
}
