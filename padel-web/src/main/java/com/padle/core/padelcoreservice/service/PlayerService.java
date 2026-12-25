package com.padle.core.padelcoreservice.service;

import com.padle.core.application.conduct.playoff.TeamPlayoffParticipants;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.Participant;
import com.padle.core.application.identity.PlayerProfileManagement;
import com.padle.core.application.identity.PlayerProfileChanges;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.identity.PlayingSide;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.padelcoreservice.dto.PlayerResponseDto;
import com.padle.core.padelcoreservice.exception.AccountException;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.mapper.PlayerMapper;
import com.padle.core.web.admin.AdminPlayers;
import com.padle.core.web.player.PublicPlayerProfiles;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class PlayerService implements TeamPlayoffParticipants, AdminPlayers, PlayerProfileChanges, PublicPlayerProfiles {

    private final PlayerProfileManagement management;
    private final PlayerProfiles profiles;
    private final PlayerDirectoryService directory;
    private final PlayerMapper playerMapper;

    public PlayerResponseDto confirmarEmail(String codigoConfirmacion) {
        return playerMapper.toResponse(management.confirmarEmail(codigoConfirmacion));
    }

    public PlayerResponseDto obtenerJugadorPorEmail(String email) {
        return directory.obtenerJugadorPorEmail(email);
    }

    public List<PlayerResponseDto> getAllPlayers() {
        return directory.getAllPlayers();
    }

    public List<PlayerResponseDto> searchActivePlayers(String query) {
        return directory.searchActivePlayers(query);
    }

    public boolean hasTournamentRegistrations(Long id) {
        return management.hasTournamentRegistrations(id);
    }

    public void eliminarJugador(Long id) {
        management.eliminarJugador(id);
    }

    public boolean actualizarNombreJugador(Long id, String nombre, String apellido) {
        return management.actualizarNombreJugador(id, nombre, apellido);
    }

    public void actualizarLadoJugador(Long id, PlayingSide side) {
        management.actualizarLadoJugador(id, side);
    }

    public void actualizarNivelJugador(Long id, Nivel nivel) {
        management.actualizarNivelJugador(id, nivel);
    }

    public void cambiarPassword(Long id, String nuevaPassword) {
        management.cambiarPassword(id, nuevaPassword);
    }

    public String generarCredencialesInvitado(Long id) {
        return management.generarCredencialesInvitado(id);
    }

    public long contarJugadoresActivos() {
        return management.contarJugadoresActivos();
    }

    public List<PlayerResponseDto> getRecentPlayers(int limit) {
        return management.getRecentPlayers(limit).stream().map(playerMapper::toResponse).toList();
    }

    public boolean checkPassword(Long id, String rawPassword) {
        return management.checkPassword(id, rawPassword);
    }

    public void actualizarJugador(long id, PlayerProfiles.ProfileUpdate update) {
        management.actualizarJugador(id, update);
    }

    public PlayerProfiles.Profile crearPerfilInvitado(String nombre, String apellido, String telefono,
                                                      String telegram, PlayingSide playingSide) {
        return management.crearPerfilInvitado(nombre, apellido, telefono, telegram, playingSide);
    }

    public boolean existsByEmail(String email) {
        return management.existsByEmail(email);
    }

    public boolean existsByTelegramUsername(String telegramUsername) {
        return management.existsByTelegramUsername(telegramUsername);
    }

    @Transactional(readOnly = true)
    public long authenticatedPlayerIdForTournament(Authentication authentication) {
        return profiles.findById(AccountService.authenticatedPlayerId(authentication))
                .filter(PlayerProfiles.Profile::activo)
                .map(PlayerProfiles.Profile::id)
                .orElseThrow(() -> new AccountException(HttpStatus.UNAUTHORIZED, "SESSION_REQUIRED"));
    }

    @Override
    public Participant resolveGuest(String firstName, String lastName, String phone) {
        return management.resolveGuest(firstName, lastName, phone);
    }

    @Override
    public Participant createHistoricalGuest(String firstName, String lastName) {
        try {
            return management.createHistoricalGuest(firstName, lastName);
        } catch (PlayerProfileManagement.InvalidGuest failure) {
            throw new InvalidStateException(failure.getMessage());
        }
    }
}
