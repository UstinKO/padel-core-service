package com.padle.core.web.player;

import java.util.List;

import com.padle.core.padelcoreservice.dto.americano.AmericanoTeamDto;

public interface PublicTeamPlayoffState {
    List<AmericanoTeamDto> getTeamDtos(Long tournamentId);

    boolean isPlayoffStarted(Long tournamentId);

    boolean isQualificationStarted(Long tournamentId);
}
