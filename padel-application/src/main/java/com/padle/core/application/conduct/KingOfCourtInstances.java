package com.padle.core.application.conduct;

import java.util.Optional;

public interface KingOfCourtInstances {
    Optional<Status> preferredStatus(long tournamentId);

    Optional<Long> tournamentId(long kingId);

    record Status(boolean active, boolean finished) {
    }
}
