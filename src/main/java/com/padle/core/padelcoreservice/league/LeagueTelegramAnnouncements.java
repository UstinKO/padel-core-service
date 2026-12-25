package com.padle.core.padelcoreservice.league;

import com.padle.core.application.league.LeagueAnnouncements;
import com.padle.core.application.league.LeagueStore.Player;
import com.padle.core.padelcoreservice.config.LeagueTelegramProperties;
import com.padle.core.padelcoreservice.controller.league.LeagueService.HistoryGame;
import org.springframework.context.MessageSource;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Component
public class LeagueTelegramAnnouncements {
    private static final int MAX_LENGTH = 3600;
    private static final ZoneId CLUB_TIME = ZoneId.of("America/Argentina/Buenos_Aires");
    private final LeagueTelegramProperties settings;
    private final LeagueAnnouncements queue;
    private final LeagueTelegramSender sender;
    private final MessageSource messages;

    public LeagueTelegramAnnouncements(LeagueTelegramProperties settings, LeagueAnnouncements queue,
                                       LeagueTelegramSender sender, MessageSource messages) {
        this.settings = settings;
        this.queue = queue;
        this.sender = sender;
        this.messages = messages;
    }

    public void enqueue(UUID dayId, List<HistoryGame> games, List<Player> roster) {
        if (settings.enabled() && settings.chatId() != null) {
            queue.enqueue(dayId, settings.chatId(), format(games, roster));
        }
    }

    @Scheduled(fixedDelay = 4000)
    public void deliverNext() {
        if (!settings.enabled() || settings.chatId() == null || !sender.available()) {
            return;
        }
        queue.claim(settings.chatId()).ifPresent(item -> {
            var result = sender.send(settings.chatId(), item.text(), settings.link(), label("telegram.player.menu.league"));
            queue.finish(item.id(), result.state(), result.messageId());
        });
    }

    private List<String> format(List<HistoryGame> games, List<Player> roster) {
        var names = roster.stream().collect(Collectors.toMap(Player::ref, player -> shortName(player.label())));
        var totals = new LinkedHashMap<String, Change>();
        var date = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
                .withLocale(settings.locale()).withZone(CLUB_TIME).format(games.get(0).playedAt());
        String heading = "1-PADEL · " + label("league.title") + " · " + date;
        List<String> lines = new ArrayList<>();
        for (var game : games) {
            var refs = game.score().players();
            List<String> sides = new ArrayList<>();
            for (int index = 0; index < refs.size(); index++) {
                String ref = refs.get(index);
                int before = game.opening().get(index);
                int after = game.closing().get(index);
                var previous = totals.get(ref);
                totals.put(ref, new Change(previous == null ? before : previous.before(), after));
                sides.add(names.get(ref) + " (" + signed(after - before) + ")");
            }
            lines.add(sides.get(0) + " + " + sides.get(1) + "  " + game.score().a() + ":" + game.score().b()
                    + "  " + sides.get(2) + " + " + sides.get(3));
        }
        lines.add("");
        lines.add(label("league.total"));
        totals.forEach((ref, change) -> lines.add(names.get(ref) + "  " + change.before() + " → " + change.after()
                + " (" + signed(change.after() - change.before()) + ")"));
        return pack(heading, lines);
    }

    private static List<String> pack(String heading, List<String> lines) {
        List<String> chunks = new ArrayList<>();
        var chunk = new StringBuilder(heading).append('\n');
        for (String line : lines) {
            if (chunk.length() + line.length() + 1 > MAX_LENGTH) {
                chunks.add(chunk.toString());
                chunk = new StringBuilder(heading).append('\n');
            }
            chunk.append('\n').append(line);
        }
        chunks.add(chunk.toString());
        return chunks;
    }

    private String label(String key) {
        return messages.getMessage(key, null, settings.locale());
    }

    private static String shortName(String name) {
        String line = name.replaceAll("\\s+", " ").strip();
        return line.codePointCount(0, line.length()) <= 32 ? line
                : line.substring(0, line.offsetByCodePoints(0, 31)) + "…";
    }

    private static String signed(int value) {
        return value > 0 ? "+" + value : Integer.toString(value);
    }

    private record Change(int before, int after) {}
}
