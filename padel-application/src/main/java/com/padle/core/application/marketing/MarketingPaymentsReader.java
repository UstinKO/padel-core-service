package com.padle.core.application.marketing;

import java.util.List;

public interface MarketingPaymentsReader {
    record Row(String registrationId, String paymentId, String partnerSlot, String registrationStatus,
               String paymentStatus, String amount, String currency, String fullyPaid, String firstTouch,
               String lastTouch, String purchaseEvents, String deliveredEvents) { }
    List<Row> read(long tournamentId);
}
