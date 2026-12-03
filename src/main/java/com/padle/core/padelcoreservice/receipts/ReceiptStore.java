package com.padle.core.padelcoreservice.receipts;

import com.padle.core.application.receipts.ReceiptData.*;
import com.padle.core.application.receipts.ReceiptStorage;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class ReceiptStore {
    private final ReceiptStorage storage;

    public Upload pending(long update, long player, long chat, String fileId) {
        return storage.pending(update, player, chat, fileId);
    }
    public Upload upload(UUID id, long player, long chat, boolean lock) {
        return storage.upload(id, player, chat, lock).orElseThrow(ReceiptRegistrations::unavailable);
    }
    public UUID save(Upload upload, Registration row, File file) {
        return storage.save(upload, row, file, ReceiptFiles.hash(file.content()));
    }
    public List<Receipt> list(long tournamentId) { return storage.list(tournamentId); }
    public Receipt require(long tournamentId, UUID id, boolean lock) {
        return storage.require(tournamentId, id, lock).orElseThrow(ReceiptRegistrations::unavailable);
    }
    public Optional<File> file(UUID id) { return storage.file(id); }
    public void review(UUID id, State state, long owner, Long paymentId, String reason) {
        storage.review(id, state, owner, paymentId, reason);
    }
}
