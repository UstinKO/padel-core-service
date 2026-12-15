package com.padle.core.application.conduct.results;

import com.padle.core.application.conduct.results.FinishedResults.Match;
import com.padle.core.application.conduct.results.FinishedResults.Team;

import java.util.List;

/** Строки редактора существующего завершённого проведения. */
public interface FinishedResultsReads {
    List<Match> kingRows(long tournamentId);

    AmericanoRows americanoRows(long tournamentId);

    record AmericanoRows(boolean playoff, List<Team> teams, List<Match> matches) {
    }
}
