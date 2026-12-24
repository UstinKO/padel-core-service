package com.padle.core.padelcoreservice.service.americano;

import com.padle.core.web.player.PublicAmericanoState;
import com.padle.core.application.conduct.americano.AmericanoFormatType;
import com.padle.core.application.conduct.americano.AmericanoScheduling;
import com.padle.core.web.conduct.americano.AmericanoConsole;
import com.padle.core.application.admin.AdminAmericanoState;
import com.padle.core.application.conduct.americano.AmericanoConduct;
import com.padle.core.application.conduct.americano.AmericanoRoundCommands;
import com.padle.core.application.conduct.americano.AmericanoConduct.MatchState;
import com.padle.core.application.conduct.americano.AmericanoConduct.PlayerName;
import com.padle.core.application.conduct.americano.AmericanoConduct.PlayerState;
import com.padle.core.application.conduct.americano.AmericanoConduct.RoundState;
import com.padle.core.application.conduct.history.ConductSubject;
import com.padle.core.application.conduct.history.ConductAction;
import com.padle.core.application.clubs.ClubDetails;
import com.padle.core.application.clubs.InternalClubReadPort;
import com.padle.core.padelcoreservice.util.AfterCommit;
import com.padle.core.padelcoreservice.annotation.Timed;
import com.padle.core.padelcoreservice.dto.TournamentRegistrationDto;
import com.padle.core.padelcoreservice.dto.americano.*;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.application.registration.TournamentRegistrationException;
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
import com.padle.core.application.conduct.history.ConductChange;
import com.padle.core.padelcoreservice.service.cancellation.RegistrationCancellationService;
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
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class AmericanoService implements AdminAmericanoState, PublicAmericanoState, AmericanoConsole {

    private final RegistrationCancellationService cancellations;
    private final TournamentCardStore tournaments;
    private final TournamentRegistrations registrations;
    private final AmericanoConduct conduct;
    private final AmericanoRoundCommands roundCommands;
    private final InternalClubReadPort clubReads;
    private final AmericanoMapper americanoMapper;
    private final TournamentRegistrationMapper registrationMapper;
    private final PlayerProfiles profiles;
    private final EmailService emailService;
    private final TournamentAccessService tournamentAccessService;
    private final AdditionalPoints additionalPoints;
    private final AmericanoScheduling scheduling;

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
    public void initializeAmericanoTournament(Long tournamentId, AmericanoConfigDto config, Owner currentOwner) {
        TournamentCard tournament = requireTournament(tournamentId);
        tournamentAccessService.assertCanManage(currentOwner, tournament.accessContext());
        ConductCommandErrors.translate(() -> scheduling.initialize(tournamentId, tournament, parameters(config)));
    }

    @Transactional
    public AmericanoScheduling.GenerationResult generateRounds(Long tournamentId, AmericanoConfigDto config,
                                                               AmericanoFormatType requestedMode) {
        return ConductCommandErrors.translate(() -> scheduling.generateRounds(tournamentId, parameters(config), requestedMode));
    }

    @Transactional(readOnly = true)
    public List<AmericanoRoundDto> previewRounds(Long tournamentId, AmericanoConfigDto config, Owner currentOwner) {
        TournamentCard tournament = requireTournament(tournamentId);
        tournamentAccessService.assertCanManage(currentOwner, tournament.accessContext());
        var rounds = ConductCommandErrors.translate(() -> scheduling.preview(tournamentId, parameters(config)));
        return rounds.stream().map(preview -> {
            var dto = americanoMapper.toDto(preview.round());
            dto.setByePlayerNames(preview.byePlayerNames());
            return dto;
        }).toList();
    }

    private AmericanoScheduling.Parameters parameters(AmericanoConfigDto config) {
        return new AmericanoScheduling.Parameters(config.getPointsPerMatch(), config.getCourts(),
                config.getTotalRounds(), config.getGenerationMode());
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

        ConductCommandErrors.translate(() -> roundCommands.startRound(round));
        return americanoMapper.toDto(round);
    }

    @Transactional
    @ConductChange(value = ConductAction.COMPLETE_ROUND, subject = ConductSubject.AMERICANO_ROUND)
    public AmericanoRoundDto completeRound(Long roundId, Owner currentOwner) {
        RoundState round = conduct.round(roundId)
                .orElseThrow(() -> new ResourceNotFoundException("Round not found"));

        tournamentAccessService.assertCanManage(currentOwner, requireTournament(round.getTournamentId()).accessContext());

        ConductCommandErrors.translate(() -> roundCommands.completeRound(round));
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

        var saved = ConductCommandErrors.translate(() -> roundCommands.recordResult(match,
                resultDto.getTeam1Score(), resultDto.getTeam2Score(), roundId -> completeRound(roundId, currentOwner)));
        return americanoMapper.toDto(saved);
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
        roundCommands.updateUniquePartnersOpponents(tournamentId);
    }

    @Transactional
    public void updatePlayerPositions(Long tournamentId) {
        roundCommands.updatePlayerPositions(tournamentId);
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

        ConductCommandErrors.translate(() -> roundCommands.withdrawPlayer(ap, dropoutDto.getReason()));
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
        var format = scheduling.assess(rounds, players);

        return AmericanoRankingDto.builder()
                .tournamentId(tournamentId)
                .tournamentName(tournament.fields().nombre())
                .totalRounds(totalRounds)
                .completedRounds(completedRounds)
                .formatType(format.formatType())
                .formatMessage(format.message())
                .partnerRepeatCount(format.partnerRepeatCount())
                .maxByeDifference(format.maxByeDifference())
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

        ConductCommandErrors.translate(() -> roundCommands.requireCompletedRounds(tournamentId));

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

        ConductCommandErrors.translate(() -> roundCommands.changePointsLimit(round, newLimit));
    }

}