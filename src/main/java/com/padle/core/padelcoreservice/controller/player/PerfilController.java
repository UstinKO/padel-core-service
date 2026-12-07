package com.padle.core.padelcoreservice.controller.player;

import com.padle.core.padelcoreservice.security.PlayerPrincipal;
import com.padle.core.padelcoreservice.security.PlayerSessionAuthentication;
import com.padle.core.padelcoreservice.security.PlayerUserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import com.padle.core.padelcoreservice.exception.ClaimPhoneInUseException;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.identity.PlayerProfiles.ProfileUpdate;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.padelcoreservice.service.PlayerService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/perfil")
@RequiredArgsConstructor
@Slf4j
public class PerfilController {

    private final PlayerService playerService;
    private final PlayerProfiles profiles;
    private final PlayerSessionAuthentication playerSessions;
    private final PlayerUserService playerUsers;

    @GetMapping
    public String verPerfil(Model model, @AuthenticationPrincipal PlayerPrincipal principal) {
        if (principal == null) {
            log.warn("Intento de acceso a perfil sin autenticación");
            return "redirect:/login";
        }

        log.info("Viendo perfil de jugador: {}", principal.getEmail());

        model.addAttribute("player", profiles.findById(principal.getId()).orElseThrow());
        return "players/perfil";
    }

    @PostMapping("/actualizar")
    public String actualizarPerfil(
            @AuthenticationPrincipal PlayerPrincipal principal,
            @RequestParam(required = false) String nombre,
            @RequestParam(required = false) String apellido,
            @RequestParam(required = false) String email,
            @RequestParam(required = false) String telefono,
            @RequestParam(required = false) String telegramUsername,
            @RequestParam(required = false) String nivelJugador,
            @RequestParam(required = false) String preferredLocale,
            @RequestParam(required = false) String currentPassword,
            @RequestParam(required = false) String newPassword,
            @RequestParam(required = false) String confirmPassword,
            RedirectAttributes redirectAttributes, Authentication authentication,
            HttpServletRequest request, HttpServletResponse response) {

        if (principal == null) {
            log.warn("Intento de actualizar perfil sin autenticación");
            return "redirect:/login";
        }

        log.info("Actualizando perfil de jugador: {}", principal.getEmail());

        try {
            var player = profiles.findById(principal.getId()).orElseThrow();
            boolean actualizado = false;
            String updatedName = player.nombre();
            String updatedLastName = player.apellido();
            String updatedEmail = player.email();
            String updatedPhone = player.telefono();
            String updatedLocale = player.preferredLocale();
            String updatedTelegram = player.telegramUsername();

            if (nombre != null && !nombre.isEmpty() && !nombre.equals(player.nombre())) {
                updatedName = nombre;
                actualizado = true;
            }

            if (apellido != null && !apellido.isEmpty() && !apellido.equals(player.apellido())) {
                updatedLastName = apellido;
                actualizado = true;
            }

            // Email — по умолчанию нельзя менять вообще. Единственное исключение:
            // временный гостевой email (@1padel.guest), выданный админом при регистрации игрока
            // "за него" — тогда игрок может один раз указать свой настоящий email.
            if (email != null && !email.equals(player.email())) {
                if (!player.isGuestAccount()) {
                    redirectAttributes.addFlashAttribute("errorMessage",
                            "No puedes cambiar tu email");
                    return "redirect:/perfil";
                }

                String newEmail = email.trim();
                if (!newEmail.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) {
                    redirectAttributes.addFlashAttribute("errorMessage",
                            "Formato de email inválido");
                    return "redirect:/perfil";
                }
                if (playerService.existsByEmail(newEmail)) {
                    redirectAttributes.addFlashAttribute("errorMessage",
                            "Este email ya está en uso por otro jugador");
                    return "redirect:/perfil";
                }

                updatedEmail = newEmail;
                actualizado = true;
                log.info("Email de invitado actualizado para jugador ID {}: nuevo email establecido", player.id());
            }

            if (telefono != null && !telefono.equals(player.telefono())) {
                String newPhone = telefono.isBlank() ? null : telefono.trim();
                updatedPhone = newPhone;
                actualizado = true;
            }

            // Уровень игры обязателен и при редактировании профиля, не только при регистрации.
            // Форма не предлагает "Sin especificar" (fragments/nivel-options.html ::
            // options(selected, allowEmpty=false)), но сервер всё равно проверяет — на случай,
            // если запрос пришёл в обход формы.
            if (nivelJugador == null || nivelJugador.isBlank()) {
                redirectAttributes.addFlashAttribute("errorMessage",
                        "El nivel de juego es obligatorio");
                return "redirect:/perfil";
            }
            Nivel nivelParsed;
            try {
                nivelParsed = Nivel.fromValue(nivelJugador);
            } catch (IllegalArgumentException e) {
                redirectAttributes.addFlashAttribute("errorMessage",
                        "Nivel de juego inválido");
                return "redirect:/perfil";
            }
            if (!Nivel.isPlayerLevel(nivelParsed)) {
                redirectAttributes.addFlashAttribute("errorMessage",
                        "Nivel de juego inválido");
                return "redirect:/perfil";
            }
            if (nivelParsed != player.nivelJugador()) {
                actualizado = true;
            }

            if (preferredLocale != null && !preferredLocale.isBlank()
                    && java.util.Set.of("es", "ru", "en").contains(preferredLocale)
                    && !preferredLocale.equals(player.preferredLocale())) {
                updatedLocale = preferredLocale;
                actualizado = true;
            }

            if (telegramUsername != null && !telegramUsername.equals(player.telegramUsername())) {
                if (!telegramUsername.isBlank()) {
                    String tg = telegramUsername.trim();
                    // Добавляем @ если не указан
                    if (!tg.startsWith("@")) {
                        tg = "@" + tg;
                    }
                    if (!tg.equals(player.telegramUsername())
                            && playerService.existsByTelegramUsername(tg)) {
                        redirectAttributes.addFlashAttribute("errorMessage",
                                "Este usuario de Telegram ya está en uso por otro jugador");
                        return "redirect:/perfil";
                    }
                    updatedTelegram = tg;
                } else {
                    updatedTelegram = null;
                }
                actualizado = true;
            }

            if (newPassword != null && !newPassword.isEmpty()) {
                if (currentPassword == null || currentPassword.isEmpty()) {
                    redirectAttributes.addFlashAttribute("errorMessage",
                            "Debes ingresar tu contraseña actual para cambiarla");
                    return "redirect:/perfil";
                }

                if (!playerService.checkPassword(player.id(), currentPassword)) {
                    redirectAttributes.addFlashAttribute("errorMessage",
                            "La contraseña actual es incorrecta");
                    return "redirect:/perfil";
                }

                if (!newPassword.equals(confirmPassword)) {
                    redirectAttributes.addFlashAttribute("errorMessage",
                            "Las contraseñas nuevas no coinciden");
                    return "redirect:/perfil";
                }

                playerService.cambiarPassword(player.id(), newPassword);
                actualizado = true;
                log.info("Contraseña actualizada para jugador: {}", player.email());
            }

            if (actualizado) {
                playerService.actualizarJugador(player.id(), new ProfileUpdate(updatedName, updatedLastName,
                        updatedEmail, updatedPhone, updatedTelegram, nivelParsed, updatedLocale));
                playerSessions.replace(authentication, playerUsers.loadUserByUsername(updatedEmail), request, response);
                redirectAttributes.addFlashAttribute("successMessage",
                        "Perfil actualizado correctamente");
            } else {
                redirectAttributes.addFlashAttribute("infoMessage",
                        "No se realizaron cambios en el perfil");
            }

        } catch (ClaimPhoneInUseException e) {
            redirectAttributes.addFlashAttribute("guestClaimPrefillPhone", telefono);
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
            e.whatsappUrl().ifPresent(url -> redirectAttributes.addFlashAttribute("guestClaimWhatsappUrl", url));
        } catch (DataIntegrityViolationException e) {
            log.warn("Duplicate phone/contact/email on perfil update: {}", e.getMessage());
            String cause = e.getMostSpecificCause().getMessage();
            String errorMessage;
            if (cause != null && cause.contains("idx_player_telegram_username_unique")) {
                errorMessage = "Este usuario de Telegram ya está en uso por otro jugador";
            } else if (cause != null && cause.contains("idx_player_email")) {
                errorMessage = "Este email ya está en uso por otro jugador";
            } else {
                errorMessage = "Este número de teléfono ya está en uso por otro jugador";
            }
            redirectAttributes.addFlashAttribute("errorMessage", errorMessage);
        } catch (RuntimeException e) {
            log.error("Error actualizando perfil: {}", e.getMessage(), e);
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Error al actualizar el perfil");
        }

        return "redirect:/perfil";
    }
}
