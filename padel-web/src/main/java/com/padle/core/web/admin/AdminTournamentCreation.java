package com.padle.core.web.admin;

import com.padle.core.padelcoreservice.dto.TournamentDto;
import com.padle.core.padelcoreservice.model.Owner;

public interface AdminTournamentCreation {
    TournamentDto create(TournamentDto input, Owner actor);
}
