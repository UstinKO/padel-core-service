package com.padle.core.application.conduct.results;

import com.padle.core.application.conduct.ConductCommandFailure;
import com.padle.core.application.conduct.results.FinishedResults.Editor;
import com.padle.core.application.conduct.results.FinishedResults.Format;
import com.padle.core.application.tournament.TournamentType;

import java.util.List;

public class FinishedResultsQuery {
    private final FinishedResultsReads reads;

    public FinishedResultsQuery(FinishedResultsReads reads) {
        this.reads = reads;
    }

    public Editor read(long tournamentId, TournamentType type, long version) {
        if (type == TournamentType.KING_OF_COURT) {
            var matches = reads.kingRows(tournamentId);
            if (matches.isEmpty()) {
                throw ConductCommandFailure.rejected("finished.results.empty");
            }
            return new Editor(version, Format.KING, List.of(), matches);
        }

        var rows = reads.americanoRows(tournamentId);
        if (rows.matches().isEmpty()) {
            throw ConductCommandFailure.rejected("finished.results.empty");
        }
        Format format = rows.playoff() ? Format.PLAYOFF
                : type == TournamentType.AMERICANO ? Format.AMERICANO : Format.ROUND_ROBIN;
        return new Editor(version, format, rows.teams(), rows.matches());
    }
}
