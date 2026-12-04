package com.padle.core.padelcoreservice.service.americano;

import com.padle.core.padelcoreservice.dto.americano.TeamPlayoffAddTeamRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** Вызывает обычные операции проведения вместе с их транзакциями и записью истории. */
@Component
@Profile("preview")
@RequiredArgsConstructor
public class PlayoffFixtureActions {
    private final TeamPlayoffService playoff;

    public long addTeam(long eventId, TeamPlayoffAddTeamRequest request) {
        return playoff.addTeam(eventId, request).getId();
    }

    public void initQualification(long eventId, int courts) {
        playoff.initQualification(eventId, courts);
    }

    public long createQualificationMatch(long eventId, long firstTeamId, long secondTeamId, int court) {
        return playoff.createQualificationMatch(eventId, firstTeamId, secondTeamId, court).getId();
    }

    public void submitQualResult(long matchId, int firstTeamGames, int secondTeamGames) {
        playoff.submitQualResult(matchId, firstTeamGames, secondTeamGames);
    }

    public void initPlayoff(long eventId) {
        playoff.initPlayoff(eventId);
    }

    public void submitPlayoffResult(long matchId, int firstTeamGames, int secondTeamGames) {
        playoff.submitPlayoffResult(matchId, firstTeamGames, secondTeamGames);
    }
}
