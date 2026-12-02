package com.padle.core.padelcoreservice.service.conduct;

import com.padle.core.application.conduct.points.AdditionalPoints.Entry;
import com.padle.core.application.conduct.history.ConductAction;
import com.padle.core.application.conduct.history.ConductSnapshots.RegistrationDifference;
import com.padle.core.application.conduct.history.ConductSnapshots.Target;
import com.padle.core.application.conduct.history.ConductSnapshots;
import com.padle.core.application.conduct.history.ConductSubject;
import com.padle.core.application.conduct.history.ConductVersions.NewVersion;
import com.padle.core.application.conduct.history.ConductVersions.StoredVersion;
import com.padle.core.application.conduct.history.ConductVersions.Version;
import com.padle.core.application.conduct.history.ConductVersions;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.padelcoreservice.dto.americano.AmericanoMatchResultDto;
import com.padle.core.padelcoreservice.dto.conduct.FinishedResults.Correction;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.service.PublicLiveNotifications;
import com.padle.core.padelcoreservice.service.TournamentAccessService;
import com.padle.core.padelcoreservice.service.WebSocketService;
import com.padle.core.padelcoreservice.service.americano.PlayoffPairExchange;
import com.padle.core.persistence.conduct.americano.AmericanoMatch;
import com.padle.core.persistence.conduct.americano.AmericanoRound;
import com.padle.core.persistence.conduct.kingofcourt.TournamentKingOfCourt;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
public class TournamentConductHistory {

    private final ConductVersions versions;
    private final PublicLiveNotifications publicChanges;
    private final WebSocketService webSocket;
    private final ConductSnapshots snapshots;
    private final TournamentAccessService access;
    private final JsonMapper json;

    Object record(ConductChange change, Object[] args, Supplier<Object> operation) {
        ConductSubject subject = change.subject();
        long subjectId = subject == ConductSubject.AMERICANO_RESULT
                ? ((AmericanoMatchResultDto) args[change.argument()]).getMatchId()
                : (Long) args[change.argument()];
        long tournamentId = requireTarget(subject, subjectId).tournamentId();
        TournamentType type = lockTournament(tournamentId);
        snapshots.flushPendingChanges();
        Target target = requireTarget(subject, subjectId);
        if (target.tournamentId() != tournamentId) {
            throw new InvalidStateException("Tournament action target changed");
        }

        Owner owner = currentOwner(args);
        UUID key = requestKey();
        if (owner != null && key != null && versions.alreadyRecorded(tournamentId, owner.getId(), key)) {
            markResponse("X-Conduct-Replayed");
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Tournament action already saved");
        }

        long currentVersion = revision(tournamentId);
        checkExpectedVersion(currentVersion, change.value());
        if (change.value() == ConductAction.FINISHED_RESULTS && args[1] instanceof Correction correction
                && correction.expectedVersion() != currentVersion) {
            throw new InvalidStateException("conduct.history.stale");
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
        if (result instanceof PlayoffPairExchange.Outcome exchange) {
            ObjectNode auditSnapshot = (ObjectNode) json.readTree(after);
            auditSnapshot.set("playoffSwap", json.valueToTree(exchange));
            after = json.writeValueAsString(auditSnapshot);
        }
        if (!before.equals(after) || key != null || checkpoint != null) {
            if (result instanceof TournamentKingOfCourt king) {
                subjectId = king.getId();
                target = requireTarget(ConductSubject.KING, subjectId);
            } else if (result instanceof AmericanoMatch match) {
                subjectId = match.getId();
                target = requireTarget(ConductSubject.AMERICANO_MATCH, subjectId);
            } else if (result instanceof AmericanoRound round) {
                subjectId = round.getId();
                target = requireTarget(ConductSubject.AMERICANO_ROUND, subjectId);
            } else if (result instanceof Entry entry) {
                subjectId = entry.playerId();
                target = entry.roundNumber() == 0
                        ? new Target(tournamentId, null, null, "BEFORE_FIRST_ROUND")
                        : new Target(tournamentId, entry.roundNumber(), null, null);
            } else if (change.value() == ConductAction.NEXT_ROUND) {
                target = requireTarget(ConductSubject.KING, subjectId);
            } else if (change.value() == ConductAction.RESULT && subject == ConductSubject.KING_ROUND) {
                target = new Target(tournamentId, target.roundNumber(), (Integer) args[1], null);
            }
            long version = save(tournamentId, owner, change.value(), subjectId, withPosition(target, type), after, null, key);
            if (change.value().isPointsChange()) {
                responseHeader("X-Conduct-Version", Long.toString(version));
            }
        }
        return result;
    }

    @Transactional(readOnly = true)
    public List<Version> list(long tournamentId, Owner owner) {
        access.assertCanManageTournament(owner, tournamentId);
        return versions.list(tournamentId);
    }

    @Transactional(readOnly = true)
    public Preview preview(long tournamentId, long versionId, Owner owner) {
        access.assertCanManageTournament(owner, tournamentId);
        StoredVersion chosen = find(tournamentId, versionId);
        TournamentType type = snapshots.type(tournamentId);
        boolean activeRosterChanged = snapshots.activeRosterChanged(tournamentId, type, chosen.snapshot());
        var differences = snapshots.registrationDifferences(tournamentId, chosen.registrations());
        var exchange = json.readTree(chosen.snapshot()).get("playoffSwap");
        return new Preview(chosen.version(), revision(tournamentId), differences,
                activeRosterChanged, snapshots.cancelled(tournamentId),
                exchange == null ? null : json.treeToValue(exchange, PlayoffPairExchange.Outcome.class));
    }

    @Transactional
    public void restore(long tournamentId, long versionId, long expectedLatest, Owner owner) {
        TournamentType type = lockTournament(tournamentId);
        access.assertCanManageTournament(owner, tournamentId);
        if (expectedLatest != revision(tournamentId)) {
            throw new InvalidStateException("conduct.history.stale");
        }
        if (snapshots.cancelled(tournamentId)) {
            throw new InvalidStateException("conduct.history.cancelled");
        }
        snapshots.lockRegistrations(tournamentId);
        StoredVersion chosen = find(tournamentId, versionId);
        if (snapshots.registrationsChanged(tournamentId, chosen.registrations())) {
            throw new InvalidStateException("conduct.history.roster_changed");
        }
        if (chosen.schemaVersion() != 1) {
            throw new InvalidStateException("conduct.history.unsupported");
        }
        save(tournamentId, owner, ConductAction.CHECKPOINT_RESTORE, null, snapshots.position(tournamentId, type),
                snapshots.capture(tournamentId, type), null, null);
        snapshots.restore(tournamentId, type, chosen.snapshot());
        save(tournamentId, owner, ConductAction.RESTORE, null, snapshots.position(tournamentId, type),
                snapshots.capture(tournamentId, type), versionId, null);
        if (type == TournamentType.AMERICANO_TEAMS) {
            webSocket.notifyTeamPlayoffStateUpdated(tournamentId);
        }
    }

    public long revision(long tournamentId) {
        return versions.revision(tournamentId);
    }

    private StoredVersion find(long tournamentId, long versionId) {
        return versions.find(tournamentId, versionId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament version not found"));
    }

    private TournamentType lockTournament(long tournamentId) {
        return snapshots.lockTournament(tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament not found"));
    }

    private Target requireTarget(ConductSubject subject, long id) {
        return snapshots.findTarget(subject, id)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament action target not found"));
    }

    private long save(long tournamentId, Owner owner, ConductAction action, Long subjectId, Target target,
                      String snapshot, Long restoredFrom, UUID key) {
        long version = versions.append(new NewVersion(tournamentId, owner == null ? null : owner.getId(),
                owner == null ? null : actorName(owner), action, subjectId, target,
                snapshot, snapshots.registrations(tournamentId), restoredFrom, key));
        publicChanges.changed(tournamentId);
        return version;
    }

    private Owner currentOwner(Object[] args) {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof Owner owner) {
            return owner;
        }
        return Stream.of(args).filter(Owner.class::isInstance).map(Owner.class::cast).findFirst().orElse(null);
    }

    private String actorName(Owner owner) {
        String name = Stream.of(owner.getFirstName(), owner.getLastName())
                .filter(Objects::nonNull).filter(part -> !part.isBlank())
                .reduce((first, last) -> first + " " + last).orElse("#" + owner.getId());
        return name.substring(0, Math.min(name.length(), 255));
    }

    private Target withPosition(Target target, TournamentType type) {
        if (target.roundNumber() != null || target.stage() != null) {
            return target;
        }
        return snapshots.position(target.tournamentId(), type);
    }

    private void checkExpectedVersion(long currentVersion, ConductAction action) {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            String expected = attributes.getRequest().getParameter("expectedConductVersion");
            if (expected != null && !expected.equals(Long.toString(currentVersion))) {
                markResponse("X-Conduct-Stale");
                if (action.isPointsChange()) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "conduct.history.stale");
                }
                throw new InvalidStateException("conduct.history.stale");
            }
        }
    }

    private void markResponse(String header) {
        responseHeader(header, "true");
    }

    private void responseHeader(String header, String value) {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes
                && attributes.getResponse() != null) {
            attributes.getResponse().setHeader(header, value);
        }
    }

    private UUID requestKey() {
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes)) {
            return null;
        }
        String key = attributes.getRequest().getHeader("Idempotency-Key");
        if (key == null) {
            key = attributes.getRequest().getParameter("conductRequestKey");
        }
        if (key == null || key.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(key);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid idempotency key");
        }
    }

    public record Preview(Version version, long latestVersion, List<RegistrationDifference> registrationDifferences,
                          boolean activeRosterChanged, boolean cancelled, PlayoffPairExchange.Outcome playoffSwap) {
        public boolean registrationsChanged() {
            return !registrationDifferences.isEmpty();
        }
    }
}
