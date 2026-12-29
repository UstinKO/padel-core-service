package com.padle.core.integrations.telegram;

import com.padle.core.application.telegram.PlayerTelegramApi;
import com.padle.core.integrations.telegram.TelegramBotJson.Acknowledge;
import com.padle.core.integrations.telegram.TelegramBotJson.ApiResponse;
import com.padle.core.integrations.telegram.TelegramBotJson.EditKeyboard;
import com.padle.core.integrations.telegram.TelegramBotJson.Keyboard;
import com.padle.core.integrations.telegram.TelegramBotJson.Send;
import java.util.List;
import java.util.Optional;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;
import org.springframework.http.HttpHeaders;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

public class HttpPlayerTelegramApi implements PlayerTelegramApi {
    private final boolean enabled;
    private final String botToken;
    private final RestTemplate http;

    public HttpPlayerTelegramApi(boolean enabled, String botToken, RestTemplate http) {
        this.enabled = enabled;
        this.botToken = botToken;
        this.http = http;
    }

    @Override
    public boolean available() {
        return enabled && botToken != null && !botToken.isBlank();
    }

    @Override
    public List<Update> updates(long offset) {
        var response = http.exchange(url("getUpdates") + "?offset=" + offset + "&limit=20&timeout=0",
                HttpMethod.GET, HttpEntity.EMPTY,
                new ParameterizedTypeReference<ApiResponse<List<TelegramBotJson.Update>>>() {}).getBody();
        if (response == null || !response.ok() || response.result() == null) {
            throw PollFailure.rejected(response == null || response.ok() ? null : response.errorCode());
        }
        return response.result().stream().map(TelegramBotJson.Update::toUpdate).toList();
    }

    @Override
    public Result send(long chatId, String text, List<List<Button>> buttons) {
        return send(chatId, text, buttons, List.of());
    }

    @Override
    public Result send(long chatId, String text, List<List<Button>> buttons, List<Entity> entities) {
        return submit("sendMessage", new HttpEntity<>(new Send(chatId, text, Keyboard.from(buttons), entities)));
    }

    @Override
    public Result sendPng(long chatId, String caption, byte[] png) {
        if (!available() || chatId <= 0 || caption == null || caption.isBlank()
                || caption.length() > 1024 || png == null || png.length == 0) {
            return new Result("FAILED", null);
        }
        var file = new ByteArrayResource(png) {
            @Override
            public String getFilename() {
                return "1-Padel.png";
            }
        };
        var body = new LinkedMultiValueMap<String, Object>();
        body.add("chat_id", Long.toString(chatId));
        body.add("caption", caption);
        body.add("document", file);
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        return submit("sendDocument", new HttpEntity<>(body, headers));
    }

    private Result submit(String method, HttpEntity<?> request) {
        try {
            var response = http.exchange(url(method), HttpMethod.POST, request,
                    new ParameterizedTypeReference<ApiResponse<TelegramBotJson.Message>>() {}).getBody();
            return sendResult(response);
        } catch (HttpStatusCodeException exception) {
            String state = exception.getStatusCode().value() == 403 ? "BLOCKED"
                    : exception.getStatusCode().is4xxClientError() ? "FAILED" : "UNKNOWN";
            return new Result(state, null);
        } catch (RestClientException exception) {
            // Ответ мог потеряться после принятия сообщения Telegram: повтор не выполняется.
            return new Result("UNKNOWN", null);
        }
    }

    private Result sendResult(ApiResponse<TelegramBotJson.Message> response) {
        if (response == null) {
            return new Result("UNKNOWN", null);
        }
        if (!response.ok()) {
            return Optional.ofNullable(response.errorCode()).filter(code -> code >= 400 && code < 500)
                    .map(code -> new Result(code == 403 ? "BLOCKED" : "FAILED", null))
                    .orElseGet(() -> new Result("UNKNOWN", null));
        }
        return Optional.ofNullable(response.result()).filter(message -> message.messageId() > 0)
                .map(message -> new Result("SENT", message.messageId())).orElseGet(() -> new Result("UNKNOWN", null));
    }

    @Override
    public void acknowledge(String callbackId, String text) {
        try {
            http.postForEntity(url("answerCallbackQuery"), new Acknowledge(callbackId, text), String.class);
        } catch (RestClientException exception) {
            // Сохранённое решение участника не зависит от подтверждения всплывающей подсказки.
        }
    }

    @Override
    public void editKeyboard(long chatId, long messageId, List<List<Button>> buttons) {
        try {
            http.postForEntity(url("editMessageReplyMarkup"),
                    new EditKeyboard(chatId, messageId, Keyboard.from(buttons)), String.class);
        } catch (RestClientException exception) {
            // Участие уже сохранено. Повторное нажатие может восстановить кнопки без повторной отправки сообщения.
        }
    }

    private String url(String method) {
        return "https://api.telegram.org/bot" + botToken + "/" + method;
    }
}
