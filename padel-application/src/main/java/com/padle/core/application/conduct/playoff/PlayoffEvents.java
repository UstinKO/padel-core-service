package com.padle.core.application.conduct.playoff;

import com.padle.core.application.conduct.playoff.TeamPlayoffReads.Match;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads.Team;

public interface PlayoffEvents {
    void created(Long tournament, Match match);
    void updated(Long tournament, Match match);
    void completed(Long tournament, Match match);
    void advanced(Long tournament, Match match);
    void removed(Long tournament, Long matchId);
    void finished(Long tournament, Team champion, Team runnerUp);
}
