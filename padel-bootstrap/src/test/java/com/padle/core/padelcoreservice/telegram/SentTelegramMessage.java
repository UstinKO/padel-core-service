package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.telegram.PlayerTelegramApi.Button;
import com.padle.core.application.telegram.PlayerTelegramApi.Entity;
import java.util.List;

record SentTelegramMessage(long chatId, String text, List<List<Button>> buttons, List<Entity> entities) {
    SentTelegramMessage(long chatId, String text, List<List<Button>> buttons) {
        this(chatId, text, buttons, List.of());
    }
}
