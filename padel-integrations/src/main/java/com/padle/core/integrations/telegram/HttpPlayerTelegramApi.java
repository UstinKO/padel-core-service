package com.padle.core.integrations.telegram;

import com.padle.core.application.telegram.PlayerTelegramApi;
import com.padle.core.integrations.telegram.TelegramBotJson.Acknowledge;
import com.padle.core.integrations.telegram.TelegramBotJson.ApiResponse;
import com.padle.core.integrations.telegram.TelegramBotJson.EditKeyboard;
import com.padle.core.integrations.telegram.TelegramBotJson.EditRich;
import com.padle.core.integrations.telegram.TelegramBotJson.Keyboard;
import com.padle.core.integrations.telegram.TelegramBotJson.RichMessage;
import com.padle.core.integrations.telegram.TelegramBotJson.Send;
import com.padle.core.integrations.telegram.TelegramBotJson.SendRich;
import java.net.URI;
import java.util.List;
import java.util.Locale;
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
    private final String apiBase;

    public HttpPlayerTelegramApi(boolean enabled, String botToken, RestTemplate http) {
        this(enabled, botToken, http, "https://api.telegram.org");
    }

    public HttpPlayerTelegramApi(boolean enabled, String botToken, RestTemplate http, String apiBase) {
        this.enabled = enabled;
        this.botToken = botToken;
        this.http = http;
        var uri = URI.create(apiBase);
        boolean fixture = "fixture".equals(botToken) && "http".equals(uri.getScheme())
                && uri.getHost() != null && List.of("127.0.0.1", "localhost", "host.docker.internal").contains(uri.getHost())
                && uri.getPort() > 0 && uri.getPath().isEmpty()
                && uri.getUserInfo() == null && uri.getQuery() == null && uri.getFragment() == null;
        if (!"https://api.telegram.org".equals(apiBase) && !fixture) {
            throw new IllegalArgumentException("Недопустимый адрес Telegram API");
        }
        this.apiBase = apiBase;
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
        return sendText(chatId, null, text, Keyboard.from(buttons), entities);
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
        try {
            return sendResult(http.exchange(url("sendDocument"), HttpMethod.POST, new HttpEntity<>(body, headers),
                    new ParameterizedTypeReference<ApiResponse<TelegramBotJson.Message>>() {}).getBody());
        } catch (HttpStatusCodeException exception) {
            return rejectedSend(exception);
        } catch (RestClientException exception) {
            return new Result("UNKNOWN", null);
        }
    }

    public Result sendRich(long chatId, Integer threadId, String text, String html, List<List<Button>> buttons) {
        var keyboard = Keyboard.from(buttons);
        if (html == null) return sendText(chatId, threadId, text, keyboard, List.of());
        try {
            var response = post("sendRichMessage", new SendRich(chatId, threadId, new RichMessage(html), keyboard));
            if (response == null || response.ok() || !formatRejected(response.errorCode())) return sendResult(response);
        } catch (HttpStatusCodeException exception) {
            if (!formatRejected(exception.getStatusCode().value())) return rejectedSend(exception);
        } catch (RestClientException exception) {
            return new Result("UNKNOWN", null);
        }
        // Обычный текст допустим только после явного отказа: при потере ответа могли уже отправить таблицу.
        return sendText(chatId, threadId, text, keyboard, List.of());
    }

    public Result editRich(long chatId, long messageId, String text, String html, List<List<Button>> buttons) {
        var keyboard = Keyboard.from(buttons);
        if (html != null) {
            try {
                var response = post("editMessageText", new EditRich(chatId, messageId, null, new RichMessage(html), keyboard));
                if (response == null || response.ok() || !formatRejected(response.errorCode())) return sendResult(response);
            } catch (HttpStatusCodeException exception) {
                if (unchanged(exception)) return new Result("SENT", messageId);
                if (exception.getStatusCode().value() != 400) return rejectedSend(exception);
            } catch (RestClientException exception) {
                return new Result("UNKNOWN", null);
            }
        }
        try {
            return sendResult(post("editMessageText", new EditRich(chatId, messageId, text, null, keyboard)));
        } catch (HttpStatusCodeException exception) {
            return unchanged(exception) ? new Result("SENT", messageId) : rejectedSend(exception);
        } catch (RestClientException exception) {
            return new Result("UNKNOWN", null);
        }
    }

    private static boolean unchanged(HttpStatusCodeException exception) {
        return exception.getStatusCode().value() == 400
                && exception.getResponseBodyAsString().toLowerCase(Locale.ROOT).contains("message is not modified");
    }

    private Result sendText(long chatId, Integer threadId, String text, Keyboard keyboard, List<Entity> entities) {
        try {
            return sendResult(post("sendMessage", new Send(chatId, threadId, text, keyboard, entities)));
        } catch (HttpStatusCodeException exception) {
            return rejectedSend(exception);
        } catch (RestClientException exception) {
            // Ответ мог потеряться после принятия сообщения Telegram: повтор не выполняется.
            return new Result("UNKNOWN", null);
        }
    }

    private ApiResponse<TelegramBotJson.Message> post(String method, Object body) {
        return http.exchange(url(method), HttpMethod.POST, new HttpEntity<>(body),
                new ParameterizedTypeReference<ApiResponse<TelegramBotJson.Message>>() {}).getBody();
    }

    private static boolean formatRejected(Integer code) {
        return code != null && (code == 400 || code == 404);
    }

    private static Result rejectedSend(HttpStatusCodeException exception) {
        String state = exception.getStatusCode().value() == 403 ? "BLOCKED"
                : exception.getStatusCode().is4xxClientError() ? "FAILED" : "UNKNOWN";
        return new Result(state, null);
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
        return apiBase + "/bot" + botToken + "/" + method;
    }
}
