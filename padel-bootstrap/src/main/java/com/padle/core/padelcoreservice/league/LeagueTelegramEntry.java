package com.padle.core.padelcoreservice.league;

import com.padle.core.application.telegram.PlayerTelegramApi.Button;
import com.padle.core.application.telegram.LeagueTelegramLinks;
import com.padle.core.padelcoreservice.config.LeagueTelegramProperties;
import com.padle.core.padelcoreservice.telegram.PlayerTelegramMessages;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

@Component
public class LeagueTelegramEntry implements LeagueTelegramLinks {
    private final LeagueTelegramProperties settings;
    private final PlayerTelegramMessages messages;

    public LeagueTelegramEntry(LeagueTelegramProperties settings, PlayerTelegramMessages messages) {
        this.settings = settings;
        this.messages = messages;
    }

    public Stream<List<Button>> buttons(Locale locale) {
        return settings.link().stream().map(url ->
                List.of(Button.link(messages.text("menu.league", locale), url.toString())));
    }
}
