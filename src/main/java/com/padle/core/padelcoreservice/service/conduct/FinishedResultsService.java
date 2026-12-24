package com.padle.core.padelcoreservice.service.conduct;

import com.padle.core.application.conduct.history.ConductChange;

import com.padle.core.application.conduct.ConductCommandFailure;
import com.padle.core.application.conduct.history.ConductAction;
import com.padle.core.application.conduct.results.FinishedResults.Change;
import com.padle.core.application.conduct.results.FinishedResults.Format;
import com.padle.core.application.conduct.results.FinishedResultsCommand;
import com.padle.core.application.conduct.results.FinishedResultsQuery;
import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.padelcoreservice.dto.americano.AmericanoMatchResultDto;
import com.padle.core.padelcoreservice.dto.conduct.FinishedResults.Correction;
import com.padle.core.padelcoreservice.dto.conduct.FinishedResults.Editor;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.mapper.conduct.FinishedResultsMapper;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.service.KingOfCourtService;
import com.padle.core.padelcoreservice.service.TournamentAccessService;
import com.padle.core.padelcoreservice.service.WebSocketService;
import com.padle.core.padelcoreservice.service.americano.AmericanoService;
import com.padle.core.padelcoreservice.service.americano.TeamAmericanoService;
import com.padle.core.padelcoreservice.util.AfterCommit;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class FinishedResultsService {
    private final FinishedResultsMapper mapper;
    private final TournamentCardStore tournaments;
    private final TournamentAccessService access;
    private final TournamentConductHistory history;
    private final FinishedResultsQuery query;
    private final FinishedResultsCommand command;
    private final KingOfCourtService kingService;
    private final AmericanoService americano;
    private final TeamAmericanoService circle;
    private final WebSocketService webSocket;

    public Editor editor(Long tournamentId, Owner owner) {
        var tournament = requireFinished(tournamentId, owner);
        long version = history.revision(tournamentId);
        try {
            var editor = query.read(tournamentId, tournament.fields().tipo(), version);
            if (version != history.revision(tournamentId)) {
                throw new InvalidStateException("conduct.history.stale");
            }
            return mapper.editor(editor);
        } catch (ConductCommandFailure failure) {
            throw new InvalidStateException(failure.getMessage(), failure);
        }
    }

    @Transactional
    @ConductChange(ConductAction.FINISHED_RESULTS)
    public void save(Long tournamentId, Correction correction, Owner owner) {
        var tournament = requireFinished(tournamentId, owner);
        try {
            command.requireConfirmation(correction.confirmed(), correction.matches());
            var editor = query.read(tournamentId, tournament.fields().tipo(), correction.expectedVersion());
            command.correct(tournamentId, editor, mapper.changes(correction.matches()),
                    change -> correctScore(editor.format(), change, owner));
            if (editor.format() == Format.PLAYOFF) {
                AfterCommit.run(() -> webSocket.notifyTeamPlayoffStateUpdated(tournamentId));
            } else if (editor.format() == Format.ROUND_ROBIN) {
                circle.updateTeamPositions(tournamentId);
            }
            if (findTournament(tournamentId).fields().estado() != TournamentStatus.FINALIZADO) {
                throw new InvalidStateException("finished.results.unavailable");
            }
        } catch (ConductCommandFailure failure) {
            throw new InvalidStateException(failure.getMessage(), failure);
        }
    }

    private void correctScore(Format format, Change change, Owner owner) {
        switch (format) {
            case KING -> kingService.correctFinishedScore(change.id(), change.firstScore(), change.secondScore(), owner);
            case ROUND_ROBIN -> circle.correctFinishedScore(change.id(), change.firstScore(), change.secondScore(), owner);
            case AMERICANO -> americano.correctFinishedScore(
                    new AmericanoMatchResultDto(change.id(), change.firstScore(), change.secondScore()), owner);
            case PLAYOFF -> throw new IllegalStateException("Playoff corrections use the complete bracket");
        }
    }

    private TournamentCard requireFinished(long id, Owner owner) {
        var tournament = findTournament(id);
        access.assertCanManage(owner, tournament.accessContext());
        if (tournament.fields().estado() != TournamentStatus.FINALIZADO
                || !List.of(TournamentType.KING_OF_COURT, TournamentType.AMERICANO, TournamentType.AMERICANO_TEAMS)
                .contains(tournament.fields().tipo())) {
            throw new InvalidStateException("finished.results.unavailable");
        }
        return tournament;
    }

    private TournamentCard findTournament(long id) {
        return tournaments.find(id).orElseThrow(() -> new ResourceNotFoundException("Tournament not found"));
    }
}
