package com.padle.core.application.telegram;

import java.util.List;

public interface LegacyTelegramTransport {
    List<Update> updates(String token, long offset);
    void reply(String token, long chatId, String html);
    void send(String token, String chatId, Integer threadId, String html, List<List<UrlButton>> keyboard);

    record Update(long id, Start start) {}
    record Start(long chatId, String username) {}
    record UrlButton(String text, String url) {}
}
