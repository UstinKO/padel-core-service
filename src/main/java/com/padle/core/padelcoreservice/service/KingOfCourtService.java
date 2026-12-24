package com.padle.core.padelcoreservice.service;

import com.padle.core.web.player.PublicKingOfCourtState;

import com.padle.core.web.admin.AdminKingOfCourt;

import com.padle.core.application.conduct.history.ConductAction;
import com.padle.core.application.conduct.history.ConductSubject;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtCommands;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.RawStats;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Run;
import com.padle.core.padelcoreservice.annotation.Timed;
import com.padle.core.web.conduct.kingofcourt.KingOfCourtStateDTO;
import com.padle.core.web.conduct.kingofcourt.MatchHistoryDTO;
import com.padle.core.web.conduct.kingofcourt.PlayerStatsDTO;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.service.conduct.ConductChange;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.function.Supplier;

@Service
@RequiredArgsConstructor
@Transactional
public class KingOfCourtService implements AdminKingOfCourt, PublicKingOfCourtState {
    private final KingOfCourtCommands commands;
    private final KingOfCourtStateReader stateReader;
    private final TournamentAccessService tournamentAccessService;

    @ConductChange(value = ConductAction.START, argument = 1)
    public Run initializeTournament(Owner currentOwner, Long tournamentId, Integer maxCourts, Integer calibrationRounds) {
        return execute(() -> commands.initializeTournament(tournamentId, maxCourts, calibrationRounds,
                access -> tournamentAccessService.assertCanManage(currentOwner, access)));
    }

    @ConductChange(value = ConductAction.RESULT, subject = ConductSubject.KING_ROUND)
    public void saveMatchResult(Long roundId, Integer courtNumber, List<Long> winnerIds, List<Long> loserIds,
                                Integer winnersScore, Integer losersScore, boolean assignedPairRequired) {
        execute(() -> commands.saveMatchResult(roundId, courtNumber, winnerIds, loserIds, winnersScore, losersScore,
                assignedPairRequired));
    }

    @ConductChange(value = ConductAction.NEXT_ROUND, subject = ConductSubject.KING)
    public void nextRound(Long kingId) {
        execute(() -> commands.nextRound(kingId));
    }

    @ConductChange(value = ConductAction.FINISH, subject = ConductSubject.KING)
    public void finishTournament(Long kingId) {
        execute(() -> commands.finishTournament(kingId));
    }

    @ConductChange(value = ConductAction.RESTART, subject = ConductSubject.KING)
    public Long resetTournament(Long kingId) {
        return execute(() -> commands.resetTournament(kingId));
    }

    public void updateYoutubeLink(Long kingId, String youtubeLink) {
        execute(() -> commands.updateYoutubeLink(kingId, youtubeLink));
    }

    @ConductChange(value = ConductAction.RESULT, subject = ConductSubject.KING_RESULT)
    public void updateMatchResult(Long resultId, Integer courtNumber, List<Long> winnerIds, List<Long> loserIds,
                                  Integer winnersScore, Integer losersScore, boolean assignedPairRequired) {
        execute(() -> commands.updateMatchResult(resultId, courtNumber, winnerIds, loserIds, winnersScore, losersScore,
                assignedPairRequired));
    }

    public void correctFinishedScore(Long resultId, Integer winnersScore, Integer losersScore, Owner owner) {
        execute(() -> commands.correctFinishedScore(resultId, winnersScore, losersScore,
                access -> tournamentAccessService.assertCanManage(owner, access)));
    }

    @ConductChange(value = ConductAction.RESET_ROUND, subject = ConductSubject.KING_ROUND)
    public void resetRound(Long roundId) {
        execute(() -> commands.resetRound(roundId));
    }

    @Timed(
            name = "kingofcourt.state.time",
            description = "Time taken to fetch full King of Court state (rounds, history, courts, ranking)",
            tags = {"service=kingofcourt", "operation=state"}
    )
    public KingOfCourtStateDTO getCurrentState(Long kingId) {
        return stateReader.getCurrentState(kingId);
    }

    @Timed(
            name = "kingofcourt.ranking.time",
            description = "Time taken to fetch King of Court ranking",
            tags = {"service=kingofcourt", "operation=ranking"}
    )
    public List<PlayerStatsDTO> getRanking(Long kingId) {
        return stateReader.getRanking(kingId);
    }

    public List<MatchHistoryDTO> getPlayerMatchHistory(Long kingId, Long playerId) {
        return stateReader.getPlayerMatchHistory(kingId, playerId);
    }

    public List<PlayerStatsDTO> getPlayerStats(Long kingId) {
        return stateReader.getPlayerStats(kingId);
    }

    public List<RawStats> getRawPlayerStats(Long kingId) {
        return stateReader.getRawPlayerStats(kingId);
    }

    private void execute(Runnable command) {
        try {
            command.run();
        } catch (KingOfCourtCommands.InvalidState | KingOfCourtCommands.NotFound failure) {
            throw translate(failure);
        }
    }

    private <T> T execute(Supplier<T> command) {
        try {
            return command.get();
        } catch (KingOfCourtCommands.InvalidState | KingOfCourtCommands.NotFound failure) {
            throw translate(failure);
        }
    }

    private RuntimeException translate(RuntimeException failure) {
        return failure instanceof KingOfCourtCommands.InvalidState
                ? new InvalidStateException(failure.getMessage(), failure)
                : new ResourceNotFoundException(failure.getMessage());
    }
}
