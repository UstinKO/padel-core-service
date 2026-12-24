package com.padle.core.integrations.telegram;

import com.padle.core.application.telegram.LegacyTelegramPlayers;
import com.padle.core.application.telegram.LegacyTelegramTransport;
import com.padle.core.application.telegram.PlayerTelegramDelivery;
import com.padle.core.application.telegram.PlayerTelegramPolling;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class TelegramBotPoller {
    private static final Logger log = LoggerFactory.getLogger(TelegramBotPoller.class);

    private final LegacyBotSettings properties;
    private final boolean playerEnabled;
    private final PlayerTelegramPolling playerPoller;
    private final PlayerTelegramDelivery.Access playerAccess;
    private final LegacyTelegramPlayers players;
    private final LegacyTelegramTransport transport;

    private final AtomicLong lastUpdateId = new AtomicLong(0);

    public TelegramBotPoller(LegacyBotSettings properties,
            boolean playerEnabled,
            PlayerTelegramPolling playerPoller,
            PlayerTelegramDelivery.Access playerAccess,
            LegacyTelegramPlayers players,
            LegacyTelegramTransport transport) {
        this.properties = properties;
        this.playerEnabled = playerEnabled;
        this.playerPoller = playerPoller;
        this.playerAccess = playerAccess;
        this.players = players;
        this.transport = transport;
    }

    public void pollUpdates() {
        if (playerEnabled) {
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
