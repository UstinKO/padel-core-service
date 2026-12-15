package com.padle.core.application.identity;

import java.util.List;
import java.util.Optional;

public interface PlayerContacts {

    Optional<String> claimPhoneKey(String phone);

    void acquireContactLock(String key);

    List<Long> findActiveIdsByClaimPhoneKey(String key);

    List<PlayerProfiles.Profile> findActiveProfilesByClaimPhoneKey(String key);

    boolean existsByPhone(String phone);

    Optional<PlayerProfiles.Profile> findByTelefono(String phone);

    Optional<PlayerProfiles.Profile> findByNormalizedTelefono(String digits);

    Optional<PlayerProfiles.Profile> findByNormalizedTelegramUsername(String handle);

    List<PlayerProfiles.Profile> findRosterPhoneMatches(String phone, String digits);

    List<PlayerProfiles.Profile> findRosterTelegramMatches(String username);

    void updateContacts(Long id, String phone, String telegram);

    record ContactUpdate(String telefono, String phoneCountry, String telegramUsername) {}

    static boolean hasValidContact(String phone, String telegram) {
        return phone != null && !phone.isBlank();
    }
}
