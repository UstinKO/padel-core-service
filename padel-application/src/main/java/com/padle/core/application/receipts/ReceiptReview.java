package com.padle.core.application.receipts;

import com.padle.core.application.receipts.ReceiptData.File;
import com.padle.core.application.receipts.ReceiptData.Receipt;
import com.padle.core.application.receipts.ReceiptData.Registration;
import com.padle.core.application.receipts.ReceiptData.State;
import com.padle.core.application.registration.ManualPaymentCommands;
import com.padle.core.application.registration.ManualPaymentCommands.Confirmation;

import java.util.List;
import java.util.UUID;

/** Проверка чеков в транзакции авторизованной операции организатора. */
public class ReceiptReview {
    private final ReceiptStorage storage;
    private final RegistrationCycle registrations;
    private final ManualPaymentCommands payments;

    public ReceiptReview(ReceiptStorage storage, RegistrationCycle registrations, ManualPaymentCommands payments) {
        this.storage = storage;
        this.registrations = registrations;
        this.payments = payments;
    }

    public List<Receipt> list(long tournament) {
        return storage.list(tournament);
    }

    public File file(long tournament, UUID id) {
        require(tournament, id, false);
        return storage.file(id).orElseThrow(Unavailable::new);
    }

    public Outcome accept(long organizer, long tournament, UUID id, Confirmation decision) {
        var receipt = lock(tournament, id);
        if (receipt.state() == State.ACCEPTED) {
            return new Outcome(receipt, false);
        }
        pending(receipt);
        var row = registrations.require(receipt.registrationId(), receipt.playerId(), receipt.registrationVersion());
        long paymentId = payments.confirmReceipt(row.id(), decision, organizer);
        storage.review(id, State.ACCEPTED, organizer, paymentId, null);
        return new Outcome(require(tournament, id, false), true);
    }

    public Outcome reject(long organizer, long tournament, UUID id, String reason) {
        var receipt = lock(tournament, id);
        if (receipt.state() == State.REJECTED) {
            return new Outcome(receipt, false);
        }
        pending(receipt);
        String cleaned = reason.strip();
        if (cleaned.isEmpty() || cleaned.length() > 500) {
            throw new Unavailable();
        }
        storage.review(id, State.REJECTED, organizer, null, cleaned);
        return new Outcome(require(tournament, id, false), true);
    }

    private Receipt lock(long tournament, UUID id) {
        var receipt = require(tournament, id, false);
        // Порядок приёма чека и ручной оплаты: турнир, регистрация, затем чек.
        if (receipt.state() == State.PENDING) {
            registrations.lock(tournament, receipt.registrationId(), receipt.playerId(), receipt.registrationVersion());
        }
        return require(tournament, id, true);
    }

    private Receipt require(long tournament, UUID id, boolean lock) {
        return storage.require(tournament, id, lock).orElseThrow(Unavailable::new);
    }

    private static void pending(Receipt receipt) {
        if (receipt.state() != State.PENDING || !receipt.currentCycle()) {
            throw new Unavailable();
        }
    }

    public interface RegistrationCycle {
        Registration require(long id, long playerId, long version);

        Registration lock(long tournamentId, long id, long playerId, long version);
    }

    public record Outcome(Receipt receipt, boolean recorded) {}

    public static final class Unavailable extends RuntimeException {
        public Unavailable() {
            super("RECEIPT_UNAVAILABLE");
        }
    }
}
