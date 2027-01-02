package com.padle.core.web.admin;

import com.padle.core.padelcoreservice.dto.PlayerResponseDto;
import java.util.List;
import java.util.Set;

public interface AdminPlayerDirectory {
    List<PlayerResponseDto> getAllPlayers();

    Set<Long> getPlayerIdsWithRegistrations();

    List<PlayerResponseDto> getPlayersForOwner(long ownerId);

    PlayerResponseDto obtenerJugadorPorId(Long id);
}
