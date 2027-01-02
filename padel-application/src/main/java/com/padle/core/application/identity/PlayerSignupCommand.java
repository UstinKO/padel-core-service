package com.padle.core.application.identity;

import com.padle.core.application.identity.PlayerProfiles.NewPlayer;
import com.padle.core.application.identity.PlayerProfiles.Profile;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.function.Supplier;

@RequiredArgsConstructor
public class PlayerSignupCommand {
    private final PlayerProfiles profiles;
    private final PlayerContacts contacts;
    private final AvailablePlayerPhone phones;

    public static final class Duplicate extends IllegalArgumentException {
        private Duplicate(String key) { super(key); }
    }

    @Transactional
    public Profile register(String email, String phone, String telegram, boolean passwordsMatch,
                            Supplier<NewPlayer> newProfile) {
        if (!passwordsMatch) {
            throw new IllegalArgumentException("Las contraseñas no coinciden");
        }
        phones.requireAvailable(phone, null);
        contacts.acquireContactLock("player-email:" + email.toLowerCase(Locale.ROOT));
        if (PlayerIdentity.isGuestEmail(email) || profiles.existsByEmailIgnoreCase(email)) {
            throw new Duplicate("registro.error.email.duplicate");
        }
        if (telegram != null && !telegram.isBlank() && profiles.existsByTelegramUsername(telegram)) {
            throw new Duplicate("registro.error.telegram.duplicate");
        }
        return profiles.create(newProfile.get()).profile();
    }
}
