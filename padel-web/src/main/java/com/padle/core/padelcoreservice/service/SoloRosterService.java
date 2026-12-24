package com.padle.core.padelcoreservice.service;

import com.padle.core.application.conduct.history.ConductAction;
import com.padle.core.application.conduct.history.ConductChange;
import com.padle.core.application.registration.SoloRoster;
import com.padle.core.application.registration.SoloRosterCommands;
import com.padle.core.application.tournament.TournamentAccessContext;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.web.admin.AdminTournamentAccess;
import java.util.List;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class SoloRosterService {
    private final SoloRosterCommands commands;
    private final AdminTournamentAccess access;

    public SoloRoster.Board board(long eventId, Owner owner) {
        return commands.board(eventId, authorize(owner));
    }

    public List<SoloRoster.Found> search(long eventId, Owner owner, String query) {
        return commands.search(eventId, authorize(owner), query);
    }

    public SoloRoster.Preview preview(long eventId, Owner owner, SoloRoster.Command command) {
        return commands.preview(eventId, authorize(owner), command);
    }

    @ConductChange(ConductAction.ROSTER)
    public SoloRoster.Result apply(long eventId, Owner owner, SoloRoster.Command command) {
        var authorize = authorize(owner);
        return commands.apply(eventId, owner.getId(), authorize, command);
    }

    private Consumer<TournamentAccessContext> authorize(Owner owner) {
        if (owner == null || !Boolean.TRUE.equals(owner.getIsActive())) {
            throw new AccessDeniedException("Forbidden");
        }
        return event -> access.assertCanManage(owner, event);
    }
}
