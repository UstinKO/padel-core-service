package com.padle.core.web.discovery;

import java.util.List;
import java.util.Optional;

public interface TournamentSchedule {
    List<PublicTournamentDto> list();

    Optional<PublicTournamentDto> details(Long id);
}
