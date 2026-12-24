package com.padle.core.web.admin;

import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.padelcoreservice.dto.TournamentDto;
import com.padle.core.padelcoreservice.dto.TournamentRegistrationDto;
import com.padle.core.padelcoreservice.model.Owner;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface AdminTournaments {
    long countActiveForOwner(Long ownerId);

    boolean deactivateTournament(Long id);

    boolean deleteTournament(Long id);

    List<TournamentRegistrationDto> getActiveRegistrationsByPlayer(Long playerId);

    List<TournamentDto> getAllTournaments();

    List<TournamentDto> getRecentTournaments(int limit);

    List<TournamentRegistrationDto> getRegistrationsByTournament(Long tournamentId);

    long getTotalActiveTournaments();

    long getTotalWaitlistCount();

    Optional<TournamentDto> getTournamentDtoById(Long id);

    List<TournamentDto> getTournamentsForOwner(Long ownerId, boolean isSuperAdmin);

    List<TournamentDto> getTournamentsWithActiveBrackets();

    Set<Long> participantIdsForOwner(Long ownerId);

    List<TournamentDto> recentForOwner(Long ownerId);

    void setTestTournament(Long id, boolean testTournament, Owner owner);

    Optional<TournamentDto> updateTournament(Long id, TournamentDto dto, Owner owner);

    Optional<TournamentDto> updateTournamentStatus(Long id, TournamentStatus newStatus, Long updatedBy, Owner owner);

    long waitlistCountForOwner(Long ownerId);

    Optional<TournamentDto> updateTournamentStatus(Long id, TournamentStatus newStatus, Long updatedBy);

    Optional<TournamentDto> getActiveTournamentById(Long id);
}
