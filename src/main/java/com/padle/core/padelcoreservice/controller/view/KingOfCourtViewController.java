package com.padle.core.padelcoreservice.controller.view;

import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Run;
import com.padle.core.padelcoreservice.security.PlayerPrincipal;
import com.padle.core.padelcoreservice.service.KingOfCourtService;
import com.padle.core.padelcoreservice.util.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import java.util.Optional;

@Controller
@RequiredArgsConstructor
public class KingOfCourtViewController {

    private final KingOfCourtConduct conduct;
    private final KingOfCourtService kingOfCourtService;

    @GetMapping("/tournaments/king-of-court/{kingId}")
    public String viewKingOfCourtByKingId(@PathVariable Long kingId, Model model, Authentication authentication) {
        return conduct.run(kingId)
                .map(king -> view(king, model, authentication))
                .orElse("redirect:/?error=not-found");
    }

    @GetMapping("/torneo/{tournamentId}/king-of-court")
    public String viewKingOfCourt(@PathVariable Long tournamentId, Model model, Authentication authentication) {
        return conduct.viewRun(tournamentId)
                .map(king -> view(king, model, authentication))
                .orElse("redirect:/torneo/" + tournamentId + "?error=no-active-tournament");
    }

    private String view(Run king, Model model, Authentication authentication) {
        var tournament = king.getTournament();
        model.addAttribute("kingData", kingOfCourtService.getCurrentState(king.getId()));
        model.addAttribute("tournamentId", tournament.id());
        model.addAttribute("tournamentName", tournament.nombre());
        model.addAttribute("analyticsTestTournament", Boolean.TRUE.equals(tournament.testTournament()));
        model.addAttribute("isViewer", true);
        model.addAttribute("mostrarNivel", Boolean.TRUE.equals(tournament.mostrarNivel()));
        Optional.ofNullable(authentication)
                .map(Authentication::getPrincipal)
                .flatMap(SecurityUtils::playerPrincipal)
                .map(PlayerPrincipal::getId)
                .ifPresent(id -> model.addAttribute("currentPlayerId", id));
        return "king-of-court-view";
    }
}
