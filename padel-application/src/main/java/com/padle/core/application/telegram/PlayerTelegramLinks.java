package com.padle.core.application.telegram;

import com.padle.core.application.identity.AccountOperationRejected;
import com.padle.core.application.telegram.PlayerTelegramConnections.Connection;
import com.padle.core.application.telegram.PlayerTelegramConnections.Preference;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public class PlayerTelegramLinks implements PlayerTelegramBotActions.Links, PlayerTelegramScheduler.Availability {
    private static final SecureRandom RANDOM = new SecureRandom();
    public interface Settings {
        boolean enabled();
        String botUsername();
    }

    public record LinkStatus(boolean available, boolean connected, Preference preference, boolean eligible,
                             boolean invitationDismissed) {}
    public record Link(String url, OffsetDateTime expiresAt) {}

    private final Settings properties;
    private final PlayerTelegramApi api;
    private final PlayerTelegramConnections store;
    private final PlayerTelegramAccess access;

    public LinkStatus status(TelegramPlayer player) {
        boolean eligible = access.allowsPlayer(player.id()) && player.active() && !player.guest();
        return new LinkStatus(eligible && available(),
                eligible && store.connection(player.id()).filter(Connection::enabled).isPresent(),
                store.preference(player.id()), eligible, store.invitationDismissed(player.id()));
    }

    public LinkStatus preference(TelegramPlayer player, Preference preference) {
        if (!access.allowsPlayer(player.id()) || !player.active() || player.guest()) {
            throw new AccountOperationRejected("TELEGRAM_UNAVAILABLE");
        }
        store.preference(player.id(), preference);
        return status(player);
    }

    public LinkStatus invitation(TelegramPlayer player, boolean dismissed) {
        if (!access.allowsPlayer(player.id()) || !player.active() || player.guest()) {
            throw new AccountOperationRejected("TELEGRAM_UNAVAILABLE");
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
            throw new AccountOperationRejected("TELEGRAM_UNAVAILABLE");
        }
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        var expiry = OffsetDateTime.now().plusMinutes(10);
        String language = Set.of("es", "ru", "en").contains(locale.getLanguage()) ? locale.getLanguage() : "es";
        store.token(player.id(), TelegramMenuSession.hash(token), expiry, language);
        return new Link("https://t.me/" + properties.botUsername() + "?start=" + token, expiry);
    }

    public Optional<Long> bind(String token, long userId, long chatId) {
        if (!available() || userId <= 0 || chatId != userId || !token.matches("[A-Za-z0-9_-]{32}")) {
            return Optional.empty();
        }
        return store.bind(TelegramMenuSession.hash(token), userId, chatId, access::allowsPlayer);
    }

}
