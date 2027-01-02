package com.padle.core.application.telegram;

import java.util.Locale;
import java.util.Set;

public final class TelegramLocale {
    private TelegramLocale() {}

    public static Locale forLanguage(String value) {
        String language = Locale.forLanguageTag(value == null ? "es" : value).getLanguage();
        return Locale.forLanguageTag(Set.of("es", "ru", "en").contains(language) ? language : "es");
    }
}
