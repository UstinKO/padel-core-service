package com.padle.core.web.player;

import java.util.List;
import com.padle.core.padelcoreservice.dto.americano.AmericanoPlayerDto;
import com.padle.core.padelcoreservice.dto.americano.AmericanoRoundDto;

public interface PublicAmericanoState {
    int getActivePlayersCount(Long tournamentId);

    List<AmericanoPlayerDto> getRanking(Long tournamentId, String sortBy, String sortDirection);

    List<AmericanoRoundDto> getRounds(Long tournamentId);

    boolean isInitialized(Long tournamentId);
}
