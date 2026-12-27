package com.padle.core.padelcoreservice.controller.league;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class LeaguePageController {
    @GetMapping("/league")
    public String page() {
        return "league";
    }
}
