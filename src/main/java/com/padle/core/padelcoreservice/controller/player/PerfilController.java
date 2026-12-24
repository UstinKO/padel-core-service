package com.padle.core.padelcoreservice.controller.player;

import com.padle.core.padelcoreservice.exception.ClaimPhoneInUseException;
import com.padle.core.padelcoreservice.security.PlayerPrincipal;
import com.padle.core.padelcoreservice.security.PlayerSessionAuthentication;
import com.padle.core.padelcoreservice.security.PlayerUserService;
import com.padle.core.padelcoreservice.service.LegacyPlayerProfileEditor;
import com.padle.core.padelcoreservice.service.LegacyPlayerProfileEditor.Form;
import com.padle.core.padelcoreservice.service.LegacyPlayerProfileEditor.Rejected;
import com.padle.core.padelcoreservice.service.LegacyPlayerProfileEditor.Updated;
import com.padle.core.web.rating.EloPlayerPage;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/perfil")
@RequiredArgsConstructor
@Slf4j
public class PerfilController implements EloPlayerPage {
    private final LegacyPlayerProfileEditor editor;
    private final PlayerSessionAuthentication playerSessions;
    private final PlayerUserService playerUsers;

    @PostMapping("/actualizar")
    public String actualizarPerfil(@AuthenticationPrincipal PlayerPrincipal principal, @ModelAttribute Form form,
                                   RedirectAttributes redirectAttributes, Authentication authentication,
                                   HttpServletRequest request, HttpServletResponse response) {
        if (principal == null) {
            log.warn("Intento de actualizar perfil sin autenticación");
            return "redirect:/login";
        }

        try {
            var result = editor.update(principal.getId(), form);
            if (result instanceof Updated updated) {
                playerSessions.replace(authentication, playerUsers.loadUserByUsername(updated.email()), request, response);
                redirectAttributes.addFlashAttribute("successMessage", "Perfil actualizado correctamente");
            } else if (result instanceof Rejected rejected) {
                redirectAttributes.addFlashAttribute("errorMessage", rejected.message());
            } else {
                redirectAttributes.addFlashAttribute("infoMessage", "No se realizaron cambios en el perfil");
            }
        } catch (ClaimPhoneInUseException e) {
            redirectAttributes.addFlashAttribute("guestClaimPrefillPhone", form.telefono());
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
            e.whatsappUrl().ifPresent(url -> redirectAttributes.addFlashAttribute("guestClaimWhatsappUrl", url));
        } catch (DataIntegrityViolationException e) {
            log.warn("Contacto duplicado al actualizar perfil de jugador ID {}", principal.getId());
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
