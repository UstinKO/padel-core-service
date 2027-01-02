package com.padle.core.padelcoreservice.service;

import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Result;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtNotifications;
import com.padle.core.padelcoreservice.mapper.KingOfCourtMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class KingOfCourtWebSocketNotifications implements KingOfCourtNotifications {
    private final KingOfCourtStateReader stateReader;
    private final KingOfCourtMapper mapper;
    private final WebSocketService webSocket;

    @Override
    public void resultSaved(Long kingId, Long roundId, Integer courtNumber, Result result) {
        webSocket.notifyResultSaved(kingId, roundId, courtNumber, mapper.toMatchHistoryDTO(result));
    }

    @Override
    public void roundCompleted(Long kingId, Integer roundNumber) {
        webSocket.notifyRoundCompleted(kingId, roundNumber);
    }

    @Override
    public void nextRoundStarted(Long kingId, Integer roundNumber) {
        webSocket.notifyNextRoundStarted(kingId, roundNumber);
    }

    @Override
    public void tournamentFinished(Long kingId) {
        var state = stateReader.getCurrentState(kingId);
        webSocket.notifyTournamentFinished(kingId, state);
        webSocket.notifyTournamentStateUpdated(kingId, state);
    }

    @Override
    public void stateUpdated(Long kingId) {
        webSocket.notifyTournamentStateUpdated(kingId, stateReader.getCurrentState(kingId));
    }
}
