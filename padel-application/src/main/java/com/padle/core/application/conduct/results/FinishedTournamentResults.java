package com.padle.core.application.conduct.results;

import com.padle.core.application.conduct.ConductCommandFailure;
import com.padle.core.application.conduct.history.ConductRevision;
import com.padle.core.application.conduct.results.FinishedResults.Change;
import com.padle.core.application.conduct.results.FinishedResults.Editor;
import com.padle.core.application.conduct.results.FinishedResults.Format;
import com.padle.core.application.tournament.TournamentAccessContext;
import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;

@RequiredArgsConstructor
@Transactional(readOnly = true)
public class FinishedTournamentResults {
    private final TournamentCardStore tournaments;
    private final ConductRevision history;
    private final FinishedResultsQuery query;
    private final FinishedResultsCommand command;

    public Editor editor(long tournamentId, Consumer<TournamentAccessContext> authorize) {
        var tournament = requireFinished(tournamentId, authorize);
        long version = history.revision(tournamentId);
        var editor = query.read(tournamentId, tournament.fields().tipo(), version);
        if (version != history.revision(tournamentId)) {
            throw ConductCommandFailure.rejected("conduct.history.stale");
        }
        return editor;
    }

    @Transactional
    public void save(long tournamentId, long expected, boolean confirmed, List<Change> matches,
                     Consumer<TournamentAccessContext> authorize, BiConsumer<Format, Change> correct,
                     Runnable refreshPlayoff, Runnable updateRoundRobin) {
        var tournament = requireFinished(tournamentId, authorize);
        command.requireConfirmation(confirmed, matches);
        var editor = query.read(tournamentId, tournament.fields().tipo(), expected);
        command.correct(tournamentId, editor, matches, change -> correct.accept(editor.format(), change));
        if (editor.format() == Format.PLAYOFF) {
            refreshPlayoff.run();
        } else if (editor.format() == Format.ROUND_ROBIN) {
            updateRoundRobin.run();
        }
        if (findTournament(tournamentId).fields().estado() != TournamentStatus.FINALIZADO) {
            throw ConductCommandFailure.rejected("finished.results.unavailable");
        }
    }

    private TournamentCard requireFinished(long id, Consumer<TournamentAccessContext> authorize) {
        var tournament = findTournament(id);
        authorize.accept(tournament.accessContext());
        if (tournament.fields().estado() != TournamentStatus.FINALIZADO
                || !List.of(TournamentType.KING_OF_COURT, TournamentType.AMERICANO, TournamentType.AMERICANO_TEAMS)
                .contains(tournament.fields().tipo())) {
            throw ConductCommandFailure.rejected("finished.results.unavailable");
        }
        return tournament;
    }

    private TournamentCard findTournament(long id) {
        return tournaments.find(id).orElseThrow(() -> ConductCommandFailure.notFound("Tournament not found"));
    }
}
