package com.padle.core.web.conduct.playoff;

import java.util.List;
import com.padle.core.application.conduct.playoff.PlayoffConduct;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads.Match;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.MatchState;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.TeamState;
import com.padle.core.padelcoreservice.dto.americano.AmericanoMatchDto;
import com.padle.core.padelcoreservice.dto.americano.AmericanoMatchSuggestionDto;
import com.padle.core.padelcoreservice.dto.americano.AmericanoTeamDto;
import com.padle.core.padelcoreservice.dto.americano.TeamAmericanoRankingDto;
import com.padle.core.padelcoreservice.dto.americano.TeamPlayoffAddTeamRequest;
import com.padle.core.padelcoreservice.dto.americano.TeamPlayoffTeamRequest;

public interface PlayoffConsole extends PlayoffConduct {
    record QualificationTeamGroups(
            List<AmericanoTeamDto> notPlayedFirstMatch,
            List<AmericanoTeamDto> awaitingSecondMatch,
            List<AmericanoTeamDto> qualificationDone) {
    }

    PlayoffRoundViews.HistoricalParticipant historicalParticipant(Long matchId, int side);

    MatchState linkHistoricalParticipant(Long matchId, int side, String expectedName, Long playerId, String firstName, String lastName);

    TeamState addTeam(Long tournamentId, TeamPlayoffAddTeamRequest req);

    TeamState updateTeam(Long teamId, TeamPlayoffTeamRequest req);

    List<AmericanoTeamDto> getTeamDtos(Long tournamentId);

    List<AmericanoMatchDto> getQueue(Long tournamentId);

    TeamAmericanoRankingDto getQualRanking(Long tournamentId);

    List<AmericanoTeamDto> getAvailableTeamsForQualification(Long tournamentId);

    QualificationTeamGroups getQualificationTeamGroups(Long tournamentId);

    List<AmericanoMatchSuggestionDto> suggestSecondRoundPairings(Long tournamentId);

    AmericanoMatchDto toMatchDto(MatchState match);

    AmericanoMatchDto toMatchDto(Match match);
}
