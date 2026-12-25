package com.padle.core.padelcoreservice.service.conduct;

import com.padle.core.application.conduct.history.ConductAction;
import com.padle.core.application.conduct.history.ConductChange;
import com.padle.core.application.conduct.history.ConductHistoryCommands;
import com.padle.core.application.conduct.history.ConductRevision;
import com.padle.core.application.conduct.history.ConductSubject;
import com.padle.core.application.conduct.history.ConductVersions.Version;
import com.padle.core.padelcoreservice.dto.americano.AmericanoMatchResultDto;
import com.padle.core.padelcoreservice.dto.conduct.FinishedResults.Correction;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.service.americano.ConductCommandErrors;
import com.padle.core.web.admin.AdminTournamentAccess;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class TournamentConductHistory implements ConductRevision {
    private final ConductHistoryCommands commands;
    private final AdminTournamentAccess access;

    Object record(ConductChange change, Object[] args, Supplier<Object> operation) {
        long subjectId = change.subject() == ConductSubject.AMERICANO_RESULT
                ? ((AmericanoMatchResultDto) args[change.argument()]).getMatchId() : (Long) args[change.argument()];
        var attributes = RequestContextHolder.getRequestAttributes();
        String expected = attributes instanceof ServletRequestAttributes request
                ? request.getRequest().getParameter("expectedConductVersion") : null;
        Long correction = change.value() == ConductAction.FINISHED_RESULTS && args[1] instanceof Correction value
                ? value.expectedVersion() : null;
        Integer court = change.value() == ConductAction.RESULT && change.subject() == ConductSubject.KING_ROUND
                ? (Integer) args[1] : null;
        try {
            return ConductCommandErrors.translate(() -> commands.record(change, subjectId, actor(currentOwner(args)),
                    this::requestKey, expected, correction, court,
                    version -> responseHeader("X-Conduct-Version", Long.toString(version)), operation));
        } catch (ConductHistoryCommands.Conflict conflict) {
            boolean replay = conflict.kind() == ConductHistoryCommands.ConflictKind.REPLAYED;
            markResponse(replay ? "X-Conduct-Replayed" : "X-Conduct-Stale");
            if (conflict.kind() == ConductHistoryCommands.ConflictKind.STALE) {
                throw new InvalidStateException(conflict.getMessage());
            }
            throw new ResponseStatusException(HttpStatus.CONFLICT, conflict.getMessage());
        }
    }

    public List<Version> list(long tournamentId, Owner owner) {
        access.assertCanManageTournament(owner, tournamentId);
        return commands.list(tournamentId);
    }

    public ConductHistoryCommands.Preview preview(long tournamentId, long versionId, Owner owner) {
        access.assertCanManageTournament(owner, tournamentId);
        return ConductCommandErrors.translate(() -> commands.preview(tournamentId, versionId));
    }

    public void restore(long tournamentId, long versionId, long expectedLatest, Owner owner) {
        ConductCommandErrors.translate(() -> commands.restore(tournamentId, versionId, expectedLatest, actor(owner),
                () -> access.assertCanManageTournament(owner, tournamentId)));
    }

    public long revision(long tournamentId) { return commands.revision(tournamentId); }

    private ConductHistoryCommands.Actor actor(Owner owner) {
        return owner == null ? null : new ConductHistoryCommands.Actor(owner.getId(), actorName(owner));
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

}
