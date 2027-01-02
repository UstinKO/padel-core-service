package com.padle.core.padelcoreservice.service.conduct;

import com.padle.core.application.conduct.history.ConductAction;
import com.padle.core.application.conduct.history.ConductChange;
import com.padle.core.application.conduct.points.AdditionalPointCommands;
import com.padle.core.application.conduct.points.AdditionalPointCommands.Change;
import com.padle.core.application.conduct.points.AdditionalPointCommands.Editor;
import com.padle.core.application.conduct.points.AdditionalPoints.Entry;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.web.admin.AdminTournamentAccess;
import java.util.UUID;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class AdditionalPointsService {
    private final AdditionalPointCommands commands;
    private final AdminTournamentAccess access;

    public Editor editor(Long tournamentId, boolean finishedResults, Owner owner) {
        access.assertCanManageTournament(owner, tournamentId);
        return apply(() -> commands.editor(tournamentId, finishedResults));
    }

    @ConductChange(ConductAction.ADD_POINTS)
    public Entry add(Long tournamentId, boolean finishedResults, Change change, Owner owner) {
        access.assertCanManageTournament(owner, tournamentId);
        return apply(() -> commands.add(tournamentId, finishedResults, change));
    }

    @ConductChange(ConductAction.EDIT_POINTS)
    public Entry edit(Long tournamentId, boolean finishedResults, UUID id, Change change, Owner owner) {
        access.assertCanManageTournament(owner, tournamentId);
        return apply(() -> commands.edit(tournamentId, finishedResults, id, change));
    }

    @ConductChange(ConductAction.CANCEL_POINTS)
    public Entry cancel(Long tournamentId, boolean finishedResults, UUID id, Owner owner) {
        access.assertCanManageTournament(owner, tournamentId);
        return apply(() -> commands.cancel(tournamentId, finishedResults, id));
    }

    private static <T> T apply(Supplier<T> command) {
        try {
            return command.get();
        } catch (AdditionalPointCommands.Failure failure) {
            var status = switch (failure.reason()) {
                case UNAVAILABLE -> HttpStatus.CONFLICT;
                case INVALID -> HttpStatus.BAD_REQUEST;
                case MISSING -> HttpStatus.NOT_FOUND;
            };
            throw new ResponseStatusException(status, failure.getMessage());
        }
    }
}
