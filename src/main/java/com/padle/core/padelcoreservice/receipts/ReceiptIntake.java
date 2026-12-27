package com.padle.core.padelcoreservice.receipts;

import com.padle.core.application.receipts.ReceiptData.File;
import com.padle.core.application.receipts.ReceiptData.Receipt;
import com.padle.core.application.receipts.ReceiptData.Registration;
import com.padle.core.application.receipts.ReceiptData.Target;
import com.padle.core.application.receipts.ReceiptData.Upload;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ReceiptIntake {
    private final ReceiptStore store;
    private final ReceiptRegistrations registrations;

    @Transactional
    public Registration selectTarget(long player, long chat, OffsetDateTime linkedAt, long registration, long version) {
        var row = registrations.requireUpload(registration, player, version);
        store.selectTarget(player, chat, linkedAt, new Target(row.id(), row.version()));
        return row;
    }

    @Transactional
    public Registration chooseCash(long player, long chat, long registration, long version) {
        var row = registrations.requireUpload(registration, player, version);
        store.clearTarget(player, chat);
        return row;
    }

    @Transactional
    public Upload receive(long update, long player, long chat, String fileId) {
        return receive(update, player, chat, fileId, Optional.empty());
    }

    @Transactional
    public Upload receive(long update, long player, long chat, String fileId, Optional<OffsetDateTime> linkedAt) {
        if (registrations.choices(player).isEmpty() || fileId == null || fileId.length() > 1024) {
            throw ReceiptRegistrations.unavailable();
        }
        return store.pending(update, player, chat, fileId, linkedAt);
    }

    @Transactional
    public Receipt attach(UUID uploadId, long player, long chat, long registration, long version, File file) {
        var candidate = registrations.requireUpload(registration, player, version);
        long event = candidate.tournamentId();
        var row = registrations.lockUpload(event, registration, player, version);
        var upload = store.upload(uploadId, player, chat, true);
        if (upload.receiptId() != null) {
            var existing = store.require(event, upload.receiptId(), false);
            if (existing.registrationId() != registration || existing.registrationVersion() != version) {
                throw ReceiptRegistrations.unavailable();
            }
            return existing;
        }
        if (upload.expired()) {
            throw ReceiptRegistrations.unavailable();
        }
        var checked = ReceiptFiles.validate(file.content());
        var id = store.save(upload, row, checked);
        return store.require(event, id, false);
    }
}
