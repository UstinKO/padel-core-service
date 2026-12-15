package com.padle.core.padelcoreservice.receipts;

import com.padle.core.application.receipts.ReceiptData.File;
import com.padle.core.application.receipts.ReceiptData.Player;
import com.padle.core.application.receipts.ReceiptData.Receipt;
import com.padle.core.application.receipts.ReceiptData.State;
import com.padle.core.application.receipts.ReceiptReview;
import com.padle.core.application.receipts.ReceiptStorage;
import com.padle.core.application.registration.ManualPaymentCommands;
import com.padle.core.application.registration.ManualPaymentCommands.Confirmation;
import com.padle.core.padelcoreservice.exception.AccountException;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.service.TournamentAccessService;
import com.padle.core.padelcoreservice.telegram.PlayerTelegramDelivery;
import com.padle.core.padelcoreservice.telegram.PlayerTelegramMessages;
import com.padle.core.padelcoreservice.telegram.PlayerTelegramStore;
import com.padle.core.padelcoreservice.util.AfterCommit;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ReceiptReviewService {
    private final TournamentAccessService access;
    private final ReceiptReview reviews;
    private final ReceiptStorage storage;
    private final PlayerTelegramStore connections;
    private final PlayerTelegramDelivery delivery;
    private final PlayerTelegramMessages messages;

    public List<Receipt> list(Owner owner, long tournament) {
        access.assertCanManageTournament(owner, tournament);
        return reviews.list(tournament);
    }

    public File file(Owner owner, long tournament, UUID id) {
        access.assertCanManageTournament(owner, tournament);
        try {
            return reviews.file(tournament, id);
        } catch (ReceiptReview.Unavailable failure) {
            throw ReceiptRegistrations.unavailable();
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
            if (outcome.recorded()) {
                notifyPlayer(tournament, outcome.receipt());
            }
            return outcome.receipt();
        } catch (ReceiptReview.Unavailable failure) {
            throw ReceiptRegistrations.unavailable();
        } catch (ManualPaymentCommands.ReceiptPaymentConflict failure) {
            throw new AccountException(HttpStatus.CONFLICT, failure.getMessage());
        } catch (ManualPaymentCommands.MissingPaymentData failure) {
            throw new ResourceNotFoundException(failure.getMessage());
        }
    }

    private void notifyPlayer(long tournament, Receipt receipt) {
        var locale = storage.player(receipt.playerId()).map(Player::locale).orElseThrow(ReceiptRegistrations::unavailable);
        var text = receipt.state() == State.ACCEPTED
                ? messages.text("receipt.accepted", locale, receipt.eventName())
                : messages.text("receipt.rejected", locale, receipt.eventName(), receipt.rejectionReason());
        AfterCommit.run(() -> connections.connection(receipt.playerId()).filter(c -> c.enabled()).ifPresent(c ->
                delivery.sendOnce("receipt-review:" + receipt.id(), tournament, receipt.registrationId(),
                        c.chatId(), text, List.of())));
    }
}
