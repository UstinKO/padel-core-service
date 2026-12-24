package com.padle.core.padelcoreservice.service;

import com.padle.core.web.admin.AdminBracketRead;

import com.padle.core.application.conduct.bracket.ClassicMatchData;
import com.padle.core.application.conduct.bracket.ClassicMatches;
import com.padle.core.application.conduct.bracket.MatchStatus;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.padelcoreservice.dto.BracketMatchDto;
import com.padle.core.padelcoreservice.mapper.MatchMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BracketService implements AdminBracketRead {

    private final ClassicMatches matches;
    private final MatchMapper matchMapper;
    private final PlayerProfiles playerProfiles;

    public List<List<BracketMatchDto>> getTournamentBracket(Long tournamentId) {
        matches.findTournamentType(tournamentId)
                .orElseThrow(() -> new NoSuchElementException("Torneo no encontrado"));
        Map<Integer, List<ClassicMatchData>> byRound = matches.findByTournamentId(tournamentId).stream()
                .collect(Collectors.groupingBy(ClassicMatchData::ronda));
        int maxRound = byRound.keySet().stream().mapToInt(Integer::intValue).max().orElse(0);

        return IntStream.rangeClosed(1, maxRound).mapToObj(round -> byRound.getOrDefault(round, List.of()).stream()
                        .sorted(Comparator.comparing(ClassicMatchData::partidoNumero))
                        .map(this::mapToBracketDto)
                        .toList())
                .toList();
    }

    public Optional<BracketMatchDto> getNextMatchForPlayer(Long playerId) {
        return matches.findByPlayerId(playerId).stream()
                .filter(match -> match.estado() == MatchStatus.PROGRAMADO)
                .filter(match -> Objects.nonNull(match.fechaProgramada())
                        && match.fechaProgramada().isAfter(LocalDateTime.now()))
                .min(Comparator.comparing(ClassicMatchData::fechaProgramada))
                .map(this::mapToBracketDto);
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

        matches.findNextMatch(match).ifPresent(next -> {
            dto.setSiguientePartidoId(next.id());
            dto.setSiguientePartidoRonda(next.ronda());
            dto.setSiguientePartidoNumero(next.partidoNumero());
        });

        return dto;
    }
}
