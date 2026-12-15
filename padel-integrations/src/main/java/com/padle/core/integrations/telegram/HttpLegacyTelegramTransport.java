package com.padle.core.integrations.telegram;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.padle.core.application.telegram.LegacyTelegramTransport;
import com.padle.core.integrations.telegram.TelegramBotJson.ApiResponse;
import java.util.List;
import java.util.Optional;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

public class HttpLegacyTelegramTransport implements LegacyTelegramTransport {
    private final RestTemplate pollHttp;
    private final RestTemplate alertHttp;

    public HttpLegacyTelegramTransport(RestTemplate pollHttp, RestTemplate alertHttp) {
        this.pollHttp = pollHttp;
        this.alertHttp = alertHttp;
    }

    @Override
    public List<Update> updates(String token, long offset) {
        try {
            var response = pollHttp.exchange(url(token, "getUpdates") + "?offset=" + offset,
                    HttpMethod.GET, HttpEntity.EMPTY,
                    new ParameterizedTypeReference<ApiResponse<List<IncomingUpdate>>>() {}).getBody();
            return Optional.ofNullable(response).filter(ApiResponse::ok)
                    .map(ApiResponse::result).stream().flatMap(List::stream)
                    .map(IncomingUpdate::asUpdate).toList();
        } catch (RestClientException exception) {
            throw new RestClientException("Не удалось получить обновления прежнего бота Telegram");
        }
    }

    @Override
    public void reply(String token, long chatId, String html) {
        post(pollHttp, token, new OutgoingMessage(chatId, html, "HTML", null, null));
    }

    @Override
    public void send(String token, String chatId, Integer threadId, String html, List<List<UrlButton>> keyboard) {
        var markup = Optional.ofNullable(keyboard).filter(rows -> !rows.isEmpty()).map(Keyboard::new).orElse(null);
        post(alertHttp, token, new OutgoingMessage(chatId, html, "HTML", threadId, markup));
    }

    private void post(RestTemplate http, String token, OutgoingMessage body) {
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        try {
            http.postForObject(url(token, "sendMessage"), new HttpEntity<>(body, headers), ApiResponse.class);
        } catch (RestClientException exception) {
            throw new RestClientException("Не удалось отправить сообщение в Telegram");
        }
    }

    private String url(String token, String method) {
        return "https://api.telegram.org/bot" + token + "/" + method;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record IncomingUpdate(@JsonProperty("update_id") long updateId, Message message) {
        Update asUpdate() {
            return new Update(updateId, Optional.ofNullable(message).flatMap(Message::start).orElse(null));
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Message(String text, User from, Chat chat) {
        Optional<Start> start() {
            return Optional.ofNullable(text).filter(value -> value.startsWith("/start"))
                    .flatMap(value -> Optional.ofNullable(from))
                    .flatMap(user -> Optional.ofNullable(chat).map(value -> new Start(value.id(), user.username())));
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record User(String username) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Chat(long id) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record OutgoingMessage(@JsonProperty("chat_id") Object chatId, String text,
                           @JsonProperty("parse_mode") String parseMode,
                           @JsonProperty("message_thread_id") Integer threadId,
                           @JsonProperty("reply_markup") Keyboard keyboard) {}

    record Keyboard(@JsonProperty("inline_keyboard") List<List<UrlButton>> rows) {}
}
