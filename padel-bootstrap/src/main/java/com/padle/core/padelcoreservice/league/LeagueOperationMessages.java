package com.padle.core.padelcoreservice.league;

import com.padle.core.application.league.LeagueOperationsStore.Poll;
import com.padle.core.application.league.LeagueReport;
import com.padle.core.application.league.LeagueOperations;
import com.padle.core.application.league.LeagueOperations.Content;
import com.padle.core.application.league.LeagueReportPeriod.Kind;
import com.padle.core.application.league.LeagueStore.Player;
import com.padle.core.application.telegram.PlayerTelegramConnections.Connection;
import com.padle.core.padelcoreservice.config.LeagueTelegramProperties;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static com.padle.core.application.league.LeagueReportPeriod.CLUB_TIME;

@Component
public class LeagueOperationMessages implements LeagueOperations.Messages {
    private static final int ROWS_PER_MESSAGE = 24;
    private final MessageSource messages;
    private final LeagueTelegramProperties routes;

    public LeagueOperationMessages(MessageSource messages, LeagueTelegramProperties routes) {
        this.messages = messages;
        this.routes = routes;
    }

    public List<Content> reports(int league, LeagueReport report) {
        var period = report.period();
        var date = DateTimeFormatter.ofPattern("d MMM", routes.locale());
        String span = date.format(period.first()) + " — " + date.format(period.after().minusDays(1));
        String title = "LIGA " + league + " · " + text(period.kind()==Kind.WEEK ? "weekly" : "monthly");
        String asOf = report.asOf().equals(period.end()) ? "" : " · "
                + text("asOf", DateTimeFormatter.ofPattern("d MMM HH:mm", routes.locale()).withZone(CLUB_TIME).format(report.asOf()));
        String award = period.kind()==Kind.WEEK ? "week" : "month";
        String leaders = report.leaders().isEmpty() ? "" : text(award+(report.leaders().size()==1 ? "Single" : "Leader"),
                report.leaders().stream().map(row -> cut(row.label(),30)).collect(Collectors.joining(", ")),
                signed(report.leaders().get(0).gain()));
        int series = Math.max(1, (report.players().size() + ROWS_PER_MESSAGE - 1) / ROWS_PER_MESSAGE);
        var parts = new ArrayList<Content>();
        for (int chunk=0; chunk<series; chunk++) {
            String heading = title + (series==1 ? "" : " · " + (chunk+1) + "/" + series);
            var plain = new StringBuilder(heading).append('\n').append(span).append(asOf);
            var rich = new StringBuilder("<h2>").append(escape(heading)).append("</h2><p>")
                    .append(escape(span+asOf)).append("</p>");
            if (chunk==0 && !leaders.isEmpty()) {
                plain.append("\n\n").append(leaders);
                rich.append("<p><b>").append(escape(leaders)).append("</b></p>");
            }
            if (report.players().isEmpty()) {
                plain.append("\n\n").append(text("noPlayers"));
                rich.append("<p>").append(escape(text("noPlayers"))).append("</p>");
            } else {
                rich.append("<table striped compact><tr><td><b>").append(escape(text("player"))).append("</b></td><td><b>")
                        .append(escape(text("sets"))).append("</b></td><td><b>").append(escape(text("rating")))
                        .append("</b></td><td><b>").append(escape(text("change"))).append("</b></td></tr>");
                plain.append("\n\n").append(text("player")).append(" · ").append(text("sets")).append(" · ")
                        .append(text("rating")).append(" · ").append(text("change"));
                int start = chunk*ROWS_PER_MESSAGE;
                for (int index=start; index<Math.min(start+ROWS_PER_MESSAGE, report.players().size()); index++) {
                    var row = report.players().get(index);
                    plain.append('\n').append(index+1).append(". ").append(cut(row.label(),32)).append(" · ")
                            .append(row.sets()).append(" · ").append(row.rating()).append(" · ").append(signed(row.gain()));
                    rich.append("<tr><td>").append(name(row.label(), 28)).append("</td><td align=\"right\">")
                            .append(row.sets()).append("</td><td align=\"right\"><b>").append(row.rating())
                            .append("</b></td><td align=\"right\"><b>").append(signed(row.gain())).append("</b></td></tr>");
                }
                rich.append("</table>");
            }
            parts.add(new Content(plain.toString(), rich.toString()));
        }
        return parts;
    }

    public Content poll(Poll poll, boolean closed) {
        var b = poll.booking();
        String heading = "LIGA " + b.league() + " · " + text(closed ? "closed" : "signup");
        String club = b.club() + " · " + text("court", b.court());
        String date = date(poll.plays());
        var plain = new StringBuilder(heading).append('\n').append(date).append('\n').append(club);
        var html = new StringBuilder("<h2>").append(escape(heading)).append("</h2><p>").append(escape(date))
                .append("<br>").append(escape(club)).append("</p>");
        if (!b.description().isBlank()) {
            plain.append("\n\n").append(b.description());
            html.append("<p>").append(escape(b.description())).append("</p>");
        }
        if (!closed) {
            String deadline = text("deadline", date(poll.closes()));
            plain.append("\n\n").append(deadline);
            html.append("<p>").append(escape(deadline)).append("</p>");
        }
        return new Content(plain.toString(), html.toString());
    }

    public Content result(Poll poll, Map<String,Player> roster, Map<Long,Connection> links) {
        var b = poll.booking();
        String heading = "LIGA " + b.league() + " · " + text("lineup");
        String place = b.club() + " · " + text("court", b.court());
        String date = date(poll.plays());
        var plain = new StringBuilder(heading).append('\n').append(date).append('\n').append(place).append('\n');
        var html = new StringBuilder("<h2>").append(escape(heading)).append("</h2><p>").append(escape(date))
                .append("<br>").append(escape(place)).append("</p>");
        appendPlayers(plain,html,poll.selected(),roster,links);
        if (poll.selected().size()<4) {
            String open = text("openPlaces", 4-poll.selected().size());
            plain.append('\n').append(open);
            html.append("<p>").append(escape(open)).append("</p>");
        }
        if (!poll.reserve().isEmpty()) {
            plain.append("\n\n").append(text("reserve"));
            html.append("<p><b>").append(escape(text("reserve"))).append("</b></p>");
            appendPlayers(plain,html,poll.reserve().stream().limit(36).toList(),roster,links);
            if (poll.reserve().size()>36) {
                String more = text("moreReserve", poll.reserve().size()-36);
                plain.append('\n').append(more);
                html.append("<p>").append(escape(more)).append("</p>");
            }
        }
        if (!poll.note().isBlank()) {
            plain.append("\n\n").append(poll.note());
            html.append("<p>").append(escape(poll.note()).replace("\n","<br>")).append("</p>");
        }
        return new Content(plain.toString(),html.toString());
    }

    private void appendPlayers(StringBuilder plain, StringBuilder html, List<String> refs,
                               Map<String, Player> roster, Map<Long,Connection> links) {
        if (refs.isEmpty()) return;
        html.append("<p>");
        int index = 0;
        for (String ref : refs) {
            var player = roster.get(ref);
            if (player == null) continue;
            var link = player.accountId() == null ? null : links.get(player.accountId());
            String label = cut(player.label(),32);
            if (index>0) html.append("<br>");
            String prefix = ++index + ". ";
            plain.append('\n').append(prefix).append(label);
            html.append(prefix);
            if (link != null && link.enabled() && link.userId()>0) {
                html.append("<a href=\"tg://user?id=").append(link.userId()).append("\">")
                        .append(escape(label)).append("</a>");
            } else {
                html.append(name(player.label(),32));
            }
        }
        html.append("</p>");
    }

    public String text(String key, Object... args) {
        return messages.getMessage("league.operations."+key, args, routes.locale());
    }

    private String date(java.time.Instant time) {
        return DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM,FormatStyle.SHORT)
                .withLocale(routes.locale()).withZone(CLUB_TIME).format(time);
    }

    private static String name(String value, int limit) {
        String caption = escape(cut(value,limit));
        return value.matches("@[A-Za-z0-9_]{5,32}")
                ? "<a href=\"https://t.me/"+value.substring(1)+"\">"+caption+"</a>" : caption;
    }

    private static String cut(String value, int limit) {
        String clean = value.replaceAll("\\s+"," ").strip();
        return clean.codePointCount(0,clean.length())<=limit ? clean : clean.substring(0,clean.offsetByCodePoints(0,limit-1))+"…";
    }

    private static String escape(String value) { return HtmlUtils.htmlEscape(value,"UTF-8"); }
    private static String signed(int value) { return value>0 ? "+"+value : value<0 ? "−"+-(long)value : "0"; }

}
