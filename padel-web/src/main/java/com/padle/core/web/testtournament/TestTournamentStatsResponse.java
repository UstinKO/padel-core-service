package com.padle.core.web.testtournament;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.padle.core.application.testtournament.TestTournamentRoster.Stats;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record TestTournamentStatsResponse(Integer totalRegistrations, Integer waitlistCount, Integer confirmed,
                                          Integer available, Integer maxAllowed, Integer totalPlayers) {
    public static TestTournamentStatsResponse from(Stats stats) {
        return new TestTournamentStatsResponse(stats.totalRegistrations(), stats.waitlistCount(), stats.confirmed(),
                stats.available(), stats.maxAllowed(), stats.totalPlayers());
    }
}
