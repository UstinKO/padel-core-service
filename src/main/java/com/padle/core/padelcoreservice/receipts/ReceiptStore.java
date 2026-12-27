package com.padle.core.padelcoreservice.receipts;

import com.padle.core.application.receipts.ReceiptData.*;
import com.padle.core.application.receipts.ReceiptStorage;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class ReceiptStore {
    private final ReceiptStorage storage;

    public void selectTarget(long player, long chat, OffsetDateTime linkedAt, Target target) {
        storage.selectTarget(player, chat, linkedAt, target);
    }
    public void clearTarget(long player, long chat) {
        storage.clearTarget(player, chat);
    }
    public Upload pending(long update, long player, long chat, String fileId, Optional<OffsetDateTime> linkedAt) {
        return storage.pending(update, player, chat, fileId, linkedAt);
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
}
