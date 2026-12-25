package com.padle.core.padelcoreservice.dto;

import com.padle.core.application.registration.PaymentMethod;
import com.padle.core.application.registration.PaymentStatus;
import lombok.Data;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Write-модель для PaymentManagementController.savePayments() —
 * только поля, реально нужные PaymentService.savePaymentManagementData().
 * Отдельно от PaymentManagementViewDto, который остаётся read-моделью для
 * страницы управления платежами (там полей вдвое больше, они не нужны на запись).
 */
@Data
public class PaymentUpdateDto implements com.padle.core.application.registration.PaymentAttendance.Change {
    private Long registrationId;
    private Long paymentId;
    private boolean hasPayment;
    private boolean partnerRow;
    private boolean attended;
    private Boolean originalAttended;
    private UUID originalPairBookingId;
    private boolean participationConfirmed;
    private Boolean originalParticipationConfirmed;
    private BigDecimal amount;
    private String currency;
    private PaymentStatus paymentStatus;
    private PaymentMethod paymentMethod;
    private String transactionId;
    private String notes;
}
