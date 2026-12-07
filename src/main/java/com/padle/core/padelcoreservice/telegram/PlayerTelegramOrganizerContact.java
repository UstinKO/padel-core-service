package com.padle.core.padelcoreservice.telegram;

import com.padle.core.padelcoreservice.config.PlayerTelegramProperties;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.identity.PlayerRepository;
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
    private final PlayerRepository players;

    public Optional<String> url() {
        return Optional.ofNullable(properties.organizerChatId()).filter(id -> id > 0)
                .flatMap(connections::byUser)
                .filter(connection -> connection.enabled() && connection.chatId() == connection.userId())
                .flatMap(connection -> players.findById(connection.playerId()))
                .filter(PlayerPadel::isActivo).filter(player -> !player.isGuestAccount())
                .map(PlayerPadel::getTelegramUsername).map(String::strip)
                .map(username -> username.startsWith("@") ? username.substring(1) : username)
                .filter(username -> USERNAME.matcher(username).matches())
                .map(username -> "https://t.me/" + username);
    }
}
