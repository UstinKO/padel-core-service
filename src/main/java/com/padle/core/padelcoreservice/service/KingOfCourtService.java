package com.padle.core.padelcoreservice.service;

import com.padle.core.application.conduct.history.ConductSubject;
import com.padle.core.application.conduct.history.ConductAction;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.padelcoreservice.annotation.Timed;
import com.padle.core.padelcoreservice.dto.*;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.mapper.KingOfCourtMapper;
import com.padle.core.padelcoreservice.model.*;
import com.padle.core.persistence.conduct.kingofcourt.CourtTeam;
import com.padle.core.persistence.conduct.kingofcourt.KingOfCourtCourt;
import com.padle.core.persistence.conduct.kingofcourt.KingOfCourtMatchResult;
import com.padle.core.persistence.conduct.kingofcourt.KingOfCourtPlayerStats;
import com.padle.core.persistence.conduct.kingofcourt.KingOfCourtRound;
import com.padle.core.persistence.conduct.kingofcourt.TournamentKingOfCourt;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.tournament.TournamentRegistration;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.persistence.conduct.kingofcourt.KingOfCourtCourtRepository;
import com.padle.core.persistence.conduct.kingofcourt.KingOfCourtMatchResultRepository;
import com.padle.core.persistence.conduct.kingofcourt.KingOfCourtPlayerStatsRepository;
import com.padle.core.persistence.conduct.kingofcourt.KingOfCourtRoundRepository;
import com.padle.core.persistence.conduct.kingofcourt.TournamentKingOfCourtRepository;
import com.padle.core.persistence.tournament.TournamentRepository;
import com.padle.core.application.conduct.points.AdditionalPoints;
import com.padle.core.application.conduct.points.AdditionalPoints.Scope;
import com.padle.core.application.conduct.points.ScoreSheet;
import com.padle.core.padelcoreservice.service.conduct.ConductChange;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional
public class KingOfCourtService {

    private final TournamentKingOfCourtRepository kingRepository;
    private final KingOfCourtMatchResultRepository matchResultRepository;
    private final KingOfCourtRoundRepository roundRepository;
    private final KingOfCourtCourtRepository courtRepository;
    private final KingOfCourtPlayerStatsRepository statsRepository;
    private final TournamentRepository tournamentRepository;
    private final PlayerRepository playerRepository;
    private final KingOfCourtMapper kingOfCourtMapper;
    private final WebSocketService webSocketService;
    private final TournamentAccessService tournamentAccessService;
    private final AdditionalPoints additionalPoints;

    /**
     * Инициализация турнира "Король Корта"
     */
    @ConductChange(value = ConductAction.START, argument = 1)
    public TournamentKingOfCourt initializeTournament(Owner currentOwner, Long tournamentId, Integer maxCourts, Integer calibrationRounds) {
        log.info("Initializing King of Court tournament with ID: {}", tournamentId);

        Tournament tournament = tournamentRepository.findById(tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament not found with ID: " + tournamentId));

        tournamentAccessService.assertCanManage(currentOwner, tournament.accessContext());
        if (tournament.getTipo() != TournamentType.KING_OF_COURT) {
            throw new InvalidStateException("Tournament is not King of Court");
        }

        var savedRun = kingRepository.findFirstByTournamentIdOrderByIsActiveDescIdDesc(tournamentId);
        if (savedRun.isPresent()) {
            return savedRun.get();
        }

        // Получаем ТОЛЬКО ПОДТВЕРЖДЕННЫХ игроков (CONFIRMED)
        // Игроки из листа ожидания (WAITLIST) НЕ участвуют в турнире
        List<PlayerPadel> confirmedPlayers = tournament.getRegistrations().stream()
                .filter(reg -> reg.getStatus() == RegistrationStatus.CONFIRMED)
                .map(TournamentRegistration::getPlayer)
                .collect(Collectors.toList());

        log.info("Tournament has {} confirmed players", confirmedPlayers.size());

        // Подсчитываем игроков в листе ожидания для информации
        long waitlistCount = tournament.getRegistrations().stream()
                .filter(reg -> reg.getStatus() == RegistrationStatus.WAITLIST)
                .count();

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

            // Сортируем игроков (например, по дате регистрации или ID)
            // и оставляем только нужное количество
            // Здесь мы просто берем первых playersToUse игроков
            confirmedPlayers = confirmedPlayers.stream()
                    .limit(playersToUse)
                    .collect(Collectors.toList());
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
        TournamentKingOfCourt kingTournament = new TournamentKingOfCourt();
        kingTournament.setTournament(tournament);
        kingTournament.setMaxCourts(requiredCourts); // Важно: используем только нужное количество!
        kingTournament.setCalibrationRounds(calibrationRounds);
        kingTournament.setCurrentRound(1);
        kingTournament.setIsActive(true);
        kingTournament.setIsFinished(false);
        kingTournament.setStartedAt(LocalDateTime.now());

        TournamentKingOfCourt savedKing = kingRepository.save(kingTournament);

        // Создаем статистику только для используемых игроков
        for (PlayerPadel player : confirmedPlayers) {
            KingOfCourtPlayerStats stats = new KingOfCourtPlayerStats();
            stats.setTournamentKing(savedKing);
            stats.setPlayer(player);
            stats.setTotalPoints(0);
            stats.setBonusPoints(0);
            stats.setGamesPlayed(0);
            stats.setWins(0);
            stats.setLosses(0);
            statsRepository.save(stats);
        }

        // Создаем первый раунд с правильным количеством кортов
        createFirstRound(savedKing, confirmedPlayers);

        // Отправляем WebSocket уведомление
        KingOfCourtStateDTO state = getCurrentState(savedKing.getId());
        webSocketService.notifyTournamentStateUpdated(savedKing.getId(), state);

        log.info("King of Court tournament initialized successfully with ID: {}, using {} players on {} courts",
                savedKing.getId(), playersToUse, requiredCourts);

        // Логируем информацию о неиспользованных игроках
        if (playersToRemove > 0) {
            log.info("{} players remain in waitlist and will not participate in this tournament", playersToRemove);
        }

        return savedKing;
    }

    /**
     * Создание первого раунда (рандомное распределение)
     */
    private void createFirstRound(TournamentKingOfCourt kingTournament, List<PlayerPadel> players) {
        log.info("Creating first round for tournament ID: {}", kingTournament.getId());

        KingOfCourtRound round = new KingOfCourtRound();
        round.setTournamentKing(kingTournament);
        round.setRoundNumber(1);
        round.setIsCompleted(false);
        round.setCreatedAt(LocalDateTime.now());

        KingOfCourtRound savedRound = roundRepository.save(round);

        // Перемешиваем игроков
        List<PlayerPadel> shuffledPlayers = new ArrayList<>(players);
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

            List<PlayerPadel> courtPlayers = shuffledPlayers.subList(startIdx, endIdx);

            KingOfCourtCourt court = new KingOfCourtCourt();
            court.setRound(savedRound);
            court.setCourtNumber(courtNum);
            court.setPlayers(new ArrayList<>(courtPlayers));

            // Формируем команды
            createTeamsForCourt(court, courtPlayers);

            courtRepository.save(court);
            savedRound.getCourts().add(court);
        }

        kingTournament.getRounds().add(savedRound);
        kingRepository.save(kingTournament);

        log.info("First round created with {} courts", totalCourts);
    }

    /**
     * Создание команд для корта первого раунда — история партнёрств пуста, поэтому все 3
     * варианта равнозначны и выбор эквивалентен случайному.
     */
    private void createTeamsForCourt(KingOfCourtCourt court, List<PlayerPadel> players) {
        createTeamsByPartnershipHistory(court, players, Map.of(), 0);
    }

    /**
     * Формирует команды на корте, выбирая из 3 возможных разбиений четвёрки игроков вариант,
     * наименее повторяющий прошлые партнёрства ({@link KingOfCourtPairingEngine}).
     */
    private void createTeamsByPartnershipHistory(KingOfCourtCourt court, List<PlayerPadel> players,
            Map<KingOfCourtPairingEngine.PartnershipKey, KingOfCourtPairingEngine.PartnershipStats> partnershipHistory,
            int justCompletedRoundNumber) {
        if (players.size() != 4) {
            log.warn("Court {} has {} players, expected 4", court.getCourtNumber(), players.size());
            return;
        }

        List<Long> playerIds = players.stream().map(PlayerPadel::getId).toList();
        List<List<Long>> selectedTeamIds = KingOfCourtPairingEngine.selectBestTeams(
                playerIds, partnershipHistory, justCompletedRoundNumber, new Random());

        Map<Long, PlayerPadel> playersById = players.stream()
                .collect(Collectors.toMap(PlayerPadel::getId, Function.identity()));

        CourtTeam team1 = new CourtTeam();
        team1.setCourt(court);
        team1.setTeamNumber(1);
        team1.setPlayer1(playersById.get(selectedTeamIds.get(0).get(0)));
        team1.setPlayer2(playersById.get(selectedTeamIds.get(0).get(1)));

        CourtTeam team2 = new CourtTeam();
        team2.setCourt(court);
        team2.setTeamNumber(2);
        team2.setPlayer1(playersById.get(selectedTeamIds.get(1).get(0)));
        team2.setPlayer2(playersById.get(selectedTeamIds.get(1).get(1)));

        court.setTeams(List.of(team1, team2));
    }

    /**
     * Строит историю партнёрств по всем фактически сыгранным кортам турнира (включая
     * калибровочные раунды) — только корты с введённым результатом.
     */
    private Map<KingOfCourtPairingEngine.PartnershipKey, KingOfCourtPairingEngine.PartnershipStats> buildPartnershipHistory(
            TournamentKingOfCourt kingTournament) {
        List<KingOfCourtPairingEngine.PlayedCourt> playedCourts = roundRepository
                .findByTournamentKingOrderByRoundNumberAsc(kingTournament).stream()
                .flatMap(round -> round.getCourts().stream()
                        .filter(court -> court.getResult() != null)
                        .map(court -> toPlayedCourt(round.getRoundNumber(), court)))
                .toList();
        return KingOfCourtPairingEngine.buildPartnershipHistory(playedCourts);
    }

    private KingOfCourtPairingEngine.PlayedCourt toPlayedCourt(int roundNumber, KingOfCourtCourt court) {
        KingOfCourtMatchResult result = court.getResult();
        return new KingOfCourtPairingEngine.PlayedCourt(roundNumber,
                result.getWinners().stream().map(PlayerPadel::getId).toList(),
                result.getLosers().stream().map(PlayerPadel::getId).toList());
    }

    /**
     * Сохранение результата матча
     */
    @ConductChange(value = ConductAction.RESULT, subject = ConductSubject.KING_ROUND)
    public void saveMatchResult(Long roundId, Integer courtNumber,
                                List<Long> winnerIds, List<Long> loserIds,
                                Integer winnersScore, Integer losersScore, boolean assignedPairRequired) {
        log.info("Saving result for round: {}, court: {}", roundId, courtNumber);

        KingOfCourtRound round = roundRepository.findById(roundId)
                .orElseThrow(() -> new ResourceNotFoundException("Round not found with ID: " + roundId));

        KingOfCourtCourt court = courtRepository.findByRoundAndCourtNumber(round, courtNumber)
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

        // Получаем игроков
        PlayerPadel winner1 = playerRepository.findById(winnerIds.get(0))
                .orElseThrow(() -> new ResourceNotFoundException("Player not found"));
        PlayerPadel winner2 = playerRepository.findById(winnerIds.get(1))
                .orElseThrow(() -> new ResourceNotFoundException("Player not found"));
        PlayerPadel loser1 = playerRepository.findById(loserIds.get(0))
                .orElseThrow(() -> new ResourceNotFoundException("Player not found"));
        PlayerPadel loser2 = playerRepository.findById(loserIds.get(1))
                .orElseThrow(() -> new ResourceNotFoundException("Player not found"));

        // Создаем результат
        KingOfCourtMatchResult result = new KingOfCourtMatchResult();
        result.setCourt(court);
        result.setWinner1(winner1);
        result.setWinner2(winner2);
        result.setLoser1(loser1);
        result.setLoser2(loser2);
        result.setWinnersScore(winnersScore);
        result.setLosersScore(losersScore);

        court.setResult(result);
        courtRepository.save(court);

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
    private void updatePlayerStats(TournamentKingOfCourt kingTournament,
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
            KingOfCourtPlayerStats stats = statsRepository
                    .findByTournamentKingAndPlayer(kingTournament, playerRepository.getReferenceById(winnerId))
                    .orElseThrow(() -> new ResourceNotFoundException("Player stats not found"));

            stats.setTotalPoints(stats.getTotalPoints() + winnersScore + bonusWin);
            stats.setBonusPoints(stats.getBonusPoints() + bonusWin);
            stats.setGamesPlayed(stats.getGamesPlayed() + 1);
            stats.setWins(stats.getWins() + 1);

            statsRepository.save(stats);
        }

        // Обновляем проигравших
        for (Long loserId : loserIds) {
            KingOfCourtPlayerStats stats = statsRepository
                    .findByTournamentKingAndPlayer(kingTournament, playerRepository.getReferenceById(loserId))
                    .orElseThrow(() -> new ResourceNotFoundException("Player stats not found"));

            stats.setTotalPoints(stats.getTotalPoints() + losersScore + bonusLose);
            stats.setBonusPoints(stats.getBonusPoints() + bonusLose);
            stats.setGamesPlayed(stats.getGamesPlayed() + 1);
            stats.setLosses(stats.getLosses() + 1);

            statsRepository.save(stats);
        }
    }

    /**
     * Проверка и завершение раунда
     */
    private void checkAndCompleteRound(KingOfCourtRound round) {
        boolean allResultsIn = courtRepository.allResultsEntered(round.getId());
        log.info("Checking round {} completion: allResultsIn={}, round completed={}",
                round.getRoundNumber(), allResultsIn, round.getIsCompleted());

        if (allResultsIn && !round.getIsCompleted()) {
            round.setIsCompleted(true);
            round.setCompletedAt(LocalDateTime.now());
            roundRepository.save(round);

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

        TournamentKingOfCourt kingTournament = kingRepository.findById(kingTournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("King tournament not found"));

        // Проверяем, не завершен ли турнир
        if (kingTournament.getIsFinished()) {
            throw new InvalidStateException("Cannot proceed to next round: tournament is finished");
        }

        // Получаем все раунды
        List<KingOfCourtRound> rounds = roundRepository.findByTournamentKingOrderByRoundNumberAsc(kingTournament);

        if (rounds.isEmpty()) {
            throw new InvalidStateException("No rounds found for this tournament");
        }

        // Получаем последний раунд
        KingOfCourtRound lastRound = rounds.get(rounds.size() - 1);

        // Legacy rollbacks could leave a fully scored round marked incomplete.
        if (!courtRepository.allResultsEntered(lastRound.getId())) {
            throw new InvalidStateException("Cannot proceed to next round: not all results are entered");
        }

        checkAndCompleteRound(lastRound);

        // Получаем ВСЕХ игроков турнира
        List<PlayerPadel> allPlayers = statsRepository.findPlayersByTournamentKing(kingTournamentId);
        log.info("Total players in tournament: {}", allPlayers.size());

        // Проверяем, что количество игроков кратно 4
        if (allPlayers.size() % 4 != 0) {
            throw new InvalidStateException("Number of players must be multiple of 4. Current: " + allPlayers.size());
        }

        // Создаем следующий раунд
        KingOfCourtRound newRound = createNextRound(kingTournament, lastRound, allPlayers);

        // Обновляем номер текущего раунда в турнире
        kingTournament.setCurrentRound(kingTournament.getCurrentRound() + 1);
        kingRepository.save(kingTournament);

        // Отправляем уведомление о новом раунде
        webSocketService.notifyNextRoundStarted(kingTournamentId, kingTournament.getCurrentRound());

        // Отправляем обновленное состояние (ВАЖНО: после создания нового раунда)
        KingOfCourtStateDTO stateDTO = getCurrentState(kingTournamentId);
        webSocketService.notifyTournamentStateUpdated(kingTournamentId, stateDTO);

        log.info("Next round created. New round number: {}, players count: {}",
                kingTournament.getCurrentRound(), allPlayers.size());
    }

    /**
     * Создание следующего раунда со ВСЕМИ игроками
     */
    private KingOfCourtRound createNextRound(TournamentKingOfCourt kingTournament,
                                             KingOfCourtRound currentRound,
                                             List<PlayerPadel> allPlayers) {
        log.info("Creating next round with all {} players", allPlayers.size());

        // Определяем реальное количество кортов
        int requiredCourts = allPlayers.size() / 4;
        log.info("Required courts: {}", requiredCourts);

        // Собираем историю партнёрств за весь турнир, чтобы выбрать наименее повторяющийся состав команд
        Map<KingOfCourtPairingEngine.PartnershipKey, KingOfCourtPairingEngine.PartnershipStats> partnershipHistory =
                buildPartnershipHistory(kingTournament);

        // Определяем новое распределение по кортам на основе результатов
        Map<Integer, List<PlayerPadel>> courtAssignments = calculateCourtAssignments(
                kingTournament, currentRound, allPlayers);

        // Создаем новый раунд
        KingOfCourtRound nextRound = new KingOfCourtRound();
        nextRound.setTournamentKing(kingTournament);
        nextRound.setRoundNumber(kingTournament.getCurrentRound() + 1);
        nextRound.setIsCompleted(false);
        nextRound.setCreatedAt(LocalDateTime.now());

        KingOfCourtRound savedRound = roundRepository.save(nextRound);
        log.info("Created new round entity with ID: {}, number: {}", savedRound.getId(), savedRound.getRoundNumber());

        // Создаем корты с новыми командами (только нужное количество)
        int courtsCreated = 0;
        for (int courtNum = 1; courtNum <= requiredCourts; courtNum++) {
            List<PlayerPadel> courtPlayers = courtAssignments.get(courtNum);

            if (courtPlayers != null && !courtPlayers.isEmpty()) {
                // Убеждаемся, что на корте ровно 4 игрока
                if (courtPlayers.size() != 4) {
                    log.error("Court {} has {} players, expected 4!", courtNum, courtPlayers.size());
                    throw new InvalidStateException("Invalid number of players on court " + courtNum);
                }

                KingOfCourtCourt court = new KingOfCourtCourt();
                court.setRound(savedRound);
                court.setCourtNumber(courtNum);
                court.setPlayers(new ArrayList<>(courtPlayers));

                // Создаем команды, выбирая вариант с наименьшим количеством повторов по истории турнира
                createTeamsByPartnershipHistory(court, courtPlayers, partnershipHistory, currentRound.getRoundNumber());

                courtRepository.save(court);
                savedRound.getCourts().add(court);
                courtsCreated++;

                log.info("Court {} created with players: {}", courtNum,
                        courtPlayers.stream().map(p -> p.getId().toString()).collect(Collectors.joining(", ")));
            }
        }

        log.info("Created {} courts for round {}", courtsCreated, savedRound.getRoundNumber());

        kingTournament.getRounds().add(savedRound);
        kingRepository.save(kingTournament);

        return savedRound;
    }

    /**
     * Расчет распределения по кортам на следующий раунд
     */
    private Map<Integer, List<PlayerPadel>> calculateCourtAssignments(
            TournamentKingOfCourt kingTournament,
            KingOfCourtRound currentRound,
            List<PlayerPadel> allPlayers) {

        // Определяем реальное количество кортов, которое нужно заполнить
        int requiredCourts = allPlayers.size() / 4;
        log.info("Required courts based on {} players: {}", allPlayers.size(), requiredCourts);

        // Инициализируем списки только для нужного количества кортов
        Map<Integer, List<PlayerPadel>> assignments = new HashMap<>();
        for (int i = 1; i <= requiredCourts; i++) {
            assignments.put(i, new ArrayList<>());
        }

        // Распределяем игроков на основе результатов
        for (KingOfCourtCourt court : currentRound.getCourts()) {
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
        if (totalAssigned != allPlayers.size()) {
            log.error("Player count mismatch! Assigned: {}, Expected: {}", totalAssigned, allPlayers.size());

            // Дополнительная диагностика
            for (Map.Entry<Integer, List<PlayerPadel>> entry : assignments.entrySet()) {
                log.error("Court {}: {} players", entry.getKey(), entry.getValue().size());
            }

            throw new InvalidStateException("Failed to assign all players to courts");
        }

        // Проверяем, что на каждом корте по 4 игрока
        for (int courtNum = 1; courtNum <= requiredCourts; courtNum++) {
            List<PlayerPadel> courtPlayers = assignments.get(courtNum);
            if (courtPlayers.size() != 4) {
                log.error("Court {} has {} players, expected 4!", courtNum, courtPlayers.size());
                log.error("Players on court {}: {}", courtNum,
                        courtPlayers.stream().map(p -> p.getId().toString()).collect(Collectors.joining(", ")));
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
        TournamentKingOfCourt king = kingRepository.findById(kingTournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("King tournament not found"));

        // Получаем текущий раунд (последний созданный)
        List<KingOfCourtRound> rounds = roundRepository.findByTournamentKingOrderByRoundNumberAsc(king);
        KingOfCourtRound currentRound = rounds.isEmpty() ? null : rounds.get(rounds.size() - 1);

        KingOfCourtStateDTO state = kingOfCourtMapper.toStateDTO(king, currentRound);

        // Получаем рейтинг
        state.setRanking(getRanking(kingTournamentId));

        List<MatchHistoryDTO> history = new ArrayList<>();
        for (KingOfCourtRound round : rounds) {
            for (KingOfCourtCourt court : round.getCourts()) {
                if (court.getResult() != null) {
                    history.add(kingOfCourtMapper.toMatchHistoryDTO(court.getResult()));
                }
            }
        }
        history.sort((a, b) -> b.getRound().compareTo(a.getRound()));
        state.setHistory(history);

        // Получаем информацию о текущем раунде (корты)
        if (currentRound != null) {
            List<CourtDTO> courtDTOs = new ArrayList<>();
            for (KingOfCourtCourt court : currentRound.getCourts()) {
                CourtDTO courtDTO = kingOfCourtMapper.toCourtDTO(court);
                courtDTOs.add(courtDTO);
            }
            state.setCourts(courtDTOs);

            boolean allResultsIn = courtRepository.allResultsEntered(currentRound.getId());
            state.setAllResultsIn(allResultsIn);
            log.info("Current round {} allResultsIn: {}, courts count: {}",
                    currentRound.getRoundNumber(), allResultsIn, courtDTOs.size());
        } else {
            state.setAllResultsIn(false);
            state.setCourts(new ArrayList<>());
        }

        return state;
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
        List<PlayerStatsDTO> ranking = mapPlayerStats(kingTournamentId, statsRepository.findRanking(kingTournamentId))
                .stream().sorted(Comparator.comparingLong(PlayerStatsDTO::getTotalPoints).reversed()).toList();
        for (int i = 0; i < ranking.size(); i++) {
            ranking.get(i).setRank(i + 1);
        }
        return ranking;
    }

    private List<PlayerStatsDTO> mapPlayerStats(Long kingId, List<KingOfCourtPlayerStats> stats) {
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
        TournamentKingOfCourt king = kingRepository.findById(kingTournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("King tournament not found"));

        if (king.getIsFinished()) {
            return;
        }
        KingOfCourtRound current = roundRepository.findByTournamentKingOrderByRoundNumberAsc(king).stream()
                .filter(round -> round.getRoundNumber().equals(king.getCurrentRound()))
                .findFirst().orElseThrow(() -> new InvalidStateException("No current round"));
        if (!courtRepository.allResultsEntered(current.getId())) {
            throw new InvalidStateException("Not all results are entered");
        }
        checkAndCompleteRound(current);
        king.setIsActive(false);
        king.setIsFinished(true);
        king.setFinishedAt(LocalDateTime.now());

        kingRepository.save(king);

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

        TournamentKingOfCourt king = kingRepository.findById(kingId)
                .orElseThrow(() -> new ResourceNotFoundException("King tournament not found"));

        Long tournamentId = king.getTournament().getId();

        // 1. Удаляем статистику игроков
        List<KingOfCourtPlayerStats> allStats = statsRepository.findAllByTournamentKingId(kingId);
        statsRepository.deleteAll(allStats);
        statsRepository.flush();

        // 2. Удаляем все раунды по одному — как в rollback (каскад на корты, команды и результаты)
        List<KingOfCourtRound> allRounds = new ArrayList<>(
                roundRepository.findByTournamentKingOrderByRoundNumberAsc(king));
        for (KingOfCourtRound round : allRounds) {
            king.getRounds().remove(round);
            roundRepository.delete(round);
        }
        roundRepository.flush();

        // 3. Возвращаем статус турнира в "открытая регистрация"
        Tournament tournament = king.getTournament();
        tournament.setEstado(TournamentStatus.REGISTRO_ABIERTO);
        tournamentRepository.save(tournament);

        // 4. Удаляем сам King of Court экземпляр
        kingRepository.delete(king);

        log.info("King of Court {} reset: tournament {} returned to REGISTRO_ABIERTO", kingId, tournamentId);
        return tournamentId;
    }

    /**
     * Обновление YouTube ссылки
     */
    public void updateYoutubeLink(Long kingTournamentId, String youtubeLink) {
        TournamentKingOfCourt king = kingRepository.findById(kingTournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("King tournament not found"));

        king.setYoutubeLink(youtubeLink);
        kingRepository.save(king);

        // Отправляем обновленное состояние
        KingOfCourtStateDTO stateDTO = getCurrentState(kingTournamentId);
        webSocketService.notifyTournamentStateUpdated(kingTournamentId, stateDTO);

        log.info("YouTube link updated for tournament: {}", kingTournamentId);
    }

    /**
     * Получение истории игр игрока
     */
    public List<MatchHistoryDTO> getPlayerMatchHistory(Long kingTournamentId, Long playerId) {
        TournamentKingOfCourt king = kingRepository.findById(kingTournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("King tournament not found"));

        List<MatchHistoryDTO> playerMatches = new ArrayList<>();

        for (KingOfCourtRound round : king.getRounds()) {
            for (KingOfCourtCourt court : round.getCourts()) {
                if (court.getResult() != null) {
                    boolean playerInMatch = court.getResult().getWinners().stream()
                            .anyMatch(p -> p.getId().equals(playerId)) ||
                            court.getResult().getLosers().stream()
                                    .anyMatch(p -> p.getId().equals(playerId));

                    if (playerInMatch) {
                        playerMatches.add(kingOfCourtMapper.toMatchHistoryDTO(court.getResult()));
                    }
                }
            }
        }

        playerMatches.sort((a, b) -> b.getRound().compareTo(a.getRound()));
        return playerMatches;
    }

    /**
     * Обновление результата матча
     */
    @Transactional
    @ConductChange(value = ConductAction.RESULT, subject = ConductSubject.KING_RESULT)
    public void updateMatchResult(Long resultId, Integer courtNumber,
                                  List<Long> winnerIds, List<Long> loserIds,
                                  Integer winnersScore, Integer losersScore, boolean assignedPairRequired) {
        updateResult(resultId, courtNumber, winnerIds, loserIds, winnersScore, losersScore, assignedPairRequired, false);
    }

    public void correctFinishedScore(Long resultId, Integer winnersScore, Integer losersScore, Owner owner) {
        var result = matchResultRepository.findById(resultId)
                .orElseThrow(() -> new ResourceNotFoundException("Result not found"));
        var tournament = result.getCourt().getRound().getTournamentKing().getTournament();
        tournamentAccessService.assertCanManage(owner, tournament.accessContext());
        if (tournament.getEstado() != TournamentStatus.FINALIZADO) {
            throw new InvalidStateException("finished.results.unavailable");
        }
        updateResult(resultId, result.getCourt().getCourtNumber(),
                result.getWinners().stream().map(PlayerPadel::getId).toList(),
                result.getLosers().stream().map(PlayerPadel::getId).toList(),
                winnersScore, losersScore, false, true);
    }

    private void updateResult(Long resultId, Integer courtNumber, List<Long> winnerIds, List<Long> loserIds,
                              Integer winnersScore, Integer losersScore, boolean assignedPairRequired, boolean finishedResults) {

        // Находим существующий результат
        KingOfCourtMatchResult existingResult = matchResultRepository.findById(resultId)
                .orElseThrow(() -> new ResourceNotFoundException("Result not found with id: " + resultId));

        KingOfCourtCourt court = existingResult.getCourt();
        KingOfCourtRound round = court.getRound();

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

        // Получаем игроков
        PlayerPadel winner1 = playerRepository.findById(winnerIds.get(0))
                .orElseThrow(() -> new ResourceNotFoundException("Player not found"));
        PlayerPadel winner2 = playerRepository.findById(winnerIds.get(1))
                .orElseThrow(() -> new ResourceNotFoundException("Player not found"));
        PlayerPadel loser1 = playerRepository.findById(loserIds.get(0))
                .orElseThrow(() -> new ResourceNotFoundException("Player not found"));
        PlayerPadel loser2 = playerRepository.findById(loserIds.get(1))
                .orElseThrow(() -> new ResourceNotFoundException("Player not found"));

        // Обновляем результат
        existingResult.setWinner1(winner1);
        existingResult.setWinner2(winner2);
        existingResult.setLoser1(loser1);
        existingResult.setLoser2(loser2);
        existingResult.setWinnersScore(winnersScore);
        existingResult.setLosersScore(losersScore);

        matchResultRepository.save(existingResult);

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

        log.info("Match result updated successfully with id: {}", resultId);
    }

    /**
     * Отмена старых очков перед обновлением
     */
    private void revertPlayerStats(TournamentKingOfCourt kingTournament,
                                   KingOfCourtMatchResult result) {
        List<Long> winnerIds = List.of(result.getWinner1().getId(), result.getWinner2().getId());
        List<Long> loserIds = List.of(result.getLoser1().getId(), result.getLoser2().getId());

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
            KingOfCourtPlayerStats stats = statsRepository
                    .findByTournamentKingAndPlayer(kingTournament,
                            playerRepository.getReferenceById(winnerId))
                    .orElseThrow(() -> new ResourceNotFoundException("Player stats not found for winner: " + winnerId));

            stats.setTotalPoints(stats.getTotalPoints() - result.getWinnersScore() - bonusWin);
            stats.setBonusPoints(stats.getBonusPoints() - bonusWin);
            stats.setGamesPlayed(stats.getGamesPlayed() - 1);
            stats.setWins(stats.getWins() - 1);

            statsRepository.save(stats);
        }

        // Отнимаем очки у проигравших
        for (Long loserId : loserIds) {
            KingOfCourtPlayerStats stats = statsRepository
                    .findByTournamentKingAndPlayer(kingTournament,
                            playerRepository.getReferenceById(loserId))
                    .orElseThrow(() -> new ResourceNotFoundException("Player stats not found for loser: " + loserId));

            stats.setTotalPoints(stats.getTotalPoints() - result.getLosersScore() - bonusLose);
            stats.setBonusPoints(stats.getBonusPoints() - bonusLose);
            stats.setGamesPlayed(stats.getGamesPlayed() - 1);
            stats.setLosses(stats.getLosses() - 1);

            statsRepository.save(stats);
        }
    }

    /**
     * Получение статистики игроков в виде DTO
     */
    public List<PlayerStatsDTO> getPlayerStats(Long kingTournamentId) {
        return mapPlayerStats(kingTournamentId, statsRepository.findAllByTournamentKingId(kingTournamentId));
    }

    /**
     * Получение сырой статистики для отладки
     */
    public List<Object[]> getRawPlayerStats(Long kingTournamentId) {
        return statsRepository.findRawStats(kingTournamentId);
    }

    @ConductChange(value = ConductAction.RESET_ROUND, subject = ConductSubject.KING_ROUND)
    public void resetRound(Long roundId) {
        KingOfCourtRound round = roundRepository.findById(roundId)
                .orElseThrow(() -> new ResourceNotFoundException("Round not found"));
        requireCurrentRound(round);

        for (KingOfCourtCourt court : round.getCourts()) {
            KingOfCourtMatchResult result = court.getResult();
            if (result != null) {
                revertPlayerStats(round.getTournamentKing(), result);
                court.setResult(null);
                matchResultRepository.delete(result);
            }
        }
        round.setIsCompleted(false);
        round.setCompletedAt(null);
        matchResultRepository.flush();

        Long kingId = round.getTournamentKing().getId();
        KingOfCourtStateDTO state = getCurrentState(kingId);
        webSocketService.notifyTournamentStateUpdated(kingId, state);
    }

    private void requireCurrentRound(KingOfCourtRound round) {
        TournamentKingOfCourt king = round.getTournamentKing();
        if (king.getIsFinished() || !round.getRoundNumber().equals(king.getCurrentRound())) {
            throw new InvalidStateException("This action requires the current round of an active tournament");
        }
    }

    private void validateCourtPlayers(KingOfCourtCourt court, List<Long> winners, List<Long> losers,
                                      boolean assignedPairRequired) {
        if (winners.size() != 2 || losers.size() != 2) {
            throw new InvalidStateException("koc.admin.error_match_players");
        }
        if (Objects.equals(winners.get(0), winners.get(1))) {
            throw new InvalidStateException("koc.admin.error_same_winners");
        }
        Set<Long> submitted = new HashSet<>(winners);
        submitted.addAll(losers);
        Set<Long> assigned = court.getPlayers().stream().map(PlayerPadel::getId).collect(Collectors.toSet());
        if (submitted.size() != 4 || !submitted.equals(assigned)) {
            throw new InvalidStateException("koc.admin.error_match_players");
        }
        if (assignedPairRequired && court.getTeams().stream().noneMatch(team -> isAssignedPair(team, winners))) {
            throw new InvalidStateException("koc.admin.error_assigned_pair");
        }
    }

    private boolean isAssignedPair(CourtTeam team, List<Long> winners) {
        return team.getPlayer1() != null && team.getPlayer2() != null
                && !Objects.equals(team.getPlayer1().getId(), team.getPlayer2().getId())
                && winners.contains(team.getPlayer1().getId()) && winners.contains(team.getPlayer2().getId());
    }

    private boolean matchesResult(KingOfCourtMatchResult result, List<Long> winners, Integer winnerScore, Integer loserScore) {
        return sameWinners(result, winners) && winnerScore.equals(result.getWinnersScore())
                && loserScore.equals(result.getLosersScore());
    }

    private boolean sameWinners(KingOfCourtMatchResult result, List<Long> winners) {
        return winners.contains(result.getWinner1().getId()) && winners.contains(result.getWinner2().getId());
    }
}
