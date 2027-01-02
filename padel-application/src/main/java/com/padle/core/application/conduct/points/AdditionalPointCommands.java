package com.padle.core.application.conduct.points;

import com.padle.core.application.conduct.history.ConductVersions;
import com.padle.core.application.conduct.history.ConductVersions.PointsAuditEntry;
import com.padle.core.application.conduct.points.AdditionalPoints.Entry;
import com.padle.core.application.conduct.points.AdditionalPoints.Player;
import com.padle.core.application.conduct.points.AdditionalPoints.Scope;
import com.padle.core.application.tournament.TournamentType;
import java.util.List;
import java.util.UUID;
import java.util.function.LongConsumer;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;

@RequiredArgsConstructor
@Transactional
public class AdditionalPointCommands {
    public enum Reason { UNAVAILABLE, INVALID, MISSING }
    public static final class Failure extends RuntimeException {
        private final Reason reason;
        Failure(Reason reason, String message) { super(message); this.reason = reason; }
        public Reason reason() { return reason; }
    }
    private final AdditionalPoints store;
    private final ConductVersions versions;
    private final LongConsumer kingChanged;

    @Transactional(readOnly = true)
    public Editor editor(Long tournamentId, boolean finishedResults) {
        long version = versions.revision(tournamentId);
        Context context = context(tournamentId, finishedResults);
        var scope = context.scope();
        return new Editor(version, store.players(scope), store.rounds(scope), store.sheet(scope).entries(),
                versions.pointsAudit(tournamentId));
    }

    public Entry add(Long tournamentId, boolean finishedResults, Change change) {
        Context context = context(tournamentId, finishedResults);
        return save(context, validated(context, UUID.randomUUID(), change));
    }

    public Entry edit(Long tournamentId, boolean finishedResults, UUID id, Change change) {
        Context context = context(tournamentId, finishedResults);
        activeEntry(context, id);
        return save(context, validated(context, id, change));
    }

    public Entry cancel(Long tournamentId, boolean finishedResults, UUID id) {
        Context context = context(tournamentId, finishedResults);
        Entry old = activeEntry(context, id);
        return save(context, new Entry(old.id(), old.playerId(), old.roundNumber(), old.delta(), old.note(), true));
    }

    private Context context(long tournamentId, boolean finishedResults) {
        var state = store.state(tournamentId);
        if ("CANCELADO".equals(state.status()) || !state.supported()) {
            throw new Failure(Reason.UNAVAILABLE, "additional.points.unavailable");
        }
        boolean finished = state.type() == TournamentType.KING_OF_COURT
                ? state.finishedKing() : "FINALIZADO".equals(state.status());
        Context context = new Context(tournamentId, state.kingId());
        if (finished != finishedResults || store.rounds(context.scope()).isEmpty()) {
            throw new Failure(Reason.UNAVAILABLE, "additional.points.unavailable");
        }
        return context;
    }

    private Entry validated(Context context, UUID id, Change change) {
        if (change.delta() == 0 || change.delta() == Integer.MIN_VALUE || change.note().length() > 500 || change.roundNumber() < 0
                || change.roundNumber() > 0 && !store.rounds(context.scope()).contains(change.roundNumber())
                || store.players(context.scope()).stream().noneMatch(player -> player.id() == change.playerId())) {
            throw new Failure(Reason.INVALID, "additional.points.invalid");
        }
        return new Entry(id, change.playerId(), change.roundNumber(), change.delta(), change.note().strip(), false);
    }

    private Entry activeEntry(Context context, UUID id) {
        return store.sheet(context.scope()).entries().stream().filter(entry -> entry.id().equals(id) && !entry.cancelled())
                .findFirst().orElseThrow(() -> new Failure(Reason.MISSING, null));
    }

    private Entry save(Context context, Entry entry) {
        store.save(context.tournamentId(), context.kingId(), entry);
        if (context.kingId() != null) {
            kingChanged.accept(context.kingId());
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
