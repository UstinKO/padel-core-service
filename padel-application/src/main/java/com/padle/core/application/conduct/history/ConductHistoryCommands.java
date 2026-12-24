package com.padle.core.application.conduct.history;

import com.padle.core.application.conduct.ConductCommandFailure;
import com.padle.core.application.conduct.history.ConductSnapshots.RegistrationDifference;
import com.padle.core.application.conduct.history.ConductSnapshots.Target;
import com.padle.core.application.conduct.history.ConductVersions.NewVersion;
import com.padle.core.application.conduct.history.ConductVersions.StoredVersion;
import com.padle.core.application.conduct.history.ConductVersions.Version;
import com.padle.core.application.conduct.playoff.PlayoffPairs;
import com.padle.core.application.conduct.points.AdditionalPoints.Entry;
import com.padle.core.application.tournament.TournamentType;
import java.util.List;
import java.util.UUID;
import java.util.function.LongConsumer;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;

@RequiredArgsConstructor
public class ConductHistoryCommands {
    public record Actor(Long id, String name) {}
    public enum ConflictKind { REPLAYED, STALE, STALE_POINTS }
    public static final class Conflict extends RuntimeException {
        private final ConflictKind kind;
        Conflict(ConflictKind kind, String message) { super(message); this.kind = kind; }
        public ConflictKind kind() { return kind; }
    }
    public interface SwapSnapshot {
        String withSwap(String snapshot, PlayoffPairs.Outcome swap);
        PlayoffPairs.Outcome swap(String snapshot);
    }
    public interface Changes {
        void changed(long tournamentId);
        void restoredPlayoff(long tournamentId);
    }

    private final ConductVersions versions;
    private final ConductSnapshots snapshots;
    private final SwapSnapshot codec;
    private final Changes changes;

    public Object record(ConductChange change, long subjectId, Actor owner, Supplier<UUID> requestKey, String expectedVersion,
                         Long correctionVersion, Integer kingCourt, LongConsumer savedPointsVersion,
                         Supplier<Object> operation) {
        ConductSubject subject = change.subject();
        long tournamentId = requireTarget(subject, subjectId).tournamentId();
        TournamentType type = lockTournament(tournamentId);
        snapshots.flushPendingChanges();
        Target target = requireTarget(subject, subjectId);
        if (target.tournamentId() != tournamentId) {
            throw ConductCommandFailure.rejected("Tournament action target changed");
        }

        UUID key = requestKey.get();
        if (owner != null && key != null && versions.alreadyRecorded(tournamentId, owner.id(), key)) {
            throw new Conflict(ConflictKind.REPLAYED, "Tournament action already saved");
        }

        long currentVersion = revision(tournamentId);
        if (expectedVersion != null && !expectedVersion.equals(Long.toString(currentVersion))) {
            throw new Conflict(change.value().isPointsChange() ? ConflictKind.STALE_POINTS : ConflictKind.STALE,
                    "conduct.history.stale");
        }
        if (change.value() == ConductAction.FINISHED_RESULTS && correctionVersion != null
                && correctionVersion != currentVersion) {
            throw ConductCommandFailure.rejected("conduct.history.stale");
        }
        String before = snapshots.capture(tournamentId, type);
        if (currentVersion == 0) {
            save(tournamentId, null, ConductAction.BASELINE, null, target, before, null, null);
        }
        ConductAction checkpoint = change.value().checkpoint();
        if (checkpoint != null) {
            save(tournamentId, owner, checkpoint, subjectId, withPosition(target, type), before, null, null);
        }
        if (change.value() == ConductAction.ROSTER && type != TournamentType.KING_OF_COURT) {
            snapshots.keepTeamDetails(tournamentId);
        }

        Object result = operation.get();
        snapshots.flushPendingChanges();
        String after = snapshots.capture(tournamentId, type);
        if (result instanceof PlayoffPairs.Outcome exchange) {
            after = codec.withSwap(after, exchange);
        }
        if (!before.equals(after) || key != null || checkpoint != null) {
            if (result instanceof ConductResultTarget resultTarget) {
                subjectId = resultTarget.getId();
                target = requireTarget(resultTarget.conductSubject(), subjectId);
            } else if (result instanceof Entry entry) {
                subjectId = entry.playerId();
                target = entry.roundNumber() == 0
                        ? new Target(tournamentId, null, null, "BEFORE_FIRST_ROUND")
                        : new Target(tournamentId, entry.roundNumber(), null, null);
            } else if (change.value() == ConductAction.NEXT_ROUND) {
                target = requireTarget(ConductSubject.KING, subjectId);
            } else if (change.value() == ConductAction.RESULT && subject == ConductSubject.KING_ROUND) {
                target = new Target(tournamentId, target.roundNumber(), kingCourt, null);
            }
            long version = save(tournamentId, owner, change.value(), subjectId, withPosition(target, type), after, null, key);
            if (change.value().isPointsChange()) {
                savedPointsVersion.accept(version);
            }
        }
        return result;
    }

    @Transactional(readOnly = true)
    public List<Version> list(long tournamentId) {
        return versions.list(tournamentId);
    }

    @Transactional(readOnly = true)
    public Preview preview(long tournamentId, long versionId) {
        StoredVersion chosen = find(tournamentId, versionId);
        TournamentType type = snapshots.type(tournamentId);
        boolean activeRosterChanged = snapshots.activeRosterChanged(tournamentId, type, chosen.snapshot());
        var differences = snapshots.registrationDifferences(tournamentId, chosen.registrations());
        var exchange = codec.swap(chosen.snapshot());
        return new Preview(chosen.version(), revision(tournamentId), differences,
                activeRosterChanged, snapshots.cancelled(tournamentId),
                exchange);
    }

    @Transactional
    public void restore(long tournamentId, long versionId, long expectedLatest, Actor owner, Runnable authorize) {
        TournamentType type = lockTournament(tournamentId);
        authorize.run();
        if (expectedLatest != revision(tournamentId)) {
            throw ConductCommandFailure.rejected("conduct.history.stale");
        }
        if (snapshots.cancelled(tournamentId)) {
            throw ConductCommandFailure.rejected("conduct.history.cancelled");
        }
        snapshots.lockRegistrations(tournamentId);
        StoredVersion chosen = find(tournamentId, versionId);
        if (snapshots.registrationsChanged(tournamentId, chosen.registrations())) {
            throw ConductCommandFailure.rejected("conduct.history.roster_changed");
        }
        if (chosen.schemaVersion() != 1) {
            throw ConductCommandFailure.rejected("conduct.history.unsupported");
        }
        save(tournamentId, owner, ConductAction.CHECKPOINT_RESTORE, null, snapshots.position(tournamentId, type),
                snapshots.capture(tournamentId, type), null, null);
        snapshots.restore(tournamentId, type, chosen.snapshot());
        save(tournamentId, owner, ConductAction.RESTORE, null, snapshots.position(tournamentId, type),
                snapshots.capture(tournamentId, type), versionId, null);
        if (type == TournamentType.AMERICANO_TEAMS) {
            changes.restoredPlayoff(tournamentId);
        }
    }

    public long revision(long tournamentId) {
        return versions.revision(tournamentId);
    }

    private StoredVersion find(long tournamentId, long versionId) {
        return versions.find(tournamentId, versionId)
                .orElseThrow(() -> ConductCommandFailure.notFound("Tournament version not found"));
    }

    private TournamentType lockTournament(long tournamentId) {
        return snapshots.lockTournament(tournamentId)
                .orElseThrow(() -> ConductCommandFailure.notFound("Tournament not found"));
    }

    private Target requireTarget(ConductSubject subject, long id) {
        return snapshots.findTarget(subject, id)
                .orElseThrow(() -> ConductCommandFailure.notFound("Tournament action target not found"));
    }

    private long save(long tournamentId, Actor owner, ConductAction action, Long subjectId, Target target,
                      String snapshot, Long restoredFrom, UUID key) {
        long version = versions.append(new NewVersion(tournamentId, owner == null ? null : owner.id(),
                owner == null ? null : owner.name(), action, subjectId, target,
                snapshot, snapshots.registrations(tournamentId), restoredFrom, key));
        changes.changed(tournamentId);
        return version;
    }

    private Target withPosition(Target target, TournamentType type) {
        if (target.roundNumber() != null || target.stage() != null) {
            return target;
        }
        return snapshots.position(target.tournamentId(), type);
    }

    public record Preview(Version version, long latestVersion, List<RegistrationDifference> registrationDifferences,
                          boolean activeRosterChanged, boolean cancelled, PlayoffPairs.Outcome playoffSwap) {
        public boolean registrationsChanged() {
            return !registrationDifferences.isEmpty();
        }
    }
}
