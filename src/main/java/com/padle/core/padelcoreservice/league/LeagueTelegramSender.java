package com.padle.core.padelcoreservice.league;

import com.padle.core.application.league.LeagueAnnouncements.Destination;
import com.padle.core.application.league.LeagueAnnouncements.Dispatch;
import com.padle.core.application.telegram.PlayerTelegramApi;
import com.padle.core.integrations.telegram.HttpPlayerTelegramApi;
import com.padle.core.padelcoreservice.config.LeagueTelegramProperties;
import com.padle.core.padelcoreservice.config.PlayerTelegramProperties;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.net.URI;
import java.util.List;
import java.util.Optional;

@Component
public class LeagueTelegramSender {
    private final HttpPlayerTelegramApi api;

    public LeagueTelegramSender(LeagueTelegramProperties league, PlayerTelegramProperties players,
                                @Qualifier("telegramRestTemplate") RestTemplate http) {
        // Используем того же бота, но этот транспорт занимается только отправкой.
        api = new HttpPlayerTelegramApi(league.enabled(), players.botToken(), http);
    }

    public boolean available() {
        return api.available();
    }

    public PlayerTelegramApi.Result send(Destination destination, Dispatch item, Optional<URI> link, String button) {
        var buttons = link.map(uri -> List.of(List.of(PlayerTelegramApi.Button.link(button, uri.toString()))))
                .orElseGet(List::of);
        return api.sendRich(destination.chatId(), destination.threadId(), item.text(), item.richHtml(), buttons);
    }
}
