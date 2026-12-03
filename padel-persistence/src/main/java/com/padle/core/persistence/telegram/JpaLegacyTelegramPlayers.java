package com.padle.core.persistence.telegram;

import com.padle.core.application.telegram.LegacyTelegramPlayers;
import com.padle.core.persistence.identity.PlayerRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class JpaLegacyTelegramPlayers implements LegacyTelegramPlayers {
    private final PlayerRepository players;

    @Override
    @Transactional(readOnly = true)
    public Optional<Player> findByUsername(String username) {
        return players.findByTelegramUsername(username)
                .map(player -> new Player(player.getId(), player.getNombre(), player.getEmail()));
    }

    @Override
    @Transactional
    public void updateChat(long playerId, long chatId) {
        players.findById(playerId).ifPresent(player -> {
            player.setTelegramChatId(chatId);
            players.save(player);
        });
    }
}
