package com.padle.core.padelcoreservice.service;

import com.padle.core.application.tournament.GenderFormat;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.identity.OwnerAccounts;
import com.padle.core.application.clubs.ClubDetails;
import com.padle.core.application.clubs.InternalClubReadPort;
import com.padle.core.padelcoreservice.service.contact.OrganizerContacts;
import com.padle.core.padelcoreservice.exception.OrganizerContactException;

import com.padle.core.padelcoreservice.dto.PublicCatalogFilter;
import com.padle.core.padelcoreservice.repository.PublicCatalogSpecification;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import java.time.ZoneId;
import com.padle.core.padelcoreservice.service.calendar.EventSchedule;
import com.padle.core.padelcoreservice.util.AfterCommit;
import com.padle.core.padelcoreservice.annotation.Counted;
import com.padle.core.padelcoreservice.annotation.Timed;
import com.padle.core.padelcoreservice.annotation.TrackErrors;
import com.padle.core.padelcoreservice.dto.TournamentDto;
import com.padle.core.padelcoreservice.dto.TournamentRegistrationDto;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.exception.TournamentRegistrationException;
import com.padle.core.padelcoreservice.mapper.TournamentMapper;
import com.padle.core.padelcoreservice.mapper.TournamentRegistrationMapper;
import com.padle.core.padelcoreservice.model.ParticipationRequest;
import com.padle.core.padelcoreservice.model.ParticipationRequest.Trigger;
import com.padle.core.padelcoreservice.model.enums.ParticipationStatus;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.conduct.kingofcourt.TournamentKingOfCourt;
import com.padle.core.persistence.tournament.TournamentRegistration;
import com.padle.core.padelcoreservice.model.americano.AmericanoPlayer;
import com.padle.core.padelcoreservice.model.enums.*;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.application.tournament.TournamentVisibility;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.persistence.conduct.kingofcourt.TournamentKingOfCourtRepository;
import com.padle.core.persistence.tournament.TournamentRegistrationRepository;
import com.padle.core.persistence.tournament.TournamentRepository;
import com.padle.core.padelcoreservice.repository.americano.AmericanoMatchRepository;
import com.padle.core.padelcoreservice.repository.americano.AmericanoPlayerRepository;
import com.padle.core.padelcoreservice.repository.americano.AmericanoRoundRepository;
import com.padle.core.padelcoreservice.repository.americano.AmericanoTeamRepository;
import com.padle.core.padelcoreservice.service.cancellation.RegistrationCancellationService;
import com.padle.core.padelcoreservice.service.cancellation.CancellationContext;
import com.padle.core.application.registration.CancellationHistory.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class TournamentService {

    private final RegistrationCancellationService cancellations;
    private final TournamentRepository tournamentRepository;
    private final TournamentRegistrationRepository registrationRepository;
    private final TournamentMapper tournamentMapper;
    private final TournamentRegistrationMapper registrationMapper;
    private final InternalClubReadPort clubReads;
    private final PlayerRepository playerRepository;
    private final TournamentKingOfCourtRepository tournamentKingOfCourtRepository;
    private final EmailService emailService;
    private final TournamentAccessService tournamentAccessService;
    private final ClubAccountService clubAccounts;
    private final OwnerAccounts ownerAccounts;

    // Добавляем репозитории Americano
    private final AmericanoPlayerRepository americanoPlayerRepository;
    private final AmericanoRoundRepository americanoRoundRepository;
    private final AmericanoMatchRepository americanoMatchRepository;
    private final AmericanoTeamRepository americanoTeamRepository;
    private final MessageSource messageSource;
    private final PairTermsService pairTerms;
    private final ParticipationRequests participationRequests;

    @Value("${app.base-url:http://localhost:8080}")
    private String baseUrl;

    // ==================== Базовые методы для турниров ====================

    public List<TournamentDto> getAllTournaments() {
        return TournamentListOrder.sort(mapToDtoWithDetails(tournamentRepository.findAll()),
                LocalDate.now(EventSchedule.zone(null)));
    }

    /**
     * Турниры SOLO_POR_ENLACE не попадают в публичные списки/расписание/поиск, но доступ
     * по id (прямая ссылка) не фильтруется — см. getActiveTournamentById и т.п.
     */
    private List<TournamentDto> filterPublicOnly(List<TournamentDto> dtos) {
        return dtos.stream()
                .filter(dto -> dto.getVisibilidad() != TournamentVisibility.SOLO_POR_ENLACE)
                .collect(Collectors.toList());
    }

    /**
     * Публичная версия getAllTournaments() — для GET /api/tournaments (без авторизации).
     * getAllTournaments() сам не фильтруется, т.к. переиспользуется админкой
     * (AdminController, getTournamentsForOwner) и TestTournamentController.
     */
    public List<TournamentDto> getAllPublicTournaments() {
        return filterPublicOnly(getAllTournaments());
    }

    public Optional<TournamentDto> getTournamentDtoById(Long id) {
        return tournamentRepository.findById(id)
                .map(this::mapToDtoWithDetails);
    }

    public Optional<Tournament> getTournamentById(Long id) {
        return tournamentRepository.findById(id);
    }

    public List<TournamentDto> getTournamentsByClub(Long clubId) {
        return mapToDtoWithDetails(tournamentRepository.findByClubId(clubId));
    }

    /**
     * Публичная версия getTournamentsByClub() — для GET /api/tournaments/club/{clubId}.
     * getTournamentsByClub() сам не фильтруется, т.к. переиспользуется админкой (AdminController).
     */
    public List<TournamentDto> getPublicTournamentsByClub(Long clubId) {
        return filterPublicOnly(getTournamentsByClub(clubId));
    }

    @Timed(
            name = "tournament.upcoming.time",
            description = "Time taken to fetch upcoming tournaments",
            tags = {"service=tournament", "operation=upcoming"}
    )
    public List<TournamentDto> getUpcomingTournaments() {
        log.debug("Fetching upcoming active tournaments with REGISTRO_ABIERTO status");
        return filterPublicOnly(mapToDtoWithDetails(
                tournamentRepository.findUpcomingActiveTournaments(TournamentStatus.REGISTRO_ABIERTO)));
    }

    public List<TournamentDto> getTournamentsByStatus(TournamentStatus status) {
        return filterPublicOnly(mapToDtoWithDetails(tournamentRepository.findByEstado(status)));
    }

    @Timed(
            name = "tournament.search.time",
            description = "Time taken to search tournaments",
            tags = {"service=tournament", "operation=search"}
    )
    public List<TournamentDto> searchTournaments(Long clubId, GenderFormat genero, String nivel,
                                                 TournamentType tipo, TournamentStatus estado) {
        return filterPublicOnly(mapToDtoWithDetails(
                tournamentRepository.searchTournaments(clubId, genero, nivel, tipo, estado)));
    }

    @Timed(
            name = "tournament.dashboard.visible.time",
            description = "Time taken to fetch visible tournaments for player dashboard",
            tags = {"service=tournament", "operation=dashboardVisible"}
    )
    @Transactional(readOnly = true)
    public List<TournamentDto> getVisibleTournamentsForPlayer(Set<Long> activeRegistrationTournamentIds) {
        List<Tournament> visible = tournamentRepository.findByIsActiveTrue().stream()
                .filter(t -> t.getEstado() == TournamentStatus.REGISTRO_ABIERTO
                        || t.getEstado() == TournamentStatus.PUBLICADO)
                .filter(t -> t.getVisibilidad() != TournamentVisibility.SOLO_POR_ENLACE
                        || activeRegistrationTournamentIds.contains(t.getId()))
                .toList();
        List<TournamentDto> dtos = mapToDtoWithDetails(visible);
        dtos.sort(Comparator.comparing(TournamentDto::getFechaInicio)
                .thenComparing(TournamentDto::getHoraInicio));
        return dtos;
    }

    /**
     * Результат для дашборда игрока: исторические турниры + id турниров с активной регистрацией.
     * Оба списка строятся из одного запроса регистраций.
     */
    public record PlayerDashboardTournaments(List<TournamentDto> historical, List<Long> activeTournamentIds) {}

    @Timed(
            name = "tournament.dashboard.historical.time",
            description = "Time taken to fetch historical + active-registration tournaments for player dashboard",
            tags = {"service=tournament", "operation=dashboardHistorical"}
    )
    @Transactional(readOnly = true)
    public PlayerDashboardTournaments getHistoricalAndActiveTournamentsByPlayer(Long playerId) {
        List<TournamentRegistration> registrations = registrationRepository.findActiveRegistrationsByPlayerId(playerId);

        List<Tournament> historicalTournaments = registrations.stream()
                .map(TournamentRegistration::getTournament)
                .filter(t -> t.getEstado() == TournamentStatus.CERRADO
                        || t.getEstado() == TournamentStatus.FINALIZADO
                        || t.getEstado() == TournamentStatus.CANCELADO)
                .collect(Collectors.toList());
        List<TournamentDto> historicalDtos = mapToDtoWithDetails(historicalTournaments);
        historicalDtos.sort(Comparator.comparing(TournamentDto::getFechaInicio)
                .thenComparing(TournamentDto::getHoraInicio));

        List<Long> activeTournamentIds = registrations.stream()
                .map(r -> r.getTournament().getId())
                .collect(Collectors.toList());

        return new PlayerDashboardTournaments(historicalDtos, activeTournamentIds);
    }

    /**
     * Одна запись «Мои мероприятия» — турнир + статус и позиция в листе ожидания
     * собственной регистрации игрока (не инварианты статуса самого турнира).
     */
    public record MyTournamentEntry(TournamentDto tournament, RegistrationStatus registrationStatus,
                                     Integer waitlistPosition, LocalDateTime registrationDate,
                                     ParticipationStatus participationStatus,
                                     boolean replacementNeeded) {
        public MyTournamentEntry(TournamentDto tournament, RegistrationStatus registrationStatus,
                                 Integer waitlistPosition, LocalDateTime registrationDate) {
            this(tournament, registrationStatus, waitlistPosition, registrationDate,
                    ParticipationStatus.NOT_REQUIRED, false);
        }
    }

    /**
     * Обзор «Мои мероприятия» для клиента 1Padel.App — только чтение, то же разбиение
     * турниров по {@link TournamentStatus}, что и в дашборде игрока
     * ({@link #getHistoricalAndActiveTournamentsByPlayer}), но с сохранением статуса/
     * позиции в листе ожидания каждой регистрации.
     */
    public record PlayerTournamentsOverview(List<MyTournamentEntry> upcoming, List<TournamentDto> historical) {}

    @Timed(
            name = "tournament.my.tournaments.time",
            description = "Time taken to fetch player's own tournaments overview",
            tags = {"service=tournament", "operation=myTournaments"}
    )
    @Transactional(readOnly = true)
    public PlayerTournamentsOverview getMyTournamentsOverview(Long playerId) {
        List<TournamentRegistration> registrations = registrationRepository.findActiveRegistrationsByPlayerId(playerId);

        List<TournamentRegistration> upcomingRegistrations = registrations.stream()
                .filter(r -> r.getTournament().getEstado() == TournamentStatus.PUBLICADO
                        || r.getTournament().getEstado() == TournamentStatus.REGISTRO_ABIERTO)
                .toList();
        Map<Long, TournamentDto> upcomingDtosByTournamentId = mapToDtoWithDetails(
                upcomingRegistrations.stream().map(TournamentRegistration::getTournament).toList())
                .stream()
                .collect(Collectors.toMap(TournamentDto::getId, dto -> dto));
        var requests = participationRequests.current(upcomingRegistrations);
        List<MyTournamentEntry> upcoming = upcomingRegistrations.stream()
                .map(r -> new MyTournamentEntry(
                        upcomingDtosByTournamentId.get(r.getTournament().getId()),
                        r.getStatus(),
                        r.getWaitlistPosition(),
                        r.getRegistrationDate(),
                        Optional.ofNullable(requests.get(r.getId())).map(ParticipationRequest::getStatus)
                                .orElse(ParticipationStatus.NOT_REQUIRED),
                        r.needsReplacementInMain()))
                .sorted(Comparator.comparing(e -> e.tournament().getFechaInicio()))
                .collect(Collectors.toList());

        List<Tournament> historicalTournaments = registrations.stream()
                .map(TournamentRegistration::getTournament)
                .filter(t -> t.getEstado() == TournamentStatus.CERRADO
                        || t.getEstado() == TournamentStatus.FINALIZADO
                        || t.getEstado() == TournamentStatus.CANCELADO)
                .collect(Collectors.toList());
        List<TournamentDto> historicalDtos = mapToDtoWithDetails(historicalTournaments);
        historicalDtos.sort(Comparator.comparing(TournamentDto::getFechaInicio)
                .thenComparing(TournamentDto::getHoraInicio));

        return new PlayerTournamentsOverview(upcoming, historicalDtos);
    }

    // ==================== Методы для регистрации ====================
    @Timed(
            name = "tournament.registration.time",
            description = "Time taken to register player for tournament",
            percentiles = true,
            tags = {"service=tournament", "operation=register"}
    )
    @Counted(
            name = "tournament.registration.attempts",
            description = "Total registration attempts",
            tags = {"operation=register"}
    )
    @TrackErrors(
            name = "tournament.registration.errors",
            exceptions = {
                    ResourceNotFoundException.class,
                    TournamentRegistrationException.class,
                    IllegalArgumentException.class
            }
    )
    @Transactional
    public TournamentRegistrationDto registerPlayer(Long tournamentId, Long playerId) {
        log.info("Registering player {} to tournament {}", playerId, tournamentId);

        // Проверяем существование турнира
        Tournament tournament = tournamentRepository.findById(tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament not found with id: " + tournamentId));

        if (tournament.getModalidad() == Modalidad.DOBLES) {
            throw new TournamentRegistrationException(messageSource.getMessage(
                    "registration.reserve.use_doubles", null, LocaleContextHolder.getLocale()));
        }

        PlayerPadel player = playerRepository.findById(playerId)
                .orElseThrow(() -> new ResourceNotFoundException("Player not found with id: " + playerId));

        // ========== ДОБАВЛЯЕМ ПРОВЕРКУ КОНТАКТОВ ==========
        if (!player.hasValidContact()) {
            throw new TournamentRegistrationException(
                    messageSource.getMessage("contact.validation.PHONE_REQUIRED", null, LocaleContextHolder.getLocale())
            );
        }
        // ========== КОНЕЦ ПРОВЕРКИ ==========

        // Правило "±1 ступень" для самостоятельной регистрации на категорийный турнир.
        // Не применяется к ручной регистрации через TestTournamentController
        // (там своя JDBC-логика, этот метод не вызывается).
        TournamentLevelPolicy.assertEligible(tournament.getTipo(), tournament.getCategoriaNivel(),
                player.getNivelJugador(), messageSource, LocaleContextHolder.getLocale());

        // Проверяем, активен ли турнир
        if (!tournament.getIsActive()) {
            throw new TournamentRegistrationException("Tournament is not active");
        }

        // Разрешаем регистрацию для статусов PUBLICADO и REGISTRO_ABIERTO
        if (tournament.getEstado() != TournamentStatus.PUBLICADO &&
                tournament.getEstado() != TournamentStatus.REGISTRO_ABIERTO) {
            throw new TournamentRegistrationException("Registration is not open for this tournament. Current status: " + tournament.getEstado());
        }

        // Проверяем, не начался ли уже турнир
        if (tournament.getFechaInicio().isBefore(java.time.LocalDate.now())) {
            throw new TournamentRegistrationException("Tournament has already started");
        }

        // Проверяем, есть ли уже регистрация у игрока (даже неактивная)
        Optional<TournamentRegistration> existingRegistration =
                registrationRepository.findByTournamentIdAndPlayerId(tournamentId, playerId);

        if (existingRegistration.isPresent()) {
            TournamentRegistration reg = existingRegistration.get();

            // ИСПРАВЛЕНО: если регистрация активна - нельзя
            if (reg.getIsActive()) {
                throw new TournamentRegistrationException("Ya estás registrado en este torneo");
            }

            // ИСПРАВЛЕНО: если регистрация неактивна (отменена) - реактивируем
            log.info("Reactivating cancelled registration with id: {}, old status: {}",
                    reg.getId(), reg.getStatus());

            // ВАЖНО: определяем статус ДО мутации сущности.
            // reg.setIsActive(true) помечает entity dirty, и JPA (FlushMode.AUTO)
            // сбрасывает её в БД перед следующим запросом — тогда countActiveRegistrations
            // считает самого регистрирующегося игрока, получает cupoMax и ошибочно
            // отправляет его в waitlist при наличии свободного места.
            long confirmedCount = registrationRepository.countByTournamentIdAndStatus(
                    tournamentId, RegistrationStatus.CONFIRMED);
            RegistrationStatus newStatus;
            Integer newPosition = null;
            Integer newWaitlistPosition = null;

            if (confirmedCount < tournament.getCupoMax()) {
                newStatus = RegistrationStatus.CONFIRMED;
                newPosition = (int) confirmedCount + 1;
                log.info("Player {} will be re-confirmed for tournament {} at position {}",
                        playerId, tournamentId, newPosition);
            } else {
                newWaitlistPosition = registrationRepository.findMaxWaitlistPosition(tournamentId)
                        .orElse(0) + 1;
                newStatus = RegistrationStatus.WAITLIST;
                log.info("Player {} will be added to waitlist for tournament {} at position {}",
                        playerId, tournamentId, newWaitlistPosition);
            }

            // Теперь мутируем сущность и сохраняем
            // Bug #3 fix: сбрасываем счётчик попыток приглашений при реактивации,
            // иначе игрок с 2 попытками сразу получит CANCELLED вместо нового приглашения
            reg.setInvitationAttempts(0);
            reg.setIsActive(true);
            reg.setRegistrationDate(LocalDateTime.now());
            reg.setCancellationDate(null);
            reg.setCancellationReason(null);
            reg.invalidateActionTokens();
            reg.setStatus(newStatus);
            reg.setPosition(newPosition);
            reg.setWaitlistPosition(newWaitlistPosition);

            TournamentRegistration updatedRegistration = registrationRepository.save(reg);

            if (newStatus == RegistrationStatus.CONFIRMED) {
                sendConfirmationEmail(player, tournament);
            } else {
                sendWaitlistNotification(player, tournament, newWaitlistPosition);
            }

            return registrationMapper.toDto(updatedRegistration);
        }

        // Создаем новую регистрацию (если нет существующей)
        TournamentRegistration registration = TournamentRegistration.builder()
                .tournament(tournament)
                .player(player)
                .registrationDate(LocalDateTime.now())
                .isActive(true)
                .build();

        long occupiedSpots = registrationRepository.countActiveRegistrations(tournamentId);

        long confirmedCount = registrationRepository.countByTournamentIdAndStatus(
                tournamentId, RegistrationStatus.CONFIRMED);

        log.debug("Tournament {} - Modalidad: {}, Occupied spots: {}, CupoMax: {}",
                tournamentId, tournament.getModalidad(), occupiedSpots, tournament.getCupoMax());

        if (occupiedSpots < tournament.getCupoMax()) {
            registration.setStatus(RegistrationStatus.CONFIRMED);
            registration.setPosition((int) confirmedCount + 1);
            log.info("Player {} confirmed for tournament {}", playerId, tournamentId);

            // Отправляем email о подтверждении
            sendConfirmationEmail(player, tournament);

        } else {
            int waitlistPosition = registrationRepository.findMaxWaitlistPosition(tournamentId)
                    .orElse(0) + 1;
            registration.setStatus(RegistrationStatus.WAITLIST);
            registration.setWaitlistPosition(waitlistPosition);
            log.info("Player {} added to waitlist for tournament {} at position {}",
                    playerId, tournamentId, waitlistPosition);

            // Отправляем email о добавлении в лист ожидания
            sendWaitlistNotification(player, tournament, waitlistPosition);
        }

        TournamentRegistration savedRegistration = registrationRepository.save(registration);
        return registrationMapper.toDto(savedRegistration);
    }

    private void sendWaitlistNotification(PlayerPadel player, Tournament tournament, int waitlistPosition) {
        try {
            String dateStr = tournament.getFechaInicio().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
            String timeStr = tournament.getHoraInicio().format(DateTimeFormatter.ofPattern("HH:mm"));
            String clubName = resolveClubName(tournament.getClubId());

            // Отправляем письмо о добавлении в лист ожидания
            emailService.sendWaitlistNotificationEmail(
                    player.getEmail(),
                    player.getNombre(),
                    tournament.getNombre(),
                    dateStr,
                    timeStr,
                    clubName,
                    waitlistPosition,
                    player.getLocale()
            );
            log.info("Waitlist notification email sent to {}", player.getEmail());
        } catch (Exception e) {
            log.error("Error sending waitlist notification email: {}", e.getMessage(), e);
        }
    }

    @Timed(
            name = "tournament.cancellation.time",
            description = "Time taken to cancel registration",
            tags = {"operation=cancel"}  // ← правильный формат key=value
    )
    @Counted(
            name = "tournament.cancellation.attempts",
            description = "Cancellation attempts count",
            tags = {"operation=cancel"}  // ← правильный формат
    )
    @TrackErrors(
            name = "tournament.cancellation.errors",
            exceptions = {ResourceNotFoundException.class, TournamentRegistrationException.class}
    )
    @Transactional
    public void cancelRegistration(Long tournamentId, Long playerId, String reason) {
        cancelRegistration(tournamentId,playerId,reason,null);
    }

    @Transactional
    public void cancelRegistration(Long tournamentId, Long playerId, String reason, Long expectedVersion) {
        log.info("Cancelling registration for player {} from tournament {}", playerId, tournamentId);

        Tournament tournament = tournamentRepository.lockById(tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament not found"));
        TournamentRegistration registration = registrationRepository
                .findByTournamentIdAndPlayerId(tournamentId, playerId)
                .orElseThrow(() -> new ResourceNotFoundException("Registration not found"));

        requireCancellationVersion(registration,expectedVersion);
        if (!Boolean.TRUE.equals(registration.getIsActive())) {
            return;
        }

        Optional<TournamentRegistration> remainingPartner = findActivePairPartner(tournamentId, registration);
        if (PairTermsService.accepted(registration)) {
            if (remainingPartner.isEmpty() || !pairTerms.isCancellable(tournament)) {
                throw new TournamentRegistrationException("PAIR_CANCELLATION_CONFIRMATION_REQUIRED");
            }
        } else if (!tournament.canCancelRegistration()) {
            throw new TournamentRegistrationException("Cannot cancel registration after deadline");
        }

        withdrawParticipant(tournament, registration, remainingPartner, playerId, reason);
    }

    void declineParticipation(TournamentRegistration row, long actorId) {
        Tournament tournament = row.getTournament();
        var remaining = findActivePairPartner(tournament.getId(), row);
        if (remaining.isEmpty() && PairTermsService.accepted(row)) {
            var quote = pairTerms.cancellation(tournament, row);
            pairTerms.saveCancellation(row, actorId, quote);
            cancelPairMembers(tournament, List.of(row), null, quote,
                    CancellationContext.participant(actorId, Scope.PAIR, Reason.PAIR_WITHDRAWAL));
            return;
        }
        withdrawParticipant(tournament, row, remaining, actorId, null);
    }

    private void withdrawParticipant(Tournament tournament, TournamentRegistration registration,
                                     Optional<TournamentRegistration> remainingPartner, long actorId, String reason) {
        Long tournamentId = tournament.getId();
        RegistrationStatus oldStatus = registration.getStatus();

        // Отменяем регистрацию
        cancellations.cancel(List.of(registration),CancellationContext.participant(actorId,Scope.PARTICIPANT,Reason.PARTICIPANT_WITHDRAWAL),reason);
        registrationRepository.save(registration);
        remainingPartner.ifPresent(this::retainIncompletePair);

        log.info("Registration cancelled. Old status: {}, New status: {}, Active: {}",
                oldStatus, registration.getStatus(), registration.getIsActive());

        sendRegistrationCancelledEmail(registration, tournament, reason);

        boolean heldPlace = oldStatus == RegistrationStatus.CONFIRMED || oldStatus == RegistrationStatus.PAIR_REGISTERED;
        if (tournament.getModalidad() == Modalidad.DOBLES) {
            if ((heldPlace && remainingPartner.isEmpty()) || oldStatus == RegistrationStatus.WAITLIST) {
                reorderPairPositions(tournamentId);
                processWaitlistForTournament(tournamentId);
            }
        } else if (heldPlace) {
            processWaitlistForTournament(tournamentId);
            reorderPositions(tournamentId);
        }
    }

    private void requireCancellationVersion(TournamentRegistration row,Long expectedVersion) {
        if(Boolean.TRUE.equals(row.getIsActive()) && expectedVersion!=null && !expectedVersion.equals(row.getCancellationVersion())) {
            throw new TournamentRegistrationException(messageSource.getMessage("registration.cancellation.changed",null,LocaleContextHolder.getLocale()));
        }
    }

    Optional<TournamentRegistration> findActivePairPartner(Long tournamentId,
                                                                    TournamentRegistration registration) {
        if (!Boolean.TRUE.equals(registration.getIsDoubleRegistration())) {
            return Optional.empty();
        }
        return registrationRepository.findByTournamentId(tournamentId).stream()
                .filter(other -> !other.getId().equals(registration.getId()))
                .filter(other -> Boolean.TRUE.equals(other.getIsActive()))
                .filter(other -> Boolean.TRUE.equals(other.getIsDoubleRegistration()))
                .filter(other -> registration.getPairBookingId() != null
                        ? registration.getPairBookingId().equals(other.getPairBookingId())
                        : (registration.getMainPlayerId() != null
                        && Objects.equals(other.getMainPlayerId(), registration.getMainPlayerId()))
                        || Optional.ofNullable(other.getPartner())
                                .map(player -> player.getId().equals(registration.getPlayer().getId()))
                                .orElse(false))
                .findFirst();
    }

    private void retainIncompletePair(TournamentRegistration partner) {
        partner.setPartner(null);
        partner.setPartnerFirstName(null);
        partner.setPartnerLastName(null);
        partner.setPartnerPhone(null);
        partner.setPartnerEmail(null);
        partner.setPartnerTelegram(null);
        partner.setMainPlayerId(partner.getPlayer().getId());
        partner.setReplacementSearch(false);
        if (partner.getStatus() == RegistrationStatus.WAITLIST) {
            partner.setIsDoubleRegistration(false);
            partner.setWaitlistPosition(null);
        }
        registrationRepository.save(partner);
    }

    @Timed(
            name = "tournament.waitlist.process.time",
            description = "Time taken to process waitlist",
            tags = {"operation=processWaitlist"}
    )
    @Transactional
    protected void processWaitlistForTournament(Long tournamentId) {
        log.info("Processing waitlist for tournament {}", tournamentId);

        Tournament tournament = tournamentRepository.findById(tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament not found"));

        if (tournament.getModalidad() == Modalidad.DOBLES) {
            Tournament locked = tournamentRepository.lockById(tournamentId)
                    .orElseThrow(() -> new ResourceNotFoundException("Tournament not found"));
            processDoublesWaitlist(locked, Set.of());
            return;
        }

        long confirmed = registrationRepository.countByTournamentIdAndStatus(tournamentId, RegistrationStatus.CONFIRMED);
        int available = tournament.getCupoMax() - (int) confirmed;
        if (available > 0) {
            var waitlist = registrationRepository.findByTournamentIdAndStatusOrderByWaitlistPositionAsc(
                    tournamentId, RegistrationStatus.WAITLIST);
            waitlist.stream().limit(available).forEach(row -> autoConfirmFromWaitlist(row, tournament));
            if (!waitlist.isEmpty()) reorderPositions(tournamentId);
        }
    }

    RegistrationStatus previewPairStatus(Tournament tournament, List<TournamentRegistration> pair) {
        if (pair.stream().anyMatch(TournamentRegistration::isConfirmed)) return RegistrationStatus.CONFIRMED;
        int available = tournament.getCupoMax() - Math.toIntExact(registrationRepository.countConfirmedPairs(tournament.getId()));
        var earliest = pair.stream().map(TournamentRegistration::queueTime).filter(Objects::nonNull)
                .min(Comparator.naturalOrder()).orElseGet(LocalDateTime::now);
        long smallestId = pair.stream().map(TournamentRegistration::getId).filter(Objects::nonNull)
                .min(Comparator.naturalOrder()).orElse(Long.MAX_VALUE);
        long ahead = readyReservePairs(tournament.getId()).stream().filter(waiting -> waiting.stream()
                .noneMatch(row -> pair.stream().anyMatch(member -> Objects.equals(member.getId(), row.getId()))))
                .filter(waiting -> {
                    var time = waiting.stream().map(TournamentRegistration::queueTime).min(Comparator.naturalOrder()).orElseThrow();
                    long firstId = waiting.stream().mapToLong(TournamentRegistration::getId).min().orElseThrow();
                    return time.isBefore(earliest) || (time.equals(earliest) && firstId < smallestId);
                }).count();
        return ahead < available ? RegistrationStatus.CONFIRMED : RegistrationStatus.WAITLIST;
    }

    private void processDoublesWaitlist(Tournament tournament, Set<Long> deferred) {
        registrationRepository.flush();
        Long tournamentId = tournament.getId();
        int occupied = Math.toIntExact(registrationRepository.countConfirmedPairs(tournamentId));
        int waitingPosition = 1;
        for (var pair : readyReservePairs(tournamentId)) {
            if (occupied < tournament.getCupoMax() && pair.stream().noneMatch(row -> deferred.contains(row.getId()))) {
                confirmReservePair(pair, ++occupied, tournament, true);
            } else {
                for (var row : pair) row.setWaitlistPosition(waitingPosition);
                waitingPosition++;
            }
        }
        registrationRepository.flush();
    }

    private List<List<TournamentRegistration>> readyReservePairs(Long tournamentId) {
        var rows = registrationRepository.findByTournamentIdAndStatusAndPartnerIsNotNullOrderByWaitlistPositionAsc(
                tournamentId, RegistrationStatus.WAITLIST);
        var byPlayer = new HashMap<Long, TournamentRegistration>();
        rows.stream().filter(row -> Boolean.TRUE.equals(row.getIsActive()) && Boolean.TRUE.equals(row.getIsDoubleRegistration()))
                .forEach(row -> byPlayer.put(row.getPlayer().getId(), row));
        return byPlayer.values().stream()
                .filter(row -> row.getPlayer().getId() < row.getPartner().getId())
                .filter(row -> Optional.ofNullable(byPlayer.get(row.getPartner().getId()))
                        .map(other -> other.getPartner().getId().equals(row.getPlayer().getId())).orElse(false))
                .map(row -> List.of(row, byPlayer.get(row.getPartner().getId())))
                .sorted(Comparator.<List<TournamentRegistration>, LocalDateTime>comparing(
                        pair -> pair.stream().map(TournamentRegistration::queueTime).min(Comparator.naturalOrder()).orElseThrow())
                        .thenComparing(pair -> Math.min(pair.get(0).getId(), pair.get(1).getId())))
                .toList();
    }

    private void confirmReservePair(List<TournamentRegistration> pair, int position, Tournament tournament,
                                    boolean automatic) {
        for (var row : pair) {
            row.confirm();
            row.setPosition(position);
            row.setPartnerActionToken(null);
            if (automatic) {
                participationRequests.open(row, Trigger.RESERVE);
            }
            if (!automatic || !participationRequests.sendsResponseEmail()) {
                sendWaitlistAutoConfirmEmail(row, tournament);
            }
        }
    }

    private void autoConfirmFromWaitlist(TournamentRegistration registration, Tournament tournament) {
        long confirmedCount = registrationRepository.countByTournamentIdAndStatus(
                tournament.getId(), RegistrationStatus.CONFIRMED);

        registration.confirm();
        registration.setPosition((int) confirmedCount + 1);
        registrationRepository.save(registration);

        log.info("Player {} auto-confirmed from waitlist for tournament {}",
                registration.getPlayer().getId(), tournament.getId());

        sendWaitlistAutoConfirmEmail(registration, tournament);
    }

    private void sendWaitlistAutoConfirmEmail(TournamentRegistration registration, Tournament tournament) {
        PlayerPadel player = registration.getPlayer();
        if (player.isGuestAccount()) {
            GuestPartnerNotice.forward(emailService, registration, tournament.getNombre(), GuestPartnerNotice.Kind.CONFIRMED);
            return;
        }
        try {
            String email = player.getEmail();
            String name = player.getNombre();
            var locale = player.getLocale();
            String tournamentName = tournament.getNombre();
            String dateStr = tournament.getFechaInicio().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
            String timeStr = tournament.getHoraInicio().format(DateTimeFormatter.ofPattern("HH:mm"));
            String clubName = resolveClubName(tournament.getClubId());
            String tournamentUrl = "%s/torneo/%d".formatted(baseUrl, tournament.getId());
            AfterCommit.run(() -> emailService.sendWaitlistAutoConfirmEmail(
                    email, name, tournamentName, dateStr, timeStr, clubName, tournamentUrl, locale));
        } catch (Exception e) {
            log.error("Не удалось подготовить уведомление об изменении регистрации", e);
        }
    }

    private void sendConfirmationEmail(PlayerPadel player, Tournament tournament) {
        try {
            String dateStr = tournament.getFechaInicio().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
            String timeStr = tournament.getHoraInicio().format(DateTimeFormatter.ofPattern("HH:mm"));
            String clubName = resolveClubName(tournament.getClubId());

            emailService.sendTournamentConfirmationEmail(
                    player.getEmail(),
                    player.getNombre(),
                    tournament.getNombre(),
                    dateStr,
                    timeStr,
                    clubName,
                    tournament.getFormattedCancellationDeadline(),
                    tournament.getTipo(),
                    player.getLocale()
            );
            log.info("Tournament confirmation email sent to {}", player.getEmail());
        } catch (Exception e) {
            log.error("Error sending tournament confirmation email: {}", e.getMessage(), e);
        }
    }

    private void sendRegistrationCancelledEmail(TournamentRegistration registration, Tournament tournament, String reason) {
        sendRegistrationCancelledEmail(registration, tournament, reason, null);
    }

    private void sendRegistrationCancelledEmail(TournamentRegistration registration, Tournament tournament, String reason,
                                                PairTermsService.Cancellation quote) {
        PlayerPadel player = registration.getPlayer();
        if (player.isGuestAccount()) {
            GuestPartnerNotice.forward(emailService, registration, tournament.getNombre(), GuestPartnerNotice.Kind.CANCELLED);
            return;
        }
        try {
            String email = player.getEmail();
            String name = player.getNombre();
            var locale = player.getLocale();
            String tournamentName = tournament.getNombre();
            String dateStr = tournament.getFechaInicio().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
            String timeStr = tournament.getHoraInicio().format(DateTimeFormatter.ofPattern("HH:mm"));
            String clubName = resolveClubName(tournament.getClubId());
            AfterCommit.run(() -> {
                if (quote == null) {
                    emailService.sendRegistrationCancelledEmail(email, name, tournamentName, dateStr, timeStr, clubName, reason, locale);
                } else if (!PlayerPadel.isGuestEmail(email)) {
                    emailService.sendPairCancellationEmail(email, name, tournamentName, dateStr, timeStr, clubName, quote, locale);
                }
            });
        } catch (Exception e) {
            log.error("Не удалось подготовить уведомление об изменении регистрации", e);
        }
    }

    private void sendMovedToReserveEmail(TournamentRegistration registration, Tournament tournament) {
        PlayerPadel player = registration.getPlayer();
        if (player.isGuestAccount()) {
            GuestPartnerNotice.forward(emailService, registration, tournament.getNombre(), GuestPartnerNotice.Kind.WAITLIST);
            return;
        }
        try {
            String dateStr = tournament.getFechaInicio().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
            String timeStr = tournament.getHoraInicio().format(DateTimeFormatter.ofPattern("HH:mm"));
            String clubName = resolveClubName(tournament.getClubId());

            emailService.sendMovedToReserveEmail(
                    player.getEmail(),
                    player.getNombre(),
                    tournament.getNombre(),
                    dateStr,
                    timeStr,
                    clubName,
                    player.getLocale()
            );
            log.info("Moved-to-reserve email sent to {}", player.getEmail());
        } catch (Exception e) {
            log.error("Error sending moved-to-reserve email: {}", e.getMessage(), e);
        }
    }

    // ==================== Остальные методы без изменений ====================

    public List<TournamentRegistrationDto> getRegistrationsByTournament(Long tournamentId) {
        return mapRegistrationsForDisplay(registrationRepository
                .findByTournamentIdOrderByPositionAscWaitlistPositionAsc(tournamentId));
    }

    /** The public API uses the same ordering and pair grouping as the site, excluding inactive rows. */
    @Transactional(readOnly = true)
    public List<TournamentRegistrationDto> getActiveRegistrationsByTournament(Long tournamentId) {
        return mapRegistrationsForDisplay(registrationRepository
                .findByTournamentIdOrderByPositionAscWaitlistPositionAsc(tournamentId).stream()
                .filter(r -> Boolean.TRUE.equals(r.getIsActive()))
                .toList());
    }

    private List<TournamentRegistrationDto> mapRegistrationsForDisplay(List<TournamentRegistration> registrations) {

        // Строим карту mainPlayerId → список регистраций пары
        Map<Long, List<TournamentRegistration>> pairMap = registrations.stream()
                .filter(r -> Boolean.TRUE.equals(r.getIsDoubleRegistration()) && r.getMainPlayerId() != null)
                .collect(Collectors.groupingBy(TournamentRegistration::getMainPlayerId));

        // Дедупликация: для парных регистраций оставляем одну запись на пару.
        Set<String> seenPairKeys = new HashSet<>();
        List<TournamentRegistration> deduped = registrations.stream()
                .filter(r -> {
                    if (!Boolean.TRUE.equals(r.getIsDoubleRegistration())) return true;

                    Long pid = r.getPlayer().getId();
                    Long partnerId = r.getPartner() != null ? r.getPartner().getId() : null;

                    // Пара с mainPlayerId: показываем только строку основного игрока
                    if (r.getMainPlayerId() != null) {
                        if (!pid.equals(r.getMainPlayerId())) return false;
                        if (partnerId == null) return true;
                        long lo = Math.min(pid, partnerId);
                        long hi = Math.max(pid, partnerId);
                        return seenPairKeys.add(lo + "-" + hi);
                    }

                    // Пара без mainPlayerId (solo-pair flow): показываем строку с меньшим player_id
                    if (partnerId == null) return true;
                    if (pid >= partnerId) return false;
                    return seenPairKeys.add(pid + "-" + partnerId);
                })
                .collect(Collectors.toList());

        return deduped.stream()
                .map(reg -> {
                    TournamentRegistrationDto dto = registrationMapper.toDto(reg);

                    if (Boolean.TRUE.equals(reg.getIsDoubleRegistration())
                            && reg.getMainPlayerId() != null
                            && dto.getPartnerNombre() == null) {

                        List<TournamentRegistration> pair = pairMap.get(reg.getMainPlayerId());
                        if (pair != null) {
                            pair.stream()
                                    .filter(r -> !r.getPlayer().getId().equals(reg.getPlayer().getId()))
                                    .findFirst()
                                    .ifPresent(partnerReg -> {
                                        PlayerPadel partner = partnerReg.getPlayer();
                                        dto.setPartnerNombre(partner.getNombre());
                                        dto.setPartnerApellido(partner.getApellido());
                                        dto.setPartnerPhone(partner.getTelefono());
                                        dto.setPartnerTelegram(partner.getTelegramUsername());
                                        dto.setPartnerNivel(Nivel.orNullIfSinEspecificar(partner.getNivelJugador()));
                                    });
                        }
                    }
                    return dto;
                })
                .collect(Collectors.toList());
    }

    @Timed(
            name = "tournament.registrations.active.time",
            description = "Time taken to fetch active registrations for a player",
            tags = {"service=tournament", "operation=activeRegistrations"}
    )
    public List<TournamentRegistrationDto> getActiveRegistrationsByPlayer(Long playerId) {
        return registrationRepository.findActiveRegistrationsByPlayerId(playerId).stream()
                .map(registrationMapper::toDto)
                .collect(Collectors.toList());
    }

    public Optional<TournamentRegistrationDto> getRegistration(Long tournamentId, Long playerId) {
        return registrationRepository.findByTournamentIdAndPlayerId(tournamentId, playerId)
                .filter(TournamentRegistration::getIsActive)
                .map(registrationMapper::toDto);
    }

    // ==================== CRUD операции для турниров ====================

    @Timed(
            name = "tournament.create.time",
            description = "Time taken to create tournament",
            tags = {"operation=create"}
    )
    @Counted(
            name = "tournament.create.attempts",
            description = "Tournament creation attempts",
            tags = {"operation=create"}
    )
    @Transactional
    public TournamentDto createTournament(TournamentDto tournamentDto, Long createdBy) {
        ownerAccounts.findById(createdBy).ifPresent(owner -> {
            clubAccounts.assertCanCreateAt(owner, tournamentDto.getClubId());
            if (owner.isClubAdmin()) {
                tournamentDto.setEstado(TournamentStatus.REGISTRO_ABIERTO);
            }
        });
        if (tournamentDto.getFechaInicio().isBefore(java.time.LocalDate.now())) {
            throw new IllegalArgumentException("Tournament start date cannot be in the past");
        }

        Tournament tournament = tournamentMapper.toEntity(tournamentDto);
        normalizeOrganizerContact(tournamentDto, tournament);
        tournament.setNombre(Tournament.generateNombre(tournament.getGeneroFormato(), tournament.getCategoriaNivel()));
        tournament.setFaqUrl(normalizeFaqUrl(tournamentDto.getFaqUrl()));
        tournament.setTimeZone(EventSchedule.zone(tournamentDto.getTimeZone()).getId());
        tournament.setCreatedBy(createdBy);
        tournament.setOwnerId(createdBy);  // ← ДОБАВИТЬ ЭТУ СТРОКУ
        tournament.setIsActive(true);
        tournament.setMostrarNivel(Boolean.TRUE.equals(tournamentDto.getMostrarNivel()));
        tournament.setVisibilidad(tournamentDto.getVisibilidad() != null
                ? tournamentDto.getVisibilidad() : TournamentVisibility.PUBLICO);

        if (tournament.getEstado() == null) {
            tournament.setEstado(TournamentStatus.REGISTRO_ABIERTO);
        }

        // ✅ АВТОМАТИЧЕСКИ РАССЧИТЫВАЕМ ДЕДЛАЙН ОТМЕНЫ (24 ЧАСА ДО НАЧАЛА)
        if (tournament.getDeadlineCancelacion() == null) {
            LocalDateTime startDateTime = LocalDateTime.of(tournament.getFechaInicio(), tournament.getHoraInicio());
            tournament.setDeadlineCancelacion(startDateTime.minusHours(24));
        }

        Tournament savedTournament = tournamentRepository.save(tournament);
        log.info("Created new tournament: {} with id: {}, ownerId: {}, deadline cancellation: {}",
                savedTournament.getNombre(),
                savedTournament.getId(),
                savedTournament.getOwnerId(),
                savedTournament.getDeadlineCancelacion());

        return mapToDtoWithDetails(savedTournament);
    }

//    @Transactional
//    public Optional<TournamentDto> updateTournament(Long id, TournamentDto tournamentDto) {
//        return tournamentRepository.findById(id)
//                .map(existingTournament -> {
//                    if (existingTournament.getEstado() == TournamentStatus.FINALIZADO ||
//                            existingTournament.getEstado() == TournamentStatus.CANCELADO) {
//                        throw new IllegalStateException("Cannot edit finished or cancelled tournament");
//                    }
//
//                    updateTournamentFields(existingTournament, tournamentDto);
//
//                    // ✅ ПЕРЕРАССЧИТЫВАЕМ ДЕДЛАЙН ЕСЛИ ИЗМЕНИЛАСЬ ДАТА/ВРЕМЯ
//                    if (tournamentDto.getFechaInicio() != null && tournamentDto.getHoraInicio() != null) {
//                        LocalDateTime startDateTime = LocalDateTime.of(
//                                tournamentDto.getFechaInicio(),
//                                tournamentDto.getHoraInicio()
//                        );
//                        existingTournament.setDeadlineCancelacion(startDateTime.minusHours(24));
//                    }
//
//                    Tournament updated = tournamentRepository.save(existingTournament);
//                    log.info("Updated tournament with id: {}, new deadline: {}",
//                            id, existingTournament.getDeadlineCancelacion());
//                    return mapToDtoWithDetails(updated);
//                });
//    }

    @Transactional
    public Optional<TournamentDto> updateTournament(Long id, TournamentDto tournamentDto, Owner owner) {
        return tournamentRepository.lockById(id)
                .map(existingTournament -> {
                    // Проверка прав (владелец турнира либо клубный админ того же клуба, либо SUPER_ADMIN/ADMIN)
                    tournamentAccessService.assertCanManage(owner, existingTournament);

                    if (existingTournament.getEstado() == TournamentStatus.FINALIZADO ||
                            existingTournament.getEstado() == TournamentStatus.CANCELADO) {
                        throw new IllegalStateException("Cannot edit finished or cancelled tournament");
                    }

                    int previousCupoMax = existingTournament.getCupoMax();
                    if (tournamentDto.getModalidad() == Modalidad.DOBLES
                            && tournamentDto.getCupoMax() < previousCupoMax
                            && tournamentDto.getCupoMax() < registrationRepository.countConfirmedPairs(id)) {
                        throw reserveMoveError("registration.reserve.capacity_below_occupied");
                    }
                    updateTournamentClub(existingTournament, tournamentDto.getClubId(), owner);
                    updateTournamentFields(existingTournament, tournamentDto);

                    if (tournamentDto.getFechaInicio() != null && tournamentDto.getHoraInicio() != null) {
                        LocalDateTime startDateTime = LocalDateTime.of(
                                tournamentDto.getFechaInicio(),
                                tournamentDto.getHoraInicio()
                        );
                        existingTournament.setDeadlineCancelacion(startDateTime.minusHours(24));
                    }

                    Tournament updated = tournamentRepository.save(existingTournament);
                    log.info("Updated tournament with id: {} by owner: {}", id, owner.getId());

                    // Увеличение cupoMax освобождает места — переводим пары из резерва
                    // (WAITLIST) в порядке регистрации, как и при освобождении места
                    // отменой (processWaitlistForTournament делает именно это).
                    if (updated.getCupoMax() > previousCupoMax) {
                        processWaitlistForTournament(id);
                    }

                    return mapToDtoWithDetails(updated);
                });
    }

    @Transactional
    public void setTestTournament(Long id, boolean testTournament, Owner owner) {
        if (owner == null || !owner.isSuperAdmin()) throw new org.springframework.security.access.AccessDeniedException("Super admin required");
        Tournament tournament = tournamentRepository.lockById(id)
                .orElseThrow(() -> new IllegalArgumentException("Tournament not found"));
        tournament.setTestTournament(testTournament);
        tournamentRepository.save(tournament);
        log.info("Tournament {} test status set to {} by administrator {}", id, testTournament, owner.getId());
    }

    @Transactional
    public Optional<TournamentDto> updateTournamentStatus(Long id, TournamentStatus newStatus, Long updatedBy) {
        return tournamentRepository.findById(id)
                .map(tournament -> {
                    validateStatusTransition(tournament.getEstado(), newStatus);
                    tournament.setEstado(newStatus);
                    Tournament updated = tournamentRepository.save(tournament);
                    log.info("Updated tournament {} status to: {} by user {}", id, newStatus, updatedBy);
                    return mapToDtoWithDetails(updated);
                });
    }

    @Transactional
    public Optional<TournamentDto> updateTournamentStatus(Long id, TournamentStatus newStatus, Long updatedBy, Owner owner) {
        return tournamentRepository.findById(id)
                .map(tournament -> {
                    // Проверка прав (владелец турнира либо клубный админ того же клуба, либо SUPER_ADMIN/ADMIN)
                    tournamentAccessService.assertCanManage(owner, tournament);
                    validateStatusTransition(tournament.getEstado(), newStatus);
                    tournament.setEstado(newStatus);
                    Tournament updated = tournamentRepository.save(tournament);
                    log.info("Updated tournament {} status to: {} by user {}", id, newStatus, updatedBy);
                    return mapToDtoWithDetails(updated);
                });
    }

    @Transactional
    public boolean deleteTournament(Long id) {
        log.info("Starting deleteTournament for id: {}", id);

        return tournamentRepository.findById(id)
                .map(tournament -> {
                    log.info("Found tournament: {} (active: {}, status: {})",
                            tournament.getNombre(), tournament.getIsActive(), tournament.getEstado());

                    if (tournament.getIsActive()) {
                        log.warn("Tournament {} is active, cannot delete", id);
                        throw new IllegalStateException("Cannot delete active tournament. Please deactivate it first.");
                    }

                    long registrationsCount = registrationRepository.countByTournamentIdAndStatus(
                            id, RegistrationStatus.CONFIRMED);
                    log.info("Found {} confirmed registrations", registrationsCount);

                    if (registrationsCount > 0) {
                        log.warn("Tournament {} has {} registered players. Deleting anyway.", id, registrationsCount);
                    }

                    // ===== УДАЛЯЕМ AMERICANO ДАННЫЕ =====
                    // Удаляем матчи
                    List<com.padle.core.padelcoreservice.model.americano.AmericanoMatch> matches =
                            americanoMatchRepository.findByTournamentIdOrderByRoundIdAscMatchNumberAsc(id);
                    if (!matches.isEmpty()) {
                        americanoMatchRepository.deleteAll(matches);
                        log.info("Deleted {} Americano matches", matches.size());
                    }

                    // Удаляем раунды
                    List<com.padle.core.padelcoreservice.model.americano.AmericanoRound> rounds =
                            americanoRoundRepository.findByTournamentIdOrderByRoundNumberAsc(id);
                    if (!rounds.isEmpty()) {
                        americanoRoundRepository.deleteAll(rounds);
                        log.info("Deleted {} Americano rounds", rounds.size());
                    }

                    // Удаляем команды Team Americano
                    List<com.padle.core.padelcoreservice.model.americano.AmericanoTeam> teams =
                            americanoTeamRepository.findByTournamentId(id);
                    if (!teams.isEmpty()) {
                        americanoTeamRepository.deleteAll(teams);
                        log.info("Deleted {} Americano teams", teams.size());
                    }

                    // Удаляем игроков Americano
                    List<com.padle.core.padelcoreservice.model.americano.AmericanoPlayer> players =
                            americanoPlayerRepository.findByTournamentId(id);
                    if (!players.isEmpty()) {
                        americanoPlayerRepository.deleteAll(players);
                        log.info("Deleted {} Americano players", players.size());
                    }
                    // ===== КОНЕЦ УДАЛЕНИЯ AMERICANO =====

                    // Удаляем все KingOfCourt для турнира
                    List<TournamentKingOfCourt> kings = tournamentKingOfCourtRepository.findAllByTournamentId(id);
                    if (!kings.isEmpty()) {
                        tournamentKingOfCourtRepository.deleteAll(kings);
                        log.info("Deleted {} King of Court records", kings.size());
                    }

                    // Удаляем все регистрации
                    List<TournamentRegistration> registrations = registrationRepository.findByTournamentId(id);
                    if (!registrations.isEmpty()) {
                        registrationRepository.deleteAll(registrations);
                        log.info("Deleted {} registrations", registrations.size());
                    }

                    // Удаляем турнир
                    tournamentRepository.delete(tournament);
                    log.info("Permanently deleted tournament with id: {}", id);

                    return true;
                })
                .orElseGet(() -> {
                    log.warn("Tournament with id {} not found", id);
                    return false;
                });
    }

    @Transactional
    public boolean deactivateTournament(Long id) {
        return tournamentRepository.findById(id)
                .map(tournament -> {
                    tournament.setIsActive(false);
                    tournament.setEstado(TournamentStatus.CANCELADO);
                    tournamentRepository.save(tournament);
                    log.info("Deactivated tournament with id: {}", id);
                    return true;
                })
                .orElse(false);
    }

    // ==================== НОВЫЕ МЕТОДЫ ДЛЯ КОНТРОЛЛЕРА ====================

    @Transactional(readOnly = true)
    public long getTotalActiveTournaments() {
        return tournamentRepository.countByIsActiveTrue();
    }

    @Transactional(readOnly = true)
    public List<TournamentDto> getRecentTournaments(int limit) {
        return mapToDtoWithDetails(tournamentRepository.findTopByOrderByCreatedAtDesc(limit));
    }

    // Клубная статистика главной админ-панели (AdminController) — CLUB_ADMIN
    // видит только свой клуб, не всю платформу.
    @Transactional(readOnly = true)
    public long getTotalActiveTournamentsForClub(Long clubId) {
        return tournamentRepository.countByClubIdAndIsActiveTrue(clubId);
    }

    @Transactional(readOnly = true)
    public List<TournamentDto> getRecentTournamentsForClub(Long clubId, int limit) {
        return mapToDtoWithDetails(tournamentRepository.findTopByClubIdOrderByCreatedAtDesc(clubId, limit));
    }

    // ==================== Вспомогательные методы ====================

    private TournamentDto mapToDtoWithDetails(Tournament tournament) {
        TournamentDto dto = tournamentMapper.toDto(tournament);

        clubReads.findById(tournament.getClubId())
                .ifPresent(club -> {
                    dto.setClubNombre(club.name());
                    dto.setClubDireccion(club.formattedAddress());
                });

        // ИСПРАВЛЕНО: считаем только CONFIRMED регистрации для основного состава
        long confirmedSpots;
        long waitlistCount;

        if (tournament.getModalidad() == Modalidad.DOBLES) {
            // cupoMax в единицах ПАР, считаем уникальные подтверждённые пары
            confirmedSpots = registrationRepository.countConfirmedPairs(tournament.getId());

            // Лист ожидания — уникальные пары (не отдельные игроки)
            waitlistCount = registrationRepository.countUniquePairsInWaitlist(tournament.getId());

            log.debug("DOUBLES Tournament {} - Confirmed pairs: {}, Waitlist pairs: {}",
                    tournament.getId(), confirmedSpots, waitlistCount);
        } else {
            // Для индивидуальных турниров считаем количество CONFIRMED игроков
            confirmedSpots = registrationRepository.countByTournamentIdAndStatus(
                    tournament.getId(), RegistrationStatus.CONFIRMED);
            waitlistCount = registrationRepository.countByTournamentIdAndStatus(
                    tournament.getId(), RegistrationStatus.WAITLIST);

            log.debug("SINGLES Tournament {} - Confirmed players: {}, Waitlist players: {}",
                    tournament.getId(), confirmedSpots, waitlistCount);
        }

        dto.setInscritosActuales((int) confirmedSpots);
        dto.setWaitlistCount((int) waitlistCount);

        int disponibles = tournament.getCupoMax() - (int) confirmedSpots;
        dto.setDisponibles(Math.max(disponibles, 0));

        log.debug("Tournament {} - CupoMax: {}, Confirmed: {}, Waitlist: {}, Available: {}",
                tournament.getId(), tournament.getCupoMax(), confirmedSpots, waitlistCount, disponibles);

        return dto;
    }

    /**
     * Батч-версия mapToDtoWithDetails для списков: один запрос на клубы + один на счётчики
     * регистраций вместо N+1. Переиспользует mapToDtoWithBatchedData —
     * тот же паттерн, что и getActiveTournamentsForHome.
     */
    private List<TournamentDto> mapToDtoWithDetails(List<Tournament> tournaments) {
        if (tournaments.isEmpty()) {
            return new ArrayList<>();
        }

        List<Long> ids = tournaments.stream().map(Tournament::getId).collect(Collectors.toList());

        Set<Long> clubIds = tournaments.stream()
                .map(Tournament::getClubId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, ClubDetails> clubsById = clubReads.findByIds(clubIds);

        Map<Long, Map<RegistrationStatus, Long>> singlesCounts = new HashMap<>();
        for (Object[] row : registrationRepository.countStatusesByTournamentIds(
                ids, List.of(RegistrationStatus.CONFIRMED, RegistrationStatus.WAITLIST))) {
            Long tid = (Long) row[0];
            RegistrationStatus status = (RegistrationStatus) row[1];
            Long count = (Long) row[2];
            singlesCounts.computeIfAbsent(tid, k -> new HashMap<>()).put(status, count);
        }

        List<Long> doublesIds = tournaments.stream()
                .filter(t -> t.getModalidad() == Modalidad.DOBLES)
                .map(Tournament::getId)
                .collect(Collectors.toList());
        Map<Long, Long> confirmedPairsById = new HashMap<>();
        Map<Long, Long> waitlistPairsById = new HashMap<>();
        if (!doublesIds.isEmpty()) {
            for (Object[] row : registrationRepository.countConfirmedPairsByTournamentIds(doublesIds)) {
                confirmedPairsById.put(((Number) row[0]).longValue(), ((Number) row[1]).longValue());
            }
            for (Object[] row : registrationRepository.countWaitlistPairsByTournamentIds(doublesIds)) {
                waitlistPairsById.put((Long) row[0], (Long) row[1]);
            }
        }

        return tournaments.stream()
                .map(t -> mapToDtoWithBatchedData(t, clubsById, singlesCounts, confirmedPairsById, waitlistPairsById))
                .collect(Collectors.toList());
    }

    @Transactional
    public void cancelPairRegistration(Long tournamentId, Long playerId, String reason) {
        cancelPairRegistration(tournamentId,playerId,reason,null);
    }

    @Transactional
    public void cancelPairRegistration(Long tournamentId, Long playerId, String reason, Long expectedVersion) {
        Tournament tournament = tournamentRepository.lockById(tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament not found"));
        var found = registrationRepository.findByTournamentIdAndPlayerId(tournamentId,playerId);
        if(found.isEmpty()) return;
        var row = found.orElseThrow();
        requireCancellationVersion(row,expectedVersion);
        if(!Boolean.TRUE.equals(row.getIsActive())) return;
        if (PairTermsService.accepted(row)) {
            throw new TournamentRegistrationException("PAIR_CANCELLATION_CONFIRMATION_REQUIRED");
        }
        cancelPairMembers(tournament, pairTerms.members(row), reason, null,
                CancellationContext.participant(playerId,Scope.PAIR,Reason.PAIR_WITHDRAWAL));
    }

    @Transactional
    public PairTermsService.Cancellation confirmPairCancellation(Long tournamentId, Long playerId, String token) {
        Tournament tournament = pairTerms.lock(tournamentId);
        var row = registrationRepository.findByTournamentIdAndPlayerId(tournamentId,playerId)
                .orElseThrow(() -> new ResourceNotFoundException("Registration not found"));
        var replay = cancellations.replay(row,playerId,token);
        if(replay.isPresent()) return replay.orElseThrow();
        if(!Boolean.TRUE.equals(row.getIsActive())) throw new TournamentRegistrationException("PAIR_TERMS_CHANGED");
        var quote = pairTerms.cancellation(tournament, row);
        PairTermsService.requireToken(quote.token(), token);
        if (!quote.legacy()) pairTerms.saveCancellation(row, playerId, quote);
        var result = cancelPairMembers(tournament, pairTerms.members(row), null, quote.legacy() ? null : quote,
                CancellationContext.participant(playerId,Scope.PAIR,Reason.PAIR_WITHDRAWAL));
        cancellations.saveReceipt(result.eventId(),row,playerId,token,quote);
        return quote;
    }

    private Result cancelPairMembers(Tournament tournament, List<TournamentRegistration> registrations,
                                   String reason, PairTermsService.Cancellation quote, CancellationContext context) {
        Long tournamentId = tournament.getId();
        if (registrations.isEmpty()) return new Result(false,null,null);
        boolean heldPlaceCancelled = registrations.stream()
                .anyMatch(reg -> reg.getStatus() == RegistrationStatus.CONFIRMED || reg.getStatus() == RegistrationStatus.PAIR_REGISTERED);
        var result = cancellations.cancel(registrations,context,reason);
        registrations.forEach(reg -> {
            registrationRepository.save(reg);
            sendRegistrationCancelledEmail(reg, tournament, reason, quote);
        });
        reorderPairPositions(tournamentId);
        if (heldPlaceCancelled || tournament.getModalidad() == Modalidad.DOBLES) {
            processWaitlistForTournament(tournamentId);
        }
        return result;
    }

    /**
     * Отменяет все активные регистрации игрока на турниры и запускает обработку листов ожидания
     * для турниров, где игрок занимал подтверждённое место.
     * Вызывается при деактивации или удалении игрока из системы.
     */
    @Transactional
    public void cancelAllRegistrationsForPlayer(Long playerId) {
        var tournamentIds = registrationRepository.findActiveRegistrationsByPlayerId(playerId).stream()
                .map(reg->reg.getTournament().getId()).distinct().sorted().toList();
        tournamentIds.forEach(tournamentId -> {
            tournamentRepository.lockById(tournamentId).orElseThrow(() -> new ResourceNotFoundException("Tournament not found"));
            registrationRepository.findByTournamentIdAndPlayerIdAndIsActiveTrue(tournamentId,playerId).ifPresent(reg -> {
                var remaining = findActivePairPartner(tournamentId,reg);
                boolean heldPlace = Set.of(RegistrationStatus.CONFIRMED,RegistrationStatus.PAIR_REGISTERED).contains(reg.getStatus());
                boolean wasWaiting = reg.getStatus() == RegistrationStatus.WAITLIST;
                cancellations.cancel(List.of(reg),CancellationContext.deactivation(),null);
                registrationRepository.save(reg);
                remaining.ifPresent(this::retainIncompletePair);
                if ((heldPlace && remaining.isEmpty()) || (reg.getTournament().getModalidad() == Modalidad.DOBLES && wasWaiting)) {
                    processWaitlistForTournament(tournamentId);
                }
            });
        });
    }

    @Transactional
    public void adminRemovePlayerRegistration(Long tournamentId, Long playerId, Owner owner) {
        if(owner == null) throw new AccessDeniedException("CANCELLATION_HISTORY_FORBIDDEN");
        removeByOrganizer(tournamentId,playerId,owner,null);
    }

    @Transactional
    public void adminRemovePlayerRegistration(Long tournamentId, Long playerId) {
        removeByOrganizer(tournamentId,playerId,null,null);
    }

    @Transactional
    public void adminRemovePlayerRegistration(Long tournamentId, Long playerId, Owner owner, String comment) {
        if(owner == null) throw new AccessDeniedException("CANCELLATION_HISTORY_FORBIDDEN");
        removeByOrganizer(tournamentId,playerId,owner,comment);
    }

    private void removeByOrganizer(Long tournamentId,Long playerId,Owner owner,String comment) {
        Tournament tournament = tournamentRepository.lockById(tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament not found"));
        if(owner!=null) tournamentAccessService.assertCanManage(owner,tournament);
        TournamentRegistration playerReg = registrationRepository
                .findByTournamentIdAndPlayerId(tournamentId, playerId)
                .orElseThrow(() -> new ResourceNotFoundException("Registration not found"));
        if (!Boolean.TRUE.equals(playerReg.getIsActive())) {
            return;
        }
        if (Boolean.TRUE.equals(playerReg.getIsDoubleRegistration())) {
            cancelPairMembers(tournament, pairTerms.members(playerReg), "Eliminado por el organizador", null,
                    cancellations.organizer(owner,Scope.PAIR,comment));
            return;
        }
        RegistrationStatus oldStatus = playerReg.getStatus();
        cancellations.cancel(List.of(playerReg),cancellations.organizer(owner,Scope.PARTICIPANT,comment),"Eliminado por el organizador");
        registrationRepository.save(playerReg);
        sendRegistrationCancelledEmail(playerReg, tournament, playerReg.getCancellationReason());
        if (oldStatus == RegistrationStatus.CONFIRMED) {
            processWaitlistForTournament(tournamentId);
        }
        reorderPositions(tournamentId);
    }

    private void validateStatusTransition(TournamentStatus current, TournamentStatus newStatus) {
        // Если статус не меняется - всегда разрешаем
        if (current == newStatus) {
            return;
        }

        // Нельзя изменить FINALIZADO или CANCELADO - это конечные статусы
        if (current == TournamentStatus.FINALIZADO || current == TournamentStatus.CANCELADO) {
            throw new IllegalStateException(
                    String.format("Cannot change status from %s - tournament is finished or cancelled", current)
            );
        }

        // Разрешенные переходы
        boolean isValid = switch (current) {
            case BORRADOR ->
                    newStatus == TournamentStatus.PUBLICADO ||
                            newStatus == TournamentStatus.CANCELADO ||
                            newStatus == TournamentStatus.REGISTRO_ABIERTO; // Можно сразу открыть регистрацию

            case PUBLICADO ->
                    newStatus == TournamentStatus.REGISTRO_ABIERTO ||
                            newStatus == TournamentStatus.BORRADOR ||      // Можно вернуться в черновик
                            newStatus == TournamentStatus.CANCELADO;

            case REGISTRO_ABIERTO ->
                    newStatus == TournamentStatus.CERRADO ||
                            newStatus == TournamentStatus.PUBLICADO ||     // Можно вернуться к публикации
                            newStatus == TournamentStatus.BORRADOR ||      // Можно вернуться в черновик
                            newStatus == TournamentStatus.CANCELADO ||
                            newStatus == TournamentStatus.FINALIZADO;

            case CERRADO ->
                    newStatus == TournamentStatus.REGISTRO_ABIERTO ||  // Можно снова открыть регистрацию
                            newStatus == TournamentStatus.PUBLICADO ||         // Можно вернуться к публикации
                            newStatus == TournamentStatus.FINALIZADO ||
                            newStatus == TournamentStatus.CANCELADO;

            case FINALIZADO, CANCELADO -> false;  // Эти статусы нельзя изменить
        };

        if (!isValid) {
            throw new IllegalStateException(
                    String.format("Invalid status transition from %s to %s", current, newStatus)
            );
        }
    }

    private void updateTournamentClub(Tournament tournament, Long clubId, Owner owner) {
        if (clubId == null || Objects.equals(clubId, tournament.getClubId())) {
            return;
        }

        tournamentAccessService.assertCanManageAtClub(owner, tournament, clubId);
        var club = clubReads.findById(clubId)
                .filter(ClubDetails::active)
                .orElseThrow(() -> new InvalidStateException(messageSource.getMessage(
                        "admin.tournaments.form.field.club.select", null, LocaleContextHolder.getLocale())));
        tournament.setClubId(club.id());
    }

    private void updateTournamentFields(Tournament existing, TournamentDto dto) {
        existing.setFechaInicio(dto.getFechaInicio());
        existing.setHoraInicio(dto.getHoraInicio());
        existing.setDuracion(dto.getDuracion());
        existing.setDurationMinutes(dto.getDurationMinutes());
        existing.setTimeZone(EventSchedule.zone(dto.getTimeZone()).getId());
        existing.setGeneroFormato(dto.getGeneroFormato());
        existing.setCategoriaNivel(Nivel.fromValue(dto.getCategoriaNivel()));
        // nombre всегда пересобирается из уже обновлённых выше generoFormato/categoriaNivel —
        // вручную в форме не вводится.
        existing.setNombre(Tournament.generateNombre(existing.getGeneroFormato(), existing.getCategoriaNivel()));
        existing.setTipo(dto.getTipo());
        existing.setModalidad(dto.getModalidad());
        existing.setCupoMax(dto.getCupoMax());
        existing.setPrecio(dto.getPrecio());
        existing.setMoneda(dto.getMoneda());
        existing.setDeadlineCancelacion(dto.getDeadlineCancelacion());
        existing.setInfoDetallada(dto.getInfoDetallada());
        normalizeOrganizerContact(dto, existing);
        existing.setPaymentInstructions(dto.getPaymentInstructions());
        existing.setFaqUrl(normalizeFaqUrl(dto.getFaqUrl()));
        if (dto.getEstado() != null) {
            existing.setEstado(dto.getEstado());
        }
        existing.setMostrarNivel(Boolean.TRUE.equals(dto.getMostrarNivel()));
        existing.setVisibilidad(dto.getVisibilidad() != null ? dto.getVisibilidad() : TournamentVisibility.PUBLICO);
    }

    private void normalizeOrganizerContact(TournamentDto source, Tournament target) {
        var contact = OrganizerContacts.input(source);
        if (!contact.valid()) {
            throw new OrganizerContactException(
                    messageSource.getMessage(contact.errorCode(), null, LocaleContextHolder.getLocale()));
        }
        if (target.getOrganizerContactOriginal() == null) {
            target.setOrganizerContactOriginal(target.getId() == null && source.getOrganizerPhone() != null
                    ? source.getOrganizerPhone() : target.getContactoOrganizador());
        }
        tournamentMapper.applyOrganizerContact(contact, target);
    }

    private String normalizeFaqUrl(String url) {
        if (url == null || url.isBlank()) return url;
        if (url.startsWith("http://") || url.startsWith("https://") || url.startsWith("/") || url.startsWith("#")) return url;
        return "https://" + url;
    }

    // Для публичного доступа (например, через API) - только активные
    public Optional<TournamentDto> getActiveTournamentById(Long id) {
        return tournamentRepository.findById(id)
                .filter(Tournament::getIsActive)
                .map(this::mapToDtoWithDetails);
    }

    @Transactional(readOnly = true)
    public Page<TournamentDto> getPublicCatalog(PublicCatalogFilter filter, Pageable pageable) {
        return publicCatalogPage(PublicCatalogSpecification.matching(filter), pageable);
    }

    @Transactional(readOnly = true)
    public List<TournamentDto> getPublicCalendarEvents(LocalDate from, LocalDate to) {
        var filter = new PublicCatalogFilter(null, null, null, null, null, null, from, to);
        return mapToDtoWithDetails(tournamentRepository.findAll(PublicCatalogSpecification.matching(filter),
                Sort.by("fechaInicio", "horaInicio", "id")));
    }

    @Transactional(readOnly = true)
    public Page<TournamentDto> getPublicHomeCatalog(Pageable pageable) {
        var filter = new PublicCatalogFilter(null, null, null, null, null, null,
                LocalDate.now(ZoneId.of("America/Argentina/Buenos_Aires")), null);
        var specification = PublicCatalogSpecification.matching(filter).and((root, query, builder) ->
                root.get("estado").in(TournamentStatus.PUBLICADO, TournamentStatus.REGISTRO_ABIERTO));
        return publicCatalogPage(specification, pageable);
    }

    private Page<TournamentDto> publicCatalogPage(Specification<Tournament> specification, Pageable pageable) {
        var page = tournamentRepository.findAll(specification, pageable);
        return new PageImpl<>(mapToDtoWithDetails(page.getContent()), pageable, page.getTotalElements());
    }

    @Transactional(readOnly = true)
    public List<TournamentDto> getActiveTournamentsForHome() {
        return filterPublicOnly(mapToDtoWithDetails(tournamentRepository.findActiveForHome()));
    }

    private TournamentDto mapToDtoWithBatchedData(
            Tournament tournament,
            Map<Long, ClubDetails> clubsById,
            Map<Long, Map<RegistrationStatus, Long>> singlesCounts,
            Map<Long, Long> confirmedPairsById,
            Map<Long, Long> waitlistPairsById) {

        TournamentDto dto = tournamentMapper.toDto(tournament);

        ClubDetails club = clubsById.get(tournament.getClubId());
        if (club != null) {
            dto.setClubNombre(club.name());
            dto.setClubDireccion(club.formattedAddress());
        }

        long confirmedSpots;
        long waitlistCount;

        if (tournament.getModalidad() == Modalidad.DOBLES) {
            confirmedSpots = confirmedPairsById.getOrDefault(tournament.getId(), 0L);
            waitlistCount = waitlistPairsById.getOrDefault(tournament.getId(), 0L);
        } else {
            Map<RegistrationStatus, Long> counts = singlesCounts.getOrDefault(tournament.getId(), Map.of());
            confirmedSpots = counts.getOrDefault(RegistrationStatus.CONFIRMED, 0L);
            waitlistCount = counts.getOrDefault(RegistrationStatus.WAITLIST, 0L);
        }

        dto.setInscritosActuales((int) confirmedSpots);
        dto.setWaitlistCount((int) waitlistCount);
        dto.setDisponibles(Math.max(tournament.getCupoMax() - (int) confirmedSpots, 0));

        return dto;
    }

    @Transactional(readOnly = true)
    public List<TournamentDto> getAllActiveTournaments() {
        log.debug("Fetching all active tournaments");
        return filterPublicOnly(mapToDtoWithDetails(tournamentRepository.findByIsActiveTrue()));
    }

    @Transactional(readOnly = true)
    public long getTotalWaitlistCount() {
        log.debug("Obteniendo total de jugadores en lista de espera");
        return registrationRepository.countTotalWaitlist();
    }

    // Клубная статистика главной админ-панели — лист ожидания только своего клуба.
    @Transactional(readOnly = true)
    public long getTotalWaitlistCountForClub(Long clubId) {
        return registrationRepository.countTotalWaitlistByClub(clubId);
    }

    public List<TournamentDto> getTournamentsWithActiveBrackets() {
        log.debug("Obteniendo torneos con brackets activos");
        return mapToDtoWithDetails(tournamentRepository.findByEstadoInAndIsActiveTrue(
                List.of(TournamentStatus.REGISTRO_ABIERTO, TournamentStatus.CERRADO)));
    }

    @Transactional
    public void moveToWaitlist(Long tournamentId, Long playerId) {
        log.info("Moving player {} from main to waitlist in tournament {}", playerId, tournamentId);

        Tournament tournament = tournamentRepository.lockById(tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament not found"));

        TournamentRegistration registration = registrationRepository
                .findByTournamentIdAndPlayerId(tournamentId, playerId)
                .orElseThrow(() -> new ResourceNotFoundException("Registration not found"));

        if (registration.getStatus() != RegistrationStatus.CONFIRMED) {
            throw new InvalidStateException("El jugador no está en el torneo principal");
        }

        if (tournament.getModalidad() == Modalidad.DOBLES) {
            var pair = requirePairForMove(tournamentId, registration, RegistrationStatus.CONFIRMED);
            var now = LocalDateTime.now();
            int position = registrationRepository.findMaxWaitlistPosition(tournamentId).orElse(0) + 1;
            pair.forEach(row -> {
                participationRequests.close(row);
                row.setQueuedAt(now);
                row.moveToWaitlist(position);
            });
            registrationRepository.flush();
            reorderPairPositions(tournamentId);
            processDoublesWaitlist(tournament, pair.stream().map(TournamentRegistration::getId).collect(Collectors.toSet()));
            pair.forEach(row -> sendMovedToReserveEmail(row, tournament));
            return;
        }

        // Если это последний игрок в основном составе, не даем переместить
        long confirmedCount = registrationRepository.countByTournamentIdAndStatus(
                tournamentId, RegistrationStatus.CONFIRMED);

        if (confirmedCount <= 4) {
            throw new InvalidStateException("No se puede mover al último jugador. El torneo necesita al menos 4 jugadores.");
        }

        // Получаем следующую позицию в листе ожидания
        int nextWaitlistPosition = registrationRepository
                .findMaxWaitlistPosition(tournamentId)
                .orElse(0) + 1;

        // Перемещаем в резерв
        registration.setStatus(RegistrationStatus.WAITLIST);
        registration.setWaitlistPosition(nextWaitlistPosition);
        registration.setPosition(null);

        registrationRepository.save(registration);

        // Пересчитываем позиции для оставшихся игроков
        reorderPositions(tournamentId);

        // Уведомляем игрока о переносе в резерв — отдельное письмо от sendWaitlistNotification,
        // которое используется при первичной постановке в очередь при самой регистрации
        sendMovedToReserveEmail(registration, tournament);
    }

    @Transactional
    public void moveToMain(Long tournamentId, Long playerId) {
        log.info("Moving player {} from waitlist to main in tournament {}", playerId, tournamentId);

        Tournament tournament = tournamentRepository.lockById(tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament not found"));

        TournamentRegistration registration = registrationRepository
                .findByTournamentIdAndPlayerId(tournamentId, playerId)
                .orElseThrow(() -> new ResourceNotFoundException("Registration not found"));

        if (registration.getStatus() != RegistrationStatus.WAITLIST) {
            throw new InvalidStateException("El jugador no está en la lista de espera");
        }

        if (tournament.getModalidad() == Modalidad.DOBLES) {
            var pair = requirePairForMove(tournamentId, registration, RegistrationStatus.WAITLIST);
            int occupied = Math.toIntExact(registrationRepository.countConfirmedPairs(tournamentId));
            if (occupied >= tournament.getCupoMax()) throw reserveMoveError("registration.reserve.full");
            confirmReservePair(pair, occupied + 1, tournament, false);
            processDoublesWaitlist(tournament, Set.of());
            return;
        }

        long confirmedCount = registrationRepository.countByTournamentIdAndStatus(
                tournamentId, RegistrationStatus.CONFIRMED);

        // Если мест нет - увеличиваем cupoMax
        if (confirmedCount >= tournament.getCupoMax()) {
            log.info("Tournament full ({} of {}), increasing cupoMax to {}",
                    confirmedCount, tournament.getCupoMax(), confirmedCount + 1);
            tournament.setCupoMax((int) confirmedCount + 1);
            tournamentRepository.save(tournament);
        }

        // Перемещаем в основной состав
        registration.setStatus(RegistrationStatus.CONFIRMED);
        registration.setPosition((int) confirmedCount + 1);
        registration.setWaitlistPosition(null);

        registrationRepository.save(registration);

        // Нормализуем позиции CONFIRMED-игроков и пересчитываем лист ожидания
        reorderPositions(tournamentId);
        reorderWaitlist(tournamentId);

        // Уведомляем игрока о переводе в основной состав (переиспользуем письмо авто-перевода —
        // по смыслу оно подходит и для ручного перевода администратором)
        sendWaitlistAutoConfirmEmail(registration, tournament);
    }

    private List<TournamentRegistration> requirePairForMove(Long tournamentId, TournamentRegistration row,
                                                            RegistrationStatus status) {
        if (!Boolean.TRUE.equals(row.getIsActive()) || row.getStatus() != status || row.getPartner() == null) {
            throw reserveMoveError("registration.reserve.pair_required");
        }
        return findActivePairPartner(tournamentId, row)
                .filter(other -> other.getStatus() == status && other.getPartner() != null
                        && other.getPartner().getId().equals(row.getPlayer().getId())
                        && other.getPlayer().getId().equals(row.getPartner().getId()))
                .map(other -> List.of(row, other))
                .orElseThrow(() -> reserveMoveError("registration.reserve.pair_required"));
    }

    private InvalidStateException reserveMoveError(String key) {
        return new InvalidStateException(messageSource.getMessage(key, null, LocaleContextHolder.getLocale()));
    }

    private void reorderPositions(Long tournamentId) {
        List<TournamentRegistration> confirmed = registrationRepository
                .findByTournamentIdAndStatusOrderByPositionAsc(
                        tournamentId, RegistrationStatus.CONFIRMED);

        for (int i = 0; i < confirmed.size(); i++) {
            confirmed.get(i).setPosition(i + 1);
        }
        registrationRepository.saveAll(confirmed);
    }

    private void reorderWaitlist(Long tournamentId) {
        List<TournamentRegistration> waitlist = registrationRepository
                .findByTournamentIdAndStatusOrderByWaitlistPositionAsc(
                        tournamentId, RegistrationStatus.WAITLIST);

        for (int i = 0; i < waitlist.size(); i++) {
            waitlist.get(i).setWaitlistPosition(i + 1);
        }
        registrationRepository.saveAll(waitlist);
    }

    private void reorderPairPositions(Long tournamentId) {
        List<TournamentRegistration> confirmed = registrationRepository
                .findByTournamentIdAndStatusOrderByPositionAsc(tournamentId, RegistrationStatus.CONFIRMED)
                .stream()
                .filter(r -> Boolean.TRUE.equals(r.getIsDoubleRegistration()) && Boolean.TRUE.equals(r.getIsActive()))
                .collect(Collectors.toList());

        Map<Long, List<TournamentRegistration>> byPair = new LinkedHashMap<>();
        for (TournamentRegistration reg : confirmed) {
            Long key = reg.getMainPlayerId() != null ? reg.getMainPlayerId()
                    : reg.getPartner() == null ? reg.getPlayer().getId()
                    : Math.min(reg.getPlayer().getId(), reg.getPartner().getId());
            byPair.computeIfAbsent(key, k -> new ArrayList<>()).add(reg);
        }

        int pairPosition = 1;
        for (List<TournamentRegistration> pairRegs : byPair.values()) {
            for (TournamentRegistration reg : pairRegs) {
                reg.setPosition(pairPosition);
            }
            pairPosition++;
        }
        registrationRepository.saveAll(confirmed);
    }

    @Transactional(readOnly = true)
    public long countActiveForOwner(Long ownerId) {
        return tournamentRepository.countByOwnerIdAndIsActiveTrue(ownerId);
    }

    public List<TournamentDto> recentForOwner(Long ownerId) {
        return mapToDtoWithDetails(tournamentRepository.findTop5ByOwnerIdOrderByCreatedAtDesc(ownerId));
    }

    public List<TournamentDto> getTournamentsForOwner(Long ownerId, boolean isSuperAdmin) {
        if (isSuperAdmin) {
            return getAllTournaments();
        }
        return TournamentListOrder.sort(mapToDtoWithDetails(tournamentRepository.findByOwnerId(ownerId)),
                LocalDate.now(EventSchedule.zone(null)));
    }

    private String resolveClubName(Long clubId) {
        return clubReads.findById(clubId)
                .map(ClubDetails::name)
                .orElseGet(() -> {
                    log.warn("Club not found for id: {}", clubId);
                    return "Club";
                });
    }

}
