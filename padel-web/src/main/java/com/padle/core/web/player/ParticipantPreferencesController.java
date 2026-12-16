package com.padle.core.web.player;

import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequiredArgsConstructor
public class ParticipantPreferencesController {
    private final ParticipantPreferencesAccess service;

    @GetMapping("/api/admin/events/{id}/participant-preferences")
    @PreAuthorize("hasAnyRole('OWNER','SUPER_ADMIN','ADMIN','ORGANIZER','CLUB_ADMIN')")
    public ResponseEntity<List<PlayingSideDtos.Participant>> roster(@PathVariable long id, @AuthenticationPrincipal Object principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.roster(principal, id));
    }
}
