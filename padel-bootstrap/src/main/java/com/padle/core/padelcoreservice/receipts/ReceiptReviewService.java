package com.padle.core.padelcoreservice.receipts;

import com.padle.core.application.identity.AccountOperationRejected;
import com.padle.core.application.receipts.ReceiptData.File;
import com.padle.core.application.receipts.ReceiptData.Receipt;
import com.padle.core.application.receipts.ReceiptReview;
import com.padle.core.application.receipts.ReceiptReviewNotifications;
import com.padle.core.application.registration.ManualPaymentCommands;
import com.padle.core.application.registration.ManualPaymentCommands.Confirmation;
import com.padle.core.padelcoreservice.exception.AccountException;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.service.TournamentAccessService;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ReceiptReviewService {
    private final TournamentAccessService access;
    private final ReceiptReview reviews;
    private final ReceiptReviewNotifications notifications;

    public List<Receipt> list(Owner owner, long tournament) {
        access.assertCanManageTournament(owner, tournament);
        return reviews.list(tournament);
    }

    public File file(Owner owner, long tournament, UUID id) {
        access.assertCanManageTournament(owner, tournament);
        try {
            return reviews.file(tournament, id);
        } catch (ReceiptReview.Unavailable failure) {
            throw new AccountException(HttpStatus.CONFLICT, "RECEIPT_UNAVAILABLE");
        }
    }

    @Transactional
    public Receipt accept(Owner owner, long tournament, UUID id, Confirmation decision) {
        access.assertCanManageTournament(owner, tournament);
        return complete(tournament, () -> reviews.accept(owner.getId(), tournament, id, decision));
    }

    @Transactional
    public Receipt reject(Owner owner, long tournament, UUID id, String reason) {
        access.assertCanManageTournament(owner, tournament);
        return complete(tournament, () -> reviews.reject(owner.getId(), tournament, id, reason));
    }

    private Receipt complete(long tournament, Supplier<ReceiptReview.Outcome> operation) {
        try {
            var outcome = operation.get();
            notifications.afterReview(tournament, outcome);
            return outcome.receipt();
        } catch (ReceiptReview.Unavailable failure) {
            throw new AccountException(HttpStatus.CONFLICT, "RECEIPT_UNAVAILABLE");
        } catch (AccountOperationRejected failure) {
            throw new AccountException(HttpStatus.CONFLICT, failure.getMessage());
        } catch (ManualPaymentCommands.ReceiptPaymentConflict failure) {
            throw new AccountException(HttpStatus.CONFLICT, failure.getMessage());
        } catch (ManualPaymentCommands.MissingPaymentData failure) {
            throw new ResourceNotFoundException(failure.getMessage());
        }
    }
}
