package com.padle.core.padelcoreservice.service.americano;

import com.padle.core.application.roundrobin.RoundRobinScoring;
import com.padle.core.application.roundrobin.RoundRobinStorage.Match;
import com.padle.core.application.roundrobin.RoundRobinStorage.Round;
import com.padle.core.application.roundrobin.RoundRobinStorage.Team;

import com.padle.core.padelcoreservice.dto.americano.RoundRobinStandingDto;
import com.padle.core.padelcoreservice.dto.americano.TeamAmericanoConfigDto;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.mapper.americano.RoundRobinFinalOrderMapper;
import com.padle.core.padelcoreservice.mapper.americano.RoundRobinPointsStandingsMapper;
import com.padle.core.application.conduct.americano.RoundRobinScoringMode;
import java.util.*;
import java.util.stream.IntStream;
import org.mapstruct.factory.Mappers;

/** Правила счёта и мест кругового этапа, независимые от хранения. */
public final class RoundRobinRules {
    private static final RoundRobinPointsStandingsMapper POINTS_MAPPER = Mappers.getMapper(RoundRobinPointsStandingsMapper.class);
    private static final RoundRobinFinalOrderMapper FINAL_MAPPER = Mappers.getMapper(RoundRobinFinalOrderMapper.class);
    private RoundRobinRules() {}

    public static RoundRobinScoringMode mode(Round round) {
        return RoundRobinScoring.mode(round);
    }

    public static boolean additional(Match match) {
        return RoundRobinScoring.additional(match);
    }

    public static void validateConfig(TeamAmericanoConfigDto config) {
        if (config.getCourts() == null || config.getCourts() < 1 || config.getCourts() > 10
                || config.getScoringMode() == null) fail("config");
        if (config.getScoringMode() == RoundRobinScoringMode.POINTS
                && (config.getPointsPerMatch() == null || config.getPointsPerMatch() < 1
                || config.getPointsPerMatch() > 1000)) fail("config");
    }

    public static void validateScore(Match match, int first, int second) {
        ConductCommandErrors.translate(() -> RoundRobinScoring.validateScore(match, first, second));
    }

    public static void apply(Team team, int scored, int conceded, RoundRobinScoringMode mode, int direction) {
        RoundRobinScoring.apply(team, scored, conceded, mode, direction);
    }

    public static Comparator<Team> order(RoundRobinScoringMode mode) {
        if (mode == RoundRobinScoringMode.SETS) {
            return Comparator.comparing(Team::getMatchesWon).reversed()
                    .thenComparing(Comparator.comparing(Team::getGameDifference).reversed())
                    .thenComparing(Team::getTeamNumber).thenComparing(Team::getId);
        }
        var pointsOrder = RoundRobinPointsStandingsEngine.order();
        return (first, second) -> pointsOrder.compare(POINTS_MAPPER.toTeam(first, 0), POINTS_MAPPER.toTeam(second, 0));
    }

    public static List<RoundRobinStandingDto> finalOrder(List<RoundRobinStandings.Ranked> circle, List<Match> extra) {
        var standings = IntStream.range(0, circle.size())
                .mapToObj(index -> FINAL_MAPPER.toStanding(circle.get(index), index)).toList();
        var matches = extra.stream().map(FINAL_MAPPER::toMatch).toList();
        return RoundRobinFinalOrderEngine.rank(standings, matches).stream()
                .map(ranked -> FINAL_MAPPER.toDto(circle.get(ranked.index()).team(), ranked.position())).toList();
    }

    public static void fail(String reason) {
        throw new InvalidStateException("round_robin.error." + reason);
    }
}
