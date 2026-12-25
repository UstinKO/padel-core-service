package com.padle.core.padelcoreservice.receipts;

import com.padle.core.application.receipts.ReceiptData.File;
import com.padle.core.application.receipts.ReceiptData.Receipt;
import com.padle.core.application.registration.ManualPaymentCommands.Confirmation;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.web.admin.PaymentReceiptActions;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

@Component
@RequiredArgsConstructor
class PaymentReceiptWebAdapter implements PaymentReceiptActions {
    private final ReceiptReviewService reviews;

    @Override
    public List<Receipt> list(Authentication authentication, long tournament) {
        return reviews.list(owner(authentication), tournament);
    }

    @Override
    public File file(Authentication authentication, long tournament, UUID id) {
        return reviews.file(owner(authentication), tournament, id);
    }

    @Override
    public Receipt accept(Authentication authentication, long tournament, UUID id, Confirmation decision) {
        return reviews.accept(owner(authentication), tournament, id, decision);
    }

    @Override
    public Receipt reject(Authentication authentication, long tournament, UUID id, String reason) {
        return reviews.reject(owner(authentication), tournament, id, reason);
    }

    private static Owner owner(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof Owner owner)) {
            throw new AccessDeniedException("Forbidden");
        }
        return owner;
    }
}
