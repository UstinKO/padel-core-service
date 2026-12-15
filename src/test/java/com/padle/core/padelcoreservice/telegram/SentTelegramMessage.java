package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.telegram.PlayerTelegramApi.Button;
import java.util.List;

record SentTelegramMessage(long chatId, String text, List<List<Button>> buttons) {}
