package com.padle.core.padelcoreservice.controller.admin;

import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.service.TournamentAccessService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

@Controller
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'ORGANIZER', 'CLUB_ADMIN', 'OWNER')")
public class FinishedResultsPageController {
    private final TournamentAccessService access;

    @GetMapping("/admin/tournaments/{tournamentId}/finished-results")
    public String editor(@PathVariable Long tournamentId, @AuthenticationPrincipal Owner owner, Model model) {
        access.assertCanManageTournament(owner, tournamentId);
        model.addAttribute("tournamentId", tournamentId);
        return "admin/tournaments/finished-results";
    }
}
