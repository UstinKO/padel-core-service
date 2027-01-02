package com.padle.core.padelcoreservice.league;

import com.padle.core.application.league.LeagueAnnouncements.Destination;
import com.padle.core.application.league.LeagueAnnouncements.Dispatch;
import com.padle.core.application.league.LeagueOperationsStore.Message;
import com.padle.core.application.telegram.PlayerTelegramApi;
import com.padle.core.integrations.telegram.HttpPlayerTelegramApi;
import com.padle.core.padelcoreservice.config.LeagueTelegramProperties;
import com.padle.core.padelcoreservice.config.PlayerTelegramProperties;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.net.URI;
import java.util.List;
import java.util.Optional;

@Component
public class LeagueTelegramSender {
    private final HttpPlayerTelegramApi api;

    public LeagueTelegramSender(LeagueTelegramProperties league, PlayerTelegramProperties players,
                                @Qualifier("telegramRestTemplate") RestTemplate http,
                                @Value("${telegram.players.api-base-url:https://api.telegram.org}") String baseUrl) {
        // Используем того же бота, но этот транспорт занимается только отправкой.
        api = new HttpPlayerTelegramApi(league.enabled(), players.botToken(), http, baseUrl);
    }

    public PlayerTelegramApi.Result sendOperation(
            Message message,
            List<List<PlayerTelegramApi.Button>> buttons) {
        var destination = message.destination();
        if (message.telegramMessage() != null) {
            return api.editRich(destination.chatId(), message.telegramMessage(), message.text(), message.html(), buttons);
        }
        return api.sendRich(destination.chatId(), destination.threadId(), message.text(), message.html(), buttons);
    }

    public boolean available() {
        return api.available();
    }

    public PlayerTelegramApi.Result send(Destination destination, Dispatch item, Optional<URI> link, String button) {
        var buttons = link.map(uri -> List.of(List.of(PlayerTelegramApi.Button.link(button, uri.toString()))))
                .orElseGet(List::of);
        if (item.photo() != null) {
            return api.sendRichWithPhoto(destination.chatId(), destination.threadId(), item.text(), item.richHtml(),
                    item.photo().jpeg(), item.photo().caption(), buttons);
        }
        return api.sendRich(destination.chatId(), destination.threadId(), item.text(), item.richHtml(), buttons);
    }
}
