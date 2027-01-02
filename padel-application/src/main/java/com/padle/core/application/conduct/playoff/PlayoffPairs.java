package com.padle.core.application.conduct.playoff;

import java.util.List;

public interface PlayoffPairs {
    record Team(Long id, Integer number, String name) {}

    record Pair(Long matchId, Integer matchNumber, Integer court, Team first, Team second,
                       Integer firstGames, Integer secondGames) {}

    record Encounter(String stage, Integer round, Pair pair) {}

    record Option(Long matchId, int slot, Team team, Pair current, String block,
                         Pair firstAfter, Pair secondAfter, List<Encounter> encounters, boolean confirmNotStarted,
                         boolean firstScoreRequired, boolean secondScoreRequired, PlayoffConduct.PairSafety safety) {}

    record Options(Pair current, String block, List<Option> candidates, List<Pair> dependentMatches) {}

    record Request(int slot, Long otherMatchId, int otherSlot,
                          boolean confirmNotStarted, boolean confirmRematch, String overrideReason) {
        public Request(int slot, Long otherMatchId, int otherSlot, boolean confirmNotStarted, boolean confirmRematch) {
            this(slot, otherMatchId, otherSlot, confirmNotStarted, confirmRematch, null);
        }
    }

    record Score(Integer firstGames, Integer secondGames) {}

    record Correction(Request exchange, boolean confirmCorrection, Score firstScore, Score secondScore) {}

    record Outcome(Pair firstBefore, Pair secondBefore, Pair firstAfter, Pair secondAfter,
                          boolean rematchConfirmed) {}

    Options options(Long matchId, int slot, boolean correction);

    Outcome exchange(Long matchId, Request request);

    Outcome correct(Long matchId, Correction correction);

    void markStarted(Long matchId);
}
