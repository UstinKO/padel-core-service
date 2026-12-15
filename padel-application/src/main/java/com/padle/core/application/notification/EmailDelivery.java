package com.padle.core.application.notification;

import java.util.Locale;
import java.util.Map;

/** Синхронный выходной порт. Момент вызова и повторы определяет прикладной сценарий. */
public interface EmailDelivery {
    String render(String template, Locale locale, Map<String, Object> variables);

    void sendHtml(String recipient, String subject, String body);

    void sendText(String recipient, String subject, String body);

    /** Ошибка подготовки или отправки письма с сохранением причины адаптера. */
    final class Failure extends RuntimeException {
        public Failure(Exception cause) {
            super(cause.getMessage(), cause);
        }
    }
}
