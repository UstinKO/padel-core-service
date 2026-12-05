package com.padle.core.application.conduct;

import java.util.Optional;

public interface KingOfCourtInstances {
    Optional<Status> preferredStatus(long tournamentId);

    Optional<Long> tournamentId(long kingId);

    Optional<Long> activeRunId(long tournamentId);

    Optional<Run> preferredRun(long tournamentId);

    record Run(Long id, Boolean isActive) {
    }

    record Status(boolean active, boolean finished) {
    }
}
