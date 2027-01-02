package com.padle.core.application.telegram;

import java.util.List;

public interface PlayerTelegramApi {
    boolean available();
    List<Update> updates(long offset);
    Result send(long chatId, String text, List<List<Button>> buttons);
    Result send(long chatId, String text, List<List<Button>> buttons, List<Entity> entities);
    Result sendPng(long chatId, String caption, byte[] png);
    void acknowledge(String callbackId, String text);
    void editKeyboard(long chatId, long messageId, List<List<Button>> buttons);

    record User(long id, String languageCode) {
        public User(long id) { this(id, null); }
    }

    record Chat(long id, String type) {}

    record Message(long messageId, User from, Chat chat, String text, List<Photo> photo, Document document) {
        public Message(long messageId, User from, Chat chat, String text) {
            this(messageId, from, chat, text, List.of(), null);
        }
    }

    record Photo(String fileId, int width, int height, Long fileSize) {}
    record Document(String fileId, String mimeType, Long fileSize) {}
    record Callback(String id, User from, Message message, String data) {}
    record Update(long updateId, Message message, Callback callback) {}

    record Button(String text, String url, String callbackData) {
        public static Button link(String text, String url) { return new Button(text, url, null); }
        public static Button action(String text, String data) { return new Button(text, null, data); }
    }

    record Entity(String type, int offset, int length) {}

    record Result(String state, Long messageId) {}
}
