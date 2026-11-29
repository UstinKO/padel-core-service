package com.padle.core.padelcoreservice.controller.view;

import com.padle.core.padelcoreservice.dto.KingOfCourtStateDTO;
import com.padle.core.padelcoreservice.security.PlayerPrincipal;
import com.padle.core.persistence.conduct.kingofcourt.TournamentKingOfCourt;
import com.padle.core.persistence.conduct.kingofcourt.TournamentKingOfCourtRepository;
import com.padle.core.padelcoreservice.service.KingOfCourtService;
import com.padle.core.padelcoreservice.util.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import java.util.List;

@Controller
@RequiredArgsConstructor
@Slf4j
public class KingOfCourtViewController {

    private final TournamentKingOfCourtRepository kingRepository;
    private final KingOfCourtService kingOfCourtService;

    // URL вида /tournaments/king-of-court/{kingId} — по ID записи TournamentKingOfCourt
    @GetMapping("/tournaments/king-of-court/{kingId}")
    public String viewKingOfCourtByKingId(@PathVariable Long kingId, Model model,
                                           Authentication authentication) {
        TournamentKingOfCourt king = kingRepository.findById(kingId).orElse(null);
        if (king == null) {
            return "redirect:/?error=not-found";
        }

        KingOfCourtStateDTO viewData = kingOfCourtService.getCurrentState(king.getId());

        PlayerPrincipal player = SecurityUtils.playerPrincipal(
                authentication != null ? authentication.getPrincipal() : null).orElse(null);

        model.addAttribute("kingData", viewData);
        model.addAttribute("tournamentId", king.getTournament().getId());
        model.addAttribute("tournamentName", king.getTournament().getNombre());
        model.addAttribute("analyticsTestTournament", Boolean.TRUE.equals(king.getTournament().getTestTournament()));
        model.addAttribute("isViewer", true);
        model.addAttribute("currentPlayerId", player != null ? player.getId() : null);
        // Видимость колонки «Уровень» в таблицах рейтинга.
        model.addAttribute("mostrarNivel", Boolean.TRUE.equals(king.getTournament().getMostrarNivel()));

        return "king-of-court-view";
    }

    // URL вида /torneo/{tournamentId}/king-of-court — по ID родительского турнира
    @GetMapping("/torneo/{tournamentId}/king-of-court")
    public String viewKingOfCourt(@PathVariable Long tournamentId, Model model,
                                  Authentication authentication) {

        // Сначала ищем активный турнир
        List<TournamentKingOfCourt> kings =
                kingRepository.findAllByTournamentIdAndIsActiveTrue(tournamentId);

        // Если активного нет — ищем завершённый (isActive=false, isFinished=true)
        if (kings.isEmpty()) {
            kings = kingRepository.findAllByTournamentId(tournamentId)
                    .stream()
                    .filter(k -> Boolean.TRUE.equals(k.getIsFinished()))
                    .toList();
        }

        if (kings.isEmpty()) {
            return "redirect:/torneo/" + tournamentId + "?error=no-active-tournament";
        }

        TournamentKingOfCourt king = kings.get(0);
        KingOfCourtStateDTO viewData = kingOfCourtService.getCurrentState(king.getId());

        PlayerPrincipal player = SecurityUtils.playerPrincipal(
                authentication != null ? authentication.getPrincipal() : null).orElse(null);

        model.addAttribute("kingData", viewData);
        model.addAttribute("tournamentId", tournamentId);
        model.addAttribute("tournamentName", king.getTournament().getNombre());
        model.addAttribute("analyticsTestTournament", Boolean.TRUE.equals(king.getTournament().getTestTournament()));
        model.addAttribute("isViewer", true);
        model.addAttribute("currentPlayerId", player != null ? player.getId() : null);
        // Видимость колонки «Уровень» в таблицах рейтинга.
        model.addAttribute("mostrarNivel", Boolean.TRUE.equals(king.getTournament().getMostrarNivel()));

        return "king-of-court-view";
    }
}