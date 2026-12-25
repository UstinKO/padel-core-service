package com.padle.core.web.admin;

import com.padle.core.padelcoreservice.dto.TournamentSocialDraft;
import com.padle.core.padelcoreservice.model.Owner;

public interface SocialDrafts {
    TournamentSocialDraft prepare(Owner owner, Long tournamentId);
}
