package com.padle.core.padelcoreservice.dto.americano;

import java.util.List;

/** Информационная проекция переходов; не является командой назначения участников. */
public record PlayoffOpponentSources(List<Waiting> waiting, List<Transition> transitions,
                                    Reason reason, List<Long> pendingMatchIds,
                                    List<Source> matches, List<Direct> direct) {
    public PlayoffOpponentSources {
        waiting = List.copyOf(waiting);
        transitions = List.copyOf(transitions);
        pendingMatchIds = List.copyOf(pendingMatchIds);
        matches = List.copyOf(matches);
        direct = List.copyOf(direct);
    }

    public PlayoffOpponentSources(List<Waiting> waiting, List<Transition> transitions,
                                 Reason reason, List<Long> pendingMatchIds) {
        this(waiting, transitions, reason, pendingMatchIds, List.of(), List.of());
    }

    public PlayoffOpponentSources(List<Waiting> waiting, List<Transition> transitions) {
        this(waiting, transitions, null, List.of());
    }

    public enum State { CONFIRMED, PRELIMINARY, UNKNOWN }
    public enum Reason { SOURCE_RESULT, OTHER_RESULTS, QUALIFICATION, NO_SAFE_PROJECTION }
    public record Team(Long id, Integer number, String name) {}
    public record Source(Long matchId, Integer number, String stage, String status, Integer court,
                         Team first, Team second, boolean completed, Long winnerTeamId,
                         Integer firstGames, Integer secondGames) {}
    public record Transition(Long sourceMatchId, Long destinationMatchId, Integer destinationSlot, State state) {}
    public record Direct(Long destinationMatchId, Integer destinationSlot, Team team, State state) {}
    public record Waiting(Long destinationMatchId, Integer destinationSlot, Integer destinationCourt,
                          Team team, State state, Reason reason, Source source, List<Long> pendingMatchIds) {
        public Waiting { pendingMatchIds = List.copyOf(pendingMatchIds); }
    }
}
