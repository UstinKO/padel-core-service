package com.padle.core.application.elo;

import java.time.LocalDate;
import java.util.Map;

public interface PreviewEloResults {
    int startStep();
    Map<Long, Long> aliases();
    EloStandings.Snapshot calculate(LocalDate cutoff);
}
