package com.padle.core.padelcoreservice.league;

import com.padle.core.application.league.LeagueAnnouncements;
import com.padle.core.application.league.LeagueAnnouncements.Destination;
import com.padle.core.application.league.LeagueStore.Player;
import com.padle.core.application.telegram.PlayerTelegramConnections;
import com.padle.core.padelcoreservice.config.LeagueTelegramProperties;
import com.padle.core.padelcoreservice.controller.league.LeagueService.HistoryGame;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

import java.text.BreakIterator;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Component
public class LeagueTelegramAnnouncements {
    private static final int PLAIN_LIMIT = 4000;
    private static final int SET_FULL_NAME_LIMIT = 16;
    private static final Pattern TELEGRAM_NAME = Pattern.compile("@[A-Za-z0-9_]{5,32}");
    private static final ZoneId CLUB_TIME = ZoneId.of("America/Argentina/Buenos_Aires");
    private final LeagueTelegramProperties settings;
    private final LeagueAnnouncements queue;
    private final LeagueTelegramSender sender;
    private final MessageSource messages;
    private final PlayerTelegramConnections connections;
    private final long scorekeeperId;

    public LeagueTelegramAnnouncements(LeagueTelegramProperties settings, LeagueAnnouncements queue,
                                       LeagueTelegramSender sender, MessageSource messages,
                                       PlayerTelegramConnections connections,
                                       @Value("${app.league.score-entry-account-id}") long scorekeeperId) {
        this.settings = settings;
        this.queue = queue;
        this.sender = sender;
        this.messages = messages;
        this.connections = connections;
        this.scorekeeperId = scorekeeperId;
    }

    public void enqueue(UUID dayId, Integer league, List<HistoryGame> games, List<Player> roster) {
        settings.destination(league).or(this::privateDestination).ifPresent(destination -> {
            var message = format(league, games, roster);
            queue.enqueue(dayId, destination, league, message.text(), message.html());
        });
    }

    @Scheduled(fixedDelay = 4000)
    public void deliverNext() {
        if (!sender.available()) return;
        var destinations = settings.activeDestinations();
        if (destinations.isEmpty()) destinations = privateDestination().stream().toList();
        for (var destination : destinations) {
            queue.claim(destination).ifPresent(item -> {
                var result = sender.send(destination, item, settings.link(item.league()), label("league.new"));
                queue.finish(item.id(), result.state(), result.messageId());
            });
        }
    }

    private Optional<Destination> privateDestination() {
        if (!settings.enabled() || scorekeeperId <= 0 || !settings.activeDestinations().isEmpty()) {
            return Optional.empty();
        }
        return connections.connection(scorekeeperId)
                .filter(connection -> connection.enabled() && connection.userId() > 0
                        && connection.chatId() == connection.userId())
                .map(connection -> new Destination(connection.chatId(), null));
    }

    private Message format(Integer league, List<HistoryGame> games, List<Player> roster) {
        var players = roster.stream().collect(Collectors.toMap(Player::ref, Function.identity()));
        var totals = new LinkedHashMap<String, Change>();
        var date = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
                .withLocale(settings.locale()).withZone(CLUB_TIME).format(games.get(0).playedAt());
        String heading = label("league.title") + (league == null ? "" : " " + league) + " · " + date;
        String sets = label("league.telegramSets");
        String total = label("league.telegramTotal");
        var html = new StringBuilder("<h2>").append(escape(heading)).append("</h2><p><b>")
                .append(escape(sets)).append("</b></p><table striped compact>");
        var plainSets = new StringBuilder();
        List<String> scores = new ArrayList<>();
        for (var game : games) {
            var refs = game.score().players();
            var plainPlayers = new ArrayList<String>();
            var formattedPlayers = new ArrayList<String>();
            for (int index = 0; index < refs.size(); index++) {
                String ref = refs.get(index);
                int before = game.opening().get(index);
                int after = game.closing().get(index);
                var previous = totals.get(ref);
                totals.put(ref, new Change(previous == null ? before : previous.before(), after));
                var player = players.get(ref);
                String delta = signed(after - before);
                String name = setName(player);
                plainPlayers.add(name + " (" + delta + ")");
                formattedPlayers.add(linkedName(player, name) + " <b>" + delta + "</b>");
            }
            String score = game.score().a() + ":" + game.score().b();
            scores.add(score);
            html.append("<tr><td>").append(formattedPlayers.get(0)).append("<br>").append(formattedPlayers.get(1))
                    .append("</td><td align=\"center\" valign=\"middle\"><b>").append(score)
                    .append("</b></td><td align=\"right\">").append(formattedPlayers.get(2)).append("<br>")
                    .append(formattedPlayers.get(3)).append("</td></tr>");
            plainSets.append('\n').append(score).append('\n').append(plainPlayers.get(0)).append(" + ")
                    .append(plainPlayers.get(1)).append('\n').append(plainPlayers.get(2)).append(" + ").append(plainPlayers.get(3)).append('\n');
        }
        html.append("</table><hr/><p><b>").append(escape(total)).append("</b></p><table striped compact>");
        var plainTotal = new StringBuilder("\n").append(total);
        totals.forEach((ref, change) -> {
            String delta = signed(change.after() - change.before());
            var player = players.get(ref);
            String name = cleanName(player.displayName());
            html.append("<tr><td>").append(linkedName(player, name)).append("</td><td align=\"right\">")
                    .append(change.before()).append("&nbsp;→&nbsp;<b>").append(change.after())
                    .append("</b></td><td align=\"right\"><b>").append(delta).append("</b></td></tr>");
            plainTotal.append('\n').append(name).append("  ").append(change.before())
                    .append(" → ").append(change.after()).append("  (").append(delta).append(')');
        });
        html.append("</table>");
        String plain = heading + "\n\n" + sets + plainSets + plainTotal;
        if (plain.length() > PLAIN_LIMIT) {
            plain = heading + "\n\n" + sets + "\n" + String.join(" · ", scores) + "\n" + plainTotal;
        }
        return new Message(plain, html.toString());
    }

    private String label(String key) {
        return messages.getMessage(key, null, settings.locale());
    }

    private static String linkedName(Player player, String name) {
        String caption = escape(name);
        String handle = player.label().strip();
        return TELEGRAM_NAME.matcher(handle).matches()
                ? "<a href=\"https://t.me/" + handle.substring(1) + "\">" + caption + "</a>"
                : caption;
    }

    private static String setName(Player player) {
        String name = cleanName(player.displayName());
        if (name.codePointCount(0, name.length()) <= SET_FULL_NAME_LIMIT) return name;
        if (player.firstName().isEmpty() || player.lastName().isEmpty()) {
            return name.substring(0, name.offsetByCodePoints(0, SET_FULL_NAME_LIMIT - 1)) + "…";
        }
        var letters = BreakIterator.getCharacterInstance(Locale.ROOT);
        letters.setText(player.firstName());
        return player.firstName().substring(0, letters.next()) + ". " + cleanName(player.lastName());
    }

    private static String cleanName(String value) {
        return value.replaceAll("\\s+", " ").strip();
    }

    private static String escape(String value) {
        return HtmlUtils.htmlEscape(value, "UTF-8");
    }

    private static String signed(int value) {
        if (value == 0) return "0";
        return value > 0 ? "+" + value : "−" + Math.abs(value);
    }

    private record Change(int before, int after) {}
    private record Message(String text, String html) {}
}
