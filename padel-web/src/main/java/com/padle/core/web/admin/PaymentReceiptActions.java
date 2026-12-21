package com.padle.core.web.admin;

import com.padle.core.application.receipts.ReceiptData.File;
import com.padle.core.application.receipts.ReceiptData.Receipt;
import com.padle.core.application.registration.ManualPaymentCommands.Confirmation;
import org.springframework.security.core.Authentication;

import java.util.List;
import java.util.UUID;

public interface PaymentReceiptActions {
    List<Receipt> list(Authentication authentication, long tournament);

    File file(Authentication authentication, long tournament, UUID id);

    Receipt accept(Authentication authentication, long tournament, UUID id, Confirmation decision);

    Receipt reject(Authentication authentication, long tournament, UUID id, String reason);
}
