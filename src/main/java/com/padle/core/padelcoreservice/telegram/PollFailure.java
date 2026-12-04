package com.padle.core.padelcoreservice.telegram;

import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import javax.net.ssl.SSLException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;

/** Только безопасная причина: исходное исключение Telegram может содержать URL с токеном и тело ответа. */
final class PollFailure extends RestClientException {
    private final boolean immediate;

    private PollFailure(String reason, boolean immediate) {
        super(reason);
        this.immediate = immediate;
    }

    boolean immediate() {
        return immediate;
    }

    static PollFailure rejected(Integer code) {
        return code != null && code >= 400 && code <= 599
                ? status("Telegram", code) : new PollFailure("некорректный ответ Telegram", false);
    }

    static PollFailure from(RestClientException error) {
        if (error instanceof PollFailure known) {
            return known;
        }
        if (error instanceof RestClientResponseException response) {
            return status("HTTP", response.getStatusCode().value());
        }
        if (error instanceof ResourceAccessException network) {
            if (network.contains(SocketTimeoutException.class)) {
                return new PollFailure("таймаут", false);
            }
            if (network.contains(UnknownHostException.class)) {
                return new PollFailure("ошибка DNS", false);
            }
            if (network.contains(SSLException.class)) {
                return new PollFailure("ошибка TLS", false);
            }
            return new PollFailure("ошибка соединения", false);
        }
        return new PollFailure("ошибка чтения ответа", false);
    }

    private static PollFailure status(String source, int code) {
        return new PollFailure("%s %d".formatted(source, code), code == 401 || code == 403 || code == 409);
    }
}
