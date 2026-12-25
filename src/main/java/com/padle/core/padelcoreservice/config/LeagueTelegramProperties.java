package com.padle.core.padelcoreservice.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.net.URI;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

@ConfigurationProperties("app.league.telegram")
public record LeagueTelegramProperties(boolean enabled, URI miniAppLink, Long chatId, String language) {
    public LeagueTelegramProperties {
        if (miniAppLink != null && (!"https".equals(miniAppLink.getScheme())
                || !"t.me".equalsIgnoreCase(miniAppLink.getHost()) || miniAppLink.getUserInfo() != null)) {
            throw new IllegalArgumentException("Ожидалась HTTPS-ссылка на приложение в Telegram");
        }
        if (chatId != null && chatId >= 0) {
            throw new IllegalArgumentException("Для итогов лиги нужен групповой чат Telegram");
        }
        language = language == null || language.isBlank() ? "ru" : language;
        if (!Set.of("es", "ru", "en").contains(language)) {
            throw new IllegalArgumentException("Неизвестный язык итогов лиги");
        }
    }

    public Optional<URI> link() {
        return enabled ? Optional.ofNullable(miniAppLink) : Optional.empty();
    }

    public Locale locale() {
        return Locale.forLanguageTag(language);
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(LeagueTelegramProperties.class)
    static class Registration {}
}
