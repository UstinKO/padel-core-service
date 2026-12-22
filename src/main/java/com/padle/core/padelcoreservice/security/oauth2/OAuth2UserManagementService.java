package com.padle.core.padelcoreservice.security.oauth2;

import com.padle.core.application.identity.PlayerContacts;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.identity.PlayerNamePolicy;
import com.padle.core.application.identity.PlayerNameRules;
import com.padle.core.application.identity.PlayerProfiles.Login;
import com.padle.core.application.identity.PlayerProfiles.NewPlayer;
import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.application.tournament.Nivel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.Locale;

@Slf4j
@Service
@RequiredArgsConstructor
public class OAuth2UserManagementService {

    private final PlayerProfiles players;
    private final PlayerContacts contacts;
    private final PasswordEncoder passwordEncoder;
    private final PlayerNamePolicy names;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private String generateSecureRandomPassword() {
        byte[] randomBytes = new byte[32];
        SECURE_RANDOM.nextBytes(randomBytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);
    }

    @Transactional
    public Login createOrUpdateUser(String email, String firstName, String lastName, String provider) {
        contacts.acquireContactLock("player-email:" + email.toLowerCase(Locale.ROOT));
        return players.findByEmail(email).map(player -> linkExisting(player, provider))
                .orElseGet(() -> createPlayer(email, firstName, lastName, provider));
    }

    @Transactional(readOnly = true)
    public boolean requiresNameCompletion(String email, String firstName, String lastName) {
        return names.enabled() && players.findByEmail(email).isEmpty()
                && (!completeName(firstName) || !completeName(lastName));
    }

    private boolean completeName(String value) {
        return value != null && !value.isBlank() && value.length() <= 100 && PlayerNameRules.latin(value);
    }

    private Login linkExisting(Profile player, String provider) {
        if (!player.activo() || players.isMerged(player.id())) {
            throw new OAuth2AuthenticationException("account_unavailable");
        }
        log.info("Вход существующего игрока {} через {}", player.id(), provider);
        return players.linkOAuth(player.id(), provider, LocalDateTime.now());
    }

    private Login createPlayer(String email, String firstName, String lastName, String provider) {
        var now = LocalDateTime.now();
        var passwordHash = passwordEncoder.encode(generateSecureRandomPassword());
        var player = players.create(new NewPlayer(firstName, lastName, email, null, null,
                Nivel.SIN_ESPECIFICAR, "es", null, passwordHash, now, true, provider, now));
        log.info("Создан профиль игрока {} через {}", player.profile().id(), provider);
        return player;
    }
}
