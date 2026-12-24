package com.padle.core.padelcoreservice.service;

import com.padle.core.web.admin.AdminMatches;
import com.padle.core.web.admin.AdminTournaments;

import com.padle.core.application.conduct.bracket.ClassicBracketCommands;
import com.padle.core.application.conduct.bracket.ClassicMatchData;
import com.padle.core.application.conduct.bracket.ClassicMatches;
import com.padle.core.application.conduct.bracket.MatchStatus;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.padelcoreservice.dto.MatchDto;
import com.padle.core.padelcoreservice.mapper.MatchMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class MatchService implements AdminMatches {

    private final ClassicMatches matches;
    private final MatchMapper matchMapper;
    private final PlayerProfiles playerProfiles;
    private final AdminTournaments tournamentService;
    private final ClassicBracketCommands bracketCommands;

    @Transactional
    public MatchDto updateMatchResult(Long tournamentId, Long matchId, MatchDto resultDto) {
        ClassicMatchData updatedMatch = bracketCommands.recordResult(tournamentId, matchId, matchMapper.toScore(resultDto));
        log.info("Обновлён результат матча {}", matchId);
        return mapToDtoWithDetails(updatedMatch);
    }

    private MatchDto mapToDtoWithDetails(ClassicMatchData match) {
        MatchDto dto = matchMapper.toDto(match);
        tournamentService.getTournamentDtoById(match.tournamentId())
                .ifPresent(tournament -> dto.setTournamentNombre(tournament.getNombre()));

        Optional.ofNullable(match.player1Id()).flatMap(playerProfiles::findById).ifPresent(player -> {
            dto.setPlayer1Nombre(player.nombre());
            dto.setPlayer1Apellido(player.apellido());
            dto.setPlayer1NombreCompleto(player.getNombreCompleto());
        });
        Optional.ofNullable(match.player2Id()).flatMap(playerProfiles::findById).ifPresent(player -> {
            dto.setPlayer2Nombre(player.nombre());
            dto.setPlayer2Apellido(player.apellido());
            dto.setPlayer2NombreCompleto(player.getNombreCompleto());
        });
        Optional.ofNullable(match.ganadorId()).flatMap(playerProfiles::findById)
                .ifPresent(player -> dto.setGanadorNombre(player.getNombreCompleto()));

        return dto;
    }

    public List<MatchDto> getMatchesByStatus(MatchStatus status) {
        log.debug("Поиск матчей со статусом {}", status);
        return matches.findByStatus(status).stream().map(this::mapToDtoWithDetails).toList();
    }

    public List<MatchDto> getUpcomingMatches(int limit) {
        log.debug("Поиск предстоящих матчей, лимит {}", limit);
        return matches.findUpcoming(limit).stream().map(this::mapToDtoWithDetails).toList();
    }
}
