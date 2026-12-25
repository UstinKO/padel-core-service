package com.padle.core.padelcoreservice.service.conduct;

import com.padle.core.application.conduct.history.ConductAction;
import com.padle.core.application.conduct.history.ConductChange;
import com.padle.core.application.conduct.results.FinishedResults.Change;
import com.padle.core.application.conduct.results.FinishedResults.Format;
import com.padle.core.application.conduct.results.FinishedTournamentResults;
import com.padle.core.padelcoreservice.dto.americano.AmericanoMatchResultDto;
import com.padle.core.padelcoreservice.dto.conduct.FinishedResults.Correction;
import com.padle.core.padelcoreservice.dto.conduct.FinishedResults.Editor;
import com.padle.core.padelcoreservice.mapper.conduct.FinishedResultsMapper;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.service.americano.AmericanoService;
import com.padle.core.padelcoreservice.service.americano.ConductCommandErrors;
import com.padle.core.padelcoreservice.service.americano.TeamAmericanoService;
import com.padle.core.web.admin.AdminTournamentAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class FinishedResultsService {
    public interface Effects {
        void correctKing(Change change, Owner owner);
        void refreshPlayoff(long tournamentId);
    }
    private final FinishedTournamentResults results;
    private final FinishedResultsMapper mapper;
    private final AdminTournamentAccess access;
    private final Effects effects;
    private final AmericanoService americano;
    private final TeamAmericanoService circle;

    public Editor editor(Long tournamentId, Owner owner) {
        return mapper.editor(ConductCommandErrors.translate(() -> results.editor(tournamentId,
                context -> access.assertCanManage(owner, context))));
    }

    @ConductChange(ConductAction.FINISHED_RESULTS)
    public void save(Long tournamentId, Correction correction, Owner owner) {
        ConductCommandErrors.translate(() -> results.save(tournamentId, correction.expectedVersion(), correction.confirmed(),
                mapper.changes(correction.matches()), context -> access.assertCanManage(owner, context),
                (format, change) -> correctScore(format, change, owner), () -> effects.refreshPlayoff(tournamentId),
                () -> circle.updateTeamPositions(tournamentId)));
    }

    private void correctScore(Format format, Change change, Owner owner) {
        switch (format) {
            case KING -> effects.correctKing(change, owner);
            case ROUND_ROBIN -> circle.correctFinishedScore(change.id(), change.firstScore(), change.secondScore(), owner);
            case AMERICANO -> americano.correctFinishedScore(
                    new AmericanoMatchResultDto(change.id(), change.firstScore(), change.secondScore()), owner);
            case PLAYOFF -> throw new IllegalStateException("Playoff corrections use the complete bracket");
        }
    }

}
