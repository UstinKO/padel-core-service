package com.padle.core.application.vouchers;

import com.padle.core.application.conduct.history.ConductVersions;
import com.padle.core.application.results.ResultExportSource;
import com.padle.core.application.results.ResultExportSource.Inputs;
import com.padle.core.application.results.ResultExportSource.Match;
import com.padle.core.application.results.ResultExportSource.Profile;
import com.padle.core.application.results.ResultExportSource.Team;
import com.padle.core.application.results.ResultReport.Standing;
import com.padle.core.application.results.ResultReportBuilder.Rankings;
import com.padle.core.application.tournament.AmericanoFinalOrder;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static com.padle.core.application.vouchers.VoucherAwards.*;
import static com.padle.core.application.vouchers.VoucherAwards.Failure.*;

@Service
public class VoucherPodium {
    private final ResultExportSource source;
    private final Rankings rankings;
    private final ConductVersions versions;
    private final VoucherStore store;

    public VoucherPodium(ResultExportSource source, Rankings rankings, ConductVersions versions, VoucherStore store) {
        this.source = source;
        this.rankings = rankings;
        this.versions = versions;
        this.store = store;
    }

    public Podium read(long tournament) {
        var data = source.find(tournament, false).orElseThrow(() -> new Rejected(NOT_FOUND));
        var event = data.event();
        require(event.active() && "FINALIZADO".equals(event.status()) && !data.matches().isEmpty(), UNFINISHED);
        require(data.matches().stream().allMatch(match -> "COMPLETED".equals(match.status())
                && match.score1() != null && match.score2() != null), UNFINISHED);
        var winners = switch (event.format()) {
            case "AMERICANO_TEAMS" -> pairs(data);
            case "KING_OF_COURT" -> {
                require(data.king() != null && data.king().finished(), UNFINISHED);
                yield singles(data, rankings.king(data.king().id()));
            }
            case "AMERICANO" -> {
                require("INDIVIDUAL".equals(event.modality()) && rankings.americanoInitialized(tournament), UNFINISHED);
                var order = Optional.ofNullable(event.finalOrder()).map(AmericanoFinalOrder::valueOf)
                        .orElse(AmericanoFinalOrder.SCORE_DESC);
                yield singles(data, rankings.americano(tournament, order));
            }
            default -> throw new Rejected(AMBIGUOUS);
        };
        require(winners.stream().map(Winner::playerId).filter(Objects::nonNull).distinct().count()
                == winners.stream().filter(person -> person.playerId() != null).count(), AMBIGUOUS);
        return new Podium(tournament, event.name(), event.category(), event.club(), event.date(),
                event.timeZone(), versions.revision(tournament), winners);
    }

    private List<Winner> singles(Inputs data, Map<Long, Standing> standings) {
        return IntStream.rangeClosed(1, 2).mapToObj(place -> {
            long id = unique(standings, place);
            var ranked = standings.get(id);
            boolean king = "KING_OF_COURT".equals(data.event().format());
            require(ranked.totalPoints() != null && standings.values().stream()
                    .filter(other -> tied(ranked, other, king)).count() == 1, AMBIGUOUS);
            require(data.matches().stream().anyMatch(m -> m.first().contains(id) || m.second().contains(id)), AMBIGUOUS);
            return player(data, "p" + id, place, id);
        }).toList();
    }

    // Рейтинг нумерует и равные строки. Проверяем равенство, не пересчитывая места.
    private boolean tied(Standing a, Standing b, boolean king) {
        if (!Objects.equals(a.totalPoints(), b.totalPoints())) return false;
        return king || Objects.equals(a.wins(), b.wins())
                && Objects.equals(a.pointDifference(), b.pointDifference()) && Objects.equals(a.losses(), b.losses());
    }

    private long unique(Map<Long, Standing> standings, int place) {
        var ids = standings.entrySet().stream().filter(e -> Objects.equals(e.getValue().position(), place))
                .map(Map.Entry::getKey).toList();
        require(ids.size() == 1, AMBIGUOUS);
        return ids.get(0);
    }

    private List<Winner> pairs(Inputs data) {
        var finals = data.matches().stream().filter(m -> "FINAL".equals(m.stage()) || "PLACEMENT_1".equals(m.stage())).toList();
        require(finals.size() == 1 || finals.isEmpty() && data.hasTeamCircleRound(), AMBIGUOUS);
        var table = data.hasTeamCircleRound() ? rankings.circleTeams(data.event().id()) : Map.<Long, Standing>of();
        return IntStream.rangeClosed(1, 2).boxed().flatMap(place -> {
            if (finals.isEmpty()) {
                var team = team(data, unique(table, place));
                return pair(data, team, Stream.of(team.first(), team.second()).filter(Objects::nonNull).toList(), place);
            }
            Match game = finals.get(0);
            require(!game.score1().equals(game.score2()) && game.technical() == null
                    && game.team1() != null && game.team2() != null && !game.team1().equals(game.team2()), AMBIGUOUS);
            boolean left = (game.score1() > game.score2()) == (place == 1);
            var team = team(data, left ? game.team1() : game.team2());
            require(!data.hasTeamCircleRound() || unique(table, place) == team.id(), AMBIGUOUS);
            return pair(data, team, left ? game.first() : game.second(), place);
        }).toList();
    }

    private Team team(Inputs data, long id) {
        return data.teams().stream().filter(t -> t.id() == id).findFirst().orElseThrow(() -> new Rejected(AMBIGUOUS));
    }

    private Stream<Winner> pair(Inputs data, Team team, List<Long> ids, int place) {
        String slot = "t" + team.id() + "-";
        require(ids.size() == 2 || ids.size() == 1 && team.second() == null && team.guestName() != null
                && !team.guestName().isBlank() && ids.get(0).equals(team.first()), AMBIGUOUS);
        var first = player(data, slot + 1, place, ids.get(0));
        var second = ids.size() == 2 ? player(data, slot + 2, place, ids.get(1))
                : new Winner(slot + 2, null, place, team.guestName().strip(), "es");
        return Stream.of(first, second);
    }

    private Winner player(Inputs data, String slot, int place, long id) {
        Profile profile = data.profiles().stream().filter(p -> p.id() == id)
                .findFirst().orElseThrow(() -> new Rejected(AMBIGUOUS));
        require(!Set.of("CANCELLED", "NO_SHOW", "WAITLIST").contains(profile.status()), AMBIGUOUS);
        var name = (Objects.toString(profile.firstName(), "") + " " + Objects.toString(profile.lastName(), "")).strip();
        require(!name.isBlank(), AMBIGUOUS);
        return new Winner(slot, id, place, name, store.language(id));
    }
}
