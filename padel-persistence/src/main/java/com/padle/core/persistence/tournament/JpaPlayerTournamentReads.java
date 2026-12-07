package com.padle.core.persistence.tournament;

import com.padle.core.application.tournament.PlayerTournamentReads;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Repository
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class JpaPlayerTournamentReads implements PlayerTournamentReads {

    private final TournamentRepository tournaments;
    private final TournamentRegistrationRepository registrations;
    private final PlayerTournamentSnapshotMapper mapper;

    @Override
    public List<TournamentSnapshot> activeTournaments() {
        return tournaments.findByIsActiveTrue().stream().map(mapper::tournament).toList();
    }

    @Override
    public List<Registration> activeRegistrations(long playerId) {
        return registrations.findActiveRegistrationsByPlayerId(playerId).stream().map(mapper::registration).toList();
    }
}
