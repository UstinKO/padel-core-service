package com.padle.core.web.player;

import com.padle.core.padelcoreservice.dto.PlayerResponseDto;

public interface PublicPlayerProfiles {
    PlayerResponseDto confirmarEmail(String codigoConfirmacion);

    long contarJugadoresActivos();

    PlayerResponseDto obtenerJugadorPorEmail(String email);
}
