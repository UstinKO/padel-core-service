package com.padle.core.persistence.identity;

import com.padle.core.application.identity.PlayerSidePreferences;
import com.padle.core.persistence.tournament.TournamentRegistration;
import com.padle.core.persistence.tournament.TournamentRegistrationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class JpaPlayerSidePreferences implements PlayerSidePreferences {
    private final PlayerRepository players;
    private final TournamentRegistrationRepository registrations;
    private final PlayerProfileMapper mapper;

    @Override
    public List<Participant> roster(long tournamentId) {
        return registrations.findByTournamentId(tournamentId).stream()
                .filter(row -> Boolean.TRUE.equals(row.getIsActive()))
                .map(TournamentRegistration::getPlayer).distinct().map(mapper::toParticipant).toList();
    }

    @Override
    public Optional<State> lockActive(long playerId) {
        return players.lockPlayers(List.of(playerId)).stream().filter(PlayerPadel::isActivo)
                .findFirst().map(mapper::toSideState);
    }

    @Override
    public void save(long playerId, State state) {
        mapper.updateSideState(state, players.getReferenceById(playerId));
    }
}
