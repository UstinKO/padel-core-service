package com.padle.core.persistence.conduct.kingofcourt;

import com.padle.core.application.conduct.KingOfCourtInstances;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class JpaKingOfCourtInstances implements KingOfCourtInstances {
    private final TournamentKingOfCourtRepository tournaments;
    private final KingOfCourtInstanceMapper mapper;

    @Override
    public Optional<Status> preferredStatus(long tournamentId) {
        return tournaments.findFirstByTournamentIdOrderByIsActiveDescIdDesc(tournamentId)
                .map(mapper::toStatus);
    }

    @Override
    public Optional<Long> tournamentId(long kingId) {
        return tournaments.findById(kingId).map(king -> king.getTournament().getId());
    }

    @Override
    public Optional<Long> activeRunId(long tournamentId) {
        return tournaments.findActiveIdsForTournament(tournamentId).stream().findFirst();
    }

    @Override
    public Optional<Run> preferredRun(long tournamentId) {
        return tournaments.findFirstCardRunByTournamentIdOrderByIsActiveDescIdDesc(tournamentId)
                .map(run -> new Run(run.getId(), run.getIsActive()));
    }
}
