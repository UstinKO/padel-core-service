package com.padle.core.padelcoreservice.service.americano;

import com.padle.core.application.conduct.history.ConductSubject;
import com.padle.core.application.conduct.history.ConductAction;
import com.padle.core.application.roundrobin.RoundRobinFinishCancelled;
import com.padle.core.application.roundrobin.RoundRobinFinishCommand;
import com.padle.core.application.roundrobin.RoundRobinFinishIncomplete;
import com.padle.core.application.roundrobin.RoundRobinNotFound;
import com.padle.core.application.roundrobin.RoundRobinPositionCommand;
import com.padle.core.application.roundrobin.RoundRobinRankingQuery;
import com.padle.core.application.roundrobin.RoundRobinStorage;
import com.padle.core.application.roundrobin.RoundRobinStorage.Match;
import com.padle.core.application.roundrobin.RoundRobinStorage.Round;
import com.padle.core.application.roundrobin.RoundRobinStorage.Team;
import com.padle.core.application.conduct.americano.AmericanoConduct.PlayerName;
import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.application.registration.TournamentRegistrations;
import com.padle.core.application.registration.TournamentRegistrations.View;
import com.padle.core.padelcoreservice.dto.americano.AmericanoRoundDto;
import com.padle.core.padelcoreservice.dto.americano.AmericanoMatchDto;
import java.time.LocalDateTime;
import com.padle.core.padelcoreservice.mapper.americano.RoundRobinRankingMapper;

import com.padle.core.padelcoreservice.dto.americano.AmericanoTeamDto;
import com.padle.core.padelcoreservice.dto.americano.TeamAmericanoConfigDto;
import com.padle.core.padelcoreservice.dto.americano.TeamAmericanoRankingDto;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.application.conduct.americano.AmericanoPlayerStatus;
import com.padle.core.application.conduct.americano.AmericanoRoundStatus;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.application.conduct.americano.TournamentPhase;
import com.padle.core.application.conduct.americano.RoundRobinScoringMode;
import com.padle.core.padelcoreservice.service.conduct.ConductChange;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.service.TournamentAccessService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class TeamAmericanoService {

    private final TournamentAccessService tournamentAccessService;
    private final RoundRobinRankingQuery rankingQuery;
    private final RoundRobinPositionCommand positionCommand;
    private final RoundRobinFinishCommand finishCommand;
    private final RoundRobinRankingMapper rankingMapper;
    private final TournamentCardStore tournaments;
    private final TournamentRegistrations registrations;
    private final RoundRobinStorage storage;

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
    @ConductChange(ConductAction.START)
    public TeamAmericanoRankingDto initialize(Long tournamentId, TeamAmericanoConfigDto config) {
        log.info("Initializing Team Americano: tournamentId={}, courts={}, points={}",
                tournamentId, config.getCourts(), config.getPointsPerMatch());

        RoundRobinRules.validateConfig(config);
        TournamentCard tournament = tournaments.lock(tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament not found"));
        validateForInit(tournament);

        // Загружаем подтверждённые пары
        List<PairData> pairs = loadPairs(tournamentId);

        if (pairs.size() < 2) {
            throw new InvalidStateException(
                    "Se necesitan al menos 2 parejas confirmadas. Actuales: " + pairs.size());
        }

        log.info("Found {} confirmed pairs", pairs.size());

        List<Team> teams = prepareTeams(tournament, pairs);

        // Генерируем Round Robin расписание
        List<Round> rounds = generateRoundRobin(tournament, teams, config);

        // Сразу переводим все раунды и матчи в IN_PROGRESS
        for (Round round : rounds) {
            round.start(LocalDateTime.now());
            storage.saveRound(round);
            for (Match match : round.getMatches()) {
                match.setStatus(AmericanoRoundStatus.IN_PROGRESS);
                storage.saveResult(match);
            }
        }

        log.info("Team Americano initialized: {} teams, {} rounds",
                teams.size(), rounds.size());

        return buildRanking(tournament, teams, rounds);
    }

    private List<Team> prepareTeams(TournamentCard tournament, List<PairData> pairs) {
        var existing = storage.teams(tournament.id());
        if (!existing.isEmpty()) {
            boolean sameRoster = existing.size() == pairs.size() && pairs.stream().allMatch(pair ->
                    existing.stream().anyMatch(team -> team.getPlayer1().id().equals(pair.player1.id())
                            && Objects.equals(Optional.ofNullable(team.getPlayer2()).map(PlayerName::id),
                                    Optional.ofNullable(pair.player2).map(PlayerName::id))));
            if (!sameRoster) RoundRobinRules.fail("roster");
            return existing.stream().sorted(Comparator.comparing(Team::getTeamNumber)).toList();
        }
        return storage.addTeams(tournament.id(), java.util.stream.IntStream.range(0, pairs.size()).mapToObj(index -> {
            var pair = pairs.get(index);
            return Team.builder().tournamentId(tournament.id()).player1(pair.player1).player2(pair.player2)
                    .player2Name(pair.player2Name).player2Phone(pair.player2Phone).teamNumber(index + 1)
                    .currentPosition(0).status(AmericanoPlayerStatus.ACTIVE).build();
        }).toList());
    }

    /**
     * Генерирует превью Round Robin расписания без сохранения в БД.
     * Использует те же пары что и initialize() — из TournamentRegistration.
     */
    @Transactional(readOnly = true)
    public List<AmericanoRoundDto> previewRounds(
            Long tournamentId, TeamAmericanoConfigDto config) {

        log.info("Previewing Team Americano rounds: tournamentId={}", tournamentId);

        RoundRobinRules.validateConfig(config);
        getTournament(tournamentId);

        // Загружаем подтверждённые пары (та же логика что в initialize)

        List<PairData> pairs = loadPairs(tournamentId);

        if (pairs.size() < 2) {
            throw new InvalidStateException(
                    "Se necesitan al menos 2 parejas confirmadas. Actuales: " + pairs.size());
        }

        // Строим временные объекты Team без сохранения
        int teamNum = 1;
        List<Team> teams = new ArrayList<>();
        for (PairData pair : pairs) {
            Team team = Team.builder()
                    .tournamentId(tournamentId)
                    .player1(pair.player1)
                    .player2(pair.player2)
                    .player2Name(pair.player2Name)
                    .player2Phone(pair.player2Phone)
                    .teamNumber(teamNum++)
                    .build();
            teams.add(team);
        }

        // Генерируем Round Robin пары
        List<long[]> allPairs = circleMethodPairs(teams);
        List<List<long[]>> roundSlots = distributeIntoRounds(allPairs, teams.size(), config.getCourts());

        // Преобразуем в DTO без сохранения
        List<AmericanoRoundDto> result = new ArrayList<>();

        for (int r = 0; r < roundSlots.size(); r++) {
            List<long[]> slot = roundSlots.get(r);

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
                long[] pair = slot.get(c);
                Team t1 = teams.get((int) pair[0]);
                Team t2 = teams.get((int) pair[1]);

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

        log.info("Preview generated: {} rounds, {} total matches", result.size(), allPairs.size());
        return result;
    }

    // ═══════════════════════════════════════════════════════════════════════
    // ГЕНЕРАЦИЯ ROUND ROBIN
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Генерирует полное Round Robin расписание для T команд.
     *
     * Алгоритм «круговой» (circle method):
     *   - Фиксируем команду 0, вращаем остальные T-1 команд
     *   - Для чётного T: T-1 туров по T/2 матчей
     *   - Для нечётного T: T туров по (T-1)/2 матчей (одна команда в каждом туре получает bye)
     *
     * Матчи из туров раскладываем по раундам с учётом числа кортов.
     */
    private List<Round> generateRoundRobin(TournamentCard tournament,
                                                    List<Team> teams,
                                                    TeamAmericanoConfigDto config) {
        int T = teams.size();
        int courts = config.getCourts();
        int points = config.getScoringMode() == RoundRobinScoringMode.SETS ? 6 : config.getPointsPerMatch();

        // Генерируем все пары матчей через circle method
        List<long[]> allMatchPairs = circleMethodPairs(teams); // [team1Idx, team2Idx]

        log.info("Total matches to schedule: {} (T*(T-1)/2 = {})",
                allMatchPairs.size(), T * (T - 1) / 2);

        // Раскладываем по раундам: каждый раунд = до `courts` матчей
        // Ограничение: одна команда не может играть дважды в одном раунде
        List<List<long[]>> roundSlots = distributeIntoRounds(allMatchPairs, teams.size(), courts);

        // Создаём сущности
        List<Round> savedRounds = new ArrayList<>();

        for (int r = 0; r < roundSlots.size(); r++) {
            List<long[]> slot = roundSlots.get(r);

            Round round = Round.builder()
                    .tournamentId(tournament.id())
                    .roundNumber(r + 1)
                    .status(AmericanoRoundStatus.PENDING)
                    .pointsPerMatch(points)
                    .scoringMode(config.getScoringMode())

                    .courts(courts)
                    .note("Ronda " + (r + 1))
                    .build();

            Round savedRound = storage.addRound(round);

            List<Match> matches = new ArrayList<>();
            for (int c = 0; c < slot.size(); c++) {
                long[] pair = slot.get(c);
                Team t1 = teams.get((int) pair[0]);
                Team t2 = teams.get((int) pair[1]);

                Match match = Match.builder()
                        .round(savedRound)
                        .tournamentId(tournament.id())
                        .matchNumber(c + 1)
                        .team1Id(t1.getId()).team2Id(t2.getId())
                        .team1Player1(t1.getPlayer1())
                        .team1Player2(t1.getPlayer2())
                        .team2Player1(t2.getPlayer1())
                        .team2Player2(t2.getPlayer2())
                        .status(AmericanoRoundStatus.PENDING)
                        .courtNumber(c + 1)
                        .note("Equipo " + t1.getTeamNumber() + " vs Equipo " + t2.getTeamNumber())
                        .build();
                matches.add(match);
            }

            matches.forEach(storage::addMatch);
            savedRound.setMatches(matches);
            savedRounds.add(savedRound);
        }

        return savedRounds;
    }

    /**
     * Circle method: генерирует все уникальные пары [idxA, idxB] в оптимальном порядке
     * (каждый тур — максимально независимые матчи).
     */
    private List<long[]> circleMethodPairs(List<Team> teams) {
        int T = teams.size();
        List<long[]> result = new ArrayList<>();

        // Для чётного T: T-1 туров
        // Для нечётного T: добавляем "фантомную" команду (bye)
        int n = (T % 2 == 0) ? T : T + 1;
        int[] circle = new int[n];
        for (int i = 0; i < n; i++) circle[i] = i;

        int tours = n - 1;
        for (int tour = 0; tour < tours; tour++) {
            // В каждом туре формируем n/2 пар
            for (int i = 0; i < n / 2; i++) {
                int a = circle[i];
                int b = circle[n - 1 - i];
                // Пропускаем пары с фантомной командой (bye)
                if (a < T && b < T) {
                    result.add(new long[]{a, b});
                }
            }
            // Вращаем: фиксируем circle[0], вращаем остальные
            int last = circle[n - 1];
            System.arraycopy(circle, 1, circle, 2, n - 2);
            circle[1] = last;
        }

        return result;
    }

    /**
     * Распределяет матчи по раундам.
     * В каждом раунде — не более `courts` матчей,
     * и одна команда не может играть дважды в одном раунде.
     */
    private List<List<long[]>> distributeIntoRounds(List<long[]> allPairs,
                                                    int teamCount,
                                                    int courts) {
        List<List<long[]>> rounds = new ArrayList<>();
        List<long[]> remaining = new ArrayList<>(allPairs);

        while (!remaining.isEmpty()) {
            List<long[]> roundMatches = new ArrayList<>();
            Set<Long> busyTeams = new HashSet<>();

            Iterator<long[]> it = remaining.iterator();
            while (it.hasNext() && roundMatches.size() < courts) {
                long[] pair = it.next();
                long a = pair[0], b = pair[1];
                if (!busyTeams.contains(a) && !busyTeams.contains(b)) {
                    roundMatches.add(pair);
                    busyTeams.add(a);
                    busyTeams.add(b);
                    it.remove();
                }
            }

            if (!roundMatches.isEmpty()) {
                rounds.add(roundMatches);
            } else {
                // Защита от бесконечного цикла (не должна сработать)
                log.error("Could not schedule remaining {} pairs", remaining.size());
                break;
            }
        }

        log.info("Distributed into {} rounds", rounds.size());
        return rounds;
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

        Long tournamentId = match.getTournamentId();
        if (!isInitialized(tournamentId) || (match.getRound().getPhase() != null
                && !RoundRobinRules.additional(match))) RoundRobinRules.fail("format");
        RoundRobinRules.validateScore(match, team1Score, team2Score);

        if (match.isCompleted()) {
            if (Objects.equals(match.getTeam1Score(), team1Score) && Objects.equals(match.getTeam2Score(), team2Score)) {
                return match;
            }
            if (!RoundRobinRules.additional(match)) updateTeamStats(match, -1);
        }

        match.complete(team1Score, team2Score, LocalDateTime.now());
        storage.saveResult(match);

        // Применяем новый результат
        if (!RoundRobinRules.additional(match)) updateTeamStats(match, 1);

        // Автозавершение раунда
        tryAutoCompleteRound(match.getRound().getId());

        return match;
    }

    private void updateTeamStats(Match match, int direction) {
        updateTeamStats(match, match.getTeam1Player1(), match.getTeam1Score(), match.getTeam2Score(), direction);
        updateTeamStats(match, match.getTeam2Player1(), match.getTeam2Score(), match.getTeam1Score(), direction);
    }

    private void updateTeamStats(Match match, PlayerName player, int scored, int conceded, int direction) {
        if (player == null) {
            return;
        }
        storage.teamByPlayer(match.getTournamentId(), player.id()).ifPresent(team -> {
            RoundRobinRules.apply(team, scored, conceded, RoundRobinRules.mode(match.getRound()), direction);
            storage.saveStatistics(team);
        });
    }

    private void tryAutoCompleteRound(Long roundId) {
        storage.round(roundId)
                .filter(r -> r.getStatus() == AmericanoRoundStatus.IN_PROGRESS)
                .ifPresent(round -> {
                    long completed = storage.completedMatches(roundId);
                    if (completed == storage.totalMatches(roundId)) {
                        round.complete(LocalDateTime.now());
                        storage.saveRound(round);
                        updateTeamPositions(round.getTournamentId());
                        log.info("Round {} auto-completed", round.getRoundNumber());
                    }
                });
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

    /**
     * Загружает все пары турнира из TournamentRegistration.
     *
     * Структура в БД:
     *   - Главный игрок: is_double_registration=true, main_player_id=player_id, status=CONFIRMED
     *   - Партнёр (зарегистрирован): отдельная строка с тем же main_player_id, status=CONFIRMED
     *   - Партнёр (не зарегистрирован): только строка главного с partner_first_name/last_name,
     *     либо отдельная строка со статусом PARTNER_INVITED
     *
     * Возвращает список главных регистраций (mainPlayerId == player.id) с заполненным партнёром.
     */
    private List<PairData> loadPairs(Long tournamentId) {
        // Загружаем ВСЕ регистрации турнира (CONFIRMED + PARTNER_INVITED)
        Map<Long, List<View>> byMain = registrations.orderedRoster(tournamentId).stream()
                .filter(row -> Boolean.TRUE.equals(row.isDoubleRegistration()) && row.mainPlayerId() != null
                        && (row.status() == RegistrationStatus.CONFIRMED || row.status() == RegistrationStatus.PARTNER_INVITED))
                .collect(Collectors.groupingBy(View::mainPlayerId));
        List<PairData> pairs = new ArrayList<>();
        for (var entry : byMain.entrySet()) {
            var group = entry.getValue();
            group.stream().filter(row -> row.player().id().equals(entry.getKey())).findFirst()
                    .filter(row -> row.status() == RegistrationStatus.CONFIRMED)
                    .map(main -> pair(main, group)).ifPresent(pairs::add);
        }
        log.info("Загружено {} пар турнира {}", pairs.size(), tournamentId);
        return pairs;
    }

    private PairData pair(View main, List<View> group) {
        var partner = group.stream().filter(row -> !row.player().id().equals(main.player().id())).findFirst()
                .map(View::player).orElse(main.partner());
        return partner == null
                ? new PairData(PlayerName.from(main.player()), null, buildPartnerName(main), main.partnerPhone())
                : new PairData(PlayerName.from(main.player()), PlayerName.from(partner), null, null);
    }

    private record PairData(PlayerName player1, PlayerName player2, String player2Name, String player2Phone) {}

    private TournamentCard getTournament(Long tournamentId) {
        return tournaments.find(tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament not found: " + tournamentId));
    }

    private void validateForInit(TournamentCard tournament) {
        if (tournament.fields().tipo() != TournamentType.AMERICANO && tournament.fields().tipo() != TournamentType.AMERICANO_TEAMS) {
            throw new InvalidStateException("El torneo no es de tipo AMERICANO");
        }
        if (tournament.fields().modalidad() != Modalidad.DOBLES) {
            throw new InvalidStateException("Team Americano requiere modalidad DOBLES");
        }
        if (tournament.fields().estado() != TournamentStatus.CERRADO) {
            throw new InvalidStateException(
                    "El torneo debe estar en estado CERRADO para inicializarlo. Actual: "
                            + tournament.fields().estado());
        }
        if (!storage.rounds(tournament.id()).isEmpty()) {
            throw new InvalidStateException("El torneo ya fue inicializado");
        }
    }

    private String buildPartnerName(View reg) {
        String first = reg.partnerFirstName() != null ? reg.partnerFirstName() : "";
        String last  = reg.partnerLastName()  != null ? reg.partnerLastName()  : "";
        return (first + " " + last).trim();
    }

    private TeamAmericanoRankingDto buildRanking(TournamentCard tournament,
                                                 List<Team> teams,
                                                 List<Round> rounds) {
        return rankingMapper.toDto(rankingQuery.compose(storage.initializedRanking(tournament.id(), teams, rounds)));
    }
}
