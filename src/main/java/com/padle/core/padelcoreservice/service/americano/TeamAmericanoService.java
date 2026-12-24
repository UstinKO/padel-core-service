package com.padle.core.padelcoreservice.service.americano;

import com.padle.core.web.conduct.americano.RoundRobinConsole;
import com.padle.core.web.admin.AdminTeamAmericanoState;
import com.padle.core.application.roundrobin.RoundRobinMatchCommands;
import com.padle.core.application.conduct.history.ConductSubject;
import com.padle.core.application.conduct.history.ConductAction;
import com.padle.core.application.roundrobin.RoundRobinFinishCancelled;
import com.padle.core.application.roundrobin.RoundRobinFinishCommand;
import com.padle.core.application.roundrobin.RoundRobinFinishIncomplete;
import com.padle.core.application.roundrobin.RoundRobinNotFound;
import com.padle.core.application.roundrobin.RoundRobinPositionCommand;
import com.padle.core.application.roundrobin.RoundRobinRankingQuery;
import com.padle.core.application.roundrobin.RoundRobinScheduling;
import com.padle.core.application.roundrobin.RoundRobinStorage;
import com.padle.core.application.roundrobin.RoundRobinStorage.Match;
import com.padle.core.application.roundrobin.RoundRobinStorage.Round;
import com.padle.core.application.roundrobin.RoundRobinStorage.Team;
import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.padelcoreservice.dto.americano.AmericanoRoundDto;
import com.padle.core.padelcoreservice.dto.americano.AmericanoMatchDto;
import com.padle.core.padelcoreservice.mapper.americano.RoundRobinRankingMapper;
import com.padle.core.padelcoreservice.dto.americano.AmericanoTeamDto;
import com.padle.core.padelcoreservice.dto.americano.TeamAmericanoConfigDto;
import com.padle.core.padelcoreservice.dto.americano.TeamAmericanoRankingDto;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.application.conduct.americano.AmericanoRoundStatus;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.conduct.americano.RoundRobinScoringMode;
import com.padle.core.application.conduct.history.ConductChange;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.service.TournamentAccessService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class TeamAmericanoService implements AdminTeamAmericanoState, RoundRobinConsole {

    private final TournamentAccessService tournamentAccessService;
    private final RoundRobinRankingQuery rankingQuery;
    private final RoundRobinPositionCommand positionCommand;
    private final RoundRobinFinishCommand finishCommand;
    private final RoundRobinRankingMapper rankingMapper;
    private final TournamentCardStore tournaments;
    private final RoundRobinScheduling scheduling;
    private final RoundRobinStorage storage;
    private final RoundRobinMatchCommands matchCommands;

    // ═══════════════════════════════════════════════════════════════════════
    // ИНИЦИАЛИЗАЦИЯ ТУРНИРА
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Инициализирует Team Americano турнир:
     * 1. Собирает пары из TournamentRegistration
     * 2. Создаёт Team для каждой пары
     * 3. Генерирует Round Robin расписание
     * 4. Сохраняет все раунды и матчи
     */
    @Transactional
    public TeamAmericanoRankingDto initialize(Long tournamentId, TeamAmericanoConfigDto config) {
        return rankingMapper.toDto(ConductCommandErrors.translate(() -> scheduling.initialize(tournamentId, parameters(config))));
    }

    private RoundRobinScheduling.Parameters parameters(TeamAmericanoConfigDto config) {
        return new RoundRobinScheduling.Parameters(config.getCourts(), config.getPointsPerMatch(), config.getScoringMode());
    }

    @Transactional(readOnly = true)
    public List<AmericanoRoundDto> previewRounds(Long tournamentId, TeamAmericanoConfigDto config) {
        var preview = ConductCommandErrors.translate(() -> scheduling.preview(tournamentId, parameters(config)));
        List<Team> teams = preview.teams();
        var roundSlots = preview.rounds();

        // Преобразуем в DTO без сохранения
        List<AmericanoRoundDto> result = new ArrayList<>();

        for (int r = 0; r < roundSlots.size(); r++) {
            var slot = roundSlots.get(r);

            AmericanoRoundDto roundDto =
                    new AmericanoRoundDto();
            roundDto.setRoundNumber(r + 1);
            roundDto.setTournamentId(tournamentId);
            roundDto.setStatus(AmericanoRoundStatus.PENDING);
            roundDto.setCourts(Math.min(slot.size(), config.getCourts()));
            roundDto.setPointsPerMatch(config.getScoringMode() == RoundRobinScoringMode.SETS ? 6 : config.getPointsPerMatch());
            roundDto.setNote("Ronda " + (r + 1) + " (preview)");
            roundDto.setTotalMatches(slot.size());
            roundDto.setCompletedMatches(0);

            List<AmericanoMatchDto> matchDtos =
                    new ArrayList<>();

            for (int c = 0; c < slot.size(); c++) {
                var pair = slot.get(c);
                Team t1 = teams.get(pair.first());
                Team t2 = teams.get(pair.second());

                AmericanoMatchDto matchDto =
                        new AmericanoMatchDto();
                matchDto.setMatchNumber(c + 1);
                matchDto.setCourtNumber(c + 1);
                matchDto.setStatus(AmericanoRoundStatus.PENDING);
                matchDto.setIsCompleted(false);
                matchDto.setNote("Equipo " + t1.getTeamNumber() + " vs Equipo " + t2.getTeamNumber());

                // Team 1
                if (t1.getPlayer1() != null) {
                    matchDto.setTeam1Player1Name(
                            t1.getPlayer1().fullName());
                }
                if (t1.getPlayer2() != null) {
                    matchDto.setTeam1Player2Name(
                            t1.getPlayer2().fullName());
                } else if (t1.getPlayer2Name() != null) {
                    matchDto.setTeam1Player2Name(t1.getPlayer2Name());
                }

                // Team 2
                if (t2.getPlayer1() != null) {
                    matchDto.setTeam2Player1Name(
                            t2.getPlayer1().fullName());
                }
                if (t2.getPlayer2() != null) {
                    matchDto.setTeam2Player2Name(
                            t2.getPlayer2().fullName());
                } else if (t2.getPlayer2Name() != null) {
                    matchDto.setTeam2Player2Name(t2.getPlayer2Name());
                }

                matchDtos.add(matchDto);
            }

            roundDto.setMatches(matchDtos);
            result.add(roundDto);
        }

        log.info("Preview generated: {} rounds, {} total matches", result.size(), roundSlots.stream().mapToInt(List::size).sum());
        return result;
    }

    // ═══════════════════════════════════════════════════════════════════════
    // РЕЗУЛЬТАТЫ МАТЧЕЙ
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Сохраняет результат матча и обновляет статистику обеих команд.
     */
    @Transactional
    @ConductChange(value = ConductAction.RESULT, subject = ConductSubject.AMERICANO_MATCH)
    public Match submitMatchResult(Long matchId, int team1Score, int team2Score) {
        return saveResult(matchId, team1Score, team2Score);
    }

    public Match correctFinishedScore(Long matchId, int first, int second, Owner owner) {
        var match = storage.match(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("Match not found"));
        var tournament = getTournament(match.getTournamentId());
        tournamentAccessService.assertCanManage(owner, tournament.accessContext());
        if (tournament.fields().estado() != TournamentStatus.FINALIZADO) {
            throw new InvalidStateException("finished.results.unavailable");
        }
        return saveResult(matchId, first, second);
    }

    private Match saveResult(Long matchId, int team1Score, int team2Score) {
        Match match = storage.match(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("Match not found: " + matchId));
        return ConductCommandErrors.translate(() -> matchCommands.recordResult(match, team1Score, team2Score));
    }

    // ═══════════════════════════════════════════════════════════════════════
    // РЕЙТИНГ И СТАТИСТИКА
    // ═══════════════════════════════════════════════════════════════════════

    public TeamAmericanoRankingDto getRanking(Long tournamentId) {
        try {
            return rankingMapper.toDto(rankingQuery.ranking(tournamentId));
        } catch (RoundRobinNotFound missing) {
            throw new ResourceNotFoundException(missing.getMessage());
        }
    }

    @Transactional
    public void updateTeamPositions(Long tournamentId) {
        positionCommand.update(tournamentId);
    }

    public List<AmericanoTeamDto> getTeams(Long tournamentId) {
        return getRanking(tournamentId).getRanking();
    }

    public boolean isInitialized(Long tournamentId) {
        return storage.hasCircleRounds(tournamentId)
                && !storage.teams(tournamentId).isEmpty();
    }

    // ═══════════════════════════════════════════════════════════════════════
    // ЗАВЕРШЕНИЕ ТУРНИРА
    // ═══════════════════════════════════════════════════════════════════════

    @Transactional
    @ConductChange(ConductAction.FINISH)
    public TeamAmericanoRankingDto finishTournament(Long tournamentId) {
        try {
            return rankingMapper.toDto(finishCommand.finish(tournamentId));
        } catch (RoundRobinNotFound missing) {
            throw new ResourceNotFoundException(missing.getMessage());
        } catch (RoundRobinFinishCancelled cancelled) {
            throw new InvalidStateException("round_robin.error.finished");
        } catch (RoundRobinFinishIncomplete incomplete) {
            throw new InvalidStateException(
                    "No se puede finalizar. Quedan " + incomplete.remaining() + " rondas sin completar.");
        }
    }

    // ═══════════════════════════════════════════════════════════════════════
    // ВСПОМОГАТЕЛЬНЫЕ МЕТОДЫ
    // ═══════════════════════════════════════════════════════════════════════

    private TournamentCard getTournament(Long tournamentId) {
        return tournaments.find(tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament not found: " + tournamentId));
    }
}
