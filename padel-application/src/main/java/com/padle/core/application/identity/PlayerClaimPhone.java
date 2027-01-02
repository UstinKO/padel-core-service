package com.padle.core.application.identity;

import java.util.Objects;

public final class PlayerClaimPhone {
    public static final String LOCK_PREFIX = "partner-phone:";

    private PlayerClaimPhone() {}

    public static boolean inUse(PlayerContacts players, String phone, Long currentId) {
        if (phone == null || phone.isBlank()) return false;
        return players.claimPhoneKey(phone).map(key -> {
            players.acquireContactLock(LOCK_PREFIX + key);
            return players.findActiveIdsByClaimPhoneKey(key).stream()
                    .anyMatch(playerId -> !Objects.equals(playerId, currentId));
        }).orElseGet(() -> players.existsByPhone(phone));
    }
}
