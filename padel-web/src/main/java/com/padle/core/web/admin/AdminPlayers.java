package com.padle.core.web.admin;

import com.padle.core.application.conduct.playoff.TeamPlayoffState.Participant;
import com.padle.core.application.identity.PlayingSide;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.padelcoreservice.dto.PlayerResponseDto;
import java.util.List;

public interface AdminPlayers {
    void actualizarLadoJugador(Long id, PlayingSide side);

    void actualizarNivelJugador(Long id, Nivel nivel);

    boolean actualizarNombreJugador(Long id, String nombre, String apellido);

    long contarJugadoresActivos();

    Participant createHistoricalGuest(String firstName, String lastName);

    void eliminarJugador(Long id);

    String generarCredencialesInvitado(Long id);

    List<PlayerResponseDto> getAllPlayers();

    List<PlayerResponseDto> getRecentPlayers(int limit);

    boolean hasTournamentRegistrations(Long id);

    List<PlayerResponseDto> searchActivePlayers(String query);
}
