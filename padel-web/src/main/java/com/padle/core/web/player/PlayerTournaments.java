package com.padle.core.web.player;

import com.padle.core.application.tournament.GenderFormat;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.padelcoreservice.dto.TournamentDto;
import com.padle.core.padelcoreservice.dto.TournamentRegistrationDto;
import com.padle.core.padelcoreservice.model.Owner;
import java.util.List;
import java.util.Optional;

public interface PlayerTournaments {
    void cancelPairRegistration(Long tournamentId, Long playerId, String reason);

    void cancelPairRegistration(Long tournamentId, Long playerId, String reason, Long expectedVersion);

    void cancelRegistration(Long tournamentId, Long playerId, String reason);

    void cancelRegistration(Long tournamentId, Long playerId, String reason, Long expectedVersion);

    TournamentDto createTournament(TournamentDto tournamentDto, Long createdBy);

    boolean deleteTournament(Long id);

    Optional<TournamentDto> getActiveTournamentById(Long id);

    List<TournamentDto> getActiveTournamentsForHome();

    List<TournamentDto> getAllPublicTournaments();

    List<TournamentDto> getPublicTournamentsByClub(Long clubId);

    Optional<TournamentRegistrationDto> getRegistration(Long tournamentId, Long playerId);

    List<TournamentRegistrationDto> getRegistrationsByTournament(Long tournamentId);

    Optional<TournamentDto> getTournamentDtoById(Long id);

    List<TournamentDto> getTournamentsByStatus(TournamentStatus status);

    List<TournamentDto> getTournamentsForOwner(Long ownerId, boolean isSuperAdmin);

    List<TournamentDto> getUpcomingTournaments();

    List<TournamentDto> searchTournaments(Long clubId, GenderFormat genero, String nivel, TournamentType tipo, TournamentStatus estado);

    Optional<TournamentDto> updateTournament(Long id, TournamentDto dto, Owner owner);

    Optional<TournamentDto> updateTournamentStatus(Long id, TournamentStatus newStatus, Long updatedBy);

    Optional<TournamentDto> updateTournamentStatus(Long id, TournamentStatus newStatus, Long updatedBy, Owner owner);
}
