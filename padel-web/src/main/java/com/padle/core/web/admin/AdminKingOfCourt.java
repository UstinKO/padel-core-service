package com.padle.core.web.admin;

import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Run;
import com.padle.core.web.conduct.kingofcourt.KingOfCourtStateDTO;
import com.padle.core.padelcoreservice.model.Owner;

public interface AdminKingOfCourt {
    Run initializeTournament(Owner owner, Long tournamentId, Integer maxCourts, Integer calibrationRounds);

    KingOfCourtStateDTO getCurrentState(Long kingId);

    void nextRound(Long kingId);

    void finishTournament(Long kingId);

    Long resetTournament(Long kingId);

    void updateYoutubeLink(Long kingId, String youtubeLink);
}
