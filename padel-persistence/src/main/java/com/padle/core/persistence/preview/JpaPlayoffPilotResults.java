package com.padle.core.persistence.preview;

import com.padle.core.application.conduct.americano.TournamentPhase;
import com.padle.core.application.preview.PlayoffPilotResults;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.persistence.conduct.americano.AmericanoMatch;
import com.padle.core.persistence.conduct.americano.AmericanoMatchRepository;
import com.padle.core.persistence.tournament.TournamentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

@Repository
@Profile("preview")
@RequiredArgsConstructor
public class JpaPlayoffPilotResults implements PlayoffPilotResults {
    private final AmericanoMatchRepository matches;
    private final TournamentRepository tournaments;

    @Override
    public List<Long> completedQualificationTeamIds(long eventId) {
        return matches.findByTournamentIdAndPhase(eventId, TournamentPhase.QUALIFICATION).stream()
                .filter(AmericanoMatch::isCompleted)
                .flatMap(match -> Stream.of(match.getTeam1Id(), match.getTeam2Id()).distinct())
                .filter(Objects::nonNull)
                .toList();
    }

    @Override
    public List<Long> activePlayoffMatchIds(long eventId) {
        return matches.findByTournamentIdOrderByRoundIdAscMatchNumberAsc(eventId).stream()
                .filter(AmericanoMatch::isInProgress)
                .filter(match -> match.getPlayoffStage() != null)
                .map(AmericanoMatch::getId)
                .toList();
    }

    @Override
    public TournamentStatus tournamentStatus(long eventId) {
        return tournaments.findById(eventId).orElseThrow().getEstado();
    }
}
