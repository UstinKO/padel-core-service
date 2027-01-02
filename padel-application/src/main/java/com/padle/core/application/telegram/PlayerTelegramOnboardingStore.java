package com.padle.core.application.telegram;

import com.padle.core.application.telegram.PlayerTelegramRequests.Request;
import com.padle.core.application.identity.AccountOperationRejected;
import lombok.RequiredArgsConstructor;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

@RequiredArgsConstructor
public class PlayerTelegramOnboardingStore {
    private final PlayerTelegramRequests requests;
    private final PlayerTelegramAccess access;

    public void issue(UUID id, long userId, String hash, OffsetDateTime expiry, String locale) {
        requests.issue(id, userId, hash, expiry, locale);
    }
    public Optional<Request> review(String hash) { return requests.review(hash); }
    public Request stage(String hash, long playerId, String locale) {
        return translate(() -> requests.stage(hash, playerId, locale, access::allowsPlayer));
    }
    public Optional<Long> complete(UUID id, long userId) {
        return translate(() -> requests.complete(id, userId, access::allowsPlayer));
    }
    public void revoke(long userId) { requests.revoke(userId); }
    private <T> T translate(Supplier<T> operation) {
        try { return operation.get(); }
        catch (PlayerTelegramRequests.RequestException e) {
            throw new AccountOperationRejected("TELEGRAM_LINK_" + e.failure().name());
        }
    }
    static AccountOperationRejected invalid() { return new AccountOperationRejected("TELEGRAM_LINK_INVALID"); }
}
