package com.padle.core.web.admin;

import com.padle.core.web.admin.FinishedResultsActions.Conflict;
import com.padle.core.web.admin.FinishedResultsActions.CorrectionRequest;
import com.padle.core.web.admin.FinishedResultsActions.Editor;
import jakarta.validation.Valid;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/admin/tournaments/{tournamentId}/finished-results/data")
@PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'ORGANIZER', 'CLUB_ADMIN', 'OWNER')")
public class FinishedResultsController {
    private final FinishedResultsActions results;
    private final MessageSource messages;

    public FinishedResultsController(FinishedResultsActions results, MessageSource messages) {
        this.results = results;
        this.messages = messages;
    }

    @GetMapping
    public Editor editor(@PathVariable Long tournamentId, Authentication authentication) {
        return results.editor(tournamentId, authentication);
    }

    @PostMapping
    public Saved save(@PathVariable Long tournamentId, @Valid @RequestBody CorrectionRequest correction,
                      Authentication authentication) {
        results.save(tournamentId, correction, authentication);
        return new Saved(true);
    }

    @ExceptionHandler(Conflict.class)
    public ResponseEntity<Problem> conflict(Conflict exception) {
        var message = messages.getMessage(exception.getMessage(), null, exception.getMessage(), LocaleContextHolder.getLocale());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new Problem(false, message));
    }

    public record Saved(boolean success) {}

    public record Problem(boolean success, String message) {}
}
