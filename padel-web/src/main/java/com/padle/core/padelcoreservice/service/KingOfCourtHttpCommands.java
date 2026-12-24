package com.padle.core.padelcoreservice.service;

import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.mapper.KingOfCourtMapper;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.web.conduct.kingofcourt.KingOfCourtCommandActions;
import com.padle.core.web.conduct.kingofcourt.KingOfCourtMatchResultRequest;
import com.padle.core.web.conduct.kingofcourt.KingOfCourtInitializationDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionException;
import org.springframework.web.server.ResponseStatusException;

@Component
@RequiredArgsConstructor
@Slf4j
class KingOfCourtHttpCommands implements KingOfCourtCommandActions {
    private final KingOfCourtService commands;
    private final KingOfCourtMapper mapper;
    private final TournamentAccessService access;

    @Override
    public KingOfCourtInitializationDTO initialize(UserDetails principal, Long tournamentId,
                                                   int maxCourts, int calibrationRounds) {
        try {
            return mapper.toInitializationDTO(commands.initializeTournament(owner(principal), tournamentId,
                    maxCourts, calibrationRounds));
        } catch (InvalidStateException | ResourceNotFoundException | AccessDeniedException
                 | ResponseStatusException | DataAccessException | TransactionException failure) {
            log.error("Error initializing King of Court", failure);
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, failure.getMessage());
        }
    }

    @Override
    public void saveResult(UserDetails principal, KingOfCourtMatchResultRequest request) {
        access.assertCanManageKingRound(owner(principal), request.roundId());
        execute(() -> commands.saveMatchResult(request.roundId(), request.courtNumber(), request.winners(),
                request.losers(), request.winnersScore(), request.losersScore(), request.assignedPairRequired()));
    }

    @Override
    public void updateResult(UserDetails principal, Long resultId, KingOfCourtMatchResultRequest request) {
        access.assertCanManageKingResult(owner(principal), resultId);
        execute(() -> commands.updateMatchResult(resultId, request.courtNumber(), request.winners(), request.losers(),
                request.winnersScore(), request.losersScore(), request.assignedPairRequired()));
    }

    @Override
    public void nextRound(UserDetails principal, Long kingId) {
        access.assertCanManageKing(owner(principal), kingId);
        execute(() -> commands.nextRound(kingId));
    }

    @Override
    public void finish(UserDetails principal, Long kingId) {
        access.assertCanManageKing(owner(principal), kingId);
        execute(() -> commands.finishTournament(kingId));
    }

    @Override
    public void updateYoutubeLink(UserDetails principal, Long kingId, String youtubeLink) {
        access.assertCanManageKing(owner(principal), kingId);
        execute(() -> commands.updateYoutubeLink(kingId, youtubeLink));
    }

    @Override
    public void resetRound(UserDetails principal, Long roundId) {
        access.assertCanManageKingRound(owner(principal), roundId);
        execute(() -> commands.resetRound(roundId));
    }

    private Owner owner(UserDetails principal) {
        // Контракт Spring подставлял null для principal другого типа.
        return principal instanceof Owner owner ? owner : null;
    }

    private void execute(Runnable command) {
        try {
            command.run();
        } catch (InvalidStateException failure) {
            throw new Rejected(failure.getMessage(), failure);
        }
    }
}
