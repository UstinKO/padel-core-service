package com.padle.core.application.publication;

import com.padle.core.application.tournament.AmericanoFinalOrder;
import java.util.Optional;

public interface TournamentSocialDraftSource {

    record PlayoffFinal(Integer team1Games, Integer team2Games, String team1Player1, String team1Player2,
                       String team2Player1, String team2Player2) {}

    Optional<PlayoffFinal> findCompletedFinal(long tournamentId);
    Optional<Long> findFinishedKingRun(long tournamentId);
    Optional<AmericanoFinalOrder> findAmericanoOrder(long tournamentId);
}
