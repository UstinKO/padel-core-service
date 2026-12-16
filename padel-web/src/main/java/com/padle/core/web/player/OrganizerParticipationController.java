package com.padle.core.web.player;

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
    private final OrganizerParticipationReader participation;

    @GetMapping("/admin/tournaments/{id}/participation")
    @PreAuthorize("hasAnyRole('OWNER','SUPER_ADMIN','ORGANIZER','ADMIN','CLUB_ADMIN')")
    public List<OrganizerParticipationReader.Status> tournamentStatus(@PathVariable long id, @AuthenticationPrincipal Object principal) {
        return participation.organizerStatus(id, principal);
    }
}
