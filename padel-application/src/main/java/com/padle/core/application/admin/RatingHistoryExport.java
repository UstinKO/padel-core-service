package com.padle.core.application.admin;

import com.padle.core.application.elo.EloStandings;
import java.io.IOException;

public interface RatingHistoryExport {
    byte[] exportHistoricalInputs() throws IOException;

    ImportResult importHistoricalEvent(byte[] data, boolean apply, String actor);

    record ImportResult(boolean applied, int matches, EloStandings.Snapshot before, EloStandings.Snapshot after) { }
}
