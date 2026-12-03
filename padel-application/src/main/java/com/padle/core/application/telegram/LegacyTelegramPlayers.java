package com.padle.core.application.telegram;

import java.util.Optional;

public interface LegacyTelegramPlayers {
    record Player(long id, String name, String email) {}

    Optional<Player> findByUsername(String username);
    void updateChat(long playerId, long chatId);
}
