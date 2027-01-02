package com.padle.core.application.telegram;

import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.identity.PlayerProfiles.Profile;
import lombok.RequiredArgsConstructor;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.regex.Pattern;

@RequiredArgsConstructor
public class PlayerTelegramOrganizerContact {
    private static final Pattern USERNAME = Pattern.compile("[A-Za-z][A-Za-z0-9_]{4,31}");
    private final Supplier<Long> organizerChatId;
    private final PlayerTelegramConnections connections;
    private final PlayerProfiles players;

    public Optional<String> url() {
        return Optional.ofNullable(organizerChatId.get()).filter(id -> id > 0)
                .flatMap(connections::byUser)
                .filter(connection -> connection.enabled() && connection.chatId() == connection.userId())
                .flatMap(connection -> players.findById(connection.playerId()))
                .filter(Profile::activo).filter(player -> !player.isGuestAccount())
                .map(Profile::telegramUsername).map(String::strip)
                .map(username -> username.startsWith("@") ? username.substring(1) : username)
                .filter(username -> USERNAME.matcher(username).matches())
                .map(username -> "https://t.me/" + username);
    }
}
