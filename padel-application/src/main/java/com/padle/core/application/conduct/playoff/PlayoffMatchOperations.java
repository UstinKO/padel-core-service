package com.padle.core.application.conduct.playoff;

import com.padle.core.application.conduct.americano.PlayoffStage;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.MatchState;
import java.util.List;
import java.util.Set;

public interface PlayoffMatchOperations {
    int getConfiguredCourts(Long tournamentId);

    void validateParticipantsReady(MatchState match);

    void validatePlayoffStart(MatchState match);

    void advanceAfterPairCorrection(MatchState match);

    PlayoffConduct.PairSafety playoffPairSafety(long tournamentId, PlayoffStage stage, Set<Long> replaced,
                                               List<PlayoffPairs.Pair> proposed);

    void notifyAfterCommit(MatchState... matches);
}
