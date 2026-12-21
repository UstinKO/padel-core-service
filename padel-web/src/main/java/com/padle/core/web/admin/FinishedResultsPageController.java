package com.padle.core.web.admin;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

@Controller
@PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'ORGANIZER', 'CLUB_ADMIN', 'OWNER')")
public class FinishedResultsPageController {
    private final FinishedResultsActions results;

    public FinishedResultsPageController(FinishedResultsActions results) {
        this.results = results;
    }

    @GetMapping("/admin/tournaments/{tournamentId}/finished-results")
    public String editor(@PathVariable Long tournamentId, Authentication authentication, Model model) {
        results.checkAccess(tournamentId, authentication);
        model.addAttribute("tournamentId", tournamentId);
        return "admin/tournaments/finished-results";
    }
}
