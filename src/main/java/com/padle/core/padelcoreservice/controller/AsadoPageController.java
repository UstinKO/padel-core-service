package com.padle.core.padelcoreservice.controller;

import com.padle.core.application.community.AsadoService;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.service.AccountService;
import com.padle.core.padelcoreservice.service.TournamentAccessService;
import com.padle.core.padelcoreservice.service.TournamentService;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequiredArgsConstructor
public class AsadoPageController {
    private final AsadoService asado;
    private final AccountService accounts;
    private final TournamentAccessService access;
    private final TournamentService tournaments;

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
        var player = accounts.player(authentication);
        model.addAttribute("playerName", player.getNombreCompleto());
        model.addAttribute("telegram", player.getTelegramUsername());
        return page(model, false);
    }

    @GetMapping("/admin/community/asado")
    @PreAuthorize("hasAnyRole('OWNER','SUPER_ADMIN','ORGANIZER','ADMIN','CLUB_ADMIN')")
    public String admin(@AuthenticationPrincipal Owner owner, Model model) {
        access.assertCanManageTournament(owner, asado.settings().tournamentId());
        return page(model, true);
    }

    private String page(Model model, boolean admin) {
        model.addAttribute("asadoAdmin", admin);
        model.addAttribute("event", tournaments.getTournamentDtoById(asado.settings().tournamentId())
                .orElseThrow(() -> new ResourceNotFoundException("Linked event not found")));
        return "community/asado";
    }
}
