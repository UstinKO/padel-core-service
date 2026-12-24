package com.padle.core.padelcoreservice.service.americano;

import com.padle.core.application.conduct.playoff.PlayoffCourtCommands;
import com.padle.core.application.conduct.playoff.PlayoffCourtCommands.Change;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.MatchState;
import com.padle.core.web.conduct.playoff.PlayoffCourts;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class TeamPlayoffCourts implements PlayoffCourts {
    private final PlayoffCourtCommands commands;
    private final TeamPlayoffService playoff;

    @Override
    @Transactional(readOnly = true)
    public Options options(Long matchId) {
        var state = ConductCommandErrors.translate(() -> commands.options(matchId));
        var courts = state.courts().stream().map(court -> new Court(court.number(),
                court.occupants().stream().map(playoff::toMatchDto).toList())).toList();
        return new Options(state.version(), playoff.toMatchDto(state.match()), state.canQueue(), courts);
    }

    @Override
    public MatchState change(Long matchId, Change change) {
        return ConductCommandErrors.translate(() -> commands.change(matchId, change));
    }
}
