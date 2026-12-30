package com.padle.core.integrations.telegram;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.padle.core.application.telegram.PlayerTelegramApi;
import java.util.List;
import java.util.Optional;

final class TelegramBotJson {
    private TelegramBotJson() {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ApiResponse<T>(boolean ok, T result, @JsonProperty("error_code") Integer errorCode) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Update(@JsonProperty("update_id") long updateId, Message message,
                  @JsonProperty("callback_query") Callback callback) {
        PlayerTelegramApi.Update toUpdate() {
            return new PlayerTelegramApi.Update(updateId, toMessage(message), toCallback(callback));
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Callback(String id, User from, Message message, String data) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record User(long id, @JsonProperty("language_code") String languageCode) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Chat(long id, String type) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Message(@JsonProperty("message_id") long messageId, User from, Chat chat, String text,
                   List<Photo> photo, Document document) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Photo(@JsonProperty("file_id") String fileId, int width, int height,
                 @JsonProperty("file_size") Long fileSize) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Document(@JsonProperty("file_id") String fileId, @JsonProperty("mime_type") String mimeType,
                    @JsonProperty("file_size") Long fileSize) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Button(String text, String url, @JsonProperty("callback_data") String callbackData) {
        private static Button from(PlayerTelegramApi.Button button) {
            return new Button(button.text(), button.url(), button.callbackData());
        }
    }

    record Keyboard(@JsonProperty("inline_keyboard") List<List<Button>> rows) {
        static Keyboard from(List<List<PlayerTelegramApi.Button>> buttons) {
            return new Keyboard(buttons.stream().map(row -> row.stream().map(Button::from).toList()).toList());
        }
    }

    record Send(@JsonProperty("chat_id") long chatId,
                @JsonProperty("message_thread_id") @JsonInclude(JsonInclude.Include.NON_NULL) Integer threadId, String text,
                @JsonProperty("reply_markup") Keyboard keyboard,
                @JsonInclude(JsonInclude.Include.NON_EMPTY) List<PlayerTelegramApi.Entity> entities) {}
    record RichMessage(String html, @JsonInclude(JsonInclude.Include.NON_EMPTY) List<RichMessageMedia> media) {
        RichMessage(String html) {
            this(html, List.of());
        }
    }
    record RichMessageMedia(String id, AttachedPhoto media) {}
    record AttachedPhoto(String type, String media) {}
    record SendRich(@JsonProperty("chat_id") long chatId,
                    @JsonProperty("message_thread_id") @JsonInclude(JsonInclude.Include.NON_NULL) Integer threadId,
                    @JsonProperty("rich_message") RichMessage message, @JsonProperty("reply_markup") Keyboard keyboard) {}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record EditRich(@JsonProperty("chat_id") long chatId, @JsonProperty("message_id") long messageId, String text,
                    @JsonProperty("rich_message") RichMessage message, @JsonProperty("reply_markup") Keyboard keyboard) {}
    record Acknowledge(@JsonProperty("callback_query_id") String id, String text) {}
    record EditKeyboard(@JsonProperty("chat_id") long chatId, @JsonProperty("message_id") long messageId,
                        @JsonProperty("reply_markup") Keyboard keyboard) {}

    private static PlayerTelegramApi.Callback toCallback(Callback callback) {
        return Optional.ofNullable(callback)
                .map(value -> new PlayerTelegramApi.Callback(value.id(), toUser(value.from()),
                        toMessage(value.message()), value.data()))
                .orElse(null);
    }

    private static PlayerTelegramApi.Message toMessage(Message message) {
        return Optional.ofNullable(message)
                .map(value -> new PlayerTelegramApi.Message(value.messageId(), toUser(value.from()),
                        toChat(value.chat()), value.text(), toPhotos(value.photo()), toDocument(value.document())))
                .orElse(null);
    }

    private static PlayerTelegramApi.User toUser(User user) {
        return Optional.ofNullable(user).map(value -> new PlayerTelegramApi.User(value.id(), value.languageCode()))
                .orElse(null);
    }

    private static PlayerTelegramApi.Chat toChat(Chat chat) {
        return Optional.ofNullable(chat).map(value -> new PlayerTelegramApi.Chat(value.id(), value.type())).orElse(null);
    }

    private static List<PlayerTelegramApi.Photo> toPhotos(List<Photo> photos) {
        return Optional.ofNullable(photos).stream().flatMap(List::stream)
                .map(photo -> new PlayerTelegramApi.Photo(photo.fileId(), photo.width(), photo.height(), photo.fileSize()))
                .toList();
    }

    private static PlayerTelegramApi.Document toDocument(Document document) {
        return Optional.ofNullable(document)
                .map(value -> new PlayerTelegramApi.Document(value.fileId(), value.mimeType(), value.fileSize()))
                .orElse(null);
    }
}
