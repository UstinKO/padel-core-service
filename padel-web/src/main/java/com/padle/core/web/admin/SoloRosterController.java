package com.padle.core.web.admin;

import com.padle.core.application.identity.PlayingSide;
import com.padle.core.application.registration.SoloRoster.Board;
import com.padle.core.application.registration.SoloRoster.Command;
import com.padle.core.application.registration.SoloRoster.Found;
import com.padle.core.application.registration.SoloRoster.Kind;
import com.padle.core.application.registration.SoloRoster.PlayerInput;
import com.padle.core.application.registration.SoloRoster.Preview;
import com.padle.core.application.registration.SoloRoster.Result;
import com.padle.core.application.registration.SoloRosterException;
import com.padle.core.application.registration.SoloRosterOperations.Action;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.context.MessageSource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

@RestController
@RequestMapping("/admin/tournaments/{eventId}/participants")
@PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','ORGANIZER','CLUB_ADMIN')")
public class SoloRosterController {
    private final SoloRosterActions actions;
    private final MessageSource messages;

    public SoloRosterController(SoloRosterActions actions, MessageSource messages) {
        this.actions = actions;
        this.messages = messages;
    }

    @GetMapping
    public ResponseEntity<Board> board(@PathVariable long eventId, Authentication authentication) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(actions.board(eventId, authentication));
    }

    @GetMapping("/search")
    public ResponseEntity<List<Found>> search(@PathVariable long eventId, Authentication authentication,
                                             @RequestParam(defaultValue = "") String q) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(actions.search(eventId, authentication, q));
    }

    @PostMapping("/preview")
    public Preview preview(@PathVariable long eventId, Authentication authentication,
                           @RequestBody @Valid Request request) {
        return actions.preview(eventId, authentication, request.toCommand());
    }

    @PostMapping
    public Result apply(@PathVariable long eventId, Authentication authentication,
                        @RequestBody @Valid Request request) {
        return actions.apply(eventId, authentication, request.toCommand());
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ProblemDetail> policy(ResponseStatusException error, Locale locale) {
        if (!"PAIR_PAYMENT_REVIEW_REQUIRED".equals(error.getReason())) throw error;
        return problem(new SoloRosterException("pair.roster.review"), locale);
    }

    @ExceptionHandler(SoloRosterException.class)
    public ResponseEntity<ProblemDetail> problem(SoloRosterException error, Locale locale) {
        var status = error.getMessage().equals("solo.error.event") ? HttpStatus.NOT_FOUND : HttpStatus.CONFLICT;
        var problem = ProblemDetail.forStatusAndDetail(status, messages.getMessage(error.getMessage(), error.arguments(), locale));
        problem.setProperty("code", error.getMessage());
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(problem);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ProblemDetail> forbidden(Locale locale) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN,
                messages.getMessage("solo.error.forbidden", null, locale)));
    }

    public record Request(@NotNull UUID requestId, @NotNull Action action, @Positive Long registrationId,
                          @Positive Long partnerRegistrationId, @Valid PlayerRequest player, Kind kind,
                          boolean overrideLevel, @Size(max = 64) String expectedState) {
        Command toCommand() {
            return new Command(requestId, action, registrationId, partnerRegistrationId,
                    player == null ? null : player.toInput(), kind, overrideLevel, expectedState);
        }
    }

    public record PlayerRequest(@Positive Long id, @Size(max = 100) String firstName,
                                @Size(max = 100) String lastName, @Size(max = 30) String phone,
                                @Size(max = 33) String telegram, PlayingSide playingSide) {
        PlayerInput toInput() {
            return new PlayerInput(id, firstName, lastName, phone, telegram, playingSide);
        }
    }
}
