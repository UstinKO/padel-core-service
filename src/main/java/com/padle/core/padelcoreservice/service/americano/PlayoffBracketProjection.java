package com.padle.core.padelcoreservice.service.americano;

import com.padle.core.padelcoreservice.dto.americano.PlayoffOpponentSources.Direct;
import com.padle.core.padelcoreservice.dto.americano.PlayoffOpponentSources.Source;
import com.padle.core.padelcoreservice.dto.americano.PlayoffOpponentSources.State;
import com.padle.core.padelcoreservice.dto.americano.PlayoffOpponentSources.Team;
import com.padle.core.padelcoreservice.dto.americano.PlayoffOpponentSources.Transition;
import com.padle.core.padelcoreservice.dto.americano.PlayoffOpponentSources.Waiting;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Связи определяются сохранёнными слотами и однозначным продвижением победителя по ID команды. */
final class PlayoffBracketProjection {
    private static final List<String> STAGES = List.of("ROUND_OF_16", "QUARTER_FINAL", "SEMI_FINAL", "FINAL");

    private PlayoffBracketProjection() {}

    static boolean adjacent(String source, String destination) {
        int index = STAGES.indexOf(source);
        return index >= 0 && index + 1 < STAGES.size() && STAGES.get(index + 1).equals(destination);
    }

    static List<Transition> transitions(List<Source> matches, List<Transition> stored, List<Transition> projected) {
        var result = new ArrayList<>(stored);
        for (var source : matches) {
            if (!source.completed() || source.winnerTeamId() == null
                    || result.stream().anyMatch(link -> link.sourceMatchId().equals(source.matchId()))) {
                continue;
            }
            var origins = matches.stream().filter(match -> match.stage().equals(source.stage()) && match.completed()
                    && source.winnerTeamId().equals(match.winnerTeamId())).toList();
            var destinations = matches.stream().filter(match -> adjacent(source.stage(), match.stage()))
                    .filter(match -> contains(match, source.winnerTeamId())).toList();
            if (origins.size() != 1 || destinations.size() != 1) {
                continue;
            }
            var destination = destinations.get(0);
            int slot = destination.first() != null && source.winnerTeamId().equals(destination.first().id()) ? 1 : 2;
            if (result.stream().noneMatch(link -> link.destinationMatchId().equals(destination.matchId())
                    && link.destinationSlot() == slot)) {
                result.add(new Transition(source.matchId(), destination.matchId(), slot, State.CONFIRMED));
            }
        }
        projected.stream().filter(link -> result.stream().noneMatch(existing ->
                existing.sourceMatchId().equals(link.sourceMatchId()) || existing.destinationMatchId().equals(link.destinationMatchId())
                        && existing.destinationSlot().equals(link.destinationSlot()))).forEach(result::add);
        return List.copyOf(result);
    }

    static List<Direct> direct(List<Source> matches, List<Waiting> waiting, List<Team> ranking, boolean qualified) {
        if (!qualified) {
            return List.of();
        }
        if (ranking.size() == 7 && matches.stream().filter(match -> match.stage().equals("QUARTER_FINAL")).count() == 3) {
            var quarterTeams = matches.stream().filter(match -> match.stage().equals("QUARTER_FINAL"))
                    .flatMap(match -> Stream.of(match.first(), match.second())).filter(Objects::nonNull)
                    .map(Team::id).collect(Collectors.toSet());
            var byes = ranking.stream().map(Team::id).filter(id -> !quarterTeams.contains(id)).collect(Collectors.toSet());
            return directInStage(matches, byes, "SEMI_FINAL");
        }
        if (ranking.size() < 9 || ranking.size() > 15) return List.of();
        var byes = ranking.stream().limit(PlayoffFormat.directToQuarterFinal(ranking.size())).toList();
        var actual = directInStage(matches, byes.stream().map(Team::id).collect(Collectors.toSet()), "QUARTER_FINAL");
        var provisional = waiting.stream().filter(wait -> wait.destinationMatchId() != null)
                .filter(wait -> actual.stream().noneMatch(bye -> bye.team().id().equals(wait.team().id())))
                .map(wait -> new Direct(wait.destinationMatchId(), wait.destinationSlot() == 1 ? 2 : 1, wait.team(), wait.state()));
        return Stream.concat(actual.stream(), provisional).toList();
    }

    private static List<Direct> directInStage(List<Source> matches, Set<Long> byes, String stage) {
        return matches.stream().filter(match -> match.stage().equals(stage))
                .flatMap(match -> Stream.of(1, 2).filter(slot -> {
                    var team = slot == 1 ? match.first() : match.second();
                    return team != null && byes.contains(team.id());
                }).map(slot -> new Direct(match.matchId(), slot, slot == 1 ? match.first() : match.second(), State.CONFIRMED)))
                .toList();
    }

    private static boolean contains(Source match, Long teamId) {
        return match.first() != null && Objects.equals(match.first().id(), teamId)
                || match.second() != null && Objects.equals(match.second().id(), teamId);
    }
}
