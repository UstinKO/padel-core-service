package com.padle.core.padelcoreservice.dto.live;

import com.padle.core.application.tournament.GenderFormat;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.padelcoreservice.dto.americano.PlayoffOpponentSources;

public record TelevisionSnapshot(PublicLiveDtos.Playoff live, Nivel category, GenderFormat gender,
                                 int courts, PlayoffOpponentSources bracket, int pollSeconds) {}
