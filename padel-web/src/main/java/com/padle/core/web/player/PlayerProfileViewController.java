package com.padle.core.web.player;

import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class PlayerProfileViewController {
    private final PlayerProfileReader profiles;

    public PlayerProfileViewController(PlayerProfileReader profiles) {
        this.profiles = profiles;
    }

    @GetMapping("/perfil")
    public String profile(Model model, Authentication authentication) {
        return profiles.page(authentication).map(player -> {
            model.addAttribute("player", player);
            return "players/perfil";
        }).orElse("redirect:/login");
    }
}
