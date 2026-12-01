package com.padle.core.padelcoreservice.controller.admin;

import com.padle.core.padelcoreservice.dto.conduct.FinishedResults.*;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.service.conduct.FinishedResultsService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/admin/tournaments/{tournamentId}/finished-results/data")
@PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'ORGANIZER', 'CLUB_ADMIN', 'OWNER')")
@RequiredArgsConstructor
public class FinishedResultsController {
    private final FinishedResultsService service;
    private final MessageSource messages;

    @GetMapping
    public Editor editor(@PathVariable Long tournamentId, @AuthenticationPrincipal Owner owner) {
        return service.editor(tournamentId, owner);
    }
    @PostMapping
    public Saved save(@PathVariable Long tournamentId, @Valid @RequestBody Correction correction,
                      @AuthenticationPrincipal Owner owner) {
        service.save(tournamentId, correction, owner);
        return new Saved(true);
    }
    public record Problem(boolean success, String message) {}
    @ExceptionHandler(InvalidStateException.class)
    public ResponseEntity<Problem> conflict(InvalidStateException exception) {
        var message = messages.getMessage(exception.getMessage(), null, exception.getMessage(), LocaleContextHolder.getLocale());
        return ResponseEntity.status(409).body(new Problem(false, message));
    }
}
