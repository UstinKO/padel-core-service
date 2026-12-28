package com.padle.core.padelcoreservice.controller.league;

import com.padle.core.padelcoreservice.league.LeagueOperations;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class LeaguePageController {
    private final LeagueOperations operations;

    public LeaguePageController(LeagueOperations operations) { this.operations=operations; }

    @GetMapping("/league")
    public String page(Model model) {
        model.addAttribute("leagueOperations",operations.enabled());
        return "league";
    }
}
