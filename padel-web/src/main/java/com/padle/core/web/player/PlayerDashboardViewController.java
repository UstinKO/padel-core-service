package com.padle.core.web.player;

import com.padle.core.web.player.PlayerDashboardReader.Dashboard;
import com.padle.core.web.player.PlayerDashboardReader.Redirect;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class PlayerDashboardViewController {
    private final PlayerDashboardReader pages;

    public PlayerDashboardViewController(PlayerDashboardReader pages) {
        this.pages = pages;
    }

    @GetMapping({"/players/dashboard", "/legacy/players/dashboard"})
    public String dashboard(Model model, @AuthenticationPrincipal Object principal) {
        var page = pages.read(principal);
        if (page instanceof Dashboard dashboard) {
            model.addAttribute("player", dashboard.player());
            model.addAttribute("torneosInscritos", dashboard.registeredCount());
            model.addAttribute("asadoHasSignup", dashboard.asadoHasSignup());
            model.addAttribute("tournamentsJson", dashboard.tournamentsJson());
            model.addAttribute("historicalJson", dashboard.historicalJson());
            model.addAttribute("myTournamentIdsJson", dashboard.myTournamentIdsJson());
            return "players/dashboard";
        }
        return switch ((Redirect) page) {
            case LOGIN -> "redirect:/login";
            case ADMIN -> "redirect:/admin";
            case LOAD_ERROR -> "redirect:/?error";
        };
    }
}
