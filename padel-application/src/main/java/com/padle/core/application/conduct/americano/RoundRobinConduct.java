package com.padle.core.application.conduct.americano;

import com.padle.core.application.roundrobin.RoundRobinStorage.Match;

public interface RoundRobinConduct {
    Match submitMatchResult(Long matchId, int team1Score, int team2Score);
}
