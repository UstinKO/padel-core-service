package com.padle.core.padelcoreservice.service.americano;

import com.padle.core.application.conduct.americano.AmericanoConduct;
import com.padle.core.application.conduct.americano.AmericanoConduct.MatchState;
import com.padle.core.application.conduct.americano.AmericanoConduct.PlayerName;
import com.padle.core.application.conduct.americano.AmericanoConduct.PlayerState;
import com.padle.core.application.conduct.americano.AmericanoConduct.RoundState;
import com.padle.core.application.conduct.history.ConductSubject;
import com.padle.core.application.conduct.history.ConductAction;
import com.padle.core.application.conduct.americano.AmericanoPlayerStatus;
import com.padle.core.application.conduct.americano.AmericanoRoundStatus;

import com.padle.core.application.clubs.ClubDetails;
import com.padle.core.application.clubs.InternalClubReadPort;
import com.padle.core.padelcoreservice.util.AfterCommit;
import com.padle.core.padelcoreservice.annotation.Timed;
import com.padle.core.padelcoreservice.dto.TournamentRegistrationDto;
import com.padle.core.padelcoreservice.dto.americano.*;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.exception.TournamentRegistrationException;
import com.padle.core.padelcoreservice.mapper.americano.AmericanoMapper;
import com.padle.core.padelcoreservice.model.*;
import com.padle.core.padelcoreservice.model.enums.*;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.registration.TournamentRegistrations;
import com.padle.core.application.registration.TournamentRegistrations.Placement;
import com.padle.core.application.registration.TournamentRegistrations.View;
import com.padle.core.application.tournament.AmericanoFinalOrder;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.padelcoreservice.mapper.TournamentRegistrationMapper;
import com.padle.core.padelcoreservice.service.EmailService;
import com.padle.core.padelcoreservice.service.TournamentAccessService;
import com.padle.core.application.conduct.points.AdditionalPoints;
import com.padle.core.application.conduct.points.ScoreSheet;
import com.padle.core.padelcoreservice.service.conduct.ConductChange;
import com.padle.core.padelcoreservice.service.cancellation.RegistrationCancellationService;
import com.padle.core.padelcoreservice.service.cancellation.CancellationContext;
import com.padle.core.application.registration.CancellationHistory.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class AmericanoService {

    private final RegistrationCancellationService cancellations;
    private final TournamentCardStore tournaments;
    private final TournamentRegistrations registrations;
    private final AmericanoConduct conduct;
    private final InternalClubReadPort clubReads;
    private final AmericanoMapper americanoMapper;
    private final TournamentRegistrationMapper registrationMapper;
    private final PlayerProfiles profiles;
    private final EmailService emailService;
    private final TournamentAccessService tournamentAccessService;
    private final AdditionalPoints additionalPoints;

    // ═══════════════════════════════════════════════════════════════════════
    // РЕГИСТРАЦИЯ НА ТУРНИР
    // ═══════════════════════════════════════════════════════════════════════

    @Transactional
    public TournamentRegistrationDto registerForAmericano(Long tournamentId, Long playerId, Owner currentOwner) {
        log.info("Registering player {} for Americano tournament {}", playerId, tournamentId);

        TournamentCard tournament = requireTournament(tournamentId);

        tournamentAccessService.assertCanManage(currentOwner, tournament.accessContext());

        validateTournamentForRegistration(tournament);
        return registerPlayerInternal(tournamentId, playerId);
    }

    private void validateTournamentForRegistration(TournamentCard tournament) {
        if (tournament.fields().tipo() != TournamentType.AMERICANO) {
            throw new TournamentRegistrationException("Este no es un torneo de tipo Americano");
        }
        if (tournament.fields().modalidad() != Modalidad.INDIVIDUAL) {
            throw new TournamentRegistrationException(
                    "Los torneos Americano solo están disponibles en modalidad individual");
        }
        if (tournament.fields().estado() != TournamentStatus.REGISTRO_ABIERTO &&
                tournament.fields().estado() != TournamentStatus.PUBLICADO) {
            throw new TournamentRegistrationException(
                    "El registro para este torneo no está abierto");
        }
        if (tournament.fields().fechaInicio().isBefore(LocalDate.now())) {
            throw new TournamentRegistrationException("El torneo ya ha comenzado");
        }
    }

    private TournamentRegistrationDto registerPlayerInternal(Long tournamentId, Long playerId) {
        TournamentCard tournament = requireTournament(tournamentId);
        if (isInitialized(tournamentId)) {
            throw new TournamentRegistrationException(
                    "El torneo ya ha sido inicializado. No se pueden agregar más jugadores.");
        }
        Profile player = profiles.findById(playerId)
                .orElseThrow(() -> new ResourceNotFoundException("Jugador no encontrado"));

        return registrations.forPlayer(tournamentId, playerId)
                .map(existing -> reactivateRegistration(existing, tournament, player))
                .orElseGet(() -> registerPlayer(tournament, player));
    }

    private TournamentRegistrationDto registerPlayer(TournamentCard tournament, Profile player) {
        Placement placement = placement(tournament);
        View saved = registrations.register(tournament.id(), player.id(), placement, LocalDateTime.now());
        sendRegistrationNotification(player, tournament, placement.status(), placementPosition(placement));
        log.info("Player registered successfully with status: {}", placement.status());
        return registrationMapper.toDto(saved);
    }

    private TournamentRegistrationDto reactivateRegistration(View existing, TournamentCard tournament, Profile player) {
        if (Boolean.TRUE.equals(existing.isActive())) {
            throw new TournamentRegistrationException("Ya estás registrado en este torneo");
        }
        log.info("Reactivating cancelled registration id={}", existing.id());
        registrations.beginReactivation(existing.id(), LocalDateTime.now());

        Placement placement = placement(tournament);
        registrations.place(existing.id(), placement);
        sendRegistrationNotification(player, tournament, placement.status(), placementPosition(placement));
        return registrations.find(existing.id()).map(registrationMapper::toDto)
                .orElseThrow(() -> new ResourceNotFoundException("Registro no encontrado"));
    }

    private Placement placement(TournamentCard tournament) {
        long tournamentId = tournament.id();
        if (registrations.activeCount(tournamentId) < tournament.fields().cupoMax()) {
            return Placement.confirmed(registrations.confirmedCount(tournamentId) + 1);
        }
        return Placement.waiting(registrations.nextWaitlistPosition(tournamentId));
    }

    private static int placementPosition(Placement placement) {
        return placement.status() == RegistrationStatus.CONFIRMED ? placement.position() : placement.waitlistPosition();
    }

    // ═══════════════════════════════════════════════════════════════════════
    // ОТМЕНА РЕГИСТРАЦИИ
    // ═══════════════════════════════════════════════════════════════════════

    @Transactional
    public void cancelRegistration(Long tournamentId, Long playerId, String reason, Owner currentOwner) {
        log.info("Cancelling registration player={} tournament={}", playerId, tournamentId);
        TournamentCard tournament = tournaments.lock(tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament not found"));
        tournamentAccessService.assertCanManage(currentOwner, tournament.accessContext());

        View registration = registrations.forPlayer(tournamentId, playerId)
                .orElseThrow(() -> new ResourceNotFoundException("Registro no encontrado"));

        if (!Boolean.TRUE.equals(registration.isActive())) {
            return;
        }
        validateCancellation(tournament);
        if (Boolean.TRUE.equals(registration.isDoubleRegistration())) {
            throw new TournamentRegistrationException(
                    "Este es un registro de dobles. No válido para Americano");
        }

        cancellations.cancel(List.of(Candidate.from(registration)),
                cancellations.organizer(currentOwner, Scope.PARTICIPANT, reason), reason);
        sendRegistrationCancelledEmail(registration.player(), tournament, reason);

        if (registration.status() == RegistrationStatus.CONFIRMED) {
            processWaitlistAfterCancellation(tournamentId);
        }
    }

    private void validateCancellation(TournamentCard tournament) {
        var fields = tournament.fields();
        var deadline = TournamentCard.effectiveCancellationDeadline(
                fields.fechaInicio(), fields.horaInicio(), fields.deadlineCancelacion());
        if (!LocalDateTime.now().isBefore(deadline)) {
            throw new TournamentRegistrationException(
                    "No se puede cancelar la registración después de la fecha límite");
        }
        if (isInitialized(tournament.id())) {
            throw new TournamentRegistrationException(
                    "El torneo ya ha sido inicializado. No se puede cancelar la registración.");
        }
    }

    @Transactional
    protected void processWaitlistAfterCancellation(Long tournamentId) {
        TournamentCard tournament = requireTournament(tournamentId);
        int available = tournament.fields().cupoMax() - registrations.confirmedCount(tournamentId);
        if (available <= 0) {
            return;
        }

        registrations.waitlist(tournamentId).stream()
                .limit(available)
                .map(id -> registrations.find(id)
                        .orElseThrow(() -> new ResourceNotFoundException("Registro no encontrado")))
                .forEach(reg -> moveFromWaitlistToConfirmed(reg, tournament));
    }

    private void moveFromWaitlistToConfirmed(View registration, TournamentCard tournament) {
        int position = registrations.confirmedCount(tournament.id()) + 1;
        registrations.place(registration.id(), Placement.confirmed(position));
        sendConfirmationFromWaitlist(registration.player(), tournament);
    }

    // ═══════════════════════════════════════════════════════════════════════
    // ИНИЦИАЛИЗАЦИЯ ТУРНИРА
    // ═══════════════════════════════════════════════════════════════════════

    @Timed(
            name = "americano.initialize.time",
            description = "Time taken to initialize Americano tournament (generate players/rounds/matches)",
            tags = {"service=americano", "operation=initialize"}
    )
    @Transactional
    @ConductChange(ConductAction.START)
    public void initializeAmericanoTournament(Long tournamentId, AmericanoConfigDto config, Owner currentOwner) {
        log.info("Initializing Americano tournament={} config={}", tournamentId, config);

        TournamentCard tournament = requireTournament(tournamentId);

        tournamentAccessService.assertCanManage(currentOwner, tournament.accessContext());

        if (tournament.fields().tipo() != TournamentType.AMERICANO) {
            throw new InvalidStateException("Tournament is not Americano type");
        }
        if (tournament.fields().modalidad() != Modalidad.INDIVIDUAL) {
            throw new InvalidStateException("Americano tournaments are only available in individual mode");
        }
        if (conduct.initialized(tournamentId)) {
            throw new InvalidStateException("Tournament already initialized");
        }
        if (tournament.fields().estado() != TournamentStatus.CERRADO) {
            throw new InvalidStateException(
                    "Tournament must be in CERRADO status to initialize. Current: " + tournament.fields().estado());
        }

        List<Profile> confirmed = registrations.confirmedPlayers(tournamentId);

        int playerCount = confirmed.size();
        log.info("Found {} confirmed registrations", playerCount);

        if (playerCount < 4) {
            throw new InvalidStateException(
                    "Minimum 4 players required for Americano. Current: " + playerCount);
        }

        // Случайная жеребьёвка начальных позиций
        List<Profile> shuffled = new ArrayList<>(confirmed);
        Collections.shuffle(shuffled);

        List<PlayerState> americanoPlayers = IntStream.range(0, shuffled.size())
                .mapToObj(i -> PlayerState.builder()
                        .tournamentId(tournamentId)
                        .player(shuffled.get(i))
                        .initialPosition(i + 1)
                        .currentPosition(i + 1)
                        .build())
                .collect(Collectors.toList());

        conduct.addPlayers(americanoPlayers);

        // Генерируем раунды с выбором алгоритма
        AmericanoFormatType mode = config.getGenerationMode();
        GenerationResult result = generateRounds(tournamentId, config, mode);

        conduct.rounds(tournamentId).forEach(this::startRound);

        log.info("Americano tournament initialized: {} players, {} rounds, format={}",
                playerCount, config.getTotalRounds(), result.formatType());
    }

    // ═══════════════════════════════════════════════════════════════════════
    // ГЕНЕРАЦИЯ РАУНДОВ (Full / Flex / Auto)
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Точка входа: строит расписание через {@link AmericanoScheduleEngine}, проверяет его
     * {@link AmericanoScheduleValidator} и сохраняет раунды. Возвращает результат с типом формата.
     */
    @Transactional
    public GenerationResult generateRounds(Long tournamentId, AmericanoConfigDto config,
                                           AmericanoFormatType requestedMode) {

        requireTournament(tournamentId);
        List<PlayerState> players = conduct.activePlayers(tournamentId);

        int N = players.size();
        int courts = config.getCourts();
        int totalRounds = config.getTotalRounds();

        boolean perfectPossible = AmericanoScheduleEngine.isPerfectCycleAchievable(N, courts, totalRounds);
        if (requestedMode == AmericanoFormatType.FULL && !perfectPossible) {
            throw new InvalidStateException(String.format(
                    "Full Americano imposible para N=%d, courts=%d, rounds=%d", N, courts, totalRounds));
        }

        List<List<AmericanoScheduleEngine.MatchSlot>> slots =
                AmericanoScheduleEngine.generate(N, courts, totalRounds);
        validateGeneratedSchedule(N, courts, slots, perfectPossible);

        List<RoundState> rounds = persistRounds(tournamentId, players, slots, config);

        // ── Пост-проверка ───────────────────────────────────────────────────
        AmericanoFormatType verified = verifyFormat(rounds, N);
        int repeatCount = countPartnerRepeats(rounds);
        int maxByeDiff = calcMaxByeDifference(players);
        String message = buildFormatMessage(verified, repeatCount, maxByeDiff);

        log.info("Format verification: requested={}, verified={}, repeats={}, maxByeDiff={}",
                requestedMode, verified, repeatCount, maxByeDiff);

        return new GenerationResult(verified, repeatCount, maxByeDiff, message);
    }

    /**
     * Расписание, нарушающее обязательные условия валидатора, не подтверждается (бросает
     * исключение, а не сохраняется): неполный/некорректный раунд — всегда ошибка; повтор
     * партнёрской пары — ошибка и там, где он математически недостижим (значит баг генератора).
     */
    private void validateGeneratedSchedule(int n, int courts, List<List<AmericanoScheduleEngine.MatchSlot>> slots,
                                           boolean perfectPossible) {
        AmericanoScheduleValidator.ScheduleReport validation = AmericanoScheduleValidator.validate(n, courts, slots);
        if (!validation.hardViolations().isEmpty()) {
            throw new InvalidStateException(
                    "Расписание Americano некорректно: " + String.join("; ", validation.hardViolations()));
        }
        if (perfectPossible && validation.partnerRepeats() > 0) {
            throw new InvalidStateException(
                    "Внутренняя ошибка генератора Americano: обнаружен повтор партнёрской пары "
                            + "там, где это математически недостижимо");
        }
    }

    // ── Сохранение раундов в БД ──────────────────────────────────────────────

    /**
     * Преобразует раунды {@link AmericanoScheduleEngine.MatchSlot} в сущности и сохраняет.
     * Игроки, не попавшие в матчи раунда, получают bye (запись в PlayerState.byeCount).
     */
    private List<RoundState> persistRounds(Long tournamentId,
                                               List<PlayerState> players,
                                               List<List<AmericanoScheduleEngine.MatchSlot>> allRoundSlots,
                                               AmericanoConfigDto config) {
        List<RoundState> savedRounds = new ArrayList<>();

        for (int r = 0; r < allRoundSlots.size(); r++) {
            List<AmericanoScheduleEngine.MatchSlot> slots = allRoundSlots.get(r);
            int roundNumber = r + 1;

            RoundState round = RoundState.builder()
                    .tournamentId(tournamentId)
                    .roundNumber(roundNumber)
                    .status(AmericanoRoundStatus.PENDING)
                    .pointsPerMatch(config.getPointsPerMatch())
                    .isDoubles(true)
                    .courts(config.getCourts())
                    .note("Ronda " + roundNumber)
                    .build();

            RoundState savedRound = conduct.addRound(round);
            markByePlayers(players, slots, roundNumber);

            List<MatchState> matches = buildMatches(savedRound, players, slots);
            conduct.addMatches(savedRound.getId(), matches);
            savedRound.setMatches(matches);
            savedRounds.add(savedRound);
        }

        return savedRounds;
    }

    private void markByePlayers(List<PlayerState> players, List<AmericanoScheduleEngine.MatchSlot> slots,
                                int roundNumber) {
        Set<Integer> playingIndices = playingIndices(slots);
        IntStream.range(0, players.size())
                .filter(i -> !playingIndices.contains(i))
                .forEach(i -> {
                    PlayerState ap = players.get(i);
                    ap.setByeCount(ap.getByeCount() + 1);
                    ap.setLastByeRound(roundNumber);
                    conduct.savePlayer(ap);
                });
    }

    private Set<Integer> playingIndices(List<AmericanoScheduleEngine.MatchSlot> slots) {
        return slots.stream()
                .flatMap(s -> Stream.of(s.team1A(), s.team1B(), s.team2A(), s.team2B()))
                .collect(Collectors.toSet());
    }

    /**
     * Строит сущности матчей раунда из слотов движка — корт берётся из {@code slot.court()},
     * а не из порядкового номера матча (назначение корта — отдельный шаг движка).
     */
    private List<MatchState> buildMatches(RoundState round,
                                                     List<PlayerState> players,
                                                     List<AmericanoScheduleEngine.MatchSlot> slots) {
        return IntStream.range(0, slots.size())
                .mapToObj(i -> {
                    AmericanoScheduleEngine.MatchSlot slot = slots.get(i);
                    return MatchState.builder()
                            .roundId(round.getId())
                            .roundNumber(round.getRoundNumber())
                            .pointsPerMatch(round.getPointsPerMatch())
                            .tournamentId(round.getTournamentId())
                            .matchNumber(i + 1)
                            .team1Player1(PlayerName.from(players.get(slot.team1A()).getPlayer()))
                            .team1Player2(PlayerName.from(players.get(slot.team1B()).getPlayer()))
                            .team2Player1(PlayerName.from(players.get(slot.team2A()).getPlayer()))
                            .team2Player2(PlayerName.from(players.get(slot.team2B()).getPlayer()))
                            .isDoubles(true)
                            .status(AmericanoRoundStatus.PENDING)
                            .courtNumber(slot.court())
                            .build();
                })
                .toList();
    }

    // ── Пост-проверка формата ───────────────────────────────────────────────

    /**
     * Проверяет реальный результат генерации и присваивает FULL или FLEX.
     * FULL только если: каждая пара сыграла вместе ровно 1 раз, без пропусков и повторов.
     */
    private AmericanoFormatType verifyFormat(List<RoundState> rounds, int N) {
        Map<String, Integer> partnerPairCount = new HashMap<>();

        for (RoundState round : rounds) {
            for (MatchState match : round.getMatches()) {
                String key1 = pairKey(match.getTeam1Player1().id(), match.getTeam1Player2().id());
                String key2 = pairKey(match.getTeam2Player1().id(), match.getTeam2Player2().id());
                partnerPairCount.merge(key1, 1, Integer::sum);
                partnerPairCount.merge(key2, 1, Integer::sum);
            }
        }

        long pairsTotal = (long) N * (N - 1) / 2;
        long pairsGenerated = partnerPairCount.size();

        // Проверка А: покрыты все пары ровно 1 раз
        boolean allCoveredOnce = pairsGenerated == pairsTotal
                && partnerPairCount.values().stream().allMatch(c -> c == 1);

        return allCoveredOnce ? AmericanoFormatType.FULL : AmericanoFormatType.FLEX;
    }

    private int countPartnerRepeats(List<RoundState> rounds) {
        Map<String, Integer> pairCount = new HashMap<>();
        for (RoundState round : rounds) {
            for (MatchState match : round.getMatches()) {
                pairCount.merge(pairKey(match.getTeam1Player1().id(),
                        match.getTeam1Player2().id()), 1, Integer::sum);
                pairCount.merge(pairKey(match.getTeam2Player1().id(),
                        match.getTeam2Player2().id()), 1, Integer::sum);
            }
        }
        return (int) pairCount.values().stream().filter(c -> c > 1).count();
    }

    private int calcMaxByeDifference(List<PlayerState> players) {
        Map<Long, Integer> byeMap = new HashMap<>();
        for (PlayerState ap : players) {
            byeMap.put(ap.getPlayer().id(), ap.getByeCount());
        }
        if (byeMap.isEmpty()) return 0;
        int min = byeMap.values().stream().mapToInt(v -> v).min().orElse(0);
        int max = byeMap.values().stream().mapToInt(v -> v).max().orElse(0);
        return max - min;
    }

    private String buildFormatMessage(AmericanoFormatType type, int repeats, int maxByeDiff) {
        if (type == AmericanoFormatType.FULL) {
            return "Сгенерирован Full Americano: каждая пара игроков сыграла вместе ровно 1 раз";
        }
        StringBuilder sb = new StringBuilder("Сгенерирован Flex Americano");
        if (repeats > 0) sb.append(": ").append(repeats).append(" повтор(а/ов) партнёров");
        if (maxByeDiff > 0) sb.append(", max разница bye = ").append(maxByeDiff);
        return sb.toString();
    }

    // ═══════════════════════════════════════════════════════════════════════
    // ПРЕДПРОСМОТР РАУНДОВ (без сохранения в БД)
    // ═══════════════════════════════════════════════════════════════════════

    @Transactional(readOnly = true)
    public List<AmericanoRoundDto> previewRounds(Long tournamentId, AmericanoConfigDto config, Owner currentOwner) {
        log.info("Previewing rounds tournament={} config={}", tournamentId, config);

        TournamentCard tournament = requireTournament(tournamentId);

        tournamentAccessService.assertCanManage(currentOwner, tournament.accessContext());

        List<PlayerState> players = conduct.activePlayers(tournamentId);

        if (players.isEmpty()) {
            // Турнир ещё не инициализирован — строим preview из регистраций
            players = registrations.confirmedPlayers(tournamentId).stream()
                    .map(player -> PlayerState.builder()
                            .tournamentId(tournamentId)
                            .player(player)
                            .initialPosition(0)
                            .currentPosition(0)
                            .status(AmericanoPlayerStatus.ACTIVE)
                            .byeCount(0)
                            .build())
                    .collect(Collectors.toList());
        }

        if (players.size() < 4) {
            throw new InvalidStateException("Minimum 4 players required for preview");
        }

        int N = players.size();
        int courts = config.getCourts();
        int totalRounds = config.getTotalRounds();

        List<List<AmericanoScheduleEngine.MatchSlot>> allRoundSlots =
                AmericanoScheduleEngine.generate(N, courts, totalRounds);

        List<PlayerState> finalPlayers = players;
        List<RoundState> previewRounds = IntStream.range(0, allRoundSlots.size())
                .mapToObj(r -> {
                    List<AmericanoScheduleEngine.MatchSlot> slots = allRoundSlots.get(r);
                    int roundNumber = r + 1;
                    RoundState round = RoundState.builder()
                            .tournamentId(tournamentId)
                            .roundNumber(roundNumber)
                            .status(AmericanoRoundStatus.PENDING)
                            .pointsPerMatch(config.getPointsPerMatch())
                            .isDoubles(true)
                            .courts(courts)
                            .note("Ronda " + roundNumber + " (preview)")
                            .build();
                    round.setMatches(buildMatches(round, finalPlayers, slots));
                    return round;
                })
                .toList();

        // Преобразуем в DTO и добавляем byePlayerNames
        return previewRounds.stream()
                .map(round -> {
                    AmericanoRoundDto dto = americanoMapper.toDto(round);

                    // Вычисляем ID игроков, участвующих в матчах этого раунда
                    Set<Long> playingIds = round.getMatches().stream()
                            .flatMap(m -> Stream.of(
                                    m.getTeam1Player1() != null ? m.getTeam1Player1().id() : null,
                                    m.getTeam1Player2() != null ? m.getTeam1Player2().id() : null,
                                    m.getTeam2Player1() != null ? m.getTeam2Player1().id() : null,
                                    m.getTeam2Player2() != null ? m.getTeam2Player2().id() : null
                            ))
                            .filter(Objects::nonNull)
                            .collect(Collectors.toSet());

                    // Игроки, не участвующие в матчах → bye
                    List<String> byeNames = finalPlayers.stream()
                            .filter(ap -> !playingIds.contains(ap.getPlayer().id()))
                            .map(ap -> ap.getPlayer().getNombreCompleto())
                            .collect(Collectors.toList());

                    dto.setByePlayerNames(byeNames);

                    log.debug("Раунд {}: играют {}, отдыхают {}",
                            round.getRoundNumber(), playingIds.size(), byeNames.size());

                    return dto;
                })
                .collect(Collectors.toList());
    }

    // ═══════════════════════════════════════════════════════════════════════
    // УПРАВЛЕНИЕ РАУНДАМИ
    // ═══════════════════════════════════════════════════════════════════════

    @Transactional
    @ConductChange(value = ConductAction.START_ROUND, subject = ConductSubject.AMERICANO_ROUND)
    public AmericanoRoundDto startRound(Long roundId, Owner currentOwner) {
        RoundState round = conduct.round(roundId)
                .orElseThrow(() -> new ResourceNotFoundException("Round not found"));

        tournamentAccessService.assertCanManage(currentOwner, requireTournament(round.getTournamentId()).accessContext());

        if (round.getStatus() != AmericanoRoundStatus.PENDING) {
            throw new InvalidStateException(
                    "Round cannot be started. Current status: " + round.getStatus());
        }

        startRound(round);
        return americanoMapper.toDto(round);
    }

    private void startRound(RoundState round) {
        round.start(LocalDateTime.now());
        round.getMatches().forEach(match -> {
            match.setStatus(AmericanoRoundStatus.IN_PROGRESS);
            conduct.saveMatch(match);
        });
        conduct.saveRound(round);
    }

    @Transactional
    @ConductChange(value = ConductAction.COMPLETE_ROUND, subject = ConductSubject.AMERICANO_ROUND)
    public AmericanoRoundDto completeRound(Long roundId, Owner currentOwner) {
        RoundState round = conduct.round(roundId)
                .orElseThrow(() -> new ResourceNotFoundException("Round not found"));

        tournamentAccessService.assertCanManage(currentOwner, requireTournament(round.getTournamentId()).accessContext());

        if (round.getStatus() != AmericanoRoundStatus.IN_PROGRESS) {
            throw new InvalidStateException(
                    "Round cannot be completed. Current status: " + round.getStatus());
        }

        int completed = conduct.completedMatchCount(roundId);
        if (completed < round.getMatches().size()) {
            throw new InvalidStateException(String.format(
                    "Cannot complete round. Only %d of %d matches are completed",
                    completed, round.getMatches().size()));
        }

        round.complete(LocalDateTime.now());
        conduct.saveRound(round);

        updateUniquePartnersOpponents(round.getTournamentId());
        updatePlayerPositions(round.getTournamentId());

        return americanoMapper.toDto(round);
    }

    // ═══════════════════════════════════════════════════════════════════════
    // УПРАВЛЕНИЕ МАТЧАМИ
    // ═══════════════════════════════════════════════════════════════════════

    @Transactional
    @ConductChange(value = ConductAction.RESULT, subject = ConductSubject.AMERICANO_RESULT)
    public AmericanoMatchDto submitMatchResult(AmericanoMatchResultDto resultDto, Owner currentOwner) {
        return saveResult(resultDto, currentOwner);
    }

    public AmericanoMatchDto correctFinishedScore(AmericanoMatchResultDto resultDto, Owner owner) {
        var match = conduct.match(resultDto.getMatchId())
                .orElseThrow(() -> new ResourceNotFoundException("Match not found"));
        var tournament = requireTournament(match.getTournamentId());
        tournamentAccessService.assertCanManage(owner, tournament.accessContext());
        if (tournament.fields().estado() != TournamentStatus.FINALIZADO) {
            throw new InvalidStateException("finished.results.unavailable");
        }
        return saveResult(resultDto, owner);
    }

    private AmericanoMatchDto saveResult(AmericanoMatchResultDto resultDto, Owner currentOwner) {

        MatchState match = conduct.match(resultDto.getMatchId())
                .orElseThrow(() -> new ResourceNotFoundException("Match not found"));

        tournamentAccessService.assertCanManage(currentOwner, requireTournament(match.getTournamentId()).accessContext());

        if (match.getStatus() == AmericanoRoundStatus.PENDING) {
            throw new InvalidStateException(
                    "Match is not started. Current status: " + match.getStatus());
        }

        int team1Score = resultDto.getTeam1Score();
        int team2Score = resultDto.getTeam2Score();
        int limit = match.getPointsPerMatch();

        // Сумма очков двух команд == лимит матча
        if (team1Score + team2Score != limit) {
            throw new InvalidStateException(String.format(
                    "Total points must equal %d. Current total: %d", limit, team1Score + team2Score));
        }

        if (match.isCompleted()) {
            if (Objects.equals(match.getTeam1Score(), team1Score) && Objects.equals(match.getTeam2Score(), team2Score)) {
                return americanoMapper.toDto(match);
            }
            revertAllPlayerStats(match);
        }

        match.complete(team1Score, team2Score, LocalDateTime.now());
        conduct.saveMatch(match);

        // Начисляем очки всем 4 игрокам
        applyAllPlayerStats(match);

        // Автозавершение раунда если все матчи сыграны
        tryAutoCompleteRound(match.getRoundId(), currentOwner);

        return americanoMapper.toDto(match);
    }

    /**
     * Начисляет результат матча всем 4 участникам.
     */
    private void applyAllPlayerStats(MatchState match) {
        Long tid = match.getTournamentId();
        int t1 = match.getTeam1Score();
        int t2 = match.getTeam2Score();

        // team1: оба игрока получают team1Score очков, соперник набрал team2Score
        applyPlayerStat(match.getTeam1Player1(), t1, t2, tid);
        applyPlayerStat(match.getTeam1Player2(), t1, t2, tid);
        // team2: оба игрока получают team2Score очков, соперник набрал team1Score
        applyPlayerStat(match.getTeam2Player1(), t2, t1, tid);
        applyPlayerStat(match.getTeam2Player2(), t2, t1, tid);
    }

    private void applyPlayerStat(PlayerName player, int scored, int conceded, Long tournamentId) {
        if (player == null) return;
        conduct.player(tournamentId, player.id())
                .ifPresent(ap -> {
                    ap.addResult(scored, conceded);
                    conduct.savePlayer(ap);
                });
    }

    /**
     * Откатывает статистику всех 4 игроков при редактировании результата.
     */
    private void revertAllPlayerStats(MatchState match) {
        Long tid = match.getTournamentId();
        int t1 = match.getTeam1Score();
        int t2 = match.getTeam2Score();

        revertPlayerStat(match.getTeam1Player1(), t1, t2, tid);
        revertPlayerStat(match.getTeam1Player2(), t1, t2, tid);
        revertPlayerStat(match.getTeam2Player1(), t2, t1, tid);
        revertPlayerStat(match.getTeam2Player2(), t2, t1, tid);
    }

    private void revertPlayerStat(PlayerName player, int scored, int conceded, Long tournamentId) {
        if (player == null) return;
        conduct.player(tournamentId, player.id())
                .ifPresent(ap -> {
                    ap.revertResult(scored, conceded);
                    conduct.savePlayer(ap);
                });
    }

    /**
     * Автоматически завершает раунд, если все матчи сыграны.
     * Защита от повторного вызова: проверяем статус раунда.
     */
    private void tryAutoCompleteRound(Long roundId, Owner currentOwner) {
        conduct.round(roundId)
                .filter(r -> r.getStatus() == AmericanoRoundStatus.IN_PROGRESS)
                .ifPresent(round -> {
                    int completed = conduct.completedMatchCount(roundId);
                    if (completed == round.getMatches().size()) {
                        completeRound(roundId, currentOwner);
                    }
                });
    }

    // ═══════════════════════════════════════════════════════════════════════
    // ОБНОВЛЕНИЕ СТАТИСТИКИ ИГРОКОВ
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Пересчитывает уникальных партнёров и соперников по всем сыгранным матчам.
     * Вызывается после завершения каждого раунда.
     */
    @Transactional
    public void updateUniquePartnersOpponents(Long tournamentId) {
        List<PlayerState> players = conduct.players(tournamentId);
        List<MatchState> allMatches = conduct.matches(tournamentId)
                .stream()
                .filter(MatchState::isCompleted)
                .collect(Collectors.toList());

        for (PlayerState ap : players) {
            Long pid = ap.getPlayer().id();
            Set<Long> partners = new HashSet<>();
            Set<Long> opponents = new HashSet<>();

            for (MatchState match : allMatches) {
                Long t1p1 = idOf(match.getTeam1Player1());
                Long t1p2 = idOf(match.getTeam1Player2());
                Long t2p1 = idOf(match.getTeam2Player1());
                Long t2p2 = idOf(match.getTeam2Player2());

                if (pid.equals(t1p1)) {
                    if (t1p2 != null) partners.add(t1p2);
                    if (t2p1 != null) opponents.add(t2p1);
                    if (t2p2 != null) opponents.add(t2p2);
                } else if (pid.equals(t1p2)) {
                    if (t1p1 != null) partners.add(t1p1);
                    if (t2p1 != null) opponents.add(t2p1);
                    if (t2p2 != null) opponents.add(t2p2);
                } else if (pid.equals(t2p1)) {
                    if (t2p2 != null) partners.add(t2p2);
                    if (t1p1 != null) opponents.add(t1p1);
                    if (t1p2 != null) opponents.add(t1p2);
                } else if (pid.equals(t2p2)) {
                    if (t2p1 != null) partners.add(t2p1);
                    if (t1p1 != null) opponents.add(t1p1);
                    if (t1p2 != null) opponents.add(t1p2);
                }
            }

            ap.setUniquePartners(partners.size());
            ap.setUniqueOpponents(opponents.size());
            conduct.savePlayer(ap);
        }
    }

    @Transactional
    public void updatePlayerPositions(Long tournamentId) {
        List<PlayerState> players = conduct.activeRanking(tournamentId);
        AtomicInteger pos = new AtomicInteger(1);
        players.forEach(p -> {
            p.setCurrentPosition(pos.getAndIncrement());
            conduct.savePlayer(p);
        });
        log.info("Player positions updated for tournament {}", tournamentId);
    }

    // ═══════════════════════════════════════════════════════════════════════
    // УПРАВЛЕНИЕ ИГРОКАМИ
    // ═══════════════════════════════════════════════════════════════════════

    @Transactional
    @ConductChange(ConductAction.ROSTER)
    public void dropOutPlayer(Long tournamentId, AmericanoDropoutDto dropoutDto, Owner currentOwner) {
        log.info("Player {} dropping out from tournament {}", dropoutDto.getPlayerId(), tournamentId);

        PlayerState ap = conduct.player(tournamentId, dropoutDto.getPlayerId())
                .orElseThrow(() -> new ResourceNotFoundException("Player not found in tournament"));

        tournamentAccessService.assertCanManage(currentOwner, requireTournament(ap.getTournamentId()).accessContext());

        if (ap.getStatus() != AmericanoPlayerStatus.ACTIVE) {
            throw new InvalidStateException("Player is already not active");
        }

        ap.setStatus(AmericanoPlayerStatus.DROPPED_OUT);
        ap.setDroppedOutAt(LocalDateTime.now());
        ap.setDroppedOutReason(dropoutDto.getReason());
        conduct.savePlayer(ap);

        updatePlayerPositions(tournamentId);
    }

    // ═══════════════════════════════════════════════════════════════════════
    // ПОЛУЧЕНИЕ ДАННЫХ
    // ═══════════════════════════════════════════════════════════════════════

    public List<AmericanoPlayerDto> getRanking(Long tournamentId, String sortBy, String sortDirection) {
        ScoreSheet sheet = additionalPoints.sheet(AdditionalPoints.Scope.forAmericano(tournamentId));
        return getSortedPlayers(tournamentId, sortBy, "DESC".equalsIgnoreCase(sortDirection), sheet)
                .stream().map(player -> playerStats(player, sheet)).toList();
    }

    private AmericanoPlayerDto playerStats(PlayerState player, ScoreSheet sheet) {
        AmericanoPlayerDto dto = americanoMapper.toDto(player);
        long playerId = player.getPlayer().id();
        dto.setMatchPoints(sheet.base(playerId, player.getTotalScore()));
        dto.setAdditionalPoints(sheet.points(playerId));
        dto.setTotalScore(sheet.total(playerId, player.getTotalScore()));
        return dto;
    }

    public AmericanoRankingDto getRankingWithDetails(Long tournamentId, RankingCriteria criteria) {
        TournamentCard tournament = requireTournament(tournamentId);

        ScoreSheet sheet = additionalPoints.sheet(AdditionalPoints.Scope.forAmericano(tournamentId));
        List<PlayerState> players = getSortedPlayers(
                tournamentId, criteria.getSortBy(), !criteria.isAscending(), sheet);

        int totalRounds = conduct.maxRoundNumber(tournamentId);
        int completedRounds = conduct.completedRoundCount(tournamentId);

        AtomicInteger pos = new AtomicInteger(1);
        List<AmericanoPlayerRankingDto> rankingDtos = players.stream()
                .map(p -> {
                    AmericanoPlayerRankingDto dto = americanoMapper.toRankingDto(p);
                    long playerId = p.getPlayer().id();
                    dto.setMatchPoints(sheet.base(playerId, p.getTotalScore()));
                    dto.setAdditionalPoints(sheet.points(playerId));
                    dto.setTotalScore(sheet.total(playerId, p.getTotalScore()));
                    dto.setPosition(pos.getAndIncrement());
                    return dto;
                })
                .collect(Collectors.toList());

        // Определяем тип формата и качество сетки
        List<RoundState> rounds =
                conduct.rounds(tournamentId);
        AmericanoFormatType fmt = verifyFormat(rounds, players.size());
        int repeatCount = countPartnerRepeats(rounds);
        int maxByeDiff = calcMaxByeDifference(players);
        String message = buildFormatMessage(fmt, repeatCount, maxByeDiff);

        return AmericanoRankingDto.builder()
                .tournamentId(tournamentId)
                .tournamentName(tournament.fields().nombre())
                .totalRounds(totalRounds)
                .completedRounds(completedRounds)
                .formatType(fmt)
                .formatMessage(message)
                .partnerRepeatCount(repeatCount)
                .maxByeDifference(maxByeDiff)
                .ranking(rankingDtos)
                .build();
    }

    /**
     * Сортировка.
     * Режим "по очкам":  очки → победы → разница → меньше поражений
     * Режим "по победам": победы → очки → разница → меньше поражений
     */
    private List<PlayerState> getSortedPlayers(Long tournamentId, String sortBy, boolean descending,
                                                   ScoreSheet sheet) {
        Comparator<PlayerState> score = Comparator.comparingLong(
                p -> sheet.total(p.getPlayer().id(), p.getTotalScore()));

        Comparator<PlayerState> cmp;
        if ("wins".equals(sortBy)) {
            cmp = Comparator
                    .comparingInt(PlayerState::getMatchesWon)
                    .thenComparing(score)
                    .thenComparingInt(PlayerState::getPointDifference)
                    .thenComparingInt(ap -> -ap.getMatchesLost());
        } else {
            // default: "score"
            cmp = score
                    .thenComparingInt(PlayerState::getMatchesWon)
                    .thenComparingInt(PlayerState::getPointDifference)
                    .thenComparingInt(ap -> -ap.getMatchesLost());
        }

        if (descending) cmp = cmp.reversed();
        return conduct.players(tournamentId).stream().sorted(cmp).toList();
    }

    public List<AmericanoRoundDto> getRounds(Long tournamentId) {
        var rounds = conduct.rounds(tournamentId);
        var players = conduct.activePlayers(tournamentId);
        var matchesByRound = conduct.matches(tournamentId).stream()
                .collect(Collectors.groupingBy(MatchState::getRoundId));
        return rounds.stream()
                .map(round -> roundWithByePlayers(round, players, matchesByRound.getOrDefault(round.getId(), List.of())))
                .toList();
    }

    public AmericanoRoundDto getRound(Long roundId) {
        RoundState round = conduct.round(roundId)
                .orElseThrow(() -> new ResourceNotFoundException("Round not found"));
        return roundWithByePlayers(round, conduct.activePlayers(round.getTournamentId()), round.getMatches());
    }

    private AmericanoRoundDto roundWithByePlayers(RoundState round, List<PlayerState> players,
                                                   List<MatchState> matches) {
        var dto = americanoMapper.toDto(round);
        dto.setByePlayerNames(calcByePlayerNames(round.getId(), players, matches));
        return dto;
    }

    private List<String> calcByePlayerNames(Long roundId, List<PlayerState> allPlayers, List<MatchState> matches) {
        if (matches.isEmpty()) {
            log.warn("В раунде {} нет матчей — все игроки считаются отдыхающими", roundId);
        }

        Set<Long> playingIds = matches.stream()
                .flatMap(m -> Stream.of(m.getTeam1Player1(), m.getTeam1Player2(), m.getTeam2Player1(), m.getTeam2Player2()))
                .filter(Objects::nonNull)
                .map(PlayerName::id)
                .collect(Collectors.toSet());

        List<String> byePlayers = allPlayers.stream()
                .filter(ap -> !playingIds.contains(ap.getPlayer().id()))
                .map(ap -> ap.getPlayer().getNombreCompleto())
                .toList();

        // Вызывается на каждый раунд при каждом просмотре страницы турнира — только DEBUG
        log.debug("Раунд {}: матчей {}, играют {}, отдыхают {}",
                roundId, matches.size(), playingIds.size(), byePlayers.size());
        return byePlayers;
    }

    public List<AmericanoMatchDto> getMatches(Long tournamentId) {
        return conduct.matches(tournamentId)
                .stream().map(americanoMapper::toDto).collect(Collectors.toList());
    }

    public List<AmericanoMatchDto> getMatchesByRound(Long roundId) {
        return conduct.roundMatches(roundId)
                .stream().map(americanoMapper::toDto).collect(Collectors.toList());
    }

    public AmericanoMatchDto getMatch(Long matchId) {
        return conduct.match(matchId)
                .map(americanoMapper::toDto)
                .orElseThrow(() -> new ResourceNotFoundException("Match not found"));
    }

    public List<AmericanoMatchDto> getPlayerMatches(Long tournamentId, Long playerId) {
        profiles.findById(playerId).orElseThrow(() -> new ResourceNotFoundException("Player not found"));
        return conduct.playerMatches(tournamentId, playerId)
                .stream().map(americanoMapper::toDto).collect(Collectors.toList());
    }

    public AmericanoPlayerDto getPlayerStats(Long tournamentId, Long playerId) {
        return conduct.player(tournamentId, playerId)
                .map(player -> playerStats(player, additionalPoints.sheet(AdditionalPoints.Scope.forAmericano(tournamentId))))
                .orElseThrow(() -> new ResourceNotFoundException("Player not found in tournament"));
    }

    public boolean isInitialized(Long tournamentId) {
        return conduct.initialized(tournamentId);
    }

    public int getActivePlayersCount(Long tournamentId) {
        return conduct.activePlayerCount(tournamentId);
    }

    // ═══════════════════════════════════════════════════════════════════════
    // ЗАВЕРШЕНИЕ ТУРНИРА
    // ═══════════════════════════════════════════════════════════════════════

    @Transactional
    @ConductChange(ConductAction.FINISH)
    public AmericanoRankingDto finishTournament(Long tournamentId, RankingCriteria criteria, Owner currentOwner) {
        log.info("Finishing Americano tournament={}", tournamentId);

        TournamentCard tournament = requireTournament(tournamentId);

        tournamentAccessService.assertCanManage(currentOwner, tournament.accessContext());

        int total = conduct.maxRoundNumber(tournamentId);
        int completed = conduct.completedRoundCount(tournamentId);

        if (completed < total) {
            throw new InvalidStateException(
                    "Cannot finish tournament. Some rounds are not completed.");
        }

        AmericanoRankingDto ranking = getRankingWithDetails(tournamentId, criteria);

        conduct.finish(tournamentId, AmericanoFinalOrder.from(criteria.getSortBy(), criteria.isAscending()));

        AmericanoPlayerRankingDto winner = ranking.getRanking().get(0);
        log.info("Tournament finished. Winner: {} {} score={} wins={}",
                winner.getPlayerName(), winner.getPlayerLastName(),
                winner.getTotalScore(), winner.getMatchesWon());

        return ranking;
    }

    // ═══════════════════════════════════════════════════════════════════════
    // ВСПОМОГАТЕЛЬНЫЕ МЕТОДЫ
    // ═══════════════════════════════════════════════════════════════════════

    private TournamentCard requireTournament(Long tournamentId) {
        return tournaments.find(tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament not found"));
    }

    private String pairKey(Long a, Long b) {
        return a < b ? a + "_" + b : b + "_" + a;
    }

    private Long idOf(PlayerName p) {
        return p != null ? p.id() : null;
    }

    // ═══════════════════════════════════════════════════════════════════════
    // УВЕДОМЛЕНИЯ
    // ═══════════════════════════════════════════════════════════════════════

    private void sendRegistrationNotification(Profile player, TournamentCard tournament,
                                              RegistrationStatus status, int position) {
        try {
            String clubName = getClubName(tournament.fields().clubId());
            String dateStr = tournament.fields().fechaInicio().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
            String timeStr = tournament.fields().horaInicio().format(DateTimeFormatter.ofPattern("HH:mm"));

            if (status == RegistrationStatus.CONFIRMED) {
                emailService.sendTournamentConfirmationEmail(
                        player.email(), player.nombre(), tournament.fields().nombre(),
                        dateStr, timeStr, clubName, tournament.cancellationDeadlineFormatted(), tournament.fields().tipo(), player.locale());
            } else {
                emailService.sendWaitlistNotificationEmail(
                        player.email(), player.nombre(), tournament.fields().nombre(),
                        dateStr, timeStr, clubName, position, player.locale());
            }
        } catch (RuntimeException e) {
            log.error("Error sending registration notification: {}", e.getMessage());
        }
    }

    private void sendConfirmationFromWaitlist(Profile player, TournamentCard tournament) {
        try {
            String email = player.email();
            String name = player.nombre();
            var locale = player.locale();
            String tournamentName = tournament.fields().nombre();
            String clubName = getClubName(tournament.fields().clubId());
            String dateStr = tournament.fields().fechaInicio().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
            String timeStr = tournament.fields().horaInicio().format(DateTimeFormatter.ofPattern("HH:mm"));
            String deadline = tournament.cancellationDeadlineFormatted();
            AfterCommit.run(() -> emailService.sendTournamentConfirmationEmail(
                    email, name, tournamentName, dateStr, timeStr, clubName, deadline, tournament.fields().tipo(), locale));
        } catch (RuntimeException e) {
            log.error("Не удалось подготовить уведомление об изменении регистрации", e);
        }
    }

    private void sendRegistrationCancelledEmail(Profile player, TournamentCard tournament, String reason) {
        try {
            String email = player.email();
            String name = player.nombre();
            var locale = player.locale();
            String tournamentName = tournament.fields().nombre();
            String clubName = getClubName(tournament.fields().clubId());
            String dateStr = tournament.fields().fechaInicio().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
            String timeStr = tournament.fields().horaInicio().format(DateTimeFormatter.ofPattern("HH:mm"));
            AfterCommit.run(() -> emailService.sendRegistrationCancelledEmail(
                    email, name, tournamentName, dateStr, timeStr, clubName, reason, locale));
        } catch (RuntimeException e) {
            log.error("Не удалось подготовить уведомление об изменении регистрации", e);
        }
    }

    private String getClubName(Long clubId) {
        return clubReads.findById(clubId)
                .map(ClubDetails::name)
                .orElse("Club Desconocido");
    }

    @Transactional
    @ConductChange(value = ConductAction.ROUND_SETTINGS, subject = ConductSubject.AMERICANO_ROUND)
    public void updateRoundPointsLimit(Long roundId, int newLimit, Owner currentOwner) {
        RoundState round = conduct.round(roundId)
                .orElseThrow(() -> new ResourceNotFoundException("Round not found"));

        tournamentAccessService.assertCanManage(currentOwner, requireTournament(round.getTournamentId()).accessContext());

        // Проверяем, есть ли уже завершенные матчи в этом раунде
        boolean hasCompleted = round.getMatches().stream().anyMatch(MatchState::isCompleted);
        if (hasCompleted) {
            throw new InvalidStateException("Cannot change points limit for completed round");
        }

        // Получаем все раунды турнира
        List<RoundState> allRounds = conduct.rounds(round.getTournamentId());

        allRounds.stream()
                .dropWhile(next -> !next.getId().equals(roundId))
                .filter(next -> next.getMatches().stream().noneMatch(MatchState::isCompleted))
                .forEach(next -> {
                    next.setPointsPerMatch(newLimit);
                    conduct.saveRound(next);
                    log.info("Updated round {} points limit to {}", next.getRoundNumber(), newLimit);
                });
    }

    // ═══════════════════════════════════════════════════════════════════════
    // ВНУТРЕННИЙ RECORD ДЛЯ РЕЗУЛЬТАТА ГЕНЕРАЦИИ
    // ═══════════════════════════════════════════════════════════════════════

    public record GenerationResult(
            AmericanoFormatType formatType,
            int partnerRepeatCount,
            int maxByeDifference,
            String message
    ) {
    }
}