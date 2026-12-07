package com.padle.core.padelcoreservice.service.americano;

import com.padle.core.persistence.tournament.RegistrationSnapshotMapper;
import com.padle.core.application.conduct.history.ConductSubject;
import com.padle.core.application.conduct.history.ConductAction;
import com.padle.core.application.conduct.americano.AmericanoPlayerStatus;
import com.padle.core.application.conduct.americano.AmericanoRoundStatus;
import com.padle.core.application.conduct.americano.PlayoffStage;
import com.padle.core.application.conduct.americano.TournamentPhase;
import com.padle.core.application.registration.RegistrationSource;

import com.padle.core.application.tournament.Nivel;
import com.padle.core.padelcoreservice.mapper.TeamPlayingSideMapper;

import com.padle.core.padelcoreservice.dto.americano.AmericanoMatchDto;
import com.padle.core.padelcoreservice.service.americano.EarlyPlayoffSeeding.Fixture;
import com.padle.core.padelcoreservice.service.americano.EarlyPlayoffSeeding.Pair;
import com.padle.core.padelcoreservice.service.americano.EarlyPlayoffSeeding.Standing;
import com.padle.core.padelcoreservice.dto.americano.AmericanoMatchSuggestionDto;
import com.padle.core.padelcoreservice.dto.americano.AmericanoTeamDto;
import com.padle.core.padelcoreservice.dto.americano.TeamAmericanoRankingDto;
import com.padle.core.padelcoreservice.dto.americano.TeamPlayoffFinishedDto;
import com.padle.core.padelcoreservice.dto.americano.TeamPlayoffAddTeamRequest;
import com.padle.core.padelcoreservice.dto.americano.TeamPlayoffTeamRequest;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.conduct.americano.AmericanoMatch;
import com.padle.core.persistence.conduct.americano.AmericanoRound;
import com.padle.core.persistence.conduct.americano.AmericanoTeam;
import com.padle.core.persistence.tournament.TournamentRegistration;
import com.padle.core.padelcoreservice.model.enums.*;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.persistence.tournament.TournamentRegistrationRepository;
import com.padle.core.persistence.tournament.TournamentRepository;
import com.padle.core.persistence.conduct.americano.AmericanoMatchRepository;
import com.padle.core.persistence.conduct.americano.AmericanoRoundRepository;
import com.padle.core.persistence.conduct.americano.AmericanoTeamRepository;
import com.padle.core.padelcoreservice.service.PlayerService;
import com.padle.core.padelcoreservice.service.SoloRosterTeams;
import com.padle.core.application.registration.RegistrationPairPositions;
import com.padle.core.application.registration.TournamentRegistrations;
import com.padle.core.padelcoreservice.service.WebSocketService;
import com.padle.core.padelcoreservice.service.conduct.ConductChange;
import com.padle.core.padelcoreservice.util.AfterCommit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.function.Function;
import java.util.stream.IntStream;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class TeamPlayoffService {

    /** Совпадает с DEFAULT в колонке americano_rounds_db.courts (v1.23) — используется, когда раунд создаётся лениво без явного числа кортов. */
    private static final int DEFAULT_COURTS = 2;

    private final TeamPlayingSideMapper playingSideMapper;
    private final TournamentRepository tournamentRepository;
    private final AmericanoTeamRepository teamRepository;
    private final AmericanoRoundRepository roundRepository;
    private final AmericanoMatchRepository matchRepository;
    private final PlayerRepository playerRepository;
    private final PlayerService playerService;
    private final TournamentRegistrationRepository registrationRepository;
    private final TournamentRegistrations registrationViews;
    private final WebSocketService webSocketService;
    private final PlayoffMatchingEngine matchingEngine;
    private final SoloRosterTeams soloRosterTeams;
    private final TeamQualificationScheduling qualificationScheduling;
    private final TeamPlayoffQuarterFinals quarterFinals;

    public HistoricalParticipant historicalParticipant(Long matchId, int side) {
        AmericanoMatch match = getHistoricalMatch(matchId);
        String name = unlinkedPartnerName(match, side);
        return new HistoricalParticipant(match.getTournament().getNombre(), toMatchDto(match), side, name);
    }

    @Transactional
    @ConductChange(value = ConductAction.MATCH_PARTICIPANT, subject = ConductSubject.AMERICANO_MATCH)
    public AmericanoMatch linkHistoricalParticipant(Long matchId, int side, String expectedName, Long playerId,
                                                  String firstName, String lastName) {
        AmericanoMatch match = getHistoricalMatch(matchId);
        if (!unlinkedPartnerName(match, side).equals(expectedName)) {
            throw new InvalidStateException("admin.playoff.participant.unavailable");
        }
        PlayerPadel player;
        if (playerId == null) {
            player = playerService.crearInvitadoParaPartidoHistorico(firstName, lastName);
        } else {
            player = playerRepository.findById(playerId).filter(PlayerPadel::isActivo)
                    .orElseThrow(() -> new InvalidStateException("admin.playoff.participant.player_unavailable"));
        }
        boolean alreadyInMatch = Stream.of(match.getTeam1Player1(), match.getTeam1Player2(),
                        match.getTeam2Player1(), match.getTeam2Player2())
                .filter(Objects::nonNull).anyMatch(assigned -> assigned.getId().equals(player.getId()));
        if (alreadyInMatch) {
            throw new InvalidStateException("admin.playoff.participant.already_in_match");
        }
        if (side == 1) {
            match.setTeam1Player2(player);
        } else {
            match.setTeam2Player2(player);
        }
        return matchRepository.save(match);
    }

    private AmericanoMatch getHistoricalMatch(Long matchId) {
        AmericanoMatch match = matchRepository.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("Match not found"));
        if (match.getTournament().getTipo() != TournamentType.AMERICANO_TEAMS || match.getRound().getPhase() == null
                || !match.isCompleted() || match.getTeam1Games() == null || match.getTeam2Games() == null) {
            throw new InvalidStateException("admin.playoff.participant.unavailable");
        }
        return match;
    }

    private String unlinkedPartnerName(AmericanoMatch match, int side) {
        if (side != 1 && side != 2) {
            throw new InvalidStateException("admin.playoff.participant.unavailable");
        }
        PlayerPadel assigned = side == 1 ? match.getTeam1Player2() : match.getTeam2Player2();
        PlayerPadel captain = side == 1 ? match.getTeam1Player1() : match.getTeam2Player1();
        Long teamId = side == 1 ? match.getTeam1Id() : match.getTeam2Id();
        if (assigned != null || captain == null || teamId == null) {
            throw new InvalidStateException("admin.playoff.participant.unavailable");
        }
        return teamRepository.findById(teamId)
                .filter(team -> team.getTournament().getId().equals(match.getTournament().getId()))
                .filter(team -> team.getPlayer1() != null && team.getPlayer1().getId().equals(captain.getId()))
                .map(AmericanoTeam::getPlayer2Name).filter(name -> !name.isBlank())
                .orElseThrow(() -> new InvalidStateException("admin.playoff.participant.unavailable"));
    }

    public record HistoricalParticipant(String tournamentName, AmericanoMatchDto match, int side, String name) {}

    /**
     * {@code AmericanoTeamRepository.findPlayoffRankingByTournamentId} не фильтрует по
     * статусу — команда NO_SHOW/DROPPED_OUT/DISQUALIFIED попала бы и в общий подсчёт, и в посев
     * плей-офф. Всё, что определяет размер сетки или посев, использует этот метод, а не сырой
     * запрос к репозиторию.
     */
    private List<AmericanoTeam> activePlayoffRanking(Long tournamentId) {
        return teamRepository.findPlayoffRankingByTournamentId(tournamentId).stream()
                .filter(t -> t.getStatus() == AmericanoPlayerStatus.ACTIVE)
                .toList();
    }

    // ═══════════════════════════════════════════════════════════════════════
    // УПРАВЛЕНИЕ КОМАНДАМИ
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Ручное добавление команды через поиск игрока. Каждый из двух игроков — либо существующий
     * {@code id} (найденный через {@code GET .../players/search}), либо данные для создания нового
     * с дедупом по телефону ({@link PlayerService#resolverJugadorPorTelefonoOCrearInvitado}).
     * Вместо прямого создания {@link AmericanoTeam} сначала строится пара
     * {@link TournamentRegistration} (как обычная парная регистрация с сайта), затем вызывается
     * {@link #addTeamFromRegistration} — так команда видна на странице «Оплаты и посещаемость»,
     * которая читает только {@code TournamentRegistration}.
     */
    @Transactional
    @ConductChange(ConductAction.ROSTER)
    public AmericanoTeam addTeam(Long tournamentId, TeamPlayoffAddTeamRequest req) {
        Tournament tournament = tournamentRepository.lockById(tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament not found: " + tournamentId));
        validateTournamentType(tournament);
        if (roundRepository.existsByTournamentIdAndPhaseIsNull(tournamentId)) {
            throw new InvalidStateException("round_robin.error.format");
        }


        PlayerPadel player1 = resolvePlayerForNewTeam(req.getPlayer1Id(), req.getPlayer1Nombre(),
                req.getPlayer1Apellido(), req.getPlayer1Telefono(), "Jugador 1");
        PlayerPadel player2 = resolvePlayerForNewTeam(req.getPlayer2Id(), req.getPlayer2Nombre(),
                req.getPlayer2Apellido(), req.getPlayer2Telefono(), "Jugador 2");

        if (player1.getId().equals(player2.getId())) {
            throw new InvalidStateException("Jugador 1 y Jugador 2 no pueden ser la misma persona");
        }
        if (isPlayerAlreadyOnActiveTeam(tournamentId, player1.getId())) {
            throw new InvalidStateException("El jugador ya está registrado en otro equipo de este torneo");
        }
        // Проверка выше покрывает только player1 — без этой проверки игрок, уже стоящий player2
        // в другой команде, оказался бы сразу в двух активных командах.
        if (isPlayerAlreadyOnActiveTeam(tournamentId, player2.getId())) {
            throw new InvalidStateException("El compañero ya está registrado en otro equipo de este torneo");
        }

        TournamentRegistration mainReg = createConfirmedPairRegistration(tournament, player1, player2);

        AmericanoTeam team = addTeamFromRegistration(tournamentId, mainReg.getId(),
                Boolean.TRUE.equals(req.getHasPaid()), Boolean.TRUE.equals(req.getAttended()));

        team.setRegistrationSource(parseSource(req.getRegistrationSource()));
        team.setAdminComment(req.getAdminComment());
        return teamRepository.save(team);
    }

    private PlayerPadel resolvePlayerForNewTeam(Long id, String nombre, String apellido, String telefono, String label) {
        if (id != null) {
            return playerRepository.findById(id)
                    .orElseThrow(() -> new ResourceNotFoundException(label + " not found: " + id));
        }
        if (isBlank(nombre) || isBlank(apellido) || isBlank(telefono)) {
            throw new InvalidStateException(label + ": seleccione un jugador existente o complete nombre, apellido y teléfono");
        }
        return playerService.resolverJugadorPorTelefonoOCrearInvitado(nombre.trim(), apellido.trim(), telefono.trim());
    }

    private boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    /**
     * Создаёт или восстанавливает пару {@link TournamentRegistration} (по одной записи на игрока, обе
     * {@code CONFIRMED}) — как обычная парная регистрация с сайта
     * ({@code DoubleTournamentRegistrationService.registerWithExistingPartner}), но без
     * писем веб-регистрации. Ручное добавление координатором учитывает лимит состава.
     */
    private TournamentRegistration createConfirmedPairRegistration(Tournament tournament,
                                                                     PlayerPadel player1, PlayerPadel player2) {
        int occupied = Math.toIntExact(registrationRepository.countConfirmedPairs(tournament.getId()));
        if (occupied >= tournament.getCupoMax()) {
            throw new InvalidStateException("registration.reserve.full");
        }
        int position = occupied + 1;
        UUID pairBookingId = UUID.randomUUID();
        LocalDateTime bookedAt = LocalDateTime.now();
        createOrRestorePairMember(tournament, player2, player1, player1.getId(), pairBookingId, position, bookedAt);
        return createOrRestorePairMember(tournament, player1, player2, player1.getId(), pairBookingId, position, bookedAt);
    }

    private TournamentRegistration createOrRestorePairMember(Tournament tournament, PlayerPadel player,
                                                              PlayerPadel partner, Long mainPlayerId,
                                                              UUID pairBookingId, int position, LocalDateTime bookedAt) {
        TournamentRegistration registration = TournamentRegistration.builder()
                .tournament(tournament)
                .player(player)
                .partner(partner)
                .registrationDate(bookedAt)
                .queuedAt(bookedAt)
                .isActive(true)
                .isDoubleRegistration(true)
                .mainPlayerId(mainPlayerId)
                .pairBookingId(pairBookingId)
                .partnerFirstName(partner.getNombre())
                .partnerLastName(partner.getApellido())
                .partnerPhone(partner.getTelefono())
                .partnerEmail(partner.getEmail())
                .partnerTelegram(partner.getTelegramUsername())
                .status(RegistrationStatus.CONFIRMED)
                .position(position)
                .build();
        registrationRepository.findByTournamentIdAndPlayerId(tournament.getId(), player.getId())
                .ifPresent(previous -> {
                    if (Boolean.TRUE.equals(previous.getIsActive())) {
                        throw new InvalidStateException(
                                player.getNombreCompleto() + " ya tiene una inscripción activa en este torneo");
                    }
                    // На ID регистрации ссылаются оплаты и история источника заявки.
                    registration.setId(previous.getId());
                    registration.setPayments(previous.getPayments());
                    registration.setCancellationVersion(previous.getCancellationVersion());
                });
        return registrationRepository.save(registration);
    }

    @Transactional
    @ConductChange(value = ConductAction.ROSTER, subject = ConductSubject.AMERICANO_TEAM)
    public AmericanoTeam updateTeam(Long teamId, TeamPlayoffTeamRequest req) {
        AmericanoTeam team = teamRepository.findById(teamId)
                .orElseThrow(() -> new ResourceNotFoundException("Team not found: " + teamId));
        tournamentRepository.lockById(team.getTournament().getId());

        if (req.getPlayer2Id() != null || req.getPlayer2Name() != null || Boolean.FALSE.equals(req.getAttended())) {
            protectEarlyQualification(team.getTournament().getId());
        }
        if (req.getPlayer2Id() != null) {
            PlayerPadel player2 = playerRepository.findById(req.getPlayer2Id())
                    .orElseThrow(() -> new ResourceNotFoundException("Player2 not found"));
            team.setPlayer2(player2);
            team.setPlayer2Name(null);
            team.setPlayer2Phone(null);
        } else if (req.getPlayer2Name() != null) {
            team.setPlayer2(null);
            team.setPlayer2Name(req.getPlayer2Name());
            team.setPlayer2Phone(req.getPlayer2Phone());
        }

        if (req.getRegistrationSource() != null) {
            team.setRegistrationSource(parseSource(req.getRegistrationSource()));
        }
        if (req.getHasPaid() != null) {
            team.setHasPaid(req.getHasPaid());
        }
        if (req.getAttended() != null) {
            boolean previouslyAttended = Boolean.TRUE.equals(team.getAttended());
            boolean hasStarted = matchRepository.findByTournamentIdOrderByRoundIdAscMatchNumberAsc(team.getTournament().getId())
                    .stream().anyMatch(m -> (m.getStartedAt() != null || m.getCompletedAt() != null || m.isCompleted())
                            && (Objects.equals(team.getId(), m.getTeam1Id()) || Objects.equals(team.getId(), m.getTeam2Id())));
            if (!previouslyAttended && req.getAttended() && !hasStarted && team.getReadyAt() == null) team.setReadyAt(LocalDateTime.now());
            if (!req.getAttended() && !hasStarted) team.setReadyAt(null);
            team.setAttended(req.getAttended());
            soloRosterTeams.recordAttendance(team, req.getAttended());
        }
        if (req.getAdminComment() != null) {
            team.setAdminComment(req.getAdminComment());
        }

        return teamRepository.save(team);
    }

    @Transactional
    @ConductChange(value = ConductAction.ROSTER, subject = ConductSubject.AMERICANO_TEAM)
    public void removeTeam(Long teamId) {
        AmericanoTeam team = teamRepository.findById(teamId)
                .orElseThrow(() -> new ResourceNotFoundException("Team not found: " + teamId));

        protectEarlyQualification(team.getTournament().getId());
        boolean hasMatches = !matchRepository
                .findByTournamentIdOrderByRoundIdAscMatchNumberAsc(team.getTournament().getId())
                .stream()
                .filter(m -> team.getId().equals(m.getTeam1Id()) || team.getId().equals(m.getTeam2Id()))
                .toList().isEmpty();

        if (hasMatches) {
            throw new InvalidStateException("No se puede eliminar un equipo que ya tiene partidos asignados");
        }

        teamRepository.delete(team);
    }

    /**
     * Отмечает команду как «не пришла»: она исключается из подсчёта активных команд
     * (квалификация/плей-офф), но не удаляется из базы и истории. Блокируется, если у команды
     * уже есть хотя бы один матч квалификации (неважно, завершён он или нет): не исключаем
     * задним числом команду, которая уже могла повлиять на результат соперника.
     */
    @Transactional
    @ConductChange(value = ConductAction.ROSTER, subject = ConductSubject.AMERICANO_TEAM)
    public AmericanoTeam markNoShow(Long teamId) {
        AmericanoTeam team = getActiveTeam(teamId);
        protectEarlyQualification(team.getTournament().getId());

        if (!getTeamQualMatches(team.getTournament().getId(), teamId).isEmpty()) {
            throw new InvalidStateException(
                    "El equipo " + team.getDisplayName() + " ya tiene partidos de calificación — no se puede marcar como no presentado");
        }

        team.setStatus(AmericanoPlayerStatus.NO_SHOW);
        AmericanoTeam saved = teamRepository.save(team);
        tryAutoCompleteQualification(team.getTournament().getId());
        return saved;
    }

    /** Отменяет {@link #markNoShow} — команда снова становится активной. */
    @Transactional
    @ConductChange(value = ConductAction.ROSTER, subject = ConductSubject.AMERICANO_TEAM)
    public AmericanoTeam cancelNoShow(Long teamId) {
        AmericanoTeam team = teamRepository.findById(teamId)
                .orElseThrow(() -> new ResourceNotFoundException("Team not found: " + teamId));
        protectEarlyQualification(team.getTournament().getId());
        if (team.getStatus() != AmericanoPlayerStatus.NO_SHOW) {
            throw new InvalidStateException("El equipo " + team.getDisplayName() + " no está marcado como no presentado");
        }
        team.setStatus(AmericanoPlayerStatus.ACTIVE);
        return teamRepository.save(team);
    }

    public List<AmericanoTeam> getTeams(Long tournamentId) {
        return teamRepository.findByTournamentId(tournamentId);
    }

    public List<AmericanoTeamDto> getTeamDtos(Long tournamentId) {
        return teamRepository.findByTournamentId(tournamentId)
                .stream()
                .sorted(Comparator.comparing(AmericanoTeam::getTeamNumber))
                .map(this::toDto)
                .collect(Collectors.toList());
    }

    public Set<Long> findConductIds(List<Long> tournamentIds) {
        return tournamentIds.isEmpty() ? Set.of() : Set.copyOf(roundRepository.findTeamPlayoffConductIds(tournamentIds));
    }

    public boolean isQualificationStarted(Long tournamentId) {
        return !roundRepository.findByTournamentIdAndPhase(tournamentId, TournamentPhase.QUALIFICATION).isEmpty();
    }

    public boolean isPlayoffStarted(Long tournamentId) {
        return !roundRepository.findByTournamentIdAndPhase(tournamentId, TournamentPhase.PLAYOFF).isEmpty();
    }

    /** Первичный посев после квалификации. Раннее назначение 1/8 выполняется отдельно для каждой пары. */
    public boolean canInitPlayoff(Long tournamentId) {
        return !isPlayoffStarted(tournamentId) && isQualificationDone(tournamentId)
                && activePlayoffRanking(tournamentId).size() >= 2;
    }

    /** Команда отыграла оба квалификационных матча — её группа (2-0/1-1/0-2) окончательно известна. */
    private boolean isSettled(AmericanoTeam team) {
        Integer played = team.getMatchesPlayed();
        return played != null && played >= 2;
    }

    // ═══════════════════════════════════════════════════════════════════════
    // КВАЛИФИКАЦИЯ
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Отмечает фазу квалификации как готовую к старту.
     * Раунд квалификации — единый логический контейнер фазы (не пакет матчей):
     * матчи добавляются в него по одному, по мере готовности команд (см. {@link #createQualificationMatch}).
     * Идемпотентна — повторный вызов не ошибка, а no-op на уже созданном раунде.
     */
    @Transactional
    @ConductChange(ConductAction.QUALIFICATION)
    public AmericanoRound initQualification(Long tournamentId, int courts) {
        if (roundRepository.existsByTournamentIdAndPhaseIsNull(tournamentId)) {
            throw new InvalidStateException("round_robin.error.format");
        }

        Tournament tournament = getTournament(tournamentId);
        validateTournamentType(tournament);

        List<AmericanoTeam> teams = teamRepository.findByTournamentIdAndStatus(
                tournamentId, AmericanoPlayerStatus.ACTIVE);

        // Команды приходят не одновременно, а court-driven модель ведёт отдельные матчи без
        // ожидания "раунда" целиком, поэтому достаточно минимально возможной пары команд,
        // а не полного набора для четвертьфинала.
        if (teams.size() < 2) {
            throw new InvalidStateException(
                    "Se necesitan al menos 2 equipos para la calificación. Actuales: " + teams.size());
        }

        AmericanoRound round = getOrCreateQualificationRound(tournament, courts);
        log.info("Qualification phase ready: {} teams, round #{}", teams.size(), round.getId());
        return round;
    }

    /**
     * Точечное создание квалификационного матча координатором.
     * Не требует предварительной инициализации раунда — раунд фазы создаётся лениво при первом обращении.
     * Корт и соперников выбирает координатор; система только проверяет базовую доступность.
     */
    @Transactional
    @ConductChange(ConductAction.CREATE_MATCH)
    public AmericanoMatch createQualificationMatch(Long tournamentId, Long team1Id, Long team2Id, int courtNumber) {
        return createQualificationMatch(tournamentId, team1Id, team2Id, courtNumber, false, null);
    }

    @Transactional
    @ConductChange(ConductAction.CREATE_MATCH)
    public AmericanoMatch createQualificationMatch(Long tournamentId, Long team1Id, Long team2Id, int courtNumber, boolean approvedOverride, String overrideReason) {
        Tournament tournament = getTournament(tournamentId);
        validateTournamentType(tournament);
        protectEarlyQualification(tournamentId);

        if (team1Id.equals(team2Id)) {
            throw new InvalidStateException("Un equipo no puede jugar contra sí mismo");
        }

        AmericanoTeam t1 = getActiveTeam(team1Id);
        AmericanoTeam t2 = getActiveTeam(team2Id);

        validateTeamAvailableForQualification(tournamentId, t1);
        validateTeamAvailableForQualification(tournamentId, t2);
        validateCourtFree(tournamentId, courtNumber);

        AmericanoRound round = getOrCreateQualificationRound(tournament, null);
        int matchNumber = nextMatchNumber(round.getId());

        qualificationScheduling.validate(tournamentId, team1Id, team2Id, null, approvedOverride, overrideReason);
        var proposed = buildQualMatch(t1, t2, round, tournament, matchNumber, courtNumber);
        proposed.setPairingConfirmed(true);
        proposed.setPairingOverrideReason(approvedOverride ? overrideReason : null);
        AmericanoMatch saved = matchRepository.save(proposed);
        log.info("Qualification match created: {} vs {} on court {}",
                t1.getDisplayName(), t2.getDisplayName(), courtNumber);
        webSocketService.notifyTeamPlayoffMatchCreated(tournamentId, toMatchDto(saved));
        return saved;
    }

    /**
     * Ставит в очередь пару квалификации без корта — когда все корты заняты, но следующий матч
     * между двумя свободными командами уже можно определить. С этого момента обе команды
     * считаются занятыми (см. {@link AmericanoMatch#isActive()}), как если бы уже играли.
     * Порядок очереди — по {@code createdAt}, см. {@link #getQueue}.
     */
    @Transactional
    @ConductChange(ConductAction.QUEUE_MATCH)
    public AmericanoMatch queueQualificationMatch(Long tournamentId, Long team1Id, Long team2Id) {
        return queueQualificationMatch(tournamentId, team1Id, team2Id, false, null);
    }

    @Transactional
    @ConductChange(ConductAction.QUEUE_MATCH)
    public AmericanoMatch queueQualificationMatch(Long tournamentId, Long team1Id, Long team2Id, boolean approvedOverride, String overrideReason) {
        Tournament tournament = getTournament(tournamentId);
        validateTournamentType(tournament);
        protectEarlyQualification(tournamentId);

        if (team1Id.equals(team2Id)) {
            throw new InvalidStateException("Un equipo no puede jugar contra sí mismo");
        }

        AmericanoTeam t1 = getActiveTeam(team1Id);
        AmericanoTeam t2 = getActiveTeam(team2Id);

        validateTeamAvailableForQualification(tournamentId, t1);
        validateTeamAvailableForQualification(tournamentId, t2);

        AmericanoRound round = getOrCreateQualificationRound(tournament, null);
        int matchNumber = nextMatchNumber(round.getId());

        qualificationScheduling.validate(tournamentId, team1Id, team2Id, null, approvedOverride, overrideReason);
        var proposed = buildQueuedQualMatch(t1, t2, round, tournament, matchNumber);
        proposed.setPairingConfirmed(true);
        proposed.setPairingOverrideReason(approvedOverride ? overrideReason : null);
        AmericanoMatch saved = matchRepository.save(proposed);
        log.info("Qualification match queued (LFPT-367, no court yet): {} vs {}",
                t1.getDisplayName(), t2.getDisplayName());
        webSocketService.notifyTeamPlayoffMatchCreated(tournamentId, toMatchDto(saved));
        return saved;
    }

    /**
     * Назначает свободный корт матчу из очереди и переводит его в IN_PROGRESS. В отличие от
     * {@link #changeMatchCourt} (меняет корт уже идущего матча), это единственный способ
     * вывести матч из очереди ожидания.
     */
    @Transactional
    @ConductChange(value = ConductAction.COURT, subject = ConductSubject.AMERICANO_MATCH)
    public AmericanoMatch assignCourtToQueuedMatch(Long matchId, int courtNumber) {
        AmericanoMatch match = matchRepository.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("Match not found: " + matchId));
        if (!match.isQueued()) {
            throw new InvalidStateException("Este partido no está en la cola de espera");
        }
        Long tournamentId = match.getTournament().getId();
        if (match.getPlayoffStage() != null) {
            validateQualificationPriority(tournamentId);
            quarterFinals.validateConfirmation(match);
            validateConfiguredCourt(tournamentId, courtNumber);
            validateParticipantsReady(match);
        }
        validateParticipantsReady(match);
        validateCourtFree(tournamentId, courtNumber);

        match.setPairingConfirmed(true);
        match.setCourtNumber(courtNumber);
        match.setStatus(AmericanoRoundStatus.IN_PROGRESS);
        if (match.getStartedAt() == null) match.setStartedAt(LocalDateTime.now());
        if (match.getPlayoffStage() != null) {
            match.setPlayoffPlayStarted(true);
        }
        AmericanoMatch saved = matchRepository.save(match);
        log.info("Queued match {} assigned to court {} (LFPT-367)", matchId, courtNumber);
        webSocketService.notifyTeamPlayoffMatchUpdated(tournamentId, toMatchDto(saved));
        return saved;
    }

    /**
     * Полностью убирает матч из очереди — обе команды возвращаются в пул свободных для новой
     * пары. Только пока матч в статусе {@code QUEUED}.
     */
    @Transactional
    @ConductChange(value = ConductAction.REMOVE_MATCH, subject = ConductSubject.AMERICANO_MATCH)
    public void removeFromQueue(Long matchId) {
        AmericanoMatch match = matchRepository.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("Match not found: " + matchId));
        if (!match.isQueued()) {
            throw new InvalidStateException("Este partido no está en la cola de espera");
        }
        Long tournamentId = match.getTournament().getId();
        protectEarlyQualification(tournamentId);
        if (match.getPlayoffStage() != null) {
            throw new InvalidStateException("team_playoff.early.fixed");
        }
        matchRepository.delete(match);
        log.info("Queued match {} removed from queue (LFPT-367)", matchId);
        webSocketService.notifyTeamPlayoffMatchRemoved(tournamentId, matchId);
    }

    /**
     * Матчи турнира в общей очереди по времени ожидания — дольше всех ждущая пара первой.
     * Считается здесь, а не в {@link #toMatchDto}, потому что {@code queuePosition}/{@code waitingMinutes}
     * зависят от порядка всей очереди, а не от самого матча.
     */
    public List<AmericanoMatchDto> getQueue(Long tournamentId) {
        var all = matchRepository.findByTournamentIdOrderByRoundIdAscMatchNumberAsc(tournamentId);
        LocalDateTime now = LocalDateTime.now();
        var waiting = teamRepository.findByTournamentId(tournamentId).stream().collect(Collectors.toMap(
                AmericanoTeam::getId, team -> TeamQualificationScheduling.waiting(team, all, now)));
        List<AmericanoMatch> queued = all.stream()
                .filter(AmericanoMatch::isQueued)
                .sorted(Comparator.comparing((AmericanoMatch m) -> m.getPlayoffStage() != null)
                        .thenComparingLong(m -> -Math.max(
                                Objects.requireNonNullElse(currentWaiting(waiting, m.getTeam1Id()), 0L),
                                Objects.requireNonNullElse(currentWaiting(waiting, m.getTeam2Id()), 0L)))
                        .thenComparing(this::queueEnteredAt))
                .toList();

        List<AmericanoMatchDto> result = new ArrayList<>();
        for (int i = 0; i < queued.size(); i++) {
            AmericanoMatch m = queued.get(i);
            AmericanoMatchDto dto = toMatchDto(m);
            dto.setQueuePosition(i + 1);
            dto.setTeam1WaitingSeconds(currentWaiting(waiting, m.getTeam1Id()));
            dto.setTeam2WaitingSeconds(currentWaiting(waiting, m.getTeam2Id()));
            dto.setWaitingMinutes(Duration.between(queueEnteredAt(m), now).toMinutes());
            result.add(dto);
        }
        return result;
    }

    private LocalDateTime queueEnteredAt(AmericanoMatch match) {
        if (match.getPlayoffStage() == null || match.getPlayoffStage() == PlayoffStage.ROUND_OF_16) {
            return match.getCreatedAt();
        }
        return Optional.ofNullable(match.getUpdatedAt()).orElse(match.getCreatedAt());
    }

    /**
     * Сохраняет результат квалификационного матча (в геймах, не в очках).
     * Обновляет статистику сетов/геймов обеих команд.
     */
    @Transactional
    @ConductChange(value = ConductAction.RESULT, subject = ConductSubject.AMERICANO_MATCH)
    public AmericanoMatch submitQualResult(Long matchId, int team1Games, int team2Games) {
        AmericanoMatch match = matchRepository.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("Match not found: " + matchId));

        if (match.getTeam1Id() == null || match.getTeam2Id() == null) {
            throw new InvalidStateException("Este partido no tiene equipos asignados");
        }

        if (match.getRound().getPhase() != TournamentPhase.QUALIFICATION) {
            throw new InvalidStateException("team_playoff.early.invalid_fixture");
        }

        if (match.isCompleted() && sameScore(match, team1Games, team2Games)) {
            return match;
        }
        if (!EarlyPlayoffSeeding.validScore(team1Games, team2Games)) {
            throw new InvalidStateException("team_playoff.early.invalid_score");
        }
        if (match.isCompleted()) {
            if (isPlayoffStarted(match.getTournament().getId())) {
                throw new InvalidStateException("conduct.history.qualification_dependency");
            }
            revertSetStats(match);
        }

        if (!match.isCompleted() && match.getCompletedAt() == null) {
            match.setCompletedAt(LocalDateTime.now());
        }
        match.setTeam1Games(team1Games);
        match.setTeam2Games(team2Games);
        match.setTeam1Score(team1Games > team2Games ? 1 : 0);
        match.setTeam2Score(team2Games > team1Games ? 1 : 0);
        match.setStatus(AmericanoRoundStatus.COMPLETED);
        matchRepository.save(match);

        applySetStats(match);
        tryAutoCompleteQualification(match.getTournament().getId());
        webSocketService.notifyTeamPlayoffMatchCompleted(match.getTournament().getId(), toMatchDto(match));

        return match;
    }

    // ═══════════════════════════════════════════════════════════════════════
    // ПЛЕЙ-ОФФ
    // ═══════════════════════════════════════════════════════════════════════

    public record EarlyTeam(long id, Integer number, String name) {}
    public record EarlyMatch(EarlyTeam first, EarlyTeam second) {}
    public record EarlyPlayoff(boolean available, int finishedTeams, int remainingMatches, List<Integer> freeCourts,
                               List<EarlyTeam> readyTeams, List<EarlyMatch> matches, List<Integer> pendingMatchNumbers,
                               String reason, String manualStatus, List<EarlyTeam> projectedByes, boolean semifinal,
                               List<EarlyMatch> consequences) {
        public EarlyPlayoff(boolean available, int finishedTeams, int remainingMatches, List<Integer> freeCourts,
                            List<EarlyTeam> readyTeams, List<EarlyMatch> matches, List<Integer> pendingMatchNumbers,
                            String reason, String manualStatus, List<EarlyTeam> projectedByes, boolean semifinal) {
            this(available, finishedTeams, remainingMatches, freeCourts, readyTeams, matches, pendingMatchNumbers,
                    reason, manualStatus, projectedByes, semifinal, List.of());
        }
    }

    public EarlyPlayoff earlyPlayoff(Long tournamentId, Long firstId, Long secondId) {
        Pair manual = firstId != null && secondId != null ? Pair.of(firstId, secondId) : null;
        List<AmericanoTeam> teams = activePlayoffRanking(tournamentId);
        int total = teams.size();
        if (isQualificationDone(tournamentId)) {
            return earlySemifinal(tournamentId, manual);
        }
        if (total <= PlayoffFormat.MIN_TEAMS_WITH_TABLE || total > PlayoffFormat.MAX_TEAMS_WITH_TABLE
                || !isQualificationStarted(tournamentId) || isQualificationDone(tournamentId)
                || (isPlayoffStarted(tournamentId)
                    && findEarlyRound(tournamentId, EarlyPlayoffSeeding.OPEN_ROUND_NOTE).isEmpty())) {
            return new EarlyPlayoff(false, 0, 0, List.of(), List.of(), List.of(), List.of(), null, null, List.of(), false);
        }

        List<AmericanoMatch> fixtures = matchRepository.findByTournamentIdOrderByRoundIdAscMatchNumberAsc(tournamentId);
        var activeIds = teams.stream().map(AmericanoTeam::getId).collect(Collectors.toSet());
        var scheduled = fixtures.stream()
                .filter(m -> m.getRound().getPhase() == TournamentPhase.QUALIFICATION)
                .filter(m -> m.isCompleted() || m.isActive())
                .filter(m -> m.getTeam1Id() != null && m.getTeam2Id() != null)
                .toList();
        List<Fixture> remaining = scheduled.stream().filter(m -> !m.isCompleted())
                .filter(m -> activeIds.contains(m.getTeam1Id()) && activeIds.contains(m.getTeam2Id()))
                .map(m -> new Fixture(m.getId(), m.getTeam1Id(), m.getTeam2Id())).toList();
        Map<Long, Long> plannedCount = scheduled.stream()
                .filter(m -> m.isCompleted() || (activeIds.contains(m.getTeam1Id()) && activeIds.contains(m.getTeam2Id())))
                .flatMap(m -> Stream.of(m.getTeam1Id(), m.getTeam2Id()))
                .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
        int remainingMatches = (int) teams.stream().mapToLong(t -> Math.max(0, 2 - t.getMatchesPlayed())).sum() / 2;

        var busy = fixtures.stream().filter(m -> m.isActive() || m.getPlayoffStage() != null)
                .flatMap(m -> Stream.of(m.getTeam1Id(), m.getTeam2Id())).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        var busyPlayers = fixtures.stream().filter(AmericanoMatch::isActive)
                .flatMap(m -> Stream.of(m.getTeam1Player1(), m.getTeam1Player2(),
                        m.getTeam2Player1(), m.getTeam2Player2()))
                .filter(Objects::nonNull).map(PlayerPadel::getId).collect(Collectors.toSet());
        var occupiedCourts = fixtures.stream().filter(AmericanoMatch::isInProgress)
                .map(AmericanoMatch::getCourtNumber).filter(Objects::nonNull).collect(Collectors.toSet());
        var freeCourts = IntStream.rangeClosed(1, getConfiguredCourts(tournamentId))
                .filter(court -> !occupiedCourts.contains(court)).boxed().toList();
        var ready = teams.stream().filter(this::isSettled).filter(this::isAttended)
                .filter(t -> t.getPlayer1() != null && (t.getPlayer2() != null || t.getPlayer2Name() != null))
                .filter(t -> !busy.contains(t.getId()))
                .filter(t -> Stream.of(t.getPlayer1(), t.getPlayer2()).filter(Objects::nonNull)
                        .noneMatch(p -> busyPlayers.contains(p.getId()))).toList();
        var eligible = new LinkedHashSet<Pair>();
        for (int i = 0; i < ready.size(); i++) {
            for (int j = i + 1; j < ready.size(); j++) {
                if (!sharePlayer(ready.get(i), ready.get(j))) {
                    eligible.add(Pair.of(ready.get(i).getId(), ready.get(j).getId()));
                }
            }
        }

        boolean completeSchedule = teams.stream().allMatch(t -> plannedCount.getOrDefault(t.getId(), 0L) == 2);
        boolean eligibleManual = manual != null && eligible.contains(manual);
        var result = completeSchedule && !remaining.isEmpty()
                ? new EarlyPlayoffSeeding(matchingEngine).evaluate(standings(teams), remaining,
                    qualifyingOpponents(scheduled, true), eligible, eligibleManual ? manual : null, fixedEarlyPairs(tournamentId))
                : new EarlyPlayoffSeeding.Result(Set.of(), false, false, false);

        var byId = ready.stream().collect(Collectors.toMap(AmericanoTeam::getId, Function.identity()));
        var suggestions = result.stable().stream().filter(pair -> !previousMeeting(fixtures, pair))
                .map(pair -> new EarlyMatch(earlyTeam(byId.get(pair.first())), earlyTeam(byId.get(pair.second()))))
                .toList();
        String reason = !completeSchedule ? "schedule" : eligible.isEmpty() ? "teams"
                : result.limited() ? "limit" : "results";
        String status = manual == null ? null
                : !eligibleManual ? "teams"
                : result.manualBye() ? "bye"
                : !result.exhaustive() ? reason
                : previousMeeting(fixtures, manual) ? "rematch"
                : result.manualRemainderUnsafe() ? "remainder"
                : result.stable().contains(manual) ? "safe"
                : result.exhaustive() ? "override" : reason;
        var pendingMatchNumbers = scheduled.stream().filter(m -> !m.isCompleted())
                .map(AmericanoMatch::getMatchNumber).toList();
        return new EarlyPlayoff(true, (int) teams.stream().filter(this::isSettled).count(),
                remainingMatches, freeCourts, ready.stream().map(this::earlyTeam).toList(), suggestions,
                pendingMatchNumbers, reason, status, EarlyPlayoffSeeding.projectedByes(standings(teams)).stream()
                        .map(id -> teams.stream().filter(team -> id.equals(team.getId())).findFirst().orElseThrow())
                        .map(this::earlyTeam).toList(), false, result.consequences().stream().map(pair ->
                                new EarlyMatch(earlyTeam(teams.stream().filter(t -> t.getId() == pair.first()).findFirst().orElseThrow()),
                                        earlyTeam(teams.stream().filter(t -> t.getId() == pair.second()).findFirst().orElseThrow()))).toList());
    }

    private boolean previousMeeting(List<AmericanoMatch> matches, Pair pair) {
        return matches.stream().anyMatch(match -> match.isCompleted()
                && match.getTeam1Id() != null && match.getTeam2Id() != null
                && pair.equals(Pair.of(match.getTeam1Id(), match.getTeam2Id())));
    }

    private EarlyPlayoff earlySemifinal(Long tournamentId, Pair manual) {
        var quarters = matchRepository.findByTournamentIdAndPlayoffStage(tournamentId, PlayoffStage.QUARTER_FINAL);
        var semifinals = matchRepository.findByTournamentIdAndPlayoffStage(tournamentId, PlayoffStage.SEMI_FINAL);
        int pending = (int) quarters.stream().filter(match -> !match.isCompleted()).count();
        boolean available = quarters.size() == 4 && pending > 0 && pending <= 2
                && semifinals.size() == 2 && semifinals.stream().allMatch(match -> match.getTeam1Id() == null
                        && match.getTeam2Id() == null);
        if (!available) {
            return new EarlyPlayoff(false, 0, 0, List.of(), List.of(), List.of(), List.of(), null, null, List.of(), false);
        }
        var ready = quarters.stream().filter(AmericanoMatch::isCompleted).map(this::winnerOf).filter(Objects::nonNull)
                .filter(this::isAttended).toList();
        var played = matchRepository.findByTournamentIdOrderByRoundIdAscMatchNumberAsc(tournamentId);
        var occupied = getActiveMatches(tournamentId).stream().map(AmericanoMatch::getCourtNumber).collect(Collectors.toSet());
        var courts = IntStream.rangeClosed(1, getConfiguredCourts(tournamentId))
                .filter(court -> !occupied.contains(court)).boxed().toList();
        var pairs = new ArrayList<EarlyMatch>();
        String status = manual == null ? null : "teams";
        for (int first = 0; first < ready.size(); first++) {
            for (int second = first + 1; second < ready.size(); second++) {
                AmericanoTeam a = ready.get(first);
                AmericanoTeam b = ready.get(second);
                if (sharePlayer(a, b)) continue;
                Pair pair = Pair.of(a.getId(), b.getId());
                boolean rematch = previousMeeting(played, pair);
                if (pair.equals(manual)) status = rematch ? "rematch" : "safe";
                if (!rematch) pairs.add(new EarlyMatch(earlyTeam(a), earlyTeam(b)));
            }
        }
        return new EarlyPlayoff(true, ready.size(), pending, courts, ready.stream().map(this::earlyTeam).toList(),
                pairs, List.of(), pairs.isEmpty() ? "rematch" : null, status, List.of(), true);
    }

    @Transactional
    @ConductChange(ConductAction.PLAYOFF)
    public AmericanoMatch confirmEarlyPlayoff(Long tournamentId, Long firstId, Long secondId, Integer court) {
        return confirmEarlyPlayoff(tournamentId, firstId, secondId, court, false);
    }

    @Transactional
    @ConductChange(ConductAction.PLAYOFF)
    public AmericanoMatch confirmEarlyPlayoff(Long tournamentId, Long firstId, Long secondId, Integer court,
                                             boolean approvedOverride) {
        return confirmEarlyPlayoff(tournamentId, firstId, secondId, court, approvedOverride, null);
    }

    @Transactional
    @ConductChange(ConductAction.PLAYOFF)
    public AmericanoMatch confirmEarlyPlayoff(Long tournamentId, Long firstId, Long secondId, Integer court,
                                             boolean approvedOverride, String overrideReason) {
        if (firstId == null || secondId == null || firstId.equals(secondId)) {
            throw new InvalidStateException("team_playoff.early.manual.teams");
        }
        Tournament tournament = getTournament(tournamentId);
        validateTournamentType(tournament);
        var round = findEarlyRound(tournamentId, EarlyPlayoffSeeding.OPEN_ROUND_NOTE);
        var prior = round.or(() -> findEarlyRound(tournamentId, EarlyPlayoffSeeding.CLOSED_ROUND_NOTE))
                .stream().flatMap(value -> matchRepository.findByRoundId(value.getId()).stream())
                .filter(match -> Pair.of(match.getTeam1Id(), match.getTeam2Id()).equals(Pair.of(firstId, secondId)))
                .findFirst();
        if (prior.isPresent()) return prior.get();
        if (isQualificationDone(tournamentId)) {
            var previous = matchRepository.findByTournamentIdAndPlayoffStage(tournamentId, PlayoffStage.SEMI_FINAL)
                    .stream().filter(match -> match.getTeam1Id() != null && match.getTeam2Id() != null
                            && Pair.of(firstId, secondId).equals(Pair.of(match.getTeam1Id(), match.getTeam2Id())))
                    .findFirst();
            if (previous.isPresent()) return previous.get();
        }

        if (approvedOverride && (overrideReason == null || overrideReason.isBlank() || overrideReason.length() > 500)) {
            throw new InvalidStateException("team_playoff.schedule.override_reason");
        }
        EarlyPlayoff state = earlyPlayoff(tournamentId, firstId, secondId);
        if (!state.available() || !("safe".equals(state.manualStatus())
                || (approvedOverride && ("override".equals(state.manualStatus()) || "remainder".equals(state.manualStatus()) || "rematch".equals(state.manualStatus()))
                    && overrideReason != null && !overrideReason.isBlank() && overrideReason.length() <= 500))) {
            throw new InvalidStateException(state.manualStatus() == null ? "team_playoff.early.fixed"
                    : "team_playoff.early.manual." + state.manualStatus());
        }
        if (court != null) {
            validateQualificationPriority(tournamentId);
            validateConfiguredCourt(tournamentId, court);
            validateCourtFree(tournamentId, court);
        }

        AmericanoTeam first = getActiveTeam(firstId);
        AmericanoTeam second = getActiveTeam(secondId);
        AmericanoMatch match;
        if (state.semifinal()) {
            match = matchRepository.findByTournamentIdAndPlayoffStage(tournamentId, PlayoffStage.SEMI_FINAL)
                    .stream().filter(slot -> slot.getTeam1Id() == null && slot.getTeam2Id() == null)
                    .findFirst().orElseThrow();
            match.setTeam1Id(firstId);
            match.setTeam1Player1(first.getPlayer1());
            match.setTeam1Player2(first.getPlayer2());
            match.setTeam2Id(secondId);
            match.setTeam2Player1(second.getPlayer1());
            match.setTeam2Player2(second.getPlayer2());
            match.setNote(first.getDisplayName() + " vs " + second.getDisplayName());
            match.getRound().setStatus(AmericanoRoundStatus.IN_PROGRESS);
            roundRepository.save(match.getRound());
        } else {
            AmericanoRound bracket = round.orElseGet(() -> createRoundOf16(tournament,
                    roundRepository.findMaxRoundNumber(tournamentId).orElse(0) + 1,
                    PlayoffFormat.playInTeams(activePlayoffRanking(tournamentId).size()) / 2,
                    EarlyPlayoffSeeding.OPEN_ROUND_NOTE));
            match = newRoundOf16Match(bracket, first, second, nextMatchNumber(bracket.getId()));
        }
        match.setPairingConfirmed(true);
        match.setPairingOverrideReason(approvedOverride ? overrideReason : null);
        match.setCourtNumber(court);
        if (court == null) {
            queuePlayoffMatch(match);
        } else {
            match.start();
            match.setPlayoffPlayStarted(true);
        }
        AmericanoMatch saved = matchRepository.save(match);
        var update = toMatchDto(saved);
        AfterCommit.run(() -> webSocketService.notifyTeamPlayoffMatchCreated(tournamentId, update));
        return saved;
    }

    private boolean sharePlayer(AmericanoTeam first, AmericanoTeam second) {
        return Stream.of(first.getPlayer1(), first.getPlayer2()).filter(Objects::nonNull)
                .map(PlayerPadel::getId)
                .anyMatch(id -> Stream.of(second.getPlayer1(), second.getPlayer2()).filter(Objects::nonNull)
                        .map(PlayerPadel::getId).anyMatch(id::equals));
    }

    public boolean hasEarlyBracket(Long tournamentId) {
        return roundRepository.findByTournamentIdAndPhase(tournamentId, TournamentPhase.PLAYOFF).stream()
                .anyMatch(round -> EarlyPlayoffSeeding.isEarlyRoundNote(round.getNote()));
    }

    private EarlyTeam earlyTeam(AmericanoTeam team) {
        return new EarlyTeam(team.getId(), team.getTeamNumber(), team.getDisplayName());
    }

    private Optional<AmericanoRound> findEarlyRound(Long tournamentId, String note) {
        return roundRepository.findByTournamentIdAndPhase(tournamentId, TournamentPhase.PLAYOFF).stream()
                .filter(round -> note.equals(round.getNote())).findFirst();
    }

    private void protectEarlyQualification(Long tournamentId) {
        if (findEarlyRound(tournamentId, EarlyPlayoffSeeding.OPEN_ROUND_NOTE).isPresent()) {
            throw new InvalidStateException("team_playoff.early.fixed");
        }
    }

    private void validateConfiguredCourt(Long tournamentId, int court) {
        if (court < 1 || court > getConfiguredCourts(tournamentId)) {
            throw new InvalidStateException("team_playoff.early.court");
        }
    }

    private AmericanoRound createRoundOf16(Tournament tournament, int number, int matchCount, String note) {
        return roundRepository.save(AmericanoRound.builder().tournament(tournament).roundNumber(number)
                .status(AmericanoRoundStatus.IN_PROGRESS).pointsPerMatch(1).isDoubles(true)
                .courts(Math.min(matchCount, getConfiguredCourts(tournament.getId())))
                .phase(TournamentPhase.PLAYOFF).note(note).build());
    }

    private AmericanoMatch newRoundOf16Match(AmericanoRound round, AmericanoTeam first, AmericanoTeam second,
                                             int matchNumber) {
        return AmericanoMatch.builder().round(round).tournament(round.getTournament()).matchNumber(matchNumber)
                .team1Id(first.getId()).team2Id(second.getId())
                .team1Player1(first.getPlayer1()).team1Player2(first.getPlayer2())
                .team2Player1(second.getPlayer1()).team2Player2(second.getPlayer2())
                .isDoubles(true).playoffStage(PlayoffStage.ROUND_OF_16).priority(true)
                .note(first.getDisplayName() + " vs " + second.getDisplayName()).build();
    }

    private List<Standing> standings(List<AmericanoTeam> teams) {
        return teams.stream().map(t -> new Standing(t.getId(), t.getSetsWon(), t.getGamesWon(), t.getGamesLost()))
                .toList();
    }

    private Map<Long, Set<Long>> qualifyingOpponents(List<AmericanoMatch> matches, boolean includeScheduled) {
        Map<Long, Set<Long>> opponents = new HashMap<>();
        matches.stream().filter(m -> m.isCompleted() || includeScheduled)
                .filter(m -> m.getTeam1Id() != null && m.getTeam2Id() != null).forEach(m -> {
                    opponents.computeIfAbsent(m.getTeam1Id(), id -> new HashSet<>()).add(m.getTeam2Id());
                    opponents.computeIfAbsent(m.getTeam2Id(), id -> new HashSet<>()).add(m.getTeam1Id());
                });
        return opponents;
    }

    private Set<Pair> fixedEarlyPairs(Long tournamentId) {
        return findEarlyRound(tournamentId, EarlyPlayoffSeeding.OPEN_ROUND_NOTE)
                .or(() -> findEarlyRound(tournamentId, EarlyPlayoffSeeding.CLOSED_ROUND_NOTE))
                .stream().flatMap(round -> matchRepository.findByRoundId(round.getId()).stream())
                .map(match -> Pair.of(match.getTeam1Id(), match.getTeam2Id())).collect(Collectors.toSet());
    }

    private List<PlayoffMatchingEngine.Pairing> seedRoundOf16(Long tournamentId, List<AmericanoTeam> teams) {
        var qualification = matchRepository.findByTournamentIdAndPhase(tournamentId, TournamentPhase.QUALIFICATION);
        return new EarlyPlayoffSeeding(matchingEngine).roundOf16(standings(teams), qualifyingOpponents(qualification, false), fixedEarlyPairs(tournamentId));
    }

    private List<AmericanoMatch> placeRoundOf16Matches(AmericanoRound round, List<AmericanoTeam> ranked,
            List<PlayoffMatchingEngine.Pairing> pairs, boolean reuse) {
        var teams = ranked.stream().collect(Collectors.toMap(AmericanoTeam::getId, Function.identity()));
        var existing = new HashMap<Pair, AmericanoMatch>();
        if (reuse) {
            matchRepository.findByRoundId(round.getId()).forEach(
                    match -> existing.put(Pair.of(match.getTeam1Id(), match.getTeam2Id()), match));
            if (!pairs.stream().map(Pair::of).collect(Collectors.toSet()).containsAll(existing.keySet())) {
                throw new InvalidStateException("team_playoff.early.fixed");
            }
        }
        List<AmericanoMatch> matches = new ArrayList<>();
        int nextNumber = existing.values().stream().mapToInt(AmericanoMatch::getMatchNumber).max().orElse(0) + 1;
        for (var pair : pairs) {
            var confirmed = existing.get(Pair.of(pair));
            if (confirmed != null) {
                matches.add(confirmed);
                continue;
            }
            var match = newRoundOf16Match(round, teams.get(pair.team1Id()), teams.get(pair.team2Id()),
                    reuse ? nextNumber++ : matches.size() + 1);
            if (!reuse) match.setPairingConfirmed(true);
            if (reuse || match.getMatchNumber() > getConfiguredCourts(round.getTournament().getId())) {
                queuePlayoffMatch(match);
            } else {
                match.setStatus(AmericanoRoundStatus.IN_PROGRESS);
                match.setCourtNumber(match.getMatchNumber());
            }
            matches.add(match);
        }
        return matches;
    }

    private void finishEarlyBracket(AmericanoRound round, List<AmericanoTeam> ranked) {
        round.setNote(EarlyPlayoffSeeding.CLOSED_ROUND_NOTE);
        roundRepository.save(round);
        Tournament tournament = round.getTournament();
        if (ranked.size() < PlayoffFormat.MAX_TEAMS_WITH_TABLE) {
            initPlayoffWithPlayIn(tournament, ranked, round.getRoundNumber(), round);
        } else {
            var completedBracket = placeRoundOf16Matches(round, ranked, seedRoundOf16(tournament.getId(), ranked), true);
            matchRepository.saveAll(completedBracket);
            createTbdPlayoffRounds(tournament, PlayoffStage.QUARTER_FINAL, round.getRoundNumber() + 1, 4);
        }
        tryAutoCompleteRound(round.getId());
    }

    private void queuePlayoffMatch(AmericanoMatch match) {
        match.setCourtNumber(null);
        match.setStatus(AmericanoRoundStatus.QUEUED);
    }

    private void makePlayoffMatchReady(AmericanoMatch match) {
        if (findEarlyRound(match.getTournament().getId(), EarlyPlayoffSeeding.CLOSED_ROUND_NOTE).isPresent()) {
            queuePlayoffMatch(match);
        } else {
            match.setStatus(AmericanoRoundStatus.IN_PROGRESS);
        }
    }

    /**
     * Инициализирует плей-офф на основе квалификационного рейтинга.
     * Для семи команд первое место проходит в полуфинал, остальные играют четвертьфинал.
     */
    @Transactional
    @ConductChange(ConductAction.PLAYOFF)
    public void initPlayoff(Long tournamentId) {
        Tournament tournament = getTournament(tournamentId);
        validateTournamentType(tournament);

        if (isPlayoffStarted(tournamentId)) {
            throw new InvalidStateException("El playoff ya fue inicializado");
        }

        if (!canInitPlayoff(tournamentId)) {
            throw new InvalidStateException("Aún no hay suficientes equipos clasificados para iniciar el playoff");
        }

        List<AmericanoTeam> ranked = activePlayoffRanking(tournamentId);
        int total = ranked.size();
        int qualRounds = roundRepository.findMaxRoundNumber(tournamentId).orElse(0);
        int roundNumber = qualRounds + 1;

        if (total == 7) {
            initSevenTeamPlayoff(tournament, ranked, roundNumber);
            return;
        }

        // Для 9–15 команд часть проходит в 1/4 напрямую, остальные — через play-in
        // (1/8 финала). 8 и 16 команд — точные степени двойки, укладываются в схему ниже.
        if (total > PlayoffFormat.MIN_TEAMS_WITH_TABLE && total < PlayoffFormat.MAX_TEAMS_WITH_TABLE) {
            initPlayoffWithPlayIn(tournament, ranked, roundNumber, null);
            return;
        }

        int n = largestPowerOf2(total);
        if (n < 2) {
            throw new InvalidStateException("Se necesitan al menos 2 equipos para el playoff");
        }

        List<AmericanoTeam> seeded = ranked.subList(0, n);
        log.info("Playoff: {} teams seeded (top {} of {})", n, n, total);

        // Определяем стадию первого раунда
        PlayoffStage firstStage = playoffStageFor(n);

        // Создаём все матчи плей-офф (BYE-матчи тоже, с TBD)
        createPlayoffRound(tournament, seeded, firstStage, roundNumber);
    }

    private void initSevenTeamPlayoff(Tournament tournament, List<AmericanoTeam> ranked, int roundNumber) {
        createPlayoffRound(tournament, ranked.subList(1, ranked.size()), PlayoffStage.QUARTER_FINAL, roundNumber);
        var semifinal = matchRepository.findByTournamentIdAndPlayoffStage(tournament.getId(), PlayoffStage.SEMI_FINAL)
                .stream().min(Comparator.comparing(AmericanoMatch::getMatchNumber)).orElseThrow();
        var direct = ranked.get(0);
        semifinal.setTeam1Id(direct.getId());
        semifinal.setTeam1Player1(direct.getPlayer1());
        semifinal.setTeam1Player2(direct.getPlayer2());
        semifinal.setCourtNumber(null);
        matchRepository.save(semifinal);
    }

    /**
     * Пересобирает плей-офф заново по актуальному квалификационному рейтингу. Нужно, потому что
     * {@link #submitQualResult} (исправление уже сохранённого результата квалификации) не трогает
     * созданные PLAYOFF-матчи: если координатор исправил счёт после формирования плей-офф, сетка
     * осталась бы построена по старым посевным местам. Доступно, только пока ни один матч
     * плей-офф не завершён — иначе пришлось бы стирать реально сыгранный результат.
     */
    @Transactional
    @ConductChange(ConductAction.REGENERATE_PLAYOFF)
    public void regeneratePlayoff(Long tournamentId) {
        Tournament tournament = getTournament(tournamentId);
        validateTournamentType(tournament);
        protectEarlyQualification(tournamentId);

        if (!isPlayoffStarted(tournamentId)) {
            throw new InvalidStateException("El playoff aún no fue inicializado");
        }

        List<AmericanoMatch> playoffMatches = matchRepository
                .findByTournamentIdAndPhase(tournamentId, TournamentPhase.PLAYOFF);
        if (playoffMatches.stream().anyMatch(PlayoffPairExchange::scoredOrStarted)) {
            throw new InvalidStateException("admin.playoff.swap.regen_blocked");
        }

        List<AmericanoRound> playoffRounds = roundRepository
                .findByTournamentIdAndPhase(tournamentId, TournamentPhase.PLAYOFF);

        matchRepository.deleteAll(playoffMatches);
        roundRepository.deleteAll(playoffRounds);
        log.info("Playoff regenerated for tournament {}: removed {} rounds / {} matches, re-seeding",
                tournamentId, playoffRounds.size(), playoffMatches.size());

        initPlayoff(tournamentId);
    }

    /**
     * Плей-офф для 9–15 команд: часть команд проходит в четвертьфинал напрямую по итогам
     * квалификации, остальные сначала играют 1/8 финала (play-in). Каждый play-in матч сразу
     * привязан к конкретному свободному слоту четвертьфинала (nextMatchId/nextMatchSlot вместо
     * ожидания всей стадии, как в {@link #tryFormNextPlayoffStage}).
     * Четвертьфинал всегда даёт ровно 8 слотов: direct + playInTeams/2 == 8.
     */
    private void initPlayoffWithPlayIn(Tournament tournament, List<AmericanoTeam> ranked, int roundNumber,
                                           AmericanoRound existingRound) {
        Long tournamentId = tournament.getId();
        int total = ranked.size();
        int direct = PlayoffFormat.directToQuarterFinal(total);
        List<AmericanoTeam> directTeams = ranked.subList(0, direct);
        int playInCount = PlayoffFormat.playInTeams(total);
        log.info("Playoff con play-in: {} equipos, {} directo a 1/4, {} en 1/8 ({} partidos)",
                total, direct, playInCount, playInCount / 2);

        // 8 виртуальных посевных слотов: 1..direct — реальные команды, остальные — TBD (победитель 1/8).
        AmericanoTeam[] slotTeam = new AmericanoTeam[9]; // индексы 1..8
        for (int i = 0; i < direct; i++) {
            slotTeam[i + 1] = directTeams.get(i);
        }
        warnAboutDirectPairRematches(tournamentId, slotTeam, direct);

        AmericanoRound qfRound = AmericanoRound.builder()
                .tournament(tournament)
                .roundNumber(roundNumber + 1)
                .status(AmericanoRoundStatus.PENDING)
                .pointsPerMatch(1)
                .isDoubles(true)
                .courts(4)
                .phase(TournamentPhase.PLAYOFF)
                .note(PlayoffStage.QUARTER_FINAL.name())
                .build();
        qfRound = roundRepository.save(qfRound);

        // Базовая модель посева — 1-е место с 8-м, 2-е с 7-м, 3-е с 6-м, 4-е с 5-м.
        int[][] crossing = {{1, 8}, {2, 7}, {3, 6}, {4, 5}};
        Map<Integer, AmericanoMatch> qfMatchBySlot = new HashMap<>();
        Map<Integer, Integer> qfSlotNumBySlot = new HashMap<>();
        List<AmericanoMatch> qfMatches = new ArrayList<>();

        for (int i = 0; i < crossing.length; i++) {
            int seedA = crossing[i][0];
            int seedB = crossing[i][1];
            AmericanoTeam a = slotTeam[seedA];
            AmericanoTeam b = slotTeam[seedB];

            AmericanoMatch match = AmericanoMatch.builder()
                    .round(qfRound)
                    .tournament(tournament)
                    .matchNumber(i + 1)
                    .isDoubles(true)
                    .status(AmericanoRoundStatus.PENDING)
                    .courtNumber(null)
                    .playoffStage(PlayoffStage.QUARTER_FINAL)
                    .note((a != null ? a.getDisplayName() : "TBD — Ganador 1/8")
                            + " vs " + (b != null ? b.getDisplayName() : "TBD — Ganador 1/8"))
                    .build();
            if (a != null) {
                match.setTeam1Id(a.getId());
                match.setTeam1Player1(a.getPlayer1());
                match.setTeam1Player2(a.getPlayer2());
            }
            if (b != null) {
                match.setTeam2Id(b.getId());
                match.setTeam2Player1(b.getPlayer1());
                match.setTeam2Player2(b.getPlayer2());
            }
            qfMatches.add(match);
            qfMatchBySlot.put(seedA, match);
            qfSlotNumBySlot.put(seedA, 1);
            qfMatchBySlot.put(seedB, match);
            qfSlotNumBySlot.put(seedB, 2);
        }
        if (existingRound != null) {
            qfMatches.stream().filter(AmericanoMatch::isInProgress).forEach(this::queuePlayoffMatch);
            if (qfMatches.stream().anyMatch(AmericanoMatch::isQueued)) {
                qfRound.setStatus(AmericanoRoundStatus.IN_PROGRESS);
                roundRepository.save(qfRound);
            }
        }
        matchRepository.saveAll(qfMatches);
        if (qfMatches.stream().anyMatch(AmericanoMatch::isInProgress)) {
            qfRound.setStatus(AmericanoRoundStatus.IN_PROGRESS);
            roundRepository.save(qfRound);
        }

        // Play-in (1/8 финала): пары — тем же движком, что и обычный QF-посев (анти-реванш, посев).
        // Победитель каждой пары привязывается к конкретному QF-слоту: сильнейшая play-in-команда
        // получает лучший из оставшихся слотов.
        List<PlayoffMatchingEngine.Pairing> orderedPairings = seedRoundOf16(tournamentId, ranked);

        AmericanoRound playInRound = existingRound == null
                ? createRoundOf16(tournament, roundNumber, orderedPairings.size(), PlayoffStage.ROUND_OF_16.name())
                : existingRound;

        List<AmericanoMatch> playInMatches = placeRoundOf16Matches(playInRound, ranked, orderedPairings,
                existingRound != null);
        for (int i = 0; i < playInMatches.size(); i++) {
            int seed = direct + 1 + i;
            AmericanoMatch match = playInMatches.get(i);
            match.setNextMatchId(qfMatchBySlot.get(seed).getId());
            match.setNextMatchSlot(qfSlotNumBySlot.get(seed));
        }
        matchRepository.saveAll(playInMatches);
        quarterFinals.refresh(tournamentId);
        if (existingRound != null) {
            playInMatches.stream().filter(AmericanoMatch::isCompleted).forEach(this::advanceToLinkedSlot);
        }

        // Полуфинал и финал — полностью TBD, как и в обычной схеме; заполняются движком после QF
        // (см. tryFormNextPlayoffStage/seedNextPlayoffStage — эта часть цепочки не меняется).
        createTbdPlayoffRounds(tournament, PlayoffStage.SEMI_FINAL, roundNumber + 2, 2);
    }

    /**
     * Предупреждает координатора, если пара из двух напрямую прошедших команд
     * (оба слота известны сразу при посеве QF) уже встречалась в квалификации. В отличие от
     * play-in-пар и переходов QF→SF/SF→Final, эти пары фиксируются сразу при посеве и не
     * пересчитываются движком подбора соперников — координатор может вручную поменять команду
     * в матче ({@link #changeMatchTeam}), если предупреждение того требует.
     */
    private void warnAboutDirectPairRematches(Long tournamentId, AmericanoTeam[] slotTeam, int direct) {
        Map<Long, Set<Long>> priorOpponents = buildPriorOpponentsMap(tournamentId);
        int[][] crossing = {{1, 8}, {2, 7}, {3, 6}, {4, 5}};
        for (int[] pair : crossing) {
            if (pair[0] > direct || pair[1] > direct) continue;
            AmericanoTeam a = slotTeam[pair[0]];
            AmericanoTeam b = slotTeam[pair[1]];
            if (priorOpponents.getOrDefault(a.getId(), Set.of()).contains(b.getId())) {
                log.warn("Playoff QF seeding for tournament {}: direct pair {} vs {} already played in qualification",
                        tournamentId, a.getDisplayName(), b.getDisplayName());
            }
        }
    }

    /**
     * Сохраняет результат плей-офф матча и заполняет следующий раунд.
     */
    @Transactional
    @ConductChange(value = ConductAction.RESULT, subject = ConductSubject.AMERICANO_MATCH)
    public AmericanoMatch submitPlayoffResult(Long matchId, int team1Games, int team2Games) {
        return savePlayoffResult(requireMatch(matchId), team1Games, team2Games);
    }

    @Transactional
    @ConductChange(value = ConductAction.RESULT, subject = ConductSubject.AMERICANO_MATCH)
    public AmericanoMatch submitPlayoffResultForPair(Long matchId, int team1Games, int team2Games,
                                                     Long expectedTeam1, Long expectedTeam2) {
        AmericanoMatch match = requireMatch(matchId);
        if ((Boolean.TRUE.equals(match.getPlayoffPairChanged()) || expectedTeam1 != null || expectedTeam2 != null)
                && (!Objects.equals(expectedTeam1, match.getTeam1Id()) || !Objects.equals(expectedTeam2, match.getTeam2Id()))) {
            throw new InvalidStateException("conduct.history.stale");
        }
        return savePlayoffResult(match, team1Games, team2Games);
    }

    private AmericanoMatch requireMatch(Long matchId) {
        return matchRepository.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("Match not found: " + matchId));
    }

    private AmericanoMatch savePlayoffResult(AmericanoMatch match, int team1Games, int team2Games) {
        if (match.getPlayoffStage() == null || match.getRound().getPhase() != TournamentPhase.PLAYOFF) {
            throw new InvalidStateException("team_playoff.early.invalid_playoff");
        }
        if (team1Games == team2Games) {
            throw new InvalidStateException("No se permiten empates en playoff");
        }
        if (!match.isCompleted() && !match.isInProgress()) {
            throw new InvalidStateException("team_playoff.early.play_on_court");
        }

        boolean correction = match.isCompleted();
        boolean sameWinner = correction && (match.getTeam1Games() > match.getTeam2Games()) == (team1Games > team2Games);
        if (correction) {
            if (sameScore(match, team1Games, team2Games)) {
                return match;
            }
            if (!sameWinner && hasSeededDependentMatch(match)) {
                throw new InvalidStateException("conduct.history.playoff_dependency");
            }
        }

        if (!match.isCompleted() && match.getCompletedAt() == null) {
            match.setCompletedAt(LocalDateTime.now());
        }
        match.setTeam1Games(team1Games);
        match.setTeam2Games(team2Games);
        match.setTeam1Score(team1Games > team2Games ? 1 : 0);
        match.setTeam2Score(team2Games > team1Games ? 1 : 0);
        match.setStatus(AmericanoRoundStatus.COMPLETED);
        matchRepository.save(match);
        webSocketService.notifyTeamPlayoffMatchCompleted(match.getTournament().getId(), toMatchDto(match));

        if (sameWinner) {
            return match;
        }
        if (EarlyPlayoffSeeding.OPEN_ROUND_NOTE.equals(match.getRound().getNote())) {
            return match;
        }
        if (match.getPlayoffStage() == PlayoffStage.ROUND_OF_16) {
            quarterFinals.refresh(match.getTournament().getId());
        } else if (match.getNextMatchId() != null) {
            // Play-in матч: слот в четвертьфинале уже зафиксирован при посеве — не ждём
            // остальные play-in матчи.
            advanceToLinkedSlot(match);
        } else {
            // Как только все матчи текущей стадии сыграны — формируем пары следующей стадии
            tryFormNextPlayoffStage(match);
        }

        tryAutoCompleteRound(match.getRound().getId());

        return match;
    }

    private boolean sameScore(AmericanoMatch match, int team1Games, int team2Games) {
        return Objects.equals(match.getTeam1Games(), team1Games) && Objects.equals(match.getTeam2Games(), team2Games);
    }

    void advanceAfterPairCorrection(AmericanoMatch match) {
        if (match.getPlayoffStage() == PlayoffStage.ROUND_OF_16) quarterFinals.refresh(match.getTournament().getId());
        else tryFormNextPlayoffStage(match);
        tryAutoCompleteRound(match.getRound().getId());
    }

    private boolean hasSeededDependentMatch(AmericanoMatch match) {
        if (match.getNextMatchId() != null) {
            return true;
        }
        PlayoffStage stage = match.getPlayoffStage();
        PlayoffStage next = stage == null ? null : nextStage(stage);
        return next != null && matchRepository.findByTournamentIdAndPlayoffStage(match.getTournament().getId(), next)
                .stream().anyMatch(nextMatch -> (nextMatch.getTeam1Id() != null || nextMatch.getTeam2Id() != null)
                        && !hasDirectSemifinalTeam(nextMatch));
    }

    /**
     * Play-in матч завершён — переносит победителя в заранее привязанный слот четвертьфинала
     * (nextMatchId/nextMatchSlot), не дожидаясь остальных play-in матчей. Перед этим проверяет,
     * не повторная ли это встреча с ожидающей командой, и если да — пытается обменять её местами
     * с другой уже укомплектованной парой четвертьфинала.
     */
    private void advanceToLinkedSlot(AmericanoMatch playInMatch) {
        quarterFinals.refresh(playInMatch.getTournament().getId());
    }

    // ═══════════════════════════════════════════════════════════════════════
    // РЕЙТИНГ
    // ═══════════════════════════════════════════════════════════════════════

    public TeamAmericanoRankingDto getQualRanking(Long tournamentId) {
        var tournament = getTournament(tournamentId);
        var teams = teamRepository.findPlayoffRankingByTournamentId(tournamentId);
        var allMatches = matchRepository.findByTournamentIdOrderByRoundIdAscMatchNumberAsc(tournamentId);
        var rounds = roundRepository.findByTournamentIdAndPhase(tournamentId, TournamentPhase.QUALIFICATION);
        var queue = getQueue(tournamentId).stream().filter(m -> m.getPlayoffStage() == null).toList();
        var byId = teams.stream().collect(Collectors.toMap(AmericanoTeam::getId, Function.identity()));
        var ranking = IntStream.range(0, teams.size()).mapToObj(index -> {
            var team = teams.get(index);
            var dto = toDto(team);
            var matches = allMatches.stream().filter(match -> team.getId().equals(match.getTeam1Id())
                    || team.getId().equals(match.getTeam2Id())).toList();
            applyTournamentStatus(dto, team, matches, queue, byId);
            dto.setCurrentPosition(index + 1);
            applyQualBreakdown(dto, team.getId(), matches);
            return dto;
        }).toList();
        return TeamAmericanoRankingDto.builder().tournamentId(tournament.getId()).tournamentName(tournament.getNombre())
                .totalRounds(rounds.size()).completedRounds((int) rounds.stream().filter(AmericanoRound::isCompleted).count())
                .totalTeams(teams.size()).isFinished(!rounds.isEmpty() && rounds.stream().allMatch(AmericanoRound::isCompleted))
                .ranking(ranking).build();
    }

    public List<AmericanoRound> getQualRounds(Long tournamentId) {
        return roundRepository.findByTournamentIdAndPhase(tournamentId, TournamentPhase.QUALIFICATION);
    }

    /**
     * Номер квалификационного матча ("1-й"/"2-й") отдельно для каждой из двух команд матча —
     * в отличие от {@link AmericanoMatch#getMatchNumber()} (сквозной номер в рамках раунда).
     * Нужен, чтобы в карточке ввода счёта было видно, какой это по счёту матч именно для пары.
     * Считается по всем квалификационным матчам турнира, включая незавершённые (в отличие от
     * {@link #applyQualBreakdown}, который нужен только для итоговой таблицы).
     * Возвращает matchId -> [ordinal команды 1, ordinal команды 2] (0, если слот не занят).
     */
    public Map<Long, int[]> computeQualMatchOrdinals(Long tournamentId) {
        List<AmericanoMatch> qualMatches = matchRepository
                .findByTournamentIdAndPhase(tournamentId, TournamentPhase.QUALIFICATION);

        Map<Long, List<AmericanoMatch>> matchesByTeam = new HashMap<>();
        for (AmericanoMatch m : qualMatches) {
            if (m.getTeam1Id() != null) {
                matchesByTeam.computeIfAbsent(m.getTeam1Id(), k -> new ArrayList<>()).add(m);
            }
            if (m.getTeam2Id() != null) {
                matchesByTeam.computeIfAbsent(m.getTeam2Id(), k -> new ArrayList<>()).add(m);
            }
        }

        Map<Long, Map<Long, Integer>> ordinalByTeamThenMatch = new HashMap<>();
        matchesByTeam.forEach((teamId, matches) -> {
            List<AmericanoMatch> sorted = matches.stream()
                    .sorted(Comparator.comparing(AmericanoMatch::getMatchNumber))
                    .toList();
            Map<Long, Integer> ordinals = new HashMap<>();
            for (int i = 0; i < sorted.size(); i++) {
                ordinals.put(sorted.get(i).getId(), i + 1);
            }
            ordinalByTeamThenMatch.put(teamId, ordinals);
        });

        Map<Long, int[]> result = new HashMap<>();
        for (AmericanoMatch m : qualMatches) {
            int ordinal1 = m.getTeam1Id() != null
                    ? ordinalByTeamThenMatch.getOrDefault(m.getTeam1Id(), Map.of()).getOrDefault(m.getId(), 0)
                    : 0;
            int ordinal2 = m.getTeam2Id() != null
                    ? ordinalByTeamThenMatch.getOrDefault(m.getTeam2Id(), Map.of()).getOrDefault(m.getId(), 0)
                    : 0;
            result.put(m.getId(), new int[]{ordinal1, ordinal2});
        }
        return result;
    }

    public List<AmericanoRound> getPlayoffRounds(Long tournamentId) {
        return roundRepository.findByTournamentIdAndPhase(tournamentId, TournamentPhase.PLAYOFF);
    }

    public List<AmericanoMatch> getPlayoffMatches(Long tournamentId) {
        return matchRepository.findByTournamentIdAndPhase(tournamentId, TournamentPhase.PLAYOFF);
    }

    // ═══════════════════════════════════════════════════════════════════════
    // ДОСКА КОРТОВ (court board) — court-driven распределение
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Число кортов, сконфигурированное для турнира — берётся из раунда квалификации,
     * если он уже создан (см. {@link #initQualification}), иначе используется значение по умолчанию.
     */
    public int getConfiguredCourts(Long tournamentId) {
        return roundRepository.findByTournamentIdAndPhase(tournamentId, TournamentPhase.QUALIFICATION)
                .stream()
                .findFirst()
                .map(AmericanoRound::getCourts)
                .orElse(DEFAULT_COURTS);
    }

    /** Все матчи турнира, которые сейчас идут (любой фазы) — используется для определения занятости кортов. */
    public List<AmericanoMatch> getActiveMatches(Long tournamentId) {
        return matchRepository.findByTournamentIdOrderByRoundIdAscMatchNumberAsc(tournamentId)
                .stream()
                .filter(AmericanoMatch::isInProgress)
                .toList();
    }

    /**
     * Команды, доступные для назначения на корт прямо сейчас: активны, отмечены присутствующими
     * (оплата на доступность не влияет), не заняты в другом матче и не выбрали лимит
     * в 2 квалификационных матча.
     */
    public List<AmericanoTeamDto> getAvailableTeamsForQualification(Long tournamentId) {
        return teamRepository.findByTournamentIdAndStatus(tournamentId, AmericanoPlayerStatus.ACTIVE)
                .stream()
                .filter(this::isAttended)
                .filter(t -> hasQualificationCapacity(tournamentId, t.getId()))
                .map(this::toDto)
                .toList();
    }

    public record QualificationTeamGroups(
            List<AmericanoTeamDto> notPlayedFirstMatch,
            List<AmericanoTeamDto> awaitingSecondMatch,
            List<AmericanoTeamDto> qualificationDone) {
    }

    /**
     * Те же команды, что и {@link #getAvailableTeamsForQualification}, но разбитые на 3 группы
     * для координатора: ещё не сыгравшие ни одного матча (высший приоритет), ожидающие 2-й матч
     * (для них на DTO заполнены {@code matchesWon}/{@code matchesLost} — итог 1-го матча)
     * и завершившие оба квалификационных матча (только для информации, не для выбора).
     */
    public QualificationTeamGroups getQualificationTeamGroups(Long tournamentId) {
        List<AmericanoTeamDto> notPlayed = teamsWithoutQualMatch(tournamentId).stream()
                .map(this::toDto)
                .toList();

        List<AmericanoTeamDto> awaitingSecond = teamsAwaitingSecondQualMatch(tournamentId).stream()
                .sorted(Comparator.comparing(AmericanoTeam::getTeamNumber))
                .map(this::toDto)
                .toList();

        List<AmericanoTeamDto> done = teamRepository.findByTournamentIdAndStatus(tournamentId, AmericanoPlayerStatus.ACTIVE)
                .stream()
                .filter(t -> getTeamQualMatches(tournamentId, t.getId()).stream()
                        .filter(AmericanoMatch::isCompleted).count() >= 2)
                .sorted(Comparator.comparing(AmericanoTeam::getTeamNumber))
                .map(this::toDto)
                .toList();

        return new QualificationTeamGroups(notPlayed, awaitingSecond, done);
    }

    /**
     * Предлагает соперника для 2-го тура квалификации команде, только что завершившей 1-й матч:
     * с тем же результатом (победа/поражение), ещё не сыгравшего 2-й матч и не занятого прямо
     * сейчас. При нечётном числе команд правило переопределяется: проигравший приоритетно
     * встречается с "дополнительной" командой и получает свой 2-й матч раньше, а не ждёт партнёра
     * с тем же результатом; победитель ищет соперника по обычному правилу. Иначе — через
     * {@link QualificationPairing}: если для команды не нашлось партнёра с тем же результатом,
     * победители и проигравшие пересчитываются батчем, чтобы два "хвостовых" исключения
     * не сводились друг с другом.
     * Ничего не создаёт — координатор подтверждает пару или назначает другую вручную.
     */
    public Optional<AmericanoTeamDto> suggestSecondRoundOpponent(Long tournamentId, Long teamId) {
        return suggestSecondRoundPairings(tournamentId).stream()
                .filter(p -> p.getTeam1().getId().equals(teamId) || p.getTeam2().getId().equals(teamId))
                .findFirst().map(p -> p.getTeam1().getId().equals(teamId) ? p.getTeam2() : p.getTeam1());
    }

    /**
     * Формирует пары для всех команд, ожидающих соперника прямо сейчас.
     * Используется доской кортов, чтобы не предлагать одну и ту же команду на два корта сразу.
     * <p>
     * Приоритет команд, ещё не сыгравших ни одного матча, абсолютный: пока таких команд ≥2,
     * предложения W-W/L-L для 2-го тура квалификации не формируются ("0 матчей → сначала дать
     * первый матч всем командам"). Если после разбивки на пары остаётся ровно 1 такая команда,
     * действует правило "дополнительной" команды (пара с проигравшим, а не с победителем первого
     * завершившегося матча). Только когда команд без матчей не осталось — обычные W-W/L-L
     * предложения 2-го тура.
     */
    public List<AmericanoMatchSuggestionDto> suggestSecondRoundPairings(Long tournamentId) {
        var state = qualificationScheduling.snapshot(tournamentId, null);
        var byId = state.teams().stream().collect(Collectors.toMap(AmericanoTeam::getId, Function.identity()));
        return QualificationSchedule.suggest(state.inputs(), state.meetings()).stream().map(pair -> {
            var first = toDto(byId.get(pair.first()));
            var second = toDto(byId.get(pair.second()));
            applyWaiting(first, state.waiting().get(pair.first()));
            applyWaiting(second, state.waiting().get(pair.second()));
            return AmericanoMatchSuggestionDto.builder().team1(first).team2(second)
                    .firstMatch(pair.firstMatch()).priority(pair.extra()).mixed(pair.mixed()).build();
        }).toList();
    }

    private static Long currentWaiting(Map<Long, TeamWaiting.Waiting> waiting, Long teamId) {
        return Optional.ofNullable(waiting.get(teamId)).map(TeamWaiting.Waiting::currentSeconds).orElse(null);
    }

    private static java.time.OffsetDateTime waitingTimestamp(LocalDateTime time) {
        return time == null ? null : time.atZone(java.time.ZoneId.systemDefault()).toOffsetDateTime();
    }

    public record TeamPause(Long previousMatchId, Long nextMatchId, String fromStage, String toStage,
                            java.time.OffsetDateTime since, java.time.OffsetDateTime until, Long seconds, boolean current) {}
    public record TeamWait(long teamId, int number, Long currentSeconds, long maximumSeconds, long totalSeconds,
                           LocalDateTime since, String reason, Long firstSeconds, boolean complete, String state,
                           List<TeamPause> intervals) {}
    public record SchedulingState(LocalDateTime serverTime, List<TeamWait> teams, boolean completable, List<Long> affectedTeams) {}

    public SchedulingState qualificationSchedulingState(long tournamentId) {
        var state = qualificationScheduling.snapshot(tournamentId, null);
        var recommendations = QualificationSchedule.suggest(state.inputs(), state.meetings());
        var remaining = QualificationSchedule.remaining(state.inputs(), state.meetings());
        var selected = recommendations.stream().flatMap(p -> Stream.of(p.first(), p.second())).collect(Collectors.toSet());
        var waits = state.teams().stream().map(entity -> {
            var wait = state.waiting().get(entity.getId());
            boolean ready = state.inputs().stream().anyMatch(t -> t.id() == entity.getId() && t.ready());
            String reason = "finished".equals(wait.state()) ? "finished" : !isAttended(entity) ? "not_arrived" : !ready ? "unavailable"
                    : !remaining.safe() ? "manual_required" : selected.contains(entity.getId()) ? "recommended" : "preserve_remainder";
            return new TeamWait(entity.getId(), entity.getTeamNumber(), wait.currentSeconds(), wait.maximumSeconds(),
                    wait.totalSeconds(), wait.since(), reason, wait.firstSeconds(), wait.complete(), wait.state(),
                    wait.intervals().stream().map(p -> new TeamPause(p.previousMatchId(), p.nextMatchId(), p.fromStage(),
                            p.toStage(), waitingTimestamp(p.since()), waitingTimestamp(p.until()), p.seconds(), p.current())).toList());
        }).toList();
        var affected = state.inputs().stream().filter(team -> remaining.stranded().contains(team.id()))
                .map(team -> (long) team.number()).sorted().toList();
        return new SchedulingState(LocalDateTime.now(), waits, remaining.safe(), affected);
    }

    public record PairSafety(boolean safe, List<Long> affectedTeams) {}

    PairSafety playoffPairSafety(long tournamentId, PlayoffStage stage, Set<Long> replaced,
                                List<PlayoffPairExchange.Pair> proposed) {
        var pairs = proposed.stream().map(p -> QualificationCompletion.Pair.of(p.first().id(), p.second().id()))
                .collect(Collectors.toSet());
        var opponents = buildPriorOpponentsMap(tournamentId);
        boolean safe = pairs.stream().noneMatch(p -> opponents.getOrDefault(p.first(), Set.of()).contains(p.second()));
        if (safe && stage == PlayoffStage.QUARTER_FINAL) safe = quarterFinals.safeChanges(tournamentId, replaced, pairs);
        if (safe && stage == PlayoffStage.ROUND_OF_16) {
            var fixed = matchRepository.findByTournamentIdAndPlayoffStage(tournamentId, stage).stream()
                    .filter(m -> !replaced.contains(m.getId()) && Boolean.TRUE.equals(m.getPairingConfirmed()))
                    .map(m -> Pair.of(m.getTeam1Id(), m.getTeam2Id())).collect(Collectors.toSet());
            pairs.forEach(p -> fixed.add(Pair.of(p.first(), p.second())));
            var engine = new EarlyPlayoffSeeding(matchingEngine);
            var teams = activePlayoffRanking(tournamentId);
            var pending = matchRepository.findByTournamentIdAndPhase(tournamentId, TournamentPhase.QUALIFICATION)
                    .stream().filter(m -> !m.isCompleted()).map(m -> new Fixture(m.getId(), m.getTeam1Id(), m.getTeam2Id())).toList();
            if (isQualificationDone(tournamentId)) {
                safe = engine.roundOf16(standings(teams), opponents, fixed).stream()
                        .noneMatch(p -> opponents.getOrDefault(p.team1Id(), Set.of()).contains(p.team2Id()));
            } else {
                var result = engine.evaluate(standings(teams), pending, opponents, fixed, null, fixed);
                safe = result.exhaustive() && !result.limited() && !result.manualRemainderUnsafe();
            }
        }
        return new PairSafety(safe, safe ? List.of() : proposed.stream()
                .flatMap(p -> Stream.of(p.first().number().longValue(), p.second().number().longValue())).distinct().sorted().toList());
    }

    void validateParticipantsReady(AmericanoMatch match) {
        if (!isAttended(getActiveTeam(match.getTeam1Id())) || !isAttended(getActiveTeam(match.getTeam2Id()))) {
            throw new InvalidStateException("team_playoff.early.manual.teams");
        }
    }

    void validatePlayoffStart(AmericanoMatch match) {
        validateQualificationPriority(match.getTournament().getId());
        quarterFinals.validateConfirmation(match);
    }

    public void validateQualificationPriority(long tournamentId) {
        if (!isQualificationDone(tournamentId) && (!suggestSecondRoundPairings(tournamentId).isEmpty()
                || matchRepository.findByTournamentIdOrderByRoundIdAscMatchNumberAsc(tournamentId).stream()
                    .anyMatch(m -> m.getPlayoffStage() == null && m.isQueued()
                            && isAttended(getActiveTeam(m.getTeam1Id())) && isAttended(getActiveTeam(m.getTeam2Id()))))) {
            throw new InvalidStateException("team_playoff.schedule.qualification_priority");
        }
    }

    @Transactional
    @ConductChange(value = ConductAction.MATCH_TEAMS, subject = ConductSubject.AMERICANO_MATCH)
    public AmericanoMatch confirmPlayoffPair(Long matchId, boolean approvedOverride, String reason) {
        var match = matchRepository.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("Match not found"));
        if (match.isCompleted() || Boolean.TRUE.equals(match.getPlayoffPlayStarted()) || match.getPlayoffStage() == null
                || match.getTeam1Id() == null || match.getTeam2Id() == null) {
            throw new InvalidStateException("team_playoff.early.fixed");
        }
        if (approvedOverride) {
            if (reason == null || reason.isBlank() || reason.length() > 500) {
                throw new InvalidStateException("team_playoff.schedule.override_reason");
            }
            match.setPairingOverrideReason(reason);
        }
        quarterFinals.validateConfirmation(match);
        match.setPairingConfirmed(true);
        if (match.getStatus() == AmericanoRoundStatus.PENDING) {
            match.setStatus(AmericanoRoundStatus.QUEUED);
            match.setCourtNumber(null);
        }
        return matchRepository.save(match);
    }

    public TeamQualificationScheduling.Preview qualificationPreview(Long tournamentId, Long first, Long second, Long matchId) {
        return qualificationScheduling.preview(tournamentId, first, second, matchId);
    }

    private void applyWaiting(AmericanoTeamDto dto, TeamWaiting.Waiting waiting) {
        dto.setWaitingSeconds(waiting.currentSeconds());
        dto.setMaximumWaitingSeconds(waiting.maximumSeconds());
        dto.setTotalWaitingSeconds(waiting.totalSeconds());
        dto.setWaitingSince(waiting.since());
    }

    /**
     * Активные команды, ещё не начавшие ни одного квалификационного матча — по возрастанию
     * {@code teamNumber} для предсказуемого, воспроизводимого порядка распределения.
     */
    private List<AmericanoTeam> teamsWithoutQualMatch(Long tournamentId) {
        return teamRepository.findByTournamentIdAndStatus(tournamentId, AmericanoPlayerStatus.ACTIVE)
                .stream()
                .filter(this::isAttended)
                .filter(t -> getTeamQualMatches(tournamentId, t.getId()).isEmpty())
                .sorted(Comparator.comparing(AmericanoTeam::getTeamNumber))
                .toList();
    }

    /**
     * "Дополнительная" команда при нечётном числе участников: активна, ещё не сыграла
     * и не начала ни одного квалификационного матча. Ровно одна — если нетронутых команд несколько
     * (координатор ещё не назначил всем первые матчи), правило пока не применяется: которая из них
     * окажется "дополнительной", определится позже, по факту (это не конкретный номер команды).
     */
    private Optional<AmericanoTeam> extraTeam(Long tournamentId) {
        List<AmericanoTeam> untouched = teamsWithoutQualMatch(tournamentId);
        return untouched.size() == 1 ? Optional.of(untouched.get(0)) : Optional.empty();
    }

    public record MatchTeamChangeResult(AmericanoMatch match, String warning) {
    }

    /**
     * Меняет корт ещё не завершённого матча — координатор может в любой момент переназначить
     * корт вручную, автоматическое назначение остаётся лишь рекомендацией.
     */
    @Transactional
    @ConductChange(value = ConductAction.COURT, subject = ConductSubject.AMERICANO_MATCH)
    public AmericanoMatch changeMatchCourt(Long matchId, int newCourtNumber) {
        AmericanoMatch match = matchRepository.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("Match not found: " + matchId));
        if (match.isCompleted()) {
            throw new InvalidStateException("No se puede cambiar la cancha de un partido ya finalizado");
        }
        Long tournamentId = match.getTournament().getId();

        if (match.getPlayoffStage() != null && hasEarlyBracket(tournamentId)) {
            validateConfiguredCourt(tournamentId, newCourtNumber);
        }
        if (match.isQueued()) {
            throw new InvalidStateException("team_playoff.early.use_queue");
        }
        if (match.getPlayoffStage() != null && !Boolean.TRUE.equals(match.getPlayoffPlayStarted())) {
            validatePlayoffStart(match);
            match.setPairingConfirmed(true);
            if (match.getStatus() == AmericanoRoundStatus.PENDING) match.setStatus(AmericanoRoundStatus.IN_PROGRESS);
        }
        boolean occupiedByAnother = matchRepository.findByTournamentIdOrderByRoundIdAscMatchNumberAsc(tournamentId)
                .stream()
                .anyMatch(m -> !m.getId().equals(matchId) && m.isInProgress()
                        && Objects.equals(m.getCourtNumber(), newCourtNumber));
        if (occupiedByAnother) {
            throw new InvalidStateException("La cancha " + newCourtNumber + " está ocupada");
        }

        match.setCourtNumber(newCourtNumber);
        AmericanoMatch saved = matchRepository.save(match);
        webSocketService.notifyTeamPlayoffMatchUpdated(tournamentId, toMatchDto(saved));
        return saved;
    }

    /**
     * Заменяет команду в паре ещё не завершённого матча — координатор может заменить любого
     * соперника вручную. Не блокирует повторную встречу, только предупреждает —
     * автоматические рекомендации не должны ограничивать координатора.
     */
    @Transactional
    @ConductChange(value = ConductAction.MATCH_TEAMS, subject = ConductSubject.AMERICANO_MATCH)
    public MatchTeamChangeResult changeMatchTeam(Long matchId, int slot, Long newTeamId) {
        return changeMatchTeam(matchId, slot, newTeamId, false, null);
    }

    @Transactional
    @ConductChange(value = ConductAction.MATCH_TEAMS, subject = ConductSubject.AMERICANO_MATCH)
    public MatchTeamChangeResult changeMatchTeam(Long matchId, int slot, Long newTeamId,
                                                boolean approvedOverride, String overrideReason) {
        if (slot != 1 && slot != 2) {
            throw new InvalidStateException("Slot inválido: " + slot);
        }
        AmericanoMatch match = matchRepository.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("Match not found: " + matchId));
        if (match.isCompleted()) {
            throw new InvalidStateException("No se puede cambiar el equipo de un partido ya finalizado");
        }
        if (match.getPlayoffStage() != null || match.getRound().getPhase() == TournamentPhase.PLAYOFF) {
            throw new InvalidStateException("admin.playoff.swap.use_exchange");
        }
        Long tournamentId = match.getTournament().getId();
        protectEarlyQualification(tournamentId);
        AmericanoTeam newTeam = getActiveTeam(newTeamId);

        Long otherTeamId = slot == 1 ? match.getTeam2Id() : match.getTeam1Id();
        if (newTeamId.equals(otherTeamId)) {
            throw new InvalidStateException("Un equipo no puede jugar contra sí mismo");
        }

        boolean busyElsewhere = matchRepository.findByTournamentIdOrderByRoundIdAscMatchNumberAsc(tournamentId)
                .stream()
                .anyMatch(m -> !m.getId().equals(matchId) && m.isActive()
                        && (newTeamId.equals(m.getTeam1Id()) || newTeamId.equals(m.getTeam2Id())));
        if (busyElsewhere) {
            throw new InvalidStateException("El equipo " + newTeam.getDisplayName() + " ya está jugando otro partido");
        }

        if (!isAttended(newTeam)) throw new InvalidStateException("team_playoff.early.manual.teams");
        qualificationScheduling.validate(tournamentId, newTeamId, otherTeamId, matchId, approvedOverride, overrideReason);
        match.setPairingConfirmed(true);
        match.setPairingOverrideReason(approvedOverride ? overrideReason : null);
        String warning = null;
        if (otherTeamId != null && buildPriorOpponentsMap(tournamentId)
                .getOrDefault(newTeamId, Set.of()).contains(otherTeamId)) {
            warning = "Estos equipos ya jugaron entre sí anteriormente.";
        }

        setMatchSlot(match, slot, newTeam);
        match.setNote(buildMatchNote(match, "TBD"));

        AmericanoMatch saved = matchRepository.save(match);
        webSocketService.notifyTeamPlayoffMatchUpdated(tournamentId, toMatchDto(saved));
        return new MatchTeamChangeResult(saved, warning);
    }

    private void setMatchSlot(AmericanoMatch match, int slot, AmericanoTeam team) {
        if (slot == 1) {
            match.setTeam1Id(team.getId());
            match.setTeam1Player1(team.getPlayer1());
            match.setTeam1Player2(team.getPlayer2());
        } else {
            match.setTeam2Id(team.getId());
            match.setTeam2Player1(team.getPlayer1());
            match.setTeam2Player2(team.getPlayer2());
        }
    }

    private String teamDisplayName(Long teamId) {
        return teamRepository.findById(teamId).map(AmericanoTeam::getDisplayName).orElse("—");
    }

    private String buildMatchNote(AmericanoMatch match, String tbdLabel) {
        AmericanoTeam t1 = match.getTeam1Id() != null ? teamRepository.findById(match.getTeam1Id()).orElse(null) : null;
        AmericanoTeam t2 = match.getTeam2Id() != null ? teamRepository.findById(match.getTeam2Id()).orElse(null) : null;
        return (t1 != null ? t1.getDisplayName() : tbdLabel) + " vs " + (t2 != null ? t2.getDisplayName() : tbdLabel);
    }

    /** Активные, отметившиеся присутствующими команды, сыгравшие ровно 1 квалификационный матч и сейчас не занятые другим матчем. */
    private List<AmericanoTeam> teamsAwaitingSecondQualMatch(Long tournamentId) {
        return teamRepository.findByTournamentIdAndStatus(tournamentId, AmericanoPlayerStatus.ACTIVE)
                .stream()
                .filter(this::isAttended)
                .filter(t -> {
                    List<AmericanoMatch> matches = getTeamQualMatches(tournamentId, t.getId());
                    boolean busy = matches.stream().anyMatch(AmericanoMatch::isActive);
                    long completedCount = matches.stream().filter(AmericanoMatch::isCompleted).count();
                    return !busy && completedCount == 1;
                })
                .toList();
    }

    /** Команда, ожидающая 2-й матч, обязательно имеет ровно один завершённый — берём его результат. */
    private boolean wonFirstQualMatch(Long tournamentId, Long teamId) {
        AmericanoMatch firstMatch = getTeamQualMatches(tournamentId, teamId).stream()
                .filter(AmericanoMatch::isCompleted)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "Team " + teamId + " expected to have exactly 1 completed qual match"));
        return isMatchWinner(firstMatch, teamId);
    }

    private boolean isMatchWinner(AmericanoMatch match, Long teamId) {
        if (match.getTeam1Games() == null || match.getTeam2Games() == null) return false;
        boolean isTeam1 = teamId.equals(match.getTeam1Id());
        return isTeam1
                ? match.getTeam1Games() > match.getTeam2Games()
                : match.getTeam2Games() > match.getTeam1Games();
    }

    // ═══════════════════════════════════════════════════════════════════════
    // ВСПОМОГАТЕЛЬНЫЕ МЕТОДЫ — КВАЛИФИКАЦИЯ (court-driven)
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Раунд квалификации — один на турнир, создаётся лениво при первом обращении
     * и растёт по мере добавления матчей (не пакетная генерация).
     */
    private AmericanoRound getOrCreateQualificationRound(Tournament tournament, Integer courts) {
        if (tournament.getTeamWaitingStartAt() == null && tournament.getFechaInicio() != null && tournament.getHoraInicio() != null) {
            tournament.setTeamWaitingStartAt(tournament.getTeamWaitingPlannedStart());
            tournamentRepository.save(tournament);
        }
        List<AmericanoRound> existing = roundRepository.findByTournamentIdAndPhase(
                tournament.getId(), TournamentPhase.QUALIFICATION);
        if (!existing.isEmpty()) {
            return existing.get(0);
        }

        AmericanoRound round = AmericanoRound.builder()
                .tournament(tournament)
                .roundNumber(1)
                .status(AmericanoRoundStatus.IN_PROGRESS)
                .pointsPerMatch(1)
                .isDoubles(true)
                .courts(courts != null ? courts : DEFAULT_COURTS)
                .phase(TournamentPhase.QUALIFICATION)
                .note("Calificación")
                .build();
        return roundRepository.save(round);
    }

    private AmericanoTeam getActiveTeam(Long teamId) {
        AmericanoTeam team = teamRepository.findById(teamId)
                .orElseThrow(() -> new ResourceNotFoundException("Team not found: " + teamId));
        if (team.getStatus() != AmericanoPlayerStatus.ACTIVE) {
            throw new InvalidStateException("El equipo no está activo: " + team.getDisplayName());
        }
        return team;
    }

    private List<AmericanoMatch> getTeamQualMatches(Long tournamentId, Long teamId) {
        return matchRepository
                .findByTournamentIdAndPhase(tournamentId, TournamentPhase.QUALIFICATION)
                .stream()
                .filter(m -> teamId.equals(m.getTeam1Id()) || teamId.equals(m.getTeam2Id()))
                .toList();
    }

    private void validateTeamAvailableForQualification(Long tournamentId, AmericanoTeam team) {
        if (!tournamentId.equals(team.getTournament().getId())) {
            throw new InvalidStateException("team_playoff.schedule.invalid");
        }
        if (!isAttended(team)) {
            throw new InvalidStateException(
                    "El equipo " + team.getDisplayName() + " no está marcado como presente");
        }

        List<AmericanoMatch> teamQualMatches = getTeamQualMatches(tournamentId, team.getId());

        if (teamQualMatches.stream().anyMatch(AmericanoMatch::isActive)) {
            throw new InvalidStateException("El equipo " + team.getDisplayName() + " ya está jugando otro partido o está en la cola de espera");
        }
        if (teamQualMatches.size() >= 2) {
            throw new InvalidStateException(
                    "El equipo " + team.getDisplayName() + " ya completó sus 2 partidos de calificación");
        }
    }

    /** Команда ещё может сыграть квалификационный матч: не занята сейчас (в игре или в очереди) и не отыграла лимит в 2 матча. */
    private boolean hasQualificationCapacity(Long tournamentId, Long teamId) {
        List<AmericanoMatch> teamQualMatches = getTeamQualMatches(tournamentId, teamId);
        boolean busy = teamQualMatches.stream().anyMatch(AmericanoMatch::isActive);
        return !busy && teamQualMatches.size() < 2;
    }

    /**
     * Готовая команда может играть после отметки явки обоих участников.
     * Оплата (hasPaid) — информационное поле в таблице команд и на доступность не влияет:
     * координатор отмечает присутствие по факту в день турнира.
     */
    private boolean isAttended(AmericanoTeam t) {
        return Boolean.TRUE.equals(t.getAttended()) && (t.getPlayer2() != null
                || (t.getPlayer2Name() != null && !t.getPlayer2Name().isBlank()));
    }

    private void validateCourtFree(Long tournamentId, int courtNumber) {
        if (isCourtOccupied(tournamentId, courtNumber)) {
            throw new InvalidStateException("La cancha " + courtNumber + " está ocupada");
        }
    }

    private boolean isCourtOccupied(Long tournamentId, int courtNumber) {
        return matchRepository.findByTournamentIdOrderByRoundIdAscMatchNumberAsc(tournamentId)
                .stream()
                .anyMatch(m -> m.isInProgress() && Objects.equals(m.getCourtNumber(), courtNumber));
    }

    private int nextMatchNumber(Long roundId) {
        return matchRepository.findByRoundId(roundId).stream()
                .mapToInt(AmericanoMatch::getMatchNumber)
                .max()
                .orElse(0) + 1;
    }

    private AmericanoMatch buildQualMatch(AmericanoTeam t1, AmericanoTeam t2, AmericanoRound round,
                                           Tournament tournament, int matchNumber, int courtNumber) {
        return AmericanoMatch.builder()
                .round(round)
                .tournament(tournament)
                .matchNumber(matchNumber)
                .team1Id(t1.getId())
                .team2Id(t2.getId())
                .team1Player1(t1.getPlayer1())
                .team1Player2(t1.getPlayer2())
                .team2Player1(t2.getPlayer1())
                .team2Player2(t2.getPlayer2())
                .isDoubles(true)
                .status(AmericanoRoundStatus.IN_PROGRESS)
                .startedAt(LocalDateTime.now())
                .courtNumber(courtNumber)
                .note(t1.getDisplayName() + " vs " + t2.getDisplayName())
                .build();
    }

    /** Как {@link #buildQualMatch}, но без корта и startedAt — статус QUEUED вместо IN_PROGRESS. */
    private AmericanoMatch buildQueuedQualMatch(AmericanoTeam t1, AmericanoTeam t2, AmericanoRound round,
                                                 Tournament tournament, int matchNumber) {
        return AmericanoMatch.builder()
                .round(round)
                .tournament(tournament)
                .matchNumber(matchNumber)
                .team1Id(t1.getId())
                .team2Id(t2.getId())
                .team1Player1(t1.getPlayer1())
                .team1Player2(t1.getPlayer2())
                .team2Player1(t2.getPlayer1())
                .team2Player2(t2.getPlayer2())
                .isDoubles(true)
                .status(AmericanoRoundStatus.QUEUED)
                .note(t1.getDisplayName() + " vs " + t2.getDisplayName())
                .build();
    }

    /**
     * В court-driven модели раунд квалификации пополняется матчами постепенно,
     * поэтому завершение фазы определяется не по набору матчей раунда на момент проверки,
     * а по тому, что каждая активная команда сыграла ровно 2 квалификационных матча.
     */
    private void tryAutoCompleteQualification(Long tournamentId) {
        if (qualificationScheduling.hasPendingRoster(tournamentId)) return;
        List<AmericanoTeam> activeTeams = teamRepository.findByTournamentIdAndStatus(
                tournamentId, AmericanoPlayerStatus.ACTIVE);
        if (activeTeams.isEmpty()) return;

        List<AmericanoMatch> completedQualMatches = matchRepository
                .findByTournamentIdAndPhase(tournamentId, TournamentPhase.QUALIFICATION)
                .stream()
                .filter(AmericanoMatch::isCompleted)
                .toList();

        Map<Long, Long> completedByTeam = Stream.concat(
                        completedQualMatches.stream().map(AmericanoMatch::getTeam1Id),
                        completedQualMatches.stream().map(AmericanoMatch::getTeam2Id))
                .collect(Collectors.groupingBy(id -> id, Collectors.counting()));

        boolean allDone = activeTeams.stream()
                .allMatch(t -> completedByTeam.getOrDefault(t.getId(), 0L) >= 2);
        if (!allDone) return;

        roundRepository.findByTournamentIdAndPhase(tournamentId, TournamentPhase.QUALIFICATION)
                .stream()
                .filter(r -> r.getStatus() == AmericanoRoundStatus.IN_PROGRESS)
                .forEach(r -> {
                    r.complete();
                    roundRepository.save(r);
                    log.info("Qualification phase auto-completed for tournament {}", tournamentId);
                });

        var earlyRound = findEarlyRound(tournamentId, EarlyPlayoffSeeding.OPEN_ROUND_NOTE);
        if (earlyRound.isPresent()) {
            finishEarlyBracket(earlyRound.get(), activePlayoffRanking(tournamentId));
        } else if (isPlayoffStarted(tournamentId)) {
            backfillFirstPlayoffStage(tournamentId);
        }
    }

    /**
     * Квалификация только что полностью завершилась (все команды сыграли оба матча). Если
     * первый этап плей-офф был создан раньше срока (см. {@link #createPlayoffRound}), в нём могут
     * остаться TBD-слоты — команды, которые на момент создания этапа ещё не определились. Теперь
     * определились все, поэтому оставшиеся (не попавшие ни в один матч этапа) рассаживаются
     * по свободным слотам тем же движком посева, что и при обычном создании. Уже заполненные
     * матчи этапа не трогаются.
     */
    private void backfillFirstPlayoffStage(Long tournamentId) {
        List<AmericanoMatch> pendingSlots = matchRepository
                .findByTournamentIdAndPhase(tournamentId, TournamentPhase.PLAYOFF)
                .stream()
                .filter(m -> m.getRound().getStatus() == AmericanoRoundStatus.IN_PROGRESS)
                .filter(m -> m.getTeam1Id() == null || m.getTeam2Id() == null)
                .sorted(Comparator.comparing(AmericanoMatch::getCourtNumber))
                .toList();
        if (pendingSlots.isEmpty()) {
            return;
        }

        PlayoffStage stage = pendingSlots.get(0).getPlayoffStage();
        Set<Long> alreadySeeded = matchRepository.findByTournamentIdAndPlayoffStage(tournamentId, stage)
                .stream()
                .flatMap(m -> Stream.of(m.getTeam1Id(), m.getTeam2Id()))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        List<AmericanoTeam> unseeded = activePlayoffRanking(tournamentId)
                .stream()
                .filter(t -> !alreadySeeded.contains(t.getId()))
                .toList();
        if (unseeded.size() < 2) {
            log.warn("Playoff backfill for tournament {}: {} pending slots but {} unseeded teams",
                    tournamentId, pendingSlots.size(), unseeded.size());
            return;
        }

        List<PlayoffMatchingEngine.Pairing> pairs = seedPlayoffPairs(tournamentId, unseeded);
        int filled = Math.min(pairs.size(), pendingSlots.size());
        for (int i = 0; i < filled; i++) {
            AmericanoMatch slot = pendingSlots.get(i);
            AmericanoTeam t1 = teamRepository.findById(pairs.get(i).team1Id()).orElseThrow();
            AmericanoTeam t2 = teamRepository.findById(pairs.get(i).team2Id()).orElseThrow();

            slot.setTeam1Id(t1.getId());
            slot.setTeam2Id(t2.getId());
            slot.setTeam1Player1(t1.getPlayer1());
            slot.setTeam1Player2(t1.getPlayer2());
            slot.setTeam2Player1(t2.getPlayer1());
            slot.setTeam2Player2(t2.getPlayer2());
            slot.setStatus(AmericanoRoundStatus.IN_PROGRESS);
            slot.setNote(t1.getDisplayName() + " vs " + t2.getDisplayName());
            matchRepository.save(slot);
        }
        log.info("Playoff backfill for tournament {}: filled {}/{} pending slots of stage {}",
                tournamentId, filled, pendingSlots.size(), stage);
    }

    /**
     * Разбивка по матчам для квалификационной таблицы: геймы В/П отдельно
     * по 1-му и 2-му сыгранным матчам, плюс статус 2-0/1-1/0-2 (§6/§30).
     */
    private void applyQualBreakdown(AmericanoTeamDto dto, Long teamId, List<AmericanoMatch> matches) {
        List<AmericanoMatch> completed = matches.stream().filter(match -> match.getRound().getPhase() == TournamentPhase.QUALIFICATION)
                .filter(AmericanoMatch::isCompleted)
                .sorted(Comparator.comparing(AmericanoMatch::getMatchNumber))
                .toList();

        if (!completed.isEmpty()) {
            int[] m1 = gamesForAndAgainst(completed.get(0), teamId);
            dto.setMatch1GamesWon(m1[0]);
            dto.setMatch1GamesLost(m1[1]);
        }
        if (completed.size() > 1) {
            int[] m2 = gamesForAndAgainst(completed.get(1), teamId);
            dto.setMatch2GamesWon(m2[0]);
            dto.setMatch2GamesLost(m2[1]);
        }

        dto.setQualStatus(qualStatusFor(dto.getMatchesPlayed(), dto.getMatchesWon(), dto.getMatchesLost()));
    }

    /**
     * Текущее положение команды в турнире для публичной страницы: играет прямо сейчас,
     * ждёт следующего матча, вышла в следующий этап плей-офф, выбыла, или уже чемпион/финалист.
     * "Ожидает" и "только что завершила матч" — одно и то же видимое состояние (между матчами).
     */
    private void applyTournamentStatus(AmericanoTeamDto dto, AmericanoTeam team, List<AmericanoMatch> teamMatches,
                                       List<AmericanoMatchDto> queue, Map<Long, AmericanoTeam> teams) {
        if (Integer.valueOf(1).equals(team.getCurrentPosition())) {
            dto.setTournamentStatus("CHAMPION");
            return;
        }
        if (Integer.valueOf(2).equals(team.getCurrentPosition())) {
            dto.setTournamentStatus("RUNNER_UP");
            return;
        }

        if (teamMatches.stream().anyMatch(AmericanoMatch::isInProgress)) {
            dto.setTournamentStatus("PLAYING");
            return;
        }

        Optional<AmericanoMatch> queuedMatch = teamMatches.stream().filter(AmericanoMatch::isQueued).findFirst();
        if (queuedMatch.isPresent()) {
            applyQueueInfo(dto, team.getId(), queuedMatch.orElseThrow(), queue, teams);
            return;
        }

        List<AmericanoMatch> playoffMatches = teamMatches.stream()
                .filter(m -> m.getPlayoffStage() != null)
                .sorted(Comparator.comparing(AmericanoMatch::getPlayoffStage))
                .toList();
        if (playoffMatches.stream().anyMatch(this::hasDirectSemifinalTeam)) {
            dto.setTournamentStatus("ADVANCED");
            return;
        }
        if (!playoffMatches.isEmpty()) {
            AmericanoMatch lastPlayoffMatch = playoffMatches.get(playoffMatches.size() - 1);
            if (lastPlayoffMatch.isCompleted()) {
                if (isMatchWinner(lastPlayoffMatch, team.getId())) {
                    dto.setTournamentStatus("ADVANCED");
                } else {
                    dto.setTournamentStatus("ELIMINATED");
                    dto.setEliminatedStage(lastPlayoffMatch.getPlayoffStage().name());
                }
                return;
            }
        }

        dto.setTournamentStatus("WAITING");
    }

    /** Позиция в очереди и имя соперника — для публичного статуса «в очереди». */
    private void applyQueueInfo(AmericanoTeamDto dto, Long teamId, AmericanoMatch queuedMatch,
                                List<AmericanoMatchDto> queue, Map<Long, AmericanoTeam> teams) {
        dto.setTournamentStatus("QUEUED");
        queue.stream()
                .filter(m -> m.getId().equals(queuedMatch.getId()))
                .findFirst()
                .ifPresent(m -> dto.setQueuePosition(m.getQueuePosition()));
        Long opponentId = teamId.equals(queuedMatch.getTeam1Id()) ? queuedMatch.getTeam2Id() : queuedMatch.getTeam1Id();
        dto.setQueueOpponentName(Optional.ofNullable(teams.get(opponentId)).map(AmericanoTeam::getDisplayName).orElse("—"));
    }

    private int[] gamesForAndAgainst(AmericanoMatch match, Long teamId) {
        boolean isTeam1 = teamId.equals(match.getTeam1Id());
        int forGames = nullToZero(isTeam1 ? match.getTeam1Games() : match.getTeam2Games());
        int againstGames = nullToZero(isTeam1 ? match.getTeam2Games() : match.getTeam1Games());
        return new int[]{forGames, againstGames};
    }

    private int nullToZero(Integer value) {
        return value != null ? value : 0;
    }

    private String qualStatusFor(int played, int won, int lost) {
        if (played < 2) return "PENDING";
        if (won == 2) return "TWO_WINS";
        if (lost == 2) return "TWO_LOSSES";
        return "SPLIT";
    }

    // ═══════════════════════════════════════════════════════════════════════
    // ВСПОМОГАТЕЛЬНЫЕ МЕТОДЫ — ПЛЕЙ-ОФФ
    // ═══════════════════════════════════════════════════════════════════════

    private void createPlayoffRound(Tournament tournament,
                                     List<AmericanoTeam> seeded,
                                     PlayoffStage stage,
                                     int startRoundNumber) {
        // Слоты сохраняются для совместимости с ранее начатыми сетками и нестандартными составами.
        List<AmericanoTeam> settled = new ArrayList<>(seeded.stream().filter(this::isSettled).toList());
        List<AmericanoTeam> pending = new ArrayList<>(seeded.stream().filter(t -> !isSettled(t)).toList());
        if (settled.size() % 2 != 0) {
            pending.add(settled.remove(settled.size() - 1));
        }

        List<PlayoffMatchingEngine.Pairing> pairs = stage == PlayoffStage.ROUND_OF_16 && settled.size() == 16
                ? seedRoundOf16(tournament.getId(), settled)
                : settled.isEmpty() ? List.of() : seedPlayoffPairs(tournament.getId(), settled);
        int totalSlots = seeded.size() / 2;
        int availableCourts = getConfiguredCourts(tournament.getId());

        AmericanoRound round = AmericanoRound.builder()
                .tournament(tournament)
                .roundNumber(startRoundNumber)
                .status(AmericanoRoundStatus.IN_PROGRESS)
                .pointsPerMatch(1)
                .isDoubles(true)
                .courts(Math.min(totalSlots, availableCourts))
                .phase(TournamentPhase.PLAYOFF)
                .note(stage.name())
                .build();

        AmericanoRound savedRound = roundRepository.save(round);

        List<AmericanoMatch> matches = new ArrayList<>();
        for (int i = 0; i < pairs.size(); i++) {
            long t1id = pairs.get(i).team1Id();
            long t2id = pairs.get(i).team2Id();
            AmericanoTeam t1 = teamRepository.findById(t1id).orElseThrow();
            AmericanoTeam t2 = teamRepository.findById(t2id).orElseThrow();

            matches.add(AmericanoMatch.builder()
                    .round(savedRound)
                    .tournament(tournament)
                    .matchNumber(i + 1)
                    .team1Id(t1id)
                    .team2Id(t2id)
                    .team1Player1(t1.getPlayer1())
                    .team1Player2(t1.getPlayer2())
                    .team2Player1(t2.getPlayer1())
                    .team2Player2(t2.getPlayer2())
                    .isDoubles(true)
                    .status(i < availableCourts ? AmericanoRoundStatus.IN_PROGRESS : AmericanoRoundStatus.QUEUED)
                    .courtNumber(i < availableCourts ? i + 1 : null)
                    .pairingConfirmed(true)
                    .playoffStage(stage)
                    .note(t1.getDisplayName() + " vs " + t2.getDisplayName())
                    .build());
        }
        for (int i = pairs.size(); i < totalSlots; i++) {
            matches.add(AmericanoMatch.builder()
                    .round(savedRound)
                    .tournament(tournament)
                    .matchNumber(i + 1)
                    .isDoubles(true)
                    .status(AmericanoRoundStatus.PENDING)
                    .courtNumber(i + 1)
                    .playoffStage(stage)
                    .note("TBD vs TBD")
                    .build());
        }

        matchRepository.saveAll(matches);
        savedRound.setMatches(matches);

        // Создаём следующие раунды с TBD командами (если нужно) по полному размеру стадии
        // (totalSlots), а не по числу реально заполненных пар (pairs.size()), иначе при частичном
        // посеве цепочка следующих стадий получилась бы короче, чем нужно.
        PlayoffStage nextStage = nextStage(stage);
        if (nextStage != null && totalSlots > 1) {
            createTbdPlayoffRounds(tournament, nextStage, startRoundNumber + 1, (totalSlots + 1) / 2);
        }
    }

    /**
     * Строит пары четвертьфинала/play-in через {@link PlayoffMatchingEngine} (2-0 против 0-2,
     * 1-1 между собой, повторные встречи исключаются по возможности). {@code seeded} уже
     * отсортирован по квалификационному рейтингу — позиция в списке становится посевом,
     * matchesWon (0/1/2) — сигналом "силы" для разведения лучших команд по разным парам.
     * Приоритет {@code REMATCH_FIRST}: анти-реванш важнее сохранения группы по результату,
     * группа важнее посева (в отличие от {@link #seedNextPlayoffStage}, где нет понятия
     * "группы по результату").
     */
    private List<PlayoffMatchingEngine.Pairing> seedPlayoffPairs(Long tournamentId, List<AmericanoTeam> seeded) {
        List<PlayoffMatchingEngine.Candidate> candidates = new ArrayList<>();
        for (int i = 0; i < seeded.size(); i++) {
            AmericanoTeam t = seeded.get(i);
            candidates.add(new PlayoffMatchingEngine.Candidate(t.getId(), i + 1, t.getMatchesWon()));
        }

        PlayoffMatchingEngine.MatchingResult result = matchingEngine.match(
                candidates, buildPriorOpponentsMap(tournamentId), PlayoffMatchingEngine.PriorityOrder.REMATCH_FIRST);

        if (!result.allConstraintsSatisfied()) {
            log.warn("Playoff seeding for tournament {}: {}", tournamentId, result.warning());
        }
        return result.pairings();
    }

    /** История встреч по всем сыгранным матчам турнира (любая фаза) — для анти-реванш проверки движка подбора соперников. */
    private Map<Long, Set<Long>> buildPriorOpponentsMap(Long tournamentId) {
        Map<Long, Set<Long>> opponents = new HashMap<>();
        matchRepository.findByTournamentIdOrderByRoundIdAscMatchNumberAsc(tournamentId).stream()
                .filter(AmericanoMatch::isCompleted)
                .filter(m -> m.getTeam1Id() != null && m.getTeam2Id() != null)
                .forEach(m -> {
                    opponents.computeIfAbsent(m.getTeam1Id(), k -> new HashSet<>()).add(m.getTeam2Id());
                    opponents.computeIfAbsent(m.getTeam2Id(), k -> new HashSet<>()).add(m.getTeam1Id());
                });
        return opponents;
    }

    private void createTbdPlayoffRounds(Tournament tournament, PlayoffStage stage,
                                         int roundNumber, int matchCount) {
        AmericanoRound round = AmericanoRound.builder()
                .tournament(tournament)
                .roundNumber(roundNumber)
                .status(AmericanoRoundStatus.PENDING)
                .pointsPerMatch(1)
                .isDoubles(true)
                .courts(matchCount)
                .phase(TournamentPhase.PLAYOFF)
                .note(stage.name())
                .build();

        AmericanoRound savedRound = roundRepository.save(round);

        List<AmericanoMatch> matches = new ArrayList<>();
        for (int i = 0; i < matchCount; i++) {
            matches.add(AmericanoMatch.builder()
                    .round(savedRound)
                    .tournament(tournament)
                    .matchNumber(i + 1)
                    .isDoubles(true)
                    .status(AmericanoRoundStatus.PENDING)
                    .courtNumber(i + 1)
                    .playoffStage(stage)
                    .note("TBD vs TBD")
                    .build());
        }
        matchRepository.saveAll(matches);

        PlayoffStage next = nextStage(stage);
        if (next != null && matchCount > 1) {
            createTbdPlayoffRounds(tournament, next, roundNumber + 1, matchCount / 2);
        }
    }

    /**
     * Как только все матчи текущей стадии плей-офф завершены, формирует пары следующей стадии
     * через {@link PlayoffMatchingEngine}: вместо жёсткого слота "победитель матча N идёт в матч
     * N/2" пары считаются заново по посеву, сериям побед и истории встреч всех победителей стадии.
     */
    private void tryFormNextPlayoffStage(AmericanoMatch match) {
        PlayoffStage stage = match.getPlayoffStage();
        if (stage == null) return;

        PlayoffStage nextStage = nextStage(stage);
        if (nextStage == null) {
            if (stage == PlayoffStage.FINAL) {
                finishTournament(match);
            }
            return;
        }

        List<AmericanoMatch> stageMatches = matchRepository.findByTournamentIdAndPlayoffStage(
                match.getTournament().getId(), stage);
        if (stageMatches.stream().anyMatch(m -> !m.isCompleted())) {
            return; // ждём остальные матчи этой стадии
        }

        List<AmericanoTeam> winners = stageMatches.stream()
                .map(this::winnerOf)
                .filter(Objects::nonNull)
                .toList();
        if (nextStage == PlayoffStage.SEMI_FINAL) {
            var semifinals = matchRepository.findByTournamentIdAndPlayoffStage(match.getTournament().getId(), nextStage);
            if (stageMatches.size() == 3) {
                var direct = semifinals.stream().filter(this::hasDirectSemifinalTeam)
                        .flatMap(slot -> Stream.of(slot.getTeam1Id(), slot.getTeam2Id()))
                        .filter(Objects::nonNull).map(this::getActiveTeam).toList();
                winners = Stream.concat(direct.stream(), winners.stream()).toList();
            }
            var assigned = semifinals.stream().filter(slot -> slot.getTeam1Id() != null && slot.getTeam2Id() != null)
                    .flatMap(slot -> Stream.of(slot.getTeam1Id(), slot.getTeam2Id()))
                    .filter(Objects::nonNull).collect(Collectors.toSet());
            winners = winners.stream().filter(team -> !assigned.contains(team.getId())).toList();
        }
        if (winners.size() < 2) return;

        seedNextPlayoffStage(match.getTournament(), winners, nextStage);
    }

    private boolean hasDirectSemifinalTeam(AmericanoMatch match) {
        return match.getPlayoffStage() == PlayoffStage.SEMI_FINAL
                && (match.getTeam1Id() != null ^ match.getTeam2Id() != null);
    }

    /**
     * Финал завершён: определяет чемпиона и 2-е место (currentPosition 1/2 — то же поле,
     * что уже используется для итоговых мест в TeamAmericanoService.updateTeamPositions),
     * переводит турнир в статус FINALIZADO.
     */
    private void finishTournament(AmericanoMatch finalMatch) {
        AmericanoTeam champion = winnerOf(finalMatch);
        AmericanoTeam runnerUp = loserOf(finalMatch);
        if (champion == null || runnerUp == null) return;

        champion.setCurrentPosition(1);
        runnerUp.setCurrentPosition(2);
        teamRepository.save(champion);
        teamRepository.save(runnerUp);

        Tournament tournament = finalMatch.getTournament();
        tournament.setEstado(TournamentStatus.FINALIZADO);
        if (tournament.getTeamWaitingFinishedAt() == null) tournament.setTeamWaitingFinishedAt(LocalDateTime.now());
        tournamentRepository.save(tournament);

        log.info("Tournament {} finished: champion={}, runner-up={}",
                tournament.getId(), champion.getDisplayName(), runnerUp.getDisplayName());
        webSocketService.notifyTeamPlayoffTournamentFinished(tournament.getId(),
                TeamPlayoffFinishedDto.builder()
                        .champion(toDto(champion))
                        .runnerUp(toDto(runnerUp))
                        .build());
    }

    private AmericanoTeam winnerOf(AmericanoMatch m) {
        if (m.getTeam1Games() == null || m.getTeam2Games() == null) return null;
        Long winnerId = m.getTeam1Games() > m.getTeam2Games() ? m.getTeam1Id() : m.getTeam2Id();
        return winnerId == null ? null : teamRepository.findById(winnerId).orElse(null);
    }

    private AmericanoTeam loserOf(AmericanoMatch m) {
        if (m.getTeam1Games() == null || m.getTeam2Games() == null) return null;
        Long loserId = m.getTeam1Games() > m.getTeam2Games() ? m.getTeam2Id() : m.getTeam1Id();
        return loserId == null ? null : teamRepository.findById(loserId).orElse(null);
    }

    /** Считает пары через движок и заполняет уже существующие TBD-матчи следующей стадии (созданы в createTbdPlayoffRounds). */
    private void seedNextPlayoffStage(Tournament tournament, List<AmericanoTeam> winners, PlayoffStage nextStage) {
        Map<Long, Integer> seedByTeamId = new HashMap<>();
        List<AmericanoTeam> ranked = teamRepository.findPlayoffRankingByTournamentId(tournament.getId());
        for (int i = 0; i < ranked.size(); i++) {
            seedByTeamId.put(ranked.get(i).getId(), i + 1);
        }

        List<PlayoffMatchingEngine.Candidate> candidates = winners.stream()
                .map(t -> new PlayoffMatchingEngine.Candidate(
                        t.getId(), seedByTeamId.getOrDefault(t.getId(), Integer.MAX_VALUE), t.getMatchesWon()))
                .toList();

        // Для полуфинала (и далее) разведение сильнейших и анти-реванш важнее посева —
        // не тот порядок приоритетов, что при первичном посеве четвертьфинала из квалификации.
        PlayoffMatchingEngine.MatchingResult result = matchingEngine.match(
                candidates, buildPriorOpponentsMap(tournament.getId()), PlayoffMatchingEngine.PriorityOrder.REMATCH_FIRST);
        if (!result.allConstraintsSatisfied()) {
            log.warn("Playoff seeding for tournament {} stage {}: {}", tournament.getId(), nextStage, result.warning());
        }

        Map<Long, AmericanoTeam> teamById = winners.stream()
                .collect(Collectors.toMap(AmericanoTeam::getId, t -> t));
        List<AmericanoMatch> nextMatches = matchRepository.findByTournamentIdAndPlayoffStage(
                tournament.getId(), nextStage);
        boolean hasEarlySemifinal = nextStage == PlayoffStage.SEMI_FINAL
                && nextMatches.stream().anyMatch(slot -> slot.getTeam1Id() != null && slot.getTeam2Id() != null);
        boolean hasDirectSemifinal = nextMatches.stream().anyMatch(this::hasDirectSemifinalTeam);
        if (nextStage == PlayoffStage.SEMI_FINAL) {
            nextMatches = nextMatches.stream()
                    .filter(slot -> slot.getTeam1Id() == null || slot.getTeam2Id() == null)
                    .sorted(Comparator.comparing((AmericanoMatch slot) -> !hasDirectSemifinalTeam(slot))
                            .thenComparing(AmericanoMatch::getMatchNumber)).toList();
        }
        List<PlayoffMatchingEngine.Pairing> pairings = new ArrayList<>(result.pairings());
        nextMatches.stream().filter(this::hasDirectSemifinalTeam).findFirst().ifPresent(slot -> {
            Long direct = slot.getTeam1Id() != null ? slot.getTeam1Id() : slot.getTeam2Id();
            pairings.sort(Comparator.comparing(pair -> !direct.equals(pair.team1Id()) && !direct.equals(pair.team2Id())));
        });

        for (int i = 0; i < pairings.size() && i < nextMatches.size(); i++) {
            PlayoffMatchingEngine.Pairing pairing = pairings.get(i);
            AmericanoMatch nextMatch = nextMatches.get(i);
            AmericanoTeam t1 = teamById.get(pairing.team1Id());
            AmericanoTeam t2 = teamById.get(pairing.team2Id());

            nextMatch.setTeam1Id(t1.getId());
            nextMatch.setTeam1Player1(t1.getPlayer1());
            nextMatch.setTeam1Player2(t1.getPlayer2());
            nextMatch.setTeam2Id(t2.getId());
            nextMatch.setTeam2Player1(t2.getPlayer1());
            nextMatch.setTeam2Player2(t2.getPlayer2());
            if (hasEarlySemifinal || hasDirectSemifinal) queuePlayoffMatch(nextMatch);
            else makePlayoffMatchReady(nextMatch);
            nextMatch.setNote(t1.getDisplayName() + " vs " + t2.getDisplayName());

            AmericanoRound nextRound = nextMatch.getRound();
            if (nextRound.getStatus() == AmericanoRoundStatus.PENDING) {
                nextRound.setStatus(AmericanoRoundStatus.IN_PROGRESS);
                roundRepository.save(nextRound);
            }

            AmericanoMatch savedNextMatch = matchRepository.save(nextMatch);
            var updated = toMatchDto(savedNextMatch);
            AfterCommit.run(() -> webSocketService.notifyTeamPlayoffTeamAdvanced(tournament.getId(), updated));
        }
    }

    // ═══════════════════════════════════════════════════════════════════════
    // ВСПОМОГАТЕЛЬНЫЕ МЕТОДЫ — СТАТИСТИКА
    // ═══════════════════════════════════════════════════════════════════════

    private void applySetStats(AmericanoMatch match) {
        int g1 = match.getTeam1Games();
        int g2 = match.getTeam2Games();

        teamRepository.findById(match.getTeam1Id())
                .ifPresent(t -> { t.addSetMatchResult(g1, g2); teamRepository.save(t); });

        teamRepository.findById(match.getTeam2Id())
                .ifPresent(t -> { t.addSetMatchResult(g2, g1); teamRepository.save(t); });
    }

    private void revertSetStats(AmericanoMatch match) {
        int g1 = match.getTeam1Games();
        int g2 = match.getTeam2Games();

        teamRepository.findById(match.getTeam1Id())
                .ifPresent(t -> { t.revertSetMatchResult(g1, g2); teamRepository.save(t); });

        teamRepository.findById(match.getTeam2Id())
                .ifPresent(t -> { t.revertSetMatchResult(g2, g1); teamRepository.save(t); });
    }

    private void tryAutoCompleteRound(Long roundId) {
        roundRepository.findById(roundId)
                .filter(r -> r.getStatus() == AmericanoRoundStatus.IN_PROGRESS)
                .filter(r -> !EarlyPlayoffSeeding.OPEN_ROUND_NOTE.equals(r.getNote()))
                .ifPresent(round -> {
                    long completed = matchRepository.countCompletedMatchesInRound(roundId);
                    long total = matchRepository.countByRoundId(roundId);
                    if (completed >= total && total > 0) {
                        round.complete();
                        roundRepository.save(round);
                        log.info("Round {} auto-completed (phase={})",
                                round.getRoundNumber(), round.getPhase());
                    }
                });
    }

    public boolean isQualificationDone(Long tournamentId) {
        if (qualificationScheduling.hasPendingRoster(tournamentId)) return false;
        List<AmericanoRound> quals = roundRepository.findByTournamentIdAndPhase(
                tournamentId, TournamentPhase.QUALIFICATION);
        if (quals.isEmpty()) return false;
        return quals.stream().allMatch(r -> r.getStatus() == AmericanoRoundStatus.COMPLETED);
    }

    // ═══════════════════════════════════════════════════════════════════════
    // УТИЛИТЫ
    // ═══════════════════════════════════════════════════════════════════════

    private Tournament getTournament(Long tournamentId) {
        return tournamentRepository.findById(tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament not found: " + tournamentId));
    }

    private void validateTournamentType(Tournament t) {
        boolean isNewFormat = t.getTipo() == TournamentType.AMERICANO_TEAMS
                || (t.getTipo() == TournamentType.AMERICANO && t.getModalidad() == Modalidad.DOBLES);
        if (!isNewFormat) {
            throw new InvalidStateException("El torneo no es de tipo Americano Parejas");
        }
    }

    /**
     * Импортирует подтверждённые пары из TournamentRegistration в AmericanoTeam.
     * Пропускает пары, которые уже зарегистрированы как команда (по player1).
     */
    @Transactional
    @ConductChange(ConductAction.ROSTER)
    public int importFromRegistrations(Long tournamentId) {
        protectEarlyQualification(tournamentId);
        Tournament tournament = getTournament(tournamentId);
        validateTournamentType(tournament);

        List<TournamentRegistration> allRegs = registrationRepository
                .findByTournamentIdOrderByPositionAscWaitlistPositionAsc(tournamentId)
                .stream()
                .filter(r -> Boolean.TRUE.equals(r.getIsActive()))
                .filter(r -> Boolean.TRUE.equals(r.getIsDoubleRegistration())
                        && (r.getStatus() == RegistrationStatus.CONFIRMED
                        || r.getStatus() == RegistrationStatus.PARTNER_INVITED
                        || r.getStatus() == RegistrationStatus.PAIR_REGISTERED))
                .collect(Collectors.toList());

        // Если mainPlayerId == null — игрок сам является главным, используем его собственный ID
        Map<Long, List<TournamentRegistration>> byMain = allRegs.stream()
                .collect(Collectors.groupingBy(r ->
                        r.getMainPlayerId() != null ? r.getMainPlayerId() : r.getPlayer().getId()));

        var importedTeams = new ArrayList<AmericanoTeam>();
        for (Map.Entry<Long, List<TournamentRegistration>> entry : byMain.entrySet()) {
            Long mainPlayerId = entry.getKey();
            List<TournamentRegistration> group = entry.getValue();

            TournamentRegistration mainReg = group.stream()
                    .filter(r -> r.getPlayer().getId().equals(mainPlayerId)
                            && (r.getStatus() == RegistrationStatus.CONFIRMED
                                || r.getStatus() == RegistrationStatus.PARTNER_INVITED
                                || r.getStatus() == RegistrationStatus.PAIR_REGISTERED))
                    .findFirst().orElse(null);

            if (mainReg == null) continue;
            if (isPlayerAlreadyOnActiveTeam(tournamentId, mainPlayerId)) continue;

            TournamentRegistration partnerReg = group.stream()
                    .filter(r -> !r.getPlayer().getId().equals(mainPlayerId))
                    .findFirst().orElse(null);

            // Та же пара может вернуться с переставленными ролями (например, после отмены
            // и повторной регистрации) — проверяем и партнёра, чтобы не создать дубль команды.
            Long partnerId = partnerReg != null ? partnerReg.getPlayer().getId()
                    : (mainReg.getPartner() != null ? mainReg.getPartner().getId() : null);
            if (partnerId == null && (mainReg.getPartnerFirstName() == null || mainReg.getPartnerFirstName().isBlank())) continue;
            if (isPlayerAlreadyOnActiveTeam(tournamentId, partnerId)) {
                log.warn("Skipping import of pair (main player {}) for tournament {}: partner {} already on another team",
                        mainPlayerId, tournamentId, partnerId);
                continue;
            }

            importedTeams.add(teamRepository.save(buildTeamFromPair(tournament, mainReg, partnerReg, false, false)));
        }

        soloRosterTeams.refreshImported(tournamentId, importedTeams);
        log.info("Импортировано {} команд из регистраций турнира {}", importedTeams.size(), tournamentId);
        return importedTeams.size();
    }

    /** Зарегистрирована ли уже пара с этим главным игроком как AmericanoTeam. */
    public boolean isRegisteredAsTeam(Long tournamentId, Long mainPlayerId) {
        return isPlayerAlreadyOnActiveTeam(tournamentId, mainPlayerId);
    }

    /** Синхронизирует команды после сохранения всех строк оплат и явки участников. */
    @Transactional
    public void syncPaymentStatusForTournament(Long tournamentId) {
        soloRosterTeams.refresh(tournamentId);
    }

    @Transactional
    public void syncPaymentStatusForTournament(Long tournamentId, Set<Long> presenceChanges) {
        soloRosterTeams.refresh(tournamentId, presenceChanges);
    }

    /**
     * Точечный аналог {@link #importFromRegistrations} для одной пары: координатор отмечает
     * оплату/присутствие на странице оплат и нажимает «Добавить команду». В отличие от массового
     * импорта, оплата и присутствие переносятся в AmericanoTeam как есть, а не сбрасываются.
     */
    @Transactional
    @ConductChange(ConductAction.ROSTER)
    public AmericanoTeam addTeamFromRegistration(Long tournamentId, Long registrationId,
                                                  boolean hasPaid, boolean attended) {
        protectEarlyQualification(tournamentId);
        Tournament tournament = getTournament(tournamentId);
        validateTournamentType(tournament);

        TournamentRegistration mainReg = registrationRepository.findById(registrationId)
                .orElseThrow(() -> new ResourceNotFoundException("Registration not found: " + registrationId));

        if (!Boolean.TRUE.equals(mainReg.getIsDoubleRegistration())) {
            throw new InvalidStateException("La inscripción no es una pareja");
        }
        if (mainReg.getStatus() != RegistrationStatus.CONFIRMED
                && mainReg.getStatus() != RegistrationStatus.PARTNER_INVITED
                && mainReg.getStatus() != RegistrationStatus.PAIR_REGISTERED) {
            throw new InvalidStateException("La inscripción no está confirmada");
        }

        Long mainPlayerId = mainReg.getPlayer().getId();
        if (isPlayerAlreadyOnActiveTeam(tournamentId, mainPlayerId)) {
            throw new InvalidStateException("Este equipo ya fue agregado al torneo");
        }

        TournamentRegistration partnerReg = registrationRepository
                .findByTournamentIdOrderByPositionAscWaitlistPositionAsc(tournamentId)
                .stream()
                .filter(r -> mainPlayerId.equals(r.getMainPlayerId()) && !r.getPlayer().getId().equals(mainPlayerId))
                .filter(r -> Boolean.TRUE.equals(r.getIsActive()))
                .filter(r -> mainReg.getPairBookingId() == null || mainReg.getPairBookingId().equals(r.getPairBookingId()))
                .findFirst().orElse(null);

        // Проверяем и партнёра: проверка выше покрывает только главного игрока, а пара,
        // повторно записавшаяся с переставленными ролями, задублировалась бы, если партнёр
        // этой регистрации уже player1/player2 другой команды.
        Long partnerId = partnerReg != null ? partnerReg.getPlayer().getId()
                : (mainReg.getPartner() != null ? mainReg.getPartner().getId() : null);
        if (partnerId == null && (mainReg.getPartnerFirstName() == null || mainReg.getPartnerFirstName().isBlank())) {
            throw new InvalidStateException("solo.error.single");
        }
        if (isPlayerAlreadyOnActiveTeam(tournamentId, partnerId)) {
            throw new InvalidStateException("El compañero ya fue agregado a otro equipo de este torneo");
        }

        AmericanoTeam team = teamRepository.save(buildTeamFromPair(tournament, mainReg, partnerReg, hasPaid, attended));
        log.info("Team added from registration {} for tournament {}: {}", registrationId, tournamentId, team.getDisplayName());
        return team;
    }

    private AmericanoTeam buildTeamFromPair(Tournament tournament, TournamentRegistration mainReg,
                                             TournamentRegistration partnerReg, boolean hasPaid, boolean attended) {
        PlayerPadel player2 = partnerReg != null ? partnerReg.getPlayer() : mainReg.getPartner();
        String p2Name = player2 == null ? buildPartnerName(mainReg) : null;
        String p2Phone = player2 == null ? mainReg.getPartnerPhone() : null;

        int nextNum = resolveTeamNumberFromRegistration(tournament.getId(), mainReg);
        boolean recordedInRegistrations = Boolean.TRUE.equals(mainReg.getAttended()) && (partnerReg == null
                ? Boolean.TRUE.equals(mainReg.getPartnerAttended()) : Boolean.TRUE.equals(partnerReg.getAttended()));
        LocalDateTime ready = recordedInRegistrations ? mainReg.pairReadyAt(partnerReg) : attended ? LocalDateTime.now() : null;

        return AmericanoTeam.builder()
                .tournament(tournament)
                .player1(mainReg.getPlayer())
                .player2(player2)
                .player2Name(p2Name)
                .player2Phone(p2Phone)
                .teamNumber(nextNum)
                .currentPosition(0)
                .status(AmericanoPlayerStatus.ACTIVE)
                .registrationSource(RegistrationSource.WEBSITE)
                .hasPaid(hasPaid)
                .attended(attended)
                .readyAt(ready)
                .build();
    }

    /**
     * Номер команды должен совпадать с «Posición» пары на странице оплат — не с сырым
     * {@link TournamentRegistration#getPosition()} (там возможны дубли и пропуски из-за отменённых
     * и пересозданных регистраций), а с тем же нормализованным номером, который видит
     * координатор ({@link RegistrationPairPositions}, общий с
     * {@code PaymentService.getPaymentManagementData}). Если у пары нет нормализованной позиции
     * (регистрация не в статусе, который показывается на странице оплат) или вычисленный номер
     * уже занят другой командой турнира (ручной {@link #addTeam} вперемешку с
     * {@link #addTeamFromRegistration}/{@link #importFromRegistrations}), берётся следующий
     * свободный номер по счётчику.
     */
    private int resolveTeamNumberFromRegistration(Long tournamentId, TournamentRegistration mainReg) {
        Integer position = RegistrationPairPositions.computeDisplayedPositions(registrationViews.orderedPairPositions(tournamentId))
                .get(RegistrationSnapshotMapper.pairPosition(mainReg).groupId());
        if (position != null && !teamRepository.existsByTournamentIdAndTeamNumber(tournamentId, position)) {
            return position;
        }
        if (position != null) {
            log.warn("Team number {} for tournament {} already taken — falling back to next free number", position, tournamentId);
        }
        return teamRepository.findMaxTeamNumber(tournamentId).orElse(0) + 1;
    }

    /**
     * Игрок не может одновременно состоять в двух активных командах турнира. Проверяются
     * и {@code player1Id}, и {@code player2Id}: та же пара может перезаписаться с переставленными
     * ролями главного игрока и партнёра (например, после отмены и повторной регистрации).
     */
    private boolean isPlayerAlreadyOnActiveTeam(Long tournamentId, Long playerId) {
        if (playerId == null) {
            return false;
        }
        return teamRepository.existsByTournamentIdAndPlayer1Id(tournamentId, playerId)
                || teamRepository.existsByTournamentIdAndPlayer2Id(tournamentId, playerId);
    }

    private String buildPartnerName(TournamentRegistration reg) {
        String first = reg.getPartnerFirstName() != null ? reg.getPartnerFirstName() : "";
        String last  = reg.getPartnerLastName()  != null ? reg.getPartnerLastName()  : "";
        return (first + " " + last).trim();
    }

    private int largestPowerOf2(int n) {
        int p = 1;
        while (p * 2 <= n) p *= 2;
        return p;
    }

    private PlayoffStage playoffStageFor(int n) {
        if (n >= 16) return PlayoffStage.ROUND_OF_16;
        if (n >= 8)  return PlayoffStage.QUARTER_FINAL;
        if (n >= 4)  return PlayoffStage.SEMI_FINAL;
        return PlayoffStage.FINAL;
    }

    private PlayoffStage nextStage(PlayoffStage stage) {
        return switch (stage) {
            case ROUND_OF_16  -> PlayoffStage.QUARTER_FINAL;
            case QUARTER_FINAL -> PlayoffStage.SEMI_FINAL;
            case SEMI_FINAL    -> PlayoffStage.FINAL;
            case FINAL         -> null;
        };
    }

    private RegistrationSource parseSource(String src) {
        if (src == null || src.isBlank()) return null;
        try {
            return RegistrationSource.valueOf(src.toUpperCase());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * Номер команды — постоянный идентификатор для координатора, не меняется при пересортировке
     * по результатам квалификации (в отличие от {@code currentPosition}/места). Префикс
     * добавляется только здесь, в DTO-маппинге Team Playoff: {@link AmericanoTeam#getDisplayName()}
     * общий с Team Americano ({@code TeamAmericanoService}), его трогать нельзя.
     */
    private String formatTeamDisplayName(AmericanoTeam t) {
        return "№" + t.getTeamNumber() + " " + t.getDisplayName();
    }

    public AmericanoTeamDto toDto(AmericanoTeam t) {
        AmericanoTeamDto dto = new AmericanoTeamDto();
        playingSideMapper.fill(t, dto);
        dto.setId(t.getId());
        dto.setTournamentId(t.getTournament().getId());
        dto.setTeamNumber(t.getTeamNumber());
        dto.setCurrentPosition(t.getCurrentPosition());
        dto.setStatus(t.getStatus().name());
        dto.setDisplayName(formatTeamDisplayName(t));

        if (t.getPlayer1() != null) {
            dto.setPlayer1Id(t.getPlayer1().getId());
            dto.setPlayer1Name(t.getPlayer1().getNombre() + " " + t.getPlayer1().getApellido());
            dto.setPlayer1Email(t.getPlayer1().getEmail());
            dto.setPlayer1Phone(t.getPlayer1().getTelefono());
            dto.setPlayer1Nivel(Nivel.orNullIfSinEspecificar(t.getPlayer1().getNivelJugador()));
        }

        if (t.getPlayer2() != null) {
            dto.setPlayer2Id(t.getPlayer2().getId());
            dto.setPlayer2Name(t.getPlayer2().getNombre() + " " + t.getPlayer2().getApellido());
            dto.setPlayer2Email(t.getPlayer2().getEmail());
            dto.setPlayer2Phone(t.getPlayer2().getTelefono());
            dto.setPlayer2Nivel(Nivel.orNullIfSinEspecificar(t.getPlayer2().getNivelJugador()));
        } else {
            dto.setPlayer2Name(t.getPlayer2Name());
            dto.setPlayer2Phone(t.getPlayer2Phone());
        }

        dto.setTotalScore(t.getTotalScore());
        dto.setMatchesPlayed(t.getMatchesPlayed());
        dto.setMatchesWon(t.getMatchesWon());
        dto.setMatchesLost(t.getMatchesLost());
        dto.setMatchesDrawn(t.getMatchesDrawn());
        dto.setPointsScored(t.getPointsScored());
        dto.setPointsConceded(t.getPointsConceded());
        dto.setPointDifference(t.getPointDifference());

        dto.setSetsWon(t.getSetsWon());
        dto.setSetsLost(t.getSetsLost());
        dto.setGamesWon(t.getGamesWon());
        dto.setGamesLost(t.getGamesLost());
        dto.setSetDifference(t.getSetDifference());
        dto.setGameDifference(t.getGameDifference());

        dto.setRegistrationSource(t.getRegistrationSource() != null ? t.getRegistrationSource().name() : null);
        dto.setHasPaid(t.getHasPaid());
        dto.setAttended(t.getAttended());
        dto.setAdminComment(t.getAdminComment());

        return dto;
    }

    /**
     * Перенесено из TeamPlayoffViewController — нужно и контроллеру (рендер страниц),
     * и сервису (сериализация payload'а для WebSocket-уведомлений).
     */
    public AmericanoMatchDto toMatchDto(AmericanoMatch m) {
        AmericanoMatchDto dto = new AmericanoMatchDto();
        dto.setId(m.getId());
        dto.setMatchNumber(m.getMatchNumber());
        dto.setCourtNumber(m.getCourtNumber());
        dto.setStatus(AmericanoRoundStatus.valueOf(m.getStatus().name()));
        dto.setIsCompleted(m.isCompleted());
        dto.setTeam1Score(m.getTeam1Score());
        dto.setTeam2Score(m.getTeam2Score());
        dto.setNote(m.getNote());
        dto.setTournamentId(m.getTournament().getId());

        if (m.getTeam1Player1() != null) {
            dto.setTeam1Player1Id(m.getTeam1Player1().getId());
            dto.setTeam1Player1Name(
                    m.getTeam1Player1().getNombre() + " " + m.getTeam1Player1().getApellido());
        }
        // Номер команды нужен на карточке матча (квалификация, 1/8, 1/4, полуфинал, финал).
        // Эта же загрузка команды нужна для гостевого второго игрока ниже — без второго похода в БД.
        Optional<AmericanoTeam> team1 = m.getTeam1Id() != null ? teamRepository.findById(m.getTeam1Id()) : Optional.empty();
        Optional<AmericanoTeam> team2 = m.getTeam2Id() != null ? teamRepository.findById(m.getTeam2Id()) : Optional.empty();

        if (m.getTeam1Player2() != null) {
            dto.setTeam1Player2Id(m.getTeam1Player2().getId());
            dto.setTeam1Player2Name(
                    m.getTeam1Player2().getNombre() + " " + m.getTeam1Player2().getApellido());
        } else {
            // Гостевой (незарегистрированный) второй игрок: имя лежит в AmericanoTeam.player2Name,
            // FK team1Player2 на матче для него не заполняется.
            team1.ifPresent(t -> dto.setTeam1Player2Name(t.getPlayer2Name()));
        }
        if (m.getTeam2Player1() != null) {
            dto.setTeam2Player1Id(m.getTeam2Player1().getId());
            dto.setTeam2Player1Name(
                    m.getTeam2Player1().getNombre() + " " + m.getTeam2Player1().getApellido());
        }
        if (m.getTeam2Player2() != null) {
            dto.setTeam2Player2Id(m.getTeam2Player2().getId());
            dto.setTeam2Player2Name(
                    m.getTeam2Player2().getNombre() + " " + m.getTeam2Player2().getApellido());
        } else {
            team2.ifPresent(t -> dto.setTeam2Player2Name(t.getPlayer2Name()));
        }

        dto.setTeam1Games(m.getTeam1Games());
        dto.setTeam2Games(m.getTeam2Games());
        if (m.getPlayoffStage() != null) {
            dto.setPlayoffStage(m.getPlayoffStage().name());
            dto.setPlayoffPlayStarted(m.getPlayoffPlayStarted());
            dto.setTeam1Id(m.getTeam1Id());
            dto.setTeam2Id(m.getTeam2Id());
        }
        dto.setTeam1Id(m.getTeam1Id());
        dto.setTeam2Id(m.getTeam2Id());
        dto.setPriority(Boolean.TRUE.equals(m.getPriority()));
        dto.setPairingConfirmed(Boolean.TRUE.equals(m.getPairingConfirmed()));

        team1.ifPresent(t -> dto.setTeam1Number(t.getTeamNumber()));
        team2.ifPresent(t -> dto.setTeam2Number(t.getTeamNumber()));

        return dto;
    }
}
