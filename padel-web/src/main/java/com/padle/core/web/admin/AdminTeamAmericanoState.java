package com.padle.core.web.admin;

import com.padle.core.padelcoreservice.dto.americano.TeamAmericanoRankingDto;

public interface AdminTeamAmericanoState {
    TeamAmericanoRankingDto getRanking(Long tournamentId);

    boolean isInitialized(Long tournamentId);
}
