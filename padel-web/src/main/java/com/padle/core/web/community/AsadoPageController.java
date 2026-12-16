package com.padle.core.web.community;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.Locale;

@Controller
public class AsadoPageController {
    private final AsadoPageAccess pages;

    public AsadoPageController(AsadoPageAccess pages) {
        this.pages = pages;
    }

    @ModelAttribute
    public void protect(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store, no-transform");
        response.setHeader("Referrer-Policy", "no-referrer");
        response.setHeader("X-Robots-Tag", "noindex, nofollow");
        response.setHeader("Content-Security-Policy", "default-src 'self'; script-src 'self'; style-src 'self'; "
                + "connect-src 'self'; img-src 'self' data:; font-src 'self'; object-src 'none'; "
                + "base-uri 'none'; frame-ancestors 'none'; form-action 'self'");
    }

    @GetMapping("/community/asado")
    public String participant(Authentication authentication, Model model, RedirectAttributes redirect, Locale locale) {
        if (authentication == null || !authentication.isAuthenticated() || authentication instanceof AnonymousAuthenticationToken) {
            redirect.addAttribute("destination", "/community/asado?lang=" + locale.getLanguage());
            return "redirect:/login";
        }
        if (authentication.getAuthorities().stream().noneMatch(a -> a.getAuthority().equals("ROLE_PLAYER"))) {
            throw new AccessDeniedException("PLAYER_REQUIRED");
        }
        var participant = pages.participant(authentication);
        model.addAttribute("playerName", participant.playerName());
        model.addAttribute("telegram", participant.telegram());
        return page(model, false, participant.event());
    }

    @GetMapping("/admin/community/asado")
    @PreAuthorize("hasAnyRole('OWNER','SUPER_ADMIN','ORGANIZER','ADMIN','CLUB_ADMIN')")
    public String admin(Authentication authentication, Model model) {
        return page(model, true, pages.admin(authentication));
    }

    private String page(Model model, boolean admin, AsadoPageAccess.Event event) {
        model.addAttribute("asadoAdmin", admin);
        model.addAttribute("event", event);
        return "community/asado";
    }
}
