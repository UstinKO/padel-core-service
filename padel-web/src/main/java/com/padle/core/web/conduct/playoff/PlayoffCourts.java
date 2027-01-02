package com.padle.core.web.conduct.playoff;

import com.padle.core.application.conduct.playoff.PlayoffCourtCommands.Change;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.MatchState;
import com.padle.core.padelcoreservice.dto.americano.AmericanoMatchDto;
import java.util.List;

public interface PlayoffCourts {
    record Court(int number, List<AmericanoMatchDto> occupants) {}

    record Options(long version, AmericanoMatchDto match, boolean canQueue, List<Court> courts) {}

    Options options(Long matchId);

    MatchState change(Long matchId, Change change);
}
