package com.padle.core.padelcoreservice.service.americano;

import com.padle.core.application.conduct.playoff.PlayoffPairCommands;
import com.padle.core.application.conduct.playoff.PlayoffPairs;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class PlayoffPairExchange implements PlayoffPairs {
    private final PlayoffPairCommands commands;

    @Override
    public Options options(Long matchId, int slot, boolean correction) {
        return ConductCommandErrors.translate(() -> commands.options(matchId, slot, correction));
    }

    @Override
    public Outcome exchange(Long matchId, Request request) {
        return ConductCommandErrors.translate(() -> commands.exchange(matchId, request));
    }

    @Override
    public Outcome correct(Long matchId, Correction correction) {
        return ConductCommandErrors.translate(() -> commands.correct(matchId, correction));
    }

    @Override
    public void markStarted(Long matchId) {
        ConductCommandErrors.translate(() -> commands.markStarted(matchId));
    }
}
