package com.padle.core.application.league;

import com.padle.core.application.league.LeagueStore.Game;
import com.padle.core.application.league.LeagueStore.Player;
import com.padle.core.application.league.LeagueStore.RatingAdjustment;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

public record LeagueReport(LeagueReportPeriod period, Instant asOf, List<Row> players,
                           List<Row> leaders, Map<LocalDate,Integer> days) {
    public record Row(String ref, String label, int rating, int gain, int sets) {}

    public static LeagueReport calculate(LeagueReportPeriod period, Instant asOf, int league,
                                         List<Player> roster, List<Game> archive, List<Game> live,
                                         List<RatingAdjustment> adjustments) {
        var ratings = new HashMap<String,Integer>();
        var gains = new HashMap<String,Integer>();
        var counts = new HashMap<String,Integer>();
        var days = new TreeMap<LocalDate,Integer>();
        var selected = roster.stream().filter(p -> !p.archived() && p.league() != null && p.league() == league).toList();
        roster.forEach(player -> ratings.put(player.ref(), player.baseline()));
        var refs = selected.stream().map(Player::ref).collect(Collectors.toSet());
        var changes = new ArrayDeque<>(adjustments.stream().filter(a -> a.recordedAt().isBefore(asOf)).toList());
        for (var item : archive) {
            if (item.playedAt().isBefore(asOf)) sum(period, item, refs, gains, counts, days);
        }
        for (var item : live) {
            if (!item.playedAt().isBefore(asOf)) break;
            while (!changes.isEmpty() && changes.getFirst().recordedAt().isBefore(item.playedAt())) {
                var change = changes.removeFirst();
                ratings.put(change.ref(), change.rating());
            }
            if (item.voided()) continue;
            for (int index=0; index<item.closing().size(); index++) {
                ratings.put(item.score().players().get(index), item.closing().get(index));
            }
            sum(period, item, refs, gains, counts, days);
        }
        changes.forEach(change -> ratings.put(change.ref(), change.rating()));
        var rows = selected.stream().map(p -> new Row(p.ref(), p.displayName(), ratings.get(p.ref()),
                gains.getOrDefault(p.ref(),0), counts.getOrDefault(p.ref(),0)))
                .sorted(Comparator.comparingInt(Row::rating).reversed().thenComparing(Row::label).thenComparing(Row::ref))
                .toList();
        int maximum = rows.stream().mapToInt(Row::gain).max().orElse(0);
        var leaders = maximum > 0 ? rows.stream().filter(row -> row.gain()==maximum).toList() : List.<Row>of();
        return new LeagueReport(period, asOf, rows, leaders, days);
    }

    private static void sum(LeagueReportPeriod period, Game game, Set<String> refs,
                            Map<String,Integer> gains, Map<String,Integer> counts, Map<LocalDate,Integer> days) {
        if (game.voided() || game.playedAt().isBefore(period.start()) || game.score().players().size()!=4) return;
        boolean inLeague = false;
        for (int index=0; index<4; index++) {
            String ref = game.score().players().get(index);
            if (!refs.contains(ref)) continue;
            inLeague = true;
            gains.merge(ref, game.closing().get(index)-game.opening().get(index), Integer::sum);
            counts.merge(ref, 1, Integer::sum);
        }
        if (inLeague) days.merge(LocalDate.ofInstant(game.playedAt(), LeagueReportPeriod.CLUB_TIME), 1, Integer::sum);
    }
}
