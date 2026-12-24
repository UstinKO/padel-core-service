package com.padle.core.web.conduct.americano;

import com.padle.core.application.roundrobin.RoundRobinStorage.Match;
import com.padle.core.padelcoreservice.dto.americano.RoundRobinAdditionalMatchRequest;

public interface RoundRobinAdditionalActions {
    Match add(Long tournamentId, RoundRobinAdditionalMatchRequest request);
}
