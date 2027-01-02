package com.padle.core.application.conduct.playoff;

import com.padle.core.application.conduct.history.ConductRevision;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.MatchState;
import com.padle.core.application.conduct.history.ConductSubject;
import com.padle.core.application.conduct.history.ConductAction;
import com.padle.core.application.conduct.americano.AmericanoRoundStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.application.conduct.history.ConductChange;
import com.padle.core.application.conduct.ConductCommandFailure;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Objects;
import java.util.stream.IntStream;

@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PlayoffCourtCommands {
    private final TeamPlayoffWrites storage;
    private final PlayoffMatchOperations playoff;
    private final ConductRevision history;

    public record Court(int number, List<MatchState> occupants) {}

    public record Options(long version, MatchState match, boolean canQueue, List<Court> courts) {}

    public record Change(long version, Integer courtNumber, Long swapMatchId, boolean confirmed) {}

    public Options options(Long matchId) {
        var source = requireMatch(matchId);
        long tournamentId = source.getTournament().getId();
        long version = history.revision(tournamentId);
        var active = storage.matches(tournamentId).stream()
                .filter(MatchState::isInProgress).toList();
        var courts = IntStream.rangeClosed(1, playoff.getConfiguredCourts(tournamentId))
                .mapToObj(number -> new Court(number, active.stream()
                        .filter(match -> Objects.equals(number, match.getCourtNumber()))
                        .toList())).toList();
        if (history.revision(tournamentId) != version) throw invalid("stale");
        return new Options(version, source, canQueue(source), courts);
    }

    @Transactional
    @ConductChange(value = ConductAction.COURT, subject = ConductSubject.AMERICANO_MATCH)
    public MatchState change(Long matchId, Change change) {
        var source = requireMatch(matchId);
        long tournamentId = source.getTournament().getId();
        if (history.revision(tournamentId) != change.version()) throw invalid("stale");
        if (Objects.equals(source.getCourtNumber(), change.courtNumber()) && change.swapMatchId() == null) return source;
        if ((source.isInProgress() || source.isCompleted() || change.swapMatchId() != null) && !change.confirmed()) {
            throw invalid("confirm");
        }
        if (change.courtNumber() == null) {
            if (!canQueue(source) || change.swapMatchId() != null) throw invalid("queue_unavailable");
            source.setCourtNumber(null);
            source.setStatus(AmericanoRoundStatus.QUEUED);
            source.setStartedAt(null);
            source.setPlayoffPlayStarted(false);
            source.setPairingConfirmed(true);
        } else {
            if (source.isQueued() || source.getStatus() == AmericanoRoundStatus.PENDING) playoff.validateParticipantsReady(source);
            if (!source.isCompleted() && source.getPlayoffStage() != null) {
                playoff.validatePlayoffStart(source);
            }
            if (!source.isCompleted() && (source.getTeam1Id() == null || source.getTeam2Id() == null)) {
                throw invalid("unavailable");
            }
            validateCourt(tournamentId, change.courtNumber());
            changeAssignedCourt(source, change);
        }
        storage.saveMatch(source);
        playoff.notifyAfterCommit(source);
        return source;
    }

    private void changeAssignedCourt(MatchState source, Change change) {
        if (source.isCompleted()) {
            if (change.swapMatchId() != null) throw invalid("swap_unavailable");
        } else {
            var occupants = occupants(source, change.courtNumber());
            if (change.swapMatchId() == null) {
                if (!occupants.isEmpty()) throw invalid("occupied");
            } else {
                swap(source, change, occupants);
            }
        }
        source.setPairingConfirmed(true);
        source.setCourtNumber(change.courtNumber());
        if (source.isQueued() || source.getStatus() == AmericanoRoundStatus.PENDING) {
            source.start();
            if (source.getPlayoffStage() != null) source.setPlayoffPlayStarted(true);
        }
    }

    private void swap(MatchState source, Change change, List<MatchState> occupants) {
        if (!source.isInProgress() || occupants.size() != 1
                || !occupants.get(0).getId().equals(change.swapMatchId())) throw invalid("swap_unavailable");
        int previous = Objects.requireNonNullElse(source.getCourtNumber(), 0);
        validateCourt(source.getTournament().getId(), previous);
        var other = occupants.get(0);
        if (occupants(other, previous).stream().anyMatch(match -> !match.getId().equals(source.getId()))) {
            throw invalid("occupied");
        }
        other.setCourtNumber(previous);
        storage.saveMatch(other);
        playoff.notifyAfterCommit(other);
    }

    private List<MatchState> occupants(MatchState source, int court) {
        return storage.matches(source.getTournament().getId()).stream()
                .filter(MatchState::isInProgress)
                .filter(match -> !match.getId().equals(source.getId()) && Objects.equals(match.getCourtNumber(), court))
                .toList();
    }

    private void validateCourt(long tournamentId, int court) {
        if (court < 1 || court > playoff.getConfiguredCourts(tournamentId)) throw invalid("invalid");
    }

    private MatchState requireMatch(long id) {
        var match = storage.match(id).orElseThrow(() -> ConductCommandFailure.notFound("Match not found"));
        if (match.getTournament().getTipo() != TournamentType.AMERICANO_TEAMS
                || match.getStatus() == AmericanoRoundStatus.CANCELLED) throw invalid("unavailable");
        return match;
    }

    private boolean canQueue(MatchState match) {
        return !match.isCompleted() && match.getCompletedAt() == null
                && match.getTeam1Id() != null && match.getTeam2Id() != null

                && match.getTeam1Games() == null && match.getTeam2Games() == null
                && match.getTeam1Score() == null && match.getTeam2Score() == null;
    }

    private ConductCommandFailure invalid(String reason) {
        return ConductCommandFailure.rejected("admin.playoff.courts." + reason);
    }
}
