package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.telegram.PlayerTelegramApi;
import com.padle.core.padelcoreservice.config.PlayerTelegramProperties;
import com.padle.core.padelcoreservice.exception.AccountException;
import com.padle.core.application.telegram.TelegramPlayer;
import com.padle.core.padelcoreservice.telegram.TelegramModels.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.Locale;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class PlayerTelegramLinks {
    private static final SecureRandom RANDOM = new SecureRandom();
    private final PlayerTelegramProperties properties;
    private final PlayerTelegramApi api;
    private final PlayerTelegramStore store;
    private final PlayerTelegramAccess access;

    public LinkStatus status(TelegramPlayer player) {
        boolean eligible = access.allowsPlayer(player.id()) && player.active() && !player.guest();
        return new LinkStatus(eligible && available(),
                eligible && store.connection(player.id()).filter(Connection::enabled).isPresent(),
                store.preference(player.id()), eligible, store.invitationDismissed(player.id()));
    }

    public LinkStatus preference(TelegramPlayer player, ContactPreference preference) {
        if (!access.allowsPlayer(player.id()) || !player.active() || player.guest()) {
            throw new AccountException(HttpStatus.CONFLICT, "TELEGRAM_UNAVAILABLE");
        }
        store.preference(player.id(), preference);
        return status(player);
    }

    public LinkStatus invitation(TelegramPlayer player, boolean dismissed) {
        if (!access.allowsPlayer(player.id()) || !player.active() || player.guest()) {
            throw new AccountException(HttpStatus.CONFLICT, "TELEGRAM_UNAVAILABLE");
        }
        store.invitationDismissed(player.id(), dismissed);
        return status(player);
    }

    public boolean available() {
        return properties.enabled() && api.available()
                && properties.botUsername().matches("[A-Za-z0-9_]{5,32}");
    }

    public String botUrl() { return "https://t.me/" + properties.botUsername(); }

    public Link issue(TelegramPlayer player, Locale locale) {
        if (!available() || !access.allowsPlayer(player.id()) || !player.active() || player.guest()) {
            throw new AccountException(HttpStatus.CONFLICT, "TELEGRAM_UNAVAILABLE");
        }
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        var expiry = OffsetDateTime.now().plusMinutes(10);
        String language = Set.of("es", "ru", "en").contains(locale.getLanguage()) ? locale.getLanguage() : "es";
        store.token(player.id(), hash(token), expiry, language);
        return new Link("https://t.me/" + properties.botUsername() + "?start=" + token, expiry);
    }

    public Optional<Long> bind(String token, long userId, long chatId) {
        if (!available() || userId <= 0 || chatId != userId || !token.matches("[A-Za-z0-9_-]{32}")) {
            return Optional.empty();
        }
        return store.bind(hash(token), userId, chatId);
    }

    static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 недоступен", exception);
        }
    }
}
