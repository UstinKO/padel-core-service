package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.padelcoreservice.config.PlayerTelegramProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.regex.Pattern;

@Component
@RequiredArgsConstructor
public class PlayerTelegramOrganizerContact {
    private static final Pattern USERNAME = Pattern.compile("[A-Za-z][A-Za-z0-9_]{4,31}");
    private final PlayerTelegramProperties properties;
    private final PlayerTelegramStore connections;
    private final PlayerProfiles players;

    public Optional<String> url() {
        return Optional.ofNullable(properties.organizerChatId()).filter(id -> id > 0)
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
