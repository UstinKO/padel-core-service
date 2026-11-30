package com.padle.core.padelcoreservice.controller.admin;

import com.padle.core.application.tournament.GenderFormat;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.padelcoreservice.model.enums.EventFormat;

import java.util.Comparator;
import com.padle.core.padelcoreservice.annotation.Timed;
import com.padle.core.padelcoreservice.dto.ClubDto;
import com.padle.core.padelcoreservice.dto.MatchDto;
import com.padle.core.padelcoreservice.dto.PlayerResponseDto;
import com.padle.core.padelcoreservice.dto.TournamentDto;
import com.padle.core.padelcoreservice.exception.TournamentRegistrationException;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.application.conduct.bracket.MatchStatus;
import com.padle.core.padelcoreservice.model.enums.*;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.application.tournament.TournamentVisibility;
import com.padle.core.persistence.conduct.kingofcourt.TournamentKingOfCourtRepository;
import com.padle.core.padelcoreservice.service.ClubService;
import com.padle.core.padelcoreservice.service.DoubleTournamentRegistrationService;
import com.padle.core.padelcoreservice.service.MatchService;
import com.padle.core.padelcoreservice.service.OwnerService;
import com.padle.core.padelcoreservice.service.OrganizerOrganizationService;
import com.padle.core.padelcoreservice.service.PlayerService;
import com.padle.core.padelcoreservice.service.TournamentAccessService;
import com.padle.core.padelcoreservice.service.TournamentService;
import com.padle.core.padelcoreservice.service.americano.AmericanoService;
import com.padle.core.padelcoreservice.service.americano.TeamAmericanoService;
import com.padle.core.padelcoreservice.service.americano.TeamPlayoffService;
import com.padle.core.padelcoreservice.service.calendar.EventSchedule;
import com.padle.core.application.tournament.DeclaredEventLevel;
import jakarta.validation.Valid;
import com.padle.core.padelcoreservice.service.ClubAccountService;
import com.padle.core.persistence.tournament.TournamentRegistrationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.dao.DataAccessException;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;
import java.util.stream.Collectors;

@Controller
@RequestMapping("/admin")
@RequiredArgsConstructor
@Slf4j
public class AdminController {

    private final TournamentService tournamentService;
    private final ClubService clubService;
    private final PlayerService playerService;
    private final OwnerService ownerService;
    private final OrganizerOrganizationService organizations;
    private final MatchService matchService;
    private final TournamentKingOfCourtRepository tournamentKingOfCourtRepository;
    private final AmericanoService americanoService;
    private final TeamAmericanoService teamAmericanoService;
    private final TeamPlayoffService teamPlayoffService;
    private final DoubleTournamentRegistrationService doubleRegistrationService;
    private final TournamentAccessService tournamentAccessService;
    private final ClubAccountService clubAccounts;
    private final TournamentRegistrationRepository scopedRegistrations;
    private final MessageSource messageSource;

    @GetMapping
    public String adminPanel(Model model, @AuthenticationPrincipal Owner owner) {
        log.info("Accessing admin panel for owner: {}", owner.getEmail());

        long totalPlayers = playerService.contarJugadoresActivos();
        long totalOwners = ownerService.getTotalActiveOwners();

        boolean isClubAdmin = owner.isClubAdmin();
        long totalTournaments = isClubAdmin ? tournamentService.countActiveForOwner(owner.getId())
                : tournamentService.getTotalActiveTournaments();
        long totalWaitlist = isClubAdmin ? scopedRegistrations.countWaitlistByTournamentOwnerId(owner.getId())
                : tournamentService.getTotalWaitlistCount();
        List<TournamentDto> recentTournaments = isClubAdmin ? tournamentService.recentForOwner(owner.getId())
                : tournamentService.getRecentTournaments(5);
        Set<Long> participantIds = isClubAdmin ? scopedRegistrations.findPlayerIdsByTournamentOwnerId(owner.getId())
                : Set.of();
        if (isClubAdmin) {
            totalPlayers = participantIds.size();
            totalOwners = 0;
        }

        // Добавляем флаг isOwner для каждого турнира в отдельный список
        List<Map<String, Object>> recentTournamentsWithFlags = recentTournaments.stream()
                .map(t -> {
                    Map<String, Object> map = new HashMap<>();
                    map.put("tournament", t);
                    map.put("isOwner", tournamentAccessService.canManage(owner, t.getOwnerId(), t.getClubId()));
                    return map;
                })
                .collect(Collectors.toList());

        List<PlayerResponseDto> recentPlayers = isClubAdmin ? playerService.getAllPlayers().stream()
                .filter(player -> participantIds.contains(player.getId()))
                .sorted(Comparator.comparing(PlayerResponseDto::getId).reversed()).limit(5).toList()
                : playerService.getRecentPlayers(5);
        List<MatchDto> matchesInProgress = isClubAdmin ? List.of() : matchService.getMatchesByStatus(MatchStatus.EN_CURSO);
        List<MatchDto> upcomingMatches = isClubAdmin ? List.of() : matchService.getUpcomingMatches(5);
        List<TournamentDto> activeTournaments = tournamentService.getTournamentsWithActiveBrackets().stream()
                .filter(t -> !isClubAdmin || tournamentAccessService.canManage(owner, t.getOwnerId(), t.getClubId())).toList();

        model.addAttribute("adminName", owner.getFirstName());
        model.addAttribute("totalPlayers", totalPlayers);
        model.addAttribute("totalOwners", totalOwners);
        model.addAttribute("totalTournaments", totalTournaments);
        model.addAttribute("totalWaitlist", totalWaitlist);
        model.addAttribute("recentTournaments", recentTournaments);
        model.addAttribute("recentTournamentsWithFlags", recentTournamentsWithFlags);
        model.addAttribute("recentPlayers", recentPlayers);
        model.addAttribute("matchesInProgress", matchesInProgress);
        model.addAttribute("upcomingMatches", upcomingMatches);
        model.addAttribute("activeTournaments", activeTournaments);
        model.addAttribute("isSuperAdmin", owner.isSuperAdmin());
        model.addAttribute("isAdminRole", owner.isAdminRole());
        model.addAttribute("isClubAdmin", isClubAdmin);

        return "admin/panel";
    }

    @GetMapping("/tournaments")
    public String listTournaments(Model model, @AuthenticationPrincipal Owner owner,
                                  @RequestParam(required = false) Long clubId,
                                  @RequestParam(required = false) EventFormat format,
                                  @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                  @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                  @RequestParam(required = false) GenderFormat gender,
                                  @RequestParam(required = false) Nivel level,
                                  @RequestParam(required = false) TournamentStatus status,
                                  @RequestParam(required = false) Long organizerId) {
        log.info("Listing tournaments for owner: {}", owner.getEmail());

        List<TournamentDto> visible = visibleTournaments(owner);
        boolean invalidPeriod = from != null && to != null && from.isAfter(to);
        List<TournamentDto> filtered = invalidPeriod ? List.of() : visible.stream()
                .filter(t -> organizerId == null || organizerId.equals(t.getOwnerId()))
                .filter(t -> clubId == null || clubId.equals(t.getClubId()))
                .filter(t -> format == null || format == EventFormat.of(t.getTipo(), t.getModalidad()))
                .filter(t -> matchesPeriod(t.getFechaInicio(), from, to))
                .filter(t -> gender == null || gender == t.getGeneroFormato())
                .filter(t -> level == null || matchesDeclaredLevel(t.getCategoriaNivel(), level))
                .filter(t -> status == null || status == t.getEstado())
                .toList();
        Set<Long> teamPlayoffConduct = teamPlayoffService.findConductIds(filtered.stream()
                .filter(AdminController::canHaveTeamPlayoffConduct)
                .filter(t -> tournamentAccessService.canManage(owner, t.getOwnerId(), t.getClubId()))
                .map(TournamentDto::getId)
                .toList());
        List<Map<String, Object>> rows = filtered.stream()
                .map(t -> tournamentListRow(t, owner, teamPlayoffConduct.contains(t.getId())))
                .toList();

        model.addAttribute("tournaments", rows);
        model.addAttribute("resultCount", rows.size());
        model.addAttribute("isSuperAdmin", owner.isSuperAdmin());
        model.addAttribute("isAdminRole", owner.isAdminRole());
        List<ClubDto> activeClubs = owner.canViewAllTournaments() ? clubService.getActiveClubsForAdmin() : List.of();
        if (owner.isSuperAdmin()) {
            model.addAttribute("clubs", activeClubs);
        }
        model.addAttribute("filterClubs", filterClubs(activeClubs, visible));
        model.addAttribute("filterOrganizers", organizations.forOwners(visible.stream().map(TournamentDto::getOwnerId).toList()));
        model.addAttribute("selectedOrganizerId", organizerId);
        model.addAttribute("selectedClubId", clubId);
        model.addAttribute("selectedFormat", format);
        model.addAttribute("eventFormats", EventFormat.values());
        model.addAttribute("eventGenders", GenderFormat.values());
        model.addAttribute("eventLevels", Arrays.stream(Nivel.values())
                .filter(value -> value != Nivel.SIN_ESPECIFICAR)
                .toList());
        model.addAttribute("eventStatuses", TournamentStatus.values());
        model.addAttribute("selectedGender", gender);
        model.addAttribute("selectedLevel", level);
        model.addAttribute("selectedStatus", status);
        model.addAttribute("dateFrom", from);
        model.addAttribute("dateTo", to);
        model.addAttribute("invalidPeriod", invalidPeriod);
        model.addAttribute("filtersActive", clubId != null || format != null || from != null || to != null
                || gender != null || level != null || status != null || organizerId != null);

        return "admin/tournaments/list";
    }

    private List<TournamentDto> visibleTournaments(Owner owner) {
        if (owner.isClubAdmin()) {
            return tournamentService.getTournamentsForOwner(owner.getId(), false);
        }
        List<TournamentDto> tournaments = tournamentService.getAllTournaments();
        return owner.canViewAllTournaments() ? tournaments : tournaments.stream()
                .filter(t -> tournamentAccessService.canManage(owner, t.getOwnerId(), t.getClubId()))
                .toList();
    }

    private Map<Long, String> filterClubs(List<ClubDto> activeClubs, List<TournamentDto> visible) {
        Stream<Map.Entry<Long, String>> usedClubs = visible.stream()
                .filter(t -> t.getClubId() != null && t.getClubNombre() != null)
                .map(t -> Map.entry(t.getClubId(), t.getClubNombre()));
        return Stream.concat(activeClubs.stream().map(club -> Map.entry(club.getId(), club.getNombre())), usedClubs)
                .sorted(Map.Entry.comparingByValue(String.CASE_INSENSITIVE_ORDER))
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue,
                        (first, second) -> first, LinkedHashMap::new));
    }

    private static boolean matchesPeriod(LocalDate date, LocalDate from, LocalDate to) {
        if (from == null && to == null) {
            return true;
        }
        return date != null && (from == null || !date.isBefore(from)) && (to == null || !date.isAfter(to));
    }

    private static boolean matchesDeclaredLevel(String declared, Nivel level) {
        return DeclaredEventLevel.matches(declared, level);
    }

    private static boolean canHaveTeamPlayoffConduct(TournamentDto tournament) {
        return Boolean.TRUE.equals(tournament.getIsActive())
                && (tournament.getTipo() == TournamentType.AMERICANO_TEAMS
                    || (tournament.getTipo() == TournamentType.AMERICANO && tournament.getModalidad() == Modalidad.DOBLES));
    }

    private Map<String, Object> tournamentListRow(TournamentDto tournament, Owner owner, boolean teamPlayoffConduct) {
        boolean canManage = tournamentAccessService.canManage(owner, tournament.getOwnerId(), tournament.getClubId());
        String automaticName = Tournament.generateNombre(tournament.getGeneroFormato(),
                Nivel.parseOrNull(tournament.getCategoriaNivel()));
        Map<String, Object> row = new HashMap<>();
        row.put("tournament", tournament);
        row.put("isOwner", canManage);
        row.put("canCopy", !owner.isAdminRole());
        row.put("canView", canManage || owner.isAdminRole());
        row.put("format", EventFormat.of(tournament.getTipo(), tournament.getModalidad()));
        row.put("teamPlayoffConduct", teamPlayoffConduct);
        row.put("customName", Objects.equals(automaticName, tournament.getNombre()) ? "" : tournament.getNombre());
        return row;
    }

    @PostMapping("/tournaments")
    public String createTournament(@Valid @ModelAttribute("tournament") TournamentDto tournamentDto,
                                   BindingResult bindingResult,
                                   @AuthenticationPrincipal Owner owner,
                                   RedirectAttributes redirectAttributes,
                                   Model model) {

        if (owner.isAdminRole()) {
            redirectAttributes.addFlashAttribute("errorMessage", "No tienes permiso para crear torneos");
            return "redirect:/admin/tournaments";
        }
        log.info("Creating new tournament: {} / {} by owner: {}",
                tournamentDto.getGeneroFormato(), tournamentDto.getCategoriaNivel(), owner.getEmail());

        if (owner.isClubAdmin()) {
            tournamentDto.setEstado(TournamentStatus.REGISTRO_ABIERTO);
        }

        if (bindingResult.hasErrors()) {
            log.warn("Validation errors: {}", bindingResult.getAllErrors());
            model.addAttribute("clubs", clubsForForm(owner));
            model.addAttribute("genderFormats", Arrays.asList(GenderFormat.values()));
            model.addAttribute("tournamentTypes", Arrays.asList(TournamentType.values()));
            model.addAttribute("tournamentStatuses", Arrays.asList(TournamentStatus.values()));
            model.addAttribute("niveles", getNiveles(tournamentDto.getCategoriaNivel()));
            model.addAttribute("modalidades", Modalidad.values());
            model.addAttribute("visibilidades", TournamentVisibility.values());
            model.addAttribute("isClubAdmin", owner.isClubAdmin());
            return "admin/tournaments/form";
        }

        clubAccounts.assertCanCreateAt(owner, tournamentDto.getClubId());
        try {
            TournamentDto created = tournamentService.createTournament(tournamentDto, owner.getId());
            redirectAttributes.addFlashAttribute("successMessage",
                    "Турнир \"" + created.getNombre() + "\" успешно создан");
            return "redirect:/admin/tournaments/" + created.getId();
        } catch (Exception e) {
            log.error("Error creating tournament", e);
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Ошибка при создании турнира: " + e.getMessage());
            return "redirect:/admin/tournaments/new";
        }
    }

    @GetMapping("/tournaments/new")
    public String newTournamentForm(Model model,
                                    @AuthenticationPrincipal Owner owner,
                                    org.springframework.web.servlet.mvc.support.RedirectAttributes redirectAttributes) {
        if (owner.isAdminRole()) {
            redirectAttributes.addFlashAttribute("errorMessage", "No tienes permiso para crear torneos");
            return "redirect:/admin/tournaments";
        }
        log.info("Showing new tournament form for owner: {}", owner.getEmail());

        model.addAttribute("tournament", new TournamentDto());
        model.addAttribute("clubs", clubsForForm(owner));
        model.addAttribute("genderFormats", Arrays.asList(GenderFormat.values()));
        model.addAttribute("tournamentTypes", Arrays.asList(TournamentType.values()));
        model.addAttribute("tournamentStatuses", Arrays.asList(TournamentStatus.values()));
        model.addAttribute("niveles", getNiveles(null));
        model.addAttribute("modalidades", Modalidad.values());
        model.addAttribute("visibilidades", TournamentVisibility.values());
        // Клубному аккаунту статус при создании всё равно переопределяется — не показываем поле
        model.addAttribute("isClubAdmin", owner.isClubAdmin());

        return "admin/tournaments/form";
    }

    @PostMapping("/tournaments/{id}/test-status")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public String setTestTournament(@PathVariable Long id, @RequestParam boolean testTournament,
                                    @AuthenticationPrincipal Owner owner) {
        tournamentService.setTestTournament(id, testTournament, owner);
        return "redirect:/admin/tournaments/" + id;
    }

    @Timed(
            name = "admin.tournament.details.time",
            description = "Time taken to load admin tournament details page",
            tags = {"service=admin", "operation=tournamentDetails"}
    )
    @GetMapping("/tournaments/{id}")
    public String viewTournament(@PathVariable Long id,
                                 Model model,
                                 @AuthenticationPrincipal Owner owner) {
        log.info("Viewing tournament details: {} by owner: {}", id, owner.getEmail());

        TournamentDto tournament = tournamentService.getTournamentDtoById(id)
                .orElseThrow(() -> new RuntimeException("Tournament not found"));

        // ADMIN/SUPER_ADMIN видят все турниры; остальные — только собственные.
        tournamentAccessService.assertCanManageTournament(owner, id);

        if (tournament.getTipo() == TournamentType.KING_OF_COURT) {
            tournamentKingOfCourtRepository.findFirstByTournamentIdOrderByIsActiveDescIdDesc(id)
                    .ifPresent(king -> {
                        model.addAttribute("kingOfCourtActive", king.getIsActive());
                        model.addAttribute("kingOfCourtId", king.getId());
                    });
        }

        model.addAttribute("tournament", tournament);
        model.addAttribute("registrations", tournamentService.getRegistrationsByTournament(id));
        model.addAttribute("isSuperAdmin", owner.isSuperAdmin());
        model.addAttribute("isAdminRole", owner.isAdminRole());

        if (tournament.getTipo() == TournamentType.AMERICANO
                && tournament.getModalidad() == Modalidad.INDIVIDUAL) {
            boolean isInit = americanoService.isInitialized(id);
            model.addAttribute("isInitialized", isInit);
            if (isInit) {
                model.addAttribute("activePlayers", americanoService.getActivePlayersCount(id));
            }
        }

        if (tournament.getTipo() == TournamentType.AMERICANO
                && tournament.getModalidad() == Modalidad.DOBLES) {
            boolean isTeamInit = teamAmericanoService.isInitialized(id);
            model.addAttribute("isTeamAmericanoInitialized", isTeamInit);
            if (isTeamInit) {
                // Турнир уже запущен по Round Robin — не трогаем
                model.addAttribute("teamAmericanoRanking", teamAmericanoService.getRanking(id));
            } else {
                // Новый формат: квалификация + плей-офф
                model.addAttribute("isPlayoffQualStarted", teamPlayoffService.isQualificationStarted(id));
                model.addAttribute("isPlayoffStarted", teamPlayoffService.isPlayoffStarted(id));
                model.addAttribute("playoffTeamsCount", teamPlayoffService.getTeams(id).size());
            }
        }

        if (tournament.getTipo() == TournamentType.AMERICANO_TEAMS) {
            var roundRobin = teamAmericanoService.isInitialized(id);
            model.addAttribute("isTeamAmericanoInitialized", roundRobin);
            if (roundRobin) model.addAttribute("teamAmericanoRanking", teamAmericanoService.getRanking(id));
            boolean qualStarted   = teamPlayoffService.isQualificationStarted(id);
            boolean playoffStarted = teamPlayoffService.isPlayoffStarted(id);
            model.addAttribute("isPlayoffQualStarted", qualStarted);
            model.addAttribute("isPlayoffStarted", playoffStarted);
            model.addAttribute("playoffTeamsCount", teamPlayoffService.getTeams(id).size());
        }

        model.addAttribute("teamPlayoffConduct", canHaveTeamPlayoffConduct(tournament)
                && teamPlayoffService.findConductIds(List.of(id)).contains(id));
        return "admin/tournaments/details";
    }

    @GetMapping("/tournaments/calendar-duration")
    @ResponseBody
    public ResponseEntity<Integer> suggestCalendarDuration(@RequestParam(defaultValue = "") String description) {
        return EventSchedule.suggestedDurationMinutes(description)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @GetMapping("/tournaments/{id}/edit")
    public String showEditForm(@PathVariable Long id,
                               Model model,
                               @AuthenticationPrincipal Owner owner,
                               RedirectAttributes redirectAttributes) {
        if (owner.isAdminRole()) {
            redirectAttributes.addFlashAttribute("errorMessage", "No tienes permiso para editar torneos");
            return "redirect:/admin/tournaments/" + id;
        }
        log.info("Editing tournament: {} by owner: {}", id, owner.getEmail());

        TournamentDto tournament = tournamentService.getTournamentDtoById(id)
                .orElseThrow(() -> new RuntimeException("Tournament not found"));

        // Проверяем право управления мероприятием.
        tournamentAccessService.assertCanManageTournament(owner, id);

        model.addAttribute("tournament", tournament);
        model.addAttribute("isClubAdmin", owner.isClubAdmin());
        List<ClubDto> available = clubsForForm(owner);
        if (available.stream().noneMatch(club -> club.getId().equals(tournament.getClubId()))) {
            available = Stream.concat(available.stream(),
                    clubService.getClubById(tournament.getClubId()).stream()).toList();
        }
        model.addAttribute("clubs", available);
        model.addAttribute("genderFormats", Arrays.asList(GenderFormat.values()));
        model.addAttribute("tournamentTypes", Arrays.asList(TournamentType.values()));
        model.addAttribute("tournamentStatuses", Arrays.asList(TournamentStatus.values()));
        model.addAttribute("niveles", getNiveles(tournament.getCategoriaNivel()));
        model.addAttribute("modalidades", Modalidad.values());
        model.addAttribute("visibilidades", TournamentVisibility.values());

        return "admin/tournaments/form";
    }

    @PostMapping("/tournaments/{id}/edit")
    public String updateTournament(@PathVariable Long id,
                                   @Valid @ModelAttribute("tournament") TournamentDto tournamentDto,
                                   BindingResult bindingResult,
                                   @AuthenticationPrincipal Owner owner,
                                   RedirectAttributes redirectAttributes,
                                   Model model) {

        if (owner.isAdminRole()) {
            redirectAttributes.addFlashAttribute("errorMessage", "No tienes permiso para editar torneos");
            return "redirect:/admin/tournaments/" + id;
        }
        log.info("Updating tournament: {} by owner: {}", id, owner.getEmail());

        tournamentDto.setId(id);

        if (bindingResult.hasErrors()) {
            model.addAttribute("clubs", clubsForForm(owner));
            model.addAttribute("genderFormats", Arrays.asList(GenderFormat.values()));
            model.addAttribute("tournamentTypes", Arrays.asList(TournamentType.values()));
            model.addAttribute("tournamentStatuses", Arrays.asList(TournamentStatus.values()));
            model.addAttribute("niveles", getNiveles(tournamentDto.getCategoriaNivel()));
            model.addAttribute("modalidades", Modalidad.values());
            model.addAttribute("visibilidades", TournamentVisibility.values());
            model.addAttribute("isClubAdmin", owner.isClubAdmin());
            return "admin/tournaments/form";
        }

        try {
            TournamentDto updated = tournamentService.updateTournament(id, tournamentDto, owner)
                    .orElseThrow(() -> new RuntimeException("Tournament not found"));
            redirectAttributes.addFlashAttribute("successMessage",
                    "Турнир \"" + updated.getNombre() + "\" успешно обновлен");
            return "redirect:/admin/tournaments/" + id;
        } catch (SecurityException | AccessDeniedException e) {
            log.error("Security error updating tournament", e);
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
            return "redirect:/admin/tournaments";
        } catch (Exception e) {
            log.error("Error updating tournament", e);
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Ошибка при обновлении турнира: " + e.getMessage());
            return "redirect:/admin/tournaments/" + id + "/edit";
        }
    }

    @PostMapping("/tournaments/{id}/status")
    public String updateStatus(@PathVariable Long id,
                               @RequestParam TournamentStatus status,
                               @AuthenticationPrincipal Owner owner,
                               RedirectAttributes redirectAttributes) {
        try {
            // ADMIN может менять статус любого турнира (как SUPER_ADMIN)
            tournamentService.updateTournamentStatus(id, status, owner.getId(), owner);
            redirectAttributes.addFlashAttribute("successMessage",
                    "Статус турнира изменен на " + status.getValue());
        } catch (SecurityException | AccessDeniedException e) {
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Ошибка при изменении статуса: " + e.getMessage());
        }
        return "redirect:/admin/tournaments/" + id;
    }

    @PostMapping("/tournaments/{id}/delete")
    public String deleteTournament(@PathVariable Long id,
                                   @AuthenticationPrincipal Owner owner,
                                   RedirectAttributes redirectAttributes) {
        if (owner.isAdminRole()) {
            redirectAttributes.addFlashAttribute("errorMessage", "No tienes permiso para eliminar torneos");
            return "redirect:/admin/tournaments/" + id;
        }
        try {
            // Проверяем права
            tournamentAccessService.assertCanManageTournament(owner, id);
            tournamentService.deleteTournament(id);
            redirectAttributes.addFlashAttribute("successMessage", "Турнир удален");
        } catch (SecurityException | AccessDeniedException e) {
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Ошибка при удалении: " + e.getMessage());
        }
        return "redirect:/admin/tournaments";
    }

    @PostMapping("/tournaments/{id}/deactivate")
    public String deactivateTournament(@PathVariable Long id,
                                       @AuthenticationPrincipal Owner owner,
                                       RedirectAttributes redirectAttributes) {
        if (owner.isAdminRole()) {
            redirectAttributes.addFlashAttribute("errorMessage", "No tienes permiso para desactivar torneos");
            return "redirect:/admin/tournaments/" + id;
        }
        log.info("Deactivating tournament: {} by owner: {}", id, owner.getEmail());
        try {
            // Проверяем права
            tournamentAccessService.assertCanManageTournament(owner, id);
            tournamentService.deactivateTournament(id);
            redirectAttributes.addFlashAttribute("successMessage",
                    "Турнир деактивирован. Теперь его можно удалить.");
        } catch (SecurityException | AccessDeniedException e) {
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
        } catch (Exception e) {
            log.error("Error deactivating tournament", e);
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Ошибка при деактивации: " + e.getMessage());
        }
        return "redirect:/admin/tournaments/" + id;
    }

    @PostMapping("/tournaments/{tournamentId}/move-to-waitlist/{playerId}")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> moveToWaitlist(
            @PathVariable Long tournamentId,
            @PathVariable Long playerId,
            @AuthenticationPrincipal Owner owner) {

        Map<String, Object> result = new HashMap<>();
        log.info("Moving player {} from main to waitlist in tournament {} by owner: {}", playerId, tournamentId, owner.getEmail());

        try {
            // ADMIN/SUPER_ADMIN управляют любым турниром; остальные — собственными.
            tournamentAccessService.assertCanManageTournament(owner, tournamentId);
            tournamentService.moveToWaitlist(tournamentId, playerId);
            result.put("success", true);
            result.put("message", "Jugador movido a la lista de espera");
        } catch (SecurityException | AccessDeniedException e) {
            result.put("success", false);
            result.put("message", e.getMessage());
        } catch (Exception e) {
            log.error("Error moving player to waitlist", e);
            result.put("success", false);
            result.put("message", e.getMessage());
        }

        return ResponseEntity.ok(result);
    }

    @PostMapping("/tournaments/{tournamentId}/move-to-main/{playerId}")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> moveToMain(
            @PathVariable Long tournamentId,
            @PathVariable Long playerId,
            @AuthenticationPrincipal Owner owner) {

        Map<String, Object> result = new HashMap<>();
        log.info("Moving player {} from waitlist to main in tournament {} by owner: {}", playerId, tournamentId, owner.getEmail());

        try {
            // ADMIN/SUPER_ADMIN управляют любым турниром; остальные — собственными.
            tournamentAccessService.assertCanManageTournament(owner, tournamentId);
            tournamentService.moveToMain(tournamentId, playerId);
            result.put("success", true);
            result.put("message", "Jugador movido al torneo principal");
        } catch (SecurityException | AccessDeniedException e) {
            result.put("success", false);
            result.put("message", e.getMessage());
        } catch (Exception e) {
            log.error("Error moving player to main", e);
            result.put("success", false);
            result.put("message", e.getMessage());
        }

        return ResponseEntity.ok(result);
    }

    @PostMapping("/tournaments/{tournamentId}/pair-solo")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> pairSoloPlayers(
            @PathVariable Long tournamentId,
            @RequestParam Long regId1,
            @RequestParam Long regId2,
            @AuthenticationPrincipal Owner owner,
            Locale locale) {

        tournamentAccessService.assertCanManageTournament(owner, tournamentId);
        try {
            RegistrationStatus status = doubleRegistrationService.adminPairSoloPlayers(tournamentId, regId1, regId2);
            String messageKey = status == RegistrationStatus.WAITLIST
                    ? "admin.tournaments.details.pair.success.reserve"
                    : "admin.tournaments.details.pair.success.main";
            return ResponseEntity.ok(Map.of("success", true, "message",
                    messageSource.getMessage(messageKey, null, locale)));
        } catch (TournamentRegistrationException e) {
            return ResponseEntity.ok(Map.of("success", false, "message", e.getMessage()));
        } catch (DataAccessException e) {
            log.error("Не удалось объединить заявки в пару в турнире {}", tournamentId, e);
            return ResponseEntity.ok(Map.of("success", false, "message",
                    messageSource.getMessage("admin.tournaments.details.pair.failure", null, locale)));
        }
    }

    // Список уровней для формы турнира: currentValue добавляет legacy-значение, уже сохранённое
    // в турнире (если есть), чтобы оно не пропало из <select> при редактировании;
    // null (создание нового турнира) полностью исключает legacy-значения.
    private List<Nivel> getNiveles(String currentValue) {
        return Nivel.forTournamentForm(Nivel.parseOrNull(currentValue));
    }

    // Дропдаун клуба в форме турнира: CLUB_ADMIN видит и может выбрать только свой клуб
    private List<com.padle.core.padelcoreservice.dto.ClubDto> clubsForForm(Owner owner) {
        return clubAccounts.availableClubs(owner);
    }
}
