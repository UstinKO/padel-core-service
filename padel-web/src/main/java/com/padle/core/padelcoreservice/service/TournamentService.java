package com.padle.core.padelcoreservice.service;

import com.padle.core.application.clubs.ClubDetails;
import com.padle.core.application.clubs.InternalClubReadPort;
import com.padle.core.application.identity.OwnerAccounts;
import com.padle.core.application.registration.CancellationHistory.*;
import com.padle.core.application.registration.CanchaBookingPricing.Channel;
import com.padle.core.application.registration.CanchaBookingPricing.Quote;
import com.padle.core.application.registration.PairRosterChanges;
import com.padle.core.application.registration.PairBookingTerms;
import com.padle.core.application.registration.PairRegistration;
import com.padle.core.application.registration.PairRegistrationCommand;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.registration.TournamentRegistrationException;
import com.padle.core.application.registration.TournamentRegistrations;
import com.padle.core.application.registration.TournamentRegistrations.View;
import com.padle.core.application.testtournament.TestPlayerRegistrationCleanup;
import com.padle.core.application.tournament.GenderFormat;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.tournament.TournamentAdministration;
import com.padle.core.application.tournament.TournamentEditing;
import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.application.tournament.TournamentListDetails;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.application.tournament.TournamentVisibility;
import com.padle.core.padelcoreservice.annotation.Counted;
import com.padle.core.padelcoreservice.annotation.Timed;
import com.padle.core.padelcoreservice.annotation.TrackErrors;
import com.padle.core.padelcoreservice.dto.TournamentDto;
import com.padle.core.padelcoreservice.dto.TournamentRegistrationDto;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.exception.OrganizerContactException;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.mapper.TournamentMapper;
import com.padle.core.padelcoreservice.mapper.TournamentRegistrationMapper;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.model.enums.*;
import com.padle.core.padelcoreservice.service.calendar.EventSchedule;
import com.padle.core.padelcoreservice.service.cancellation.RegistrationCancellationService;
import com.padle.core.padelcoreservice.service.contact.OrganizerContacts;
import com.padle.core.web.admin.AdminTournaments;
import com.padle.core.web.player.PlayerTournaments;
import com.padle.core.web.registration.IndividualRegistrations;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class TournamentService implements TestPlayerRegistrationCleanup, AdminTournaments, PlayerTournaments {

    private final RegistrationCancellationService cancellations;
    private final TournamentMapper tournamentMapper;
    private final TournamentRegistrationMapper registrationMapper;
    private final InternalClubReadPort clubReads;
    private final TournamentAccessService tournamentAccessService;
    private final ClubAccountService clubAccounts;
    private final OwnerAccounts ownerAccounts;

    private final MessageSource messageSource;
    private final TournamentListDetails listDetails;
    private final TournamentCardStore cards;
    private final TournamentRegistrations registrations;
    private final IndividualRegistrations individual;
    private final PairRegistrationCommand pairRegistrationCommand;

    private final PairRosterChanges rosterChanges;
    private final TournamentEditing editing;

    // ==================== Базовые методы для турниров ====================

    public List<TournamentDto> getAllTournaments() {
        return TournamentListOrder.sort(mapToDtoWithDetails(cards.all()),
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
        return cards.find(id).map(this::mapToDtoWithDetails);
    }

    public List<TournamentDto> getTournamentsByClub(Long clubId) {
        return mapToDtoWithDetails(cards.forClub(clubId));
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
                cards.upcoming(TournamentStatus.REGISTRO_ABIERTO)));
    }

    public List<TournamentDto> getTournamentsByStatus(TournamentStatus status) {
        return filterPublicOnly(mapToDtoWithDetails(cards.withStatus(status)));
    }

    @Timed(
            name = "tournament.search.time",
            description = "Time taken to search tournaments",
            tags = {"service=tournament", "operation=search"}
    )
    public List<TournamentDto> searchTournaments(Long clubId, GenderFormat genero, String nivel,
                                                 TournamentType tipo, TournamentStatus estado) {
        return filterPublicOnly(mapToDtoWithDetails(
                cards.search(clubId, genero, nivel, tipo, estado)));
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
        return individual.register(tournamentId, playerId);
    }

    /** Вызов после проверки личной Telegram-связи; канал не принимается из HTTP-запроса. */
    @Transactional
    public TournamentRegistrationDto registerPlayerFromTelegram(Long tournamentId, Long playerId) {
        return individual.register(tournamentId, playerId,
                Channel.TELEGRAM, null);
    }

    @Transactional
    public TournamentRegistrationDto registerPlayerWithPrice(Long tournamentId, Long playerId,
            Quote quote) {
        return individual.register(tournamentId, playerId,
                Channel.WEB, quote);
    }

    @Transactional
    public TournamentRegistrationDto registerPlayerFromTelegramWithPrice(Long tournamentId, Long playerId,
            Quote quote) {
        return individual.register(tournamentId, playerId,
                Channel.TELEGRAM, quote);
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

        var event = lockRegistrationTournament(tournamentId);
        var row = registrationFor(tournamentId, playerId);
        if (event.fields().modalidad() != Modalidad.DOBLES && !Boolean.TRUE.equals(row.isDoubleRegistration())) {
            individual.cancelByPlayer(event, row, playerId, reason, expectedVersion);
            return;
        }
        rosterChanges.cancelParticipant(event, playerId, reason, expectedVersion);
    }

    public void declineParticipation(View registration, TournamentCard event, long actorId) {
        if (event.fields().modalidad() != Modalidad.DOBLES && !Boolean.TRUE.equals(registration.isDoubleRegistration())) {
            individual.withdraw(event, registration, actorId, null);
            return;
        }
        rosterChanges.decline(registration, actorId);
    }

    @Timed(
            name = "tournament.waitlist.process.time",
            description = "Time taken to process waitlist",
            tags = {"operation=processWaitlist"}
    )
    @Transactional
    protected void processWaitlistForTournament(Long tournamentId) {
        rosterChanges.processWaitlist(tournamentId);
    }

    RegistrationStatus previewPairStatus(TournamentCard tournament, List<PairRegistration> pair) {
        return pairRegistrationCommand.previewPairStatus(tournament, pair);
    }

    // ==================== Остальные методы без изменений ====================

    public List<TournamentRegistrationDto> getRegistrationsByTournament(Long tournamentId) {
        return mapRegistrationsForDisplay(registrations.orderedRoster(tournamentId));
    }

    @Transactional(readOnly = true)
    public List<TournamentRegistrationDto> getActiveRegistrationsByTournament(Long tournamentId) {
        return mapRegistrationsForDisplay(registrations.orderedRoster(tournamentId).stream()
                .filter(row -> Boolean.TRUE.equals(row.isActive())).toList());
    }

    private List<TournamentRegistrationDto> mapRegistrationsForDisplay(List<View> rows) {
        var pairs = rows.stream().filter(row -> Boolean.TRUE.equals(row.isDoubleRegistration()) && row.mainPlayerId() != null)
                .collect(Collectors.groupingBy(View::mainPlayerId));
        Set<PairKey> seen = new HashSet<>();
        return rows.stream().filter(row -> displayRegistration(row, seen)).map(row -> {
            var dto = registrationMapper.toDto(row);
            if (Boolean.TRUE.equals(row.isDoubleRegistration()) && row.mainPlayerId() != null
                    && dto.getPartnerNombre() == null) {
                pairs.getOrDefault(row.mainPlayerId(), List.of()).stream()
                        .filter(member -> !member.player().id().equals(row.player().id())).findFirst()
                        .map(View::player).ifPresent(partner -> {
                            dto.setPartnerNombre(partner.nombre());
                            dto.setPartnerApellido(partner.apellido());
                            dto.setPartnerPhone(partner.telefono());
                            dto.setPartnerTelegram(partner.telegramUsername());
                            dto.setPartnerNivel(Nivel.orNullIfSinEspecificar(partner.nivelJugador()));
                        });
            }
            return dto;
        }).toList();
    }

    private boolean displayRegistration(View row, Set<PairKey> seen) {
        if (!Boolean.TRUE.equals(row.isDoubleRegistration())) {
            return true;
        }
        long playerId = row.player().id();
        if (row.mainPlayerId() != null && row.mainPlayerId() != playerId) {
            return false;
        }
        if (row.partner() == null) {
            return true;
        }
        long partnerId = row.partner().id();
        return (row.mainPlayerId() != null || playerId < partnerId)
                && seen.add(new PairKey(Math.min(playerId, partnerId), Math.max(playerId, partnerId)));
    }

    private record PairKey(long first, long second) {}

    @Timed(
            name = "tournament.registrations.active.time",
            description = "Time taken to fetch active registrations for a player",
            tags = {"service=tournament", "operation=activeRegistrations"}
    )
    public List<TournamentRegistrationDto> getActiveRegistrationsByPlayer(Long playerId) {
        return registrations.activeForPlayer(playerId).stream().map(registrationMapper::toDto).toList();
    }

    public Optional<TournamentRegistrationDto> getRegistration(Long tournamentId, Long playerId) {
        return registrations.forPlayer(tournamentId, playerId)
                .filter(row -> Boolean.TRUE.equals(row.isActive()))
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
        boolean clubOrganizer = ownerAccounts.findById(createdBy).map(owner -> {
            clubAccounts.assertCanCreateAt(owner, tournamentDto.getClubId());
            return owner.isClubAdmin();
        }).orElse(false);
        var status = TournamentAdministration.creationStatus(clubOrganizer, tournamentDto.getEstado());
        if (clubOrganizer) {
            tournamentDto.setEstado(status);
        }
        TournamentEditing.requireStartDate(tournamentDto.getFechaInicio(), LocalDate.now());

        var level = tournamentDto.getCategoriaNivel() == null
                ? null : Nivel.fromValue(tournamentDto.getCategoriaNivel());
        var deadline = tournamentDto.getDeadlineCancelacion() == null
                ? defaultDeadline(tournamentDto) : tournamentDto.getDeadlineCancelacion();
        var originalContact = tournamentDto.getOrganizerPhone() == null
                ? tournamentDto.getContactoOrganizador() : tournamentDto.getOrganizerPhone();
        var fields = tournamentFields(tournamentDto, tournamentDto.getClubId(), level, status, deadline, originalContact);
        var saved = cards.create(fields, createdBy);
        log.info("Created new tournament: {} with id: {}, ownerId: {}, deadline cancellation: {}",
                saved.fields().nombre(), saved.id(), saved.ownerId(), saved.fields().deadlineCancelacion());
        return mapToDtoWithDetails(saved);
    }

    @Transactional
    public Optional<TournamentDto> updateTournament(Long id, TournamentDto dto, Owner owner) {
        return editing.update(id, dto.getModalidad(), dto.getCupoMax(),
                existing -> tournamentAccessService.assertCanManage(owner, existing.accessContext()),
                () -> reserveMoveError("registration.reserve.capacity_below_occupied"),
                existing -> editableFields(existing, dto, owner)).map(this::mapToDtoWithDetails);
    }

    private TournamentCard.Fields editableFields(TournamentCard existing, TournamentDto dto, Owner owner) {
        var current = existing.fields();
        var clubId = updateTournamentClub(existing, dto.getClubId(), owner);
        var level = Nivel.fromValue(dto.getCategoriaNivel());
        var status = Objects.requireNonNullElse(dto.getEstado(), current.estado());
        var deadline = dto.getFechaInicio() != null && dto.getHoraInicio() != null
                ? defaultDeadline(dto) : dto.getDeadlineCancelacion();
        var contact = current.contact();
        var original = contact.organizerContactOriginal() == null
                ? contact.contactoOrganizador() : contact.organizerContactOriginal();
        if (dto.getMostrarParticipantes() == null) {
            dto.setMostrarParticipantes(current.mostrarParticipantes());
        }
        return tournamentFields(dto, clubId, level, status, deadline, original);
    }

    @Transactional
    public void setTestTournament(Long id, boolean testTournament, Owner owner) {
        if (owner == null || !owner.isSuperAdmin()) {
            throw new AccessDeniedException("Super admin required");
        }
        cards.lock(id).orElseThrow(() -> new IllegalArgumentException("Tournament not found"));
        cards.toggleTest(id, testTournament);
        log.info("Tournament {} test status set to {} by administrator {}", id, testTournament, owner.getId());
    }

    @Transactional
    public Optional<TournamentDto> updateTournamentStatus(Long id, TournamentStatus newStatus, Long updatedBy) {
        return cards.find(id).map(tournament -> changeStatus(tournament, newStatus, updatedBy));
    }

    @Transactional
    public Optional<TournamentDto> updateTournamentStatus(Long id, TournamentStatus newStatus, Long updatedBy, Owner owner) {
        return cards.find(id).map(tournament -> {
            tournamentAccessService.assertCanManage(owner, tournament.accessContext());
            return changeStatus(tournament, newStatus, updatedBy);
        });
    }

    private TournamentDto changeStatus(TournamentCard tournament, TournamentStatus newStatus, Long updatedBy) {
        var updated = editing.changeStatus(tournament, newStatus);
        log.info("Updated tournament {} status to: {} by user {}", tournament.id(), newStatus, updatedBy);
        return mapToDtoWithDetails(updated);
    }

    @Transactional
    public boolean deleteTournament(Long id) {
        return editing.delete(id);
    }

    @Transactional
    public boolean deactivateTournament(Long id) {
        return editing.deactivate(id);
    }

    // ==================== НОВЫЕ МЕТОДЫ ДЛЯ КОНТРОЛЛЕРА ====================

    @Transactional(readOnly = true)
    public long getTotalActiveTournaments() {
        return cards.activeCount();
    }

    @Transactional(readOnly = true)
    public List<TournamentDto> getRecentTournaments(int limit) {
        return mapToDtoWithDetails(cards.recent(limit));
    }

    // Клубная статистика главной админ-панели (AdminController) — CLUB_ADMIN
    // видит только свой клуб, не всю платформу.
    @Transactional(readOnly = true)
    public long getTotalActiveTournamentsForClub(Long clubId) {
        return cards.activeCountForClub(clubId);
    }

    @Transactional(readOnly = true)
    public List<TournamentDto> getRecentTournamentsForClub(Long clubId, int limit) {
        return mapToDtoWithDetails(cards.recentForClub(clubId, limit));
    }

    // ==================== Вспомогательные методы ====================

    private TournamentDto mapToDtoWithDetails(TournamentCard tournament) {
        return mapToDtoWithDetails(List.of(tournament)).get(0);
    }

    private List<TournamentDto> mapToDtoWithDetails(List<TournamentCard> tournaments) {
        var details = listDetails.load(tournaments.stream().map(TournamentCard::listKey).toList());
        return tournaments.stream().map(event -> {
            var dto = tournamentMapper.toDto(event);
            tournamentMapper.applyListDetails(details.get(event.id()), dto);
            return dto;
        }).collect(Collectors.toList());
    }

    @Transactional
    public void cancelPairRegistration(Long tournamentId, Long playerId, String reason) {
        cancelPairRegistration(tournamentId,playerId,reason,null);
    }

    @Transactional
    public void cancelPairRegistration(Long tournamentId, Long playerId, String reason, Long expectedVersion) {
        rosterChanges.cancelPair(lockRegistrationTournament(tournamentId), playerId, reason, expectedVersion);
    }

    @Transactional
    public PairBookingTerms.Cancellation confirmPairCancellation(Long tournamentId, Long playerId, String token) {
        return rosterChanges.confirm(tournamentId, playerId, token);
    }

    /**
     * Отменяет все активные регистрации игрока на турниры и запускает обработку листов ожидания
     * для турниров, где игрок занимал подтверждённое место.
     * Вызывается при деактивации или удалении игрока из системы.
     */
    @Override
    @Transactional
    public void cancelAllRegistrationsForPlayer(Long playerId) {
        var tournamentIds = registrations.activeForPlayer(playerId).stream()
                .map(View::tournamentId).distinct().sorted().toList();
        tournamentIds.forEach(tournamentId -> {
            var event = lockRegistrationTournament(tournamentId);
            registrations.forPlayer(tournamentId, playerId).filter(row -> Boolean.TRUE.equals(row.isActive()))
                    .ifPresent(row -> deactivateRegistration(event, row));
        });
    }

    private void deactivateRegistration(TournamentCard event, View row) {
        if (event.fields().modalidad() != Modalidad.DOBLES && !Boolean.TRUE.equals(row.isDoubleRegistration())) {
            individual.deactivate(event, row);
            return;
        }
        rosterChanges.deactivate(event, row);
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
        var event = lockRegistrationTournament(tournamentId);
        if (owner != null) {
            tournamentAccessService.assertCanManage(owner, event.accessContext());
        }
        var row = registrationFor(tournamentId, playerId);
        if (!Boolean.TRUE.equals(row.isDoubleRegistration()) && event.fields().modalidad() != Modalidad.DOBLES) {
            individual.removeByOrganizer(event, row, owner, comment);
            return;
        }
        rosterChanges.removeByOrganizer(event, playerId, scope -> cancellations.organizer(owner, scope, comment));
    }

    private Long updateTournamentClub(TournamentCard tournament, Long clubId, Owner owner) {
        if (clubId == null || Objects.equals(clubId, tournament.fields().clubId())) {
            return tournament.fields().clubId();
        }

        tournamentAccessService.assertCanManageAtClub(owner, tournament.accessContext(), clubId);
        return clubReads.findById(clubId)
                .filter(ClubDetails::active)
                .orElseThrow(() -> new InvalidStateException(messageSource.getMessage(
                        "admin.tournaments.form.field.club.select", null, LocaleContextHolder.getLocale())))
                .id();
    }

    private TournamentCard.Fields tournamentFields(TournamentDto dto, Long clubId, Nivel level,
                                                    TournamentStatus status, LocalDateTime deadline, String original) {
        var contact = OrganizerContacts.input(dto);
        if (!contact.valid()) {
            throw new OrganizerContactException(
                    messageSource.getMessage(contact.errorCode(), null, LocaleContextHolder.getLocale()));
        }
        var normalized = new TournamentCard.Contact(contact.phone(), contact.name(), contact.phone(),
                contact.country(), original);
        return new TournamentCard.Fields(clubId, TournamentCard.generateName(dto.getGeneroFormato(), level),
                dto.getFechaInicio(), dto.getHoraInicio(), dto.getDuracion(), dto.getDurationMinutes(),
                EventSchedule.zone(dto.getTimeZone()).getId(), dto.getGeneroFormato(), level, dto.getTipo(),
                dto.getModalidad(), dto.getCupoMax(), dto.getPrecio(), dto.getMoneda(), status, deadline,
                dto.getInfoDetallada(), normalized, dto.getPaymentInstructions(), normalizeFaqUrl(dto.getFaqUrl()),
                Boolean.TRUE.equals(dto.getMostrarNivel()), Objects.requireNonNullElse(dto.getVisibilidad(), TournamentVisibility.PUBLICO),
                !Boolean.FALSE.equals(dto.getMostrarParticipantes()));
    }

    private static LocalDateTime defaultDeadline(TournamentDto dto) {
        return LocalDateTime.of(dto.getFechaInicio(), dto.getHoraInicio()).minusHours(24);
    }

    private String normalizeFaqUrl(String url) {
        if (url == null || url.isBlank()) return url;
        if (url.startsWith("http://") || url.startsWith("https://") || url.startsWith("/") || url.startsWith("#")) return url;
        return "https://" + url;
    }

    // Для публичного доступа (например, через API) - только активные
    public Optional<TournamentDto> getActiveTournamentById(Long id) {
        return cards.find(id)
                .filter(TournamentCard::isActive)
                .map(this::mapToDtoWithDetails);
    }

    @Transactional(readOnly = true)
    public List<TournamentDto> getActiveTournamentsForHome() {
        return filterPublicOnly(mapToDtoWithDetails(cards.activeForHome()));
    }

    @Transactional(readOnly = true)
    public List<TournamentDto> getAllActiveTournaments() {
        log.debug("Fetching all active tournaments");
        return filterPublicOnly(mapToDtoWithDetails(cards.active()));
    }

    @Transactional(readOnly = true)
    public long getTotalWaitlistCount() {
        log.debug("Obteniendo total de jugadores en lista de espera");
        return cards.waitlistCount();
    }

    // Клубная статистика главной админ-панели — лист ожидания только своего клуба.
    @Transactional(readOnly = true)
    public long getTotalWaitlistCountForClub(Long clubId) {
        return cards.waitlistCountForClub(clubId);
    }

    public List<TournamentDto> getTournamentsWithActiveBrackets() {
        log.debug("Obteniendo torneos con brackets activos");
        return mapToDtoWithDetails(cards.activeWithStatuses(
                List.of(TournamentStatus.REGISTRO_ABIERTO, TournamentStatus.CERRADO)));
    }

    @Transactional
    public void moveToWaitlist(long tournamentId, long playerId, Owner owner) {
        moveToWaitlist(lockAdministrativeRegistrationTournament(tournamentId, owner), playerId);
    }

    private void moveToWaitlist(TournamentCard event, Long playerId) {
        var tournamentId = event.id();
        log.info("Moving player {} from main to waitlist in tournament {}", playerId, tournamentId);

        var row = registrationFor(tournamentId, playerId);
        if (row.status() != RegistrationStatus.CONFIRMED) {
            throw new InvalidStateException("El jugador no está en el torneo principal");
        }
        if (event.fields().modalidad() != Modalidad.DOBLES) {
            individual.moveToWaitlist(event, row);
            return;
        }

        rosterChanges.moveToWaitlist(event, row);
    }

    @Transactional
    public void moveToMain(long tournamentId, long playerId, Owner owner) {
        moveToMain(lockAdministrativeRegistrationTournament(tournamentId, owner), playerId);
    }

    private void moveToMain(TournamentCard event, Long playerId) {
        var tournamentId = event.id();
        log.info("Moving player {} from waitlist to main in tournament {}", playerId, tournamentId);

        var row = registrationFor(tournamentId, playerId);
        if (row.status() != RegistrationStatus.WAITLIST) {
            throw new InvalidStateException("El jugador no está en la lista de espera");
        }
        if (event.fields().modalidad() != Modalidad.DOBLES) {
            individual.moveToMain(event, row);
            return;
        }

        rosterChanges.moveToMain(event, row);
    }

    TournamentCard lockAdministrativeRegistrationTournament(long tournamentId, Owner owner) {
        var event = cards.lock(tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament not found with id: " + tournamentId));
        tournamentAccessService.assertCanManage(owner, event.accessContext());
        return event;
    }

    private TournamentCard lockRegistrationTournament(long tournamentId) {
        return cards.lock(tournamentId).orElseThrow(() -> new ResourceNotFoundException("Tournament not found"));
    }

    private View registrationFor(long tournamentId, long playerId) {
        return registrations.forPlayer(tournamentId, playerId)
                .orElseThrow(() -> new ResourceNotFoundException("Registration not found"));
    }

    private InvalidStateException reserveMoveError(String key) {
        return new InvalidStateException(messageSource.getMessage(key, null, LocaleContextHolder.getLocale()));
    }

    @Transactional(readOnly = true)
    public long countActiveForOwner(Long ownerId) {
        return cards.activeCountForOwner(ownerId);
    }

    public List<TournamentDto> recentForOwner(Long ownerId) {
        return mapToDtoWithDetails(cards.recentForOwner(ownerId));
    }

    public List<TournamentDto> getTournamentsForOwner(Long ownerId, boolean isSuperAdmin) {
        if (isSuperAdmin) {
            return getAllTournaments();
        }
        return TournamentListOrder.sort(mapToDtoWithDetails(cards.forOwner(ownerId)),
                LocalDate.now(EventSchedule.zone(null)));
    }

    public long waitlistCountForOwner(Long ownerId) {
        return cards.waitlistCountForOwner(ownerId);
    }

    public Set<Long> participantIdsForOwner(Long ownerId) {
        return cards.participantIdsForOwner(ownerId);
    }
}
