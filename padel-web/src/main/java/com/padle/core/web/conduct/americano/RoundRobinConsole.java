package com.padle.core.web.conduct.americano;

import java.util.List;
import com.padle.core.application.conduct.americano.RoundRobinConduct;
import com.padle.core.padelcoreservice.dto.americano.AmericanoRoundDto;
import com.padle.core.padelcoreservice.dto.americano.AmericanoTeamDto;
import com.padle.core.padelcoreservice.dto.americano.TeamAmericanoConfigDto;
import com.padle.core.padelcoreservice.dto.americano.TeamAmericanoRankingDto;

public interface RoundRobinConsole extends RoundRobinConduct {
    TeamAmericanoRankingDto initialize(Long tournamentId, TeamAmericanoConfigDto config);

    List<AmericanoRoundDto> previewRounds(Long tournamentId, TeamAmericanoConfigDto config);

    TeamAmericanoRankingDto getRanking(Long tournamentId);

    List<AmericanoTeamDto> getTeams(Long tournamentId);

    boolean isInitialized(Long tournamentId);

    TeamAmericanoRankingDto finishTournament(Long tournamentId);
}
