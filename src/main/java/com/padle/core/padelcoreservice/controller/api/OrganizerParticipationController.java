package com.padle.core.padelcoreservice.controller.api;

import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.service.TournamentParticipationService;
import com.padle.core.padelcoreservice.service.TournamentParticipationService.OrganizerStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class OrganizerParticipationController {
    private final TournamentParticipationService participation;

    @GetMapping("/admin/tournaments/{id}/participation")
    @PreAuthorize("hasAnyRole('OWNER','SUPER_ADMIN','ORGANIZER','ADMIN','CLUB_ADMIN')")
    public List<OrganizerStatus> tournamentStatus(@PathVariable long id, @AuthenticationPrincipal Owner owner) {
        return participation.organizerStatus(id, owner);
    }
}
