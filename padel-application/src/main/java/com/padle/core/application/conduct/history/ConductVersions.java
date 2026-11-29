package com.padle.core.application.conduct.history;

import com.padle.core.application.conduct.history.ConductSnapshots.Target;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Журнал версий проведения одного турнира. */
public interface ConductVersions {
    long revision(long tournamentId);
    boolean alreadyRecorded(long tournamentId, long ownerId, UUID key);
    List<Version> list(long tournamentId);
    Optional<StoredVersion> find(long tournamentId, long versionId);
    long append(NewVersion version);
    List<PointsAuditEntry> pointsAudit(long tournamentId);

    record Version(long id, OffsetDateTime recordedAt, String actorName, ConductAction action, Long subjectId,
                   Integer roundNumber, Integer courtNumber, String stage, Long restoredFrom) {}
    record StoredVersion(Version version, String snapshot, String registrations, int schemaVersion) {}
    record NewVersion(long tournamentId, Long actorId, String actorName, ConductAction action, Long subjectId,
                      Target target, String snapshot, String registrations, Long restoredFrom, UUID requestKey) {}
    record PointsAuditEntry(OffsetDateTime time, String actor, String action, String playerName,
                            int roundNumber, int delta, String note) {}
}
