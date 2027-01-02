package com.padle.core.web.conduct.playoff;

import com.padle.core.application.conduct.playoff.TeamPlayoffReads.Match;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads.Round;
import com.padle.core.padelcoreservice.dto.americano.AmericanoMatchDto;
import com.padle.core.padelcoreservice.dto.americano.AmericanoRoundDto;
import java.util.List;

public interface PlayoffRoundViews {
    record HistoricalParticipant(String tournamentName, AmericanoMatchDto match, int side, String name) {}

    List<AmericanoRoundDto> rounds(List<Round> source);

    void qualificationOrdinals(Long eventId, List<AmericanoRoundDto> rounds);

    List<AmericanoRoundDto> qualificationWaves(List<AmericanoRoundDto> rounds);

    AmericanoMatchDto toMatchDto(Match m);
}
