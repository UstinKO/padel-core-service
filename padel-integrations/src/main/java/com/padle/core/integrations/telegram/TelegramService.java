package com.padle.core.integrations.telegram;

import com.padle.core.application.telegram.LegacyTelegramTransport;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class TelegramService {
    private static final Logger log = LoggerFactory.getLogger(TelegramService.class);

    private final LegacyBotSettings properties;
    private final LegacyTelegramTransport transport;

    public TelegramService(LegacyBotSettings properties, LegacyTelegramTransport transport) {
        this.properties = properties;
        this.transport = transport;
    }

    /** Отправить admin-алерт (ошибки, атаки) в основной чат. */
    public void sendMessage(String text) {
        sendToChat(properties.getChatId(), properties.getThreadId(), text, null);
    }

    /** Отправить admin-алерт с кнопками в основной чат. */
    public void sendMessageWithButtons(String text, List<List<UrlButton>> keyboard) {
        sendToChat(properties.getChatId(), properties.getThreadId(), text, keyboard);
    }

    /** Отправить личное сообщение конкретному игроку по его chat_id. */
    public void sendDm(Long chatId, String text, List<List<UrlButton>> keyboard) {
        if (chatId == null) return;
        sendToChat(String.valueOf(chatId), null, text, keyboard);
    }

    private void sendToChat(String chatId, Integer threadId, String text, List<List<UrlButton>> keyboard) {
        if (!properties.isEnabled()) {
            log.warn("Telegram отключён (telegram.enabled=false) — сообщение не отправлено");
            return;
        }
        if (properties.getBotToken() == null || properties.getBotToken().isBlank()) {
            log.warn("TELEGRAM_BOT_TOKEN не задан — сообщение не отправлено");
            return;
        }
        if (chatId == null || chatId.isBlank()) {
            log.warn("chat_id не задан — сообщение не отправлено");
            return;
        }

        try {
            var markup = Optional.ofNullable(keyboard).stream().flatMap(List::stream)
                    .map(row -> row.stream().map(button -> new LegacyTelegramTransport.UrlButton(
                            button.text(), button.url())).toList()).toList();
            transport.send(properties.getBotToken(), chatId, threadId, text, markup);
            log.info("Telegram ✓ отправлено в chat_id={}", chatId);
        } catch (Exception e) {
            log.error("Telegram ✗ ошибка отправки в chat_id={}: {}", chatId, e.getMessage());
        }
    }

    public boolean isEnabled() {
        return properties.isEnabled()
                && properties.getBotToken() != null && !properties.getBotToken().isBlank()
                && properties.getChatId() != null && !properties.getChatId().isBlank();
    }

    public String getChatId() { return properties.getChatId(); }
    public Integer getThreadId() { return properties.getThreadId(); }

    public record UrlButton(String text, String url) {}
}
