package com.padle.core.padelcoreservice.service;

import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Court;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.RawStats;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Result;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Round;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Run;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Stats;
import com.padle.core.application.conduct.points.AdditionalPoints;
import com.padle.core.application.conduct.points.AdditionalPoints.Scope;
import com.padle.core.application.conduct.points.ScoreSheet;
import com.padle.core.web.conduct.kingofcourt.KingOfCourtStateDTO;
import com.padle.core.web.conduct.kingofcourt.MatchHistoryDTO;
import com.padle.core.web.conduct.kingofcourt.PlayerStatsDTO;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.mapper.KingOfCourtMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

@Component
@RequiredArgsConstructor
class KingOfCourtStateReader {
    private final KingOfCourtConduct conduct;
    private final KingOfCourtMapper kingOfCourtMapper;
    private final AdditionalPoints additionalPoints;

    /**
     * Получение текущего состояния турнира
     */
    public KingOfCourtStateDTO getCurrentState(Long kingTournamentId) {
        Run king = conduct.run(kingTournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("King tournament not found"));

        // Получаем текущий раунд (последний созданный)
        List<Round> rounds = conduct.rounds(king);
        var currentRound = rounds.isEmpty() ? Optional.<Round>empty() : Optional.of(rounds.get(rounds.size() - 1));
        KingOfCourtStateDTO state = kingOfCourtMapper.toStateDTO(king);
        state.setRanking(getRanking(kingTournamentId));
        state.setHistory(results(rounds).map(kingOfCourtMapper::toMatchHistoryDTO)
                .sorted(Comparator.comparing(MatchHistoryDTO::getRound).reversed())
                .toList());
        currentRound.ifPresent(round -> state.setCurrentRoundId(round.getId()));
        state.setCourts(currentRound.map(Round::getCourts).map(kingOfCourtMapper::mapCourts).orElseGet(List::of));
        state.setAllResultsIn(currentRound.map(Round::getId).map(conduct::allResultsEntered).orElse(false));

        return state;
    }

    private Stream<Result> results(List<Round> rounds) {
        return rounds.stream().flatMap(round -> round.getCourts().stream())
                .map(Court::getResult).filter(Objects::nonNull);
    }

    /**
     * Лёгкое получение рейтинга — без полного состояния турнира (раунды, история матчей, корты).
     */
    public List<PlayerStatsDTO> getRanking(Long kingTournamentId) {
        List<PlayerStatsDTO> ranking = mapPlayerStats(kingTournamentId, conduct.ranking(kingTournamentId))
                .stream().sorted(Comparator.comparingLong(PlayerStatsDTO::getTotalPoints).reversed()).toList();
        for (int i = 0; i < ranking.size(); i++) {
            ranking.get(i).setRank(i + 1);
        }
        return ranking;
    }

    private List<PlayerStatsDTO> mapPlayerStats(Long kingId, List<Stats> stats) {
        if (stats.isEmpty()) {
            return List.of();
        }
        ScoreSheet sheet = additionalPoints.sheet(Scope.forKing(kingId));
        return stats.stream().map(player -> {
            PlayerStatsDTO dto = kingOfCourtMapper.toPlayerStatsDTO(player);
            long playerId = dto.getPlayerId();
            dto.setMatchPoints(sheet.base(playerId, player.getTotalPoints()) - player.getBonusPoints());
            dto.setAdditionalPoints(sheet.points(playerId));
            dto.setTotalPoints(sheet.total(playerId, player.getTotalPoints()));
            return dto;
        }).toList();
    }

    /**
     * Получение истории игр игрока
     */
    public List<MatchHistoryDTO> getPlayerMatchHistory(Long kingTournamentId, Long playerId) {
        Run king = conduct.run(kingTournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("King tournament not found"));

        return results(conduct.rounds(king))
                .filter(result -> Stream.concat(result.getWinners().stream(), result.getLosers().stream())
                        .anyMatch(player -> player.id().equals(playerId)))
                .map(kingOfCourtMapper::toMatchHistoryDTO)
                .sorted(Comparator.comparing(MatchHistoryDTO::getRound).reversed())
                .toList();
    }

    /**
     * Получение статистики игроков в виде DTO
     */
    public List<PlayerStatsDTO> getPlayerStats(Long kingTournamentId) {
        return mapPlayerStats(kingTournamentId, conduct.ranking(kingTournamentId));
    }

    /**
     * Получение сырой статистики для отладки
     */
    public List<RawStats> getRawPlayerStats(Long kingTournamentId) {
        return conduct.rawStats(kingTournamentId);
    }
}
