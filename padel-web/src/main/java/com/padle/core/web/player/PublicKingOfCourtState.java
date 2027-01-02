package com.padle.core.web.player;

import com.padle.core.web.conduct.kingofcourt.KingOfCourtStateDTO;

public interface PublicKingOfCourtState {
    KingOfCourtStateDTO getCurrentState(Long kingId);
}
