package com.padle.core.application.preview;

import java.util.List;

public interface PreviewFixtures {
    record Fixtures(long ownerId, long clubId, List<Long> playerIds, List<Long> tournamentIds) { }

    Fixtures snapshot();
    Fixtures seed();
    Fixtures reset();
}
