package com.padle.core.padelcoreservice.service.conduct;

import com.padle.core.application.conduct.history.ConductChange;

import com.padle.core.application.conduct.history.ConductAction;
import com.padle.core.application.conduct.history.ConductVersions.PointsAuditEntry;
import com.padle.core.application.conduct.history.ConductVersions;
import com.padle.core.application.conduct.points.AdditionalPoints.Entry;
import com.padle.core.application.conduct.points.AdditionalPoints.Player;
import com.padle.core.application.conduct.points.AdditionalPoints.Scope;
import com.padle.core.application.conduct.points.AdditionalPoints;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.service.TournamentAccessService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AdditionalPointsService {

    private final AdditionalPoints store;
    private final TournamentAccessService access;
    private final ConductVersions versions;
    private final ApplicationEventPublisher events;

    @Transactional(readOnly = true)
    public Editor editor(Long tournamentId, boolean finishedResults, Owner owner) {
        access.assertCanManageTournament(owner, tournamentId);
        long version = versions.revision(tournamentId);
        Context context = context(tournamentId, finishedResults);
        var scope = context.scope();
        return new Editor(version, store.players(scope), store.rounds(scope), store.sheet(scope).entries(),
                versions.pointsAudit(tournamentId));
    }

    @ConductChange(ConductAction.ADD_POINTS)
    public Entry add(Long tournamentId, boolean finishedResults, Change change, Owner owner) {
        Context context = authorizedContext(tournamentId, finishedResults, owner);
        return save(context, validated(context, UUID.randomUUID(), change));
    }

    @ConductChange(ConductAction.EDIT_POINTS)
    public Entry edit(Long tournamentId, boolean finishedResults, UUID id, Change change, Owner owner) {
        Context context = authorizedContext(tournamentId, finishedResults, owner);
        activeEntry(context, id);
        return save(context, validated(context, id, change));
    }

    @ConductChange(ConductAction.CANCEL_POINTS)
    public Entry cancel(Long tournamentId, boolean finishedResults, UUID id, Owner owner) {
        Context context = authorizedContext(tournamentId, finishedResults, owner);
        Entry old = activeEntry(context, id);
        return save(context, new Entry(old.id(), old.playerId(), old.roundNumber(), old.delta(), old.note(), true));
    }

    private Context authorizedContext(long tournamentId, boolean finishedResults, Owner owner) {
        access.assertCanManageTournament(owner, tournamentId);
        return context(tournamentId, finishedResults);
    }

    private Context context(long tournamentId, boolean finishedResults) {
        var state = store.state(tournamentId);
        if ("CANCELADO".equals(state.status()) || !state.supported()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "additional.points.unavailable");
        }
        boolean finished = state.type() == TournamentType.KING_OF_COURT
                ? state.finishedKing() : "FINALIZADO".equals(state.status());
        Context context = new Context(tournamentId, state.kingId());
        if (finished != finishedResults || store.rounds(context.scope()).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "additional.points.unavailable");
        }
        return context;
    }

    private Entry validated(Context context, UUID id, Change change) {
        if (change.delta() == 0 || change.delta() == Integer.MIN_VALUE || change.note().length() > 500 || change.roundNumber() < 0
                || change.roundNumber() > 0 && !store.rounds(context.scope()).contains(change.roundNumber())
                || store.players(context.scope()).stream().noneMatch(player -> player.id() == change.playerId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "additional.points.invalid");
        }
        return new Entry(id, change.playerId(), change.roundNumber(), change.delta(), change.note().strip(), false);
    }

    private Entry activeEntry(Context context, UUID id) {
        return store.sheet(context.scope()).entries().stream().filter(entry -> entry.id().equals(id) && !entry.cancelled())
                .findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private Entry save(Context context, Entry entry) {
        store.save(context.tournamentId(), context.kingId(), entry);
        if (context.kingId() != null) {
            events.publishEvent(new KingPointsChanged(context.kingId()));
        }
        return entry;
    }

    public record Editor(long conductVersion, List<Player> players, List<Integer> rounds,
                         List<Entry> entries, List<PointsAuditEntry> history) {}
    public record Change(long playerId, int roundNumber, int delta, String note) {}
    public record KingPointsChanged(long kingId) {}

    private record Context(long tournamentId, Long kingId) {
        Scope scope() {
            return kingId != null ? Scope.forKing(kingId) : Scope.forAmericano(tournamentId);
        }
    }
}
