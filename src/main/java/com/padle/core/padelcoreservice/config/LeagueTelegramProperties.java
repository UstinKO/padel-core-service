package com.padle.core.padelcoreservice.config;

import com.padle.core.application.league.LeagueAnnouncements.Destination;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@ConfigurationProperties("app.league.telegram")
public record LeagueTelegramProperties(boolean enabled, URI miniAppLink, Long chatId, String language,
                                       Map<Integer, Route> destinations) {
    @ConstructorBinding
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
        destinations = destinations == null ? Map.of() : Map.copyOf(destinations);
        if (destinations.keySet().stream().anyMatch(league -> league < 1 || league > 3)) {
            throw new IllegalArgumentException("Чат можно назначить только для Liga 1–3");
        }
    }

    public LeagueTelegramProperties(boolean enabled, URI miniAppLink, Long chatId, String language) {
        this(enabled, miniAppLink, chatId, language, Map.of());
    }

    public record Route(Long chatId, Integer threadId) {
        public Route {
            if ((chatId != null && chatId >= 0) || (threadId != null && (threadId <= 0 || chatId == null))) {
                throw new IllegalArgumentException("Ожидался групповой чат Telegram и, при необходимости, его топик");
            }
        }
    }

    public Optional<URI> link() {
        return enabled ? Optional.ofNullable(miniAppLink) : Optional.empty();
    }

    public Optional<URI> link(Integer league) {
        if (league == null) return link();
        return link().map(uri -> UriComponentsBuilder.fromUri(uri).replaceQueryParam("startapp", "liga_" + league)
                .build(true).toUri());
    }

    public Optional<Destination> destination(Integer league) {
        if (!enabled) return Optional.empty();
        if (!hasLeagueRoutes()) return Optional.ofNullable(chatId).map(id -> new Destination(id, null));
        var route = league == null ? null : destinations.get(league);
        if (route == null || route.chatId() == null) return Optional.empty();
        return Optional.of(new Destination(route.chatId(), route.threadId()));
    }

    public List<Destination> activeDestinations() {
        if (!hasLeagueRoutes()) return destination(null).stream().toList();
        return destinations.keySet().stream().flatMap(league -> destination(league).stream()).distinct().toList();
    }

    private boolean hasLeagueRoutes() {
        return destinations.values().stream().anyMatch(route -> route.chatId() != null);
    }

    public Locale locale() {
        return Locale.forLanguageTag(language);
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(LeagueTelegramProperties.class)
    static class Registration {}
}
