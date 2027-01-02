package com.padle.core.web.player;

import com.padle.core.padelcoreservice.dto.PlayerPage;
import com.padle.core.padelcoreservice.dto.PlayerResponseDto;
import java.util.List;

public interface PublicPlayerDirectory {
    PlayerResponseDto obtenerJugadorPorId(Long id);

    PlayerPage obtenerTodosJugadores(String page, String size, List<String> sort);

    List<PlayerResponseDto> searchPartnerCandidates(String query, Long tournamentId, Long excludeId);
}
