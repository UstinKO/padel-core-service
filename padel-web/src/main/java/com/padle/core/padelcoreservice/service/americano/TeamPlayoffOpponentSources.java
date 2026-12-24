package com.padle.core.padelcoreservice.service.americano;

import com.padle.core.engines.playoff.PlayoffFormat;
import com.padle.core.engines.playoff.PlayoffMatchingEngine;
import com.padle.core.web.admin.PlayoffOpponentsRead;

import com.padle.core.application.conduct.americano.AmericanoPlayerStatus;
import com.padle.core.application.conduct.americano.PlayoffStage;
import com.padle.core.web.live.PlayoffOpponentSources;
import com.padle.core.web.live.PlayoffOpponentSources.*;
import com.padle.core.padelcoreservice.annotation.Timed;
import com.padle.core.padelcoreservice.mapper.PlayoffOpponentMapper;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads.OpponentMatch;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads.OpponentTeam;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class TeamPlayoffOpponentSources implements PlayoffOpponentsRead {
    private final TeamPlayoffReads reads;
    private final PlayoffOpponentMapper mapper;
    private final PlayoffMatchingEngine engine;

    private record Slot(long key, int seed, List<OpponentTeam> teams, OpponentMatch source) {}

    @Timed(name = "team.playoff.sources.time", tags = {"operation=read"})
    public PlayoffOpponentSources read(long eventId) {
        var facts = reads.opponentFacts(eventId);
        var fixtures = facts.matches();
        var ranked = facts.ranking();
        var byId = ranked.stream().collect(Collectors.toMap(OpponentTeam::getId, Function.identity()));
        var playoff = fixtures.stream().filter(match -> match.getPlayoffStage() != null).toList();
        var nodes = playoff.stream().map(match -> mapper.source(match,
                mapper.team(byId.get(match.getTeam1Id())), mapper.team(byId.get(match.getTeam2Id())))).toList();
        var active = ranked.stream().filter(team -> team.getStatus() == AmericanoPlayerStatus.ACTIVE).toList();
        var opponents = waiting(fixtures, active);
        var stored = confirmedLinks(playoff, playoff);
        var links = PlayoffBracketProjection.transitions(nodes, stored, opponents.transitions());
        var direct = PlayoffBracketProjection.direct(nodes, opponents.waiting(), active.stream().map(mapper::team).toList(),
                active.stream().allMatch(team -> team.getMatchesPlayed() >= 2));
        return new PlayoffOpponentSources(opponents.waiting(), links, opponents.reason(),
                opponents.pendingMatchIds(), nodes, direct);
    }

    private PlayoffOpponentSources waiting(List<OpponentMatch> fixtures, List<OpponentTeam> ranked) {
        var quarters = stage(fixtures, PlayoffStage.QUARTER_FINAL);
        if (quarters.isEmpty()) return new PlayoffOpponentSources(List.of(), List.of());
        var byId = ranked.stream().collect(Collectors.toMap(OpponentTeam::getId, Function.identity()));
        var incoming = stage(fixtures, PlayoffStage.ROUND_OF_16);
        var links = confirmedLinks(incoming, quarters);
        var waiting = confirmedWaiting(links, incoming, quarters, byId);
        if (ranked.size() < 9 || ranked.size() > 15) return new PlayoffOpponentSources(waiting, links);
        if (ranked.stream().anyMatch(team -> team.getMatchesPlayed() < 2)) {
            return new PlayoffOpponentSources(waiting, links, Reason.QUALIFICATION, fixtures.stream()
                    .filter(m -> m.getPlayoffStage() == null && !m.isCompleted()).map(OpponentMatch::getId).toList());
        }
        waiting.addAll(projectedWaiting(ranked, incoming, quarters, links, waiting, byId, fixtures));
        waiting.stream().filter(w -> w.source() != null && w.destinationMatchId() != null && w.state() == State.PRELIMINARY)
                .map(w -> new Transition(w.source().matchId(), w.destinationMatchId(), w.destinationSlot(), w.state())).forEach(links::add);
        return new PlayoffOpponentSources(waiting, links);
    }

    private ArrayList<Waiting> confirmedWaiting(List<Transition> links, List<OpponentMatch> incoming,
                                              List<OpponentMatch> quarters, Map<Long, OpponentTeam> byId) {
        var waiting = new ArrayList<Waiting>();
        for (var link : links) {
            var destination = quarters.stream().filter(m -> m.getId().equals(link.destinationMatchId())).findFirst().orElseThrow();
            Long other = link.destinationSlot() == 1 ? destination.getTeam2Id() : destination.getTeam1Id();
            Long target = link.destinationSlot() == 1 ? destination.getTeam1Id() : destination.getTeam2Id();
            if (target == null && byId.containsKey(other)) {
                var source = incoming.stream().filter(m -> m.getId().equals(link.sourceMatchId())).findFirst().orElseThrow();
                waiting.add(view(destination, link.destinationSlot(), byId.get(other), State.CONFIRMED,
                        Reason.SOURCE_RESULT, source, byId, List.of(source.getId())));
            }
        }
        return waiting;
    }

    private List<Waiting> projectedWaiting(List<OpponentTeam> ranked, List<OpponentMatch> incoming,
                                          List<OpponentMatch> quarters, List<Transition> links, List<Waiting> confirmed,
                                          Map<Long, OpponentTeam> byId, List<OpponentMatch> fixtures) {
        var assigned = quarters.stream().filter(m -> m.getTeam1Id() != null && m.getTeam2Id() != null)
                .flatMap(m -> Stream.of(m.getTeam1Id(), m.getTeam2Id())).collect(Collectors.toSet());
        confirmed.forEach(w -> assigned.add(w.team().id()));
        var byes = ranked.stream().limit(PlayoffFormat.directToQuarterFinal(ranked.size()))
                .filter(team -> !assigned.contains(team.getId())).toList();
        var pending = incoming.stream().filter(m -> !m.isCompleted()).map(OpponentMatch::getId).toList();
        var preview = preview(byes, incoming, assigned, links, byId, fixtures);
        var free = quarters.stream().filter(m -> m.getTeam1Id() == null && m.getTeam2Id() == null)
                .filter(m -> !Boolean.TRUE.equals(m.getPairingConfirmed()) && !m.isCompleted())
                .sorted(Comparator.comparing(OpponentMatch::getMatchNumber)).toList();
        return java.util.stream.IntStream.range(0, byes.size()).mapToObj(position -> {
            var bye = byes.get(position);
            var slot = preview.get(bye.getId());
            var destination = position < free.size() ? free.get(position) : null;
            var source = slot == null ? null : slot.source();
            return view(destination, 2, bye, source != null ? State.PRELIMINARY : State.UNKNOWN,
                    source != null ? Reason.OTHER_RESULTS : Reason.NO_SAFE_PROJECTION, source, byId, pending);
        }).toList();
    }

    private Map<Long, Slot> preview(List<OpponentTeam> byes, List<OpponentMatch> incoming, Set<Long> assigned,
                                    List<Transition> links, Map<Long, OpponentTeam> byId, List<OpponentMatch> fixtures) {
        var slots = new ArrayList<Slot>();
        for (var team : byes) slots.add(new Slot(team.getId(), slots.size() + 1, List.of(team), null));
        for (var match : incoming) {
            if (links.stream().anyMatch(link -> link.sourceMatchId().equals(match.getId()))) continue;
            if (match.getTeam1Id() == null || match.getTeam2Id() == null
                    || match.isCompleted() && match.getFirstWinner() == null) continue;
            var ids = match.isCompleted() ? List.of(match.isTeam1Winner() ? match.getTeam1Id() : match.getTeam2Id())
                    : Stream.of(match.getTeam1Id(), match.getTeam2Id()).filter(Objects::nonNull).toList();
            if (ids.isEmpty() || ids.stream().anyMatch(assigned::contains) || !ids.stream().allMatch(byId::containsKey)) continue;
            slots.add(new Slot(-match.getId(), slots.size() + 1, ids.stream().map(byId::get).toList(), match));
        }
        if (slots.isEmpty() || slots.size() > 8 || slots.size() % 2 != 0) return Map.of();
        var past = fixtures.stream().filter(OpponentMatch::isCompleted)
                .filter(m -> m.getPlayoffStage() == null || m.getPlayoffStage() == PlayoffStage.ROUND_OF_16).toList();
        var forbidden = slots.stream().collect(Collectors.toMap(Slot::key, a -> slots.stream()
                .filter(b -> a.key() != b.key() && a.teams().stream().anyMatch(first -> b.teams().stream().anyMatch(second ->
                        past.stream().anyMatch(match -> opponents(match, first.getId(), second.getId())))))
                .map(Slot::key).collect(Collectors.toSet())));
        var candidates = slots.stream().map(slot -> new PlayoffMatchingEngine.Candidate(slot.key(), slot.seed(),
                slot.teams().stream().mapToInt(OpponentTeam::getMatchesWon).max().orElse(0))).toList();
        var pairs = engine.match(candidates, forbidden, PlayoffMatchingEngine.PriorityOrder.REMATCH_FIRST).pairings();
        if (pairs.stream().anyMatch(pair -> forbidden.get(pair.team1Id()).contains(pair.team2Id()))) return Map.of();
        var indexed = slots.stream().collect(Collectors.toMap(Slot::key, Function.identity()));
        var result = new HashMap<Long, Slot>();
        pairs.forEach(pair -> {
            var first = indexed.get(pair.team1Id());
            var second = indexed.get(pair.team2Id());
            if (first.source() == null && second.source() != null) result.put(first.key(), second);
            if (second.source() == null && first.source() != null) result.put(second.key(), first);
        });
        return Map.copyOf(result);
    }

    private Waiting view(OpponentMatch destination, int slot, OpponentTeam team, State state, Reason reason,
                         OpponentMatch source, Map<Long, OpponentTeam> byId, List<Long> pending) {
        var detail = source == null ? null : mapper.source(source,
                mapper.team(byId.get(source.getTeam1Id())), mapper.team(byId.get(source.getTeam2Id())));
        return new Waiting(destination == null ? null : destination.getId(), destination == null ? null : slot,
                destination == null ? null : destination.getCourtNumber(), mapper.team(team), state, reason, detail, pending);
    }

    private static boolean opponents(OpponentMatch match, long first, long second) {
        return Objects.equals(match.getTeam1Id(), first) && Objects.equals(match.getTeam2Id(), second)
                || Objects.equals(match.getTeam1Id(), second) && Objects.equals(match.getTeam2Id(), first);
    }

    private static List<OpponentMatch> stage(List<OpponentMatch> fixtures, PlayoffStage stage) {
        return fixtures.stream().filter(match -> match.getPlayoffStage() == stage)
                .sorted(Comparator.comparing(OpponentMatch::getMatchNumber)).toList();
    }

    private static ArrayList<Transition> confirmedLinks(List<OpponentMatch> incoming, List<OpponentMatch> quarters) {
        return incoming.stream().filter(match -> match.getNextMatchId() != null)
                .filter(match -> Objects.equals(match.getNextMatchSlot(), 1) || Objects.equals(match.getNextMatchSlot(), 2))
                .filter(match -> quarters.stream().anyMatch(q -> q.getId().equals(match.getNextMatchId())
                        && PlayoffBracketProjection.adjacent(match.getPlayoffStage().name(), q.getPlayoffStage().name())
                        && validLink(match, q)))
                .map(match -> new Transition(match.getId(), match.getNextMatchId(), match.getNextMatchSlot(), State.CONFIRMED))
                .collect(Collectors.toCollection(ArrayList::new));
    }

    private static boolean validLink(OpponentMatch source, OpponentMatch destination) {
        if (source.getTeam1Id() == null || source.getTeam2Id() == null) return false;
        var occupant = source.getNextMatchSlot() == 1 ? destination.getTeam1Id() : destination.getTeam2Id();
        var firstWon = source.getFirstWinner();
        return occupant == null || firstWon != null
                && occupant.equals(firstWon ? source.getTeam1Id() : source.getTeam2Id());
    }
}
