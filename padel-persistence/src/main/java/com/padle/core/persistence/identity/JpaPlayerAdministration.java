package com.padle.core.persistence.identity;

import com.padle.core.application.identity.PlayerAdministration;
import com.padle.core.application.identity.PlayingSide;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.persistence.tournament.TournamentRegistrationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
@RequiredArgsConstructor
class JpaPlayerAdministration implements PlayerAdministration {
    private final PlayerRepository players;
    private final TournamentRegistrationRepository registrations;

    public boolean hasRegistration(long id) {
        return registrations.existsByPlayerId(id);
    }

    public void delete(long id) {
        try {
            players.delete(players.getReferenceById(id));
        } catch (org.springframework.dao.DataIntegrityViolationException failure) {
            throw new PlayerAdministration.DeleteConflict(failure);
        }
    }

    public boolean rename(long id, String firstName, String lastName) {
        return players.actualizarNombre(id, firstName, lastName) == 1;
    }

    public void setSide(long id, PlayingSide side) {
        players.lockPlayers(List.of(id)).stream().findFirst().orElseThrow().setPlayingSide(side);
    }

    public boolean setLevel(long id, Nivel level) {
        var player = players.findById(id);
        player.ifPresent(row -> row.setNivelJugador(level));
        return player.isPresent();
    }

    public boolean lockHistoricalNameAndCheckExists(String name) {
        var normalized = players.normalizeHistoricalGuestName(name);
        players.acquireContactLock("historical-guest:" + normalized);
        return players.existsByHistoricalGuestName(normalized);
    }
}
