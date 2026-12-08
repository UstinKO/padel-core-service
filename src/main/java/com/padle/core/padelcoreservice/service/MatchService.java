package com.padle.core.padelcoreservice.service;

import com.padle.core.application.conduct.bracket.ClassicMatchData;
import com.padle.core.application.conduct.bracket.ClassicMatches;
import com.padle.core.application.conduct.bracket.ClassicMatches.Result;
import com.padle.core.application.conduct.bracket.ClassicMatches.Score;
import com.padle.core.application.conduct.bracket.MatchStatus;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.ranking.RankingService;
import com.padle.core.padelcoreservice.dto.MatchDto;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.mapper.MatchMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class MatchService {

    private final ClassicMatches matches;
    private final MatchMapper matchMapper;
    private final PlayerProfiles playerProfiles;
    private final TournamentService tournamentService;
    private final RankingService rankingService;

    @Transactional
    public MatchDto updateMatchResult(Long matchId, MatchDto resultDto) {
        ClassicMatchData match = matches.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("Partido no encontrado con ID: " + matchId));

        Result result = calculateResult(match, matchMapper.toScore(resultDto), LocalDateTime.now());
        ClassicMatchData updatedMatch = matches.saveResult(matchId, result);
        updateRankings(updatedMatch);
        log.info("Обновлён результат матча {}", matchId);

        return mapToDtoWithDetails(updatedMatch);
    }

    private static Result calculateResult(ClassicMatchData match, Score score, LocalDateTime finishedAt) {
        int setsDifference = setOutcome(score.set1Equipo1(), score.set1Equipo2())
                + setOutcome(score.set2Equipo1(), score.set2Equipo2())
                + setOutcome(score.set3Equipo1(), score.set3Equipo2())
                + setOutcome(score.superSetEquipo1(), score.superSetEquipo2());
        Long winner = match.ganadorId();
        Long loser = match.perdedorId();
        if (setsDifference > 0) {
            winner = match.player1Id();
            loser = match.player2Id();
        } else if (setsDifference < 0) {
            winner = match.player2Id();
            loser = match.player1Id();
        }
        int firstTotal = total(score.set1Equipo1(), score.set2Equipo1(), score.set3Equipo1(), score.superSetEquipo1());
        int secondTotal = total(score.set1Equipo2(), score.set2Equipo2(), score.set3Equipo2(), score.superSetEquipo2());
        return new Result(score, winner, loser, firstTotal, secondTotal, finishedAt);
    }

    private static int setOutcome(Integer first, Integer second) {
        if (first == null || second == null) {
            return 0;
        }
        // Равный счёт полного сета учитывается в пользу второй стороны.
        return first > second ? 1 : -1;
    }

    private static int total(Integer... points) {
        return Stream.of(points).filter(Objects::nonNull).mapToInt(Integer::intValue).sum();
    }

    private void updateRankings(ClassicMatchData match) {
        if (match.ganadorId() == null) {
            return;
        }
        var score = matchMapper.toRankingScore(match);
        rankingService.registrarVictoria(match.ganadorId(), score);
        Optional.ofNullable(match.perdedorId()).ifPresent(loser -> rankingService.registrarDerrota(loser, score));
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
