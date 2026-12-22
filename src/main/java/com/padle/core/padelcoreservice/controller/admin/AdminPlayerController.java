package com.padle.core.padelcoreservice.controller.admin;

import com.padle.core.application.identity.PlayerNameException;

import com.padle.core.application.identity.PlayerIdentity;
import com.padle.core.application.identity.PlayingSide;

import com.padle.core.padelcoreservice.dto.TournamentDto;
import com.padle.core.padelcoreservice.dto.PlayerResponseDto;
import com.padle.core.padelcoreservice.dto.TournamentRegistrationDto;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.registration.TournamentRegistrations;
import com.padle.core.padelcoreservice.rating.PilotEloRanking;
import com.padle.core.padelcoreservice.service.PlayerDirectoryService;
import com.padle.core.padelcoreservice.service.PlayerService;
import com.padle.core.padelcoreservice.service.TournamentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Controller
@RequestMapping("/admin/players")
@RequiredArgsConstructor
@Slf4j
public class AdminPlayerController {

    private final PlayerService playerService;
    private final PlayerDirectoryService playerDirectory;
    private final TournamentService tournamentService;
    private final TournamentRegistrations registrations;
    private final MessageSource messageSource;
    private final Optional<PilotEloRanking> eloRanking;

    private String msg(String key) {
        return messageSource.getMessage(key, null, LocaleContextHolder.getLocale());
    }

    @GetMapping
    public String listPlayers(Model model, @AuthenticationPrincipal Owner owner) {
        log.info("Listando todos los jugadores para administrador");

        var players = owner.isClubAdmin()
                ? playerDirectory.getPlayersForOwner(owner.getId())
                : playerDirectory.getAllPlayers();
        model.addAttribute("players", players);
        model.addAttribute("totalPlayers", players.size());
        model.addAttribute("isSuperAdmin", owner.isSuperAdmin());
        model.addAttribute("playersWithRegistrations", playerDirectory.getPlayerIdsWithRegistrations());

        return "admin/players/list";
    }

    @PostMapping("/guests")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public String createGuest(@RequestParam(defaultValue = "") String firstName,
                              @RequestParam(defaultValue = "") String lastName,
                              RedirectAttributes redirectAttributes) {
        try {
            var guest = playerService.createHistoricalGuest(firstName, lastName);
            return "redirect:/admin/players/" + guest.getId();
        } catch (InvalidStateException | PlayerNameException e) {
            redirectAttributes.addFlashAttribute("guestError", e instanceof PlayerNameException ? e.getMessage() : msg(e.getMessage()));
            redirectAttributes.addFlashAttribute("guestFirstName", firstName);
            redirectAttributes.addFlashAttribute("guestLastName", lastName);
            return "redirect:/admin/players";
        }
    }

    @GetMapping("/{id}")
    public String viewPlayer(@PathVariable Long id, Model model, @AuthenticationPrincipal Owner owner) {
        if (owner.isClubAdmin()
                && !registrations.hasRegistrationForOwner(owner.getId(), id)) {
            throw new AccessDeniedException("No tienes permiso para ver este jugador");
        }

        PlayerResponseDto player = playerDirectory.obtenerJugadorPorId(id);
        List<TournamentRegistrationDto> registrations = tournamentService.getActiveRegistrationsByPlayer(id);
        if (owner.isClubAdmin()) {
            Set<Long> ownedIds = tournamentService.getTournamentsForOwner(owner.getId(), false).stream()
                    .map(TournamentDto::getId).collect(Collectors.toSet());
            registrations = registrations.stream().filter(reg -> ownedIds.contains(reg.getTournamentId())).toList();
        }

        model.addAttribute("player", player);
        model.addAttribute("registrations", registrations);
        model.addAttribute("isSuperAdmin", owner.isSuperAdmin());
        model.addAttribute("hasRegistrations", playerService.hasTournamentRegistrations(id));
        model.addAttribute("isGuestAccount", PlayerIdentity.isGuestEmail(player.getEmail()));
        if (owner.isSuperAdmin() && eloRanking.isPresent()) {
            model.addAttribute("eloHistoryAvailable", true);
            eloRanking.get().playerRow(id).ifPresent(row -> model.addAttribute("adminEloRow", row));
        }

        return "admin/players/details";
    }

    // Выдача/перевыпуск временного пароля гостевого аккаунта.
    // Кнопка на странице и так видна только SUPER_ADMIN + гостевому email,
    // но бэкенд обязан перепроверить оба условия самостоятельно.
    @PostMapping("/{id}/guest-credentials")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> generateGuestCredentials(@PathVariable Long id,
                                                                          @AuthenticationPrincipal Owner owner) {
        Map<String, Object> result = new HashMap<>();

        if (!owner.isSuperAdmin()) {
            result.put("success", false);
            result.put("message", msg("admin.players.details.error.no_permission_level"));
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(result);
        }

        try {
            String rawPassword = playerService.generarCredencialesInvitado(id);
            PlayerResponseDto player = playerDirectory.obtenerJugadorPorId(id);
            result.put("success", true);
            result.put("email", player.getEmail());
            result.put("password", rawPassword);
            return ResponseEntity.ok(result);
        } catch (IllegalStateException e) {
            result.put("success", false);
            result.put("message", msg("admin.players.details.error.not_guest_account"));
            return ResponseEntity.badRequest().body(result);
        } catch (IllegalArgumentException e) {
            result.put("success", false);
            result.put("message", e.getMessage());
            return ResponseEntity.badRequest().body(result);
        } catch (Exception e) {
            log.error("Error generando credenciales de invitado para jugador {}: {}", id, e.getMessage());
            result.put("success", false);
            result.put("message", msg("admin.players.details.error.guest_credentials_failed"));
            return ResponseEntity.internalServerError().body(result);
        }
    }

    @PostMapping("/{id}/name")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public String updatePlayerName(@PathVariable Long id,
                                   @RequestParam(defaultValue = "") String firstName,
                                   @RequestParam(defaultValue = "") String lastName,
                                   RedirectAttributes redirectAttributes) {
        try {
            if (!playerService.actualizarNombreJugador(id, firstName, lastName)) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            }
            redirectAttributes.addFlashAttribute("playerNameUpdated", true);
        } catch (IllegalArgumentException | PlayerNameException e) {
            redirectAttributes.addFlashAttribute("playerNameInvalid", true);
            redirectAttributes.addFlashAttribute("attemptedFirstName", firstName);
            redirectAttributes.addFlashAttribute("attemptedLastName", lastName);
            if (e instanceof PlayerNameException) redirectAttributes.addFlashAttribute("playerNameError", e.getMessage());
        }
        return "redirect:/admin/players/" + id;
    }

    @PostMapping("/{id}/playing-side")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public String updatePlayingSide(@PathVariable Long id,
            @RequestParam PlayingSide playingSide) {
        playerService.actualizarLadoJugador(id, playingSide);
        return "redirect:/admin/players/" + id;
    }

    @PostMapping("/{id}/nivel")
    public Object updatePlayerNivel(@PathVariable Long id,
                                     @RequestParam(required = false) String nivel,
                                     @RequestHeader(value = "X-Requested-With", required = false) String requestedWith,
                                     @AuthenticationPrincipal Owner owner,
                                     RedirectAttributes redirectAttributes) {
        // Список игроков шлёт этот же эндпоинт через fetch с заголовком X-Requested-With —
        // автосейв без перезагрузки страницы (уровни проставляют сотням игроков подряд,
        // редирект каждый раз сбрасывал бы прокрутку).
        // Страница деталей игрока продолжает обычный form-submit с редиректом.
        boolean ajax = "XMLHttpRequest".equals(requestedWith);

        if (!owner.isSuperAdmin()) {
            String message = msg("admin.players.details.error.no_permission_level");
            if (ajax) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("success", false, "message", message));
            }
            redirectAttributes.addFlashAttribute("errorMessage", message);
            return "redirect:/admin/players/" + id;
        }

        log.info("Actualizando nivel del jugador {} a: {}", id, nivel);

        try {
            // nivel_jugador — NOT NULL в БД: админ по-прежнему может «очистить» уровень игрока
            // (исправление данных), но это означает присвоить sentinel SIN_ESPECIFICAR,
            // а не настоящий NULL.
            Nivel nivelParsed = (nivel != null && !nivel.isBlank()) ? Nivel.fromValue(nivel) : Nivel.SIN_ESPECIFICAR;
            if (!Nivel.isPlayerLevel(nivelParsed) && nivelParsed != Nivel.SIN_ESPECIFICAR) {
                throw new IllegalArgumentException("Nivel no aplicable a un jugador: " + nivel);
            }
            playerService.actualizarNivelJugador(id, nivelParsed);
            if (ajax) {
                return ResponseEntity.ok(Map.of("success", true));
            }
            redirectAttributes.addFlashAttribute("successMessage",
                    msg("admin.players.details.success.level_updated"));
        } catch (IllegalArgumentException e) {
            log.error("Error actualizando nivel del jugador {}: {}", id, e.getMessage());
            String message = msg("admin.players.details.error.invalid_level");
            if (ajax) {
                return ResponseEntity.badRequest().body(Map.of("success", false, "message", message));
            }
            redirectAttributes.addFlashAttribute("errorMessage", message);
        }

        return "redirect:/admin/players/" + id;
    }

    @PostMapping("/{id}/delete")
    public String deletePlayer(@PathVariable Long id,
                                @AuthenticationPrincipal Owner owner,
                                RedirectAttributes redirectAttributes) {
        if (!owner.isSuperAdmin()) {
            redirectAttributes.addFlashAttribute("errorMessage",
                    msg("admin.players.error.no_permission_delete"));
            return "redirect:/admin/players/" + id;
        }

        log.info("Eliminando jugador: {}", id);

        try {
            playerService.eliminarJugador(id);
            redirectAttributes.addFlashAttribute("successMessage",
                    msg("admin.players.success.deleted"));
            return "redirect:/admin/players";
        } catch (IllegalStateException e) {
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
            return "redirect:/admin/players/" + id;
        } catch (Exception e) {
            log.error("Error eliminando al jugador {}: {}", id, e.getMessage());
            redirectAttributes.addFlashAttribute("errorMessage",
                    msg("admin.players.error.delete_generic"));
            return "redirect:/admin/players/" + id;
        }
    }
}
