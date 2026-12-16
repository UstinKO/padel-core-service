package com.padle.core.web.live;

import com.padle.core.application.tournament.GenderFormat;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.web.live.PublicLiveDtos.Playoff;

public record TelevisionSnapshot(Playoff live, Nivel category, GenderFormat gender,
                                 int courts, PlayoffOpponentSources bracket, int pollSeconds) {}
