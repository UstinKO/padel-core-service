package com.padle.core.padelcoreservice.dto.live;

import com.padle.core.application.tournament.GenderFormat;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.padelcoreservice.dto.americano.PlayoffOpponentSources;

import com.padle.core.web.live.PublicLiveDtos.Playoff;

public record TelevisionSnapshot(Playoff live, Nivel category, GenderFormat gender,
                                 int courts, PlayoffOpponentSources bracket, int pollSeconds) {}
