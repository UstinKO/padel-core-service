package com.padle.core.padelcoreservice.service;

import com.padle.core.web.admin.AdminBracketRead;

import com.padle.core.application.conduct.bracket.ClassicMatchData;
import com.padle.core.application.conduct.bracket.ClassicBracketQueries;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.padelcoreservice.dto.BracketMatchDto;
import com.padle.core.padelcoreservice.mapper.MatchMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BracketService implements AdminBracketRead {

    private final ClassicBracketQueries bracket;
    private final MatchMapper matchMapper;
    private final PlayerProfiles playerProfiles;

    public List<List<BracketMatchDto>> getTournamentBracket(Long tournamentId) {
        return bracket.rounds(tournamentId).stream()
                .map(round -> round.stream().map(this::mapToBracketDto).toList())
                .toList();
    }

    public Optional<BracketMatchDto> getNextMatchForPlayer(Long playerId) {
        return bracket.nextForPlayer(playerId).map(this::mapToBracketDto);
    }

    private BracketMatchDto mapToBracketDto(ClassicMatchData match) {
        BracketMatchDto dto = matchMapper.toBracketDto(match);

        Optional.ofNullable(match.player1Id()).flatMap(playerProfiles::findById).ifPresent(player -> {
            dto.setPlayer1Nombre(player.nombre());
            dto.setPlayer1Apellido(player.apellido());
            dto.setPlayer1NombreCompleto(player.getNombreCompleto());
            dto.setPlayer1Email(player.email());
        });
        Optional.ofNullable(match.player2Id()).flatMap(playerProfiles::findById).ifPresent(player -> {
            dto.setPlayer2Nombre(player.nombre());
            dto.setPlayer2Apellido(player.apellido());
            dto.setPlayer2NombreCompleto(player.getNombreCompleto());
            dto.setPlayer2Email(player.email());
        });
        Optional.ofNullable(match.ganadorId()).flatMap(playerProfiles::findById)
                .ifPresent(player -> dto.setGanadorNombre(player.getNombreCompleto()));

        bracket.nextRoundMatch(match).ifPresent(next -> {
            dto.setSiguientePartidoId(next.id());
            dto.setSiguientePartidoRonda(next.ronda());
            dto.setSiguientePartidoNumero(next.partidoNumero());
        });

        return dto;
    }
}
