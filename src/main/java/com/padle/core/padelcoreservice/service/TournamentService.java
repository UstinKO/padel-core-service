package com.padle.core.padelcoreservice.service;

import com.padle.core.application.registration.CanchaBookingPricing.Channel;
import com.padle.core.application.registration.CanchaBookingPricing.Quote;

import com.padle.core.application.tournament.GenderFormat;
import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.application.tournament.TournamentListDetails;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.identity.OwnerAccounts;
import com.padle.core.application.clubs.ClubDetails;
import com.padle.core.application.clubs.InternalClubReadPort;
import com.padle.core.padelcoreservice.service.contact.OrganizerContacts;
import com.padle.core.padelcoreservice.exception.OrganizerContactException;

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
import com.padle.core.application.registration.PairRegistration;
import com.padle.core.application.registration.ParticipationRequestStore.Trigger;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.tournament.TournamentRegistration;
import com.padle.core.persistence.tournament.RegistrationSnapshotMapper;
import com.padle.core.padelcoreservice.model.enums.*;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.registration.TournamentRegistrations;
import com.padle.core.application.registration.TournamentRegistrations.View;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.application.tournament.TournamentVisibility;
import com.padle.core.persistence.tournament.TournamentRegistrationRepository;
import com.padle.core.persistence.tournament.TournamentRepository;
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
    private final EmailService emailService;
    private final TournamentAccessService tournamentAccessService;
    private final ClubAccountService clubAccounts;
    private final OwnerAccounts ownerAccounts;

    private final MessageSource messageSource;
    private final PairTermsService pairTerms;
    private final ParticipationRequests participationRequests;
    private final TournamentListDetails listDetails;
    private final TournamentCardStore cards;
    private final TournamentRegistrations registrations;
    private final IndividualRegistrationService individual;

    @Value("${app.base-url:http://localhost:8080}")
    private String baseUrl;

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
        Tournament tournament = tournamentRepository.getReferenceById(tournamentId);
        TournamentRegistration registration = registrationRepository
                .findByTournamentIdAndPlayerId(tournamentId, playerId)
                .orElseThrow(() -> new ResourceNotFoundException("Registration not found"));

        requireCancellationVersion(registration,expectedVersion);
        if (!Boolean.TRUE.equals(registration.getIsActive())) {
            return;
        }

        Optional<TournamentRegistration> remainingPartner = findActivePairPartner(tournamentId, registration);
        if (registration.hasAcceptedPairTerms()) {
            if (remainingPartner.isEmpty() || !pairTerms.isCancellable(event)) {
                throw new TournamentRegistrationException("PAIR_CANCELLATION_CONFIRMATION_REQUIRED");
            }
        } else if (!tournament.canCancelRegistration()) {
            throw new TournamentRegistrationException("Cannot cancel registration after deadline");
        }

        withdrawParticipant(tournament, registration, remainingPartner, playerId, reason);
    }

    void declineParticipation(View registration, TournamentCard event, long actorId) {
        if (event.fields().modalidad() != Modalidad.DOBLES && !Boolean.TRUE.equals(registration.isDoubleRegistration())) {
            individual.withdraw(event, registration, actorId, null);
            return;
        }
        var row = registrationRepository.getReferenceById(registration.id());
        Tournament tournament = row.getTournament();
        var remaining = findActivePairPartner(tournament.getId(), row);
        if (remaining.isEmpty() && row.hasAcceptedPairTerms()) {
            var quote = pairTerms.cancellationFor(row.getId());
            pairTerms.saveCancellation(row.getId(), actorId, quote);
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
        cancellations.cancel(List.of(RegistrationSnapshotMapper.cancellationCandidate(registration)),
                CancellationContext.participant(actorId, Scope.PARTICIPANT, Reason.PARTICIPANT_WITHDRAWAL), reason);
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

    Optional<TournamentRegistration> findActivePairPartner(Long tournamentId, TournamentRegistration registration) {
        if (!Boolean.TRUE.equals(registration.getIsDoubleRegistration())) {
            return Optional.empty();
        }
        return registrationRepository.findByTournamentId(tournamentId).stream()
                .filter(row -> row.isActivePartnerOf(registration))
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

        var event = lockRegistrationTournament(tournamentId);
        if (event.fields().modalidad() == Modalidad.DOBLES) {
            processDoublesWaitlist(tournamentRepository.getReferenceById(tournamentId), Set.of());
            return;
        }
        individual.promote(event);
    }

    RegistrationStatus previewPairStatus(TournamentCard tournament, List<PairRegistration> pair) {
        if (pair.stream().anyMatch(PairRegistration::isConfirmed)) return RegistrationStatus.CONFIRMED;
        int available = tournament.fields().cupoMax() - Math.toIntExact(cards.occupiedPairCount(tournament.id()));
        var earliest = pair.stream().map(PairRegistration::queueTime).filter(Objects::nonNull)
                .min(Comparator.naturalOrder()).orElseGet(LocalDateTime::now);
        long smallestId = pair.stream().map(PairRegistration::getId).filter(Objects::nonNull)
                .min(Comparator.naturalOrder()).orElse(Long.MAX_VALUE);
        long ahead = readyReservePairs(tournament.id()).stream().filter(waiting -> waiting.stream()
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
                participationRequests.open(row.getId(), Trigger.RESERVE);
            }
            if (!automatic || !participationRequests.sendsResponseEmail()) {
                sendWaitlistAutoConfirmEmail(row, tournament);
            }
        }
    }

    private void sendWaitlistAutoConfirmEmail(TournamentRegistration registration, Tournament tournament) {
        PlayerPadel player = registration.getPlayer();
        if (player.isGuestAccount()) {
            LegacyGuestPartnerNotice.forward(emailService, registration, tournament.getNombre(), GuestPartnerNotice.Kind.CONFIRMED);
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

    private void sendRegistrationCancelledEmail(TournamentRegistration registration, Tournament tournament, String reason) {
        sendRegistrationCancelledEmail(registration, tournament, reason, null);
    }

    private void sendRegistrationCancelledEmail(TournamentRegistration registration, Tournament tournament, String reason,
                                                PairTermsService.Cancellation quote) {
        PlayerPadel player = registration.getPlayer();
        if (player.isGuestAccount()) {
            LegacyGuestPartnerNotice.forward(emailService, registration, tournament.getNombre(), GuestPartnerNotice.Kind.CANCELLED);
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
            LegacyGuestPartnerNotice.forward(emailService, registration, tournament.getNombre(), GuestPartnerNotice.Kind.WAITLIST);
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
        ownerAccounts.findById(createdBy).ifPresent(owner -> {
            clubAccounts.assertCanCreateAt(owner, tournamentDto.getClubId());
            if (owner.isClubAdmin()) {
                tournamentDto.setEstado(TournamentStatus.REGISTRO_ABIERTO);
            }
        });
        if (tournamentDto.getFechaInicio().isBefore(java.time.LocalDate.now())) {
            throw new IllegalArgumentException("Tournament start date cannot be in the past");
        }

        var level = tournamentDto.getCategoriaNivel() == null
                ? null : Nivel.fromValue(tournamentDto.getCategoriaNivel());
        var status = Objects.requireNonNullElse(tournamentDto.getEstado(), TournamentStatus.REGISTRO_ABIERTO);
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
        return cards.lock(id).map(existing -> {
            tournamentAccessService.assertCanManage(owner, existing.accessContext());
            var current = existing.fields();
            if (current.estado() == TournamentStatus.FINALIZADO || current.estado() == TournamentStatus.CANCELADO) {
                throw new IllegalStateException("Cannot edit finished or cancelled tournament");
            }

            int previousCapacity = current.cupoMax();
            if (dto.getModalidad() == Modalidad.DOBLES && dto.getCupoMax() < previousCapacity
                    && dto.getCupoMax() < cards.occupiedPairCount(id)) {
                throw reserveMoveError("registration.reserve.capacity_below_occupied");
            }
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
            var fields = tournamentFields(dto, clubId, level, status, deadline, original);
            cards.update(id, fields);
            log.info("Updated tournament with id: {} by owner: {}", id, owner.getId());

            if (fields.cupoMax() > previousCapacity) {
                processWaitlistForTournament(id);
            }
            return mapToDtoWithDetails(cards.find(id).orElseThrow());
        });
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
        validateStatusTransition(tournament.fields().estado(), newStatus);
        var updated = cards.changeStatus(tournament.id(), newStatus);
        log.info("Updated tournament {} status to: {} by user {}", tournament.id(), newStatus, updatedBy);
        return mapToDtoWithDetails(updated);
    }

    @Transactional
    public boolean deleteTournament(Long id) {
        return cards.find(id).map(tournament -> {
            if (tournament.isActive()) {
                throw new IllegalStateException("Cannot delete active tournament. Please deactivate it first.");
            }
            cards.delete(id);
            log.info("Permanently deleted tournament with id: {}", id);
            return true;
        }).orElseGet(() -> {
            log.warn("Tournament with id {} not found", id);
            return false;
        });
    }

    @Transactional
    public boolean deactivateTournament(Long id) {
        return cards.find(id).map(tournament -> {
            cards.deactivate(id);
            log.info("Deactivated tournament with id: {}", id);
            return true;
        }).orElse(false);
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
        Tournament tournament = tournamentRepository.lockById(tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament not found"));
        var found = registrationRepository.findByTournamentIdAndPlayerId(tournamentId,playerId);
        if(found.isEmpty()) return;
        var row = found.orElseThrow();
        requireCancellationVersion(row,expectedVersion);
        if(!Boolean.TRUE.equals(row.getIsActive())) return;
        if (row.hasAcceptedPairTerms()) {
            throw new TournamentRegistrationException("PAIR_CANCELLATION_CONFIRMATION_REQUIRED");
        }
        cancelPairMembers(tournament, pairMembers(row.getId()), reason, null,
                CancellationContext.participant(playerId,Scope.PAIR,Reason.PAIR_WITHDRAWAL));
    }

    @Transactional
    public PairTermsService.Cancellation confirmPairCancellation(Long tournamentId, Long playerId, String token) {
        pairTerms.lock(tournamentId);
        Tournament tournament = tournamentRepository.getReferenceById(tournamentId);
        var row = registrationRepository.findByTournamentIdAndPlayerId(tournamentId,playerId)
                .orElseThrow(() -> new ResourceNotFoundException("Registration not found"));
        var replay = cancellations.replay(RegistrationSnapshotMapper.cancellationCandidate(row), playerId, token);
        if(replay.isPresent()) return replay.orElseThrow();
        if(!Boolean.TRUE.equals(row.getIsActive())) throw new TournamentRegistrationException("PAIR_TERMS_CHANGED");
        var quote = pairTerms.cancellationFor(row.getId());
        PairTermsService.requireToken(quote.token(), token);
        if (!quote.legacy()) pairTerms.saveCancellation(row.getId(), playerId, quote);
        var result = cancelPairMembers(tournament, pairMembers(row.getId()), null, quote.legacy() ? null : quote,
                CancellationContext.participant(playerId,Scope.PAIR,Reason.PAIR_WITHDRAWAL));
        cancellations.saveReceipt(result.eventId(), row.getId(), row.getCancellationVersion(), playerId, token, quote);
        return quote;
    }

    private List<TournamentRegistration> pairMembers(long registrationId) {
        return pairTerms.memberIds(registrationId).stream().map(registrationRepository::getReferenceById).toList();
    }

    private Result cancelPairMembers(Tournament tournament, List<TournamentRegistration> registrations,
                                   String reason, PairTermsService.Cancellation quote, CancellationContext context) {
        Long tournamentId = tournament.getId();
        if (registrations.isEmpty()) return new Result(false,null,null);
        boolean heldPlaceCancelled = registrations.stream()
                .anyMatch(reg -> reg.getStatus() == RegistrationStatus.CONFIRMED || reg.getStatus() == RegistrationStatus.PAIR_REGISTERED);
        var result = cancellations.cancel(
                registrations.stream().map(RegistrationSnapshotMapper::cancellationCandidate).toList(), context, reason);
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
        var registration = registrationRepository.getReferenceById(row.id());
        var remaining = findActivePairPartner(event.id(), registration);
        boolean heldPlace = Set.of(RegistrationStatus.CONFIRMED, RegistrationStatus.PAIR_REGISTERED).contains(row.status());
        cancellations.cancel(List.of(RegistrationSnapshotMapper.cancellationCandidate(registration)), CancellationContext.deactivation(), null);
        registrationRepository.save(registration);
        remaining.ifPresent(this::retainIncompletePair);
        if (heldPlace && remaining.isEmpty() || (event.fields().modalidad() == Modalidad.DOBLES && row.status() == RegistrationStatus.WAITLIST)) {
            processWaitlistForTournament(event.id());
        }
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
        Tournament tournament = tournamentRepository.getReferenceById(tournamentId);
        TournamentRegistration playerReg = registrationRepository
                .findByTournamentIdAndPlayerId(tournamentId, playerId)
                .orElseThrow(() -> new ResourceNotFoundException("Registration not found"));
        if (!Boolean.TRUE.equals(playerReg.getIsActive())) {
            return;
        }
        if (Boolean.TRUE.equals(playerReg.getIsDoubleRegistration())) {
            cancelPairMembers(tournament, pairMembers(playerReg.getId()), "Eliminado por el organizador", null,
                    cancellations.organizer(owner,Scope.PAIR,comment));
            return;
        }
        RegistrationStatus oldStatus = playerReg.getStatus();
        cancellations.cancel(List.of(RegistrationSnapshotMapper.cancellationCandidate(playerReg)),
                cancellations.organizer(owner, Scope.PARTICIPANT, comment), "Eliminado por el organizador");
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
    public void moveToWaitlist(Long tournamentId, Long playerId) {
        log.info("Moving player {} from main to waitlist in tournament {}", playerId, tournamentId);

        var event = lockRegistrationTournament(tournamentId);
        var row = registrationFor(tournamentId, playerId);
        if (row.status() != RegistrationStatus.CONFIRMED) {
            throw new InvalidStateException("El jugador no está en el torneo principal");
        }
        if (event.fields().modalidad() != Modalidad.DOBLES) {
            individual.moveToWaitlist(event, row);
            return;
        }

        Tournament tournament = tournamentRepository.getReferenceById(tournamentId);
        TournamentRegistration registration = registrationRepository.getReferenceById(row.id());
        var pair = requirePairForMove(tournamentId, registration, RegistrationStatus.CONFIRMED);
        var now = LocalDateTime.now();
        int position = registrationRepository.findMaxWaitlistPosition(tournamentId).orElse(0) + 1;
        pair.forEach(member -> {
            participationRequests.close(member.getId());
            member.setQueuedAt(now);
            member.moveToWaitlist(position);
        });
        registrationRepository.flush();
        reorderPairPositions(tournamentId);
        processDoublesWaitlist(tournament, pair.stream().map(TournamentRegistration::getId).collect(Collectors.toSet()));
        pair.forEach(member -> sendMovedToReserveEmail(member, tournament));
    }

    @Transactional
    public void moveToMain(Long tournamentId, Long playerId) {
        log.info("Moving player {} from waitlist to main in tournament {}", playerId, tournamentId);

        var event = lockRegistrationTournament(tournamentId);
        var row = registrationFor(tournamentId, playerId);
        if (row.status() != RegistrationStatus.WAITLIST) {
            throw new InvalidStateException("El jugador no está en la lista de espera");
        }
        if (event.fields().modalidad() != Modalidad.DOBLES) {
            individual.moveToMain(event, row);
            return;
        }

        Tournament tournament = tournamentRepository.getReferenceById(tournamentId);
        TournamentRegistration registration = registrationRepository.getReferenceById(row.id());
        var pair = requirePairForMove(tournamentId, registration, RegistrationStatus.WAITLIST);
        int occupied = Math.toIntExact(registrationRepository.countConfirmedPairs(tournamentId));
        if (occupied >= tournament.getCupoMax()) {
            throw reserveMoveError("registration.reserve.full");
        }
        confirmReservePair(pair, occupied + 1, tournament, false);
        processDoublesWaitlist(tournament, Set.of());
    }

    private TournamentCard lockRegistrationTournament(long tournamentId) {
        return cards.lock(tournamentId).orElseThrow(() -> new ResourceNotFoundException("Tournament not found"));
    }

    private View registrationFor(long tournamentId, long playerId) {
        return registrations.forPlayer(tournamentId, playerId)
                .orElseThrow(() -> new ResourceNotFoundException("Registration not found"));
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

    private String resolveClubName(Long clubId) {
        return clubReads.findById(clubId)
                .map(ClubDetails::name)
                .orElseGet(() -> {
                    log.warn("Club not found for id: {}", clubId);
                    return "Club";
                });
    }

}
