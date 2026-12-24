package com.padle.core.padelcoreservice.marketing;

import com.padle.core.application.admin.MarketingCsv;

import lombok.RequiredArgsConstructor;
import com.padle.core.application.marketing.MarketingPaymentsReader;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MarketingReportService implements MarketingCsv {
    private final MarketingPaymentsReader reader;

    public String export(long tournamentId) {
        String header = "registration_id,payment_id,partner_slot,registration_status,payment_status,amount,currency,fully_paid_slot,first_touch,last_touch,purchase_events,delivered_events\n";
        return header + reader.read(tournamentId).stream().map(row -> csv(row.registrationId(), row.paymentId(),
                row.partnerSlot(), row.registrationStatus(), row.paymentStatus(), row.amount(), row.currency(),
                row.fullyPaid(), row.firstTouch(), row.lastTouch(), row.purchaseEvents(), row.deliveredEvents()))
                .collect(Collectors.joining("\n"));
    }

    private String csv(String... values) {
        return Arrays.stream(values).map(value -> value == null ? "" : "\"" + value.replace("\"", "\"\"") + "\"")
                .collect(Collectors.joining(","));
    }
}
