package com.padle.core.padelcoreservice.service.americano;

import com.padle.core.application.conduct.playoff.PlayoffEvents;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads.Match;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads.Team;
import com.padle.core.padelcoreservice.dto.americano.TeamPlayoffFinishedDto;
import com.padle.core.padelcoreservice.service.WebSocketService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class PlayoffWebSocketEvents implements PlayoffEvents {
    private final WebSocketService socket;
    private final TeamPlayoffReadService views;

    @Override public void created(Long tournament, Match match) { socket.notifyTeamPlayoffMatchCreated(tournament, views.toMatchDto(match)); }
    @Override public void updated(Long tournament, Match match) { socket.notifyTeamPlayoffMatchUpdated(tournament, views.toMatchDto(match)); }
    @Override public void completed(Long tournament, Match match) { socket.notifyTeamPlayoffMatchCompleted(tournament, views.toMatchDto(match)); }
    @Override public void advanced(Long tournament, Match match) { socket.notifyTeamPlayoffTeamAdvanced(tournament, views.toMatchDto(match)); }
    @Override public void removed(Long tournament, Long matchId) { socket.notifyTeamPlayoffMatchRemoved(tournament, matchId); }
    @Override public void finished(Long tournament, Team champion, Team runnerUp) {
        socket.notifyTeamPlayoffTournamentFinished(tournament, TeamPlayoffFinishedDto.builder()
                .champion(views.toDto(champion)).runnerUp(views.toDto(runnerUp)).build());
    }
}
