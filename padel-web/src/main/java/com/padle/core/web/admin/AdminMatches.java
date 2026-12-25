package com.padle.core.web.admin;

import com.padle.core.application.conduct.bracket.MatchStatus;
import com.padle.core.padelcoreservice.dto.MatchDto;
import java.util.List;

public interface AdminMatches {
    List<MatchDto> getMatchesByStatus(MatchStatus status);

    List<MatchDto> getUpcomingMatches(int limit);

    MatchDto updateMatchResult(Long tournamentId, Long matchId, MatchDto resultDto);
}
