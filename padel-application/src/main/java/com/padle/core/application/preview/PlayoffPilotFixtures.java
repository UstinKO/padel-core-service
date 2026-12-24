package com.padle.core.application.preview;

import java.util.List;
import java.util.Optional;

public interface PlayoffPilotFixtures {
    enum Stage { ROSTER, QUALIFIED, FINISHED }
    record Accounts(long managerId, long foreignManagerId, long clubId, long foreignClubId,
                           List<Long> playerIds) { }
    record Scenario(String key, int teamCount, Stage stage, long tournamentId, List<Long> teamIds) { }
    record Fixtures(Accounts accounts, List<Scenario> scenarios) { }

    Optional<Fixtures> snapshot();
    Fixtures seed();
    Fixtures reset();
}
