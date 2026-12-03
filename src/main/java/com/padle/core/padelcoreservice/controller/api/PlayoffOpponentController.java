package com.padle.core.padelcoreservice.controller.api;

import com.padle.core.padelcoreservice.dto.americano.PlayoffOpponentSources;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.service.PublicLiveAccess;
import com.padle.core.padelcoreservice.service.TournamentAccessService;
import com.padle.core.padelcoreservice.service.americano.TeamPlayoffOpponentSources;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class PlayoffOpponentController {
    private final PublicLiveAccess publicAccess;
    private final TournamentAccessService access;
    private final TeamPlayoffOpponentSources sources;

    @GetMapping("/api/public/events/{eventId}/playoff-opponents")
    public ResponseEntity<PlayoffOpponentSources> publicSources(@PathVariable long eventId) {
        publicAccess.readable(eventId);
        return response(eventId);
    }

    @GetMapping("/api/admin/tournaments/{eventId}/playoff-opponents")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'ORGANIZER', 'CLUB_ADMIN')")
    public ResponseEntity<PlayoffOpponentSources> adminSources(@PathVariable long eventId, @AuthenticationPrincipal Owner owner) {
        access.assertCanManageTournament(owner, eventId);
        return response(eventId);
    }

    private ResponseEntity<PlayoffOpponentSources> response(long eventId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(sources.read(eventId));
    }
}
