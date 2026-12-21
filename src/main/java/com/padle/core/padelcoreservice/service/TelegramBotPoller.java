package com.padle.core.padelcoreservice.service;

import com.padle.core.padelcoreservice.config.TelegramProperties;
import com.padle.core.padelcoreservice.config.PlayerTelegramProperties;
import com.padle.core.application.telegram.PlayerTelegramPolling;
import com.padle.core.padelcoreservice.telegram.PlayerTelegramAccess;
import com.padle.core.application.telegram.LegacyTelegramPlayers;
import com.padle.core.application.telegram.LegacyTelegramTransport;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

@Slf4j
@Component
@RequiredArgsConstructor
public class TelegramBotPoller {

    private final TelegramProperties properties;
    private final PlayerTelegramProperties playerProperties;
    private final PlayerTelegramPolling playerPoller;
    private final PlayerTelegramAccess playerAccess;
    private final LegacyTelegramPlayers players;
    private final LegacyTelegramTransport transport;

    private final AtomicLong lastUpdateId = new AtomicLong(0);

    public void pollUpdates() {
        if (playerProperties.enabled()) {
            playerPoller.poll();
        }
        if (!properties.isEnabled() || properties.getBotToken() == null || properties.getBotToken().isBlank()) {
            return;
        }

        try {
            for (var update : transport.updates(properties.getBotToken(), lastUpdateId.get())) {
                lastUpdateId.updateAndGet(current -> Math.max(current, update.id() + 1));
                Optional.ofNullable(update.start()).ifPresent(start -> handleStart(start.chatId(), start.username()));
            }
        } catch (Exception e) {
            log.debug("Telegram poll error: {}", e.getMessage());
        }
    }

    private void handleStart(long chatId, String username) {
        if (username == null || username.isBlank()) {
            sendReply(chatId,
                    "Para recibir recordatorios necesitas tener un @username de Telegram " +
                    "guardado en tu perfil de 1-padel.com");
            return;
        }

        String clean = username.startsWith("@") ? username.substring(1) : username;

        Optional<LegacyTelegramPlayers.Player> found = players.findByUsername(clean);
        if (found.isEmpty()) {
            found = players.findByUsername("@" + clean);
        }

        if (found.isPresent()) {
            var player = found.orElseThrow();
            if (playerAccess.allowsPlayer(player.id())) {
                return;
            }
            players.updateChat(player.id(), chatId);
            log.info("Telegram chat_id={} привязан к игроку id={} ({})", chatId, player.id(), player.email());
            sendReply(chatId,
                    String.format("¡Hola, <b>%s</b>! ✅\nAhora recibirás recordatorios de torneos directamente acá.",
                            player.name()));
        } else {
            log.warn("Telegram /start от @{} — игрок не найден в базе", username);
            sendReply(chatId,
                    "No encontré tu cuenta en 1-padel.com 😕\n" +
                    "Asegúrate de guardar <b>@" + username + "</b> en tu perfil y volvé a intentarlo.");
        }
    }

    private void sendReply(long chatId, String text) {
        try {
            transport.reply(properties.getBotToken(), chatId, text);
        } catch (Exception e) {
            log.error("Ошибка при отправке ответа боту в chat_id={}: {}", chatId, e.getMessage());
        }
    }
}
