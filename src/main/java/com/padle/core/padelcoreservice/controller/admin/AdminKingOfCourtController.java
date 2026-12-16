package com.padle.core.padelcoreservice.controller.admin;

import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Run;
import com.padle.core.web.conduct.kingofcourt.KingOfCourtStateDTO;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.service.KingOfCourtService;
import com.padle.core.padelcoreservice.service.TournamentAccessService;
import com.padle.core.padelcoreservice.service.conduct.TournamentConductHistory;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.TransactionException;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/admin/tournaments/king-of-court")
@RequiredArgsConstructor
@Slf4j
public class AdminKingOfCourtController {

    private final KingOfCourtService kingOfCourtService;
    private final KingOfCourtConduct conduct;
    private final TournamentAccessService tournamentAccessService;
    private final TournamentConductHistory conductHistory;

    /**
     * Страница управления турниром Король Корта
     */
    @GetMapping("/{kingId}")
    public String viewTournament(@PathVariable Long kingId, Model model,
                                 @AuthenticationPrincipal Owner owner) {
        log.info("Viewing King of Court tournament: {}", kingId);
        tournamentAccessService.assertCanManageKing(owner, kingId);

        Run kingTournament = conduct.run(kingId)
                .orElseThrow(() -> new ResourceNotFoundException("King tournament not found"));

        // Получаем текущее состояние турнира
        KingOfCourtStateDTO state = kingOfCourtService.getCurrentState(kingId);

        model.addAttribute("kingTournament", kingTournament);
        model.addAttribute("tournament", kingTournament.getTournament());
        model.addAttribute("analyticsTestTournament", kingTournament.getTournament().testTournament());
        model.addAttribute("state", state);
        model.addAttribute("conductVersion", conductHistory.revision(state.getTournamentId()));
        model.addAttribute("admin", true);

        return "admin/tournaments/king-of-court";
    }

    /**
     * Запуск турнира Король Корта
     */
    @PostMapping("/start")
    public String startTournament(@RequestParam Long tournamentId,
                                  @RequestParam Integer maxCourts,
                                  @RequestParam Integer calibrationRounds,
                                  RedirectAttributes redirectAttributes, @AuthenticationPrincipal Owner currentOwner) {
        try {
            Run kingTournament = kingOfCourtService.initializeTournament(currentOwner,
                    tournamentId, maxCourts, calibrationRounds);

            redirectAttributes.addFlashAttribute("successMessage",
                    "Турнир Король Корта успешно запущен!");

            return "redirect:/admin/tournaments/king-of-court/" + kingTournament.getId();

        } catch (InvalidStateException | ResourceNotFoundException | AccessDeniedException
                 | ResponseStatusException | DataAccessException | TransactionException e) {
            log.error("Error starting King of Court tournament", e);
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Ошибка запуска турнира: " + e.getMessage());

            return "redirect:/admin/tournaments/" + tournamentId;
        }
    }

    /**
     * Завершение турнира
     */
    @PostMapping("/{kingId}/finish")
    public String finishTournament(@PathVariable Long kingId,
                                   RedirectAttributes redirectAttributes,
                                   @AuthenticationPrincipal Owner owner) {
        tournamentAccessService.assertCanManageKing(owner, kingId);
        try {
            Run kingTournament = conduct.run(kingId)
                    .orElseThrow(() -> new ResourceNotFoundException("King tournament not found"));

            kingOfCourtService.finishTournament(kingId);

            redirectAttributes.addFlashAttribute("successMessage",
                    "Турнир успешно завершен!");

            return "redirect:/admin/tournaments/" + kingTournament.getTournament().id();

        } catch (InvalidStateException | ResourceNotFoundException | AccessDeniedException
                 | ResponseStatusException | DataAccessException | TransactionException e) {
            log.error("Error finishing tournament", e);
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Ошибка завершения турнира: " + e.getMessage());

            return "redirect:/admin/tournaments/king-of-court/" + kingId;
        }
    }

    /**
     * Обновление YouTube ссылки
     */
    @PostMapping("/{kingId}/youtube")
    public String updateYoutubeLink(@PathVariable Long kingId,
                                    @RequestParam String youtubeLink,
                                    RedirectAttributes redirectAttributes,
                                    @AuthenticationPrincipal Owner owner) {
        tournamentAccessService.assertCanManageKing(owner, kingId);
        try {
            kingOfCourtService.updateYoutubeLink(kingId, youtubeLink);

            redirectAttributes.addFlashAttribute("successMessage",
                    "YouTube ссылка обновлена");

        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Ошибка обновления ссылки: " + e.getMessage());
        }

        return "redirect:/admin/tournaments/king-of-court/" + kingId;
    }

    /**
     * Полный сброс турнира — удаляет все раунды/статистику, возвращает регистрацию открытой
     */
    @PostMapping("/{kingId}/reset")
    public String resetTournament(@PathVariable Long kingId, @RequestParam long expectedConductVersion,
                                  RedirectAttributes redirectAttributes,
                                  @AuthenticationPrincipal Owner owner) {
        log.info("Admin requested full reset of King of Court tournament: {}", kingId);
        tournamentAccessService.assertCanManageKing(owner, kingId);
        try {
            Long tournamentId = kingOfCourtService.resetTournament(kingId);
            redirectAttributes.addFlashAttribute("successMessage",
                    "Torneo reiniciado. Modifica los jugadores y vuelve a iniciarlo cuando estés listo.");
            return "redirect:/admin/tournaments/" + tournamentId;
        } catch (Exception e) {
            log.error("Error resetting King of Court tournament", e);
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Error al reiniciar el torneo: " + e.getMessage());
            return "redirect:/admin/tournaments/king-of-court/" + kingId;
        }
    }

    /**
     * Переход к следующему раунду
     */
    @PostMapping("/{kingId}/next-round")
    public String nextRound(@PathVariable Long kingId,
                            RedirectAttributes redirectAttributes,
                            @AuthenticationPrincipal Owner owner) {
        tournamentAccessService.assertCanManageKing(owner, kingId);
        try {
            kingOfCourtService.nextRound(kingId);

            redirectAttributes.addFlashAttribute("successMessage",
                    "Переход к следующему раунду выполнен");

        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Ошибка перехода: " + e.getMessage());
        }

        return "redirect:/admin/tournaments/king-of-court/" + kingId;
    }
}
