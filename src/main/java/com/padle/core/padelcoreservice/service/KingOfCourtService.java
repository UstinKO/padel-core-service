package com.padle.core.padelcoreservice.service;

import com.padle.core.application.conduct.history.ConductAction;
import com.padle.core.application.conduct.history.ConductSubject;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Court;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Event;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Player;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.RawStats;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Result;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Round;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Run;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Stats;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Team;
import com.padle.core.application.conduct.points.AdditionalPoints;
import com.padle.core.application.conduct.points.AdditionalPoints.Scope;
import com.padle.core.application.conduct.points.ScoreSheet;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.padelcoreservice.annotation.Timed;
import com.padle.core.padelcoreservice.dto.KingOfCourtStateDTO;
import com.padle.core.padelcoreservice.dto.MatchHistoryDTO;
import com.padle.core.padelcoreservice.dto.PlayerStatsDTO;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.mapper.KingOfCourtMapper;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.service.conduct.ConductChange;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional
public class KingOfCourtService {

    private final KingOfCourtConduct conduct;
    private final KingOfCourtMapper kingOfCourtMapper;
    private final WebSocketService webSocketService;
    private final TournamentAccessService tournamentAccessService;
    private final AdditionalPoints additionalPoints;

    /**
     * Инициализация турнира "Король Корта"
     */
    @ConductChange(value = ConductAction.START, argument = 1)
    public Run initializeTournament(Owner currentOwner, Long tournamentId, Integer maxCourts, Integer calibrationRounds) {
        log.info("Initializing King of Court tournament with ID: {}", tournamentId);

        Event tournament = conduct.event(tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament not found with ID: " + tournamentId));

        tournamentAccessService.assertCanManage(currentOwner, tournament.access());
        if (tournament.tipo() != TournamentType.KING_OF_COURT) {
            throw new InvalidStateException("Tournament is not King of Court");
        }

        var savedRun = conduct.preferredRun(tournamentId);
        if (savedRun.isPresent()) {
            return savedRun.orElseThrow();
        }

        var roster = conduct.roster(tournamentId);
        List<Player> confirmedPlayers = roster.confirmed();
        long waitlistCount = roster.waitlistCount();
        log.info("Tournament has {} confirmed players", confirmedPlayers.size());

        if (waitlistCount > 0) {
            log.info("Tournament has {} players in waitlist - they will NOT participate", waitlistCount);
        }

        // Проверяем минимальное количество игроков (хотя бы 4 для King of Court)
        if (confirmedPlayers.size() < 4) {
            throw new InvalidStateException(
                    String.format("Not enough confirmed players to start tournament. Minimum 4 players required, but only %d are confirmed.",
                            confirmedPlayers.size())
            );
        }

        // Определяем, сколько игроков будем использовать в турнире
        // Отсекаем лишних, если количество не кратно 4
        int playersToUse = confirmedPlayers.size();
        int playersToRemove = playersToUse % 4;

        if (playersToRemove > 0) {
            playersToUse = playersToUse - playersToRemove;
            log.warn("Number of confirmed players ({}) is not multiple of 4. Tournament will start with {} players (removing {} players from the bottom).",
                    confirmedPlayers.size(), playersToUse, playersToRemove);

            confirmedPlayers = confirmedPlayers.stream()
                    .limit(playersToUse)
                    .toList();
        }

        // Рассчитываем необходимое количество кортов
        int requiredCourts = playersToUse / 4;
        log.info("Required courts based on {} players: {}", playersToUse, requiredCourts);

        // Проверка: достаточно ли кортов
        if (requiredCourts > maxCourts) {
            throw new InvalidStateException(
                    String.format("Not enough courts. Required: %d, Available: %d", requiredCourts, maxCourts)
            );
        }

        // Создаем турнир, используем ТОЛЬКО нужное количество кортов
        Run kingTournament = new Run();
        kingTournament.setTournament(tournament);
        kingTournament.setMaxCourts(requiredCourts); // Важно: используем только нужное количество!
        kingTournament.setCalibrationRounds(calibrationRounds);
        kingTournament.setCurrentRound(1);
        kingTournament.setIsActive(true);
        kingTournament.setIsFinished(false);
        kingTournament.setStartedAt(LocalDateTime.now());

        conduct.saveRun(kingTournament);

        for (Player player : confirmedPlayers) {
            Stats stats = new Stats();
            stats.setPlayer(player);
            conduct.savePlayerStats(kingTournament.getId(), stats);
        }

        // Создаем первый раунд с правильным количеством кортов
        createFirstRound(kingTournament, confirmedPlayers);

        // Отправляем WebSocket уведомление
        KingOfCourtStateDTO state = getCurrentState(kingTournament.getId());
        webSocketService.notifyTournamentStateUpdated(kingTournament.getId(), state);

        log.info("King of Court tournament initialized successfully with ID: {}, using {} players on {} courts",
                kingTournament.getId(), playersToUse, requiredCourts);

        // Логируем информацию о неиспользованных игроках
        if (playersToRemove > 0) {
            log.info("{} players remain in waitlist and will not participate in this tournament", playersToRemove);
        }

        return kingTournament;
    }

    /**
     * Создание первого раунда (рандомное распределение)
     */
    private void createFirstRound(Run kingTournament, List<Player> players) {
        log.info("Creating first round for tournament ID: {}", kingTournament.getId());

        Round round = new Round();
        round.setTournamentKing(kingTournament);
        round.setRoundNumber(1);
        round.setIsCompleted(false);
        round.setCreatedAt(LocalDateTime.now());

        conduct.saveRound(round);

        // Перемешиваем игроков
        List<Player> shuffledPlayers = new ArrayList<>(players);
        Collections.shuffle(shuffledPlayers);

        // Распределяем по кортам (фиксированное количество кортов)
        int playersPerCourt = 4;
        int totalCourts = kingTournament.getMaxCourts();

        for (int courtNum = 1; courtNum <= totalCourts; courtNum++) {
            int startIdx = (courtNum - 1) * playersPerCourt;
            int endIdx = Math.min(startIdx + playersPerCourt, shuffledPlayers.size());

            if (startIdx >= shuffledPlayers.size()) {
                break;
            }

            List<Player> courtPlayers = shuffledPlayers.subList(startIdx, endIdx);

            Court court = new Court();
            court.setRound(round);
            court.setCourtNumber(courtNum);
            court.setPlayers(new ArrayList<>(courtPlayers));

            // Формируем команды
            createTeamsForCourt(court, courtPlayers);

            conduct.createCourt(court);
        }

        log.info("First round created with {} courts", totalCourts);
    }

    /**
     * Создание команд для корта первого раунда — история партнёрств пуста, поэтому все 3
     * варианта равнозначны и выбор эквивалентен случайному.
     */
    private void createTeamsForCourt(Court court, List<Player> players) {
        createTeamsByPartnershipHistory(court, players, Map.of(), 0);
    }

    /**
     * Формирует команды на корте, выбирая из 3 возможных разбиений четвёрки игроков вариант,
     * наименее повторяющий прошлые партнёрства ({@link KingOfCourtPairingEngine}).
     */
    private void createTeamsByPartnershipHistory(Court court, List<Player> players,
            Map<KingOfCourtPairingEngine.PartnershipKey, KingOfCourtPairingEngine.PartnershipStats> partnershipHistory,
            int justCompletedRoundNumber) {
        if (players.size() != 4) {
            log.warn("Court {} has {} players, expected 4", court.getCourtNumber(), players.size());
            return;
        }

        List<Long> playerIds = players.stream().map(Player::id).toList();
        List<List<Long>> selectedTeamIds = KingOfCourtPairingEngine.selectBestTeams(
                playerIds, partnershipHistory, justCompletedRoundNumber, new Random());

        Map<Long, Player> playersById = players.stream()
                .collect(Collectors.toMap(Player::id, Function.identity()));

        court.setTeams(List.of(
                new Team(1, playersById.get(selectedTeamIds.get(0).get(0)), playersById.get(selectedTeamIds.get(0).get(1))),
                new Team(2, playersById.get(selectedTeamIds.get(1).get(0)), playersById.get(selectedTeamIds.get(1).get(1)))));
    }

    /**
     * Строит историю партнёрств по всем фактически сыгранным кортам турнира (включая
     * калибровочные раунды) — только корты с введённым результатом.
     */
    private Map<KingOfCourtPairingEngine.PartnershipKey, KingOfCourtPairingEngine.PartnershipStats> buildPartnershipHistory(
            List<Round> rounds) {
        List<KingOfCourtPairingEngine.PlayedCourt> playedCourts = results(rounds)
                .map(this::toPlayedCourt)
                .toList();
        return KingOfCourtPairingEngine.buildPartnershipHistory(playedCourts);
    }

    private KingOfCourtPairingEngine.PlayedCourt toPlayedCourt(Result result) {
        return new KingOfCourtPairingEngine.PlayedCourt(result.getCourt().getRound().getRoundNumber(),
                result.getWinners().stream().map(Player::id).toList(),
                result.getLosers().stream().map(Player::id).toList());
    }

    /**
     * Сохранение результата матча
     */
    @ConductChange(value = ConductAction.RESULT, subject = ConductSubject.KING_ROUND)
    public void saveMatchResult(Long roundId, Integer courtNumber,
                                List<Long> winnerIds, List<Long> loserIds,
                                Integer winnersScore, Integer losersScore, boolean assignedPairRequired) {
        log.info("Saving result for round: {}, court: {}", roundId, courtNumber);

        Round round = conduct.round(roundId)
                .orElseThrow(() -> new ResourceNotFoundException("Round not found with ID: " + roundId));

        Court court = conduct.court(round, courtNumber)
                .orElseThrow(() -> new ResourceNotFoundException("Court not found in round"));

        validateCourtPlayers(court, winnerIds, loserIds, assignedPairRequired);
        if (losersScore < 0 || winnersScore <= losersScore) {
            throw new InvalidStateException("koc.admin.error_score");
        }
        if (court.getResult() != null) {
            if (matchesResult(court.getResult(), winnerIds, winnersScore, losersScore)) {
                return;
            }
            throw new InvalidStateException("Result already entered for this court");
        }
        requireCurrentRound(round);

        Result result = new Result();
        result.setCourt(court);
        applyScore(result, winnerIds, loserIds, winnersScore, losersScore);
        conduct.saveResult(result);

        // Обновляем статистику игроков
        updatePlayerStats(round.getTournamentKing(), winnerIds, loserIds, winnersScore, losersScore,
                round.getRoundNumber(), courtNumber);

        // Отправляем WebSocket уведомление о сохранении результата
        MatchHistoryDTO resultDTO = kingOfCourtMapper.toMatchHistoryDTO(result);
        webSocketService.notifyResultSaved(
                round.getTournamentKing().getId(),
                roundId,
                courtNumber,
                resultDTO
        );

        // Проверяем, все ли результаты введены в раунде
        checkAndCompleteRound(round);
    }

    /**
     * Обновление статистики игроков
     */
    private void updatePlayerStats(Run kingTournament,
                                   List<Long> winnerIds, List<Long> loserIds,
                                   Integer winnersScore, Integer losersScore,
                                   Integer roundNumber, Integer courtNumber) {

        boolean isCalibrationRound = roundNumber <= kingTournament.getCalibrationRounds();

        // Расчет бонусов согласно правилам
        int bonusWin = 0;
        int bonusLose = 0;

        if (!isCalibrationRound) { // Бонусные раунды
            if (courtNumber == 1) {
                bonusWin = 3;
                bonusLose = 1;
            } else if (courtNumber == 2) {
                bonusWin = 2;
                bonusLose = 1;
            } else if (courtNumber == 3) {
                bonusWin = 1;
            }
        }

        log.info("Updating stats - Round: {}, Court: {}, Calibration: {}, Bonus Win: {}, Bonus Lose: {}",
                roundNumber, courtNumber, isCalibrationRound, bonusWin, bonusLose);

        // Обновляем победителей
        for (Long winnerId : winnerIds) {
            Stats stats = conduct.playerStats(kingTournament.getId(), winnerId)
                    .orElseThrow(() -> new ResourceNotFoundException("Player stats not found"));

            stats.setTotalPoints(stats.getTotalPoints() + winnersScore + bonusWin);
            stats.setBonusPoints(stats.getBonusPoints() + bonusWin);
            stats.setGamesPlayed(stats.getGamesPlayed() + 1);
            stats.setWins(stats.getWins() + 1);

            conduct.savePlayerStats(kingTournament.getId(), stats);
        }

        // Обновляем проигравших
        for (Long loserId : loserIds) {
            Stats stats = conduct.playerStats(kingTournament.getId(), loserId)
                    .orElseThrow(() -> new ResourceNotFoundException("Player stats not found"));

            stats.setTotalPoints(stats.getTotalPoints() + losersScore + bonusLose);
            stats.setBonusPoints(stats.getBonusPoints() + bonusLose);
            stats.setGamesPlayed(stats.getGamesPlayed() + 1);
            stats.setLosses(stats.getLosses() + 1);

            conduct.savePlayerStats(kingTournament.getId(), stats);
        }
    }

    /**
     * Проверка и завершение раунда
     */
    private void checkAndCompleteRound(Round round) {
        boolean allResultsIn = conduct.allResultsEntered(round.getId());
        log.info("Checking round {} completion: allResultsIn={}, round completed={}",
                round.getRoundNumber(), allResultsIn, round.getIsCompleted());

        if (allResultsIn && !round.getIsCompleted()) {
            round.setIsCompleted(true);
            round.setCompletedAt(LocalDateTime.now());
            conduct.saveRound(round);

            log.info("Round {} completed", round.getRoundNumber());

            // Отправляем уведомление о завершении раунда
            webSocketService.notifyRoundCompleted(
                    round.getTournamentKing().getId(),
                    round.getRoundNumber()
            );

            // ВАЖНО: Отправляем обновленное состояние, чтобы кнопка "Закончить турнир" появилась
            KingOfCourtStateDTO stateDTO = getCurrentState(round.getTournamentKing().getId());
            webSocketService.notifyTournamentStateUpdated(round.getTournamentKing().getId(), stateDTO);
        }
    }

    /**
     * Переход к следующему раунду
     */
    @Transactional
    @ConductChange(value = ConductAction.NEXT_ROUND, subject = ConductSubject.KING)
    public void nextRound(Long kingTournamentId) {
        log.info("Moving to next round for tournament ID: {}", kingTournamentId);

        Run kingTournament = conduct.run(kingTournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("King tournament not found"));

        // Проверяем, не завершен ли турнир
        if (kingTournament.getIsFinished()) {
            throw new InvalidStateException("Cannot proceed to next round: tournament is finished");
        }

        // Получаем все раунды
        List<Round> rounds = conduct.rounds(kingTournament);

        if (rounds.isEmpty()) {
            throw new InvalidStateException("No rounds found for this tournament");
        }

        // Получаем последний раунд
        Round lastRound = rounds.get(rounds.size() - 1);

        // После старого отката сыгранный раунд мог остаться отмеченным как незавершённый.
        if (!conduct.allResultsEntered(lastRound.getId())) {
            throw new InvalidStateException("Cannot proceed to next round: not all results are entered");
        }

        checkAndCompleteRound(lastRound);

        // Получаем ВСЕХ игроков турнира
        int playerCount = conduct.playerCount(kingTournamentId);
        log.info("Total players in tournament: {}", playerCount);

        // Проверяем, что количество игроков кратно 4
        if (playerCount % 4 != 0) {
            throw new InvalidStateException("Number of players must be multiple of 4. Current: " + playerCount);
        }

        // Создаем следующий раунд
        createNextRound(kingTournament, lastRound, playerCount, buildPartnershipHistory(rounds));

        // Обновляем номер текущего раунда в турнире
        kingTournament.setCurrentRound(kingTournament.getCurrentRound() + 1);
        conduct.saveRun(kingTournament);

        // Отправляем уведомление о новом раунде
        webSocketService.notifyNextRoundStarted(kingTournamentId, kingTournament.getCurrentRound());

        // Отправляем обновленное состояние (ВАЖНО: после создания нового раунда)
        KingOfCourtStateDTO stateDTO = getCurrentState(kingTournamentId);
        webSocketService.notifyTournamentStateUpdated(kingTournamentId, stateDTO);

        log.info("Next round created. New round number: {}, players count: {}",
                kingTournament.getCurrentRound(), playerCount);
    }

    /**
     * Создание следующего раунда со ВСЕМИ игроками
     */
    private void createNextRound(Run kingTournament, Round currentRound, int playerCount,
                                 Map<KingOfCourtPairingEngine.PartnershipKey, KingOfCourtPairingEngine.PartnershipStats> partnershipHistory) {
        log.info("Creating next round with all {} players", playerCount);

        // Определяем реальное количество кортов
        int requiredCourts = playerCount / 4;
        log.info("Required courts: {}", requiredCourts);

        // Определяем новое распределение по кортам на основе результатов
        Map<Integer, List<Player>> courtAssignments = calculateCourtAssignments(currentRound, playerCount);

        // Создаем новый раунд
        Round nextRound = new Round();
        nextRound.setTournamentKing(kingTournament);
        nextRound.setRoundNumber(kingTournament.getCurrentRound() + 1);
        nextRound.setIsCompleted(false);
        nextRound.setCreatedAt(LocalDateTime.now());

        conduct.saveRound(nextRound);
        log.info("Created new round with ID: {}, number: {}", nextRound.getId(), nextRound.getRoundNumber());

        // Создаем корты с новыми командами (только нужное количество)
        int courtsCreated = 0;
        for (int courtNum = 1; courtNum <= requiredCourts; courtNum++) {
            List<Player> courtPlayers = courtAssignments.get(courtNum);

            if (courtPlayers != null && !courtPlayers.isEmpty()) {
                // Убеждаемся, что на корте ровно 4 игрока
                if (courtPlayers.size() != 4) {
                    log.error("Court {} has {} players, expected 4!", courtNum, courtPlayers.size());
                    throw new InvalidStateException("Invalid number of players on court " + courtNum);
                }

                Court court = new Court();
                court.setRound(nextRound);
                court.setCourtNumber(courtNum);
                court.setPlayers(new ArrayList<>(courtPlayers));

                // Создаем команды, выбирая вариант с наименьшим количеством повторов по истории турнира
                createTeamsByPartnershipHistory(court, courtPlayers, partnershipHistory, currentRound.getRoundNumber());

                conduct.createCourt(court);
                courtsCreated++;

                log.info("Court {} created with players: {}", courtNum,
                        courtPlayers.stream().map(p -> p.id().toString()).collect(Collectors.joining(", ")));
            }
        }

        log.info("Created {} courts for round {}", courtsCreated, nextRound.getRoundNumber());
    }

    /**
     * Расчет распределения по кортам на следующий раунд
     */
    private Map<Integer, List<Player>> calculateCourtAssignments(Round currentRound, int playerCount) {

        // Определяем реальное количество кортов, которое нужно заполнить
        int requiredCourts = playerCount / 4;
        log.info("Required courts based on {} players: {}", playerCount, requiredCourts);

        // Инициализируем списки только для нужного количества кортов
        Map<Integer, List<Player>> assignments = new HashMap<>();
        for (int i = 1; i <= requiredCourts; i++) {
            assignments.put(i, new ArrayList<>());
        }

        // Распределяем игроков на основе результатов
        for (Court court : currentRound.getCourts()) {
            if (court.getResult() != null) {
                int currentCourt = court.getCourtNumber();

                // Победители поднимаются на корт выше (но не выше 1)
                int winnersNextCourt = Math.max(1, currentCourt - 1);
                // Убеждаемся, что корт существует в новом раунде
                if (winnersNextCourt > requiredCourts) {
                    winnersNextCourt = requiredCourts;
                }

                // Проигравшие опускаются на корт ниже (но не ниже максимального)
                int losersNextCourt = Math.min(requiredCourts, currentCourt + 1);

                assignments.get(winnersNextCourt).addAll(court.getResult().getWinners());
                assignments.get(losersNextCourt).addAll(court.getResult().getLosers());

                log.debug("Court {}: Winners -> {}, Losers -> {}",
                        currentCourt, winnersNextCourt, losersNextCourt);
            }
        }

        // Проверяем, что все игроки распределены
        int totalAssigned = assignments.values().stream().mapToInt(List::size).sum();
        if (totalAssigned != playerCount) {
            log.error("Player count mismatch! Assigned: {}, Expected: {}", totalAssigned, playerCount);

            // Дополнительная диагностика
            for (Map.Entry<Integer, List<Player>> entry : assignments.entrySet()) {
                log.error("Court {}: {} players", entry.getKey(), entry.getValue().size());
            }

            throw new InvalidStateException("Failed to assign all players to courts");
        }

        // Проверяем, что на каждом корте по 4 игрока
        for (int courtNum = 1; courtNum <= requiredCourts; courtNum++) {
            List<Player> courtPlayers = assignments.get(courtNum);
            if (courtPlayers.size() != 4) {
                log.error("Court {} has {} players, expected 4!", courtNum, courtPlayers.size());
                log.error("Players on court {}: {}", courtNum,
                        courtPlayers.stream().map(p -> p.id().toString()).collect(Collectors.joining(", ")));
                throw new InvalidStateException("Court " + courtNum + " does not have 4 players");
            }
        }

        return assignments;
    }

    /**
     * Получение текущего состояния турнира
     */
    @Timed(
            name = "kingofcourt.state.time",
            description = "Time taken to fetch full King of Court state (rounds, history, courts, ranking)",
            tags = {"service=kingofcourt", "operation=state"}
    )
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
    @Timed(
            name = "kingofcourt.ranking.time",
            description = "Time taken to fetch King of Court ranking",
            tags = {"service=kingofcourt", "operation=ranking"}
    )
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
     * Завершение турнира
     */
    @ConductChange(value = ConductAction.FINISH, subject = ConductSubject.KING)
    public void finishTournament(Long kingTournamentId) {
        Run king = conduct.run(kingTournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("King tournament not found"));

        if (king.getIsFinished()) {
            return;
        }
        Round current = conduct.rounds(king).stream()
                .filter(round -> round.getRoundNumber().equals(king.getCurrentRound()))
                .findFirst().orElseThrow(() -> new InvalidStateException("No current round"));
        if (!conduct.allResultsEntered(current.getId())) {
            throw new InvalidStateException("Not all results are entered");
        }
        checkAndCompleteRound(current);
        king.setIsActive(false);
        king.setIsFinished(true);
        king.setFinishedAt(LocalDateTime.now());

        conduct.saveRun(king);

        KingOfCourtStateDTO stateDTO = getCurrentState(kingTournamentId);

        // Отправляем WebSocket уведомление о завершении турнира
        webSocketService.notifyTournamentFinished(kingTournamentId, stateDTO);

        // Также отправляем обновленное состояние
        webSocketService.notifyTournamentStateUpdated(kingTournamentId, stateDTO);

        log.info("Tournament {} finished", kingTournamentId);
    }

    /**
     * Полный сброс King of Court: удаляет все раунды, корты, результаты и статистику.
     * Возвращает турнир в статус REGISTRO_ABIERTO, чтобы можно было поменять состав и запустить заново.
     * Возвращает ID основного турнира для редиректа.
     */
    @Transactional
    @ConductChange(value = ConductAction.RESTART, subject = ConductSubject.KING)
    public Long resetTournament(Long kingId) {
        log.info("Resetting King of Court tournament: {}", kingId);

        Run king = conduct.run(kingId)
                .orElseThrow(() -> new ResourceNotFoundException("King tournament not found"));

        Long tournamentId = king.getTournament().id();

        conduct.resetRun(kingId, TournamentStatus.REGISTRO_ABIERTO);

        log.info("King of Court {} reset: tournament {} returned to REGISTRO_ABIERTO", kingId, tournamentId);
        return tournamentId;
    }

    /**
     * Обновление YouTube ссылки
     */
    public void updateYoutubeLink(Long kingTournamentId, String youtubeLink) {
        Run king = conduct.run(kingTournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("King tournament not found"));

        king.setYoutubeLink(youtubeLink);
        conduct.saveRun(king);

        // Отправляем обновленное состояние
        KingOfCourtStateDTO stateDTO = getCurrentState(kingTournamentId);
        webSocketService.notifyTournamentStateUpdated(kingTournamentId, stateDTO);

        log.info("YouTube link updated for tournament: {}", kingTournamentId);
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
     * Обновление результата матча
     */
    @Transactional
    @ConductChange(value = ConductAction.RESULT, subject = ConductSubject.KING_RESULT)
    public void updateMatchResult(Long resultId, Integer courtNumber,
                                  List<Long> winnerIds, List<Long> loserIds,
                                  Integer winnersScore, Integer losersScore, boolean assignedPairRequired) {
        Result result = conduct.result(resultId)
                .orElseThrow(() -> new ResourceNotFoundException("Result not found with id: " + resultId));
        updateResult(result, courtNumber, winnerIds, loserIds, winnersScore, losersScore, assignedPairRequired, false);
    }

    public void correctFinishedScore(Long resultId, Integer winnersScore, Integer losersScore, Owner owner) {
        var result = conduct.result(resultId)
                .orElseThrow(() -> new ResourceNotFoundException("Result not found"));
        var tournament = result.getCourt().getRound().getTournamentKing().getTournament();
        tournamentAccessService.assertCanManage(owner, tournament.access());
        if (tournament.estado() != TournamentStatus.FINALIZADO) {
            throw new InvalidStateException("finished.results.unavailable");
        }
        updateResult(result, result.getCourt().getCourtNumber(),
                result.getWinners().stream().map(Player::id).toList(),
                result.getLosers().stream().map(Player::id).toList(),
                winnersScore, losersScore, false, true);
    }

    private void updateResult(Result existingResult, int courtNumber, List<Long> winnerIds, List<Long> loserIds,
                              int winnersScore, int losersScore, boolean assignedPairRequired, boolean finishedResults) {
        Court court = existingResult.getCourt();
        Round round = court.getRound();

        // Проверяем, что корт соответствует
        if (court.getCourtNumber() != courtNumber) {
            throw new InvalidStateException("Court number mismatch");
        }

        validateCourtPlayers(court, winnerIds, loserIds, assignedPairRequired);
        if (losersScore < 0 || winnersScore <= losersScore) {
            throw new InvalidStateException("koc.admin.error_score");
        }
        if (matchesResult(existingResult, winnerIds, winnersScore, losersScore)) {
            return;
        }
        if (round.getTournamentKing().getIsFinished() && !finishedResults) {
            throw new InvalidStateException("Tournament is finished");
        }
        if (!round.getRoundNumber().equals(round.getTournamentKing().getCurrentRound())
                && !sameWinners(existingResult, winnerIds)) {
            throw new InvalidStateException("conduct.history.king_dependency");
        }
        revertPlayerStats(round.getTournamentKing(), existingResult);

        applyScore(existingResult, winnerIds, loserIds, winnersScore, losersScore);
        conduct.saveResult(existingResult);

        // Начисляем новые очки
        updatePlayerStats(round.getTournamentKing(), winnerIds, loserIds,
                winnersScore, losersScore,
                round.getRoundNumber(), court.getCourtNumber());

        // Отправляем WebSocket уведомление об обновлении результата
        MatchHistoryDTO resultDTO = kingOfCourtMapper.toMatchHistoryDTO(existingResult);
        webSocketService.notifyResultSaved(
                round.getTournamentKing().getId(),
                round.getId(),
                courtNumber,
                resultDTO
        );

        // Проверяем завершение раунда после обновления
        checkAndCompleteRound(round);

        log.info("Match result updated successfully with id: {}", existingResult.getId());
    }

    private void applyScore(Result result, List<Long> winners, List<Long> losers, int winnersScore, int losersScore) {
        List<Player> players = result.getCourt().getPlayers();
        result.setWinner1(findPlayer(players, winners.get(0)));
        result.setWinner2(findPlayer(players, winners.get(1)));
        result.setLoser1(findPlayer(players, losers.get(0)));
        result.setLoser2(findPlayer(players, losers.get(1)));
        result.setWinnersScore(winnersScore);
        result.setLosersScore(losersScore);
    }

    private Player findPlayer(List<Player> players, Long playerId) {
        return players.stream().filter(player -> player.id().equals(playerId)).findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Player not found"));
    }

    /**
     * Отмена старых очков перед обновлением
     */
    private void revertPlayerStats(Run kingTournament,
                                   Result result) {
        List<Long> winnerIds = List.of(result.getWinner1().id(), result.getWinner2().id());
        List<Long> loserIds = List.of(result.getLoser1().id(), result.getLoser2().id());

        boolean isCalibrationRound = result.getCourt().getRound().getRoundNumber() <= kingTournament.getCalibrationRounds();
        int courtNumber = result.getCourt().getCourtNumber();

        int bonusWin = 0;
        int bonusLose = 0;

        if (!isCalibrationRound) {
            if (courtNumber == 1) {
                bonusWin = 3;
                bonusLose = 1;
            } else if (courtNumber == 2) {
                bonusWin = 2;
                bonusLose = 1;
            } else if (courtNumber == 3) {
                bonusWin = 1;
            }
        }

        // Отнимаем очки у победителей
        for (Long winnerId : winnerIds) {
            Stats stats = conduct.playerStats(kingTournament.getId(), winnerId)
                    .orElseThrow(() -> new ResourceNotFoundException("Player stats not found for winner: " + winnerId));

            stats.setTotalPoints(stats.getTotalPoints() - result.getWinnersScore() - bonusWin);
            stats.setBonusPoints(stats.getBonusPoints() - bonusWin);
            stats.setGamesPlayed(stats.getGamesPlayed() - 1);
            stats.setWins(stats.getWins() - 1);

            conduct.savePlayerStats(kingTournament.getId(), stats);
        }

        // Отнимаем очки у проигравших
        for (Long loserId : loserIds) {
            Stats stats = conduct.playerStats(kingTournament.getId(), loserId)
                    .orElseThrow(() -> new ResourceNotFoundException("Player stats not found for loser: " + loserId));

            stats.setTotalPoints(stats.getTotalPoints() - result.getLosersScore() - bonusLose);
            stats.setBonusPoints(stats.getBonusPoints() - bonusLose);
            stats.setGamesPlayed(stats.getGamesPlayed() - 1);
            stats.setLosses(stats.getLosses() - 1);

            conduct.savePlayerStats(kingTournament.getId(), stats);
        }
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

    @ConductChange(value = ConductAction.RESET_ROUND, subject = ConductSubject.KING_ROUND)
    public void resetRound(Long roundId) {
        Round round = conduct.round(roundId)
                .orElseThrow(() -> new ResourceNotFoundException("Round not found"));
        requireCurrentRound(round);

        for (Result result : conduct.resultsIn(round)) {
            revertPlayerStats(round.getTournamentKing(), result);
        }
        conduct.resetRound(round);

        Long kingId = round.getTournamentKing().getId();
        KingOfCourtStateDTO state = getCurrentState(kingId);
        webSocketService.notifyTournamentStateUpdated(kingId, state);
    }

    private void requireCurrentRound(Round round) {
        Run king = round.getTournamentKing();
        if (king.getIsFinished() || !round.getRoundNumber().equals(king.getCurrentRound())) {
            throw new InvalidStateException("This action requires the current round of an active tournament");
        }
    }

    private void validateCourtPlayers(Court court, List<Long> winners, List<Long> losers,
                                      boolean assignedPairRequired) {
        if (winners.size() != 2 || losers.size() != 2) {
            throw new InvalidStateException("koc.admin.error_match_players");
        }
        if (Objects.equals(winners.get(0), winners.get(1))) {
            throw new InvalidStateException("koc.admin.error_same_winners");
        }
        Set<Long> submitted = new HashSet<>(winners);
        submitted.addAll(losers);
        Set<Long> assigned = court.getPlayers().stream().map(Player::id).collect(Collectors.toSet());
        if (submitted.size() != 4 || !submitted.equals(assigned)) {
            throw new InvalidStateException("koc.admin.error_match_players");
        }
        if (assignedPairRequired && court.getTeams().stream().noneMatch(team -> isAssignedPair(team, winners))) {
            throw new InvalidStateException("koc.admin.error_assigned_pair");
        }
    }

    private boolean isAssignedPair(Team team, List<Long> winners) {
        return team.player1() != null && team.player2() != null
                && !Objects.equals(team.player1().id(), team.player2().id())
                && winners.contains(team.player1().id()) && winners.contains(team.player2().id());
    }

    private boolean matchesResult(Result result, List<Long> winners, Integer winnerScore, Integer loserScore) {
        return sameWinners(result, winners) && winnerScore.equals(result.getWinnersScore())
                && loserScore.equals(result.getLosersScore());
    }

    private boolean sameWinners(Result result, List<Long> winners) {
        return winners.contains(result.getWinner1().id()) && winners.contains(result.getWinner2().id());
    }
}
