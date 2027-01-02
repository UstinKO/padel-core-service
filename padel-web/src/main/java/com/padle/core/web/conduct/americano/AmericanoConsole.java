package com.padle.core.web.conduct.americano;

import com.padle.core.padelcoreservice.model.Owner;
import java.util.List;
import com.padle.core.padelcoreservice.dto.TournamentRegistrationDto;
import com.padle.core.padelcoreservice.dto.americano.AmericanoConfigDto;
import com.padle.core.padelcoreservice.dto.americano.AmericanoDropoutDto;
import com.padle.core.padelcoreservice.dto.americano.AmericanoMatchDto;
import com.padle.core.padelcoreservice.dto.americano.AmericanoMatchResultDto;
import com.padle.core.padelcoreservice.dto.americano.AmericanoPlayerDto;
import com.padle.core.padelcoreservice.dto.americano.AmericanoRankingDto;
import com.padle.core.padelcoreservice.dto.americano.AmericanoRoundDto;
import com.padle.core.padelcoreservice.dto.americano.RankingCriteria;

public interface AmericanoConsole {
    TournamentRegistrationDto registerForAmericano(Long tournamentId, Long playerId, Owner currentOwner);

    void cancelRegistration(Long tournamentId, Long playerId, String reason, Owner currentOwner);

    void initializeAmericanoTournament(Long tournamentId, AmericanoConfigDto config, Owner currentOwner);

    List<AmericanoRoundDto> previewRounds(Long tournamentId, AmericanoConfigDto config, Owner currentOwner);

    AmericanoRoundDto startRound(Long roundId, Owner currentOwner);

    AmericanoRoundDto completeRound(Long roundId, Owner currentOwner);

    AmericanoMatchDto submitMatchResult(AmericanoMatchResultDto resultDto, Owner currentOwner);

    void dropOutPlayer(Long tournamentId, AmericanoDropoutDto dropoutDto, Owner currentOwner);

    List<AmericanoPlayerDto> getRanking(Long tournamentId, String sortBy, String sortDirection);

    AmericanoRankingDto getRankingWithDetails(Long tournamentId, RankingCriteria criteria);

    List<AmericanoRoundDto> getRounds(Long tournamentId);

    AmericanoRoundDto getRound(Long roundId);

    List<AmericanoMatchDto> getMatches(Long tournamentId);

    List<AmericanoMatchDto> getMatchesByRound(Long roundId);

    AmericanoMatchDto getMatch(Long matchId);

    List<AmericanoMatchDto> getPlayerMatches(Long tournamentId, Long playerId);

    AmericanoPlayerDto getPlayerStats(Long tournamentId, Long playerId);

    boolean isInitialized(Long tournamentId);

    int getActivePlayersCount(Long tournamentId);

    AmericanoRankingDto finishTournament(Long tournamentId, RankingCriteria criteria, Owner currentOwner);

    void updateRoundPointsLimit(Long roundId, int newLimit, Owner currentOwner);
}
