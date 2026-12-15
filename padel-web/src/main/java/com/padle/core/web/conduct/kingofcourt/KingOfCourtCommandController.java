package com.padle.core.web.conduct.kingofcourt;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.context.MessageSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Locale;
import java.util.Map;

@RestController
@RequestMapping("/api/king-of-court")
@PreAuthorize("hasAnyRole('OWNER', 'SUPER_ADMIN', 'ORGANIZER', 'ADMIN', 'CLUB_ADMIN')")
public class KingOfCourtCommandController {
    private final KingOfCourtCommandActions commands;
    private final MessageSource messages;

    public KingOfCourtCommandController(KingOfCourtCommandActions commands, MessageSource messages) {
        this.commands = commands;
        this.messages = messages;
    }

    @PostMapping("/tournaments/{tournamentId}/initialize")
    public KingOfCourtInitializationDTO initialize(@PathVariable Long tournamentId,
                                                  @Valid @RequestBody Initialize request,
                                                  @AuthenticationPrincipal UserDetails principal) {
        return commands.initialize(principal, tournamentId, request.maxCourts(), request.calibrationRounds());
    }

    @PostMapping("/matches/result")
    public ResponseEntity<Void> saveMatchResult(@Valid @RequestBody KingOfCourtMatchResultRequest request,
                                                @AuthenticationPrincipal UserDetails principal) {
        commands.saveResult(principal, request);
        return ResponseEntity.ok().build();
    }

    @PutMapping("/matches/result/{resultId}")
    public ResponseEntity<Void> updateMatchResult(@PathVariable Long resultId, @Valid @RequestBody KingOfCourtMatchResultRequest request,
                                                  @AuthenticationPrincipal UserDetails principal) {
        commands.updateResult(principal, resultId, request);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/tournaments/{kingId}/next-round")
    public ResponseEntity<Void> nextRound(@PathVariable Long kingId, @AuthenticationPrincipal UserDetails principal) {
        commands.nextRound(principal, kingId);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/tournaments/{kingId}/finish")
    public ResponseEntity<Void> finish(@PathVariable Long kingId, @AuthenticationPrincipal UserDetails principal) {
        commands.finish(principal, kingId);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/tournaments/{kingId}/youtube")
    public ResponseEntity<Void> updateYoutubeLink(@PathVariable Long kingId, @RequestParam String youtubeLink,
                                                  @AuthenticationPrincipal UserDetails principal) {
        commands.updateYoutubeLink(principal, kingId, youtubeLink);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/rounds/{roundId}/reset")
    public ResponseEntity<Void> resetRound(@PathVariable Long roundId, @RequestParam long expectedConductVersion,
                                           @AuthenticationPrincipal UserDetails principal) {
        commands.resetRound(principal, roundId);
        return ResponseEntity.ok().build();
    }

    @ExceptionHandler(KingOfCourtCommandActions.Rejected.class)
    public ResponseEntity<Map<String, String>> invalidState(KingOfCourtCommandActions.Rejected exception, Locale locale) {
        String message = messages.getMessage(exception.getMessage(), null, exception.getMessage(), locale);
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message", message));
    }

    public record Initialize(
            @NotNull(message = "Max courts is required")
            @Min(value = 1, message = "Max courts must be at least 1")
            Integer maxCourts,
            @NotNull(message = "Calibration rounds is required")
            @Min(value = 0, message = "Calibration rounds must be at least 0")
            Integer calibrationRounds) {
    }
}
