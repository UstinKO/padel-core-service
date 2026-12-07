package com.padle.core.padelcoreservice.controller.test;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.padle.core.application.testtournament.TestTournamentRoster.Stats;

@JsonInclude(JsonInclude.Include.NON_NULL)
record TestTournamentStatsResponse(Integer totalRegistrations, Integer waitlistCount, Integer confirmed,
                                   Integer available, Integer maxAllowed, Integer totalPlayers) {
    static TestTournamentStatsResponse from(Stats stats) {
        return new TestTournamentStatsResponse(stats.totalRegistrations(), stats.waitlistCount(), stats.confirmed(),
                stats.available(), stats.maxAllowed(), stats.totalPlayers());
    }
}
