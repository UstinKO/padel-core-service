package com.padle.core.web.admin;

import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.Optional;

@Controller
@RequestMapping("/admin/tournaments/{tournamentId}/conduct-history")
public class TournamentConductHistoryController {
    private final ConductHistoryActions history;

    public TournamentConductHistoryController(ConductHistoryActions history) {
        this.history = history;
    }

    @GetMapping
    public String view(@PathVariable long tournamentId, @RequestParam(required = false) Long version,
                       Authentication authentication, Model model) {
        var page = history.page(tournamentId, Optional.ofNullable(version), authentication);
        model.addAttribute("versions", page.versions());
        model.addAttribute("tournament", page.tournament());
        page.preview().ifPresent(preview -> {
            model.addAttribute("preview", preview);
            model.addAttribute("laterVersions", page.versions().stream()
                    .filter(item -> item.id() > preview.version().id()).toList());
        });
        return "admin/tournaments/conduct-history";
    }

    @PostMapping("/{versionId}/restore")
    public String restore(@PathVariable long tournamentId, @PathVariable long versionId,
                          @RequestParam long expectedVersion, Authentication authentication,
                          RedirectAttributes redirect) {
        history.restoreError(tournamentId, versionId, expectedVersion, authentication)
                .ifPresentOrElse(error -> redirect.addFlashAttribute("conductError", error),
                        () -> redirect.addFlashAttribute("conductMessage", "conduct.history.restored"));
        return "redirect:/admin/tournaments/" + tournamentId + "/conduct-history";
    }
}
