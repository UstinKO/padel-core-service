package com.padle.core.web.testtournament;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSource;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Locale;

@RestController
@RequestMapping("/test/tournaments")
public class RegistrationCancellationController {
    private static final Logger log = LoggerFactory.getLogger(RegistrationCancellationController.class);

    private final TestRegistrationCancellation cancellation;
    private final MessageSource messageSource;

    public RegistrationCancellationController(TestRegistrationCancellation cancellation, MessageSource messageSource) {
        this.cancellation = cancellation;
        this.messageSource = messageSource;
    }

    public record CancellationResponse(boolean success, String message) {
    }

    @PostMapping("/{tournamentId}/remove-player/{playerId}")
    public CancellationResponse cancel(@PathVariable long tournamentId, @PathVariable long playerId,
                                       Authentication authentication, @RequestParam(required = false) String comment,
                                       Locale locale) {
        cancellation.cancel(tournamentId, playerId, comment, authentication);
        return new CancellationResponse(true,
                messageSource.getMessage("registration.cancel.success", null, locale));
    }

    @ExceptionHandler(TestRegistrationCancellation.Rejected.class)
    public ResponseEntity<CancellationResponse> invalid(TestRegistrationCancellation.Rejected exception) {
        return ResponseEntity.badRequest().body(new CancellationResponse(false, exception.getMessage()));
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<CancellationResponse> forbidden(Locale locale) {
        return ResponseEntity.status(403).body(new CancellationResponse(false,
                messageSource.getMessage("registration.cancellation.forbidden",null,locale)));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<CancellationResponse> failed(Exception exception, Locale locale) {
        log.warn("Не удалось отменить участие в мероприятии: type={}", exception.getClass().getSimpleName());
        return ResponseEntity.internalServerError().body(new CancellationResponse(false,
                messageSource.getMessage("registration.cancel.failure", null, locale)));
    }
}
