package com.padle.core.application.telegram;

import java.util.Locale;

public interface TelegramText {
    String eventName(String name, Locale locale);
    String text(String key, Locale locale, Object... args);
}
