package com.padle.core.web.admin;

import com.padle.core.padelcoreservice.dto.PaymentManagementViewDto;
import com.padle.core.padelcoreservice.dto.PaymentUpdateDto;
import java.util.List;
import java.util.UUID;

public interface AdminPaymentAttendance {
    record Arrival(long registrationId, boolean partnerRow, UUID bookingId, boolean arrived) implements com.padle.core.application.registration.PaymentAttendance.Arrival { }

    interface Candidate {
        long registrationId();
        boolean partnerRow();
        UUID bookingId();
        String playerName();
    }

    void describe(List<PaymentManagementViewDto> rows);

    void markArrived(long tournamentId, List<Arrival> arrivals);

    List<? extends Candidate> save(long tournamentId, List<PaymentUpdateDto> updates, long ownerId);

    List<? extends Candidate> saveAndInclude(long tournamentId, List<PaymentUpdateDto> updates, long ownerId, long registrationId);
}
