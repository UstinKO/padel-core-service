package com.padle.core.application.receipts;

import com.padle.core.application.receipts.ReceiptData.*;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ReceiptStorage {
    Upload pending(long update, long player, long chat, String fileId);
    Optional<Upload> upload(UUID id, long player, long chat, boolean lock);
    UUID save(Upload upload, Registration registration, File file, String hash);
    List<Receipt> list(long tournamentId);
    Optional<Receipt> require(long tournamentId, UUID id, boolean lock);
    Optional<File> file(UUID id);
    void review(UUID id, State state, long owner, Long paymentId, String reason);
    List<Registration> choices(long playerId);
    Optional<Registration> registration(long id);
    Optional<RegistrationRef> registrationForPlayer(long tournamentId, long playerId);
    Optional<Registration> lockRegistration(long tournamentId, long id);
    Optional<Player> player(long playerId);
}
